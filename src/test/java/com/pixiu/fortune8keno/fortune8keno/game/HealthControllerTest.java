package com.pixiu.fortune8keno.fortune8keno.game;

import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class HealthControllerTest {

    private static final GameEngineProperties PROPERTIES = new GameEngineProperties();

    private static HealthController withRng(Function<List<Long>, List<Integer>> rng) {
        RngClient client = new RngClient(null, PROPERTIES) {
            @Override
            public List<Integer> random(List<Long> upperBounds) {
                return rng.apply(upperBounds);
            }
        };
        return new HealthController(client, PROPERTIES);
    }

    private static List<Integer> alternating(int a, int b) {
        Integer[] v = new Integer[HealthController.PROBE_DRAWS];
        for (int i = 0; i < v.length; i++) {
            v[i] = i % 2 == 0 ? a : b;
        }
        return List.of(v);
    }

    @Test
    void health_isUpWithEngineVersion() {
        Map<String, Object> body = withRng(b -> List.of()).health();
        assertEquals("UP", body.get("status"));
        assertEquals(GameController.ENGINE_VERSION, body.get("engineVersion"));
    }

    @Test
    void healthRng_zeroBasedRng_ok() {
        ResponseEntity<Map<String, Object>> r = withRng(b -> {
            assertEquals(HealthController.PROBE_DRAWS, b.size());
            assertTrue(b.stream().allMatch(x -> x == HealthController.PROBE_BOUND));
            return alternating(0, 1);
        }).healthRng();
        assertEquals(200, r.getStatusCode().value());
        assertEquals("ok", r.getBody().get("status"));
        assertEquals("zero", r.getBody().get("observedRange"));
    }

    @Test
    void healthRng_oneBasedRng_503() {
        ResponseEntity<Map<String, Object>> r = withRng(b -> alternating(1, 2)).healthRng();
        assertEquals(503, r.getStatusCode().value());
        assertEquals("one", r.getBody().get("observedRange"));
    }

    @Test
    void healthRng_unreachable_503() {
        ResponseEntity<Map<String, Object>> r = withRng(b -> {
            throw new IllegalStateException("connection refused");
        }).healthRng();
        assertEquals(503, r.getStatusCode().value());
        assertEquals("error", r.getBody().get("status"));
        assertTrue(r.getBody().get("error").toString().contains("connection refused"));
    }

    @Test
    void observedRange_cases() {
        assertEquals("zero", HealthController.observedRange(alternating(0, 1)));
        assertEquals("one", HealthController.observedRange(alternating(1, 2)));
        assertEquals("unknown", HealthController.observedRange(Collections.nCopies(HealthController.PROBE_DRAWS, 1)));
        assertEquals("invalid", HealthController.observedRange(alternating(0, 2)));
        assertEquals("invalid", HealthController.observedRange(alternating(0, 3)));
    }
}
