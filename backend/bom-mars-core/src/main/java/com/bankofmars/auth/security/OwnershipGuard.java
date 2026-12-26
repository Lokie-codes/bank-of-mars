package com.bankofmars.auth.security;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Central BOLA/RBAC ownership guard.
 */
@Component
public class OwnershipGuard {

    public AuthPrincipal requireAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return principal;
    }

    public AuthPrincipal requireOwnerOrRoles(UUID resourceOwnerId, String... allowedRoles) {
        AuthPrincipal principal = requireAuthenticated();
        if (principal.userId().equals(resourceOwnerId)) {
            return principal;
        }
        for (String role : allowedRoles) {
            if (principal.hasRole(role)) {
                return principal;
            }
        }
        throw new DomainException(ErrorCode.FORBIDDEN, "You do not have access to this resource");
    }

    public AuthPrincipal requireAnyRole(String... allowedRoles) {
        AuthPrincipal principal = requireAuthenticated();
        for (String role : allowedRoles) {
            if (principal.hasRole(role)) {
                return principal;
            }
        }
        throw new DomainException(ErrorCode.FORBIDDEN, "Insufficient role privileges");
    }
}
