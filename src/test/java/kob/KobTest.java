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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class KobTest {

    private static List<Result> results(Game game, int n) {
        List<Result> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) out.add(new Result(game, new Player("P" + i), i));
        return out;
    }

    @Test
    @DisplayName("an 8-player game is left out of scoring but stays in the full list")
    void smallGamesAreNotCounted() {
        Game small = new Game(1, LocalDate.of(2026, 1, 1), 0, 0);
        Game full  = new Game(2, LocalDate.of(2026, 1, 8), 0, 0);
        Map<Game, List<Result>> all = new LinkedHashMap<>();
        all.put(small, results(small, 8));
        all.put(full, results(full, 9));
        assertEquals(Set.of(full), KOB.countedOnly(all).keySet());
        assertEquals(2, all.size());
    }

    @Test
    @DisplayName("a mistyped command is refused rather than run live")
    void rejectsUnknownCommands() {
        assertNotNull(KOB.parseCommand(List.of()));
        assertNotNull(KOB.parseCommand(List.of("--as-of", "2026-01-01")));
        assertNotNull(KOB.parseCommand(List.of("--migrate-sheet8", "--apply")));
        assertNull(KOB.parseCommand(List.of("--as-of")));
        assertNull(KOB.parseCommand(List.of("--as-of", "yesterday")));
        assertNull(KOB.parseCommand(List.of("--comapre")));
        assertNull(KOB.parseCommand(List.of("--migrate-sheet8", "--aply")));
    }

    @Test
    @DisplayName("imported scores win over saved ones, which fill the gaps")
    void importedScoresWin() {
        Map<Long, Map<String, Double>> imported = Map.of(300L, Map.of("A", 61.0));
        Map<Long, Map<String, Double>> saved = Map.of(300L, Map.of("A", 40.0, "B", 45.0), 446L, Map.of("A", 50.0));
        assertEquals(Map.of(300L, Map.of("A", 61.0, "B", 45.0), 446L, Map.of("A", 50.0)),
                KOB.withPriority(imported, saved));
        assertEquals(imported, KOB.withPriority(imported, Map.of()), "still there after clearing the cache");
    }
}
