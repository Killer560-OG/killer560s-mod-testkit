package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch featC-1108 (killer560, 2026-11-08: every dungeon feature other mods have that we lack): Puzzle HUD, Reparty and
 * Watcher Helper. Each case feeds the real signals the features read (tab list puzzle rows, chat lines, a held movement key)
 * and asserts the drawn rows, the title, the chat line and the exact commands on the wire, so a feature that never acted fails.
 */
final class HxFeatC1108Cases {

    private static final String PUZZLE = "puzzlehud.PuzzleHudFeature";
    private static final String PUZZLE_CFG = "puzzlehud.PuzzleHudConfig";
    private static final String RP = "reparty.RepartyFeature";
    private static final String RP_CFG = "reparty.RepartyConfig";
    private static final String WH = "splittimers.WatcherHelper";
    private static final String WH_CFG = "splittimers.WatcherHelperConfig";
    private static final String BC_CFG = "bloodcamp.BloodCampConfig";
    private static final String TIDY = "chattidy.ChatTidy";
    private static final String DONE = "\u2714";
    private static final String FAIL = "\u2716";
    private static final String OPEN = "\u2726";

    private HxFeatC1108Cases() {
    }

    static void register(Session s) {
        s.test("1108-puzzlehud-rows", HxFeatC1108Cases::puzzleRows);
        s.test("1109-puzzlehud-funnymap", HxFeatC1108Cases::puzzleFunnyMap);
        s.test("1118-puzzlehud-stale", HxFeatC1108Cases::puzzleStale);
        s.test("1127-puzzlehud-blaze-alias", HxFeatC1108Cases::puzzleBlazeAlias);
        s.test("1126-puzzlehud-tabnames", HxFeatC1108Cases::puzzleTabNames);
        s.test("1201-puzzlehud-boss-hide", HxFeatC1108Cases::puzzleBossHide);
        s.test("1208-puzzlehud-blaze-lastkill", c -> blazeLastKill(c, false));
        s.test("1208-puzzlehud-blaze-who", c -> blazeLastKill(c, true));
        s.test("1108-reparty-run", HxFeatC1108Cases::repartyRun);
        s.test("1108-reparty-notleader", HxFeatC1108Cases::repartyNotLeader);
        s.test("1109-reparty-delay", HxFeatC1108Cases::repartyDelay);
        s.test("1109-reparty-rejoin", HxFeatC1108Cases::repartyRejoin);
        s.test("1109-reparty-settings", HxFeatC1108Cases::repartySettings);
        s.test("1108-reparty-moving", HxFeatC1108Cases::repartyMoving);
        s.test("1108-watcher-helper", HxFeatC1108Cases::watcherHelper);
        s.test("1208-watcher-predict-end", HxFeatC1108Cases::watcherPredictEnd);
        s.test("1210-campends-timelines", HxFeatC1108Cases::campEndsTimelines);
    }

    // ---- Puzzle HUD ---------------------------------------------------------------------------------------------------

    private static List<Map<String, String>> puzzles(String water, String boulder) {
        return List.of(Map.of("name", "Water Board", "state", "\u00a7r" + water), Map.of("name", "Boulder", "state", "\u00a7r" + boulder));
    }

    @SuppressWarnings("unchecked")
    private static List<String> rows(Session c) {
        return (List<String>) c.onClient(mc -> Mod.staticCall(PUZZLE, "rowsForTest"));
    }

    private static String rowOf(Session c, String name) {
        return rows(c).stream().filter(r -> r.contains(name)).findFirst().orElse("(no row for " + name + ": " + rows(c) + ")");
    }

    private static String header(Session c) {
        return (String) c.onClient(mc -> Mod.staticCall(PUZZLE, "headerForTest"));
    }

