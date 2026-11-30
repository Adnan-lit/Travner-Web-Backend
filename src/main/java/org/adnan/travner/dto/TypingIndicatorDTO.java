package org.adnan.travner.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TypingIndicatorDTO {
    private String conversationId;
    private String userId;
    private String username;
    @JsonProperty("isTyping")
    @Getter(onMethod_ = @JsonProperty("isTyping"))
    private boolean isTyping;
    private long timestamp;
}







