package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.item.ItemStack;

/**
 * Sim head items must pass vanilla's component hash on a container click (simheadname-1204): InfiniLeap's profile name
 * "InfiniLeap(tm)" threw "Player name contained disallowed characters" from handleContainerInput and cancelled the move.
 * Each head is put in his hotbar and picked up with a real PICKUP click; the cursor must then hold it.
 */
final class HxSimHeadName1204Cases {

    private static final String[] IDS = {"INFINITE_SPIRIT_LEAP", "BONZO_MASK", "SPIRIT_MASK", "BONZO_STAFF", "JERRY_STAFF"};

    private HxSimHeadName1204Cases() {
    }

    static void register(Session s) {
        s.test("1204-sim-headname-click", c -> {
            for (String id : IDS) {
                String got = (String) c.onClient(mc -> {
                    ItemStack stack = (ItemStack) Mod.staticCall("roomsim.SimItems", "build", id);
                    if (stack.isEmpty()) return "empty stack for " + id;
                    mc.player.getInventory().setItem(0, stack);
                    var menu = mc.player.inventoryMenu;
                    try {
                        mc.gameMode.handleContainerInput(menu.containerId, 36, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                    } catch (RuntimeException e) {
                        return id + " click threw " + e;
                    }
                    ItemStack held = menu.getCarried();
                    String ok = held.isEmpty() ? id + " not picked up" : "ok";
                    menu.setCarried(ItemStack.EMPTY);
                    mc.player.getInventory().setItem(0, ItemStack.EMPTY);
                    return ok;
                });
                if (!"ok".equals(got)) throw new AssertionError(got);
            }
        });
    }
}
