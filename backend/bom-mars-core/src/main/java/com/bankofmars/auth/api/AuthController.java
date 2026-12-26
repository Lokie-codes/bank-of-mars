package com.bankofmars.auth.api;

import com.bankofmars.auth.api.AuthService.TokenPair;
import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.web.RateLimitHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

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

    public record RefreshRequest(@NotBlank @Size(min = 32, max = 512) String refreshToken) {}

    private final AuthService authService;
    private final RedisRateLimiter rateLimiter;
    private final OwnershipGuard ownershipGuard;

    public AuthController(AuthService authService, RedisRateLimiter rateLimiter, OwnershipGuard ownershipGuard) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.ownershipGuard = ownershipGuard;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AcceptedMessage register(
            @Valid @RequestBody RegisterRequest req, HttpServletRequest httpReq, HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-reg", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        authService.register(req.email(), req.password(), req.phoneE164(), req.residence(), req.colonyCode(), req.earthTimezone());
        return new AcceptedMessage("Registration accepted. If eligible, your account is ready.");
    }

    @PostMapping("/login")
    public TokenPair login(
            @Valid @RequestBody LoginRequest req, HttpServletRequest httpReq, HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-login", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        return authService.login(req.email(), req.password(), req.deviceId());
    }

    @PostMapping("/refresh")
    public TokenPair refresh(
            @Valid @RequestBody RefreshRequest req, HttpServletRequest httpReq, HttpServletResponse httpRes) {
        long remaining = rateLimiter.checkOrThrow("auth-refresh", clientKey(httpReq), rateLimiter.authLimitPerMinute());
        httpRes.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(remaining));
        return authService.refresh(req.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout() {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        authService.logout(principal.userId());
    }

    private static String clientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }
}
