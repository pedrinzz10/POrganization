package com.porganization.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints públicos de sessão: login, renovação e logout. */
@RestController
@RequestMapping("/api/auth")
public class AuthSessionController {

    public record LoginRequest(@NotBlank(message = "Informe o e-mail.") String email,
            @NotBlank(message = "Informe a senha.") String password) {
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=***]";
        }
    }

    public record RefreshRequest(@NotBlank(message = "Informe o refresh token.") String refreshToken) {
        @Override
        public String toString() {
            return "RefreshRequest[refreshToken=***]";
        }
    }

    private final SessionService sessions;

    public AuthSessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/login")
    public SessionService.Session login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        // getRemoteAddr já reflete o X-Forwarded-For confiável (forward-headers-strategy no perfil prod)
        return sessions.login(request.email(), request.password(), http.getRemoteAddr());
    }

    @PostMapping("/refresh")
    public SessionService.Session refresh(@Valid @RequestBody RefreshRequest request) {
        return sessions.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest request) {
        sessions.logout(request.refreshToken());
    }
}
