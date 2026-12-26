package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Split Timers' Best Run Pace (mod bestpace-1225): F7 runs fed to the split handler at exact times.
 * <ul>
 * <li>1225-hx-bestpace-rows: no best run yet, the first run kept, a slower and a faster one read against it at each stage
 * (HUD rows, the Pace row, chat), the record over an account re-read, nothing at all with the switch off.</li>
 * <li>1225-hx-bestpace-leftout: a faster run is not kept when a line was missed, its score is below S, Hypixel's time is
 * another one, Mort's line never came or it is the sim's; the same run whole is.</li>
 * <li>1225-hx-bestpace-history: the first best comes from Run History, its broken runs left out.</li>
 * <li>1225-hx-bestpace-hud: what the HUD draws, and its three columns.</li>
 * <li>1225-hx-splits-p5-column: the M7 P5 lines on the right stand clear of the split rows (they overlapped with
 * Lagless Times on).</li>
 * </ul>
 */
final class HxBestPace1225Cases {

    private static final String CFG = HxSplitChat1102Cases.SPLIT_CFG;
    private static final String SPLITS = HxSplitChat1102Cases.SPLITS;
    private static final String HUD = "splittimers.SplitTimersFeature$SplitTimersHudElement";
    private static final String BEST = "splittimers.BestSplits";
    private static final String RECORDS = "shared.SharedRecords";
    private static final long NO_GAP = Long.MIN_VALUE;

    private static final String MORT = "[NPC] Mort: Here, I found this map when I first entered the dungeon.";
    /** The line each split but the last ends on. */
    private static final String[] LINES = {
            "[BOSS] The Watcher: Congratulations, you made it through the Entrance.",
            "[BOSS] The Watcher: You have proven yourself. You may pass.",
            "[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!",
            "[BOSS] Storm: Pathetic Maxor, just like expected.",
            "[BOSS] Goldor: Who dares trespass into my domain?",
            "The Core entrance is opening!",
            "[BOSS] Necron: Finally, I heard so much about you. The Eye likes you very much.",
    };
    private static final String[] NAMES = {"Blood Open", "Watcher", "Portal Entry", "Maxor", "Storm", "Terminals", "Goldor", "Necron"};
    /** 3m 47.11s. */
    private static final long[] FIRST = {22_390, 47_500, 6_050, 28_400, 40_120, 38_550, 12_300, 31_800};
    private static final long FIRST_TOTAL = 227_110;
    private static final int STORM_LINE = 3;

