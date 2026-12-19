package com.codex.compiler.explaincode.controller;

import com.codex.compiler.explaincode.dto.ExplainCodeRequest;
import com.codex.compiler.explaincode.dto.ExplainCodeResponse;
import com.codex.compiler.explaincode.service.CodeExplanationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the isolated Explain Code feature.
 * Contains no business logic.
 */
@RestController
@RequestMapping("/api/v1/code")
public class CodeExplanationController {

    private final CodeExplanationService codeExplanationService;

    public CodeExplanationController(CodeExplanationService codeExplanationService) {
        this.codeExplanationService = codeExplanationService;
    }

    @PostMapping("/explain")
    public ResponseEntity<ExplainCodeResponse> explainCode(
            @Valid @RequestBody ExplainCodeRequest request,
            HttpServletRequest servletRequest) {
        String clientIp = extractClientIp(servletRequest);
        ExplainCodeResponse response = codeExplanationService.explainCode(request, clientIp);
        return ResponseEntity.ok(response);
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
