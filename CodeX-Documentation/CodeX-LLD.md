# CodeX – Low-Level Design (LLD)

## 1. Complete Project Folder Structure
```text
CodeX/
├── .env.example
├── .gitignore
├── README.md
├── docs/
│   ├── API_DOCUMENTATION.md
│   ├── ARCHITECTURE.md
│   ├── DATA_STRUCTURES_AND_ALGORITHMS.md
│   └── LOCAL_SETUP.md
├── judge0-local/
│   ├── docker-compose.yml
│   ├── judge0.conf.example
│   └── README.md
└── codex-backend/
    ├── pom.xml
    └── src/
        ├── main/
        │   ├── java/com/codex/compiler/
        │   │   ├── CodexCompilerApplication.java
        │   │   ├── client/Judge0Client.java
        │   │   ├── config/
        │   │   │   ├── CompilerProperties.java
        │   │   │   ├── CorsConfig.java
        │   │   │   └── RestClientConfig.java
        │   │   ├── controller/
        │   │   │   ├── CompilerController.java
        │   │   │   ├── HealthController.java
        │   │   │   ├── HomeController.java
        │   │   │   ├── IntentModeController.java
        │   │   │   └── LanguageController.java
        │   │   ├── dto/
        │   │   │   ├── ApiErrorResponse.java
        │   │   │   ├── CodeExecutionRequest.java
        │   │   │   ├── ComplexityDetails.java
        │   │   │   ├── ExecutionResultResponse.java
        │   │   │   ├── IntentModeRequest.java
        │   │   │   ├── IntentModeResponse.java
        │   │   │   ├── LanguageResponse.java
        │   │   │   └── SubmissionResponse.java
        │   │   ├── exception/
        │   │   │   ├── GlobalExceptionHandler.java
        │   │   │   ├── IntentModeException.java
        │   │   │   └── Judge0ApiException.java
        │   │   ├── service/
        │   │   │   ├── AIClientService.java
        │   │   │   ├── CompilerService.java
        │   │   │   ├── IntentModeService.java
        │   │   │   ├── Judge0ClientService.java
        │   │   │   ├── LanguageService.java
        │   │   │   ├── PromptBuilderService.java
        │   │   │   └── ai/
        │   │   │       ├── AiProviderAdapter.java
        │   │   │       ├── GeminiProviderAdapter.java
        │   │   │       └── OpenAiProviderAdapter.java
        │   │   └── util/
        │   │       ├── ExecutionStatusMapper.java
        │   │       └── LanguageMapper.java
        │   └── resources/
        │       ├── application.yml
        │       ├── static/
        │       │   ├── css/style.css
        │       │   ├── images/codex-logo.svg
        │       │   └── js/
        │       │       ├── app.js
        │       │       ├── compiler.js
        │       │       ├── editor.js
        │       │       └── intent-mode.js
        │       └── templates/
        │           ├── index.html
        │           └── fragments/
        │               ├── editor.html
        │               ├── footer.html
        │               ├── header.html
        │               ├── input-panel.html
        │               ├── intent-panel.html
        │               └── output-panel.html
        └── test/java/com/codex/compiler/
            ├── CodexIntegrationTest.java
            ├── IntentModeIntegrationTest.java
            ├── service/AIClientServiceTest.java
            ├── service/IntentModeServiceTest.java
            └── util/
                ├── ExecutionStatusMapperTest.java
                └── LanguageMapperTest.java
```

---

## 2. Module-wise Explanation & Class Responsibilities

