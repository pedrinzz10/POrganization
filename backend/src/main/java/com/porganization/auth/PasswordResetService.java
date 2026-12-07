package com.porganization.auth;

import com.porganization.common.InvalidRequestException;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Esqueci a senha e redefinição. O pedido nunca revela se a conta existe nem se o limite foi
 * atingido; a diferença só aparece no e-mail enviado. Token e senha não vão para o log.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final String INVALID_LINK = "Link inválido ou expirado.";
    private static final int MAX_EMAIL_LENGTH = 254;

    private final AppUserRepository users;
    private final EmailTokenService tokens;
    private final RefreshTokenRepository refreshTokens;
    private final AuthMailer mailer;
    private final PasswordResetLimiter limiter;
    private final LoginAttemptLimiter loginLimiter;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PasswordResetService(AppUserRepository users, EmailTokenService tokens,
            RefreshTokenRepository refreshTokens, AuthMailer mailer, PasswordResetLimiter limiter,
            LoginAttemptLimiter loginLimiter, PasswordEncoder passwordEncoder, TransactionTemplate tx,
            Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.mailer = mailer;
        this.limiter = limiter;
        this.loginLimiter = loginLimiter;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
        this.clock = clock;
    }

    /** Envia o link de redefinição se a conta existe e ainda cabe no limite por hora. */
    public void forgot(String rawEmail) {
        if (!looksLikeEmail(rawEmail)) {
            return;
        }
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        Optional<AppUser> user = users.findByEmailIgnoreCase(email);
        // O limite é por conta: e-mail sem conta não entra no limitador
        if (user.isEmpty() || !limiter.tryAcquire(user.get().getId())) {
            return;
        }
        UUID userId = user.get().getId();
        EmailTokenService.IssuedToken token = tokens.issueResetToken(userId);
        // Só invalida os links anteriores se o novo e-mail saiu
        if (deliver(() -> mailer.sendPasswordReset(user.get().getEmail(), token.token()))) {
            tokens.invalidateOlderResetTokens(userId, token.id());
        }
    }

    /**
     * Troca a senha com um token RESET_PASSWORD válido. O bcrypt é calculado fora da transação;
     * dentro dela, só quem consome o token grava o hash, confirma o e-mail, invalida os outros
     * links de redefinição e revoga as sessões. Depois, libera o bloqueio de login do e-mail.
     */
    public void reset(String token, String password) {
        // Filtro barato antes do bcrypt; quem decide a disputa continua sendo o consumo atômico
        if (!tokens.isUsable(token, EmailToken.RESET_PASSWORD, clock.instant())) {
            throw new InvalidRequestException("token", INVALID_LINK);
        }
        String hash = passwordEncoder.encode(password);
        String email = tx.execute(status -> {
            Instant now = clock.instant();
            UUID userId = tokens.consume(token, EmailToken.RESET_PASSWORD, now);
            AppUser user = users.findById(userId)
                    .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
            user.setPasswordHash(hash, now);
            if (user.getEmailConfirmedAt() == null) {
                user.confirmEmail(now);
            }
            tokens.invalidateAll(userId, EmailToken.RESET_PASSWORD, now);
            refreshTokens.revokeActiveByUserId(userId, now);
            return user.getEmail();
        });
        loginLimiter.recordSuccess(email, null);
    }

    // Falha de SMTP não pode mudar a resposta (anti-enumeração); o log não leva token nem senha
    private boolean deliver(Runnable send) {
        try {
            send.run();
            return true;
        } catch (RuntimeException e) {
            log.error("Falha ao enviar e-mail de redefinição de senha: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    // E-mail malformado também recebe 202, sem envio e sem ocupar o limitador
    private static boolean looksLikeEmail(String email) {
        if (email == null) {
            return false;
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        return trimmed.length() <= MAX_EMAIL_LENGTH && at > 0 && at == trimmed.lastIndexOf('@')
                && at < trimmed.length() - 1 && trimmed.chars().noneMatch(Character::isWhitespace);
    }
}
