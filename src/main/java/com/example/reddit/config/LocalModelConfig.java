package com.example.reddit.config;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "local-model")
public interface LocalModelConfig {
    int maxConcurrentRequests();
}
