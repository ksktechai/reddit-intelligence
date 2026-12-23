package com.example.reddit.rag;

import com.example.reddit.analysis.LocalModelRequestGate;
import com.example.reddit.analysis.OllamaChatRequest;
import com.example.reddit.analysis.OllamaMessage;
import com.example.reddit.analysis.OllamaOpenAiApi;
import com.example.reddit.config.AnalysisConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import java.util.List;

@ApplicationScoped
public class OllamaRagAnswerModel implements RagAnswerModel {
    private static final Logger LOG = Logger.getLogger(OllamaRagAnswerModel.class);
    private static final long MAX_RETRY_DELAY_MS = 30_000L;

    private final OllamaOpenAiApi api;
    private final ObjectMapper objectMapper;
    private final AnalysisConfig config;
    private final RagSchemas schemas;
    private final RagPromptFactory prompts;
    private final LocalModelRequestGate requestGate;

    public OllamaRagAnswerModel(
            @RestClient OllamaOpenAiApi api,
            ObjectMapper objectMapper,
            AnalysisConfig config,
            RagSchemas schemas,
            RagPromptFactory prompts,
            LocalModelRequestGate requestGate) {
        this.api = api;
        this.objectMapper = objectMapper;
        this.config = config;
        this.schemas = schemas;
        this.prompts = prompts;
        this.requestGate = requestGate;
    }

    @Override
    public RagAnswerCandidate answer(
            String model,
            String question,
            List<RagContextItem> context) {
        JsonNode schema = schemas.answerSchema();
        List<OllamaMessage> messages = prompts.messages(question, context, schema);
        int maxRetries = Math.max(0, config.maxRetries());
        RagModelException lastFailure = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            OllamaChatRequest request = new OllamaChatRequest(
                    model,
                    messages,
                    false,
                    config.temperature(),
                    42,
                    Math.min(config.maxOutputTokens(), 4_000),
                    "low",
                    responseFormat(schema));
            long started = System.nanoTime();
            LOG.infof("Ollama RAG request model=%s sources=%d attempt=%d",
                    model, context.size(), attempt + 1);
            if (config.logPayloads()) {
                LOG.infof("Ollama RAG request payload=%s", safeJson(request));
            }
            try (LocalModelRequestGate.Permit ignored = requestGate.acquire();
                    Response response = api.chat(request, "Bearer " + config.apiKey())) {
                int status = response.getStatus();
                String rawBody = response.readEntity(String.class);
                long durationMs = (System.nanoTime() - started) / 1_000_000L;
                LOG.infof("Ollama RAG response status=%d durationMs=%d", status, durationMs);
                if (config.logPayloads()) {
                    LOG.infof("Ollama RAG response payload=%s", rawBody);
                }
                if (status >= 200 && status < 300) {
                    try {
                        return parse(rawBody);
                    } catch (JsonProcessingException | IllegalArgumentException exception) {
                        lastFailure = new RagModelException(
                                "Ollama returned invalid structured RAG output", exception);
                        LOG.warnf("Invalid Ollama RAG output attempt=%d error=\"%s\"",
                                attempt + 1, compact(exception.getMessage()));
                    }
                } else {
                    boolean retryable = status == 429 || status >= 500;
                    lastFailure = new RagModelException(
                            "Ollama RAG request failed with HTTP " + status + providerError(rawBody));
                    if (!retryable) {
                        throw lastFailure;
                    }
                }
            } catch (ProcessingException exception) {
                lastFailure = new RagModelException("Ollama RAG transport failure", exception);
                LOG.warnf(exception, "Ollama RAG transport failure attempt=%d", attempt + 1);
            }
            if (attempt < maxRetries) {
                sleep(backoff(attempt));
            }
        }
        throw lastFailure == null ? new RagModelException("Ollama RAG request failed") : lastFailure;
    }

    private RagAnswerCandidate parse(String rawBody) throws JsonProcessingException {
        JsonNode envelope = objectMapper.readTree(rawBody);
        JsonNode choice = envelope.path("choices").path(0);
        String finishReason = choice.path("finish_reason").asText("unknown");
        JsonNode content = choice.path("message").path("content");
        if ("length".equalsIgnoreCase(finishReason)) {
            throw new IllegalArgumentException("Ollama truncated the RAG response");
        }
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new IllegalArgumentException("Ollama RAG response has no content");
        }
        return objectMapper.readValue(content.asText(), RagAnswerCandidate.class);
    }

    private ObjectNode responseFormat(JsonNode schema) {
        ObjectNode responseFormat = objectMapper.createObjectNode();
        responseFormat.put("type", "json_schema");
        ObjectNode jsonSchema = responseFormat.putObject("json_schema");
        jsonSchema.put("name", "reddit_rag_answer");
        jsonSchema.put("strict", true);
        jsonSchema.set("schema", schema);
        return responseFormat;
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
            throw new RagModelException("Interrupted while retrying Ollama RAG", exception);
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

    private static String compact(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        String compact = value.replaceAll("\\s+", " ").trim();
        return compact.substring(0, Math.min(compact.length(), 500));
    }
}
