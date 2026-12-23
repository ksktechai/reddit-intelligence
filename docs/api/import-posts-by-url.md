# Proposed endpoint: import Reddit posts by URL

Status: **proposal, not implemented**. A return-only variant is now implemented as
`POST /api/reddit/threads` (and `GET /api/reddit/threads/{postId}`): it fetches one post and its
comment tree live and stores nothing. See the OpenAPI docs or the Postman folder "Reddit Threads".
The storing endpoint below is still a proposal. The examples below are illustrative. Field names
follow the existing `DatasetResponse`, `PostResponse` and `CommentResponse` DTOs, so posts
imported this way can be read through the existing post and comment endpoints, and used by
analysis, embedding, search and Q&A.

## Why

`POST /api/datasets` imports only through a subreddit search. There is no way to import a
specific, known thread such as
`https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/`.

---

## 1. Import endpoint

```
POST /api/datasets/by-url
Content-Type: application/json
```

Runs synchronously, the same way `POST /api/datasets` does. Each URL becomes one post in a
new dataset.

### Request

```json
{
  "urls": [
    "https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/"
  ],
  "includeComments": true,
  "label": "IWM opening range – 100 day journal"
}
```

| Field             | Type     | Required | Default | Rules |
|-------------------|----------|----------|---------|-------|
| `urls`            | string[] | yes      | –       | 1–50 items. Duplicates (same post ID) are collapsed. |
| `includeComments` | boolean  | no       | `true`  | Fetch the comment thread for each post. |
| `label`           | string   | no       | `null`  | Up to 200 characters. A free-text name for the dataset. |

**Accepted URL forms.** The post ID is the `{id}` segment.

| Form | Example |
|------|---------|
| Canonical | `https://www.reddit.com/r/{sub}/comments/{id}/{slug}/` |
| No slug | `https://reddit.com/r/{sub}/comments/{id}` |
| old/new/mobile hosts | `old.reddit.com`, `new.reddit.com`, `m.reddit.com` |
| Short link | `https://redd.it/{id}` |
| Comment permalink | `.../comments/{id}/{slug}/{commentId}/`: imports the whole post |

