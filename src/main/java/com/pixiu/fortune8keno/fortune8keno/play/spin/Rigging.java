package com.pixiu.fortune8keno.fortune8keno.play.spin;

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;
import com.pixiu.fortune8keno.fortune8keno.dto.play.Context;

import java.security.SecureRandom;
import java.util.*;

/**
 * Forced outcomes for testing (force tools / SG rigging). Never active in production builds.
 *
 * Where: context.rigging (Integration API 2.1.3) or command.extraParameters.rigging.
 * What:  a scenario name, e.g. "fortune8_ball", or a JSON object:
 *          {"scenario": "max_win"}
 *          {"hits": 4, "fortune8Ball": true}
 *          {"drawn": [20 numbers in draw order]}   (the 20th is the Fortune 8 Ball)
 *
 * Scenarios are resolved for the player's pick count, so each works with 2-10 picks.
 */
public final class Rigging {

    public static final Map<String, String> SCENARIOS = new LinkedHashMap<>();
    static {
        SCENARIOS.put("no_win", "0 hits, Fortune 8 Ball misses");
        SCENARIOS.put("min_win", "smallest winning hit count, Fortune 8 Ball misses");
        SCENARIOS.put("fortune8_ball", "smallest winning hit count, Fortune 8 Ball hits (x8)");
        SCENARIOS.put("fortune8_ball_no_win", "Fortune 8 Ball hits, but the hit count pays 0");
        SCENARIOS.put("max_hits", "all picks hit, Fortune 8 Ball misses");
        SCENARIOS.put("max_win", "all picks hit, Fortune 8 Ball hits (x8)");
        SCENARIOS.put("win_cap", "all picks hit with the Fortune 8 Ball, capped at 250,000 (7-10 picks, stake high enough to pass the cap)");
    }

    private static final Set<String> JSON_FIELDS = Set.of("scenario", "hits", "fortune8Ball", "lastBallHit", "drawn");
    private static final Random RANDOM = new SecureRandom();

    /** Resolved forced outcome. Either {@code drawn} is set, or {@code hits} (+ optional fortune8Ball). */
    public record Force(String label, Integer hits, Boolean fortune8Ball, List<Integer> drawn, boolean requireCap) {
    }

    public static class RiggingException extends RuntimeException {
        private final String code;

        public RiggingException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    private Rigging() {
    }

    /** Raw rigging from context.rigging, else command.extraParameters.rigging. Null when absent. */
    public static Object extract(Context context, Object extraParameters) {
        if (context != null && !isEmpty(context.getRigging())) {
            return context.getRigging();
        }
        Object extra = extraParameters;
        if (extra instanceof String text && text.trim().startsWith("{")) {
            try {
                extra = toJava(Json.parse(text));
            } catch (RuntimeException e) {
                return null; // not JSON: extraParameters is free-form and not ours to reject
            }
        }
        if (extra instanceof Map<?, ?> map) {
            Object rigging = map.get("rigging");
            return isEmpty(rigging) ? null : rigging;
        }
        return null;
    }

    /** Turns the raw rigging value into a Force for this pick set and paytable. */
    public static Force resolve(Object raw, Set<Integer> picks, KenoPayout payTable, int poolSize, int drawCount) {
        Object value = raw;
        if (value instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.startsWith("{")) {
                try {
                    value = toJava(Json.parse(trimmed));
                } catch (RuntimeException e) {
                    throw new RiggingException("BAD_RIGGING", "rigging is not valid JSON");
                }
            } else {
                return scenario(trimmed, picks.size(), payTable);
            }
        }
        if (!(value instanceof Map<?, ?> map)) {
            throw new RiggingException("BAD_RIGGING", "rigging must be a scenario name or a JSON object");
        }

        Set<String> unknown = new TreeSet<>();
        for (Object key : map.keySet()) {
            if (!JSON_FIELDS.contains(String.valueOf(key))) {
                unknown.add(String.valueOf(key));
            }
        }
        if (!unknown.isEmpty()) {
            throw new RiggingException("BAD_RIGGING", "unknown rigging fields " + unknown
                    + "; use scenario, hits, fortune8Ball or drawn");
        }

        if (map.get("scenario") != null) {
            return scenario(String.valueOf(map.get("scenario")), picks.size(), payTable);
        }
        if (map.get("drawn") != null) {
            return new Force("drawn", null, null, drawnList(map.get("drawn"), poolSize, drawCount), false);
        }

        Integer hits = intOrNull(map.get("hits"), "hits");
        Object ball = map.get("fortune8Ball") != null ? map.get("fortune8Ball") : map.get("lastBallHit");
        Boolean fortune8Ball = boolOrNull(ball);
        if (hits == null) {
            throw new RiggingException("BAD_RIGGING", "rigging needs scenario, hits or drawn");
        }
        check(hits, fortune8Ball, picks.size());
        return new Force("hits=" + hits + (fortune8Ball == null ? "" : ",fortune8Ball=" + fortune8Ball),
                hits, fortune8Ball, null, false);
    }

