package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.HxBestPace1225Cases.Records;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Room Times (mod roomrecords-1225): the client walks between the rooms of a floor given to the live map, whose check marks and
 * secret counts the case sets. The times kept are read from the record file and compared with the test's own clock.
 * <ul>
 * <li>1225-hx-roomtimes-kept: nothing while off; a room over two visits, its secrets, best, sum and count in the record, chat.</li>
 * <li>1225-hx-roomtimes-leftout: what is never kept (late join, alpha, shared room, cleared before or while away, secrets
 * somebody else found, Blood, Fairy, Entrance, boss) beside rooms of the same runs that are.</li>
 * <li>1225-hx-roomtimes-hud and -list: the timer on the HUD, the room list with its sorting and floors.</li>
 * <li>1225-hx-roomtimes-persist: the switches over a save and load.</li>
 * </ul>
 */
final class HxRoomTimes1225Cases {

    private static final String CFG = "roomtimes.RoomTimesConfig";
    private static final String FEATURE = "roomtimes.RoomTimesFeature";
    private static final String RECORDS = "roomtimes.RoomRecords";
    private static final String SCREEN = "roomtimes.RoomTimesScreen";
    private static final String LIVEMAP = HxStackAlert1225Cases.LIVEMAP;
    private static final String RUN = "secrets.DungeonRun";
    private static final String KIND = "ROOM_TIMES";
    private static final String HUD_ID = "room_times";

    private static final String[] ROOMS = {"Mossy|1x1|NORMAL|3", "Cobwebs|1x1|NORMAL|2", "Doors|1x1|NORMAL|1", "Blood|1x1|BLOOD",
            "Fairy|1x1|FAIRY", "Entrance|1x1|ENTRANCE", "Quiz|1x1|PUZZLE", "Gravel|1x1|NORMAL|4"};
    private static final int MOSSY = 0;
    private static final int COBWEBS = 1;
    private static final int DOORS = 2;
    private static final int BLOOD = 3;
    private static final int FAIRY = 4;
    private static final int ENTRANCE = 5;
    private static final int QUIZ = 6;
    private static final int GRAVEL = 7;
    private static final String OPEN = "rrrrrrrr";

    /** A room in the record: best, sum and number of its clears, then of its secrets. */
    private static final String[] KEYS = {"clearBest", "clearTotal", "clearCount", "secretsBest", "secretsTotal", "secretsCount"};
    /** What the feature's clock (once a tick) and the test's may differ by. */
    private static final long SLACK = 100L;

    private HxRoomTimes1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-roomtimes-kept", HxRoomTimes1225Cases::kept);
        s.test("1225-hx-roomtimes-leftout", HxRoomTimes1225Cases::leftOut);
        s.test("1225-hx-roomtimes-hud", HxRoomTimes1225Cases::hud);
        s.test("1225-hx-roomtimes-list", HxRoomTimes1225Cases::list);
        s.test("1225-hx-roomtimes-persist", HxRoomTimes1225Cases::persist);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** The time inside one room by the test's clock, at least and at most, over several visits. */
    private static final class Stay {
        private final Session c;
        private final int room;
        private long least, most, inFrom, inTo;

        Stay(Session c, int room) {
            this.c = c;
            this.room = room;
        }

        Stay enter() {
            inFrom = System.currentTimeMillis();
            HxStackAlert1225Cases.me(c, room);
            inTo = System.currentTimeMillis();
            return this;
        }

        /** Makes this happen and returns how long he had been in the room by then. */
        long[] at(Runnable event) {
            long from = System.currentTimeMillis();
            event.run();
            c.ctx().waitTicks(2);
            return new long[]{least + from - inTo, most + System.currentTimeMillis() - inFrom};
        }

        void leaveFor(int other) {
            long[] t = at(() -> HxStackAlert1225Cases.me(c, other));
            least = t[0];
            most = t[1];
        }
    }

    private static void within(Session c, String what, long ms, long[] clock) {
        c.check(ms >= clock[0] - SLACK && ms <= clock[1] + SLACK, what + " took " + ms + " ms, by the test's clock " + clock[0] + " to " + clock[1]);
    }

