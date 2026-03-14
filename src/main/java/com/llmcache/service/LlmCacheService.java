package com.llmcache.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmcache.model.ChatRequest;
import com.llmcache.model.ChatResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.ArrayList;
import java.util.List;

@Service
public class LlmCacheService {

    private static final Logger log = LoggerFactory.getLogger(LlmCacheService.class);

    private final WebClient webClient;
    private final CacheKeyService cacheKeyService;
    private final UsageTrackingService usageTrackingService;
    private final ObjectMapper objectMapper;
    private final Cache cache;

    @Value("${llm.api.key}")
    private String llmApiKey;

    @Value("${llm.api.url}")
    private String llmApiUrl;

    public LlmCacheService(WebClient.Builder webClientBuilder,
                           CacheKeyService cacheKeyService,
                           UsageTrackingService usageTrackingService,
                           ObjectMapper objectMapper,
                           CacheManager cacheManager) {
        this.webClient = webClientBuilder.build();
        this.cacheKeyService = cacheKeyService;
        this.usageTrackingService = usageTrackingService;
        this.objectMapper = objectMapper;
        // Directly grab the Caffeine cache — no proxy issues
        this.cache = cacheManager.getCache("llmResponses");
    }

    public ChatResponse handleRequest(ChatRequest request, String apiKey) {
        String cacheKey = cacheKeyService.findOrCreateKey(request);

        // Developer opted out of cache
        if (Boolean.FALSE.equals(request.getUseCache())) {
            log.debug("Cache bypassed for key: {}", cacheKey);
            ChatResponse response = forwardToLlm(request);
            response.setCacheHit(false);
            response.setCacheKey(cacheKey);
            usageTrackingService.track(apiKey, false);
            return response;
        }

        // Try cache directly via CacheManager — no proxy bypass issue
        ChatResponse cached = cache.get(cacheKey, ChatResponse.class);
        if (cached != null) {
            log.debug("Cache HIT for key: {}", cacheKey);
            cached.setCacheHit(true);
            cached.setCacheKey(cacheKey);
            usageTrackingService.track(apiKey, true);
            return cached;
        }

        // Cache miss - forward to LLM
        log.debug("Cache MISS for key: {}", cacheKey);
        ChatResponse response = forwardToLlm(request);
        response.setCacheHit(false);
        response.setCacheKey(cacheKey);

        // Store directly in cache
        cache.put(cacheKey, response);
        log.debug("Stored in cache with key: {}", cacheKey);

        usageTrackingService.track(apiKey, false);
        return response;
    }

    /**
     * Forwards request to the configured LLM provider.
     * Compatible with any OpenAI-format provider:
     * Ollama, OpenAI, Groq, Together AI, OpenRouter, Mistral
     */
    private ChatResponse forwardToLlm(ChatRequest request) {
        try {
            String rawResponse = webClient.post()
                    .uri(llmApiUrl)
                    .header("Authorization", "Bearer " + llmApiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            return normalizeResponse(rawResponse);

        } catch (WebClientResponseException e) {
            log.error("LLM API error: {} - {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("LLM API error: " + e.getMessage(), e);
        }
    }

    private ChatResponse normalizeResponse(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            ChatResponse response = new ChatResponse();
            response.setId(getTextSafely(root, "id", "generated-id"));
            response.setObject(getTextSafely(root, "object", "chat.completion"));
            response.setModel(getTextSafely(root, "model", "unknown"));
            response.setCreated(root.has("created") ? root.get("created").asLong() : System.currentTimeMillis());

            List<ChatResponse.Choice> choices = new ArrayList<>();
            if (root.has("choices")) {
                root.get("choices").forEach(choiceNode -> {
                    ChatResponse.Choice choice = new ChatResponse.Choice();
                    choice.setIndex(choiceNode.has("index") ? choiceNode.get("index").asInt() : 0);
                    choice.setFinishReason(getTextSafely(choiceNode, "finish_reason", "stop"));
                    if (choiceNode.has("message")) {
                        JsonNode messageNode = choiceNode.get("message");
                        choice.setMessage(new ChatRequest.Message(
                            getTextSafely(messageNode, "role", "assistant"),
                            getTextSafely(messageNode, "content", "")
                        ));
                    }
                    choices.add(choice);
                });
            }
            response.setChoices(choices);

            if (root.has("usage")) {
                JsonNode u = root.get("usage");
                response.setUsage(new ChatResponse.Usage(
                    u.has("prompt_tokens") ? u.get("prompt_tokens").asInt() : 0,
                    u.has("completion_tokens") ? u.get("completion_tokens").asInt() : 0,
                    u.has("total_tokens") ? u.get("total_tokens").asInt() : 0
                ));
            }

            return response;

        } catch (Exception e) {
            log.error("Failed to parse LLM response: {}", e.getMessage());
            throw new RuntimeException("Failed to parse LLM response", e);
        }
    }

    private String getTextSafely(JsonNode node, String field, String defaultValue) {
        return node.has(field) ? node.get(field).asText() : defaultValue;
    }
}
