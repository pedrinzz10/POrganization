package com.porganization.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    java.util.List<RefreshToken> findByFamilyId(UUID familyId);

    /** Revoga o token só se ainda estiver ativo (troca atômica); devolve 1 se ganhou a disputa. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now, t.replacedBy = :replacedBy "
            + "where t.id = :id and t.revokedAt is null")
    int revokeIfActive(@Param("id") UUID id, @Param("now") Instant now, @Param("replacedBy") UUID replacedBy);

    /** Revoga todos os tokens ainda ativos da família; devolve quantos foram revogados. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeActiveByFamilyId(@Param("familyId") UUID familyId, @Param("now") Instant now);

    /** Revoga todos os tokens ainda ativos do usuário (ex.: depois de redefinir a senha). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
    int revokeActiveByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
