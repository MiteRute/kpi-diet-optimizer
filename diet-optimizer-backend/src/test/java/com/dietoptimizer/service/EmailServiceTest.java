package com.dietoptimizer.service;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Mock
    private JavaMailSender mailSender;

    @Test
    @DisplayName("Falls back to dev log mode when MAIL_USERNAME or MAIL_PASSWORD is blank")
    void shouldUseDevModeWhenCredentialsAreEmpty() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        EmailService serviceWithoutPassword = new EmailService(
                mailSenderProvider, "smtp.gmail.com", 587, "user@gmail.com", "   ", ""
        );
        serviceWithoutPassword.sendVerificationCode("target@kpi.ua", "123456");

        EmailService serviceWithoutUsername = new EmailService(
                mailSenderProvider, "smtp.gmail.com", 587, "", "app-password", ""
        );
        serviceWithoutUsername.sendVerificationCode("target@kpi.ua", "654321");

        verify(mailSender, never()).createMimeMessage();
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("Sends Ukrainian MimeMessage verification email with display name and 6-digit code")
    void shouldSendUkrainianVerificationEmailWhenCredentialsPresent() throws Exception {
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));

        EmailService service = new EmailService(
                mailSenderProvider,
                "smtp.gmail.com",
                587,
                "sender@gmail.com",
                "app-secret-pass",
                "noreply@diet.ua"
        );

        service.sendVerificationCode("student@kpi.ua", "482910");

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());

        MimeMessage msg = captor.getValue();
        Address[] fromAddresses = msg.getFrom();
        assertThat(fromAddresses).hasSize(1);
        InternetAddress from = (InternetAddress) fromAddresses[0];
        assertThat(from.getAddress()).isEqualTo("noreply@diet.ua");
        assertThat(from.getPersonal()).isEqualTo("Меню на тиждень");
        assertThat(msg.getRecipients(Message.RecipientType.TO))
                .extracting(Address::toString)
                .containsExactly("student@kpi.ua");
        assertThat(msg.getSubject()).isEqualTo("Код підтвердження — Меню на тиждень");
        assertThat(msg.getContent().toString())
                .contains("482910")
                .contains("10 хвилин")
                .contains("Меню на тиждень");
    }

    @Test
    @DisplayName("Falls back to MAIL_USERNAME with display name when MAIL_FROM is empty")
    void shouldFallbackToMailUsernameWhenMailFromIsEmpty() throws Exception {
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));

        EmailService service = new EmailService(
                mailSenderProvider, "smtp.gmail.com", 587, "sender@gmail.com", "app-secret-pass", ""
        );

        service.sendVerificationCode("student@kpi.ua", "901234");

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());

        InternetAddress from = (InternetAddress) captor.getValue().getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("sender@gmail.com");
        assertThat(from.getPersonal()).isEqualTo("Меню на тиждень");
    }

    @Test
    @DisplayName("Returns 503 Service Unavailable on SMTP auth or transport error")
    void shouldThrowServiceUnavailableOnSmtpErrors() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));

        EmailService service = new EmailService(
                mailSenderProvider, "smtp.gmail.com", 587, "sender@gmail.com", "bad-pass", ""
        );

        doThrow(new MailAuthenticationException("Invalid credentials"))
                .when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> service.sendVerificationCode("student@kpi.ua", "111222"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(rse.getReason()).contains("Не вдалося надіслати лист підтвердження");
                });

        doThrow(new MailSendException("Connection timed out"))
                .when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> service.sendVerificationCode("student@kpi.ua", "111222"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }
}
