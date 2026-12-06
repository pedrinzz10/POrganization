package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import com.porganization.config.ClockConfig;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * V01 T5 (CA4): sem AUTH_JWT_PRIVATE_KEY ou com chave inválida (RSA, só pública, outra curva ou
 * texto qualquer), a aplicação falha ao subir citando AUTH_JWT_PRIVATE_KEY sem vazar o valor.
 */
class AuthKeyConfigTest {

    private static final String ISSUER_PROP = "AUTH_ISSUER=https://auth.teste";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(ClockConfig.class, AuthKeyConfig.class);

    // V01 T5 (CA4)
    @Test
    void falhaSemVariavelAuthJwtPrivateKey() {
        runner.withPropertyValues(ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(mensagensDaCadeia(context.getStartupFailure()))
                            .contains("AUTH_JWT_PRIVATE_KEY");
                });
    }

    // V01 T5 (CA4)
    @Test
    void falhaQuandoAuthJwtPrivateKeyEstaEmBranco() {
        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=   ", ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(mensagensDaCadeia(context.getStartupFailure()))
                            .contains("AUTH_JWT_PRIVATE_KEY");
                });
    }

    // V01 T5 (CA4)
    @Test
    void falhaComChaveRsaSemVazarOJsonNaMensagem() throws Exception {
        RSAKey rsa = new RSAKeyGenerator(2048).keyID("rsa-invalida").generate();
        String rsaJson = rsa.toJSONString();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + rsaJson, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(rsaJson)
                            .doesNotContain(rsa.getPrivateExponent().toString())
                            .doesNotContain(rsa.getModulus().toString());
                });
    }

    // V01 T5 (CA4)
    @Test
    void falhaComChaveEcSomentePublicaSemVazarOJsonNaMensagem() throws Exception {
        ECKey ecPublica = new ECKeyGenerator(Curve.P_256).keyID("ec-publica").generate().toPublicJWK();
        String publicJson = ecPublica.toJSONString();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + publicJson, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(publicJson)
                            .doesNotContain(ecPublica.getX().toString());
                });
    }

    // V01 T5 (CA4)
    @Test
    void falhaComChaveEcDeOutraCurvaSemVazarOJsonNaMensagem() throws Exception {
        ECKey ecP384 = new ECKeyGenerator(Curve.P_384).keyID("ec-p384").generate();
        String p384Json = ecP384.toJSONString();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + p384Json, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(p384Json)
                            .doesNotContain(ecP384.getD().toString());
                });
    }

    // V01 T5 (CA4)
    @Test
    void falhaComTextoInvalidoSemVazarOValorNaMensagem() {
        String segredoInvalido = "nao-e-um-jwk-segredo-confidencial-987654";

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + segredoInvalido, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(segredoInvalido);
                });
    }

    // V01 T5 (CA4)
    @Test
    void sobeComChavePrivadaEcP256Valida() throws Exception {
        ECKey chave = new ECKeyGenerator(Curve.P_256).keyID("kid-valida").generate();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + chave.toJSONString(), ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ECKey.class);
                    ECKey carregada = context.getBean(ECKey.class);
                    assertThat(carregada.isPrivate()).isTrue();
                    assertThat(carregada.getCurve()).isEqualTo(Curve.P_256);
                    assertThat(carregada.getKeyID()).isEqualTo("kid-valida");
                });
    }

    // V01 (revisão de segurança): JWK EC P-256 privada sem kid deriva kid do thumbprint RFC 7638
    @Test
    void sobeComChaveSemKidEDerivaThumbprintRfc7638NoToken() throws Exception {
        ECKey chaveSemKid = new ECKeyGenerator(Curve.P_256).generate();
        assertThat(chaveSemKid.getKeyID()).isNull();
        String thumbprintEsperado = chaveSemKid.computeThumbprint().toString();

        runner.withUserConfiguration(JwtService.class)
                .withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + chaveSemKid.toJSONString(), ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ECKey.class);
                    assertThat(context).hasSingleBean(JwtService.class);

                    ECKey carregada = context.getBean(ECKey.class);
                    assertThat(carregada.getKeyID()).isEqualTo(thumbprintEsperado);

                    String token = context.getBean(JwtService.class)
                            .issueAccessToken(UUID.randomUUID(), "pedro@x.com");
                    SignedJWT jwt = SignedJWT.parse(token);
                    assertThat(jwt.getHeader().getKeyID()).isEqualTo(thumbprintEsperado);
                    assertThat(jwt.verify(new ECDSAVerifier(chaveSemKid.toPublicJWK()))).isTrue();
                });
    }

    // V01 (revisão de segurança): JWK com "use":"enc" não serve para assinatura
    @Test
    void falhaComChaveComUseEncSemVazarOJsonNaMensagem() throws Exception {
        ECKey chaveEnc = new ECKeyGenerator(Curve.P_256)
                .keyID("ec-enc")
                .keyUse(KeyUse.ENCRYPTION)
                .generate();
        String encJson = chaveEnc.toJSONString();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + encJson, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(encJson)
                            .doesNotContain(chaveEnc.getD().toString());
                });
    }

    // V01 (revisão de segurança): JWK com "alg" diferente de ES256 deve falhar na subida
    @Test
    void falhaComChaveComAlgDiferenteDeEs256SemVazarOJsonNaMensagem() throws Exception {
        ECKey chaveAlgErrado = new ECKeyGenerator(Curve.P_256)
                .keyID("ec-alg-errado")
                .algorithm(JWSAlgorithm.ES384)
                .generate();
        String algErradoJson = chaveAlgErrado.toJSONString();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + algErradoJson, ISSUER_PROP)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String mensagem = mensagensDaCadeia(context.getStartupFailure());
                    assertThat(mensagem)
                            .contains("AUTH_JWT_PRIVATE_KEY")
                            .doesNotContain(algErradoJson)
                            .doesNotContain(chaveAlgErrado.getD().toString());
                });
    }

    // V01 (revisão de segurança): AUTH_ISSUER vazio impede a subida citando AUTH_ISSUER
    @Test
    void falhaQuandoAuthIssuerEstaVazio() throws Exception {
        ECKey chave = new ECKeyGenerator(Curve.P_256).keyID("kid-valida").generate();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + chave.toJSONString(), "AUTH_ISSUER=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(mensagensDaCadeia(context.getStartupFailure()))
                            .contains("AUTH_ISSUER");
                });
    }

    // V01 (revisão de segurança): AUTH_ISSUER só com espaços impede a subida citando AUTH_ISSUER
    @Test
    void falhaQuandoAuthIssuerTemSoEspacos() throws Exception {
        ECKey chave = new ECKeyGenerator(Curve.P_256).keyID("kid-valida").generate();

        runner.withPropertyValues("AUTH_JWT_PRIVATE_KEY=" + chave.toJSONString(), "AUTH_ISSUER=   ")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(mensagensDaCadeia(context.getStartupFailure()))
                            .contains("AUTH_ISSUER");
                });
    }

    private static String mensagensDaCadeia(Throwable error) {
        StringBuilder sb = new StringBuilder();
        for (Throwable cur = error; cur != null; cur = cur.getCause()) {
            if (cur.getMessage() != null) {
                sb.append(cur.getMessage()).append('\n');
            }
        }
        return sb.toString();
    }
}
