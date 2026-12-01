package com.pixiu.fortune8keno.fortune8keno.play.spin;

import java.math.BigDecimal;
import java.util.Map;

public class KenoPayout {
    Map<Integer,Double> payoutTable;

    public KenoPayout(Map<Integer, Double> payoutTable) {
        this.payoutTable = payoutTable;
    }

    /**
     * Paytable win for the given stake and hit count, unrounded.
     * Stakes and multipliers are decimal (e.g. 0.10 x 4.5), so this stays in BigDecimal.
     */
    public BigDecimal calculateWinningAmount(BigDecimal stake, int matchedNumbers) {
        Double multiplier = payoutTable.get(matchedNumbers);
        if (stake == null || multiplier == null) {
            return BigDecimal.ZERO;
        }
        return stake.multiply(BigDecimal.valueOf(multiplier));
    }

    public Map<Integer, Double> getPayoutTable() {
        return payoutTable;
    }
}
