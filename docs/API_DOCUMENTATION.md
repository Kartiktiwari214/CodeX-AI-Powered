# CodeX With kartik — REST API Documentation

Base URL (local default): `http://localhost:8080`

---

## 1. Web UI Entry Point

### `GET /` (or `GET /index`)
Serves the Thymeleaf-rendered **CodeX with kartik** IDE page (`text/html`).

---

## 2. Get Supported Languages

### `GET /api/languages`
Returns supported programming languages mapped dynamically from the configured Judge0 instance (`GET /languages/`). Results are cached in memory for `compiler.judge0.language-cache-ttl-seconds` (default `300s`).

- **Query Parameters**
  - `refresh` (`boolean`, optional, default `false`): Force cache refresh from Judge0.

- **Success Response (`200 OK`)**
```json
[
  {
    "id": 50,
    "name": "C (GCC 9.2.0)",
    "key": "c",
    "displayName": "C",
    "monacoLanguage": "c",
    "fileExtension": "c",
    "starterCode": "#include <stdio.h>\n..."
  },
  {
    "id": 71,
    "name": "Python (3.8.1)",
    "key": "python",
    "displayName": "Python",
    "monacoLanguage": "python",
    "fileExtension": "py",
    "starterCode": "print(\"Hello from CodeX with kartik (Python)!\")\n"
  }
]
```

- **Error Responses**
  - `503 Service Unavailable`: Judge0 engine is unreachable.
  - `502 Bad Gateway`: Judge0 returned an unexpected response or empty language list.

---

## 3. Execute Code (Asynchronous Submission)

### `POST /api/execute`
Validates the request, verifies the Judge0 language ID, enforces size and concurrency limits, submits code to Judge0 (`wait=false`), and returns a submission token immediately.

- **Request Body (`application/json`)**
```json
{
  "languageId": 71,
  "sourceCode": "a = int(input())\nb = int(input())\nprint(a + b)",
  "stdin": "10\n20"
}
```
  - `languageId` (`integer`, required, positive): Must match a supported language ID returned by `/api/languages`.
  - `sourceCode` (`string`, required, non-blank): UTF-8 size <= `65536` bytes (configurable).
  - `stdin` (`string`, optional): UTF-8 size <= `16384` bytes (configurable).

- **Success Response (`202 Accepted`)**
```json
{
  "token": "3c380234-fc94-4347-87a3-76f5b3a37549",
  "statusId": 1,
  "status": "Processing",
  "statusDescription": "In Queue",
  "languageId": 71,
  "languageName": "Python (3.8.1)",
  "submittedAt": "2026-12-08T13:00:00.123Z"
}
```

- **Error Responses**
  - `400 Bad Request`: Empty `sourceCode`, unsupported `languageId`, malformed JSON, null bytes, or size limit exceeded.
  - `429 Too Many Requests`: Active concurrent submission cap reached (`max-concurrent-submissions`).
  - `503 Service Unavailable`: Judge0 is unreachable.
  - `504 Gateway Timeout`: Judge0 did not respond within configured read timeout.

---

## 4. Get Execution Result (Polling Endpoint)

### `GET /api/result/{token}`
Retrieves execution status and output streams for a submission token from Judge0.

- **Path Parameter**
  - `token` (`string`): Submission token matching `^[A-Za-z0-9_-]{8,128}$`.

- **Success Response (`200 OK`)**
```json
{
  "token": "3c380234-fc94-4347-87a3-76f5b3a37549",
  "stdout": "30\n",
  "stderr": null,
  "compile_output": null,
  "status": "Accepted",
  "statusId": 3,
  "statusDescription": "Accepted",
  "time": "0.021",
  "memory": 9412,
  "judge0ResponseTimeMs": 14,
  "terminal": true,
  "truncated": false
}
```

- **Supported Normalized `status` Values**
  - `Processing` (Judge0 status IDs `1`, `2`; `terminal: false`)
  - `Accepted` (ID `3`; `terminal: true`)
  - `Time Limit Exceeded` (ID `5`; `terminal: true`)
  - `Compilation Error` (ID `6`; `terminal: true`)
  - `Runtime Error` (IDs `7`–`12`; `terminal: true`)
  - `Internal Execution Error` (IDs `13`, `14`, or unknown; `terminal: true`)

- **Error Responses**
  - `400 Bad Request`: Invalid token format.
  - `404 Not Found`: Token unknown or expired on Judge0.
  - `503 Service Unavailable`: Judge0 unreachable.

---

## 5. Backend & Engine Health Check

### `GET /api/health`
Reports availability of the Spring Boot backend and live reachability of the configured Judge0 instance.

- **Success Response (`200 OK`)**
```json
{
  "status": "UP",
  "backend": "UP",
  "judge0": "UP",
  "engineMode": "LOCAL",
  "judge0ResponseTimeMs": 11,
  "judge0Detail": "Connected to Judge0 at http://localhost:2358 (45 runtimes advertised)",
  "activeSubmissions": 0,
  "timestamp": "2026-12-08T13:01:00.000Z"
}
```
When local Judge0 is unavailable and fallback is enabled, `engineMode` reports `"FALLBACK"`. When all configured Judge0 endpoints are unreachable, `status` reports `"DEGRADED"`, `judge0` reports `"DOWN"`, and `engineMode` reports `"OFFLINE"` so callers can surface clear engine status without HTTP 500 crashes.

---

## 6. Standard Error Schema (`ApiErrorResponse`)

```json
{
  "timestamp": "2026-12-08T13:02:00.000Z",
  "status": 400,
  "error": "Validation Failed",
  "message": "Request validation failed. Check validationErrors for details.",
  "path": "/api/execute",
  "validationErrors": {
    "sourceCode": "sourceCode must not be empty"
  }
}
```
