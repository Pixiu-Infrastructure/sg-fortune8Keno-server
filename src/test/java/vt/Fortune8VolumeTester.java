package vt;

import com.pixiu.fortune8keno.fortune8keno.config.GameConfiguration;
import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.play.spin.KenoPayout;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fortune 8 Keno volume tester (VT).
 *
 * Plays the production engine (start -> collect) for every paytable x pick level, compares
 * each with the exact theory and writes a report (txt), the full data (json) and a summary (csv).
 *
 *   java -cp ... vt.Fortune8VolumeTester --rtp 86,89,92 --picks 2-10 --rounds 1000000000
 *
 * Options (defaults in brackets):
 *   --rtp      paytables, e.g. 92 or 86,89,92                     [86,89,92]
 *   --picks    pick levels, e.g. 10, 2-10 or 3,6,8                  [2-10]
 *   --rounds   rounds per paytable and pick level                   [1000000]
 *   --stake    stake per round                                      [1.00]
 *   --seed     master seed; same seed, rounds and chunk give the same
 *              result on any machine and any --threads             [20261204]
 *   --threads  worker threads                                       [CPU count]
 *   --chunk    rounds per chunk (unit of work and of seeding)       [10000000]
 *   --out      output directory                                     [target/vt]
 *   --commit   engine commit for the report                         [unknown]
 *
 * Exit code 1 if any job fails: an engine check error, |z| of the RTP above 4, or a
 * distribution test (hits, ball frequency, 20th ball) with p below 1e-6.
 */
public final class Fortune8VolumeTester {

    public static void main(String[] args) throws Exception {
        Options o = Options.parse(args);
        GameEngineProperties properties = new GameEngineProperties();

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String stamp = now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path out = Path.of(o.out);
        Files.createDirectories(out);

        StringBuilder header = new StringBuilder();
        header.append("Fortune 8 Keno - volume test\n");
        header.append(String.format(Locale.ROOT,
                "date (UTC): %s%nengine commit: %s%nstake: %s | rounds per paytable and pick level: %,d%n"
                        + "seed: %d | chunk: %,d | threads: %d | java %s%n",
                now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME), o.commit, o.stake.toPlainString(), o.rounds,
                o.seed, o.chunk, o.threads, System.getProperty("java.version")));
        header.append("path: GamePlayService -> SpinGame -> RngClient (production), start then collect;\n"
                + "      SG's RNG answered in-process by a seeded SplittableRandom (same request/response as /irgs/rng)\n");
        System.out.print(header);
        System.out.println();
        System.out.println(Summary.tableHeader());

        List<Summary> results = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(o.threads);
        long t0 = System.nanoTime();
        try {
            for (String rtpLabel : o.rtps) {
                BigDecimal variant = new BigDecimal(rtpLabel);
                GameConfiguration config = Player.configService().getConfig(variant);
                BigDecimal configured = new BigDecimal(config.getGameMathConfigSeparate().getTheoreticalRtp());
                BigDecimal asked = variant.compareTo(BigDecimal.ONE) > 0 ? variant : variant.movePointRight(2);
                if (configured.compareTo(asked) != 0) {
                    throw new IllegalArgumentException("no paytable for RTP " + rtpLabel
                            + " (the engine would fall back to " + configured + ")");
                }
                for (int picks : o.picks) {
                    KenoPayout payout = config.getGameMathConfigSeparate().getKenoPayouts().get(picks);
                    if (payout == null) {
                        throw new IllegalArgumentException("no paytable for " + picks + " picks");
                    }
                    Theory theory = new Theory(payout.getPayoutTable(), picks, o.stake, config.getMaxWin(),
                            properties.getPoolSize(), properties.getDrawCount());
                    Summary s = runJob(pool, o, rtpLabel, variant, theory);
                    results.add(s);
                    System.out.println(s.tableRow());
                }
            }
        } finally {
            pool.shutdownNow();
        }
        double totalSeconds = (System.nanoTime() - t0) / 1e9;

