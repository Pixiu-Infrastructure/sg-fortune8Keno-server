package vt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Statistics of one job (paytable x pick level) against its exact theory. */
final class Summary {

    final String rtpLabel;
    final int picks;
    final long rounds;
    final double seconds;
    final Theory th;
    final Tally t;

    final double rtp;
    final double baseRtp;
    final double ball8Rtp;
    final double sd;
    final double z;
    final double ci99;
    final double hitRate;
    final double ball8Rate;
    final double capRate;
    final double maxWinX;
    final long maxWinCount;
    final double[] hitsDist;
    final double hitsChi2;
    final int hitsDf;
    final double hitsP;
    final double ballChi2;
    final double ballP;
    final double lastBallChi2;
    final double lastBallP;
    final int pool;

    Summary(String rtpLabel, Theory th, Tally t, double seconds) {
        this.rtpLabel = rtpLabel;
        this.picks = th.picks;
        this.rounds = t.rounds;
        this.seconds = seconds;
        this.th = th;
        this.t = t;
        this.pool = th.pool;

        double n = t.rounds;
        double stake = th.stakeCents;
        rtp = t.paidCents / (n * stake);

        double base = 0;
        hitsDist = new double[picks + 1];
        for (int k = 0; k <= picks; k++) {
            long c = t.outcomes[k][0] + t.outcomes[k][1];
            base += (double) c * th.baseCents[k];
            hitsDist[k] = c / n;
        }
        baseRtp = base / (n * stake);
        ball8Rtp = rtp - baseRtp;

        double m2 = 0;
        for (Map.Entry<Long, long[]> e : t.winHistogram.entrySet()) {
            double x = e.getKey() / stake;
            m2 += e.getValue()[0] * x * x;
        }
        sd = Math.sqrt(Math.max(0, m2 / n - rtp * rtp));
        z = (rtp - th.rtp) / (th.sd / Math.sqrt(n));
        ci99 = 2.5758293035489 * sd / Math.sqrt(n);
        hitRate = t.winningRounds / n;
        ball8Rate = t.ball8Rounds / n;
        capRate = t.cappedRounds / n;
        maxWinX = t.maxPaidCents / stake;
        long[] atMax = t.winHistogram.get(t.maxPaidCents);
        maxWinCount = atMax == null ? 0 : atMax[0];

        // Hit-count distribution vs hypergeometric (Pearson; buckets with expected < 5 merged).
        double chi = 0, restObs = 0, restExp = 0;
        int buckets = 0;
        for (int k = 0; k <= picks; k++) {
            double e = th.pHits[k] * n;
            double o = hitsDist[k] * n;
            if (e >= 5) {
                chi += (o - e) * (o - e) / e;
                buckets++;
            } else {
                restObs += o;
                restExp += e;
            }
        }
        if (restExp >= 5) {
            chi += (restObs - restExp) * (restObs - restExp) / restExp;
            buckets++;
        }
        hitsChi2 = chi;
        hitsDf = buckets - 1;
        hitsP = chi2UpperP(hitsChi2, hitsDf);

        // Every ball equally likely to be drawn. Each round draws 20 of 80 without replacement,
        // so a ball's count has variance N p (1 - p) and the counts are tied by their sum;
        // scaled by pool / (pool - 1) the statistic is chi-square with pool - 1 df.
        double p = (double) th.draw / pool;
        double expected = n * p;
        double scale = n * p * (1 - p) * pool / (pool - 1.0);
        chi = 0;
        for (int ball = 1; ball <= pool; ball++) {
            double d = t.ballCount[ball] - expected;
            chi += d * d / scale;
        }
        ballChi2 = chi;
        ballP = chi2UpperP(ballChi2, pool - 1);

        // Every ball equally likely to be the 20th (Fortune 8) ball: multinomial, Pearson.
        expected = n / pool;
        chi = 0;
        for (int ball = 1; ball <= pool; ball++) {
            double d = t.lastBallCount[ball] - expected;
            chi += d * d / expected;
        }
        lastBallChi2 = chi;
        lastBallP = chi2UpperP(lastBallChi2, pool - 1);
    }

    /** Check errors, |z| > 4, or a distribution test with p < 1e-6 (e.g. a biased 20th ball). */
    boolean failed() {
        return t.checkErrors > 0 || Math.abs(z) > 4 || hitsP < 1e-6 || ballP < 1e-6 || lastBallP < 1e-6;
    }

    List<String> warnings() {
        List<String> w = new ArrayList<>();
        if (t.checkErrors > 0) w.add(t.checkErrors + " engine check errors, first: " + t.firstCheckError);
        if (Math.abs(z) > 3) w.add(String.format(Locale.ROOT, "RTP z = %.2f", z));
        if (hitsP < 0.001) w.add(String.format(Locale.ROOT, "hit distribution p = %.2g", hitsP));
        if (ballP < 0.001) w.add(String.format(Locale.ROOT, "ball frequency p = %.2g", ballP));
        if (lastBallP < 0.001) w.add(String.format(Locale.ROOT, "20th ball frequency p = %.2g", lastBallP));
        return w;
    }

