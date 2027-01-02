package dao;

import dto.Game;
import dto.GlobalStats;
import dto.Player;
import dto.PlayerStats;
import dto.Result;
import kob.KOB;
import kob.LastGameEffect;

import java.io.IOException;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Generates a self-contained HTML dashboard (no external dependencies)
 * with three tabs: Ranking, Statistics, and Games.
 */
public class HtmlWriter {

    /** Absolute base URL the dashboard is published at, or null if unknown. */
    private final String siteBaseUrl;
    /** Absolute URL of a preview image, or null if none has been provided. */
    private final String previewImageUrl;

    public HtmlWriter() { this(null, null); }

    public HtmlWriter(String siteBaseUrl) { this(siteBaseUrl, null); }

    public HtmlWriter(String siteBaseUrl, String previewImageUrl) {
        this.siteBaseUrl = blankToNull(siteBaseUrl) == null
                ? null : siteBaseUrl.replaceAll("/+$", "");
        this.previewImageUrl = blankToNull(previewImageUrl);
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v;
    }

    public void write(String outputPath, List<Player> ranking,
                      GlobalStats global, List<PlayerStats> playerStats,
                      List<Game> allGames, Map<Game, List<Result>> resultsByGame,
                      Map<Long, Map<String, Double>> computedScores,
                      Map<String, LastGameEffect.Move> lastMoves, Set<Long> importedGames,
                      LocalDate referenceDate) throws IOException {
        Files.writeString(Path.of(outputPath),
                buildHtml(ranking, global, playerStats, allGames, resultsByGame, computedScores,
                        lastMoves, importedGames, referenceDate));
    }

    private String buildHtml(List<Player> ranking, GlobalStats global, List<PlayerStats> playerStats,
                              List<Game> allGames, Map<Game, List<Result>> resultsByGame,
                              Map<Long, Map<String, Double>> computedScores,
                              Map<String, LastGameEffect.Move> lastMoves, Set<Long> importedGames,
                      LocalDate referenceDate) {
        String ts = LocalDateTime.now(ZoneId.of("America/Edmonton"))
                .format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm", Locale.ENGLISH));
        // How current the standings are depends on the last game, not on when the page was built
        Game latest = allGames.get(allGames.size() - 1);
        String lastGame = "Last game: #" + latest.getId() + ", " + shortDate(latest.getDate());

        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"en\"><head>\n");
        sb.append("<meta charset=\"UTF-8\">\n");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        sb.append("<title>King of the Beach - Calgary</title>\n");
        // Full names are on this page: keep it reachable by link, not by search
        sb.append("<meta name=\"robots\" content=\"noindex\">\n");
        sb.append(socialTags(ranking, lastGame));
        sb.append(css());
        sb.append("</head><body>\n");

        sb.append("<header>");
        sb.append("<div class=\"header-inner\">");
        sb.append("<span class=\"logo\">&#127183; King of the Beach - Calgary</span>");
        sb.append("<span class=\"ts\"><b>").append(lastGame).append("</b><br>Page updated ").append(ts).append("</span>");
        sb.append("</div>");
        sb.append("<nav class=\"tabs\">");
        sb.append("<button class=\"tab active\" onclick=\"showTab('ranking',this)\">&#127942; Ranking</button>");
        sb.append("<button class=\"tab\" onclick=\"showTab('statistics',this)\">&#128202; Statistics</button>");
        sb.append("<button class=\"tab\" onclick=\"showTab('games',this)\">&#127917; Games</button>");
        sb.append("<button class=\"tab\" onclick=\"showTab('evolution',this)\">&#128200; Evolution</button>");
        sb.append("</nav>");
        sb.append("</header>\n");

        sb.append("<main>\n");
        sb.append(rankingTab(ranking, playerStats, resultsByGame, computedScores, lastMoves, scoredGameLabel(allGames, resultsByGame)));
        sb.append(statisticsTab(global, playerStats));
        sb.append(gamesTab(allGames, resultsByGame, importedGames, referenceDate));
        sb.append(evolutionTab(playerStats));
        sb.append("</main>\n");

