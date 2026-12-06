package com.porganization.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Emite os access tokens JWT (ES256, 15 min) assinados pela própria API. */
@Service
public class JwtService {

    public static final String AUDIENCE = "authenticated";
    public static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);

    private final ECKey signingKey;
    private final String issuer;
    private final Clock clock;

    public JwtService(ECKey signingKey, @Value("${porganization.auth.issuer:}") String issuer, Clock clock) {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("Defina AUTH_ISSUER com o endereço público da API.");
        }
        this.signingKey = signingKey;
        this.issuer = issuer;
        this.clock = clock;
    }

    public String issueAccessToken(UUID userId, String email) {
        Instant now = clock.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(issuer)
                .audience(AUDIENCE)
                .claim("email", email)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ACCESS_TOKEN_TTL)))
                .build();
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signingKey.getKeyID()).build(), claims);
            jwt.sign(new ECDSASigner(signingKey));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Falha ao assinar o access token", e);
        }
    }
}
