package com.bankofmars.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bankofmars.auth.api.AuthService.TokenPair;
import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.web.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthControllerCookieTest {

    private static final String LOGIN_REFRESH = "r".repeat(48);
    private static final String ROTATED_REFRESH = "n".repeat(48);
    private static final String BODY_REFRESH = "b".repeat(48);

    private AuthService authService;
    private RedisRateLimiter rateLimiter;
    private OwnershipGuard ownershipGuard;
    private UserRepository userRepo;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        rateLimiter = mock(RedisRateLimiter.class);
        ownershipGuard = mock(OwnershipGuard.class);
        userRepo = mock(UserRepository.class);
        when(rateLimiter.authLimitPerMinute()).thenReturn(60);
        when(rateLimiter.checkOrThrow(anyString(), anyString(), anyInt())).thenReturn(59L);
    }

    private MockMvc mockMvc(boolean cookieEnabled) {
        AuthController controller = new AuthController(
                authService, rateLimiter, ownershipGuard, userRepo, cookieEnabled, 30L);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void loginSetsStrictHttpOnlyRefreshCookieWhenEnabled() throws Exception {
        when(authService.login("aria@gale.mars", "StrongPass!2026", "web-1"))
                .thenReturn(new TokenPair("jwt-access", LOGIN_REFRESH, "Bearer", 900L));

        MvcResult result = mockMvc(true).perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"aria@gale.mars","password":"StrongPass!2026","deviceId":"web-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("jwt-access"))
                .andExpect(jsonPath("$.refreshToken").value(LOGIN_REFRESH))
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .contains("bom_refresh=" + LOGIN_REFRESH)
                .contains("Path=/api/v1/auth")
                .contains("Max-Age=2592000")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict");
    }

    @Test
    void loginDoesNotSetRefreshCookieWhenDisabled() throws Exception {
        when(authService.login("aria@gale.mars", "StrongPass!2026", null))
                .thenReturn(new TokenPair("jwt-access", LOGIN_REFRESH, "Bearer", 900L));

        MvcResult result = mockMvc(false).perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"aria@gale.mars","password":"StrongPass!2026"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value(LOGIN_REFRESH))
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void refreshAcceptsCookieWithoutBodyAndRotatesCookie() throws Exception {
        when(authService.refresh(LOGIN_REFRESH))
                .thenReturn(new TokenPair("jwt-new", ROTATED_REFRESH, "Bearer", 900L));

        MvcResult result = mockMvc(true).perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie(AuthController.REFRESH_COOKIE_NAME, LOGIN_REFRESH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("jwt-new"))
                .andExpect(jsonPath("$.refreshToken").value(ROTATED_REFRESH))
                .andReturn();

        verify(authService).refresh(LOGIN_REFRESH);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .contains("bom_refresh=" + ROTATED_REFRESH)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict");
    }

    @Test
    void refreshAcceptsJsonBodyAndPrefersBodyOverCookie() throws Exception {
        when(authService.refresh(BODY_REFRESH))
                .thenReturn(new TokenPair("jwt-body", ROTATED_REFRESH, "Bearer", 900L));

        MvcResult result = mockMvc(false).perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie(AuthController.REFRESH_COOKIE_NAME, LOGIN_REFRESH))
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(BODY_REFRESH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("jwt-body"))
                .andReturn();

        verify(authService).refresh(BODY_REFRESH);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void refreshRejectsMissingTokenWithValidationError() throws Exception {
        mockMvc(true).perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
    }

    @Test
    void logoutClearsRefreshCookieWhenEnabled() throws Exception {
        UUID userId = UUID.randomUUID();
        when(ownershipGuard.requireAuthenticated()).thenReturn(new AuthPrincipal(userId, Set.of("CUSTOMER")));

        MvcResult result = mockMvc(true).perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent())
                .andReturn();

        verify(authService).logout(userId);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .contains("bom_refresh=;")
                .contains("Path=/api/v1/auth")
                .contains("Max-Age=0")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict");
    }

    @Test
    void logoutDoesNotSetCookieWhenDisabled() throws Exception {
        UUID userId = UUID.randomUUID();
        when(ownershipGuard.requireAuthenticated()).thenReturn(new AuthPrincipal(userId, Set.of("CUSTOMER")));

        MvcResult result = mockMvc(false).perform(post("/api/v1/auth/logout"))
                .andExpect(status().isNoContent())
                .andReturn();

        verify(authService).logout(userId);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }
}
