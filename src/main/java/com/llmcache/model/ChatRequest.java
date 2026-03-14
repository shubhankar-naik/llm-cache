package com.llmcache.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Request model - matches OpenAI's chat completion request format
 * so developers can swap your API in with minimal code changes
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRequest {

    @NotBlank(message = "Model is required")
    private String model;

    @NotNull(message = "Messages are required")
    private List<Message> messages;

    // Optional OpenAI params - passed through as-is
    private Double temperature;

    @JsonProperty("max_tokens")
    private Integer maxTokens;

    @JsonProperty("top_p")
    private Double topP;

    // Cache control - developer can set false to skip cache
    @JsonProperty("use_cache")
    private Boolean useCache = true;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Message {
        @NotBlank
        private String role;

        @NotBlank
        private String content;
    }
}
