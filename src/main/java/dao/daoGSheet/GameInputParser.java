package dao.daoGSheet;

import dto.Player;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and validates the "Game Input" staging sheet. Pure: no I/O, so every
 * rule about what may be imported can be tested directly.
 *
 * Row 1 holds game IDs ("G455") from column B on. Column A names each following
 * row: "Date", "Ready" and "Status" are special wherever they appear, and every
 * other non-blank name is a player.
 */
final class GameInputParser {

    static final String DATE = "Date";
    static final String READY = "Ready";
    static final String STATUS = "Status";

    private static final Pattern GAME_ID = Pattern.compile("\\s*G?\\s*(\\d+)\\s*", Pattern.CASE_INSENSITIVE);
    private static final Set<String> YES = Set.of("yes", "y", "true", "ready", "x", "ok", "1", "✓", "✔");
    private static final double EPS = 0.051; // ties may be typed to one decimal

    private GameInputParser() {}

    /** One game column. {@code problem} is null when the game can be imported. */
    record StagedGame(int column, long id, LocalDate date, Map<String, Double> finishes,
                      boolean ready, String problem, String note) {
        boolean importable() { return ready && problem == null; }
    }

    /** Zero-based row of each special label, or -1 when it is missing. */
    record Layout(int dateRow, int readyRow, int statusRow) {
        List<String> missingLabels() {
            List<String> missing = new ArrayList<>();
            if (dateRow < 0)   missing.add(DATE);
            if (readyRow < 0)  missing.add(READY);
            if (statusRow < 0) missing.add(STATUS);
            return missing;
        }
    }

    static Layout layout(List<List<Object>> sheet) {
        return new Layout(findRow(sheet, DATE, "dates"), findRow(sheet, READY), findRow(sheet, STATUS));
    }

    static List<StagedGame> parse(List<List<Object>> sheet, Layout layout,
                                  Set<Long> existingIds, LocalDate today) {
        List<StagedGame> games = new ArrayList<>();
        if (sheet.isEmpty()) return games;
        List<Object> header = sheet.get(0);

        Map<Long, Integer> idCounts = new HashMap<>();
        for (int col = 1; col < header.size(); col++) {
            Long id = parseGameId(text(header, col));
            if (id != null) idCounts.merge(id, 1, Integer::sum);
        }

        for (int col = 1; col < header.size(); col++) {
            Long id = parseGameId(text(header, col));
            if (id == null) continue;

            boolean ready = layout.readyRow() >= 0
                    && YES.contains(text(sheet.get(layout.readyRow()), col).toLowerCase(Locale.ROOT));
            String rawDate = layout.dateRow() >= 0 ? text(sheet.get(layout.dateRow()), col) : "";
            LocalDate date = parseDate(rawDate);

            List<String> problems = new ArrayList<>();
            if (existingIds.contains(id)) problems.add("G" + id + " is already in Game Results");
            if (idCounts.get(id) > 1)     problems.add("G" + id + " appears in more than one column");
            if (rawDate.isEmpty())        problems.add("date is missing");
            else if (date == null)        problems.add("date '" + rawDate + "' must look like 2026-09-02");
            else if (date.isAfter(today)) problems.add("date " + date + " is in the future");

            Map<String, Double> finishes = readFinishes(sheet, layout, col, problems);
            // A leftover header with nothing under it is not a game being entered
            if (!ready && rawDate.isEmpty() && finishes.isEmpty()) continue;
            String note = null;
            if (problems.isEmpty()) {
                if (finishes.size() < 2) problems.add("fewer than 2 finishes entered");
                else note = checkPlaces(finishes, problems);
            }
            games.add(new StagedGame(col, id, date, finishes, ready,
                    problems.isEmpty() ? null : String.join("; ", problems), note));
        }
        return games;
    }

    private static Map<String, Double> readFinishes(List<List<Object>> sheet, Layout layout,
                                                    int col, List<String> problems) {
        Map<String, Double> finishes = new LinkedHashMap<>();
        Set<String> seen = new java.util.HashSet<>();
        for (int i = 1; i < sheet.size(); i++) {
            if (i == layout.dateRow() || i == layout.readyRow() || i == layout.statusRow()) continue;
            String raw = text(sheet.get(i), col);
            if (raw.isEmpty()) continue;
            String name = text(sheet.get(i), 0);
            if (name.isEmpty()) { problems.add("row " + (i + 1) + " has a finish but no player name"); continue; }
            if (!seen.add(Player.normaliseName(name))) { problems.add(name + " is listed twice"); continue; }
            try {
                double finish = Double.parseDouble(raw);
                if (!Double.isFinite(finish)) throw new NumberFormatException(raw);
                finishes.put(name, finish);
            } catch (NumberFormatException e) {
                problems.add(name + ": '" + raw + "' is not a finish position");
            }
        }
        return finishes;
    }

    /**
     * Checks that the finishes fill places 1..N with no gap. Players who tie may
     * carry any value within the places they share: two players tied on 16th and
     * 17th can be entered as 16.5 (the average) or both as 16.
     *
     * @return a note when a tie was not entered as the average, else null
     */
    private static String checkPlaces(Map<String, Double> finishes, List<String> problems) {
        List<Double> sorted = new ArrayList<>(finishes.values());
        Collections.sort(sorted);
        String note = null;
        for (int i = 0; i < sorted.size(); ) {
            double value = sorted.get(i);
            int end = i;
            while (end < sorted.size() && sorted.get(end) == value) end++;
            int first = i + 1;
            if (value < first - EPS || value > end + EPS) {
                problems.add(String.format(Locale.ROOT,
                        "finishes do not add up around place %d (found %s); a player may be missing or repeated",
                        first, number(value)));
                return null;
            }
            double average = (first + end) / 2.0;
            if (note == null && Math.abs(value - average) > EPS) {
                note = String.format(Locale.ROOT, "tie at %s kept as entered (the average would be %s)",
                        number(value), number(average));
            }
            i = end;
        }
        return note;
    }

    static Long parseGameId(String header) {
        Matcher m = GAME_ID.matcher(header);
        if (!m.matches()) return null;
        try { return Long.parseLong(m.group(1)); }
        catch (NumberFormatException e) { return null; }
    }

    /** Parses an ISO date, returning null for anything unusable. */
    static LocalDate parseDate(String raw) {
        try { return LocalDate.parse(raw.trim()); }
        catch (DateTimeParseException e) { return null; }
    }

    private static int findRow(List<List<Object>> sheet, String... labels) {
        for (int i = 1; i < sheet.size(); i++) {
            String cell = text(sheet.get(i), 0).replaceAll("[():]", "").trim();
            for (String label : labels) if (cell.equalsIgnoreCase(label)) return i;
        }
        return -1;
    }

    /** Trimmed cell text; empty for a blank cell or one past the end of the row. */
    static String text(List<Object> row, int col) {
        return col < row.size() && row.get(col) != null ? row.get(col).toString().trim() : "";
    }

    private static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
