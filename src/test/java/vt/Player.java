package vt;

import com.pixiu.fortune8keno.fortune8keno.config.GameConfigService;
import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.config.rtp.GameMathConfigCommon;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequest;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequestCommandData;
import com.pixiu.fortune8keno.fortune8keno.play.Command;
import com.pixiu.fortune8keno.fortune8keno.play.basegame.BaseCommand;
import com.pixiu.fortune8keno.fortune8keno.play.basegame.BaseGame;
import com.pixiu.fortune8keno.fortune8keno.play.spin.SpinGame;
import com.pixiu.fortune8keno.fortune8keno.results.CommandResult;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import com.pixiu.fortune8keno.fortune8keno.service.GamePlayService;
import com.pixiu.fortune8keno.fortune8keno.service.RngClient;
import com.pixiu.fortune8keno.fortune8keno.spin.SpinGameResponseMapper;
import org.springframework.boot.info.GitProperties;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Plays rounds through the production engine, start then collect, exactly as iRGS calls it:
 * GamePlayService -> Command -> BaseCommand -> BaseGame -> SpinGame -> RngClient.
 * Only the RNG transport is replaced (SimRestTemplate). One Player per chunk, one thread each.
 */
final class Player {

    private final GamePlayService service;
    private final GameEngineProperties properties;
    private final SplittableRandom pickRandom;
    private final int[] scratch;

    Player(SplittableRandom random) {
        this.properties = new GameEngineProperties();
        this.pickRandom = random.split();
        RngClient rngClient = new RngClient(new SimRestTemplate(random.split()), properties);
        SpinGame spinGame = new SpinGame(rngClient, properties);
        Command command = new Command(new BaseCommand(new SpinGameResponseMapper(), new BaseGame(spinGame)));
        this.service = new GamePlayService(configService(), command);
        this.scratch = new int[properties.getPoolSize()];
    }

    static GameConfigService configService() {
        return new GameConfigService("vt", new GitProperties(new Properties()), new GameMathConfigCommon());
    }

    Tally play(Theory theory, BigDecimal rtpVariant, BigDecimal stake, long rounds) {
        int picks = theory.picks;
        int pool = properties.getPoolSize();
        int draw = properties.getDrawCount();
        Tally t = new Tally(picks, pool);

        for (long i = 0; i < rounds; i++) {
            Set<Integer> selected = randomPicks(picks, pool);

            PlayRequestCommandData startCommand = new PlayRequestCommandData();
            startCommand.setAction("start");
            startCommand.setStakeAmount(stake);
            startCommand.setSelectedNumbers(selected);
            SpinResult start = service.play(
                    new PlayRequest().setStakeAmount(stake).setCommand(startCommand), rtpVariant);
            failOnError("start", start);

            PlayRequestCommandData collectCommand = new PlayRequestCommandData();
            collectCommand.setAction("collect");
            SpinResult collect = service.play(
                    new PlayRequest().setStakeAmount(stake).setState(start.getState()).setCommand(collectCommand),
                    rtpVariant);
            failOnError("collect", collect);

            CommandResult r = start.getResult();
            List<Integer> drawn = r.getDrawnNumbers();

            // Independent checks of what the engine reports.
            if (drawn == null || drawn.size() != draw || new HashSet<>(drawn).size() != draw) {
                t.checkError("drawn numbers are not " + draw + " unique balls: " + drawn);
                t.rounds++;
                continue;
            }
            int last = drawn.get(draw - 1);
            int hits = 0;
            for (int ball : drawn) {
                if (ball < 1 || ball > pool) {
                    t.checkError("ball out of range: " + drawn);
                }
                if (selected.contains(ball)) hits++;
            }
            int b8 = selected.contains(last) ? 1 : 0;
            long pending = Theory.cents(r.getPendingCashWin());
            long paid = Theory.cents(collect.getPrizeAmount());
            boolean capApplied = Boolean.TRUE.equals(r.getWinningsCapApplied());

            if (r.getLastNumber() == null || r.getLastNumber() != last) {
                t.checkError("lastNumber " + r.getLastNumber() + " is not the 20th ball " + last);
            }
            if (r.getHits() == null || r.getHits() != hits) {
                t.checkError("hits " + r.getHits() + ", counted " + hits);
            }
            if (r.getMultiplier() == null || r.getMultiplier() != (b8 == 1 ? 8 : 1)) {
                t.checkError("multiplier " + r.getMultiplier() + " with 8 Ball " + (b8 == 1 ? "hit" : "missed"));
            }
            if (pending != theory.winCents[hits][b8]) {
                t.checkError("pendingCashWin " + r.getPendingCashWin() + " for " + hits + " hits, 8 Ball " + b8
                        + ", expected " + theory.winCents[hits][b8] + " cents");
            }
            if (capApplied != theory.capped[hits][b8]) {
                t.checkError("winningsCapApplied " + capApplied + " for " + hits + " hits, 8 Ball " + b8);
            }
            if (start.getPrizeAmount().signum() != 0 || start.isRoundDone()) {
                t.checkError("start settled " + start.getPrizeAmount() + ", isRoundComplete " + start.isRoundDone());
            }
            if (paid != pending || !collect.isRoundDone()) {
                t.checkError("collect paid " + collect.getPrizeAmount() + " for pendingCashWin "
                        + r.getPendingCashWin() + ", isRoundComplete " + collect.isRoundDone());
            }

            t.rounds++;
            t.outcomes[hits][b8]++;
            t.paidByOutcome[hits][b8] += paid;
            t.paidCents += paid;
            if (paid > 0) t.winningRounds++;
            if (b8 == 1) t.ball8Rounds++;
            if (capApplied) t.cappedRounds++;
            if (paid > t.maxPaidCents) t.maxPaidCents = paid;
            t.addWin(paid);
            for (int ball : drawn) t.ballCount[ball]++;
            t.lastBallCount[last]++;
        }
        return t;
    }

    /** n distinct numbers from 1..pool (partial Fisher-Yates). */
    private Set<Integer> randomPicks(int n, int pool) {
        for (int i = 0; i < pool; i++) scratch[i] = i + 1;
        Set<Integer> picks = new HashSet<>(n * 2);
        for (int i = 0; i < n; i++) {
            int j = i + pickRandom.nextInt(pool - i);
            int tmp = scratch[i];
            scratch[i] = scratch[j];
            scratch[j] = tmp;
            picks.add(scratch[i]);
        }
        return picks;
    }

    private static void failOnError(String action, SpinResult result) {
        if (result.getError() != null) {
            throw new IllegalStateException(action + " failed: " + result.getError().getCode()
                    + " " + result.getError().getMessage());
        }
    }
}
