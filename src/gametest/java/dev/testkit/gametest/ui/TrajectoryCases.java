package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.CameraType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * killer560's 2026-10-15 to-do: "The thing that detects where arrows from bows are going to go and Ender pearls and
 * whatnot should also detect for short bows whenever I am holding them" (mod shortbow-traj-1015).
 * <ul>
 *   <li>1080 shortbow: a bow whose lore says "Shortbow: Instantly shoots!" (no id, no name) draws ONE full-power arc
 *       (3.0 blocks a tick) the whole time it is held, without drawing - with the Bows switch OFF, so nothing but the new
 *       Shortbows switch can be drawing it. Judged by the feature's own test views AND a screenshot (cyan arc pixels
 *       against a frame with the feature OFF), so a jar without the views still fails on what it draws. Shortbows OFF
 *       draws nothing.</li>
 *   <li>1081 Terminator: an item with id TERMINATOR draws three arcs, the side ones at the same pitch and exactly 5
 *       degrees of yaw either side, measured from each arc's first simulated step; looking down 60 degrees the 3D angle
 *       between them narrows (the wiki: the spread narrows as you look up or down). A lore-only "Shoots 3 arrows at
 *       once." shortbow also draws three; a Juju by id alone draws one.</li>
 *   <li>1082 normal bow: a plain bow held but not drawn draws NOTHING (main read an idle bow as fully drawn and drew a
 *       full-power arc - pixels and views both); drawn (use key held) it draws one arc whose speed grows to 3.0.</li>
 *   <li>1083 settings: Shortbows defaults ON, survives save + load, is a button on the Trajectories tab with a
 *       tooltip.</li>
 * </ul>
 */
final class TrajectoryCases {

    private static final String CFG = "trajectories.TrajectoriesConfig";
    private static final String FEATURE = "trajectories.TrajectoriesFeature";

    private TrajectoryCases() {
    }

    private static ItemStack[] savedInv;
    private static float savedPitch;
    private static float savedYaw;

    private static boolean hasViews() {
        return Mod.has("trajectories.Shortbows");
    }

    // ---- items ----------------------------------------------------------------------------------------------------

