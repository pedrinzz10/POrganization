package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.porganization.support.IntegrationTest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * V01 T1 (CA1): migração V33__auth.sql cria app_users, refresh_tokens e email_tokens com RLS ativo,
 * unicidade de e-mail sem diferenciar maiúsculas, unicidade de token_hash e exclusão em cascata.
 */
class AuthSchemaIT extends IntegrationTest {

    // V01 T1 (CA1)
    @Test
    void migracaoV33CriaTabelasDeAuthComRlsAtivo() {
        List<Boolean> sucessoV33 = jdbc.queryForList(
                "select success from flyway_schema_history where version = '33'", Boolean.class);
        assertThat(sucessoV33).as("migração V33 aplicada com sucesso").containsExactly(true);

        List<Map<String, Object>> tabelas = jdbc.queryForList("""
                select c.relname, c.relrowsecurity
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = 'public'
                  and c.relkind in ('r', 'p')
                  and c.relname in ('app_users', 'refresh_tokens', 'email_tokens')
                """);

        assertThat(tabelas)
                .extracting(row -> row.get("relname"))
                .containsExactlyInAnyOrder("app_users", "refresh_tokens", "email_tokens");
        assertThat(tabelas)
                .allSatisfy(row -> assertThat(row.get("relrowsecurity"))
                        .as("RLS ativo na tabela %s", row.get("relname"))
                        .isEqualTo(true));
    }

    // V01 T1 (CA1)
    @Test
    void recusaEmailsDuplicadosSemDiferenciarMaiusculas() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        try {
            jdbc.update(
                    "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                    id1, "Pedro@x.com", "$2a$10$hashDeTesteParaV01");

            assertThatThrownBy(() -> jdbc.update(
                    "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                    id2, "pedro@x.com", "$2a$10$outroHashParaV01"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            if (tabelaExiste("app_users")) {
                jdbc.update("delete from app_users where id in (?, ?)", id1, id2);
            }
        }
    }

    // V01 T1 (CA1)
    @Test
    void apagarUsuarioRemoveRefreshTokensEEmailTokens() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        OffsetDateTime expiraEm = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1);
        try {
            jdbc.update(
                    "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                    userId, "cascade-" + userId + "@x.com", "$2a$10$hashDeTesteParaV01");
            jdbc.update(
                    "insert into refresh_tokens (id, user_id, family_id, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, familyId, "refresh-hash-" + userId, expiraEm);
            jdbc.update(
                    "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, "CONFIRM_EMAIL", "email-hash-" + userId, expiraEm);

            jdbc.update("delete from app_users where id = ?", userId);

            Integer refreshRestantes = jdbc.queryForObject(
                    "select count(*) from refresh_tokens where user_id = ?", Integer.class, userId);
            Integer emailRestantes = jdbc.queryForObject(
                    "select count(*) from email_tokens where user_id = ?", Integer.class, userId);
            assertThat(refreshRestantes).isZero();
            assertThat(emailRestantes).isZero();
        } finally {
            if (tabelaExiste("app_users")) {
                jdbc.update("delete from app_users where id = ?", userId);
            }
        }
    }

    // V01 T1 (CA1): token_hash único em refresh_tokens e email_tokens
    @Test
    void recusaTokenHashDuplicadoEmRefreshTokensEEmailTokens() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        OffsetDateTime expiraEm = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1);
        String refreshHash = "dup-refresh-" + userId;
        String emailHash = "dup-email-" + userId;
        try {
            jdbc.update(
                    "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                    userId, "unique-hash-" + userId + "@x.com", "$2a$10$hashDeTesteParaV01");
            jdbc.update(
                    "insert into refresh_tokens (id, user_id, family_id, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, familyId, refreshHash, expiraEm);
            jdbc.update(
                    "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, "RESET_PASSWORD", emailHash, expiraEm);

            assertThatThrownBy(() -> jdbc.update(
                    "insert into refresh_tokens (id, user_id, family_id, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, familyId, refreshHash, expiraEm))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(
                    "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, "CONFIRM_EMAIL", emailHash, expiraEm))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            if (tabelaExiste("app_users")) {
                jdbc.update("delete from app_users where id = ?", userId);
            }
        }
    }

    // V01 T1 (CA1): purpose de email_tokens só aceita CONFIRM_EMAIL ou RESET_PASSWORD
    @Test
    void recusaPurposeInvalidoEmEmailTokens() {
        UUID userId = UUID.randomUUID();
        OffsetDateTime expiraEm = OffsetDateTime.now(ZoneOffset.UTC).plusHours(1);
        try {
            jdbc.update(
                    "insert into app_users (id, email, password_hash) values (?, ?, ?)",
                    userId, "purpose-" + userId + "@x.com", "$2a$10$hashDeTesteParaV01");

            assertThatThrownBy(() -> jdbc.update(
                    "insert into email_tokens (id, user_id, purpose, token_hash, expires_at) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, "OUTRO", "purpose-hash-" + userId, expiraEm))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            if (tabelaExiste("app_users")) {
                jdbc.update("delete from app_users where id = ?", userId);
            }
        }
    }

    private boolean tabelaExiste(String tableName) {
        Integer count = jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public' and table_name = ?
                """, Integer.class, tableName);
        return count != null && count > 0;
    }
}
