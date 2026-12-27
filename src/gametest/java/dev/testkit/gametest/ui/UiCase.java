package dev.testkit.gametest.ui;

import com.mojang.blaze3d.platform.Window;
import dev.testkit.compat.McCompat;

import dev.testkit.compat.McKeys;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Coverage;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A client-only case: WP4 runs in singleplayer (or at the title screen) and never starts the test server, so it
 * cannot use {@code hx.Session}. This gives each case what a Session case gets - its own report row and log slice,
 * a screenshot on failure, an entry for {@code -Pfailed}, and {@link Mod#assertHealthy} - and lets the next case run
 * after a failure.
 *
 * <p>Selection is {@link Scenario#skip}: {@code -Psuite=ui} (filter {@code -ui-}) selects every case, and
 * {@code -Pscenario=ui-smoke} only the smoke group.
 */
public final class UiCase {

    /** A case body. */
    @FunctionalInterface
    public interface Body {
        void run(UiCase c) throws Exception;
    }

    private final ClientGameTestContext ctx;
    private final String name;
    private final List<String> problems = new ArrayList<>();

    private UiCase(ClientGameTestContext ctx, String name) {
        this.ctx = ctx;
        this.name = name;
    }

    /** Every name a suite's gate asked about ({@link #selected}). */
    private static final java.util.Set<String> GATED = new java.util.HashSet<>();

    /** Whether the filter asks for a name in any of {@code lists}. Asks about every one, so {@link #run} knows them all. */
    static boolean anySelected(String[]... lists) {
        boolean any = false;
        for (String[] list : lists) {
            for (String n : list) {
                any |= selected(n);
            }
        }
        return any;
    }

    /** Whether {@code name} is selected by the current filter (without starting it). */
    public static boolean selected(String name) {
        GATED.add(name);
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank()) {
            return true;
        }
        for (String part : filter.split(",")) {
            if (!part.isBlank() && name.contains(part.trim())) {
                return true;
            }
        }
        return false;
    }

    /** A Remove-for-2.0 feature's case: a SKIP row on a jar that carries none of them. */
    public static boolean run20(ClientGameTestContext ctx, String name, Body body) {
        if (!dev.testkit.gametest.mod.Mod.removedFor20()) {
            return run(ctx, name, body);
        }
        if (!Scenario.skip(name)) {
            Scenario.skipped(name, "Remove for 2.0: this jar has none of Mining, Foraging, Garden");
        }
        return false;
    }

    /** Run one case. Returns true if it passed (false if it failed or was not selected). */
    public static boolean run(ClientGameTestContext ctx, String name, Body body) {
        if (Scenario.skip(name)) {
            return false;
        }
        SuiteVerdict.expect(name);
        Report.caseStarted(name);
        Coverage.currentCase(name);
        LogTap.install();
        long logMark = LogTap.mark();
        UiCase c = new UiCase(ctx, name);
        long started = System.nanoTime();
        boolean gateWasOn = skyblockOnly();
        try {
            if (!GATED.contains(name)) {
                throw new AssertionError("[" + name + "] is in none of its suite's case arrays: asked for alone it runs nothing");
            }
            Mod.Mark health = Mod.mark();
            Mod.freezePulse();
            if (ctx.computeOnClient(mc -> mc.level != null)) {
                SafeWorld.reviveIfDead(ctx);
                SafeWorld.apply(ctx);
            }
            body.run(c);
            ctx.waitTicks(2);
            boolean died = ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.DeathScreen
                    || (mc.player != null && mc.player.isDeadOrDying()));
            if (died) {
                throw new AssertionError("[" + name + "] the player DIED during the case (death screen up) - the "
                        + "case's world setup is wrong; respawned for the next case");
            }
            c.check(gateWasOn || !skyblockOnly(), "left Skyblock Only on, which switches the mod off for every later case in this client");
            if (!c.problems.isEmpty()) {
                throw new AssertionError("[" + name + "] " + c.problems.size() + " problem(s): "
                        + String.join(" | ", c.problems));
            }
            Mod.assertHealthy(health);
            SuiteVerdict.finished(name);
            String detail = String.format(java.util.Locale.ROOT, "%.1f s", (System.nanoTime() - started) / 1e9);
            Report.caseFinished(name, "PASS", "n/a (singleplayer)", detail, List.of(), LogTap.since(logMark));
            System.out.println("[" + name + "] PASS");
            return true;
        } catch (Skipped s) {
            Scenario.skipped(name, s.getMessage());
            return false;
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError fatal) {
                throw fatal;
            }
            try {
                Path shot = ctx.takeScreenshot(Report.fileName(name));
                Report.screenshot(name, shot);
            } catch (Throwable shotFailed) {
                System.out.println("[" + name + "] no screenshot: " + shotFailed);
            }
            SuiteVerdict.failCase(name, t);
            Report.caseFinished(name, "FAIL", "n/a (singleplayer)", t.getClass().getSimpleName() + ": "
                    + t.getMessage(), List.of(), LogTap.since(logMark));
            return false;
        } finally {
            LogTap.EXPECTED_ERRORS.clear();
            // Never leave a mod screen, a dead player or Skyblock Only on for the next case.
            try {
                if (!gateWasOn && skyblockOnly()) {
                    ctx.runOnClient(mc -> Mod.staticCall(GATE, "setEnabled", false));
                }
                if (ctx.computeOnClient(mc -> mc.level != null)) {
                    SafeWorld.reviveIfDead(ctx);
                }
                ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                // setScreen(null) skips the container screen's onClose, so a creative inventory a case opened left
                // player.containerMenu on its ItemPickerMenu with no screen up - which in play only Escape/E can do,
                // and that also closes the container. The mod reads it as "a menu is open" (LoadoutSwapper.openLoadouts),
                // so 1018-ui-loadout-open-key failed in every full run (2026-10-23). Close it the way the game does.
                ctx.runOnClient(mc -> {
                    if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                        mc.player.closeContainer();
                    }
                });
            } catch (Throwable ignored) {
                // the next case sets its own screen anyway
            }
            Coverage.currentCase("");
        }
    }

    private static final String GATE = "util.SkyblockGate";

    private static boolean skyblockOnly() {
        return Mod.has(GATE) && (Boolean) Mod.staticCall(GATE, "isEnabled");
    }

    public ClientGameTestContext ctx() {
        return ctx;
    }

    public String name() {
        return name;
    }

    /** A line in the case's log and report notes. */
    public void note(String text) {
        Report.note(name, text);
    }

    /**
     * Record a problem without stopping the case: a sweep over 170 tabs should report every broken tab, not the
     * first. The case fails at the end if any were recorded.
     */
    public void problem(String text) {
        problems.add(text);
        System.out.println("[" + name + "] PROBLEM " + text);
    }

    public int problemCount() {
        return problems.size();
    }

    /** Thrown by {@link #skipCase}: the case cannot run here, which is a SKIP row with the reason, never a pass. */
    private static final class Skipped extends RuntimeException {
        Skipped(String why) {
            super(why, null, false, false);
        }
    }

    /**
     * End the case as SKIP: what it needs is missing from this machine or checkout (another jar's earlier run), not
     * broken in the mod. Call it only before the case has checked anything; the reason is the row's detail.
     */
    public void skipCase(String why) {
        throw new Skipped(why);
    }

    /** A cheat-only case on a legit jar: a SKIP row (same as {@link #skipCase}); callers follow it with a return. */
    public void skipLegit(String why) {
        skipCase(why);
    }

    /** Fail now. */
    public void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("[" + name + "] " + message);
        }
    }

    /**
     * A real left click on a widget's middle, after checking the click can land on it: the widget exists, is shown,
     * its middle is in the window and nothing else on the screen takes that point. Fails here, naming what is in the
     * way, instead of a later assertion failing because nothing happened.
     */
    public void clickWidget(Screen s, AbstractWidget w) {
        check(w != null, "no such control on the screen");
        String blocked = onClient(mc -> {
            double x = w.getX() + w.getWidth() / 2.0;
            double y = w.getY() + w.getHeight() / 2.0;
            if (!w.visible || !w.active) {
                return "it is hidden or inactive";
            }
            if (x < 0 || y < 0 || x >= s.width || y >= s.height) {
                return "its middle (" + x + ", " + y + ") is outside the screen";
            }
            Object hit = s.getChildAt(x, y).orElse(null);
            return hit == w ? null : "its middle is taken by " + (hit instanceof AbstractWidget o
                    ? "\"" + o.getMessage().getString() + "\"" : String.valueOf(hit));
        });
        check(blocked == null, "cannot click \"" + onClient(mc -> w.getMessage().getString()) + "\": " + blocked);
        double[] a = onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            Window win = mc.getWindow();
            return new double[]{(w.getX() + w.getWidth() / 2.0) * f * win.getScreenWidth() / (double) win.getGuiScaledWidth(),
                    (w.getY() + w.getHeight() / 2.0) * f * win.getScreenHeight() / (double) win.getGuiScaledHeight()};
        });
        ctx().getInput().setCursorPos(a[0], a[1]);
        ticks(2);
        ctx().getInput().pressMouse(McKeys.mouse(0));
        ticks(3);
    }

    public <T> T onClient(Function<Minecraft, T> fn) {
        return ctx.computeOnClient(fn::apply);
    }

    public void ticks(int n) {
        ctx.waitTicks(n);
    }

    /** One-line description of a throwable, with the deepest cause and the first mod frame. */
    public static String describe(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String where = "";
        for (StackTraceElement e : root.getStackTrace()) {
            if (e.getClassName().startsWith("com.killer560.")) {
                where = " at " + e.getClassName().replace("com.killer560.hub.", "") + "." + e.getMethodName()
                        + "(" + e.getFileName() + ":" + e.getLineNumber() + ")";
                break;
            }
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage() + where;
    }
}
