package dao.daoGSheet;

import dto.Game;
import dto.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Loading results")
class ResultLoadingTest {

    @SafeVarargs
    private static Map<Long, String> winners(List<Object>... rows) {
        FakeSheet s = new FakeSheet();
        s.results.add(FakeSheet.header(12));
        s.results.addAll(List.of(rows));
        GameDaoGSheet games = new GameDaoGSheet(s);
        ResultDaoGSheet results = new ResultDaoGSheet(s, games, new PlayerDaoGSheet(s));
        List<Game> all = games.getAllGames();
        all.sort(Comparator.comparing(Game::getId)); // sorting must not affect matching
        Map<Long, String> winners = new TreeMap<>();
        for (Game g : all)
            for (Result r : results.getAllResultsFromGame(g))
                if (r.getResult() == 1) winners.put(g.getId(), r.getPlayer().getName());
        return winners;
    }

    @Test
    @DisplayName("a game backfilled at the bottom keeps its own results")
    void outOfOrderRows() {
        assertEquals(Map.of(101L, "P1", 102L, "P2", 103L, "P3"), winners(
                FakeSheet.game(101, "2026-01-01", 1, 12),
                FakeSheet.game(103, "2026-01-15", 3, 12),
                FakeSheet.game(102, "2026-01-08", 2, 12)));
    }

    @Test
    @DisplayName("an undated row is skipped without shifting later games")
    void undatedRow() {
        assertEquals(Map.of(101L, "P1", 103L, "P3"), winners(
                FakeSheet.game(101, "2026-01-01", 1, 12),
                FakeSheet.game(102, "", 2, 12),
                FakeSheet.game(103, "2026-01-15", 3, 12)));
    }

    @Test
    @DisplayName("a repeated game ID uses the first row only")
    void duplicateRow() {
        assertEquals(Map.of(101L, "P1"), winners(
                FakeSheet.game(101, "2026-01-01", 1, 12),
                FakeSheet.game(101, "2026-01-01", 2, 12)));
    }

    @Test
    @DisplayName("8-player games load, so they can be shown")
    void smallGameLoads() {
        assertEquals(Map.of(101L, "P1"), winners(FakeSheet.game(101, "2026-01-01", 1, 8)));
    }

    @Test
    @DisplayName("a failed cache read stops the run instead of looking like an empty cache")
    void failedReadPropagates() {
        GSheetConnector broken = new GSheetConnector("x") {
            @Override public List<List<Object>> readRange(String range) {
                throw new UncheckedIOException(new IOException("offline"));
            }
        };
        assertThrows(UncheckedIOException.class, () -> new GSheetScoreCacheDao(broken).load());
    }
}
