package com.pixiu.fortune8keno.fortune8keno.play.spin;

import com.pixiu.fortune8keno.fortune8keno.config.GameConfiguration;
import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigCommon;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigImp_86;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigImp_92;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigSeparate;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameState;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameStateDTO;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequestCommandData;
import com.pixiu.fortune8keno.fortune8keno.play.PlayRequestParameters;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import com.pixiu.fortune8keno.fortune8keno.results.StateResult;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SpinGameTest {

    private static final GameEngineProperties PROPERTIES = new GameEngineProperties();

    /** RNG stub returning a fixed draw (in draw order). */
    private static SpinGame gameDrawing(List<Integer> drawn) {
        RngClient rng = new RngClient(null, PROPERTIES) {
            @Override
            public List<Integer> drawUnique(int poolSize, int count) {
                return drawn;
            }
        };
        return new SpinGame(rng, PROPERTIES);
    }

    /** 20 unique balls: the given ones first, filled with numbers not picked, and {@code last} as the 20th. */
    private static List<Integer> draw(Set<Integer> picked, List<Integer> hitsBeforeLast, int last) {
        List<Integer> drawn = new ArrayList<>(hitsBeforeLast);
        for (int n = 1; drawn.size() < 19; n++) {
            if (!picked.contains(n) && !drawn.contains(n) && n != last) {
                drawn.add(n);
            }
        }
        drawn.add(last);
        return drawn;
    }

    private static GameConfiguration config(GameMathConfigSeparate math) {
        return new GameConfiguration(new GameMathConfigCommon(), math);
    }

    private static PlayRequestParameters start(GameConfiguration config, String stake, Set<Integer> picks) {
        PlayRequestCommandData command = new PlayRequestCommandData();
        command.setAction("start");
        command.setSelectedNumbers(picks);
        return PlayRequestParameters.builder()
                .gameConfiguration(config)
                .stake(new BigDecimal(stake))
                .selectedNumbers(picks)
                .action("start")
                .command(command)
                .state(new StateResult())
                .build();
    }

    private static PlayRequestParameters collect(GameConfiguration config, String action, StateResult state) {
        PlayRequestCommandData command = new PlayRequestCommandData();
        command.setAction(action);
        return PlayRequestParameters.builder()
                .gameConfiguration(config)
                .stake(BigDecimal.ZERO)
                .action(action)
                .command(command)
                .state(state)
                .build();
    }

    private static Set<Integer> set(Integer... n) {
        return new LinkedHashSet<>(List.of(n));
    }

    @Test
    void winIsReportedOnStartAndSettledOnCollect_fortune8BallAndDecimalStake() {
        // Case reported by the client team: stake 0.10, 10 picks, 4 hits, 20th ball (31) is a hit.
        Set<Integer> picks = set(28, 29, 30, 31, 51, 58, 60, 61, 64, 65);
        GameConfiguration config = config(new GameMathConfigImp_92());
        SpinGame game = gameDrawing(draw(picks, List.of(64, 51, 60), 31));

        SpinResult start = game.play(config, false, start(config, "0.10", picks));

        assertNull(start.getError());
        assertEquals(0, start.getPrizeAmount().signum(), "nothing may be settled on start");
        assertFalse(start.isRoundDone());
        assertEquals(4, start.getResult().getHits());
        assertEquals(31, start.getResult().getLastNumber());
        assertEquals(8, start.getResult().getMultiplier());
        assertEquals(new BigDecimal("0.80"), start.getResult().getPendingCashWin());
        assertEquals(new BigDecimal("0.80"), start.getState().getPendingCashWin());
        assertEquals(GameState.GAMBLED, start.getState().getGameState().getCurrentState());
        assertEquals(GameState.TO_COLLECT, start.getState().getGameState().getNextState());
        assertEquals("92", start.getResult().getRtp());
        assertFalse(start.getResult().getWinningsCapApplied());
        assertFalse(start.getResult().getForced());

        // iRGS sends back the state from start; the spec sample uses upper-case COLLECT.
        SpinResult collect = game.play(config, false, collect(config, "COLLECT", start.getState()));

        assertNull(collect.getError());
        assertEquals(new BigDecimal("0.80"), collect.getPrizeAmount());
        assertTrue(collect.isRoundDone());
        assertEquals(new BigDecimal("0.80"), collect.getResult().getTotalCashWin());
        assertEquals(GameState.COLLECTED, collect.getResult().getGameState().getCurrentState());
        assertEquals(GameState.NONE, collect.getResult().getGameState().getNextState());
        assertTrue(collect.getResult().getGameState().isCloseRound());
        assertEquals(GameState.COLLECTED, collect.getState().getGameState().getCurrentState());
        assertEquals("92", collect.getResult().getRtp(), "same RTP value and format as start");
    }

    @Test
    void startPublicStateCarriesStake() {
        Set<Integer> picks = set(1, 2, 3, 4, 5);
        GameConfiguration config = config(new GameMathConfigImp_92());

        SpinResult start = gameDrawing(draw(picks, List.of(1), 80)).play(config, false, start(config, "0.20", picks));

        assertEquals(new BigDecimal("0.20"), start.getResult().getStake());
        assertEquals(new BigDecimal("0.20"), start.getState().getStake());
    }

    @Test
    void collectPublicStateRepeatsTheRoundForReplay() throws Exception {
        // Round replay gets only one publicState: collect must describe the round as start did.
        Set<Integer> picks = set(28, 29, 30, 31, 51, 58, 60, 61, 64, 65);
        GameConfiguration config = config(new GameMathConfigImp_92());
        SpinGame game = gameDrawing(draw(picks, List.of(64, 51, 60), 31));

        SpinResult start = game.play(config, false, start(config, "0.20", picks));

        // iRGS stores the start state as JSON and sends it back on collect.
        ObjectMapper json = new ObjectMapper();
        StateResult stored = json.readValue(json.writeValueAsString(start.getState()), StateResult.class);
        SpinResult collect = game.play(config, false, collect(config, "COLLECT", stored));

        assertNull(collect.getError());
        assertEquals(new BigDecimal("1.60"), start.getResult().getPendingCashWin());
        assertEquals(new BigDecimal("1.60"), collect.getPrizeAmount());
        assertEquals(new BigDecimal("1.60"), collect.getResult().getTotalCashWin());
        assertEquals(new BigDecimal("0.20"), collect.getResult().getStake());
        assertEquals(start.getResult().getSelectedNumbers(), collect.getResult().getSelectedNumbers());
        assertEquals(start.getResult().getDrawnNumbers(), collect.getResult().getDrawnNumbers(), "same draw order");
        assertEquals(start.getResult().getMatchedNumbers(), collect.getResult().getMatchedNumbers());
        assertEquals(4, collect.getResult().getHits());
        assertEquals(31, collect.getResult().getLastNumber());
        assertEquals(8, collect.getResult().getMultiplier());
        assertFalse(collect.getResult().getWinningsCapApplied());
        assertFalse(collect.getResult().getForced());
        assertNull(collect.getResult().getRigging());
        assertEquals("92", collect.getResult().getRtp());
        assertEquals(GameState.COLLECTED, collect.getResult().getGameState().getCurrentState());
        // Not repeated on collect: the win is settled (totalCashWin), the paytable is on start.
        assertNull(collect.getResult().getPendingCashWin());
        assertNull(collect.getResult().getPayouts());
    }

    @Test
    void decimalPayoutIsNotTruncated() {
        // 10 picks, 6 hits, no Fortune 8 Ball: x4.5 at stake 0.10 = 0.45 (used to be 0).
        Set<Integer> picks = set(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        GameConfiguration config = config(new GameMathConfigImp_92());
        SpinGame game = gameDrawing(draw(picks, List.of(1, 2, 3, 4, 5, 6), 80));

        SpinResult start = game.play(config, false, start(config, "0.10", picks));

        assertEquals(1, start.getResult().getMultiplier());
        assertEquals(new BigDecimal("0.45"), start.getResult().getPendingCashWin());
    }

    @Test
    void winIsRoundedDownToCents() {
        // RTP 86, 2 picks, 2 hits: x8.5 at stake 0.15 = 1.275 -> 1.27.
        Set<Integer> picks = set(5, 6);
        GameConfiguration config = config(new GameMathConfigImp_86());
        SpinGame game = gameDrawing(draw(picks, List.of(5, 6), 80));

        SpinResult start = game.play(config, false, start(config, "0.15", picks));

        assertEquals(new BigDecimal("1.27"), start.getResult().getPendingCashWin());
        assertEquals("86", start.getResult().getRtp());
    }

    @Test
    void roundWinIsCappedAt250000() {
        // 10/10 at max stake 200 with the Fortune 8 Ball: 200 x 1500 x 8 = 2,400,000.
        Set<Integer> picks = set(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        GameConfiguration config = config(new GameMathConfigImp_92());
        SpinGame game = gameDrawing(draw(picks, List.of(1, 2, 3, 4, 5, 6, 7, 8, 9), 10));

        SpinResult start = game.play(config, false, start(config, "200", picks));

        assertEquals(8, start.getResult().getMultiplier());
        assertTrue(start.getResult().getWinningsCapApplied());
        assertEquals(0, new BigDecimal("250000").compareTo(start.getResult().getWinningsCap()));
        assertEquals(new BigDecimal("250000.00"), start.getResult().getPendingCashWin());

        SpinResult collect = game.play(config, false, collect(config, "collect", start.getState()));
        assertEquals(new BigDecimal("250000.00"), collect.getPrizeAmount());
    }

    @Test
    void losingRoundSettlesZero() {
        Set<Integer> picks = set(1, 2, 3, 4, 5);
        GameConfiguration config = config(new GameMathConfigImp_92());
        SpinGame game = gameDrawing(draw(picks, List.of(1), 80));

        SpinResult start = game.play(config, false, start(config, "1", picks));
        SpinResult collect = game.play(config, false, collect(config, "collect", start.getState()));

        assertEquals(0, start.getPrizeAmount().signum());
        assertEquals(0, collect.getPrizeAmount().signum());
        assertTrue(collect.isRoundDone());
    }

    @Test
    void collectOfRoundStartedByOldVersionPaysNothingAgain() {
        // Old versions settled on start and stored no pendingCashWin.
        GameConfiguration config = config(new GameMathConfigImp_92());
        StateResult oldState = new StateResult();
        oldState.setGameState(new GameStateDTO().setCurrentState(GameState.GAMBLED).setNextState(GameState.TO_COLLECT));

        SpinResult collect = gameDrawing(List.of()).play(config, false, collect(config, "collect", oldState));

        assertNull(collect.getError());
        assertEquals(0, collect.getPrizeAmount().signum());
        assertTrue(collect.isRoundDone());
        // No round data stored by old versions: those fields are left out, not invented.
        assertNull(collect.getResult().getStake());
        assertNull(collect.getResult().getDrawnNumbers());
        assertNull(collect.getResult().getHits());
    }

    @Test
    void collectWithoutPendingRoundIsRejected() {
        GameConfiguration config = config(new GameMathConfigImp_92());
        StateResult collected = new StateResult();
        collected.setGameState(new GameStateDTO().setCurrentState(GameState.COLLECTED).setNextState(GameState.NONE));

        SpinResult collect = gameDrawing(List.of()).play(config, false, collect(config, "collect", collected));

        assertNotNull(collect.getError());
        assertEquals("INVALID_STATE", collect.getError().getCode());
        assertEquals(0, collect.getPrizeAmount().signum());
    }

    @Test
    void zeroStakeIsRejected() {
        Set<Integer> picks = set(1, 2);
        GameConfiguration config = config(new GameMathConfigImp_92());

        SpinResult start = gameDrawing(draw(picks, List.of(), 80)).play(config, false, start(config, "0", picks));

        assertEquals("INVALID_STAKE", start.getError().getCode());
    }
}
