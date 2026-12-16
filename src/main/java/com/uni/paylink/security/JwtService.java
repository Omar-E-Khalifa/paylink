package com.uni.paylink.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Issues and validates HMAC-SHA256 (HS256) JSON Web Tokens carrying user identity and role.
 */
@Service
public class JwtService {

    private static final int MIN_HS256_SECRET_BYTES = 32;
    private static final String ROLE_CLAIM = "role";

    private final byte[] secretBytes;
    private final long expirationSeconds;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        if (properties.secret() == null || properties.secret().isBlank()) {
            throw new IllegalArgumentException("JWT secret must not be blank");
        }
        byte[] encoded = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (encoded.length < MIN_HS256_SECRET_BYTES) {
            throw new IllegalArgumentException(
                    "JWT secret must be at least " + MIN_HS256_SECRET_BYTES + " bytes for HS256");
        }
        if (properties.expirationSeconds() <= 0) {
            throw new IllegalArgumentException("JWT expirationSeconds must be positive");
        }
        this.secretBytes = encoded;
        this.expirationSeconds = properties.expirationSeconds();
        this.clock = clock;
    }

    public String generateToken(UUID userId, UserRole role) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(role, "role must not be null");

        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(expirationSeconds);

        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.HS256)
                .type(JOSEObjectType.JWT)
                .build();

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .claim(ROLE_CLAIM, role.name())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString())
                .build();

        SignedJWT signedJwt = new SignedJWT(header, claims);
        try {
            signedJwt.sign(new MACSigner(secretBytes));
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign JWT", ex);
        }
        return signedJwt.serialize();
    }

    public AuthenticatedUser validateAndExtract(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidJwtException("JWT token must not be blank");
        }

        SignedJWT signedJwt;
        try {
            signedJwt = SignedJWT.parse(token);
        } catch (ParseException ex) {
            throw new InvalidJwtException("Malformed JWT token", ex);
        }

        if (!JWSAlgorithm.HS256.equals(signedJwt.getHeader().getAlgorithm())) {
            throw new InvalidJwtException("Unsupported JWT algorithm");
        }

        boolean verified;
        try {
            verified = signedJwt.verify(new MACVerifier(secretBytes));
        } catch (JOSEException ex) {
            throw new InvalidJwtException("Failed to verify JWT signature", ex);
        }
        if (!verified) {
            throw new InvalidJwtException("Invalid JWT signature");
        }

        JWTClaimsSet claims;
        try {
            claims = signedJwt.getJWTClaimsSet();
        } catch (ParseException ex) {
            throw new InvalidJwtException("Invalid JWT claims payload", ex);
        }

        Date expirationTime = claims.getExpirationTime();
        if (expirationTime == null || !clock.instant().isBefore(expirationTime.toInstant())) {
            throw new InvalidJwtException("JWT token has expired");
        }

        UUID userId = parseUserId(claims.getSubject());
        UserRole role = parseRole(claims);
        return new AuthenticatedUser(userId, role);
    }

    private static UUID parseUserId(String subject) {
        if (subject == null || subject.isBlank()) {
            throw new InvalidJwtException("JWT subject claim is missing");
        }
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            throw new InvalidJwtException("JWT subject is not a valid UUID", ex);
        }
    }

    private static UserRole parseRole(JWTClaimsSet claims) {
        String rawRole;
        try {
            rawRole = claims.getStringClaim(ROLE_CLAIM);
        } catch (ParseException ex) {
            throw new InvalidJwtException("JWT role claim is not a string", ex);
        }
        if (rawRole == null || rawRole.isBlank()) {
            throw new InvalidJwtException("JWT role claim is missing");
        }
        try {
            return UserRole.valueOf(rawRole);
        } catch (IllegalArgumentException ex) {
            throw new InvalidJwtException("Unsupported JWT role: " + rawRole, ex);
        }
    }
}
