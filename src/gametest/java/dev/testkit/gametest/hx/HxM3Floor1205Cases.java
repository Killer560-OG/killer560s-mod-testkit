package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Field;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * m3splits-1205 (his 26.3 log 12-05, every M3 run): in the Guardians phase Hypixel's sidebar swaps its date, season and
 * "The Catacombs (M3)" lines for four Guardian health lines for ~20 s. DungeonState read the floor as null, so Split Timers
 * reset (no Professor or Total split), the run timer restarted and the map, waypoints and score reset mid-boss.
 * Fixed: the floor holds in the same world while the sidebar still shows Time Elapsed and Cleared.
 */
final class HxM3Floor1205Cases {

    private static final String DS = "secrets.DungeonState";
    private static final String SPLITS = "splittimers.SplitTimersFeature";
    private static final String SPLIT_CFG = "splittimers.SplitTimersConfig";
    private static final String RUN = "secrets.DungeonRun";
    static final String[] LINES = {
            "[NPC] Mort: Here, I found this map when I first entered the dungeon.",
            "The BLOOD DOOR has been opened!",
            "[BOSS] The Watcher: You have proven yourself. You may pass.",
            "[BOSS] The Professor: I was burdened with terrible news recently...",
    };

    private HxM3Floor1205Cases() {
    }

    static void register(Session s) {
        s.test("1205-hx-m3-guardians-floor", HxM3Floor1205Cases::guardians);
    }

    /** His sidebar at 17:58:12 (logger), Guardian lines in place of the date and area lines. */
    private static void guardianBoard(Session c) {
        JsonObject r = new JsonObject();
        r.addProperty("title", "SKYBLOCK");
        JsonArray l = new JsonArray();
        for (String s : new String[]{"§!", "§8 - §cHealthy§a 120M§c❤", "§8 - §cReinforce§cd§a 140M§c❤",
                "§8 - §cLaser§a 120M§c❤", "§8 - §cChaos§a 120M§c❤", "§v", "Time Elapsed: §a01m 34s",
                "Cleared: §a100% §8(225)", "§s", "§e[H] §aHxMateA §a10,478§c❤", "§h", "§ewww.hypixel.net"}) {
            l.add(s);
        }
        r.add("lines", l);
        c.hx().call("sidebar.set", r);
    }

    private static long[] times() {
        try {
            Object run = Mod.field(SPLITS, "run");
            Field f = run.getClass().getDeclaredField("timeMs");
            f.setAccessible(true);
            return ((long[]) f.get(run)).clone();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String floor(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(DS, "getFloor"));
    }

    private static void guardians(Session c) {
        try (Settings set = new Settings(c).with(SPLIT_CFG, "Enabled", true)) {
            run(c, () -> Mod.staticCall(RUN, "resetForTest"));
            sidebar(c, "template", "dungeon", "floor", "M3");
            c.waitUntil("in M3 (DungeonState.getFloor)", mc -> "M3".equals(Mod.staticCall(DS, "getFloor")), 100);
            c.hx().chat("Starting in 1 second.");
            for (String line : LINES) {
                c.ctx().waitTicks(3);
                c.hx().chat(line);
            }
            c.waitUntil("Professor split recorded", mc -> {
                long[] t = times();
                return t.length == 5 && t[3] != 0L;
            }, 60);
            guardianBoard(c);
            c.ctx().waitTicks(60);
            String held = floor(c);
            long[] mid = c.onClient(mc -> times());
            c.note("floor in the Guardians phase: " + held + ", split times " + java.util.Arrays.toString(mid));
            c.check("M3".equals(held), "floor lost in the Guardians phase: " + held);
            c.check(mid.length == 5 && mid[3] != 0L, "Split Timers reset in the Guardians phase: " + java.util.Arrays.toString(mid));
            sidebar(c, "template", "dungeon", "floor", "M3");
            c.ctx().waitTicks(5);
            c.hx().chat("                ☠ Defeated The Professor in 02m 15s");
            c.waitUntil("Total split recorded", mc -> {
                long[] t = times();
                return t.length == 5 && t[4] != 0L;
            }, 60);
            c.note("Total recorded after the Guardians phase");
        } finally {
            run(c, () -> Mod.staticCall(RUN, "resetForTest"));
            hub(c);
            run(c, () -> Mod.staticCall(SPLITS, "resetAll"));
        }
    }
}
