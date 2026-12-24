package org.adnan.travner.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Sends one email through Brevo's transactional email API ({@code POST /v3/smtp/email}) over HTTPS,
 * which Render's free plan allows while it blocks outbound SMTP. The API key travels only in the
 * {@code api-key} header. Any answer other than 2xx is a failed send, reported with the HTTP status
 * and Brevo's short error code, never Brevo's error message, because that can repeat a recipient's
 * address. The request body goes out as ready-made JSON bytes, so Spring's debug logging of request
 * bodies shows neither the recipient nor the emailed link.
 */
@Component
public class BrevoMailClient {

    public static final String SEND_URL = "https://api.brevo.com/v3/smtp/email";

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_ERROR_BODY_BYTES = 4096;
    private static final Pattern ERROR_CODE = Pattern.compile("[a-z_]{1,64}");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient restClient;
    private final String apiKey;

    @Autowired
    public BrevoMailClient(@Value("${app.mail.brevo.api-key:}") String apiKey) {
        this(RestClient.builder().requestFactory(requestFactory()).build(), apiKey);
    }

    BrevoMailClient(RestClient restClient, String apiKey) {
        this.restClient = restClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    public void send(InternetAddress from, String to, String subject, String text, String html) {
        restClient.post()
                .uri(SEND_URL)
                .header("api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(json(body(from, to, subject, text, html)))
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                    throw new BrevoMailException(response.getStatusCode().value(), errorCode(response));
                })
                .toBodilessEntity();
    }

    private static Map<String, Object> body(InternetAddress from, String to, String subject,
                                            String text, String html) {
        Map<String, Object> sender = new LinkedHashMap<>();
        String name = from.getPersonal();
        if (name != null && !name.isBlank()) {
            sender.put("name", name);
        }
        sender.put("email", from.getAddress());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", sender);
        body.put("to", List.of(Map.of("email", to)));
        body.put("subject", subject);
        body.put("htmlContent", html);
        body.put("textContent", text);
        return body;
    }

    private static byte[] json(Map<String, Object> body) {
        try {
            return JSON.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the Brevo request", e);
        }
    }

    /** Brevo's short error code, such as {@code unauthorized}; anything else counts as "unknown". */
    private static String errorCode(ClientHttpResponse response) {
        try (InputStream in = response.getBody()) {
            JsonNode code = JSON.readTree(in.readNBytes(MAX_ERROR_BODY_BYTES)).path("code");
            if (code.isTextual() && ERROR_CODE.matcher(code.asText()).matches()) {
                return code.asText();
            }
        } catch (IOException | RuntimeException e) {
            // Not JSON (a proxy's error page, say) or no body at all.
        }
        return "unknown";
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    /** A non-2xx answer from Brevo: its HTTP status and short error code. */
    public static final class BrevoMailException extends RuntimeException {

        private final int status;
        private final String code;

        public BrevoMailException(int status, String code) {
            super("HTTP " + status + " " + code);
            this.status = status;
            this.code = code;
        }

        public int status() {
            return status;
        }

        public String code() {
            return code;
        }
    }
}
