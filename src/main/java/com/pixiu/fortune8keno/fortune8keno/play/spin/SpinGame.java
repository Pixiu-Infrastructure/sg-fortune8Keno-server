package com.pixiu.fortune8keno.fortune8keno.play.spin;



import com.pixiu.fortune8keno.fortune8keno.config.GameConfiguration;
import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameState;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameStateDTO;
import com.pixiu.fortune8keno.fortune8keno.play.PlayRequestParameters;
import com.pixiu.fortune8keno.fortune8keno.results.CommandResult;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import com.pixiu.fortune8keno.fortune8keno.results.StateResult;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;


@Component
@RequiredArgsConstructor
public class SpinGame {

    static final int FORTUNE_8_BALL_MULTIPLIER = 8;
    static final int MONEY_SCALE = 2;

    private final RngClient rngClient;

    private final GameEngineProperties properties;



    public SpinResult play(GameConfiguration gameConfiguration,

                           boolean freeSpinsBonusGameActive,
                           PlayRequestParameters playRequestParameters) {

        String action = playRequestParameters.getAction() == null
                ? "" : playRequestParameters.getAction().trim().toLowerCase(Locale.ROOT);

        return switch (action) {
            case "start", "" -> handleStart(gameConfiguration, playRequestParameters);
            case "collect" -> handleCollect(gameConfiguration, playRequestParameters);
            default -> SpinResult.error(action, "UNSUPPORTED_ACTION",
                    "Unsupported action: " + action);
        };


    }

