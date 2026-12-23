package com.example.reddit.embedding;

import java.util.List;

public interface EmbeddingModel {
    List<float[]> embed(String model, List<String> inputs);
}
