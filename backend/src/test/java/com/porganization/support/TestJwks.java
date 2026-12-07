package com.porganization.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Chave EC P-256 de teste: a aplicação a recebe em AUTH_JWT_PRIVATE_KEY (ver IntegrationTest) e
 * este helper assina tokens com ela, como a própria API faria.
 */
public final class TestJwks {

    public static final String ISSUER = "https://porg-api.teste";
    public static final String AUDIENCE = "authenticated";

    private static final ECKey KEY = generateKey("chave-de-teste");

    private TestJwks() {
    }

    /** Chave privada em JWK JSON, para a variável AUTH_JWT_PRIVATE_KEY. */
    public static String privateKeyJson() {
        return KEY.toJSONString();
    }

    /** Token válido para o usuário. */
    public static String token(UUID userId, String email) {
        return builder(userId).claim("email", email).sign();
    }

    public static Builder builder(UUID userId) {
        return new Builder(userId);
    }

    public static final class Builder {

        private final JWTClaimsSet.Builder claims;
        private ECKey signingKey = KEY;

        private Builder(UUID userId) {
            Instant now = Instant.now();
            claims = new JWTClaimsSet.Builder()
                    .subject(userId.toString())
                    .issuer(ISSUER)
                    .audience(AUDIENCE)
                    .claim("role", "authenticated")
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(Duration.ofHours(1))));
        }

        public Builder issuer(String issuer) {
            claims.issuer(issuer);
            return this;
        }

        public Builder audience(String audience) {
            claims.audience(audience);
            return this;
        }

        public Builder expiresAt(Instant expiresAt) {
            claims.expirationTime(Date.from(expiresAt));
            return this;
        }

        public Builder claim(String name, Object value) {
            claims.claim(name, value);
            return this;
        }

        /** Assina com uma chave que não está no JWKS, como um token forjado. */
        public Builder signedByUnknownKey() {
            signingKey = generateKey("chave-desconhecida");
            return this;
        }

        public String sign() {
            try {
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(KEY.getKeyID()).build(),
                        claims.build());
                jwt.sign(new ECDSASigner(signingKey));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static ECKey generateKey(String keyId) {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID(keyId).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
