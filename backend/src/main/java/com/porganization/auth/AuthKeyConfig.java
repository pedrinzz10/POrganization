package com.porganization.auth;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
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
    ECKey authSigningKey(@Value("${porganization.auth.jwt-private-key:}") String json) {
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
        return ecKey;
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
