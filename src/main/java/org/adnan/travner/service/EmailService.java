package org.adnan.travner.service;

import jakarta.mail.MessagingException;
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
import org.springframework.web.util.HtmlUtils;

/**
 * Sends transactional mail over SMTP (SMTP_* environment variables). Sending is
 * asynchronous so request latency never reveals whether an account exists, and
 * a missing SMTP configuration downgrades to a warning instead of an error.
 * Links carry secrets, so they are never logged.
 */
@Service
@Slf4j
public class EmailService {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String smtpHost;
    private final String from;

    public EmailService(ObjectProvider<JavaMailSender> mailSender,
                        @Value("${spring.mail.host:}") String smtpHost,
                        @Value("${app.mail.from:Travner <no-reply@travner.local>}") String from) {
        this.mailSender = mailSender;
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
        JavaMailSender sender = mailSender.getIfAvailable();
        if (smtpHost == null || smtpHost.isBlank() || sender == null) {
            log.warn("SMTP is not configured (SMTP_HOST); skipped \"{}\" email", subject);
            return;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(intro + "\n\n" + link + "\n\n" + footer, html(intro, action, link, footer));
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
