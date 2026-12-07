package com.porganization.auth;

import com.porganization.common.MaxUtf8Bytes;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cadastro, confirmação de e-mail e reenvio da confirmação. */
@RestController
@RequestMapping("/api/auth")
public class AuthSignupController {

    // Regra de senha compartilhada com a redefinição: ao menos uma letra e um número
    static final String PASSWORD_REGEX = "^(?=.*\\p{L})(?=.*\\d).*$";

    public record SignupRequest(
            @NotBlank(message = "informe o e-mail") @Email(message = "e-mail inválido")
            @Size(max = 254, message = "e-mail muito longo") String email,
            @NotBlank(message = "informe a senha")
            @Size(min = 8, message = "a senha deve ter no mínimo 8 caracteres")
            @MaxUtf8Bytes(value = 72, message = "a senha é longa demais (máximo de 72 bytes)")
            @Pattern(regexp = PASSWORD_REGEX, message = "a senha deve ter ao menos uma letra e um número")
            String password) {
    }

    public record ConfirmRequest(@NotBlank(message = "informe o token") String token) {
    }

    public record ResendRequest(
            @NotBlank(message = "informe o e-mail") @Email(message = "e-mail inválido") String email) {
    }

    // Mesmo corpo para e-mail novo, já cadastrado ou inexistente
    private static final Map<String, String> ACCEPTED_BODY = Map.of(
            "message", "Se o e-mail puder ser usado, enviaremos as instruções para ele.");

    private final SignupService signup;
    private final EmailTokenService emailTokens;

    public AuthSignupController(SignupService signup, EmailTokenService emailTokens) {
        this.signup = signup;
        this.emailTokens = emailTokens;
    }

    @PostMapping("/signup")
    ResponseEntity<Map<String, String>> signup(@Valid @RequestBody SignupRequest request) {
        signup.signup(request.email(), request.password());
        return ResponseEntity.accepted().body(ACCEPTED_BODY);
    }

    @PostMapping("/confirm")
    ResponseEntity<Void> confirm(@Valid @RequestBody ConfirmRequest request) {
        emailTokens.confirmEmail(request.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/resend-confirmation")
    ResponseEntity<Map<String, String>> resend(@Valid @RequestBody ResendRequest request) {
        signup.resendConfirmation(request.email());
        return ResponseEntity.accepted().body(ACCEPTED_BODY);
    }
}
