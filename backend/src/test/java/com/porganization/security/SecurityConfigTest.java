package com.porganization.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.porganization.support.IntegrationTest;
import com.porganization.support.TestJwks;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Tokens de verdade, assinados pelo TestJwks e validados pelo JwtDecoder da aplicação. */
@TestPropertySource(properties = "porganization.cron.secret=" + SecurityConfigTest.LEGACY_CRON_VALUE)
class SecurityConfigTest extends IntegrationTest {

    static final String LEGACY_CRON_VALUE = "segredo-legado-teste-v12";
    private static final String LEGACY_CRON_HEADER = "X-" + "Cron-Secret";

    private final UUID userId = UUID.randomUUID();

    @Autowired(required = false)
    private PasswordEncoder passwordEncoder;

    @Autowired
    private List<RequestMappingHandlerMapping> handlerMappings;

    private ResultActions getMe(String token) throws Exception {
        return mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    // B04 T1 (CA1)
    @Test
    void semTokenResponde401() throws Exception {
        mockMvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    // B04 T1 (CA1)
    @Test
    void tokenExpiradoResponde401() throws Exception {
        String expirado = TestJwks.builder(userId)
                .expiresAt(Instant.now().minus(Duration.ofMinutes(5)))
                .sign();
        getMe(expirado).andExpect(status().isUnauthorized());
    }

    // B04 T1 (CA1)
    @Test
    void tokenAssinadoPorChaveDesconhecidaResponde401() throws Exception {
        getMe(TestJwks.builder(userId).signedByUnknownKey().sign()).andExpect(status().isUnauthorized());
    }

    // B04 T1 (CA1)
    @Test
    void tokenMalformadoResponde401() throws Exception {
        getMe("nao-e-um-jwt").andExpect(status().isUnauthorized());
    }

    // B04 T4 (CA4)
    @Test
    void issuerDeOutroProjetoResponde401() throws Exception {
        String token = TestJwks.builder(userId).issuer("https://outro.supabase.co/auth/v1").sign();
        getMe(token).andExpect(status().isUnauthorized());
    }

    // B04 T4 (CA4)
    @Test
    void audienceDiferenteDeAuthenticatedResponde401() throws Exception {
        getMe(TestJwks.builder(userId).audience("anon").sign()).andExpect(status().isUnauthorized());
    }

    // B04 T4 (CA4)
    @Test
    void tokenValidoResponde200() throws Exception {
        getMe(TestJwks.token(userId, "pedro@teste.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()));
    }

    // V01 T4 (CA3)
    @Test
    void tokenComAlgHs256Responde401() throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(TestJwks.ISSUER)
                .audience(TestJwks.AUDIENCE)
                .claim("email", "pedro@teste.com")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(15))))
                .build();
        byte[] secret = "segredo-hs256-com-32-bytes-minimo".getBytes(StandardCharsets.UTF_8);
        SignedJWT hs256 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        hs256.sign(new MACSigner(secret));

        getMe(hs256.serialize()).andExpect(status().isUnauthorized());
    }

    // V01 T4 (CA3)
    @Test
    void tokenComAlgNoneResponde401() throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(TestJwks.ISSUER)
                .audience(TestJwks.AUDIENCE)
                .claim("email", "pedro@teste.com")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(15))))
                .build();
        String unsigned = new PlainJWT(claims).serialize();

        getMe(unsigned).andExpect(status().isUnauthorized());
    }

    // V01 (revisão de segurança): token assinado pela chave da API sem claim exp responde 401
    @Test
    void tokenSemClaimExpResponde401() throws Exception {
        ECKey chave = ECKey.parse(TestJwks.privateKeyJson());
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(TestJwks.ISSUER)
                .audience(TestJwks.AUDIENCE)
                .claim("email", "pedro@teste.com")
                .issueTime(Date.from(now))
                .build();
        SignedJWT semExp = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(chave.getKeyID()).build(), claims);
        semExp.sign(new ECDSASigner(chave));

        getMe(semExp.serialize()).andExpect(status().isUnauthorized());
    }

    // V01 T6 (CA5)
    @Test
    void rotaDeAuthInexistenteSemTokenResponde404ENao401() throws Exception {
        mockMvc.perform(post("/api/auth/inexistente"))
                .andExpect(status().isNotFound());
    }

    // V01 T6 (CA5)
    @Test
    void backendSrcMainNaoReferenciaSupabase() throws Exception {
        Path srcMain = Files.isDirectory(Path.of("src/main"))
                ? Path.of("src/main")
                : Path.of("backend/src/main");
        assertThat(srcMain).isDirectory();

        List<String> arquivosComSupabase;
        try (Stream<Path> walk = Files.walk(srcMain)) {
            arquivosComSupabase = walk
                    .filter(Files::isRegularFile)
                    .filter(path -> contemTexto(path, "SUPABASE_"))
                    .map(path -> srcMain.relativize(path).toString().replace('\\', '/'))
                    .toList();
        }

        assertThat(arquivosComSupabase)
                .as("arquivos em backend/src/main com referência a SUPABASE_")
                .isEmpty();
    }

    // V01: bean BCryptPasswordEncoder disponível no contexto
    @Test
    void expoeBeanBCryptPasswordEncoder() {
        assertThat(passwordEncoder).isInstanceOf(BCryptPasswordEncoder.class);
    }

    // V12 T2 (CA2)
    @Test
    void postInternalRemindersDispatchResponde401MesmoComHeaderDeCron() throws Exception {
        mockMvc.perform(post("/internal/reminders/dispatch").header(LEGACY_CRON_HEADER, LEGACY_CRON_VALUE))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/reminders/dispatch"))
                .andExpect(status().isUnauthorized());
    }

    // V12 T2 (CA2)
    @Test
    void nenhumControllerMapeiaRotaInternal() {
        List<String> rotasInternal = handlerMappings.stream()
                .flatMap(mapping -> mapping.getHandlerMethods().keySet().stream())
                .flatMap(info -> info.getPatternValues().stream())
                .filter(path -> path.startsWith("/internal"))
                .sorted()
                .toList();

        assertThat(rotasInternal)
                .as("rotas de controllers começando com /internal")
                .isEmpty();
    }

    private static boolean contemTexto(Path path, String needle) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).contains(needle);
        } catch (Exception e) {
            return false;
        }
    }
}
