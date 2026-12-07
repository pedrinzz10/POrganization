package com.porganization.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /**
     * Busca pela mesma regra da unicidade (índice app_users_email_lower_uk). Não use upper():
     * no Postgres upper('ſ') = 'S' e upper('ı') = 'I', e variantes achariam a conta de outro endereço.
     */
    @Query("select u from AppUser u where lower(u.email) = lower(:email)")
    Optional<AppUser> findByEmailIgnoreCase(@Param("email") String email);
}
