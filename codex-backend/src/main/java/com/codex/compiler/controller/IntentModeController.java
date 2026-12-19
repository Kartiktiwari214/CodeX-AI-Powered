package com.codex.compiler.controller;

import com.codex.compiler.dto.IntentModeRequest;
import com.codex.compiler.dto.IntentModeResponse;
import com.codex.compiler.service.IntentModeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes AI-powered Intent Mode code analysis and optimization endpoint.
 */
@RestController
@RequestMapping("/api/ai")
public class IntentModeController {

    private final IntentModeService intentModeService;

    public IntentModeController(IntentModeService intentModeService) {
        this.intentModeService = intentModeService;
    }

    @PostMapping("/intent-optimize")
    public ResponseEntity<IntentModeResponse> optimizeCode(
            @Valid @RequestBody IntentModeRequest request,
            HttpServletRequest servletRequest) {
        String clientKey = extractClientKey(servletRequest);
        IntentModeResponse response = intentModeService.optimize(request, clientKey);
        return ResponseEntity.ok(response);
    }

    private String extractClientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
