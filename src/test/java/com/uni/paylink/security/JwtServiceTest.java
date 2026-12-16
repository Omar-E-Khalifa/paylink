package com.uni.paylink.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.PlainHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Unit tests for {@link JwtService} token issuance and validation [M3-TST-05].
 */
class JwtServiceTest {

    private static final String VALID_SECRET =
            "test-only-paylink-hs256-secret-key-with-32-plus-bytes";
    private static final String OTHER_SECRET =
            "different-paylink-hs256-secret-key-with-32-plus-bytes";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-13T10:00:00Z");

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void generateAndValidatePreservesUserIdAndRoleForEveryAllowedRole(UserRole role) {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);
        UUID userId = UUID.randomUUID();

        String token = jwtService.generateToken(userId, role);
        AuthenticatedUser extracted = jwtService.validateAndExtract(token);

        assertThat(extracted.userId()).isEqualTo(userId);
        assertThat(extracted.role()).isEqualTo(role);
    }

    @Test
    void expiredTokenIsRejected() {
        Clock issueClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService issuer = new JwtService(new JwtProperties(VALID_SECRET, 60), issueClock);
        String token = issuer.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);

        Clock expiredClock = Clock.offset(issueClock, Duration.ofSeconds(60));
        JwtService validator = new JwtService(new JwtProperties(VALID_SECRET, 60), expiredClock);

        assertThatThrownBy(() -> validator.validateAndExtract(token))
                .isInstanceOf(InvalidJwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void tokenSignedWithDifferentSecretIsRejected() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService attacker = new JwtService(new JwtProperties(OTHER_SECRET, 3600), clock);
        JwtService validator = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);

        String forgedToken = attacker.generateToken(UUID.randomUUID(), UserRole.ADMIN);

        assertThatThrownBy(() -> validator.validateAndExtract(forgedToken))
                .isInstanceOf(InvalidJwtException.class)
                .hasMessageContaining("signature");
    }

    @Test
    void tamperedPayloadIsRejected() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);
        String validToken = jwtService.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);

        String[] parts = validToken.split("\\.");
        String tamperedToken = parts[0] + "." + parts[1] + "tampered." + parts[2];

        assertThatThrownBy(() -> jwtService.validateAndExtract(tamperedToken))
                .isInstanceOf(InvalidJwtException.class);
    }

    @Test
    void unsignedPlainJwtIsRejected() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", UserRole.ADMIN.name())
                .expirationTime(Date.from(FIXED_NOW.plusSeconds(3600)))
                .build();
        String algNoneToken = new PlainJWT(new PlainHeader(), claims).serialize();

        assertThatThrownBy(() -> jwtService.validateAndExtract(algNoneToken))
                .isInstanceOf(InvalidJwtException.class);
    }

    @Test
    void systemRoleClaimIsRejectedEvenWhenProperlySigned() throws Exception {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("00000000-0000-0000-0000-000000000001")
                .claim("role", "SYSTEM")
                .issueTime(Date.from(FIXED_NOW))
                .expirationTime(Date.from(FIXED_NOW.plusSeconds(3600)))
                .build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        signedJwt.sign(new MACSigner(VALID_SECRET.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> jwtService.validateAndExtract(signedJwt.serialize()))
                .isInstanceOf(InvalidJwtException.class)
                .hasMessageContaining("role");
    }

    @Test
    void blankOrMalformedTokensAreRejected() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(VALID_SECRET, 3600), clock);

        assertThatThrownBy(() -> jwtService.validateAndExtract(null))
                .isInstanceOf(InvalidJwtException.class);
        assertThatThrownBy(() -> jwtService.validateAndExtract("   "))
                .isInstanceOf(InvalidJwtException.class);
        assertThatThrownBy(() -> jwtService.validateAndExtract("not-a-jwt"))
                .isInstanceOf(InvalidJwtException.class);
    }

    @Test
    void constructorRejectsShortSecretOrNonPositiveExpiration() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

        assertThatThrownBy(() -> new JwtService(new JwtProperties("too-short", 3600), clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtService(new JwtProperties(VALID_SECRET, 0), clock))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
