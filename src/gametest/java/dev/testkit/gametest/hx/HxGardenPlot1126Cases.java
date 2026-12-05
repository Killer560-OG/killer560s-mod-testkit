package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1126-gardenplot-menu (mod gardenplotmenu, AGreenMan's request): with the inventory open in the Garden and the switch on,
 * a 5x5 grid is drawn and a left click on each of the 25 cells sends exactly that plot's /plottp command once (the Barn in
 * the middle); a click beside the grid sends nothing. A fresh config is OFF. With the switch off, or outside the Garden,
 * nothing draws and a click on a cell sends nothing. Testing jars do not carry the feature: the case passes there by
 * asserting it is absent.
 */
final class HxGardenPlot1126Cases {

    private static final String CFG = "gardenplotmenu.GardenPlotMenuConfig";
    private static final String FEAT = "gardenplotmenu.GardenPlotMenu";
    private static final int[][] GRID = {
            {21, 13, 9, 14, 22},
            {15, 5, 1, 6, 16},
            {10, 2, 0, 3, 11},
            {17, 7, 4, 8, 18},
            {23, 19, 12, 20, 24}};

    private HxGardenPlot1126Cases() {
    }

    static void register(Session s) {
        s.test("1126-gardenplot-menu", HxGardenPlot1126Cases::run);
    }

    private static void area(Session c, String area) {
        c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m190CG", "", " §7⏣ §a" + area, "", "§ewww.hypixel.net");
        c.hx().tab(List.of("Area: " + area, "Profile: Test"), null, null);
    }

    private static void clickAt(Session c, Screen s, double gx, double gy) {
        double[] a = c.onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            var w = mc.getWindow();
            return new double[]{gx * f * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                    gy * f * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
        });
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ctx().waitTicks(2);
        c.ctx().getInput().pressMouse(McKeys.mouse(0));
        c.ctx().waitTicks(3);
    }

    private static void run(Session c) {
        if (!Mod.has(FEAT) || !(Boolean) Mod.field(FEAT, "AVAILABLE")) {
            c.skipCase("testing jar: the Garden Plot Menu is not in it (killer560, 2026-11-26)");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isEnabled"));
        List<String> sent = new CopyOnWriteArrayList<>();
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        dev.testkit.harness.PacketTrace.tap = p -> {
            if (p instanceof ServerboundChatCommandPacket cmd) {
                sent.add(cmd.command());
            }
        };
        try {
            c.check(!was, "a fresh config has the Garden Plot Menu ON");
            c.waitUntil("Skyblock gate", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows"), 100);
            area(c, "Garden");
            c.waitUntil("island Garden", mc -> "Garden".equals(Mod.staticCall("scoreboard.ScoreboardData", "island")), 100);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.ctx().waitTicks(4);
            Screen screen = c.onClient(mc -> McCompat.screen(mc));

            // Switch off: nothing draws, a click on the middle cell sends nothing.
            Mod.setField(FEAT, "drawnForTest", 0);
            c.ctx().waitTicks(4);
            c.check(drawn(c) == 0, "drew with the switch off");
            int[] mid = origin(c, screen, 2, 2);
            clickAt(c, screen, mid[0] + 11, mid[1] + 11);
            c.check(sent.stream().noneMatch(x -> x.startsWith("plottp")), "a click sent a plot command with the switch off: " + sent);

            // On in the Garden: 25 cells, each click sends its own command once.
            c.ctx().runOnClient(mc -> Mod.call(cfg, "setEnabled", true));
            c.waitUntil("25 cells drawn", mc -> (Integer) Mod.field(FEAT, "drawnForTest") == 25, 40);
            List<String> want = new ArrayList<>();
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 5; col++) {
                    int[] o = origin(c, screen, row, col);
                    int n = GRID[row][col];
                    String cmd = n == 0 ? "plottp barn" : "plottp " + n;
                    String expected = (String) Mod.staticCall(FEAT, "command", row, col);
                    c.check(cmd.equals(expected), "cell " + row + "," + col + " maps to " + expected + ", not " + cmd);
                    int sizeBefore = sent.size();
                    clickAt(c, screen, o[0] + 11, o[1] + 11);
                    c.check(sent.size() == sizeBefore + 1 && cmd.equals(sent.get(sent.size() - 1)),
                            "click on " + row + "," + col + " sent " + sent.subList(sizeBefore, sent.size()) + ", want [" + cmd + "]");
                    want.add(cmd);
                    // One command a second: the vanilla server kicks for spam at about 14 commands 5 ticks apart.
                    c.ctx().waitTicks(16);
                }
            }
            c.check(want.size() == 25 && sent.stream().filter(x -> x.startsWith("plottp")).count() == 25,
                    "not 25 plot commands: " + sent);

            // A click in the 2 px gap between cells and one far from the grid send nothing.
            int[] a = origin(c, screen, 0, 0);
            int n0 = sent.size();
            clickAt(c, screen, a[0] + 23, a[1] + 11);
            clickAt(c, screen, 1, 1);
            c.check(sent.size() == n0, "a click beside the cells sent " + sent.subList(n0, sent.size()));

            // Outside the Garden: nothing draws, a click sends nothing.
            area(c, "Hub");
            c.waitUntil("island Hub", mc -> "Hub".equals(Mod.staticCall("scoreboard.ScoreboardData", "island")), 100);
            Mod.setField(FEAT, "drawnForTest", 0);
            c.ctx().waitTicks(4);
            c.check(drawn(c) == 0, "drew outside the Garden");
            int n1 = sent.size();
            clickAt(c, screen, mid[0] + 11, mid[1] + 11);
            c.check(sent.size() == n1, "a click sent a command outside the Garden: " + sent.subList(n1, sent.size()));
            c.note("25 cells, " + want.size() + " commands, last " + want.get(24));
        } finally {
            dev.testkit.harness.PacketTrace.tap = before;
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(cfg, "setEnabled", was);
            });
        }
    }

    private static int drawn(Session c) {
        return c.onClient(mc -> (Integer) Mod.field(FEAT, "drawnForTest"));
    }

    private static int[] origin(Session c, Screen s, int row, int col) {
        return c.onClient(mc -> (int[]) Mod.staticCall(FEAT, "cellOrigin", s, row, col));
    }
}
