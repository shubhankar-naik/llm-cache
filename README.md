# LLM Cache API

A drop-in caching layer for any OpenAI-compatible LLM provider. Reduce your LLM costs by up to 40% by caching semantically similar responses.

Unlike basic caches that only match identical requests, this API uses **embeddings and cosine similarity** to detect near-identical prompts — so "What is Java?" and "Can you explain Java?" return the same cached response.

## How it works

```
Your App → LLM Cache API → similarity check against cached embeddings
                         → (hit, similarity >= 90%) → return cached response instantly, $0 cost
                         → (miss)                   → forward to LLM → cache → return
```

## Compatible LLM Providers

Just change the URL in config — no code changes needed:

| Provider | URL | Cost |
|----------|-----|------|
| Ollama (local) | `http://localhost:11434/v1/chat/completions` | Free |
| OpenAI | `https://api.openai.com/v1/chat/completions` | Paid |
| Groq | `https://api.groq.com/openai/v1/chat/completions` | Free tier |
| Together AI | `https://api.together.xyz/v1/chat/completions` | Free tier |
| OpenRouter | `https://openrouter.ai/api/v1/chat/completions` | Free tier |
| Mistral | `https://api.mistral.ai/v1/chat/completions` | Free tier |

## Quick Start (Development — 100% Free)

### 1. Install Ollama
Download from [ollama.com](https://ollama.com), then pull the required models:
```bash
# LLM model
ollama pull llama3.2

# Embedding model for semantic similarity
ollama pull nomic-embed-text

# Start Ollama
ollama serve
```

### 2. Clone and run
```bash
git clone <your-repo>
cd llm-cache-api
./mvnw spring-boot:run
```
Server starts at `http://localhost:8080` with dev profile active by default.

### 3. Call the API

Just change your base URL — everything else stays the same:

```python
# Before (direct OpenAI)
client = OpenAI(base_url="https://api.openai.com/v1")

# After (with caching) - just change base_url
client = OpenAI(
    base_url="http://localhost:8080/v1",
    api_key="test-key-123"
)

# Your code stays exactly the same
response = client.chat.completions.create(
    model="llama3.2",
    messages=[{"role": "user", "content": "What is Java?"}]
)

# Two extra fields in response
print(response.cache_hit)   # True = free, False = charged
print(response.cache_key)   # key used for this cache entry
```

```bash
# Or with curl
curl -X POST http://localhost:8080/v1/chat/completions \
  -H "X-API-Key: test-key-123" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "llama3.2",
    "messages": [{"role": "user", "content": "What is Java?"}]
  }'
```

### 4. Check your savings
```bash
curl http://localhost:8080/v1/usage \
  -H "X-API-Key: test-key-123"
```

```json
{
  "api_key": "test****-123",
  "total_requests": 100,
  "cache_hits": 43,
  "cache_misses": 57,
  "hit_rate_percent": 43.0,
  "estimated_savings": {
    "requests_saved": 43,
    "estimated_usd_saved": 0.22
  }
}
```

## Running in Production

Switch to the prod profile which points to OpenAI:
```bash
export OPENAI_API_KEY=sk-your-key-here
./mvnw spring-boot:run -Dspring.profiles.active=prod
```

## Endpoints

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | `/v1/chat/completions` | Required | Cached chat completions |
| GET | `/v1/usage` | Required | Usage stats and savings |
| GET | `/health` | None | Health check |

## Authentication

Pass your API key in either format:
```bash
-H "X-API-Key: test-key-123"
# or
-H "Authorization: Bearer test-key-123"
```

To add more API keys, update `application.properties`:
```properties
app.api-keys=test-key-123,dev-key-456,new-key-789
```

## Cache Control

Skip cache for a specific request by passing `use_cache: false`:
```json
{
  "model": "llama3.2",
  "messages": [{"role": "user", "content": "What is the current time?"}],
  "use_cache": false
}
```

## Tuning Similarity Threshold

Control how aggressively the cache matches similar prompts in `application-dev.properties`:
```properties
# 1.0 = exact match only
# 0.90 = 90% similar = cache hit (default)
# 0.80 = more aggressive caching
embedding.similarity.threshold=0.90
```

## Tech Stack

| Layer | Technology |
|-------|-----------|
| Language | Java 21 |
| Framework | Spring Boot 3.3 |
| Cache | Caffeine (in-memory) |
| Embeddings | Ollama nomic-embed-text (dev) |
| Similarity | Cosine similarity via Apache Commons Math |
| HTTP Client | Spring WebFlux |

## Roadmap

- **Phase 1 (current)** — Semantic caching, in-memory store, Ollama for dev
- **Phase 2** — Upstash Redis, Supabase, Hugging Face embeddings, Oracle Cloud hosting, Lemon Squeezy payments
