package com.pixiu.fortune8keno.fortune8keno.results;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameStateDTO;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Public state of the round, forwarded by iRGS to the game client.
 *
 * start:   round outcome; the win is reported as pendingCashWin and is NOT settled yet.
 * collect: the same round data (without pendingCashWin and payouts); totalCashWin is the
 *          amount settled for the round.
 * Both are self-contained: a round replay gets only this object.
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommandResult {
    private Set<Integer> selectedNumbers;
    private List<Integer> drawnNumbers;
    private Set<Integer> matchedNumbers;
    private Integer hits;
    private Integer lastNumber;
    private Integer multiplier;

    /** Total round stake, same units as pendingCashWin / totalCashWin. */
    private BigDecimal stake;

    /** Round win shown by the client after start, settled on collect. */
    private BigDecimal pendingCashWin;
    /** Round win settled on collect. */
    private BigDecimal totalCashWin;

    /** Max win per round (Game Specifications FR.0010). */
    private BigDecimal winningsCap;
    /** True when the natural round win was above winningsCap and was reduced to it. */
    private Boolean winningsCapApplied;

    /** True only for rigged rounds (test environments), same as the Monopoly result schema. */
    private Boolean forced;
    /** Rigging scenario used for this round (test environments only); absent on normal rounds. */
    private String rigging;

    private String rtp;
    private GameStateDTO gameState = new GameStateDTO();
    private List<List<Double>> payouts;
}
