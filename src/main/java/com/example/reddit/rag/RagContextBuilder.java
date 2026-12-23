package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;
import com.example.reddit.api.SemanticSearchResultResponse;
import com.example.reddit.config.RagConfig;
import com.example.reddit.embedding.EmbeddingSourceType;
import com.example.reddit.persistence.AnalysisClaimEntity;
import com.example.reddit.persistence.AnalysisEvidenceEntity;
import com.example.reddit.persistence.RedditCommentEntity;
import com.example.reddit.persistence.RedditPostEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class RagContextBuilder {
    private final RagConfig config;

    public RagContextBuilder(RagConfig config) {
        this.config = config;
    }

    @Transactional
    public List<RagContextItem> build(List<SemanticSearchResultResponse> results) {
        Map<String, RagContextItem> context = new LinkedHashMap<>();
        for (SemanticSearchResultResponse result : results) {
            if (result.sourceType() == EmbeddingSourceType.POST) {
                RedditPostEntity post = RedditPostEntity.findById(result.sourceId());
                if (post != null) {
                    add(context, postItem(post, result.similarity(), "Direct semantic match."));
                }
            } else if (result.sourceType() == EmbeddingSourceType.COMMENT) {
                RedditCommentEntity comment = RedditCommentEntity.findById(result.sourceId());
                if (usable(comment)) {
                    add(context, commentItem(comment, result.similarity(), "Direct semantic match."));
                }
            } else {
                AnalysisClaimEntity claim = AnalysisClaimEntity.findById(result.sourceId());
                if (claim == null) {
                    continue;
                }
                List<AnalysisEvidenceEntity> evidence = AnalysisEvidenceEntity
                        .<AnalysisEvidenceEntity>find("claim.id = ?1 order by id asc", claim.id)
                        .list();
                for (AnalysisEvidenceEntity item : evidence) {
                    String note = "Retrieved through validated claim: " + claim.claimText
                            + " Evidence stance: " + item.stance + ".";
                    if (item.post != null) {
                        add(context, postItem(item.post, result.similarity(), note));
                    } else if (usable(item.comment)) {
                        add(context, commentItem(item.comment, result.similarity(), note));
                    }
                }
            }
        }

        int maxChars = Math.max(2_000, config.maxContextChars());
        int used = 0;
        var bounded = new java.util.ArrayList<RagContextItem>();
        for (RagContextItem item : context.values()) {
            int size = item.sourceText().length() + item.retrievalNote().length();
            if (!bounded.isEmpty() && used + size > maxChars) {
                continue;
            }
            String sourceText = item.sourceText();
            if (bounded.isEmpty() && size > maxChars) {
                sourceText = sourceText.substring(0, Math.min(sourceText.length(), maxChars));
            }
            bounded.add(new RagContextItem(
                    item.sourceType(),
                    item.sourceId(),
                    item.redditId(),
                    item.permalink(),
                    item.similarity(),
                    item.retrievalNote(),
                    sourceText));
            used += Math.min(size, maxChars);
        }
        return List.copyOf(bounded);
    }

    private static void add(Map<String, RagContextItem> context, RagContextItem candidate) {
        RagContextItem existing = context.get(candidate.key());
        if (existing == null || candidate.similarity() > existing.similarity()) {
            context.put(candidate.key(), candidate);
        }
    }

    private static RagContextItem postItem(
            RedditPostEntity post,
            double similarity,
            String note) {
        return new RagContextItem(
                EvidenceSourceType.POST,
                post.id,
                post.redditId,
                post.permalink,
                similarity,
                note,
                "Title: " + post.title + "\nBody: " + safe(post.body));
    }

    private static RagContextItem commentItem(
            RedditCommentEntity comment,
            double similarity,
            String note) {
        return new RagContextItem(
                EvidenceSourceType.COMMENT,
                comment.id,
                comment.redditId,
                comment.post.permalink,
                similarity,
                note,
                comment.body);
    }

    private static boolean usable(RedditCommentEntity comment) {
        return comment != null
                && !comment.deleted
                && comment.body != null
                && !comment.body.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
