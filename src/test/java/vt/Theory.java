package vt;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Exact theory for one pick level of one paytable, at one stake.
 *
 * Outcome of a round = (hits k, Fortune 8 Ball b). k is hypergeometric (pool 80, draw 20,
 * picks n). The Fortune 8 Ball is the 20th drawn ball; draw order is exchangeable, so given k
 * hits it is one of the player's numbers with probability k / 20.
 *
 * The win of each outcome uses the engine's money rules: stake x paytable x 8 (8 Ball),
 * capped at the winnings cap, rounded down to cents.
 */
final class Theory {

    final int picks;
    final int pool;
    final int draw;
    final long stakeCents;

    /** P(k hits), k = 0..picks. */
    final double[] pHits;
    /** P(k hits, b), b = 0 (8 Ball misses) / 1 (8 Ball hits). */
    final double[][] pOutcome;
    /** Paid win in cents for (k, b). */
    final long[][] winCents;
    /** Paytable win without the 8 Ball, in cents, for k hits. */
    final long[] baseCents;
    /** Whether (k, b) is capped. */
    final boolean[][] capped;

    /** All values below are per unit of stake. */
    final double rtp;
    final double baseRtp;
    final double ball8Rtp;
    final double sd;
    final double hitRate;
    final double ball8Rate;
    final double capRate;
    final double maxWinX;

    Theory(Map<Integer, Double> paytable, int picks, BigDecimal stake, BigDecimal cap, int pool, int draw) {
        this.picks = picks;
        this.pool = pool;
        this.draw = draw;
        this.stakeCents = cents(stake);

        pHits = new double[picks + 1];
        pOutcome = new double[picks + 1][2];
        winCents = new long[picks + 1][2];
        baseCents = new long[picks + 1];
        capped = new boolean[picks + 1][2];

        double total = choose(pool, picks);
        double m1 = 0, m2 = 0, hit = 0, base = 0, b8 = 0, cap8 = 0, max = 0;
        for (int k = 0; k <= picks; k++) {
            pHits[k] = choose(draw, k) * choose(pool - draw, picks - k) / total;
            double q = (double) k / draw;
            pOutcome[k][0] = pHits[k] * (1 - q);
            pOutcome[k][1] = pHits[k] * q;

            BigDecimal multiplier = BigDecimal.valueOf(paytable.getOrDefault(k, 0.0));
            BigDecimal natural = stake.multiply(multiplier);
            baseCents[k] = cents(capAndRound(natural, cap));
            base += pHits[k] * baseCents[k];

            for (int b = 0; b <= 1; b++) {
                BigDecimal w = b == 1 ? natural.multiply(BigDecimal.valueOf(8)) : natural;
                capped[k][b] = cap != null && w.compareTo(cap) > 0;
                winCents[k][b] = cents(capAndRound(w, cap));
                double p = pOutcome[k][b];
                double x = (double) winCents[k][b] / stakeCents;
                m1 += p * x;
                m2 += p * x * x;
                if (winCents[k][b] > 0) hit += p;
                if (b == 1) b8 += p;
                if (capped[k][b]) cap8 += p;
                if (p > 0 && x > max) max = x;
            }
        }
        rtp = m1;
        baseRtp = base / stakeCents;
        ball8Rtp = m1 - baseRtp;
        sd = Math.sqrt(Math.max(0, m2 - m1 * m1));
        hitRate = hit;
        ball8Rate = b8;
        capRate = cap8;
        maxWinX = max;
    }

    static BigDecimal capAndRound(BigDecimal win, BigDecimal cap) {
        BigDecimal w = cap != null && win.compareTo(cap) > 0 ? cap : win;
        return w.setScale(2, RoundingMode.DOWN);
    }

    static long cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.DOWN).movePointRight(2).longValueExact();
    }

    static double choose(int n, int k) {
        if (k < 0 || k > n) return 0;
        double r = 1;
        for (int i = 1; i <= k; i++) {
            r = r * (n - k + i) / i;
        }
        return r;
    }
}
