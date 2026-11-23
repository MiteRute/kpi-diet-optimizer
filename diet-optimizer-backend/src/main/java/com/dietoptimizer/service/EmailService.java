package com.dietoptimizer.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
public class EmailService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String mailUsername;
    private final String mailPassword;
    private final String mailFrom;

    public EmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword,
            @Value("${app.mail.from:}") String mailFrom
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.mailUsername = mailUsername == null ? "" : mailUsername.trim();
        this.mailPassword = mailPassword == null ? "" : mailPassword.trim();
        this.mailFrom = mailFrom == null ? "" : mailFrom.trim();
    }

    public void sendVerificationCode(String toEmail, String code) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (mailUsername.isEmpty() || mailPassword.isEmpty() || sender == null) {
            log.info("[DEV EMAIL] Verification code for {}: {}", toEmail, code);
            return;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(mailFrom.isEmpty() ? mailUsername : mailFrom);
            message.setTo(toEmail);
            message.setSubject("Код підтвердження — Меню на тиждень");
            message.setText(
                    "Вітаємо!\n\n"
                            + "Ваш 6-значний код підтвердження електронної пошти: " + code + "\n\n"
                            + "Код дійсний протягом 10 хвилин.\n"
                            + "Якщо ви не реєструвалися у застосунку «Меню на тиждень», просто проігноруйте цей лист."
            );
            sender.send(message);
            log.info("Verification email sent to {}", toEmail);
        } catch (Exception e) {
            log.error("Failed to send verification email to {}", toEmail, e);
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Не вдалося надіслати лист підтвердження. Спробуйте пізніше"
            );
        }
    }
}
