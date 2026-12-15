package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * featE-1108: Auto Close Chest's Click mode, the Item Quality tooltip, Iced Mob Boxes and the Current Room Name HUD.
 * Each case asserts the feature acted (a screen closed, a line added, mobs boxed, the HUD text set) and that the same
 * action with the switch OFF, or the wrong item / title, changes nothing.
 */
final class FeatE1108Cases {

    private static final String CLOSE = "autoclosechest.AutoCloseChestConfig";
    private static final String CLICK = "autoclosechest.AutoCloseChestClick";
    private static final String QOL = "dungeonqol.DungeonQolConfig";
    private static final String ZOMBIE = "{Tags:[\"feiced\"],NoAI:1b,NoGravity:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b}";

    private FeatE1108Cases() {
    }

    private static void server(UiCase c, String... cmds) {
        c.onClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (String cmd : cmds) {
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
                }
            });
            return null;
        });
        c.ticks(6);
    }

    private static void set(UiCase c, String cfg, String setter, Object value) {
        c.onClient(mc -> {
            Mod.call(Mod.cfg(cfg), setter, value);
            return null;
        });
    }

    private static void roomSim(UiCase c, boolean on) {
        c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", on));
    }

    // ---- Item Quality ---------------------------------------------------------------------------------------------

    private static ItemStack drop(int quality, int tier) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("baseStatBoostPercentage", quality);
        tag.putInt("item_tier", tier);
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static List<String> tooltip(UiCase c, ItemStack stack) {
        return c.onClient(mc -> Screen.getTooltipFromItem(mc, stack).stream().map(Component::getString).toList());
    }

    static void itemQuality(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, QOL);
        try {
            set(c, QOL, "setItemQuality", false);
            ItemStack stack = drop(47, 7);
            c.check(tooltip(c, stack).stream().noneMatch(l -> l.contains("Item Quality")), "the line shows with the switch OFF");
            set(c, QOL, "setItemQuality", true);
            List<String> on = tooltip(c, stack);
            c.note("tooltip with the switch on: " + on);
            c.check(on.contains("Item Quality: 47/50 (Floor 7)"), "no 'Item Quality: 47/50 (Floor 7)' line: " + on);
            c.check(tooltip(c, drop(50, 0)).contains("Item Quality: 50/50 (Entrance)"), "tier 0 is not named Entrance");
            c.check(tooltip(c, new ItemStack(Items.IRON_SWORD)).stream().noneMatch(l -> l.contains("Item Quality")),
                    "a plain item got a quality line");
        } finally {
            DungeonB2Cases.restoreConfig(c, saved, QOL);
        }
    }

    // ---- Auto Close Chest, Click mode -----------------------------------------------------------------------------

    private static void openChest(UiCase c, String title) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, new ContainerScreen(ChestMenu.threeRows(0, mc.player.getInventory(),
                    new SimpleContainer(27)), mc.player.getInventory(), Component.literal(title)));
            return null;
        });
        c.ticks(2);
    }

    private static boolean chestOpen(UiCase c) {
        return c.onClient(mc -> McCompat.screen(mc) instanceof ContainerScreen);
    }

    private static void press(UiCase c, int key) {
        c.onClient(mc -> {
            try {
                java.lang.reflect.Method m = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress",
                        long.class, int.class, net.minecraft.client.input.KeyEvent.class);
                m.setAccessible(true);
                var ev = dev.testkit.compat.McKeys.keyEvent(key, 0);
                m.invoke(mc.keyboardHandler, mc.getWindow().handle(), InputConstants.PRESS, ev);
                m.invoke(mc.keyboardHandler, mc.getWindow().handle(), InputConstants.RELEASE, ev);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("KeyboardHandler.keyPress", e);
            }
            return null;
        });
        c.ticks(2);
    }

    static void chestClick(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, CLOSE);
        boolean wasDungeon = c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"));
        try {
            set(c, CLOSE, "setEnabled", true);
            set(c, CLOSE, "setAnyKey", true);
            set(c, CLOSE, "setAuto", false);
            roomSim(c, true);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")), "not in a dungeon");
            int before = c.onClient(mc -> (Integer) Mod.staticCall(CLICK, "closedCount"));
            // A secret chest stays open until a press: it is still there after 2 ticks, then a key closes it.
            openChest(c, "Chest");
            c.check(chestOpen(c), "the chest never opened (Close On Any Key must not close it by itself)");
            press(c, InputConstants.KEY_A);
            c.check(!chestOpen(c), "a key press did not close the chest");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall(CLICK, "closedCount")) == before + 1,
                    "the close was not Close On Any Key's");
            // A mouse press does the same (the event Fabric runs for every click on the screen).
            openChest(c, "Large Chest");
            boolean allowed = c.onClient(mc -> {
                Screen s = McCompat.screen(mc);
                var ev = new MouseButtonEvent(10, 10, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0));
                return ScreenMouseEvents.allowMouseClick(s).invoker().allowMouseClick(s, ev);
            });
            c.check(!allowed, "the click was not eaten");
            c.check(!chestOpen(c), "a mouse press did not close the chest");
            // Controls: a reward chest title, and the switch OFF.
            openChest(c, "Wood Chest");
            press(c, InputConstants.KEY_A);
            c.check(chestOpen(c), "a reward chest ('Wood Chest') was closed");
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            set(c, CLOSE, "setAnyKey", false);
            openChest(c, "Chest");
            press(c, InputConstants.KEY_A);
            c.check(chestOpen(c), "the chest closed with Close On Any Key OFF");
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            set(c, CLOSE, "setAnyKey", true);
            set(c, CLOSE, "setEnabled", false);
            openChest(c, "Chest");
            press(c, InputConstants.KEY_A);
            c.check(chestOpen(c), "the chest closed with the switch OFF");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            if (!wasDungeon) {
                roomSim(c, false);
            }
            DungeonB2Cases.restoreConfig(c, saved, CLOSE);
        }
    }

    /** autoclose-1109: a file from before the Close Mode row left becomes Close On Any Key ON, and Auto ON only for mode AUTO on a cheat jar. */
    static void chestMigrate(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, CLOSE);
        Path p = saved.keySet().iterator().next();
        try {
            for (String mode : new String[]{"AUTO", "CLICK"}) {
                java.nio.file.Files.createDirectories(p.getParent());
                java.nio.file.Files.writeString(p, "{\"enabled\":true,\"mode\":\"" + mode + "\"}");
                c.onClient(mc -> Mod.staticCall(CLOSE, "load"));
                Object cfg = c.onClient(mc -> Mod.cfg(CLOSE));
                boolean anyKey = c.onClient(mc -> (Boolean) Mod.call(cfg, "isAnyKey"));
                boolean auto = c.onClient(mc -> (Boolean) Mod.call(cfg, "isAutoRaw"));
                c.note("old mode " + mode + " -> anyKey " + anyKey + ", auto " + auto + (Mod.isCheat() ? " (cheat jar)" : " (legit jar)"));
                c.check(anyKey, "old mode " + mode + ": Close On Any Key is OFF");
                c.check(auto == (mode.equals("AUTO") && Mod.isCheat()), "old mode " + mode + ": Auto is " + auto);
                c.onClient(mc -> Mod.call(cfg, "save"));
                String text = java.nio.file.Files.readString(p);
                c.check(!text.contains("\"mode\"") && text.contains("\"anyKey\""), "saved file still has mode: " + text);
            }
        } finally {
            DungeonB2Cases.restoreConfig(c, saved, CLOSE);
            c.onClient(mc -> Mod.staticCall(CLOSE, "load"));
        }
    }

    // ---- Iced Mob Boxes --------------------------------------------------------------------------------------------

    private static int count(UiCase c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount"));
    }

    private static int drawn(UiCase c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "drawnCount"));
    }

    private static void use(UiCase c) {
        c.onClient(mc -> {
            UseItemCallback.EVENT.invoker().interact(mc.player, mc.level, InteractionHand.MAIN_HAND);
            return null;
        });
    }

    /** The client copy of the test zombie standing at x, z (tags are not synced, so it is found by place). */
    private static Zombie zombieAt(net.minecraft.client.Minecraft mc, double x, double z) {
        for (Zombie e : mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(30))) {
            if (Math.abs(e.getX() - x) < 0.3 && Math.abs(e.getZ() - z) < 0.3) {
                return e;
            }
        }
        return null;
    }

    private static boolean headIce(net.minecraft.client.Minecraft mc, double x, double z) {
        Zombie e = zombieAt(mc, x, z);
        return e != null && e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.PACKED_ICE);
    }

    /** icedmobs-1118 (killer560 2026-11-18: the outline shows only while the mob has the ice on its head). The client sees
     *  the server's equipment change and the box in the same packet, so "within a tick" is checked in the same client call
     *  that first sees the ice (or sees it gone). Nothing here uses a wand: the freeze could be any player's. */
    static void icedMobs(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, QOL);
        String helmet = "equipment:{head:{id:\"minecraft:leather_helmet\",count:1}}";
        String z = ZOMBIE.substring(0, ZOMBIE.length() - 1) + "," + helmet + "}";
        try {
            server(c, "kill @e[tag=feiced]", "tp @a 0.5 -60 0.5 0 0",
                    "summon zombie 0.5 -60 3.5 " + z.replace("[\"feiced\"]", "[\"feiced\",\"feicedA\"]"),
                    "summon zombie 3.5 -60 3.5 " + z, "summon zombie -3.5 -60 3.5 " + z);
            c.ctx().waitFor(mc -> zombieAt(mc, 0.5, 3.5) != null && zombieAt(mc, 3.5, 3.5) != null && zombieAt(mc, -3.5, 3.5) != null, 200);
            String freeze = "item replace entity @e[tag=feicedA] armor.head with minecraft:packed_ice";
            String thaw = "item replace entity @e[tag=feicedA] armor.head with minecraft:leather_helmet";
            // OFF: the ice shows, nothing is boxed.
            set(c, QOL, "setIcedBoxes", false);
            server(c, freeze);
            c.ctx().waitFor(mc -> headIce(mc, 0.5, 3.5), 100);
            c.ticks(2);
            c.check(count(c) == 0 && drawn(c) == 0, "boxed with the switch OFF: " + count(c) + " / drawn " + drawn(c));
            server(c, thaw);
            c.ctx().waitFor(mc -> !headIce(mc, 0.5, 3.5), 100);
            set(c, QOL, "setIcedBoxes", true);
            // A wand use near the mobs with no ice anywhere boxes nothing (the old estimate boxed the one in front).
            server(c, "item replace entity @p weapon.mainhand with minecraft:stick[custom_data={id:\"ICE_SPRAY_WAND\"}]");
            use(c);
            c.ticks(6);
            c.check(count(c) == 0, "a wand use with no ice on any mob boxed " + count(c));
            // Freeze: the box comes with the ice, on that mob only.
            server(c, freeze);
            boolean[] same = new boolean[1];
            c.ctx().waitFor(mc -> {
                if (!headIce(mc, 0.5, 3.5)) {
                    return false;
                }
                same[0] = (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 1;
                return true;
            }, 100);
            c.check(same[0], "the ice showed but the mob was not boxed in that tick");
            c.ticks(3);
            c.note("frozen: boxed " + count(c) + ", drawn " + drawn(c) + " (one of three zombies wears the ice)");
            c.check(count(c) == 1 && drawn(c) == 1, "expected exactly the iced zombie outlined, boxed " + count(c) + " drawn " + drawn(c));
            // Thaw: the box goes with the ice.
            server(c, thaw);
            c.ctx().waitFor(mc -> {
                if (headIce(mc, 0.5, 3.5)) {
                    return false;
                }
                same[0] = (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 0;
                return true;
            }, 100);
            c.check(same[0], "the ice went but the box stayed that tick");
            c.ticks(3);
            c.check(count(c) == 0 && drawn(c) == 0, "outline after the thaw: boxed " + count(c) + " drawn " + drawn(c));
            // Ice on an armor stand at a mob's head boxes the mob under it; the stand losing the ice ends it.
            server(c, "summon armor_stand -3.5 -59.0 3.5 {Tags:[\"feiced\",\"feicedS\"],Invisible:1b,NoGravity:1b,Marker:1b,"
                    + "equipment:{head:{id:\"minecraft:packed_ice\",count:1}}}");
            c.ctx().waitFor(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 1, 100);
            c.ticks(3);
            c.note("stand marker: boxed " + count(c) + ", drawn " + drawn(c));
            c.check(count(c) == 1 && drawn(c) == 1, "the stand's ice did not box the mob under it");
            server(c, "item replace entity @e[tag=feicedS] armor.head with minecraft:air");
            c.ctx().waitFor(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 0, 100);
            c.check(count(c) == 0, "the box stayed after the stand lost its ice");
            // A world change clears every box.
            server(c, freeze);
            c.ctx().waitFor(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 1, 100);
            server(c, "execute in minecraft:the_nether run tp @p 0.5 130 0.5");
            c.ctx().waitFor(mc -> mc.level.dimension() == net.minecraft.world.level.Level.NETHER, 200);
            c.ticks(2);
            c.check(count(c) == 0, "boxes survived the world change: " + count(c));
        } finally {
            server(c, "execute in minecraft:overworld run tp @p 0.5 -60 0.5");
            c.ctx().waitFor(mc -> mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD, 200);
            server(c, "kill @e[tag=feiced]", "item replace entity @p weapon.mainhand with minecraft:air");
            DungeonB2Cases.restoreConfig(c, saved, QOL);
        }
    }

    private static int[] project(net.minecraft.client.Minecraft mc, net.minecraft.world.phys.Vec3 p) {
        var cam = mc.gameRenderer.mainCamera();
        var d = p.subtract(cam.position());
        var fw = cam.forwardVector();
        var up = cam.upVector();
        var left = cam.leftVector();
        double depth = d.x * fw.x() + d.y * fw.y() + d.z * fw.z();
        if (depth <= 0.05) {
            return null;
        }
        double u = -(d.x * left.x() + d.y * left.y() + d.z * left.z());
        double v = d.x * up.x() + d.y * up.y() + d.z * up.z();
        double fpx = (mc.getWindow().getHeight() / 2.0) / Math.tan(Math.toRadians(cam.getFov()) / 2.0);
        return new int[]{(int) Math.round(mc.getWindow().getWidth() / 2.0 + u / depth * fpx),
                (int) Math.round(mc.getWindow().getHeight() / 2.0 - v / depth * fpx)};
    }

    private static boolean iceColored(int rgb) {
        return Math.abs(((rgb >> 16) & 255) - 0x55) <= 20 && ((rgb >> 8) & 255) >= 235 && (rgb & 255) >= 235;
    }

    /** Mod outline-sweep-1214: the pixels of a real iced zombie's box in each Box Style, against the same frame before
     *  the freeze. Body region (below the head, which the ice block changes): Outline leaves it alone, Fill and
     *  Fill + Outline tint it. Box rectangle: the two outline styles add ice-colored line pixels, Fill adds none (its
     *  35% fill is a blend, never the pure color). */
    static void icedBoxStyle(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, QOL);
        boolean hideGui = c.onClient(mc -> McCompat.hudHidden(mc));
        try {
            server(c, "kill @e[tag=feiced]", "tp @a 0.5 -60 0.5 0 0", "summon zombie 0.5 -60 4.5 "
                    + ZOMBIE.substring(0, ZOMBIE.length() - 1) + ",equipment:{head:{id:\"minecraft:leather_helmet\",count:1}}}");
            c.ctx().waitFor(mc -> zombieAt(mc, 0.5, 4.5) != null, 200);
            set(c, QOL, "setIcedBoxes", true);
            set(c, QOL, "setIcedColor", ICE_COLOR);
            c.onClient(mc -> {
                McCompat.setHudHidden(mc, true);
                McCompat.clearChatAndToasts(mc);
                return null;
            });
            // Death smoke of earlier cases' mobs drifts through the frame for a few seconds.
            c.ticks(100);
            Object[] info = c.onClient(mc -> {
                var bb = zombieAt(mc, 0.5, 4.5).getBoundingBox();
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
                for (int i = 0; i < 8; i++) {
                    int[] s = project(mc, new net.minecraft.world.phys.Vec3((i & 1) == 0 ? bb.minX : bb.maxX,
                            (i & 2) == 0 ? bb.minY : bb.maxY, (i & 4) == 0 ? bb.minZ : bb.maxZ));
                    if (s == null) {
                        return null;
                    }
                    minX = Math.min(minX, s[0]);
                    maxX = Math.max(maxX, s[0]);
                    minY = Math.min(minY, s[1]);
                    maxY = Math.max(maxY, s[1]);
                }
                return new Object[]{new int[]{minX, minY, maxX, maxY}, mc.getWindow().getWidth(), mc.getWindow().getHeight()};
            });
            c.check(info != null, "the zombie's box is behind the camera");
            int[] r = (int[]) info[0];
            java.awt.image.BufferedImage base = javax.imageio.ImageIO.read(c.ctx().takeScreenshot(
                    dev.testkit.harness.Report.fileName(c.name() + "-base")).toFile());
            server(c, "item replace entity @e[tag=feiced] armor.head with minecraft:packed_ice");
            c.ctx().waitFor(mc -> (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "icedCount") == 1, 100);
            StringBuilder bad = new StringBuilder();
            for (String st : new String[]{"OUTLINE", "FILL", "FILL_OUTLINE"}) {
                c.onClient(mc -> {
                    Object k = Mod.staticCall("util.BoxStyles", "byId", "iced-mobs");
                    Mod.call(k, "setStyle", Mod.enumValue("util.BoxStyle", st));
                    return null;
                });
                c.ticks(4);
                c.check(drawn(c) == 1, st + ": the iced zombie was not drawn (drawn " + drawn(c) + ")");
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(c.ctx().takeScreenshot(
                        dev.testkit.harness.Report.fileName(c.name() + "-" + st)).toFile());
                double sx = img.getWidth() / (double) (int) info[1], sy = img.getHeight() / (double) (int) info[2];
                int w = r[2] - r[0], h = r[3] - r[1];
                int body = 0, bodyTotal = 0, lines = 0;
                for (int y = Math.max(0, (int) ((r[1] - 3) * sy)); y <= Math.min(img.getHeight() - 1, (int) ((r[3] + 3) * sy)); y++) {
                    for (int x = Math.max(0, (int) ((r[0] - 3) * sx)); x <= Math.min(img.getWidth() - 1, (int) ((r[2] + 3) * sx)); x++) {
                        int a = img.getRGB(x, y), b = base.getRGB(x, y);
                        if (iceColored(a) && !iceColored(b)) {
                            lines++;
                        }
                        if (x >= (r[0] + w * 0.25) * sx && x <= (r[2] - w * 0.25) * sx && y >= (r[1] + h * 0.45) * sy
                                && y <= (r[3] - h * 0.2) * sy) {
                            bodyTotal++;
                            int diff = Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
                                    Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)), Math.abs((a & 255) - (b & 255))));
                            if (diff >= 12) {
                                body++;
                            }
                        }
                    }
                }
                int pct = bodyTotal == 0 ? -1 : 100 * body / bodyTotal;
                c.note(st + ": body tinted " + pct + "% of " + bodyTotal + " px, ice-colored line pixels " + lines);
                boolean fill = !st.equals("OUTLINE"), outline = !st.equals("FILL");
                if (bodyTotal < 200 || (fill ? pct < 70 : pct > 10) || (outline ? lines < 40 : lines > 8)) {
                    bad.append(st).append(": body ").append(pct).append("%, line pixels ").append(lines).append("; ");
                }
            }
            c.check(bad.isEmpty(), "Iced Mob Boxes pixels do not match the Box Style: " + bad);
        } finally {
            c.onClient(mc -> {
                McCompat.setHudHidden(mc, hideGui);
                Mod.call(Mod.staticCall("util.BoxStyles", "byId", "iced-mobs"), "setStyle", (Object) null);
                return null;
            });
            server(c, "kill @e[tag=feiced]");
            DungeonB2Cases.restoreConfig(c, saved, QOL);
        }
    }

    private static final String ESP_CFG = "mobesp.MobEspConfig";
    private static final String ESP = "mobesp.MobEspFeature";
    private static final int ICE_COLOR = 0xFF55FFFF;

    /** Boxes the last frame drew in Dungeon Mob Highlight's outline batches, those around {@code e} only. */
    private static int espBoxesOn(net.minecraft.world.entity.Entity e) {
        int n = 0;
        if (((Map<?, ?>) Mod.staticField(ESP, "boxTargets")).isEmpty()) {
            return 0; // nothing to box: the render returns early and leaves the last frame's batches as they were
        }
        for (String f : new String[]{"LINE_WALLS", "LINE_DEPTH"}) {
            Object batch = Mod.staticField(ESP, f);
            float[] d = (float[]) Mod.field(batch, "data");
            for (int i = 0, count = (Integer) Mod.call(batch, "size"); i < count; i++) {
                if (Math.abs((d[i * 10] + d[i * 10 + 3]) / 2 - e.getX()) < 0.3
                        && Math.abs((d[i * 10 + 2] + d[i * 10 + 5]) / 2 - e.getZ()) < 0.3) {
                    n++;
                }
            }
        }
        return n;
    }

    /** What is drawn on the mob at x,z (zombie) or on {@code other}: "esp N, iced N RRGGBB, glow B". */
    private static String drawnOn(net.minecraft.client.Minecraft mc, net.minecraft.world.entity.Entity e) {
        Object lines = Mod.staticField("dungeonqol.IcedMobsFeature", "LINES");
        float[] d = (float[]) Mod.field(lines, "data");
        int iced = 0;
        String color = "-";
        for (int i = 0, n = (Integer) Mod.staticCall("dungeonqol.IcedMobsFeature", "drawnCount"); i < n; i++) {
            if (Math.abs((d[i * 10] + d[i * 10 + 3]) / 2 - e.getX()) < 0.3
                    && Math.abs((d[i * 10 + 2] + d[i * 10 + 5]) / 2 - e.getZ()) < 0.3) {
                iced++;
                color = String.format("%02X%02X%02X", Math.round(d[i * 10 + 6] * 255), Math.round(d[i * 10 + 7] * 255),
                        Math.round(d[i * 10 + 8] * 255));
            }
        }
        return "esp " + espBoxesOn(e) + ", iced " + iced + " " + color + ", glow " + mc.shouldEntityAppearGlowing(e);
    }

    /** iced-box-over-esp: with Dungeon Mob Highlight on the same mobs, the iced one draws only the iced box (no regular box
     *  and no regular glow), the other starred mob keeps its own, and a thaw brings the regular one back. The player-model
     *  miniboss is boxed too. */
    static void icedOverEsp(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, QOL);
        Map<Path, byte[]> savedEsp = DungeonB2Cases.snapshotConfig(c, ESP_CFG);
        boolean wasDungeon = c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"));
        String stand = "{Tags:[\"feiced\"],Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"\u272f Zombie 100\u2764\"}";
        net.minecraft.client.player.RemotePlayer[] mini = new net.minecraft.client.player.RemotePlayer[1];
        try {
            server(c, "kill @e[tag=feiced]", "tp @a 0.5 -60 0.5 0 0",
                    "summon zombie 0.5 -60 4.5 " + ZOMBIE.replace("[\"feiced\"]", "[\"feiced\",\"feicedA\"]"),
                    // A tag is matched to the entity id before its own: each stand right after its zombie.
                    "summon armor_stand 0.5 -58.0 4.5 " + stand,
                    "summon zombie 4.5 -60 4.5 " + ZOMBIE, "summon armor_stand 4.5 -58.0 4.5 " + stand);
            roomSim(c, true);
            set(c, QOL, "setIcedBoxes", true);
            set(c, QOL, "setIcedColor", ICE_COLOR);
            set(c, ESP_CFG, "setStarredMobs", true);
            set(c, ESP_CFG, "setStarredColor", 0xFFFF0000);
            set(c, ESP_CFG, "setThroughWalls", true);
            c.onClient(mc -> {
                var p = new net.minecraft.client.player.RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(
                        new java.util.UUID(0x1111111111112111L, 0x8111111111111111L), "Shadow Assassin"));
                p.setId(987654);
                p.setPos(-4.5, -60, 4.5);
                p.setOldPosAndRot();
                mc.level.addEntity(p);
                mini[0] = p;
                return null;
            });
            for (String style : new String[]{"OUTLINE", "FILLED", "GLOW"}) {
                c.onClient(mc -> {
                    Object cfg = Mod.cfg(ESP_CFG);
                    for (int i = 0; i < 3 && !((Enum<?>) Mod.call(cfg, "getStyle")).name().equals(style); i++) {
                        Mod.call(cfg, "cycleStyle");
                    }
                    return null;
                });
                boolean glow = style.equals("GLOW");
                String regular = glow ? "esp 0, iced 0 -, glow true" : "esp 1, iced 0 -, glow false";
                String frozen = "esp 0, iced 1 55FFFF, glow false";
                c.ticks(30);
                String a = c.onClient(mc -> drawnOn(mc, zombieAt(mc, 0.5, 4.5)));
                String m = c.onClient(mc -> drawnOn(mc, mini[0]));
                c.note(style + " before: " + a + " | miniboss " + m);
                c.check(a.equals(regular) && m.equals(regular), style + ": the regular highlight did not act: " + a + " | " + m);
                server(c, "item replace entity @e[tag=feicedA] armor.head with minecraft:packed_ice");
                c.onClient(mc -> {
                    mini[0].setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.PACKED_ICE));
                    Mod.staticCall("dungeonqol.IcedMobsFeature", "onEquipment", mini[0]);
                    return null;
                });
                c.ctx().waitFor(mc -> headIce(mc, 0.5, 4.5), 100);
                c.ticks(5);
                a = c.onClient(mc -> drawnOn(mc, zombieAt(mc, 0.5, 4.5)));
                m = c.onClient(mc -> drawnOn(mc, mini[0]));
                String b = c.onClient(mc -> drawnOn(mc, zombieAt(mc, 4.5, 4.5)));
                c.note(style + " iced: " + a + " | miniboss " + m + " | other " + b);
                c.check(a.equals(frozen), style + ": iced zombie draws " + a + ", expected " + frozen);
                c.check(m.equals(frozen), style + ": iced miniboss draws " + m + ", expected " + frozen);
                c.check(b.equals(regular), style + ": the mob with no ice draws " + b + ", expected " + regular);
                server(c, "item replace entity @e[tag=feicedA] armor.head with minecraft:air");
                c.onClient(mc -> {
                    mini[0].setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, ItemStack.EMPTY);
                    Mod.staticCall("dungeonqol.IcedMobsFeature", "onEquipment", mini[0]);
                    return null;
                });
                c.ctx().waitFor(mc -> !headIce(mc, 0.5, 4.5), 100);
                c.ticks(5);
                a = c.onClient(mc -> drawnOn(mc, zombieAt(mc, 0.5, 4.5)));
                c.check(a.equals(regular), style + ": after the thaw the zombie draws " + a + ", expected " + regular);
            }
        } finally {
            server(c, "kill @e[tag=feiced]");
            c.onClient(mc -> {
                if (mini[0] != null) {
                    mc.level.removeEntity(987654, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
                return null;
            });
            roomSim(c, wasDungeon);
            DungeonB2Cases.restoreConfig(c, saved, QOL);
            DungeonB2Cases.restoreConfig(c, savedEsp, ESP_CFG);
        }
    }

    // ---- Current Room Name -----------------------------------------------------------------------------------------

    private static String shown(UiCase c) {
        return c.onClient(mc -> (String) Mod.staticCall("dungeonqol.RoomNameHud", "shown"));
    }

    static void roomName(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, QOL);
        boolean wasDungeon = c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"));
        try {
            server(c, "scoreboard objectives add feroom dummy", "scoreboard objectives setdisplay sidebar feroom",
                    "team add feroomt", "team modify feroomt prefix {\"text\":\"Room: Water Board\"}",
                    "team join feroomt feroomholder", "scoreboard players set feroomholder feroom 1");
            set(c, QOL, "setRoomHud", false);
            roomSim(c, true);
            c.ticks(25);
            c.check(shown(c).isEmpty(), "the HUD text was set with the switch OFF: '" + shown(c) + "'");
            set(c, QOL, "setRoomHud", true);
            c.ticks(25);
            c.note("HUD text: '" + shown(c) + "'");
            c.check("Room: Water Board".equals(shown(c)), "expected 'Room: Water Board', got '" + shown(c) + "'");
            if (!wasDungeon) {
                roomSim(c, false);
                c.ticks(25);
                c.check(shown(c).isEmpty(), "the HUD still shows outside a dungeon: '" + shown(c) + "'");
            }
        } finally {
            server(c, "scoreboard objectives remove feroom", "team remove feroomt");
            if (!wasDungeon) {
                roomSim(c, false);
            }
            DungeonB2Cases.restoreConfig(c, saved, QOL);
        }
    }
}
