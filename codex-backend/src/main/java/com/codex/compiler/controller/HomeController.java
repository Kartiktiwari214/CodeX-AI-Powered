package com.codex.compiler.controller;

import com.codex.compiler.config.CompilerProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the main CodeX With kartik Thymeleaf IDE page.
 */
@Controller
public class HomeController {

    private final CompilerProperties properties;

    public HomeController(CompilerProperties properties) {
        this.properties = properties;
    }

    @GetMapping({"/", "/index"})
    public String index(Model model) {
        model.addAttribute("appName", "CodeX with kartik");
        model.addAttribute("appSubtitle", "Multi-Language Online Compiler");
        model.addAttribute("pollingIntervalMs", properties.getPolling().getIntervalMs());
        model.addAttribute("pollingMaxDurationMs", properties.getPolling().getMaxDurationMs());
        model.addAttribute("maxSourceBytes", properties.getLimits().getMaxSourceBytes());
        model.addAttribute("maxStdinBytes", properties.getLimits().getMaxStdinBytes());
        model.addAttribute("maxAiSourceBytes", properties.getAi().getMaxSourceBytes());
        return "index";
    }
}
