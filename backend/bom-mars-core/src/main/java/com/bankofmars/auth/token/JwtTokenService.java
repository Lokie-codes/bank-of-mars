package com.bankofmars.auth.token;

import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Short-lived RS256 (RSA-2048) JWT access token issuer and verifier using Nimbus JOSE+JWT.
 * Zero optional Tink dependency required on JDK 21 (interplanetary wire signing remains Ed25519).
 */
@Component
public class JwtTokenService {

    public record VerifiedClaims(UUID userId, Set<String> roles, String jti, Instant expiresAt) {}

    private final BomProperties.AuthProperties authProps;
    private final Clock clock;
    private final RSAKey signingKey;
    private final RSASSASigner signer;
    private final RSASSAVerifier verifier;

    public JwtTokenService(BomProperties properties, Clock clock) {
        this.authProps = properties.auth();
        this.clock = clock;
        try {
            this.signingKey = new RSAKeyGenerator(2048)
                    .keyID("bom-jwt-" + UUID.randomUUID().toString().substring(0, 8))
                    .generate();
            this.signer = new RSASSASigner(signingKey);
            this.verifier = new RSASSAVerifier(signingKey.toRSAPublicKey());
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to initialize RS256 JWT signing key", e);
        }
    }

    public String issueAccessToken(UUID userId, Set<String> roles) {
        Instant now = clock.instant();
        Instant exp = now.plusSeconds(authProps.accessTokenTtlSeconds());
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(authProps.jwtIssuer())
                .subject(userId.toString())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(exp))
                .claim("roles", roles.stream().sorted().toList())
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                claims);
        try {
            jwt.sign(signer);
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to sign JWT access token", e);
        }
    }

    public VerifiedClaims verifyAccessToken(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!jwt.verify(verifier)) {
                throw new DomainException(ErrorCode.UNAUTHORIZED, "Invalid token signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!authProps.jwtIssuer().equals(claims.getIssuer())) {
                throw new DomainException(ErrorCode.UNAUTHORIZED, "Invalid token issuer");
            }
            Instant exp = claims.getExpirationTime().toInstant();
            if (!exp.isAfter(clock.instant())) {
                throw new DomainException(ErrorCode.UNAUTHORIZED, "Access token expired");
            }
            UUID userId = UUID.fromString(claims.getSubject());
            List<String> roleList = claims.getStringListClaim("roles");
            Set<String> roles = roleList == null ? Set.of() : roleList.stream().collect(Collectors.toUnmodifiableSet());
            return new VerifiedClaims(userId, roles, claims.getJWTID(), exp);
        } catch (DomainException e) {
            throw e;
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException e) {
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Malformed or invalid access token");
        }
    }

    public long accessTokenTtlSeconds() {
        return authProps.accessTokenTtlSeconds();
    }
}
