package org.adnan.travner.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.adnan.travner.config.OpenRouterProperties;
import org.adnan.travner.exception.AiUnavailableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A failed AI call must not be cached: otherwise one OpenRouter hiccup would be served
 * for that destination until the cache is cleared. Good answers are cached.
 */
@SpringJUnitConfig(AIServiceCachingTest.Config.class)
class AIServiceCachingTest {

    // Started before the context so the properties bean knows its port.
    private static final OpenRouterStub OPEN_ROUTER = OpenRouterStub.start();

    @Configuration
    @EnableCaching
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        OpenRouterProperties openRouterProperties() {
            return new OpenRouterProperties("test-key", OPEN_ROUTER.baseUrl(), List.of("openrouter/free"));
        }

        @Bean
        AIService aiService(ObjectMapper objectMapper, OpenRouterProperties properties) {
            return new AIService(objectMapper, properties);
        }
    }

    @Autowired
    private AIService aiService;

    @AfterAll
    static void stopStub() {
        OPEN_ROUTER.stop();
    }

    @Test
    void failuresAreNotCachedButAnswersAre() {
        OPEN_ROUTER.reply(500, "{}");
        assertThrows(AiUnavailableException.class, () -> aiService.getCulturalInsights("Sylhet"));

        OPEN_ROUTER.reply(200, OpenRouterStub.answer("Greet elders first"));
        assertEquals("Greet elders first", aiService.getCulturalInsights("Sylhet"));

        OPEN_ROUTER.reply(500, "{}");
        int requestsBefore = OPEN_ROUTER.requests();
        assertEquals("Greet elders first", aiService.getCulturalInsights("Sylhet"));
        assertEquals(requestsBefore, OPEN_ROUTER.requests());
    }
}