    /**
     * Collect settles the round: prizeAmount carries the win that start stored in
     * state.pendingCashWin. iRGS sends back the state it received from start, and the
     * round data stored there is returned in publicState again for round replay.
     */
    private SpinResult handleCollect(GameConfiguration gameConfiguration, PlayRequestParameters playRequestParameters) {

        StateResult incomingState = playRequestParameters.getState();
        GameStateDTO incoming = incomingState == null ? null : incomingState.getGameState();
        if (incoming == null || incoming.getCurrentState() != GameState.GAMBLED) {
            return SpinResult.error("collect", "INVALID_STATE",
                    "No round pending collection for this session");
        }

        // Rounds started before this version carry no pendingCashWin: their win was already
        // settled on start, so nothing is paid again here.
        BigDecimal win = incomingState.getPendingCashWin() == null
                ? BigDecimal.ZERO
                : incomingState.getPendingCashWin().setScale(MONEY_SCALE, RoundingMode.DOWN);

        GameStateDTO finalState = new GameStateDTO();
        finalState.setCurrentState(GameState.COLLECTED);
        finalState.setNextState(GameState.NONE);
        finalState.setCloseRound(true);

        StateResult stateResult = new StateResult();
        stateResult.setStake(incomingState.getStake());
        stateResult.setFreeGame(incomingState.getFreeGame());
        stateResult.setPendingCashWin(BigDecimal.ZERO);
        stateResult.setTierNumbers(incomingState.getTierNumbers());
        stateResult.setRigging(incomingState.getRigging());
        stateResult.setGameState(finalState);
        copyRoundData(incomingState, stateResult);

        // Same round data as start, so a replay of the collect publicState shows the whole round.
        // Rounds started before this version carry no round data: those fields stay absent.
        CommandResult commandResult = new CommandResult();
        commandResult.setStake(incomingState.getStake());
        commandResult.setSelectedNumbers(incomingState.getSelectedNumbers());
        commandResult.setDrawnNumbers(incomingState.getDrawnNumbers());
        commandResult.setMatchedNumbers(incomingState.getMatchedNumbers());
        commandResult.setHits(incomingState.getMatchedNumbers() == null ? null : incomingState.getMatchedNumbers().size());
        commandResult.setLastNumber(incomingState.getLastNumber());
        commandResult.setMultiplier(incomingState.getMultiplier());
        commandResult.setWinningsCapApplied(incomingState.getWinningsCapApplied());
        commandResult.setForced(incomingState.getRigging() != null);
        commandResult.setRigging(incomingState.getRigging());
        commandResult.setTotalCashWin(win);
        commandResult.setWinningsCap(gameConfiguration.getMaxWin());
        commandResult.setRtp(rtpOf(gameConfiguration));
        commandResult.setGameState(finalState);

        SpinResult response = new SpinResult();
        response.setAction("collect");
        response.setPrizeAmount(win);
        response.setState(stateResult);
        response.setResult(commandResult);
        response.setRoundDone(true);
        return response;

    }
    private SpinResult handleStart(GameConfiguration gameConfiguration, PlayRequestParameters playRequestParameters) {
        SpinResult spinResult = new SpinResult();
        Set<Integer> playerNumbers = playRequestParameters.getCommand() == null
                ? null : playRequestParameters.getCommand().getSelectedNumbers();
        BigDecimal stake = playRequestParameters.getStake();

        if (stake == null || stake.signum() <= 0) {
            return SpinResult.error("start", "INVALID_STAKE",
                    "Stake must be greater than 0");
        }

        if (playerNumbers == null || playerNumbers.isEmpty()) {
            return SpinResult.error("start", "NO_NUMBERS_SELECTED",
                    "At least one number must be selected");
        }

        int picks = playerNumbers.size();
        if (!isSupportedPickCount(picks, gameConfiguration)) {
            return SpinResult.error("start", "UNSUPPORTED_PICK_COUNT",
                    "Pick count " + picks + " is not supported (max " + properties.getMaxPicks() + ")");
        }

        Set<Integer> uniqueSelected = new HashSet<>(playerNumbers);
        if (uniqueSelected.size() != playerNumbers.size()) {
            return SpinResult.error("start", "DUPLICATE_SELECTION",
                    "Selected numbers must be unique");
        }

        for (int number : uniqueSelected) {
            if (number < 1 || number > properties.getPoolSize()) {
                return SpinResult.error("start", "SELECTION_OUT_OF_RANGE",
                        "Selected numbers must be between 1 and " + properties.getPoolSize());
            }
        }

        KenoPayout selectedPayTable = gameConfiguration.getGameMathConfigSeparate().getKenoPayouts().get(picks);

        // Forced outcome for testing (context.rigging / extraParameters.rigging); off in production.
        Rigging.Force force = null;
        if (playRequestParameters.getRigging() != null) {
            if (!properties.isRiggingEnabled()) {
                return SpinResult.error("start", "RIGGING_DISABLED", "rigging is disabled on this environment");
            }
            try {
                force = Rigging.resolve(playRequestParameters.getRigging(), playerNumbers, selectedPayTable,
                        properties.getPoolSize(), properties.getDrawCount());
            } catch (Rigging.RiggingException e) {
                return SpinResult.error("start", e.getCode(), e.getMessage());
            }
        }

        // The one and only outcome-determining call: draw N unique balls via
        // the platform RNG (never generated locally). Order is the draw order.
        List<Integer> drawn = force != null
                ? Rigging.draw(force, playerNumbers, properties.getPoolSize(), properties.getDrawCount())
                : rngClient.drawUnique(properties.getPoolSize(), properties.getDrawCount());

        // Fortune 8 Ball = the last (20th) drawn ball.
        int lastServerNum = drawn.get(drawn.size() - 1);
        Set<Integer> drawnSet = new HashSet<>(drawn);

        Set<Integer> matchedNumbers = checkMatches(playerNumbers, drawnSet);
        int multiplier = checkIfMultiplierTriggered(playerNumbers, lastServerNum) ? FORTUNE_8_BALL_MULTIPLIER : 1;

        BigDecimal naturalWin = selectedPayTable.calculateWinningAmount(stake, matchedNumbers.size())
                .multiply(BigDecimal.valueOf(multiplier));

        BigDecimal cap = gameConfiguration.getMaxWin();
        boolean capApplied = cap != null && naturalWin.compareTo(cap) > 0;
        BigDecimal roundWin = (capApplied ? cap : naturalWin).setScale(MONEY_SCALE, RoundingMode.DOWN);

        if (force != null && force.requireCap() && !capApplied) {
            BigDecimal top = BigDecimal.valueOf(selectedPayTable.getPayoutTable().get(picks))
                    .multiply(BigDecimal.valueOf(FORTUNE_8_BALL_MULTIPLIER));
            BigDecimal minStake = cap.divide(top, MONEY_SCALE, RoundingMode.CEILING);
            return SpinResult.error("start", "BAD_RIGGING",
                    "win_cap with " + picks + " picks needs a stake above " + minStake);
        }

        GameStateDTO state = new GameStateDTO();
        state.setCurrentState(GameState.GAMBLED);
        state.setNextState(GameState.TO_COLLECT);

        // Persisted by iRGS and sent back on collect.
        StateResult stateResult = new StateResult();
        stateResult.setStake(stake);
        stateResult.setFreeGame("0");
        stateResult.setPendingCashWin(roundWin);
        stateResult.setTierNumbers(List.of(matchedNumbers.size()));
        stateResult.setRigging(force == null ? null : force.label());
        stateResult.setGameState(state);
        stateResult.setSelectedNumbers(playerNumbers);
        stateResult.setDrawnNumbers(drawn);
        stateResult.setMatchedNumbers(matchedNumbers);
        stateResult.setLastNumber(lastServerNum);
        stateResult.setMultiplier(multiplier);
        stateResult.setWinningsCapApplied(capApplied);

        CommandResult commandResult = new CommandResult();
        commandResult.setSelectedNumbers(playerNumbers);
        commandResult.setDrawnNumbers(drawn);
        commandResult.setMatchedNumbers(matchedNumbers);
        commandResult.setHits(matchedNumbers.size());
        commandResult.setMultiplier(multiplier);
        commandResult.setStake(stake);
        commandResult.setGameState(state);
        commandResult.setLastNumber(lastServerNum);
        commandResult.setPendingCashWin(roundWin);
        commandResult.setWinningsCap(cap);
        commandResult.setWinningsCapApplied(capApplied);
        commandResult.setRtp(rtpOf(gameConfiguration));
        commandResult.setForced(force != null);
        commandResult.setRigging(force == null ? null : force.label());
        commandResult.setPayouts(buildPayoutsTable(gameConfiguration));

        // Nothing is settled on start: the win is paid by collect.
        spinResult.setPrizeAmount(BigDecimal.ZERO);
        spinResult.setRoundDone(false);
        spinResult.setState(stateResult);
        spinResult.setResult(commandResult);
        spinResult.setAction("start");

        return spinResult;
    }

