# CodeX – System Architecture

## 1. Architectural Style
**CodeX** uses a **Layered Monolithic Spring Boot Architecture** paired with **External Sandboxed Execution (Judge0 CE)** and **External AI Inference (Google Gemini / OpenAI)**:

- **Controller Layer**: Thin REST & MVC endpoints (`HomeController`, `CompilerController`, `LanguageController`, `HealthController`, `IntentModeController`).
- **Service Layer**: Validation, concurrency throttling, caching, rate limiting, prompt engineering, and response verification.
- **Integration / Client Layer**: `Judge0Client` (primary + fallback failover) and `AiProviderAdapter` (`GeminiProviderAdapter`, `OpenAiProviderAdapter`).
- **Presentation Layer**: Server-rendered Thymeleaf templates (`index.html` + 6 fragments) enhanced with modular Vanilla JS (`editor.js`, `compiler.js`, `intent-mode.js`, `app.js`).

---

## 2. End-to-End Request Topology

```mermaid
flowchart LR
    Browser["Browser Client\n(Monaco + Vanilla JS)"]
    Tomcat["Embedded Tomcat (:8080)"]
    MVC["Spring MVC / @RestController"]
    Core["Core Services\n(CompilerService, IntentModeService, LanguageService)"]
    J0["Judge0 CE\n(localhost:2358 -> ce.judge0.com)"]
    AI["Gemini API\n(gemini-3.5-flash-lite)"]

    Browser <-->|"HTML / CSS / JS / JSON"| Tomcat
    Tomcat --> MVC --> Core
    Core <-->|"HTTP RestClient"| J0
    Core <-->|"HTTPS RestClient"| AI
```

---

## 3. Data Structures & State Management
| Component | Data Structure | Purpose | Complexity |
|---|---|---|---|
| `CompilerService` | `ConcurrentHashMap<String, SubmissionMetadata>` | Thread-safe active token tracking & eviction | O(1) lookup |
| `ExecutionStatusMapper` | `Map<Integer, MappedStatus>` (`HashMap`) | Judge0 status ID -> CodeX label & terminal flag | O(1) lookup |
| `LanguageMapper` | `ArrayList`, `HashMap`, `HashSet` | Ordered dropdown list + O(1) ID validation | O(1) lookup |
| `IntentModeService` | `ConcurrentHashMap<String, Deque<Instant>>` | Per-client sliding-window AI rate limiter | O(1) amortized |
| `intent-mode.js` | 2D `Int32Array` DP table | LCS line diff (`added`, `removed`, `modified`) | O(N * M) |

---

## 4. Resilience & Failover Design
1. **Judge0 Dual-Target Failover**: `RestClientConfig` builds `judge0RestClient` (primary `http://localhost:2358`) and `FallbackJudge0Target` (`https://ce.judge0.com`). On `ResourceAccessException`, `Judge0Client` automatically fails over.
2. **AI Transient Retry**: `AIClientService` retries only `ResourceAccessException` and HTTP `429` / `5xx` up to `maxRetries=2` with linear backoff (`350ms * attempt`).
3. **Monaco Offline Fallback**: `editor.js` sets a 6-second `monacoInitTimer` to switch to `#fallback-editor` (`<textarea>`) with `Tab` indentation and `Ctrl+Z` undo stack if CDN assets are blocked.
4. **Windows Registry Env Fallback**: `AIClientService` checks `HKCU\Environment` / `HKLM\...\Environment` via `reg.exe` when process env lacks `GEMINI_API_KEY` (e.g., after `setx` in an already-open IDE).
