package com.porganization.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Limita tentativas de login em memória: 5 falhas por e-mail ou 20 por IP em uma janela de 15 min.
 */
@Component
public class LoginAttemptLimiter {

    public LoginAttemptLimiter(Clock clock) {
    }

    /** Se bloqueado, devolve o tempo de espera (Retry-After > 0); caso contrário, vazio. */
    public Optional<Duration> retryAfter(String email, String ip) {
        throw new UnsupportedOperationException("Não implementado");
    }

    /** Registra uma falha de login para o e-mail e o IP informados. */
    public void recordFailure(String email, String ip) {
        throw new UnsupportedOperationException("Não implementado");
    }

    /** Limpa as falhas acumuladas do e-mail após um login bem-sucedido. */
    public void recordSuccess(String email, String ip) {
        throw new UnsupportedOperationException("Não implementado");
    }
}
