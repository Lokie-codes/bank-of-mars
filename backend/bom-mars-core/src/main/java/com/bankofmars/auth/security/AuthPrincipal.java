package com.bankofmars.auth.security;

import java.util.Set;
import java.util.UUID;

public record AuthPrincipal(UUID userId, Set<String> roles) {
    public AuthPrincipal {
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean isStaff() {
        return hasRole("OPS") || hasRole("ADMIN") || hasRole("AUDITOR");
    }

    public boolean isOpsOrAdmin() {
        return hasRole("OPS") || hasRole("ADMIN");
    }
}
