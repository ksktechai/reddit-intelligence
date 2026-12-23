# reddit-intelligence

`reddit-intelligence` is a Java 25 / Quarkus backend that creates research datasets from Reddit data returned by [Crawlora's Reddit APIs](https://crawlora.net/docs/reddit). It stores the raw post/comment hierarchy, runs local-LLM analysis, indexes sources with pgvector, supports semantic search, and answers dataset questions with validated citations.

This repository includes Phase 1 collection, Phase 2 analysis, and Phase 3 semantic retrieval and citation-grounded RAG. Authentication, a browser UI, streaming responses, and automatic multi-turn memory remain out of scope.

## Architecture

The complete Phase 1–3 design is available as an [editable draw.io diagram](docs/architecture/reddit-intelligence-phase-3.drawio) and a [rendered PNG](docs/architecture/reddit-intelligence-phase-3.png). It shows the collection, analysis, embedding, semantic-search, grounded-answer, Ollama, and pgvector boundaries.

The API performs imports synchronously: `POST /api/datasets` returns after the Crawlora-backed Reddit import has finished or failed. The components are deliberately small:

- `api`: validated request records, response records, and REST resources.
- `dataset`: dataset orchestration and import statistics.
- `reddit`: replaceable `RedditClient`, Crawlora REST client, retry/cursor pagination logic, normalized transport records, flat-comment hierarchy reconstruction, and importer.
- `analysis`: asynchronous run orchestration, source chunking, provider-neutral `AnalysisModel`, Ollama structured-output integration, provenance validation, and result synthesis.
- `embedding`: provider-neutral embedding integration, deterministic source chunking, asynchronous indexing, and dataset-scoped vector search.
- `rag`: asynchronous question orchestration, retrieval-context construction, structured local-model answers, and citation validation.
- `persistence`: Panache entities and transaction-scoped persistence operations.
- `post` and `comment`: read services that map entities to API records.
- `config`: typed Crawlora, local-model, embedding, and RAG configuration.
- Flyway owns the production schema; Hibernate only validates it.

`RedditClient`, `AnalysisModel`, `EmbeddingModel`, and `RagAnswerModel` keep external providers separate from application orchestration. Crawlora and Ollama transport objects are never persistence entities. Persistence entities are never returned directly from the REST API.

## Requirements

- JDK 25
- Docker Desktop, Docker Engine, or a compatible container runtime
- Docker Compose v2
- A Crawlora API key
- An Ollama server reachable from this application, with `gpt-oss:20b` and `nomic-embed-text:latest` installed

The Gradle wrapper is included; a system Gradle installation is not required. The project uses Quarkus 3.38.1, PostgreSQL 16 with pgvector 0.8.2, Hibernate ORM with Panache and Hibernate Vector, Flyway, Quarkus REST, Quarkus REST Client/Jackson, Bean Validation, JUnit, Mockito, and Quarkus PostgreSQL Dev Services backed by Testcontainers.

## Start PostgreSQL

From the project root:

```bash
docker compose up -d postgres
docker compose ps
```

The database is exposed at `localhost:5432` with:

- database: `reddit_intelligence`
- username: `reddit`
- password: `reddit`

The Compose service includes a PostgreSQL health check and a named volume. Stop it with `docker compose down`. Add `-v` only when you intentionally want to delete all local database data.

### Upgrade an existing Phase 1/2 database safely

Phase 3 changes the container image from vanilla PostgreSQL 16 to a pgvector-enabled PostgreSQL 16 image. Keep the existing volume and make a backup before the first restart:

```bash
mkdir -p backups
docker compose exec -T postgres pg_dump \
  -U reddit -d reddit_intelligence -Fc \
  > backups/reddit-intelligence-before-phase3.dump
docker compose down
docker compose pull postgres
docker compose up -d postgres
docker compose ps
```

Do **not** use `docker compose down -v` during this upgrade. The PostgreSQL major version remains 16, the named volume is retained, and Flyway enables `vector` and applies the additive Phase 3 migration when the application starts. The migration also backfills historical dataset-comment membership before future imports begin recording exact membership.

### Reset all local research data

Stop the application, then remove and recreate the local PostgreSQL volume:

```bash
docker compose down -v
docker compose up -d postgres
docker compose ps
```

This permanently deletes every local dataset, post, comment, and Flyway schema record. Restart `./gradlew quarkusDev` afterward; Flyway recreates the schema and applies all migrations automatically. Do not use `-v` against an environment whose data you need to retain.

## Run the application

Confirm that `java -version` reports Java 25, set a server-side Crawlora key, then run:

```bash
export CRAWLORA_API_KEY="replace-with-your-rotated-key"
export LLM_BASE_URL="http://192.168.1.4:11434/v1"
export LLM_MODEL="gpt-oss:20b"
./gradlew quarkusDev
```

If a key has appeared in a pasted request, terminal capture, or source file, rotate it in the Crawlora console before using it here. The application can start without a key, but dataset creation fails with a clear configuration error until `CRAWLORA_API_KEY` is set.

The API listens on `http://localhost:8080`. Swagger UI is available in development mode at `http://localhost:8080/q/swagger-ui`.

For a packaged build:

```bash
./gradlew build
java -jar build/quarkus-app/quarkus-run.jar
```

Database settings can be overridden with `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD`.

Crawlora settings in `application.properties` can be overridden with:

| Environment variable | Default |
| --- | --- |
| `CRAWLORA_API_KEY` | none; required for imports |
| `CRAWLORA_BASE_URL` | `https://api.crawlora.net` |
| `CRAWLORA_CONNECT_TIMEOUT` | `5000` ms |
| `CRAWLORA_READ_TIMEOUT` | `30000` ms |
| `CRAWLORA_MAX_RETRIES` | `3` |
| `CRAWLORA_RETRY_DELAY` | `1000` ms base exponential delay |
| `CRAWLORA_RATE_LIMIT_RETRY_DELAY` | `60000` ms when a 429 has no `Retry-After` |
| `CRAWLORA_MIN_REQUEST_INTERVAL` | `13000` ms (slightly under 5 requests/minute) |
| `CRAWLORA_COMMENTS_LIMIT` | `100` (valid range `1`–`100`) |
| `CRAWLORA_HTTP_LOGGING` | `true` in dev; `false` in production and tests |

All Crawlora calls share one application-wide request pacer, including calls from concurrent dataset imports and retries. The default 13-second interval leaves a little headroom below the Free plan's 5 requests/minute limit. Set `CRAWLORA_MIN_REQUEST_INTERVAL` to a lower interval only when the active Crawlora plan supports a higher request rate. HTTP 429 and 5xx responses, plus transport failures, are still retried with bounded exponential backoff. A numeric `Retry-After` header takes precedence. Authentication and other non-retryable 4xx responses fail immediately.

In development mode, every Crawlora attempt logs its exact encoded URL, HTTP method, request headers, response status, response headers, duration, and raw response body. Sensitive headers such as `x-api-key`, authorization, and cookies are always redacted, and occurrences of the configured API key are removed from URLs and payloads. Set `CRAWLORA_HTTP_LOGGING=false` to suppress these logs or explicitly enable them outside development with `CRAWLORA_HTTP_LOGGING=true`. Full payload logging can be verbose and may place collected Reddit content in log storage.

Phase 2 model settings can be overridden with:

| Environment variable | Default |
| --- | --- |
| `LLM_BASE_URL` | `http://192.168.1.4:11434/v1` |
| `LLM_MODEL` | `gpt-oss:20b` |
| `LLM_API_KEY` | `ollama` (required by OpenAI clients but ignored locally) |
| `LLM_CONNECT_TIMEOUT` | `5000` ms |
| `LLM_READ_TIMEOUT` | `300000` ms |
| `LLM_MAX_RETRIES` | `2` |
| `LLM_RETRY_DELAY` | `2000` ms base exponential delay |
| `LLM_MAX_INPUT_CHARS` | `60000` per source chunk |
| `LLM_MAX_OUTPUT_TOKENS` | `12000` |
| `LLM_TEMPERATURE` | `0.1` |
| `LLM_LOG_PAYLOADS` | `false` |
| `LLM_MAX_CONCURRENT_ANALYSES` | `1` |

The Ollama adapter calls the OpenAI-compatible `/v1/chat/completions` endpoint and supplies a strict JSON Schema through `response_format`. Per-chunk extraction uses low reasoning effort; dataset synthesis uses medium. Model payload logging is disabled because prompts contain collected Reddit text. Analysis concurrency defaults to one so multiple datasets cannot overload the remote M2 Max; additional runs remain `PENDING` in an in-process queue. See [Ollama OpenAI compatibility](https://docs.ollama.com/api/openai-compatibility) and [structured outputs](https://docs.ollama.com/capabilities/structured-outputs).

Phase 3 embedding and grounded-question settings can be overridden with:

| Environment variable | Default |
| --- | --- |
| `EMBEDDING_BASE_URL` | the configured `LLM_BASE_URL` |
| `EMBEDDING_MODEL` | `nomic-embed-text:latest` |
| `EMBEDDING_DIMENSIONS` | `768`; must match the Flyway vector schema |
| `EMBEDDING_BATCH_SIZE` | `32` |
| `EMBEDDING_MAX_INPUT_CHARS` | `4000` per source chunk |
| `EMBEDDING_CHUNK_OVERLAP_CHARS` | `400` |
| `EMBEDDING_MAX_RETRIES` | `2` |
| `EMBEDDING_MAX_CONCURRENT_RUNS` | `1` |
| `EMBEDDING_LOG_PAYLOADS` | `false` |
| `RAG_MODEL` | the configured `LLM_MODEL` |
| `RAG_DEFAULT_TOP_K` | `12` |
| `RAG_MAX_TOP_K` | `40` |
| `RAG_MIN_SIMILARITY` | `0.20` |
| `RAG_MAX_CONTEXT_CHARS` | `50000` |
| `RAG_MAX_CONCURRENT_QUESTIONS` | `1` |
| `LOCAL_MODEL_MAX_CONCURRENT_REQUESTS` | `1` shared across analysis, embeddings, and RAG |

The embedding adapter uses Ollama's OpenAI-compatible `/v1/embeddings` endpoint. The installed `nomic-embed-text:latest` model returns 768-dimensional vectors, which are stored in `vector(768)` columns and searched with cosine distance. Posts, exact dataset-member comments, and validated claims are indexed. Content hashes allow unchanged chunks to reuse existing vectors during a later indexing run.

## Run from IntelliJ IDEA

The repository includes a shared `Quarkus Dev` Gradle run configuration. Open the repository root as the IntelliJ project, edit that run configuration once, and add `CRAWLORA_API_KEY` under environment variables. Keep the value local; do not save the secret into the shared XML file.

Start PostgreSQL first, then select **Quarkus Dev** from the run configuration menu. A non-secret environment template is available in `.env.example` for reference.

## First University of Auckland import

With PostgreSQL healthy and Quarkus running, execute:

```bash
curl --fail-with-body -X POST http://localhost:8080/api/datasets \
  -H 'Content-Type: application/json' \
  -d '{
    "subreddit": "universityofauckland",
    "query": "Master of Artificial Intelligence",
    "sort": "relevance",
    "timeRange": "all",
    "fromDate": "2023-01-01",
    "maxPosts": 100,
    "includeComments": true
  }'
```

A successful response resembles:

```json
{
  "datasetId": 1,
  "subreddit": "universityofauckland",
  "query": "Master of Artificial Intelligence",
  "sort": "relevance",
  "timeRange": "all",
  "fromDate": "2023-01-01",
  "maxPosts": 100,
  "includeComments": true,
  "postsImported": 12,
  "commentsImported": 87,
  "status": "COMPLETED",
  "createdAt": "2026-08-08T00:00:00Z",
  "completedAt": "2026-08-08T00:00:05Z",
  "errorMessage": null
}
```

`fromDate` is optional and inclusive. `"fromDate": "2023-01-01"` guarantees that the service only persists posts whose Reddit creation timestamp is on or after 1 January 2023 UTC. Posts without a usable creation timestamp are excluded when this filter is present.

Crawlora supports only relative `time` values rather than an exact start date, so the service follows Crawlora search cursors and applies `fromDate` locally before persistence. Use `"timeRange": "all"` with `fromDate` to avoid unintentionally restricting the provider search to a shorter relative window. Filtering can require additional search pages and credits. The cutoff guarantees the dates of stored results, but it cannot guarantee that Reddit/Crawlora search exposes every matching historical post.

## Inspect collected data

```bash
curl http://localhost:8080/api/datasets
curl http://localhost:8080/api/datasets/1
curl http://localhost:8080/api/datasets/1/posts
curl http://localhost:8080/api/posts/1
curl http://localhost:8080/api/posts/1/comments
curl http://localhost:8080/api/comments/1
```

`postId` and `commentId` in API paths are local database IDs; every response also includes the original Reddit ID. Post comments are returned as a flat list with `parentCommentId` and `depth`, which preserves and exposes the hierarchy without duplicating nested JSON.

## Analyse a completed dataset

Analysis is asynchronous. Start a run for a completed, non-empty dataset:

```bash
curl --fail-with-body -X POST http://localhost:8080/api/datasets/1/analyses \
  -H 'Content-Type: application/json' \
  -d '{"model":"gpt-oss:20b"}'
```

The API returns `202 Accepted`, a `Location` header, and a run whose initial status is normally `PENDING` or `RUNNING`. Poll the returned analysis ID:

```bash
curl http://localhost:8080/api/analyses/1
curl http://localhost:8080/api/datasets/1/analyses
```

A completed response contains a decision report and topics with nested claims and evidence. Each evidence item identifies a local `POST` or `COMMENT` source, the original Reddit ID, permalink, stance, verbatim excerpt, and rationale. Claims with unknown source IDs or excerpts that do not occur in stored Reddit text are discarded. The report always states that Reddit participants are self-selected, claims are unverified, and provider/comment coverage may be incomplete.

Only one `PENDING` or `RUNNING` analysis is allowed per dataset. Completed and failed runs are immutable history, so a later run can use a different model or prompt version without overwriting earlier results. Runs interrupted by an application restart are marked `FAILED` during startup and can be submitted again.

## Index a dataset for semantic retrieval

Indexing is asynchronous. It embeds all posts and exact dataset-member comments, plus claims from the selected completed analysis. If `analysisId` is omitted, the latest completed analysis is used when one exists; datasets without an analysis can still index raw Reddit sources.

```bash
curl --fail-with-body -X POST \
  http://localhost:8080/api/datasets/1/embedding-runs \
  -H 'Content-Type: application/json' \
  -d '{"analysisId":1,"model":"nomic-embed-text:latest"}'

curl http://localhost:8080/api/embedding-runs/1
curl http://localhost:8080/api/datasets/1/embedding-runs
```

The start endpoint returns `202 Accepted` with a pollable `Location`. Re-indexing is safe: deterministic chunk hashes reuse unchanged vectors and replace stale chunks for the same source and model. Only one embedding run can be active per dataset.

## Search an indexed dataset

```bash
curl --fail-with-body -X POST \
  http://localhost:8080/api/datasets/1/semantic-search \
  -H 'Content-Type: application/json' \
  -d '{
    "query":"What barriers do international graduates report when looking for work?",
    "topK":12,
    "minSimilarity":0.20,
    "sourceTypes":["POST","COMMENT","CLAIM"]
  }'
```

Search uses the latest completed embedding run unless `embeddingRunId` is supplied. Every result contains its source category, local source ID, similarity, source text, and Reddit provenance when applicable. Dataset scoping is enforced in the database query, including exact `dataset_comment` membership.

## Ask a citation-grounded question

```bash
curl --fail-with-body -X POST \
  http://localhost:8080/api/datasets/1/questions \
  -H 'Content-Type: application/json' \
  -d '{
    "question":"What barriers do international graduates report when looking for work?",
    "topK":12,
    "model":"gpt-oss:20b"
  }'

curl http://localhost:8080/api/questions/1
curl http://localhost:8080/api/datasets/1/questions
```

Question answering is asynchronous and returns `202 Accepted`. The service embeds the question, retrieves dataset-scoped sources, expands any retrieved analysis claim back to its retained Reddit evidence, and sends only the bounded context to the answer model. The model must return structured citations. Unknown source IDs and excerpts that do not occur verbatim in the supplied stored text are rejected. If no valid citation remains, the persisted result is marked `answerable=false` and returns an insufficient-evidence answer instead of unsupported model prose.

## Run tests

Docker must be running. Normal tests mock both provider boundaries and never call live Crawlora or Ollama:

```bash
./gradlew test
```

Quarkus Dev Services starts a disposable pgvector-enabled PostgreSQL 16 Testcontainer and applies every Flyway migration. Integration tests exercise dataset creation, deduplication, exact comment membership, asynchronous analysis and indexing lifecycles, pgvector cosine search, evidence persistence, grounded questions, and citation responses. Unit tests cover Crawlora parsing/retries, analysis and embedding chunk boundaries, Ollama schema envelopes, embedding dimensions, malformed model-output retries, and rejection of hallucinated evidence and RAG citations.

Run the complete verification and package the service with:

```bash
./gradlew build
```

## Database model and deduplication

- `dataset`: the complete import request, including the optional inclusive `from_date`, and its lifecycle/statistics.
- `reddit_post`: raw post metadata. `reddit_id` has a database unique constraint.
- `reddit_comment`: raw comment metadata and a self-referencing `parent_comment_id`. `reddit_id` has a database unique constraint.
- `dataset_post`: many-to-many link between a research dataset and deduplicated posts, with a composite primary key.
- `dataset_comment`: exact many-to-many dataset membership for deduplicated comments. Phase 3 backfills earlier datasets whose imports requested comments.
- `analysis_run`: immutable/versioned analysis lifecycle, model, prompt version, source counts, and result counts.
- `analysis_topic`, `analysis_claim`, and `analysis_evidence`: structured analytical output with evidence foreign keys to exactly one post or comment.
- `analysis_report`: one decision report per analysis run.
- `embedding_run`: immutable asynchronous indexing history, embedding model, dimensions, selected analysis, and source/chunk counts.
- `content_embedding`: deterministic post, comment, and claim chunks with content hashes and `vector(768)` values.
- `question_run` and `question_citation`: asynchronous RAG answers, limitations, retrieval counts, and citations linked to exactly one stored post or comment.

Re-importing the same search creates a new dataset, refreshes the matching raw post/comment metadata, and links the new dataset to existing posts. Unique constraints provide the final database-level duplicate guarantee.

`comments_downloaded=true` means the Crawlora comments endpoint returned and its represented comments were stored. `comments_complete=true` means fewer comments than the configured provider limit were returned and the parsed count was at least the post's reported comment count. It means “appears complete,” not a guarantee that Reddit exposed every historical comment. A response containing exactly the configured limit is marked incomplete because Crawlora's comments endpoint has no continuation cursor.

## Crawlora collection characteristics

The service calls `GET /api/v1/reddit/search` and `GET /api/v1/reddit/comments/{id}`. Search results are cursor-paginated in pages of at most 100 until `maxPosts` is reached, results end, a cursor repeats, or a page adds no new posts. Crawlora can return HTTP 503 with `reddit RSS parser found no entries` when a supplied continuation cursor has exhausted the RSS results; the service treats this specific response as the end of pagination and retains posts collected from earlier pages. Other HTTP 503 responses remain retryable failures. Each successful search page and comment request consumes Crawlora credits according to the active plan.

Crawlora's default public comment response is flat and currently clamps `limit` to 100. The parser uses `parent_id` when present to rebuild nested records; a comment whose parent was not returned is retained as a root so collected data is not discarded. Missing scores and reported comment counts are stored as zero. Deleted/removed bodies are retained as returned.

The client never logs the API key. Development-mode HTTP logging includes full response bodies so upstream failures can be diagnosed. A comment failure leaves `comments_downloaded=false` for a new post and allows other posts in the dataset to be retained. A search-level failure marks the dataset `FAILED` with an error message.

## Phase 2 capabilities

- topic extraction
- claim extraction
- evidence aggregation
- sentiment
- LLM-generated decision reports
- ranked, bounded synthesis (up to 12 topics, 20 claims, and 2 citations per claim)
- completion-token diagnostics and compact retries when Ollama truncates structured JSON

## Future roadmap

- multi-turn conversation memory and query rewriting
- streamed answer delivery
- browser research UI
- authentication and multi-user authorization
- retrieval evaluation datasets and ranking metrics
