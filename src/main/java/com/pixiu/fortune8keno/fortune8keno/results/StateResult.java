package com.pixiu.fortune8keno.fortune8keno.results;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pixiu.fortune8keno.fortune8keno.dto.play.GameStateDTO;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Engine state stored by iRGS between start and collect (not sent to the client).
 * iRGS sends back only this state on collect, so it also carries the round data that
 * collect returns in publicState (round replay / history).
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StateResult {

    private String rigging;


    private String freeGame;


    private BigDecimal stake;


    private List<Integer> tierNumbers;


    private BigDecimal pendingCashWin;


    private GameStateDTO gameState;

    // Round data from start, returned again in the collect publicState.
    private Set<Integer> selectedNumbers;
    private List<Integer> drawnNumbers;
    private Set<Integer> matchedNumbers;
    private Integer lastNumber;
    private Integer multiplier;
    private Boolean winningsCapApplied;


}
