package com.example.reddit.persistence;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "question_citation")
public class QuestionCitationEntity extends PanacheEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_run_id", nullable = false, updatable = false)
    public QuestionRunEntity questionRun;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id", updatable = false)
    public RedditPostEntity post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comment_id", updatable = false)
    public RedditCommentEntity comment;

    @Column(nullable = false)
    public int rank;

    @Column(nullable = false)
    public double similarity;

    @Column(nullable = false, columnDefinition = "text")
    public String excerpt;

    @Column(nullable = false, columnDefinition = "text")
    public String rationale;
}
