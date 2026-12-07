package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.porganization.support.IntegrationTest;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * V02: cadastro de conta, confirmação de e-mail e reenvio de confirmação pela própria API.
 */
@ExtendWith(OutputCaptureExtension.class)
class AuthSignupControllerIT extends IntegrationTest {

    private static final String APP_URL = "https://porganization.test";
    private static final Pattern LINK_CONFIRMACAO = Pattern.compile(
            Pattern.quote(APP_URL) + "/confirmar-email\\?token=([^\"'<>\\s&]+)");
    private static final Pattern AVISO_CONTA_EXISTENTE = Pattern.compile(
            "(?is)(j[aá]\\s+(existe|tem|possui|est[aá]\\s+cadastrad|cadastrad)|conta\\s+existente)");

    private static final List<String> EMAILS_DE_TESTE = List.of(
            "novo@x.com",
            "novo-ref@x.com",
            "pedro@x.com",
            "fraca@x.com",
            "confirmar@x.com",
            "expirado@x.com",
            "reset-purpose@x.com",
            "sigilo@x.com",
            "reenvio@x.com",
            "reenvio-ref@x.com",
            "nao-existe@x.com",
            "concorrente-0@x.com",
            "concorrente-1@x.com",
            "concorrente-2@x.com",
            "concorrente-3@x.com",
            "concorrente-4@x.com",
            "utf8-novo@x.com",
            "utf8-existente@x.com",
            "utf8-72@x.com",
            "reenvio-seq@x.com",
            "reenvio-concorrente-0@x.com",
            "reenvio-concorrente-1@x.com",
            "reenvio-concorrente-2@x.com",
            "reenvio-concorrente-3@x.com",
            "reenvio-concorrente-4@x.com");

