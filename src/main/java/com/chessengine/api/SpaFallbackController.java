package com.chessengine.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Narrowly scoped SPA deep-link forwarding for the Vue 3 + Frappe UI frontend.
 * Only known client-side routes are forwarded to {@code /index.html}; API
 * endpoints, health/readiness/metrics probes, static assets, worker scripts,
 * WASM binaries, and unknown paths continue to return their real responses.
 */
@Controller
public class SpaFallbackController {

    @GetMapping({
        "/play",
        "/review",
        "/review/{id:[^.]+}",
        "/games",
        "/practice",
        "/patterns",
        "/lab",
        "/lab/search",
        "/lab/bitboards",
        "/lab/jvm",
        "/lab/strength",
        "/lab/architecture"
    })
    public String forwardSpaRoute() {
        return "forward:/index.html";
    }
}
