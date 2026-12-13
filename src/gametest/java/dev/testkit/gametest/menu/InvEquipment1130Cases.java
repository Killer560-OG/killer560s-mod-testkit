package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Inventory Equipment (mod inv-equipment-1130; killer560, 2026-11-30: "add in a new thing for our inventory. It will show
 * the equipment you are wearing. If you click on it then it opens your /stats. It only shows in the inventory just like
 * the armor"). Cases: 1130-menu-inveq-draw (four slots beside the armor column of the player's inventory, drawn items,
 * tooltips, the not-loaded text and no draw in a chest or with the switch off), 1130-menu-inveq-click (a click on a slot
 * sends /stats once, one beside it sends nothing), 1130-menu-inveq-settings (the switch is off by default and survives
 * a save and load).
 */
final class InvEquipment1130Cases {

    private static final String CFG = "inventoryequipment.InventoryEquipmentConfig";
    private static final String FEAT = "inventoryequipment.InventoryEquipmentFeature";
    private static final String ARM = "armorhud.ArmorHudFeature";

    private InvEquipment1130Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1130-menu-inveq-draw", InvEquipment1130Cases::draw);
        MenuSuite.test(s, "1130-menu-inveq-click", InvEquipment1130Cases::click);
        MenuSuite.test(s, "1130-menu-inveq-settings", InvEquipment1130Cases::settings);
    }

    private static String stack(String item, String id) {
        return "minecraft:" + item + "[custom_data={id:\"" + id + "\"},custom_name={text:\"" + id + "\",italic:false}]";
    }

    private static void setOn(Session c, boolean on) {
        c.ctx().runOnClient(mc -> Mod.set(CFG, "setEnabled", on));
    }

    private static void openInventory(Session c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            return null;
        });
        c.waitUntil("the inventory screen",
                mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen, 40);
        c.ctx().waitTicks(4);
    }

    private static int frames(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(FEAT, "framesDrawn"));
    }

    /** Waits until at least three more frames drew the panel. */
    private static void awaitFrames(Session c, String what) {
        int f0 = frames(c);
        c.waitUntil(what, mc -> (Integer) Mod.staticCall(FEAT, "framesDrawn") > f0 + 2, 60);
    }

    private static int[] box(Session c, int i) {
        return c.onClient(mc -> (int[]) Mod.staticCall(FEAT, "slotBoxForTest", i));
    }

    private static int leftPos(Session c) {
        return c.onClient(mc -> {
            try {
                var f = AbstractContainerScreen.class.getDeclaredField("leftPos");
                f.setAccessible(true);
                return f.getInt(McCompat.screen(mc));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static JsonObject equipmentMenu() {
        JsonObject spec = MenuKit.obj("{\"title\":\"Your Equipment and Stats\",\"rows\":6,\"fill\":true,\"slots\":{},\"on\":{}}");
        JsonObject slots = spec.getAsJsonObject("slots");
        slots.addProperty("10", stack("player_head", "LAVA_SHELL_NECKLACE"));
        slots.addProperty("19", stack("leather_chestplate", "GHAST_CLOAK"));
        slots.addProperty("28", stack("player_head", "IMPLOSION_BELT"));
        slots.addProperty("37", "minecraft:light_gray_stained_glass_pane[custom_name={text:\"Empty Equipment Slot\",italic:false}]");
        return spec;
    }

    /** Opens the equipment menu once so the cache holds necklace, cloak and belt (gloves seen empty). */
    private static void seed(Session c) {
        MenuKit.show(c, equipmentMenu());
        MenuKit.awaitScreen(c, "Your Equipment and Stats", 100);
        c.waitUntil("the equipment read", mc -> List.of("LAVA_SHELL_NECKLACE", "GHAST_CLOAK", "IMPLOSION_BELT", "")
                .equals(Mod.staticCall(ARM, "equipmentIds")), 40);
        MenuKit.reset(c);
        MenuKit.awaitNoScreen(c, 40);
    }

    private static void clean(Session c) {
        MenuKit.reset(c);
        c.ctx().runOnClient(mc -> {
            Mod.staticCall(ARM, "clearCacheForTest");
            Mod.set(CFG, "setEnabled", false);
            Mod.call(Mod.cfg(CFG), "save");
        });
    }

    // ---- 1130-menu-inveq-draw ---------------------------------------------------------------------------------------

    static void draw(Session c) {
        MenuKit.reset(c);
        try {
            c.ctx().runOnClient(mc -> Mod.staticCall(ARM, "clearCacheForTest"));
            setOn(c, true);
            // Nothing known yet: the panel draws four empty slots, and says what to do.
            openInventory(c);
            awaitFrames(c, "the panel drawn with no cache");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall(FEAT, "iconsLastFrame")) == 0, "icons drawn with nothing cached");
            for (int i = 0; i < 4; i++) {
                int n = i;
                List<?> tip = c.onClient(mc -> (List<?>) Mod.staticCall(FEAT, "tipForTest", n));
                c.check(tip.size() == 1 && tip.get(0).toString().equals("Open /equipment once to load your equipment"),
                        "slot " + i + " not-loaded tip was " + tip);
            }
            MenuKit.reset(c);
            MenuKit.awaitNoScreen(c, 40);
            seed(c);
            openInventory(c);
            awaitFrames(c, "the panel drawn with a cache");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall(FEAT, "iconsLastFrame")) == 3,
                    "icons drawn: " + c.onClient(mc -> (Integer) Mod.staticCall(FEAT, "iconsLastFrame")) + " (want 3)");
            int left = leftPos(c);
            int[] prev = null;
            for (int i = 0; i < 4; i++) {
                int[] b = box(c, i);
                c.check(b != null, "slot " + i + " has no box");
                c.check(b[0] + b[2] <= left, "slot " + i + " at x " + b[0] + " overlaps the inventory (left " + left + ")");
                if (prev != null) {
                    c.check(b[0] == prev[0] && b[1] == prev[1] + prev[2], "slot " + i + " is not directly under slot " + (i - 1));
                }
                prev = b;
            }
            List<?> t0 = c.onClient(mc -> (List<?>) Mod.staticCall(FEAT, "tipForTest", 0));
            List<?> t3 = c.onClient(mc -> (List<?>) Mod.staticCall(FEAT, "tipForTest", 3));
            c.check(!t0.isEmpty() && t0.get(0).toString().contains("LAVA_SHELL_NECKLACE"), "necklace tip was " + t0);
            c.check(t3.size() == 1 && t3.get(0).toString().equals("No gloves or bracelet equipped"), "gloves tip was " + t3);
            // Other screens: a chest never draws the panel, and nor does a closed switch.
            MenuKit.reset(c);
            MenuKit.awaitNoScreen(c, 40);
            int f1 = frames(c);
            MenuKit.show(c, MenuKit.obj("{\"title\":\"Large Chest\",\"rows\":3,\"fill\":false,\"slots\":{},\"on\":{}}"));
            MenuKit.awaitScreen(c, "Large Chest", 100);
            c.ctx().waitTicks(12);
            c.check(frames(c) == f1, "the panel drew in a chest");
            c.check(box(c, 0) == null, "a slot box exists in a chest");
            MenuKit.reset(c);
            MenuKit.awaitNoScreen(c, 40);
            setOn(c, false);
            openInventory(c);
            int f2 = frames(c);
            c.ctx().waitTicks(12);
            c.check(frames(c) == f2, "the panel drew with the switch off");
            c.check(box(c, 0) == null, "a slot box exists with the switch off");
            c.note("empty cache: 4 slots, 0 icons, tip 'Open /equipment once...'; seeded: 3 icons, slots stacked left of the inventory, "
                    + "item and empty tips right; not drawn in a chest or with the switch off");
        } finally {
            clean(c);
        }
    }

    // ---- 1130-menu-inveq-click --------------------------------------------------------------------------------------

    static void click(Session c) {
        MenuKit.reset(c);
        AtomicInteger stats = new AtomicInteger();
        try {
            setOn(c, true);
            openInventory(c);
            awaitFrames(c, "the panel drawn");
            PacketTrace.tap = p -> {
                if (p instanceof ServerboundChatCommandPacket cmd && "stats".equals(cmd.command())) {
                    stats.incrementAndGet();
                }
            };
            for (int i = 0; i < 4; i++) {
                int n = i;
                int[] b = box(c, i);
                boolean let = press(c, b[0] + b[2] / 2.0, b[1] + b[2] / 2.0, 0);
                c.check(!let, "the click on slot " + n + " was let through to the inventory");
            }
            c.waitUntil("four /stats sent", mc -> stats.get() >= 4, 60);
            c.ctx().waitTicks(6);
            c.check(stats.get() == 4, "/stats sent " + stats.get() + " times for four clicks");
            int[] b0 = box(c, 0);
            boolean right = press(c, b0[0] + 4, b0[1] + 4, 1);
            c.check(!right, "the right click on a slot reached the inventory");
            boolean outside = press(c, b0[0] - 40, b0[1] + 4, 0);
            c.check(outside, "a click beside the panel was swallowed");
            c.ctx().waitTicks(8);
            c.check(stats.get() == 4, "/stats sent " + stats.get() + " after a right click and a click beside the panel");
            c.note("a left click on each of the four slots sent /stats once each; right click and a click beside sent nothing");
        } finally {
            PacketTrace.tap = null;
            clean(c);
        }
    }

    private static boolean press(Session c, double x, double y, int button) {
        return c.onClient(mc -> {
            var s = McCompat.screen(mc);
            var ev = new MouseButtonEvent(x, y, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(button), 0));
            return ScreenMouseEvents.allowMouseClick(s).invoker().allowMouseClick(s, ev);
        });
    }

    // ---- 1130-menu-inveq-settings -----------------------------------------------------------------------------------

    static void settings(Session c) {
        try {
            c.ctx().runOnClient(mc -> Mod.staticCall(CFG, "load"));
            boolean def = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isEnabledRaw"));
            c.check(!def, "the switch is on by default");
            setOn(c, true);
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "save"));
            c.ctx().runOnClient(mc -> Mod.staticCall(CFG, "load"));
            c.check(c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isEnabledRaw")), "the switch did not survive a save and load");
            c.note("off at start; on after save + load");
        } finally {
            clean(c);
        }
    }
}
