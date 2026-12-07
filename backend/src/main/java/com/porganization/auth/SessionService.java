package com.porganization.auth;

import java.time.Duration;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Login, renovação e logout com a própria API. */
@Service
public class SessionService {

    public record User(UUID id, String email) {
    }

    public record Session(String accessToken, long expiresIn, String refreshToken, User user) {
        @Override
        public String toString() {
            return "Session[accessToken=***, expiresIn=" + expiresIn + ", refreshToken=***, user=" + user + "]";
        }
    }

    /** E-mail inexistente ou senha errada (mesma resposta para os dois). */
    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException() {
            super("E-mail ou senha incorretos.");
        }
    }

    public static class EmailNotConfirmedException extends RuntimeException {
        public EmailNotConfirmedException() {
            super("Confirme seu e-mail antes de entrar.");
        }
    }

    public static class InvalidRefreshTokenException extends RuntimeException {
        public InvalidRefreshTokenException() {
            super("Sessão inválida ou expirada. Faça login novamente.");
        }
    }

    public static class TooManyAttemptsException extends RuntimeException {
        private final Duration retryAfter;

        public TooManyAttemptsException(Duration retryAfter) {
            super("Muitas tentativas de login. Tente novamente mais tarde.");
            this.retryAfter = retryAfter;
        }

        public Duration getRetryAfter() {
            return retryAfter;
        }
    }

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokens;
    private final LoginAttemptLimiter limiter;
    // Hash fictício para gastar o mesmo tempo de bcrypt quando o e-mail não existe
    private final String dummyHash;

    public SessionService(AppUserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
            RefreshTokenService refreshTokens, LoginAttemptLimiter limiter) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokens = refreshTokens;
        this.limiter = limiter;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    // Sem @Transactional: limitador e bcrypt não devem ocupar conexão do pool
    public Session login(String rawEmail, String password, String ip) {
        // Mesma normalização do cadastro: busca e limitador usam o mesmo valor
        String email = Emails.normalize(rawEmail);
        limiter.retryAfter(email, ip).ifPresent(wait -> {
            throw new TooManyAttemptsException(wait);
        });
        AppUser user = users.findByEmailIgnoreCase(email).orElse(null);
        // Hash ausente ou vazio também cai no hash fictício (sem atalho do bcrypt)
        boolean hasHash = user != null && user.getPasswordHash() != null && !user.getPasswordHash().isBlank();
        boolean passwordOk = passwordEncoder.matches(password, hasHash ? user.getPasswordHash() : dummyHash);
        if (!hasHash || !passwordOk) {
            limiter.recordFailure(email, ip);
            throw new InvalidCredentialsException();
        }
        if (user.getEmailConfirmedAt() == null) {
            throw new EmailNotConfirmedException();
        }
        limiter.recordSuccess(email, ip);
        return session(user, refreshTokens.issue(user.getId()));
    }

    // Reuso de token revoga a família e precisa persistir mesmo com a exceção
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public Session refresh(String refreshToken) {
        RefreshTokenService.Issued issued = refreshTokens.rotate(refreshToken)
                .orElseThrow(InvalidRefreshTokenException::new);
        AppUser user = users.findById(issued.userId()).orElseThrow(InvalidRefreshTokenException::new);
        return session(user, issued.token());
    }

    public void logout(String refreshToken) {
        refreshTokens.revoke(refreshToken);
    }

    private Session session(AppUser user, String refreshToken) {
        String access = jwtService.issueAccessToken(user.getId(), user.getEmail());
        return new Session(access, JwtService.ACCESS_TOKEN_TTL.toSeconds(), refreshToken,
                new User(user.getId(), user.getEmail()));
    }
}
