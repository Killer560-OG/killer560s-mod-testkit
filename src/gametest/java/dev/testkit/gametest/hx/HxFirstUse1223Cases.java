package dev.testkit.gametest.hx;

import com.sun.management.ThreadMXBean;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.phys.Vec3;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 1223-hx-firstuse-ticks (firstuse-rest-1223): what one tick of every session of killer560's logs read on the client thread.
 *
 * <p>The first inventory look of How Lucky Are You on Skyblock parsed its 440 KB drop table there (25 to 35 ms, 25 MB): it
 * is read in the background now, and the look waits for it. Judged by what the client thread allocates, which a busy PC
 * does not change. The first dungeon tick worked out every captured room's block names for the map's room prediction (12
 * to 18 ms): that is done in the background in the first world, before any dungeon. The first walk Auto Routes planned ahead
 * in a trap room read the whole region of its world there (55 to 146 ms): the planning thread reads it now.
 */
final class HxFirstUse1223Cases {

    private static final String TABLE = "luck.DropTable", DETECTOR = "luck.LuckDetector";
    private static final String PREDICTOR = "livemap.predict.RoomPredictor";
    /** The first walk planned ahead also links its classes there (1.4 MB); the region of its world is 13 MB more. */
    private static final long LOOK_BYTES = 2_000_000, AHEAD_BYTES = 5_000_000;

    private HxFirstUse1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-firstuse-ticks", HxFirstUse1223Cases::ticks);
    }

    private static void ticks(Session c) {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long bytes = c.onClient(mc -> {
            Mod.staticCall(DETECTOR, "resetForTest");
            Mod.setField(TABLE, "instance", null);
            forget(TABLE, "reading");
            long b0 = bean.getCurrentThreadAllocatedBytes();
            Mod.staticCall(DETECTOR, "scanInventory", mc);
            return bean.getCurrentThreadAllocatedBytes() - b0;
        });
        c.note("the first inventory look allocated " + bytes / 1024 + " KB on the client thread");
        for (int i = 0; i < 200 && c.onClient(mc -> Mod.staticField(TABLE, "instance") == null); i++) {
            c.ctx().waitTick();
        }
        boolean looked = c.onClient(mc -> {
            Mod.staticCall(DETECTOR, "resetForTest");
            Mod.staticCall(DETECTOR, "scanInventory", mc);
            return Mod.staticField(DETECTOR, "snapshot") != null;
        });

        Object cfg = Mod.cfg("livemap.predict.PredictiveRoomsConfig");
        boolean was = (Boolean) Mod.call(cfg, "isEnabledRaw");
        for (int i = 0; i < 600 && !(Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"); i++) {
            c.ctx().waitTick();
        }
        Map<?, ?> names = (Map<?, ?>) Mod.staticField(PREDICTOR, "NORM_CACHE");
        boolean dungeon = c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"));
        try {
            c.hx().sidebar("\u00a7e\u00a7lSKYBLOCK", "\u00a7710/31/26 \u00a78m12AB", "", " \u00a77\u23e3 \u00a7bHub", "", "\u00a7ewww.hypixel.net");
            c.waitUntil("the mod sees Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows"), 100);
            c.ctx().runOnClient(mc -> {
                names.clear();
                Mod.setField(PREDICTOR, "infoCache", null);
                forget(PREDICTOR, "namesRead");
                Mod.call(cfg, "setEnabled", true);
            });
            for (int i = 0; i < 100 && names.size() < 50; i++) {
                c.ctx().waitTick();
            }
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfg, "setEnabled", was));
        }
        c.note("rooms whose block names are worked out before a dungeon: " + names.size());

        List<String> problems = new ArrayList<>();
        want(problems, bytes < LOOK_BYTES, "the first inventory look read the drop table on the client thread: " + bytes / 1024 + " KB");
        want(problems, looked, "no inventory look was taken with the table there");
        want(problems, !dungeon, "control: this session is not in a dungeon");
        want(problems, names.size() >= 50, "the first dungeon tick has to work out the rooms' block names: " + names.size() + " done before it");
        if (Mod.isCheat()) {
            planAhead(c, bean, problems);
        }
        c.check(problems.isEmpty(), String.join("; ", problems));
    }

    /** A walk of three blocks over the session's platform, planned ahead as Auto Routes plans one in a trap room. */
    private static void planAhead(Session c, ThreadMXBean bean, List<String> problems) {
        AtomicReference<Object> walk = new AtomicReference<>();
        long[] bytes = new long[1];
        boolean started = c.onClient(mc -> {
            Vec3 from = new Vec3(-419.5, 151, -419.5);
            long b0 = bean.getCurrentThreadAllocatedBytes();
            boolean on = (Boolean) Mod.staticCall("ap3.Ap3TrapWalk", "prePlan", mc, mc.player, from, from.add(3, 0, 0), 0.4,
                    "testkit walk ahead", (Consumer<Object>) walk::set);
            bytes[0] = bean.getCurrentThreadAllocatedBytes() - b0;
            return on;
        });
        long end = System.nanoTime() + 60_000_000_000L;
        while (started && walk.get() == null && System.nanoTime() < end) {
            c.ctx().waitTick();
        }
        int steps = walk.get() == null ? 0 : ((List<?>) Mod.call(walk.get(), "steps")).size();
        c.note("a walk planned ahead: " + steps + " ticks long, " + bytes[0] / 1024 + " KB allocated on the client thread");
        want(problems, steps > 0, "control: no walk was planned ahead (started " + started + ")");
        want(problems, bytes[0] < AHEAD_BYTES, "a walk planned ahead read its world on the client thread: " + bytes[0] / 1024 + " KB");
    }

    private static void want(List<String> problems, boolean ok, String problem) {
        if (!ok) {
            problems.add(problem);
        }
    }

    /** Clears a "was done" switch that jars without the fix do not have. */
    private static void forget(String cls, String flag) {
        try {
            Mod.setField(cls, flag, false);
        } catch (RuntimeException | AssertionError e) {
            // the jar the case has to fail on
        }
    }
}
