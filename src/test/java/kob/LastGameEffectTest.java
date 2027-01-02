package kob;

import dto.Game;
import dto.Player;
import dto.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Effect of the last game")
class LastGameEffectTest {

    private final Map<Game, List<Result>> games = new LinkedHashMap<>();

    private void game(long id, LocalDate date, Map<String, Double> scores) {
        Game game = new Game(id, date, 0, 0);
        List<Result> results = new ArrayList<>();
        scores.forEach((name, score) -> {
            Result r = new Result(game, new Player(name), 1);
            r.setScore(score);
            results.add(r);
        });
        games.put(game, results);
    }

    private LastGameEffect.Move move(String name) {
        return LastGameEffect.compute(games, KobConfig.defaults()).get(name);
    }

    @Test
    @DisplayName("places and change come from the last game")
    void lastGameMoves() {
        game(1, LocalDate.of(2026, 1, 1), Map.of("A", 70.0, "B", 60.0, "C", 50.0));
        game(2, LocalDate.of(2026, 1, 8), Map.of("B", 90.0, "New", 40.0));
        assertEquals(new LastGameEffect.Move(1, 15.0), move("B"));
        assertEquals(new LastGameEffect.Move(-1, 0.0), move("A"));
        assertEquals(new LastGameEffect.Move(0, 0.0), move("C"));
        assertEquals(new LastGameEffect.Move(null, null), move("New"));
    }

    @Test
    @DisplayName("a player or result expiring between the two games moves nobody")
    void expiryIsNotAnEffect() {
        game(1, LocalDate.of(2025, 1, 5), Map.of("Gone", 99.0, "A", 20.0));
        game(2, LocalDate.of(2026, 1, 1), Map.of("A", 70.0, "B", 60.0));
        game(3, LocalDate.of(2026, 1, 8), Map.of("B", 60.0));
        assertEquals(new LastGameEffect.Move(0, 0.0), move("A"));
        assertEquals(new LastGameEffect.Move(0, 0.0), move("B"));
        assertNull(move("Gone"));
    }

    @Test
    void needsTwoGames() {
        game(1, LocalDate.of(2026, 1, 1), Map.of("A", 70.0));
        assertNull(move("A"));
    }
}
