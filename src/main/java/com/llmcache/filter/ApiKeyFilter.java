package com.llmcache.filter;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Validates API keys on every request.
 * Phase 1: Keys hardcoded in application.properties
 * Phase 2: Will check against Supabase database
 */
@Component
public class ApiKeyFilter implements Filter {

    @Value("${app.api-keys}")
    private String apiKeysConfig;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String path = httpRequest.getRequestURI();

        // Skip auth for health check and docs
        if (path.equals("/health") || path.equals("/v1/health") || path.startsWith("/docs")) {
            chain.doFilter(request, response);
            return;
        }

        // Get API key from header
        String apiKey = httpRequest.getHeader("X-API-Key");
        if (apiKey == null || apiKey.isBlank()) {
            // Also check Authorization: Bearer <key> format
            String authHeader = httpRequest.getHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                apiKey = authHeader.substring(7);
            }
        }

        // Validate
        List<String> validKeys = Arrays.asList(apiKeysConfig.split(","));
        if (apiKey == null || !validKeys.contains(apiKey.trim())) {
            httpResponse.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            httpResponse.setContentType("application/json");
            httpResponse.getWriter().write("""
                {
                    "error": "Invalid or missing API key",
                    "hint": "Pass your key as X-API-Key header or Authorization: Bearer <key>"
                }
                """);
            return;
        }

        // Store API key in request for downstream use
        httpRequest.setAttribute("apiKey", apiKey.trim());
        chain.doFilter(request, response);
    }
}