    static String tableHeader() {
        return String.format(Locale.ROOT,
                "%4s %5s %14s %10s %10s %7s %8s %8s %8s %9s %9s %8s %8s %9s %9s %10s %7s  %s",
                "rtp", "pick", "rounds", "VT RTP %", "theory %", "z", "+-99% CI", "VT sd", "th sd",
                "hit %", "th hit %", "hit 1/x", "8B 1/x", "8B RTP %", "th 8B %", "max win x", "count", "checks");
    }

    String tableRow() {
        return String.format(Locale.ROOT,
                "%4s %5d %,14d %10.5f %10.5f %7.2f %8.5f %8.4f %8.4f %9.5f %9.5f %8.3f %8.3f %9.5f %9.5f %10.2f %,7d  %s",
                rtpLabel, picks, rounds, rtp * 100, th.rtp * 100, z, ci99 * 100, sd, th.sd,
                hitRate * 100, th.hitRate * 100, 1 / hitRate, 1 / ball8Rate, ball8Rtp * 100, th.ball8Rtp * 100,
                maxWinX, maxWinCount, warnings().isEmpty() ? "ok" : String.join("; ", warnings()));
    }

    String detail() {
        StringBuilder s = new StringBuilder();
        s.append(String.format(Locale.ROOT, "%n--- RTP %s, %d picks: %,d rounds in %.0f s (%,.0f rounds/s)%n",
                rtpLabel, picks, rounds, seconds, rounds / Math.max(seconds, 1e-9)));
        s.append(String.format(Locale.ROOT, "%-28s %14s %14s%n", "", "VT", "theory"));
        s.append(row("RTP %", rtp * 100, th.rtp * 100));
        s.append(row("  paytable (no 8 Ball) %", baseRtp * 100, th.baseRtp * 100));
        s.append(row("  Fortune 8 Ball x8 extra %", ball8Rtp * 100, th.ball8Rtp * 100));
        s.append(row("win standard deviation", sd, th.sd));
        s.append(row("win hit rate %", hitRate * 100, th.hitRate * 100));
        s.append(row("Fortune 8 Ball rate %", ball8Rate * 100, th.ball8Rate * 100));
        s.append(row("winnings cap applied %", capRate * 100, th.capRate * 100));
        s.append(row("max win (x stake)", maxWinX, th.maxWinX));
        s.append(String.format(Locale.ROOT, "%-28s %14s%n", "RTP z / 99% CI",
                String.format(Locale.ROOT, "%.2f / +-%.5f %%", z, ci99 * 100)));

        s.append(String.format(Locale.ROOT, "%nhits   VT %%            theory %%       8 Ball hit (VT)   8 Ball miss (VT)%n"));
        for (int k = 0; k <= picks; k++) {
            s.append(String.format(Locale.ROOT, "%4d  %14.8f  %14.8f  %,16d  %,16d%n",
                    k, hitsDist[k] * 100, th.pHits[k] * 100, t.outcomes[k][1], t.outcomes[k][0]));
        }
        s.append(String.format(Locale.ROOT, "%nwin (x stake)        rounds          %%%n"));
        for (Map.Entry<Long, long[]> e : new TreeMap<>(t.winHistogram).entrySet()) {
            s.append(String.format(Locale.ROOT, "%12.2f  %,16d  %12.8f%n",
                    e.getKey() / (double) th.stakeCents, e.getValue()[0], e.getValue()[0] * 100.0 / rounds));
        }
        s.append(String.format(Locale.ROOT, "%nchi-square: hits %.2f (df %d, p %.4f) | ball frequency %.2f (df %d, p %.4f)"
                        + " | 20th ball %.2f (df %d, p %.4f)%n",
                hitsChi2, hitsDf, hitsP, ballChi2, pool - 1, ballP, lastBallChi2, pool - 1, lastBallP));
        s.append(String.format(Locale.ROOT, "engine checks: %d errors%s%n", t.checkErrors,
                t.checkErrors == 0 ? "" : ", first: " + t.firstCheckError));
        return s.toString();
    }

    private static String row(String name, double vt, double theory) {
        return String.format(Locale.ROOT, "%-28s %14.6f %14.6f%n", name, vt, theory);
    }

    static String csvHeader() {
        return "rtp_table,picks,rounds,stake,vt_rtp_pct,theory_rtp_pct,z,ci99_pct,vt_sd,theory_sd,"
                + "vt_hit_rate_pct,theory_hit_rate_pct,vt_8ball_rate_pct,theory_8ball_rate_pct,"
                + "vt_base_rtp_pct,theory_base_rtp_pct,vt_8ball_rtp_pct,theory_8ball_rtp_pct,"
                + "vt_cap_rate_pct,max_win_x,max_win_count,hits_chi2_p,ball_chi2_p,last_ball_chi2_p,check_errors,seconds";
    }

