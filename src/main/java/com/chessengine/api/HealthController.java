package com.chessengine.api;

import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Uptime, readiness, and bounded-search observability endpoints. */
@RestController
public class HealthController {
    private final ChessGameService gameService;

    public HealthController() {
        this.gameService = null;
    }

    @Autowired
    public HealthController(ChessGameService gameService) {
        this.gameService = gameService;
    }

    /** Lightweight uptime probe, independent of game sessions and AI search. */
    @GetMapping(value = "/healthz", produces = MediaType.TEXT_PLAIN_VALUE)
    public String health() { return "ok"; }

    @GetMapping(value = "/readyz", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> ready() {
        if (gameService == null) {
            return ResponseEntity.ok(Map.of("ready", true));
        }
        Map<String, Object> snapshot = gameService.metrics();
        boolean ok = Boolean.TRUE.equals(snapshot.get("ready"));
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(snapshot);
    }

    @GetMapping(value = "/api/metrics", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> metrics() {
        return gameService == null ? Map.of("ready", true) : gameService.metrics();
    }
}
