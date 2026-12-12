# Data Structures and Algorithms in CodeX With kartik

This document explains every data structure used across **CodeX With kartik**, why each was chosen, where it operates in the codebase, its time/space complexity, and why unnecessary structures were deliberately excluded.

---

## 1. Data Structures Used

### 1.1 `ArrayList`
- **Where used:**
  - `LanguageMapper.mapCatalog(...)`: constructs `ordered` (`ArrayList<LanguageResponse>`) in deterministic UI order (`C`, `C++`, `Java`, `Python`, `JavaScript`, `C#`, `PHP`, `Go`, `Ruby`).
  - `LanguageService.getSupportedLanguages(...)`: returns a defensive `new ArrayList<>(catalog.orderedLanguages())`.
  - `CompilerProperties.Cors.allowedOrigins`: stores configured CORS origin strings.
- **Why used:** Preserves insertion/display order for the dropdown selector and provides compact contiguous array backing for small sequential serialization into JSON.
- **Complexity:**
  - Append / indexed access: $O(1)$ amortized
  - Iteration (JSON serialization of $N$ languages): $O(N)$ time, $O(N)$ space (here $N \le 9$ mapped languages).

### 1.2 `HashMap`
- **Where used:**
  - `LanguageMapper.mapCatalog(...)`:
    - `specsByKey` (`HashMap<String, LanguageSpec>`): maps canonical keys (`"c"`, `"cpp"`, `"python"`, etc.) to metadata and starter templates.
    - `bestByKey` (`HashMap<String, ScoredCandidate>`): retains the highest-scoring Judge0 compiler variant per language (e.g., preferring Python 3 over Python 2).
    - `byId` (`HashMap<Integer, LanguageResponse>`): maps dynamic Judge0 `language_id` -> `LanguageResponse` for fast submission lookup.
  - `ExecutionStatusMapper`: maps Judge0 status IDs (`1`–`14`) to normalized CodeX status labels and `terminal` flags.
  - `GlobalExceptionHandler`: `LinkedHashMap<String, String>` preserves field validation error order cleanly.
  - Frontend `editor.js`: JavaScript `Map` (`draftsByKey`) maps language keys to per-language code drafts so switching languages never deletes user-written code.
- **Why used:** Eliminates linear scans or long `if/else` chains when looking up dynamic Judge0 language IDs, status codes, or user drafts.
- **Complexity:**
  - Lookup / insert (`get`, `put`): $O(1)$ average time, $O(K)$ worst-case on hash collision ($K$ = number of mapped languages $\le 9$ or statuses $= 14$).
  - Space: $O(N)$ for stored entries.

### 1.3 `HashSet`
- **Where used:**
  - `LanguageMapper.mapCatalog(...)`: `seenRawIds` (`HashSet<Integer>`) detects and skips duplicate language IDs advertised by Judge0, and `supportedIds` (`HashSet<Integer>`) stores valid dynamic language IDs.
  - `LanguageService.isSupportedLanguage(Integer languageId)`: performs $O(1)$ membership checks against `supportedIds`.
- **Why used:** Deduplicating raw catalog IDs and verifying allowed `languageId` inputs require pure set membership without key-value pairs.
- **Complexity:**
  - Membership / deduplication (`add`, `contains`): $O(1)$ average time.
  - Space: $O(M)$ where $M$ is the number of Judge0 language entries returned.

### 1.4 `ConcurrentHashMap`
- **Where used:**
  - `CompilerService.submissionTracker` (`ConcurrentHashMap<String, SubmissionMetadata>`): tracks active and recently completed submission tokens (`token`, `languageId`, `languageName`, `submittedAt`, `terminal` flag) across concurrent web requests.
- **Why used:** Multiple users/tabs can submit and poll concurrently across Spring Tomcat worker threads. `ConcurrentHashMap` provides thread-safe, lock-striped reads and updates without synchronizing the entire map, enabling:
  1. Concurrent active submission counting to enforce `maxConcurrentSubmissions`.
  2. Time-based eviction (`evictExpiredSubmissions`) to prevent unbounded memory growth.
- **Complexity:**
  - `put` / `get`: $O(1)$ average time, thread-safe.
  - Active-count check & TTL sweep: $O(A)$ where $A$ is bounded by `maxConcurrentSubmissions` + short-lived recent terminal metadata ($\approx O(1)$ bounded small constant).
  - Space: Bounded $O(A)$ due to periodic TTL eviction.

---

## 2. How Judge0 Uses a `Queue` (and Why CodeX Does Not Duplicate It)

- **Judge0 Architecture:** When `POST /submissions?base64_encoded=false&wait=false` is called, Judge0's API `server` pushes the submission job into a **Redis-backed FIFO Queue** (`Resque`). Background `worker` containers dequeue jobs and execute them inside isolated `isolate` sandboxes.
- **Why CodeX Excludes a Backend Queue:** Creating a second in-memory `Queue` inside Spring Boot would add duplicate buffering, risk losing queued jobs on backend restarts, and introduce synchronization complexity without speeding up Judge0 workers. Instead, CodeX forwards valid requests directly to Judge0's queue and tracks lightweight metadata in `ConcurrentHashMap`.

---

## 3. Excluded Structures (Intentional Scope Decisions)

- **`Deque`:** Not included in Version 1 because there is no recent-submissions history drawer or undo stack outside Monaco Editor's own built-in edit history buffer.
- **`PriorityQueue`:** Not included because Version 1 serves anonymous users with fair FIFO Judge0 scheduling; there are no paid priority tiers, weighted SLAs, or deadline-based preemptive queues. Adding a `PriorityQueue` artificially would complicate concurrency without a real scheduling requirement.
- **Relational Database / JPA Entities:** Deliberately excluded in Version 1 because all execution state is ephemeral in Judge0/Redis and no user registration exists.

---

## 4. Algorithmic Flows & Complexity Summary

| Operation | Algorithm / Pattern | Time Complexity | Space Complexity |
| --- | --- | --- | --- |
| Dynamic language mapping (`LanguageMapper`) | Single pass over $M$ raw Judge0 items with prefix matching + `HashSet` dedup + `HashMap` scoring | $O(M)$ | $O(M)$ |
| Cached language retrieval (`LanguageService`) | Volatile immutable snapshot + double-checked `synchronized` refresh on TTL expiry | $O(1)$ cache hit; $O(M)$ refresh | $O(N)$ ($N \le 9$) |
| Language ID validation | `HashMap` / `HashSet` lookup | $O(1)$ avg | $O(N)$ |
| Status normalization (`ExecutionStatusMapper`) | Immutable `HashMap` ID lookup | $O(1)$ | $O(1)$ (14 entries) |
| UTF-8 safe output truncation (`Judge0ClientService`) | Byte-length check + backward UTF-8 continuation-byte scan ($\le 3$ steps) | $O(L)$ where $L$ is output length | $O(L)$ bounded by `maxOutputBytes` |
| Asynchronous polling (`compiler.js`) | Non-overlapping `setTimeout` chain with `AbortController` and timeout bound | $O(P)$ polls ($P \le \lceil T_{\max} / \Delta t \rceil$) | $O(1)$ |
