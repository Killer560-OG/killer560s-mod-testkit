package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch streamsafe-more-1215 (killer560: "the streamsafe also needs to hide the clear wither doors and the clear
 * pillars in boss fight"). Stream Safe cannot move a block swap to its hidden window, so while it covers the feature the
 * real blocks show.
 * <ul>
 *   <li>1215-hx-streamsafe-diorite: in the F7 boss with I Hate Diorite on, pillar diorite reads glass; with All Features
 *       on it reads diorite again within a few ticks and new diorite stays diorite; off, the glass returns; under Only
 *       Certain Features only its own tick does it.</li>
 *   <li>1215-hx-streamsafe-huds: the Map Cycler HUD and the Auto Clear Status HUD are drawn into the game frame with
 *       their switch off, and only onto the overlay with it on.</li>
 * </ul>
 * Clear Wither Doors is 1201-sim-clearwitherdoors-streamsafe (it needs a sim floor's doors).
 */
final class HxStreamSafeMore1215Cases {

    private static final String CFG = "diorite.DioriteGlassConfig";
    private static final String DIORITE = "diorite.DioriteGlassFeature";
    private static final String DS = "secrets.DungeonState";
    private static final String MODE = "streamer.StreamerMode";
    private static final String OV = "util.StreamSafeOverlay";

    private HxStreamSafeMore1215Cases() {
    }

    static void register(Session s) {
        s.test("1215-hx-streamsafe-diorite", HxStreamSafeMore1215Cases::diorite);
        s.test("1215-hx-streamsafe-huds", HxStreamSafeMore1215Cases::huds);
    }

    private static String blockAt(Session c, BlockPos p) {
        return c.onClient(mc -> BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath());
    }

    private static void mode(Session c, boolean all, boolean only, String feature, boolean ticked) {
        c.onClient(mc -> {
            Mod.staticCall(MODE, "setStreamSafeOnly", only);
            Mod.staticCall(MODE, "setStreamSafeAll", all);
            Mod.staticCall(MODE, "setStreamSafeFeature", feature, ticked);
            return null;
        });
    }

    private static List<String> rows(Session c) {
        return c.onClient(mc -> ((List<?>) Mod.staticCall(OV, "features")).stream()
                .map(f -> (String) Mod.call(f, "name")).toList());
    }

    private static int swapped(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(DIORITE, "swapped"));
    }

    private static void set(Session c, BlockPos p, String block) {
        c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + block);
    }

    private static void diorite(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: I Hate Diorite and Stream Safe are cheat-only");
            return;
        }
        String name = "I Hate Diorite";
        c.check(rows(c).contains(name), "the Stream Safe card has no row for " + name + ": " + rows(c));
        String self = self(c);
        BlockPos a = new BlockPos(47, 175, 42);
        BlockPos b = new BlockPos(48, 190, 43);
        BlockPos late = new BlockPos(46, 180, 41);
        boolean override = c.onClient(mc -> (Boolean) Mod.staticCall(DS, "isSimOverrideActive"));
        try (Settings st = new Settings(c)) {
            st.with(CFG, "Enabled", true);
            mode(c, false, false, name, false);
            c.server().command("forceload add 40 35 55 50");
            c.ctx().waitTicks(20);
            c.server().command("fill 44 170 39 50 171 45 minecraft:stone");
            c.server().command("tp " + self + " 47 172 42");
            c.ctx().waitTicks(40);
            if (!override) {
                run(c, () -> Mod.staticCall(DS, "toggleSimOverride"));
            }
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(DS, "isBossPhaseActive")), "premise: in the boss");
            set(c, a, "polished_diorite");
            set(c, b, "diorite");
            c.waitUntil("control: both pillar blocks are glass with Stream Safe off",
                    mc -> blockAt(c, a).endsWith("stained_glass") && blockAt(c, b).endsWith("stained_glass"), 60);
            c.check(swapped(c) >= 2, "control: the mod holds " + swapped(c) + " swapped pillar blocks, wanted 2");

            mode(c, true, false, name, false);
            c.waitUntil("All Features puts the diorite back (a " + blockAt(c, a) + ", b " + blockAt(c, b) + ")",
                    mc -> "polished_diorite".equals(blockAt(c, a)) && "diorite".equals(blockAt(c, b)), 10);
            c.check(swapped(c) == 0, "All Features on: the mod still holds " + swapped(c) + " swapped blocks");
            set(c, late, "diorite");
            c.waitUntil("diorite set while covered arrives", mc -> !"air".equals(blockAt(c, late)), 40);
            c.ctx().waitTicks(25);
            c.check("diorite".equals(blockAt(c, late)) && "polished_diorite".equals(blockAt(c, a)),
                    "All Features on: a pillar block is not diorite after 25 ticks (new " + blockAt(c, late) + ", old "
                            + blockAt(c, a) + ")");

            mode(c, false, false, name, false);
            c.waitUntil("Stream Safe off brings the glass back", mc -> blockAt(c, a).endsWith("stained_glass")
                    && blockAt(c, b).endsWith("stained_glass") && blockAt(c, late).endsWith("stained_glass"), 40);

            mode(c, false, true, name, false);
            c.ctx().waitTicks(15);
            c.check(blockAt(c, a).endsWith("stained_glass"), "Only Certain Features without its tick hid the glass");
            mode(c, false, true, name, true);
            c.waitUntil("Only Certain Features with its tick puts the diorite back",
                    mc -> "polished_diorite".equals(blockAt(c, a)) && "diorite".equals(blockAt(c, late)), 10);
            c.note("pillar blocks: glass with Stream Safe off, real under All Features and under its own tick");
        } finally {
            mode(c, false, false, name, false);
            for (BlockPos p : new BlockPos[]{a, b, late}) {
                set(c, p, "air");
            }
            c.ctx().waitTicks(5);
            if (c.onClient(mc -> (Boolean) Mod.staticCall(DS, "isSimOverrideActive")) != override) {
                run(c, () -> Mod.staticCall(DS, "toggleSimOverride"));
            }
        }
    }

    /** 0 nothing, 1 the Map Cycler HUD, 2 the Auto Clear Status HUD, drawn at gui (10, 10) by the probe layer. */
    private static volatile int probe;
    private static volatile String probeError;
    private static boolean probeRegistered;

    private static void registerProbe() {
        if (probeRegistered) return;
        probeRegistered = true;
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("testkit", "streamsafe_more_probe"), (graphics, delta) -> {
            int mode = probe;
            if (mode == 0) return;
            try {
                Object el;
                if (mode == 1) {
                    Field visible = Mod.cls("mapcycler.MapCyclerFeature").getDeclaredField("hudVisible");
                    visible.setAccessible(true);
                    visible.setBoolean(null, true);
                    el = Mod.staticCall("hud.HudElementRegistry", "byId", "mapcycler");
                } else {
                    Class<?> hud = Mod.cls("autosecret.AutoStatusHud");
                    Class<?> state = Class.forName(hud.getName() + "$State");
                    var make = state.getDeclaredConstructor();
                    make.setAccessible(true);
                    Object s = make.newInstance();
                    put(s, "clear", true);
                    put(s, "secret", true);
                    put(s, "clearActive", true);
                    put(s, "cRoom", "Mushroom");
                    put(s, "cDoing", "attacking");
                    put(s, "cLeft", 6);
                    put(s, "sRoom", "Gold");
                    put(s, "sDoing", "paused");
                    Method build = hud.getDeclaredMethod("build", state);
                    build.setAccessible(true);
                    Field layout = hud.getDeclaredField("layout");
                    layout.setAccessible(true);
                    layout.set(null, build.invoke(null, s));
                    el = Mod.staticCall("hud.HudElementRegistry", "byId", "auto_status");
                }
                Method render = Mod.cls("hud.HudElement").getMethod("render", GuiGraphicsExtractor.class, int.class, int.class);
                render.setAccessible(true);
                render.invoke(el, graphics, 10, 10);
            } catch (ReflectiveOperationException | RuntimeException e) {
                probeError = String.valueOf(e.getCause() != null ? e.getCause() : e);
            }
        });
    }

    private static void put(Object o, String field, Object v) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    private static BufferedImage shot(Session c, String name) {
        try {
            return javax.imageio.ImageIO.read(c.ctx().takeScreenshot("1215-streamsafe-" + name).toFile());
        } catch (Exception e) {
            throw new AssertionError("screenshot " + name + " failed: " + e);
        }
    }

    /** Pixels that differ in the top left quarter, where the probe draws. */
    private static long diff(BufferedImage x, BufferedImage y) {
        long n = 0;
        for (int py = 0; py < x.getHeight() / 2; py++) {
            for (int px = 0; px < x.getWidth() / 2; px++) {
                int p = x.getRGB(px, py), q = y.getRGB(px, py);
                if (Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF)) + Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF))
                        + Math.abs((p & 0xFF) - (q & 0xFF)) > 40) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Every shot looks straight down at the floor: a look still turning (the tp's pitch arriving late) changed the whole
     *  quarter between the control and the later shots. */
    private static void floor(Session c) {
        c.onClient(mc -> {
            mc.player.setXRot(90f);
            return null;
        });
        c.waitUntil("the look is on the floor", mc -> mc.player.getXRot() > 89f, 100);
        c.ctx().waitTicks(10);
        c.check(c.onClient(mc -> mc.player.getXRot()) > 89f, "the look left the floor before the shot");
    }

    /** {probed shot against a control shot taken just before it, control against a second control just after}: the
     *  scene behind the probe must hold still across the three (after 1214-esp-streamsafe-camera the first frames showed
     *  the sky, then the floor), else the three are taken again. Leaves the probe on. */
    private static long[] probed(Session c, int mode, String tag) {
        long[] r = null;
        for (int a = 0; a < 4 && (r == null || r[1] > 150); a++) {
            probe = 0;
            floor(c);
            BufferedImage before = shot(c, tag + "-none" + a);
            probe = mode;
            floor(c);
            BufferedImage with = shot(c, tag + "-" + a);
            probe = 0;
            floor(c);
            r = new long[]{diff(before, with), diff(before, shot(c, tag + "-none-again" + a))};
        }
        probe = mode;
        c.ctx().waitTicks(2);
        c.check(r[1] <= 150, "the scene behind the probe never held still (" + r[1] + " pixels between two controls)");
        return r;
    }

    private static long shapes(Session c) {
        return c.onClient(mc -> ((long[]) Mod.staticCall(OV, "stats"))[11]);
    }

    private static void huds(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the Map Cycler, Auto Clear and Stream Safe are cheat-only");
            return;
        }
        String[] names = {"Map Cycler HUD", "Auto Clear Status HUD"};
        List<String> rows = rows(c);
        for (String n : names) {
            c.check(rows.contains(n), "the Stream Safe card has no row for " + n + ": " + rows);
        }
        c.check(rows.contains("Clear Wither Doors"), "the Stream Safe card has no row for Clear Wither Doors: " + rows);
        String self = self(c);
        float[] look = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        try {
            c.onClient(mc -> {
                registerProbe();
                mc.player.setXRot(90f);   // the floor: a still background
                return null;
            });
            c.server().command("tp " + self + " ~ ~ ~ 0 90");
            for (int i = 0; i < names.length; i++) {
                String n = names[i];
                mode(c, false, true, n, false);
                long[] off = probed(c, i + 1, "off" + i);
                long offPx = off[0], still = off[1];
                long offShapes = shapes(c);
                c.check(probeError == null, "the probe threw: " + probeError);
                c.check(offPx > 150 && offPx > 5 * still, "control: the " + n + " is not in the game frame with its switch off ("
                        + offPx + " changed pixels, " + still + " without it)");
                c.check(offShapes == 0, "the " + n + " put " + offShapes + " shapes on the overlay with its switch off");
                mode(c, false, true, n, true);
                long onPx = probed(c, i + 1, "on" + i)[0];
                long onShapes = shapes(c);
                c.note(n + ": frame pixels changed " + offPx + " off, " + onPx + " on (" + still + " with no HUD); overlay shapes "
                        + offShapes + " off, " + onShapes + " on");
                c.check(onPx <= still + offPx / 20, "the " + n + " stays in the game frame with its switch on (" + onPx
                        + " changed pixels, " + offPx + " with it off)");
                c.check(onShapes >= 3, "the " + n + " put " + onShapes + " shapes on the overlay with its switch on");
                mode(c, true, false, n, false);
                long allPx = probed(c, i + 1, "all" + i)[0];
                c.check(allPx <= still + offPx / 20 && shapes(c) >= 3, "All Features: the " + n + " has " + allPx
                        + " frame pixels and " + shapes(c) + " overlay shapes");
                mode(c, false, false, n, false);
            }
        } finally {
            probe = 0;
            for (String n : names) {
                mode(c, false, false, n, false);
            }
            c.onClient(mc -> {
                mc.player.setYRot(look[0]);
                mc.player.setXRot(look[1]);
                return null;
            });
        }
    }
}
