# CodeX – High-Level Design (HLD)

## 1. Project Introduction
**CodeX with kartik** is a full-stack, multi-language online code compiler and AI-assisted code optimization platform built with **Java 21**, **Spring Boot 3.3.5**, **Thymeleaf**, **Monaco Editor**, and **Judge0 Community Edition (CE)**, with **AI Intent Mode** powered by **Google Gemini** (`gemini-3.5-flash-lite` default) or **OpenAI** (`gpt-4o-mini` optional).

It enables users to write, edit, supply custom standard input (`stdin`), compile, and execute programs across **20 programming languages** directly in the browser, while also offering one-click **AI Intent Mode** to analyze Big-O time/space complexity, view line-level diffs, and apply undo-safe optimizations for **Java, C, C++, and Python**.

---

## 2. Project Objectives
1. Provide a zero-setup, browser-based IDE for compiling and executing code across 20 languages.
2. Isolate untrusted user code execution using **Judge0 CE** sandboxes (`isolate`) with strict CPU, wall-time, memory, and file-size limits.
3. Support automatic failover between a local Docker Judge0 instance (`http://localhost:2358`) and the public Judge0 CE endpoint (`https://ce.judge0.com`).
4. Deliver one-click **AI Intent Mode** optimization with Big-O complexity comparison, LCS line diffing, and single-step `Ctrl+Z` undo support.
5. Maintain clean separation of concerns without requiring a database or separate Node.js/React frontend build pipeline.

---

## 3. Problem Statement
Students, competitive programmers, and developers frequently need a fast, reliable environment to test snippets, verify algorithms with custom `stdin`, and understand time/space complexity trade-offs without installing local compilers (GCC, JDK, Python, Go, Rust, etc.) or manually prompting external AI tools. **CodeX** solves this by combining a sandboxed multi-language execution engine with an integrated, prompt-free AI optimization workflow.

---

## 4. Scope of the Project
### In Scope
- Browser-based IDE with Monaco Editor (plus automatic `<textarea>` fallback if CDN is blocked).
- Dynamic language discovery and caching (20 languages) from Judge0 `/languages`.
- Asynchronous code submission (`POST /api/execute`) and token-based polling (`GET /api/result/{token}`).
- Custom `stdin` input, compilation output, `stdout`, `stderr`, CPU time, memory, and API latency metrics.
- **AI Intent Mode** (`POST /api/ai/intent-optimize`) for Java, C, C++, and Python with Judge0 syntax pre-check, Big-O analysis, diff viewer, and undo-safe apply.
- Dark/Light UI themes, Monaco syntax themes, font-size controls, split-pane resizers, and mobile-responsive layout.

### Out of Scope / Current Limitations
- **No Persistent Database**: No user accounts, login, saved code history, or optimization history database.
- **In-Memory State**: Active Judge0 submission tracking and AI rate-limit windows are stored in memory (`ConcurrentHashMap`), so they reset on server restart and are scoped to a single backend instance.
- **Intent Mode Language Scope**: AI Intent Mode supports **Java, C, C++, and Python** only (other 16 languages are supported for compilation/execution only).

---

## 5. Functional Requirements
| ID | Requirement | Implementation |
|---|---|---|
| FR-1 | Serve web IDE at `/` and `/index` | `HomeController.index()` renders `index.html` |
| FR-2 | List supported languages dynamically | `GET /api/languages` via `LanguageService` + `LanguageMapper` |
| FR-3 | Execute code with custom `stdin` | `POST /api/execute` + `GET /api/result/{token}` |
| FR-4 | Display compilation, runtime, and TLE errors | `ExecutionStatusMapper` + `output-panel.html` |
| FR-5 | Editor utilities (Reset, Clear, Copy, Find, Fullscreen, Themes, Font) | `app.js` + `editor.js` |
| FR-6 | One-click AI Intent Mode optimization | `POST /api/ai/intent-optimize` + `intent-mode.js` |
| FR-7 | Complexity comparison, Diff viewer, Apply with `Ctrl+Z` undo | `intent-panel.html` + `editor.js` (`executeEdits`) |
| FR-8 | Health & engine connectivity check | `GET /api/health` via `HealthController` |

