package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1223-ui-firstuse-warm (firstuse-1223), at the title screen before any world: in every session of killer560's logs the
 * first world tick, the first dungeon tick, the first map and the first HUD frame each hung on classes and JDK date text
 * loaded in the middle of the frame. All of that is loaded by now. The clock's first text is judged by what the client
 * thread allocates for it, which a busy PC does not change: 350 KB to 1 MB with the JDK's date text cold, 1.5 KB warm.
 *
 * <p>1223-ui-firstuse-packages (firstuse-rest-1223), at the same place: what was left, the menu's own classes, those of the
 * features that hung the first Skyblock and first dungeon tick, the two tables the dungeon parsed in a tick and in a frame,
 * and the menu's cards, which its first opening made.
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

    static void packages(UiCase c) {
        List<String> want = new ArrayList<>();
        for (String p : List.of("gui", "scoreboard", "secretwaypoints", "bloodrush", "doorhelpers", "livemap.predict")) {
            var dir = FabricLoader.getInstance().getModContainer("killer560smod")
                    .flatMap(m -> m.findPath("com/killer560/hub/" + p.replace('.', '/'))).orElseThrow();
            try (var files = Files.newDirectoryStream(dir, "*.class")) {
                files.forEach(f -> want.add(p + "." + f.getFileName().toString().replace(".class", "")));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        List<String> tables = List.of("bloodrush.BloodRushData#data", "livemap.DoorPredictor#table");
        List<String> missing = List.of(), unread = List.of();
        for (int i = 0; i < 40; i++) {
            missing = missing(want);
            unread = tables.stream().filter(t -> Mod.staticField(t.split("#")[0], t.split("#")[1]) == null).toList();
            if (missing.isEmpty() && unread.isEmpty()) {
                break;
            }
            c.ticks(5);
        }
        c.note(want.size() + " classes, " + missing.size() + " not loaded before the first world and the first menu: "
                + missing.stream().limit(40).toList() + "; tables not read: " + unread);
        double cards = c.onClient(mc -> {
            if (Mod.staticField("gui.ModScreen", "tabs") != null) {
                return 0.0;
            }
            long t0 = System.nanoTime();
            Mod.staticCall("gui.ModScreen", "ensureTabs");
            return (System.nanoTime() - t0) / 1e6;
        });
        c.note("the first opening of the menu makes its cards for " + String.format(Locale.ROOT, "%.1f", cards) + " ms");
        c.check(want.size() > 150, "control: only " + want.size() + " classes found in the jar");
        c.check(missing.isEmpty(), missing.size() + " classes are loaded in the middle of a frame: " + missing.stream().limit(12).toList());
        c.check(unread.isEmpty(), "tables parsed in the middle of a tick or a frame: " + unread);
        c.check(cards == 0, "the menu's cards are first made when it is opened");
    }

    private static List<String> missing(List<String> want) {
        return want.stream().filter(n -> !FabricLauncherBase.getLauncher().isClassLoaded("com.killer560.hub." + n)).toList();
    }
}
