package com.llmcache.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmcache.model.ChatRequest;
import org.apache.commons.math3.linear.ArrayRealVector;
import org.apache.commons.math3.linear.RealVector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generates cache keys from requests using semantic embeddings.
 *
 * How it works:
 * 1. Convert the prompt into an embedding (list of floats representing meaning)
 * 2. Compare against stored embeddings using cosine similarity
 * 3. If similarity >= threshold → cache hit (semantically same question)
 * 4. If similarity < threshold → cache miss (different enough question)
 *
 * This means "What is Java?" and "Can you explain Java?" → same cache entry
 */
@Service
public class CacheKeyService {

    private static final Logger log = LoggerFactory.getLogger(CacheKeyService.class);

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    @Value("${embedding.api.url}")
    private String embeddingApiUrl;

    @Value("${embedding.model}")
    private String embeddingModel;

    @Value("${embedding.api.key:ollama}")
    private String embeddingApiKey;

    @Value("${embedding.similarity.threshold:0.90}")
    private double similarityThreshold;

    // In-memory store of embeddings: cacheKey -> embedding vector
    // Phase 2: this moves to Supabase with pgvector
    private final ConcurrentHashMap<String, double[]> embeddingStore = new ConcurrentHashMap<>();

    public CacheKeyService(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        this.webClient = webClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    /**
     * Finds a matching cache key for the request using semantic similarity.
     * Returns the matching key if found, or generates a new one if not.
     */
    public String findOrCreateKey(ChatRequest request) {
        String promptText = extractPromptText(request);

        // Get embedding for this request
        double[] embedding = getEmbedding(promptText);

        if (embedding == null) {
            // Embedding service unavailable - fall back to exact hash
            log.warn("Embedding service unavailable, falling back to exact hash");
            return exactHash(request);
        }

        // Compare against all stored embeddings
        for (Map.Entry<String, double[]> entry : embeddingStore.entrySet()) {
            double similarity = cosineSimilarity(embedding, entry.getValue());
            log.debug("Similarity with key {}: {}", entry.getKey(), similarity);

            if (similarity >= similarityThreshold) {
                log.debug("Semantic cache hit! Similarity: {}", similarity);
                return entry.getKey(); // Return existing key = cache hit
            }
        }

        // No similar entry found - create new key and store embedding
        String newKey = exactHash(request);
        embeddingStore.put(newKey, embedding);
        log.debug("New cache key created: {}", newKey);
        return newKey;
    }

    /**
     * Extracts all message content into a single string for embedding.
     * Includes model so different models don't share cache entries.
     */
    private String extractPromptText(ChatRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.getModel()).append(" ");
        request.getMessages().forEach(msg ->
            sb.append(msg.getRole())
              .append(": ")
              .append(msg.getContent().trim())
              .append(" ")
        );
        return sb.toString().trim();
    }

    /**
     * Calls the embedding API (Ollama in dev, Hugging Face in prod)
     * and returns the embedding vector.
     */
    private double[] getEmbedding(String text) {
        try {
            // Ollama embedding request format
            Map<String, String> requestBody = Map.of(
                "model", embeddingModel,
                "prompt", text
            );

            String responseJson = webClient.post()
                    .uri(embeddingApiUrl)
                    .header("Authorization", "Bearer " + embeddingApiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            return parseEmbedding(responseJson);

        } catch (Exception e) {
            log.error("Failed to get embedding: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Parses embedding from response JSON.
     * Handles both Ollama format: {"embedding": [...]}
     * and Hugging Face format: [[...]]
     */
    private double[] parseEmbedding(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);

            // Ollama format: {"embedding": [0.1, 0.2, ...]}
            if (root.has("embedding")) {
                JsonNode embeddingNode = root.get("embedding");
                return parseDoubleArray(embeddingNode);
            }

            // Hugging Face format: [[0.1, 0.2, ...]]
            if (root.isArray() && root.get(0).isArray()) {
                return parseDoubleArray(root.get(0));
            }

            log.error("Unknown embedding response format: {}", json);
            return null;

        } catch (Exception e) {
            log.error("Failed to parse embedding response: {}", e.getMessage());
            return null;
        }
    }

    private double[] parseDoubleArray(JsonNode arrayNode) {
        double[] result = new double[arrayNode.size()];
        for (int i = 0; i < arrayNode.size(); i++) {
            result[i] = arrayNode.get(i).asDouble();
        }
        return result;
    }

    /**
     * Cosine similarity between two vectors.
     * Returns value between -1 and 1, where 1 = identical direction.
     * We use Apache Commons Math for the vector operations.
     */
    private double cosineSimilarity(double[] a, double[] b) {
        if (a.length != b.length) {
            log.warn("Embedding dimension mismatch: {} vs {}", a.length, b.length);
            return 0.0;
        }
        RealVector vectorA = new ArrayRealVector(a);
        RealVector vectorB = new ArrayRealVector(b);
        return (vectorA.dotProduct(vectorB)) /
               (vectorA.getNorm() * vectorB.getNorm());
    }

    /**
     * Fallback: exact SHA-256 hash when embedding service is unavailable.
     * Same as original Phase 1 approach.
     */
    private String exactHash(ChatRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.getModel()).append("|");
        request.getMessages().forEach(msg ->
            sb.append(msg.getRole())
              .append(":")
              .append(msg.getContent().trim().toLowerCase())
              .append("|")
        );
        if (request.getTemperature() != null) {
            sb.append("temp:").append(request.getTemperature());
        }
        return sha256(sb.toString());
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}
