# Building a Local-First Reddit Intelligence Pipeline with Quarkus, PostgreSQL and Ollama

> How I turned public Reddit discussions into reproducible datasets, evidence-linked claims and decision-ready reports—while keeping LLM inference on my own hardware.

**Suggested preview text:** A practical account of building a two-phase Reddit research backend: reliable collection through Crawlora, structured storage in PostgreSQL, and evidence-grounded analysis with a local `gpt-oss:20b` model running on Ollama.

**Suggested tags:** Local AI, Java, Quarkus, Ollama, PostgreSQL, Data Engineering, LLM Engineering

---

Reddit is full of useful signals, but it is a difficult place to do systematic research.

A question such as “What are students saying about postgraduate IT study and the graduate job market?” quickly turns into dozens of posts, hundreds of comments, repeated anecdotes, conflicting opinions and incomplete threads. Reading a few popular posts is easy. Building a repeatable dataset—and tracing every conclusion back to its source—is much harder.

Over the past two phases, I built **Reddit Intelligence**, a Java and Quarkus backend that collects public Reddit discussions through Crawlora, stores them in PostgreSQL, and analyses them with a local LLM served by Ollama.

The project now supports two complete workflows:

1. **Collection:** create a dated, reproducible research dataset containing deduplicated posts and comments.
2. **Analysis:** extract topics, claims, sentiment and source-linked evidence, then produce a bounded decision report.

The model runs on a separate 96 GB M2 Max machine on my local network. The API and PostgreSQL run on a Mac mini. Raw Reddit content is sent to the local model host—not to a hosted LLM provider.

This post explains the architecture, the failures that shaped it, and the engineering decisions I would keep if I built it again.

## The architecture at a glance

![Reddit Intelligence architecture](../architecture/reddit-intelligence-phase-2.drawio.png)

*The Quarkus service separates collection, analysis and persistence behind provider-neutral interfaces. Crawlora supplies public Reddit data; Ollama supplies local inference; PostgreSQL stores both raw sources and validated analytical results.*

The central design choice was to treat data collection and LLM analysis as separate systems.

Collection is an external-data integration problem: pagination, rate limits, partial failures, deduplication and provenance matter most.

Analysis is a bounded asynchronous processing problem: context size, structured output, model variability, evidence validation and recoverability matter most.

Keeping those concerns separate made the system easier to reason about and gave each external dependency a narrow boundary.

## Phase 1: building reliable Reddit datasets

Dataset creation begins with one API request:

```http
POST /api/datasets
Content-Type: application/json
```

```json
{
  "subreddit": "universityofauckland",
  "query": "Masters in IT",
  "sort": "relevance",
  "timeRange": "all",
  "fromDate": "2023-01-01",
  "maxPosts": 50,
  "includeComments": true
}
```

The request is validated at the API boundary, recorded as a dataset, and then executed synchronously. The final response is either `COMPLETED` or `FAILED`, with import counts and an error message when something goes wrong.

I deliberately made a dataset more than a bag of posts. It is a research snapshot containing the subreddit, query, ordering, relative Reddit time filter, inclusive local date cutoff, requested post limit and comment-collection choice. That makes the origin of the data inspectable later.

### A provider boundary instead of provider-shaped business logic

The dataset service depends on a small `RedditClient` interface rather than Crawlora-specific response objects. The Crawlora adapter owns:

- search and comment endpoint calls;
- cursor pagination;
- response parsing and normalization;
- request pacing;
- retry decisions;
- provider-specific exhaustion responses.

This prevents transport JSON from leaking into persistence or API models. It also means a future collector could implement `RedditClient` without rewriting dataset orchestration.

### Rate limiting is part of the architecture

The first integration worked under light testing and then started returning HTTP 429 responses. Retrying immediately only made the situation worse.

The fix was not another retry annotation. I added one application-wide request pacer shared by searches, comment calls and retries. The default interval is 13 seconds, which leaves a little room below a five-requests-per-minute plan. A numeric `Retry-After` header takes precedence; otherwise 429 and 5xx responses use bounded delays.

That distinction matters:

- **Pacing** prevents avoidable rate-limit failures.
- **Retrying** handles failures that still occur.

The client also treats one specific Crawlora 503 response—an exhausted Reddit RSS cursor—as the end of pagination rather than a failed dataset. Other 503 responses remain retryable failures.

### Exact dates require local filtering

Crawlora exposes Reddit’s relative time ranges such as `all`, `year` and `month`, but not an exact start date. I wanted datasets containing only posts from 2023 onward.