    private static ItemStack bow(String id, String... lore) {
        ItemStack s = new ItemStack(Items.BOW);
        if (id != null) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id);
            s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String l : lore) {
                lines.add(Component.literal(l));
            }
            s.set(DataComponents.LORE, new ItemLore(lines));
        }
        // A display name that says "bow" and nothing else: detection must never read it.
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Test Bow"));
        return s;
    }

    /** Hypixel's lore lines (stripped), as the wiki prints them for a single-arrow shortbow. */
    static ItemStack shortbowLoreOnly() {
        return bow(null, "Damage: +310", "Shortbow: Instantly shoots!", "Shot Cooldown: 0.5s", "LEGENDARY BOW");
    }

    static ItemStack terminator() {
        return bow("TERMINATOR", "Shoots 3 arrows at once.", "Can damage endermen.", "Shortbow: Instantly Shoots!",
                "Shot Cooldown: 0.5s", "MYTHIC DUNGEON BOW");
    }

    // ---- scene ----------------------------------------------------------------------------------------------------

    private static void scene(UiCase c, float pitch) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            McCompat.clearChatAndToasts(mc);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            if (savedInv == null) {
                var inv = mc.player.getInventory();
                savedInv = new ItemStack[42];
                for (int i = 0; i < 41; i++) {
                    savedInv[i] = inv.getItem(i).copy();
                }
                savedInv[41] = new ItemStack(Items.STICK, inv.getSelectedSlot() + 1);
                savedPitch = mc.player.getXRot();
                savedYaw = mc.player.getYRot();
            }
            mc.player.setXRot(pitch);
            mc.player.setYRot(30f);
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setEnabled", false);
            Mod.call(cfg, "setShowBows", false);
            Mod.call(cfg, "setShowPearls", false);
            Mod.call(cfg, "setRange", 30);
            if (hasViews()) {
                Mod.call(cfg, "setShowShortbows", true);
            }
            return null;
        });
    }

    private static void look(UiCase c, float pitch) {
        c.onClient(mc -> {
            mc.player.setXRot(pitch);
            mc.player.setYRot(30f);
            return null;
        });
        c.ticks(3);
    }

    /** The stack in slot 0 (selected) and arrows in slot 1, on the client AND the integrated server. */
    private static void hold(UiCase c, ItemStack main) {
        c.onClient(mc -> {
            var inv = mc.player.getInventory();
            for (int i = 0; i < 41; i++) {
                inv.setItem(i, ItemStack.EMPTY);
            }
            inv.setItem(0, main.copy());
            inv.setItem(1, new ItemStack(Items.ARROW, 64));
            inv.setSelectedSlot(0);
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            if (server != null) {
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(uuid);
                    if (sp != null) {
                        var sinv = sp.getInventory();
                        for (int i = 0; i < 41; i++) {
                            sinv.setItem(i, ItemStack.EMPTY);
                        }
                        sinv.setItem(0, main.copy());
                        sinv.setItem(1, new ItemStack(Items.ARROW, 64));
                        sinv.setSelectedSlot(0);
                    }
                });
            }
            return null;
        });
        c.ticks(60); // equip animation and the item-name popup settle
    }

    private static void enabled(UiCase c, boolean on) {
        c.onClient(mc -> {
            Mod.call(Mod.cfg(CFG), "setEnabled", on);
            Mod.call(Mod.cfg(CFG), "setColor", 0xFF4DE6FF); // the arc reads cyan; the default is now the theme accent
            return null;
        });
        c.ticks(3);
    }

    private static void restore(UiCase c) {
        c.ctx().getInput().releaseKey(o -> o.keyUse);
        c.onClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setEnabled", false);
            Mod.call(cfg, "setShowBows", false);
            Mod.call(cfg, "setShowPearls", true);
            if (hasViews()) {
                Mod.call(cfg, "setShowShortbows", true);
            }
            Mod.call(cfg, "save");
            if (savedInv != null) {
                var inv = mc.player.getInventory();
                for (int i = 0; i < 41; i++) {
                    inv.setItem(i, savedInv[i]);
                }
                inv.setSelectedSlot(savedInv[41].getCount() - 1);
                mc.player.setXRot(savedPitch);
                mc.player.setYRot(savedYaw);
                savedInv = null;
            }
            return null;
        });
    }

    // ---- views ----------------------------------------------------------------------------------------------------

    /** What the feature drew in its last render call: kind, arcs, yaws, pitch, speed, and each arc's first step. */
    private record Drawn(String kind, int arcs, float[] yaws, float pitch, double speed, List<Vec3[]> firstSteps,
                         long calls) {
        String describe() {
            StringBuilder b = new StringBuilder(kind + " x" + arcs + " speed " + String.format(Locale.ROOT, "%.3f", speed)
                    + " pitch " + pitch + " yaws");
            for (float y : yaws) {
                b.append(' ').append(String.format(Locale.ROOT, "%.2f", y));
            }
            b.append("; first steps");
            for (Vec3[] s : firstSteps) {
                Vec3 d = s[1].subtract(s[0]);
                b.append(String.format(Locale.ROOT, " [len %.3f, yaw %.2f]", d.length(), yawOf(d)));
            }
            return b.toString();
        }
    }

    @SuppressWarnings("unchecked")
    private static Drawn drawn(UiCase c) {
        c.ticks(3);
        return c.onClient(mc -> {
            List<List<Vec3>> arcs = (List<List<Vec3>>) Mod.staticCall(FEATURE, "lastArcs");
            List<Vec3[]> steps = new ArrayList<>();
            for (List<Vec3> a : arcs) {
                if (a.size() >= 2) {
                    steps.add(new Vec3[]{a.get(0), a.get(1)});
                }
            }
            return new Drawn((String) Mod.staticCall(FEATURE, "lastKind"),
                    ((Number) Mod.staticCall(FEATURE, "lastArcCount")).intValue(),
                    (float[]) Mod.staticCall(FEATURE, "lastYaws"),
                    ((Number) Mod.staticCall(FEATURE, "lastPitch")).floatValue(),
                    ((Number) Mod.staticCall(FEATURE, "lastSpeed")).doubleValue(), steps,
                    ((Number) Mod.staticCall(FEATURE, "renderCalls")).longValue());
        });
    }

    /** Every arc starts {@code side} blocks beside the middle of his eye, on the right hand, and 0.1 below it. */
    private static void startsAt(UiCase c, Drawn d, double side) {
        Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
        double yaw = Math.toRadians(30);
        Vec3 want = eye.add(-Math.cos(yaw) * side, -0.1, -Math.sin(yaw) * side);
        c.check(!d.firstSteps.isEmpty(), "no arc to measure the start of");
        for (Vec3[] s : d.firstSteps) {
            Vec3 off = s[0].subtract(eye);
            c.note(String.format(Locale.ROOT, "arc starts %.3f, %.3f, %.3f from the eye", off.x, off.y, off.z));
            c.check(s[0].distanceTo(want) < 0.005, String.format(Locale.ROOT,
                    "a %s arc starts %.3f blocks from where the arrow does", d.kind, s[0].distanceTo(want)));
        }
    }

    /** Minecraft yaw of a direction: x = -sin(yaw), z = cos(yaw). */
    private static double yawOf(Vec3 d) {
        return Math.toDegrees(Math.atan2(-d.x, d.z));
    }

    private static double angle(Vec3 a, Vec3 b) {
        double cos = a.normalize().dot(b.normalize());
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
    }

    // ---- pixels ---------------------------------------------------------------------------------------------------

    private static BufferedImage shot(UiCase c, String label) {
        c.ticks(6);
        String name = c.name() + "-" + label;
        Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
        Path kept = dev.testkit.harness.Report.screenshot(name, taken);
        c.note(label + " -> " + (kept != null ? kept : taken));
        try {
            return javax.imageio.ImageIO.read(taken.toFile());
        } catch (java.io.IOException e) {
            throw new AssertionError("could not read " + taken, e);
        }
    }

    /** Pixels that changed against {@code base} (summed RGB delta > 30) AND are the arc's cyan (0.3, 0.9, 1.0). */
    private static int cyan(BufferedImage base, BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y), q = base.getRGB(x, y);
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                int d = Math.abs(r - ((q >> 16) & 0xFF)) + Math.abs(g - ((q >> 8) & 0xFF)) + Math.abs(b - (q & 0xFF));
                if (d > 30 && b > 200 && g > 170 && r < 140) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Cyan pixels the feature adds to the current scene: one frame OFF, one ON. */
    private static int arcPixels(UiCase c, String label) {
        // A recipe toast still sliding in between the two frames puts its black edge over the sky: 63 "cyan" px.
        c.onClient(mc -> {
            McCompat.clearChatAndToasts(mc);
            return null;
        });
        enabled(c, false);
        BufferedImage off = shot(c, label + "-off");
        enabled(c, true);
        BufferedImage on = shot(c, label + "-on");
        return cyan(off, on);
    }

    // ---- 1080 -----------------------------------------------------------------------------------------------------

    static void shortbow(UiCase c) {
        try {
            scene(c, 50f);
            hold(c, shortbowLoreOnly());
            int px = arcPixels(c, "lore-shortbow");
            boolean using = c.onClient(mc -> mc.player.isUsingItem());
            c.note("lore-only shortbow, Bows OFF, not drawn (using " + using + "): " + px + " cyan arc px");
            if (using) {
                c.problem("the player is using the bow, so 'without drawing' is not what was measured");
            }
            if (px < 40) {
                c.problem("holding a shortbow (lore \"Shortbow: Instantly shoots!\") drew only " + px
                        + " cyan px - no full-power path without drawing");
            }
            if (!hasViews()) {
                c.problem("this jar has no Shortbows trajectories (mod before shortbow-traj-1015)");
                return;
            }
            // Level, so the first simulated step is a whole tick in the air (at pitch 50 it is cut short by the ground).
            look(c, 0f);
            Drawn d = drawn(c);
            c.note("views: " + d.describe());
            c.check("SHORTBOW".equals(d.kind) && d.arcs == 1, "a lore-only shortbow drew " + d.describe());
            startsAt(c, d, 0); // as Hypixel's: 390 recorded Terminator arrows, 217 one-arrow shots
            if (!d.firstSteps.isEmpty()) {
                double len = d.firstSteps.get(0)[1].subtract(d.firstSteps.get(0)[0]).length();
                c.check(Math.abs(len - 3.0) < 0.02, String.format(Locale.ROOT,
                        "the shortbow arc's first step is %.3f blocks, a full-power arrow moves 3.0", len));
            }
            c.check(Math.abs(d.speed - 3.0) < 1e-6, "shortbow speed " + d.speed + ", want 3.0 (full power)");

            // Shortbows OFF: nothing, while the render hook still runs.
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CFG), "setShowShortbows", false);
                return null;
            });
            long before = drawn(c).calls;
            Drawn off = drawn(c);
            int offPx = arcPixels(c, "shortbows-switch-off");
            c.note("Shortbows OFF: " + off.describe() + ", render calls " + before + " -> " + off.calls + ", " + offPx
                    + " cyan px");
            c.check(off.calls > before, "the render hook did not run, so 'draws nothing' proves nothing");
            c.check(off.arcs == 0 && offPx < 10, "Shortbows OFF still drew " + off.arcs + " arc(s), " + offPx + " px");
        } finally {
            restore(c);
        }
    }

    // ---- 1081 -----------------------------------------------------------------------------------------------------

    static void terminatorSpread(UiCase c) {
        try {
            scene(c, 50f);
            hold(c, terminator());
            int px = arcPixels(c, "terminator");
            c.note("Terminator, not drawn: " + px + " cyan arc px");
            if (px < 80) {
                c.problem("holding a Terminator drew only " + px + " cyan px");
            }
            if (!hasViews()) {
                c.problem("this jar has no Shortbows trajectories (mod before shortbow-traj-1015)");
                return;
            }
            look(c, 0f);
            Drawn level = drawn(c);
            c.note("pitch 0: " + level.describe());
            if (level.arcs != 3 || level.firstSteps.size() != 3) {
                c.problem("a Terminator drew " + level.arcs + " arc(s), want 3");
                return;
            }
            startsAt(c, level, 0);
            double centre = yawOf(level.firstSteps.get(1)[1].subtract(level.firstSteps.get(1)[0]));
            double left = yawOf(level.firstSteps.get(0)[1].subtract(level.firstSteps.get(0)[0]));
            double right = yawOf(level.firstSteps.get(2)[1].subtract(level.firstSteps.get(2)[0]));
            c.note(String.format(Locale.ROOT, "measured yaws %.3f / %.3f / %.3f (player yaw 30)", left, centre, right));
            c.check(Math.abs(centre - 30.0) < 0.05, String.format(Locale.ROOT, "center arc at yaw %.3f, want 30", centre));
            c.check(Math.abs((centre - left) - 5.0) < 0.05 && Math.abs((right - centre) - 5.0) < 0.05,
                    String.format(Locale.ROOT, "side arcs %.3f and %.3f degrees off the center, want 5 each",
                            centre - left, right - centre));
            for (Vec3[] s : level.firstSteps) {
                Vec3 d = s[1].subtract(s[0]);
                double pitch = -Math.toDegrees(Math.asin(d.y / d.length()));
                c.check(Math.abs(pitch) < 0.05 && Math.abs(d.length() - 3.0) < 0.02, String.format(Locale.ROOT,
                        "an arc left at pitch %.3f, %.3f blocks a tick (want 0, 3.0)", pitch, d.length()));
            }
            double flat = angle(level.firstSteps.get(0)[1].subtract(level.firstSteps.get(0)[0]),
                    level.firstSteps.get(1)[1].subtract(level.firstSteps.get(1)[0]));
            look(c, -60f);
            Drawn up = drawn(c);
            double steep = up.firstSteps.size() == 3 ? angle(up.firstSteps.get(0)[1].subtract(up.firstSteps.get(0)[0]),
                    up.firstSteps.get(1)[1].subtract(up.firstSteps.get(1)[0])) : -1;
            c.note(String.format(Locale.ROOT, "3D angle side-center: %.3f at pitch 0, %.3f at pitch -60", flat, steep));
            c.check(up.arcs == 3 && steep > 0 && steep < flat - 1.0,
                    "the spread does not narrow looking up: " + up.describe());

            // A shortbow whose lore alone says three arrows draws three; a Juju by id alone draws one.
            look(c, 0f);
            hold(c, bow(null, "Shoots 3 arrows at once.", "Shortbow: Instantly shoots!"));
            Drawn loreThree = drawn(c);
            hold(c, bow("JUJU_SHORTBOW"));
            Drawn juju = drawn(c);
            c.note("lore 'Shoots 3 arrows at once.': " + loreThree.describe() + "; Juju by id: " + juju.describe());
            c.check(loreThree.arcs == 3, "a lore-only 3-arrow shortbow drew " + loreThree.arcs + " arc(s)");
            c.check("SHORTBOW".equals(juju.kind) && juju.arcs == 1, "a JUJU_SHORTBOW (id only) drew " + juju.describe());
        } finally {
            restore(c);
        }
    }

    // ---- 1082 -----------------------------------------------------------------------------------------------------

    static void normalBow(UiCase c) {
        try {
            scene(c, 50f);
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CFG), "setShowBows", true);
                return null;
            });
            hold(c, new ItemStack(Items.BOW));
            int px = arcPixels(c, "plain-bow-idle");
            c.note("plain bow, Bows ON, not drawn: " + px + " cyan arc px");
            if (px > 10) {
                c.problem("a plain bow that is not being drawn drew " + px + " cyan px - it should only show while drawn");
            }
            if (!hasViews()) {
                c.problem("this jar has no trajectory test views (mod before shortbow-traj-1015)");
                return;
            }
            Drawn idle = drawn(c);
            c.note("idle views: " + idle.describe());
            c.check(idle.arcs == 0, "an idle plain bow drew " + idle.describe());

            // Draw it: hold the use key.
            look(c, 0f);
            c.ctx().getInput().holdKey(o -> o.keyUse);
            c.ticks(4);
            boolean using = c.onClient(mc -> mc.player.isUsingItem());
            Drawn early = drawn(c);
            c.ticks(25);
            Drawn full = drawn(c);
            startsAt(c, full, 0.16);
            c.ctx().getInput().releaseKey(o -> o.keyUse);
            c.ticks(5);
            Drawn released = drawn(c);
            c.note("drawing (using " + using + "): early " + early.describe() + "; after 25 ticks " + full.describe()
                    + "; released " + released.describe());
            c.check(using, "holding the use key did not draw the bow, so the drawn half proves nothing");
            c.check("BOW".equals(early.kind) && early.arcs == 1 && early.speed > 0.2 && early.speed < 2.9,
                    "early in the draw: " + early.describe() + " (want one BOW arc below full speed)");
            c.check("BOW".equals(full.kind) && full.arcs == 1 && Math.abs(full.speed - 3.0) < 1e-6,
                    "fully drawn: " + full.describe() + " (want one BOW arc at 3.0)");
            c.check(released.arcs == 0, "after releasing the bow still drew " + released.describe());
        } finally {
            restore(c);
        }
    }

    // ---- 1083 -----------------------------------------------------------------------------------------------------

    static void settings(UiCase c) {
        if (!hasViews()) {
            c.problem("this jar has no Shortbows setting (mod before shortbow-traj-1015)");
            return;
        }
        Path file = c.onClient(mc -> mc.gameDirectory.toPath().resolve(
                "config/killer560/interface/trajectories/killer560smod-trajectories.json"));
        try {
            boolean fresh = c.onClient(mc -> {
                try {
                    var ctor = Mod.cls(CFG).getDeclaredConstructor();
                    ctor.setAccessible(true);
                    return (Boolean) Mod.call(ctor.newInstance(), "isShowShortbows");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(fresh, "a new TrajectoriesConfig has Shortbows OFF; it defaults ON");
            Object cfg = Mod.cfg(CFG);
            c.onClient(mc -> {
                Mod.call(cfg, "setEnabled", true);
                Mod.call(cfg, "setShowShortbows", false);
                Mod.call(cfg, "save");
                Mod.staticCall(CFG, "load");
                return null;
            });
            Object back = Mod.cfg(CFG);
            c.note("after save + load: showShortbows " + Mod.call(back, "isShowShortbows") + "; file " + file
                    + " exists " + Files.exists(file));
            c.check(back != cfg, "load() did not make a new instance, so the round trip proved nothing");
            c.check(Boolean.FALSE.equals(Mod.call(back, "isShowShortbows")), "Shortbows OFF did not survive save + load");
            c.check(Files.exists(file), "no settings file at " + file);

            // The tab: a Shortbows button (with a tooltip) once Trajectories is ON.
            Mod.call(back, "setShowShortbows", true);
            List<String> labels = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                try {
                    Object tab = Mod.cls("gui.tab.TrajectoriesTab").getDeclaredConstructor().newInstance();
                    Runnable noop = () -> { };
                    for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 300, noop)) {
                        out.add(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString());
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return out;
            });
            c.note("Trajectories tab: " + labels);
            boolean button = labels.stream().anyMatch(s -> s.replaceAll("§.", "").equals("Shortbows: ON"));
            c.check(button, "no 'Shortbows: ON' button on the Trajectories tab: " + labels);
            String tip = c.onClient(mc -> (String) Mod.staticCall("gui.SettingTooltips", "describe", "Trajectories",
                    "Shortbows: ON"));
            c.note("tooltip: " + tip);
            c.check(tip != null && tip.toLowerCase(Locale.ROOT).contains("shortbow"), "no Shortbows tooltip: " + tip);
        } finally {
            c.onClient(mc -> {
                Object now = Mod.cfg(CFG);
                Mod.call(now, "setEnabled", false);
                Mod.call(now, "setShowShortbows", true);
                Mod.call(now, "save");
                return null;
            });
        }
    }

    // ---- 1208 accuracy ---------------------------------------------------------------------------------------------

    /** A vanilla projectile shot from {@code start} and ticked by hand: its position after each tick, and the tick it
     *  ended on (removed, or for an arrow it stopped moving). */
    private record Flight(List<Vec3> track, int endTick) { }

    private static java.util.concurrent.CompletableFuture<Flight> fly(net.minecraft.client.Minecraft mc, boolean pearl,
                                                                      Vec3 start, Vec3 dir, double speed) {
        var server = mc.getSingleplayerServer();
        java.util.concurrent.CompletableFuture<Flight> done = new java.util.concurrent.CompletableFuture<>();
        server.execute(() -> {
            try {
                var level = server.overworld();
                var e = (net.minecraft.world.entity.projectile.Projectile) (pearl
                        ? dev.testkit.compat.McEntities.ENDER_PEARL : dev.testkit.compat.McEntities.ARROW)
                        .create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                e.setPos(start.x, start.y, start.z);
                e.shoot(dir.x, dir.y, dir.z, (float) speed, 0f);
                List<Vec3> track = new ArrayList<>();
                track.add(start);
                int end = -1;
                for (int t = 1; t <= 45; t++) {
                    e.tick();
                    Vec3 p = e.position();
                    boolean still = !pearl && p.distanceToSqr(track.get(track.size() - 1)) < 1e-12;
                    if (e.isRemoved() || still) {
                        end = e.isRemoved() ? t : t - 1;
                        if (!e.isRemoved()) {
                            track.remove(track.size() - 1);
                        }
                        track.add(p);
                        break;
                    }
                    track.add(p);
                }
                done.complete(new Flight(track, end));
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done;
    }

    private static Vec3 dirOf(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    /** 1208: the drawn arc is the vanilla flight: arrows and pearls from several angles and charges, point by point. */
    @SuppressWarnings("unchecked")
    static void accuracy(UiCase c) {
        if (!Mod.has("trajectories.TrajectoriesFeature") || !Mod.has("trajectories.Shortbows")) {
            c.skipCase("no trajectories package");
        }
        try {
            scene(c, 0f);
            int[] compared = {0}, landings = {0};
            // Charge to speed: vanilla's own power curve.
            for (int use = 0; use <= 40; use++) {
                float vp = net.minecraft.world.item.BowItem.getPowerForTime(use);
                double want = vp < 0.1f ? 0 : vp * 3.0;
                double got = ((Number) Mod.staticCall(FEATURE, "bowSpeed", use)).doubleValue();
                c.check(Math.abs(got - want) < 1e-6, "bow draw " + use + " ticks: mod speed " + got + ", vanilla " + want);
            }
            double[][] shots = {{30, 0, 3.0, 0}, {30, -25, 3.0, 0}, {75, 20, 3.0, 0}, {120, -45, 1.5, 0},
                    {30, 5, 1.2, 0}, {200, -10, 3.0, 1}, {30, -35, 1.5, 1}, {250, 15, 1.5, 1}, {30, 0, 1.5, 1}};
            for (double[] sh : shots) {
                boolean pearl = sh[3] == 1;
                float yaw = (float) sh[0], pitch = (float) sh[1];
                String tag = (pearl ? "pearl" : "arrow") + " yaw " + yaw + " pitch " + pitch + " speed " + sh[2];
                Object[] res = c.onClient(mc -> {
                    Vec3 start = mc.player.getEyePosition().subtract(0, 0.1, 0);
                    Object sim = Mod.staticCall(FEATURE, "simulate", mc.level, mc.player, start, yaw, pitch, pearl, sh[2], 40);
                    return new Object[]{Mod.call(sim, "points"), Mod.call(sim, "impact"),
                            fly(mc, pearl, start, dirOf(yaw, pitch), sh[2])};
                });
                c.ticks(3);
                List<Vec3> pts = (List<Vec3>) res[0];
                Vec3 impact = (Vec3) res[1];
                Flight f;
                try {
                    f = ((java.util.concurrent.CompletableFuture<Flight>) res[2]).get(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception ex) {
                    throw new AssertionError(tag + ": vanilla projectile run failed: " + ex, ex);
                }
                int free = impact == null ? pts.size() : pts.size() - 1;
                // Hypixel is 1.8: a pearl moves, then drags, then falls. 26.3 vanilla falls, drags, then moves, so its flight
                // is the arc's one tick behind plus the launch step (arc[k] = vanilla[k-1] + launch), exact sideways, and
                // vertically apart by the order of drag and gravity: 0.03 * 0.01 per tick, growing like k^2 (bound below).
                Vec3 launch = dirOf(yaw, pitch).scale(sh[2]);
                for (int k = pearl ? 1 : 0; k < free && k - (pearl ? 1 : 0) < f.track().size() - (pearl ? 1 : 0); k++) {
                    Vec3 ref = pearl ? f.track().get(k - 1).add(launch) : f.track().get(k);
                    double side = Math.hypot(pts.get(k).x - ref.x, pts.get(k).z - ref.z);
                    double up = Math.abs(pts.get(k).y - ref.y);
                    compared[0]++;
                    c.check(side < 0.01 && up < (pearl ? 0.01 + 0.00015 * k * k : 0.01), tag + ": point " + k + " is "
                            + side + " sideways and " + up + " up from vanilla's: arc " + pts.get(k) + " vs " + ref);
                }
                if (impact != null) {
                    landings[0]++;
                    if (!pearl) {
                        c.check(f.endTick() == pts.size() - 1, tag + ": vanilla ended on tick " + f.endTick()
                                + ", the arc's last step is " + (pts.size() - 1));
                        double d = impact.distanceTo(f.track().get(f.track().size() - 1));
                        c.check(d < 0.1, tag + ": landing " + impact + " is " + d + " from vanilla's " + f.track().get(f.track().size() - 1));
                    }
                }
                c.note(tag + ": " + pts.size() + " points, impact " + impact + ", vanilla ended tick " + f.endTick());
            }
            c.check(compared[0] > 100, "only " + compared[0] + " points compared");
            c.check(landings[0] >= 3, "only " + landings[0] + " shots landed, the landing check proves too little");
        } finally {
            restore(c);
        }
    }

    /** 1209: a held Snowball/Egg draws one THROWN arc (pearl flight) only with Thrown Items on; its points match a hand
     *  computed flight; the default arc color follows the menu theme. */
    @SuppressWarnings("unchecked")
    static void thrown(UiCase c) {
        if (!Mod.has("trajectories.TrajectoriesFeature") || !Mod.has("trajectories.Shortbows")) {
            c.skipCase("no trajectories package");
        }
        try {
            if (!Mod.has("trajectories.TrajectoriesConfig")
                    || !Boolean.TRUE.equals(c.onClient(mc -> hasMethod(Mod.cfg(CFG), "isShowThrown")))) {
                c.problem("this jar has no Thrown Items setting");
                return;
            }
            scene(c, -10f);
            hold(c, new ItemStack(Items.SNOWBALL, 16));
            Object cfg = Mod.cfg(CFG);
            c.check(Boolean.FALSE.equals(Mod.call(cfg, "isShowThrown")), "Thrown Items must default OFF");
            enabled(c, true);
            Drawn off = drawn(c);
            c.check(off.arcs == 0 && "NONE".equals(off.kind), "Thrown Items OFF still drew " + off.describe());
            c.onClient(mc -> Mod.call(cfg, "setShowThrown", true));
            Drawn on = drawn(c);
            c.note("snowball: " + on.describe());
            c.check("THROWN".equals(on.kind) && on.arcs == 1, "a held snowball drew " + on.describe());
            List<Vec3> pts = c.onClient(mc -> ((List<List<Vec3>>) Mod.staticCall(FEATURE, "lastArcs")).get(0));
            double yaw = Math.toRadians(-30 - 180.0), pit = Math.toRadians(10);
            double h = -Math.cos(pit);
            Vec3 m = new Vec3(Math.sin(yaw) * h, Math.sin(pit), Math.cos(yaw) * h).scale(1.5);
            Vec3 pos = pts.get(0);
            int checked = 0;
            for (int i = 1; i < pts.size() - 1 && i < 20; i++) {
                pos = pos.add(m);
                m = new Vec3(m.x * 0.99, m.y * 0.99 - 0.03, m.z * 0.99);
                c.check(pos.distanceTo(pts.get(i)) < 0.01, "point " + i + " is " + pts.get(i) + ", hand computed " + pos);
                checked++;
            }
            c.check(checked >= 5, "only " + checked + " points compared");
            hold(c, new ItemStack(Items.EGG, 16));
            Drawn egg = drawn(c);
            c.check("THROWN".equals(egg.kind) && egg.arcs == 1, "a held egg drew " + egg.describe());
            c.onClient(mc -> Mod.call(cfg, "setColor", 0)); // enabled() sets cyan for the pixel cases; 0 is the default
            int themed = c.onClient(mc -> ((Number) Mod.staticCall(CFG, "themeColor")).intValue());
            int eff = c.onClient(mc -> ((Number) Mod.call(cfg, "effectiveColor")).intValue());
            c.check((themed | 0xFF000000) == themed && eff == themed, "default arc color " + Integer.toHexString(eff)
                    + " is not the theme's " + Integer.toHexString(themed));
            c.onClient(mc -> Mod.call(cfg, "setShowThrown", false));
            Drawn gone = drawn(c);
            c.check(gone.arcs == 0, "Thrown Items switched off still drew " + gone.describe());
        } finally {
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setShowThrown", false));
            restore(c);
        }
    }

    private static boolean hasMethod(Object o, String name) {
        for (var m : o.getClass().getMethods()) {
            if (m.getName().equals(name)) return true;
        }
        return false;
    }

    /** 1208: an entity in the path ends the arc at its box (a pig 3 blocks out at eye level). */
    static void entityStop(UiCase c) {
        if (!Mod.has("trajectories.TrajectoriesFeature")) {
            c.skipCase("no trajectories package");
        }
        java.util.UUID[] id = new java.util.UUID[1];
        try {
            scene(c, 0f);
            Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
            Vec3 at = eye.add(dirOf(30f, 0f).scale(8));
            c.onClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    var pig = dev.testkit.compat.McEntities.PIG.create(server.overworld(),
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    pig.setPos(at.x, eye.y - 0.4, at.z);
                    pig.setNoAi(true);
                    dev.testkit.compat.McEntities.setInvulnerable(pig, true);
                    server.overworld().addFreshEntity(pig);
                    id[0] = pig.getUUID();
                });
                return null;
            });
            c.ticks(10);
            Object[] res = c.onClient(mc -> {
                Vec3 start = eye.subtract(0, 0.1, 0);
                Object sim = Mod.staticCall(FEATURE, "simulate", mc.level, mc.player, start, 30f, 0f, false, 3.0, 30);
                return new Object[]{Mod.call(sim, "points"), Mod.call(sim, "impact")};
            });
            List<Vec3> pts = (List<Vec3>) res[0];
            Vec3 impact = (Vec3) res[1];
            c.note("pig at " + at + ", arc " + pts.size() + " points, impact " + impact);
            c.check(impact != null, "an arrow flying through a pig did not stop at it");
            c.check(impact.distanceTo(at) < 1.5, "the arc ended at " + impact + ", not at the pig " + at);
            c.check(pts.size() <= 5, "the arc kept " + pts.size() + " points past the pig");
        } finally {
            c.onClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    var e = id[0] == null ? null : server.overworld().getEntity(id[0]);
                    if (e != null) e.discard();
                });
                return null;
            });
            restore(c);
        }
    }
}
