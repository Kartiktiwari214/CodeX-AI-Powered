package com.codex.compiler.controller;

import com.codex.compiler.dto.CodeExecutionRequest;
import com.codex.compiler.dto.ExecutionResultResponse;
import com.codex.compiler.dto.SubmissionResponse;
import com.codex.compiler.service.CompilerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Handles code execution submission and asynchronous polling endpoints.
 */
@RestController
@RequestMapping("/api")
public class CompilerController {

    private final CompilerService compilerService;

    public CompilerController(CompilerService compilerService) {
        this.compilerService = compilerService;
    }

    @PostMapping("/execute")
    public ResponseEntity<SubmissionResponse> executeCode(
            @Valid @RequestBody CodeExecutionRequest request) {
        SubmissionResponse response = compilerService.submitExecution(request);
        return ResponseEntity.accepted().body(response);
    }

    @GetMapping("/result/{token}")
    public ResponseEntity<ExecutionResultResponse> getExecutionResult(
            @PathVariable("token") String token) {
        ExecutionResultResponse result = compilerService.getExecutionResult(token);
        return ResponseEntity.ok(result);
    }
}
