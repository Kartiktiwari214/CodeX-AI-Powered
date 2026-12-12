# Local Setup Guide — CodeX With kartik

This guide walks through setting up and running **CodeX With kartik** locally with **IntelliJ IDEA**, **Maven**, and **Judge0 Community Edition**.

---

## 1. Prerequisites

- **Java Development Kit (JDK) 21 or newer** (project compiles with `--release 21`; tested locally on JDK 24).
- **Apache Maven 3.9+** (or IntelliJ IDEA's bundled Maven).
- **IntelliJ IDEA** (Community or Ultimate Edition).
- **Docker & Docker Compose v2** (required to run the local Judge0 execution engine in `judge0-local/`).
  - *Windows note:* Install Docker Desktop with WSL2 enabled.
  - *Linux host note:* Judge0 CE v1.13.1 `isolate` sandboxing requires **cgroup v1** (`systemd.unified_cgroup_hierarchy=0`).

---

## 2. Step 1 — Start Local Judge0 Community Edition

1. Open a terminal in `CodeX/judge0-local/`.
2. Copy `judge0.conf.example` to `judge0.conf`:
   - PowerShell:
     ```powershell
     Copy-Item judge0.conf.example judge0.conf
     ```
   - Bash:
     ```bash
     cp judge0.conf.example judge0.conf
     ```
3. Edit `judge0.conf` and replace `POSTGRES_PASSWORD` and `REDIS_PASSWORD` with strong random passwords.
4. Start PostgreSQL and Redis first:
   ```powershell
   docker compose up -d db redis
   Start-Sleep -Seconds 10
   ```
5. Start the Judge0 server and worker containers:
   ```powershell
   docker compose up -d
   Start-Sleep -Seconds 5
   ```
6. Verify Judge0 is running:
   - Swagger Docs: `http://localhost:2358/docs`
   - Languages API: `http://localhost:2358/languages/`

To stop Judge0 later:
```powershell
cd judge0-local
docker compose down
```

---

## 3. Step 2 — Configure Environment Variables

Copy `.env.example` at the repository root to `.env` if needed, or configure environment variables directly in IntelliJ IDEA:

| Variable | Default | Description |
| --- | --- | --- |
| `SERVER_PORT` | `8080` | Port for the Spring Boot server |
| `JUDGE0_BASE_URL` | `http://localhost:2358` | Primary Judge0 URL (local Docker default) |
| `JUDGE0_FALLBACK_URL` | `https://ce.judge0.com` | Optional fallback Judge0 CE URL when local Docker is offline |
| `JUDGE0_FALLBACK_ENABLED` | `true` | Set `false` to disable automatic fallback and require primary only |
| `JUDGE0_API_KEY` | *(empty)* | Optional API auth token if `AUTHN_TOKEN` is set in `judge0.conf` |
| `JUDGE0_API_KEY_HEADER` | `X-Auth-Token` | Header name used for `JUDGE0_API_KEY` |
| `JUDGE0_RAPIDAPI_HOST` | *(empty)* | Optional host header if pointing at RapidAPI Judge0 |
| `CODEX_CORS_ALLOWED_ORIGINS` | `http://localhost:8080,http://127.0.0.1:8080` | Allowed CORS origins |

---

## 4. Step 3 — Open and Run in IntelliJ IDEA

1. Open IntelliJ IDEA and select **File -> Open...**
2. Choose `CodeX/codex-backend/pom.xml` and click **Open as Project**.
3. Wait for Maven dependencies to index.
4. Confirm Project SDK is **Java 21** (or JDK 24 targeting language level 21) in **File -> Project Structure -> Project**.
5. Open `src/main/java/com/codex/compiler/CodexCompilerApplication.java`.
6. Click the green **Run** icon next to `main(...)`.
   - *(Optional)* Edit Run Configuration -> **Environment variables** to set `JUDGE0_BASE_URL=http://localhost:2358` (and `JUDGE0_API_KEY` if enabled).
7. Open your browser at:
   **`http://localhost:8080`**

---

## 5. Step 4 — Running via Command Line (Maven)

From `CodeX/codex-backend/`:

```powershell
# Run tests
mvn test

# Build executable JAR
mvn clean package

# Run Spring Boot app
mvn spring-boot:run
```

---

## 6. Troubleshooting

- **`Judge0 Execution Engine Unavailable` banner in UI:**
  - Verify `docker compose ps` in `judge0-local/` shows `server`, `worker`, `db`, and `redis` running.
  - Check `http://localhost:2358/languages/` in your browser.
  - Click **Retry Connection** or the engine status pill in the CodeX navbar once Judge0 is up.
- **Jobs stay stuck in `In Queue` / `Processing`:**
  - Ensure `judge0-local` `worker` container is running (`docker compose logs worker`).
  - On Linux hosts using cgroup v2, verify `systemd.unified_cgroup_hierarchy=0` is configured for `isolate`.
- **Monaco Editor fails to load:**
  - Monaco is loaded from `cdn.jsdelivr.net`; ensure internet access in the browser. If blocked, CodeX automatically switches to its built-in fallback code textarea so editing and running still work.
