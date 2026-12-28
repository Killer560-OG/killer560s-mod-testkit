package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.compat.McCompat;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A picture of his Market with two of its three tiles scanned (mod predict-shape-1228): one whole room, its name on it. */
final class MapShape1228Shot {

    private static final Path SHOTS = Path.of("C:/kmtest/jars/predict-shape-1228");

    private MapShape1228Shot() {
    }

    /** His floor round the Market at 00:07:21: its corner and south end scanned, the east end not. */
    private static final String[] FLOOR = {"", "", "        c", "        D", "    b=b a", "    D   =", "    d e a", "", "", "", ""};
    private static final String[] ROOMS = {"Market|L|NORMAL|5", "Gold|1x2|NORMAL|2", "Admin|1x1|NORMAL|4", "Quiz|1x1|PUZZLE",
            "Tomioka|1x1|NORMAL|3"};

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
                dev.testkit.gametest.logic.MapShape1228Cases.load(FLOOR, ROOMS,
                        new int[][]{{4 * 11 + 8, -1497503669}, {6 * 11 + 8, 577032090}});
                String found = dev.testkit.gametest.logic.MapShape1228Cases.room(4 * 11 + 8);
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
            c.ticks(8);
            Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name()));
            dev.testkit.harness.Report.screenshot(c.name(), taken);
            Files.createDirectories(SHOTS);
            Files.copy(taken, SHOTS.resolve(c.name() + (inferred.contains("10,4") ? "-after" : "-before") + ".png"), StandardCopyOption.REPLACE_EXISTING);
            c.check("Market 8,4 10,4 8,6".equals(inferred), "the Market in the picture: " + inferred);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                dev.testkit.gametest.logic.MapShape1228Cases.clear();
                Mod.call(Mod.cfg("livemap.LiveMapConfig"), "setFunnyMap", was[0]);
                return null;
            });
        }
    }
}
