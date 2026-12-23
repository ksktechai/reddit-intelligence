package com.example.reddit.embedding;

import com.example.reddit.config.EmbeddingConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmbeddingChunkerTest {

    @Test
    void createsDeterministicOverlappingChunksWithHashes() {
        EmbeddingConfig config = mock(EmbeddingConfig.class);
        when(config.maxInputChars()).thenReturn(500);
        when(config.chunkOverlapChars()).thenReturn(100);
        EmbeddingChunker chunker = new EmbeddingChunker(config);
        String text = "First sentence about graduate jobs. "
                + "More discussion about accredited employers and salaries. ".repeat(15);
        EmbeddingSourceDocument document = new EmbeddingSourceDocument(
                EmbeddingSourceType.POST, 11, 11, text);

        List<EmbeddingChunk> first = chunker.chunk(List.of(document));
        List<EmbeddingChunk> second = chunker.chunk(List.of(document));

        assertTrue(first.size() > 1);
        assertEquals(first, second);
        assertEquals(0, first.getFirst().chunkIndex());
        assertEquals(64, first.getFirst().contentHash().length());
        assertNotEquals(first.getFirst().contentHash(), first.getLast().contentHash());
        assertTrue(first.stream().allMatch(chunk -> chunk.sourceId() == 11));
    }
}
