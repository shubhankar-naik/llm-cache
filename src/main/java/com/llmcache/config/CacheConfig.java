package com.llmcache.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * Explicitly configures the Caffeine cache manager.
 * This ensures "llmResponses" cache is pre-registered and
 * available when CacheManager.getCache("llmResponses") is called.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    @Value("${cache.max-size:1000}")
    private int maxSize;

    @Value("${cache.expire-hours:24}")
    private int expireHours;

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager("llmResponses");
        cacheManager.setCaffeine(
            Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfterWrite(expireHours, TimeUnit.HOURS)
                .recordStats() // enables hit/miss stats for future use
        );
        return cacheManager;
    }
}
