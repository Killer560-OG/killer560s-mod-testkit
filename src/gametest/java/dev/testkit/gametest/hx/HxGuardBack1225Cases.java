package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch guard-reset-1225: a tick handler FeatureGuard switched off after three errors stayed off until a restart. Now its
 * card's switch brings it back (any card's, for a handler of core or of a module without a card), and a new world does once a
 * session. The errors are planted through FeatureGuard's own report of a throw; the Speed Meter's reading while he walks says
 * whether its handler really runs.
 */
final class HxGuardBack1225Cases {

    private static final String GUARD = "util.FeatureGuard";
    private static final String METER_CLASS = "speedmeter.SpeedMeterFeature";
    private static final String METER = "SpeedMeterFeature.tick";
    private static final String METER_CONFIG = "speedmeter.SpeedMeterConfig";
    /** Every handler these cases switch off. */
    private static final List<String> CUT = List.of(METER, "LeverAuraFeature.tick", "SkyblockGate", "SecretTriggerbotFeature.tick",
            "BazaarFeature.tick");

    private HxGuardBack1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-guard-card-switch", HxGuardBack1225Cases::cardSwitch);
        s.test("1225-hx-guard-new-world", HxGuardBack1225Cases::newWorld);
    }

    private static void cardSwitch(Session c) {
        hub(c);
        try (Settings set = new Settings(c).with(METER_CONFIG, "Enabled", true)) {
            double works = walk(c);
            c.check(works > 3, "the Speed Meter reads " + works + " while he walks, before anything failed");
            fail(c, METER);
            double cut = walk(c);
            c.check(cut < 0.5, "a handler that was switched off still read " + cut);

            // Another card's switch wakes the handlers no card stands for, not the meter's.
            fail(c, "LeverAuraFeature.tick"); // module lib-auto, no card
            fail(c, "SkyblockGate"); // core
            flip(c, "CrosshairTab");
            flip(c, "CrosshairTab");
            boolean library = !off("LeverAuraFeature.tick");
            boolean core = !off("SkyblockGate");
            c.check(off(METER), "another card's switch brought the Speed Meter back");

            flip(c, "SpeedMeterTab");
            c.ctx().waitTicks(2);
            boolean cleared = !(Boolean) Mod.field(METER_CLASS, "havePrev");
            flip(c, "SpeedMeterTab");
            c.check(!off(METER), "the card's switch, off and on, did not bring the Speed Meter back");
            double back = walk(c);
            c.note(String.format(Locale.ROOT, "walking read %.2f b/s, %.2f switched off, %.2f after its card's switch", works, cut, back));
            c.check(back > 3, "the Speed Meter read " + back + " after its card's switch");
            c.check(cleared, "the handler did not get its switched-off tick");
            c.check(library && core, "a card's switch left a handler without a card off: library back " + library + ", core back " + core);

            drawerRow(c);
            if (Mod.isCheat()) {
                fail(c, "SecretTriggerbotFeature.tick");
                run(c, () -> Mod.staticCall("gui.ModuleKeybinds", "press", "SecretTriggerbotTab"));
                run(c, () -> Mod.staticCall("gui.ModuleKeybinds", "press", "SecretTriggerbotTab"));
                c.check(!off("SecretTriggerbotFeature.tick"), "the folded toggle key did not bring the Secret Triggerbot back");
            }
        } finally {
            heal(c);
        }
    }

    /** A section's own switch clicked in the open drawer (the Flipper card's Bazaar Advisor). */
    private static void drawerRow(Session c) {
        try (Settings set = new Settings(c).field("fliphub.FlipHubConfig", "enabled", true)) {
            fail(c, "BazaarFeature.tick");
            c.ctx().runOnClient(mc -> {
                Screen s = (Screen) Mod.staticCall("gui.ModScreen", "atTab", null, "Items");
                McCompat.setScreen(mc, s);
                Mod.call(s, "openFeature", leaf("FlipperTab"));
            });
            c.ctx().waitTicks(5);
            for (int i = 0; i < 2; i++) {
                c.ctx().runOnClient(HxGuardBack1225Cases::clickAdvisor);
                c.ctx().waitTicks(2);
            }
            c.check(!off("BazaarFeature.tick"), "a section's switch clicked in the drawer did not bring its module's handler back");
        } finally {
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        }
    }

    private static void clickAdvisor(Minecraft mc) {
        ContainerEventHandler pane = (ContainerEventHandler) Mod.field((Object) McCompat.screen(mc), "contentPane");
        for (GuiEventListener e : pane.children()) {
            if (e instanceof AbstractWidget w && w.getMessage().getString().startsWith("Bazaar Advisor:")) {
                String before = w.getMessage().getString();
                w.mouseClicked(new MouseButtonEvent(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0,
                        new MouseButtonInfo(McKeys.mouse(0), 0)), false);
                System.out.println("[1225-hx-guard] clicked \"" + before + "\"");
                return;
            }
        }
        throw new AssertionError("no Bazaar Advisor switch in the Flipper drawer: "
                + pane.children().stream().map(w -> w instanceof AbstractWidget a ? a.getMessage().getString() : "").toList());
    }

    private static void newWorld(Session c) {
        hub(c);
        try (Settings set = new Settings(c).with(METER_CONFIG, "Enabled", true)) {
            double works = walk(c);
            c.check(works > 3, "the Speed Meter reads " + works + " while he walks, before anything failed");
            fail(c, METER);
            double cut = walk(c);
            c.check(cut < 0.5, "a handler that was switched off still read " + cut + " in the same world");
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.check(!off(METER), "a new world did not bring the Speed Meter back");
            double back = walk(c);
            c.check(back > 3, "the Speed Meter read " + back + " in the new world");
            // It fails there as well: the next new world leaves it off, its card's switch does not.
            fail(c, METER);
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            double again = walk(c);
            c.note(String.format(Locale.ROOT, "walking read %.2f b/s, %.2f switched off, %.2f in a new world, %.2f after failing there and changing worlds again",
                    works, cut, back, again));
            c.check(off(METER) && again < 0.5, "a second new world brought it back again: it read " + again);
            flip(c, "SpeedMeterTab");
            flip(c, "SpeedMeterTab");
            c.check(walk(c) > 3, "its card's switch did not bring it back after the one new world was used up");
        } finally {
            heal(c);
            hub(c);
        }
    }

    /** Nothing a case switched off stays off for the next one, also where the case failed or the jar never brings it back. */
    private static void heal(Session c) {
        run(c, () -> CUT.forEach(name -> Mod.staticCall(GUARD, "reset", name)));
    }

    /** Three errors of {@code name}, reported as its wrapper does, each logged as an ERROR the case expects. */
    private static void fail(Session c, String name) {
        LogTap.EXPECTED_ERRORS.add("[" + name + "]");
        run(c, () -> {
            for (int i = 0; i < 3; i++) {
                Mod.staticCall(GUARD, "failed", name, new IllegalStateException("from the test"));
            }
        });
        c.check(off(name), name + " is still on after three errors");
    }

    private static boolean off(String name) {
        return Mod.guardDisabled().contains(name);
    }

    /** Presses a card's switch as a click on the card does. */
    private static void flip(Session c, String tab) {
        run(c, () -> Mod.staticCall("gui.FeatureCards", "toggle", leaf(tab), (Runnable) () -> { }));
    }

    private static Object leaf(String tab) {
        return ((List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")).stream()
                .filter(t -> t.getClass().getSimpleName().equals(tab)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + tab + " card"));
    }

    /** Walks a little forward and back, then stands: the fastest speed the meter showed. He must really have moved. */
    private static double walk(Session c) {
        // In a new world he does not tick until its chunks are in: a key held then moves him less than the ticks say.
        c.waitUntil("he stands with no screen open",
                mc -> mc.player != null && mc.player.onGround() && McCompat.screen(mc) == null, 200);
        c.ctx().waitTicks(40); // GrimAC has settled after a world change
        double x = c.onClient(mc -> mc.player.getX());
        double z = c.onClient(mc -> mc.player.getZ());
        double top = 0;
        double moved = 0;
        for (boolean forward : new boolean[] {true, false}) {
            c.ctx().getInput().holdKey(o -> forward ? o.keyUp : o.keyDown);
            for (int i = 0; i < 8; i++) {
                c.ctx().waitTick();
                top = Math.max(top, c.onClient(mc -> (Double) Mod.staticCall(METER_CLASS, "speed")));
                moved = Math.max(moved, c.onClient(mc -> Math.hypot(mc.player.getX() - x, mc.player.getZ() - z)));
            }
            c.ctx().getInput().releaseKey(o -> forward ? o.keyUp : o.keyDown);
            c.ctx().waitTicks(15); // to a stand, so a meter that is cut off here holds a zero
        }
        c.check(moved > 0.8, "he did not walk (" + moved + " blocks): the reading proves nothing");
        return top;
    }
}