---

## 6. Non-Functional Requirements
- **Security**: API keys (`GEMINI_API_KEY`, `CODEX_AI_API_KEY`, `JUDGE0_API_KEY`) remain strictly on the backend; null-byte rejection; payload size limits (`65536 B` execution, `32768 B` AI); CORS allowlist; per-client AI rate limiting (`12 req / 60s`).
- **Performance**: O(1) status/language lookups via `HashMap`/`Set`; 300s language catalog cache; 750ms polling interval with 25s max duration; 128 KB output truncation.
- **Reliability**: Primary-to-fallback Judge0 failover; bounded transient retries (`maxRetries=2`) for AI calls; Monaco CDN 6s timeout fallback to `<textarea>`.
- **Usability & Responsiveness**: Obsidian Carbon dark/light themes, keyboard shortcuts (`Ctrl+Enter`, `Ctrl+K`, `F11`, `Ctrl+Z`), mobile stacked layout (`< 992px`).

---

## 7. System Architecture
CodeX follows a **3-Tier Monolithic Web + External Microservice Integration** architecture:
1. **Presentation Tier (Browser)**: Thymeleaf-rendered HTML5, Bootstrap 5, CSS3, Vanilla JS (`app.js`, `editor.js`, `compiler.js`, `intent-mode.js`), and Monaco Editor.
2. **Application Tier (Spring Boot 3.3.5 / Java 21)**: Thin `@RestController`s, `@Service` business logic, `RestClient` HTTP clients, and centralized `GlobalExceptionHandler`.
3. **External Execution & AI Tier**:
   - **Judge0 CE** (`http://localhost:2358` primary Docker or `https://ce.judge0.com` fallback).
   - **Google Gemini API** (`generativelanguage.googleapis.com`) / **OpenAI API** (`api.openai.com`).

```mermaid
flowchart TB
    User["Developer / Student (Browser)"]
    UI["CodeX Frontend\n(Thymeleaf + Bootstrap 5 + Monaco Editor + Vanilla JS)"]
    API["Spring Boot Backend\n(HomeController, CompilerController, LanguageController, HealthController, IntentModeController)"]
    Svc["Service Layer\n(CompilerService, LanguageService, Judge0ClientService, IntentModeService, PromptBuilderService, AIClientService)"]
    J0Primary["Local Judge0 CE\n(Docker: localhost:2358)"]
    J0Fallback["Cloud Judge0 CE Fallback\n(ce.judge0.com)"]
    Gemini["Google Gemini API\n(gemini-3.5-flash-lite)"]
    OpenAI["OpenAI API (Optional)\n(gpt-4o-mini)"]

    User --> UI
    UI -->|"HTTP / JSON (GET, POST)"| API
    API --> Svc
    Svc -->|"RestClient (Primary)"| J0Primary
    Svc -.->|"Automatic Failover"| J0Fallback
    Svc -->|"RestClient + x-goog-api-key"| Gemini
    Svc -.->|"Optional Provider"| OpenAI
```

---

## 8. Technology Stack
| Layer | Technology | Version / Details |
|---|---|---|
| Language | Java | 21 (source/target release) |
| Backend Framework | Spring Boot | 3.3.5 (`web`, `thymeleaf`, `validation`, `test`) |
| HTTP Client | Spring `RestClient` | `SimpleClientHttpRequestFactory` with configured timeouts |
| Frontend | HTML5, CSS3, Vanilla JS | Bootstrap 5.3.3, Lucide Icons 0.460.0, Monaco Editor 0.52.2 |
| Execution Engine | Judge0 CE | Local Docker (`v1.13.1`) or Cloud (`ce.judge0.com`) |
| AI Provider | Google Gemini / OpenAI | `gemini-3.5-flash-lite` (default) / `gpt-4o-mini` |
| Build & Test | Maven, JUnit 5, MockMvc | `spring-boot-maven-plugin`, Surefire |

