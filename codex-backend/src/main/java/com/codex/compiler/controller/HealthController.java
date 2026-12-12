package com.codex.compiler.controller;

import com.codex.compiler.service.CompilerService;
import com.codex.compiler.service.Judge0ClientService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Exposes backend and Judge0 engine availability status.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    public record HealthStatusResponse(
            String status,
            String backend,
            String judge0,
            String engineMode,
            long judge0ResponseTimeMs,
            String judge0Detail,
            int activeSubmissions,
            Instant timestamp
    ) {
    }

    private final Judge0ClientService judge0ClientService;
    private final CompilerService compilerService;

    public HealthController(
            Judge0ClientService judge0ClientService,
            CompilerService compilerService) {
        this.judge0ClientService = judge0ClientService;
        this.compilerService = compilerService;
    }

    @GetMapping
    public ResponseEntity<HealthStatusResponse> health() {
        Judge0ClientService.Judge0HealthStatus judge0Status = judge0ClientService.checkHealth();
        String overall = judge0Status.up() ? "UP" : "DEGRADED";
        String judge0State = judge0Status.up() ? "UP" : "DOWN";

        HealthStatusResponse response = new HealthStatusResponse(
                overall,
                "UP",
                judge0State,
                judge0Status.engineMode(),
                judge0Status.responseTimeMs(),
                judge0Status.message(),
                compilerService.getActiveSubmissionCount(),
                Instant.now()
        );
        return ResponseEntity.ok(response);
    }
}
