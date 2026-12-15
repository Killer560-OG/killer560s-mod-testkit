package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import dev.testkit.compat.McCompat;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1213-ui-hover-pulse (mod hlpulse-1213; the shared highlight pulse): the hovered slot's highlight in a themed inventory breathes. Pixels of the
 * slot's middle over one period: changing under the cursor, still with the cursor elsewhere.
 */
final class HoverPulse1213Cases {

    private static final String ICFG = "inventorytheme.InventoryThemeConfig";
    private static final int SLOT = 9;

    private HoverPulse1213Cases() {
    }

    static void pulse(UiCase c) {
        Object cfg = Mod.cfg(ICFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        boolean wasHypixel = (Boolean) Mod.call(cfg, "isHypixelOnly");
        try {
            Mod.set(ICFG, "setEnabled", true);
            Mod.set(ICFG, "setHypixelOnly", false);
            InvStorageCases.awaitNoLoadingOverlay(c);
            InvBatchCases.survival(c); // creative swaps InventoryScreen for the creative one
            if (Mod.has("util.HighlightPulse")) {
                Mod.setField("util.HighlightPulse", "clockForTest", -1L); // every other case runs with it held
            }
            c.onClient(mc -> {
                mc.player.getInventory().setItem(SLOT, ItemStack.EMPTY);
                McCompat.setScreen(mc, new InventoryScreen(mc.player));
                return null;
            });
            c.ticks(10);
            // {cursor x, cursor y (window), pixel x, pixel y as a share of the screen}
            double[] at = c.onClient(mc -> {
                Object s = McCompat.screen(mc);
                Slot slot = ((InventoryScreen) s).getMenu().slots.get(SLOT);
                double gx = (Integer) Mod.field(s, "leftPos") + slot.x + 3;
                double gy = (Integer) Mod.field(s, "topPos") + slot.y + 3;
                double fx = gx / mc.getWindow().getGuiScaledWidth();
                double fy = gy / mc.getWindow().getGuiScaledHeight();
                return new double[]{fx * mc.getWindow().getScreenWidth(), fy * mc.getWindow().getScreenHeight(), fx, fy};
            });
            c.ctx().getInput().setCursorPos(2, 2);
            c.ticks(4);
            List<Integer> idle = samples(c, at, "idle", 4);
            c.ctx().getInput().setCursorPos(at[0], at[1]);
            c.ticks(4);
            int hovered = c.onClient(mc -> {
                Slot slot = (Slot) Mod.field(McCompat.screen(mc), "hoveredSlot");
                return slot == null ? -1 : slot.index;
            });
            c.check(hovered == SLOT, "the cursor is over slot " + hovered + ", want " + SLOT);
            List<Integer> over = samples(c, at, "hover", 7);
            Set<Integer> idleSet = new LinkedHashSet<>(idle);
            Set<Integer> overSet = new LinkedHashSet<>(over);
            c.note("idle " + hex(idle) + " hover " + hex(over));
            c.check(idleSet.size() == 1, "the slot changes with nothing hovered: " + hex(idle));
            c.check(!overSet.contains(idle.get(0)), "a hovered sample shows no highlight: " + hex(over));
            c.check(overSet.size() >= 3, "the hovered highlight does not pulse: " + hex(over));
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            Mod.set(ICFG, "setEnabled", wasOn);
            Mod.set(ICFG, "setHypixelOnly", wasHypixel);
        }
    }

    /** The pixel at {@code at}, {@code n} times about 170 ms of real time apart. */
    private static List<Integer> samples(UiCase c, double[] at, String label, int n) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            try {
                Thread.sleep(170);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            BufferedImage img = InvStorageCases.shot(c, label + i, 0);
            out.add(img.getRGB((int) (at[2] * img.getWidth()), (int) (at[3] * img.getHeight())) & 0xFFFFFF);
        }
        return out;
    }

    private static String hex(List<Integer> v) {
        return v.stream().map(Integer::toHexString).toList().toString();
    }
}
