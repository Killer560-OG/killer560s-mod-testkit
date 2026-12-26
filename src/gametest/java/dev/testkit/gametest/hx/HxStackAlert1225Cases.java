package dev.testkit.gametest.hx;

import com.mojang.authlib.GameProfile;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.UUID;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Stacking Alert (Dungeon Alerts): the client and two client-side teammates stand in rooms of a floor given to the live map,
 * with the map item's own room states. Every case moves real player entities and reads the alert the player sees.
 */
final class HxStackAlert1225Cases {

    static final String CFG = "dungeonalerts.DungeonAlertsConfig";
    static final String FEATURE = "dungeonalerts.DungeonAlertsFeature";
    static final String LIVEMAP = "livemap.LiveMapFeature";
    static final String KEY = "stacking";
    private static final int MATE_ID_BASE = 911_225;
    private static final int DELAY_S = 2;

    /** Room letters on a 6x6 floor, every cell between them a door so the world scan finds nothing to add. */
    private static final String[] ROOMS = {"Mossy|1x1|NORMAL", "Cobwebs|1x1|NORMAL", "Doors|1x1|NORMAL", "Blood|1x1|BLOOD",
            "Fairy|1x1|FAIRY", "Entrance|1x1|ENTRANCE", "Quiz|1x1|PUZZLE"};
    private static final int A = 0;
    private static final int B = 1;
    private static final int CLEARED = 2;
    private static final int BLOOD = 3;
    private static final int FAIRY = 4;
    private static final int ENTRANCE = 5;
    private static final int PUZZLE = 6;
    /** A tile the map knows as a room without knowing which: no name, no type. */
    private static final int UNNAMED = 7;
    private static final String STATES = "rrcrrrrr";

