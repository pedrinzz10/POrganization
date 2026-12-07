package com.porganization.auth;

import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

/** E-mails do cadastro e da redefinição de senha (mesmo SMTP do EmailChannel: MAIL_HOST, MAIL_FROM etc.). */
@Component
public class AuthMailer {

    private final JavaMailSender mailSender;
    private final TemplateEngine templates;
    private final String from;
    private final String appUrl;

    public AuthMailer(JavaMailSender mailSender, TemplateEngine templates,
            @Value("${porganization.mail.from:}") String from, @Value("${porganization.app-url}") String appUrl) {
        this.mailSender = mailSender;
        this.templates = templates;
        this.from = from;
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    public void sendConfirmation(String to, String token) {
        send(to, "Confirme seu e-mail no POrganization", "email/confirmar-email",
                appUrl + "/confirmar-email?token=" + token);
    }

    public void sendAccountExists(String to) {
        send(to, "Você já tem uma conta no POrganization", "email/conta-existente", appUrl);
    }

    public void sendPasswordReset(String to, String token) {
        send(to, "Redefina sua senha no POrganization", "email/redefinir-senha",
                appUrl + "/redefinir-senha?token=" + token);
    }

    private void send(String to, String subject, String template, String link) {
        if (from.isBlank()) {
            throw new IllegalStateException("MAIL_FROM não configurado");
        }
        try {
            Context context = new Context();
            context.setVariable("link", link);
            String html = templates.process(template, context);

            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
        } catch (jakarta.mail.MessagingException e) {
            throw new IllegalStateException("Falha ao montar o e-mail", e);
        }
    }
}
