package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * Mod branch ac-tick-audit-1129pm (his 11-29 runs 3 and 6): New Trap's bundled Just Cleared route has a USE_ITEM
 * ENDER_PEARL node; with no pearl in the hotbar the route stopped inside the trap and Dungeon Autopilot could not warp out
 * (run 3 abandoned, run 6 ~17 s lost). {@code AutoTrap.missingItem} names the item the route that would play lacks, and
 * Autopilot's trap candidate drops (or switches) a route that names one. 1129-logic-trap-missing-item: in a throwaway
 * world, a hotbar without a pearl reads ENDER_PEARL missing for New Trap Just Cleared, the same hotbar with one reads
 * nothing missing.
 */
final class TrapItem1129Cases {

    private static final String TRAP = "autotrap.AutoTrap";
    private static final String SIM_ITEMS = "roomsim.SimItems";

    private TrapItem1129Cases() {
    }

    static void missingItem(LogicCase c) {
        Minecraft mc = Minecraft.getInstance();
        var inv = mc.player.getInventory();
        ItemStack[] saved = new ItemStack[9];
        for (int i = 0; i < 9; i++) {
            saved[i] = inv.getItem(i).copy();
            inv.setItem(i, ItemStack.EMPTY);
        }
        try {
            Object cleared = Mod.enumValue(TRAP + "$Mode", "CLEARED");
            String[] ids = {"ASPECT_OF_THE_VOID", "DUNGEONBREAKER", "SUPERBOOM_TNT"};
            for (int i = 0; i < ids.length; i++) {
                inv.setItem(i, (ItemStack) Mod.staticCall(SIM_ITEMS, "build", ids[i]));
            }
            Object without = Mod.staticCall(TRAP, "missingItem", "New Trap", cleared);
            c.check("no pearl in the hotbar: New Trap Just Cleared lacks ENDER_PEARL", "ENDER_PEARL".equals(without),
                    "got " + without);
            inv.setItem(3, (ItemStack) Mod.staticCall(SIM_ITEMS, "build", "ENDER_PEARL"));
            Object with = Mod.staticCall(TRAP, "missingItem", "New Trap", cleared);
            c.check("a pearl in the hotbar: nothing missing", with == null, "got " + with);
        } finally {
            for (int i = 0; i < 9; i++) {
                inv.setItem(i, saved[i]);
            }
        }
    }
}
