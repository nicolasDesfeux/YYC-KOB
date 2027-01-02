package dao.daoGSheet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static dao.daoGSheet.FakeSheet.row;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Importing staged games")
class GameInputTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 10);

    /** One staged game, G455, with the given finishes for P0, P1, ... */
    private static FakeSheet staged(String date, String ready, Object... finishes) {
        FakeSheet s = new FakeSheet();
        s.results.add(FakeSheet.header(12));
        s.results.add(FakeSheet.game(454, "2026-04-18", 0, 12));
        s.input.add(row("Players", "G455"));
        s.input.add(row("Date", date));
        for (int p = 0; p < finishes.length; p++) s.input.add(row("P" + p, finishes[p]));
        s.input.add(row("Ready", ready));
        s.input.add(row("Status"));
        return s;
    }

    private static Object[] places(int n) {
        Object[] out = new Object[n];
        for (int i = 0; i < n; i++) out[i] = String.valueOf(i + 1);
        return out;
    }

    private static String problem(FakeSheet s, Long... existing) {
        return GameInputParser.parse(s.input, GameInputParser.layout(s.input), Set.of(existing), TODAY)
                .get(0).problem();
    }

    private static String problem(Object... finishes) {
        return problem(staged("2026-09-02", "yes", finishes));
    }

    private static void run(FakeSheet s) { new GSheetGameInputDao(s).processInput(); }

    @Test
    @DisplayName("a ready, valid game is appended, its column cleared, the names kept")
    void importsReadyGame() {
        FakeSheet s = staged("2026-09-02", "yes", places(12));
        run(s);
        assertEquals(3, s.results.size());
        assertEquals(List.of(455L, "2026-09-02", 1.0), s.results.get(2).subList(0, 3));
        assertEquals("", s.inputCell("P0", 1));
        assertTrue(s.inputCell("Status", 1).startsWith("Imported G455 (2026-09-02), 12 players"));
        run(s);
        assertEquals(3, s.results.size(), "a second run finds nothing to do");
    }

    @Test
    @DisplayName("a dated but unfinished game waits until it is marked ready")
    void waitsForReady() {
        FakeSheet s = staged("2026-09-02", "", "1", "2", "3", "", "", "");
        run(s);
        assertEquals(2, s.results.size());
        assertEquals("1", s.inputCell("P0", 1), "input is untouched");
        assertTrue(s.inputCell("Status", 1).startsWith("Waiting"));
    }

    @Test
    @DisplayName("a rejected game stays put, and does not hold back a valid one beside it")
    void onlyValidColumnsMove() {
        FakeSheet s = staged("2026-09-02", "yes", places(12));
        s.input.get(0).add("G456");
        s.input.get(1).add("2026-09-05");
        s.input.get(2).add("1");
        s.input.get(3).add("3");
        s.input.get(14).add("yes");
        run(s);
        assertEquals(3, s.results.size());
        assertEquals("3", s.inputCell("P1", 2));
        assertTrue(s.inputCell("Status", 2).startsWith("NOT IMPORTED"));
    }

    @Test
    @DisplayName("an older sheet without Ready and Status rows gains them, and imports nothing")
    void addsMissingLabels() {
        FakeSheet s = staged("2026-09-02", "yes", places(12));
        s.input.remove(s.input.size() - 1);
        s.input.remove(s.input.size() - 1);
        run(s);
        assertEquals(2, s.results.size());
        assertEquals("", s.inputCell("Ready", 1));
        assertTrue(s.inputCell("Status", 1).startsWith("Waiting"));
    }

    @Test
    @DisplayName("8-player games import, with a status saying they are not scored")
    void smallGameImports() {
        FakeSheet s = staged("2026-09-02", "yes", places(8));
        run(s);
        assertEquals(3, s.results.size());
        assertTrue(s.inputCell("Status", 1).contains("not scored"));
    }

    @Test
    @DisplayName("an unknown name becomes a new player column and is called out")
    void newPlayer() {
        FakeSheet s = staged("2026-09-02", "yes", places(13));
        run(s);
        assertEquals("P12", s.results.get(0).get(14));
        assertEquals(13.0, s.results.get(2).get(14));
        assertTrue(s.inputCell("Status", 1).contains("NEW players: P12"));
    }

    @Test
    @DisplayName("ties may be entered as the average or as the shared place")
    void acceptsTies() {
        assertNull(problem("1.5", "1.5", "3", "4"));
        assertNull(problem("1", "1", "3", "4"));
        assertNull(problem("1", "2", "3", "3"));
        assertNull(problem("2", "2", "2", "4"));
    }

    @Test
    @DisplayName("gaps, repeats and non-numbers are rejected")
    void rejectsBadFinishes() {
        assertNotNull(problem("1", "2", "4"), "3 is missing");
        assertNotNull(problem("1", "2", "2", "3"), "after a tie for 2nd comes 4th");
        assertNotNull(problem("0", "1", "2"));
        assertTrue(problem("1", "2", "DNF").contains("P2: 'DNF'"));
        assertNotNull(problem(new Object[]{"1"}));
    }

    @Test
    @DisplayName("bad dates, duplicate games and duplicate players are rejected")
    void rejectsBadMetadata() {
        for (String date : List.of("", "02/09/2026", "2026-13-45", "2026-12-25")) {
            assertNotNull(problem(staged(date, "yes", places(9))), "date '" + date + "'");
        }
        FakeSheet s = staged("2026-09-02", "yes", places(9));
        assertNull(problem(s));
        assertNotNull(problem(s, 455L));
        s.input.get(3).set(0, " p0 ");
        assertTrue(problem(s).contains("listed twice"));
    }

    @Test
    @DisplayName("a leftover header with nothing under it is ignored")
    void ignoresEmptyColumn() {
        FakeSheet s = staged("", "");
        run(s);
        assertEquals("", s.inputCell("Status", 1));
    }

    @Test
    void columnNames() {
        assertEquals("A", GSheetConnector.columnName(0));
        assertEquals("Z", GSheetConnector.columnName(25));
        assertEquals("AA", GSheetConnector.columnName(26));
        assertEquals("ZZ", GSheetConnector.columnName(701));
    }
}
