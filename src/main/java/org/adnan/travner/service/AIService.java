package org.adnan.travner.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.config.OpenRouterProperties;
import org.adnan.travner.exception.AiUnavailableException;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI Service for integrating with OpenRouter API for travel recommendations
 * Uses standard Java HTTP Client to avoid WebFlux/Netty dependency conflicts.
 *
 * <p>Every failure throws {@link AiUnavailableException} (HTTP 503) instead of returning an
 * apology as if it were an answer, so {@code @Cacheable} never stores a failure.
 */
@Service
@Slf4j
public class AIService {

    /** Longest chat message accepted, to bound prompt size and token cost. */
    static final int MAX_CHAT_MESSAGE_LENGTH = 2000;
    /** Models sent per request: the chosen one, then fallbacks OpenRouter tries in order. */
    private static final int MAX_MODELS_PER_REQUEST = 3;
    /** Two attempts must fit inside the web app's 60-second limit. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(25);
    private static final int MAX_TOKENS = 1000;
    /** Room for a model that thinks before it answers. */
    private static final int MAX_TOKENS_WITH_REASONING = 3000;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(1);
    private static final String SYSTEM_PROMPT = "You are a Bangladesh travel guide bot providing helpful travel advice. "
            + "Answer directly, in at most 350 words.";

    private final ObjectMapper objectMapper;
    private final OpenRouterProperties properties;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    private volatile Instant lastSuccessAt;
    private volatile Instant lastFailureAt;

