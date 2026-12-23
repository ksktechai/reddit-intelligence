package com.example.reddit.api;

import com.example.reddit.analysis.EvidenceSourceType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(
        name = "QuestionCitation",
        description = "A validated verbatim Reddit excerpt supporting a grounded answer.")
public record QuestionCitationResponse(
        long citationId,
        int rank,
        EvidenceSourceType sourceType,
        long sourceId,
        String redditId,
        @Schema(nullable = true) String permalink,
        double similarity,
        String excerpt,
        String rationale) {
}
