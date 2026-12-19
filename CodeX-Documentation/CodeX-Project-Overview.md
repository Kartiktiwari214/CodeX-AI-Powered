# CodeX – Project Overview

## 1. Executive Summary
**CodeX with kartik** is an online multi-language code compiler and AI-powered code optimizer. Built with **Java 21** and **Spring Boot 3.3.5**, it combines a modern **Monaco Editor** workspace with **Judge0 CE** sandboxed execution and **Google Gemini AI Intent Mode**.

---

## 2. Implemented Features Checklist
- **Online Code Editor**: Monaco Editor (`0.52.2`) with syntax highlighting, cursor position tracking, Find & Replace (`Ctrl+F` / `Ctrl+H`), Fullscreen (`F11`), font size stepper (`A-` / `A+`), and automatic `<textarea>` fallback.
- **20 Programming Languages**: C, C++, Java, Python, JavaScript, C#, PHP, Go, Ruby, TypeScript, Rust, Kotlin, Swift, Bash, SQL, Dart, Scala, R, Perl, and Lua, plus `Ctrl+K` quick language palette.
- **Custom STDIN & Output Terminal**: Dedicated `stdin` panel with byte counter, sample input button, `stdout`, `stderr`, `compile_output`, CPU time, memory, and roundtrip ping metrics.
- **Editor Controls**: Reset to starter template (with confirmation), Clear Output, Copy Code, Copy Output, Stop polling, and Dark/Light UI themes.
- **AI Intent Mode**: One-click optimization for **Java, C, C++, and Python** with:
  - Big-O Time & Auxiliary Space Complexity comparison cards
  - LCS Line Diff Viewer (Side-by-Side, Unified, Original, Optimized) highlighting Added, Removed, and Modified lines
  - Optimization details & trade-offs
  - Explicit Apply confirmation with single-step `Ctrl+Z` undo

---

## 3. Running CodeX Locally (Windows)
1. Set your Gemini API key:
   ```powershell
   setx GEMINI_API_KEY "YOUR_GEMINI_API_KEY"
   ```
2. Start the Spring Boot backend:
   ```powershell
   cd D:\AntiGravity\CodeX\codex-backend
   java --enable-native-access=ALL-UNNAMED -jar target\codex-backend-1.0.0.jar --server.port=8080
   ```
3. Open `http://localhost:8080` in your browser.
   *(If local Docker Judge0 at `http://localhost:2358` is not running, CodeX automatically falls back to `https://ce.judge0.com`.)*
