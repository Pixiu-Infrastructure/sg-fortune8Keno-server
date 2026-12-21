package com.pixiu.fortune8keno.fortune8keno.play.spin;

import com.pixiu.fortune8keno.fortune8keno.config.GameConfiguration;
import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigCommon;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigImp_92;
import com.pixiu.fortune8keno.fortune8keno.dto.play.Context;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequestCommandData;
import com.pixiu.fortune8keno.fortune8keno.play.PlayRequestParameters;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import com.pixiu.fortune8keno.fortune8keno.results.StateResult;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SpinGameRiggingTest {

    private static final Set<Integer> TEN = new LinkedHashSet<>(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
    private static final GameConfiguration CONFIG = new GameConfiguration(new GameMathConfigCommon(), new GameMathConfigImp_92());

    private static GameEngineProperties props(boolean built, boolean allowRigging) {
        GameEngineProperties p = new GameEngineProperties();
        p.overrideRiggingBuilt(built);
        p.setAllowRigging(allowRigging);
        return p;
    }

    /** The platform RNG must not be called for rigged rounds. */
    private static SpinGame game(GameEngineProperties p) {
        RngClient rng = new RngClient(null, p) {
            @Override
            public List<Integer> drawUnique(int poolSize, int count) {
                throw new AssertionError("RNG must not be called for a rigged round");
            }
        };
        return new SpinGame(rng, p);
    }

    private static SpinResult start(SpinGame game, Set<Integer> picks, String stake, Object rigging) {
        PlayRequestCommandData command = new PlayRequestCommandData();
        command.setAction("start");
        command.setSelectedNumbers(picks);
        PlayRequestParameters params = PlayRequestParameters.builder()
                .gameConfiguration(CONFIG)
                .stake(new BigDecimal(stake))
                .selectedNumbers(picks)
                .action("start")
                .command(command)
                .state(new StateResult())
                .rigging(rigging)
                .build();
        return game.play(CONFIG, false, params);
    }

    private static SpinResult dev(Set<Integer> picks, String stake, Object rigging) {
        return start(game(props(true, true)), picks, stake, rigging);
    }

    private static boolean lastBallHit(SpinResult r) {
        List<Integer> drawn = r.getResult().getDrawnNumbers();
        return r.getResult().getSelectedNumbers().contains(drawn.get(drawn.size() - 1));
    }

    private static void assertValidDraw(SpinResult r) {
        List<Integer> drawn = r.getResult().getDrawnNumbers();
        assertEquals(20, drawn.size());
        assertEquals(20, new HashSet<>(drawn).size());
        assertTrue(drawn.stream().allMatch(n -> n >= 1 && n <= 80));
        assertEquals(drawn.get(19), r.getResult().getLastNumber());
    }

    @Test
    void productionBuildNeverRigs_andRefusesToStartWithAllowRigging() {
        GameEngineProperties production = props(false, true);
        SpinResult r = start(game(production), TEN, "1", "fortune8_ball");
        assertEquals("RIGGING_DISABLED", r.getError().getCode());
        assertThrows(IllegalStateException.class, production::afterPropertiesSet);
    }

    @Test
    void riggingIsOffUnlessAllowRigging() {
        GameEngineProperties p = props(true, false);
        SpinResult r = start(game(p), TEN, "1", "fortune8_ball");
        assertEquals("RIGGING_DISABLED", r.getError().getCode());
        assertDoesNotThrow(p::afterPropertiesSet);
    }

    @Test
    void noWin() {
        SpinResult r = dev(TEN, "1", "no_win");
        assertNull(r.getError());
        assertValidDraw(r);
        assertEquals(0, r.getResult().getHits());
        assertFalse(lastBallHit(r));
        assertEquals(0, r.getResult().getPendingCashWin().signum());
        assertTrue(r.getResult().getForced());
        assertEquals("no_win", r.getResult().getRigging());
        assertEquals("no_win", r.getState().getRigging());
    }

    @Test
    void collectOfRiggedRoundKeepsForcedAndTheDraw() {
        GameEngineProperties p = props(true, true);
        SpinGame game = game(p);
        SpinResult start = start(game, TEN, "1", "max_win");

        PlayRequestCommandData command = new PlayRequestCommandData();
        command.setAction("collect");
        PlayRequestParameters params = PlayRequestParameters.builder()
                .gameConfiguration(CONFIG)
                .stake(BigDecimal.ZERO)
                .action("collect")
                .command(command)
                .state(start.getState())
                .build();
        SpinResult collect = game.play(CONFIG, false, params);

        assertNull(collect.getError());
        assertTrue(collect.getResult().getForced());
        assertEquals("max_win", collect.getResult().getRigging());
        assertEquals(start.getResult().getDrawnNumbers(), collect.getResult().getDrawnNumbers());
        assertEquals(10, collect.getResult().getHits());
        assertEquals(start.getResult().getPendingCashWin(), collect.getResult().getTotalCashWin());
    }

    @Test
    void minWin() {
        SpinResult r = dev(TEN, "1", "min_win");
        assertEquals(4, r.getResult().getHits()); // 10 picks: 4 hits = x1
        assertFalse(lastBallHit(r));
        assertEquals(1, r.getResult().getMultiplier());
        assertEquals(new BigDecimal("1.00"), r.getResult().getPendingCashWin());
    }

    @Test
    void fortune8Ball() {
        for (int i = 0; i < 50; i++) { // the hit chosen as the 8 Ball is random
            SpinResult r = dev(TEN, "0.10", "fortune8_ball");
            assertValidDraw(r);
            assertEquals(4, r.getResult().getHits());
            assertTrue(lastBallHit(r));
            assertEquals(8, r.getResult().getMultiplier());
            assertEquals(new BigDecimal("0.80"), r.getResult().getPendingCashWin());
        }
    }

    @Test
    void fortune8BallWithoutWin() {
        SpinResult r = dev(new LinkedHashSet<>(List.of(1, 2, 3, 4, 5)), "1", "fortune8_ball_no_win");
        assertEquals(1, r.getResult().getHits());
        assertTrue(lastBallHit(r));
        assertEquals(8, r.getResult().getMultiplier());
        assertEquals(0, r.getResult().getPendingCashWin().signum());
    }

    @Test
    void maxHitsAndMaxWin() {
        Set<Integer> two = new LinkedHashSet<>(List.of(40, 41));

        SpinResult maxHits = dev(two, "1", "max_hits");
        assertEquals(2, maxHits.getResult().getHits());
        assertFalse(lastBallHit(maxHits));
        assertEquals(new BigDecimal("9.00"), maxHits.getResult().getPendingCashWin());

        SpinResult maxWin = dev(two, "1", "max_win");
        assertTrue(lastBallHit(maxWin));
        assertEquals(new BigDecimal("72.00"), maxWin.getResult().getPendingCashWin());
    }

    @Test
    void winCap() {
        SpinResult r = dev(TEN, "200", "win_cap");
        assertNull(r.getError());
        assertTrue(r.getResult().getWinningsCapApplied());
        assertEquals(new BigDecimal("250000.00"), r.getResult().getPendingCashWin());
    }

    @Test
    void winCapWithTooSmallStakeExplainsTheMinimum() {
        SpinResult r = dev(TEN, "1", "win_cap");
        assertEquals("BAD_RIGGING", r.getError().getCode());
        assertTrue(r.getError().getMessage().contains("20.84"), r.getError().getMessage());
    }

    @Test
    void jsonHitsAndBall() {
        SpinResult r = dev(TEN, "1", "{\"hits\": 6, \"fortune8Ball\": true}");
        assertEquals(6, r.getResult().getHits());
        assertTrue(lastBallHit(r));
        assertEquals(new BigDecimal("36.00"), r.getResult().getPendingCashWin()); // x4.5 x8
    }

    @Test
    void jsonObjectFromRequest() {
        Map<String, Object> rigging = new LinkedHashMap<>();
        rigging.put("hits", 5);
        rigging.put("lastBallHit", false);
        SpinResult r = dev(TEN, "1", rigging);
        assertEquals(5, r.getResult().getHits());
        assertFalse(lastBallHit(r));
    }

    @Test
    void exactDraw() {
        List<Integer> drawn = new ArrayList<>();
        for (int n = 61; n <= 79; n++) {
            drawn.add(n);
        }
        drawn.add(3); // 20th ball = Fortune 8 Ball, a hit
        SpinResult r = dev(TEN, "1", Map.of("drawn", drawn));
        assertEquals(drawn, r.getResult().getDrawnNumbers());
        assertEquals(1, r.getResult().getHits());
        assertEquals(8, r.getResult().getMultiplier());
    }

    @Test
    void scenarioInJsonObject() {
        SpinResult r = dev(TEN, "1", "{\"scenario\": \"max_hits\"}");
        assertEquals(10, r.getResult().getHits());
    }

    @Test
    void badRiggingIsRejected() {
        assertEquals("BAD_RIGGING", dev(TEN, "1", "big_jackpot").getError().getCode());
        assertEquals("BAD_RIGGING", dev(TEN, "1", "{\"hits\": 11}").getError().getCode());
        assertEquals("BAD_RIGGING", dev(TEN, "1", "{\"hits\": 0, \"fortune8Ball\": true}").getError().getCode());
        assertEquals("BAD_RIGGING", dev(TEN, "1", "{\"foo\": 1}").getError().getCode());
        assertEquals("BAD_RIGGING", dev(TEN, "1", "{not json").getError().getCode());
        assertEquals("BAD_RIGGING", dev(TEN, "1", Map.of("drawn", List.of(1, 2, 3))).getError().getCode());
    }

    @Test
    void everyScenarioWorksForEveryPickCount() {
        for (int picks = 2; picks <= 10; picks++) {
            Set<Integer> chosen = new LinkedHashSet<>();
            for (int n = 1; n <= picks; n++) {
                chosen.add(n * 7);
            }
            for (String name : Rigging.SCENARIOS.keySet()) {
                SpinResult r = dev(chosen, "200", name);
                if (name.equals("win_cap") && picks < 7) {
                    // top prize x8 at the 200 max stake stays under 250,000 below 7 picks
                    assertEquals("BAD_RIGGING", r.getError().getCode(), "win_cap with " + picks + " picks");
                    continue;
                }
                assertNull(r.getError(), name + " with " + picks + " picks: "
                        + (r.getError() == null ? "" : r.getError().getMessage()));
                assertValidDraw(r);
            }
        }
    }

    @Test
    void extractPrefersContextThenExtraParameters() {
        Context ctx = new Context();
        ctx.setRigging("no_win");
        assertEquals("no_win", Rigging.extract(ctx, Map.of("rigging", "max_win")));

        assertEquals("max_win", Rigging.extract(new Context(), Map.of("rigging", "max_win")));
        assertEquals("max_win", Rigging.extract(null, "{\"rigging\": \"max_win\"}"));
        assertNull(Rigging.extract(null, null));
        assertNull(Rigging.extract(null, "free text"));
        assertNull(Rigging.extract(new Context(), Map.of("other", 1)));
    }
}
