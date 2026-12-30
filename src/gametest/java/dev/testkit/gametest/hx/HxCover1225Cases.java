package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Coverage gaps of tkcover3 (fullusage-cover-1225).
 * <ul>
 *   <li>1225-hx-breakeraura-commands: every /breakeraura command, its chat answer, the file on disk and the blocks the feature uses.</li>
 *   <li>1225-hx-score-party-lines: the 270 and 300 party lines, with the Score Calculator off and on.</li>
 * </ul>
 */
final class HxCover1225Cases {

    private static final String STORE = "dungeonextras.BreakerAuraStore";
    private static final String AURA = "dungeonextras.BreakerAuraFeature";
    static final String EXTRAS = "dungeonextras.DungeonExtrasConfig";
    private static final String SCORE_CFG = "scorecalc.ScoreCalculatorConfig";
    private static final String SCORE = "scorecalc.ScoreCalculatorFeature";

    private HxCover1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-breakeraura-commands", HxCover1225Cases::breakerCommands);
        s.test("1225-hx-score-party-lines", HxCover1225Cases::scorePartyLines);
    }

    // ---- Breaker Aura -----------------------------------------------------------------------------------------

    /** The Breaker Aura config folder as this case found it, put back on close: files, active config and old saved picks. */
    static final class Folder implements AutoCloseable {
        private final Session c;
        final Path dir;
        private final String active;
        private final List<String> old;
        private final java.util.Map<Path, byte[]> files = new java.util.HashMap<>();

        @SuppressWarnings("unchecked")
        Folder(Session c) throws IOException {
            this.c = c;
            dir = c.onClient(mc -> (Path) Mod.staticCall(STORE, "directory"));
            active = c.onClient(mc -> (String) Mod.get(EXTRAS, "getBreakerAuraConfigFile"));
            old = c.onClient(mc -> List.copyOf((Collection<String>) Mod.get(EXTRAS, "getBreakerAuraSelected")));
            for (Path p : list()) {
                files.put(p, Files.readAllBytes(p));
            }
        }

        private List<Path> list() throws IOException {
            if (!Files.isDirectory(dir)) {
                return List.of();
            }
            try (var s = Files.list(dir)) {
                return s.filter(Files::isRegularFile).toList();
            }
        }

        /** As before the first start of a version that has the folder. */
        void gone() throws IOException {
            drain(c);
            for (Path p : list()) {
                Files.delete(p);
            }
            Files.deleteIfExists(dir);
        }

        @SuppressWarnings("unchecked")
        void oldPicks(List<String> keys) {
            run(c, () -> {
                Set<String> set = (Set<String>) Mod.get(EXTRAS, "getBreakerAuraSelected");
                set.clear();
                set.addAll(keys);
            });
        }

        @Override
        public void close() throws IOException {
            drain(c);
            for (Path p : list()) {
                if (!files.containsKey(p)) {
                    Files.delete(p);
                }
            }
            for (var e : files.entrySet()) {
                Files.createDirectories(dir);
                Files.write(e.getKey(), e.getValue());
            }
            oldPicks(old);
            run(c, () -> {
                Mod.set(EXTRAS, "setBreakerAuraConfigFile", active);
                Mod.call(Mod.cfg(EXTRAS), "save");
                Mod.staticCall(STORE, "load");
            });
            drain(c);
        }
    }

    static void drain(Session c) {
        c.onClient(mc -> Mod.staticCall("shared.SharedWriter", "drain", 5000L));
        c.ctx().waitTicks(3); // what the writer handed back to the client thread has run
    }

    /** Types {@code line} and expects a chat answer holding every one of {@code parts}. */
    static void say(Session c, String line, String... parts) {
        long mark = LogTap.mark();
        type(c, line);
        c.waitUntil(line + " -> a chat line with " + List.of(parts), mc -> !logLines(mark, chatLine(parts)).isEmpty(), 40);
    }

    private static String[] chatLine(String... parts) {
        List<String> all = new ArrayList<>(List.of(parts));
        all.add("[CHAT]");
        return all.toArray(new String[0]);
    }

    @SuppressWarnings("unchecked")
    static Set<String> picks(Session c) {
        return c.onClient(mc -> new LinkedHashSet<>((Set<String>) Mod.call(Mod.staticCall(STORE, "getInstance"), "pickedKeys")));
    }

    /** The blocks the renderer and the breaker use. */
    static int used(Session c) {
        return c.onClient(mc -> ((Collection<?>) Mod.staticCall(AURA, "selectedBlocks")).size());
    }

    static void pick(Session c, String key) {
        boolean added = c.onClient(mc -> {
            Object store = Mod.staticCall(STORE, "getInstance");
            boolean ok = (Boolean) Mod.call(store, "addPick", key);
            Mod.staticCall(AURA, "selectedBlocks"); // the frame drawn before the writer has run
            Mod.call(store, "save");
            return ok;
        });
        c.check(added, "the pick " + key + " was refused");
    }

    static String file(String... keys) {
        return "{\"version\":1,\"picked\":[" + String.join(",", java.util.Arrays.stream(keys).map(k -> "\"" + k + "\"").toList()) + "]}";
    }

    private static void active(Session c, String name) {
        String now = c.onClient(mc -> (String) Mod.get(EXTRAS, "getBreakerAuraConfigFile"));
        c.check(now.equals(name), "the config in use is " + now + ", not " + name);
    }

    private static void breakerCommands(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("Breaker Aura is a cheat feature");
            return;
        }
        try (Folder folder = new Folder(c)) {
            Path a = folder.dir.resolve("cov1225a.json");
            Path b = folder.dir.resolve("cov1225b.json");
            say(c, "/breakeraura config new cov1225a", "Created and using cov1225a.json.");
            active(c, "cov1225a.json");
            c.check(Files.exists(a), "no file " + a);
            c.check(picks(c).isEmpty() && used(c) == 0, "a new config starts with picks: " + picks(c));
            say(c, "/breakeraura config new COV1225A", "A config called cov1225a.json already exists.");
            pick(c, "10,70,10");
            pick(c, "11,70,10");
            pick(c, "12,70,10");
            drain(c);
            c.check(Files.readString(a, StandardCharsets.UTF_8).contains("12,70,10"), "the picks never reached the file");

            say(c, "/breakeraura config new cov1225b", "Created and using cov1225b.json.");
            c.check(picks(c).isEmpty() && used(c) == 0, "the old picks are still used in the new config: " + picks(c));
            long mark = LogTap.mark();
            say(c, "/breakeraura config list", "configs in", "killer560smod-breakeraura/");
            c.check(logLines(mark, "[CHAT]", "> cov1225b.json").size() == 1, "the list does not mark the config in use");
            c.check(logLines(mark, "[CHAT]", "cov1225a.json").size() == 1, "the list does not hold the other config");
            say(c, "/breakeraura config select nothere1225", "No config called nothere1225.json.");
            say(c, "/breakeraura config select ../cov1225a", "Letters, digits, spaces, - _ and . only.");
            active(c, "cov1225b.json");
            say(c, "/breakeraura config select cov1225a", "Using cov1225a.json.");
            c.check(picks(c).size() == 3 && used(c) == 3, "select loaded " + picks(c) + ", used " + used(c));
            say(c, "/breakeraura config delete cov1225a", "Switch to a different config before deleting cov1225a.json.");
            c.check(Files.exists(a), "the refused delete removed the file");
            say(c, "/breakeraura config delete nothere1225", "No config called nothere1225.json.");
            say(c, "/breakeraura config delete cov1225b", "Deleted cov1225b.json.");
            c.check(!Files.exists(b), "the deleted file is still there");

            Files.writeString(a, file("1,70,1", "2,70,2"), StandardCharsets.UTF_8);
            say(c, "/breakeraura reload", "Reloaded 2 picked blocks from cov1225a.json.");
            c.check(used(c) == 2, "after a reload " + used(c) + " blocks are used, not 2");
            Files.writeString(a, "{ not json", StandardCharsets.UTF_8);
            say(c, "/breakeraura reload", "Failed to parse cov1225a.json");
            c.check(used(c) == 0, "a broken file left " + used(c) + " blocks in use");
            run(c, () -> Mod.call(Mod.staticCall(STORE, "getInstance"), "save"));
            drain(c);
            c.check(Files.readString(a, StandardCharsets.UTF_8).equals("{ not json"), "a save wrote over the broken file");
            Files.writeString(a, file("1,70,1", "2,70,2"), StandardCharsets.UTF_8);
            say(c, "/breakeraura reload", "Reloaded 2 picked blocks from cov1225a.json.");
            say(c, "/breakeraura clear", "Cleared 2 picked blocks from cov1225a.json.");
            c.check(used(c) == 0, "after clear " + used(c) + " blocks are used");
            drain(c);
            c.check(!Files.readString(a, StandardCharsets.UTF_8).contains("70"), "clear never reached the file");
            c.note("list, new, select, delete, reload and clear answered and did it");
        }
    }

    // ---- Score Calculator -------------------------------------------------------------------------------------

    private static void scorePartyLines(Session c) {
        Object noPaul = c.onClient(mc -> Mod.enumValue("scorecalc.ScoreCalculatorConfig$PaulMode", "FORCE_OFF"));
        for (boolean calculator : new boolean[]{false, true}) {
            String when = "calculator " + (calculator ? "on" : "off") + ": ";
            try (Settings set = new Settings(c).with(SCORE_CFG, "Enabled", calculator).with(SCORE_CFG, "PaulMode", noPaul)
                    .with(SCORE_CFG, "PreBossWarning", false).with(SCORE_CFG, "CryptReminder", false)
                    .with(SCORE_CFG, "Title270", false).with(SCORE_CFG, "Title300", false)
                    .with(SCORE_CFG, "Party270", true).with(SCORE_CFG, "Party300", true)
                    .with(SCORE_CFG, "Party270Message", "cov 270 line").with(SCORE_CFG, "Party300Message", "cov 300 line")) {
                // 270 first, then 300.
                int at270 = said(c, "cov 270 line");
                int at300 = said(c, "cov 300 line");
                score(c, "75.0");
                c.waitUntil(when + "the 270 line in party chat", mc -> said(c, "cov 270 line") > at270, 100);
                c.check(said(c, "cov 300 line") == at300, when + "the 300 line went out under 300, at " + total(c));
                int low = total(c);
                clearRun(c, 60, "100.0");
                c.waitUntil(when + "the 300 line in party chat", mc -> said(c, "cov 300 line") > at300, 100);
                c.ctx().waitTicks(40);
                c.check(said(c, "cov 270 line") == at270 + 1 && said(c, "cov 300 line") == at300 + 1,
                        when + "not once each: " + c.commands());

                // Straight past both: only the 300 line.
                score(c, "100.0");
                c.waitUntil(when + "the 300 line of a run that jumps past both", mc -> said(c, "cov 300 line") > at300 + 1, 100);
                c.ctx().waitTicks(20);
                c.check(said(c, "cov 270 line") == at270 + 1, when + "270 was announced after 300");

                // Each line has its own switch.
                run(c, () -> Mod.set(SCORE_CFG, "setParty270", false));
                score(c, "75.0");
                c.waitUntil(when + "270 reached", mc -> (Boolean) Mod.field(SCORE, "said270"), 100);
                c.ctx().waitTicks(20);
                c.check(said(c, "cov 270 line") == at270 + 1, when + "the 270 line went out with its switch off");
                c.note(when + "270 line at " + low + ", 300 line at " + total(c) + " or more, once each");
            }
        }
    }

    /** A new run with a full clear and five crypts at this secrets percentage. */
    private static void score(Session c, String secretsPercent) {
        clearRun(c, 45, secretsPercent);
        run(c, () -> Mod.staticCall(SCORE, "resetRun"));
    }

    /** The tab and sidebar of that clear. dungeon() resets the sidebar to 12% cleared, so it is sent again after it. */
    private static void clearRun(Session c, int secrets, String secretsPercent) {
        dungeon(c, "crypts", 5, "secrets", secrets, "secretsPercent", secretsPercent, "rooms", 25);
        sidebar(c, "template", "dungeon", "floor", "F7", "time", "05m 10s", "cleared", 100);
    }

    private static int said(Session c, String line) {
        return commandsStarting(c, "pc " + line).size();
    }

    private static int total(Session c) {
        return c.onClient(mc -> {
            Object r = Mod.field(SCORE, "lastResult");
            return r == null ? -1 : (Integer) Mod.call(r, "total");
        });
    }
}
