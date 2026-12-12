# CodeX With kartik — System Architecture

## 1. Architectural Overview

**CodeX With kartik** follows a clean, layered Spring Boot MVC + REST architecture paired with an isolated **Judge0 Community Edition** execution backend. Untrusted user code is **never** executed inside the JVM (`ProcessBuilder` / `Runtime.exec()` are strictly prohibited); every compilation and runtime step happens inside Judge0's isolated Linux sandbox containers.

```
┌────────────────────────────────────────────────────────────────────────────┐
│                         Browser (Thymeleaf + Monaco IDE)                   │
│  index.html + fragments (header, editor, input-panel, output-panel, footer)│
│  Vanilla JS: editor.js (Monaco AMD) + compiler.js (Async Token Polling)    │
└───────────────────────────────┬──────────────────────┬─────────────────────┘
                                │ GET / (HTML)         │ AJAX JSON (/api/*)
                                ▼                      ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                   Spring Boot 3.3.x Backend (Java 21)                      │
│  Controllers : HomeController, LanguageController, CompilerController,     │
│                HealthController                                            │
│  Services    : LanguageService (TTL Cache), CompilerService (Validation &  │
│                Concurrency Guard), Judge0ClientService (Timing & Truncate) │
│  Utilities   : LanguageMapper, ExecutionStatusMapper                       │
│  Client      : Judge0Client (Spring RestClient + Timeout/Error Mapping)    │
└──────────────────────────────────────────┬─────────────────────────────────┘
                                           │ HTTP + Backend API Credentials
                                           ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                  Judge0 Community Edition (Docker Compose)                 │
│  server (API :2358) ──▶ Redis Queue ──▶ worker (isolate cgroup sandbox)    │
│                                  └──▶ PostgreSQL 16.2                      │
└────────────────────────────────────────────────────────────────────────────┘
```

## 2. Package & Responsibility Breakdown (`com.codex.compiler`)

| Package | Components | Responsibility |
| --- | --- | --- |
| `com.codex.compiler` | `CodexCompilerApplication` | Bootstraps Spring Boot and binds `CompilerProperties`. |
| `config` | `CompilerProperties`, `RestClientConfig`, `CorsConfig` | Externalized configuration (`application.yml` + env vars), HTTP client timeouts & Judge0 auth headers, explicit `/api/**` CORS rules. |
| `controller` | `HomeController`, `LanguageController`, `CompilerController`, `HealthController` | Thin MVC & REST endpoints; zero business logic; constructor-based DI. |
| `service` | `LanguageService`, `CompilerService`, `Judge0ClientService` | Dynamic language catalog caching, input/size validation, active submission tracking, output truncation, latency tracking, health probes. |
| `client` | `Judge0Client` | Low-level `RestClient` adapter for Judge0 `/languages/`, `/submissions`, `/submissions/{token}` and HTTP error translation. |
| `dto` | `CodeExecutionRequest`, `SubmissionResponse`, `ExecutionResultResponse`, `LanguageResponse`, `ApiErrorResponse` | Strict API boundary models decoupled from Judge0's internal schema. |
| `util` | `LanguageMapper`, `ExecutionStatusMapper` | Dynamic Judge0 language classification and Judge0 status-ID normalization. |
| `exception` | `Judge0ApiException`, `GlobalExceptionHandler` | Unified JSON error payloads with accurate HTTP status codes (`400`, `404`, `429`, `502`, `503`, `504`). |

## 3. Asynchronous Token-Based Execution Flow

1. User opens `GET /`; `HomeController` renders `templates/index.html` with Thymeleaf fragments and backend limits/polling config.
2. `app.js` loads `/api/health` and `/api/languages` in parallel. `LanguageService` checks its TTL-cached catalog and, if cold/expired, calls Judge0 `GET /languages/` to obtain actual dynamic language IDs and compiler versions.
3. User writes code in Monaco Editor, optionally enters `stdin`, and clicks **Run Code** (or presses `Ctrl+Enter`).
4. `compiler.js` locks the Run button against duplicate submissions and sends `POST /api/execute`.
5. `CompilerService` validates:
   - Non-blank source code and UTF-8 byte limits (`maxSourceBytes`, `maxStdinBytes`)
   - Absence of null bytes (`\u0000`)
   - Dynamic language ID validity via `LanguageService`
   - Active concurrency cap (`maxConcurrentSubmissions`)
6. `Judge0Client` submits `POST /submissions?base64_encoded=false&wait=false` with strict sandbox resource limits (`cpu_time_limit`, `wall_time_limit`, `memory_limit`, `max_file_size`, `enable_network: false`) and returns the submission token immediately (HTTP `202 Accepted`).
7. `compiler.js` polls `GET /api/result/{token}` via `setTimeout` until `terminal: true` (or user clicks **Stop**, or max polling duration elapses).
8. `CompilerService` updates submission state, `Judge0ClientService` measures Judge0 API response latency separately from Judge0's reported `time`, safely caps oversized output (`maxOutputBytes`), and returns normalized status (`Accepted`, `Compilation Error`, `Runtime Error`, `Time Limit Exceeded`, `Processing`, `Internal Execution Error`).

## 4. Security Architecture

- **No Host Execution:** Zero use of `ProcessBuilder`, `Runtime.getRuntime().exec()`, or scripting engines in Java.
- **Sandbox Isolation:** Judge0 executes user code inside `isolate` sandboxes with network disabled (`enable_network: false`), CPU/wall-clock limits, memory caps, and max output file size limits (`judge0.conf.example` and submission payload overrides).
- **Credential Hygiene:** `JUDGE0_API_KEY` and `JUDGE0_BASE_URL` reside solely in environment variables read by the Spring Boot backend.
- **Input & Output Guardrails:** Byte-length bounds on `sourceCode`, `stdin`, and `stdout`/`stderr`/`compile_output`; strict regex validation on `token` path parameters (`^[A-Za-z0-9_-]{8,128}$`).
- **No Unnecessary Attack Surface:** No authentication, user database, or JPA entities in Version 1.
