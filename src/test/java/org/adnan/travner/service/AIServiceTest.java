package org.adnan.travner.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AIServiceTest {

    // No API key is configured, so an accepted request returns the
    // "not configured" message without any network call.
    private final AIService aiService = new AIService(new ObjectMapper());

    @Test
    void rejectsModelsOutsideTheFreeAllowlist() {
        assertThatThrownBy(() -> aiService.chat("hello", "openai/gpt-4o"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported model");
        assertThatThrownBy(() -> aiService.chat("hello", "mistralai/mistral-7b-instruct"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsAllowlistedAndDefaultModels() {
        assertThat(aiService.chat("hello", "google/gemma-2-2b-it:free")).contains("not configured");
        assertThat(aiService.chat("hello", null)).contains("not configured");
    }

    @Test
    void rejectsOverlongMessages() {
        String tooLong = "a".repeat(AIService.MAX_CHAT_MESSAGE_LENGTH + 1);

        assertThatThrownBy(() -> aiService.chat(tooLong, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