        boolean failed = results.stream().anyMatch(Summary::failed);
        StringBuilder txt = new StringBuilder(header).append('\n').append(Summary.tableHeader()).append('\n');
        results.forEach(s -> txt.append(s.tableRow()).append('\n'));
        txt.append('\n');
        StringBuilder tablesJson = new StringBuilder();
        for (String rtpLabel : o.rtps) {
            List<Summary> jobs = results.stream().filter(s -> s.rtpLabel.equals(rtpLabel)).toList();
            if (jobs.isEmpty()) continue;
            String line = tableLine(rtpLabel, jobs, false);
            txt.append(line).append('\n');
            System.out.println(line);
            if (tablesJson.length() > 0) tablesJson.append(',');
            tablesJson.append(tableLine(rtpLabel, jobs, true));
        }
        long within = results.stream().filter(Summary::within01).count();
        String dan = String.format(Locale.ROOT, "RTP within +-0.1 pp of theory: %d of %d pick levels", within, results.size());
        txt.append(dan).append('\n');
        System.out.println(dan);
        txt.append(String.format(Locale.ROOT, "%ntotal: %.0f s | result: %s%n", totalSeconds, failed ? "FAIL" : "PASS"));
        txt.append("\nz: (VT RTP - theory) / (theory sd / sqrt(rounds)); |z| > 3 is flagged, |z| > 4 fails.\n"
                + "chi-square tests: hit distribution vs hypergeometric, every ball drawn equally often, every ball\n"
                + "equally often the 20th ball; p < 0.001 is flagged, p < 1e-6 fails.\n"
                + "hit 1/x: one winning round in x. 8B: Fortune 8 Ball (20th ball is one of the picks), x8 on the win.\n"
                + "8B RTP %: RTP added by the x8 (paid win minus the paytable win for the same hits).\n");
        results.forEach(s -> txt.append(s.detail()));

        StringBuilder csv = new StringBuilder(Summary.csvHeader()).append('\n');
        results.forEach(s -> csv.append(s.csvRow()).append('\n'));

        StringBuilder json = new StringBuilder();
        json.append(String.format(Locale.ROOT,
                "{\"game\":\"Fortune 8 Keno\",\"date\":\"%s\",\"commit\":%s,\"stake\":%s,\"roundsPerJob\":%d,"
                        + "\"seed\":%d,\"chunk\":%d,\"threads\":%d,\"seconds\":%.1f,\"result\":\"%s\",\"tables\":[%s],\"jobs\":[",
                now.format(DateTimeFormatter.ISO_INSTANT), Summary.quote(o.commit), o.stake.toPlainString(),
                o.rounds, o.seed, o.chunk, o.threads, totalSeconds, failed ? "FAIL" : "PASS", tablesJson));
        for (int i = 0; i < results.size(); i++) {
            if (i > 0) json.append(',');
            json.append(results.get(i).json());
        }
        json.append("]}\n");

        String base = "f8k-vt-" + stamp;
        Files.writeString(out.resolve(base + ".txt"), txt);
        Files.writeString(out.resolve(base + ".csv"), csv);
        Files.writeString(out.resolve(base + ".json"), json);

