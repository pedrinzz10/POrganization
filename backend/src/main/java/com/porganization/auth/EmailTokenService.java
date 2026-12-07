package com.porganization.auth;

import com.porganization.common.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tokens de uso único enviados por e-mail; o banco guarda só o SHA-256 (hex) do token. */
@Service
public class EmailTokenService {

    static final Duration CONFIRM_VALIDITY = Duration.ofHours(24);
    static final Duration RESET_VALIDITY = Duration.ofHours(1);
    private static final String INVALID_LINK = "Link inválido ou expirado.";

    private final EmailTokenRepository tokens;
    private final AppUserRepository users;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public EmailTokenService(EmailTokenRepository tokens, AppUserRepository users, Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.clock = clock;
    }

    /** Cria um CONFIRM_EMAIL novo e devolve o token em claro (só para o e-mail) e o id da linha. */
    @Transactional
    public IssuedToken issueConfirmToken(UUID userId) {
        return issue(userId, EmailToken.CONFIRM_EMAIL, CONFIRM_VALIDITY);
    }

    /** Cria um RESET_PASSWORD novo, válido por 1 h, e devolve o token em claro e o id da linha. */
    @Transactional
    public IssuedToken issueResetToken(UUID userId) {
        return issue(userId, EmailToken.RESET_PASSWORD, RESET_VALIDITY);
    }

    /** Invalida só os CONFIRM_EMAIL do usuário mais antigos que o informado, para reenvios simultâneos não se anularem. */
    @Transactional
    public void invalidateOlderConfirmTokens(UUID userId, UUID newId) {
        tokens.markOlderUsed(userId, EmailToken.CONFIRM_EMAIL, newId, clock.instant());
    }

    /** Invalida só os RESET_PASSWORD do usuário mais antigos que o informado (pedidos simultâneos não se anulam). */
    @Transactional
    public void invalidateOlderResetTokens(UUID userId, UUID newId) {
        tokens.markOlderUsed(userId, EmailToken.RESET_PASSWORD, newId, clock.instant());
    }

    private IssuedToken issue(UUID userId, String purpose, Duration validity) {
        Instant now = clock.instant();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        EmailToken saved = tokens.save(new EmailToken(UUID.randomUUID(), userId, purpose,
                hash(token), now.plus(validity)));
        return new IssuedToken(saved.getId(), token);
    }

    @Transactional
    public void confirmEmail(String token) {
        Instant now = clock.instant();
        UUID userId = consume(token, EmailToken.CONFIRM_EMAIL, now);
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
        user.confirmEmail(now);
    }

    /** Filtro barato antes do bcrypt: o token existe, tem o propósito, está livre e não venceu. */
    @Transactional(readOnly = true)
    public boolean isUsable(String token, String purpose, Instant now) {
        return tokens.findByTokenHash(hash(token))
                .filter(t -> purpose.equals(t.getPurpose()))
                .filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(now))
                .isPresent();
    }

    /** Invalida todos os tokens livres do usuário com o propósito informado. */
    @Transactional
    public void invalidateAll(UUID userId, String purpose, Instant now) {
        tokens.markAllUsed(userId, purpose, now);
    }

    /**
     * Consome o token de forma atômica (UPDATE condicional) e devolve o dono. Quem perder a
     * disputa, ou usar token inexistente, de outro propósito, usado ou expirado, recebe o mesmo 400.
     */
    @Transactional
    public UUID consume(String token, String purpose, Instant now) {
        EmailToken found = tokens.findByTokenHash(hash(token))
                .filter(t -> purpose.equals(t.getPurpose()))
                .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
        if (tokens.markUsedIfValid(found.getId(), now) != 1) {
            throw new InvalidRequestException("token", INVALID_LINK);
        }
        return found.getUserId();
    }

    public record IssuedToken(UUID id, String token) {
        @Override
        public String toString() {
            return "IssuedToken[id=" + id + ", token=***]";
        }
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
