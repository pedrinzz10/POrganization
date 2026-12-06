package com.porganization.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.KeyUse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Chave EC P-256 privada (JWK JSON em AUTH_JWT_PRIVATE_KEY) que assina e valida os access tokens.
 * Sem chave, ou com chave inválida, a aplicação não sobe; a mensagem nunca traz o valor da variável.
 */
@Configuration
public class AuthKeyConfig {

    @Bean
    ECKey authSigningKey(@Value("${porganization.auth.jwt-private-key:}") String json,
            @Value("${porganization.auth.issuer:}") String issuer) {
        if (json == null || json.isBlank()) {
            throw new IllegalStateException(
                    "Defina AUTH_JWT_PRIVATE_KEY com a chave privada EC P-256 em JWK JSON.");
        }
        JWK jwk;
        try {
            jwk = JWK.parse(json);
        } catch (Exception e) {
            // Sem a causa: a mensagem do parser pode ecoar trechos da chave
            throw invalida("o valor não é um JWK JSON válido");
        }
        if (!(jwk instanceof ECKey ecKey)) {
            throw invalida("a chave não é do tipo EC");
        }
        if (!Curve.P_256.equals(ecKey.getCurve())) {
            throw invalida("a curva não é P-256");
        }
        if (!ecKey.isPrivate()) {
            throw invalida("falta a parte privada (campo d)");
        }
        if (ecKey.getKeyUse() != null && !KeyUse.SIGNATURE.equals(ecKey.getKeyUse())) {
            throw invalida("o campo use deve ser sig");
        }
        if (ecKey.getAlgorithm() != null && !JWSAlgorithm.ES256.equals(ecKey.getAlgorithm())) {
            throw invalida("o campo alg deve ser ES256");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("Defina AUTH_ISSUER com o endereço público da API.");
        }
        if (ecKey.getKeyID() != null && !ecKey.getKeyID().isBlank()) {
            return ecKey;
        }
        // Sem kid: usa o thumbprint RFC 7638 da chave
        try {
            return new ECKey.Builder(ecKey).keyID(ecKey.computeThumbprint().toString()).build();
        } catch (JOSEException e) {
            throw invalida("não foi possível calcular o kid");
        }
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static IllegalStateException invalida(String motivo) {
        return new IllegalStateException(
                "AUTH_JWT_PRIVATE_KEY inválida: " + motivo + ". Use uma chave privada EC P-256 em JWK JSON.");
    }
}
