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

    /** Invalida os CONFIRM_EMAIL ainda não usados, cria um novo e devolve o token em claro (só para o e-mail). */
    @Transactional
    public String createConfirmToken(UUID userId) {
        Instant now = clock.instant();
        for (EmailToken old : tokens.findByUserIdAndPurposeAndUsedAtIsNull(userId, EmailToken.CONFIRM_EMAIL)) {
            old.markUsed(now);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new EmailToken(UUID.randomUUID(), userId, EmailToken.CONFIRM_EMAIL, hash(token),
                now.plus(CONFIRM_VALIDITY)));
        return token;
    }

    @Transactional
    public void confirmEmail(String token) {
        Instant now = clock.instant();
        EmailToken found = tokens.findByTokenHash(hash(token))
                .filter(t -> EmailToken.CONFIRM_EMAIL.equals(t.getPurpose()))
                .filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(now))
                .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
        AppUser user = users.findById(found.getUserId())
                .orElseThrow(() -> new InvalidRequestException("token", INVALID_LINK));
        found.markUsed(now);
        user.confirmEmail(now);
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