    // SMTP de mentira na porta 3025, sem autenticação nem TLS (mesmo padrão do EmailChannelIT)
    @RegisterExtension
    static final GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP);

    @DynamicPropertySource
    static void smtpDeTeste(DynamicPropertyRegistry registry) {
        registry.add("MAIL_HOST", () -> "localhost");
        registry.add("MAIL_PORT", () -> ServerSetupTest.SMTP.getPort());
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("MAIL_FROM", () -> "POrganization <avisos@porganization.test>");
        registry.add("APP_URL", () -> APP_URL);
    }

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void limparAntes() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        limparUsuariosDeTeste();
    }

    @AfterEach
    void limparDepois() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        limparUsuariosDeTeste();
    }

    // V02 T1 (CA1)
    @Test
    void signupNovoCriaUsuarioComBcryptSemConfirmacaoEEnviaEmailComLink() throws Exception {
        Instant agora = Instant.parse("2026-10-01T12:00:00Z");
        clock.setInstant(agora);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("novo@x.com", "senha1234")))
                .andExpect(status().isAccepted());

        Map<String, Object> usuario = buscarUsuario("novo@x.com");
        String hash = (String) usuario.get("password_hash");
        assertThat(hash).startsWith("$2").doesNotContain("senha1234");
        assertThat(passwordEncoder.matches("senha1234", hash)).isTrue();
        assertThat(usuario.get("email_confirmed_at")).isNull();

        UUID userId = (UUID) usuario.get("id");
        List<Map<String, Object>> tokens = jdbc.queryForList(
                "select purpose, expires_at, used_at from email_tokens where user_id = ?", userId);
        assertThat(tokens).hasSize(1);
        assertThat(tokens.get(0).get("purpose")).isEqualTo(EmailToken.CONFIRM_EMAIL);
        assertThat(tokens.get(0).get("used_at")).isNull();
        assertThat(paraInstant(tokens.get(0).get("expires_at"))).isEqualTo(agora.plus(Duration.ofHours(24)));

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        assertThat(recebidas[0].getAllRecipients()[0].toString()).isEqualToIgnoringCase("novo@x.com");

        String corpo = extrairCorpo(recebidas[0]);
        assertThat(corpo).contains(APP_URL + "/confirmar-email?token=");
        String token = extrairTokenDoLink(corpo);
        assertThat(Base64.getUrlDecoder().decode(token))
                .as("token de confirmação deve ter 32 bytes em base64url")
                .hasSize(32);
    }

    // V02 T2 (CA2)
    @Test
    void signupComEmailJaCadastradoRetornaMesmaRespostaEAvisaQueContaJaExiste() throws Exception {
        String corpoNovo = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("novo-ref@x.com", "senha1234")))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("pedro@x.com", "senha1234")))
                .andExpect(status().isAccepted());
        String hashOriginal = (String) buscarUsuario("pedro@x.com").get("password_hash");

        smtp.purgeEmailFromAllMailboxes();

        String corpoExistente = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("PEDRO@x.com", "outraSenha99")))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(corpoExistente)
                .as("resposta de e-mail já cadastrado deve ser idêntica à de cadastro novo")
                .isEqualTo(corpoNovo);

        Integer total = jdbc.queryForObject(
                "select count(*) from app_users where lower(email) = 'pedro@x.com'", Integer.class);
        assertThat(total).isEqualTo(1);
        assertThat(buscarUsuario("pedro@x.com").get("password_hash")).isEqualTo(hashOriginal);

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        assertThat(recebidas[0].getAllRecipients()[0].toString()).isEqualToIgnoringCase("pedro@x.com");

        String assunto = recebidas[0].getSubject() != null ? recebidas[0].getSubject() : "";
        String corpo = extrairCorpo(recebidas[0]);
        assertThat(corpo).doesNotContain("/confirmar-email?token=");
        assertThat(assunto + "\n" + corpo)
                .as("e-mail para endereço já cadastrado deve avisar que a conta já existe")
                .containsPattern(AVISO_CONTA_EXISTENTE);
    }

    // V02 T3 (CA3)
    @ParameterizedTest
    @ValueSource(strings = {"abc12", "abcde12", "abcdefgh", "12345678", ""})
    void signupComSenhaFracaResponde400EmPortuguesIndicandoOCampo(String senhaFraca) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("fraca@x.com", senhaFraca)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requisição inválida"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")))
                .andReturn();

        assertMensagemDoCampoEmPortugues(result, "password");

        Integer criados = jdbc.queryForObject(
                "select count(*) from app_users where lower(email) = 'fraca@x.com'", Integer.class);
        assertThat(criados).isZero();
        assertThat(smtp.getReceivedMessages()).isEmpty();
    }

    // V02 T3 (CA3)
    @ParameterizedTest
    @ValueSource(strings = {"nao-e-email", ""})
    void signupComEmailInvalidoResponde400EmPortuguesIndicandoOCampo(String emailInvalido) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup(emailInvalido, "senha1234")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requisição inválida"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("email")))
                .andReturn();

        assertMensagemDoCampoEmPortugues(result, "email");
        assertThat(smtp.getReceivedMessages()).isEmpty();
    }

    // V02 T4 (CA4)
    @Test
    void confirmacaoComTokenValidoConfirmaUsuarioERecusaSegundoUso() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("confirmar@x.com", "senha1234")))
                .andExpect(status().isAccepted());

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        String token = extrairTokenDoLink(extrairCorpo(recebidas[0]));

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(token)))
                .andExpect(status().isNoContent());

        Map<String, Object> usuario = buscarUsuario("confirmar@x.com");
        assertThat(usuario.get("email_confirmed_at")).isNotNull();

        UUID userId = (UUID) usuario.get("id");
        List<Map<String, Object>> tokens = jdbc.queryForList(
                "select used_at from email_tokens where user_id = ?", userId);
        assertThat(tokens).hasSize(1);
        assertThat(tokens.get(0).get("used_at")).isNotNull();

        // Mesmo token de novo -> 400 'Link inválido ou expirado.'
        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(token)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(containsString("Link inválido ou expirado.")));
    }

    // V02 T4 (CA4)
    @Test
    void confirmacaoComTokenExpiradoApos25HorasResponde400() throws Exception {
        clock.setInstant(Instant.parse("2026-10-01T12:00:00Z"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("expirado@x.com", "senha1234")))
                .andExpect(status().isAccepted());

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        String token = extrairTokenDoLink(extrairCorpo(recebidas[0]));

        clock.advance(Duration.ofHours(25));

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(token)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(containsString("Link inválido ou expirado.")));

        assertThat(buscarUsuario("expirado@x.com").get("email_confirmed_at")).isNull();
    }

    // V02 T4 (CA4)
    @Test
    void confirmacaoComTokenInventadoResponde400() throws Exception {
        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken("inventado")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(containsString("Link inválido ou expirado.")));
    }

    // V02 T4 (CA4): token de propósito RESET_PASSWORD não pode confirmar e-mail
    @Test
    void confirmacaoRecusaTokenComPropositoResetPassword() throws Exception {
        UUID userId = UUID.randomUUID();
        String tokenPlano = "token-reset-nao-deve-confirmar-email";
        byte[] digest = sha256(tokenPlano);
        OffsetDateTime expiraEm = OffsetDateTime.now(ZoneOffset.UTC).plusHours(1);

        jdbc.update(
                "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                userId, "reset-purpose@x.com", passwordEncoder.encode("senha1234"));
        // Grava o hash nos dois formatos usuais (hex e base64url) para garantir que a consulta encontre a linha e recuse pelo purpose
        jdbc.update(
                "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, EmailToken.RESET_PASSWORD, HexFormat.of().formatHex(digest), expiraEm);
        jdbc.update(
                "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, EmailToken.RESET_PASSWORD,
                Base64.getUrlEncoder().withoutPadding().encodeToString(digest), expiraEm);

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(tokenPlano)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(containsString("Link inválido ou expirado.")));

        assertThat(buscarUsuario("reset-purpose@x.com").get("email_confirmed_at")).isNull();
    }

    // V02 T5 (CA5)
    @Test
    void bancoGuardaApenasSha256DoTokenETokenNaoApareceNoBancoNemNosLogs(CapturedOutput output) throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("sigilo@x.com", "senhaSecreta9")))
                .andExpect(status().isAccepted());

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        String token = extrairTokenDoLink(extrairCorpo(recebidas[0]));

        UUID userId = (UUID) buscarUsuario("sigilo@x.com").get("id");
        List<Map<String, Object>> linhas = jdbc.queryForList(
                "select id, user_id, purpose, token_hash, expires_at, used_at, created_at from email_tokens where user_id = ?",
                userId);
        assertThat(linhas).hasSize(1);

        Map<String, Object> linha = linhas.get(0);
        String tokenHash = (String) linha.get("token_hash");
        byte[] digest = sha256(token);
        String sha256Hex = HexFormat.of().formatHex(digest);
        String sha256Base64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        String sha256Base64 = Base64.getEncoder().encodeToString(digest);

        assertThat(tokenHash)
                .as("email_tokens.token_hash deve ser o SHA-256 do token em claro")
                .isNotEqualTo(token)
                .isIn(sha256Hex, sha256Base64Url, sha256Base64);

        assertThat(linha.values())
                .as("nenhuma coluna de email_tokens pode conter o token em claro")
                .noneSatisfy(valor -> assertThat(String.valueOf(valor)).contains(token));

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(token)))
                .andExpect(status().isNoContent());

        assertThat(output.getAll())
                .as("o token em claro não pode aparecer nos logs")
                .doesNotContain(token)
                .as("a senha em claro não pode aparecer nos logs")
                .doesNotContain("senhaSecreta9");
    }

    // V02 (endpoint POST /api/auth/resend-confirmation)
    @Test
    void reenvioDeConfirmacaoParaUsuarioNaoConfirmadoEnviaNovoLinkQueConfirma() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("reenvio@x.com", "senha1234")))
                .andExpect(status().isAccepted());
        smtp.purgeEmailFromAllMailboxes();

        mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonEmail("REENVIO@x.com")))
                .andExpect(status().isAccepted());

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).hasSize(1);
        assertThat(recebidas[0].getAllRecipients()[0].toString()).isEqualToIgnoringCase("reenvio@x.com");
        String novoToken = extrairTokenDoLink(extrairCorpo(recebidas[0]));

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(novoToken)))
                .andExpect(status().isNoContent());

        assertThat(buscarUsuario("reenvio@x.com").get("email_confirmed_at")).isNotNull();
    }

    // V02 (anti-enumeração no POST /api/auth/resend-confirmation)
    @Test
    void reenvioDeConfirmacaoParaEmailInexistenteResponde202ComMesmoCorpoSemEnviarEmail() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("reenvio-ref@x.com", "senha1234")))
                .andExpect(status().isAccepted());
        smtp.purgeEmailFromAllMailboxes();

        String corpoExistente = mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonEmail("reenvio-ref@x.com")))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        smtp.purgeEmailFromAllMailboxes();

        String corpoInexistente = mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonEmail("nao-existe@x.com")))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(corpoInexistente).isEqualTo(corpoExistente);
        assertThat(smtp.getReceivedMessages()).isEmpty();
    }

    // V02 (revisão bloqueante 1): confirmação concorrente do mesmo token aceita exatamente uma chamada
    @Test
    void confirmacaoConcorrenteComMesmoTokenAceitaApenasUmaChamada() throws Exception {
        int rodadas = 5;
        int chamadas = 8;
        record RespostaConfirmacao(int status, String contentType, String body) {
        }

        ExecutorService pool = Executors.newFixedThreadPool(chamadas);
        try {
            for (int rodada = 0; rodada < rodadas; rodada++) {
                String email = "concorrente-" + rodada + "@x.com";
                smtp.purgeEmailFromAllMailboxes();

                mockMvc.perform(post("/api/auth/signup")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(jsonSignup(email, "senha1234")))
                        .andExpect(status().isAccepted());

                MimeMessage[] recebidas = smtp.getReceivedMessages();
                assertThat(recebidas).hasSize(1);
                String token = extrairTokenDoLink(extrairCorpo(recebidas[0]));
                String payload = jsonToken(token);

                CountDownLatch prontas = new CountDownLatch(chamadas);
                CountDownLatch largada = new CountDownLatch(1);
                List<Future<RespostaConfirmacao>> futuros = new ArrayList<>();

                for (int i = 0; i < chamadas; i++) {
                    futuros.add(pool.submit(() -> {
                        prontas.countDown();
                        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
                        MvcResult result = mockMvc.perform(post("/api/auth/confirm")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn();
                        return new RespostaConfirmacao(
                                result.getResponse().getStatus(),
                                result.getResponse().getContentType(),
                                result.getResponse().getContentAsString(StandardCharsets.UTF_8));
                    }));
                }

                assertThat(prontas.await(5, TimeUnit.SECONDS)).isTrue();
                largada.countDown();

                List<RespostaConfirmacao> respostas = new ArrayList<>();
                for (Future<RespostaConfirmacao> futuro : futuros) {
                    respostas.add(futuro.get(15, TimeUnit.SECONDS));
                }

                List<RespostaConfirmacao> sucessos = respostas.stream()
                        .filter(r -> r.status() == 204)
                        .toList();
                List<RespostaConfirmacao> recusas = respostas.stream()
                        .filter(r -> r.status() == 400)
                        .toList();

                assertThat(sucessos)
                        .as("rodada %d: exatamente 1 chamada deve responder 204 (status obtidos: %s)",
                                rodada, respostas.stream().map(RespostaConfirmacao::status).toList())
                        .hasSize(1);
                assertThat(recusas)
                        .as("rodada %d: as outras %d chamadas devem responder 400", rodada, chamadas - 1)
                        .hasSize(chamadas - 1)
                        .allSatisfy(recusa -> {
                            assertThat(recusa.contentType())
                                    .isNotNull()
                                    .contains(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            assertThat(recusa.body()).contains("Link inválido ou expirado.");
                        });
                assertThat(buscarUsuario(email).get("email_confirmed_at")).isNotNull();
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    // V02 (re-revisão): um reenvio concluído depois de outro invalida os links anteriores; só o mais novo confirma
    @Test
    void reenvioPosteriorInvalidaLinksAnterioresESoOUltimoConfirma() throws Exception {
        String email = "reenvio-seq@x.com";
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup(email, "senha1234")))
                .andExpect(status().isAccepted());
        MimeMessage[] doCadastro = smtp.getReceivedMessages();
        assertThat(doCadastro).hasSize(1);
        String tokenCadastro = extrairTokenDoLink(extrairCorpo(doCadastro[0]));
        smtp.purgeEmailFromAllMailboxes();

        mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonEmail(email)))
                .andExpect(status().isAccepted());
        MimeMessage[] doReenvio1 = smtp.getReceivedMessages();
        assertThat(doReenvio1).hasSize(1);
        String tokenReenvio1 = extrairTokenDoLink(extrairCorpo(doReenvio1[0]));
        smtp.purgeEmailFromAllMailboxes();

        mockMvc.perform(post("/api/auth/resend-confirmation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonEmail(email)))
                .andExpect(status().isAccepted());
        MimeMessage[] doReenvio2 = smtp.getReceivedMessages();
        assertThat(doReenvio2).hasSize(1);
        String tokenReenvio2 = extrairTokenDoLink(extrairCorpo(doReenvio2[0]));

        assertThat(List.of(tokenCadastro, tokenReenvio1, tokenReenvio2)).doesNotHaveDuplicates();

        // Links anteriores ao último reenvio já concluído: 400, e a conta continua não confirmada
        for (String antigo : List.of(tokenCadastro, tokenReenvio1)) {
            mockMvc.perform(post("/api/auth/confirm")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonToken(antigo)))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(content().string(containsString("Link inválido ou expirado.")));
        }
        assertThat(buscarUsuario(email).get("email_confirmed_at")).isNull();

        mockMvc.perform(post("/api/auth/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonToken(tokenReenvio2)))
                .andExpect(status().isNoContent());
        assertThat(buscarUsuario(email).get("email_confirmed_at")).isNotNull();
    }

    // V02 (re-revisão, bloqueante): reenvios simultâneos (duplo clique, duas abas) não podem invalidar
    // uns aos outros; ao menos um dos links recebidos por e-mail precisa confirmar a conta
    @Test
    void reenviosSimultaneosDeixamAoMenosUmLinkRecebidoQueConfirma() throws Exception {
        int rodadas = 5;
        int chamadas = 2;
        SoftAssertions porRodada = new SoftAssertions();

        ExecutorService pool = Executors.newFixedThreadPool(chamadas);
        try {
            for (int rodada = 0; rodada < rodadas; rodada++) {
                String email = "reenvio-concorrente-" + rodada + "@x.com";
                smtp.purgeEmailFromAllMailboxes();

                mockMvc.perform(post("/api/auth/signup")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(jsonSignup(email, "senha1234")))
                        .andExpect(status().isAccepted());
                assertThat(smtp.getReceivedMessages()).hasSize(1);
                // Só os e-mails dos reenvios entram na conta
                smtp.purgeEmailFromAllMailboxes();

                String payload = jsonEmail(email);
                CountDownLatch prontas = new CountDownLatch(chamadas);
                CountDownLatch largada = new CountDownLatch(1);
                List<Future<Integer>> futuros = new ArrayList<>();

                for (int i = 0; i < chamadas; i++) {
                    futuros.add(pool.submit(() -> {
                        prontas.countDown();
                        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
                        return mockMvc.perform(post("/api/auth/resend-confirmation")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    }));
                }

                assertThat(prontas.await(5, TimeUnit.SECONDS)).isTrue();
                largada.countDown();

                List<Integer> statusReenvio = new ArrayList<>();
                for (Future<Integer> futuro : futuros) {
                    statusReenvio.add(futuro.get(15, TimeUnit.SECONDS));
                }
                assertThat(statusReenvio)
                        .as("rodada %d: todos os reenvios respondem 202", rodada)
                        .containsOnly(202);

                List<String> tokensRecebidos = new ArrayList<>();
                for (MimeMessage recebida : smtp.getReceivedMessages()) {
                    assertThat(recebida.getAllRecipients()[0].toString()).isEqualToIgnoringCase(email);
                    tokensRecebidos.add(extrairTokenDoLink(extrairCorpo(recebida)));
                }
                assertThat(tokensRecebidos)
                        .as("rodada %d: ao menos um e-mail de reenvio com link de confirmação", rodada)
                        .isNotEmpty();

                // A pessoa clica nos links recebidos, um por vez, até um funcionar
                List<Integer> statusConfirmacao = new ArrayList<>();
                for (String token : tokensRecebidos) {
                    int statusLink = mockMvc.perform(post("/api/auth/confirm")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(jsonToken(token)))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    statusConfirmacao.add(statusLink);
                    if (statusLink == 204) {
                        break;
                    }
                }

                // Soft: o relatório mostra todas as rodadas sem link válido, não só a primeira
                porRodada.assertThat(statusConfirmacao)
                        .as("rodada %d: ao menos um dos %d links recebidos deve confirmar com 204 "
                                + "(status de cada link, na ordem: %s)",
                                rodada, tokensRecebidos.size(), statusConfirmacao)
                        .contains(204);
                porRodada.assertThat(buscarUsuario(email).get("email_confirmed_at"))
                        .as("rodada %d: conta confirmada por um link de reenvio", rodada)
                        .isNotNull();
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
        porRodada.assertAll();
    }

    // V02 (revisão bloqueante 2): senha com mais de 72 bytes UTF-8 (<= 72 chars) responde 400 igual para novo e existente
    @Test
    void signupComSenhaAcimaDe72BytesUtf8Responde400IgualParaNovoEExistente() throws Exception {
        String senha75Bytes = "á".repeat(37) + "1";
        assertThat(senha75Bytes.length()).isEqualTo(38);
        assertThat(senha75Bytes.getBytes(StandardCharsets.UTF_8)).hasSize(75);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("utf8-existente@x.com", "senha1234")))
                .andExpect(status().isAccepted());
        smtp.purgeEmailFromAllMailboxes();

        MvcResult resultadoNovo = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("utf8-novo@x.com", senha75Bytes)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requisição inválida"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")))
                .andReturn();
        assertMensagemDoCampoEmPortugues(resultadoNovo, "password");

        MvcResult resultadoExistente = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("utf8-existente@x.com", senha75Bytes)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requisição inválida"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")))
                .andReturn();
        assertMensagemDoCampoEmPortugues(resultadoExistente, "password");

        String corpoNovo = resultadoNovo.getResponse().getContentAsString(StandardCharsets.UTF_8);
        String corpoExistente = resultadoExistente.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(corpoExistente)
                .as("resposta 400 deve ser idêntica para e-mail novo e já cadastrado (sem oráculo de conta)")
                .isEqualTo(corpoNovo);

        Integer novos = jdbc.queryForObject(
                "select count(*) from app_users where lower(email) = 'utf8-novo@x.com'", Integer.class);
        assertThat(novos).isZero();
        assertThat(smtp.getReceivedMessages()).isEmpty();
    }

    // V02 (revisão bloqueante 2 - borda): senha de exatamente 72 bytes UTF-8 com acentos e número é aceita
    @Test
    void signupComSenhaDeExatamente72BytesUtf8ComAcentosENumeroEAceita() throws Exception {
        String senha72Bytes = "á".repeat(35) + "a1";
        assertThat(senha72Bytes.getBytes(StandardCharsets.UTF_8)).hasSize(72);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonSignup("utf8-72@x.com", senha72Bytes)))
                .andExpect(status().isAccepted());

        Map<String, Object> usuario = buscarUsuario("utf8-72@x.com");
        String hash = (String) usuario.get("password_hash");
        assertThat(hash).startsWith("$2");
        assertThat(passwordEncoder.matches(senha72Bytes, hash)).isTrue();
        assertThat(smtp.getReceivedMessages()).hasSize(1);
    }

    private void limparUsuariosDeTeste() {
        for (String email : EMAILS_DE_TESTE) {
            jdbc.update("delete from app_users where lower(email) = ?", email);
        }
    }

    private Map<String, Object> buscarUsuario(String email) {
        List<Map<String, Object>> linhas = jdbc.queryForList(
                "select id, email, password_hash, email_confirmed_at from app_users where lower(email) = lower(?)",
                email);
        assertThat(linhas).as("usuário %s em app_users", email).hasSize(1);
        return linhas.get(0);
    }

    private void assertMensagemDoCampoEmPortugues(MvcResult result, String campo) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        JsonNode errors = root.path("errors");
        assertThat(errors.isArray()).isTrue();
        List<String> mensagens = new java.util.ArrayList<>();
        for (JsonNode erro : errors) {
            if (campo.equals(erro.path("field").asString())) {
                mensagens.add(erro.path("message").asString());
            }
        }
        assertThat(mensagens)
                .as("mensagem de erro em português para o campo %s", campo)
                .isNotEmpty()
                .allSatisfy(msg -> assertThat(msg)
                        .isNotBlank()
                        .doesNotContainIgnoringCase("must ")
                        .doesNotContainIgnoringCase("size must be"));
    }

    private static String extrairCorpo(MimeMessage message) throws Exception {
        Object content = message.getContent();
        if (content instanceof String texto) {
            return texto;
        }
        if (content instanceof Multipart multipart) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart part = multipart.getBodyPart(i);
                Object partContent = part.getContent();
                if (partContent instanceof String texto) {
                    sb.append(texto).append('\n');
                }
            }
            if (!sb.isEmpty()) {
                return sb.toString();
            }
        }
        return GreenMailUtil.getBody(message);
    }

    private static String extrairTokenDoLink(String corpo) {
        Matcher matcher = LINK_CONFIRMACAO.matcher(corpo);
        assertThat(matcher.find())
                .as("corpo do e-mail deve conter link %s/confirmar-email?token=...", APP_URL)
                .isTrue();
        return matcher.group(1);
    }

    private static Instant paraInstant(Object value) {
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new AssertionError("Tipo de data inesperado: " + value);
    }

    private static byte[] sha256(String valor) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
    }

    private String jsonSignup(String email, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of("email", email, "password", password));
    }

    private String jsonToken(String token) throws Exception {
        return objectMapper.writeValueAsString(Map.of("token", token));
    }

    private String jsonEmail(String email) throws Exception {
        return objectMapper.writeValueAsString(Map.of("email", email));
    }
}
