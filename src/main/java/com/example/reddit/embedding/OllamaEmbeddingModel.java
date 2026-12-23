package com.example.reddit.embedding;

import com.example.reddit.config.EmbeddingConfig;
import com.example.reddit.analysis.LocalModelRequestGate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@ApplicationScoped
public class OllamaEmbeddingModel implements EmbeddingModel {
    private static final Logger LOG = Logger.getLogger(OllamaEmbeddingModel.class);
    private static final long MAX_RETRY_DELAY_MS = 30_000L;

    private final OllamaEmbeddingApi api;
    private final ObjectMapper objectMapper;
    private final EmbeddingConfig config;
    private final LocalModelRequestGate requestGate;

    public OllamaEmbeddingModel(
            @RestClient OllamaEmbeddingApi api,
            ObjectMapper objectMapper,
            EmbeddingConfig config,
            LocalModelRequestGate requestGate) {
        this.api = api;
        this.objectMapper = objectMapper;
        this.config = config;
        this.requestGate = requestGate;
    }

    @Override
    public List<float[]> embed(String model, List<String> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        OllamaEmbeddingRequest request = new OllamaEmbeddingRequest(model, List.copyOf(inputs), "float");
        int maxRetries = Math.max(0, config.maxRetries());
        EmbeddingModelException lastFailure = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            long started = System.nanoTime();
            LOG.infof("Ollama embedding request model=%s inputs=%d attempt=%d",
                    model, inputs.size(), attempt + 1);
            if (config.logPayloads()) {
                LOG.infof("Ollama embedding request payload=%s", safeJson(request));
            }
            try (LocalModelRequestGate.Permit ignored = requestGate.acquire();
                    Response response = api.embed(request, "Bearer " + config.apiKey())) {
                int status = response.getStatus();
                String rawBody = response.readEntity(String.class);
                long durationMs = (System.nanoTime() - started) / 1_000_000L;
                LOG.infof("Ollama embedding response status=%d durationMs=%d", status, durationMs);
                if (config.logPayloads()) {
                    LOG.infof("Ollama embedding response payload=%s", rawBody);
                }
                if (status >= 200 && status < 300) {
                    return parse(rawBody, inputs.size());
                }
                boolean retryable = status == 429 || status >= 500;
                lastFailure = new EmbeddingModelException(
                        "Ollama embedding request failed with HTTP " + status + providerError(rawBody));
                if (!retryable) {
                    throw lastFailure;
                }
            } catch (ProcessingException exception) {
                lastFailure = new EmbeddingModelException("Ollama embedding transport failure", exception);
                LOG.warnf(exception, "Ollama embedding transport failure attempt=%d", attempt + 1);
            }

            if (attempt < maxRetries) {
                sleep(backoff(attempt));
            }
        }
        throw lastFailure == null
                ? new EmbeddingModelException("Ollama embedding request failed")
                : lastFailure;
    }

    private List<float[]> parse(String rawBody, int expectedCount) {
        try {
            JsonNode data = objectMapper.readTree(rawBody).path("data");
            if (!data.isArray()) {
                throw new EmbeddingModelException("Ollama embedding response has no data array");
            }
            List<IndexedVector> indexed = new ArrayList<>();
            for (JsonNode item : data) {
                JsonNode values = item.path("embedding");
                if (!values.isArray()) {
                    throw new EmbeddingModelException("Ollama embedding response item has no vector");
                }
                float[] vector = new float[values.size()];
                for (int index = 0; index < values.size(); index++) {
                    float value = (float) values.get(index).asDouble();
                    if (!Float.isFinite(value)) {
                        throw new EmbeddingModelException("Ollama embedding contains a non-finite value");
                    }
                    vector[index] = value;
                }
                if (vector.length != config.dimensions()) {
                    throw new EmbeddingModelException(
                            "Embedding dimension mismatch: expected " + config.dimensions()
                                    + " but received " + vector.length);
                }
                indexed.add(new IndexedVector(item.path("index").asInt(indexed.size()), vector));
            }
            if (indexed.size() != expectedCount) {
                throw new EmbeddingModelException(
                        "Embedding count mismatch: expected " + expectedCount
                                + " but received " + indexed.size());
            }
            indexed.sort(Comparator.comparingInt(IndexedVector::index));
            return indexed.stream().map(IndexedVector::vector).toList();
        } catch (JsonProcessingException exception) {
            throw new EmbeddingModelException("Ollama returned invalid embedding JSON", exception);
        }
    }

    private long backoff(int attempt) {
        long base = Math.max(0L, config.retryDelay());
        int shift = Math.min(attempt, 16);
        if (base > (MAX_RETRY_DELAY_MS >> shift)) {
            return MAX_RETRY_DELAY_MS;
        }
        return Math.min(base << shift, MAX_RETRY_DELAY_MS);
    }

    private static void sleep(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new EmbeddingModelException("Interrupted while retrying Ollama embeddings", exception);
        }
    }

    private String safeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            return "<unserializable>";
        }
    }

    private static String providerError(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String compact = body.replaceAll("\\s+", " ").trim();
        return ": " + compact.substring(0, Math.min(compact.length(), 500));
    }

    private record IndexedVector(int index, float[] vector) {
    }
}
