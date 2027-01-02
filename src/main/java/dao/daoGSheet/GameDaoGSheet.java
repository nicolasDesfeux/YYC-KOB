package dao.daoGSheet;

import dao.daoInterface.GameDao;
import dto.Game;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GameDaoGSheet implements GameDao {

    private static final Logger log = LogManager.getLogger(GameDaoGSheet.class);
    private final GSheetConnector connector;
    private List<Game> games;

    public GameDaoGSheet(GSheetConnector connector) {
        this.connector = connector;
    }

    @Override
    public Game getGame(long id) {
        if (games == null) {
            getAllGames();
        }
        return games.stream().filter(a -> a.getId() == id).findFirst().orElse(null);
    }

    @Override
    public List<Game> getAllGames() {
        if (this.games == null) {
            log.debug("Getting all games from sheet.");
            games = new ArrayList<>();
            List<List<Object>> sheet = connector.getResults();
            Set<Long> seen = new HashSet<>();
            for (int j = 1; j < sheet.size(); j++) {
                if (!hasResults(sheet.get(j))) continue;
                // A malformed row must not take down an unattended run
                Game game = parseGame(sheet.get(j));
                if (game == null) {
                    log.warn("Row {}: needs a numeric game ID and a date like 2026-09-02, skipping (found '{}', '{}')",
                            j + 1, GameInputParser.text(sheet.get(j), 0), GameInputParser.text(sheet.get(j), 1));
                } else if (!seen.add(game.getId())) {
                    log.warn("Row {}: game {} is already on an earlier row, skipping", j + 1, game.getId());
                } else {
                    games.add(game);
                }
            }
            log.debug("All games now loaded from sheet: " + games.size());
        }
        return this.games;
    }

    /** The game described by a results row, or null if its ID or date is unusable. */
    static Game parseGame(List<Object> row) {
        try {
            long id = Long.parseLong(GameInputParser.text(row, 0));
            LocalDate date = GameInputParser.parseDate(GameInputParser.text(row, 1));
            return date == null ? null : new Game(id, date, 0, 0);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean hasResults(List<Object> row) {
        for (int i = 2; i < row.size(); i++) if (!GameInputParser.text(row, i).isEmpty()) return true;
        return false;
    }

    @Override
    public List<Game> getAllOpenGames() {
        return getAllGames();
    }

    @Override
    public List<Game> getAllCompleteGames() {
        return getAllGames();
    }

    @Override
    public Game insertGame(Game game) {
        return null;
    }

    @Override
    public boolean updateGame(Game game) {
        return false;
    }

    @Override
    public boolean deleteGame(Game game) {
        return false;
    }

    @Override
    public Game getLastCompletedGame() {
        if (games == null) {
            getAllGames();
        }
        return games.get(games.size() - 1);
    }

    @Override
    public Game getGameClosestTo(LocalDate asOfDate) {
        if (games == null) {
            getAllGames();
        }
        Game closest = null;
        long closestDiff = Long.MAX_VALUE;
        for (Game currentGame : games) {
            long diff = asOfDate.toEpochDay() - currentGame.getDate().toEpochDay();
            if (diff >= 0 && diff < closestDiff) {
                closestDiff = diff;
                closest = currentGame;
            }
        }
        return closest;
    }
}
