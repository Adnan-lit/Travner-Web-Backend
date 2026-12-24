package org.adnan.travner.service;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.web.client.ResourceAccessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class EmailServiceTest {

    private static final String FROM = "Travner <no-reply@travner.local>";
    private static final String RESET_LINK = "https://travner.example/reset-password?token=t";
    private static final String VERIFY_LINK = "https://travner.example/verify-email?token=t";

    private final BrevoMailClient brevo = mock(BrevoMailClient.class);
    private final JavaMailSender smtp = mock(JavaMailSender.class);

    @SuppressWarnings("unchecked")
    private static ObjectProvider<JavaMailSender> provider(JavaMailSender sender) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return provider;
    }

    @Test
    void skipsSendingWhenNothingIsConfigured(CapturedOutput output) {
        new EmailService(provider(smtp), brevo, "", FROM)
                .sendPasswordResetEmail("alice@example.com", "Alice", RESET_LINK);

        verify(smtp, never()).send(any(MimeMessage.class));
        verify(brevo, never()).send(any(), any(), any(), any(), any());
        assertThat(output).contains(
                "Email is not configured (BREVO_API_KEY or SMTP_HOST); skipped \"Reset your Travner password\" email");
    }

    @Test
    void fallsBackToSmtpWithoutABrevoKey() {
        JavaMailSenderImpl sender = spy(new JavaMailSenderImpl());
        doNothing().when(sender).send(any(MimeMessage.class));

        new EmailService(provider(sender), brevo, "smtp.example.com", FROM)
                .sendVerificationEmail("alice@example.com", "Alice", VERIFY_LINK);

        verify(sender).send(any(MimeMessage.class));
        verify(brevo, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void usesBrevoWhenItsKeyIsSet(CapturedOutput output) {
        when(brevo.isConfigured()).thenReturn(true);

        new EmailService(provider(smtp), brevo, "smtp.example.com", FROM)
                .sendPasswordResetEmail("alice@example.com", "Alice", RESET_LINK);

        verify(brevo).send(
                argThat(a -> "no-reply@travner.local".equals(a.getAddress()) && "Travner".equals(a.getPersonal())),
                eq("alice@example.com"), eq("Reset your Travner password"),
                contains(RESET_LINK), contains("reset-password?token=t"));
        verify(smtp, never()).send(any(MimeMessage.class));
        assertThat(output).contains("Sent \"Reset your Travner password\" email via Brevo");
    }

    @Test
    void logsABrevoRejectionWithoutTheLinkOrAddress(CapturedOutput output) {
        when(brevo.isConfigured()).thenReturn(true);
        doThrow(new BrevoMailClient.BrevoMailException(401, "unauthorized"))
                .when(brevo).send(any(), any(), any(), any(), any());

        new EmailService(provider(smtp), brevo, "", FROM)
                .sendPasswordResetEmail("alice@example.com", "Alice", RESET_LINK);

        assertThat(output)
                .contains("Failed to send \"Reset your Travner password\" email via Brevo: HTTP 401 unauthorized")
                .doesNotContain("token=t")
                .doesNotContain("alice@example.com");
    }

    @Test
    void logsAnUnreachableBrevoWithoutTheLink(CapturedOutput output) {
        when(brevo.isConfigured()).thenReturn(true);
        doThrow(new ResourceAccessException(
                "I/O error on POST request for \"https://api.brevo.com/v3/smtp/email\": Connect timed out"))
                .when(brevo).send(any(), any(), any(), any(), any());

        new EmailService(provider(smtp), brevo, "", FROM)
                .sendVerificationEmail("alice@example.com", "Alice", VERIFY_LINK);

        assertThat(output)
                .contains("Failed to send \"Verify your Travner email\" email via Brevo: I/O error")
                .doesNotContain("token=t");
    }

    @Test
    void logsAnUnexpectedBrevoErrorWithoutItsMessage(CapturedOutput output) {
        when(brevo.isConfigured()).thenReturn(true);
        doThrow(new IllegalArgumentException("invalid header value: \"xkeysib-secret\""))
                .when(brevo).send(any(), any(), any(), any(), any());
        EmailService service = new EmailService(provider(smtp), brevo, "", FROM);

        assertThatCode(() -> service.sendPasswordResetEmail("alice@example.com", "Alice", RESET_LINK))
                .doesNotThrowAnyException();
        assertThat(output)
                .contains("Failed to send \"Reset your Travner password\" email via Brevo: IllegalArgumentException")
                .doesNotContain("xkeysib-secret");
    }

    @Test
    void logsAnInvalidMailFromAndSendsNothing(CapturedOutput output) {
        when(brevo.isConfigured()).thenReturn(true);

        new EmailService(provider(smtp), brevo, "", "Travner <no-reply@>")
                .sendPasswordResetEmail("alice@example.com", "Alice", RESET_LINK);

        verify(brevo, never()).send(any(), any(), any(), any(), any());
        assertThat(output).contains(
                "Failed to send \"Reset your Travner password\" email via Brevo: MAIL_FROM is not a valid address");
    }
}
