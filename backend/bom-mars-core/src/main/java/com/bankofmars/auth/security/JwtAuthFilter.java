package com.bankofmars.auth.security;

import com.bankofmars.auth.token.JwtTokenService;
import com.bankofmars.shared.error.DomainException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtService;

    public JwtAuthFilter(JwtTokenService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String prevUserId = MDC.get("userId");
        boolean setUserId = false;
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            if (!token.isEmpty()) {
                try {
                    JwtTokenService.VerifiedClaims claims = jwtService.verifyAccessToken(token);
                    List<SimpleGrantedAuthority> authorities = claims.roles().stream()
                            .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                            .toList();
                    AuthPrincipal principal = new AuthPrincipal(claims.userId(), claims.roles());
                    var authentication = new UsernamePasswordAuthenticationToken(principal, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    MDC.put("userId", claims.userId().toString());
                    setUserId = true;
                } catch (DomainException ex) {
                    SecurityContextHolder.clearContext();
                }
            }
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (setUserId) {
                if (prevUserId == null) {
                    MDC.remove("userId");
                } else {
                    MDC.put("userId", prevUserId);
                }
            }
        }
    }
}
