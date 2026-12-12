# CodeX With kartik — Multi-Language Online Compiler Platform

**CodeX With kartik** is a full-stack, multi-language online compiler IDE built with **Java 21**, **Spring Boot 3**, **Thymeleaf**, **Bootstrap 5**, **Monaco Editor**, and **Judge0 Community Edition**.

Users can open the IDE directly without registration, pick a programming language, write code with syntax highlighting and IntelliSense, supply custom standard input (`stdin`), run programs inside an isolated Judge0 sandbox, and inspect real `stdout`, `stderr`, compilation output, CPU time, and memory usage.

---

## Key Features

- **Zero-Auth Instant Access:** Opens directly into the IDE with no login, signup, or database overhead.
- **Dynamic Multi-Language Support:** Dynamically queries Judge0 `/languages/` for real runtime IDs and versions across **C, C++, Java, Python, JavaScript, C#, PHP, Go, and Ruby**.
- **VS Code-Grade Monaco Editor:** Syntax highlighting, line numbers, auto-indentation, bracket pair colorization, code suggestions, Find & Replace (`Ctrl+F` / `Ctrl+H`), font sizing, Dark/Light/High-Contrast themes, and Fullscreen mode (`F11`).
- **Draft Preservation:** Switching languages automatically updates Monaco's language mode and preserves user-written code per language without unexpected resets.
- **Isolated Sandbox Execution:** All untrusted code executes asynchronously via **Judge0 Community Edition** with CPU, wall-time, memory, file-size, and network restrictions.
- **Resizable Split Workspace:** Drag horizontal and vertical splitters between the code editor, custom `stdin` panel, and output terminal.
- **Complete Execution Diagnostics:** Color-coded terminal badges for `Accepted`, `Compilation Error`, `Runtime Error`, `Time Limit Exceeded`, `Processing`, and `Internal Execution Error`, plus separate Judge0 CPU time, memory usage, and engine latency metrics.

---

## Technology Stack

| Layer | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot 3.3.5, Spring Web / MVC, Spring `RestClient`, Spring Validation, Jackson JSON, Maven |
| **Frontend** | Thymeleaf, HTML5, CSS3, Bootstrap 5.3, Vanilla JavaScript, Monaco Editor (AMD), Lucide Icons |
| **Execution Engine** | Judge0 Community Edition (`v1.13.1`), Docker Compose, PostgreSQL `16.2`, Redis `7.2.4` |
| **IDE Compatibility** | IntelliJ IDEA |

---

## Folder Structure

```text
CodeX/
├── .env.example
├── .gitignore
├── README.md
├── docs/
│   ├── ARCHITECTURE.md
│   ├── API_DOCUMENTATION.md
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
        │   │   ├── config/{CompilerProperties,CorsConfig,RestClientConfig}.java
        │   │   ├── controller/{CompilerController,HealthController,HomeController,LanguageController}.java
        │   │   ├── dto/{ApiErrorResponse,CodeExecutionRequest,ExecutionResultResponse,LanguageResponse,SubmissionResponse}.java
        │   │   ├── exception/{GlobalExceptionHandler,Judge0ApiException}.java
        │   │   ├── service/{CompilerService,Judge0ClientService,LanguageService}.java
        │   │   └── util/{ExecutionStatusMapper,LanguageMapper}.java
        │   └── resources/
        │       ├── application.yml
        │       ├── static/css/style.css
        │       ├── static/images/codex-logo.svg
        │       ├── static/js/{app,compiler,editor}.js
        │       └── templates/{index.html,fragments/*.html}
        └── test/
            └── java/com/codex/compiler/
                ├── CodexIntegrationTest.java
                └── util/{ExecutionStatusMapperTest,LanguageMapperTest}.java
```

---

## Quick Start

### 1. Start Judge0 Locally (Docker)
```powershell
cd CodeX/judge0-local
Copy-Item judge0.conf.example judge0.conf
# Edit judge0.conf to set POSTGRES_PASSWORD and REDIS_PASSWORD
docker compose up -d db redis
Start-Sleep -Seconds 10
docker compose up -d
```
Verify Judge0 at `http://localhost:2358/docs`.

### 2. Run Spring Boot Backend (IntelliJ IDEA or Maven)
- Open `CodeX/codex-backend/pom.xml` in IntelliJ IDEA as a Maven project and run `CodexCompilerApplication`.
- Or via terminal:
  ```powershell
  cd CodeX/codex-backend
  mvn spring-boot:run
  ```
- Open **`http://localhost:8080`** in your browser.

---

## Environment Configuration

Key settings in `codex-backend/src/main/resources/application.yml`:

```yaml
server:
  port: ${SERVER_PORT:8080}

spring:
  application:
    name: codex-backend
  thymeleaf:
    cache: false

compiler:
  judge0:
    base-url: ${JUDGE0_BASE_URL:http://localhost:2358}
    api-key: ${JUDGE0_API_KEY:}
```

See [`.env.example`](.env.example) and [`docs/LOCAL_SETUP.md`](docs/LOCAL_SETUP.md) for all optional tuning parameters.

---

## REST API Summary

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/` | Render the Thymeleaf CodeX IDE |
| `GET` | `/api/languages` | Retrieve dynamically mapped Judge0 languages |
| `POST` | `/api/execute` | Submit code asynchronously and receive a token |
| `GET` | `/api/result/{token}` | Poll execution status, stdout, stderr, compile output, time, memory |
| `GET` | `/api/health` | Check backend and Judge0 engine connectivity |

Full request/response contracts are documented in [`docs/API_DOCUMENTATION.md`](docs/API_DOCUMENTATION.md).

---

## Testing

Run the automated unit and Spring Boot integration test suite:

```powershell
cd CodeX/codex-backend
mvn clean test
```

The automated test suite validates:
- Dynamic Judge0 language mapping & deduplication (`LanguageMapperTest`)
- Status ID classification (`ExecutionStatusMapperTest`)
- Thymeleaf UI rendering and static assets (`CodexIntegrationTest`)
- End-to-end REST + `RestClient` HTTP flows against an embedded Judge0 HTTP test double covering C/C++/Java/Python/JS Hello World, custom `stdin`, compilation error, runtime error, TLE, invalid language ID, empty source code, null bytes, Judge0 unavailable, output truncation, and concurrency caps.

For live end-to-end verification against Docker Judge0 CE containers, follow the manual test matrix in [`docs/LOCAL_SETUP.md`](docs/LOCAL_SETUP.md) once `judge0-local` is running.

---

## Additional Documentation

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — System layers, security model, and asynchronous execution lifecycle
- [`docs/API_DOCUMENTATION.md`](docs/API_DOCUMENTATION.md) — Endpoint specifications and error schemas
- [`docs/DATA_STRUCTURES_AND_ALGORITHMS.md`](docs/DATA_STRUCTURES_AND_ALGORITHMS.md) — DSA choices, complexities, and exclusions
- [`docs/LOCAL_SETUP.md`](docs/LOCAL_SETUP.md) — IntelliJ IDEA, Maven, Judge0 Docker setup, and troubleshooting