    public AIService(ObjectMapper objectMapper, OpenRouterProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /** Models a client may choose from; the first is the default. */
    public List<String> availableModels() {
        return properties.models();
    }

    public boolean isConfigured() {
        return properties.configured();
    }

    /** When OpenRouter last answered, or null if it has not yet. */
    public Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    /** When a call to OpenRouter last failed, or null if none has. */
    public Instant lastFailureAt() {
        return lastFailureAt;
    }

    private String defaultModel() {
        return properties.models().get(0);
    }

    /**
     * Get travel recommendations based on user preferences
     */
    @Cacheable(value = "travelRecommendations", key = "#preferences.hashCode()")
    public String getTravelRecommendations(TravelPreferences preferences) {
        String prompt = buildTravelRecommendationPrompt(preferences);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get itinerary suggestions for a destination
     */
    @Cacheable(value = "itinerarySuggestions", key = "#destination + '_' + #duration + '_' + #interests.hashCode()")
    public String getItinerarySuggestions(String destination, int duration, List<String> interests) {
        String prompt = buildItineraryPrompt(destination, duration, interests);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get travel buddy matching suggestions
     */
    @Cacheable(value = "travelBuddySuggestions", key = "#userProfile.hashCode()")
    public String getTravelBuddySuggestions(TravelBuddyProfile userProfile) {
        String prompt = buildTravelBuddyPrompt(userProfile);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get local food recommendations
     */
    @Cacheable(value = "foodRecommendations", key = "#destination + '_' + #dietaryRestrictions.hashCode()")
    public String getFoodRecommendations(String destination, List<String> dietaryRestrictions) {
        String prompt = buildFoodRecommendationPrompt(destination, dietaryRestrictions);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get budget travel tips
     */
    @Cacheable(value = "budgetTips", key = "#destination + '_' + #budget")
    public String getBudgetTravelTips(String destination, double budget) {
        String prompt = buildBudgetTipsPrompt(destination, budget);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get cultural insights for a destination
     */
    @Cacheable(value = "culturalInsights", key = "#destination")
    public String getCulturalInsights(String destination) {
        String prompt = buildCulturalInsightsPrompt(destination);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get weather and best time to visit information
     */
    @Cacheable(value = "weatherInfo", key = "#destination")
    public String getWeatherAndBestTimeInfo(String destination) {
        String prompt = buildWeatherInfoPrompt(destination);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get safety tips for a destination
     */
    @Cacheable(value = "safetyTips", key = "#destination")
    public String getSafetyTips(String destination) {
        String prompt = buildSafetyTipsPrompt(destination);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Get transportation options for a destination
     */
    @Cacheable(value = "transportationInfo", key = "#destination")
    public String getTransportationInfo(String destination) {
        String prompt = buildTransportationPrompt(destination);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Generic chat endpoint: send a raw user message and optional model
     */
    public String chat(String userMessage, String model) {
        if (userMessage.length() > MAX_CHAT_MESSAGE_LENGTH) {
            throw new IllegalArgumentException(
                    "message must be at most " + MAX_CHAT_MESSAGE_LENGTH + " characters");
        }
        String chosenModel = (model == null || model.isBlank()) ? defaultModel() : model;
        if (!availableModels().contains(chosenModel)) {
            throw new IllegalArgumentException("Unsupported model: " + chosenModel);
        }
        return callOpenRouterAPI(userMessage, chosenModel);
    }

    /**
     * Get accommodation recommendations
     */
    @Cacheable(value = "accommodationRecommendations", key = "#destination + '_' + #budget + '_' + #accommodationType")
    public String getAccommodationRecommendations(String destination, double budget, String accommodationType) {
        String prompt = buildAccommodationPrompt(destination, budget, accommodationType);
        return callOpenRouterAPI(prompt, defaultModel());
    }

    /**
     * Call OpenRouter API using standard Java HTTP Client. Makes a second attempt, with the next
     * model, when the first one gets no usable answer; see {@link #attempt}.
     * Logs status codes, model names and token counts only: never the prompt or the reply.
     */
    private String callOpenRouterAPI(String prompt, String model) {
        if (!properties.configured()) {
            throw new AiUnavailableException("OPENROUTER_API_KEY is not set");
        }

        List<String> models = modelsFor(model);
        boolean disableReasoning = true;
        try {
            return attempt(prompt, models, disableReasoning);
        } catch (RetryableException e) {
            log.warn("{}; retrying once", e.getMessage());
            disableReasoning = !e.requestRefused;
        }

        pauseBeforeRetry();
        // The model that was asked first may be the one that failed, so start with the next.
        List<String> remaining = models.size() > 1 ? models.subList(1, models.size()) : models;
        try {
            return attempt(prompt, remaining, disableReasoning);
        } catch (RetryableException e) {
            throw failure(e.getMessage(), e);
        }
    }

    /**
     * One request to OpenRouter.
     *
     * @param disableReasoning asks models not to think first. Thinking counts towards
     *                         {@code max_tokens}, so a model that thinks for long can use them all
     *                         and send an empty answer. Models that always think refuse this with 400.
     * @throws RetryableException on a 5xx or 400 status, an I/O error or a reply without an answer
     */
    private String attempt(String prompt, List<String> models, boolean disableReasoning) throws RetryableException {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        // OpenRouter tries these in order until one answers; there is no separate "model" field.
        requestBody.put("models", models);
        requestBody.put("messages", List.of(
            Map.of("role", "system", "content", SYSTEM_PROMPT),
            Map.of("role", "user", "content", prompt)
        ));
        requestBody.put("max_tokens", disableReasoning ? MAX_TOKENS : MAX_TOKENS_WITH_REASONING);
        requestBody.put("temperature", 0.7);
        if (disableReasoning) {
            requestBody.put("reasoning", Map.of("enabled", false));
        }

        String requestBodyJson;
        try {
            requestBodyJson = objectMapper.writeValueAsString(requestBody);
        } catch (JsonProcessingException e) {
            throw failure("Could not build the OpenRouter request", e);
        }

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(properties.baseUrl() + "/chat/completions"))
            .header("Authorization", "Bearer " + properties.apiKey())
            .header("Content-Type", "application/json")
            .header("HTTP-Referer", "https://travner.com")
            .header("X-Title", "Travner AI Assistant")
            .timeout(REQUEST_TIMEOUT)
            .POST(HttpRequest.BodyPublishers.ofString(requestBodyJson))
            .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new RetryableException("Could not reach OpenRouter (" + e.getClass().getSimpleName() + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure("Interrupted while waiting for OpenRouter", e);
        }

        int status = response.statusCode();
        if (status >= 500 || status == 400) {
            throw new RetryableException("OpenRouter answered " + status, null, status == 400);
        }
        if (status != 200) {
            throw failure("OpenRouter answered " + status, null);
        }
        String answer = parseOpenRouterResponse(response.body());
        lastSuccessAt = Instant.now();
        return answer;
    }

    /** The first attempt got no usable answer, and another may. */
    private static final class RetryableException extends Exception {
        /** OpenRouter answered 400: a model may not accept having its reasoning turned off. */
        private final boolean requestRefused;

        RetryableException(String message, Throwable cause) {
            this(message, cause, false);
        }

        RetryableException(String message, Throwable cause, boolean requestRefused) {
            super(message, cause);
            this.requestRefused = requestRefused;
        }
    }

    /** The chosen model first, then the other configured ones, at most {@link #MAX_MODELS_PER_REQUEST}. */
    private List<String> modelsFor(String model) {
        List<String> ordered = new ArrayList<>();
        ordered.add(model);
        for (String fallback : properties.models()) {
            if (ordered.size() == MAX_MODELS_PER_REQUEST) {
                break;
            }
            if (!fallback.equals(model)) {
                ordered.add(fallback);
            }
        }
        return ordered;
    }

    private void pauseBeforeRetry() {
        try {
            Thread.sleep(RETRY_DELAY.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure("Interrupted while waiting to retry OpenRouter", e);
        }
    }

    private AiUnavailableException failure(String reason, Throwable cause) {
        lastFailureAt = Instant.now();
        log.warn("AI request failed: {}", reason);
        return new AiUnavailableException(reason, cause);
    }

    /**
     * Parse OpenRouter API response
     */
    private String parseOpenRouterResponse(String responseBody) throws RetryableException {
        JsonNode reply;
        try {
            reply = objectMapper.readTree(responseBody);
        } catch (JsonProcessingException e) {
            throw new RetryableException("OpenRouter sent a reply that is not JSON", e);
        }
        JsonNode choice = reply.path("choices").path(0);
        JsonNode content = choice.path("message").path("content");
        String details = "model=" + reply.path("model").asText("unknown")
                + ", finish_reason=" + choice.path("finish_reason").asText("none")
                + ", completion_tokens=" + reply.path("usage").path("completion_tokens").asInt();
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new RetryableException("OpenRouter sent no answer (" + details + ")", null);
        }
        log.info("AI answered ({})", details);
        return content.asText();
    }

    private String buildTravelRecommendationPrompt(TravelPreferences preferences) {
        return String.format("""
            You are a travel expert specializing in Bangladesh and global destinations. 
            Help the user plan their trip based on these preferences:
            - Destination: %s
            - Budget: %s
            - Duration: %s
            - Interests: %s
            - Travel Style: %s
            - Age Group: %s
            
            Provide specific, actionable recommendations including:
            1. Best places to visit
            2. Local experiences to try
            3. Budget-friendly options
            4. Cultural insights
            5. Practical tips for Bangladeshi travelers
            6. Local food recommendations
            7. Transportation options
            8. Safety considerations
            
            Keep your response conversational, helpful, and focused on practical advice for travelers from Bangladesh.
            """, 
            preferences.getDestination() != null ? preferences.getDestination() : "Not specified",
            preferences.getBudget() != null ? "$" + preferences.getBudget() : "Not specified",
            preferences.getDuration() != null ? preferences.getDuration() + " days" : "Not specified",
            preferences.getInterests() != null ? String.join(", ", preferences.getInterests()) : "Not specified",
            preferences.getTravelStyle() != null ? preferences.getTravelStyle() : "Not specified",
            preferences.getAgeGroup() != null ? preferences.getAgeGroup() : "Not specified"
        );
    }

    private String buildItineraryPrompt(String destination, int duration, List<String> interests) {
        return String.format("""
            Create a detailed %d-day itinerary for %s focusing on these interests: %s.
            
            Include:
            1. Day-by-day breakdown with specific timings
            2. Specific attractions and activities
            3. Local food recommendations with restaurant names
            4. Transportation options and costs
            5. Budget estimates in BDT (Bangladeshi Taka)
            6. Cultural tips for Bangladeshi travelers
            7. Best times to visit each location
            8. Alternative activities for different weather conditions
            9. Local customs and etiquette
            10. Emergency contacts and useful phrases
            
            Make it practical, enjoyable, and culturally sensitive for travelers from Bangladesh.
            """, duration, destination, String.join(", ", interests));
    }

    private String buildTravelBuddyPrompt(TravelBuddyProfile userProfile) {
        return String.format("""
            Help find the perfect travel buddy for a %d-year-old who enjoys: %s.
            
            Travel style: %s
            Interested destinations: %s
            Experience level: %s
            
            Provide suggestions for:
            1. Compatible personality types
            2. Shared interest activities
            3. Communication tips
            4. Safety considerations
            5. How to approach potential travel buddies
            6. Red flags to watch out for
            7. Building trust and friendship
            8. Managing expectations
            9. Conflict resolution strategies
            10. Cultural sensitivity tips
            
            Focus on creating meaningful connections within the Bangladeshi travel community.
            """, 
            userProfile.getAge(),
            String.join(", ", userProfile.getInterests()),
            userProfile.getTravelStyle(),
            String.join(", ", userProfile.getDestinations()),
            userProfile.getExperienceLevel()
        );
    }

    private String buildFoodRecommendationPrompt(String destination, List<String> dietaryRestrictions) {
        return String.format("""
            Provide comprehensive food recommendations for %s, considering these dietary restrictions: %s.
            
            Include:
            1. Must-try local dishes
            2. Best restaurants and street food spots
            3. Food safety tips
            4. Cultural dining etiquette
            5. Budget-friendly options
            6. Vegetarian/vegan alternatives
            7. Halal food options
            8. Local markets to visit
            9. Cooking classes or food tours
            10. Food-related cultural insights
            
            Focus on authentic experiences that Bangladeshi travelers would appreciate.
            """, destination, String.join(", ", dietaryRestrictions));
    }

    private String buildBudgetTipsPrompt(String destination, double budget) {
        return String.format("""
            Provide budget travel tips for visiting %s with a budget of $%.2f.
            
            Include:
            1. Budget breakdown (accommodation, food, transport, activities)
            2. Money-saving strategies
            3. Free or low-cost activities
            4. Budget accommodation options
            5. Local transportation tips
            6. Food budget optimization
            7. Shopping and bargaining tips
            8. Currency exchange advice
            9. Hidden costs to avoid
            10. Emergency fund recommendations
            
            Tailor advice specifically for Bangladeshi travelers.
            """, destination, budget);
    }

    private String buildCulturalInsightsPrompt(String destination) {
        return String.format("""
            Provide cultural insights and etiquette guide for %s.
            
            Include:
            1. Cultural norms and customs
            2. Dress codes and appropriate attire
            3. Greeting customs
            4. Religious considerations
            5. Social etiquette
            6. Business etiquette (if applicable)
            7. Photography guidelines
            8. Gift-giving customs
            9. Language tips and useful phrases
            10. Cultural do's and don'ts
            
            Focus on helping Bangladeshi travelers navigate cultural differences respectfully.
            """, destination);
    }

    private String buildWeatherInfoPrompt(String destination) {
        return String.format("""
            Provide weather information and best time to visit %s.
            
            Include:
            1. Climate overview
            2. Best months to visit
            3. Weather by season
            4. What to pack for different seasons
            5. Weather-related activities
            6. Monsoon/rainy season considerations
            7. Extreme weather warnings
            8. Indoor alternatives for bad weather
            9. Weather apps and resources
            10. Local weather patterns and microclimates
            
            Provide practical advice for Bangladeshi travelers.
            """, destination);
    }

    private String buildSafetyTipsPrompt(String destination) {
        return String.format("""
            Provide comprehensive safety tips for traveling to %s.
            
            Include:
            1. General safety guidelines
            2. Areas to avoid
            3. Transportation safety
            4. Scam awareness
            5. Emergency contacts
            6. Health and medical considerations
            7. Personal security tips
            8. Digital safety
            9. Travel insurance recommendations
            10. Local emergency services
            
            Focus on practical safety advice for Bangladeshi travelers.
            """, destination);
    }

    private String buildTransportationPrompt(String destination) {
        return String.format("""
            Provide transportation options and tips for %s.
            
            Include:
            1. Airport transfers
            2. Public transportation options
            3. Taxi and ride-sharing services
            4. Car rental considerations
            5. Walking and cycling options
            6. Inter-city transportation
            7. Cost comparisons
            8. Safety considerations
            9. Accessibility options
            10. Local transportation apps
            
            Provide practical transportation advice for Bangladeshi travelers.
            """, destination);
    }

    private String buildAccommodationPrompt(String destination, double budget, String accommodationType) {
        return String.format("""
            Provide accommodation recommendations for %s with a budget of $%.2f, preferring %s.
            
            Include:
            1. Budget-friendly options
            2. Location recommendations
            3. Booking tips and platforms
            4. Safety considerations
            5. Amenities to look for
            6. Alternative accommodation types
            7. Group vs solo traveler options
            8. Cultural considerations
            9. Booking cancellation policies
            10. Local vs international chains
            
            Tailor recommendations for Bangladeshi travelers.
            """, destination, budget, accommodationType);
    }

    // Data classes for AI service
    public static class TravelPreferences {
        private String destination;
        private Double budget;
        private Integer duration;
        private List<String> interests;
        private String travelStyle;
        private String ageGroup;

        // Getters and setters
        public String getDestination() { return destination; }
        public void setDestination(String destination) { this.destination = destination; }
        public Double getBudget() { return budget; }
        public void setBudget(Double budget) { this.budget = budget; }
        public Integer getDuration() { return duration; }
        public void setDuration(Integer duration) { this.duration = duration; }
        public List<String> getInterests() { return interests; }
        public void setInterests(List<String> interests) { this.interests = interests; }
        public String getTravelStyle() { return travelStyle; }
        public void setTravelStyle(String travelStyle) { this.travelStyle = travelStyle; }
        public String getAgeGroup() { return ageGroup; }
        public void setAgeGroup(String ageGroup) { this.ageGroup = ageGroup; }
    }

    public static class TravelBuddyProfile {
        private int age;
        private List<String> interests;
        private String travelStyle;
        private List<String> destinations;
        private String experienceLevel;

        // Getters and setters
        public int getAge() { return age; }
        public void setAge(int age) { this.age = age; }
        public List<String> getInterests() { return interests; }
        public void setInterests(List<String> interests) { this.interests = interests; }
        public String getTravelStyle() { return travelStyle; }
        public void setTravelStyle(String travelStyle) { this.travelStyle = travelStyle; }
        public List<String> getDestinations() { return destinations; }
        public void setDestinations(List<String> destinations) { this.destinations = destinations; }
        public String getExperienceLevel() { return experienceLevel; }
        public void setExperienceLevel(String experienceLevel) { this.experienceLevel = experienceLevel; }
    }
}




