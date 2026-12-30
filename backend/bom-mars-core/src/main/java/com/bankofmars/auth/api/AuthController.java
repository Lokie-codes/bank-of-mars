package com.bankofmars.auth.api;

import com.bankofmars.auth.api.AuthService.TokenPair;
import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.repo.UserRepository.UserRecord;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.web.RateLimitHeaders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Anti-enumeration registration, Argon2id login, RS256 JWT + rotating refresh tokens")
public class AuthController {

    public static final String REFRESH_COOKIE_NAME = "bom_refresh";
    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";
    private static final int MIN_REFRESH_TOKEN_LEN = 32;
    private static final int MAX_REFRESH_TOKEN_LEN = 512;

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 128) String password,
            @Pattern(regexp = "^\\+[1-9][0-9]{6,14}$") String phoneE164,
            @NotBlank @Pattern(regexp = "^(MARS|EARTH)$") String residence,
            @Pattern(regexp = "^(GALE|HELLAS|OLYMPUS)$") String colonyCode,
            @Size(max = 64) String earthTimezone
    ) {}

    public record AcceptedMessage(String message) {}

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 1, max = 128) String password,
            @Size(max = 128) String deviceId
    ) {}

    public record RefreshRequest(@Size(min = MIN_REFRESH_TOKEN_LEN, max = MAX_REFRESH_TOKEN_LEN) String refreshToken) {}

    public record CurrentUserDto(
            UUID userId,
            String email,
            Set<String> roles,
            String residence,
            String colonyCode,
            String status
    ) {}

    private final AuthService authService;
    private final RedisRateLimiter rateLimiter;
    private final OwnershipGuard ownershipGuard;
    private final UserRepository userRepo;
    private final boolean refreshCookieEnabled;
    private final Duration refreshCookieMaxAge;

    public AuthController(
            AuthService authService,
            RedisRateLimiter rateLimiter,
            OwnershipGuard ownershipGuard,
            UserRepository userRepo) {
        this(authService, rateLimiter, ownershipGuard, userRepo, false, 30L);
    }

    @Autowired
    public AuthController(
            AuthService authService,
            RedisRateLimiter rateLimiter,
            OwnershipGuard ownershipGuard,
            UserRepository userRepo,
            @Value("${bom.auth.refresh-cookie-enabled:false}") boolean refreshCookieEnabled,
            @Value("${bom.auth.refresh-token-ttl-days:30}") long refreshTokenTtlDays) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.ownershipGuard = ownershipGuard;
        this.userRepo = userRepo;
        this.refreshCookieEnabled = refreshCookieEnabled;
        this.refreshCookieMaxAge = Duration.ofDays(Math.max(1L, refreshTokenTtlDays));
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @SecurityRequirements
    @Operation(summary = "Register a new user", description = "Anti-enumeration: always returns 202 Accepted for duplicate email or phone.")
    public AcceptedMessage register(
            @Valid @RequestBody RegisterRequest req, HttpServletRequest httpReq, HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-reg", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        // Anti-enumeration: registration returns 202 without issuing a session or bom_refresh cookie.
        authService.register(req.email(), req.password(), req.phoneE164(), req.residence(), req.colonyCode(), req.earthTimezone());
        return new AcceptedMessage("Registration accepted. If eligible, your account is ready.");
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Authenticate and obtain JWT + refresh token")
    @ApiResponse(responseCode = "200", description = "Authenticated")
    @ApiResponse(responseCode = "423", description = "Account locked after repeated failed attempts")
    public TokenPair login(
            @Valid @RequestBody LoginRequest req, HttpServletRequest httpReq, HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-login", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        TokenPair pair = authService.login(req.email(), req.password(), req.deviceId());
        if (refreshCookieEnabled) {
            setRefreshCookie(httpRes, pair.refreshToken());
        }
        return pair;
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Rotate refresh token", description = "Replaying a previously rotated token revokes the entire token family. Accepts JSON body refreshToken or bom_refresh cookie.")
    public TokenPair refresh(
            @Valid @RequestBody(required = false) RefreshRequest req,
            HttpServletRequest httpReq,
            HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-refresh", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        String refreshToken = resolveRefreshToken(req, httpReq);
        TokenPair pair = authService.refresh(refreshToken);
        if (refreshCookieEnabled) {
            setRefreshCookie(httpRes, pair.refreshToken());
        }
        return pair;
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke active refresh tokens for current user")
    public void logout(HttpServletResponse httpRes) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        authService.logout(principal.userId());
        if (refreshCookieEnabled) {
            clearRefreshCookie(httpRes);
        }
    }

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user profile and roles")
    public CurrentUserDto me() {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        UserRecord user = userRepo.findById(principal.userId())
                .orElseThrow(() -> DomainException.notFound("User not found"));
        return new CurrentUserDto(
                user.id(),
                user.email(),
                principal.roles(),
                user.residence(),
                user.colonyCode(),
                user.status());
    }

    private void setRefreshCookie(HttpServletResponse response, String refreshToken) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, refreshToken)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(refreshCookieMaxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String resolveRefreshToken(RefreshRequest req, HttpServletRequest httpReq) {
        String bodyToken = req != null && req.refreshToken() != null && !req.refreshToken().isBlank()
                ? req.refreshToken().trim()
                : null;
        String token = bodyToken != null ? bodyToken : extractRefreshCookie(httpReq);
        if (token == null || token.isBlank()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "refreshToken is required");
        }
        if (token.length() < MIN_REFRESH_TOKEN_LEN || token.length() > MAX_REFRESH_TOKEN_LEN) {
            throw new DomainException(
                    ErrorCode.VALIDATION_FAILED,
                    "refreshToken must be between " + MIN_REFRESH_TOKEN_LEN + " and " + MAX_REFRESH_TOKEN_LEN + " characters");
        }
        return token;
    }

    private static String extractRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (REFRESH_COOKIE_NAME.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue().trim();
            }
        }
        return null;
    }

    private static String clientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }
}