    /**
     * untestbugs-1109 (item 7): a puzzle room the map identified is listed at 0:00 before anyone opens it; the clock starts when
     * the tab list names it, and a puzzle the tab list already shows is not listed twice. {@code seedFromMap} is the entry the
     * Funny Map tick calls (cheat build) with the live map's identified puzzle names.
     */
    private static void puzzleFunnyMap(Session c) {
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true).with(PUZZLE_CFG, "ShowTimes", true)) {
            dungeon(c, "puzzles", puzzles("\u00a7e" + OPEN, "\u00a7e" + OPEN));
            c.waitUntil("two open puzzle rows", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).size() == 2, 80);
            run(c, () -> Mod.staticCall(PUZZLE, "seedFromMap", List.of("Teleport Maze", "Water Board"), System.currentTimeMillis()));
            c.waitUntil("the map's puzzle listed", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).toString().contains("Teleport Maze"), 40);
            c.check(rows(c).size() == 3, "Water Board (already in the tab list) was listed twice, or Teleport Maze not once: " + rows(c));
            c.check(rowOf(c, "Teleport Maze").endsWith("0:00"), "the map's puzzle is not at 0:00: " + rowOf(c, "Teleport Maze"));
            c.ctx().waitTicks(60);
            c.check(rowOf(c, "Teleport Maze").endsWith("0:00"), "the clock of a puzzle nobody opened ran: " + rowOf(c, "Teleport Maze"));
            // The tab list names it: the clock starts.
            dungeon(c, "puzzles", List.of(Map.of("name", "Water Board", "state", "\u00a7r" + OPEN),
                    Map.of("name", "Boulder", "state", "\u00a7r" + OPEN), Map.of("name", "Teleport Maze", "state", "\u00a7r" + OPEN)));
            c.waitUntil("the clock of the opened puzzle runs", mc -> !rowOf(c, "Teleport Maze").endsWith("0:00"), 200);
            c.note("seeded row after it was opened: " + rowOf(c, "Teleport Maze"));
        } finally {
            hub(c);
        }
    }

    /**
     * puzzlehud-wrong-1118: on his 5:15 PM run the tab list said "Puzzles: (3)" with three "???" rows and the map held three puzzle
     * rooms, but the HUD listed five: the previous run's Boulder and Lower Blaze (seeded from the old grid on the world-change tick,
     * before the map reset) were never dropped. The names of the run before are seeded, then the names of this run: only this run's rows stay.
     */
    private static void puzzleStale(Session c) {
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            dungeon(c, "puzzles", List.of(Map.of("name", "Tic Tac Toe", "state", "§r" + OPEN)));
            c.waitUntil("a row drawn", mc -> !((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).isEmpty(), 80);
            run(c, () -> Mod.staticCall(PUZZLE, "seedFromMap", List.of("Boulder", "Tic Tac Toe", "Lower Blaze"), System.currentTimeMillis()));
            c.check(rows(c).size() == 3, "first run's rows: " + rows(c));
            run(c, () -> Mod.staticCall(PUZZLE, "seedFromMap", List.of("Water Board", "Ice Fill", "Tic Tac Toe"), System.currentTimeMillis()));
            List<String> now = rows(c);
            c.check(now.size() == 3, "second run lists " + now.size() + " rows, expected its own 3: " + now);
            for (String stale : List.of("Boulder", "Lower Blaze")) {
                c.check(now.stream().noneMatch(r -> r.contains(stale)), "stale " + stale + " still listed: " + now);
            }
            for (String own : List.of("Water Board", "Ice Fill", "Tic Tac Toe")) {
                c.check(now.stream().anyMatch(r -> r.contains(own)), own + " missing: " + now);
            }
            c.check(header(c).equals("Puzzles 0/3"), "header " + header(c));
        } finally {
            hub(c);
        }
    }

    /**
     * puzzlehud-blaze-dup-1127: the tab list names the blaze puzzle "Higher Or Lower", the map names its room "Lower Blaze" or
     * "Higher Blaze": one row (the room's name, the tab list's state), and every other puzzle is still one row each.
     */
    private static void puzzleBlazeAlias(Session c) {
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            dungeon(c, "puzzles", List.of(Map.of("name", "Higher Or Lower", "state", "§r§e" + OPEN),
                    Map.of("name", "Water Board", "state", "§r§e" + OPEN)));
            c.waitUntil("two rows", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).size() == 2, 80);
            for (String room : List.of("Lower Blaze", "Higher Blaze")) {
                run(c, () -> Mod.staticCall(PUZZLE, "seedFromMap", List.of(room, "Water Board", "Quiz"), System.currentTimeMillis()));
                List<String> now = rows(c);
                c.check(now.size() == 3, room + " made " + now.size() + " rows, expected Blaze + Water Board + Quiz: " + now);
                c.check(now.stream().filter(r -> r.contains("Blaze") || r.contains("Higher Or Lower")).count() == 1,
                        "the blaze puzzle is not exactly one row: " + now);
                c.check(rowOf(c, room).contains(OPEN), "the blaze row lost its tab list state: " + now);
            }
            dungeon(c, "puzzles", List.of(Map.of("name", "Higher Or Lower", "state", "§r§a" + DONE),
                    Map.of("name", "Water Board", "state", "§r§e" + OPEN)));
            c.waitUntil("blaze done", mc -> rowOf(c, "Higher Blaze").contains(DONE), 80);
            c.check(rows(c).size() == 3 && header(c).equals("Puzzles 1/3"), "after solve: " + rows(c) + " " + header(c));
        } finally {
            hub(c);
        }
    }

    /**
     * puzzlehud-1208: the last blaze dies while the tab list still reads open: the row finishes that tick (timer frozen), a stale
     * open poll right after does not restart it, and with {@code who} the nearest player (here the test player, standing at the
     * blaze) is named though Hypixel sends no solved line for this puzzle.
     */
    private static void blazeLastKill(Session c, boolean who) {
        String solver = "puzzlesolvers.BlazeSolverFeature";
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            List<Map<String, String>> open = List.of(Map.of("name", "Higher Or Lower", "state", "§r§e" + OPEN));
            dungeon(c, "puzzles", open);
            c.waitUntil("blaze row open", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).size() == 1, 80);
            c.check(rowOf(c, "Higher Or Lower").contains(OPEN), "row not open: " + rows(c));
            c.ctx().waitTicks(25);
            String name = c.onClient(mc -> {
                var stand = new net.minecraft.world.entity.decoration.ArmorStand(mc.level, 0, 0, 0);
                stand.setPos(mc.player.position());
                stand.setId(987650);
                mc.level.addEntity(stand);
                Mod.setField(solver, "orderedBlazes", new java.util.ArrayList<>(List.of(stand)));
                Mod.setField(solver, "settled", true);
                Mod.setField(solver, "sawList", false);
                Mod.setField(solver, "lastKillSent", false);
                Mod.staticCall(solver, "checkLastKill");
                Object stillOpen = Mod.field(solver, "lastKillSent");
                stand.discard();
                Mod.staticCall(solver, "checkLastKill");
                Object sent = Mod.field(solver, "lastKillSent");
                return stillOpen + "/" + sent + "/" + mc.player.getName().getString();
            });
            String[] parts = name.split("/");
            c.check(parts[0].equals("false") && parts[1].equals("true"), "last-kill hook did not act: " + name);
            String row = rowOf(c, "Higher Or Lower");
            c.check(row.contains(DONE), "row not finished by the kill while the tab says open: " + rows(c));
            c.check(!who || row.contains(parts[2]), "completer " + parts[2] + " not shown: " + row);
            // A stale open tab poll right after the kill must not restart the clock.
            dungeon(c, "puzzles", open);
            c.ctx().waitTicks(30);
            String later = rowOf(c, "Higher Or Lower");
            c.check(later.contains(DONE) && later.equals(row), "stale open poll changed the row: " + row + " -> " + later);
        } finally {
            run(c, () -> {
                Mod.setField("puzzlesolvers.BlazeSolverFeature", "orderedBlazes", new java.util.ArrayList<>());
                Mod.setField("puzzlesolvers.BlazeSolverFeature", "settled", false);
                Mod.setField("puzzlesolvers.BlazeSolverFeature", "sawList", false);
                try {
                    Mod.setField("puzzlesolvers.BlazeSolverFeature", "lastAlive", null);
                } catch (AssertionError ignored) {
                    // a jar without the completer name has no such field
                }
            });
            hub(c);
        }
    }

    /**
     * puzzle-count-1of6-1126 (his 8:56 PM F7: "Puzzles 1/6" with five puzzles): the map names the blaze puzzle "Higher Blaze"
     * (or "Lower Blaze"), the tab list "Higher Or Lower", and the seeded map row was a second, never-solved row. Every map
     * puzzle name must give the tab list's name, and the HUD must count each puzzle once.
     */
    private static void puzzleTabNames(Session c) {
        // Map (room database) name -> tab list name, for every puzzle room.
        Map<String, String> pairs = new java.util.LinkedHashMap<>();
        for (String same : List.of("Boulder", "Creeper Beams", "Ice Fill", "Ice Path", "Quiz", "Teleport Maze", "Three Weirdos",
                "Tic Tac Toe", "Water Board", "Bomb Defuse")) {
            pairs.put(same, same);
        }
        pairs.put("Higher Blaze", "Higher Or Lower");
        pairs.put("Lower Blaze", "Higher Or Lower");
        for (Map.Entry<String, String> e : pairs.entrySet()) {
            Object got = c.onClient(mc -> Mod.staticCall("scorecalc.ScoreCalculatorFeature", "tabPuzzleName", e.getKey()));
            c.check(e.getValue().equals(got), "map name " + e.getKey() + " gives tab name " + got + ", expected " + e.getValue());
        }
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            for (String blaze : List.of("Higher Blaze", "Lower Blaze")) {
                dungeon(c, "puzzles", List.of(Map.of("name", "Higher Or Lower", "state", "§r§a" + DONE),
                        Map.of("name", "Creeper Beams", "state", "§r§e" + OPEN),
                        Map.of("name", "Ice Fill", "state", "§r§e" + OPEN),
                        Map.of("name", "Three Weirdos", "state", "§r§e" + OPEN),
                        Map.of("name", "Water Board", "state", "§r§e" + OPEN)));
                c.waitUntil("five tab rows", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).size() == 5, 80);
                run(c, () -> Mod.staticCall(PUZZLE, "seedFromMap", List.of(blaze, "Creeper Beams", "Ice Fill", "Three Weirdos",
                        "Water Board"), System.currentTimeMillis()));
                c.ctx().waitTicks(10);
                List<String> now = rows(c);
                c.note(blaze + ": header " + header(c) + ", rows " + now);
                c.check(now.size() == 5, blaze + " on the map: " + now.size() + " rows, expected 5: " + now);
                c.check(header(c).equals("Puzzles 1/5"), blaze + " on the map: header " + header(c) + ", expected Puzzles 1/5");
                c.check(now.stream().filter(r -> r.contains("Blaze") || r.contains("Higher Or Lower")).count() == 1,
                        blaze + " on the map: blaze rows " + now);
            }
        } finally {
            hub(c);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> drawn(Session c) {
        return (List<String>) c.onClient(mc -> Mod.staticCall(PUZZLE, "drawnRowsForTest"));
    }

    /** puzzlehud-1201: drawn in a run, gone in the boss with Hide In Boss (default ON), drawn in the boss with it off, gone in the hub. */
    private static void puzzleBossHide(Session c) {
        boolean boss = false;
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            c.check(Boolean.TRUE.equals(c.onClient(mc -> Mod.get(PUZZLE_CFG, "isHideInBoss"))), "Hide In Boss is not ON by default");
            dungeon(c, "puzzles", puzzles("§e" + OPEN, "§e" + OPEN));
            c.waitUntil("two puzzle rows drawn in the run", mc -> ((List<?>) Mod.staticCall(PUZZLE, "drawnRowsForTest")).size() == 2, 80);
            c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "toggleSimOverride"));
            boss = true;
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "isBossPhaseActive")), "boss phase did not turn on");
            c.ctx().waitTicks(15);
            c.check(rows(c).size() == 2, "the rows were dropped in the boss (only the drawing must hide): " + rows(c));
            c.check(drawn(c).isEmpty(), "Hide In Boss ON still draws in the boss: " + drawn(c));
            try (Settings off = new Settings(c).with(PUZZLE_CFG, "HideInBoss", false)) {
                c.check(drawn(c).size() == 2, "Hide In Boss OFF does not draw in the boss: " + drawn(c));
            }
            c.check(drawn(c).isEmpty(), "Hide In Boss back ON still draws in the boss: " + drawn(c));
            c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "toggleSimOverride"));
            boss = false;
            c.waitUntil("drawn again after the boss", mc -> ((List<?>) Mod.staticCall(PUZZLE, "drawnRowsForTest")).size() == 2, 40);
            hub(c);
            c.ctx().waitTicks(15);
            c.check(drawn(c).isEmpty(), "still drawn in the hub: " + drawn(c));
        } finally {
            if (boss) {
                c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "toggleSimOverride"));
            }
            hub(c);
        }
    }

    private static void puzzleRows(Session c) {
        // Off: the tab list names two puzzles and nothing is drawn.
        dungeon(c, "puzzles", puzzles("\u00a7e" + OPEN, "\u00a7e" + OPEN));
        c.ctx().waitTicks(30);
        c.check(rows(c).isEmpty(), "Puzzle HUD OFF still built rows: " + rows(c));
        try (Settings set = new Settings(c).with(PUZZLE_CFG, "Enabled", true)) {
            dungeon(c, "puzzles", puzzles("\u00a7e" + OPEN, "\u00a7e" + OPEN));
            c.waitUntil("two open puzzle rows", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).size() == 2, 80);
            c.check(header(c).equals("Puzzles 0/2"), "header " + header(c));
            c.check(rowOf(c, "Water Board").contains(OPEN), "open row " + rows(c));
            // Water Board is solved by HxMateA, Boulder failed by HxMateB: state from the tab list, who from chat.
            dungeon(c, "puzzles", puzzles("\u00a7a" + DONE, "\u00a7c" + FAIL));
            c.hx().chat("PUZZLE SOLVED! HxMateA tied Water Board! Good job!");
            c.hx().chat("PUZZLE FAIL! HxMateB was fooled by Boulder! Yikes!");
            c.waitUntil("done and failed rows with who", mc -> {
                List<?> r = (List<?>) Mod.staticCall(PUZZLE, "rowsForTest");
                return r.size() == 2 && r.toString().contains("HxMateA") && r.toString().contains("HxMateB");
            }, 120);
            c.check(header(c).equals("Puzzles 1/2"), "header after solve " + header(c));
            String water = rowOf(c, "Water Board");
            String boulder = rowOf(c, "Boulder");
            c.check(water.contains(DONE) && water.contains("HxMateA") && water.matches(".*\\d:\\d\\d$"), "done row " + water);
            c.check(boulder.contains(FAIL) && boulder.contains("HxMateB"), "failed row " + boulder);
            c.note("header " + header(c) + ", rows " + rows(c));
            // Puzzle Solvers off drops the names, Puzzle Times off drops the clock.
            run(c, () -> {
                Mod.with(PUZZLE_CFG, "ShowWho", false);
                Mod.with(PUZZLE_CFG, "ShowTimes", false);
            });
            dungeon(c, "puzzles", puzzles("\u00a7a" + DONE, "\u00a7c" + FAIL));
            c.waitUntil("rows without who and time", mc -> !((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).toString().contains("HxMateA"), 80);
            c.check(!rowOf(c, "Water Board").matches(".*\\d:\\d\\d$"), "time still shown: " + rows(c));
            run(c, () -> {
                Mod.set(PUZZLE_CFG, "setShowWho", true);
                Mod.set(PUZZLE_CFG, "setShowTimes", true);
            });
            // Leaving the dungeon clears the rows.
            hub(c);
            c.waitUntil("rows cleared outside a dungeon", mc -> ((List<?>) Mod.staticCall(PUZZLE, "rowsForTest")).isEmpty(), 60);
        }
    }

    // ---- Reparty --------------------------------------------------------------------------------------------------------

    private static void partyList(Session c, String leader) {
        c.hx().chat("Party Members (3)");
        c.hx().chat("Party Leader: [MVP+] " + leader + " \u25cf");
        c.hx().chat("Party Moderators: HxMateA \u25cf");
        c.hx().chat("Party Members: [VIP] HxMateB \u25cf ");
    }

    private static List<String> chat(Session c) {
        @SuppressWarnings("unchecked")
        List<String> raw = c.onClient(mc -> (List<String>) Mod.staticCall(TIDY, "testChatLines", 30));
        return raw;
    }

    private static void repartyRun(Session c) {
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true)) {
            hub(c);
            run(c, () -> Mod.staticCall(RP, "reset"));
            run(c, () -> Mod.staticCall(RP, "start"));
            c.waitUntil("party list sent", mc -> c.commands().contains("party list"), 60);
            c.check(!c.commands().contains("party disband"), "disband went before the list was read");
            partyList(c, self(c));
            c.waitUntil("disband sent", mc -> c.commands().contains("party disband"), 100);
            c.waitUntil("invite sent", mc -> c.commands().stream().anyMatch(s -> s.startsWith("party invite")), 100);
            List<String> cmds = c.commands().stream().filter(s -> s.startsWith("party")).toList();
            c.check(cmds.equals(List.of("party list", "party disband", "party invite HxMateA HxMateB")), "commands on the wire: " + cmds);
            c.note("wire: " + cmds);
        }
    }

    private static void repartyNotLeader(Session c) {
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true)) {
            hub(c);
            run(c, () -> Mod.staticCall(RP, "reset"));
            run(c, () -> Mod.staticCall(RP, "start"));
            c.waitUntil("party list sent", mc -> c.commands().contains("party list"), 60);
            partyList(c, "HxMateA");
            c.waitUntil("not-leader line", mc -> chat(c).stream().anyMatch(l -> l.contains("Only the party leader")), 100);
            c.ctx().waitTicks(40);
            c.check(c.commands().stream().noneMatch(s -> s.startsWith("party disband") || s.startsWith("party invite")),
                    "a non-leader sent " + c.commands());
        }
        // Switch OFF: /rp says so and sends nothing.
        run(c, () -> Mod.staticCall(RP, "start"));
        c.ctx().waitTicks(20);
        c.check(c.commands().stream().noneMatch(s -> s.equals("party list")) || c.commands().stream().filter(s -> s.equals("party list")).count() == 1,
                "Reparty OFF sent a second party list");
        c.check(chat(c).stream().anyMatch(l -> l.contains("Reparty is off")), "no 'Reparty is off' line");
    }

    private static void repartyDelay(Session c) {
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true).with(RP_CFG, "InviteDelay", 4.0)) {
            hub(c);
            run(c, () -> Mod.staticCall(RP, "reset"));
            run(c, () -> Mod.staticCall(RP, "start"));
            c.waitUntil("party list sent", mc -> c.commands().contains("party list"), 60);
            partyList(c, self(c));
            c.waitUntil("disband sent", mc -> c.commands().contains("party disband"), 100);
            long d0 = System.currentTimeMillis(); // wall clock: the delay is wall time, a loaded client runs 60 ticks in more than 3 s
            while (System.currentTimeMillis() - d0 < 3000 && c.commands().stream().noneMatch(s -> s.startsWith("party invite"))) {
                c.ctx().waitTicks(2);
            }
            c.check(c.commands().stream().noneMatch(s -> s.startsWith("party invite")) || System.currentTimeMillis() - d0 >= 3800,
                    "invite went " + (System.currentTimeMillis() - d0) + " ms after the disband with a 4 s delay: " + c.commands());
            c.waitUntil("invite sent after the 4 s delay", mc -> c.commands().stream().anyMatch(s -> s.startsWith("party invite")), 100);
        }
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true).with(RP_CFG, "InviteDelay", 0.0)) {
            hub(c);
            run(c, () -> Mod.staticCall(RP, "reset"));
            run(c, () -> Mod.staticCall(RP, "start"));
            c.waitUntil("party list sent", mc -> c.commands().contains("party list"), 60);
            partyList(c, self(c));
            c.waitUntil("disband sent", mc -> c.commands().contains("party disband"), 100);
            c.waitUntil("invite right behind the disband at delay 0", mc -> c.commands().stream().anyMatch(s -> s.startsWith("party invite")), 40);
            c.note("delay: 4 s held the invite back 3 s+, 0 s sent it behind the disband");
        }
    }

    private static final String LEADER = "HxLeader";

    /** The party list (leader, A, B) read by the tracker, then one more line so Reparty's member snapshot is refreshed. */
    private static void rejoinParty(Session c) {
        run(c, () -> Mod.staticCall(RP, "reset"));
        partyList(c, LEADER);
        c.hx().chat("You are in a party.");
        c.ctx().waitTicks(10);
    }

    private static int accepts(Session c, String who) {
        return (int) c.commands().stream().filter(s -> s.equals("party accept " + who)).count();
    }

    private static void repartyRejoin(Session c) {
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true).with(RP_CFG, "AutoRejoin", true).with(RP_CFG, "RejoinWindow", 60)) {
            hub(c);
            long t0 = System.currentTimeMillis(); // real clock: the accept expiry in step() uses it
            // A stranger invites after the leader disbanded: refused. The leader inside the window: accepted, once.
            rejoinParty(c);
            run(c, () -> Mod.staticCall(RP, "onLine", "[MVP+] " + LEADER + " has disbanded the party!", t0));
            run(c, () -> Mod.staticCall(RP, "onLine", "[VIP] HxStranger has invited you to join their party!", t0 + 5_000L));
            c.ctx().waitTicks(30);
            c.check(c.commands().stream().noneMatch(s -> s.startsWith("party accept")), "accepted a stranger: " + c.commands());
            run(c, () -> Mod.staticCall(RP, "onLine", "[MVP+] " + LEADER + " has invited you to join their party!", t0 + 30_000L));
            c.waitUntil("accepted the leader's invite inside the window", mc -> accepts(c, LEADER) == 1, 60);
            run(c, () -> Mod.staticCall(RP, "onLine", "[MVP+] " + LEADER + " has invited you to join their party!", t0 + 31_000L));
            c.ctx().waitTicks(30);
            c.check(accepts(c, LEADER) == 1, "accepted the same disband twice: " + c.commands());

            // After the window: refused (61 s with a 60 s window).
            rejoinParty(c);
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has disbanded the party!", t0));
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has invited you to join their party!", t0 + 61_000L));
            c.ctx().waitTicks(30);
            c.check(accepts(c, LEADER) == 1, "accepted an invite after the window: " + c.commands());

            // A disband by someone who was not in the party arms nothing, even if a member then invites.
            rejoinParty(c);
            run(c, () -> Mod.staticCall(RP, "onLine", "[MVP] HxStranger has disbanded the party!", t0));
            run(c, () -> Mod.staticCall(RP, "onLine", "HxMateA has invited you to join their party!", t0 + 2_000L));
            c.ctx().waitTicks(30);
            c.check(accepts(c, "HxMateA") == 0, "accepted after a disband by a non-member: " + c.commands());

            // A shorter window is honored: 10 s, invite at 11 s refused, at 9 s accepted.
            run(c, () -> Mod.set(RP_CFG, "setRejoinWindow", 10));
            long t1 = System.currentTimeMillis(); // fresh: a slow client must not outlive the accept expiry
            rejoinParty(c);
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has disbanded the party!", t1));
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has invited you to join their party!", t1 + 11_000L));
            c.ctx().waitTicks(30);
            c.check(accepts(c, LEADER) == 1, "10 s window accepted at 11 s: " + c.commands());
            rejoinParty(c);
            long t2 = System.currentTimeMillis();
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has disbanded the party!", t2));
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has invited you to join their party!", t2 + 9_000L));
            c.waitUntil("10 s window accepted at 9 s", mc -> accepts(c, LEADER) == 2, 60);
        }
        // Auto Rejoin OFF: nothing is accepted.
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true).with(RP_CFG, "AutoRejoin", false)) {
            rejoinParty(c);
            int before = accepts(c, LEADER);
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has disbanded the party!", System.currentTimeMillis()));
            run(c, () -> Mod.staticCall(RP, "onLine", LEADER + " has invited you to join their party!", System.currentTimeMillis() + 1_000L));
            c.ctx().waitTicks(30);
            c.check(accepts(c, LEADER) == before, "Auto Rejoin OFF accepted: " + c.commands());
            c.note("rejoin: stranger, window, one-use, non-member disband and OFF all refused; leader inside the window accepted");
        }
    }

    private static void repartySettings(Session c) {
        c.onClient(mc -> {
            Object cfg = Mod.cfg(RP_CFG);
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setAutoRejoin", true);
            Mod.call(cfg, "setInviteDelay", 7.3);
            Mod.call(cfg, "setRejoinWindow", 45);
            Mod.call(cfg, "save");
            return null;
        });
        c.onClient(mc -> Mod.staticCall(RP_CFG, "load"));
        Object[] got = c.onClient(mc -> new Object[]{Mod.get(RP_CFG, "getEnabledRaw"), Mod.get(RP_CFG, "isAutoRejoin"),
                Mod.get(RP_CFG, "getInviteDelay"), Mod.get(RP_CFG, "getRejoinWindow")});
        c.check(Boolean.TRUE.equals(got[0]) && Boolean.TRUE.equals(got[1]), "switches did not survive a reload: " + java.util.Arrays.toString(got));
        c.check(((Number) got[2]).doubleValue() == 7.5, "delay 7.3 should snap to 7.5, got " + got[2]);
        c.check(((Number) got[3]).intValue() == 45, "window lost: " + got[3]);
        c.onClient(mc -> {
            Object cfg = Mod.cfg(RP_CFG);
            Mod.call(cfg, "setInviteDelay", 99.0);
            Mod.call(cfg, "setRejoinWindow", 1);
            return null;
        });
        c.check(((Number) c.onClient(mc -> Mod.get(RP_CFG, "getInviteDelay"))).doubleValue() == 10.0, "delay not clamped to 10");
        c.check(((Number) c.onClient(mc -> Mod.get(RP_CFG, "getRejoinWindow"))).intValue() == 10, "window not clamped to 10");
        c.onClient(mc -> {
            Object cfg = Mod.cfg(RP_CFG);
            Mod.call(cfg, "setEnabled", false);
            Mod.call(cfg, "setAutoRejoin", false);
            Mod.call(cfg, "setInviteDelay", 1.0);
            Mod.call(cfg, "setRejoinWindow", 60);
            Mod.call(cfg, "save");
            return null;
        });
    }

    private static void repartyMoving(Session c) {
        try (Settings set = new Settings(c).with(RP_CFG, "Enabled", true)) {
            hub(c);
            run(c, () -> Mod.staticCall(RP, "reset"));
            c.ctx().runOnClient(mc -> mc.options.keyUp.setDown(true));
            try {
                run(c, () -> Mod.staticCall(RP, "start"));
                c.ctx().waitTicks(40);
                c.check(!c.commands().contains("party list"), "party list sent while a movement key was held (ChatC)");
            } finally {
                c.ctx().runOnClient(mc -> mc.options.keyUp.setDown(false));
            }
            c.waitUntil("party list once standing still", mc -> c.commands().contains("party list"), 160);
        }
    }

    // ---- Watcher Helper -------------------------------------------------------------------------------------------------

    private static void speak(Session c, long speakMs, long totalMs) {
        long t0 = 1_000_000L;
        run(c, () -> {
            Mod.staticCall(WH, "onLine", "Starting in 1 second.", t0 - 1000L);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Ah, you've finally arrived.", t0);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Let's see how you can handle this.", t0 + speakMs);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: You have proven yourself. You may pass.", t0 + totalMs);
        });
    }

    private static void watcherHelper(Session c) {
        dungeon(c);
        // OFF: nothing is shown.
        run(c, () -> Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "", "", 0, 1, 0));
        speak(c, 21_000L, 40_000L);
        c.check(((Number) c.onClient(mc -> Mod.staticCall(WH, "speakMsForTest"))).longValue() == 0L, "Watcher Helper OFF timed the room");
        try (Settings set = new Settings(c).with(WH_CFG, "Enabled", true)) {
            // Four of his real Watchers (logger, 2026-11-16..18): the chat lines and their offsets from the door, speak time, grade.
            Object[][] real = {
                {11_708L, "Vroom", new long[]{0, 7332, 11708, 22562, 25831, 28927, 32058, 34160, 40448, 41999, 45203, 48308, 51458, 51916}},
                {14_960L, "Watcher", new long[]{0, 14960, 21491, 23623, 25736, 27803, 32844, 34949, 37054, 40191, 43286, 45400, 47563, 50623}},
                {15_944L, "Yawn", new long[]{0, 7101, 9938, 12646, 15944, 22018, 25005, 28300, 33218, 36384, 39703, 41605, 44728, 47830, 48299}},
                {18_358L, "Zzz", new long[]{0, 8186, 11732, 14879, 18358, 23212, 25326, 30620, 33737, 36845, 38973, 42111, 45375, 48312, 49378}},
            };
            for (Object[] r : real) {
                long[] at = (long[]) r[2];
                run(c, () -> Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "", "", 0, 1, 0));
                long t0 = 1_000_000L;
                run(c, () -> {
                    Mod.staticCall(WH, "onLine", "Starting in 1 second.", t0 - 1000L);
                    Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Ah, we meet again. As I foresaw...", t0);
                    for (int i = 1; i < at.length - 1; i++) {
                        Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: " + (at[i] == (long) r[0] ? "Let's see how you can handle this." : "Go, fight!"), t0 + at[i]);
                    }
                    Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: You have proven yourself. You may pass.", t0 + at[at.length - 1]);
                });
                String title = c.onClient(mc -> HxAlerts1025Cases.guiTitle(mc));
                c.check(title != null && title.contains((String) r[1]), "real Watcher speak " + r[0] + " ms showed title '" + title + "', not " + r[1]);
            }
            // Cutoffs 14.5 / 15.5 / 16.5 s, both sides of each.
            long[][] cases = {{14_400L, 0}, {14_600L, 1}, {15_400L, 1}, {15_600L, 2}, {16_400L, 2}, {16_600L, 3}, {26_000L, 3}};
            String[] grades = {"Vroom", "Watcher", "Yawn", "Zzz"};
            for (int i = 0; i < cases.length; i++) {
                run(c, () -> Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "", "", 0, 1, 0));
                speak(c, cases[i][0], cases[i][0] + 18_000L);
                String title = c.onClient(mc -> HxAlerts1025Cases.guiTitle(mc));
                c.check(title != null && title.contains(grades[(int) cases[i][1]]), "speak " + cases[i][0] + " ms showed title '" + title + "', not " + grades[(int) cases[i][1]]);
            }
            c.check(chat(c).stream().anyMatch(l -> l.contains("Speak 26.00s, Total 44.00s")), "breakdown line missing: " + chat(c));
            // The Title switch off: the speak time is still timed but no title.
            run(c, () -> Mod.set(WH_CFG, "setSpeedTitle", false));
            run(c, () -> Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "", "", 0, 1, 0));
            speak(c, 21_000L, 30_000L);
            String off = c.onClient(mc -> HxAlerts1025Cases.guiTitle(mc));
            c.check(off == null || !off.contains("Vroom"), "title shown with Watcher Speed Title off: " + off);
            run(c, () -> Mod.set(WH_CFG, "setSpeedTitle", true));
            // Real chat path: the greeting then the speaking line over the wire reads a ~0 s speak time as Vroom.
            run(c, () -> Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "", "", 0, 1, 0));
            run(c, () -> Mod.staticCall(WH, "onLine", "Starting in 1 second.", 1L));
            c.hx().chat("[BOSS] The Watcher: Ah, you've finally arrived.");
            c.ctx().waitTicks(4);
            c.hx().chat("[BOSS] The Watcher: Let's see how you can handle this.");
            c.waitUntil("real chat drove the Vroom title", mc -> {
                String t = HxAlerts1025Cases.guiTitle(mc);
                return t != null && t.contains("Vroom");
            }, 60);
        }
    }

    /** Predict End Camp Time: a 15-mob F7 camp (bar reads fed per kill) re-estimated on every kill; it narrows to the real end. */
    private static void watcherPredictEnd(Session c) {
        dungeon(c);
        long t0 = 2_000_000L;
        long speak = 16_000L;
        long[] kills = {18000, 20300, 22900, 25100, 27800, 30000, 32600, 35100, 37300, 40100, 42400, 44900, 47600, 50000, 52700};
        long done = 53_900L;
        try (Settings set = new Settings(c).with(BC_CFG, "Enabled", true).with(BC_CFG, "PredictEnd", true)) {
            run(c, () -> {
                Mod.staticCall(WH, "onLine", "Starting in 1 second.", t0 - 1000L);
                Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Ah, you've finally arrived.", t0);
            });
            long door = ((Number) c.onClient(mc -> Mod.staticCall(WH, "predictForTest", -1, 15, t0 + 1000L))).longValue();
            c.check(door > t0 + speak, "no estimate from the door line: " + door);
            run(c, () -> Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Let's see how you can handle this.", t0 + speak));
            long[] err = new long[kills.length + 1];
            long first = ((Number) c.onClient(mc -> Mod.staticCall(WH, "predictForTest", 15, 15, t0 + speak))).longValue();
            err[0] = Math.abs(first - (t0 + done));
            String text0 = c.onClient(mc -> (String) Mod.staticCall(WH, "predictTextForTest", t0 + speak));
            c.check(text0.matches("Camp Ends: ~[0-9]+s"), "first estimate text: " + text0);
            for (int i = 0; i < kills.length; i++) {
                int left = 14 - i;
                long now = t0 + kills[i];
                long est = ((Number) c.onClient(mc -> Mod.staticCall(WH, "predictForTest", left, 15, now))).longValue();
                err[i + 1] = Math.abs(est - (t0 + done));
                if (i == 9) {
                    String txt = c.onClient(mc -> (String) Mod.staticCall(WH, "predictTextForTest", now));
                    c.check(txt.matches("Camp Ends: ~[0-9]+s"), "mid-camp text: " + txt);
                }
            }
            c.check(err[0] > 0, "the first estimate was exactly the end (nothing predicted): " + err[0]);
            long late = Math.max(err[11], Math.max(err[12], err[13]));
            c.check(late < err[0] || err[0] < 4000L, "the estimate did not tighten: first error " + err[0] + " ms, last kills " + late + " ms");
            c.check(err[kills.length] <= 3000L, "estimate after the last kill is " + err[kills.length] + " ms from the real end");
            c.check(err[3] <= 12_000L, "estimate after kill 3 is " + err[3] + " ms off");
            run(c, () -> Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: You have proven yourself. You may pass.", t0 + done));
            String after = c.onClient(mc -> (String) Mod.staticCall(WH, "predictTextForTest", t0 + done));
            c.check(after.isEmpty(), "prediction still shown after the camp ended: " + after);
        }
        // OFF (default): the HUD is not enabled in settings.
        c.check(!((Boolean) c.onClient(mc -> Mod.call(Mod.cfg(BC_CFG), "isPredictEnd"))), "Predict End Camp Time is on by default");
    }

    /** Ten recorded camps: floor, speak line, camp end, then "ms:mobs left" off the bar; times in ms from the blood door. */
    private static final String[][] CAMPS = {
            {"F7", "16040", "48744", "22000:15 23000:12 24000:11 26000:10 30000:9 32000:8 34000:7 35000:6 36000:5 40000:4 42000:3 43000:2 46000:1"},
            {"F7", "17449", "55094", "9500:15 23500:13 24500:12 28500:10 31500:9 34500:7 47500:4 48500:3 49500:2 53500:1"},
            {"F7", "14771", "61550", "21000:15 25000:12 27000:11 28000:10 36000:9 38000:8 40000:7 41000:6 45000:5 50000:4 52000:3 56000:2"},
            {"F7", "18659", "59680", "22500:15 23500:13 29500:12 30500:11 31500:10 32500:9 33500:8 49500:4 54500:2 57500:1"},
            {"F7", "17714", "49845", "14000:15 25000:13 26000:11 27000:12 30000:11 31000:10 32000:9 36000:7 40000:6 42000:5 44000:4 46000:3 48000:2 49000:1"},
            {"F7", "18464", "59776", "24000:15 26000:13 27000:12 30000:11 34000:10 35000:9 37000:8 39000:7 40000:6 43000:5 46000:4 48000:3 56000:1"},
            {"M7", "14773", "57631", "27500:15 29500:13 30500:10 31500:9 34500:8 35500:7 38500:6 40500:5 43500:4 45500:3 51500:2 54500:1"},
            {"M7", "15005", "60738", "33500:15 38500:14 45500:12 48500:10 49500:9 50500:7 52500:5 54500:2 59500:1"},
            {"M7", "13842", "49728", "22500:15 24500:14 25500:13 26500:11 27500:10 28500:9 33500:8 35500:7 38500:6 40500:5 43500:4 46500:3 47500:2 49500:1"},
            {"M7", "14983", "64308", "18000:15 26000:14 27000:13 29000:11 30000:10 32000:9 37000:8 38000:7 43000:6 46000:5 47000:4 50000:3 54000:2 58000:1"},
    };

    /** Replays the recorded camps through the predictor every 0.5 s and bounds the mean error of what the HUD would say. */
    private static void campEndsTimelines(Session c) {
        dungeon(c);
        String pred = "splittimers.WatcherEndPredictor";
        long t0 = 5_000_000L;
        try (Settings set = new Settings(c).with(BC_CFG, "Enabled", true).with(BC_CFG, "PredictEnd", true)) {
            double[] sum = new double[2];
            int[] count = new int[2];
            for (String[] camp : CAMPS) {
                int m = camp[0].equals("M7") ? 1 : 0;
                long speak = Long.parseLong(camp[1]);
                long done = Long.parseLong(camp[2]);
                String[] bar = camp[3].split(" ");
                double[] r = c.onClient(mc -> {
                    Mod.staticCall(pred, "reset");
                    Mod.staticCall(pred, "onDoor", t0, camp[0]);
                    double err = 0;
                    int n = 0;
                    int next = 0;
                    int left = -1;
                    boolean spoke = false;
                    for (long t = 0; t < done; t += 500, n++) {
                        if (!spoke && speak <= t) {
                            Mod.staticCall(pred, "onSpeak", t0 + speak);
                            spoke = true;
                        }
                        while (next < bar.length && Long.parseLong(bar[next].split(":")[0]) <= t) {
                            left = Integer.parseInt(bar[next++].split(":")[1]);
                            Mod.staticCall(WH, "predictForTest", left, 15, t0 + t);
                        }
                        long end = ((Number) Mod.staticCall(WH, "predictForTest", left, 15, t0 + t)).longValue();
                        err += Math.abs(end - (t0 + done));
                    }
                    return new double[]{err, n};
                });
                sum[m] += r[0];
                count[m] += (int) r[1];
            }
            double f7 = sum[0] / count[0];
            double m7 = sum[1] / count[1];
            double all = (sum[0] + sum[1]) / (count[0] + count[1]);
            String got = String.format(java.util.Locale.ROOT, "mean error all %.0f ms, F7 %.0f ms, M7 %.0f ms", all, f7, m7);
            System.out.println("[1210-campends-timelines] " + got);
            c.check(all < 5500, "recorded camps: " + got);
            c.check(m7 < 6000, "recorded M7 camps: " + got);
            c.check(f7 < 5500, "recorded F7 camps: " + got);
            // The long intro line moves the estimate 8 s later while he is still talking.
            long[] door = c.onClient(mc -> {
                Mod.staticCall(pred, "reset");
                Mod.staticCall(pred, "onDoor", t0, "F7");
                long plain = ((Number) Mod.staticCall(WH, "predictForTest", -1, 15, t0 + 2000L)).longValue();
                Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: I've knocked down those pillars to go for a more...open concept.", t0 + 3000L);
                long intro = ((Number) Mod.staticCall(WH, "predictForTest", -1, 15, t0 + 3000L)).longValue();
                Mod.staticCall(pred, "reset");
                return new long[]{plain - t0, intro - t0};
            });
            c.check(door[1] - door[0] == 8000L, "long intro moved the estimate " + (door[1] - door[0]) + " ms, not 8000 (" + door[0] + " ms before)");
        }
    }
}
