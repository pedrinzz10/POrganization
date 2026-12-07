package com.porganization.auth;

import java.util.Optional;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailTokenRepository extends JpaRepository<EmailToken, UUID> {

    Optional<EmailToken> findByTokenHash(String tokenHash);

    /** Consumo atômico: marca como usado só se ainda estiver livre e válido; devolve 1 para quem ganhou a disputa. */
    @Modifying
    @Query("update EmailToken t set t.usedAt = :now where t.id = :id and t.usedAt is null and t.expiresAt > :now")
    int markUsedIfValid(@Param("id") UUID id, @Param("now") Instant now);

    /** Marca como usados todos os tokens livres do usuário com o propósito informado. */
    @Modifying(flushAutomatically = true)
    @Query("update EmailToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose and t.usedAt is null")
    int markAllUsed(@Param("userId") UUID userId, @Param("purpose") String purpose, @Param("now") Instant now);

    /** Invalida os tokens livres do usuário criados antes do informado; em empate de created_at os dois ficam válidos. */
    @Modifying
    @Query("""
            update EmailToken t set t.usedAt = :now
            where t.userId = :userId and t.purpose = :purpose and t.usedAt is null and t.id <> :newId
              and t.createdAt < (select n.createdAt from EmailToken n where n.id = :newId)""")
    int markOlderUsed(@Param("userId") UUID userId, @Param("purpose") String purpose,
            @Param("newId") UUID newId, @Param("now") Instant now);
}
