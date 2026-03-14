package com.llmcache.controller;

import com.llmcache.model.ChatRequest;
import com.llmcache.model.ChatResponse;
import com.llmcache.service.LlmCacheService;
import com.llmcache.service.UsageTrackingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1")
public class CacheController {

    private final LlmCacheService llmCacheService;
    private final UsageTrackingService usageTrackingService;

    public CacheController(LlmCacheService llmCacheService,
                           UsageTrackingService usageTrackingService) {
        this.llmCacheService = llmCacheService;
        this.usageTrackingService = usageTrackingService;
    }

    /**
     * Main endpoint - drop-in replacement for OpenAI's chat completions
     * Just change your base URL from api.openai.com to your server
     */
    @PostMapping("/chat/completions")
    public ResponseEntity<ChatResponse> chatCompletions(
            @Valid @RequestBody ChatRequest request,
            HttpServletRequest httpRequest) {

        String apiKey = (String) httpRequest.getAttribute("apiKey");
        ChatResponse response = llmCacheService.handleRequest(request, apiKey);
        return ResponseEntity.ok(response);
    }

    /**
     * Usage stats for the authenticated API key
     */
    @GetMapping("/usage")
    public ResponseEntity<Map<String, Object>> getUsage(HttpServletRequest httpRequest) {
        String apiKey = (String) httpRequest.getAttribute("apiKey");
        UsageTrackingService.UsageStats stats = usageTrackingService.getUsage(apiKey);

        return ResponseEntity.ok(Map.of(
            "api_key", maskApiKey(apiKey),
            "total_requests", stats.totalRequests(),
            "cache_hits", stats.cacheHits(),
            "cache_misses", stats.cacheMisses(),
            "hit_rate_percent", stats.hitRatePercent(),
            "estimated_savings", estimateSavings(stats.cacheHits())
        ));
    }

    /**
     * Health check - no auth required
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "ok",
            "service", "LLM Cache API",
            "version", "1.0.0-phase1"
        ));
    }

    // Helpers
    private String maskApiKey(String key) {
        if (key == null || key.length() < 8) return "***";
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }

    private Map<String, Object> estimateSavings(long cacheHits) {
        // Average OpenAI GPT-4o cost per request ~$0.005
        double savedUsd = cacheHits * 0.005;
        return Map.of(
            "requests_saved", cacheHits,
            "estimated_usd_saved", Math.round(savedUsd * 100.0) / 100.0
        );
    }
}
