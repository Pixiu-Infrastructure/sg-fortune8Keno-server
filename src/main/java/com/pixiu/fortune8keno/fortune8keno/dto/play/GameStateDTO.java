package com.pixiu.fortune8keno.fortune8keno.dto.play;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.experimental.Accessors;

import java.math.BigDecimal;
import java.util.Set;

@Data
@Accessors(chain = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GameStateDTO {

    // Integration API 2.1.3 names these "current" / "next". The aliases keep reading
    // state that was stored by earlier engine versions (rounds still pending collect).
    @JsonProperty("current")
    @JsonAlias({"currentState", "Current"})
    private GameState currentState;

    @JsonProperty("next")
    @JsonAlias({"nextState", "Next"})
    private GameState nextState;

    private boolean closeRound;

    private Set<Integer> selectedNumbers;
    private Set<Integer> drawnNumbers;
    private Set<Integer> matchedNumbers;
    private Double winAmount;
    private BigDecimal stake;
}
