package dao.daoGSheet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** In-memory stand-in for the spreadsheet, holding "Game Results" and "Game Input". */
class FakeSheet extends GSheetConnector {
    final List<List<Object>> results = new ArrayList<>();
    final List<List<Object>> input = new ArrayList<>();

    FakeSheet() { super("unused"); }

    static List<Object> row(Object... cells) { return new ArrayList<>(Arrays.asList(cells)); }

    /** A results row where player {@code winner} came first of {@code n}. */
    static List<Object> game(long id, String date, int winner, int n) {
        List<Object> row = row(String.valueOf(id), date);
        for (int p = 0; p < n; p++) row.add(String.valueOf((p - winner + n) % n + 1));
        return row;
    }

    static List<Object> header(int players) {
        List<Object> header = row("Game", "Date");
        for (int p = 0; p < players; p++) header.add("P" + p);
        return header;
    }

    @Override public List<List<Object>> getResults() { return results; }

    /** Like the real API: a copy, so callers cannot edit the sheet by accident. */
    @Override public List<List<Object>> readRange(String range) {
        List<List<Object>> copy = new ArrayList<>();
        for (List<Object> r : input) copy.add(new ArrayList<>(r));
        return copy;
    }
    @Override public void appendRow(String sheet, List<Object> row) { results.add(row); }
    @Override public void writeHeader(String sheet, List<Object> header) { results.set(0, header); }
    @Override public void writeCell(String sheet, int row, int col, Object value) {
        while (input.size() <= row) input.add(new ArrayList<>());
        List<Object> r = input.get(row);
        while (r.size() <= col) r.add("");
        r.set(col, value);
    }
    @Override public void clearColumn(String sheet, int col) {
        for (List<Object> r : input) if (col < r.size()) r.set(col, "");
    }

    String inputCell(String label, int col) {
        for (List<Object> r : input) if (label.equals(GameInputParser.text(r, 0))) return GameInputParser.text(r, col);
        throw new AssertionError("no row labelled " + label);
    }
}
