package kob;

import dto.Game;
import dto.Player;
import dto.PlayerStats;
import dto.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TeammateTest {

    private final Map<Game, List<Result>> games = new LinkedHashMap<>();

    /** An 8-player game where "Me" starts in tier 1 with {@code mates} and finishes at {@code finish}. */
    private void game(int finish, String... mates) {
        Game game = new Game(games.size() + 1, LocalDate.of(2026, 1, 1).plusDays(games.size()), 0, 0);
        List<String> names = new ArrayList<>(List.of("Me"));
        names.addAll(List.of(mates));
        while (names.size() < 8) names.add("filler " + game.getId() + "/" + names.size());
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Result r = new Result(game, new Player(names.get(i)), i == 0 ? finish : i + 1);
            r.setPlayerMasterScoreBeforeGame(BigDecimal.valueOf(90 - i));
            results.add(r);
        }
        games.put(game, results);
    }

    @Test
    @DisplayName("best and worst teammate go by rate, need enough shared games, and differ")
    void byRate() {
        for (int i = 0; i < 20; i++) game(i < 11 ? 1 : 6, "Often");          // 55% won, 45% moved down
        for (int i = 0; i < 10; i++) game(i < 9 ? 1 : 6, "Lucky");           // 90% won
        for (int i = 0; i < 10; i++) game(i < 2 ? 1 : 6, "Unlucky");         // 80% moved down
        for (int i = 0; i < 9; i++)  game(1, "Too few");
        PlayerStats me = new StatisticsComputer(new ArrayList<>(games.keySet()), games).compute().players.get(0);
        assertEquals("Me", me.player.getName());
        assertEquals("Lucky", me.bestTeammate.getName());
        assertEquals("Unlucky", me.worstTeammate.getName());
    }
}
