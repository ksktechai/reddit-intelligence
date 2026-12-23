package com.example.reddit.persistence;

import com.example.reddit.embedding.EmbeddingSourceType;
import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Array;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "content_embedding")
public class ContentEmbeddingEntity extends PanacheEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 20)
    public EmbeddingSourceType sourceType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id", updatable = false)
    public RedditPostEntity post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comment_id", updatable = false)
    public RedditCommentEntity comment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claim_id", updatable = false)
    public AnalysisClaimEntity claim;

    @Column(name = "chunk_index", nullable = false)
    public int chunkIndex;

    @Column(name = "text_snapshot", nullable = false, columnDefinition = "text")
    public String textSnapshot;

    @Column(name = "content_hash", nullable = false, length = 64)
    public String contentHash;

    @Column(nullable = false, length = 200)
    public String model;

    @Column(name = "model_digest", length = 255)
    public String modelDigest;

    @Column(nullable = false)
    public int dimensions;

    @JdbcTypeCode(SqlTypes.VECTOR)
    @Array(length = 768)
    @Column(nullable = false, columnDefinition = "vector(768)")
    public float[] embedding;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
