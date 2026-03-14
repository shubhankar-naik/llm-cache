package com.llmcache.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks API usage per key.
 * Phase 1: In-memory (resets on restart)
 * Phase 2: Will persist to Supabase
 */
@Service
public class UsageTrackingService {

    private static final Logger log = LoggerFactory.getLogger(UsageTrackingService.class);

    // apiKey -> stats
    private final Map<String, ApiKeyStats> usageMap = new ConcurrentHashMap<>();

    public void track(String apiKey, boolean cacheHit) {
        ApiKeyStats stats = usageMap.computeIfAbsent(apiKey, k -> new ApiKeyStats());
        stats.totalRequests.incrementAndGet();
        if (cacheHit) {
            stats.cacheHits.incrementAndGet();
        } else {
            stats.cacheMisses.incrementAndGet();
        }
        log.debug("Tracked request for key: {} | hit: {}", apiKey, cacheHit);
    }

    public UsageStats getUsage(String apiKey) {
        ApiKeyStats stats = usageMap.getOrDefault(apiKey, new ApiKeyStats());
        long total = stats.totalRequests.get();
        long hits = stats.cacheHits.get();
        long misses = stats.cacheMisses.get();
        double hitRate = total > 0 ? (double) hits / total * 100 : 0;

        return new UsageStats(total, hits, misses, Math.round(hitRate * 100.0) / 100.0);
    }

    // Inner classes
    private static class ApiKeyStats {
        AtomicLong totalRequests = new AtomicLong(0);
        AtomicLong cacheHits = new AtomicLong(0);
        AtomicLong cacheMisses = new AtomicLong(0);
    }

    public record UsageStats(
        long totalRequests,
        long cacheHits,
        long cacheMisses,
        double hitRatePercent
    ) {}
}