    String csvRow() {
        return String.format(Locale.ROOT,
                "%s,%d,%d,%.2f,%.6f,%.6f,%.3f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.8f,%.2f,%d,%.6f,%.6f,%.6f,%d,%.1f",
                rtpLabel, picks, rounds, th.stakeCents / 100.0, rtp * 100, th.rtp * 100, z, ci99 * 100, sd, th.sd,
                hitRate * 100, th.hitRate * 100, ball8Rate * 100, th.ball8Rate * 100,
                baseRtp * 100, th.baseRtp * 100, ball8Rtp * 100, th.ball8Rtp * 100,
                capRate * 100, maxWinX, maxWinCount, hitsP, ballP, lastBallP, t.checkErrors, seconds);
    }

    String json() {
        StringBuilder s = new StringBuilder("{");
        s.append(String.format(Locale.ROOT,
                "\"rtpTable\":\"%s\",\"picks\":%d,\"rounds\":%d,\"seconds\":%.1f,"
                        + "\"rtp\":%.10f,\"theoryRtp\":%.10f,\"z\":%.4f,\"ci99\":%.10f,"
                        + "\"sd\":%.8f,\"theorySd\":%.8f,\"hitRate\":%.10f,\"theoryHitRate\":%.10f,"
                        + "\"ball8Rate\":%.10f,\"theoryBall8Rate\":%.10f,\"baseRtp\":%.10f,\"theoryBaseRtp\":%.10f,"
                        + "\"ball8Rtp\":%.10f,\"theoryBall8Rtp\":%.10f,\"capRate\":%.12f,\"theoryCapRate\":%.12f,"
                        + "\"maxWinX\":%.2f,\"maxWinCount\":%d,\"theoryMaxWinX\":%.2f,"
                        + "\"hitsChi2\":%.4f,\"hitsDf\":%d,\"hitsP\":%.6f,"
                        + "\"ballChi2\":%.4f,\"ballP\":%.6f,\"lastBallChi2\":%.4f,\"lastBallP\":%.6f,"
                        + "\"checkErrors\":%d,\"firstCheckError\":%s,",
                rtpLabel, picks, rounds, seconds, rtp, th.rtp, z, ci99, sd, th.sd, hitRate, th.hitRate,
                ball8Rate, th.ball8Rate, baseRtp, th.baseRtp, ball8Rtp, th.ball8Rtp, capRate, th.capRate,
                maxWinX, maxWinCount, th.maxWinX, hitsChi2, hitsDf, hitsP, ballChi2, ballP, lastBallChi2, lastBallP,
                t.checkErrors, t.firstCheckError == null ? "null" : quote(t.firstCheckError)));
        s.append("\"outcomes\":[");
        for (int k = 0; k <= picks; k++) {
            if (k > 0) s.append(',');
            s.append(String.format(Locale.ROOT,
                    "{\"hits\":%d,\"theoryP\":%.12e,\"ball8Miss\":%d,\"ball8Hit\":%d,\"paidCentsMiss\":%d,\"paidCentsHit\":%d}",
                    k, th.pHits[k], t.outcomes[k][0], t.outcomes[k][1], t.paidByOutcome[k][0], t.paidByOutcome[k][1]));
        }
        s.append("],\"wins\":{");
        boolean first = true;
        for (Map.Entry<Long, long[]> e : new TreeMap<>(t.winHistogram).entrySet()) {
            if (!first) s.append(',');
            first = false;
            s.append(String.format(Locale.ROOT, "\"%.2f\":%d", e.getKey() / 100.0, e.getValue()[0]));
        }
        s.append("},\"ballCount\":").append(array(t.ballCount));
        s.append(",\"lastBallCount\":").append(array(t.lastBallCount));
        return s.append('}').toString();
    }

    private static String array(long[] a) {
        StringBuilder s = new StringBuilder("[");
        for (int i = 1; i < a.length; i++) {
            if (i > 1) s.append(',');
            s.append(a[i]);
        }
        return s.append(']').toString();
    }

    static String quote(String v) {
        return '"' + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + '"';
    }

    /** Upper-tail p of chi-square (Wilson-Hilferty), accurate to ~1e-3 for df >= 3. */
    static double chi2UpperP(double x, int df) {
        if (df <= 0) return Double.NaN;
        double v = 2.0 / (9.0 * df);
        double zz = (Math.cbrt(x / df) - (1 - v)) / Math.sqrt(v);
        return 0.5 * erfc(zz / Math.sqrt(2));
    }

    /** Complementary error function (Numerical Recipes erfcc, relative error < 1.2e-7). */
    static double erfc(double x) {
        double z = Math.abs(x);
        double t = 1 / (1 + 0.5 * z);
        double r = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418
                + t * (-0.18628806 + t * (0.27886807 + t * (-1.13520398 + t * (1.48851587
                + t * (-0.82215223 + t * 0.17087277)))))))));
        return x >= 0 ? r : 2 - r;
    }
}