    static Force scenario(String name, int picks, KenoPayout payTable) {
        Force force = switch (name) {
            case "no_win" -> new Force(name, 0, false, null, false);
            case "min_win" -> new Force(name, minWinningHits(picks, payTable), false, null, false);
            case "fortune8_ball" -> new Force(name, minWinningHits(picks, payTable), true, null, false);
            case "fortune8_ball_no_win" -> new Force(name, minNonWinningHitAtLeastOne(picks, payTable), true, null, false);
            case "max_hits" -> new Force(name, picks, false, null, false);
            case "max_win" -> new Force(name, picks, true, null, false);
            case "win_cap" -> new Force(name, picks, true, null, true);
            default -> throw new RiggingException("BAD_RIGGING",
                    "unknown rigging scenario '" + name + "'; available: " + SCENARIOS.keySet());
        };
        check(force.hits(), force.fortune8Ball(), picks);
        return force;
    }

    /**
     * 20 unique balls in draw order matching the Force. Which picks hit and the order are random
     * (test environments only, the outcome itself is fixed by the Force).
     */
    public static List<Integer> draw(Force force, Set<Integer> picks, int poolSize, int drawCount) {
        if (force.drawn() != null) {
            return force.drawn();
        }
        int hits = force.hits();

        List<Integer> pickList = new ArrayList<>(picks);
        Collections.shuffle(pickList, RANDOM);
        List<Integer> hitBalls = new ArrayList<>(pickList.subList(0, hits));

        List<Integer> others = new ArrayList<>();
        for (int n = 1; n <= poolSize; n++) {
            if (!picks.contains(n)) {
                others.add(n);
            }
        }
        Collections.shuffle(others, RANDOM);
        List<Integer> missBalls = new ArrayList<>(others.subList(0, drawCount - hits));

        Integer last = null;
        if (Boolean.TRUE.equals(force.fortune8Ball())) {
            last = hitBalls.remove(hitBalls.size() - 1);
        } else if (Boolean.FALSE.equals(force.fortune8Ball())) {
            last = missBalls.remove(missBalls.size() - 1);
        }

        List<Integer> drawn = new ArrayList<>(hitBalls);
        drawn.addAll(missBalls);
        Collections.shuffle(drawn, RANDOM);
        if (last != null) {
            drawn.add(last);
        }
        return drawn;
    }

    private static void check(int hits, Boolean fortune8Ball, int picks) {
        if (hits < 0 || hits > picks) {
            throw new RiggingException("BAD_RIGGING", "hits must be between 0 and " + picks + " for " + picks + " picks");
        }
        if (Boolean.TRUE.equals(fortune8Ball) && hits == 0) {
            throw new RiggingException("BAD_RIGGING", "the Fortune 8 Ball can only hit with at least 1 hit");
        }
    }

    private static int minWinningHits(int picks, KenoPayout payTable) {
        for (int h = 1; h <= picks; h++) {
            Double m = payTable.getPayoutTable().get(h);
            if (m != null && m > 0) {
                return h;
            }
        }
        throw new RiggingException("BAD_RIGGING", "no winning hit count for " + picks + " picks");
    }

    private static int minNonWinningHitAtLeastOne(int picks, KenoPayout payTable) {
        for (int h = 1; h <= picks; h++) {
            Double m = payTable.getPayoutTable().get(h);
            if (m == null || m == 0) {
                return h;
            }
        }
        throw new RiggingException("BAD_RIGGING", "every hit count pays with " + picks + " picks");
    }

    private static List<Integer> drawnList(Object value, int poolSize, int drawCount) {
        if (!(value instanceof List<?> list)) {
            throw new RiggingException("BAD_RIGGING", "drawn must be a list of " + drawCount + " numbers");
        }
        List<Integer> drawn = new ArrayList<>();
        for (Object o : list) {
            Integer n = intOrNull(o, "drawn");
            if (n == null || n < 1 || n > poolSize) {
                throw new RiggingException("BAD_RIGGING", "drawn numbers must be between 1 and " + poolSize);
            }
            drawn.add(n);
        }
        if (drawn.size() != drawCount || new HashSet<>(drawn).size() != drawCount) {
            throw new RiggingException("BAD_RIGGING", "drawn must be " + drawCount + " unique numbers");
        }
        return drawn;
    }

    private static Integer intOrNull(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
            return n.intValue();
        }
        if (value instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                // falls through to the error below
            }
        }
        throw new RiggingException("BAD_RIGGING", field + " must be a whole number");
    }

    private static Boolean boolOrNull(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s && (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(s);
        }
        throw new RiggingException("BAD_RIGGING", "fortune8Ball must be true or false");
    }

    private static boolean isEmpty(Object value) {
        return value == null || (value instanceof String s && s.isBlank())
                || (value instanceof Map<?, ?> m && m.isEmpty());
    }

    private static Object toJava(JsonValue v) {
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (JsonObject.Member m : v.asObject()) {
                map.put(m.getName(), toJava(m.getValue()));
            }
            return map;
        }
        if (v.isArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonValue item : v.asArray()) {
                list.add(toJava(item));
            }
            return list;
        }
        if (v.isBoolean()) {
            return v.asBoolean();
        }
        if (v.isNumber()) {
            return v.asDouble();
        }
        return v.asString();
    }
}
