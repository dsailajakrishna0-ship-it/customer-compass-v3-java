# ADR 0056: Tomcat on virtual threads, a model-call limit, and no blocking calls inside `synchronized`

Status: accepted, 2026-12-03. Java edition only (the Python edition is async and has no thread pool to size). No API contract change.

## Context

A request runs blocking code: a model call over HTTP (seconds), Postgres, Qdrant. On Tomcat's default pool (about 200 platform threads) 200 slow model calls use every thread, and request 201 waits. The agent runs (`AccountReviewRun`, `SupervisorRun`) already ran their graphs on `Executors.newVirtualThreadPerTaskExecutor()` to enforce the time limit, but the request thread that waited for them was still a platform thread.

Virtual threads make waiting cheap, which removes the thread pool as a limit. Two things then matter: what else limits the work, and whether anything pins a virtual thread (on Java 21 a virtual thread blocked inside `synchronized` keeps its carrier thread).

## Decision

1. `spring.threads.virtual.enabled` is **true** by default (`VIRTUAL_THREADS=false` turns it off), so request threads are virtual.
2. **A model-call limit** in `ModelGateway`: a fair `Semaphore` of `llm.max-concurrent-calls` (default 16, `LLM_MAX_CONCURRENT_CALLS`). A permit is held only while `client.complete` runs, not during retry waits. A caller that waits longer than `llm.queue-wait-seconds` (default 30) gets `LlmUnavailableException` with a "try again in a moment" message, the same kind of error the chain already throws.
3. **The database pool is sized on purpose**: `maximum-pool-size` is `DB_POOL_SIZE` (default 20, was Hikari's 10).
4. **No network call inside `synchronized`.** `VectorIndex` (Qdrant calls in `recreate` and `addEmbedded`) and `LlmController.models` (an HTTP fetch) use a `ReentrantLock`. The other `synchronized` sites guard only in-memory work (a map update, a lazy `new`) and stay.

## Consequences

- A burst of N requests no longer needs N platform threads. The limit on model calls is now an explicit number, not a side effect of the pool size.
- The numbers 16, 30 and 20 are starting points, **not measured**. They should be set from the provider's rate limit and the database's connection limit.
- A caller refused by the limit gets the same 503 path as an unavailable model chain.
- Checked: a test fires 200 virtual-thread callers at a limit of 4 and sees exactly 4 in flight; another sees a caller refused after its wait. The whole suite ran with `-Djdk.tracePinnedThreads=full` and printed no pinning trace. The tests use fake clients, so this does not prove there is no pinning on a real network path.
- Not changed: `ThreadLocal` use (`Tracing.FORCED_TRACE_ID`, MDC `request_id`) is set and cleared inside one request, which is safe on virtual threads; the agent runs hop to another virtual thread, as they did before.
