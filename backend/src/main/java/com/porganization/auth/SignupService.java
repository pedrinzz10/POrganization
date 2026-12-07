package com.porganization.auth;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cadastro e reenvio de confirmação. Nunca revela se o e-mail já tem conta: o resultado
 * para quem chama é sempre o mesmo; a diferença só aparece no e-mail enviado.
 */
@Service
public class SignupService {

    private static final Logger log = LoggerFactory.getLogger(SignupService.class);

    private final AppUserRepository users;
    private final EmailTokenService tokens;
    private final AuthMailer mailer;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean requireEmailConfirmation;

    public SignupService(AppUserRepository users, EmailTokenService tokens, AuthMailer mailer,
            PasswordEncoder passwordEncoder, TransactionTemplate tx, Clock clock,
            @Value("${porganization.auth.require-email-confirmation:true}") boolean requireEmailConfirmation) {
        this.users = users;
        this.tokens = tokens;
        this.mailer = mailer;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
        this.clock = clock;
        this.requireEmailConfirmation = requireEmailConfirmation;
    }

    public void signup(String rawEmail, String password) {
        String email = normalize(rawEmail);
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            notifyExisting(email);
            return;
        }
        String hash = passwordEncoder.encode(password);
        EmailTokenService.IssuedToken token;
        try {
            token = tx.execute(status -> {
                AppUser user = new AppUser(UUID.randomUUID(), email, hash, clock.instant());
                if (!requireEmailConfirmation) {
                    user.confirmEmail(clock.instant());
                }
                users.saveAndFlush(user);
                return requireEmailConfirmation ? tokens.issueConfirmToken(user.getId()) : null;
            });
        } catch (DataIntegrityViolationException e) {
            // Cadastro concorrente com o mesmo e-mail
            notifyExisting(email);
            return;
        }
        if (token != null) {
            deliver(() -> mailer.sendConfirmation(email, token.token()));
        }
    }

    public void resendConfirmation(String rawEmail) {
        String email = normalize(rawEmail);
        Optional<AppUser> user = users.findByEmailIgnoreCase(email)
                .filter(u -> u.getEmailConfirmedAt() == null);
        if (user.isEmpty() || !requireEmailConfirmation) {
            return;
        }
        UUID userId = user.get().getId();
        EmailTokenService.IssuedToken token = tokens.issueConfirmToken(userId);
        // Só invalida os links anteriores se o novo e-mail saiu
        if (deliver(() -> mailer.sendConfirmation(user.get().getEmail(), token.token()))) {
            tokens.invalidateOtherConfirmTokens(userId, token.id());
        }
    }

    private void notifyExisting(String email) {
        if (requireEmailConfirmation) {
            deliver(() -> mailer.sendAccountExists(email));
        }
    }

    // Falha de SMTP não pode mudar a resposta (anti-enumeração); o log não leva token nem senha
    private boolean deliver(Runnable send) {
        try {
            send.run();
            return true;
        } catch (RuntimeException e) {
            log.error("Falha ao enviar e-mail de cadastro: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
