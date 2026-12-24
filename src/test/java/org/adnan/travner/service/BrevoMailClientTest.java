package org.adnan.travner.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

@ExtendWith(OutputCaptureExtension.class)
class BrevoMailClientTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final BrevoMailClient client = new BrevoMailClient(builder.build(), "test-key");

    @Test
    void postsTheEmailWithTheApiKey() throws Exception {
        server.expect(requestTo(BrevoMailClient.SEND_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "test-key"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sender.name").value("Travner"))
                .andExpect(jsonPath("$.sender.email").value("no-reply@travner.example"))
                .andExpect(jsonPath("$.to.length()").value(1))
                .andExpect(jsonPath("$.to[0].email").value("alice@example.com"))
                .andExpect(jsonPath("$.subject").value("Reset your Travner password"))
                .andExpect(jsonPath("$.textContent").value("plain text"))
                .andExpect(jsonPath("$.htmlContent").value("<p>html</p>"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<1@relay.example>\"}"));

        client.send(new InternetAddress("Travner <no-reply@travner.example>"), "alice@example.com",
                "Reset your Travner password", "plain text", "<p>html</p>");

        server.verify();
    }

    @Test
    void omitsTheSenderNameWhenMailFromHasNone() throws Exception {
        server.expect(requestTo(BrevoMailClient.SEND_URL))
                .andExpect(jsonPath("$.sender.name").doesNotExist())
                .andExpect(jsonPath("$.sender.email").value("no-reply@travner.example"))
                .andRespond(withStatus(HttpStatus.CREATED));

        client.send(new InternetAddress("no-reply@travner.example"), "alice@example.com",
                "Verify your Travner email", "plain text", "<p>html</p>");

        server.verify();
    }

    @Test
    void reportsTheStatusAndCodeButNotTheMessage() {
        server.expect(requestTo(BrevoMailClient.SEND_URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"invalid_parameter\",\"message\":\"alice@example.com is not valid\"}"));

        assertThatThrownBy(() -> client.send(new InternetAddress("Travner <no-reply@travner.example>"),
                "alice@example.com", "Reset your Travner password", "plain text", "<p>html</p>"))
                .isInstanceOfSatisfying(BrevoMailClient.BrevoMailException.class, e -> {
                    assertThat(e).hasMessage("HTTP 400 invalid_parameter");
                    assertThat(e.status()).isEqualTo(400);
                    assertThat(e.code()).isEqualTo("invalid_parameter");
                    assertThat(e.getMessage()).doesNotContain("alice@example.com");
                });
    }

    @Test
    void reportsUnknownWhenTheErrorHasNoCode() {
        server.expect(requestTo(BrevoMailClient.SEND_URL))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                        .contentType(MediaType.TEXT_HTML)
                        .body("<html>Bad gateway</html>"));

        assertThatThrownBy(() -> client.send(new InternetAddress("Travner <no-reply@travner.example>"),
                "alice@example.com", "Reset your Travner password", "plain text", "<p>html</p>"))
                .isInstanceOf(BrevoMailClient.BrevoMailException.class)
                .hasMessage("HTTP 502 unknown");
    }

    @Test
    void reportsARedirectAsAFailure() {
        server.expect(requestTo(BrevoMailClient.SEND_URL))
                .andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY)
                        .location(URI.create("https://api.brevo.example/v4/smtp/email")));

        assertThatThrownBy(() -> client.send(new InternetAddress("Travner <no-reply@travner.example>"),
                "alice@example.com", "Reset your Travner password", "plain text", "<p>html</p>"))
                .isInstanceOf(BrevoMailClient.BrevoMailException.class)
                .hasMessage("HTTP 301 unknown");
    }

    @Test
    void keepsTheEmailOutOfDebugLogs(CapturedOutput output) throws Exception {
        server.expect(requestTo(BrevoMailClient.SEND_URL)).andRespond(withStatus(HttpStatus.CREATED));
        Logger webClientLog = (Logger) LoggerFactory.getLogger("org.springframework.web.client");
        Level previous = webClientLog.getLevel();
        webClientLog.setLevel(Level.DEBUG);
        try {
            client.send(new InternetAddress("Travner <no-reply@travner.example>"), "alice@example.com",
                    "Reset your Travner password", "https://travner.example/reset-password?token=secret",
                    "<p>html</p>");
        } finally {
            webClientLog.setLevel(previous);
        }

        server.verify();
        assertThat(output).contains("Writing [")
                .doesNotContain("alice@example.com")
                .doesNotContain("token=secret");
    }

    @Test
    void isConfiguredOnlyWithAKey() {
        assertThat(new BrevoMailClient("").isConfigured()).isFalse();
        assertThat(new BrevoMailClient("  ").isConfigured()).isFalse();
        assertThat(new BrevoMailClient("k").isConfigured()).isTrue();
    }
}
