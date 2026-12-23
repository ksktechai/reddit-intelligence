package com.example.reddit.embedding;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record OllamaEmbeddingRequest(
        String model,
        List<String> input,
        @JsonProperty("encoding_format") String encodingFormat) {
}
