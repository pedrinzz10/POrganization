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
        Instant now = clock.instant();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        EmailToken saved = tokens.save(new EmailToken(UUID.randomUUID(), userId, EmailToken.CONFIRM_EMAIL,
                hash(token), now.plus(CONFIRM_VALIDITY)));
        return new IssuedToken(saved.getId(), token);
    }

    /** Invalida os CONFIRM_EMAIL ainda não usados do usuário, exceto o informado. */
    @Transactional
    public void invalidateOtherConfirmTokens(UUID userId, UUID keepId) {
        Instant now = clock.instant();
        for (EmailToken old : tokens.findByUserIdAndPurposeAndUsedAtIsNull(userId, EmailToken.CONFIRM_EMAIL)) {
            if (!old.getId().equals(keepId)) {
                tokens.markUsedIfValid(old.getId(), now);
            }
        }
    }

    @Transactional
    public void confirmEmail(String token) {
        Instant now = clock.instant();
        UUID userId = consume(token, EmailToken.CONFIRM_EMAIL, now);
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
        user.confirmEmail(now);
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