---

## 9. Overall System Workflow
1. **Initialization**: Browser loads `/` -> `app.js` calls `GET /api/health` and `GET /api/languages` -> populates 20 languages and engine status badge.
2. **Code Execution**: User writes code + optional `stdin` -> clicks **Run** -> `POST /api/execute` returns a `token` (`202 Accepted`) -> `compiler.js` polls `GET /api/result/{token}` every `750ms` until `terminal: true` -> renders `stdout`, `stderr`, `compile_output`, and metrics.
3. **AI Intent Mode**: User clicks **Intent Mode** -> `intent-mode.js` sends `POST /api/ai/intent-optimize` -> backend validates, optionally pre-checks syntax via Judge0, prompts Gemini, validates raw JSON (no markdown fences) -> frontend renders Big-O cards, LCS diff, and details -> user confirms **Apply** (undoable with `Ctrl+Z`).

---

## 10. Component Architecture
```mermaid
flowchart LR
    subgraph Frontend
        E["editor.js\n(Monaco + Fallback)"]
        C["compiler.js\n(Execution Polling)"]
        I["intent-mode.js\n(State Machine + Diff)"]
        A["app.js\n(UI Orchestrator)"]
        A --> E
        A --> C
        A --> I
    end

    subgraph Backend_Controllers
        HC["HomeController"]
        CC["CompilerController"]
        LC["LanguageController"]
        HEC["HealthController"]
        IC["IntentModeController"]
    end

    subgraph Backend_Services
        CS["CompilerService"]
        LS["LanguageService"]
        JCS["Judge0ClientService"]
        IMS["IntentModeService"]
        PBS["PromptBuilderService"]
        ACS["AIClientService"]
    end

    subgraph Clients
        JC["Judge0Client"]
        GPA["GeminiProviderAdapter"]
        OPA["OpenAiProviderAdapter"]
    end

    C --> CC
    A --> LC
    A --> HEC
    I --> IC
    CC --> CS
    LC --> LS
    HEC --> JCS
    IC --> IMS
    CS --> LS
    CS --> JCS
    LS --> JCS
    JCS --> JC
    IMS --> LS
    IMS --> JCS
    IMS --> PBS
    IMS --> ACS
    ACS --> GPA
    ACS --> OPA
```

---

## 11. External Services and Integrations
1. **Judge0 CE**: Handles sandboxed compilation and execution (`POST /submissions`, `GET /submissions/{token}`, `GET /languages`).
2. **Google Gemini API**: `POST /v1beta/models/{model}:generateContent` using `x-goog-api-key` header and structured JSON `responseSchema`.
3. **OpenAI API (Optional)**: `POST /v1/chat/completions` using `Authorization: Bearer` header and `response_format: json_object`.
4. **CDN Assets**: Bootstrap 5.3.3, Lucide Icons 0.460.0, Monaco Editor 0.52.2, Google Fonts (`Inter`, `JetBrains Mono`).

---

## 12. Data Flow Diagrams (DFD)

### DFD Level 0 (Context Diagram)
```mermaid
flowchart LR
    User(["User"]) -->|"Source Code, STDIN, Language, Intent Trigger"| CodeX["CodeX System\n(Spring Boot + Thymeleaf)"]
    CodeX -->|"Output, Errors, Big-O Analysis, Diff"| User
    CodeX -->|"Submission Payload"| Judge0["Judge0 CE Engine"]
    Judge0 -->|"Token, Execution Result, Languages"| CodeX
    CodeX -->|"Optimization Prompt"| AI["Gemini / OpenAI API"]
    AI -->|"Structured JSON Optimization"| CodeX
```