The API therefore accepts `fromDate`, searches with `timeRange: all`, follows provider cursors, and filters each post by its Reddit creation timestamp before persistence. A post without a usable creation time is excluded when a cutoff is present.

This guarantees the date range of stored records. It does not guarantee that Reddit or the provider exposes every matching historical post—an important limitation to state explicitly.

### Deduplicate globally, preserve dataset membership

Reddit posts and comments have stable Reddit IDs, so those IDs have database unique constraints. Re-importing an existing post refreshes its stored metadata rather than creating another raw record.

Datasets are linked to posts through a `dataset_post` join table. The same raw post can therefore belong to several research datasets without duplication, while each dataset remains an immutable description of how it was selected.

Comments preserve their hierarchy through `parent_comment_id` and `depth`. The API returns a flat list with those relationships instead of deeply nested JSON, which is easier to query and does not duplicate child structures.

Comment collection is intentionally resilient. If one comment thread fails after retries, the post remains stored and the import continues. A search-level failure marks the dataset as failed because there is no trustworthy collection to analyse.

## Phase 2: local, evidence-grounded analysis

Once a dataset is complete and contains at least one post, analysis starts through:

```http
POST /api/datasets/{datasetId}/analyses
```

The API returns `202 Accepted` with a new analysis ID and a `Location` header. Clients poll:

```http
GET /api/analyses/{analysisId}
```

Analysis is asynchronous because a realistic run takes minutes, not milliseconds. One application-wide executor processes a single analysis at a time by default so multiple requests cannot overload the model host. Only one pending or running analysis is allowed per dataset.

Completed and failed runs remain immutable history. Every run records its model and prompt version, so later experiments do not overwrite earlier results. If the application restarts mid-run, startup recovery marks the interrupted run as failed and allows a clean resubmission.

### Provider-neutral model integration

The processor depends on an `AnalysisModel` interface. The current adapter calls Ollama’s OpenAI-compatible `/v1/chat/completions` endpoint and uses `gpt-oss:20b`, but the analytical workflow is not tied directly to Ollama transport classes.

This mirrors the collection boundary: application logic deals in domain records, while the adapter deals in messages, schemas, tokens, HTTP status codes and retry behavior.

### A bounded map-and-reduce pipeline

Sending an entire Reddit dataset to one prompt is unreliable and eventually impossible. The processor instead uses a two-stage flow:

1. Load posts and usable comments from PostgreSQL.
2. Format each source with a local source ID and metadata.
3. Split the sources into bounded chunks of up to 60,000 characters.
4. Extract topics, claims, sentiment and evidence from each chunk.
5. Compact the intermediate results.
6. Synthesize the strongest recurring findings into one dataset result.
7. Validate every result against the original stored sources.
8. Persist only the validated topics, claims, evidence and report.

The final synthesis is deliberately selective: up to 12 topics, 20 claims, two citations per claim and eight items in each report section. This keeps the output useful, reviewable and within a predictable completion budget.

The report contains an executive summary, key findings, opportunities, risks, recommendations and limitations. It is not presented as verified truth. The prompts and the application both state that Reddit participants are self-selected and that claims are unverified user reports.

## Structured output was necessary—but not sufficient

Free-form model output is difficult to persist safely. The Ollama adapter therefore requests JSON Schema-constrained responses. Objects are closed, fields are required, and classifications such as sentiment, claim type and evidence stance are enums.

The first schema was stricter than Ollama’s grammar parser could handle. It included many nested `maxLength`, `maxItems`, `minimum` and `maximum` constraints. Ollama rejected the request before inference with:

```text
Failed to initialize samplers: failed to parse grammar
```

The solution was to keep structural constraints in the provider schema—types, required fields, enums and closed objects—and enforce lengths, counts and numeric ranges in Java after generation.

That split has worked well:

- the model must return the correct shape;
- the application remains the authority on admissible values;
- provider-specific grammar limitations do not define the domain model.

## The output-limit failure that improved the design

My first successful synthesis returned HTTP 200 but ended halfway through an evidence excerpt after more than 800 lines of JSON. The model had reached the 8,000-token completion ceiling. Jackson correctly reported an unexpected end of input.

Simply increasing the token limit would have hidden the design problem. I made four changes:

1. Increased the default ceiling to 12,000 tokens for headroom.
2. Ranked and bounded the number of topics, claims and citations.
3. Compacted chunk results before final synthesis.
4. Added completion diagnostics and truncation-aware retries.

