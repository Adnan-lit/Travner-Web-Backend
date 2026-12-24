package org.adnan.travner.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.config.AsyncConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.HtmlUtils;

/**
 * Sends transactional mail: through Brevo's HTTPS API when BREVO_API_KEY is set, otherwise over
 * SMTP (SMTP_* environment variables), which Render's free plan blocks. Sending is asynchronous so
 * request latency never reveals whether an account exists, and missing configuration downgrades to
 * a warning instead of an error. Links carry secrets, so they are never logged, and neither are
 * recipients' addresses.
 */
@Service
@Slf4j
public class EmailService {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final BrevoMailClient brevo;
    private final String smtpHost;
    private final String from;

    public EmailService(ObjectProvider<JavaMailSender> mailSender,
                        BrevoMailClient brevo,
                        @Value("${spring.mail.host:}") String smtpHost,
                        @Value("${app.mail.from:Travner <no-reply@travner.local>}") String from) {
        this.mailSender = mailSender;
        this.brevo = brevo;
        this.smtpHost = smtpHost;
        this.from = from;
    }

    @Async(AsyncConfig.EMAIL_EXECUTOR)
    public void sendVerificationEmail(String to, String firstName, String link) {
        send(to, "Verify your Travner email",
                greeting(firstName) + "Confirm this email address for your Travner account:",
                "Verify email", link,
                "The link expires in 24 hours. If you didn't create a Travner account, ignore this email.");
    }

    @Async(AsyncConfig.EMAIL_EXECUTOR)
    public void sendPasswordResetEmail(String to, String firstName, String link) {
        send(to, "Reset your Travner password",
                greeting(firstName) + "We received a request to reset your Travner password.",
                "Reset password", link,
                "The link expires in 30 minutes and works once. If you didn't ask for this, "
                        + "ignore this email; your password stays the same.");
    }

    private void send(String to, String subject, String intro, String action, String link, String footer) {
        String text = intro + "\n\n" + link + "\n\n" + footer;
        String html = html(intro, action, link, footer);
        if (brevo.isConfigured()) {
            sendWithBrevo(to, subject, text, html);
            return;
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (smtpHost == null || smtpHost.isBlank() || sender == null) {
            log.warn("Email is not configured (BREVO_API_KEY or SMTP_HOST); skipped \"{}\" email", subject);
            return;
        }
        sendWithSmtp(sender, to, subject, text, html);
    }

    private void sendWithBrevo(String to, String subject, String text, String html) {
        InternetAddress sender;
        try {
            sender = new InternetAddress(from, true);
        } catch (AddressException e) {
            log.error("Failed to send \"{}\" email via Brevo: MAIL_FROM is not a valid address", subject);
            return;
        }
        try {
            brevo.send(sender, to, subject, text, html);
            log.info("Sent \"{}\" email via Brevo", subject);
        } catch (BrevoMailClient.BrevoMailException | RestClientException e) {
            // Both messages carry only the status and Brevo's code, or the URL and the I/O cause.
            log.error("Failed to send \"{}\" email via Brevo: {}", subject, e.getMessage());
        } catch (RuntimeException e) {
            // Anything else could carry the key or the email in its message, so log only its type.
            log.error("Failed to send \"{}\" email via Brevo: {}", subject, e.getClass().getSimpleName());
        }
    }

    private void sendWithSmtp(JavaMailSender sender, String to, String subject, String text, String html) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, html);
            sender.send(message);
            log.info("Sent \"{}\" email", subject);
        } catch (MessagingException | MailException e) {
            log.error("Failed to send \"{}\" email: {}", subject, e.getMessage());
        }
    }

    private static String greeting(String firstName) {
        return (firstName == null || firstName.isBlank()) ? "Hi,\n\n" : "Hi " + firstName + ",\n\n";
    }

    private static String html(String intro, String action, String link, String footer) {
        String safeLink = HtmlUtils.htmlEscape(link);
        return "<div style=\"font-family:Arial,sans-serif;max-width:480px;line-height:1.5;color:#222\">"
                + "<p>" + HtmlUtils.htmlEscape(intro).replace("\n", "<br>") + "</p>"
                + "<p><a href=\"" + safeLink + "\" style=\"display:inline-block;padding:10px 18px;"
                + "background:#e74c3c;color:#fff;text-decoration:none;border-radius:6px\">"
                + HtmlUtils.htmlEscape(action) + "</a></p>"
                + "<p style=\"font-size:13px;color:#666\">Or open this link: " + safeLink + "</p>"
                + "<p style=\"font-size:13px;color:#666\">" + HtmlUtils.htmlEscape(footer) + "</p></div>";
    }
}
