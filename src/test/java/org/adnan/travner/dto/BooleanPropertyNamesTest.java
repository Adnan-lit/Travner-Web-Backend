package org.adnan.travner.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lombok turns {@code boolean isPublic} into {@code isPublic()}, which Jackson names "public".
 * The frontend uses the "isX" names, so each DTO pins them and must not also emit the short name.
 */
class BooleanPropertyNamesTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void responsesUseIsPrefixedNamesOnly() throws Exception {
        assertNames(new LocalGuideDTO(), "isAvailable", "available");
        assertNames(new ItineraryDTO(), "isPublic", "public");
        assertNames(new ItineraryDTO(), "isTemplate", "template");
        assertNames(new ChatMessageDTO(), "isEdited", "edited");
        assertNames(new ChatConversationDTO(), "isActive", "active");
        assertNames(new TypingIndicatorDTO(), "isTyping", "typing");
    }

    @Test
    void itineraryRequestHonoursPrivateFlag() throws Exception {
        ItineraryRequest request = mapper.readValue("{\"isPublic\":false,\"isTemplate\":true}", ItineraryRequest.class);

        assertThat(request.isPublic()).isFalse();
        assertThat(request.isTemplate()).isTrue();
    }

    private void assertNames(Object dto, String expected, String forbidden) throws Exception {
        JsonNode json = mapper.valueToTree(dto);
        assertThat(json.has(expected)).as("%s has %s", dto.getClass().getSimpleName(), expected).isTrue();
        assertThat(json.has(forbidden)).as("%s has no %s", dto.getClass().getSimpleName(), forbidden).isFalse();
    }
}
