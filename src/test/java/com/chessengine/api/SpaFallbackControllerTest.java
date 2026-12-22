package com.chessengine.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SpaFallbackController.class)
class SpaFallbackControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void forwardsKnownSpaRoutesToIndexHtml() throws Exception {
        String[] routes = {
            "/play",
            "/review",
            "/review/abc-123",
            "/games",
            "/practice",
            "/patterns",
            "/lab",
            "/lab/search",
            "/lab/bitboards",
            "/lab/jvm",
            "/lab/strength",
            "/lab/architecture"
        };
        for (String route : routes) {
            mvc.perform(get(route))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
        }
    }

    @Test
    void doesNotInterceptMissingApiOrStaticAssets() throws Exception {
        String[] nonSpaPaths = {
            "/api/does-not-exist",
            "/api/games/not-a-valid-route/extra",
            "/assets/missing.js",
            "/engine/missing.wasm",
            "/review/file.js",
            "/unknown-page"
        };
        for (String path : nonSpaPaths) {
            mvc.perform(get(path))
                .andExpect(status().isNotFound());
        }
    }
}
