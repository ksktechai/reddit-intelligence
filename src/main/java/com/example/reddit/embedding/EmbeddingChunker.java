package com.example.reddit.embedding;

import com.example.reddit.config.EmbeddingConfig;
import jakarta.enterprise.context.ApplicationScoped;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

@ApplicationScoped
public class EmbeddingChunker {
    private final EmbeddingConfig config;

    public EmbeddingChunker(EmbeddingConfig config) {
        this.config = config;
    }

    public List<EmbeddingChunk> chunk(List<EmbeddingSourceDocument> documents) {
        int maxChars = Math.max(500, config.maxInputChars());
        int overlap = Math.max(0, Math.min(config.chunkOverlapChars(), maxChars / 2));
        List<EmbeddingChunk> chunks = new ArrayList<>();
        for (EmbeddingSourceDocument document : documents) {
            String normalized = normalize(document.text());
            if (normalized.isBlank()) {
                continue;
            }
            int start = 0;
            int index = 0;
            while (start < normalized.length()) {
                int hardEnd = Math.min(normalized.length(), start + maxChars);
                int end = boundary(normalized, start, hardEnd);
                String text = normalized.substring(start, end).trim();
                if (!text.isBlank()) {
                    chunks.add(new EmbeddingChunk(
                            document.sourceType(),
                            document.sourceId(),
                            document.postId(),
                            index++,
                            text,
                            sha256(text)));
                }
                if (end >= normalized.length()) {
                    break;
                }
                int next = Math.max(start + 1, end - overlap);
                while (next < end && !Character.isWhitespace(normalized.charAt(next))) {
                    next++;
                }
                start = Math.min(next, end);
            }
        }
        return List.copyOf(chunks);
    }

    private static int boundary(String text, int start, int hardEnd) {
        if (hardEnd >= text.length()) {
            return text.length();
        }
        int minimum = start + (hardEnd - start) * 3 / 4;
        for (int index = hardEnd; index > minimum; index--) {
            char value = text.charAt(index - 1);
            if (value == '\n' || value == '.' || value == '!' || value == '?') {
                return index;
            }
        }
        for (int index = hardEnd; index > minimum; index--) {
            if (Character.isWhitespace(text.charAt(index - 1))) {
                return index;
            }
        }
        return hardEnd;
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("[\\t\\x0B\\f ]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
