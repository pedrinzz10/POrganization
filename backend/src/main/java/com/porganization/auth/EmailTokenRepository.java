package com.porganization.auth;

import java.util.List;
import java.util.Optional;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailTokenRepository extends JpaRepository<EmailToken, UUID> {

    Optional<EmailToken> findByTokenHash(String tokenHash);

    List<EmailToken> findByUserIdAndPurposeAndUsedAtIsNull(UUID userId, String purpose);

    /** Consumo atômico: marca como usado só se ainda estiver livre e válido; devolve 1 para quem ganhou a disputa. */
    @Modifying
    @Query("update EmailToken t set t.usedAt = :now where t.id = :id and t.usedAt is null and t.expiresAt > :now")
    int markUsedIfValid(@Param("id") UUID id, @Param("now") Instant now);
}
