package org.adnan.travner.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.adnan.travner.config.OpenRouterProperties;
import org.adnan.travner.exception.AiUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AIServiceTest {

    private static final List<String> MODELS = List.of("openrouter/free", "example/backup-model:free");

    private final ObjectMapper json = new ObjectMapper();
    private OpenRouterStub openRouter;
    private AIService aiService;

    @BeforeEach
    void startStub() {
        openRouter = OpenRouterStub.start();
        aiService = service("test-key");
    }

    @AfterEach
    void stopStub() {
        openRouter.stop();
    }

    @Test
    void rejectsModelsOutsideTheFreeAllowlist() {
        assertThatThrownBy(() -> aiService.chat("hello", "openai/gpt-4o"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported model");
        assertThatThrownBy(() -> aiService.chat("hello", "mistralai/mistral-7b-instruct"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(openRouter.requests()).isZero();
    }

    @Test
    void acceptsAllowlistedAndDefaultModels() {
        assertThat(aiService.chat("hello", "example/backup-model:free")).isEqualTo("Visit Sylhet");
        assertThat(aiService.chat("hello", null)).isEqualTo("Visit Sylhet");
    }

    @Test
    void rejectsOverlongMessages() {
        String tooLong = "a".repeat(AIService.MAX_CHAT_MESSAGE_LENGTH + 1);

        assertThatThrownBy(() -> aiService.chat(tooLong, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sendsConfiguredModelsAsFallbackList() throws Exception {
        assertThat(aiService.chat("Where should I go?", null)).isEqualTo("Visit Sylhet");

        JsonNode request = json.readTree(openRouter.lastBody());
        assertThat(texts(request.get("models"))).containsExactly("openrouter/free", "example/backup-model:free");
        assertThat(request.has("model")).isFalse();
        JsonNode messages = request.get("messages");
        assertThat(messages.get(messages.size() - 1).get("content").asText()).isEqualTo("Where should I go?");
        assertThat(openRouter.lastAuthorization()).isEqualTo("Bearer test-key");
        assertThat(aiService.lastSuccessAt()).isNotNull();
    }

    @Test
    void chosenModelGoesFirst() throws Exception {
        aiService.chat("hi", "example/backup-model:free");

        JsonNode request = json.readTree(openRouter.lastBody());
        assertThat(texts(request.get("models"))).containsExactly("example/backup-model:free", "openrouter/free");
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 429, 500})
    void upstreamErrorsBecomeAiUnavailable(int status) {
        openRouter.reply(status, "{\"error\":{\"code\":" + status + ",\"message\":\"No endpoints found\"}}");

        assertThatThrownBy(() -> aiService.chat("hi", null)).isInstanceOf(AiUnavailableException.class);
        assertThat(aiService.lastFailureAt()).isNotNull();
        // One retry, and not when every model was refused or the account is over its limit
        assertThat(openRouter.requests()).isEqualTo(status >= 500 ? 2 : 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{\"choices\":[]}"})
    void unreadableAnswerIsAiUnavailable(String body) {
        openRouter.reply(200, body);

        assertThatThrownBy(() -> aiService.chat("hi", null)).isInstanceOf(AiUnavailableException.class);
    }

    @Test
    void asksModelsNotToSpendTheAnswerOnReasoning() throws Exception {
        aiService.chat("hi", null);

        JsonNode request = json.readTree(openRouter.lastBody());
        assertThat(request.at("/reasoning/enabled").isBoolean()).isTrue();
        assertThat(request.at("/reasoning/enabled").asBoolean()).isFalse();
    }

    /** What a thinking model sends when it uses every token before it starts to answer. */
    @ParameterizedTest
    @ValueSource(strings = {"\"\"", "null"})
    void emptyAnswerIsRetriedWithTheNextModel(String content) throws Exception {
        openRouter.replyOnce(200, "{\"model\":\"example/thinker:free\",\"choices\":[{\"finish_reason\":\"length\","
                + "\"message\":{\"content\":" + content + "}}],\"usage\":{\"completion_tokens\":1000}}");

        assertThat(aiService.chat("hi", null)).isEqualTo("Visit Sylhet");

        assertThat(openRouter.requests()).isEqualTo(2);
        assertThat(texts(json.readTree(openRouter.lastBody()).get("models"))).containsExactly("example/backup-model:free");
        assertThat(json.readTree(openRouter.lastBody()).at("/reasoning/enabled").asBoolean(true)).isFalse();
        assertThat(aiService.lastFailureAt()).isNull();
    }

    @Test
    void modelThatMustReasonIsRetriedWithReasoningAllowed() throws Exception {
        openRouter.replyOnce(400, "{\"error\":{\"code\":400,\"message\":\"Reasoning is mandatory\"}}");

        assertThat(aiService.chat("hi", null)).isEqualTo("Visit Sylhet");

        JsonNode retry = json.readTree(openRouter.lastBody());
        assertThat(retry.has("reasoning")).isFalse();
        assertThat(retry.get("max_tokens").asInt()).isGreaterThan(1000);
    }

    @Test
    void twoEmptyAnswersAreAiUnavailable() {
        openRouter.reply(200, OpenRouterStub.answer(""));

        assertThatThrownBy(() -> aiService.chat("hi", null)).isInstanceOf(AiUnavailableException.class);
        assertThat(openRouter.requests()).isEqualTo(2);
        assertThat(aiService.lastFailureAt()).isNotNull();
    }

    @Test
    void missingApiKeyIsUnavailableWithoutCallingOpenRouter() {
        AIService unconfigured = service("");

        assertThatThrownBy(() -> unconfigured.chat("hi", null)).isInstanceOf(AiUnavailableException.class);
        assertThat(openRouter.requests()).isZero();
    }

    private AIService service(String apiKey) {
        return new AIService(json, new OpenRouterProperties(apiKey, openRouter.baseUrl(), MODELS));
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