    private static void copyRoundData(StateResult from, StateResult to) {
        to.setSelectedNumbers(from.getSelectedNumbers());
        to.setDrawnNumbers(from.getDrawnNumbers());
        to.setMatchedNumbers(from.getMatchedNumbers());
        to.setLastNumber(from.getLastNumber());
        to.setMultiplier(from.getMultiplier());
        to.setWinningsCapApplied(from.getWinningsCapApplied());
    }

    /** "92.0" -> "92", same value and format on start and collect. */
    static String rtpOf(GameConfiguration gameConfiguration) {
        String theoretical = gameConfiguration.getGameMathConfigSeparate().getTheoreticalRtp();
        try {
            return new BigDecimal(theoretical).stripTrailingZeros().toPlainString();
        } catch (RuntimeException e) {
            return theoretical;
        }
    }

    private List<List<Double>> buildPayoutsTable(GameConfiguration gameConfiguration) {
        Map<Integer, KenoPayout> kenoPayouts = gameConfiguration.getGameMathConfigSeparate().getKenoPayouts();
        int maxSpot = kenoPayouts.keySet().stream().mapToInt(Integer::intValue).max().orElse(10);
        List<List<Double>> payouts = new ArrayList<>();
        for (int spot = 0; spot <= maxSpot; spot++) {
            KenoPayout kenoPayout = kenoPayouts.get(spot);
            if (kenoPayout == null) {
                payouts.add(Collections.emptyList());
            } else {
                List<Double> spotPayouts = new ArrayList<>();
                for (int hits = 0; hits <= spot; hits++) {
                    Double val = kenoPayout.getPayoutTable().get(hits);
                    spotPayouts.add(val != null ? val : 0.0);
                }
                payouts.add(spotPayouts);
            }
        }
        return payouts;
    }

    private boolean isSupportedPickCount(int picks, GameConfiguration gameConfiguration) {
        return gameConfiguration.getGameMathConfigSeparate().getKenoPayouts().containsKey(picks);
    }

    public Set<Integer> checkMatches(Set<Integer> playerNumbers, Set<Integer> serverDrawnNumbers) {
        Set<Integer> matchedNumbers = new HashSet<>();
        for (Integer number : playerNumbers) {
            if (serverDrawnNumbers.contains(number)) {
                matchedNumbers.add(number);
            }
        }
        return matchedNumbers;
    }

    public boolean checkIfMultiplierTriggered(Set<Integer> playerNumbers, int lastServerNum) {
     return playerNumbers.contains(lastServerNum);
    }
}