    private HxBestPace1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-bestpace-rows", HxBestPace1225Cases::rows);
        s.test("1225-hx-bestpace-leftout", HxBestPace1225Cases::leftOut);
        s.test("1225-hx-bestpace-history", HxBestPace1225Cases::history);
        s.test("1225-hx-bestpace-hud", HxBestPace1225Cases::hud);
        s.test("1225-hx-splits-p5-column", HxBestPace1225Cases::p5Column);
    }

    // ---- a run, on the client thread --------------------------------------------------------------------------------

    private static void line(String text, long at) {
        Mod.staticCall(SPLITS, "onLine", text, at);
    }

    /** Mort's line at {@code start}, then the first {@code count} split lines ({@code skip} of them never sent). Returns the last one's time. */
    private static long play(long start, long[] segs, int count, int skip) {
        line("Starting in 1 second.", start - 1000L);
        line(MORT, start);
        return go(start, segs, 0, count, skip);
    }

    private static long go(long at, long[] segs, int from, int to, int skip) {
        for (int i = from; i < to; i++) {
            at += segs[i];
            if (i != skip) {
                line(LINES[i], at);
            }
        }
        return at;
    }

    /** The end of a run as Hypixel prints it: the score line (null: none), then the end line. */
    private static void end(long at, String score, String time) {
        if (score != null) {
            line("                            Team Score: " + score, at);
        }
        line("     ☠ Defeated Maxor, Storm, Goldor, and Necron in " + time, at);
    }

    /** A whole run. Returns its end. */
    private static long whole(long start, long[] segs, String score, String time) {
        long at = play(start, segs, LINES.length, -1) + segs[LINES.length];
        end(at, score, time);
        return at;
    }

    // ---- what the mod shows and keeps -------------------------------------------------------------------------------

    private record Row(String kind, long time, long gap) {
    }

    private static Map<String, Row> readRows(long now) {
        Map<String, Row> out = new LinkedHashMap<>();
        for (Object row : (List<?>) Mod.staticCall(SPLITS, "layoutRows", now)) {
            out.put(ChatFormatting.stripFormatting((String) Mod.call(row, "name")).trim(), new Row(String.valueOf(Mod.call(row, "kind")),
                    (Long) Mod.call(row, "timeMs"), (Long) Mod.call(row, "gapMs")));
        }
        return out;
    }

    /** The rows at {@code now}: each named one with its gap to the best run, and Pace's time. */
    private static void expect(Session c, String stage, long now, long pace, Object... namesAndGaps) {
        Map<String, Row> rows = c.onClient(mc -> readRows(now));
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < namesAndGaps.length; i += 2) {
            Row r = rows.get((String) namesAndGaps[i]);
            long want = ((Number) namesAndGaps[i + 1]).longValue();
            if (r == null || r.gap() != want) {
                wrong.add(namesAndGaps[i] + " " + (r == null ? "missing" : r.gap() == NO_GAP ? "no gap" : r.gap()) + " (want "
                        + (want == NO_GAP ? "no gap" : want) + ")");
            }
        }
        Row p = rows.get("Pace");
        if (p == null ? pace != NO_GAP : !p.kind().equals("PACE") || p.time() != pace) {
            wrong.add("Pace " + (p == null ? "missing" : p) + " (want " + (pace == NO_GAP ? "none" : pace) + ")");
        }
        c.check(wrong.isEmpty(), stage + ": " + wrong + " in " + rows);
        c.note(stage + ": ok");
    }

    static void drain() {
        Mod.staticCall("shared.SharedWriter", "drain", 10_000L);
    }

    private static Path path(String kind) {
        return (Path) Mod.staticCall(RECORDS, "pathOf", Mod.field("shared.RecordCatalog", kind));
    }

    /** The F7 best the feature holds: when each split of it began. */
    private static long[] marks(Session c, String floor) {
        c.onClient(mc -> Mod.staticCall(BEST, "of", floor));
        drain();
        return c.onClient(mc -> (long[]) Mod.staticCall(BEST, "of", floor));
    }

    private static long[] sums(long[] segs) {
        long[] out = new long[segs.length + 1];
        for (int i = 0; i < segs.length; i++) {
            out[i + 1] = out[i] + segs[i];
        }
        return out;
    }

    private static JsonObject bestOnDisk(Session c, String floor) {
        return onDisk(c, "BEST_SPLITS", floor);
    }

    /** This key of a record's file, null without the file or the key. */
    static JsonObject onDisk(Session c, String kind, String floor) {
        Path p = c.onClient(mc -> path(kind));
        try {
            return Files.exists(p) ? JsonParser.parseString(Files.readString(p)).getAsJsonObject().getAsJsonObject(floor) : null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Starts with no best run and this Run History, as the account's stores read them from disk; puts both files back. */
    static final class Records implements AutoCloseable {
        private final Session c;
        private final Map<Path, byte[]> before = new LinkedHashMap<>();

        Records(Session c, JsonArray runs) {
            this.c = c;
            JsonObject history = new JsonObject();
            history.addProperty("version", 1);
            history.add("runs", runs);
            write(c.onClient(mc -> path("BEST_SPLITS")), null, true);
            write(c.onClient(mc -> path("RUN_HISTORY")), history.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), true);
            reread(c);
        }

        /** One record with this content, null for none yet. */
        Records(Session c, String kind, JsonObject content) {
            this.c = c;
            write(c.onClient(mc -> path(kind)), content == null ? null
                    : content.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), true);
            reread(c);
        }

        private void write(Path p, byte[] bytes, boolean keep) {
            try {
                if (keep) {
                    before.put(p, Files.exists(p) ? Files.readAllBytes(p) : null);
                }
                if (bytes == null) {
                    Files.deleteIfExists(p);
                } else {
                    Files.createDirectories(p.getParent());
                    Files.write(p, bytes);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        static void reread(Session c) {
            c.onClient(mc -> Mod.staticCall(RECORDS, "accountChanged"));
        }

        @Override
        public void close() {
            drain();
            before.forEach((p, bytes) -> write(p, bytes, false));
            reread(c);
            run(c, () -> Mod.staticCall(SPLITS, "resetAll"));
        }
    }

    private static Settings settings(Session c, boolean lagless) {
        return new Settings(c).with(CFG, "Enabled", true).with(CFG, "BestPace", true).with(CFG, "AnnounceInChat", true)
                .with(CFG, "LaglessTimes", lagless).with(CFG, "TickCounting", false).with(CFG, "CoreEntryTimes", false)
                .with(CFG, "WatcherMoveSplit", false).with(CFG, "P5DragonLines", false).with(CFG, "P5RelicLines", false);
    }

    /** The newest chat line, to read on from: the game keeps 100 lines, so counting them would lose some. */
    static GuiMessage newest(Minecraft mc) {
        List<GuiMessage> all = HxSplitChat1102Cases.allMessages(mc);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** The lines after {@code mark}, oldest first. */
    static List<Component> chatSince(Minecraft mc, GuiMessage mark) {
        List<Component> out = new ArrayList<>();
        for (GuiMessage line : HxSplitChat1102Cases.allMessages(mc)) {
            if (line == mark) {
                break;
            }
            out.addFirst(line.content());
        }
        return out;
    }

    // ---- 1225-hx-bestpace-rows --------------------------------------------------------------------------------------

    private static void rows(Session c) {
        try (Settings set = settings(c, false); Records records = new Records(c, new JsonArray())) {
            dungeon(c);
            long[] none = marks(c, "F7");
            c.check(none == null, "premise: a best run is already kept: " + Arrays.toString(none));
            long t0 = System.currentTimeMillis() - 3_000_000L;
            long twoIn = c.onClient(mc -> play(t0, FIRST, 2, -1));
            expect(c, "no best run yet", twoIn + 60_000L, -1L, "Blood Open", NO_GAP, "Watcher", NO_GAP, "Portal Entry", NO_GAP, "Total", NO_GAP);
            c.onClient(mc -> whole(t0, FIRST, "302 (S+)", "03m 47s"));
            long[] kept = marks(c, "F7");
            c.check(Arrays.equals(kept, sums(FIRST)), "the first S+ run is not the best one: " + Arrays.toString(kept));
            JsonObject disk = bestOnDisk(c, "F7");
            c.check(disk != null && disk.get("ms").getAsLong() == FIRST_TOTAL && disk.getAsJsonObject("splits").size() == NAMES.length
                    && disk.getAsJsonObject("splits").get("Storm").getAsLong() == FIRST[4], "in the record: " + disk);

            // A slower run, stage by stage.
            long t1 = t0 + 400_000L;
            long[] slow = {20_000, 50_000, 6_050, 28_400, 45_000, 38_550, 12_300, 31_800};
            GuiMessage before = c.onClient(HxBestPace1225Cases::newest);
            c.onClient(mc -> play(t1, slow, 0, -1));
            expect(c, "10 s into Blood Open", t1 + 10_000L, FIRST_TOTAL, "Blood Open", NO_GAP, "Boss Entry", NO_GAP, "Total", NO_GAP);
            expect(c, "Blood Open 2.61 s over", t1 + 25_000L, FIRST_TOTAL + 2610L, "Blood Open", 2610, "Boss Entry", 2610, "Total", 2610);
            long blood = c.onClient(mc -> go(t1, slow, 0, 1, -1));
            expect(c, "Blood Open done 2.39 s faster", blood + 10_000L, FIRST_TOTAL - 2390L, "Blood Open", -2390, "Watcher", NO_GAP,
                    "Boss Entry", -2390, "Total", -2390);
            expect(c, "the Watcher 1.5 s over", blood + 49_000L, FIRST_TOTAL - 890L, "Blood Open", -2390, "Watcher", 1500,
                    "Boss Entry", -890, "Total", -890);
            long storm = c.onClient(mc -> go(blood, slow, 1, 5, -1));
            expect(c, "Storm done", storm + 1000L, FIRST_TOTAL + 4990L, "Watcher", 2500, "Portal Entry", 0, "Boss Entry", 110,
                    "Maxor", 0, "Storm", 4880, "Terminals", NO_GAP, "Boss", 4880, "Total", 4990);
            long end = c.onClient(mc -> {
                long at = go(storm, slow, 5, LINES.length, -1) + slow[LINES.length];
                end(at, "300 (S+)", "03m 52s");
                return at;
            });
            expect(c, "the slower run's end", end + 5000L, NO_GAP, "Boss Entry", 110, "Boss", 4880, "Total", 4990);
            c.ctx().waitTicks(15); // the summary prints 10 ticks after the end line
            List<Component> chat = c.onClient(mc -> chatSince(mc, before));
            List<String> texts = chat.stream().map(Component::getString).toList();
            for (String want : List.of("Blood Open took 20.00s -2.39s!", "Watcher took 50.00s +2.50s!", "Storm took 45.00s +4.88s!",
                    "Storm took 45.00s +4.88s.", "Total took 3m 52.10s +4.99s.")) {
                c.check(texts.contains(want), "no chat line '" + want + "' in " + texts);
            }
            c.check(texts.stream().noneMatch(s -> s.contains("Pace")), "Pace reached the end-of-run chat: " + texts);
            Component total = chat.get(texts.indexOf("Total took 3m 52.10s +4.99s."));
            Component faster = chat.get(texts.indexOf("Blood Open took 20.00s -2.39s!"));
            c.check(HxSplitChat1102Cases.nameColor(total, "+4.99s") == 0xFF5555 && HxSplitChat1102Cases.nameColor(faster, "-2.39s") == 0x55FF55,
                    "gap colors in chat: slower " + HxSplitChat1102Cases.hex(HxSplitChat1102Cases.nameColor(total, "+4.99s")) + ", faster "
                            + HxSplitChat1102Cases.hex(HxSplitChat1102Cases.nameColor(faster, "-2.39s")));
            kept = marks(c, "F7");
            c.check(Arrays.equals(kept, sums(FIRST)), "a slower run replaced the best one: " + Arrays.toString(kept));

            // A faster one: read against the old best to its last row, then the best itself.
            long t2 = t1 + 400_000L;
            long[] fast = FIRST.clone();
            fast[5] -= 7_110;
            long end2 = c.onClient(mc -> whole(t2, fast, "305 (S+)", "03m 40s"));
            kept = marks(c, "F7");
            c.check(Arrays.equals(kept, sums(fast)), "the faster run is not the best one: " + Arrays.toString(kept));
            expect(c, "the new best run's own end", end2 + 5000L, NO_GAP, "Terminals", -7110, "Goldor", 0, "Total", -7110);

            // Read again from the disk (the account switcher), then a run with a missed line: one split over both.
            Records.reread(c);
            kept = marks(c, "F7");
            c.check(Arrays.equals(kept, sums(fast)), "after reading the record again: " + Arrays.toString(kept));
            long t3 = t2 + 400_000L;
            long missed = c.onClient(mc -> play(t3, slow, 5, STORM_LINE));
            expect(c, "Storm's line missed", missed + 1000L, FIRST_TOTAL - 7110L + 4990L, "Maxor", 4880, "Boss", 4880, "Total", 4990);

            // Switch off: the rows and the chat as before, and no run kept.
            c.onClient(mc -> {
                Mod.set(CFG, "setBestPace", false);
                return null;
            });
            expect(c, "switched off", missed + 1000L, NO_GAP, "Blood Open", NO_GAP, "Maxor", NO_GAP, "Total", NO_GAP);
            long[] faster2 = fast.clone();
            faster2[1] -= 20_000;
            GuiMessage b2 = c.onClient(HxBestPace1225Cases::newest);
            c.onClient(mc -> whole(t3 + 400_000L, faster2, "305 (S+)", "03m 20s"));
            c.ctx().waitTicks(15);
            List<String> plain = c.onClient(mc -> chatSince(mc, b2).stream().map(Component::getString).toList());
            c.check(plain.contains("Watcher took 27.50s!") && plain.contains("Total took 3m 20.00s."), "chat with the switch off: " + plain);
            kept = marks(c, "F7");
            c.check(Arrays.equals(kept, sums(fast)), "a run was kept with the switch off: " + Arrays.toString(kept));
        }
    }

    // ---- 1225-hx-bestpace-leftout -----------------------------------------------------------------------------------

    private static void leftOut(Session c) {
        try (Settings set = settings(c, false).with(CFG, "AnnounceInChat", false); Records records = new Records(c, new JsonArray())) {
            dungeon(c);
            long t0 = System.currentTimeMillis() - 5_000_000L;
            c.onClient(mc -> whole(t0, FIRST, "302 (S+)", "03m 47s"));
            c.check(Arrays.equals(marks(c, "F7"), sums(FIRST)), "premise: the first run was not kept");
            long[] fast = FIRST.clone();
            fast[5] -= 20_000;
            int all = LINES.length;
            Map<String, Runnable> runs = new LinkedHashMap<>();
            long t = t0 + 400_000L;
            runs.put("Storm's line missed", () -> end(play(t, fast, all, STORM_LINE) + fast[all], "302 (S+)", "03m 27s"));
            runs.put("an A", () -> whole(t, fast, "268 (A)", "03m 27s"));
            runs.put("no score line", () -> whole(t, fast, null, "03m 27s"));
            runs.put("another time from Hypixel", () -> whole(t, fast, "302 (S+)", "03m 40s"));
            runs.put("Mort's line missed", () -> {
                line("Starting in 1 second.", t - 1000L);
                end(go(t, fast, 0, all, -1) + fast[all], "302 (S+)", "03m 27s");
            });
            runs.put("the sim's", () -> {
                Object was = Mod.field("secrets.DungeonState", "simActive");
                Mod.staticCall("secrets.DungeonState", "simActive", (BooleanSupplier) () -> true);
                try {
                    whole(t, fast, "302 (S+)", "03m 27s");
                } finally {
                    Mod.setField("secrets.DungeonState", "simActive", was);
                }
            });
            List<String> bad = new ArrayList<>();
            runs.forEach((what, r) -> {
                run(c, r);
                Row total = c.onClient(mc -> readRows(System.currentTimeMillis())).get("Total");
                long[] kept = marks(c, "F7");
                if (total == null || total.gap() != -20_000L) {
                    bad.add(what + ": premise, its Total row reads " + total);
                }
                if (!Arrays.equals(kept, sums(FIRST)) || bestOnDisk(c, "F7").get("ms").getAsLong() != FIRST_TOTAL) {
                    bad.add(what + ": kept as the best run");
                }
            });
            c.check(bad.isEmpty(), "faster runs that must not count: " + bad);
            c.onClient(mc -> whole(t, fast, "271 (S)", "03m 27s"));
            c.check(Arrays.equals(marks(c, "F7"), sums(fast)), "the same run whole, with an S, is not kept");
            c.note(runs.keySet() + " left out, the same run whole kept");
        }
    }

    // ---- 1225-hx-bestpace-history -----------------------------------------------------------------------------------

    private static JsonObject stored(String floor, String time, int score, String[] names, long... segs) {
        JsonObject r = new JsonObject();
        long total = Arrays.stream(segs).sum();
        long end = System.currentTimeMillis() - 86_400_000L;
        r.addProperty("startedAtMs", end - total);
        r.addProperty("endedAtMs", end);
        r.addProperty("floor", floor);
        r.addProperty("masterMode", floor.startsWith("M"));
        r.addProperty("totalMs", total);
        if (time != null) {
            r.addProperty("hypixelTime", time);
        }
        r.addProperty("hypixelScore", score);
        JsonArray splits = new JsonArray();
        for (int i = 0; i < segs.length; i++) {
            JsonObject s = new JsonObject();
            s.addProperty("name", names[i]);
            s.addProperty("ms", segs[i]);
            splits.add(s);
        }
        r.add("splits", splits);
        return r;
    }

    private static void history(Session c) {
        long[] good = {20_000, 40_000, 5_000, 25_000, 35_000, 30_500, 10_000, 28_000}; // 3m 13.50s
        long[] m7 = {25_000, 45_000, 6_000, 30_000, 40_000, 40_000, 12_000, 34_000, 70_400}; // 5m 2.40s
        long[] f5 = {25_000, 45_000, 6_000, 50_000}; // 2m 6s
        String[] m7Names = Arrays.copyOf(NAMES, NAMES.length + 1);
        m7Names[NAMES.length] = "Dragons";
        JsonArray runs = new JsonArray();
        runs.add(stored("F7", "3m 13s", 305, NAMES, good));
        runs.add(stored("F7", "3m 47s", 302, NAMES, FIRST));
        runs.add(stored("F7", "2m 53s", 301, new String[]{"Blood Open", "Watcher", "Portal Entry", "Storm", "Terminals", "Goldor", "Necron"},
                20_000, 40_000, 5_000, 35_000, 35_000, 10_000, 28_000));                                   // Maxor missed
        runs.add(stored("F7", "2m 53s", 268, NAMES, 20_000, 40_000, 5_000, 25_000, 35_000, 10_000, 10_000, 28_000)); // an A
        runs.add(stored("F7", "3m 10s", 305, NAMES, 20_000, 40_000, 5_000, 25_000, 35_000, 10_000, 10_000, 28_000)); // 17 s off
        runs.add(stored("F7", null, 305, NAMES, 20_000, 40_000, 5_000, 25_000, 35_000, 10_000, 10_000, 28_000));     // never finished
        runs.add(stored("M7", "5m 02s", 300, m7Names, m7));
        runs.add(stored("F5", "2m 06s", 290, new String[]{"Blood Open", "Watcher", "Portal Entry", "Livid"}, f5));
        try (Settings set = settings(c, false).with(CFG, "AnnounceInChat", false); Records records = new Records(c, runs)) {
            dungeon(c);
            long[] f7Kept = marks(c, "F7");
            c.check(Arrays.equals(f7Kept, sums(good)), "F7's best from Run History: " + Arrays.toString(f7Kept) + ", want " + Arrays.toString(sums(good)));
            c.check(Arrays.equals(marks(c, "M7"), sums(m7)), "M7's best from Run History: " + Arrays.toString(marks(c, "M7")));
            c.check(Arrays.equals(marks(c, "F5"), sums(f5)), "F5's best from Run History: " + Arrays.toString(marks(c, "F5")));
            c.check(marks(c, "F6") == null, "a best run on a floor with none");
            c.check(bestOnDisk(c, "F7").get("ms").getAsLong() == 193_500L, "in the record: " + bestOnDisk(c, "F7"));
            long t0 = System.currentTimeMillis() - 30_000L;
            c.onClient(mc -> play(t0, FIRST, 0, -1));
            expect(c, "a run's first seconds against Run History's best", t0 + 5000L, 193_500L, "Blood Open", NO_GAP, "Total", NO_GAP);
        }
    }

    // ---- 1225-hx-bestpace-hud ---------------------------------------------------------------------------------------

    /** One text of the layout: what, its x range and its row. */
    private record Box(String text, int x0, int x1, int y) {
        boolean over(Box o) {
            return y == o.y && x0 < o.x1 && o.x0 < x1;
        }
    }

    private static List<Box> boxes(Minecraft mc, List<?> lines) {
        List<Box> out = new ArrayList<>();
        for (Object line : lines) {
            String text = (String) Mod.field(line, "text");
            String time = (String) Mod.field(line, "time");
            int dx = (Integer) Mod.field(line, "dx");
            int dy = (Integer) Mod.field(line, "dy");
            out.add(new Box(text, dx, dx + mc.font.width(text), dy));
            if (time != null) {
                int tx = (Integer) Mod.field(line, "timeDx");
                out.add(new Box(time, tx, tx + mc.font.width(time), dy));
            }
        }
        return out;
    }

    private static List<String> overlaps(List<Box> boxes) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            for (int j = i + 1; j < boxes.size(); j++) {
                if (boxes.get(i).over(boxes.get(j))) {
                    out.add(boxes.get(i) + " x " + boxes.get(j));
                }
            }
        }
        return out;
    }

    private static void hud(Session c) {
        try (Settings set = settings(c, true).with(CFG, "AnnounceInChat", false).with(CFG, "Score300Hud", true);
             Records records = new Records(c, new JsonArray())) {
            dungeon(c);
            long t0 = System.currentTimeMillis() - 500_000L;
            c.onClient(mc -> whole(t0, FIRST, "302 (S+)", "03m 47s"));
            marks(c, "F7");
            // 1 s into Storm: Blood Open 2.39 s faster, the Watcher 2.50 s slower.
            long[] now = {20_000, 50_000, 6_050, 28_400, 45_000, 38_550, 12_300, 31_800};
            c.onClient(mc -> play(System.currentTimeMillis() - 105_450L, now, 4, -1));
            run(c, () -> Mod.staticCall("hud.HudSeen", "forget", "split_timers"));
            c.ctx().waitTicks(6);
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("hud.HudSeen", "drawnRecently", "split_timers")), "the Split Timers HUD is not drawn");
            String drawn = c.onClient(mc -> HxStaleCases.element(mc, "split_timers"));
            c.note("drawn: " + drawn);
            c.check(drawn.contains("-2.39s") && drawn.contains("+2.50s") && drawn.contains("+0.11s") && drawn.contains("Pace")
                    && drawn.contains("3m 47.22s") && drawn.contains("300 Score"), "the HUD draws " + drawn);
            shot(c, "running");
            // The editor's sample: names left, times and gaps each right-aligned, nothing over anything else.
            editor(c);
            List<Box> boxes = c.onClient(mc -> boxes(mc, (List<?>) Mod.staticCall(HUD, "buildLayout", true)));
            List<Box> gaps = boxes.stream().filter(b -> b.text().matches("§[ac][+-].*")).toList();
            c.check(gaps.size() == 12, "gaps in the sample: " + gaps);
            c.check(gaps.stream().map(Box::x1).distinct().count() == 1, "the gaps' right edges differ: " + gaps);
            c.check(overlaps(boxes).isEmpty(), "texts over each other: " + overlaps(boxes));
            // 300 Score has no best to be read against: under Boss without a gap. Pace stands under Total.
            List<String> names = boxes.stream().filter(b -> b.x0() == 0).map(b -> ChatFormatting.stripFormatting(b.text())).toList();
            int boss = names.indexOf("Boss");
            c.check(boss > 0 && names.indexOf("300 Score") == boss + 1 && names.indexOf("Total") == boss + 3
                    && names.indexOf("Pace") == boss + 4, "the sample's rows: " + names);
            shot(c, "editor");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    static void editor(Session c) {
        c.onClient(mc -> {
            try {
                McCompat.setScreen(mc, (Screen) Mod.cls("hud.HudEditorScreen").getConstructor(Screen.class).newInstance((Object) null));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return null;
        });
        c.ctx().waitTicks(3);
    }

    static void shot(Session c, String tag) {
        Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-" + tag));
        c.note("screenshot " + p);
    }

    // ---- 1225-hx-splits-p5-column -----------------------------------------------------------------------------------

    private static void p5Column(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "LaglessTimes", true).with(CFG, "P5DragonLines", true)
                .with(CFG, "P5RelicLines", true).with(CFG, "P5LinesRight", true).with(CFG, "CoreEntryTimes", false)) {
            editor(c);
            List<Box> boxes = c.onClient(mc -> boxes(mc, (List<?>) Mod.staticCall(HUD, "buildLayout", true)));
            List<Box> p5 = boxes.stream().filter(b -> b.text().contains("Purple") || b.text().contains("Relic")).toList();
            c.check(p5.size() == 3 && p5.stream().allMatch(b -> b.x0() >= 160), "premise: the P5 sample on the right: " + p5);
            c.check(boxes.stream().anyMatch(b -> b.text().contains("(3m 32.45s)")), "premise: no lagless time in the sample");
            c.check(overlaps(boxes).isEmpty(), "the P5 lines are drawn over the split times: " + overlaps(boxes));
            c.note("P5 lines from x " + p5.get(0).x0() + ", split rows end by "
                    + boxes.stream().filter(b -> b.x0() < p5.get(0).x0()).mapToInt(Box::x1).max().orElse(0));
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }
}
