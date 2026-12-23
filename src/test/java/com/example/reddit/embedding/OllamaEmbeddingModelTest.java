package com.example.reddit.embedding;

import com.example.reddit.analysis.LocalModelRequestGate;
import com.example.reddit.config.EmbeddingConfig;
import com.example.reddit.config.LocalModelConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OllamaEmbeddingModelTest {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private OllamaEmbeddingApi api;
    private EmbeddingConfig config;
    private OllamaEmbeddingModel model;

    @BeforeEach
    void setUp() {
        api = mock(OllamaEmbeddingApi.class);
        config = mock(EmbeddingConfig.class);
        when(config.apiKey()).thenReturn("test-key");
        when(config.dimensions()).thenReturn(768);
        when(config.maxRetries()).thenReturn(0);
        LocalModelConfig local = mock(LocalModelConfig.class);
        when(local.maxConcurrentRequests()).thenReturn(1);
        model = new OllamaEmbeddingModel(
                api,
                objectMapper,
                config,
                new LocalModelRequestGate(local));
    }

    @Test
    void parsesBatchVectorsInProviderIndexOrder() throws Exception {
        ObjectNode envelope = objectMapper.createObjectNode();
        ArrayNode data = envelope.putArray("data");
        data.add(item(1, 2.0f));
        data.add(item(0, 1.0f));
        Response successful = response(200, objectMapper.writeValueAsString(envelope));
        when(api.embed(any(), eq("Bearer test-key"))).thenReturn(successful);

        List<float[]> result = model.embed("nomic-embed-text:latest", List.of("one", "two"));

        assertEquals(2, result.size());
        assertEquals(1.0f, result.get(0)[0]);
        assertEquals(2.0f, result.get(1)[0]);
        ArgumentCaptor<OllamaEmbeddingRequest> request = ArgumentCaptor.forClass(OllamaEmbeddingRequest.class);
        verify(api).embed(request.capture(), eq("Bearer test-key"));
        assertEquals("float", request.getValue().encodingFormat());
    }

    @Test
    void rejectsUnexpectedVectorDimensions() throws Exception {
        ObjectNode envelope = objectMapper.createObjectNode();
        ArrayNode data = envelope.putArray("data");
        ObjectNode item = data.addObject();
        item.put("index", 0);
        item.putArray("embedding").add(1.0);
        Response successful = response(200, objectMapper.writeValueAsString(envelope));
        when(api.embed(any(), eq("Bearer test-key"))).thenReturn(successful);

        assertThrows(EmbeddingModelException.class,
                () -> model.embed("wrong-model", List.of("one")));
    }

    private ObjectNode item(int index, float first) {
        ObjectNode item = objectMapper.createObjectNode();
        item.put("index", index);
        ArrayNode vector = item.putArray("embedding");
        vector.add(first);
        for (int value = 1; value < 768; value++) {
            vector.add(0.0);
        }
        return item;
    }

    private static Response response(int status, String body) {
        Response response = mock(Response.class);
        when(response.getStatus()).thenReturn(status);
        when(response.readEntity(String.class)).thenReturn(body);
        return response;
    }
}
