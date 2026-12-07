package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.porganization.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * V03 T6 (CA6): limite de tentativas de login em memória — 5 falhas por e-mail ou 20 por IP
 * em janela de 15 minutos, com liberação ao expirar a janela.
 */
class LoginAttemptLimiterTest {

    private MutableClock clock;
    private LoginAttemptLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        clock.setInstant(Instant.parse("2026-12-06T12:00:00Z"));
        limiter = new LoginAttemptLimiter(clock);
    }

    // V03 T6 (CA6)
    @Test
    void bloqueiaSextaTentativaParaOMesmoEmailComRetryAfterPositivo() {
        String email = "pedro@x.com";
        String ip = "10.0.0.1";

        assertThat(limiter.retryAfter(email, ip)).isEmpty();

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure(email, ip);
            assertThat(limiter.retryAfter(email, ip))
                    .as("não deve bloquear antes da 5ª falha (falha %d)", i + 1)
                    .isEmpty();
        }

        limiter.recordFailure(email, ip);

        Optional<Duration> bloqueio = limiter.retryAfter(email, ip);
        assertThat(bloqueio).as("6ª tentativa para o mesmo e-mail deve ser bloqueada").isPresent();
        assertThat(bloqueio.get()).isGreaterThan(Duration.ZERO).isLessThanOrEqualTo(Duration.ofMinutes(15));

        // Outro e-mail em outro IP continua liberado
        assertThat(limiter.retryAfter("outro@x.com", "10.0.0.2")).isEmpty();
    }

    // V03 T6 (CA6)
    @Test
    void contaFalhasDoEmailSemDiferenciarMaiusculas() {
        limiter.recordFailure("pedro@x.com", "10.0.0.1");
        limiter.recordFailure("Pedro@X.com", "10.0.0.2");
        limiter.recordFailure("PEDRO@x.com", "10.0.0.3");
        limiter.recordFailure("pedro@X.COM", "10.0.0.4");
        limiter.recordFailure("PeDrO@x.CoM", "10.0.0.5");

        Optional<Duration> bloqueio = limiter.retryAfter("PEDRO@X.COM", "10.0.0.99");
        assertThat(bloqueio).isPresent();
        assertThat(bloqueio.get()).isGreaterThan(Duration.ZERO);
    }

    // V03 T6 (CA6)
    @Test
    void bloqueiaVigessimaPrimeiraTentativaDeEmailsDiferentesDoMesmoIp() {
        String ip = "192.168.1.10";

        for (int i = 1; i <= 19; i++) {
            limiter.recordFailure("user" + i + "@x.com", ip);
            assertThat(limiter.retryAfter("user" + (i + 1) + "@x.com", ip))
                    .as("não deve bloquear antes de 20 falhas no IP (falha %d)", i)
                    .isEmpty();
        }

        limiter.recordFailure("user20@x.com", ip);

        Optional<Duration> bloqueio = limiter.retryAfter("user21@x.com", ip);
        assertThat(bloqueio).as("21ª tentativa do mesmo IP deve ser bloqueada").isPresent();
        assertThat(bloqueio.get()).isGreaterThan(Duration.ZERO).isLessThanOrEqualTo(Duration.ofMinutes(15));

        // Outro IP continua liberado
        assertThat(limiter.retryAfter("user21@x.com", "192.168.1.11")).isEmpty();
    }

    // V03 T6 (CA6)
    @Test
    void liberaEmailEIpAposAvancar15Minutos() {
        String email = "pedro@x.com";
        String ipEmail = "10.0.0.1";
        String ipLote = "10.0.0.2";

        for (int i = 0; i < 5; i++) {
            limiter.recordFailure(email, ipEmail);
        }
        for (int i = 1; i <= 20; i++) {
            limiter.recordFailure("lote" + i + "@x.com", ipLote);
        }

        assertThat(limiter.retryAfter(email, ipEmail)).isPresent();
        assertThat(limiter.retryAfter("lote21@x.com", ipLote)).isPresent();

        clock.advance(Duration.ofMinutes(14));
        assertThat(limiter.retryAfter(email, ipEmail)).isPresent();
        assertThat(limiter.retryAfter("lote21@x.com", ipLote)).isPresent();

        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        assertThat(limiter.retryAfter(email, ipEmail)).isEmpty();
        assertThat(limiter.retryAfter("lote21@x.com", ipLote)).isEmpty();
    }

    // V03 T6 (CA6): "6ª falha seguida" — login com sucesso limpa as falhas anteriores do e-mail
    @Test
    void sucessoLimpaFalhasSeguidasDoEmail() {
        String email = "pedro@x.com";
        String ip = "10.0.0.1";

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure(email, ip);
        }
        limiter.recordSuccess(email, ip);

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure(email, ip);
        }
        assertThat(limiter.retryAfter(email, ip)).isEmpty();

        limiter.recordFailure(email, ip);
        assertThat(limiter.retryAfter(email, ip)).isPresent();
    }
}