Query strings and fragments are ignored. **Rejected:** any non-Reddit host. **Share links**
(`/r/{sub}/s/{token}`, the default from the Reddit app's Share button) contain no post ID and
must be resolved by following Reddit's redirect. Reddit returns HTTP 403 to plain server-side
requests (verified), so resolving them needs a browser-like client or a Crawlora feature.
For v1, reject them with a clear message.

### Response `201 Created`: full success

```json
{
  "datasetId": 42,
  "sourceType": "URL",
  "label": "IWM opening range – 100 day journal",
  "subreddit": "Daytrading",
  "query": null,
  "sort": null,
  "timeRange": null,
  "fromDate": null,
  "maxPosts": 1,
  "includeComments": true,
  "postsImported": 1,
  "commentsImported": 100,
  "status": "COMPLETED",
  "createdAt": "2026-12-23T09:15:02Z",
  "completedAt": "2026-12-23T09:15:31Z",
  "errorMessage": null,
  "items": [
    {
      "url": "https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/",
      "redditId": "1yn5uqs",
      "status": "IMPORTED",
      "postId": 1187,
      "commentsImported": 100,
      "commentCountReported": 243,
      "commentsComplete": false,
      "errorMessage": null
    }
  ]
}
```

New fields compared with today's `DatasetResponse`:

- `sourceType`: `SEARCH` or `URL`. Existing datasets become `SEARCH`.
- `label`: the optional label from the request.
- `items[]`: the result for each URL.
- `subreddit`: set when every post comes from one subreddit, otherwise `null`.
- `query`, `sort`, `timeRange` and `fromDate` are always `null` for URL datasets.

`items[].status` values:

| Value | Meaning |
|-------|---------|
| `IMPORTED` | The post was stored, and so were its comments if they were requested. |
| `POST_ONLY` | The post was stored, but fetching comments failed (`errorMessage` says why). |
| `NOT_FOUND` | The post was deleted, removed, private, or the ID does not exist. |
| `FAILED` | A provider or transport error occurred after retries. |
| `DUPLICATE` | The same post ID appeared earlier in `urls`. It was skipped. |

### Response `201 Created`: partial or total failure

This matches the existing convention: provider failures do not produce an HTTP error. They
show up in `status` and `errorMessage`.

```json
{
  "datasetId": 43,
  "sourceType": "URL",
  "status": "COMPLETED",
  "postsImported": 1,
  "commentsImported": 37,
  "errorMessage": "1 of 2 URLs could not be imported",
  "items": [
    { "url": "https://redd.it/1yn5uqs", "redditId": "1yn5uqs", "status": "IMPORTED",
      "postId": 1187, "commentsImported": 37, "commentCountReported": 37,
      "commentsComplete": true, "errorMessage": null },
    { "url": "https://www.reddit.com/r/Daytrading/comments/zzzzzzz/", "redditId": "zzzzzzz",
      "status": "NOT_FOUND", "postId": null, "commentsImported": 0,
      "commentCountReported": null, "commentsComplete": false,
      "errorMessage": "Post not found or no longer available" }
  ]
}
```

The dataset `status` is `FAILED` only when no post at all was imported.

### Response `400 Bad Request`: validation

The URLs are validated before any Crawlora call is made.

```json
{
  "title": "Constraint Violation",
  "status": 400,
  "violations": [
    { "field": "urls[1]", "message": "must be a reddit.com post URL (/r/{sub}/comments/{id}) or redd.it link" },
    { "field": "urls[2]", "message": "share links (/s/...) are not supported; open the link and paste the resolved URL" }
  ]
}
```

---

## 2. Reading the imported data (existing endpoints, unchanged)

### `GET /api/datasets/42/posts`

```json
[
  {
    "id": 1187,
    "redditId": "1yn5uqs",
    "subreddit": "Daytrading",
    "title": "Completed 100 days of trading the IWM opening ...",
    "body": "<full selftext of the post>",
    "author": "<reddit username>",
    "score": 512,
    "permalink": "/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/",
    "externalUrl": "https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/",
    "createdAt": "2026-12-20T14:02:11Z",
    "collectedAt": "2026-12-23T09:15:05Z",
    "commentCountReported": 243,
    "commentsDownloaded": true,
    "commentsComplete": false
  }
]
```

### `GET /api/posts/1187/comments`

The comments are returned as a flat list. `parentCommentId` and `depth` encode the tree,
and a top-level comment has `parentCommentId: null`.

```json
[
  {
    "id": 90211,
    "redditId": "m8k2abc",
    "postId": 1187,
    "parentCommentId": null,
    "author": "<username>",
    "body": "What was your stop placement on the ORB entries?",
    "score": 88,
    "depth": 0,
    "createdAt": "2026-12-20T15:10:42Z",
    "collectedAt": "2026-12-23T09:15:31Z",
    "deleted": false
  },
  {
    "id": 90212,
    "redditId": "m8k3def",
    "postId": 1187,
    "parentCommentId": 90211,
    "author": "<op username>",
    "body": "Below the opening range low, fixed 1R ...",
    "score": 41,
    "depth": 1,
    "createdAt": "2026-12-20T15:22:09Z",
    "collectedAt": "2026-12-23T09:15:31Z",
    "deleted": false
  }
]
```

---

## 3. Constraints and open questions for the strategy discussion

1. **Comment cap: about 25 per call (verified 2026-12-23).** Crawlora scrapes the Reddit
   HTML page (`data.source.type = "html"`), so `/comments/{postId}` returns only the first
   batch the page loads, about 25 comments and at most 2 levels deep, even when
   `limit=100`. There is no "load more". Test on `1yn5uqs` (100 comments reported):
   | sorts fetched | unique comments |
   |---|---|
   | `confidence` only | 25 |
   | + `new`, `top`, `old`, `qa` | 65 |
   | + `controversial` (6 calls) | 69 |
   Recommended approach: fetch every sort, then merge and deduplicate by Reddit comment ID.
   This costs 6 calls per post (about 80 s on the free tier) and gets roughly 70% of a
   100-comment thread. Deep reply chains are still lost. The fix for the parser is to read
   `parent_id` and `depth` as they are today, and to set `commentsComplete=false` when the
   unique count is below `post.comment_count`.
2. **Where the post comes from (resolved).** The comments response also contains
   `data.post`, with `id`, `title`, `selftext`, `author`, `score`, `upvote_ratio`,
   `comment_count`, `created`, `flair`, `url` and `permalink`. The parser ignores it today.
   A single call therefore gives both the post and its comments, and no search is needed.
3. **Rate limit.** On the free tier (5 requests a minute, paced 13 s apart), each URL costs
   1 request (one sort) or 6 requests (every sort merged), roughly 13–80 s. The upper limit of 50 URLs means a synchronous call can run
   for more than 20 minutes. Options: lower the maximum (for example to 10), or make the
   endpoint asynchronous (`202 Accepted` + `GET /api/datasets/{id}` to poll `status=RUNNING`).
4. **Re-importing.** Posts are upserted per dataset. Importing the same URL into a new
   dataset creates a new snapshot, which is useful for tracking score and comment growth.
5. **Possible future option:** `includeData=true`, which would return the post and its
   comment tree inline in the 201 response so callers need only one request.
