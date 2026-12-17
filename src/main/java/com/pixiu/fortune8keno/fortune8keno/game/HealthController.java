package com.pixiu.fortune8keno.fortune8keno.game;

import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Liveness and RNG reachability, same as the Monopoly engine:
 *
 *   GET /keno-pixiugame/fortune8Keno/health      the service is up (used by the Docker HEALTHCHECK)
 *   GET /keno-pixiugame/fortune8Keno/health/rng  this host can reach the platform RNG
 *                                                (whitelisting) and it returns [0, n) as the
 *                                                engine expects; 503 otherwise
 */
@RestController
@RequestMapping("keno-pixiugame/")
public class HealthController {

    /** 32 draws with upper bound 2: a [0, n) RNG returns only 0 and 1, a [1, n] one only 1 and 2. */
    static final int PROBE_DRAWS = 32;
    static final long PROBE_BOUND = 2;

    private final RngClient rngClient;
    private final GameEngineProperties properties;

    public HealthController(RngClient rngClient, GameEngineProperties properties) {
        this.rngClient = rngClient;
        this.properties = properties;
    }

    @GetMapping("fortune8Keno/health")
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("engineVersion", GameController.ENGINE_VERSION);
        return body;
    }

    @GetMapping("fortune8Keno/health/rng")
    public ResponseEntity<Map<String, Object>> healthRng() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rngUrl", properties.getRngBaseUrl());
        long t0 = System.nanoTime();
        try {
            List<Integer> values = rngClient.random(Collections.nCopies(PROBE_DRAWS, PROBE_BOUND));
            body.put("ms", Math.round((System.nanoTime() - t0) / 1e5) / 10.0);
            String range = observedRange(values);
            body.put("observedRange", range);
            body.put("expectedRange", "zero");
            body.put("values", values);
            boolean ok = "zero".equals(range);
            body.put("status", ok ? "ok" : "error");
            if (!ok) {
                body.put("error", "RNG range does not match what the engine expects: [0, n)");
            }
            return ResponseEntity.status(ok ? 200 : 503).body(sorted(body));
        } catch (RuntimeException e) {
            body.put("ms", Math.round((System.nanoTime() - t0) / 1e5) / 10.0);
            body.put("status", "error");
            body.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            return ResponseEntity.status(503).body(sorted(body));
        }
    }

    /** "zero" for values in [0, n), "one" for [1, n], "unknown" if it can't tell, "invalid" if out of both. */
    static String observedRange(List<Integer> values) {
        boolean hasZero = false;
        boolean hasBound = false;
        for (Integer v : values) {
            if (v == null || v < 0 || v > PROBE_BOUND) {
                return "invalid";
            }
            hasZero |= v == 0;
            hasBound |= v == PROBE_BOUND;
        }
        if (hasZero && hasBound) {
            return "invalid";
        }
        return hasZero ? "zero" : hasBound ? "one" : "unknown";
    }

    /** status first, for readable output. */
    private static Map<String, Object> sorted(Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", body.get("status"));
        body.forEach(out::putIfAbsent);
        return out;
    }
}
