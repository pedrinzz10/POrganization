package com.porganization.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Limita os pedidos de redefinição de senha em memória: 3 por endereço (sem diferenciar
 * maiúsculas) em uma janela de 1 h que começa no primeiro pedido. Entradas vencidas são removidas.
 */
@Component
public class PasswordResetLimiter {

    static final Duration WINDOW = Duration.ofHours(1);
    static final int MAX_PER_EMAIL = 3;
    private static final Duration SWEEP_INTERVAL = Duration.ofMinutes(1);

    private record Window(Instant start, int count) {
    }

    private final Clock clock;
    private final ConcurrentHashMap<String, Window> byEmail = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastSweep;

    public PasswordResetLimiter(Clock clock) {
        this.clock = clock;
        this.lastSweep = new AtomicReference<>(clock.instant());
    }

    /** Conta o pedido e devolve true se ainda cabe no limite; acima dele não conta nem libera. */
    public boolean tryAcquire(String email) {
        Instant now = clock.instant();
        sweepIfDue(now);
        AtomicBoolean allowed = new AtomicBoolean(false);
        byEmail.compute(normalize(email), (k, w) -> {
            if (w == null || expired(w, now)) {
                allowed.set(true);
                return new Window(now, 1);
            }
            if (w.count() < MAX_PER_EMAIL) {
                allowed.set(true);
                return new Window(w.start(), w.count() + 1);
            }
            return w;
        });
        return allowed.get();
    }

    private static boolean expired(Window w, Instant now) {
        return !now.isBefore(w.start().plus(WINDOW));
    }

    // Varredura periódica das janelas vencidas (no máximo uma por minuto)
    private void sweepIfDue(Instant now) {
        Instant last = lastSweep.get();
        if (now.isBefore(last.plus(SWEEP_INTERVAL)) || !lastSweep.compareAndSet(last, now)) {
            return;
        }
        byEmail.values().removeIf(w -> expired(w, now));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
