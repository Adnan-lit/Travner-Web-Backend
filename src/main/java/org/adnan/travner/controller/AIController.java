package org.adnan.travner.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.ApiResponse;
import org.adnan.travner.exception.ErrorCode;
import org.adnan.travner.exception.ExceptionResponses;
import org.adnan.travner.service.AIService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI Controller for travel recommendations and chatbot functionality
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@Slf4j
public class AIController {

    private final AIService aiService;

    /**
     * Get travel recommendations based on user preferences
     */
    @PostMapping("/recommendations")
    public ResponseEntity<ApiResponse<String>> getTravelRecommendations(
            @RequestBody AIService.TravelPreferences preferences) {
        
        try {
            String recommendations = aiService.getTravelRecommendations(preferences);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(recommendations)
                    .message("Travel recommendations generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Generic chat endpoint following requested OpenRouter pattern
     */
    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<String>> chat(@RequestBody Map<String, Object> body) {
        String message = body != null ? String.valueOf(body.getOrDefault("message", "")) : "";
        String model = body != null ? (String) body.get("model") : null;

        if (message == null || message.isBlank() || "null".equals(message)) {
            return ResponseEntity.badRequest().body(
                ApiResponse.<String>builder()
                    .success(false)
                    .message("message is required")
                    .build()
            );
        }

        try {
            String answer = aiService.chat(message, model);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(answer)
                    .message("AI response generated")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get itinerary suggestions for a destination
     */
    @GetMapping("/itinerary")
    public ResponseEntity<ApiResponse<String>> getItinerarySuggestions(
            @RequestParam String destination,
            @RequestParam int duration,
            @RequestParam List<String> interests) {
        
        try {
            String itinerary = aiService.getItinerarySuggestions(destination, duration, interests);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(itinerary)
                    .message("Itinerary suggestions generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get travel buddy matching suggestions
     */
    @PostMapping("/travel-buddy-suggestions")
    public ResponseEntity<ApiResponse<String>> getTravelBuddySuggestions(
            @RequestBody AIService.TravelBuddyProfile userProfile) {
        
        try {
            String suggestions = aiService.getTravelBuddySuggestions(userProfile);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(suggestions)
                    .message("Travel buddy suggestions generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get local food recommendations
     */
    @GetMapping("/food-recommendations")
    public ResponseEntity<ApiResponse<String>> getFoodRecommendations(
            @RequestParam String destination,
            @RequestParam(required = false) List<String> dietaryRestrictions) {
        
        try {
            String recommendations = aiService.getFoodRecommendations(destination, 
                    dietaryRestrictions != null ? dietaryRestrictions : List.of());
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(recommendations)
                    .message("Food recommendations generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get budget travel tips
     */
    @GetMapping("/budget-tips")
    public ResponseEntity<ApiResponse<String>> getBudgetTravelTips(
            @RequestParam String destination,
            @RequestParam double budget) {
        
        try {
            String tips = aiService.getBudgetTravelTips(destination, budget);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(tips)
                    .message("Budget travel tips generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get cultural insights for a destination
     */
    @GetMapping("/cultural-insights")
    public ResponseEntity<ApiResponse<String>> getCulturalInsights(
            @RequestParam String destination) {
        
        try {
            String insights = aiService.getCulturalInsights(destination);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(insights)
                    .message("Cultural insights generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get weather and best time to visit information
     */
    @GetMapping("/weather-info")
    public ResponseEntity<ApiResponse<String>> getWeatherAndBestTimeInfo(
            @RequestParam String destination) {
        
        try {
            String info = aiService.getWeatherAndBestTimeInfo(destination);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(info)
                    .message("Weather information generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get safety tips for a destination
     */
    @GetMapping("/safety-tips")
    public ResponseEntity<ApiResponse<String>> getSafetyTips(
            @RequestParam String destination) {
        
        try {
            String tips = aiService.getSafetyTips(destination);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(tips)
                    .message("Safety tips generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get transportation options for a destination
     */
    @GetMapping("/transportation")
    public ResponseEntity<ApiResponse<String>> getTransportationInfo(
            @RequestParam String destination) {
        
        try {
            String info = aiService.getTransportationInfo(destination);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(info)
                    .message("Transportation information generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get accommodation recommendations
     */
    @GetMapping("/accommodation")
    public ResponseEntity<ApiResponse<String>> getAccommodationRecommendations(
            @RequestParam String destination,
            @RequestParam double budget,
            @RequestParam String accommodationType) {
        
        try {
            String recommendations = aiService.getAccommodationRecommendations(destination, budget, accommodationType);
            return ResponseEntity.ok(
                ApiResponse.<String>builder()
                    .success(true)
                    .data(recommendations)
                    .message("Accommodation recommendations generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Get comprehensive destination guide
     */
    @GetMapping("/destination-guide")
    public ResponseEntity<ApiResponse<Map<String, String>>> getDestinationGuide(
            @RequestParam String destination,
            @RequestParam(required = false) Double budget) {
        
        try {
            Map<String, String> guide = new HashMap<>();
            
            guide.put("culturalInsights", aiService.getCulturalInsights(destination));
            guide.put("weatherInfo", aiService.getWeatherAndBestTimeInfo(destination));
            guide.put("safetyTips", aiService.getSafetyTips(destination));
            guide.put("transportation", aiService.getTransportationInfo(destination));
            guide.put("foodRecommendations", aiService.getFoodRecommendations(destination, List.of()));
            guide.put("budgetTips", budget != null ? aiService.getBudgetTravelTips(destination, budget) : 
                "Budget information not provided");
            
            return ResponseEntity.ok(
                ApiResponse.<Map<String, String>>builder()
                    .success(true)
                    .data(guide)
                    .message("Comprehensive destination guide generated successfully")
                    .build()
            );
        } catch (Exception e) {
            return ExceptionResponses.from(e);
        }
    }

    /**
     * Models the chat may use, the default first. Not charged to the AI rate limits.
     */
    @GetMapping("/models")
    public ResponseEntity<ApiResponse<List<String>>> models() {
        return ResponseEntity.ok(ApiResponse.success("Available AI models", aiService.availableModels()));
    }

    /**
     * Whether the assistant can answer: 503 when no API key is set. The timestamps say when
     * OpenRouter last answered and last failed, so a broken model list shows up here.
     */
    @GetMapping("/health")
    public ResponseEntity<ApiResponse<AiHealth>> healthCheck() {
        AiHealth health = new AiHealth(aiService.isConfigured(), aiService.availableModels(),
                aiService.lastSuccessAt(), aiService.lastFailureAt());
        if (!health.configured()) {
            return ExceptionResponses.of(ErrorCode.AI_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE,
                    "The travel assistant is not configured.", health);
        }
        return ResponseEntity.ok(ApiResponse.success("AI service is configured", health));
    }

    public record AiHealth(boolean configured, List<String> models, Instant lastSuccessAt, Instant lastFailureAt) {
    }
}




