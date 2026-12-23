CREATE EXTENSION IF NOT EXISTS vector;

CREATE SEQUENCE embedding_run_SEQ START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE content_embedding_SEQ START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE question_run_SEQ START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE question_citation_SEQ START WITH 1 INCREMENT BY 50;

CREATE TABLE dataset_comment (
    dataset_id BIGINT NOT NULL REFERENCES dataset(id) ON DELETE CASCADE,
    comment_id BIGINT NOT NULL REFERENCES reddit_comment(id) ON DELETE CASCADE,
    PRIMARY KEY (dataset_id, comment_id)
);

-- Earlier phases tracked dataset membership at post level only. Preserve the
-- comment set those datasets previously exposed, then record exact membership
-- for all future imports.
INSERT INTO dataset_comment (dataset_id, comment_id)
SELECT dataset_post.dataset_id, reddit_comment.id
FROM dataset_post
JOIN dataset ON dataset.id = dataset_post.dataset_id
JOIN reddit_comment ON reddit_comment.post_id = dataset_post.post_id
WHERE dataset.include_comments = TRUE
ON CONFLICT DO NOTHING;

CREATE TABLE embedding_run (
    id BIGINT PRIMARY KEY,
    dataset_id BIGINT NOT NULL REFERENCES dataset(id) ON DELETE CASCADE,
    analysis_run_id BIGINT REFERENCES analysis_run(id) ON DELETE SET NULL,
    status VARCHAR(30) NOT NULL,
    model VARCHAR(200) NOT NULL,
    model_digest VARCHAR(255),
    dimensions INTEGER NOT NULL CHECK (dimensions = 768),
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    error_message TEXT,
    input_source_count INTEGER NOT NULL DEFAULT 0 CHECK (input_source_count >= 0),
    chunk_count INTEGER NOT NULL DEFAULT 0 CHECK (chunk_count >= 0),
    CONSTRAINT ck_embedding_run_status CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE content_embedding (
    id BIGINT PRIMARY KEY,
    source_type VARCHAR(20) NOT NULL,
    post_id BIGINT REFERENCES reddit_post(id) ON DELETE CASCADE,
    comment_id BIGINT REFERENCES reddit_comment(id) ON DELETE CASCADE,
    claim_id BIGINT REFERENCES analysis_claim(id) ON DELETE CASCADE,
    chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
    text_snapshot TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    model VARCHAR(200) NOT NULL,
    model_digest VARCHAR(255),
    dimensions INTEGER NOT NULL CHECK (dimensions = 768),
    embedding vector(768) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_content_embedding_source_type CHECK (
        source_type IN ('POST', 'COMMENT', 'CLAIM')),
    CONSTRAINT ck_content_embedding_one_source CHECK (
        (post_id IS NOT NULL AND comment_id IS NULL AND claim_id IS NULL)
        OR (post_id IS NULL AND comment_id IS NOT NULL AND claim_id IS NULL)
        OR (post_id IS NULL AND comment_id IS NULL AND claim_id IS NOT NULL))
);

CREATE TABLE question_run (
    id BIGINT PRIMARY KEY,
    dataset_id BIGINT NOT NULL REFERENCES dataset(id) ON DELETE CASCADE,
    embedding_run_id BIGINT NOT NULL REFERENCES embedding_run(id),
    status VARCHAR(30) NOT NULL,
    question TEXT NOT NULL,
    answer TEXT,
    answerable BOOLEAN,
    limitations_json TEXT,
    answer_model VARCHAR(200) NOT NULL,
    prompt_version VARCHAR(50) NOT NULL,
    top_k INTEGER NOT NULL CHECK (top_k > 0),
    retrieved_count INTEGER NOT NULL DEFAULT 0 CHECK (retrieved_count >= 0),
    citation_count INTEGER NOT NULL DEFAULT 0 CHECK (citation_count >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    error_message TEXT,
    CONSTRAINT ck_question_run_status CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE question_citation (
    id BIGINT PRIMARY KEY,
    question_run_id BIGINT NOT NULL REFERENCES question_run(id) ON DELETE CASCADE,
    post_id BIGINT REFERENCES reddit_post(id) ON DELETE CASCADE,
    comment_id BIGINT REFERENCES reddit_comment(id) ON DELETE CASCADE,
    rank INTEGER NOT NULL CHECK (rank > 0),
    similarity DOUBLE PRECISION NOT NULL CHECK (similarity >= -1.0 AND similarity <= 1.0),
    excerpt TEXT NOT NULL,
    rationale TEXT NOT NULL,
    CONSTRAINT ck_question_citation_one_source CHECK (
        (post_id IS NOT NULL AND comment_id IS NULL)
        OR (post_id IS NULL AND comment_id IS NOT NULL))
);

CREATE INDEX idx_embedding_run_dataset_created
    ON embedding_run(dataset_id, created_at DESC);
CREATE INDEX idx_embedding_run_status ON embedding_run(status);
CREATE UNIQUE INDEX uq_embedding_run_active_dataset ON embedding_run(dataset_id)
    WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX idx_content_embedding_post ON content_embedding(post_id)
    WHERE post_id IS NOT NULL;
CREATE INDEX idx_content_embedding_comment ON content_embedding(comment_id)
    WHERE comment_id IS NOT NULL;
CREATE INDEX idx_content_embedding_claim ON content_embedding(claim_id)
    WHERE claim_id IS NOT NULL;
CREATE UNIQUE INDEX uq_content_embedding_post_chunk_model
    ON content_embedding(post_id, chunk_index, model) WHERE post_id IS NOT NULL;
CREATE UNIQUE INDEX uq_content_embedding_comment_chunk_model
    ON content_embedding(comment_id, chunk_index, model) WHERE comment_id IS NOT NULL;
CREATE UNIQUE INDEX uq_content_embedding_claim_chunk_model
    ON content_embedding(claim_id, chunk_index, model) WHERE claim_id IS NOT NULL;
CREATE INDEX idx_content_embedding_cosine
    ON content_embedding USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_question_run_dataset_created
    ON question_run(dataset_id, created_at DESC);
CREATE INDEX idx_question_run_status ON question_run(status);
CREATE UNIQUE INDEX uq_question_run_active_dataset ON question_run(dataset_id)
    WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX idx_question_citation_run ON question_citation(question_run_id, rank);
CREATE INDEX idx_question_citation_post ON question_citation(post_id)
    WHERE post_id IS NOT NULL;
CREATE INDEX idx_question_citation_comment ON question_citation(comment_id)
    WHERE comment_id IS NOT NULL;
CREATE INDEX idx_dataset_comment_comment_id ON dataset_comment(comment_id);
