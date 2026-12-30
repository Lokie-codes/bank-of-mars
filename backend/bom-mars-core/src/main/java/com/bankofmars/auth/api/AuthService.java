package com.bankofmars.auth.api;

import com.bankofmars.auth.repo.RefreshTokenRepository;
import com.bankofmars.auth.repo.RefreshTokenRepository.RefreshTokenRecord;
import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.repo.UserRepository.UserRecord;
import com.bankofmars.auth.token.JwtTokenService;
import com.bankofmars.auth.token.OpaqueTokenGenerator;
import com.bankofmars.auth.token.PasswordHasher;
import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    public record TokenPair(String accessToken, String refreshToken, String tokenType, long expiresInSeconds) {}

    private final UserRepository userRepo;
    private final RefreshTokenRepository refreshRepo;
    private final PasswordHasher passwordHasher;
    private final JwtTokenService jwtService;
    private final OpaqueTokenGenerator tokenGen;
    private final BomProperties.AuthProperties authProps;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public AuthService(
            UserRepository userRepo,
            RefreshTokenRepository refreshRepo,
            PasswordHasher passwordHasher,
            JwtTokenService jwtService,
            OpaqueTokenGenerator tokenGen,
            BomProperties properties,
            Clock clock) {
        this(userRepo, refreshRepo, passwordHasher, jwtService, tokenGen, properties, clock, null);
    }

    @Autowired
    public AuthService(
            UserRepository userRepo,
            RefreshTokenRepository refreshRepo,
            PasswordHasher passwordHasher,
            JwtTokenService jwtService,
            OpaqueTokenGenerator tokenGen,
            BomProperties properties,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.userRepo = userRepo;
        this.refreshRepo = refreshRepo;
        this.passwordHasher = passwordHasher;
        this.jwtService = jwtService;
        this.tokenGen = tokenGen;
        this.authProps = properties.auth();
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Uniform 202 anti-enumeration registration. Existing email is silently ignored.
     */
    @Transactional
    public void register(
            String email, String rawPassword, String phoneE164,
            String residence, String colonyCode, String earthTimezone) {
        if ("MARS".equals(residence) && (colonyCode == null || colonyCode.isBlank())) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "colonyCode is required for MARS residents");
        }
        recordAuthEvent("register");
        if (userRepo.existsByEmail(email) || userRepo.existsByPhone(phoneE164)) {
            return;
        }
        Instant now = clock.instant();
        String hash = passwordHasher.hash(rawPassword);
        final UUID userId;
        try {
            userId = userRepo.insertUser(
                    email, phoneE164, hash, residence,
                    "MARS".equals(residence) ? colonyCode : null,
                    earthTimezone,
                    "ACTIVE",
                    now);
        } catch (DuplicateKeyException ignored) {
            // Preserve uniform 202 anti-enumeration for both duplicate email and duplicate phone_e164.
            return;
        }
        userRepo.grantRole(userId, "CUSTOMER", null, now);
    }

    @Transactional(noRollbackFor = DomainException.class)
    public TokenPair login(String email, String rawPassword, String deviceId) {
        Instant now = clock.instant();
        UserRecord user = userRepo.findByEmail(email)
                .orElseThrow(() -> {
                    recordAuthEvent("login_failure");
                    return new DomainException(ErrorCode.UNAUTHORIZED, "Invalid credentials");
                });

        if (user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
            recordAuthEvent("lockout");
            int retryAfter = (int) Math.max(1L, Duration.between(now, user.lockedUntil()).toSeconds());
            throw DomainException.accountLocked("Account temporarily locked due to failed logins", retryAfter);
        }

        if (!passwordHasher.matches(rawPassword, user.passwordHash())) {
            int count = user.failedLoginCount() + 1;
            Instant lockUntil = count >= authProps.maxFailedLogins()
                    ? now.plus(Duration.ofMinutes(authProps.lockoutMinutes()))
                    : null;
            userRepo.recordFailedLogin(user.id(), count, lockUntil, now);
            if (lockUntil != null) {
                recordAuthEvent("lockout");
                throw DomainException.accountLocked(
                        "Account temporarily locked due to failed logins",
                        (int) Duration.ofMinutes(authProps.lockoutMinutes()).toSeconds());
            }
            recordAuthEvent("login_failure");
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Invalid credentials");
        }

        if (user.failedLoginCount() > 0 || user.lockedUntil() != null) {
            userRepo.resetFailedLogins(user.id(), now);
        }

        Set<String> roles = userRepo.findRoles(user.id());
        if (roles.isEmpty()) {
            roles = Set.of("CUSTOMER");
        }
        String accessToken = jwtService.issueAccessToken(user.id(), roles);
        String refreshToken = tokenGen.generateToken();
        String refreshHash = tokenGen.sha256Hex(refreshToken);
        UUID familyId = UUID.randomUUID();
        refreshRepo.insert(
                user.id(), familyId, refreshHash, deviceId,
                now.plus(Duration.ofDays(authProps.refreshTokenTtlDays())), now);
        recordAuthEvent("login_success");
        return new TokenPair(accessToken, refreshToken, "Bearer", jwtService.accessTokenTtlSeconds());
    }

    @Transactional(noRollbackFor = DomainException.class)
    public TokenPair refresh(String rawRefreshToken) {
        Instant now = clock.instant();
        String hash = tokenGen.sha256Hex(rawRefreshToken);
        RefreshTokenRecord existing = refreshRepo.findByHashForUpdate(hash)
                .orElseThrow(() -> {
                    recordAuthEvent("login_failure");
                    return new DomainException(ErrorCode.UNAUTHORIZED, "Invalid refresh token");
                });

        if (existing.revokedAt() != null) {
            // Reuse detection: revoke entire token family immediately!
            refreshRepo.revokeFamily(existing.familyId(), now);
            recordAuthEvent("token_reuse");
            throw new DomainException(ErrorCode.TOKEN_REUSE_DETECTED, "Refresh token reuse detected; session revoked");
        }
        if (!existing.expiresAt().isAfter(now)) {
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Refresh token expired");
        }

        Set<String> roles = userRepo.findRoles(existing.userId());
        if (roles.isEmpty()) {
            roles = Set.of("CUSTOMER");
        }
        String newAccess = jwtService.issueAccessToken(existing.userId(), roles);
        String newRefresh = tokenGen.generateToken();
        String newHash = tokenGen.sha256Hex(newRefresh);
        UUID newId = refreshRepo.insert(
                existing.userId(), existing.familyId(), newHash, existing.deviceId(),
                now.plus(Duration.ofDays(authProps.refreshTokenTtlDays())), now);
        refreshRepo.markRotated(existing.id(), newId, now);
        recordAuthEvent("refresh");
        return new TokenPair(newAccess, newRefresh, "Bearer", jwtService.accessTokenTtlSeconds());
    }

    @Transactional
    public void logout(UUID userId) {
        refreshRepo.revokeAllForUser(userId, clock.instant());
    }

    private void recordAuthEvent(String event) {
        if (meterRegistry != null) {
            Counter.builder("bom.auth.events.total")
                    .tag("event", event)
                    .register(meterRegistry)
                    .increment();
        }
    }
}
