package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.porganization.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * V03 (CA1..CA7): login, renovação com rotação e detecção de reuso por família, logout,
 * limite de tentativas e proteção contra vazamento de senha/tokens em logs.
 */
@ExtendWith(OutputCaptureExtension.class)
class AuthSessionControllerIT extends IntegrationTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final List<UUID> createdUsers = new ArrayList<>();

    @AfterEach
    void limparUsuarios() {
        for (UUID userId : createdUsers) {
            jdbc.update("delete from user_settings where user_id = ?", userId);
            jdbc.update("delete from app_users where id = ?", userId);
        }
        createdUsers.clear();
    }

    // V03 T1 (CA1)
    @Test
    void loginComEmailSemDiferenciarMaiusculasResponde200EAccessTokenFuncionaNoMe() throws Exception {
        AppUser user = criarUsuario("pedro@x.com", "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("Pedro@X.com", "senha1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshToken").isString())
                .andExpect(jsonPath("$.user.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.user.email").value("pedro@x.com"))
                .andReturn();

        String body = loginResult.getResponse().getContentAsString();
        String accessToken = JsonPath.read(body, "$.accessToken");
        String refreshToken = JsonPath.read(body, "$.refreshToken");
        assertThat(accessToken).isNotBlank();
        assertThat(refreshToken).isNotBlank();

        // Access token é aceito por GET /api/me com o mesmo userId
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("pedro@x.com"));

        // Apenas o SHA-256 do refresh token fica salvo no banco (nunca o valor em claro), com validade de 30 dias
        List<RefreshToken> tokens = refreshTokenRepository.findAll().stream()
                .filter(t -> t.getUserId().equals(user.getId()))
                .toList();
        assertThat(tokens).hasSize(1);
        RefreshToken salvo = tokens.getFirst();
        assertThat(salvo.getTokenHash())
                .doesNotContain(refreshToken)
                .isIn(sha256Variantes(refreshToken));
        assertThat(salvo.getRevokedAt()).isNull();
        assertThat(salvo.getReplacedBy()).isNull();
        assertThat(salvo.getExpiresAt())
                .isAfter(Instant.now().plus(Duration.ofDays(29)))
                .isBefore(Instant.now().plus(Duration.ofDays(31)));
    }

    // V03 T2 (CA2)
    @Test
    void senhaErradaEEmailInexistenteRespondemMesmo401InvalidCredentials() throws Exception {
        criarUsuario("pedro-ca2@x.com", "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        MvcResult senhaErrada = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("pedro-ca2@x.com", "senhaErrada")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        MvcResult emailInexistente = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ninguem@x.com", "senha1234")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        assertThat(senhaErrada.getResponse().getContentAsString())
                .isEqualTo(emailInexistente.getResponse().getContentAsString());
    }

    // V03 T2 (CA2)
    @Test
    void usuarioNaoConfirmadoComSenhaCertaResponde403EmailNotConfirmed() throws Exception {
        criarUsuario("nao-confirmado@x.com", "senha1234", false);
        RequestPostProcessor ip = ipUnico();

        mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("nao-confirmado@x.com", "senha1234")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("email_not_confirmed"));

        // Com senha errada não revela que a conta existe e não foi confirmada
        mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("nao-confirmado@x.com", "senhaErrada")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));
    }

    // V03 T3 (CA3)
    @Test
    void refreshValidoDevolveParNovoERevogaAnteriorEExpiradoOuInventadoResponde401() throws Exception {
        AppUser user = criarUsuario("refresh@x.com", "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        SessionTokens s1 = fazerLogin("refresh@x.com", "senha1234", ip);

        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(s1.refreshToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshToken").isString())
                .andReturn();

        String body = refreshResult.getResponse().getContentAsString();
        String accessToken2 = JsonPath.read(body, "$.accessToken");
        String r2 = JsonPath.read(body, "$.refreshToken");
        assertThat(r2).isNotBlank().isNotEqualTo(s1.refreshToken());

        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(user.getId().toString()));

        // O token anterior foi revogado apontando para o novo, na mesma família
        List<RefreshToken> tokens = refreshTokenRepository.findAll().stream()
                .filter(t -> t.getUserId().equals(user.getId()))
                .toList();
        assertThat(tokens).hasSize(2);
        RefreshToken antigo = tokens.stream()
                .filter(t -> sha256Variantes(s1.refreshToken()).contains(t.getTokenHash()))
                .findFirst().orElseThrow();
        RefreshToken novo = tokens.stream()
                .filter(t -> sha256Variantes(r2).contains(t.getTokenHash()))
                .findFirst().orElseThrow();
        assertThat(antigo.getFamilyId()).isEqualTo(novo.getFamilyId());
        assertThat(antigo.getRevokedAt()).isNotNull();
        assertThat(antigo.getReplacedBy()).isEqualTo(novo.getId());
        assertThat(novo.getRevokedAt()).isNull();
        assertThat(novo.getReplacedBy()).isNull();

        // Refresh com token expirado (relógio avançado 31 dias) -> 401
        clock.advance(Duration.ofDays(31));
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(r2)))
                .andExpect(status().isUnauthorized());

        // Refresh com token inventado -> 401
        clock.reset();
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson("inventado")))
                .andExpect(status().isUnauthorized());
    }

    // V03 T4 (CA4)
    @Test
    void reusarRefreshTokenJaTrocadoRevogaFamiliaInteiraSemAfetarOutraSessao() throws Exception {
        AppUser user = criarUsuario("familia@x.com", "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        SessionTokens sessaoA = fazerLogin("familia@x.com", "senha1234", ip);
        SessionTokens sessaoB = fazerLogin("familia@x.com", "senha1234", ip);

        // Em A: R1 -> R2
        MvcResult rotacaoA = mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoA.refreshToken())))
                .andExpect(status().isOk())
                .andReturn();
        String r2 = JsonPath.read(rotacaoA.getResponse().getContentAsString(), "$.refreshToken");

        // Reuso de R1 -> 401 e revoga a família A inteira
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoA.refreshToken())))
                .andExpect(status().isUnauthorized());

        // R2 (da família A) também deixou de funcionar
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(r2)))
                .andExpect(status().isUnauthorized());

        // Sessão B do mesmo usuário continua válida
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoB.refreshToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString());

        // No banco, a família A está toda revogada
        RefreshToken tokenA1 = refreshTokenRepository.findAll().stream()
                .filter(t -> t.getUserId().equals(user.getId())
                        && sha256Variantes(sessaoA.refreshToken()).contains(t.getTokenHash()))
                .findFirst().orElseThrow();
        List<RefreshToken> familiaA = refreshTokenRepository.findByFamilyId(tokenA1.getFamilyId());
        assertThat(familiaA).hasSize(2).allSatisfy(t -> assertThat(t.getRevokedAt()).isNotNull());
    }

    // V03 T5 (CA5)
    @Test
    void logoutResponde204EImpedeRenovacaoDaSessaoEDaFamilia() throws Exception {
        AppUser user = criarUsuario("logout@x.com", "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        SessionTokens sessaoA = fazerLogin("logout@x.com", "senha1234", ip);
        SessionTokens sessaoB = fazerLogin("logout@x.com", "senha1234", ip);

        mockMvc.perform(post("/api/auth/logout")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoA.refreshToken())))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoA.refreshToken())))
                .andExpect(status().isUnauthorized());

        // Outra sessão do mesmo usuário não foi afetada pelo logout de A
        mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(sessaoB.refreshToken())))
                .andExpect(status().isOk());

        RefreshToken tokenA = refreshTokenRepository.findAll().stream()
                .filter(t -> t.getUserId().equals(user.getId())
                        && sha256Variantes(sessaoA.refreshToken()).contains(t.getTokenHash()))
                .findFirst().orElseThrow();
        assertThat(refreshTokenRepository.findByFamilyId(tokenA.getFamilyId()))
                .allSatisfy(t -> assertThat(t.getRevokedAt()).isNotNull());
    }

    // V03 T7 (CA6)
    @Test
    void sextaTentativaAposCincoFalhasResponde429ComRetryAfterELiberaApos15Min() throws Exception {
        String email = "limite-" + UUID.randomUUID() + "@x.com";
        criarUsuario(email, "senha1234", true);
        RequestPostProcessor ip = ipUnico();
        clock.setInstant(Instant.now());

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .with(ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson(email, "senhaErrada" + i)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("invalid_credentials"));
        }

        // 6ª tentativa, mesmo com a senha certa -> 429 too_many_attempts com Retry-After
        MvcResult bloqueado = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, "senha1234")))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("too_many_attempts"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andReturn();

        String retryAfter = bloqueado.getResponse().getHeader(HttpHeaders.RETRY_AFTER);
        assertThat(Long.parseLong(retryAfter)).isPositive().isLessThanOrEqualTo(900L);

        // Passados 15 min, volta a aceitar
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, "senha1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString());
    }

    // V03 T8 (CA7)
    @Test
    void senhaETokensNaoAparecemNosLogsNemEmErroDeValidacao(CapturedOutput output) throws Exception {
        String email = "logs-" + UUID.randomUUID() + "@x.com";
        criarUsuario(email, "senha1234", true);
        RequestPostProcessor ip = ipUnico();

        // 1. Login válido
        SessionTokens s1 = fazerLogin(email, "senha1234", ip);

        // 2. Login com senha errada
        mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, "senhaErradaSegredo99")))
                .andExpect(status().isUnauthorized());

        // 3. Erro de validação levando senha no corpo
        MvcResult validacao = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("", "senhaValidacaoSegredo88")))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(validacao.getResponse().getContentAsString())
                .doesNotContain("senhaValidacaoSegredo88");

        // 4. Refresh
        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(s1.refreshToken())))
                .andExpect(status().isOk())
                .andReturn();
        String refreshBody = refreshResult.getResponse().getContentAsString();
        String accessToken2 = JsonPath.read(refreshBody, "$.accessToken");
        String refreshToken2 = JsonPath.read(refreshBody, "$.refreshToken");

        // 5. Logout
        mockMvc.perform(post("/api/auth/logout")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshToken2)))
                .andExpect(status().isNoContent());

        String logs = output.getAll();
        assertThat(logs)
                .doesNotContain("senha1234")
                .doesNotContain("senhaErradaSegredo99")
                .doesNotContain("senhaValidacaoSegredo88")
                .doesNotContain(s1.accessToken())
                .doesNotContain(s1.refreshToken())
                .doesNotContain(accessToken2)
                .doesNotContain(refreshToken2);
    }

    // Revisão V03 (bloqueante): renovação concorrente com o mesmo refresh token só pode aceitar 1
    @Test
    void renovacaoConcorrenteComMesmoRefreshTokenAceitaExatamenteUmaERespeitaFamilia() throws Exception {
        String email = "concorrente-" + UUID.randomUUID() + "@x.com";
        AppUser user = criarUsuario(email, "senha1234", true);
        RequestPostProcessor ip = ipUnico();
        int concorrencia = 8;
        int rodadas = 5;

        ExecutorService executor = Executors.newFixedThreadPool(concorrencia);
        try {
            for (int rodada = 1; rodada <= rodadas; rodada++) {
                SessionTokens sessao = fazerLogin(email, "senha1234", ip);
                Set<String> hashesIniciais = sha256Variantes(sessao.refreshToken());
                UUID familyId = refreshTokenRepository.findAll().stream()
                        .filter(t -> t.getUserId().equals(user.getId()) && hashesIniciais.contains(t.getTokenHash()))
                        .map(RefreshToken::getFamilyId)
                        .findFirst()
                        .orElseThrow();

                CountDownLatch prontas = new CountDownLatch(concorrencia);
                CountDownLatch largada = new CountDownLatch(1);
                List<Future<Integer>> futuros = new ArrayList<>();
                for (int i = 0; i < concorrencia; i++) {
                    futuros.add(executor.submit(() -> {
                        prontas.countDown();
                        largada.await(10, TimeUnit.SECONDS);
                        return mockMvc.perform(post("/api/auth/refresh")
                                        .with(ip)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(refreshJson(sessao.refreshToken())))
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    }));
                }

                assertThat(prontas.await(10, TimeUnit.SECONDS)).isTrue();
                largada.countDown();

                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> futuro : futuros) {
                    statuses.add(futuro.get(15, TimeUnit.SECONDS));
                }

                long qtd200 = statuses.stream().filter(s -> s == 200).count();
                long qtd401 = statuses.stream().filter(s -> s == 401).count();
                assertThat(qtd200)
                        .as("rodada %d: exatamente 1 renovação concorrente deve responder 200 (status=%s)", rodada, statuses)
                        .isEqualTo(1L);
                assertThat(qtd401)
                        .as("rodada %d: as demais %d renovações concorrentes devem responder 401 (status=%s)",
                                rodada, concorrencia - 1, statuses)
                        .isEqualTo(concorrencia - 1L);

                long ativosNaFamilia = refreshTokenRepository.findByFamilyId(familyId).stream()
                        .filter(t -> t.getRevokedAt() == null)
                        .count();
                assertThat(ativosNaFamilia)
                        .as("rodada %d: no máximo 1 refresh token não revogado na família", rodada)
                        .isLessThanOrEqualTo(1L);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    // Revisão V03 (menor, V11): usuário confirmado com password_hash vazio não pode logar nem emitir WARN do BCrypt
    @Test
    void usuarioComPasswordHashVazioRespondeMesmo401SemLogarEmptyEncodedPassword(CapturedOutput output)
            throws Exception {
        String emailSemSenha = "sem-senha-" + UUID.randomUUID() + "@x.com";
        UUID userId = UUID.randomUUID();
        Instant now = clock.instant();
        AppUser semSenha = new AppUser(userId, emailSemSenha, "", now);
        semSenha.confirmEmail(now);
        appUserRepository.save(semSenha);
        createdUsers.add(userId);
        RequestPostProcessor ip = ipUnico();

        MvcResult respostaSemSenha = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(emailSemSenha, "qualquerSenha123")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        MvcResult respostaInexistente = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ninguem-v11-" + UUID.randomUUID() + "@x.com", "qualquerSenha123")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        assertThat(respostaSemSenha.getResponse().getContentAsString())
                .isEqualTo(respostaInexistente.getResponse().getContentAsString());
        assertThat(output.getAll())
                .as("BCryptPasswordEncoder não deve receber hash vazio nem logar aviso")
                .doesNotContain("Empty encoded password")
                .doesNotContain("Encoded password does not look like BCrypt");
    }

    private AppUser criarUsuario(String email, String rawPassword, boolean confirmed) {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        AppUser user = new AppUser(id, email, passwordEncoder.encode(rawPassword), now);
        if (confirmed) {
            user.confirmEmail(now);
        }
        appUserRepository.save(user);
        createdUsers.add(id);
        return user;
    }

    private SessionTokens fazerLogin(String email, String password, RequestPostProcessor ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        return new SessionTokens(
                JsonPath.read(body, "$.accessToken"),
                JsonPath.read(body, "$.refreshToken"));
    }

    private static RequestPostProcessor ipUnico() {
        String ip = "10.99.0." + IP_SEQ.getAndIncrement();
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static String loginJson(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String refreshJson(String refreshToken) {
        return "{\"refreshToken\":\"%s\"}".formatted(refreshToken);
    }

    private static Set<String> sha256Variantes(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            return Set.of(
                    HexFormat.of().formatHex(digest),
                    HexFormat.of().withUpperCase().formatHex(digest),
                    Base64.getEncoder().encodeToString(digest),
                    Base64.getUrlEncoder().withoutPadding().encodeToString(digest));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private record SessionTokens(String accessToken, String refreshToken) {
    }
}
