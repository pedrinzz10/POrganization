package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Revisão V03 (CA7): records que carregam senha ou tokens não podem expor segredos no toString().
 */
class AuthRecordsToStringTest {

    @Test
    void loginRequestNaoExpoeSenhaNoToString() {
        var req = new AuthSessionController.LoginRequest("pedro@x.com", "segredo-senha-123");

        assertThat(req.toString()).doesNotContain("segredo-senha-123");
    }

    @Test
    void refreshRequestNaoExpoeRefreshTokenNoToString() {
        var req = new AuthSessionController.RefreshRequest("segredo-refresh-req-456");

        assertThat(req.toString()).doesNotContain("segredo-refresh-req-456");
    }

    @Test
    void sessionNaoExpoeAccessNemRefreshTokenNoToString() {
        var session = new SessionService.Session(
                "segredo-access-789",
                900L,
                "segredo-refresh-012",
                new SessionService.User(UUID.randomUUID(), "pedro@x.com"));

        assertThat(session.toString())
                .doesNotContain("segredo-access-789")
                .doesNotContain("segredo-refresh-012");
    }

    @Test
    void issuedNaoExpoeTokenNoToString() {
        var issued = new RefreshTokenService.Issued(UUID.randomUUID(), "segredo-issued-345");

        assertThat(issued.toString()).doesNotContain("segredo-issued-345");
    }
}