        sb.append(js(playerStats, global.maxTier, allGames, computedScores, ranking, referenceDate));
        sb.append("</body></html>");
        return sb.toString();
    }

    /**
     * OpenGraph and Twitter card tags.
     *
     * The dashboard gets shared by pasting its URL into a Messenger group, so the
     * preview card is the first thing most people see. Regenerating the summary
     * on every run means a re-shared link reflects the current standings rather
     * than whatever was true the first time it was scraped.
     */
    private String socialTags(List<Player> ranking, String lastGame) {
        String summary;
        if (ranking.isEmpty()) {
            summary = "Rankings for King of the Beach Calgary. " + lastGame + ".";
        } else {
            Player leader = ranking.get(0);
            summary = String.format("%s leads on %.1f \u00b7 %d players ranked \u00b7 %s",
                    leader.getName(),
                    leader.getMasterScore().setScale(1, RoundingMode.HALF_UP).doubleValue(),
                    ranking.size(), lastGame);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("<meta name=\"description\" content=\"").append(esc(summary)).append("\">\n");
        sb.append("<meta property=\"og:title\" content=\"King of the Beach - Calgary\">\n");
        sb.append("<meta property=\"og:description\" content=\"").append(esc(summary)).append("\">\n");
        sb.append("<meta property=\"og:type\" content=\"website\">\n");
        sb.append("<meta property=\"og:site_name\" content=\"King of the Beach Calgary\">\n");
        // Scrapers only follow absolute URLs, so these are emitted only when the
        // published location is known.
        if (siteBaseUrl != null) {
            sb.append("<meta property=\"og:url\" content=\"").append(esc(siteBaseUrl)).append("/\">\n");
        }
        // Only advertise an image that actually exists — a card pointing at a
        // missing file renders worse than one with no image at all.
        if (previewImageUrl != null) {
            sb.append("<meta property=\"og:image\" content=\"").append(esc(previewImageUrl)).append("\">\n");
            sb.append("<meta name=\"twitter:card\" content=\"summary_large_image\">\n");
        } else {
            sb.append("<meta name=\"twitter:card\" content=\"summary\">\n");
        }
        sb.append("<meta name=\"twitter:title\" content=\"King of the Beach - Calgary\">\n");
        sb.append("<meta name=\"twitter:description\" content=\"").append(esc(summary)).append("\">\n");
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Ranking tab
    // -------------------------------------------------------------------------

    /** One row of the ranking table, with everything needed to render it. */
    private record RankRow(Player player, int rank, LastGameEffect.Move move, List<Double> spark,
                           int gamesPlayed, int homeTier, LocalDate lastPlayed) {}

    /** "game #454 (Apr 18, 2026)" for the last game that affected scores. */
    private static String scoredGameLabel(List<Game> allGames, Map<Game, List<Result>> resultsByGame) {
        return lastScored(allGames, resultsByGame)
                .map(g -> "game #" + g.getId() + " (" + shortDate(g.getDate()) + ")").orElse("the last game");
    }

    private static Optional<Game> lastScored(List<Game> allGames, Map<Game, List<Result>> resultsByGame) {
        return allGames.stream()
                .filter(g -> KOB.config().countsForScoring(resultsByGame.getOrDefault(g, List.of()).size()))
                .max(Comparator.comparing(Game::getId));
    }

    private String rankingTab(List<Player> ranking, List<PlayerStats> playerStats,
                              Map<Game, List<Result>> resultsByGame, Map<Long, Map<String, Double>> computedScores,
                              Map<String, LastGameEffect.Move> lastMoves, String lastGame) {
        StringBuilder sb = new StringBuilder();
        sb.append("<div id=\"tab-ranking\" class=\"tab-content\">\n");

        if (ranking.size() >= 3) {
            sb.append("<div class=\"podium\">\n");
            podiumCard(sb, ranking, 1, "silver", "2nd", "&#129352;");
            podiumCard(sb, ranking, 0, "gold",   "1st", "&#128081;");
            podiumCard(sb, ranking, 2, "bronze", "3rd", "&#129353;");
            sb.append("</div>\n");
        }

        List<RankRow> rows = buildRankRows(ranking, playerStats, resultsByGame, computedScores, lastMoves);

        sb.append("<p class=\"table-note\">+/- and Change show the effect of ").append(lastGame).append(" only.</p>\n");
        sb.append("<div class=\"table-wrap\">\n");
        sb.append("<input class=\"search-box\" type=\"text\" placeholder=\"Search player...\" oninput=\"filterTable('rankingTable',this.value)\">\n");
        sb.append("<table id=\"rankingTable\" class=\"data-table sortable ranking-table\">\n");
        sb.append("<thead><tr>");
        sb.append("<th onclick=\"sortTable('rankingTable',0,'num')\">#</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',1,'num')\" title=\"Places gained or lost in the last game\">+/-</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',2,'str')\">Player</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',3,'num')\">Master Score</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',4,'num')\" title=\"Change in master score from the last game\">Change</th>");
        sb.append("<th class=\"col-trend\">Trend</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',6,'num')\" class=\"col-wide\">Games</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',7,'num')\" class=\"col-wide\" title=\"Tier this player appears in most often\">Tier</th>");
        sb.append("<th onclick=\"sortTable('rankingTable',8,'str')\" class=\"col-wide\">Last played</th>");
        sb.append("</tr></thead><tbody>\n");

        int previousTier = -1;
        for (RankRow r : rows) {
            // Visually separate blocks of four, mirroring how courts are formed.
            int block = (r.rank() - 1) / 4;
            String rowCls = r.rank() == 1 ? "rank-gold"
                          : r.rank() == 2 ? "rank-silver"
                          : r.rank() == 3 ? "rank-bronze" : "";
            if (block != previousTier && r.rank() > 3) rowCls += " tier-start";
            previousTier = block;

            String name = esc(r.player().getName());
            sb.append("<tr data-player=\"").append(name).append("\"")
              .append(rowCls.isBlank() ? "" : " class=\"" + rowCls.trim() + "\"").append(">");
            sb.append("<td>").append(r.rank()).append("</td>");

            // Movement
            Integer mv = r.move() == null ? null : r.move().places();
            if (mv == null) {
                sb.append("<td data-sort=\"0\" class=\"mv-new\" title=\"New to the ranking\">&#8226;</td>");
            } else if (mv > 0) {
                sb.append("<td data-sort=\"").append(mv).append("\" class=\"mv-up\">&#9650;").append(mv).append("</td>");
            } else if (mv < 0) {
                sb.append("<td data-sort=\"").append(mv).append("\" class=\"mv-down\">&#9660;").append(-mv).append("</td>");
            } else {
                sb.append("<td data-sort=\"0\" class=\"mv-same\">&ndash;</td>");
            }

            // On phones the last three columns move under the name
            sb.append("<td data-sort=\"").append(name).append("\">").append(name)
              .append("<span class=\"row-meta\">").append(r.gamesPlayed()).append(" games")
              .append(r.homeTier() > 0 ? " &middot; T" + r.homeTier() : "")
              .append(r.lastPlayed() == null ? "" : " &middot; " + shortDate(r.lastPlayed()))
              .append("</span></td>");
            sb.append("<td class=\"score-cell\">")
              .append(String.format("%.2f", r.player().getMasterScore().setScale(2, RoundingMode.HALF_UP).doubleValue()))
              .append("</td>");

            // Score delta
            if (r.move() == null || r.move().change() == null) {
                sb.append("<td data-sort=\"0\" class=\"delta-neu\">&ndash;</td>");
            } else {
                double d = r.move().change();
                String cls = d > 0.05 ? "delta-pos" : d < -0.05 ? "delta-neg" : "delta-neu";
                sb.append("<td data-sort=\"").append(String.format("%.4f", d)).append("\" class=\"").append(cls).append("\">")
                  .append(d >= 0 ? "+" : "").append(String.format("%.1f", d)).append("</td>");
            }

            sb.append("<td class=\"col-trend\">").append(sparkline(r.spark())).append("</td>");
            sb.append("<td class=\"col-wide\">").append(r.gamesPlayed()).append("</td>");
            sb.append("<td class=\"col-wide\">").append(r.homeTier() > 0 ? "T" + r.homeTier() : "&ndash;").append("</td>");
            sb.append("<td class=\"col-wide\" data-sort=\"").append(r.lastPlayed() == null ? "" : r.lastPlayed())
              .append("\">").append(r.lastPlayed() == null ? "&ndash;" : r.lastPlayed().toString()).append("</td>");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table></div>\n");
        sb.append("</div>\n");
        return sb.toString();
    }

    /** Assembles per-player ranking context: movement, delta, recent trend, activity. */
    private List<RankRow> buildRankRows(List<Player> ranking, List<PlayerStats> playerStats,
                                        Map<Game, List<Result>> resultsByGame,
                                        Map<Long, Map<String, Double>> computedScores,
                                        Map<String, LastGameEffect.Move> lastMoves) {
        Map<String, PlayerStats> statsByName = new HashMap<>();
        for (PlayerStats ps : playerStats) statsByName.put(ps.player.getName(), ps);

        // Most recent date each player actually appeared.
        Map<String, LocalDate> lastPlayed = new HashMap<>();
        for (Map.Entry<Game, List<Result>> e : resultsByGame.entrySet()) {
            for (Result r : e.getValue()) {
                lastPlayed.merge(r.getPlayer().getName(), e.getKey().getDate(),
                        (a, b) -> a.isAfter(b) ? a : b);
            }
        }

        List<Long> gameIds = computedScores.keySet().stream().sorted().collect(Collectors.toList());
        // The last 10 snapshots drive the trend sparkline.
        List<Long> sparkGames = gameIds.subList(Math.max(0, gameIds.size() - 10), gameIds.size());

        List<RankRow> rows = new ArrayList<>();
        int displayedRank = 0;
        String lastScoreKey = null;
        int sharedRank = 0;

        for (int i = 0; i < ranking.size(); i++) {
            Player p = ranking.get(i);
            String name = p.getName();
            displayedRank++;

            // Players on an identical score share a rank number.
            String scoreKey = String.format("%.2f", p.getMasterScore().doubleValue());
            int rank = scoreKey.equals(lastScoreKey) ? sharedRank : displayedRank;
            if (!scoreKey.equals(lastScoreKey)) sharedRank = displayedRank;
            lastScoreKey = scoreKey;

            List<Double> spark = new ArrayList<>();
            for (Long gid : sparkGames) {
                Double v = computedScores.getOrDefault(gid, Map.of()).get(name);
                if (v != null) spark.add(v);
            }

            PlayerStats ps = statsByName.get(name);
            rows.add(new RankRow(p, rank, lastMoves.get(name), spark,
                    ps == null ? 0 : ps.gamesPlayed,
                    ps == null ? 0 : ps.mostPlayedTier,
                    lastPlayed.get(name)));
        }
        return rows;
    }

    /** Inline SVG trend line; renders nothing meaningful below two points. */
    private String sparkline(List<Double> values) {
        if (values == null || values.size() < 2) return "<span class=\"spark-empty\">&ndash;</span>";

        double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
        double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        double range = max - min;
        int w = 72, h = 20, pad = 2;

        StringBuilder pts = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            double x = pad + (w - 2.0 * pad) * i / (values.size() - 1);
            // A flat run sits mid-height rather than dividing by zero.
            double norm = range < 1e-9 ? 0.5 : (values.get(i) - min) / range;
            double y = h - pad - (h - 2.0 * pad) * norm;
            if (i > 0) pts.append(' ');
            pts.append(String.format("%.1f,%.1f", x, y));
        }

        boolean rising = values.get(values.size() - 1) >= values.get(0);
        String cls = rising ? "spark-up" : "spark-down";
        double lastX = pad + (w - 2.0 * pad);
        double lastNorm = range < 1e-9 ? 0.5 : (values.get(values.size() - 1) - min) / range;
        double lastY = h - pad - (h - 2.0 * pad) * lastNorm;

        return "<svg class=\"spark " + cls + "\" width=\"" + w + "\" height=\"" + h + "\" viewBox=\"0 0 " + w + " " + h + "\">"
             + "<polyline points=\"" + pts + "\"/>"
             + String.format("<circle cx=\"%.1f\" cy=\"%.1f\" r=\"2\"/>", lastX, lastY)
             + "</svg>";
    }

    private void podiumCard(StringBuilder sb, List<Player> ranking, int idx, String cls, String label, String medal) {
        Player p = ranking.get(idx);
        sb.append("<div class=\"podium-card ").append(cls).append("\">");
        sb.append("<div class=\"medal\">").append(medal).append("</div>");
        sb.append("<div class=\"podium-rank\">").append(label).append("</div>");
        sb.append("<div class=\"podium-name\">").append(esc(p.getName())).append("</div>");
        sb.append("<div class=\"podium-score\">")
          .append(String.format("%.2f", p.getMasterScore().setScale(2, RoundingMode.HALF_UP).doubleValue()))
          .append("</div>");
        sb.append("</div>\n");
    }

    // -------------------------------------------------------------------------
    // Statistics tab
    // -------------------------------------------------------------------------

    private String statisticsTab(GlobalStats g, List<PlayerStats> players) {
        StringBuilder sb = new StringBuilder();
        sb.append("<div id=\"tab-statistics\" class=\"tab-content\" style=\"display:none\">\n");

        sb.append("<section class=\"section\">\n");
        sb.append("<h2 class=\"section-title\">Global Highlights</h2>\n");
        sb.append("<div class=\"cards\">\n");
        globalCard(sb, "&#127942; Most Wins",        g.mostWins,       g.mostWinsCount + " wins",   pct(g.mostWinsRate));
        globalCard(sb, "&#127919; Most Games",        g.mostGamesPlayed, g.mostGamesPlayedCount + " games", null);
        globalCard(sb, "&#11014; Most Moved Up",      g.mostMovedUp,    g.mostMovedUpCount + " times",   pct(g.mostMovedUpRate));
        globalCard(sb, "&#11015; Most Moved Down",    g.mostMovedDown,  g.mostMovedDownCount + " times",  pct(g.mostMovedDownRate));
        globalCard(sb, "&#9654; Most Consistent",     g.mostConsistent, g.mostConsistentCount + " times", pct(g.mostConsistentRate));
        for (int t = 1; t <= g.maxTier; t++) {
            Player p = g.mostWinsPerTier.get(t);
            int cnt  = g.mostWinsPerTierCount.getOrDefault(t, 0);
            double r = g.mostWinsPerTierRate.getOrDefault(t, 0.0);
            globalCard(sb, "&#127941; T" + t + " Most Wins", p, cnt + " wins", pct(r));
        }
        sb.append("</div>\n</section>\n");

        sb.append("<section class=\"section\">\n");
        sb.append("<h2 class=\"section-title\">Individual Statistics</h2>\n");

        sb.append("<div class=\"player-selector\">\n");
        sb.append("<label for=\"playerPicker\">View player: </label>\n");
        sb.append("<select id=\"playerPicker\" onchange=\"onPlayerPick()\">\n");
        sb.append("<option value=\"\">— All players —</option>\n");
        for (PlayerStats ps : players)
            sb.append("<option value=\"").append(esc(ps.player.getName())).append("\">")
              .append(esc(ps.player.getName())).append("</option>\n");
        sb.append("</select>\n</div>\n");

        sb.append("<div id=\"playerCard\" class=\"player-card\" style=\"display:none\"></div>\n");

        sb.append("<div class=\"table-wrap\">\n");
        sb.append("<input class=\"search-box\" type=\"text\" placeholder=\"Search player...\" oninput=\"filterTable('statsTable',this.value)\">\n");
        sb.append("<table id=\"statsTable\" class=\"data-table sortable\">\n");
        sb.append("<thead><tr>\n");
        int col = 0;
        statsHeader(sb, col++, "str",  "Player");
        statsHeader(sb, col++, "num",  "Games");
        statsHeader(sb, col++, "num",  "Participation");
        statsHeader(sb, col++, "num",  "Wins");
        statsHeader(sb, col++, "num",  "Win %");
        for (int t = 1; t <= g.maxTier; t++) {
            statsHeader(sb, col++, "num", "T" + t + " Games");
            statsHeader(sb, col++, "num", "T" + t + " Games %");
            statsHeader(sb, col++, "num", "T" + t + " Wins");
            statsHeader(sb, col++, "num", "T" + t + " Win %");
        }
        statsHeader(sb, col++, "num", "Moved Up");
        statsHeader(sb, col++, "num", "Move Up %");
        statsHeader(sb, col++, "num", "Moved Down");
        statsHeader(sb, col++, "num", "Move Down %");
        statsHeader(sb, col++, "str", "Home Tier");
        statsHeader(sb, col++, "str", "Best Teammate");
        statsHeader(sb, col,   "str", "Worst Teammate");
        sb.append("</tr></thead><tbody>\n");

        for (PlayerStats ps : players) {
            sb.append("<tr data-player=\"").append(esc(ps.player.getName())).append("\">\n");
            sb.append("<td>").append(esc(ps.player.getName())).append("</td>");
            sb.append("<td>").append(ps.gamesPlayed).append("</td>");
            sb.append("<td>").append(pct(ps.participationRate)).append("</td>");
            sb.append("<td>").append(ps.totalWins).append("</td>");
            sb.append("<td>").append(pct(ps.gamesPlayed > 0 ? (double) ps.totalWins / ps.gamesPlayed : 0)).append("</td>");
            for (int t = 1; t <= g.maxTier; t++) {
                int gt = ps.gamesByTier.getOrDefault(t, 0);
                int wt = ps.winsByTier.getOrDefault(t, 0);
                sb.append("<td>").append(gt).append("</td>");
                sb.append("<td>").append(pct(ps.gamesPlayed > 0 ? (double) gt / ps.gamesPlayed : 0)).append("</td>");
                sb.append("<td>").append(wt).append("</td>");
                sb.append("<td>").append(pct(gt > 0 ? (double) wt / gt : 0)).append("</td>");
            }
            sb.append("<td>").append(ps.movesUp).append("</td>");
            sb.append("<td>").append(pct(ps.gamesPlayed > 0 ? (double) ps.movesUp / ps.gamesPlayed : 0)).append("</td>");
            sb.append("<td>").append(ps.movesDown).append("</td>");
            sb.append("<td>").append(pct(ps.gamesPlayed > 0 ? (double) ps.movesDown / ps.gamesPlayed : 0)).append("</td>");
            sb.append("<td>Tier ").append(ps.mostPlayedTier).append("</td>");
            sb.append("<td>").append(ps.bestTeammate  != null ? esc(ps.bestTeammate.getName())  : "—").append("</td>");
            sb.append("<td>").append(ps.worstTeammate != null ? esc(ps.worstTeammate.getName()) : "—").append("</td>");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table></div>\n</section>\n</div>\n");
        return sb.toString();
    }

    private void globalCard(StringBuilder sb, String title, Player player, String count, String rate) {
        String name = player != null ? esc(player.getName()) : "—";
        sb.append("<div class=\"stat-card\">");
        sb.append("<div class=\"stat-title\">").append(title).append("</div>");
        sb.append("<div class=\"stat-name\">").append(name).append("</div>");
        sb.append("<div class=\"stat-count\">").append(count).append("</div>");
        if (rate != null) sb.append("<div class=\"stat-rate\">").append(rate).append("</div>");
        sb.append("</div>\n");
    }

    private void statsHeader(StringBuilder sb, int col, String type, String label) {
        sb.append("<th onclick=\"sortTable('statsTable',").append(col).append(",'").append(type).append("')\">")
          .append(label).append("</th>");
    }

    // -------------------------------------------------------------------------
    // Games tab
    // -------------------------------------------------------------------------

    private String gamesTab(List<Game> allGames, Map<Game, List<Result>> resultsByGame,
                            Set<Long> importedGames, LocalDate referenceDate) {
        StringBuilder sb = new StringBuilder();
        sb.append("<div id=\"tab-games\" class=\"tab-content\" style=\"display:none\">\n");
        sb.append("<section class=\"section\">\n");
        sb.append("<h2 class=\"section-title\">Game History</h2>\n");

        sb.append("<div class=\"games-filters\">\n");
        sb.append("<input class=\"search-box\" type=\"text\" placeholder=\"Search player...\" id=\"gamePlayerFilter\" oninput=\"filterGames()\">\n");
        sb.append("</div>\n");

        sb.append("<div id=\"gamesList\">\n");

        // Most recent first
        List<Game> sorted = allGames.stream()
                .filter(g -> resultsByGame.containsKey(g) && !resultsByGame.get(g).isEmpty())
                .sorted(Comparator.comparing(Game::getId).reversed())
                .collect(Collectors.toList());

        // Buckets are measured from the last game that was scored
        long lastGameId = lastScored(allGames, resultsByGame).map(Game::getId).orElse(0L);

        for (Game game : sorted) {
            List<Result> results = resultsByGame.get(game);
            int numPlayers = results.size();
            int numTiers = Math.max(1, numPlayers / 4);

            boolean enoughPlayers = KOB.config().countsForScoring(numPlayers);
            boolean withinYear = !KOB.config().limitToAYear
                    || game.getDate().isAfter(referenceDate.minusYears(1));
            boolean counted = enoughPlayers && withinYear;
            long gap = lastGameId - game.getId();
            String bucket = counted
                    ? (gap <= KOB.config().recentWindowSize ? "recent"
                      : gap < KOB.config().recentWindowSize * 2 ? "mid avg"
                      : "old avg")
                    : "";
            String notCountedReason = !enoughPlayers ? "under " + KOB.config().minimumNbPlayers + " players"
                    : !withinYear ? "&gt; 1 year old" : "";

            // Compute starting tiers from pre-game master score rank
            List<Result> byScore = results.stream()
                    .filter(r -> r.getPlayerMasterScoreBeforeGame() != null)
                    .sorted((a, b) -> b.getPlayerMasterScoreBeforeGame().compareTo(a.getPlayerMasterScoreBeforeGame()))
                    .collect(Collectors.toList());
            Map<String, Integer> startingTiers = new HashMap<>();
            for (int i = 0; i < byScore.size(); i++)
                startingTiers.put(byScore.get(i).getPlayer().getName(), Math.min(i / 4 + 1, numTiers));

            // Find winners and build player name list for filtering
            List<String> winnerNames = results.stream()
                    .filter(r -> ((int) r.getResult() - 1) % 4 == 0)
                    .sorted(Comparator.comparingDouble(Result::getResult))
                    .map(r -> r.getPlayer().getName())
                    .collect(Collectors.toList());
            List<String> allNames = results.stream()
                    .map(r -> r.getPlayer().getName())
                    .collect(Collectors.toList());

            String winnersStr = winnerNames.stream().map(HtmlWriter::esc).collect(Collectors.joining(", "));
            String allNamesAttr = String.join("|", allNames).toLowerCase();

            sb.append("<div class=\"game-card\" data-players=\"").append(esc(allNamesAttr)).append("\">\n");
            sb.append("<div class=\"game-header\" onclick=\"toggleGame(this)\">\n");
            sb.append("<div class=\"game-meta\">");
            sb.append("<span class=\"game-id\">Game #").append(game.getId()).append("</span>");
            sb.append("<span class=\"game-date\">").append(game.getDate()).append("</span>");
            sb.append("<span class=\"game-players\">").append(numPlayers).append(" players &middot; ")
              .append(numTiers).append(" tier").append(numTiers > 1 ? "s" : "").append("</span>");
            if (counted)
                sb.append("<span class=\"scoring-yes\">&#10003; counted (").append(bucket).append(")</span>");
            else
                sb.append("<span class=\"scoring-no\">&#10007; not counted (").append(notCountedReason).append(")</span>");
            if (importedGames.contains(game.getId()))
                sb.append("<span class=\"scoring-imported\" title=\"Player scores after this game come from the original spreadsheet\">imported scores</span>");
            sb.append("</div>");
            sb.append("<div class=\"game-winners\">&#127942; ").append(winnersStr.isEmpty() ? "—" : winnersStr).append("</div>");
            sb.append("<span class=\"game-chevron\">&#9660;</span>");
            sb.append("</div>\n"); // game-header

            sb.append("<div class=\"game-detail\" style=\"display:none\">\n");
            // Group by finishing tier
            for (int t = 1; t <= numTiers; t++) {
                final int tier = t;
                List<Result> tierResults = results.stream()
                        .filter(r -> Math.min((int)(r.getResult() - 1) / 4 + 1, numTiers) == tier)
                        .sorted(Comparator.comparingDouble(Result::getResult))
                        .collect(Collectors.toList());

                sb.append("<div class=\"tier-row\">\n");
                sb.append("<div class=\"tier-label\">Tier ").append(t).append("</div>\n");
                sb.append("<div class=\"tier-players\">\n");

                for (Result r : tierResults) {
                    String name = r.getPlayer().getName();
                    int finishTier = Math.min((int)(r.getResult() - 1) / 4 + 1, numTiers);
                    int startTier  = startingTiers.getOrDefault(name, finishTier);
                    boolean won    = ((int) r.getResult() - 1) % 4 == 0;
                    int delta      = finishTier - startTier; // negative = up, positive = down

                    String badgeCls = r.isDebutGame() ? "badge-debut"
                            : delta < 0 ? "badge-up" : delta > 0 ? "badge-down" : "badge-stay";
                    String winIcon  = won ? "<span class=\"win-icon\">&#127942;</span>" : "";
                    String posStr   = r.getResult() == (int) r.getResult()
                            ? String.valueOf((int) r.getResult())
                            : String.format("%.1f", r.getResult());

                    // Score delta
                    String deltaStr = null;
                    String deltaCls = "";
                    if (counted && r.getPlayerMasterScoreAfterGame() != null && r.getPlayerMasterScoreBeforeGame() != null) {
                        double d = r.getPlayerMasterScoreAfterGame().doubleValue()
                                 - r.getPlayerMasterScoreBeforeGame().doubleValue();
                        deltaStr = (d >= 0 ? "+" : "") + String.format("%.1f", d);
                        deltaCls = d > 0.05 ? " delta-pos" : d < -0.05 ? " delta-neg" : " delta-neu";
                    }

                    sb.append("<div class=\"player-badge ").append(badgeCls).append("\">");
                    sb.append(winIcon);
                    sb.append("<span class=\"badge-name\">").append(esc(name)).append("</span>");
                    sb.append("<span class=\"badge-pos\">#").append(posStr).append("</span>");
                    if (r.isDebutGame())
                        sb.append("<span class=\"badge-move\">NEW</span>");
                    else if (delta != 0)
                        sb.append("<span class=\"badge-move\">")
                          .append(delta < 0 ? "&#11014;" : "&#11015;")
                          .append(" T").append(startTier).append("→T").append(finishTier).append("</span>");
                    if (deltaStr != null)
                        sb.append("<span class=\"badge-delta").append(deltaCls).append("\">").append(deltaStr).append("</span>");
                    sb.append("</div>\n");
                }

                sb.append("</div>\n</div>\n"); // tier-players, tier-row
            }
            sb.append("</div>\n"); // game-detail
            sb.append("</div>\n"); // game-card
        }

        sb.append("</div>\n</section>\n</div>\n"); // gamesList, section, tab
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Evolution tab
    // -------------------------------------------------------------------------

    private String evolutionTab(List<PlayerStats> players) {
        StringBuilder sb = new StringBuilder();
        sb.append("<div id=\"tab-evolution\" class=\"tab-content\" style=\"display:none\">\n");

        // Top 10 section
        sb.append("<section class=\"section\">\n");
        sb.append("<h2 class=\"section-title\">Top 10 Ranking Evolution</h2>\n");

        sb.append("<div class=\"evo-controls\">\n");
        sb.append("<div class=\"evo-playback\">");
        sb.append("<button id=\"evoPlayBtn\" class=\"evo-play-btn\" onclick=\"toggleEvoPlay()\">&#9654; Play</button>");
        sb.append("<input type=\"range\" id=\"evoSlider\" min=\"0\" max=\"0\" value=\"0\" oninput=\"onEvoSlider(this.value)\" class=\"evo-slider\">");
        sb.append("<span id=\"evoLabel\" class=\"evo-label\"></span>");
        sb.append("</div>\n");
        sb.append("<div class=\"evo-speed-group\"><span>Speed:</span>");
        sb.append("<button class=\"evo-speed-btn\" onclick=\"setEvoSpeed(900,this)\">Slow</button>");
        sb.append("<button class=\"evo-speed-btn active\" onclick=\"setEvoSpeed(480,this)\">Normal</button>");
        sb.append("<button class=\"evo-speed-btn\" onclick=\"setEvoSpeed(180,this)\">Fast</button>");
        sb.append("</div>\n");
        sb.append("</div>\n"); // evo-controls

        sb.append("<div class=\"evo-chart-wrap\"><canvas id=\"top10Canvas\" class=\"evo-canvas\" height=\"470\"></canvas></div>\n");
        sb.append("<div id=\"top10Legend\" class=\"evo-legend\"></div>\n");
        sb.append("<div id=\"top10Tooltip\" class=\"evo-tooltip\"></div>\n");
        sb.append("</section>\n");

        // Individual player section
        sb.append("<section class=\"section\">\n");
        sb.append("<h2 class=\"section-title\">Player Evolution</h2>\n");
        sb.append("<div class=\"player-selector\">\n");
        sb.append("<label for=\"evoPlayerSelect\">View player: </label>\n");
        sb.append("<select id=\"evoPlayerSelect\" onchange=\"onEvoPlayer()\">\n");
        sb.append("<option value=\"\">— Select player —</option>\n");
        for (PlayerStats ps : players)
            sb.append("<option value=\"").append(esc(ps.player.getName())).append("\">")
              .append(esc(ps.player.getName())).append("</option>\n");
        sb.append("</select></div>\n");

        sb.append("<div id=\"playerChartsSection\" style=\"display:none\">\n");
        sb.append("<p class=\"evo-chart-label\">Master Score</p>\n");
        sb.append("<div class=\"evo-chart-wrap\"><canvas id=\"playerScoreCanvas\" class=\"evo-canvas\" height=\"220\"></canvas></div>\n");
        sb.append("<p class=\"evo-chart-label\" style=\"margin-top:20px\">Rank Position</p>\n");
        sb.append("<div class=\"evo-chart-wrap\"><canvas id=\"playerRankCanvas\" class=\"evo-canvas\" height=\"180\"></canvas></div>\n");
        sb.append("</div>\n");
        sb.append("<div id=\"playerTooltip\" class=\"evo-tooltip\"></div>\n");
        sb.append("</section>\n");
        sb.append("</div>\n");
        return sb.toString();
    }

    /** Builds the EVO JSON data block embedded in the HTML. */
    private String buildEvoJson(List<Game> allGames, Map<Long, Map<String, Double>> computedScores,
                                List<Player> ranking, LocalDate referenceDate) {
        // A last frame holds the current ranking, so this tab ends where the Ranking tab
        // is: results keep expiring after the last game.
        Map<String, Double> current = new HashMap<>();
        for (Player p : ranking) current.put(p.getName(), p.getMasterScore().doubleValue());
        List<Game> gamesWithScores = allGames.stream()
                .filter(g -> computedScores.containsKey(g.getId()))
                .sorted(Comparator.comparing(Game::getId))
                .collect(Collectors.toList());

        // Collect all player names that ever appear, maintaining insertion order
        Set<String> playerNames = new LinkedHashSet<>();
        gamesWithScores.forEach(g -> playerNames.addAll(computedScores.get(g.getId()).keySet()));

        StringBuilder sb = new StringBuilder("const EVO={\ngames:[");
        for (Game g : gamesWithScores)
            sb.append("{id:").append(g.getId()).append(",date:'").append(g.getDate()).append("'},");
        sb.append("{id:null,date:'").append(referenceDate).append("'}");
        sb.append("],\nscores:{\n");

        for (String name : playerNames) {
            sb.append("'").append(name.replace("\\", "\\\\").replace("'", "\\'")).append("':[");
            for (Game g : gamesWithScores) {
                Double score = computedScores.get(g.getId()).get(name);
                if (score != null) sb.append(String.format("%.2f", score));
                else sb.append("null");
                sb.append(",");
            }
            Double now = current.get(name);
            sb.append(now == null ? "null" : String.format("%.2f", now)).append("],\n");
        }
        sb.append("}};\n");
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Evolution JS
    // -------------------------------------------------------------------------

    private String evoJs() {
        return
        // ── Palette ──────────────────────────────────────────────────────────
        "const EVO_PALETTE=['#4e79a7','#f28e2b','#e15759','#76b7b2','#59a14f','#edc948','#b07aa1','#ff9da7','#9c755f','#bab0ac'];\n" +
        "const EVO_PALETTE_LIGHT=['#c9daf8','#ffe8c2','#ffd6d6','#d9f0ee','#d6eed6','#fef9d6','#ead6f0','#ffe8ed','#e8ddd8','#eeeeed'];\n" +

        // ── State ─────────────────────────────────────────────────────────────
        "let evoRankings=null;\n" +
        "let evoCurrent=0,evoPlaying=false,evoTimer=null,evoSpeed=480,evoInited=false;\n" +
        "let evoSelectedPlayer='';\n" +
        "let evoAnimFrame=null,evoAnimStart=null,evoAnimFrom=null,evoAnimTo=null;\n" +
        "let evoCurrentBarState={};\n" +

        // ── Init ──────────────────────────────────────────────────────────────
        "const evoName=g=>(g.id==null?'Now':'Game #'+g.id)+' \u2014 '+g.date;\n" +
        // Sizes a canvas to its box at the screen's pixel density; returns CSS-pixel sizes
        "function evoCanvas(cv){\n" +
        "const H=+(cv.dataset.h=cv.dataset.h||cv.height),W=cv.clientWidth||800,k=window.devicePixelRatio||1;\n" +
        "cv.width=Math.round(W*k);cv.height=Math.round(H*k);cv.style.height=H+'px';\n" +
        "const ctx=cv.getContext('2d');ctx.scale(k,k);return{ctx,W,H};}\n" +
        "function evoInit(){\n" +
        "if(evoInited)return;evoInited=true;\n" +
        "evoRankings=EVO.games.map((_,gi)=>{\n" +
        "  const e=[];for(const[n,s]of Object.entries(EVO.scores))if(s[gi]!=null)e.push({name:n,score:s[gi]});\n" +
        "  return e.sort((a,b)=>b.score-a.score);});\n" +
        "evoCurrent=EVO.games.length-1;\n" +
        "const sl=document.getElementById('evoSlider');sl.max=EVO.games.length-1;sl.value=evoCurrent;\n" +
        "evoCurrentBarState=evoComputeState(evoCurrent);\n" +
        "evoUpdateLabel();evoRedraw();\n" +
        "evoSetupPlayerHover();\n" +
        "window.addEventListener('resize',()=>{if(evoInited)evoRedraw();});}\n" +

        // ── Stable color per player ───────────────────────────────────────────
        "function evoColorOf(name,light){\n" +
        "const ft=evoRankings[EVO.games.length-1].slice(0,10).map(e=>e.name);\n" +
        "const i=ft.indexOf(name);const idx=i>=0?i:Object.keys(EVO.scores).sort().indexOf(name)%10;\n" +
        "return light?EVO_PALETTE_LIGHT[idx]:EVO_PALETTE[idx];}\n" +

        // ── State computation: top-10 positions at a game ─────────────────────
        "function evoComputeState(gi){\n" +
        "const top10=evoRankings[gi].slice(0,10);\n" +
        "const s={};top10.forEach((e,i)=>s[e.name]={rank:i,score:e.score,opacity:1.0});\n" +
        "return s;}\n" +

        // ── Main redraw dispatcher ─────────────────────────────────────────────
        "function evoRedraw(){\n" +
        "evoDrawBarRace('top10Canvas',evoCurrentBarState);\n" +
        "if(evoSelectedPlayer)evoDrawPlayerLines(evoCurrent,evoSelectedPlayer);}\n" +

        // ── Bar-race canvas draw ───────────────────────────────────────────────
        "function evoDrawBarRace(cid,state){\n" +
        "const cv=document.getElementById(cid);if(!cv||!cv.parentElement)return;\n" +
        "const{ctx,W,H}=evoCanvas(cv);\n" +
        "ctx.clearRect(0,0,W,H);\n" +
        "const slim=W<520,FS=slim?12:13,RW=slim?28:34;\n" +
        "const BAR_H=36,GAP=10,ML=slim?128:200,MR=slim?8:70,MT=10;\n" +
        "const scores=Object.values(state).filter(p=>p.opacity>0.01).map(p=>p.score);\n" +
        "if(!scores.length)return;\n" +
        "const maxS=Math.max(...scores)*1.06;\n" +
        "const barAreaW=W-ML-MR;\n" +
        "Object.entries(state).forEach(([name,pos])=>{\n" +
        "  if(pos.opacity<0.01)return;\n" +
        "  const y=MT+pos.rank*(BAR_H+GAP);\n" +
        "  const bw=Math.max((pos.score/maxS)*barAreaW,0);\n" +
        "  const color=evoColorOf(name,false);\n" +
        "  const colorL=evoColorOf(name,true);\n" +
        "  ctx.globalAlpha=pos.opacity;\n" +
        "  ctx.fillStyle=colorL;\n" +
        "  if(cv.getContext('2d').roundRect)ctx.beginPath(),ctx.roundRect(ML,y,barAreaW,BAR_H,4),ctx.fill();\n" +
        "  else{ctx.fillRect(ML,y,barAreaW,BAR_H);}\n" +
        "  ctx.fillStyle=color;\n" +
        "  if(bw>0){if(cv.getContext('2d').roundRect)ctx.beginPath(),ctx.roundRect(ML,y,bw,BAR_H,4),ctx.fill();\n" +
        "  else ctx.fillRect(ML,y,bw,BAR_H);}\n" +
        "  ctx.fillStyle='rgba(0,0,0,0.22)';\n" +
        "  ctx.fillRect(ML,y,RW,BAR_H);\n" +
        "  ctx.fillStyle='#fff';ctx.font='bold '+FS+'px sans-serif';ctx.textAlign='center';\n" +
        "  ctx.fillText('#'+(Math.round(pos.rank)+1),ML+RW/2,y+BAR_H/2+4.5);\n" +
        "  ctx.fillStyle='#1a1a2e';ctx.font='600 '+FS+'px sans-serif';ctx.textAlign='right';\n" +
        "  ctx.fillText(name,ML-(slim?6:10),y+BAR_H/2+4.5,ML-8);\n" +
        "  ctx.fillStyle=slim?'#fff':'#1a1a2e';ctx.font='bold '+FS+'px sans-serif';ctx.textAlign=slim?'right':'left';\n" +
        "  ctx.fillText(pos.score.toFixed(1),slim?ML+bw-8:ML+bw+8,y+BAR_H/2+4.5);\n" +
        "  ctx.globalAlpha=1.0;});\n" +
        "}\n" +

        // ── Interpolate between two bar states ────────────────────────────────
        "function evoInterp(from,to,t){\n" +
        "const e=t<0.5?4*t*t*t:1-Math.pow(-2*t+2,3)/2;\n" +
        "const all=new Set([...Object.keys(from),...Object.keys(to)]);\n" +
        "const result={};\n" +
        "all.forEach(name=>{\n" +
        "  const f=from[name]||{rank:10,score:(to[name]?.score||50),opacity:0};\n" +
        "  const tt=to[name]||{rank:11,score:f.score,opacity:0};\n" +
        "  result[name]={rank:f.rank+(tt.rank-f.rank)*e,score:f.score+(tt.score-f.score)*e,opacity:f.opacity+(tt.opacity-f.opacity)*e};});\n" +
        "return result;}\n" +

        // ── Animated transition to a game state ───────────────────────────────
        "function evoTransitionTo(gi){\n" +
        "if(evoAnimFrame)cancelAnimationFrame(evoAnimFrame);\n" +
        "evoAnimFrom=Object.assign({},evoCurrentBarState);\n" +
        "evoAnimTo=evoComputeState(gi);\n" +
        "evoAnimStart=null;\n" +
        "evoAnimFrame=requestAnimationFrame(evoAnimTick);}\n" +

        "function evoAnimTick(ts){\n" +
        "if(!evoAnimStart)evoAnimStart=ts;\n" +
        "const t=Math.min((ts-evoAnimStart)/evoSpeed,1);\n" +
        "evoCurrentBarState=evoInterp(evoAnimFrom,evoAnimTo,t);\n" +
        "evoDrawBarRace('top10Canvas',evoCurrentBarState);\n" +
        "if(evoSelectedPlayer)evoDrawPlayerLines(evoCurrent,evoSelectedPlayer);\n" +
        "if(t<1){evoAnimFrame=requestAnimationFrame(evoAnimTick);return;}\n" +
        "evoCurrentBarState=evoAnimTo;\n" +
        "if(evoPlaying){\n" +
        "  if(evoCurrent<EVO.games.length-1){evoCurrent++;evoUpdateLabel();evoTransitionTo(evoCurrent);}\n" +
        "  else evoPause();}}\n" +

        // ── Play / Pause / Slider ─────────────────────────────────────────────
        "function toggleEvoPlay(){if(evoPlaying)evoPause();else evoPlay();}\n" +
        "function evoPlay(){\n" +
        "if(evoCurrent>=EVO.games.length-1)evoCurrent=0;\n" +
        "evoPlaying=true;document.getElementById('evoPlayBtn').textContent='⏸ Pause';\n" +
        "evoTransitionTo(evoCurrent);}\n" +
        "function evoPause(){\n" +
        "evoPlaying=false;document.getElementById('evoPlayBtn').textContent='▶ Play';\n" +
        "if(evoAnimFrame)cancelAnimationFrame(evoAnimFrame);}\n" +
        "function onEvoSlider(v){\n" +
        "if(evoPlaying)evoPause();\n" +
        "evoCurrent=parseInt(v);evoUpdateLabel();\n" +
        "evoCurrentBarState=evoComputeState(evoCurrent);evoRedraw();}\n" +
        "function evoUpdateLabel(){\n" +
        "const g=EVO.games[evoCurrent];\n" +
        "document.getElementById('evoLabel').textContent=evoName(g);\n" +
        "document.getElementById('evoSlider').value=evoCurrent;}\n" +
        "function setEvoSpeed(ms,btn){\n" +
        "evoSpeed=ms;\n" +
        "document.querySelectorAll('.evo-speed-btn').forEach(b=>b.classList.remove('active'));\n" +
        "btn.classList.add('active');}\n" +

        // ── Individual player line charts ─────────────────────────────────────
        "function onEvoPlayer(){\n" +
        "evoSelectedPlayer=document.getElementById('evoPlayerSelect').value;\n" +
        "document.getElementById('playerChartsSection').style.display=evoSelectedPlayer?'':'none';\n" +
        "if(evoSelectedPlayer)evoDrawPlayerLines(evoCurrent,evoSelectedPlayer);}\n" +

        "function evoDrawPlayerLines(gi,name){\n" +
        "evoDrawPlayerLine('playerScoreCanvas',gi,name,false);\n" +
        "evoDrawPlayerLine('playerRankCanvas',gi,name,true);}\n" +

        "function evoDrawPlayerLine(cid,gi,name,rankMode){\n" +
        "const cv=document.getElementById(cid);if(!cv||!cv.parentElement)return;\n" +
        "const{ctx,W,H}=evoCanvas(cv);\n" +
        "ctx.clearRect(0,0,W,H);\n" +
        "const ML=52,MR=20,MT=20,MB=38,cw=W-ML-MR,ch=H-MT-MB,N=EVO.games.length;\n" +
        "const vals=[];for(let i=0;i<N;i++){const s=EVO.scores[name]?.[i];\n" +
        "  if(s!=null)vals.push(rankMode?(evoRankings[i].findIndex(e=>e.name===name)+1||null):s);else vals.push(null);}\n" +
        "const nonNull=vals.filter(v=>v!=null);if(!nonNull.length)return;\n" +
        "let yMin,yMax;\n" +
        "if(rankMode){yMax=Math.max(...nonNull)+1;yMin=0;}\n" +
        "else{const lo=Math.min(...nonNull),hi=Math.max(...nonNull),p=Math.max((hi-lo)*.1,1);yMin=lo-p;yMax=hi+p;}\n" +
        "const xOf=i=>ML+(i/Math.max(N-1,1))*cw;\n" +
        "const yOf=rankMode?r=>MT+((r-1)/Math.max(yMax-1,1))*ch:v=>MT+ch-((v-yMin)/Math.max(yMax-yMin,1))*ch;\n" +
        "const gs=5;ctx.strokeStyle='#e8ecf0';ctx.lineWidth=1;\n" +
        "for(let s=0;s<=gs;s++){const v=yMin+(s/gs)*(yMax-yMin),y=yOf(v);\n" +
        "  ctx.beginPath();ctx.moveTo(ML,y);ctx.lineTo(W-MR,y);ctx.stroke();\n" +
        "  ctx.fillStyle='#aaa';ctx.font='10px sans-serif';ctx.textAlign='right';\n" +
        "  ctx.fillText(rankMode?'#'+Math.round(v):v.toFixed(1),ML-4,y+3);}\n" +
        "const ls=Math.ceil(N/10);ctx.fillStyle='#ccc';ctx.font='10px sans-serif';ctx.textAlign='center';\n" +
        "for(let i=0;i<N;i+=ls)ctx.fillText(EVO.games[i].date.slice(5),xOf(i),MT+ch+20);\n" +
        "const color=evoColorOf(name,false);\n" +
        "ctx.strokeStyle=color;ctx.lineWidth=2.5;ctx.beginPath();\n" +
        "let started=false;\n" +
        "for(let i=0;i<=gi;i++){const v=vals[i];if(v==null){started=false;continue;}\n" +
        "  const x=xOf(i),y=yOf(v);if(!started){ctx.moveTo(x,y);started=true;}else ctx.lineTo(x,y);}\n" +
        "ctx.stroke();\n" +
        "for(let i=gi;i>=0;i--){if(vals[i]==null)continue;\n" +
        "  ctx.fillStyle=color;ctx.beginPath();ctx.arc(xOf(i),yOf(vals[i]),5,0,Math.PI*2);ctx.fill();break;}}\n" +

        // ── Player hover on line charts ───────────────────────────────────────
        "function evoSetupPlayerHover(){\n" +
        "['playerScoreCanvas','playerRankCanvas'].forEach(cid=>{\n" +
        "  const cv=document.getElementById(cid);if(!cv)return;\n" +
        "  cv.addEventListener('mousemove',e=>{\n" +
        "    if(!evoSelectedPlayer)return;\n" +
        "    const rect=cv.getBoundingClientRect(),x=e.clientX-rect.left;\n" +
        "    const N=EVO.games.length,cw=rect.width-72;\n" +
        "    const idx=Math.max(0,Math.min(Math.round(((x-52)/cw)*(N-1)),evoCurrent));\n" +
        "    const g=EVO.games[idx];const s=EVO.scores[evoSelectedPlayer]?.[idx];\n" +
        "    if(s==null)return;\n" +
        "    const r=evoRankings[idx].findIndex(en=>en.name===evoSelectedPlayer)+1;\n" +
        "    const tip=document.getElementById('playerTooltip');\n" +
        "    tip.innerHTML='<b>'+evoName(g)+'</b><br>Score: '+s.toFixed(1)+'<br>Rank: #'+r;\n" +
        "    tip.style.display='block';tip.style.left=(e.pageX+14)+'px';tip.style.top=(e.pageY-10)+'px';});\n" +
        "  cv.addEventListener('mouseleave',()=>{\n" +
        "    document.getElementById('playerTooltip').style.display='none';});});}\n";
    }

    // -------------------------------------------------------------------------
    // CSS
    // -------------------------------------------------------------------------

    private String css() {
        return "<style>\n" +
            ":root{--navy:#1E4470;--blue:#4472C4;--light:#E0EBFA;--gold:#c9a227;--silver:#9e9e9e;--bronze:#a0522d;" +
            "--bg:#f4f6fb;--card:#fff;--text:#1a1a2e;--muted:#6b7280;--radius:10px;--shadow:0 2px 12px rgba(0,0,0,.10);" +
            "--up:#16a34a;--down:#dc2626;--stay:#6b7280;--border:#c5d0e0}" +
            "*{box-sizing:border-box;margin:0;padding:0}" +
            "body{font-family:'Segoe UI',system-ui,sans-serif;background:var(--bg);color:var(--text);font-size:14px}" +
            "header{background:var(--navy);color:#fff;position:sticky;top:0;z-index:100;box-shadow:0 2px 8px rgba(0,0,0,.3)}" +
            ".header-inner{display:flex;justify-content:space-between;align-items:center;padding:12px 24px}" +
            ".logo{font-size:1.3em;font-weight:700;letter-spacing:.05em}" +
            ".ts{font-size:.8em;opacity:.85;text-align:right;line-height:1.5}" +
            ".tabs{display:flex;gap:4px;padding:0 20px}" +
            ".tab{background:transparent;color:rgba(255,255,255,.7);border:none;border-bottom:3px solid transparent;" +
            "padding:10px 20px;cursor:pointer;font-size:.95em;font-weight:600;transition:all .2s}" +
            ".tab:hover{color:#fff;background:rgba(255,255,255,.1)}" +
            ".tab.active{color:#fff;border-bottom-color:#fff}" +
            "main{max-width:1400px;margin:0 auto;padding:24px}" +
            ".section{margin-bottom:32px}" +
            ".section-title{font-size:1.15em;font-weight:700;color:var(--navy);margin-bottom:14px;" +
            "padding-bottom:6px;border-bottom:2px solid var(--light)}" +
            // Podium
            ".podium{display:flex;justify-content:center;align-items:flex-end;gap:16px;margin-bottom:32px;padding:24px 0}" +
            ".podium-card{text-align:center;border-radius:var(--radius);padding:20px 28px;min-width:160px;" +
            "box-shadow:var(--shadow);transition:transform .2s}" +
            ".podium-card:hover{transform:translateY(-4px)}" +
            ".gold{background:linear-gradient(135deg,#f9e07a,#c9a227);order:2;padding-bottom:40px}" +
            ".silver{background:linear-gradient(135deg,#e8e8e8,#9e9e9e);order:1;padding-bottom:24px}" +
            ".bronze{background:linear-gradient(135deg,#e8c4a0,#a0522d);order:3;padding-bottom:16px}" +
            ".medal{font-size:2.2em;margin-bottom:6px}" +
            ".podium-rank{font-size:.8em;font-weight:700;opacity:.7;text-transform:uppercase;letter-spacing:.08em}" +
            ".podium-name{font-size:1em;font-weight:700;margin:6px 0}" +
            ".podium-score{font-size:1.4em;font-weight:800}" +
            // Stat cards
            ".cards{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));gap:12px}" +
            ".stat-card{background:var(--card);border-radius:var(--radius);padding:16px;box-shadow:var(--shadow);" +
            "border-left:4px solid var(--blue)}" +
            ".stat-title{font-size:.75em;font-weight:700;color:var(--blue);text-transform:uppercase;letter-spacing:.07em;margin-bottom:8px}" +
            ".stat-name{font-size:1em;font-weight:700;margin-bottom:4px}" +
            ".stat-count{font-size:.9em;color:var(--muted)}" +
            ".stat-rate{font-size:.85em;color:var(--navy);font-weight:600;margin-top:2px}" +
            // Player selector / card
            ".player-selector{display:flex;align-items:center;gap:10px;margin-bottom:14px}" +
            ".player-selector label{font-weight:600;color:var(--navy)}" +
            ".player-selector select{padding:7px 12px;border:1.5px solid var(--blue);border-radius:6px;" +
            "font-size:.95em;background:#fff;cursor:pointer;min-width:220px}" +
            ".player-card{background:var(--card);border-radius:var(--radius);padding:20px 24px;margin-bottom:18px;" +
            "box-shadow:var(--shadow);border-top:4px solid var(--blue)}" +
            ".pc-name{font-size:1.3em;font-weight:800;color:var(--navy);margin-bottom:14px}" +
            ".pc-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:12px}" +
            ".pc-item{background:var(--bg);border-radius:8px;padding:12px 14px}" +
            ".pc-label{font-size:.72em;font-weight:700;color:var(--muted);text-transform:uppercase;letter-spacing:.07em;margin-bottom:4px}" +
            ".pc-value{font-size:1.1em;font-weight:700;color:var(--text)}" +
            ".pc-sub{font-size:.8em;color:var(--muted);margin-top:2px}" +
            // Tables
            ".table-wrap{overflow-x:auto;border-radius:var(--radius);box-shadow:var(--shadow)}" +
            ".search-box{width:260px;padding:8px 12px;border:1.5px solid #ddd;border-radius:6px;font-size:.9em;margin-bottom:10px}" +
            ".data-table{width:100%;border-collapse:collapse;background:var(--card)}" +
            ".data-table thead tr{background:var(--navy);color:#fff}" +
            ".data-table th{padding:10px 12px;text-align:left;font-size:.8em;font-weight:600;cursor:pointer;" +
            "user-select:none;white-space:nowrap}" +
            ".data-table th:hover{background:var(--blue)}" +
            ".data-table td{padding:8px 12px;border-bottom:1px solid #eef0f5;white-space:nowrap}" +
            ".data-table tbody tr:hover{background:var(--light)}" +
            ".data-table tbody tr:nth-child(even){background:#f9fafc}" +
            ".data-table tbody tr:nth-child(even):hover{background:var(--light)}" +
            ".rank-gold td:first-child{font-weight:800;color:#8a6800}" +
            ".rank-silver td:first-child{font-weight:700;color:#555}" +
            ".rank-bronze td:first-child{font-weight:700;color:#7a3e1a}" +
            ".highlight{background:var(--light)!important;outline:2px solid var(--blue)}" +
            "th.sort-asc::after{content:' ▲';font-size:.7em}" +
            "th.sort-desc::after{content:' ▼';font-size:.7em}" +
            // Games tab
            ".games-filters{margin-bottom:14px}" +
            ".game-card{background:var(--card);border-radius:var(--radius);margin-bottom:10px;box-shadow:var(--shadow);overflow:hidden}" +
            ".game-card.hidden{display:none}" +
            ".game-header{display:flex;align-items:center;justify-content:space-between;padding:14px 18px;" +
            "cursor:pointer;user-select:none;transition:background .15s}" +
            ".game-header:hover{background:var(--light)}" +
            ".game-meta{display:flex;align-items:center;gap:16px}" +
            ".game-id{font-weight:800;color:var(--navy);font-size:1em;min-width:80px}" +
            ".game-date{color:var(--muted);font-size:.9em}" +
            ".game-players{color:var(--muted);font-size:.85em}" +
            // --- Ranking table extras ---
            ".ranking-table td{vertical-align:middle}" +
            ".ranking-table .score-cell{font-weight:700;font-variant-numeric:tabular-nums}" +
            ".ranking-table tr.tier-start td{border-top:2px solid var(--border)}" +
            ".mv-up{color:#16a34a;font-weight:700;font-size:.85em;white-space:nowrap}" +
            ".mv-down{color:#dc2626;font-weight:700;font-size:.85em;white-space:nowrap}" +
            ".mv-same{color:var(--muted)}" +
            ".mv-new{color:var(--muted);font-size:.8em}" +
            ".delta-pos{color:#16a34a;font-weight:600;font-variant-numeric:tabular-nums}" +
            ".delta-neg{color:#dc2626;font-weight:600;font-variant-numeric:tabular-nums}" +
            ".delta-neu{color:var(--muted);font-variant-numeric:tabular-nums}" +
            ".spark{display:block}" +
            ".spark polyline{fill:none;stroke-width:1.5;vector-effect:non-scaling-stroke}" +
            ".spark.spark-up polyline{stroke:#16a34a}" +
            ".spark.spark-down polyline{stroke:#dc2626}" +
            ".spark.spark-up circle{fill:#16a34a}" +
            ".spark.spark-down circle{fill:#dc2626}" +
            ".spark-empty{color:var(--muted)}" +
            "@media(max-width:820px){.col-trend{display:none}}" +
            ".game-winners{font-size:.9em;font-weight:600;color:var(--gold);flex:1;text-align:center}" +
            ".game-chevron{font-size:.8em;color:var(--muted);transition:transform .2s}" +
            ".game-chevron.open{transform:rotate(180deg)}" +
            ".game-detail{padding:0 18px 18px}" +
            ".tier-row{display:flex;align-items:flex-start;gap:12px;margin-top:12px}" +
            ".tier-label{font-size:.75em;font-weight:800;color:var(--navy);background:var(--light);" +
            "border-radius:6px;padding:4px 10px;white-space:nowrap;margin-top:4px;min-width:52px;text-align:center}" +
            ".tier-players{display:flex;flex-wrap:wrap;gap:8px}" +
            ".player-badge{display:flex;align-items:center;gap:5px;border-radius:20px;padding:5px 12px;font-size:.85em;font-weight:600}" +
            ".badge-up{background:#dcfce7;color:var(--up);border:1px solid #86efac}" +
            ".badge-down{background:#fee2e2;color:var(--down);border:1px solid #fca5a5}" +
            ".badge-stay{background:#f3f4f6;color:var(--stay);border:1px solid #d1d5db}" +
            ".badge-debut{background:#faf5ff;color:#7c3aed;border:1px solid #c4b5fd}" +
            ".badge-delta{font-size:.75em;font-weight:700;margin-left:2px;opacity:.9}" +
            ".delta-pos{color:var(--up)}.delta-neg{color:var(--down)}.delta-neu{color:var(--stay)}" +
            ".scoring-yes{font-size:.75em;font-weight:700;color:#16a34a;background:#dcfce7;" +
            "border:1px solid #86efac;border-radius:4px;padding:2px 7px}" +
            ".scoring-no{font-size:.75em;font-weight:700;color:#9a3412;background:#fee2e2;" +
            "border:1px solid #fca5a5;border-radius:4px;padding:2px 7px}" +
            ".scoring-imported{font-size:.75em;font-weight:700;color:var(--navy);background:var(--light);" +
            "border:1px solid #b6c8e6;border-radius:4px;padding:2px 7px;white-space:nowrap}" +
            ".badge-name{font-weight:700}" +
            ".badge-pos{font-size:.78em;opacity:.7}" +
            ".badge-move{font-size:.75em;opacity:.85}" +
            ".win-icon{font-size:1em;margin-right:2px}" +
                        // Evolution tab
            ".evo-controls{display:flex;flex-wrap:wrap;align-items:center;gap:16px;margin-bottom:18px;" +
            "background:var(--card);border-radius:var(--radius);padding:14px 18px;box-shadow:var(--shadow)}" +
            ".evo-mode-group,.evo-speed-group{display:flex;align-items:center;gap:6px}" +
            ".evo-mode-btn,.evo-speed-btn{padding:5px 14px;border:1.5px solid var(--blue);border-radius:20px;" +
            "background:#fff;color:var(--blue);cursor:pointer;font-size:.85em;font-weight:600;transition:all .15s}" +
            ".evo-mode-btn.active,.evo-speed-btn.active{background:var(--blue);color:#fff}" +
            ".evo-playback{display:flex;align-items:center;gap:10px;flex:1;min-width:260px}" +
            ".evo-play-btn{padding:6px 18px;background:var(--navy);color:#fff;border:none;border-radius:20px;" +
            "cursor:pointer;font-size:.9em;font-weight:700;white-space:nowrap;transition:background .15s}" +
            ".evo-play-btn:hover{background:var(--blue)}" +
            ".evo-slider{flex:1;accent-color:var(--blue)}" +
            ".evo-label{font-size:.85em;font-weight:600;color:var(--navy);white-space:nowrap;min-width:180px}" +
            ".evo-speed-group span{font-size:.85em;color:var(--muted);font-weight:600}" +
            ".evo-chart-wrap{position:relative;width:100%;background:var(--card);border-radius:var(--radius);" +
            "box-shadow:var(--shadow);padding:8px;overflow:hidden}" +
            ".evo-canvas{display:block;width:100%}" +
            ".evo-legend{display:flex;flex-wrap:wrap;gap:8px;margin-top:12px}" +
            ".evo-leg-item{display:flex;align-items:center;gap:5px;background:var(--card);border-radius:12px;" +
            "padding:4px 10px;box-shadow:0 1px 4px rgba(0,0,0,.08);font-size:.82em}" +
            ".evo-leg-dot{width:10px;height:10px;border-radius:50%;flex-shrink:0}" +
            ".evo-leg-rank{font-weight:800;color:var(--muted);min-width:24px}" +
            ".evo-leg-name{font-weight:600;color:var(--text)}" +
            ".evo-leg-score{font-weight:700;color:var(--blue);margin-left:4px}" +
            ".evo-tooltip{display:none;position:fixed;background:rgba(20,30,50,.92);color:#fff;border-radius:8px;" +
            "padding:10px 14px;font-size:.83em;line-height:1.7;pointer-events:none;z-index:999;" +
            "box-shadow:0 4px 16px rgba(0,0,0,.25);max-width:280px}" +
            ".evo-chart-label{font-size:.85em;font-weight:700;color:var(--muted);text-transform:uppercase;" +
            "letter-spacing:.07em;margin-bottom:8px}" +
            ".table-note{font-size:.85em;color:var(--muted);margin-bottom:10px}" +
            ".row-meta{display:none}" +
            // Phones: most visits come from a link in a chat
            "@media(max-width:600px){" +
            "main{padding:14px 12px}.header-inner{padding:10px 12px 4px;flex-direction:column;align-items:flex-start;gap:2px}.ts{text-align:left}" +
            ".tabs{padding:0 4px;gap:0}.tab{flex:1;padding:8px 2px;font-size:.85em}" +
            ".podium{gap:8px;padding:0;margin-bottom:16px}" +
            ".podium-card{flex:1;min-width:0;padding:10px 6px}.gold{padding-bottom:22px}.silver{padding-bottom:14px}" +
            ".medal{font-size:1.6em;margin-bottom:2px}.podium-name{font-size:.9em;margin:3px 0}.podium-score{font-size:1.15em}" +
            ".search-box{width:100%;font-size:16px}" + // below 16px, iOS zooms in on focus
            ".col-wide{display:none}.row-meta{display:block;font-size:.8em;color:var(--muted);margin-top:2px}" +
            ".ranking-table th,.ranking-table td{padding:8px 6px}.ranking-table th{white-space:normal}" +
            ".game-meta{flex-direction:column;gap:4px;align-items:flex-start}" +
            ".evo-controls{padding:12px}.evo-playback{flex:0 0 100%;flex-wrap:wrap;min-width:0}.evo-label{width:100%;min-width:0}}" +
            "</style>\n";
    }

    // -------------------------------------------------------------------------
    // JavaScript
    // -------------------------------------------------------------------------

    private String js(List<PlayerStats> players, int maxTier,
                      List<Game> allGames, Map<Long, Map<String, Double>> computedScores,
                      List<Player> ranking, LocalDate referenceDate) {
        StringBuilder data = new StringBuilder("const PLAYERS={\n");
        for (PlayerStats ps : players) {
            String key = ps.player.getName().replace("\\", "\\\\").replace("'", "\\'");
            data.append("'").append(key).append("':{");
            data.append("games:").append(ps.gamesPlayed).append(",");
            data.append("par:'").append(pct(ps.participationRate)).append("',");
            data.append("wins:").append(ps.totalWins).append(",");
            data.append("winPct:'").append(pct(ps.gamesPlayed > 0 ? (double) ps.totalWins / ps.gamesPlayed : 0)).append("',");
            data.append("movesUp:").append(ps.movesUp).append(",");
            data.append("movesUpPct:'").append(pct(ps.gamesPlayed > 0 ? (double) ps.movesUp / ps.gamesPlayed : 0)).append("',");
            data.append("movesDown:").append(ps.movesDown).append(",");
            data.append("movesDownPct:'").append(pct(ps.gamesPlayed > 0 ? (double) ps.movesDown / ps.gamesPlayed : 0)).append("',");
            data.append("homeTier:").append(ps.mostPlayedTier).append(",");
            data.append("best:'").append(ps.bestTeammate  != null ? ps.bestTeammate.getName().replace("'", "\\'")  : "—").append("',");
            data.append("worst:'").append(ps.worstTeammate != null ? ps.worstTeammate.getName().replace("'", "\\'") : "—").append("',");
            data.append("tiers:{");
            for (int t = 1; t <= maxTier; t++) {
                int gt = ps.gamesByTier.getOrDefault(t, 0);
                int wt = ps.winsByTier.getOrDefault(t, 0);
                data.append(t).append(":{g:").append(gt).append(",w:").append(wt).append("},");
            }
            data.append("}},\n");
        }
        data.append("};\nconst MAX_TIER=").append(maxTier).append(";\n");

        return "<script>\n" + data + buildEvoJson(allGames, computedScores, ranking, referenceDate) +
            "function showTab(name,btn){" +
            "document.querySelectorAll('.tab-content').forEach(e=>e.style.display='none');" +
            "document.getElementById('tab-'+name).style.display='';" +
            "document.querySelectorAll('.tab').forEach(b=>b.classList.remove('active'));" +
            "btn.classList.add('active');" +
            "if(name==='evolution')evoInit();}\n" +

            "function filterTable(id,q){" +
            "q=q.toLowerCase();" +
            "document.querySelectorAll('#'+id+' tbody tr').forEach(r=>{" +
            "r.style.display=(r.dataset.player||'').toLowerCase().includes(q)?'':' none';});}\n" +

            "function filterGames(){" +
            "var q=document.getElementById('gamePlayerFilter').value.toLowerCase().trim();" +
            "document.querySelectorAll('.game-card').forEach(card=>{" +
            "var players=card.dataset.players||'';" +
            "card.classList.toggle('hidden',q!==''&&!players.includes(q));});}\n" +

            "function toggleGame(hdr){" +
            "var detail=hdr.nextElementSibling;" +
            "var chevron=hdr.querySelector('.game-chevron');" +
            "var open=detail.style.display!=='none';" +
            "detail.style.display=open?'none':'';" +
            "chevron.classList.toggle('open',!open);}\n" +

            "function onPlayerPick(){" +
            "var name=document.getElementById('playerPicker').value;" +
            "var card=document.getElementById('playerCard');" +
            "document.querySelectorAll('#statsTable tbody tr').forEach(r=>{" +
            "r.classList.remove('highlight');r.style.display='';" +
            "if(name&&r.dataset.player!==name)r.style.display='none';" +
            "else if(name)r.classList.add('highlight');});" +
            "if(!name){card.style.display='none';return;}" +
            "var p=PLAYERS[name];if(!p){card.style.display='none';return;}" +
            "var tierRows='';" +
            "for(var t=1;t<=MAX_TIER;t++){var td=p.tiers[t]||{g:0,w:0};" +
            "var wr=td.g>0?Math.round(td.w/td.g*100)+'%':'—';" +
            "tierRows+='<div class=\"pc-item\"><div class=\"pc-label\">Tier '+t+'</div>" +
            "<div class=\"pc-value\">'+td.g+' games</div><div class=\"pc-sub\">'+td.w+' wins ('+wr+')</div></div>';}" +
            "card.innerHTML='<div class=\"pc-name\">'+name+'</div><div class=\"pc-grid\">" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Games Played</div><div class=\"pc-value\">'+p.games+'</div><div class=\"pc-sub\">'+p.par+' participation</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Wins</div><div class=\"pc-value\">'+p.wins+'</div><div class=\"pc-sub\">'+p.winPct+' win rate</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Moved Up</div><div class=\"pc-value\">'+p.movesUp+'</div><div class=\"pc-sub\">'+p.movesUpPct+'</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Moved Down</div><div class=\"pc-value\">'+p.movesDown+'</div><div class=\"pc-sub\">'+p.movesDownPct+'</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Home Tier</div><div class=\"pc-value\">Tier '+p.homeTier+'</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Best Teammate</div><div class=\"pc-value\">'+p.best+'</div></div>" +
            "<div class=\"pc-item\"><div class=\"pc-label\">Worst Teammate</div><div class=\"pc-value\">'+p.worst+'</div></div>" +
            "'+tierRows+'</div>';" +
            "card.style.display='block';}\n" +

            "function sortTable(id,col,type){" +
            "var tbl=document.getElementById(id);" +
            "var th=tbl.querySelectorAll('th')[col];" +
            "var asc=th.classList.contains('sort-asc');" +
            "tbl.querySelectorAll('th').forEach(h=>{h.classList.remove('sort-asc','sort-desc');});" +
            "th.classList.add(asc?'sort-desc':'sort-asc');" +
            "var rows=Array.from(tbl.querySelectorAll('tbody tr'));" +
            "rows.sort((a,b)=>{" +
            // Prefer data-sort: cells like the movement arrows carry a signed
            // numeric value that their rendered text does not expose.
            "var ac=a.cells[col],bc=b.cells[col];" +
            "var av=ac?(ac.dataset.sort!==undefined?ac.dataset.sort:ac.textContent.trim()):'';" +
            "var bv=bc?(bc.dataset.sort!==undefined?bc.dataset.sort:bc.textContent.trim()):'';" +
            "if(type==='num'){av=parseFloat(av.replace('%',''))||0;bv=parseFloat(bv.replace('%',''))||0;" +
            "return asc?bv-av:av-bv;}" +
            "return asc?bv.localeCompare(av):av.localeCompare(bv);});" +
            "if(col!==0){rows.forEach(r=>r.classList.remove('tier-start'));}" +
            "rows.forEach(r=>tbl.querySelector('tbody').appendChild(r));}\n" +
            evoJs() +
            "</script>\n";
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String shortDate(LocalDate date) {
        return date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
    }

    private static String pct(double v) {
        return String.format("%.1f%%", v * 100);
    }
}