The client now logs `finish_reason`, completion-token count and content size. If Ollama reports `finish_reason: length`, the retry adds explicit instructions to return a substantially smaller complete document instead of repeating the same oversized answer.

## Evidence validation: what it guarantees, and what it does not

Each generated citation contains:

- `sourceType`: post or comment;
- the local source ID;
- an evidence stance: supports, contradicts or context;
- a verbatim excerpt;
- a short rationale.

Before persistence, the validator checks that the source belongs to the analysed dataset and that the excerpt occurs in the stored source text after conservative whitespace and case normalization. Unknown IDs and invented quotations are dropped. A claim with no valid evidence is dropped. Claims pointing to a topic that was not retained are also dropped.

This is a meaningful guardrail, but it is not a proof that the excerpt semantically supports the claim. A real quotation can still be attached to the wrong conclusion. The API exposes the permalink, Reddit ID, excerpt and rationale precisely so a reader can inspect the evidence.

For consequential decisions, human review remains part of the system—not an optional disclaimer.

## A real run

One completed test run used a dataset from `r/universityofauckland`:

| Measure | Result |
| --- | ---: |
| Posts | 50 |
| Comments | 525 |
| Total source items | 575 |
| Input chunks | 8 |
| Synthesis completion tokens | 5,356 |
| Topics retained | 12 |
| Claims retained after validation | 8 |
| Evidence citations retained | 10 |
| End-to-end analysis time | about 9 minutes 50 seconds |

The important number is not how many claims the model generated. It is how many survived source validation.

The warnings in the run log were useful: several invented or mismatched citations were rejected, claims without valid evidence were removed, and claims assigned to unknown topics were discarded. The completed result was smaller than the model’s draft—and more trustworthy because of it.

## Why Quarkus and PostgreSQL fit this project

Quarkus provided a compact structure for REST resources, typed configuration, REST clients, validation, transactions, OpenAPI and tests. The service currently runs on Java 25 and Quarkus 3.38.

PostgreSQL is not just storage here. It enforces invariants:

- unique Reddit post and comment IDs;
- one source type per evidence record;
- valid lifecycle and classification values;
- one active analysis per dataset;
- one report per completed run;
- foreign-key provenance from evidence back to posts or comments.

Flyway owns the schema, while Hibernate ORM with Panache validates and accesses it. That keeps schema changes explicit and testable.

The test suite uses Quarkus Dev Services and a disposable PostgreSQL 16 Testcontainer. External provider boundaries are mocked, so normal tests never call live Crawlora or Ollama.

## API documentation matters earlier than expected

Once the system had more than a couple of endpoints, default Swagger output was no longer enough. Each public operation now has a purpose-written summary, lifecycle description, parameter examples, response meanings and documented request/response fields.

The OpenAPI document groups operations into three areas:

- **Datasets** — create and inspect research collections;
- **Reddit Content** — inspect stored posts and comments;
- **Analyses** — start runs, poll status and retrieve results.

A regression test loads `/q/openapi` and verifies that all public operations retain summaries, descriptions, stable operation IDs and success-body schemas.

## What I would keep

The most valuable decisions were not model choices. They were boundaries and invariants:

- Treat a dataset as a reproducible research artifact.
- Put pacing before retries.
- Keep provider DTOs out of persistence and public APIs.
- Make long-running analysis asynchronous and versioned.
- Constrain model structure, then validate domain rules in code.
- Persist claims only when they retain source provenance.
- Keep failed runs as history instead of hiding them.
- Log enough metadata to diagnose providers without logging secrets by default.

These choices make the system less magical, which is exactly what I want from research infrastructure.

## Phase 3

The next phase will add embeddings, `pgvector`, semantic retrieval and citation-aware RAG.

The goal is not a generic chatbot over Reddit. It is a research interface that can answer a question by retrieving the most relevant stored sources and validated claims, clearly separating:

- what Reddit users said;
- what the model inferred;
- which excerpts support the response;
- what remains uncertain or unverified.

Collection gave the project memory. Structured analysis gave it a point of view. Phase 3 will make that memory searchable and conversational without giving up provenance.

---

**Project stack:** Java 25, Quarkus 3.38, PostgreSQL 16, Hibernate ORM with Panache, Flyway, Crawlora Reddit API, Ollama and `gpt-oss:20b`.

**Suggested closing question for readers:** If you were building Phase 3, would you embed raw posts and comments, validated claims, or both?

**Editorial note before publishing:** Upload the exported architecture PNG to Substack in place of the relative image path. If linking the repository, publish the current Phase 2 changes first.
