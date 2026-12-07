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
import com.jayway.jsonpath.JsonPath;
import com.porganization.support.IntegrationTest;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * V04 (CA1..CA5): esqueci a senha (POST /api/auth/forgot) e redefinição (POST /api/auth/reset),
 * com as lições das revisões da V02 e da V03 (senha acima de 72 bytes, token de uso único sob
 * concorrência, pedidos simultâneos que não se anulam, sigilo nos logs e limite por endereço
 * sem diferenciar maiúsculas).
 *
 * <p>Cada teste usa endereços próprios: o limite de 3 e-mails por hora pode guardar estado entre
 * os testes do mesmo contexto.
 */
@ExtendWith(OutputCaptureExtension.class)
class PasswordResetControllerIT extends IntegrationTest {

    private static final String APP_URL = "https://porganization.test";
    private static final String LINK_INVALIDO = "Link inválido ou expirado.";
    private static final Pattern LINK_REDEFINICAO = Pattern.compile(
            Pattern.quote(APP_URL) + "/redefinir-senha\\?token=([^\"'<>\\s&]+)");

    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);
    private static final AtomicInteger EMAIL_SEQ = new AtomicInteger(1);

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
        registry.add("APP_URL", () -> APP_URL);
    }

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EmailTokenService emailTokenService;

    @Autowired
    private ObjectMapper objectMapper;

    private final List<UUID> usuariosCriados = new ArrayList<>();

    @BeforeEach
    void limparAntes() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
    }

    @AfterEach
    void limparDepois() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        // refresh_tokens e email_tokens saem junto (on delete cascade)
        for (UUID id : usuariosCriados) {
            jdbc.update("delete from app_users where id = ?", id);
        }
        usuariosCriados.clear();
    }

    // V04 T1 (CA1)
    @Test
    void forgotResponde202ComMesmoCorpoParaCadastradoENaoCadastradoESoOCadastradoRecebeLink() throws Exception {
        AppUser pedro = criarUsuario("pedro-ca1@x.com", "senha1234", true);

        MvcResult cadastrado = forgot("pedro-ca1@x.com");
        MvcResult naoCadastrado = forgot("ninguem-ca1@x.com");

        assertThat(cadastrado.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .as("o corpo do 202 deve ser idêntico para e-mail cadastrado e não cadastrado")
                .isEqualTo(naoCadastrado.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(cadastrado.getResponse().getContentType())
                .isEqualTo(naoCadastrado.getResponse().getContentType());

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        assertThat(recebidas).as("só o e-mail cadastrado recebe mensagem").hasSize(1);
        assertThat(recebidas[0].getAllRecipients()).hasSize(1);
        assertThat(recebidas[0].getAllRecipients()[0].toString()).isEqualToIgnoringCase("pedro-ca1@x.com");

        String corpo = extrairCorpo(recebidas[0]);
        assertThat(corpo).contains(APP_URL + "/redefinir-senha?token=");
        String token = extrairToken(corpo);

        // O pedido vira um email_token RESET_PASSWORD livre; o banco guarda só o SHA-256 do token
        List<Map<String, Object>> tokens = jdbc.queryForList(
                "select purpose, token_hash, used_at from email_tokens where user_id = ?", pedro.getId());
        assertThat(tokens).hasSize(1);
        assertThat(tokens.get(0).get("purpose")).isEqualTo(EmailToken.RESET_PASSWORD);
        assertThat(tokens.get(0).get("used_at")).isNull();
        assertThat((String) tokens.get(0).get("token_hash"))
                .doesNotContain(token)
                .isIn(sha256Variantes(token));
    }

    // V04 T2 (CA2)
    @Test
    void resetComTokenValidoESenhaForteResponde204ELoginSoFuncionaComASenhaNova() throws Exception {
        AppUser pedro = criarUsuario("pedro-ca2@x.com", "senha1234", true);
        forgot("pedro-ca2@x.com");
        String token = unicoTokenRecebidoPor("pedro-ca2@x.com");

        MvcResult result = reset(token, "novaSenha99")
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).isEmpty();

        assertThat(login("pedro-ca2@x.com", "novaSenha99"))
                .as("login com a senha nova").isEqualTo(200);
        mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "pedro-ca2@x.com", "password", "senha1234"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        // Novo hash em bcrypt e o token marcado como usado
        String hash = hashDaSenha(pedro.getId());
        assertThat(hash).startsWith("$2").doesNotContain("novaSenha99");
        assertThat(passwordEncoder.matches("novaSenha99", hash)).isTrue();
        assertThat(passwordEncoder.matches("senha1234", hash)).isFalse();
        assertThat(jdbc.queryForList("select used_at from email_tokens where user_id = ? and purpose = ?",
                pedro.getId(), EmailToken.RESET_PASSWORD))
                .hasSize(1)
                .allSatisfy(linha -> assertThat(linha.get("used_at")).isNotNull());
    }

    // V04 T3 (CA3): todos os refresh tokens do usuário deixam de renovar; os de outro usuário continuam
    @Test
    void resetRevogaTodosOsRefreshTokensDoUsuarioEMantemAConfirmacaoQueJaExistia() throws Exception {
        Instant confirmadoEm = Instant.parse("2026-11-01T10:00:00Z");
        AppUser pedro = criarUsuario("pedro-ca3@x.com", "senha1234", confirmadoEm);
        criarUsuario("outra-ca3@x.com", "senha1234", true);

        String sessaoA = refreshTokenDoLogin("pedro-ca3@x.com", "senha1234");
        String sessaoB = refreshTokenDoLogin("pedro-ca3@x.com", "senha1234");
        String sessaoDeOutroUsuario = refreshTokenDoLogin("outra-ca3@x.com", "senha1234");

        forgot("pedro-ca3@x.com");
        reset(unicoTokenRecebidoPor("pedro-ca3@x.com"), "novaSenha99").andExpect(status().isNoContent());

        assertThat(refresh(sessaoA)).as("refresh da sessão A depois do reset").isEqualTo(401);
        assertThat(refresh(sessaoB)).as("refresh da sessão B depois do reset").isEqualTo(401);
        assertThat(refresh(sessaoDeOutroUsuario))
                .as("o reset só revoga as sessões do próprio usuário").isEqualTo(200);

        // "confirma o e-mail se ainda não estava": quem já era confirmado mantém a data original
        assertThat(emailConfirmadoEm(pedro.getId())).isEqualTo(confirmadoEm);
    }

    // V04 T3 (CA3): usuário que não estava confirmado fica confirmado depois do reset
    @Test
    void resetDeUsuarioNaoConfirmadoPreencheEmailConfirmedAtELiberaOLogin() throws Exception {
        AppUser semConfirmacao = criarUsuario("nao-confirmado-ca3@x.com", "senha1234", false);

        forgot("nao-confirmado-ca3@x.com");
        String token = unicoTokenRecebidoPor("nao-confirmado-ca3@x.com");
        reset(token, "novaSenha99").andExpect(status().isNoContent());

        assertThat(emailConfirmadoEm(semConfirmacao.getId()))
                .as("email_confirmed_at preenchido pelo reset")
                .isNotNull();
        assertThat(login("nao-confirmado-ca3@x.com", "novaSenha99"))
                .as("login com a senha nova não pode mais dar 403 email_not_confirmed")
                .isEqualTo(200);
    }

    // V04 T4 (CA4): token já usado
    @Test
    void tokenJaUsadoResponde400LinkInvalidoENaoTrocaASenhaDeNovo() throws Exception {
        AppUser pedro = criarUsuario("usado-ca4@x.com", "senha1234", true);
        forgot("usado-ca4@x.com");
        String token = unicoTokenRecebidoPor("usado-ca4@x.com");

        reset(token, "novaSenha99").andExpect(status().isNoContent());
        esperarLinkInvalido(reset(token, "outraSenha77"));

        String hash = hashDaSenha(pedro.getId());
        assertThat(passwordEncoder.matches("novaSenha99", hash)).isTrue();
        assertThat(passwordEncoder.matches("outraSenha77", hash)).isFalse();
    }

    // V04 T4 (CA4): token expirado (relógio 61 min depois do pedido)
    @Test
    void tokenUsadoMaisDeUmaHoraDepoisDoPedidoResponde400LinkInvalido() throws Exception {
        Instant pedidoEm = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        AppUser pedro = criarUsuario("expirado-ca4@x.com", "senha1234", true);

        clock.setInstant(pedidoEm);
        forgot("expirado-ca4@x.com");
        String token = unicoTokenRecebidoPor("expirado-ca4@x.com");

        clock.setInstant(pedidoEm.plus(Duration.ofMinutes(61)));
        esperarLinkInvalido(reset(token, "novaSenha99"));

        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId())))
                .as("a senha não muda com token expirado").isTrue();
    }

    // V04 T4 (CA4), borda: o link vale 1 h, então aos 59 min ainda funciona
    @Test
    void tokenAindaValeAos59MinutosDoPedido() throws Exception {
        Instant pedidoEm = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        AppUser pedro = criarUsuario("borda-ca4@x.com", "senha1234", true);

        clock.setInstant(pedidoEm);
        forgot("borda-ca4@x.com");
        String token = unicoTokenRecebidoPor("borda-ca4@x.com");

        clock.setInstant(pedidoEm.plus(Duration.ofMinutes(59)));
        reset(token, "novaSenha99").andExpect(status().isNoContent());
        assertThat(passwordEncoder.matches("novaSenha99", hashDaSenha(pedro.getId()))).isTrue();
    }

    // V04 T4 (CA4): token inventado
    @Test
    void tokenInventadoResponde400LinkInvalido() throws Exception {
        esperarLinkInvalido(reset("inventado", "novaSenha99"));
    }

    // V04 T4 (CA4): o link de confirmação de e-mail (CONFIRM_EMAIL) não serve como link de redefinição
    @Test
    void tokenDeConfirmacaoDeEmailNaoRedefineASenha() throws Exception {
        AppUser pedro = criarUsuario("proposito-ca4@x.com", "senha1234", false);
        String tokenDeConfirmacao = emailTokenService.issueConfirmToken(pedro.getId()).token();

        esperarLinkInvalido(reset(tokenDeConfirmacao, "novaSenha99"));

        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId()))).isTrue();
        assertThat(emailConfirmadoEm(pedro.getId())).isNull();
    }

    // V04 T4 (CA4): um forgot concluído depois de outro invalida o link anterior; só o último funciona
    @Test
    void tokenDoPrimeiroDeDoisPedidosResponde400ESoOUltimoFunciona() throws Exception {
        AppUser pedro = criarUsuario("dois-pedidos-ca4@x.com", "senha1234", true);

        forgot("dois-pedidos-ca4@x.com");
        String primeiro = unicoTokenRecebidoPor("dois-pedidos-ca4@x.com");
        smtp.purgeEmailFromAllMailboxes();

        forgot("dois-pedidos-ca4@x.com");
        String segundo = unicoTokenRecebidoPor("dois-pedidos-ca4@x.com");
        assertThat(segundo).isNotEqualTo(primeiro);

        esperarLinkInvalido(reset(primeiro, "novaSenha99"));
        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId()))).isTrue();

        reset(segundo, "outraSenha77").andExpect(status().isNoContent());
        assertThat(passwordEncoder.matches("outraSenha77", hashDaSenha(pedro.getId()))).isTrue();
    }

    // V04 T4 (CA4): senha fraca (mesma regra do cadastro) responde 400 indicando o campo e não gasta o link
    @ParameterizedTest
    @ValueSource(strings = {"curta1", "abcdefgh", "12345678", ""})
    void senhaFracaResponde400IndicandoOCampoPasswordSemGastarOLink(String senhaFraca) throws Exception {
        String email = "fraca-" + EMAIL_SEQ.getAndIncrement() + "-ca4@x.com";
        AppUser pedro = criarUsuario(email, "senha1234", true);
        forgot(email);
        String token = unicoTokenRecebidoPor(email);

        MvcResult result = reset(token, senhaFraca)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")))
                .andReturn();
        assertMensagemDoCampoEmPortugues(result, "password");
        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId()))).isTrue();

        // Erro de validação não tem efeito colateral: o mesmo link ainda redefine com uma senha forte
        reset(token, "novaSenha99").andExpect(status().isNoContent());
    }

    // V04 T4 (CA4) + lição da V02: acima de 72 bytes em UTF-8 é 400 no campo password, não 500
    @Test
    void senhaAcimaDe72BytesUtf8Responde400NoCampoPassword() throws Exception {
        String senha75Bytes = "á".repeat(37) + "1";
        assertThat(senha75Bytes.length()).isEqualTo(38);
        assertThat(senha75Bytes.getBytes(StandardCharsets.UTF_8)).hasSize(75);

        AppUser pedro = criarUsuario("utf8-longa-ca4@x.com", "senha1234", true);
        forgot("utf8-longa-ca4@x.com");
        String token = unicoTokenRecebidoPor("utf8-longa-ca4@x.com");

        MvcResult result = reset(token, senha75Bytes)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requisição inválida"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")))
                .andReturn();
        assertMensagemDoCampoEmPortugues(result, "password");
        assertThat(passwordEncoder.matches("senha1234", hashDaSenha(pedro.getId()))).isTrue();
    }

    // V04 T4 (CA4) + lição da V02, borda: exatamente 72 bytes em UTF-8 é aceita
    @Test
    void senhaDeExatamente72BytesUtf8EAceita() throws Exception {
        String senha72Bytes = "á".repeat(35) + "a1";
        assertThat(senha72Bytes.getBytes(StandardCharsets.UTF_8)).hasSize(72);

        AppUser pedro = criarUsuario("utf8-72-ca4@x.com", "senha1234", true);
        forgot("utf8-72-ca4@x.com");
        String token = unicoTokenRecebidoPor("utf8-72-ca4@x.com");

        reset(token, senha72Bytes).andExpect(status().isNoContent());
        assertThat(passwordEncoder.matches(senha72Bytes, hashDaSenha(pedro.getId()))).isTrue();
        assertThat(login("utf8-72-ca4@x.com", senha72Bytes)).isEqualTo(200);
    }

    // V04 (CA4, token de uso único) + lição da V02: resets simultâneos com o mesmo token aceitam exatamente um
    @Test
    void resetsSimultaneosComOMesmoTokenAceitamExatamenteUm() throws Exception {
        int rodadas = 3;
        int chamadas = 8;
        record Resposta(int indice, int status, String contentType, String body) {
        }

        ExecutorService pool = Executors.newFixedThreadPool(chamadas);
        try {
            for (int rodada = 0; rodada < rodadas; rodada++) {
                String email = "reset-concorrente-" + rodada + "@x.com";
                AppUser usuario = criarUsuario(email, "senha1234", true);
                smtp.purgeEmailFromAllMailboxes();
                forgot(email);
                String token = unicoTokenRecebidoPor(email);

                CountDownLatch prontas = new CountDownLatch(chamadas);
                CountDownLatch largada = new CountDownLatch(1);
                List<Future<Resposta>> futuros = new ArrayList<>();
                for (int i = 0; i < chamadas; i++) {
                    int indice = i;
                    String payload = json(Map.of("token", token, "password", senhaDaChamada(indice)));
                    futuros.add(pool.submit(() -> {
                        prontas.countDown();
                        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
                        MvcResult r = mockMvc.perform(post("/api/auth/reset")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn();
                        return new Resposta(indice, r.getResponse().getStatus(), r.getResponse().getContentType(),
                                r.getResponse().getContentAsString(StandardCharsets.UTF_8));
                    }));
                }
                assertThat(prontas.await(5, TimeUnit.SECONDS)).isTrue();
                largada.countDown();

                List<Resposta> respostas = new ArrayList<>();
                for (Future<Resposta> futuro : futuros) {
                    respostas.add(futuro.get(30, TimeUnit.SECONDS));
                }
                List<Integer> statusObtidos = respostas.stream().map(Resposta::status).toList();

                List<Resposta> sucessos = respostas.stream().filter(r -> r.status() == 204).toList();
                assertThat(sucessos)
                        .as("rodada %d: exatamente 1 reset responde 204 (status obtidos: %s)", rodada, statusObtidos)
                        .hasSize(1);
                assertThat(respostas.stream().filter(r -> r.status() != 204).toList())
                        .as("rodada %d: as outras %d chamadas respondem 400 '%s'", rodada, chamadas - 1, LINK_INVALIDO)
                        .hasSize(chamadas - 1)
                        .allSatisfy(recusa -> {
                            assertThat(recusa.status()).isEqualTo(400);
                            assertThat(recusa.contentType()).isNotNull()
                                    .contains(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            assertThat(recusa.body()).contains(LINK_INVALIDO);
                        });

                // A senha gravada é a de quem ganhou; nenhuma chamada recusada sobrescreveu o hash
                String hash = hashDaSenha(usuario.getId());
                int vencedora = sucessos.getFirst().indice();
                for (int i = 0; i < chamadas; i++) {
                    assertThat(passwordEncoder.matches(senhaDaChamada(i), hash))
                            .as("rodada %d: a senha da chamada %d (vencedora: %d) é a gravada?", rodada, i, vencedora)
                            .isEqualTo(i == vencedora);
                }
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    // V04 (CA1/CA4) + lição da V02: forgots simultâneos (duplo clique, duas abas) não podem invalidar
    // uns aos outros; ao menos um dos links recebidos precisa redefinir a senha
    @Test
    void forgotsSimultaneosParaOMesmoEmailDeixamAoMenosUmLinkRecebidoQueFunciona() throws Exception {
        int rodadas = 5;
        int chamadas = 2;
        SoftAssertions porRodada = new SoftAssertions();

        ExecutorService pool = Executors.newFixedThreadPool(chamadas);
        try {
            for (int rodada = 0; rodada < rodadas; rodada++) {
                String email = "forgot-concorrente-" + rodada + "@x.com";
                AppUser usuario = criarUsuario(email, "senha1234", true);
                smtp.purgeEmailFromAllMailboxes();
                String payload = json(Map.of("email", email));

                CountDownLatch prontas = new CountDownLatch(chamadas);
                CountDownLatch largada = new CountDownLatch(1);
                List<Future<Integer>> futuros = new ArrayList<>();
                for (int i = 0; i < chamadas; i++) {
                    futuros.add(pool.submit(() -> {
                        prontas.countDown();
                        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
                        return mockMvc.perform(post("/api/auth/forgot")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    }));
                }
                assertThat(prontas.await(5, TimeUnit.SECONDS)).isTrue();
                largada.countDown();

                List<Integer> statusForgot = new ArrayList<>();
                for (Future<Integer> futuro : futuros) {
                    statusForgot.add(futuro.get(30, TimeUnit.SECONDS));
                }
                assertThat(statusForgot).as("rodada %d: todos os forgots respondem 202", rodada).containsOnly(202);

                List<String> tokensRecebidos = tokensRecebidosPor(email);
                assertThat(tokensRecebidos)
                        .as("rodada %d: ao menos um e-mail com link de redefinição", rodada)
                        .isNotEmpty();

                // A pessoa clica nos links recebidos, um por vez, até um funcionar
                List<Integer> statusReset = new ArrayList<>();
                for (String token : tokensRecebidos) {
                    int s = reset(token, "novaSenha99").andReturn().getResponse().getStatus();
                    statusReset.add(s);
                    if (s == 204) {
                        break;
                    }
                }
                porRodada.assertThat(statusReset)
                        .as("rodada %d: ao menos um dos %d links recebidos redefine com 204 (status, na ordem: %s)",
                                rodada, tokensRecebidos.size(), statusReset)
                        .contains(204);
                porRodada.assertThat(passwordEncoder.matches("novaSenha99", hashDaSenha(usuario.getId())))
                        .as("rodada %d: senha redefinida por um dos links", rodada)
                        .isTrue();
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
        porRodada.assertAll();
    }

    // V04 T5 (CA5)
    @Test
    void quartoForgotNaMesmaHoraResponde202ComOMesmoCorpoESemEnviarEmail() throws Exception {
        criarUsuario("pedro-ca5@x.com", "senha1234", true);
        String corpoNaoCadastrado = forgot("ninguem-ca5@x.com").getResponse().getContentAsString(StandardCharsets.UTF_8);

        for (int i = 1; i <= 3; i++) {
            forgot("pedro-ca5@x.com");
        }
        List<String> tokensDosTresPrimeiros = tokensRecebidosPor("pedro-ca5@x.com");
        assertThat(tokensDosTresPrimeiros).as("os 3 primeiros pedidos enviam e-mail").hasSize(3);

        MvcResult quarto = forgot("pedro-ca5@x.com");
        assertThat(quarto.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .as("o 4º pedido responde como qualquer outro (sem revelar o limite nem a conta)")
                .isEqualTo(corpoNaoCadastrado);
        assertThat(smtp.getReceivedMessages()).as("o 4º pedido não envia e-mail").hasSize(3);

        // Acima do limite o pedido não tem efeito: o último link recebido continua valendo
        reset(tokensDosTresPrimeiros.getLast(), "novaSenha99").andExpect(status().isNoContent());
    }

    // V04 (CA5) + lição: o limite conta por endereço sem diferenciar maiúsculas
    @Test
    void limiteDeTresEmailsPorHoraContaOEnderecoSemDiferenciarMaiusculas() throws Exception {
        criarUsuario("caso-ca5@x.com", "senha1234", true);

        forgot("Caso-CA5@x.com");
        forgot("CASO-ca5@X.COM");
        forgot("caso-ca5@x.com");
        assertThat(smtp.getReceivedMessages())
                .as("o forgot acha a conta sem diferenciar maiúsculas e envia os 3 primeiros")
                .hasSize(3);

        forgot("cAsO-Ca5@x.com");
        assertThat(smtp.getReceivedMessages())
                .as("o 4º pedido para o mesmo endereço, com outra caixa, não envia e-mail")
                .hasSize(3);
    }

    // V04 (CA5): "na mesma hora": passada 1 h do primeiro pedido, volta a enviar
    @Test
    void limiteDeForgotLiberaDepoisDeUmaHora() throws Exception {
        Instant inicio = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        criarUsuario("janela-ca5@x.com", "senha1234", true);

        clock.setInstant(inicio);
        for (int i = 1; i <= 4; i++) {
            forgot("janela-ca5@x.com");
        }
        assertThat(smtp.getReceivedMessages()).hasSize(3);

        clock.setInstant(inicio.plus(Duration.ofMinutes(61)));
        forgot("janela-ca5@x.com");
        assertThat(smtp.getReceivedMessages()).as("uma hora depois o pedido volta a enviar").hasSize(4);
    }

    // V04 + lição da V02/V03: o token do link e as senhas não aparecem nos logs
    @Test
    void tokenESenhasNaoAparecemNosLogs(CapturedOutput output) throws Exception {
        criarUsuario("sigilo-v04@x.com", "senha1234", true);
        forgot("sigilo-v04@x.com");
        forgot("ninguem-sigilo-v04@x.com");
        String token = unicoTokenRecebidoPor("sigilo-v04@x.com");

        String senhaFraca = "Xy9curt";
        String senhaForte = "SenhaNovaSecreta42";
        String senhaRecusada = "OutraSenhaRecusada88";
        reset(token, senhaFraca).andExpect(status().isBadRequest());
        reset(token, senhaForte).andExpect(status().isNoContent());
        esperarLinkInvalido(reset(token, senhaRecusada));
        esperarLinkInvalido(reset("inventado-sigilo-v04", senhaRecusada));

        assertThat(output.getAll())
                .as("o token do link não pode aparecer nos logs")
                .doesNotContain(token)
                .as("as senhas não podem aparecer nos logs")
                .doesNotContain(senhaFraca)
                .doesNotContain(senhaForte)
                .doesNotContain(senhaRecusada);
    }

    // Revisão da V04, achado 1 (bloqueante): 'ſ' (U+017F) e 'ı' (U+0131) já são minúsculas em Java,
    // mas o upper() do Postgres os leva a 'S' e 'I'. Variantes assim não podem multiplicar o limite
    // de 3 e-mails por hora do endereço real.
    @Test
    void variantesUnicodeDoEnderecoNaoMultiplicamOLimiteDeTresEmailsPorHora() throws Exception {
        String real = "pedro.silva@x.com";
        List<String> enderecos = List.of(real, "pedro.ſilva@x.com", "pedro.sılva@x.com", "pedro.ſılva@x.com");
        for (String variante : enderecos.subList(1, enderecos.size())) {
            assertVarianteColideSoNoUpperDoPostgres(variante, real);
        }
        criarUsuario(real, "senha1234", true);
        String corpoReferencia = forgot("ninguem-unicode@x.com").getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        // 4 pedidos para cada forma do endereço, intercalados
        for (int rodada = 1; rodada <= 4; rodada++) {
            for (String endereco : enderecos) {
                assertThat(forgot(endereco).getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .as("rodada %d, %s: 202 com o mesmo corpo", rodada, endereco)
                        .isEqualTo(corpoReferencia);
            }
        }

        MimeMessage[] recebidas = smtp.getReceivedMessages();
        for (MimeMessage recebida : recebidas) {
            assertThat(recebida.getAllRecipients())
                    .as("nenhum e-mail vai para um endereço que não seja o cadastrado")
                    .extracting(a -> ((InternetAddress) a).getAddress())
                    .containsExactly(real);
        }
        assertThat(recebidas)
                .as("16 pedidos para formas do mesmo endereço: no máximo 3 e-mails por hora no endereço real")
                .hasSize(3);
    }

    // Revisão da V04, achado 2: quem esqueceu a senha costuma ter errado o login antes; o reset
    // precisa liberar o bloqueio por e-mail da V03 para o login com a senha nova funcionar (CA2)
    @Test
    void resetLiberaOLoginBloqueadoPorTentativasErradas() throws Exception {
        String email = "bloqueado-revisao-v04@x.com";
        criarUsuario(email, "senha1234", true);
        for (int i = 1; i <= 5; i++) {
            assertThat(login(email, "senhaErrada" + i)).as("tentativa errada %d", i).isEqualTo(401);
        }
        assertThat(login(email, "senha1234"))
                .as("premissa: depois de 5 falhas o e-mail fica bloqueado, mesmo com a senha certa")
                .isEqualTo(429);

        forgot(email);
        reset(unicoTokenRecebidoPor(email), "novaSenha99").andExpect(status().isNoContent());

        assertThat(login(email, "novaSenha99"))
                .as("login com a senha nova logo depois do reset (sem 429)")
                .isEqualTo(200);
    }

    // Revisão da V04, achado 6: depois de um reset 204, nenhum outro link de redefinição livre do
    // usuário pode valer. O segundo link é gravado direto no banco com o mesmo created_at do primeiro
    // (o empate que o forgot não desfaz); o reset começa por ele para provar que ele valia.
    @Test
    void resetInvalidaOsOutrosLinksDeRedefinicaoLivresDoUsuario() throws Exception {
        String email = "dois-links-revisao-v04@x.com";
        AppUser pedro = criarUsuario(email, "senha1234", true);
        forgot(email);
        String linkDoEmail = unicoTokenRecebidoPor(email);

        String linkGravado = "segundo-link-livre-revisao-v04";
        int inseridos = jdbc.update("""
                insert into email_tokens (id, user_id, purpose, token_hash, expires_at, created_at)
                select ?, user_id, purpose, ?, expires_at, created_at
                from email_tokens where user_id = ? and purpose = ?""",
                UUID.randomUUID(), sha256Hex(linkGravado), pedro.getId(), EmailToken.RESET_PASSWORD);
        assertThat(inseridos).isEqualTo(1);

        reset(linkGravado, "novaSenha99").andExpect(status().isNoContent());
        esperarLinkInvalido(reset(linkDoEmail, "outraSenha77"));

        assertThat(passwordEncoder.matches("novaSenha99", hashDaSenha(pedro.getId())))
                .as("o link que sobrou não troca a senha de novo")
                .isTrue();
    }

    // ---------------------------------------------------------------- apoio

    // Premissa dos testes de variantes: o banco junta as duas formas no upper(), mas não no lower()
    // (o índice app_users_email_lower_uk) nem no toLowerCase(Locale.ROOT) do Java
    private void assertVarianteColideSoNoUpperDoPostgres(String variante, String real) {
        assertThat(variante.toLowerCase(java.util.Locale.ROOT)).isNotEqualTo(real);
        assertThat(jdbc.queryForObject("select upper(cast(? as text)) = upper(cast(? as text))",
                Boolean.class, variante, real))
                .as("premissa: upper('%s') = upper('%s') no Postgres", variante, real)
                .isTrue();
        assertThat(jdbc.queryForObject("select lower(cast(? as text)) = lower(cast(? as text))",
                Boolean.class, variante, real))
                .as("premissa: lower('%s') <> lower('%s') no Postgres", variante, real)
                .isFalse();
    }

    private AppUser criarUsuario(String email, String senha, boolean confirmado) {
        return criarUsuario(email, senha, confirmado ? clock.instant() : null);
    }

    private AppUser criarUsuario(String email, String senha, Instant confirmadoEm) {
        AppUser user = new AppUser(UUID.randomUUID(), email, passwordEncoder.encode(senha), clock.instant());
        if (confirmadoEm != null) {
            user.confirmEmail(confirmadoEm);
        }
        appUserRepository.saveAndFlush(user);
        usuariosCriados.add(user.getId());
        return user;
    }

    private MvcResult forgot(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email))))
                .andExpect(status().isAccepted())
                .andReturn();
    }

    private ResultActions reset(String token, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", token, "password", password))));
    }

    private static void esperarLinkInvalido(ResultActions resposta) throws Exception {
        resposta.andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(containsString(LINK_INVALIDO)));
    }

    private int login(String email, String senha) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", senha))))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private String refreshTokenDoLogin(String email, String senha) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", senha))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.refreshToken");
    }

    private int refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh")
                        .with(ipUnico())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", refreshToken))))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    // O limitador de login da V03 conta falhas por IP; cada chamada sai de um IP diferente
    private static org.springframework.test.web.servlet.request.RequestPostProcessor ipUnico() {
        String ip = "10.98.0." + IP_SEQ.getAndIncrement();
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private String hashDaSenha(UUID userId) {
        return jdbc.queryForObject("select password_hash from app_users where id = ?", String.class, userId);
    }

    private Instant emailConfirmadoEm(UUID userId) {
        OffsetDateTime valor = jdbc.queryForObject(
                "select email_confirmed_at from app_users where id = ?", OffsetDateTime.class, userId);
        return valor == null ? null : valor.toInstant();
    }

    private String unicoTokenRecebidoPor(String email) throws Exception {
        List<String> tokens = tokensRecebidosPor(email);
        assertThat(tokens).as("um e-mail de redefinição para %s", email).hasSize(1);
        return tokens.getFirst();
    }

    private List<String> tokensRecebidosPor(String email) throws Exception {
        List<String> tokens = new ArrayList<>();
        for (MimeMessage recebida : smtp.getReceivedMessages()) {
            if (recebida.getAllRecipients()[0].toString().equalsIgnoreCase(email)) {
                tokens.add(extrairToken(extrairCorpo(recebida)));
            }
        }
        return tokens;
    }

    private static String extrairToken(String corpo) {
        Matcher matcher = LINK_REDEFINICAO.matcher(corpo);
        assertThat(matcher.find())
                .as("corpo do e-mail deve conter o link %s/redefinir-senha?token=...", APP_URL)
                .isTrue();
        return matcher.group(1);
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
                if (part.getContent() instanceof String texto) {
                    sb.append(texto).append('\n');
                }
            }
            if (!sb.isEmpty()) {
                return sb.toString();
            }
        }
        return GreenMailUtil.getBody(message);
    }

    private void assertMensagemDoCampoEmPortugues(MvcResult result, String campo) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> mensagens = new ArrayList<>();
        for (JsonNode erro : root.path("errors")) {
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

    private static String senhaDaChamada(int indice) {
        return "novaSenha" + indice + "x";
    }

    private String json(Map<String, String> campos) throws Exception {
        return objectMapper.writeValueAsString(campos);
    }

    // Mesmo formato do EmailTokenService: SHA-256 em hex minúsculo
    private static String sha256Hex(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private static Set<String> sha256Variantes(String raw) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
        return Set.of(
                HexFormat.of().formatHex(digest),
                HexFormat.of().withUpperCase().formatHex(digest),
                Base64.getEncoder().encodeToString(digest),
                Base64.getUrlEncoder().withoutPadding().encodeToString(digest));
    }
}
