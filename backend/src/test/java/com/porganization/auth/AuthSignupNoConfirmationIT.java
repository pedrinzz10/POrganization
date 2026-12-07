package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.porganization.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

/**
 * V02 T6 (CA6): com porganization.auth.require-email-confirmation=false (perfil dev),
 * o cadastro já nasce confirmado e não envia e-mail.
 */
class AuthSignupNoConfirmationIT extends IntegrationTest {

    private static final String EMAIL_DEV = "dev-sem-confirmacao@x.com";

    @RegisterExtension
    static final GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP);

    @DynamicPropertySource
    static void semConfirmacaoDeEmail(DynamicPropertyRegistry registry) {
        registry.add("porganization.auth.require-email-confirmation", () -> "false");
        registry.add("MAIL_HOST", () -> "localhost");
        registry.add("MAIL_PORT", () -> ServerSetupTest.SMTP.getPort());
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "false");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
        registry.add("MAIL_FROM", () -> "POrganization <avisos@porganization.test>");
        registry.add("APP_URL", () -> "https://porganization.test");
    }

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void limparAntes() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        jdbc.update("delete from app_users where lower(email) = ?", EMAIL_DEV);
    }

    @AfterEach
    void limparDepois() throws Exception {
        smtp.purgeEmailFromAllMailboxes();
        jdbc.update("delete from app_users where lower(email) = ?", EMAIL_DEV);
    }

    // V02 T6 (CA6)
    @Test
    void signupCriaUsuarioJaConfirmadoESemEnviarEmail() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", EMAIL_DEV, "password", "senha1234"))))
                .andExpect(status().isAccepted());

        List<Map<String, Object>> linhas = jdbc.queryForList(
                "select id, password_hash, email_confirmed_at from app_users where lower(email) = ?",
                EMAIL_DEV);
        assertThat(linhas).hasSize(1);

        Map<String, Object> usuario = linhas.get(0);
        String hash = (String) usuario.get("password_hash");
        assertThat(hash).startsWith("$2").doesNotContain("senha1234");
        assertThat(passwordEncoder.matches("senha1234", hash)).isTrue();
        assertThat(usuario.get("email_confirmed_at")).isNotNull();

        UUID userId = (UUID) usuario.get("id");
        Integer tokensCriados = jdbc.queryForObject(
                "select count(*) from email_tokens where user_id = ?", Integer.class, userId);
        assertThat(tokensCriados).isZero();
        assertThat(smtp.getReceivedMessages()).isEmpty();
    }

    // V02 (CA6): application.yml exige confirmação por padrão e application-dev.yml desliga
    @Test
    void applicationYmlExigeConfirmacaoPorPadraoEPerfilDevDesliga() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getEnvironment().getProperty(
                                    "porganization.auth.require-email-confirmation", Boolean.class))
                            .as("porganization.auth.require-email-confirmation em application.yml")
                            .isTrue();
                });

        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=dev")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getEnvironment().getProperty(
                                    "porganization.auth.require-email-confirmation", Boolean.class))
                            .as("porganization.auth.require-email-confirmation em application-dev.yml")
                            .isFalse();
                });
    }
}
