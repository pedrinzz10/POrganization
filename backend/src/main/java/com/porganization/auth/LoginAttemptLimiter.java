package com.porganization.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Limita tentativas de login em memória: 5 falhas por e-mail ou 20 por IP em uma janela de 15 min.
 * A janela começa na primeira falha; entradas expiradas são removidas para a memória não crescer.
 */
@Component
public class LoginAttemptLimiter {

    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_FAILURES_PER_EMAIL = 5;
    static final int MAX_FAILURES_PER_IP = 20;
    private static final Duration SWEEP_INTERVAL = Duration.ofMinutes(1);

    private record Window(Instant start, int failures) {
    }

    private final Clock clock;
    private final ConcurrentHashMap<String, Window> byEmail = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Window> byIp = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastSweep;

    public LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
        this.lastSweep = new AtomicReference<>(clock.instant());
    }

    /** Se bloqueado, devolve o tempo de espera (Retry-After > 0); caso contrário, vazio. */
    public Optional<Duration> retryAfter(String email, String ip) {
        Instant now = clock.instant();
        Duration byEmailWait = remaining(byEmail.get(normalize(email)), MAX_FAILURES_PER_EMAIL, now);
        Duration byIpWait = remaining(byIp.get(String.valueOf(ip)), MAX_FAILURES_PER_IP, now);
        Duration wait = byEmailWait.compareTo(byIpWait) >= 0 ? byEmailWait : byIpWait;
        return wait.isPositive() ? Optional.of(wait) : Optional.empty();
    }

    /** Registra uma falha de login para o e-mail e o IP informados. */
    public void recordFailure(String email, String ip) {
        Instant now = clock.instant();
        sweepIfDue(now);
        byEmail.compute(normalize(email), (k, w) -> increment(w, now));
        byIp.compute(String.valueOf(ip), (k, w) -> increment(w, now));
    }

    /** Limpa as falhas acumuladas do e-mail após um login bem-sucedido. */
    public void recordSuccess(String email, String ip) {
        byEmail.remove(normalize(email));
    }

    private static Window increment(Window current, Instant now) {
        if (current == null || !now.isBefore(current.start().plus(WINDOW))) {
            return new Window(now, 1);
        }
        return new Window(current.start(), current.failures() + 1);
    }

    private static Duration remaining(Window window, int max, Instant now) {
        if (window == null || window.failures() < max) {
            return Duration.ZERO;
        }
        Duration left = Duration.between(now, window.start().plus(WINDOW));
        return left.isPositive() ? left : Duration.ZERO;
    }

    // Varredura periódica das janelas vencidas (no máximo uma por minuto)
    private void sweepIfDue(Instant now) {
        Instant last = lastSweep.get();
        if (now.isBefore(last.plus(SWEEP_INTERVAL)) || !lastSweep.compareAndSet(last, now)) {
            return;
        }
        byEmail.values().removeIf(w -> !now.isBefore(w.start().plus(WINDOW)));
        byIp.values().removeIf(w -> !now.isBefore(w.start().plus(WINDOW)));
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
