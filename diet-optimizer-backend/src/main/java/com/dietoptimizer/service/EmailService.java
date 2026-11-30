package com.dietoptimizer.service;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
public class EmailService {

    static final String VERIFICATION_SUBJECT = "Код підтвердження — Меню на тиждень";
    static final String SENDER_DISPLAY_NAME = "Меню на тиждень";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String mailHost;
    private final int mailPort;
    private final String mailUsername;
    private final String mailPassword;
    private final String mailFrom;

    public EmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spring.mail.host:smtp.gmail.com}") String mailHost,
            @Value("${spring.mail.port:587}") int mailPort,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword,
            @Value("${app.mail.from:}") String mailFrom
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.mailHost = mailHost == null ? "" : mailHost.trim();
        this.mailPort = mailPort;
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

        String rawFrom = mailFrom.isEmpty() ? mailUsername : mailFrom;
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");

            String fromAddress = rawFrom;
            String fromPersonal = SENDER_DISPLAY_NAME;
            if (rawFrom.contains("<") && rawFrom.contains(">")) {
                InternetAddress[] parsed = InternetAddress.parse(rawFrom, false);
                if (parsed.length > 0 && parsed[0].getAddress() != null && !parsed[0].getAddress().isBlank()) {
                    fromAddress = parsed[0].getAddress().trim();
                    if (parsed[0].getPersonal() != null && !parsed[0].getPersonal().isBlank()) {
                        fromPersonal = parsed[0].getPersonal().trim();
                    }
                }
            }

            helper.setFrom(fromAddress, fromPersonal);
            helper.setTo(toEmail);
            helper.setSubject(VERIFICATION_SUBJECT);
            helper.setText(
                    "Вітаємо!\n\n"
                            + "Ваш 6-значний код підтвердження електронної пошти: " + code + "\n\n"
                            + "Код дійсний протягом 10 хвилин.\n"
                            + "Якщо ви не реєструвалися у застосунку «Меню на тиждень», просто проігноруйте цей лист.",
                    false
            );
            sender.send(message);
            log.info("Verification email sent to {} via {}:{}", toEmail, mailHost, mailPort);
        } catch (MailAuthenticationException e) {
            log.error(
                    "SMTP authentication failed while sending verification email to {} via {}:{} "
                            + "(check MAIL_USERNAME and Gmail App Password in MAIL_PASSWORD): {}",
                    toEmail, mailHost, mailPort, e.getMessage(), e
            );
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Не вдалося надіслати лист підтвердження. Спробуйте пізніше"
            );
        } catch (Exception e) {
            log.error(
                    "SMTP error while sending verification email to {} via {}:{}: {}",
                    toEmail, mailHost, mailPort, e.getMessage(), e
            );
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Не вдалося надіслати лист підтвердження. Спробуйте пізніше"
            );
        }
    }
}