### DFD Level 1
```mermaid
flowchart TB
    User(["User"])
    P1["1.0 Language & Health\nDiscovery"]
    P2["2.0 Code Validation &\nExecution Dispatch"]
    P3["3.0 Result Polling &\nStatus Mapping"]
    P4["4.0 AI Intent Mode\nOptimization"]
    Store1[("In-Memory Language\nCache (300s TTL)")]
    Store2[("ConcurrentHashMap\nSubmission Tracker")]
    Store3[("In-Memory Rate\nLimit Windows")]
    J0["Judge0 CE"]
    AI["Gemini / OpenAI"]

    User -->|"Load IDE"| P1
    P1 <--> Store1
    P1 <--> J0
    User -->|"Run Code + STDIN"| P2
    P2 --> Store2
    P2 --> J0
    User -->|"Poll Token"| P3
    P3 <--> Store2
    P3 <--> J0
    P3 -->|"stdout / stderr / compile_output"| User
    User -->|"Click Intent Mode"| P4
    P4 <--> Store3
    P4 -->|"Optional Syntax Check"| J0
    P4 <--> AI
    P4 -->|"Complexity + Diff + Optimized Code"| User
```

---

## 13. Use Case Diagram
```mermaid
flowchart LR
    Actor["Developer / Student"]
    subgraph CodeX_System["CodeX Online Compiler"]
        UC1(["Select Programming Language"])
        UC2(["Write / Edit Code in Monaco"])
        UC3(["Provide Custom STDIN"])
        UC4(["Compile & Run Code"])
        UC5(["View Output / Compile & Runtime Errors"])
        UC6(["Toggle Theme / Font / Fullscreen"])
        UC7(["Run AI Intent Mode Optimization"])
        UC8(["Inspect Big-O & Code Diff"])
        UC9(["Apply with Ctrl+Z Undo or Discard"])
    end
    Actor --> UC1
    Actor --> UC2
    Actor --> UC3
    Actor --> UC4
    Actor --> UC5
    Actor --> UC6
    Actor --> UC7
    UC7 --> UC8
    UC8 --> UC9
```

---

## 14. Security, Deployment, and Scalability Considerations
- **Security Architecture**:
  - Environment-variable-only API keys (`GEMINI_API_KEY`, `CODEX_AI_API_KEY`, `OPENAI_API_KEY`, `JUDGE0_API_KEY`), never exposed to Thymeleaf HTML or JS.
  - Null-byte checks, UTF-8 byte-size limits, token regex validation (`^[A-Za-z0-9_-]{8,128}$`), and sliding-window AI rate limiting.
  - Judge0 sandbox disables network access (`enable-network: false`) and enforces CPU (`5.0s`), wall (`10.0s`), and memory (`256 MB`) caps.
- **Deployment Architecture**:
```mermaid
flowchart TB
    Client["User Browser (HTTPS / HTTP)"]
    App["CodeX Spring Boot JAR\n(Port 8080, Embedded Tomcat)"]
    subgraph Local_Docker["Optional Local Docker Compose (judge0-local)"]
        J0Server["judge0-server (:2358)"]
        J0Worker["judge0-workers"]
        PG[("PostgreSQL 13")]
        Redis[("Redis 6")]
        J0Server --> PG
        J0Server --> Redis
        J0Worker --> PG
        J0Worker --> Redis
    end
    CloudJ0["Judge0 CE Cloud Fallback\n(ce.judge0.com)"]
    GeminiCloud["Google Gemini Cloud\n(generativelanguage.googleapis.com)"]

    Client --> App
    App --> J0Server
    App -.-> CloudJ0
    App --> GeminiCloud
```
- **Scalability & Performance**: Stateless HTTP APIs except for in-memory `submissionTracker` and `rateLimitWindows`. Scaling horizontally to multiple instances would require externalizing those two maps to Redis.
