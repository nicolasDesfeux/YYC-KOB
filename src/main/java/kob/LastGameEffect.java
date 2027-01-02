package kob;

import dto.Game;
import dto.Player;
import dto.Result;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the most recent scored game did to the ranking, and nothing else.
 *
 * Standings are computed with and without that game, both on the day it was
 * played. Results that expired before or since therefore cancel out, and the
 * figures stay put until the next game.
 */
public final class LastGameEffect {

    /** Places gained (negative: lost) and change in score; {@code places} is null for a newcomer. */
    public record Move(Integer places, Double change) {}

    private LastGameEffect() {}

    /**
     * @param counted scored games in ID order, with each result's game score already set
     * @return player name to move, for everyone ranked right after the last game
     */
    public static Map<String, Move> compute(Map<Game, List<Result>> counted, KobConfig cfg) {
        List<Game> games = new ArrayList<>(counted.keySet());
        if (games.size() < 2) return Map.of();
        Game last = games.get(games.size() - 1);
        Game previous = games.get(games.size() - 2);

        Map<Player, List<Result>> with = new HashMap<>();
        Map<Player, List<Result>> without = new HashMap<>();
        counted.forEach((game, results) -> results.forEach(r -> {
            with.computeIfAbsent(r.getPlayer(), k -> new ArrayList<>()).add(r);
            if (!game.equals(last)) without.computeIfAbsent(r.getPlayer(), k -> new ArrayList<>()).add(r);
        }));

        Map<String, Double> after  = standings(with, last.getId(), last.getDate(), cfg);
        Map<String, Double> before = standings(without, previous.getId(), last.getDate(), cfg);

        Map<String, Move> moves = new HashMap<>();
        after.forEach((name, score) -> {
            Double old = before.get(name);
            moves.put(name, old == null ? new Move(null, null)
                    : new Move(rank(before, old) - rank(after, score), score - old));
        });
        return moves;
    }

    private static Map<String, Double> standings(Map<Player, List<Result>> history, long gameId,
                                                 LocalDate date, KobConfig cfg) {
        Map<String, Double> scores = new HashMap<>();
        history.forEach((player, results) -> {
            if (ScoringEngine.hasQualifyingResults(results, gameId, date, cfg))
                scores.put(player.getName(), ScoringEngine.masterScore(results, gameId, date, cfg));
        });
        return scores;
    }

    /** Players level to two decimals share a rank, as they do in the ranking table. */
    private static int rank(Map<String, Double> scores, double score) {
        long own = Math.round(score * 100);
        return 1 + (int) scores.values().stream().filter(s -> Math.round(s * 100) > own).count();
    }
}