| Package | Class | Responsibility |
|---|---|---|
| `config` | `CompilerProperties` | `@ConfigurationProperties(prefix="compiler")` binding `Judge0`, `Limits`, `Polling`, `Cors`, and `Ai` settings. |
| `config` | `RestClientConfig` | Builds `judge0RestClient`, `FallbackJudge0Target`, and `AiRestClientTarget` with independent timeouts. |
| `config` | `CorsConfig` | Configures CORS mappings for `/api/**` from `compiler.cors.allowed-origins`. |
| `controller` | `HomeController` | Serves `index.html` and injects polling/size limits into Thymeleaf model. |
| `controller` | `CompilerController` | Exposes `POST /api/execute` and `GET /api/result/{token}`. |
| `controller` | `LanguageController` | Exposes `GET /api/languages?refresh=false`. |
| `controller` | `HealthController` | Exposes `GET /api/health` with Judge0 connectivity and active submission count. |
| `controller` | `IntentModeController` | Exposes `POST /api/ai/intent-optimize` and extracts client IP for rate limiting. |
| `service` | `CompilerService` | Validates code/stdin, throttles concurrent runs (`ConcurrentHashMap`), dispatches & tracks tokens. |
| `service` | `LanguageService` | Caches mapped Judge0 languages for 300s with synchronized double-checked refresh. |
| `service` | `Judge0ClientService` | Wraps `Judge0Client`, measures latency, and safely truncates UTF-8 outputs. |
| `service` | `IntentModeService` | Validates language/code, enforces rate limit, runs optional Judge0 syntax pre-check, parses/validates AI JSON. |
| `service` | `PromptBuilderService` | Builds strict system + user prompts enforcing Big-O accuracy and raw code (no markdown fences). |
| `service` | `AIClientService` | Resolves API key (env + Windows Registry fallback), dispatches to `AiProviderAdapter`, retries transient errors. |
| `client` | `Judge0Client` | Low-level HTTP calls to Judge0 with automatic failover from Primary to Fallback. |
| `util` | `ExecutionStatusMapper` | `HashMap<Integer, MappedStatus>` for O(1) Judge0 status classification. |
| `util` | `LanguageMapper` | Maps raw Judge0 runtimes to 20 CodeX languages (`ArrayList`, `HashMap`, `Set`). |
| `exception` | `GlobalExceptionHandler` | `@RestControllerAdvice` returning consistent `ApiErrorResponse` JSON for all errors. |

---

## 3. Important Methods and Functions

### Backend
- `CompilerService.submitExecution(CodeExecutionRequest)` -> validates payload, resolves language, checks `maxConcurrentSubmissions`, submits to Judge0, stores `SubmissionMetadata`, returns `SubmissionResponse`.
- `CompilerService.getExecutionResult(String token)` -> validates token regex, fetches result from `Judge0ClientService`, marks terminal, evicts expired entries.
- `IntentModeService.optimize(IntentModeRequest, String clientKey)` -> normalizes language (`c++` -> `cpp`, `py` -> `python`), validates code, enforces sliding-window rate limit, runs `runOptionalSyntaxPreCheck`, calls `AIClientService`, validates JSON via `parseAndValidateResponse`.
- `AIClientService.resolveApiKey(String providerKey, CompilerProperties.Ai)` -> checks `GEMINI_API_KEY` / `OPENAI_API_KEY` -> `compiler.ai.api-key` -> `CODEX_AI_API_KEY` -> `AI_API_KEY` -> Windows Registry (`HKCU\Environment` / `HKLM\...\Environment`) via `reg.exe`.

### Frontend
- `CodeXEditor.applyCodePreservingUndo(value)` (`editor.js`) -> uses Monaco `pushUndoStop()` + `executeEdits('intent-mode', ...)` so a single `Ctrl+Z` restores original code.
- `CodeXCompiler.executeCode(...)` (`compiler.js`) -> `POST /api/execute` followed by `setTimeout` polling on `GET /api/result/{token}` with `AbortController` and `maxPollDurationMs` guard.
- `CodeXIntentMode.computeLineDiff(orig, opt)` (`intent-mode.js`) -> LCS dynamic programming diff pairing consecutive removed+added lines into `modified` rows.

---

## 4. Database Design & ER Diagram
**Not Applicable**: CodeX intentionally has **no relational or NoSQL database**. All state is either:
- Ephemeral in-memory (`ConcurrentHashMap<String, SubmissionMetadata>`, `ConcurrentHashMap<String, Deque<Instant>>`, `volatile CachedCatalog`), or
- Browser `localStorage` (`codex.ui.theme`, `codex.editor.theme`, `codex.editor.fontSize`).

---

## 5. Sequence Diagrams

### A. User Opens CodeX & Selects Language
```mermaid
sequenceDiagram
    participant U as User (Browser)
    participant A as app.js / editor.js
    participant C as compiler.js
    participant B as Spring Boot Backend
    participant J as Judge0 CE

    U->>A: Open http://localhost:8080/
    A->>A: CodeXEditor.init() (Monaco or fallback)
    A->>C: fetchHealth() & fetchLanguages()
    C->>B: GET /api/health
    B->>J: GET /languages
    J-->>B: 200 OK (71 runtimes)
    B-->>C: 200 OK (UP / FALLBACK)
    C->>B: GET /api/languages
    B-->>C: 200 OK (20 mapped languages)
    A->>A: Populate dropdown & load Python starter code
    U->>A: Select Java from dropdown
    A->>A: selectLanguageById() -> CodeXEditor.switchLanguage()
```