        System.out.printf(Locale.ROOT, "%ntotal: %.0f s | result: %s%nreport: %s.{txt,csv,json}%n",
                totalSeconds, failed ? "FAIL" : "PASS", out.resolve(base));
        System.exit(failed ? 1 : 0);
    }

    static Summary runJob(ExecutorService pool, Options o, String rtpLabel, BigDecimal variant, Theory theory)
            throws InterruptedException {
        long jobStart = System.nanoTime();
        // At least 64 chunks per job (parallel on up to 64 threads), never depending on --threads:
        // the chunks and their random streams are the same on any machine.
        long chunk = Math.max(1, Math.min(o.chunk, (o.rounds + 63) / 64));
        int chunks = (int) ((o.rounds + chunk - 1) / chunk);

        // Each chunk gets its own stream, split in a fixed order from a root that depends only on
        // the seed, the paytable and the pick level: the run is reproducible whatever --threads is.
        SplittableRandom root = new SplittableRandom(o.seed * 1_000_003L + rtpLabel.hashCode() * 31L + theory.picks);
        CompletionService<ChunkResult> done = new ExecutorCompletionService<>(pool);
        long remaining = o.rounds;
        for (int c = 0; c < chunks; c++) {
            long n = Math.min(chunk, remaining);
            remaining -= n;
            SplittableRandom random = root.split();
            int index = c;
            done.submit(() -> new ChunkResult(index, new Player(random).play(theory, variant, o.stake, n)));
        }

        Tally total = new Tally(theory.picks, theory.pool);
        long[] chunkRounds = new long[chunks];
        long[] chunkPaid = new long[chunks];
        int step = Math.max(1, chunks / 10);
        for (int c = 1; c <= chunks; c++) {
            try {
                ChunkResult r = done.take().get();
                chunkRounds[r.index()] = r.tally().rounds;
                chunkPaid[r.index()] = r.tally().paidCents;
                total.merge(r.tally());
            } catch (ExecutionException e) {
                throw new IllegalStateException("RTP " + rtpLabel + ", " + theory.picks + " picks failed", e.getCause());
            }
            if (chunks >= 10 && c % step == 0 && c < chunks) {
                double s = (System.nanoTime() - jobStart) / 1e9;
                System.err.printf(Locale.ROOT, "  rtp %s pick %d: %,d / %,d rounds, %,.0f rounds/s%n",
                        rtpLabel, theory.picks, total.rounds, o.rounds, total.rounds / s);
            }
        }

        // RTP convergence: the run cut into (up to) 10 segments, in chunk order.
        int segments = Math.min(SEGMENTS, chunks);
        long[] segmentRounds = new long[segments];
        long[] segmentPaid = new long[segments];
        for (int c = 0; c < chunks; c++) {
            int seg = (int) ((long) c * segments / chunks);
            segmentRounds[seg] += chunkRounds[c];
            segmentPaid[seg] += chunkPaid[c];
        }
        return new Summary(rtpLabel, theory, total, (System.nanoTime() - jobStart) / 1e9, segmentRounds, segmentPaid);
    }

    static final int SEGMENTS = 10;

    record ChunkResult(int index, Tally tally) {
    }

    /** One paytable over all its pick levels, each pick level weighted by its rounds. */
    static String tableLine(String rtpLabel, List<Summary> jobs, boolean json) {
        long rounds = 0, paid = 0, stake = 0;
        double theory = 0;
        for (Summary s : jobs) {
            rounds += s.rounds;
            paid += s.t.paidCents;
            stake = s.th.stakeCents;
            theory += s.th.rtp * s.rounds;
        }
        double rtp = paid / (rounds * (double) stake);
        theory /= rounds;
        if (json) {
            return String.format(Locale.ROOT,
                    "{\"rtpTable\":\"%s\",\"picks\":%d,\"rounds\":%d,\"rtp\":%.10f,\"theoryRtp\":%.10f,\"diffPp\":%.6f}",
                    rtpLabel, jobs.size(), rounds, rtp, theory, (rtp - theory) * 100);
        }
        return String.format(Locale.ROOT, "%4s  all %d pick levels, %,d rounds: VT RTP %.5f %%, theory %.5f %%, diff %+.5f pp",
                rtpLabel, jobs.size(), rounds, rtp * 100, theory * 100, (rtp - theory) * 100);
    }

    static final class Options {
        List<String> rtps = List.of("86", "89", "92");
        List<Integer> picks = range("2-10");
        long rounds = 1_000_000;
        BigDecimal stake = new BigDecimal("1.00");
        long seed = 20261204L;
        int threads = Runtime.getRuntime().availableProcessors();
        long chunk = 10_000_000;
        String out = "target/vt";
        String commit = "unknown";

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                String key = args[i];
                if (i + 1 >= args.length) throw new IllegalArgumentException("missing value for " + key);
                String v = args[++i];
                switch (key) {
                    case "--rtp" -> o.rtps = List.of(v.split(","));
                    case "--picks" -> o.picks = range(v);
                    case "--rounds" -> o.rounds = Long.parseLong(v.replace("_", ""));
                    case "--stake" -> o.stake = new BigDecimal(v);
                    case "--seed" -> o.seed = Long.parseLong(v);
                    case "--threads" -> o.threads = Integer.parseInt(v);
                    case "--chunk" -> o.chunk = Long.parseLong(v.replace("_", ""));
                    case "--out" -> o.out = v;
                    case "--commit" -> o.commit = v;
                    default -> throw new IllegalArgumentException("unknown option " + key);
                }
            }
            if (o.rounds < 1 || o.threads < 1 || o.chunk < 1 || o.stake.signum() <= 0) {
                throw new IllegalArgumentException("rounds, threads, chunk and stake must be positive");
            }
            return o;
        }

        static List<Integer> range(String v) {
            List<Integer> r = new ArrayList<>();
            for (String part : v.split(",")) {
                if (part.contains("-")) {
                    String[] ab = part.split("-");
                    for (int p = Integer.parseInt(ab[0].trim()); p <= Integer.parseInt(ab[1].trim()); p++) r.add(p);
                } else {
                    r.add(Integer.parseInt(part.trim()));
                }
            }
            return r;
        }
    }
}
