package com.porganization.auth;

import com.porganization.common.MaxUtf8Bytes;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Esqueci a senha (envia o link por e-mail) e redefinição com o token do link. */
@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    // Sem validação de formato: o forgot responde sempre 202 (malformado só não envia nada)
    public record ForgotRequest(String email) {
    }

    // Mesma regra de senha do cadastro
    public record ResetRequest(
            @NotBlank(message = "informe o token") String token,
            @NotBlank(message = "informe a senha")
            @Size(min = 8, message = "a senha deve ter no mínimo 8 caracteres")
            @MaxUtf8Bytes(value = 72, message = "a senha é longa demais (máximo de 72 bytes)")
            @Pattern(regexp = AuthSignupController.PASSWORD_REGEX,
                    message = "a senha deve ter ao menos uma letra e um número")
            String password) {

        @Override
        public String toString() {
            return "ResetRequest[token=***, password=***]";
        }
    }

    // Mesmo corpo para conta existente, inexistente ou acima do limite
    private static final Map<String, String> ACCEPTED_BODY = Map.of(
            "message", "Se houver uma conta com este e-mail, enviaremos um link para redefinir a senha.");

    private final PasswordResetService passwordReset;

    public PasswordResetController(PasswordResetService passwordReset) {
        this.passwordReset = passwordReset;
    }

    @PostMapping("/forgot")
    ResponseEntity<Map<String, String>> forgot(@RequestBody ForgotRequest request) {
        passwordReset.forgot(request.email());
        return ResponseEntity.accepted().body(ACCEPTED_BODY);
    }

    @PostMapping("/reset")
    ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request) {
        passwordReset.reset(request.token(), request.password());
        return ResponseEntity.noContent().build();
    }
}
