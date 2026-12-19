# CodeX – API Documentation

**Base URL**: `http://localhost:8080`  
**Content-Type**: `application/json` (for all `/api/**` endpoints)

---

## 1. Web UI Endpoint
### `GET /` and `GET /index`
- **Controller**: `HomeController.index(Model)`
- **Response**: `200 OK` (`text/html`) — Renders `index.html` with `pollingIntervalMs`, `pollingMaxDurationMs`, `maxSourceBytes`, `maxStdinBytes`, and `maxAiSourceBytes`.

---

## 2. Health Check
### `GET /api/health`
- **Controller**: `HealthController.health()`
- **Response (`200 OK`)**:
```json
{
  "status": "UP",
  "backend": "UP",
  "judge0": "UP",
  "engineMode": "FALLBACK",
  "judge0ResponseTimeMs": 594,
  "judge0Detail": "Local Judge0 unavailable; connected via Judge0 CE fallback (https://ce.judge0.com, 71 runtimes)",
  "activeSubmissions": 0,
  "timestamp": "2026-12-18T08:28:51.516981900Z"
}
```

---

## 3. Supported Languages
### `GET /api/languages?refresh=false`
- **Controller**: `LanguageController.getLanguages(boolean refresh)`
- **Response (`200 OK`)**: JSON array of `LanguageResponse` objects (20 languages: `c`, `cpp`, `java`, `python`, `javascript`, `csharp`, `php`, `go`, `ruby`, `typescript`, `rust`, `kotlin`, `swift`, `bash`, `sql`, `dart`, `scala`, `r`, `perl`, `lua`).
```json
[
  {
    "id": 113,
    "name": "Python (3.14.0)",
    "key": "python",
    "displayName": "Python",
    "monacoLanguage": "python",
    "fileExtension": "py",
    "starterCode": "print(\"Hello from CodeX with kartik (Python)!\")\n"
  }
]
```

---

## 4. Code Execution (Submit & Poll)
### `POST /api/execute`
- **Controller**: `CompilerController.executeCode(@Valid @RequestBody CodeExecutionRequest)`
- **Request**:
```json
{
  "languageId": 113,
  "sourceCode": "a = int(input())\nb = int(input())\nprint(a + b)",
  "stdin": "10\n20"
}
```
- **Response (`202 Accepted`)**:
```json
{
  "token": "d9f1a2b3-...",
  "statusId": 1,
  "status": "Processing",
  "statusDescription": "In Queue",
  "languageId": 113,
  "languageName": "Python (3.14.0)",
  "submittedAt": "2026-12-18T08:28:52Z"
}
```

### `GET /api/result/{token}`
- **Controller**: `CompilerController.getExecutionResult(@PathVariable String token)`
- **Response (`200 OK`)**:
```json
{
  "token": "d9f1a2b3-...",
  "stdout": "30\n",
  "stderr": null,
  "compile_output": null,
  "status": "Accepted",
  "statusId": 3,
  "statusDescription": "Accepted",
  "time": "0.02",
  "memory": 9400,
  "judge0ResponseTimeMs": 145,
  "terminal": true,
  "truncated": false
}
```

---

## 5. AI Intent Mode Optimization
### `POST /api/ai/intent-optimize`
- **Controller**: `IntentModeController.optimizeCode(@Valid @RequestBody IntentModeRequest, HttpServletRequest)`
- **Supported Languages**: `java`, `c`, `cpp` (or `c++`), `python` (or `py`).
- **Request**:
```json
{
  "language": "python",
  "code": "n = int(input())\narr = list(map(int, input().split()))\n..."
}
```
- **Response (`200 OK`)**:
```json
{
  "status": "success",
  "language": "python",
  "isAlreadyOptimal": false,
  "optimizedCode": "n = int(input())\n...",
  "originalComplexity": { "time": "O(n^2)", "space": "O(1)" },
  "optimizedComplexity": { "time": "O(n)", "space": "O(n)" },
  "optimizationDetails": [
    "Replaced the nested O(n^2) loop with a single pass using a hash set for O(1) average-time lookups."
  ],
  "tradeOffsAndLimitations": [
    "Improved time complexity from quadratic to linear, at the expense of O(n) auxiliary space."
  ]
}
```

---

## 6. Standard Error Format (`ApiErrorResponse`)
All errors return structured JSON from `GlobalExceptionHandler`:
```json
{
  "timestamp": "2026-12-18T08:28:33.195684Z",
  "status": 422,
  "error": "SYNTAX_ERROR",
  "message": "Syntax / compilation errors detected in your code...",
  "path": "/api/ai/intent-optimize"
}
```
| HTTP Status | Error Codes |
|---|---|
| `400` | `Validation Failed`, `INVALID_LANGUAGE_ID`, `EMPTY_CODE`, `UNSUPPORTED_LANGUAGE`, `INVALID_SOURCE_CODE`, `INVALID_SUBMISSION_TOKEN` |
| `413` | `CODE_TOO_LARGE` |
| `422` | `SYNTAX_ERROR` |
| `429` | `TOO_MANY_CONCURRENT_SUBMISSIONS`, `AI_RATE_LIMITED` |
| `502` | `AI_INVALID_RESPONSE`, `AI_AUTH_ERROR`, `AI_MODEL_NOT_FOUND`, `AI_PROVIDER_ERROR` |
| `503` | `JUDGE0_UNAVAILABLE`, `AI_NOT_CONFIGURED`, `AI_UNREACHABLE` |
| `504` | `JUDGE0_TIMEOUT`, `AI_TIMEOUT` |
