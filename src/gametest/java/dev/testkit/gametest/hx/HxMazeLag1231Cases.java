package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * mazemarket-1231: Auto Teleport Maze on a slow line (his 12-30 11:10 PM run: a 1400 ms round trip), on HxMaze1223Cases' maze.
 * <ul>
 *   <li>1231-hx-maze-highping: with a 2800 ms round trip every pad's teleport comes over three seconds after the walk onto it
 *       began; the auto waits for it and never gives the maze up.</li>
 *   <li>1231-hx-maze-putback-&lt;idle|use|swap|tp&gt;: the maze is done and the server puts him back inside it while Auto Secret
 *       runs: he walks out of the door again, with his own use, hotbar swap or a teleport's accept in the auto's ticks.</li>
 *   <li>1231-hx-maze-ownkey: the forward key the auto holds is no press of his to Auto Clear; his own is.</li>
 * </ul>
 */
final class HxMazeLag1231Cases {

    private static final String MAZE = "autopuzzles.AutoTeleportMaze";
    private static final String CLEAR = "autoclear.AutoClearFeature";
    private static final int ROUND_TRIP_MS = 2800;
    private static boolean pinging;
    private static volatile boolean wantPing;

    private HxMazeLag1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-maze-highping", c -> play(c, "idle", ROUND_TRIP_MS));
        for (String a : new String[]{"idle", "use", "swap", "tp"}) {
            s.test("1231-hx-maze-putback-" + a, c -> play(c, a, 50));
        }
        s.test("1231-hx-maze-ownkey", HxMazeLag1231Cases::ownKey);
    }

    private static void play(Session c, String act, int latency) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Teleport Maze is cheat-only");
            return;
        }
        dungeon(c);
        BlockPos mid = ((BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 0)).atY(69);
        HxMaze1223Cases maze = new HxMaze1223Cases(new int[]{mid.getX() - 15, mid.getZ() - 15, 0});
        boolean slow = latency == ROUND_TRIP_MS;
        try {
            HxMaze1223Cases.latencyMs = latency;
            HxMaze1223Cases.rounds = 1;
            HxMaze1223Cases.roundTicks = slow ? 1500 : 500;
            if (slow) {
                HxMaze1223Cases.beforeRound = HxMazeLag1231Cases::measured;
                HxMaze1223Cases.afterRound = HxMazeLag1231Cases::neverGivenUp;
            } else {
                HxMaze1223Cases.afterRound = k -> putBack(k, maze);
            }
            maze.same(c, act);
        } finally {
            wantPing = false;
            HxMaze1223Cases.latencyMs = 50;
            HxMaze1223Cases.rounds = 2;
            HxMaze1223Cases.roundTicks = 500;
            HxMaze1223Cases.beforeRound = k -> { };
            HxMaze1223Cases.afterRound = k -> null;
        }
    }

    /** The mod has measured the round trip, as Auto Routes has it do in a real run. */
    private static void measured(Session c) {
        c.onClient(mc -> {
            if (!pinging) {
                pinging = true;
                Mod.staticCall("util.PingTracker", "addDemand", (BooleanSupplier) () -> wantPing);
            }
            wantPing = true;
            gaveUp().clear();
            return null;
        });
        c.waitUntil("the round trip is measured",
                mc -> (Integer) Mod.staticCall("util.PingTracker", "automationMs") > ROUND_TRIP_MS - 100, 400);
    }

    private static String neverGivenUp(Session c) {
        return c.onClient(mc -> gaveUp().isEmpty()) ? null : "the maze was given up on the way";
    }

    @SuppressWarnings("unchecked")
    private static java.util.Collection<Object> gaveUp() {
        Object o = Mod.field("autopuzzles.AutoPuzzleActivity", "gaveUpRooms");
        return o instanceof Map<?, ?> m ? (java.util.Collection<Object>) m.keySet() : (java.util.Collection<Object>) o;
    }

    private static String putBack(Session c, HxMaze1223Cases maze) {
        Object before = c.onClient(mc -> {
            Object old = Mod.field("autoclear.ClearHooks", "secretRunning");
            Mod.setField("autoclear.ClearHooks", "secretRunning", (BooleanSupplier) () -> true);
            return old;
        });
        try {
            for (int i = 0; i < 40 && c.onClient(mc -> HxMaze1223Cases.inRoom()); i++) {
                c.ctx().waitTick();
            }
            if (c.onClient(mc -> HxMaze1223Cases.inRoom())) {
                return "still in the maze after it was done";
            }
            c.ctx().waitTicks(5);
            maze.tp(c, 15.5, 69.0, 5.5, 0.0);
            c.waitUntil("put back inside the maze", mc -> HxMaze1223Cases.inRoom(), 60);
            int door = maze.at(0, 0, 0).getZ();
            int t = 0;
            while (t < 100 && c.onClient(mc -> mc.player.getZ() > door - 0.3 || HxMaze1223Cases.inRoom())) {
                c.ctx().waitTick();
                t++;
            }
            c.note("put back 7 blocks inside: out of the door after " + t + " tick(s)");
            return t < 100 ? null : "he stayed in the maze the server put him back in: at "
                    + c.onClient(mc -> mc.player.position().toString());
        } finally {
            c.onClient(mc -> {
                Mod.setField("autoclear.ClearHooks", "secretRunning", before);
                return null;
            });
        }
    }

    private static void ownKey(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Teleport Maze is cheat-only");
            return;
        }
        String[] read = c.onClient(mc -> {
            KeyMapping key = mc.options.keyUp;
            try {
                key.setDown(true);
                Mod.setField(MAZE, "walking", true);
                Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", Set.of());
                String auto = pressed(mc);
                Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", Set.of("key.forward"));
                String both = pressed(mc);
                Mod.setField(MAZE, "walking", false);
                String his = pressed(mc);
                return new String[]{auto, both, his};
            } finally {
                Mod.setField(MAZE, "walking", false);
                Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", null);
                key.setDown(false);
                Arrays.fill((boolean[]) Mod.field(CLEAR, "wasDown"), false);
            }
        });
        c.check("forward".equals(read[1]) && "forward".equals(read[2]), "his own forward key was not read: " + Arrays.toString(read));
        c.check(read[0] == null, "Auto Clear read the maze walk's own key as his: " + read[0]);
        c.note("the auto's key: none; his, with and without the auto walking: forward");
    }

    private static String pressed(Minecraft mc) {
        Arrays.fill((boolean[]) Mod.field(CLEAR, "wasDown"), false);
        return (String) Mod.staticCall(CLEAR, "userInput", mc);
    }
}
