package vt;

import com.pixiu.fortune8keno.fortune8keno.config.GameConfiguration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Keeps the VT honest in CI: exact theory values, and a short run through the engine. */
class VolumeTesterSmokeTest {

    private static final BigDecimal ONE = new BigDecimal("1.00");

    private static Theory theory(String rtp, int picks, BigDecimal stake) {
        GameConfiguration config = Player.configService().getConfig(new BigDecimal(rtp));
        return new Theory(config.getGameMathConfigSeparate().getKenoPayouts().get(picks).getPayoutTable(),
                picks, stake, config.getMaxWin(), 80, 20);
    }

    @Test
    void theoryMatchesTheHypergeometricValues() {
        // Computed independently (Python, exact hypergeometric).
        assertTheory(theory("92", 10, ONE), 0.9226155903, 8.1652712113, 0.2119787747, 0.3368545480);
        assertTheory(theory("92", 8, ONE), 0.9329317803, 14.8568613604, 0.1023378016, 0.3440476263);
        assertTheory(theory("92", 2, ONE), 0.9199367089, 5.8912277628, 0.0601265823, 0.5411392405);
        assertTheory(theory("86", 10, ONE), 0.8633606297, 6.7670725605, 0.2119787747, 0.3193478445);
        assertTheory(theory("89", 8, ONE), 0.8889109063, 14.4546855017, 0.1023378016, 0.3298473444);
        // P(20th ball is one of n picks) = n / 80.
        assertEquals(10 / 80.0, theory("92", 10, ONE).ball8Rate, 1e-12);
    }

    @Test
    void theoryAppliesTheCapAfterTheEightBall() {
        Theory t = theory("92", 10, new BigDecimal("200.00"));
        assertEquals(25_000_000L, t.winCents[10][1]);   // 200 x 1500 x 8 = 2,400,000 -> 250,000.00
        assertTrue(t.capped[10][1]);
        assertEquals(25_000_000L, t.winCents[10][0]);   // 200 x 1500 = 300,000 -> 250,000.00
        assertTrue(t.capped[10][0]);
        assertEquals(7_000_000L, t.winCents[9][0]);     // 200 x 350 = 70,000, under the cap
        assertFalse(t.capped[9][0]);
        assertTrue(t.rtp < 0.9226155903);
    }

    private static void assertTheory(Theory t, double rtp, double sd, double hitRate, double baseRtp) {
        assertEquals(rtp, t.rtp, 1e-9, "rtp");
        assertEquals(sd, t.sd, 1e-8, "sd");
        assertEquals(hitRate, t.hitRate, 1e-9, "hit rate");
        assertEquals(baseRtp, t.baseRtp, 1e-9, "base rtp");
    }

    @Test
    void shortRunThroughTheEngineHasNoCheckErrors() {
        for (String rtp : new String[]{"86", "89", "92"}) {
            for (int p = 2; p <= 10; p++) {
                final int picks = p;
                Theory th = theory(rtp, picks, ONE);
                Tally t = new Player(new SplittableRandom(picks)).play(th, new BigDecimal(rtp), ONE, 2_000);
                Summary s = new Summary(rtp, th, t, 1);
                assertEquals(2_000, t.rounds);
                assertEquals(0, t.checkErrors, () -> rtp + "/" + picks + ": " + t.firstCheckError);
                assertTrue(Math.abs(s.z) < 6, () -> rtp + "/" + picks + " z " + s.z);
            }
        }
    }

    @Test
    void capRoundsAreCheckedAtHighStake() {
        Theory th = theory("92", 10, new BigDecimal("200.00"));
        Tally t = new Player(new SplittableRandom(7)).play(th, new BigDecimal("92"), new BigDecimal("200.00"), 2_000);
        assertEquals(0, t.checkErrors, () -> t.firstCheckError);
    }

    @Test
    void sameSeedSameResult() {
        Theory th = theory("92", 6, ONE);
        Tally a = new Player(new SplittableRandom(42)).play(th, new BigDecimal("92"), ONE, 5_000);
        Tally b = new Player(new SplittableRandom(42)).play(th, new BigDecimal("92"), ONE, 5_000);
        assertEquals(a.paidCents, b.paidCents);
        assertEquals(a.ball8Rounds, b.ball8Rounds);
    }
}
