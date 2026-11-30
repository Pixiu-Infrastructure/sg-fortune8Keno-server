package com.pixiu.fortune8keno.fortune8keno.results;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.pixiu.fortune8keno.fortune8keno.dto.play.ErrorResponse;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Engine response to iRGS.
 *
 * prizeAmount is the amount iRGS settles to the wallet. It must be 0 on start and carry the
 * round win on collect; a non-zero prizeAmount on start makes iRGS settle the round early,
 * and the following collect then fails as "already settled".
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SpinResult {

    private BigDecimal prizeAmount = BigDecimal.ZERO;

    private StateResult state = new StateResult();

    private CommandResult result = new CommandResult();

    private String action;

    private Double winAmount;

    private ErrorResponse error;

    @JsonProperty("isRoundComplete")
    private boolean roundDone;

    public static SpinResult error(String action, String code, String message) {
        SpinResult response = new SpinResult();
        response.setAction(action);
        response.setError(new ErrorResponse(code, message));
        return response;
    }

    /** Round win (after the Fortune 8 Ball and the winnings cap), whether settled yet or not. */
    @JsonIgnore
    public BigDecimal getRoundWin() {
        if (result != null && result.getTotalCashWin() != null) {
            return result.getTotalCashWin();
        }
        if (result != null && result.getPendingCashWin() != null) {
            return result.getPendingCashWin();
        }
        return BigDecimal.ZERO;
    }
}
