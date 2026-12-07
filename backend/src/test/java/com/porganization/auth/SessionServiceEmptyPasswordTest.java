package com.porganization.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Revisão V03 (menor, V11): usuário confirmado com password_hash vazio deve executar o bcrypt
 * contra o hash fictício (evitando diferença de tempo e short-circuit do BCryptPasswordEncoder).
 */
class SessionServiceEmptyPasswordTest {

    private static final String DUMMY_BCRYPT =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5E2p3x8k4m1n6q9r2s5t8u1v4w7x2";

    @Test
    void usuarioComPasswordHashVazioExecutaBcryptContraHashFicticioEFalhaComInvalidCredentials() {
        AppUserRepository users = mock(AppUserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
        LoginAttemptLimiter limiter = mock(LoginAttemptLimiter.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC);

        when(encoder.encode(any())).thenReturn(DUMMY_BCRYPT);
        when(encoder.matches(any(), any())).thenReturn(false);
        when(limiter.retryAfter(any(), any())).thenReturn(Optional.empty());

        Instant now = clock.instant();
        AppUser semSenha = new AppUser(UUID.randomUUID(), "sem-senha@x.com", "", now);
        semSenha.confirmEmail(now);
        when(users.findByEmailIgnoreCase("sem-senha@x.com")).thenReturn(Optional.of(semSenha));

        new ApplicationContextRunner()
                .withBean(AppUserRepository.class, () -> users)
                .withBean(PasswordEncoder.class, () -> encoder)
                .withBean(JwtService.class, () -> jwtService)
                .withBean(RefreshTokenService.class, () -> refreshTokens)
                .withBean(LoginAttemptLimiter.class, () -> limiter)
                .withBean(Clock.class, () -> clock)
                .withUserConfiguration(SessionService.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    SessionService service = ctx.getBean(SessionService.class);

                    assertThatThrownBy(() -> service.login("sem-senha@x.com", "qualquerSenha123", "10.0.0.1"))
                            .isInstanceOf(SessionService.InvalidCredentialsException.class);

                    ArgumentCaptor<String> hashUsado = ArgumentCaptor.forClass(String.class);
                    verify(encoder).matches(eq("qualquerSenha123"), hashUsado.capture());
                    assertThat(hashUsado.getValue())
                            .as("não deve passar password_hash vazio para o BCryptPasswordEncoder; deve usar hash fictício")
                            .isNotBlank()
                            .startsWith("$2");
                    verify(limiter).recordFailure("sem-senha@x.com", "10.0.0.1");
                });
    }
}