    private HxStackAlert1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-stackalert-with-you", HxStackAlert1225Cases::withYou);
        s.test("1225-hx-stackalert-silent", HxStackAlert1225Cases::silent);
        s.test("1225-hx-stackalert-others", HxStackAlert1225Cases::others);
        s.test("1225-hx-stackalert-persist", HxStackAlert1225Cases::persist);
    }

    // ---- the floor -------------------------------------------------------------------------------------------------

    /** Eight rooms, four to a row at the grid's top-left, so all of them are inside the client's loaded chunks. */
    private static int gx(int room) {
        return room % 4 * 2;
    }

    private static int gz(int room) {
        return room / 4 * 2;
    }

    private static double x(int room) {
        return -185 + 16 * gx(room) + 0.5;
    }

    private static double z(int room) {
        return -185 + 16 * gz(room) + 0.5;
    }

    /** A grid of {@code fill} with one letter for each room. */
    private static String[] grid(char fill, String letters) {
        char[][] cells = new char[11][11];
        for (char[] row : cells) {
            java.util.Arrays.fill(row, fill);
        }
        for (int r = 0; r < letters.length(); r++) {
            cells[gz(r)][gx(r)] = letters.charAt(r);
        }
        return java.util.Arrays.stream(cells).map(String::new).toArray(String[]::new);
    }

    /** These rooms with the map item's state of each (r open, c cleared); a state too many is a tile of no known room. */
    static void loadFloor(Session c, String[] rooms, String states) {
        String letters = "abcdefgh".substring(0, rooms.length) + "=".repeat(states.length() - rooms.length);
        run(c, () -> {
            Mod.staticCall(LIVEMAP, "testLoadFloor", grid('D', letters), rooms);
            Mod.staticCall(LIVEMAP, "testLoadMap", (Object) grid('.', states));
        });
    }

    /** New states on the map item, the floor as it was. */
    static void loadMap(Session c, String states) {
        run(c, () -> Mod.staticCall(LIVEMAP, "testLoadMap", (Object) grid('.', states)));
    }

    private static void stage(Session c) {
        stage(c, ROOMS, STATES);
        run(c, () -> Mod.staticCall("dungeonalerts.StackAlert", "onWorldChange"));
    }

    /** The client in the first room, HxMateA in the second and HxMateB in the third. */
    static void stage(Session c, String[] rooms, String states) {
        dungeon(c);
        c.server().command("forceload add -200 -200 -80 -140");
        for (int r = 0; r < states.length(); r++) {
            int bx = (int) Math.floor(x(r));
            int bz = (int) Math.floor(z(r));
            c.server().command(String.format("fill %d 69 %d %d 69 %d stone", bx - 2, bz - 2, bx + 2, bz + 2));
            c.server().command(String.format("fill %d 70 %d %d 73 %d air", bx - 2, bz - 2, bx + 2, bz + 2));
        }
        built(c);
        me(c, A);
        c.onClient(mc -> {
            mate(mc, 0, "HxMateA", B);
            mate(mc, 1, "HxMateB", CLEARED);
            return null;
        });
        loadFloor(c, rooms, states);
    }

    static void clean(Session c) {
        c.onClient(mc -> {
            for (int i = 0; i < 2; i++) {
                if (mc.level != null && mc.level.getEntity(MATE_ID_BASE + i) != null) {
                    mc.level.removeEntity(MATE_ID_BASE + i, Entity.RemovalReason.DISCARDED);
                }
            }
            Mod.setField(LIVEMAP, "bossLatched", false);
            Mod.staticCall(LIVEMAP, "testLoadMap", (Object) new String[0]);
            Mod.staticCall(LIVEMAP, "testLoadFloor", new String[0], new String[0]);
            return null;
        });
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        c.server().command("forceload remove -200 -200 -80 -140");
        dungeon(c);
    }

    static void me(Session c, int room) {
        c.hx().call("dungeon.tp", "x", x(room), "y", 70.0, "z", z(room), "yaw", 0f, "pitch", 0f);
        c.waitUntil("the client stands in room " + room, mc -> mc.player != null && Math.abs(mc.player.getX() - x(room)) < 1
                && Math.abs(mc.player.getZ() - z(room)) < 1, 100);
    }

    private static void mate(Minecraft mc, int i, String name, int room) {
        Entity there = mc.level.getEntity(MATE_ID_BASE + i);
        if (there == null) {
            RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), name));
            p.setId(MATE_ID_BASE + i);
            p.setPos(x(room), 70, z(room) + 1.5);
            mc.level.addEntity(p);
        } else {
            there.setPos(x(room), 70, z(room) + 1.5);
        }
    }

    static void moveMate(Session c, int i, int room) {
        c.onClient(mc -> {
            mate(mc, i, i == 0 ? "HxMateA" : "HxMateB", room);
            return null;
        });
    }

    private static Settings on(Session c) {
        return new Settings(c).field(CFG, "stackAlert", true).field(CFG, "stackOthers", false).field(CFG, "stackSound", true)
                .field(CFG, "stackSeconds", DELAY_S);
    }

    private static int alerts(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(FEATURE, "alertCount", KEY));
    }

    private static int sounds(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("util.Alerts", "soundsPlayed"));
    }

    /** Waits for the next alert and returns the subtitle on screen. */
    private static String next(Session c, String what, int before) {
        c.waitUntil(what, mc -> (Integer) Mod.staticCall(FEATURE, "alertCount", KEY) > before, 160);
        c.check(alerts(c) == before + 1, what + ": " + (alerts(c) - before) + " alerts at once");
        c.check("Stacked!".equals(shown(c, "title")), "the title reads " + shown(c, "title"));
        return shown(c, "subtitle");
    }

    /** The title or subtitle on screen without its color codes. */
    private static String shown(Session c, String field) {
        return ChatFormatting.stripFormatting(c.onClient(mc -> HxAlerts1025Cases.guiText(mc, field)));
    }

    /** Nothing may alert while everybody stays put for longer than the delay and two polls. */
    private static void quiet(Session c, String what, int before) {
        long until = System.currentTimeMillis() + DELAY_S * 1000L + 1500L;
        while (System.currentTimeMillis() < until) {
            c.ctx().waitTicks(10);
        }
        c.check(alerts(c) == before, what + ": alerted '" + shown(c, "subtitle") + "'");
    }

    // ---- the cases -------------------------------------------------------------------------------------------------

    /** You and a teammate: off is silent, a walk-through is silent, a stay alerts after the delay, once per player and room. */
    private static void withYou(Session c) {
        try (Settings set = on(c)) {
            stage(c);
            String scan = c.onClient(mc -> (String) Mod.staticCall(LIVEMAP, "scanConsumers"));
            c.check(scan.contains("StackAlert"), "the map scan does not run for the alert: " + scan);
            set.field(CFG, "stackAlert", false);
            int none = alerts(c);
            moveMate(c, 0, A);
            quiet(c, "switch OFF, HxMateA in Mossy with you", none);
            moveMate(c, 0, B);
            set.field(CFG, "stackAlert", true);
            c.ctx().waitTicks(25);

            // Two walks through the room, each shorter than the delay, never add up.
            for (int i = 0; i < 3; i++) {
                moveMate(c, 1, A);
                c.ctx().waitTicks(20);
                moveMate(c, 1, B);
                c.ctx().waitTicks(20);
            }
            c.check(alerts(c) == none, "HxMateB walking through Mossy alerted");
            moveMate(c, 1, CLEARED);

            int sound = sounds(c);
            long in = System.currentTimeMillis();
            moveMate(c, 0, A);
            String first = next(c, "HxMateA stays in Mossy", none);
            long after = System.currentTimeMillis() - in;
            c.check("HxMateA is in Mossy too".equals(first), "the first alert reads '" + first + "'");
            c.check(after >= DELAY_S * 1000L, "alerted " + after + " ms after HxMateA came in, the delay is " + DELAY_S + " s");
            c.check(sounds(c) == sound + 1, "played " + (sounds(c) - sound) + " sounds with Stacking Sound on");
            c.note("off: silent; walk-throughs: silent; stay: '" + first + "' after " + after + " ms; "
                    + c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-title")).getFileName());
            quiet(c, "HxMateA still in Mossy", none + 1);

            // A second teammate is news and both are named; without the sound switch it is silent to the ear.
            set.field(CFG, "stackSound", false);
            sound = sounds(c);
            moveMate(c, 1, A);
            String second = next(c, "HxMateB joins Mossy", none + 1);
            c.check("HxMateA and HxMateB are in Mossy too".equals(second), "with two teammates it reads '" + second + "'");
            c.check(sounds(c) == sound, "played a sound with Stacking Sound off");

            // Somebody already named who comes back to the same room is not named again.
            moveMate(c, 0, B);
            moveMate(c, 1, CLEARED);
            c.ctx().waitTicks(25);
            moveMate(c, 0, A);
            quiet(c, "HxMateA back in Mossy", none + 2);

            // In another room they are.
            me(c, B);
            moveMate(c, 0, B);
            String other = next(c, "HxMateA in Cobwebs too", none + 2);
            c.check("HxMateA is in Cobwebs too".equals(other), "the next room reads '" + other + "'");
        } finally {
            clean(c);
        }
    }

    /** All three together where it is no waste, or where the map cannot say: silent. The same three in an open room: alert. */
    private static void silent(Session c) {
        try (Settings set = on(c).field(CFG, "stackOthers", true)) {
            stage(c);
            int none = alerts(c);
            Object[][] rooms = {{"a cleared room", CLEARED}, {"Blood", BLOOD}, {"Fairy", FAIRY}, {"the Entrance", ENTRANCE},
                    {"a room the map does not know", UNNAMED}};
            for (Object[] r : rooms) {
                int room = (Integer) r[1];
                me(c, room);
                moveMate(c, 0, room);
                moveMate(c, 1, room);
                quiet(c, "all three in " + r[0], none);
            }
            // In boss the grid under the arena is no room.
            run(c, () -> Mod.setField(LIVEMAP, "bossLatched", true));
            me(c, A);
            moveMate(c, 0, A);
            moveMate(c, 1, A);
            quiet(c, "in boss", none);
            // A dead teammate does not clear anything.
            tab(c, "template", "dungeon", "players", List.of(player("HxMateA", "DEAD", null),
                    player("HxMateB", "Berserk", null), player(self(c), "Archer", null)));
            c.waitUntil("HxMateA shows dead", mc -> (Boolean) Mod.staticCall("leapmenu.PartyTracker", "isDead", "HxMateA"), 100);
            moveMate(c, 1, B);
            run(c, () -> Mod.setField(LIVEMAP, "bossLatched", false));
            quiet(c, "a dead HxMateA in Mossy with you", none);
            // The control: alive again, in the same place, it alerts. A puzzle room counts like any other.
            dungeon(c);
            c.waitUntil("HxMateA alive", mc -> !(Boolean) Mod.staticCall("leapmenu.PartyTracker", "isDead", "HxMateA"), 100);
            String control = next(c, "HxMateA alive in Mossy with you", none);
            c.check("HxMateA is in Mossy too".equals(control), "the control reads '" + control + "'");
            me(c, PUZZLE);
            moveMate(c, 0, PUZZLE);
            String puzzle = next(c, "both in a puzzle room", none + 1);
            c.check("HxMateA is in Quiz too".equals(puzzle), "the puzzle room reads '" + puzzle + "'");
            c.note("silent: cleared, Blood, Fairy, Entrance, unknown, boss, dead; then '" + control + "', '" + puzzle + "'");
        } finally {
            clean(c);
        }
    }

    /** Two teammates without you: only with Teammates Too, and walking in on them is told again because it now concerns you. */
    private static void others(Session c) {
        try (Settings set = on(c)) {
            stage(c);
            int none = alerts(c);
            moveMate(c, 0, B);
            moveMate(c, 1, B);
            quiet(c, "Teammates Too OFF, both mates in Cobwebs", none);
            set.field(CFG, "stackOthers", true);
            String both = next(c, "Teammates Too ON", none);
            c.check("HxMateA and HxMateB are in Cobwebs".equals(both), "the two mates read '" + both + "'");
            quiet(c, "the same two still there", none + 1);
            me(c, B);
            String mine = next(c, "you walked in on them", none + 1);
            c.check("HxMateA and HxMateB are in Cobwebs too".equals(mine), "with you there it reads '" + mine + "'");
            c.note("OFF: silent; ON: '" + both + "'; you join: '" + mine + "'");
        } finally {
            clean(c);
        }
    }

    /** The delay and the switches survive a save and load, and a value outside 2-15 s is brought back in. */
    private static void persist(Session c) {
        Settings set = new Settings(c).field(CFG, "stackAlert", true).field(CFG, "stackOthers", true).field(CFG, "stackSound", false);
        try {
            for (int[] v : new int[][]{{9, 9}, {99, 15}, {0, 2}}) {
                run(c, () -> {
                    setInstanceField(Mod.cfg(CFG), "stackSeconds", v[0]);
                    Mod.call(Mod.cfg(CFG), "save");
                    Mod.staticCall(CFG, "load");
                });
                int read = c.onClient(mc -> (Integer) Mod.field(Mod.cfg(CFG), "stackSeconds"));
                c.check(read == v[1], "a saved delay of " + v[0] + " s came back as " + read);
            }
            c.check(c.onClient(mc -> (Boolean) Mod.field(Mod.cfg(CFG), "stackAlert") && (Boolean) Mod.field(Mod.cfg(CFG), "stackOthers")
                    && !(Boolean) Mod.field(Mod.cfg(CFG), "stackSound")), "a switch did not survive save and load");
        } finally {
            set.close();
            // load() made a new singleton: the defaults go back on it and on disk.
            run(c, () -> {
                setInstanceField(Mod.cfg(CFG), "stackAlert", false);
                setInstanceField(Mod.cfg(CFG), "stackOthers", false);
                setInstanceField(Mod.cfg(CFG), "stackSound", true);
                setInstanceField(Mod.cfg(CFG), "stackSeconds", 5);
                Mod.call(Mod.cfg(CFG), "save");
            });
        }
    }
}
