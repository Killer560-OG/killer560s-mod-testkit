package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1223-ui-firstuse-warm (firstuse-1223), at the title screen before any world: in every session of killer560's logs the
 * first world tick, the first dungeon tick, the first map and the first HUD frame each hung on classes and JDK date text
 * loaded in the middle of the frame. All of that is loaded by now. The clock's first text is judged by what the client
 * thread allocates for it, which a busy PC does not change: 350 KB to 1 MB with the JDK's date text cold, 1.5 KB warm.
 */
final class FirstUse1223Cases {

    private static final long CLOCK_BYTES = 100_000;

    private FirstUse1223Cases() {
    }

    static void warm(UiCase c) {
        List<String> want = new ArrayList<>(List.of("livemap.MapPainter", "livemap.MapDrawCache", "livemap.PredictedRoomsPainter"));
        if (Mod.isCheat()) {
            want.addAll(List.of("autopuzzles.AutoBlaze", "autopuzzles.AutoTeleportMaze", "autopuzzles.AutoWeirdos",
                    "autopuzzles.AutoIceFill", "autopuzzles.AutoTicTacToe", "autopuzzles.AutoWater",
                    "livemap.autoclear.EtherwarpPathfinder", "livemap.autoclear.WarpGraph", "livemap.autoclear.ExactWarpSearch"));
        }
        List<String> missing = missing(want);
        for (int i = 0; i < 40 && !missing.isEmpty(); i++) {
            c.ticks(5);
            missing = missing(want);
        }
        c.ticks(20); // the clock's own warm-up, started in the same tick
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] cost = c.onClient(mc -> {
            Object cfg = Mod.cfg("realtime.RealTimeConfig");
            boolean zone = (Boolean) Mod.call(cfg, "isShowZoneAbbreviation");
            Mod.staticCall("realtime.RealTimeFeature", "currentZone", cfg); // the reflection and the class, not the text
            Mod.call(cfg, "setShowZoneAbbreviation", true);
            try {
                long b0 = bean.getCurrentThreadAllocatedBytes(), t0 = System.nanoTime();
                Mod.staticCall("realtime.RealTimeFeature", "buildText", cfg);
                return new long[]{bean.getCurrentThreadAllocatedBytes() - b0, System.nanoTime() - t0};
            } finally {
                Mod.call(cfg, "setShowZoneAbbreviation", zone);
            }
        });
        c.note(String.format(Locale.ROOT, "first clock text %d bytes, %.1f ms; not loaded before the first world: %s",
                cost[0], cost[1] / 1e6, missing));
        c.check(missing.isEmpty(), "loaded only in the first world or dungeon, in the middle of a frame: " + missing);
        c.check(cost[0] < CLOCK_BYTES, "the clock's first text loads the JDK's date text in the frame: " + cost[0] + " bytes");
    }

    private static List<String> missing(List<String> want) {
        return want.stream().filter(n -> !FabricLauncherBase.getLauncher().isClassLoaded("com.killer560.hub." + n)).toList();
    }
}
