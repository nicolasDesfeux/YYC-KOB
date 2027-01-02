package dao.daoGSheet;

import dao.daoGSheet.GameInputParser.Layout;
import dao.daoGSheet.GameInputParser.StagedGame;
import dao.daoInterface.GameInputDao;
import dto.Player;
import kob.KOB;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Moves finished games from the "Game Input" staging sheet to "Game Results".
 *
 * A game is imported only when its "Ready" cell says yes and the whole column
 * passes {@link GameInputParser validation}; nothing is written for it otherwise.
 * The outcome goes in the "Status" row, so whoever entered the game can see it
 * without reading logs. Only imported columns are cleared.
 */
public class GSheetGameInputDao implements GameInputDao {

    private static final Logger log = LogManager.getLogger(GSheetGameInputDao.class);
    private static final String INPUT_SHEET  = "Game Input";
    private static final String RESULT_SHEET = "Game Results";

    private final GSheetConnector connector;

    public GSheetGameInputDao(GSheetConnector connector) {
        this.connector = connector;
    }

    @Override
    public void processInput() {
        List<List<Object>> results = connector.getResults();
        List<List<Object>> input = connector.readRange("'" + INPUT_SHEET + "'!A1:ZZ1000");
        if (input == null || input.isEmpty()) {
            log.info("'{}' is empty, nothing to import", INPUT_SHEET);
            return;
        }

        Layout layout = addMissingLabels(input);

        Set<Long> existingIds = new HashSet<>();
        for (List<Object> row : results.subList(1, results.size())) {
            Long id = GameInputParser.parseGameId(GameInputParser.text(row, 0));
            if (id != null) existingIds.add(id);
        }

        LocalDate today = LocalDate.now(ZoneId.of("America/Edmonton"));
        int imported = 0;
        for (StagedGame game : GameInputParser.parse(input, layout, existingIds, today)) {
            String status;
            if (game.importable()) {
                status = importGame(game);
                imported++;
            } else if (game.ready()) {
                status = "NOT IMPORTED: " + game.problem();
                log.warn("Game {} not imported: {}", game.id(), game.problem());
            } else {
                status = "Waiting: put 'yes' in the Ready row when every finish is in";
            }
            if (!status.equals(GameInputParser.text(input.get(layout.statusRow()), game.column()))) {
                connector.writeCell(INPUT_SHEET, layout.statusRow(), game.column(), status);
            }
        }
        log.info("Imported {} game(s) from '{}'", imported, INPUT_SHEET);
    }

    /** Adds any missing Date/Ready/Status label below the last row, in the sheet and in {@code input}. */
    private Layout addMissingLabels(List<List<Object>> input) {
        for (String label : GameInputParser.layout(input).missingLabels()) {
            connector.writeCell(INPUT_SHEET, input.size(), 0, label);
            input.add(new ArrayList<>(List.of(label)));
            log.info("Added the '{}' row to '{}'", label, INPUT_SHEET);
        }
        return GameInputParser.layout(input);
    }

    /** Appends the game to the results, clears its staging column, and describes what happened. */
    private String importGame(StagedGame game) {
        // Re-read per game: the previous import may have added player columns
        List<Object> header = new ArrayList<>(connector.getResults().get(0));
        Map<String, Integer> playerCol = new HashMap<>();
        for (int j = 2; j < header.size(); j++) {
            String name = GameInputParser.text(header, j);
            if (!name.isEmpty()) playerCol.putIfAbsent(Player.normaliseName(name), j);
        }

        List<String> newPlayers = new ArrayList<>();
        for (String name : game.finishes().keySet()) {
            if (playerCol.putIfAbsent(Player.normaliseName(name), header.size()) == null) {
                header.add(name);
                newPlayers.add(name);
            }
        }
        if (!newPlayers.isEmpty()) connector.writeHeader(RESULT_SHEET, header);

        List<Object> row = new ArrayList<>(Collections.nCopies(header.size(), ""));
        row.set(0, game.id());
        row.set(1, game.date().toString());
        game.finishes().forEach((name, finish) -> row.set(playerCol.get(Player.normaliseName(name)), finish));
        connector.appendRow(RESULT_SHEET, row);
        connector.clearColumn(INPUT_SHEET, game.column());

        int n = game.finishes().size();
        StringBuilder status = new StringBuilder("Imported G" + game.id() + " (" + game.date() + "), " + n + " players");
        if (!KOB.config().countsForScoring(n)) {
            status.append("; shown but not scored, under ").append(KOB.config().minimumNbPlayers).append(" players");
        }
        if (!newPlayers.isEmpty()) status.append("; NEW players: ").append(String.join(", ", newPlayers));
        if (game.note() != null) status.append("; ").append(game.note());
        log.info(status);
        return status.toString();
    }
}
