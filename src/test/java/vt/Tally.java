package vt;

import java.util.HashMap;
import java.util.Map;

/** Counts for one chunk of rounds; chunks of the same job are merged into one. */
final class Tally {

    long rounds;
    /** Rounds per (hits, 8 Ball). */
    final long[][] outcomes;
    /** Paid cents per (hits, 8 Ball). */
    final long[][] paidByOutcome;
    long paidCents;
    long winningRounds;
    long ball8Rounds;
    long cappedRounds;
    long maxPaidCents;
    /** Paid cents -> rounds. */
    final Map<Long, long[]> winHistogram = new HashMap<>();
    /** How often each ball (1..pool) was drawn, and how often it was the 20th ball. */
    final long[] ballCount;
    final long[] lastBallCount;
    /** Rounds where the engine's result disagrees with an independent check. */
    long checkErrors;
    String firstCheckError;

    Tally(int picks, int pool) {
        outcomes = new long[picks + 1][2];
        paidByOutcome = new long[picks + 1][2];
        ballCount = new long[pool + 1];
        lastBallCount = new long[pool + 1];
    }

    void addWin(long cents) {
        winHistogram.computeIfAbsent(cents, c -> new long[1])[0]++;
    }

    void checkError(String message) {
        if (checkErrors++ == 0) {
            firstCheckError = message;
        }
    }

    void merge(Tally o) {
        rounds += o.rounds;
        for (int k = 0; k < outcomes.length; k++) {
            for (int b = 0; b <= 1; b++) {
                outcomes[k][b] += o.outcomes[k][b];
                paidByOutcome[k][b] += o.paidByOutcome[k][b];
            }
        }
        paidCents += o.paidCents;
        winningRounds += o.winningRounds;
        ball8Rounds += o.ball8Rounds;
        cappedRounds += o.cappedRounds;
        maxPaidCents = Math.max(maxPaidCents, o.maxPaidCents);
        o.winHistogram.forEach((cents, n) -> winHistogram.computeIfAbsent(cents, c -> new long[1])[0] += n[0]);
        for (int i = 0; i < ballCount.length; i++) {
            ballCount[i] += o.ballCount[i];
            lastBallCount[i] += o.lastBallCount[i];
        }
        if (checkErrors == 0 && o.checkErrors > 0) {
            firstCheckError = o.firstCheckError;
        }
        checkErrors += o.checkErrors;
    }
}
