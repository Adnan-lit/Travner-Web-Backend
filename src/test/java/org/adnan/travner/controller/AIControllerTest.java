package org.adnan.travner.controller;

import org.adnan.travner.dto.ApiResponse;
import org.adnan.travner.exception.ErrorCode;
import org.adnan.travner.service.AIService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AIControllerTest {

    @Mock
    private AIService aiService;

    @Test
    void listsConfiguredModels() {
        when(aiService.availableModels()).thenReturn(List.of("openrouter/free"));

        ResponseEntity<ApiResponse<List<String>>> response = new AIController(aiService).models();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(List.of("openrouter/free"), response.getBody().getData());
    }

    @Test
    void healthIs503WhenNotConfigured() {
        when(aiService.isConfigured()).thenReturn(false);
        when(aiService.availableModels()).thenReturn(List.of("openrouter/free"));

        ResponseEntity<ApiResponse<AIController.AiHealth>> response = new AIController(aiService).healthCheck();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertFalse(response.getBody().getData().configured());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.AI_UNAVAILABLE.value(), response.getBody().getCode());
    }

    @Test
    void healthIs200WhenConfigured() {
        when(aiService.isConfigured()).thenReturn(true);
        when(aiService.availableModels()).thenReturn(List.of("openrouter/free"));

        ResponseEntity<ApiResponse<AIController.AiHealth>> response = new AIController(aiService).healthCheck();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody().getData().configured());
    }
}
