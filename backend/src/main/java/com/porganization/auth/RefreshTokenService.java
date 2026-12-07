package com.porganization.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Emite, renova (com rotação) e revoga refresh tokens opacos; só o SHA-256 vai para o banco. */
@Service
public class RefreshTokenService {

    public static final Duration TTL = Duration.ofDays(30);

    /** Token em claro (devolvido ao cliente uma única vez) e o usuário dono dele. */
    public record Issued(UUID userId, String token) {
        @Override
        public String toString() {
            return "Issued[userId=" + userId + ", token=***]";
        }
    }

    private final RefreshTokenRepository repository;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Abre uma sessão nova (família nova) para o usuário. */
    @Transactional
    public String issue(UUID userId) {
        return create(UUID.randomUUID(), userId, UUID.randomUUID());
    }

    /**
     * Troca o token por outro da mesma família. Token desconhecido ou expirado: vazio. Token já
     * revogado (reuso): revoga a família inteira e devolve vazio.
     */
    @Transactional
    public Optional<Issued> rotate(String rawToken) {
        Optional<RefreshToken> found = find(rawToken);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        RefreshToken current = found.get();
        Instant now = clock.instant();
        if (current.getRevokedAt() != null) {
            repository.revokeActiveByFamilyId(current.getFamilyId(), now);
            return Optional.empty();
        }
        if (!now.isBefore(current.getExpiresAt())) {
            return Optional.empty();
        }
        // UPDATE condicional: só uma renovação concorrente consegue revogar o token antigo
        UUID nextId = UUID.randomUUID();
        if (repository.revokeIfActive(current.getId(), now, nextId) != 1) {
            repository.revokeActiveByFamilyId(current.getFamilyId(), now);
            return Optional.empty();
        }
        String token = create(nextId, current.getUserId(), current.getFamilyId());
        return Optional.of(new Issued(current.getUserId(), token));
    }

    /** Encerra a sessão: revoga a família do token. Token desconhecido é ignorado. */
    @Transactional
    public void revoke(String rawToken) {
        find(rawToken).ifPresent(t -> repository.revokeActiveByFamilyId(t.getFamilyId(), clock.instant()));
    }

    private String create(UUID id, UUID userId, UUID familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        repository.save(new RefreshToken(id, userId, familyId, hash(token), clock.instant().plus(TTL)));
        return token;
    }

    private Optional<RefreshToken> find(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return repository.findByTokenHash(hash(rawToken));
    }

    // SHA-256 do token em claro, em hex minúsculo
    private static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