    private static void waitMs(Session c, long ms) {
        long until = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < until) {
            c.ctx().waitTicks(1);
        }
    }

    private static Settings on(Session c) {
        return new Settings(c).field(CFG, "enabled", true).field(CFG, "hud", false).field(CFG, "newBest", true).field(CFG, "everyRoom", false);
    }

    /** He stands in the Entrance of a run first seen {@code clock} seconds in; whatever the feature held is gone. */
    private static void newRun(Session c, int clock, String states, boolean enabled) {
        run(c, () -> setInstanceField(Mod.cfg(CFG), "enabled", false));
        HxStackAlert1225Cases.me(c, ENTRANCE);
        HxStackAlert1225Cases.loadFloor(c, ROOMS, states);
        run(c, () -> Mod.staticCall(RUN, "resetForTest"));
        sidebar(c, "template", "dungeon", "floor", "F7", "time", String.format("%02dm %02ds", clock / 60, clock % 60), "cleared", 10);
        c.waitUntil("a run " + clock + " s in", mc -> (Integer) Mod.staticCall(RUN, "elapsedSeconds") == clock, 100);
        run(c, () -> setInstanceField(Mod.cfg(CFG), "enabled", enabled));
        c.ctx().waitTicks(3);
    }

    private static void stage(Session c) {
        HxStackAlert1225Cases.stage(c, ROOMS, OPEN);
        HxStackAlert1225Cases.moveMate(c, 0, BLOOD);
        HxStackAlert1225Cases.moveMate(c, 1, BLOOD);
    }

    /** HxMateA runs through this room: seen there, but not for long. */
    private static void mateThrough(Session c, int room) {
        HxStackAlert1225Cases.moveMate(c, 0, room);
        c.ctx().waitTicks(12);
        HxStackAlert1225Cases.moveMate(c, 0, BLOOD);
    }

    /** Hypixel's action bar in this room; the map counts it from a second after the room's first one. */
    private static void bar(Session c, int room, int found) {
        String[] r = ROOMS[room].split("\\|");
        boolean first = !r[0].equals(c.onClient(mc -> Mod.field(LIVEMAP, "barRoom")));
        c.hx().overlay("§c100/100❤     §7" + found + "/" + r[3] + " Secrets     §b100/100✎ Mana");
        c.waitUntil(found + " secrets of " + r[0] + " on the action bar", mc -> first ? r[0].equals(Mod.field(LIVEMAP, "barRoom"))
                : (Integer) Mod.staticCall(LIVEMAP, "foundSecretsForRoom", r[0]) == found, 100);
    }

    @SuppressWarnings("unchecked")
    private static List<String> lines(Session c) {
        return c.onClient(mc -> List.copyOf((List<String>) Mod.staticCall(FEATURE, "lines")));
    }

    private static GuiMessage newest(Session c) {
        return c.onClient(HxBestPace1225Cases::newest);
    }

    private static List<String> said(Session c, GuiMessage before) {
        return c.onClient(mc -> HxBestPace1225Cases.chatSince(mc, before).stream().map(Component::getString)
                .filter(s -> s.startsWith("[Room Times] ")).map(s -> s.substring("[Room Times] ".length())).toList());
    }

    private static JsonObject room(long... values) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < values.length; i++) {
            if (values[i] != 0L) {
                o.addProperty(KEYS[i], values[i]);
            }
        }
        return o;
    }

    private static JsonObject obj(Object... namesAndObjects) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < namesAndObjects.length; i += 2) {
            o.add((String) namesAndObjects[i], (JsonObject) namesAndObjects[i + 1]);
        }
        return o;
    }

    /** F7's kept times of this room in the record's file, zeros for none. */
    private static long[] times(Session c, int room) {
        HxBestPace1225Cases.drain();
        JsonObject f = HxBestPace1225Cases.onDisk(c, KIND, "F7");
        JsonObject r = f == null ? null : f.getAsJsonObject(ROOMS[room].split("\\|")[0]);
        return Arrays.stream(KEYS).mapToLong(k -> r != null && r.has(k) ? r.get(k).getAsLong() : 0L).toArray();
    }

    /** "9.8s". */
    private static String s(long ms) {
        return ms / 1000 + "." + ms / 100 % 10 + "s";
    }

    // ---- 1225-hx-roomtimes-kept ------------------------------------------------------------------------------------

    private static void kept(Session c) {
        long[] before = {60_000, 130_000, 2, 0, 0, 0};
        try (Settings set = on(c); Records records = new Records(c, KIND, obj("F7", obj("Mossy", room(before))))) {
            stage(c);
            // Off: a room cleared in front of him leaves no line, chat or record.
            newRun(c, 5, OPEN, false);
            GuiMessage chat = newest(c);
            HxStackAlert1225Cases.me(c, MOSSY);
            waitMs(c, 1200);
            HxStackAlert1225Cases.loadMap(c, "crrrrrrr");
            c.ctx().waitTicks(10);
            c.check(lines(c).isEmpty() && said(c, chat).isEmpty() && Arrays.equals(times(c, MOSSY), before),
                    "switched off: " + lines(c) + ", chat " + said(c, chat) + ", record " + Arrays.toString(times(c, MOSSY)));

            // Two visits with 1.5 s in another room between them.
            newRun(c, 5, OPEN, true);
            String scan = c.onClient(mc -> (String) Mod.staticCall(LIVEMAP, "scanConsumers"));
            c.check(scan.contains("RoomTimes"), "the map scan does not run for Room Times: " + scan);
            chat = newest(c);
            Stay mossy = new Stay(c, MOSSY).enter();
            bar(c, MOSSY, 0);
            waitMs(c, 1300);
            bar(c, MOSSY, 1);
            List<String> running = lines(c);
            c.check(running.size() == 3 && running.get(0).equals("Mossy") && running.get(1).matches("§fClear: \\d+\\.\\ds §7\\(best 1m 00\\.0s\\)")
                    && running.get(2).matches("§fSecrets: \\d+\\.\\ds"), "running, the lines read " + running);
            mossy.leaveFor(COBWEBS);
            waitMs(c, 1500);
            c.check(lines(c).get(0).equals("Cobwebs"), "in Cobwebs the lines read " + lines(c));
            mossy.enter();
            waitMs(c, 600);
            long[] clearClock = mossy.at(() -> HxStackAlert1225Cases.loadMap(c, "crrrrrrr"));
            c.ctx().waitTicks(5);
            long[] cleared = times(c, MOSSY);
            long clear = cleared[0];
            within(c, "the clear", clear, clearClock);
            c.check(cleared[1] == before[1] + clear && cleared[2] == 3 && cleared[5] == 0, "the record reads " + Arrays.toString(cleared));
            c.check(said(c, chat).equals(List.of("Mossy cleared in " + s(clear) + ", new best (was 1m 00.0s)")), "the chat reads " + said(c, chat));

            // The third secret is taken back within the second (a locked chest), then found.
            bar(c, MOSSY, 2);
            bar(c, MOSSY, 3);
            c.ctx().waitTicks(8);
            bar(c, MOSSY, 2);
            waitMs(c, 1300);
            c.check(times(c, MOSSY)[5] == 0, "a count that was full for under a second was kept");
            long[] secretsClock = mossy.at(() -> bar(c, MOSSY, 3));
            waitMs(c, 1300);
            long[] all = times(c, MOSSY);
            long secrets = all[3];
            within(c, "the secrets", secrets, secretsClock);
            c.check(all[4] == secrets && all[5] == 1 && all[0] == clear && all[2] == 3, "the record reads " + Arrays.toString(all));
            c.check(lines(c).equals(List.of("Mossy", "§aClear: " + s(clear) + " §7(best 1m 00.0s)", "§aSecrets: " + s(secrets))),
                    "done, the lines read " + lines(c));
            c.check(said(c, chat).size() == 1, "a first time was said with Every Room in Chat off: " + said(c, chat));

            // Every Room in Chat: the first time, then a slower one in the next run.
            set.field(CFG, "everyRoom", true);
            chat = newest(c);
            new Stay(c, DOORS).enter();
            waitMs(c, 1200);
            HxStackAlert1225Cases.loadMap(c, "crcrrrrr");
            c.ctx().waitTicks(5);
            long first = times(c, DOORS)[0];
            c.check(said(c, chat).equals(List.of("Doors cleared in " + s(first) + ", first time")), "the chat reads " + said(c, chat));
            newRun(c, 5, OPEN, true);
            chat = newest(c);
            Stay doors = new Stay(c, DOORS).enter();
            waitMs(c, 2200);
            long[] slowClock = doors.at(() -> HxStackAlert1225Cases.loadMap(c, "rrcrrrrr"));
            c.ctx().waitTicks(5);
            long[] slower = times(c, DOORS);
            long second = slower[1] - first;
            within(c, "the second clear", second, slowClock);
            c.check(slower[0] == first && slower[2] == 2, "after a slower clear the record reads " + Arrays.toString(slower));
            c.check(said(c, chat).equals(List.of("Doors cleared in " + s(second) + " (best " + s(first) + ")")), "the chat reads " + said(c, chat));

            // The same after the account's records are read again.
            Records.reread(c);
            c.onClient(mc -> Mod.staticCall(RECORDS, "all"));
            HxBestPace1225Cases.drain();
            Object back = c.onClient(mc -> Mod.staticCall(RECORDS, "of", "F7", "Doors", false));
            c.check((Long) Mod.call(back, "best") == first && (Long) Mod.call(back, "average") == slower[1] / 2, "read again: " + back);
            c.note("Mossy " + s(clear) + " and " + s(secrets) + " over two visits, Doors " + s(first) + " then " + s(second));
        } finally {
            HxStackAlert1225Cases.clean(c);
        }
    }

    // ---- 1225-hx-roomtimes-leftout ---------------------------------------------------------------------------------

    private static void nothingKept(Session c, String what, int room) {
        c.ctx().waitTicks(5);
        c.check(Arrays.stream(times(c, room)).sum() == 0, what + " was kept: " + Arrays.toString(times(c, room)));
    }

    private static void leftOut(Session c) {
        try (Settings set = on(c).field(CFG, "everyRoom", true); Records records = new Records(c, KIND, null)) {
            stage(c);
            // The run was joined late, or it is alpha's: shown, not kept.
            for (boolean alpha : new boolean[]{false, true}) {
                newRun(c, alpha ? 5 : 150, OPEN, true);
                run(c, () -> Mod.setField("secrets.DungeonState", "alphaSeen", alpha));
                new Stay(c, MOSSY).enter();
                waitMs(c, 1200);
                HxStackAlert1225Cases.loadMap(c, "crrrrrrr");
                nothingKept(c, alpha ? "a clear on alpha" : "a clear in a run joined 2m 30s in", MOSSY);
                List<String> shown = lines(c);
                c.check(shown.get(0).equals("Mossy §7(not kept)") && shown.get(1).matches("§aClear: \\d+\\.\\ds"), "the lines read " + shown);
                run(c, () -> Mod.setField("secrets.DungeonState", "alphaSeen", false));
            }
            clears(c, set);
            secrets(c);
        } finally {
            run(c, () -> Mod.setField("secrets.DungeonState", "alphaSeen", false));
            HxStackAlert1225Cases.clean(c);
        }
    }

    /** One run: a shared room, one cleared before he came, one cleared while he was away; beside them two that count. */
    private static void clears(Session c, Settings set) {
        set.field(CFG, "everyRoom", false).field(CFG, "newBest", false);
        newRun(c, 5, "rcrrrrrr", true);
        GuiMessage chat = newest(c);

        new Stay(c, MOSSY).enter();
        HxStackAlert1225Cases.moveMate(c, 0, MOSSY);
        c.waitUntil("Mossy with HxMateA in it reads shared", mc -> {
            List<?> l = (List<?>) Mod.staticCall(FEATURE, "lines");
            return !l.isEmpty() && l.get(0).equals("Mossy §7(shared)");
        }, 200);
        HxStackAlert1225Cases.loadMap(c, "ccrrrrrr");
        nothingKept(c, "the clear of a shared room", MOSSY);
        HxStackAlert1225Cases.moveMate(c, 0, BLOOD);

        HxStackAlert1225Cases.me(c, COBWEBS);
        waitMs(c, 1200);
        c.check(lines(c).stream().noneMatch(l -> l.contains("Clear")), "a room cleared before he came: " + lines(c));
        nothingKept(c, "a room cleared before he came", COBWEBS);

        // Left 3.4 s before its check mark; the next one a second before.
        HxStackAlert1225Cases.me(c, DOORS);
        waitMs(c, 1200);
        HxStackAlert1225Cases.me(c, ENTRANCE);
        waitMs(c, 3400);
        HxStackAlert1225Cases.loadMap(c, "cccrrrrr");
        nothingKept(c, "a room cleared 3.4 s after he left", DOORS);
        HxStackAlert1225Cases.me(c, DOORS);
        c.ctx().waitTicks(5);
        c.check(lines(c).stream().noneMatch(l -> l.contains("Clear")), "a room cleared while he was away: " + lines(c));
        Stay gravel = new Stay(c, GRAVEL).enter();
        waitMs(c, 1500);
        gravel.leaveFor(ENTRANCE);
        waitMs(c, 1000);
        HxStackAlert1225Cases.loadMap(c, "cccrrrrc");
        c.ctx().waitTicks(5);
        within(c, "a room cleared as he left", times(c, GRAVEL)[0], new long[]{gravel.least, gravel.most});

        // Somebody running through takes nothing away, and a puzzle is timed like any room.
        Stay quiz = new Stay(c, QUIZ).enter();
        mateThrough(c, QUIZ);
        waitMs(c, 800);
        long[] quizClock = quiz.at(() -> HxStackAlert1225Cases.loadMap(c, "cccrrrcc"));
        c.ctx().waitTicks(5);
        within(c, "the puzzle", times(c, QUIZ)[0], quizClock);
        c.check(lines(c).size() == 2, "a room without secrets reads " + lines(c));
        c.check(said(c, chat).isEmpty(), "said with both chat switches off: " + said(c, chat));

        // Never timed: Blood, Fairy, the Entrance, and nothing in boss.
        for (int room : new int[]{BLOOD, FAIRY, ENTRANCE}) {
            HxStackAlert1225Cases.me(c, room);
            waitMs(c, 1100);
            c.check(lines(c).isEmpty(), ROOMS[room] + " shows " + lines(c));
        }
        HxStackAlert1225Cases.loadMap(c, "cccccccc");
        for (int room : new int[]{BLOOD, FAIRY, ENTRANCE}) {
            nothingKept(c, ROOMS[room], room);
        }
        HxStackAlert1225Cases.me(c, QUIZ);
        c.ctx().waitTicks(5);
        c.check(!lines(c).isEmpty(), "premise: back in the puzzle nothing shows");
        run(c, () -> Mod.setField(LIVEMAP, "bossLatched", true));
        c.ctx().waitTicks(5);
        c.check(lines(c).isEmpty(), "in boss the lines read " + lines(c));
    }

    /** One run: one secret found before he came, two at once after a teammate was there, one there when first read. */
    private static void secrets(Session c) {
        newRun(c, 5, OPEN, true);
        run(c, () -> foundSecrets().put("Mossy", 1));
        HxStackAlert1225Cases.me(c, MOSSY);
        c.ctx().waitTicks(5);
        c.check(lines(c).size() == 2, "a room with a secret found before he came reads " + lines(c));
        bar(c, MOSSY, 1);
        waitMs(c, 1200);
        bar(c, MOSSY, 3);
        waitMs(c, 1300);
        nothingKept(c, "a room with a secret found before he came", MOSSY);

        HxStackAlert1225Cases.me(c, COBWEBS);
        bar(c, COBWEBS, 0);
        mateThrough(c, COBWEBS);
        waitMs(c, 800);
        bar(c, COBWEBS, 0);
        c.ctx().waitTicks(3);
        c.check(lines(c).size() == 3, "premise: Cobwebs reads " + lines(c));
        bar(c, COBWEBS, 2);
        waitMs(c, 1300);
        c.check(lines(c).size() == 2, "after two at once with a teammate seen, Cobwebs reads " + lines(c));
        nothingKept(c, "two secrets at once with a teammate seen", COBWEBS);

        HxStackAlert1225Cases.me(c, DOORS);
        mateThrough(c, DOORS);
        bar(c, DOORS, 1);
        waitMs(c, 1200);
        bar(c, DOORS, 1);
        waitMs(c, 1300);
        c.check(lines(c).size() == 2, "with its secret there at the first count, Doors reads " + lines(c));
        nothingKept(c, "a secret there at the first count with a teammate seen", DOORS);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Integer> foundSecrets() {
        return (Map<String, Integer>) Mod.field(LIVEMAP, "foundSecretsByRoom");
    }

    // ---- 1225-hx-roomtimes-hud -------------------------------------------------------------------------------------

    private static String drawn(Session c) {
        return c.onClient(mc -> HxStaleCases.element(mc, HUD_ID));
    }

    private static void hud(Session c) {
        try (Settings set = on(c).field(CFG, "hud", true);
             Records records = new Records(c, KIND, obj("F7", obj("Mossy", room(10_900, 10_900, 1, 21_300, 21_300, 1))))) {
            stage(c);
            newRun(c, 5, OPEN, true);
            c.check(drawn(c).isEmpty(), "in the Entrance the HUD draws " + drawn(c));
            HxStackAlert1225Cases.me(c, MOSSY);
            waitMs(c, 1200);
            run(c, () -> Mod.staticCall("hud.HudSeen", "forget", HUD_ID));
            c.ctx().waitTicks(4);
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("hud.HudSeen", "drawnRecently", HUD_ID)), "the Room Times HUD is not drawn");
            String running = drawn(c);
            for (String line : List.of("Mossy", "Clear: \\d+\\.\\ds \\(best 10\\.9s\\)", "Secrets: \\d+\\.\\ds \\(best 21\\.3s\\)")) {
                c.check(Pattern.compile(line).matcher(running).find(), "no '" + line + "' in the HUD's " + running);
            }
            HxBestPace1225Cases.shot(c, "running");
            set.field(CFG, "hud", false);
            c.check(drawn(c).isEmpty(), "with Show on HUD off it draws " + drawn(c));
            set.field(CFG, "hud", true);
            HxBestPace1225Cases.editor(c);
            String sample = drawn(c);
            c.check(sample.contains("Clear: 9.8s") && sample.contains("Secrets: 14.0s"), "the editor's sample draws " + sample);
            HxBestPace1225Cases.shot(c, "editor");
            c.note("running: " + running);
        } finally {
            closeScreen(c);
            HxStackAlert1225Cases.clean(c);
        }
    }

    private static void closeScreen(Session c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
    }

    // ---- 1225-hx-roomtimes-list ------------------------------------------------------------------------------------

    /** Clicks the button with this label, on a screen or among a tab's widgets. */
    private static void press(Session c, String label, List<?> widgets) {
        run(c, () -> {
            for (Object o : widgets) {
                if (o instanceof AbstractWidget w && w.getMessage().getString().equals(label)) {
                    w.mouseClicked(click(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0), false);
                    return;
                }
            }
            throw new AssertionError("no button '" + label + "' in " + labels(widgets));
        });
        c.ctx().waitTicks(2);
    }

    private static List<String> labels(List<?> widgets) {
        return widgets.stream().map(o -> o instanceof AbstractWidget w ? w.getMessage().getString() : o.getClass().getSimpleName()).toList();
    }

    private static MouseButtonEvent click(double x, double y) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(McKeys.mouse(0), 0));
    }

    private static List<?> tab(Session c) {
        return c.onClient(mc -> {
            try {
                return (List<?>) Mod.call(Mod.cls("gui.tab.RoomTimesTab").getConstructor().newInstance(), "buildWidgets", 0, 0, 300, (Runnable) () -> { });
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** The rows top to bottom, "Mossy 9.8s 12.0s 14.0s 15.0s 3". */
    private static List<String> rows(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object row : (List<?>) Mod.field(McCompat.screen(mc), "rows")) {
                String[] cells = (String[]) Mod.field(row, "cells");
                out.add(Mod.field(row, "name") + " " + String.join(" ", Arrays.copyOfRange(cells, 1, cells.length)));
            }
            return out;
        });
    }

    /** Clicks this column's title and returns the rooms' order. */
    private static List<String> sortBy(Session c, int column) {
        run(c, () -> {
            Screen screen = McCompat.screen(Minecraft.getInstance());
            int x = column == 0 ? (Integer) Mod.field(screen, "listX") + 12 : (Integer) Mod.call(screen, "right", column) - 6;
            screen.mouseClicked(click(x, (Integer) Mod.field(screen, "listY") - 7), false);
        });
        return rows(c).stream().map(r -> r.substring(0, r.indexOf(' '))).toList();
    }

    private static void list(Session c) {
        JsonObject f7 = obj("Mossy", room(9_800, 36_000, 3, 14_000, 30_000, 2), "Cobwebs", room(15_300, 15_300, 1),
                "Doors", room(0, 0, 0, 8_000, 8_000, 1), "Quiz", room(64_200, 128_400, 2));
        try (Settings set = on(c); Records records = new Records(c, KIND, obj("F7", f7, "M7", obj("Mossy", room(7_000, 7_000, 1)))))  {
            dungeon(c);
            c.onClient(mc -> Mod.staticCall(RECORDS, "all"));
            HxBestPace1225Cases.drain();
            set.field(CFG, "enabled", false);
            List<String> off = labels(tab(c));
            c.check(off.size() == 1 && off.get(0).startsWith("Room Times"), "switched off, the tab shows " + off);
            set.field(CFG, "enabled", true);
            List<String> rows = labels(tab(c));
            c.check(rows.size() == 5, "switched on, the tab shows " + rows);
            press(c, "Open Room List", tab(c));
            c.check(c.onClient(mc -> McCompat.screen(mc) != null && McCompat.screen(mc).getClass().getName().endsWith(SCREEN)),
                    "Open Room List did not open the room list");
            c.ctx().waitTicks(3);

            List<String> want = List.of("Cobwebs 15.3s 15.3s - - 1", "Doors - - 8.0s 8.0s -", "Mossy 9.8s 12.0s 14.0s 15.0s 3", "Quiz 1m 04.2s 1m 04.2s - - 2");
            c.check(rows(c).equals(want), "on the floor he is on the list reads " + rows(c));
            HxBestPace1225Cases.shot(c, "f7");
            Object[][] orders = {{1, "Quiz Cobwebs Mossy Doors"}, {1, "Mossy Cobwebs Quiz Doors"}, {3, "Mossy Doors Cobwebs Quiz"},
                    {5, "Mossy Quiz Cobwebs Doors"}, {0, "Cobwebs Doors Mossy Quiz"}, {0, "Quiz Mossy Doors Cobwebs"}};
            for (Object[] o : orders) {
                List<String> order = sortBy(c, (Integer) o[0]);
                c.check(String.join(" ", order).equals(o[1]), "after a click on column " + o[0] + " the order is " + order + ", want " + o[1]);
            }

            // A time kept while the list is open shows at once.
            run(c, () -> Mod.staticCall(RECORDS, "add", "F7", "Cobwebs", false, 5_000L));
            HxBestPace1225Cases.drain();
            c.ctx().waitTicks(3);
            c.check(rows(c).contains("Cobwebs 5.0s 10.1s - - 2"), "after a new time the list reads " + rows(c));

            press(c, "Floor: F7", c.onClient(mc -> List.copyOf(McCompat.screen(mc).children())));
            c.check(rows(c).equals(List.of("Mossy 7.0s 7.0s - - 1")), "on M7 the list reads " + rows(c));
            c.check(labels(c.onClient(mc -> List.copyOf(McCompat.screen(mc).children()))).contains("Floor: M7"), "the floor button does not read M7");
        } finally {
            closeScreen(c);
        }
    }

    // ---- 1225-hx-roomtimes-persist ---------------------------------------------------------------------------------

    private static void persist(Session c) {
        String[] switches = {"enabled", "hud", "newBest", "everyRoom"};
        Settings set = on(c);
        try {
            for (boolean value : new boolean[]{true, false}) {
                run(c, () -> {
                    for (String s : switches) {
                        setInstanceField(Mod.cfg(CFG), s, value);
                    }
                    Mod.call(Mod.cfg(CFG), "save");
                    Mod.staticCall(CFG, "load");
                });
                for (String s : switches) {
                    c.check(c.onClient(mc -> (Boolean) Mod.field(Mod.cfg(CFG), s)) == value, s + " saved " + value + " came back the other way");
                }
            }
        } finally {
            set.close();
            // load() made a new singleton: the defaults go back on it and on disk.
            run(c, () -> {
                for (String s : switches) {
                    setInstanceField(Mod.cfg(CFG), s, s.equals("newBest"));
                }
                Mod.call(Mod.cfg(CFG), "save");
            });
        }
    }
}
