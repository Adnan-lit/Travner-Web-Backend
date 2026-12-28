package org.adnan.travner.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Objects;

/**
 * OpenRouter settings, bound from {@code app.ai.openrouter.*}.
 *
 * @param apiKey  OPENROUTER_API_KEY; blank means the assistant is not configured
 * @param baseUrl OPENROUTER_BASE_URL; blank means OpenRouter's public API
 * @param models  OPENROUTER_MODELS, comma-separated; the first is the default and the rest are
 *                fallbacks that OpenRouter tries in order when a model fails. Clients may only
 *                choose from this list, since any other model could be billed to the project's key.
 */
@ConfigurationProperties(prefix = "app.ai.openrouter")
public record OpenRouterProperties(String apiKey, String baseUrl, List<String> models) {

    public static final String DEFAULT_BASE_URL = "https://openrouter.ai/api/v1";
    /**
     * Two free chat models that can answer without reasoning first, then OpenRouter's router across
     * its currently free models. The router picks at random, so on its own it often lands on a model
     * that spends the whole answer on reasoning.
     */
    public static final List<String> DEFAULT_MODELS = List.of(
            "google/gemma-4-26b-a4b-it:free", "nvidia/nemotron-3.5-super-vl:free", "openrouter/free");

    public OpenRouterProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        baseUrl = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        List<String> cleaned = models == null ? List.of() : models.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(model -> !model.isEmpty())
                .distinct()
                .toList();
        models = cleaned.isEmpty() ? DEFAULT_MODELS : cleaned;
    }

    public boolean configured() {
        return !apiKey.isBlank();
    }
}
