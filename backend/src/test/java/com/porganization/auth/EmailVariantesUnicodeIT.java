package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.jayway.jsonpath.JsonPath;
import com.porganization.support.IntegrationTest;
import jakarta.mail.Address;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * Revisão da V04, achado 1 nas outras portas e normalização do e-mail no login:
 * 'ſ' (U+017F) e 'ı' (U+0131) já são minúsculas em Java, mas o upper() do Postgres os leva a 'S'
 * e 'I'; 'İ' (U+0130) vira 'i' + U+0307 no toLowerCase(Locale.ROOT) do Java, mas lower('İ') = 'i'
 * no Postgres. O login precisa normalizar com trim + toLowerCase(Locale.ROOT), como o cadastro e
 * o forgot, antes de buscar a conta e de contar as falhas no limitador.
 */
class EmailVariantesUnicodeIT extends IntegrationTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);

    // SMTP de mentira na porta 3025, sem autenticação nem TLS (mesmo padrão do AuthSignupControllerIT)
    @RegisterExtension
    static final GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP);

    @DynamicPropertySource
    static void smtpDeTeste(DynamicPropertyRegistry registry) {
        registry.add("MAIL_HOST", () -> "localhost");
        registry.add("MAIL_PORT", () -> ServerSetupTest.SMTP.getPort());
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("MAIL_FROM", () -> "POrganization <avisos@porganization.test>");
        registry.add("APP_URL", () -> "https://porganization.test");
    }

    // Espião sobre o AuthMailer real: o e-mail de "conta existente" iria para o endereço digitado,
    // que o JavaMail recusa (não ASCII); só o espião mostra que ele foi tentado
    @MockitoSpyBean
    private AuthMailer authMailer;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private final List<String> enderecosDeTeste = new ArrayList<>();

    @BeforeEach
    void limparAntes() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
    }

    @AfterEach
    void limparDepois() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        // Inclui contas que o cadastro de uma variante venha a criar; tokens saem junto (cascade)
        for (String email : enderecosDeTeste) {
            jdbc.update("delete from app_users where lower(email) = lower(?)", email);
        }
        enderecosDeTeste.clear();
    }

    @Test
    void loginComVarianteUnicodeDoEmailNaoAchaAContaEResponde401InvalidCredentials() throws Exception {
        String real = "pedro.silva.login@x.com";
        criarUsuario(real, "senha1234", true);
        String corpoDeContaInexistente = loginComCorpo("ninguem-unicode-login@x.com", "senha1234", 401);

        for (String variante : List.of("pedro.ſilva.login@x.com", "pedro.sılva.login@x.com")) {
            assertVarianteColideSoNoUpperDoPostgres(variante, real);
            assertThat(loginComCorpo(variante, "senha1234", 401))
                    .as("login com %s e a senha certa de %s: o mesmo 401 invalid_credentials de conta inexistente",
                            variante, real)
                    .isEqualTo(corpoDeContaInexistente);
        }

        // Controle: o endereço gravado com a mesma senha entra
        loginComCorpo(real, "senha1234", 200);
    }

    @Test
    void loginComIMaiusculoComPontoNaoAchaAContaEResponde401InvalidCredentials() throws Exception {
        String real = "pedro.silva.iponto@x.com";
        String variante = "pedro.sİlva.iponto@x.com"; // İ = U+0130
        assertVarianteColideNoLowerDoPostgresMasNaoNoJava(variante, real);
        criarUsuario(real, "senha1234", true);
        String corpoDeContaInexistente = loginComCorpo("ninguem-iponto@x.com", "senha1234", 401);

        assertThat(loginComCorpo(variante, "senha1234", 401))
                .as("login com %s e a senha certa de %s deve responder o mesmo 401 invalid_credentials de conta inexistente",
                        variante, real)
                .isEqualTo(corpoDeContaInexistente);

        // Controle: o endereço gravado com a mesma senha entra
        loginComCorpo(real, "senha1234", 200);
    }

    @Test
    void bloqueioAposCincoFalhasNaoEhContornadoPorVariantesDoEmail() throws Exception {
        String real = "pedro.silva.bloqueio-" + UUID.randomUUID() + "@x.com";
        String varianteIPonto = real.replaceFirst("silva", "sİlva"); // İ = U+0130
        String maiusculas = real.toUpperCase(Locale.ROOT);
        String comEspacos = " " + real + " ";
        assertVarianteColideNoLowerDoPostgresMasNaoNoJava(varianteIPonto, real);
        criarUsuario(real, "senha1234", true);
        clock.setInstant(Instant.now());

        String corpoDeContaInexistente = loginComCorpo("ninguem-bloqueio@x.com", "senha1234", 401);

        for (int i = 0; i < 5; i++) {
            loginComCorpo(real, "senhaErrada" + i, 401);
        }

        // Endereço bloqueado e equivalentes após normalização (maiúsculas e espaços) recebem 429
        assertLoginBloqueado429(real, "senha1234");
        assertLoginBloqueado429(maiusculas, "senha1234");
        assertLoginBloqueado429(comEspacos, "senha1234");

        // Variantes Unicode são outros endereços após normalização e recebem 401 (não acham a conta)
        for (String varianteUnicode : List.of(
                varianteIPonto,
                real.replaceFirst("silva", "ſilva"),
                real.replaceFirst("silva", "sılva"))) {
            assertThat(loginComCorpo(varianteUnicode, "senha1234", 401))
                    .as("variante Unicode %s não pode entrar na conta bloqueada %s", varianteUnicode, real)
                    .isEqualTo(corpoDeContaInexistente);
        }
    }

    @Test
    void loginComEspacosEMaiusculasNoEmailContinuaEntrando200() throws Exception {
        String real = "pedro.silva.espacos@x.com";
        AppUser pedro = criarUsuario(real, "senha1234", true);

        mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", " Pedro.Silva.Espacos@X.com ", "password", "senha1234"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString())
                .andExpect(jsonPath("$.user.id").value(pedro.getId().toString()))
                .andExpect(jsonPath("$.user.email").value(real));
    }

    @Test
    void cadastroComVarianteUnicodeDeEmailExistenteNaoOTrataComoContaExistente() throws Exception {
        String real = "pedro.silva.cadastro@x.com";
        String variante = "pedro.ſilva.cadastro@x.com";
        assertVarianteColideSoNoUpperDoPostgres(variante, real);
        AppUser pedro = criarUsuario(real, "senha1234", true);
        enderecosDeTeste.add(variante);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", variante, "password", "outraSenha77"))))
                .andExpect(status().isAccepted());

        verify(authMailer, never()).sendAccountExists(anyString());
        assertThat(destinatariosRecebidos())
                .as("nenhum e-mail para %s por causa do cadastro de %s", real, variante)
                .doesNotContain(real);
        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId())))
                .as("a conta de %s continua como estava", real)
                .isTrue();
    }

    @Test
    void reenvioDaConfirmacaoComVarianteUnicodeNaoMandaLinkParaAContaReal() throws Exception {
        String real = "pedro.silva.reenvio@x.com";
        String variante = "pedro.ſilva.reenvio@x.com";
        assertVarianteColideSoNoUpperDoPostgres(variante, real);
        criarUsuario(real, "senha1234", false);

        mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", variante))))
                .andExpect(status().isAccepted());

        verify(authMailer, never()).sendConfirmation(org.mockito.ArgumentMatchers.eq(real), anyString());
        assertThat(destinatariosRecebidos())
                .as("o reenvio pedido para %s não manda link para %s", variante, real)
                .doesNotContain(real);
    }

    // ---------------------------------------------------------------- apoio

    // Premissa: o banco junta as duas formas no upper(), mas não no lower() (o índice
    // app_users_email_lower_uk) nem no toLowerCase(Locale.ROOT) do Java
    private void assertVarianteColideSoNoUpperDoPostgres(String variante, String real) {
        assertThat(variante.toLowerCase(Locale.ROOT)).isNotEqualTo(real);
        assertThat(jdbc.queryForObject("select upper(cast(? as text)) = upper(cast(? as text))",
                Boolean.class, variante, real))
                .as("premissa: upper('%s') = upper('%s') no Postgres", variante, real)
                .isTrue();
        assertThat(jdbc.queryForObject("select lower(cast(? as text)) = lower(cast(? as text))",
                Boolean.class, variante, real))
                .as("premissa: lower('%s') <> lower('%s') no Postgres", variante, real)
                .isFalse();
    }

    // Premissa: no Postgres lower('İ') = 'i', mas em Java "İ".toLowerCase(Locale.ROOT) vira
    // "i" + U+0307, que não colide com 'i' no lower() do Postgres
    private void assertVarianteColideNoLowerDoPostgresMasNaoNoJava(String variante, String real) {
        String normalizadaNoJava = variante.toLowerCase(Locale.ROOT);
        assertThat(normalizadaNoJava).isNotEqualTo(real);
        assertThat(jdbc.queryForObject("select lower(cast(? as text)) = lower(cast(? as text))",
                Boolean.class, variante, real))
                .as("premissa: lower('%s') = lower('%s') no Postgres", variante, real)
                .isTrue();
        assertThat(jdbc.queryForObject("select lower(cast(? as text)) = lower(cast(? as text))",
                Boolean.class, normalizadaNoJava, real))
                .as("premissa: após toLowerCase(Locale.ROOT), lower('%s') <> lower('%s') no Postgres",
                        normalizadaNoJava, real)
                .isFalse();
    }

    private void assertLoginBloqueado429(String email, String senha) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", senha))))
                .andReturn();
        String corpo = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getStatus())
                .as("status do login bloqueado de %s", email)
                .isEqualTo(429);
        assertThat(result.getResponse().getContentType())
                .as("Content-Type do 429 de %s", email)
                .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat((String) JsonPath.read(corpo, "$.code")).isEqualTo("too_many_attempts");
        String retryAfter = result.getResponse().getHeader(HttpHeaders.RETRY_AFTER);
        assertThat(retryAfter).as("Retry-After de %s", email).isNotNull();
        assertThat(Long.parseLong(retryAfter)).isPositive().isLessThanOrEqualTo(900L);
    }

    private AppUser criarUsuario(String email, String senha, boolean confirmado) {
        AppUser user = new AppUser(UUID.randomUUID(), email, passwordEncoder.encode(senha), clock.instant());
        if (confirmado) {
            user.confirmEmail(clock.instant());
        }
        appUserRepository.saveAndFlush(user);
        enderecosDeTeste.add(email);
        return user;
    }

    private String loginComCorpo(String email, String senha, int statusEsperado) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", senha))))
                .andReturn();
        String corpo = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        // Sem o corpo na mensagem: num 200 ele traz os tokens da sessão
        assertThat(result.getResponse().getStatus()).as("status do login de %s", email).isEqualTo(statusEsperado);
        if (statusEsperado == 401) {
            assertThat((String) JsonPath.read(corpo, "$.code")).isEqualTo("invalid_credentials");
        }
        return corpo;
    }

    private List<String> destinatariosRecebidos() throws Exception {
        List<String> destinatarios = new ArrayList<>();
        for (MimeMessage recebida : smtp.getReceivedMessages()) {
            for (Address address : recebida.getAllRecipients()) {
                destinatarios.add(((InternetAddress) address).getAddress());
            }
        }
        return destinatarios;
    }

    private String hashDaSenha(UUID userId) {
        return jdbc.queryForObject("select password_hash from app_users where id = ?", String.class, userId);
    }

    // O limitador de login da V03 conta falhas por IP; cada chamada sai de um IP diferente
    private static RequestPostProcessor ipUnico() {
        String ip = "10.97.0." + IP_SEQ.getAndIncrement();
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private String json(Map<String, String> campos) throws Exception {
        return objectMapper.writeValueAsString(campos);
    }
}
