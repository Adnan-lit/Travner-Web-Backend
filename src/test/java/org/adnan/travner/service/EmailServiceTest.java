package org.adnan.travner.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceTest {

    @Test
    void skipsSendingWhenSmtpHostIsNotConfigured() {
        JavaMailSender sender = mock(JavaMailSender.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);

        new EmailService(provider, "", "Travner <no-reply@travner.local>")
                .sendPasswordResetEmail("alice@example.com", "Alice", "https://travner.example/reset-password?token=t");

        verify(sender, never()).send(any(jakarta.mail.internet.MimeMessage.class));
    }

    @Test
    void sendsMultipartMessageWhenSmtpIsConfigured() {
        JavaMailSenderImpl sender = spy(new JavaMailSenderImpl());
        org.mockito.Mockito.doNothing().when(sender).send(any(jakarta.mail.internet.MimeMessage.class));
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);

        new EmailService(provider, "smtp.example.com", "Travner <no-reply@travner.local>")
                .sendVerificationEmail("alice@example.com", "Alice", "https://travner.example/verify-email?token=t");

        verify(sender).send(any(jakarta.mail.internet.MimeMessage.class));
    }
}
