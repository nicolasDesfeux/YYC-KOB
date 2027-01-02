# YYC-KOB

Ranking engine for **King of the Beach Calgary** — a recurring beach volleyball
series that has been running for years, historically tracked in spreadsheets.

This application reads game results from Google Sheets, computes a rolling
**master score** for every player, and publishes an interactive HTML dashboard.

---

## Table of contents

- [How scoring works](#how-scoring-works)
  - [1. The master score](#1-the-master-score)
  - [2. Each game gets its own score range](#2-each-game-gets-its-own-score-range)
  - [3. Each finish position maps to a game score](#3-each-finish-position-maps-to-a-game-score)
  - [4. Game scores roll up into the master score](#4-game-scores-roll-up-into-the-master-score)
  - [5. The one-year window](#5-the-one-year-window)
  - [Worked example](#worked-example)
  - [Tuning constants](#tuning-constants)
- [Tiers and winners](#tiers-and-winners)
- [Spreadsheet structure](#spreadsheet-structure)
- [Adding new games](#adding-new-games)
- [Command line](#command-line)
- [The dashboard](#the-dashboard)
- [Setup](#setup)
- [Automated publishing](#automated-publishing)
- [Project layout](#project-layout)
- [Known quirks](#known-quirks)

---

## How scoring works

The goal is a score that reflects **how you are playing now**, measured against
**the people you actually played against**, without letting one great or awful
night dominate, and without letting results from years ago linger forever.

Four ideas do the work:

1. Every player carries a **master score**, starting at 50.
2. Each game builds a **score range** from the master scores of who showed up.
3. Your **finish position** maps linearly onto that range to give a game score.
4. Your game scores are **weighted by recency** to produce your new master score.

### 1. The master score

Every player starts at `INITIAL_SCORE = 50`. There is no cap and no floor — the
scale floats with the group. A player with no results inside the one-year window
resets to 50 and drops off the ranking.

Scores are computed by a **single forward pass** over the full game history, in
game-ID order. Each game is scored using the master scores as they stood
*immediately before that game*, so the history is reconstructed exactly rather
than being back-fitted.

### 2. Each game gets its own score range

A night against the top of the ladder should be worth more than the same finish
against a soft field. So each game derives its own ceiling and floor from the
players present.

Let `N` be the number of participants and `q = N / 4` (integer division — the
quartile size). Sort participants by their **pre-game** master score, descending.

```
averageTop    = mean(master score of the top q players)    + SCORE_RANGE_MARGIN
averageBottom = mean(master score of the bottom q players) - SCORE_RANGE_MARGIN
```

`SCORE_RANGE_MARGIN` is 10. It exists so that the best player on the night can
still gain ground and the weakest can still lose it — without it, the range
would be pinned to the field and nobody could move past its edges.

Two clamps then guarantee the range actually covers everyone present:

```
if averageTop    < highest pre-game master score:  averageTop    = that score
if averageBottom > lowest  pre-game master score:  averageBottom = that score
```

The result is stored as the game's `highestPoint` and `lowestPoint`.

> These are carried as full-precision `double` values. The spreadsheet displays
> them rounded to one decimal, so hand-checking against the sheet can differ in
> the last digit.

### 3. Each finish position maps to a game score

Finish positions are spread linearly across the range: 1st place receives
`highestPoint`, last place receives `lowestPoint`, and everyone else sits at an
even increment between.

```
gameScore = highestPoint − (finish − 1) × (highestPoint − lowestPoint) / (N − 1)
```

**Ties** are recorded as fractional positions. Two players tied for first are
both entered as `1.5`, which lands them exactly halfway between the 1st- and
2nd-place scores — the correct average of the positions they shared. This falls
out of the formula for free; no special-casing is needed.

### 4. Game scores roll up into the master score

This is the part that makes the score responsive without making it jumpy.

A player's results are sorted by **gap** — the distance in game IDs between the
game being scored and the result in question:

```
gap = currentGameId − resultGameId
```

Note that the gap counts **games the group played**, not games *you* played. Sit
out three weeks and your results age just as fast as everyone else's.

Results then fall into three buckets, with `W = RECENT_WINDOW_SIZE = 8`
(roughly four weeks at two games per week):

| Bucket      | Condition        | Contribution                          |
| ----------- | ---------------- | ------------------------------------- |
| **Recent**  | `gap ≤ 8`        | each result counts **individually**   |
| **Mid**     | `8 < gap < 16`   | all results collapse to **one** value (their mean) |
| **Old**     | `gap ≥ 16`       | all results collapse to **one** value (their mean) |

The master score is the mean of those contributions:

```
n = (number of recent results) + (1 if mid bucket non-empty) + (1 if old bucket non-empty)

masterScore = ( Σ recent scores  +  mean(mid)  +  mean(old) ) / n
```

The effect: your last ~8 games each pull with full weight, while everything
older is compressed into at most two data points. Recent form dominates, but
history still anchors you — and a single bad night among eight cannot tank you.

A player with no qualifying results resets to 50 and is dropped from the
ranking.

### 5. The one-year window

With `LIMIT_TO_A_YEAR = true`, results older than one year are excluded outright.

The cutoff is measured from **today** (or from the date given to `--as-of`), not
from the date of the most recent game. This matters during off-season gaps: if
the last game was played in November and you run the tool in March, results from
the previous February have genuinely aged out and must not count.

Because the forward pass scores each game as of *that game's* date, a final
recalculation pass runs after the loop using the reference date, so the
published standings always reflect the window as of now.

### Worked example

Real numbers from game #447 — 20 players:

```
Average master score, top 25% (5 players)      66.4
Average master score, bottom 25% (5 players)   36.0

Ceiling:  66.4 + 10  =  76.4
Floor:    36.0 − 10  =  26.0  →  clamped to 25.5
                                 (lowest player sat at 25.5, so the floor
                                  drops to include them)

Increment: (76.4 − 25.5) / (20 − 1) = 2.679
```

Which produces:

| Finish | Calculation          | Game score |
| ------ | -------------------- | ---------- |
| 1      | 76.4 − 0 × 2.679     | **76.4**   |
| 1.5    | 76.4 − 0.5 × 2.679   | **75.1**   |
| 3      | 76.4 − 2 × 2.679     | **71.0**   |
| 5      | 76.4 − 4 × 2.679     | **65.7**   |
| 20     | 76.4 − 19 × 2.679    | **25.5**   |

Now suppose a player finished 3rd (game score 71.0) and their recent history is:

```
Recent (gap ≤ 8):   68.2, 71.0, 64.5, 70.1        → 4 individual values
Mid    (gap 9–15):  66.0, 69.4                    → mean = 67.7  (1 value)
Old    (gap ≥ 16):  61.2, 63.8, 59.9              → mean = 61.6  (1 value)

n = 4 + 1 + 1 = 6
masterScore = (68.2 + 71.0 + 64.5 + 70.1 + 67.7 + 61.6) / 6 = 67.2
```

### Tuning constants

Set these in `config.properties` under the `scoring.` prefix; any key you omit
falls back to the default below, so an unchanged file behaves as it always has.
`KobConfig` holds the parsed values and `ScoringEngine` takes them explicitly:

| Property                   | Default | Meaning                                                   |
| -------------------------- | ------- | --------------------------------------------------------- |
| `scoring.initial.score`    | `50`    | Starting master score for a new or returning player        |
| `scoring.minimum.players`  | `9`     | Smaller games are shown but not scored                     |
| `scoring.range.margin`     | `10`    | Padding above/below the field so the edges can still move  |
| `scoring.recent.window`    | `8`     | Bucket width in games; recent ≤ 8, mid 9–15, old ≥ 16      |
| `scoring.quartile.divisor` | `4`     | Divisor for the top/bottom sample (4 → quartiles)          |
| `scoring.limit.to.year`    | `true`  | Whether results older than a year are discarded            |

A malformed value is reported on stderr and the default used, so a typo cannot
take the scheduled run down.

---

## Tiers and winners

King of the Beach runs on courts of four. The dashboard groups each game into
tiers of four by finish position:

```
numTiers   = max(1, N / 4)
playerTier = min((finish − 1) / 4 + 1, numTiers)
```

A **winner** is anyone who took their court — finish positions 1, 5, 9, 13, …
(that is, `(finish − 1) % 4 == 0`). The Games tab lists winners in tier order,
tier 1 first.

Tiers are a presentation concept only. They do not feed into scoring — the score
formula is purely positional across the whole field.

---

## Spreadsheet structure

The workbook holds several sheets:

**`Game Results`** — the source of truth. One row per game.

| Col A   | Col B        | Col C onward                       |
| ------- | ------------ | ---------------------------------- |
| Game ID | Date (ISO)   | One column per player; cell holds their finish position |

**`Game Input`** — staging area for entering new games. See below.

**`Computed Scores`** — the score cache: `Game ID | Player | Score`, one row per
player per game. Written after every run. Editing a value here overrides the
computed score for that game (unless `Sheet8` has one), and the override survives future runs — useful for
correcting a historical result without rewriting the source data.

**`Ranking`**, **`Statistics`**, **`MasterScores`** — generated output.

**`Sheet8`** — the official scores for games 295 to 445, from the original
spreadsheet. Every run reads them, and they win over both the formula and
`Computed Scores`. Keep this sheet: a run stops if it finds no scores there.
`--compare` also uses it to measure the engine against.

---

## Adding new games

Enter results in the **`Game Input`** sheet, one column per game:

| Players          | G455                       | G456       |
| ---------------- | -------------------------- | ---------- |
| Date             | 2026-09-02                 | 2026-09-05 |
| Ready            | yes                        |            |
| Status           | *(filled in by the import)* |            |
| Chris Mitchell   | 1.5                        | 4          |
| Brandon Burnside | 1.5                        | 2          |

1. Put the game ID in row 1, the date (`YYYY-MM-DD`), and each finish.
2. When **every** finish is in, type `yes` in the **Ready** row.
3. The next scheduled run imports it. To import right away, run the workflow
   from the Actions tab.
4. Check the **Status** row for the result, or for what needs fixing.

`Date`, `Ready` and `Status` are found by their label in column A, so they can
sit on any row. The import adds any that are missing.

A ready game is checked as a whole, and nothing is written unless it passes:

- the date is valid and not in the future
- the game ID is new, and is not in two columns
- every finish is a number, and no player is listed twice
- finishes fill places 1 to N with no gap. A tie can be entered as the average
  (`1.5, 1.5, 3`) or as the shared place (`1, 1, 3`); Status points out the latter,
  because it scores differently.

Imported columns are cleared and everything else is left alone, including the
player names. A name that is not in `Game Results` is added as a new player and
called out in Status, which is where a typo will show up.

Games with fewer than 9 players are imported and listed on the Games tab, but do
not affect scores or statistics.

---

## Command line

```bash
java -jar target/kob-1.0-SNAPSHOT.jar [command] [--debug-player "Name"]
```

| Command             | Effect                                                              |
| ------------------- | ------------------------------------------------------------------- |
| *(none)*            | Import staged games, recompute rankings, write the dashboard         |
| `--as-of YYYY-MM-DD`| Rebuild the standings as they were on a given date                   |
| `--compare`         | Score the full history from scratch and report accuracy vs `Sheet8`  |
| `--clear-cache`     | Wipe `Computed Scores` so the next run recomputes; `Sheet8` scores still apply |
| `--migrate-sheet8`  | Preview importing `Sheet8` scores into `Computed Scores` (read-only) |
| `--migrate-sheet8 --apply` | Back up `Computed Scores` to a local CSV, import, verify     |
| `--debug-player "Name"` | Print that player's bucket-by-bucket breakdown; combines with any command |

`--as-of` and `--compare` only read the spreadsheet: they import nothing and
write nothing back. Unrecognised arguments stop the run before it starts.

`--compare` reports per-game mean absolute error, worst single-player deviation,
and an overall MAE against the legacy `Sheet8` values — the quickest way to tell
whether a change to the engine drifted from the historical baseline.

Every run also prints a table for the last five games showing finish order,
pre- and post-game master scores, the score range, and the quartile averages.

---

## The dashboard

Generated as a single self-contained `dashboard.html`:

- **Ranking** — podium plus a sortable, searchable table of current standings.
  Each row carries the places gained or lost (▲/▼) and the score change from the
  last game alone; results expiring between games do not affect them. Also a
  sparkline of the last ten games, games played, home tier, and the date last
  played. Rows are banded in fours to mirror how courts are formed,
  and players on an identical score share a rank.
- **Statistics** — global leaders (most wins, most games, per-tier records) and
  a per-player breakdown.
- **Games** — full history. Each game expands to show tier groupings, winners,
  tier movement, and per-player score deltas. Each is labelled with whether it
  counted and which bucket it currently falls in (recent / mid avg / old avg).
- **Evolution** — an animated bar chart race of the top 10 over time, ending on
  the current ranking, plus
  per-player score and rank charts.

---

## Setup

**Requirements:** Java 21, Maven, a Google Cloud service account.

1. **Create a service account** in the Google Cloud console with the Sheets API
   enabled, and download its JSON key.

2. **Save the key** to `src/main/resources/credentials.json`.
   This path is gitignored — never commit it. `mvn package` copies the key into
   the jar, so do not share the jar either.

3. **Share the spreadsheet** with the service account's `client_email` (found in
   the JSON key), granting **Editor** access. The spreadsheet can live in anyone's
   Google account; only this share is required.

4. **Point the app at the sheet** in `src/main/resources/config.properties`:

   ```properties
   dao.type=GSheet
   gsheet.spreadsheet.id=<spreadsheet id from its URL>
   html.output.path=dashboard.html
   ```

5. **Build and run:**

   ```bash
   mvn package
   java -jar target/kob-1.0-SNAPSHOT.jar
   ```

---

## Automated publishing

`.github/workflows/update-rankings.yml` builds the project, runs it, and deploys
`dashboard.html` to GitHub Pages — twice daily, and on demand from the Actions
tab.

The workflow fails deliberately if the run does not produce a plausible
`dashboard.html`, so a broken run shows up as a red mark rather than silently
redeploying the previous day's standings.

Required one-time setup:

1. **Repository secret** `CREDENTIALS_JSON` — the service account key,
   base64-encoded:

   ```bash
   base64 -i src/main/resources/credentials.json | pbcopy
   ```

   Add it under *Settings → Secrets and variables → Actions*. Paste the
   **base64 output**, not the file contents.

   The workflow validates this before building and fails with a specific
   message if the secret is missing, is not base64, does not decode to JSON,
   or is not a service-account key. It also logs which service account it
   resolved to, which is the address the spreadsheet has to be shared with —
   useful if a later step returns 403.

2. **Enable Pages** under *Settings → Pages*, serving from the `gh-pages` branch
   at root.

The dashboard then lives at `https://<user>.github.io/<repo>/` — a single
stable link. Because the URL never changes, it only has to be shared once; every
later run refreshes what it points at.

### Sharing it

Set `site.base.url` in `config.properties` to that address. The page then carries
OpenGraph tags, so pasting the link into Messenger renders a preview card naming
the current leader and the last game instead of a bare URL. The summary is
rebuilt on every run, so a re-shared link reflects the current standings.

Two caveats worth knowing:

- **Facebook caches link previews aggressively.** A re-pasted URL may show a
  stale card for a while; their sharing debugger can force a rescrape.
- **There is no supported way to post into a Messenger group automatically.**
  Meta's Messenger Platform covers Pages messaging users, not personal group
  threads, so the link still has to be pasted by a person. The stable URL is
  what makes that a one-off rather than a chore.

`site.preview.image` can point at an image for a richer card. Leave it unset
unless the image really exists — a card referencing a missing file renders worse
than one with no image at all.

---

## Project layout

```
src/main/java/
├── kob/
│   ├── KOB.java                  Entry point, forward pass over history, CLI
│   ├── ScoringEngine.java        The scoring maths as pure functions
│   ├── LastGameEffect.java       What the last game did to the ranking
│   ├── KobConfig.java            Tunable parameters loaded from properties
│   └── StatisticsComputer.java   Global and per-player statistics
├── dto/
│   ├── Game.java                 A session: id, date, score range
│   ├── Player.java               A player and their current master score
│   └── Result.java               One player's finish in one game
└── dao/
    ├── DaoFactory.java           Selects the GSheet or JDBC backend
    ├── HtmlWriter.java           Builds the dashboard
    ├── daoInterface/             Backend-agnostic contracts
    ├── daoGSheet/                Google Sheets implementation
    └── daoJdbc/                  SQL implementation (secondary)
```

Switch backends with `dao.type` in `config.properties`. The Google Sheets path
is the maintained one; the JDBC path does not implement the score cache or game
input staging.

---

## Tests

```bash
mvn test
```

JUnit 5 covers the scoring rules directly, since `ScoringEngine` is pure: the
score range and both of its clamps, the finish-to-score mapping including
fractional tie positions, all three recency buckets and their boundaries at
gap 8 and gap 16, the one-year cutoff tracking the reference date, config
parsing and fallback, and name normalisation.

The importer and the results loader are tested against an in-memory sheet.

One test pins behaviour that is *current* rather than *correct*, and says so in
its name — see Known quirks below.

---

## Known quirks

**Score cache versus engine changes.** `Computed Scores` is replayed over the
forward pass, so cached values win over freshly computed ones. After changing
the scoring rules, run `--clear-cache` — otherwise the old numbers persist and
the dashboard will appear not to have picked up the change. The same goes for
correcting or backfilling an old game. Clearing also drops manual overrides, but not the imported `Sheet8` scores.

**A tiny field collapses the score floor to zero.** When a game has fewer
players than `scoring.quartile.divisor`, the quartile sample is empty and both
ends of the range start at zero. The ceiling is then clamped up to the best
player, but the floor is only ever clamped *downward*, so it stays at zero
instead of rising to the weakest player. The attendance gate makes this
unreachable in practice; `ScoringEngineTest.tinyFieldCollapsesFloor` pins the
behaviour so a future change to the gate cannot introduce it silently.
