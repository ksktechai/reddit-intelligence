package com.example.reddit.persistence;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "question_run")
public class QuestionRunEntity extends PanacheEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dataset_id", nullable = false, updatable = false)
    public DatasetEntity dataset;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "embedding_run_id", nullable = false, updatable = false)
    public EmbeddingRunEntity embeddingRun;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    public QuestionStatus status;

    @Column(nullable = false, columnDefinition = "text")
    public String question;

    @Column(columnDefinition = "text")
    public String answer;

    public Boolean answerable;

    @Column(name = "limitations_json", columnDefinition = "text")
    public String limitationsJson;

    @Column(name = "answer_model", nullable = false, length = 200)
    public String answerModel;

    @Column(name = "prompt_version", nullable = false, length = 50)
    public String promptVersion;

    @Column(name = "top_k", nullable = false)
    public int topK;

    @Column(name = "retrieved_count", nullable = false)
    public int retrievedCount;

    @Column(name = "citation_count", nullable = false)
    public int citationCount;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "started_at")
    public Instant startedAt;

    @Column(name = "completed_at")
    public Instant completedAt;

    @Column(name = "error_message", columnDefinition = "text")
    public String errorMessage;
}
