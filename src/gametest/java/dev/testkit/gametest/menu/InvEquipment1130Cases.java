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
        MenuSuite.test(s, "1213-menu-inveq-inside", InvEquipment1130Cases::inside);
    }

    private static String stack(String item, String id) {
        return "minecraft:" + item + "[custom_data={id:\"" + id + "\"},custom_name={text:\"" + id + "\",italic:false}]";
    }

    private static void setOn(Session c, boolean on) {
        c.ctx().runOnClient(mc -> Mod.set(CFG, "setEnabled", on));
    }

    private static void onSkyblock(Session c) {
        c.hx().sidebar("SKYBLOCK", "Late Winter 3rd", "\u23e3 Village", "Purse: 0");
        c.waitUntil("on SkyBlock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 200);
    }

    private static void offSkyblock(Session c) {
        c.hx().sidebar("HYPIXEL", "Rank: VIP", "www.hypixel.net");
        c.waitUntil("off SkyBlock", mc -> !(Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 200);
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
        offSkyblock(c);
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
            onSkyblock(c);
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
            c.check(placementProblems(c).isEmpty(), "placement: " + placementProblems(c));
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
            c.note("empty cache: 4 slots, 0 icons, tip 'Open /equipment once...'; seeded: 3 icons, slots in the gap beside the player, "
                    + "item and empty tips right; not drawn in a chest or with the switch off");
        } finally {
            clean(c);
        }
    }

    // ---- 1213-menu-inveq-inside -------------------------------------------------------------------------------------
    // killer560 12-13: "move it to the right side of my player. to the left of the crafting in that blank space and make
    // it fit whatever inventory style it is". The four slots sit at the armor rows in the column between the player box
    // (x 26..75) and the crafting grid (x 98), over the offhand square; checked at GUI scales 1-4, with the recipe book
    // open, by pixel (vanilla's slot gray where the texture is blank), themed, and the offhand neither drawn nor hovered.

    private static final String THEME = "inventorytheme.InventoryThemeConfig";

    private static int topPos(Session c) {
        return c.onClient(mc -> {
            try {
                var f = AbstractContainerScreen.class.getDeclaredField("topPos");
                f.setAccessible(true);
                return f.getInt(McCompat.screen(mc));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** Empty list when slot i's 18-unit square is at (leftPos+76, topPos+7+18i), inside the gap beside the player. */
    private static List<String> placementProblems(Session c) {
        List<String> out = new java.util.ArrayList<>();
        int left = leftPos(c);
        int top = topPos(c);
        for (int i = 0; i < 4; i++) {
            int[] b = box(c, i);
            if (b == null) {
                out.add("slot " + i + " has no box");
                continue;
            }
            if (b[0] != left + 76 || b[1] != top + 7 + 18 * i || b[2] != 18) {
                out.add("slot " + i + " at " + (b[0] - left) + "," + (b[1] - top) + " size " + b[2] + " (want 76," + (7 + 18 * i) + " 18)");
            }
        }
        return out;
    }

    /** The slot the screen itself reports under (x, y): vanilla's private getHoveredSlot. */
    private static Object hoveredAt(Session c, double x, double y) {
        return c.onClient(mc -> {
            try {
                var m = AbstractContainerScreen.class.getDeclaredMethod("getHoveredSlot", double.class, double.class);
                m.setAccessible(true);
                return m.invoke(McCompat.screen(mc), x, y);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static int pixel(java.awt.image.BufferedImage img, Session c, double gx, double gy) {
        int scale = c.onClient(mc -> mc.getWindow().getGuiScale());
        return img.getRGB((int) (gx * scale), (int) (gy * scale)) & 0xFFFFFF;
    }

    private static void setScale(Session c, int gui) {
        c.ctx().runOnClient(mc -> {
            mc.options.guiScale().set(gui);
            mc.resizeGui();
        });
        c.ctx().waitTicks(4);
    }

    /** A real click on the recipe book button: the toggle lives in the button's own action, not in a screen method. */
    private static void toggleRecipeBook(Session c) {
        c.onClient(mc -> {
            var s = McCompat.screen(mc);
            var button = s.children().stream()
                    .filter(w -> w instanceof net.minecraft.client.gui.components.ImageButton)
                    .map(w -> (net.minecraft.client.gui.components.ImageButton) w)
                    .findFirst().orElseThrow(() -> new AssertionError("no recipe book button"));
            s.mouseClicked(new MouseButtonEvent(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0,
                    new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)), false);
            return null;
        });
        c.ctx().waitTicks(4);
    }

    static void inside(Session c) {
        MenuKit.reset(c);
        int[] oldWin = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.guiScale().get()});
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            c.ctx().getInput().resizeWindow(1920, 1080);
            c.ctx().waitTicks(3);
            c.ctx().runOnClient(mc -> Mod.staticCall(ARM, "clearCacheForTest"));
            setOn(c, true);
            // Not on SkyBlock, Skyblock Only off: no column, and the offhand is still there.
            offSkyblock(c);
            openInventory(c);
            c.ctx().waitTicks(8);
            c.check(box(c, 0) == null, "the column is shown outside SkyBlock");
            c.check(hoveredAt(c, leftPos(c) + 85, topPos(c) + 70) != null, "the offhand is hidden outside SkyBlock");
            MenuKit.reset(c);
            MenuKit.awaitNoScreen(c, 40);
            onSkyblock(c);
            openInventory(c);
            awaitFrames(c, "the column drawn");
            for (int gui = 1; gui <= 4; gui++) {
                setScale(c, gui);
                awaitFrames(c, "the column at GUI scale " + gui);
                int real = c.onClient(mc -> mc.getWindow().getGuiScale());
                c.check(real == gui, "GUI scale " + gui + " came out as " + real);
                List<String> p = placementProblems(c);
                c.check(p.isEmpty(), "GUI scale " + gui + ": " + p);
                int[] b = box(c, 1);
                c.check(!press(c, b[0] + 9, b[1] + 9, 1), "GUI scale " + gui + ": a right click on slot 1 reached the inventory");
            }
            setScale(c, 2);
            // Vanilla look: the texture is blank (0xC6C6C6) in that gap, so slot gray there is the column itself.
            int left = leftPos(c);
            int top = topPos(c);
            var img = dev.testkit.gametest.menu.BazaarReskinCases.shot(c, "vanilla");
            int fill = pixel(img, c, left + 85, top + 34);
            int frame = pixel(img, c, left + 76.5, top + 25.5);
            c.check(fill == 0x8B8B8B, String.format("slot 1 inside is %06X (want vanilla slot gray 8B8B8B; blank panel is C6C6C6)", fill));
            c.check(frame == 0x373737, String.format("slot 1 top-left edge is %06X (want vanilla slot edge 373737)", frame));
            // The offhand under slot 3 is neither hovered nor clicked.
            Object under = hoveredAt(c, left + 85, top + 70);
            c.check(under == null, "the screen still hovers " + under + " under slot 3 (the offhand)");
            // Recipe book open: the inventory moves right and the column with it.
            toggleRecipeBook(c);
            int leftBook = leftPos(c);
            c.check(leftBook != left, "the recipe book did not move the inventory (left " + left + ")");
            awaitFrames(c, "the column with the recipe book open");
            c.check(placementProblems(c).isEmpty(), "recipe book open: " + placementProblems(c));
            int[] b0 = box(c, 0);
            c.check(!press(c, b0[0] + 9, b0[1] + 9, 1), "recipe book open: a right click on slot 0 reached the inventory");
            BazaarReskinCases.shot(c, "recipebook");
            toggleRecipeBook(c);
            // Inventory Theme: the theme's own slot squares, its fill inside.
            cfg.set(THEME, "Enabled", true).set(THEME, "HypixelOnly", false);
            MenuKit.reset(c);
            MenuKit.awaitNoScreen(c, 40);
            openInventory(c);
            awaitFrames(c, "the themed column");
            c.check(placementProblems(c).isEmpty(), "themed: " + placementProblems(c));
            int want = c.onClient(mc -> (Integer) Mod.call(Mod.call(Mod.cfg(THEME), "getPalette"), "slotFill")) & 0xFFFFFF;
            int panel = c.onClient(mc -> (Integer) Mod.call(Mod.call(Mod.cfg(THEME), "getPalette"), "panel")) & 0xFFFFFF;
            var themed = BazaarReskinCases.shot(c, "theme");
            int tfill = pixel(themed, c, leftPos(c) + 85, topPos(c) + 34);
            c.check(want != panel, "the palette's slot fill equals its panel color");
            c.check(tfill == want, String.format("themed slot 1 inside is %06X (want the palette's slot fill %06X)", tfill, want));
            // Dark Mode over the theme: the column stays where it is, only the screen darkens.
            cfg.set("darkmode.DarkModeConfig", "Enabled", true);
            c.ctx().waitTicks(4);
            BazaarReskinCases.shot(c, "dark");
            c.note("4 slots at 76,7+18i at GUI scales 1-4 and with the recipe book open; vanilla slot gray and edge in the gap; "
                    + "offhand not hovered under slot 3; themed fill matches the palette; screenshots vanilla, recipebook, theme, dark");
        } finally {
            c.ctx().getInput().resizeWindow(oldWin[0], oldWin[1]);
            c.ctx().waitTicks(3);
            setScale(c, oldWin[2]);
            clean(c);
        }
    }

    // ---- 1130-menu-inveq-click --------------------------------------------------------------------------------------

    static void click(Session c) {
        MenuKit.reset(c);
        AtomicInteger stats = new AtomicInteger();
        try {
            onSkyblock(c);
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