### B. Code Submission, Custom STDIN, Execution & Output/Errors
```mermaid
sequenceDiagram
    participant U as User
    participant A as app.js
    participant C as compiler.js
    participant CC as CompilerController
    participant CS as CompilerService
    participant J as Judge0 CE

    U->>A: Enter code + STDIN, click Run
    A->>A: Validate non-empty & byte limits
    A->>A: Show #output-loading-banner, disable Run
    A->>C: executeCode({languageId, sourceCode, stdin})
    C->>CC: POST /api/execute
    CC->>CS: submitExecution(request)
    CS->>J: POST /submissions
    J-->>CS: 201 Created {token}
    CS-->>CC: SubmissionResponse (Processing)
    CC-->>C: 202 Accepted {token}
    loop Every 750ms (max 25s)
        C->>CC: GET /api/result/{token}
        CC->>CS: getExecutionResult(token)
        CS->>J: GET /submissions/{token}
        J-->>CS: Status (Processing / Accepted / Compilation Error / Runtime Error)
        CS-->>C: ExecutionResultResponse
    end
    C-->>A: onComplete(result)
    A->>A: Hide loading, render stdout/stderr/compile_output & metrics
```

### C. AI Intent Mode Optimization Workflow
```mermaid
sequenceDiagram
    participant U as User
    participant I as intent-mode.js
    participant IC as IntentModeController
    participant IS as IntentModeService
    participant J as Judge0 CE
    participant G as Gemini API

    U->>I: Click Intent Mode
    I->>I: Snapshot code & language, show Loading Skeleton
    I->>IC: POST /api/ai/intent-optimize {language, code}
    IC->>IS: optimize(request, clientIp)
    IS->>IS: Validate language, size, rate limit
    opt validateSyntaxBeforeOptimize == true
        IS->>J: Submit & poll syntax pre-check
        J-->>IS: Compilation / Runtime status
    end
    IS->>G: POST :generateContent (x-goog-api-key)
    G-->>IS: Structured JSON response
    IS->>IS: Validate JSON, Big-O fields, no markdown fences
    IS-->>IC: 200 OK IntentModeResponse
    IC-->>I: Render Big-O cards, LCS Diff, Details
    U->>I: Click Apply -> Confirm Apply
    I->>I: CodeXEditor.applyCodePreservingUndo(optimizedCode)
```

---

## 6. Error Handling & Input Validation
- **Bean Validation**: `@NotBlank` / `@NotNull` on `CodeExecutionRequest` and `IntentModeRequest` handled by `GlobalExceptionHandler.handleValidationException()` (`400 Bad Request` with `validationErrors`).
- **Domain Exceptions**: `Judge0ApiException` and `IntentModeException` carry `HttpStatus` + `errorCode` (`EMPTY_CODE`, `UNSUPPORTED_LANGUAGE`, `CODE_TOO_LARGE`, `SYNTAX_ERROR`, `AI_NOT_CONFIGURED`, `AI_AUTH_ERROR`, `AI_RATE_LIMITED`, `AI_TIMEOUT`, `AI_INVALID_RESPONSE`, `JUDGE0_UNAVAILABLE`, `JUDGE0_TIMEOUT`).
- **Frontend**: `compiler.js` and `intent-mode.js` always clear loading states in `try/catch/finally` and surface actionable Retry/Discard controls.

---

## 7. Configuration & Environment Variables
Configured in [application.yml](file:///D:/AntiGravity/CodeX/codex-backend/src/main/resources/application.yml) and documented in [.env.example](file:///D:/AntiGravity/CodeX/.env.example):
- `SERVER_PORT` (`8080`)
- `JUDGE0_BASE_URL` (`http://localhost:2358`), `JUDGE0_FALLBACK_URL` (`https://ce.judge0.com`), `JUDGE0_FALLBACK_ENABLED` (`true`)
- `CODEX_AI_PROVIDER` (`gemini`), `GEMINI_API_KEY` (primary), `CODEX_AI_API_KEY` (fallback), `CODEX_AI_MODEL` (`gemini-3.5-flash-lite` default), `CODEX_AI_MAX_SOURCE_BYTES` (`32768`), `CODEX_AI_VALIDATE_SYNTAX` (`true`).
