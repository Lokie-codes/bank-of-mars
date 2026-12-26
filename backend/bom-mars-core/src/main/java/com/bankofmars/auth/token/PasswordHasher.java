package com.bankofmars.auth.token;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Argon2id password hasher producing PHC strings (OWASP-recommended parameters tuned for Java 21).
 */
@Component
public class PasswordHasher {

    private final Argon2PasswordEncoder encoder;

    public PasswordHasher() {
        // saltLength=16, hashLength=32, parallelism=1, memory=19456 KiB (19 MiB), iterations=2
        this.encoder = new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
    }

    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null) {
            return false;
        }
        return encoder.matches(rawPassword, encodedHash);
    }
}
