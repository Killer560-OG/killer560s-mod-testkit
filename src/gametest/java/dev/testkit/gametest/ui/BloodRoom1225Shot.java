package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.compat.McCompat;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A picture of the map with the Blood Room drawn before anything scanned it (mod bloodroom-door-1225). */
final class BloodRoom1225Shot {

    private static final String LMF = "livemap.LiveMapFeature";
    private static final Path SHOTS = Path.of("C:/kmtest/jars/bloodroom-door-1225");

    private BloodRoom1225Shot() {
    }

    /** His run's floor at 11:26:54, the tile west of Lava Ravine's blood door not scanned. */
    private static final String[] FLOOR = {"", "", "", "",
            "      l j k",
            "      D D D",
            "    i=i h=h",
            "    D D ===",
            "  a f g h=h",
            "  = D D D D",
            ".BaDbDcDdDe"};
    private static final String[] ROOMS = {"Lava Ravine|1x2|NORMAL", "Default|1x1|NORMAL", "Tomioka|1x1|NORMAL",
            "Entrance|1x1|ENTRANCE", "Quiz|1x1|PUZZLE", "Teleport Maze|1x1|PUZZLE", "Sarcophagus|1x1|NORMAL",
            "Stairs|2x2|NORMAL", "Red Blue|1x2|NORMAL", "Knight|1x1|CHAMPION", "New Trap|1x1|TRAP", "Hallway|1x1|NORMAL"};

    static void shot(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Funny Map is cheat-only, skipped");
            return;
        }
        boolean[] was = new boolean[1];
        try {
            java.lang.reflect.Method paint = Mod.cls("livemap.LiveMapHudElement")
                    .getDeclaredMethod("testPaint", GuiGraphicsExtractor.class, int.class, int.class, int.class);
            paint.setAccessible(true);
            String inferred = c.onClient(mc -> {
                Object cfg = Mod.cfg("livemap.LiveMapConfig");
                was[0] = (Boolean) Mod.call(cfg, "isFunnyMapRaw");
                Mod.call(cfg, "setFunnyMap", true);
                Mod.staticCall(LMF, "testLoadFloor", FLOOR, ROOMS);
                String found = (String) Mod.staticCall("livemap.MapInference", "testCurrent", "F7");
                McCompat.setScreen(mc, new ChromaWaveCases.Canvas((g, screen) -> {
                    g.pose().pushMatrix();
                    g.pose().scale(1.5f, 1.5f);
                    try {
                        paint.invoke(null, g, 10, 10, -1);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                    g.pose().popMatrix();
                }));
                return found;
            });
            c.check(inferred.contains("Blood@0,10"), "the Blood Room is on the map before the picture: " + inferred);
            c.ticks(8);
            Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name()));
            dev.testkit.harness.Report.screenshot(c.name(), taken);
            Files.createDirectories(SHOTS);
            Files.copy(taken, SHOTS.resolve(c.name() + ".png"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
                Mod.staticCall("livemap.MapInference", "testCurrent", (Object) null);
                Mod.call(Mod.cfg("livemap.LiveMapConfig"), "setFunnyMap", was[0]);
                return null;
            });
        }
    }
}
