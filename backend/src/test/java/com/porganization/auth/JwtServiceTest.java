package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * V01 T2 (CA2): emissão de access token JWT (ES256, 15 min) com header kid e claims esperadas.
 */
class JwtServiceTest {

    private static final String ISSUER = "https://porg-api.lynxpdv.cloud";

    // V01 T2 (CA2)
    @Test
    void emiteTokenEs256ComKidEClaimsComExpiracaoDe15Minutos() throws Exception {
        Instant agora = Instant.parse("2026-12-06T15:00:00Z");
        Clock relogioFixo = Clock.fixed(agora, ZoneOffset.UTC);
        ECKey chave = new ECKeyGenerator(Curve.P_256).keyID("kid-teste-v01").generate();
        UUID userId = UUID.randomUUID();
        String email = "pedro@x.com";

        JwtService service = new JwtService(chave, ISSUER, relogioFixo);
        String token = service.issueAccessToken(userId, email);

        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.verify(new ECDSAVerifier(chave.toPublicJWK()))).isTrue();
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("kid-teste-v01");

        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(claims.getStringClaim("email")).isEqualTo(email);
        assertThat(claims.getIssuer()).isEqualTo(ISSUER);
        assertThat(claims.getAudience()).containsExactly("authenticated");
        assertThat(claims.getIssueTime().toInstant()).isEqualTo(agora);
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(agora.plus(Duration.ofMinutes(15)));
    }
}
