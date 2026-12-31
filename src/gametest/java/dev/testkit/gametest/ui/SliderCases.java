package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 386: mod-menu sliders are reachable, and no two rows of a tab share space.
 *
 * <p>killer560, 2026-10-05: "for breaker I cannot slide the cooldown bar." Breaker Aura's Cooldown slider was built
 * on exactly the same rectangle as its (since removed) Side Reach slider (BreakerAuraTab's {@code y += 20 ... y -= 20}
 * pair put Side Reach on the row Cooldown then took). ModScreen's content pane draws children in order, so Cooldown was
 * drawn on top, and routes a press to the FIRST child under the cursor, so every press and drag moved Side Reach.
 *
 * <ul>
 *   <li>REAL INPUT (cheat jar): with Breaker Aura on, the real ModScreen on the Breaker Aura tab; the cursor is
 *       moved and the left button held in WINDOW coordinates (Auto Scale's transform in the path). For Cooldown and,
 *       as the control, Reach: drag from the center past the left end (must read its minimum), past the right end
 *       (its maximum), and a plain click a quarter of the way along (about a quarter of the range). The OTHER
 *       slider's value is read after every move (Cooldown while Reach is driven and the reverse), so a press that
 *       lands on the wrong slider is named.</li>
 *   <li>OVERLAP SWEEP (both jars): every section of every tab, as built and with each two-state toggle pressed once
 *       (gated rows appear) - plus, under each, every toggle that flip revealed (nested gates) - checked for any two
 *       content rows whose rectangles intersect.</li>
 *   <li>FILTER PANEL (both jars, {@link FilterPanelCases}): the sim's room Filters panel on each of its three
 *       filters at four window sizes, every scroll position checked for overlaps, unreachable chips and labels under
 *       chips, a row proved to wrap at GUI scale 4, and a real-input click on a chip.</li>
 * </ul>
 */
final class SliderCases {

    private static final String CFG = "dungeonextras.DungeonExtrasConfig";
    private static final String TAB = "Breaker Aura";
    /** The tab the helpers below currently drive; {@link #TAB} unless {@link #echoesSlider} switched it. */
    private static String tab = TAB;
    private static final String SIM_BREAKER = "roomsim.SimBreakerState";
    private static final String DOORS = "witherdoors.WitherDoorsConfig";

    private SliderCases() {
    }

    static void run(UiCase c, Deny deny) throws Exception {
        // Wither Doors' fill rows are there only for a style that fills, its custom color only while that is chosen.
        Object doors = c.onClient(mc -> Mod.has(DOORS + "$Style") ? Mod.cfg(DOORS) : null);
        Object style = doors == null ? null : c.onClient(mc -> Mod.call(doors, "getStyle"));
        boolean custom = doors != null && c.onClient(mc -> (Boolean) Mod.call(doors, "isCustomFillColor"));
        try {
            if (doors != null) {
                c.onClient(mc -> {
                    Mod.call(doors, "setStyle", Mod.enumValue(DOORS + "$Style", "FILLED_OUTLINE"));
                    Mod.call(doors, "setCustomFillColor", true);
                    return null;
                });
            }
            overlaps(c, deny);
        } finally {
            if (doors != null) {
                c.onClient(mc -> {
                    Mod.call(doors, "setStyle", style);
                    Mod.call(doors, "setCustomFillColor", custom);
                    Mod.call(doors, "save");
                    return null;
                });
            }
        }
        echoesSlider(c);
        // The sim's shared room Filters panel (mod sim-filters): chips wrap, never overlap, all reachable.
        FilterPanelCases.run(c);
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Breaker Aura is cheat-only, real-input half skipped");
            return;
        }
        breakerSliders(c);
    }

    /**
     * 1213-ui-aura-delay-slider (cheat jar): Terminal Aura's Delay and Leap Delay Time are sliders with their unit in the
     * label. Values saved in the file load and show unchanged, a drag reads both ends of the old ranges (0-2000 ms,
     * 0.1-5.0 s), and the result is on disk.
     */
    static void auraDelay(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Terminal Aura is cheat-only");
            return;
        }
        String name = "terminalaura.TerminalAuraConfig";
        Object old = Mod.cfg(name);
        boolean oldEnabled = (Boolean) Mod.call(old, "isEnabledRaw");
        boolean oldLeap = (Boolean) Mod.call(old, "isLeapDelayEnabled");
        int oldDelay = (Integer) Mod.call(old, "getDelayMs");
        double oldSeconds = (Double) Mod.call(old, "getLeapDelaySeconds");
        try {
            c.onClient(mc -> {
                Mod.call(old, "setEnabled", true);
                Mod.call(old, "setLeapDelayEnabled", true);
                Mod.call(old, "setDelayMs", 725);
                Mod.call(old, "setLeapDelaySeconds", 1.3);
                Mod.call(old, "save");
                Mod.staticCall(name, "load");
                return null;
            });
            Object cfg = Mod.cfg(name);
            tab = "Terminal Aura";
            Screen s = open(c);
            for (String want : new String[]{"Delay: 725 ms", "Leap Delay Time: 1.3 s"}) {
                slider(c, s, want);
            }
            c.check(value(cfg, "getDelayMs") == 725 && value(cfg, "getLeapDelaySeconds") == 1.3,
                    "opening the tab changed the saved delays");
            drive(c, s, () -> value(cfg, "getDelayMs"), 0, 2000, 50, "Delay:", "Leap Delay Time",
                    () -> value(cfg, "getLeapDelaySeconds"));
            drive(c, s, () -> value(cfg, "getLeapDelaySeconds"), 0.1, 5.0, 0.15, "Leap Delay Time:", "Delay",
                    () -> value(cfg, "getDelayMs"));
            double delay = value(cfg, "getDelayMs");
            double seconds = value(cfg, "getLeapDelaySeconds");
            c.onClient(mc -> Mod.staticCall(name, "load"));
            Object loaded = Mod.cfg(name);
            c.check(value(loaded, "getDelayMs") == delay && value(loaded, "getLeapDelaySeconds") == seconds,
                    "the dragged delays were not saved: " + num(delay) + " / " + num(seconds));
        } finally {
            tab = TAB;
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Object cfg = Mod.cfg(name);
                Mod.call(cfg, "setEnabled", oldEnabled);
                Mod.call(cfg, "setLeapDelayEnabled", oldLeap);
                Mod.call(cfg, "setDelayMs", oldDelay);
                Mod.call(cfg, "setLeapDelaySeconds", oldSeconds);
                Mod.call(cfg, "save");
                return null;
            });
        }
    }

    /**
     * 1230-ui-secretaura-delay50 (cheat jar): every ms slider on the Secret Aura tab ends at 1000 ms and stops only on
     * whole 50 ms steps, wherever the track is clicked; a saved value over 1000 loads as 1000.
     */
    static void secretAuraDelays(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        String aura = "cheatutils.CheatUtilsConfig";
        String trigger = "secrettrigger.SecretTriggerbotConfig";
        String lever = "leveraura.LeverAuraConfig";
        Object[][] rows = {{aura, "AuraCooldownMs", "Click Cooldown:", 50}, {lever, "CooldownMs", "Boss Lever Cooldown:", 50},
                {trigger, "DelayMs", "Delay:", 0}, {trigger, "CooldownMs", "Cooldown:", 0}};
        int[] old = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            old[i] = (int) value(Mod.cfg((String) rows[i][0]), "get" + rows[i][1]);
        }
        boolean auraOn = (Boolean) Mod.call(Mod.cfg(aura), "isSecretAuraEnabled");
        boolean triggerOn = (Boolean) Mod.call(Mod.cfg(trigger), "isEnabled");
        boolean bossOn = (Boolean) Mod.call(Mod.cfg(aura), "isAuraBossLevers");
        try {
            c.onClient(mc -> {
                Mod.call(Mod.cfg(aura), "setSecretAuraEnabled", true);
                Mod.call(Mod.cfg(trigger), "setEnabled", true);
                Mod.call(Mod.cfg(aura), "setAuraBossLevers", true);
                Mod.call(Mod.cfg(aura), "setAuraCooldownMs", 1500);
                return null;
            });
            if (value(Mod.cfg(aura), "getAuraCooldownMs") != 1000) {
                c.problem("a Click Cooldown of 1500 ms reads " + num(value(Mod.cfg(aura), "getAuraCooldownMs")) + ", not 1000");
            }
            tab = "Secret Aura";
            Screen s = open(c);
            for (Object[] r : rows) {
                Object cfg = Mod.cfg((String) r[0]);
                String label = (String) r[2];
                drive(c, s, () -> value(cfg, "get" + r[1]), (Integer) r[3], 1000, 50, label, "none", () -> 0);
                StringBuilder seen = new StringBuilder();
                Set<Integer> stops = new LinkedHashSet<>();
                for (double at : new double[]{0.07, 0.19, 0.33, 0.46, 0.58, 0.71, 0.88}) {
                    double[] b = slider(c, s, label);
                    click(c, s, b[4] + (b[5] - b[4]) * at, b[1] + b[3] / 2);
                    int ms = (int) value(cfg, "get" + r[1]);
                    seen.append(' ').append(ms);
                    stops.add(ms);
                    if (ms % 50 != 0) {
                        c.problem(label + " stopped at " + ms + " ms, which is no 50 ms step");
                    }
                }
                c.note(label + " clicked along its track:" + seen);
                c.check(stops.size() >= 6, label + " barely moved:" + seen);
            }
        } finally {
            tab = TAB;
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                for (int i = 0; i < rows.length; i++) {
                    Mod.call(Mod.cfg((String) rows[i][0]), "set" + rows[i][1], old[i]);
                }
                Mod.call(Mod.cfg(aura), "setSecretAuraEnabled", auraOn);
                Mod.call(Mod.cfg(trigger), "setEnabled", triggerOn);
                Mod.call(Mod.cfg(aura), "setAuraBossLevers", bossOn);
                for (String n : new String[]{aura, trigger, lever}) {
                    Mod.call(Mod.cfg(n), "save");
                }
                return null;
            });
        }
    }

    // ---- real input on Breaker Aura ----------------------------------------------------------------------------

    private static void breakerSliders(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean oldEnabled = (Boolean) Mod.call(cfg, "isBreakerAuraEnabledRaw");
        double oldReach = (Double) Mod.call(cfg, "getBreakerAuraReach");
        int oldCooldown = (Integer) Mod.call(cfg, "getBreakerAuraCooldownTicks");
        double maxReach = ((Number) Mod.field("cheatutils.CheatUtilsConfig", "MEASURED_MAX_REACH")).doubleValue();
        try {
            c.onClient(mc -> {
                Mod.call(cfg, "setBreakerAuraEnabled", true);
                Mod.call(cfg, "setBreakerAuraReach", 3.0);
                Mod.call(cfg, "setBreakerAuraCooldownTicks", 10);
                return null;
            });
            tab = TAB;
            Screen screen = open(c);

            // Control first: Reach, the slider right above.
            int[] reachProblems = {c.problemCount()};
            tab = TAB;
            drive(c, screen, () -> value(cfg, "getBreakerAuraReach"), 1.0, maxReach, 0.15,
                    "Reach:", "Cooldown", () -> value(cfg, "getBreakerAuraCooldownTicks"));
            c.note("Reach (control) " + (c.problemCount() == reachProblems[0] ? "moved across its range" : "FAILED"));

            drive(c, screen, () -> value(cfg, "getBreakerAuraCooldownTicks"), 0, 20, 1.0,
                    "Cooldown:", "Reach", () -> value(cfg, "getBreakerAuraReach"));
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(cfg, "setBreakerAuraEnabled", oldEnabled);
                Mod.call(cfg, "setBreakerAuraReach", oldReach);
                Mod.call(cfg, "setBreakerAuraCooldownTicks", oldCooldown);
                Mod.call(cfg, "save");
                return null;
            });
        }
    }

    /**
     * The Dungeon Sim's "Echoes of the Lost" slider (Sim Settings tab, both jars): dragged past each end it must read
     * 0 and 5, a click a quarter along reads about 1, and a value it was left on survives a screen rebuild. The value
     * is read from the sim's own setting, not from the label.
     */
    private static void echoesSlider(UiCase c) throws Exception {
        int old = c.onClient(mc -> ((Number) Mod.staticCall(SIM_BREAKER, "secretCharges")).intValue());
        try {
            tab = "Sim Settings";
            Screen screen = open(c);
            drive(c, screen, () -> ((Number) c.onClient(mc -> Mod.staticCall(SIM_BREAKER, "secretCharges"))).doubleValue(),
                    0, 5, 0.5, "Echoes of the Lost:", "none", () -> 0);
            c.note("Echoes of the Lost slider moved across 0..5");
        } finally {
            tab = TAB;
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall(SIM_BREAKER, "setSecretCharges", old);
                return null;
            });
        }
    }

    /** Opens the real ModScreen with the target tab's drawer open (Option A menu: its card's drawer). */
    private static Screen open(UiCase c) {
        Screen s = c.onClient(mc -> {
            try {
                ModScreenDriver d = new ModScreenDriver(mc);
                for (Object leaf : d.leaves()) {
                    if (SliderCases.tab.equals(R.get(leaf, "name"))) {
                        d.open(leaf);
                        McCompat.setScreen(mc, d.screen);
                        return d.screen;
                    }
                }
                return null;
            } catch (Throwable t) {
                throw new AssertionError("could not open gui.ModScreen: " + UiCase.describe(t), t);
            }
        });
        c.check(s != null, "no '" + tab + "' tab in the mod menu");
        c.ticks(5);
        return s;
    }

    /** True if {@code tab} is, or contains, the target; {@code chain} gets (folder, section index) pairs. */
    private static boolean find(ModScreenDriver d, Object tab, List<Object[]> chain) {
        if (SliderCases.tab.equals(R.get(tab, "name"))) {
            return true;
        }
        if (!d.isFolder(tab)) {
            return false;
        }
        List<Object> subs = d.subTabs(tab);
        for (int j = 0; j < subs.size(); j++) {
            chain.add(new Object[]{tab, j});
            if (find(d, subs.get(j), chain)) {
                return true;
            }
            chain.remove(chain.size() - 1);
        }
        return false;
    }

    /** The slider whose label starts {@code prefix}, rebuilt and scrolled into the visible band; {x, y, w, h}. */
    private static double[] slider(UiCase c, Screen s, String prefix) {
        double[] box = c.onClient(mc -> {
            try {
                for (int attempt = 0; attempt < 2; attempt++) {
                    R.call0(s, "rebuild");
                    AbstractWidget pane = (AbstractWidget) R.get(s, "contentPane");
                    for (AbstractWidget w : paneChildren(pane)) {
                        if (w instanceof AbstractSliderButton && ModScreenDriver.label(w).startsWith(prefix)) {
                            int top = pane.getY() + 4;
                            int bottom = pane.getY() + pane.getHeight() - 4;
                            if (w.getY() >= top && w.getY() + w.getHeight() <= bottom) {
                                // the drawn track's ends (the Option A menu draws a row: label, track, value)
                                double t0 = w.getX() + 4;
                                double t1 = w.getX() + w.getWidth() - 4;
                                try {
                                    int[] t = (int[]) Mod.call(w, "trackRange");
                                    t0 = t[0];
                                    t1 = t[1];
                                } catch (AssertionError plainSlider) {
                                    // not the mod's slider: vanilla maps the whole width
                                }
                                return new double[]{w.getX(), w.getY(), w.getWidth(), w.getHeight(), t0, t1};
                            }
                            int offset = (Integer) R.getStatic(s.getClass(), "scrollOffset");
                            R.setStatic(s.getClass(), "scrollOffset", offset + (w.getY() - top) - 20);
                            break;
                        }
                    }
                }
                return null;
            } catch (Throwable t) {
                throw new AssertionError(UiCase.describe(t), t);
            }
        });
        if (box == null) {
            c.note(c.onClient(mc -> {
                StringBuilder b = new StringBuilder("screen " + McCompat.screen(mc) + " want " + s + " open " + Mod.call(s, "openFeature") + " category " + R.getStatic(s.getClass(), "selectedTab") + " favorites " + R.get(s, "favouritesSelected") + " pane");
                Object pane = R.get(s, "contentPane");
                if (pane != null) {
                    AbstractWidget p = (AbstractWidget) pane;
                    b.append(" y ").append(p.getY()).append(" h ").append(p.getHeight());
                    for (AbstractWidget w : paneChildren(p)) {
                        b.append(" | ").append(ModScreenDriver.label(w)).append(" @").append(w.getY());
                    }
                }
                return b.toString();
            }));
        }
        c.check(box != null, "no visible slider labeled '" + prefix + "...' on the " + tab + " tab");
        return box;
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> paneChildren(AbstractWidget pane) {
        return pane == null ? List.of() : new ArrayList<>((java.util.Collection<AbstractWidget>) R.get(pane, "children"));
    }

    private static void drive(UiCase c, Screen s, java.util.function.DoubleSupplier read, double min, double max,
                              double tolerance, String prefix, String witness, java.util.function.DoubleSupplier witnessRead) {
        double[] b = slider(c, s, prefix);
        String where = String.format(Locale.ROOT, "%s slider at %.0f,%.0f %.0fx%.0f", prefix, b[0], b[1], b[2], b[3]);
        c.note(where);
        double cx = b[0] + b[2] / 2;
        double cy = b[1] + b[3] / 2;

        double side0 = witnessRead.getAsDouble();
        double v0 = read.getAsDouble();
        drag(c, s, cx, cy, b[0] - 30);
        double vLeft = read.getAsDouble();
        double side1 = witnessRead.getAsDouble();

        b = slider(c, s, prefix);
        drag(c, s, b[0] + b[2] / 2, cy, b[0] + b[2] + 30);
        double vRight = read.getAsDouble();
        double side2 = witnessRead.getAsDouble();

        b = slider(c, s, prefix);
        double quarterX = b[4] + (b[5] - b[4]) * 0.25;
        click(c, s, quarterX, b[1] + b[3] / 2);
        double vQuarter = read.getAsDouble();
        double side3 = witnessRead.getAsDouble();
        double wantQuarter = min + (max - min) * 0.25;

        c.note(String.format(Locale.ROOT, "%s start %s; drag past left -> %s; drag past right -> %s; click at 1/4 -> %s"
                        + " (want ~%s); %s along the way %s, %s, %s, %s", prefix, num(v0), num(vLeft),
                num(vRight), num(vQuarter), num(wantQuarter), witness, num(side0), num(side1), num(side2), num(side3)));
        if (Math.abs(vLeft - min) > 1e-6) {
            c.problem(prefix + " dragged past its left end reads " + num(vLeft) + ", its minimum is " + num(min)
                    + (side1 != side0 ? " - and the drag moved " + witness + " " + num(side0) + " -> " + num(side1) : ""));
        }
        if (Math.abs(vRight - max) > 1e-6) {
            c.problem(prefix + " dragged past its right end reads " + num(vRight) + ", its maximum is " + num(max)
                    + (side2 != side1 ? " - and the drag moved " + witness + " " + num(side1) + " -> " + num(side2) : ""));
        }
        if (Math.abs(vQuarter - wantQuarter) > tolerance) {
            c.problem(prefix + " clicked a quarter along reads " + num(vQuarter) + ", expected about "
                    + num(wantQuarter) + (side3 != side2 ? " - and the click moved " + witness + " " + num(side2)
                    + " -> " + num(side3) : ""));
        }
    }

    private static double value(Object cfg, String getter) {
        return ((Number) Mod.call(cfg, getter)).doubleValue();
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    /** Screen (layout) coordinates -> window coordinates, through the factor the screen was laid out with. */
    private static double[] toWindow(UiCase c, Screen s, double sx, double sy) {
        return c.onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            Window w = mc.getWindow();
            return new double[]{sx * f * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                    sy * f * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
        });
    }

    /** Holds the left button at (sx, sy), moves in 6 steps to (toX, sy) in screen units, releases. */
    private static void drag(UiCase c, Screen s, double sx, double sy, double toX) {
        double[] a = toWindow(c, s, sx, sy);
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ticks(2);
        c.ctx().getInput().holdMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ticks(2);
        for (int i = 1; i <= 6; i++) {
            double[] p = toWindow(c, s, sx + (toX - sx) * i / 6.0, sy);
            c.ctx().getInput().setCursorPos(p[0], p[1]);
            c.ticks(1);
        }
        c.ctx().getInput().releaseMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ticks(3);
    }

    private static void click(UiCase c, Screen s, double sx, double sy) {
        double[] a = toWindow(c, s, sx, sy);
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ticks(2);
        c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ticks(3);
    }

    // ---- 1209-ui-infslider: limit sliders run 1..N with the infinity sign at the right end ---------------------------

    static final String[] INF_CASES = {"1209-ui-infslider"};
    private static final String INF = "\u221E";

    /**
     * Map Cycler's Max Re-rolls (cheat jar) and Hide Players' Distance: dragged past the left end reads 1 (never 0),
     * past the right end reads no limit (Integer.MAX_VALUE in the config) and the label shows the infinity sign; a 0
     * set or loaded from an old file is no limit, never zero re-rolls; a saved n keeps n and a too-large one is clamped.
     */
    static void infSliders(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Map Cycler is cheat-only (Hide Players has no legit build of this slider case)");
            return;
        }
        int none = Integer.MAX_VALUE;
        String mc = "mapcycler.MapCyclerConfig";
        String oh = "objecthider.ObjectHiderConfig";
        for (String[] f : new String[][]{{mc, "maxRerolls", "20"}, {oh, "hidePlayersDistance", "0"}}) {
            boolean map = f[0].equals(mc);
            String getter = map ? "getMaxRerolls" : "getHidePlayersDistance";
            String setter = map ? "setMaxRerolls" : "setHidePlayersDistance";
            int cap = map ? 100 : 128;
            Object cfg = Mod.cfg(f[0]);
            int old = (Integer) c.onClient(m -> Mod.call(cfg, getter));
            boolean oldHide = !map && (Boolean) c.onClient(m -> Mod.call(cfg, "getHidePlayersRaw"));
            boolean oldOn = map && (Boolean) c.onClient(m -> Mod.call(cfg, "isEnabledRaw"));
            try {
                c.onClient(m -> {
                    Mod.call(cfg, setter, 0);
                    return null;
                });
                int zero = c.onClient(m -> (Integer) Mod.call(cfg, getter));
                c.check(zero == none, f[1] + ": a set 0 reads " + zero + ", want no limit");
                // old saved files: 0 -> no limit, n -> n, over the cap -> the cap
                java.nio.file.Path file = (java.nio.file.Path) Mod.field(f[0], "CONFIG_PATH");
                String keep = java.nio.file.Files.exists(file) ? java.nio.file.Files.readString(file) : null;
                try {
                    for (int[] t : new int[][]{{0, none}, {7, 7}, {cap + 400, cap}, {none, none}}) {
                        c.onClient(m -> {
                            try {
                                java.nio.file.Files.createDirectories(file.getParent());
                                java.nio.file.Files.writeString(file, "{\"" + f[1] + "\":" + t[0] + "}");
                            } catch (java.io.IOException e) {
                                throw new java.io.UncheckedIOException(e);
                            }
                            Mod.staticCall(f[0], "load");
                            return null;
                        });
                        int got = c.onClient(m -> (Integer) Mod.call(Mod.cfg(f[0]), getter));
                        c.check(got == t[1], f[1] + ": a saved " + t[0] + " loads as " + got + ", want " + t[1]);
                    }
                } finally {
                    if (keep == null) {
                        java.nio.file.Files.deleteIfExists(file);
                    } else {
                        java.nio.file.Files.writeString(file, keep);
                    }
                    c.onClient(m -> {
                        Mod.staticCall(f[0], "load");
                        return null;
                    });
                }
                Object cfg2 = Mod.cfg(f[0]);
                c.onClient(m -> {
                    Mod.call(cfg2, setter, 7);
                    if (!map) {
                        Mod.call(cfg2, "setHidePlayers", true);
                        Mod.call(cfg2, "setObjectHiderEnabled", true);
                    } else {
                        Mod.call(cfg2, "setEnabled", true);
                    }
                    return null;
                });
                tab = map ? "Map Cycler" : "Hide Players";
                String prefix = map ? "Max Re-rolls" : "Distance";
                Screen screen = open(c);
                double[] b = slider(c, screen, prefix);
                drag(c, screen, b[0] + b[2] / 2, b[1] + b[3] / 2, b[0] - 30);
                int left = c.onClient(m -> (Integer) Mod.call(Mod.cfg(f[0]), getter));
                c.check(left == 1, prefix + " dragged past its left end reads " + left + ", want 1");
                b = slider(c, screen, prefix);
                drag(c, screen, b[0] + b[2] / 2, b[1] + b[3] / 2, b[0] + b[2] + 30);
                int right = c.onClient(m -> (Integer) Mod.call(Mod.cfg(f[0]), getter));
                c.check(right == none, prefix + " dragged past its right end reads " + right + ", want no limit");
                String shown = c.onClient(m -> {
                    for (AbstractWidget w : paneChildren((AbstractWidget) R.get(screen, "contentPane"))) {
                        if (w instanceof AbstractSliderButton && ModScreenDriver.label(w).startsWith(prefix)) {
                            return ModScreenDriver.label(w);
                        }
                    }
                    return "";
                });
                c.check(shown.contains(INF), prefix + " at its right end reads '" + shown + "', want the infinity sign");
                c.note(prefix + ": left end 1, right end '" + shown + "', file 0 loads as no limit");
            } finally {
                c.onClient(m -> {
                    McCompat.setScreen(m, null);
                    Object now = Mod.cfg(f[0]);
                    Mod.call(now, setter, old);
                    if (!map) {
                        Mod.call(now, "setHidePlayers", oldHide);
                    } else {
                        Mod.call(now, "setEnabled", oldOn);
                    }
                    Mod.call(now, "save");
                    return null;
                });
                tab = TAB;
            }
        }
    }

    // ---- overlap sweep ---------------------------------------------------------------------------------------------

    private static void overlaps(UiCase c, Deny deny) {
        int topCount = c.onClient(mc -> {
            try {
                return new ModScreenDriver(mc).topTabs().size();
            } catch (Throwable t) {
                return -1;
            }
        });
        c.check(topCount > 0, "could not open gui.ModScreen");
        Set<String> found = new LinkedHashSet<>();
        int[] n = new int[2]; // layouts checked, toggles pressed
        for (int i = 0; i < topCount; i++) {
            int top = i;
            c.onClient(mc -> {
                ModScreenDriver d;
                try {
                    d = new ModScreenDriver(mc);
                } catch (Throwable t) {
                    c.problem("could not open gui.ModScreen: " + UiCase.describe(t));
                    return null;
                }
                Object topTab = d.topTabs().get(top);
                int sections = d.isFolder(topTab) ? d.subTabs(topTab).size() : 1;
                for (int j = 0; j < sections; j++) {
                    String where = (String) R.get(topTab, "name");
                    try {
                        d.select(top);
                        if (d.isFolder(topTab)) {
                            d.expanded(topTab).add(j);
                            Object sub = d.subTabs(topTab).get(j);
                            d.expandAll(sub);
                            where += " > " + R.get(sub, "name");
                        }
                        d.rebuild();
                        sweepSection(d, where, deny, found, n);
                    } catch (Throwable t) {
                        c.problem("'" + where + "': " + UiCase.describe(t));
                    }
                }
                d.select(0);
                return null;
            });
        }
        c.note("overlap sweep: " + n[0] + " layouts checked (" + n[1] + " with one toggle flipped), "
                + found.size() + " overlapping pair(s)");
        for (String f : found) {
            c.problem("overlapping rows: " + f);
        }
        c.check(n[0] > 100, "only " + n[0] + " layouts checked - the sweep did not reach the menu");
        // Health and Mana Bars (mod bars-tab, 2026-10-07): its rows sit behind Stat Bars and behind each bar's own
        // toggle, so they exist only in the flipped layouts - require the sweep to have laid them out. Classic
        // Display's rows are behind a section header the sweep does not open; 393-ui-stat-bars checks those.
        // Mod hud-editor-bars renamed "Hide Hypixel Stat Text" to "Hypixel Stat Text" (under Hide) and added the Vitality
        // and XP readouts plus Hide Vanilla XP Bar (behind an XP readout).
        boolean hudEditorBars = SEEN.stream().anyMatch(x -> x.contains("Health and Mana Bars|Vitality Bar:"));
        if (hudEditorBars || SEEN.stream().anyMatch(x -> x.contains("Health and Mana Bars|Hide Hypixel Stat Text:"))) {
            List<String> missed = new ArrayList<>();
            // Since the 2026-10-12 simplification each color row is "<Bar> Color" in Advanced's color grid, and the
            // second "Hide Vanilla XP Bar" row is gone (Hide's "XP Bar And Level" is the setting).
            List<String> wants = new ArrayList<>(List.of("Stat Bars:", "Health Bar:", "Health Text:", "Health Color",
                    "Bar Width:", "Bar Height:", "Show Value:", "Background:", "Absorption Color:", "Hearts:",
                    "Unhide Hearts In Rift:", "Health:", "XP Bar And Level:", "Text Shadow:"));
            if (hudEditorBars) {
                wants.addAll(List.of("Vitality Bar:", "XP Bar:", "Vitality Text:", "XP Text:", "Hypixel Stat Text:",
                        "XP Bar And Level:"));
            }
            for (String want : wants) {
                if (SEEN.stream().noneMatch(x -> x.contains("Health and Mana Bars|" + want))) {
                    missed.add(want);
                }
            }
            c.note("swept Health and Mana Bars rows; never laid out: " + missed);
            if (!missed.isEmpty()) {
                c.problem("the sweep never laid out these Health and Mana Bars rows: " + missed);
            }
        } else {
            c.note("Health and Mana Bars: old layout (before mod bars-tab), its rows are not required");
        }
        if (Mod.isCheat()) {
            // Auto Routes' Breaker Block Display / Style (mod ar-db-edit): the sweep must actually have laid them out,
            // or "0 overlapping" says nothing about them.
            // Auto Anvil's side-by-side Min/Max Delay (mod auto-anvil), behind its OFF master switch.
            for (String want : new String[]{"Auto Routes|Breaker Block Display:", "Auto Routes|Breaker Block Style:",
                    "Auto Anvil|Min Delay:", "Auto Anvil|Max Delay:"}) {
                String[] p = want.split("\\|");
                List<String> where = SEEN.stream().filter(x -> x.contains("|" + p[1])).map(x -> x.substring(0, x.indexOf('|')))
                        .distinct().toList();
                boolean seen = where.stream().anyMatch(x -> x.contains(p[0]));
                c.note("swept " + p[1] + " on " + p[0] + ": " + seen + " (laid out in " + where + ")");
                c.check(seen, "the sweep never laid out '" + p[1] + "' on the " + p[0] + " tab");
            }
        }
        if (Mod.has("gui.DragListWidget")) {
            // Custom Scoreboard's list editor (mod scoreboard-editor), both jars: behind the tab's OFF master switch,
            // on the Lines page it opens on. 401-ui-scoreboard-editor checks the dropdown and the per-line options.
            // Since mod gui-hud (2026-10-11) the tab is only the switch and Open Visual Editor; 716-720 test the editor.
            boolean boardEditor = Mod.has("util.PingTracker");
            String[] wants = boardEditor ? new String[]{"Custom Scoreboard|Open Visual Editor"}
                    : new String[]{"Custom Scoreboard|Scoreboard Lines", "Custom Scoreboard|Add Line:",
                    "Custom Scoreboard|Reset Order", "Custom Scoreboard|Open Visual Editor"};
            for (String want : wants) {
                String[] p = want.split("\\|");
                boolean seen = SEEN.stream().anyMatch(x -> x.contains(p[0] + "|" + p[1]));
                c.note("swept " + p[1] + " on " + p[0] + ": " + seen);
                c.check(seen, "the sweep never laid out '" + p[1] + "' on the " + p[0] + " tab");
            }
        }
        // Quiver Display's color and Low Arrow Alert, Spring Boots' box color and style (mod gui-hud, 2026-10-11),
        // both jars, behind their tabs' OFF switches. Own block for merges; 721-724 test what they do.
        if (Mod.has("util.PingTracker")) {
            for (String want : new String[]{"Quiver Display|Quiver Text Color", "Quiver Display|Low Arrow Alert:",
                    "Quiver Display|Low Arrow Threshold:", "Spring Boots|Height Box Color", "Spring Boots|Height Box Style:"}) {
                String[] p = want.split("\\|");
                boolean seen = SEEN.stream().anyMatch(x -> x.contains(p[0] + "|" + p[1]));
                c.note("swept " + p[1] + " on " + p[0] + ": " + seen);
                c.check(seen, "the sweep never laid out '" + p[1] + "' on the " + p[0] + " tab");
            }
        }
        if (Mod.has("witherdoors.WitherDoorsConfig$Style")) {
            // Wither Doors' fill rows (mod door-fill), both jars: they sit behind the tab's master switch (style: see run).
            for (String want : new String[]{"Wither Doors|Style:", "Wither Doors|Fill Opacity:",
                    "Wither Doors|Fill Color:", "Wither Doors|Custom Fill Color:"}) {
                String[] p = want.split("\\|");
                List<String> where = SEEN.stream().filter(x -> x.contains("|" + p[1])).map(x -> x.substring(0, x.indexOf('|')))
                        .distinct().toList();
                boolean seen = where.stream().anyMatch(x -> x.contains(p[0]));
                c.note("swept " + p[1] + " on " + p[0] + ": " + seen);
                c.check(seen, "the sweep never laid out '" + p[1] + "' on the " + p[0] + " tab");
            }
        }
        // Wither Doors' Fairy Door rows (mod fairy-door, 2026-10-07), each with its "wither doors/..." tooltip. Cheat jar only
        // at first; both builds since 2026-10-15 (WitherDoorsTab, docs/FEATURES.md "Fairy Door (both builds, on by default)").
        // Own block for merges; 531-538 test what the option draws.
        if (Mod.has("witherdoors.FairyDoor")) {
            for (String want : new String[]{"Fairy Door:", "Fairy Door Color"}) {
                boolean seen = SEEN.stream().filter(x -> x.contains("|" + want))
                        .anyMatch(x -> x.substring(0, x.indexOf('|')).contains("Wither Doors"));
                c.note("swept " + want + " on Wither Doors: " + seen + " (" + (Mod.isCheat() ? "cheat" : "legit") + " jar)");
                c.check(seen, "the sweep never laid out '" + want + "' on the Wither Doors tab ("
                        + (Mod.isCheat() ? "cheat" : "legit") + " jar)");
                Object tip = Mod.staticCall("gui.SettingTooltips", "describe", "Wither Doors", want);
                c.check(tip != null && !tip.toString().isBlank(), "no wither doors/ tooltip for '" + want + "'");
            }
        }
        boolean hasHeads = false;
        for (java.lang.reflect.Method m : Mod.cfg("livemap.LiveMapConfig").getClass().getMethods()) {
            hasHeads |= m.getName().equals("setPlayerHeads");
        }
        if (hasHeads) {
            // The Dungeon Map's Player Heads row (mod map-heads, both jars), behind the map's master switch.
            List<String> where = SEEN.stream().filter(x -> x.contains("|Player Heads:"))
                    .map(x -> x.substring(0, x.indexOf('|'))).distinct().toList();
            // The sweep names a section by its top-level path; since mod menu-layout (2026-10-07) the Dungeon Map is
            // its own Dungeon > Dungeon Map section again (the Map, Leap & Party folder it sat in for a day is gone).
            boolean seen = where.stream().anyMatch(x -> x.contains("Dungeon Map"));
            c.note("swept Player Heads on Dungeon Map: " + seen + " (laid out in " + where + ")");
            c.check(seen, "the sweep never laid out 'Player Heads:' on the Dungeon Map tab");
        }
    }

    /** "where|label" of every widget the sweep laid out. */
    private static final Set<String> SEEN = new LinkedHashSet<>();

    private static void sweepSection(ModScreenDriver d, String where, Deny deny, Set<String> found, int[] n)
            throws Throwable {
        check(d, where, "", found);
        n[0]++;
        List<String> seen = new ArrayList<>();
        for (int guard = 0; guard < 200; guard++) {
            AbstractWidget target = null;
            for (AbstractWidget w : d.content()) {
                String l = ModScreenDriver.label(w);
                var m = TabSweep.TOGGLE.matcher(l);
                if (d.isSettingsButton(w) && m.matches() && !seen.contains(m.group(1))) {
                    target = w;
                    break;
                }
            }
            if (target == null) {
                return;
            }
            String label = ModScreenDriver.label(target);
            var m = TabSweep.TOGGLE.matcher(label);
            m.matches();
            String name = m.group(1);
            seen.add(name);
            if (deny.button(label) != null) {
                continue;
            }
            List<String> before = toggleNames(d);
            ModScreenDriver.press(target);
            d.rebuild();
            String state = " (with " + name + " flipped from " + m.group(2) + ")";
            check(d, where, state, found);
            n[0]++;
            n[1]++;
            openCheckClose(d, where, state, deny, found, n);
            // One level deeper: a toggle the first flip revealed (Breaker Aura ON shows Auto Swap, whose own rows
            // only exist with it ON too) is flipped as well, so a nested gate's rows are checked.
            for (String inner : toggleNames(d)) {
                if (before.contains(inner)) {
                    continue;
                }
                AbstractWidget w = toggle(d, inner);
                if (w == null || deny.button(ModScreenDriver.label(w)) != null) {
                    continue;
                }
                ModScreenDriver.press(w);
                d.rebuild();
                check(d, where, state + " and " + inner + " flipped", found);
                n[0]++;
                openCheckClose(d, where, state + " and " + inner + " flipped", deny, found, n);
                AbstractWidget back = toggle(d, inner);
                ModScreenDriver.press(back != null ? back : w);
                d.rebuild();
            }
            AbstractWidget again = toggle(d, name);
            ModScreenDriver.press(again != null ? again : target);
            d.rebuild();
        }
    }


    /** Opens every closed "▶" section in the current layout, checks it, and shuts them again (their saved flags kept). */
    private static void openCheckClose(ModScreenDriver d, String where, String state, Deny deny, Set<String> found,
                                       int[] n) throws Throwable {
        // A section the flip revealed behind a closed "▶" header (Health and Mana Bars' Advanced since the
        // 2026-10-12 simplification) is opened, checked, and shut again so its saved open flag is left as it was.
        List<String> openedHere = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            AbstractWidget header = null;
            for (AbstractWidget w : d.content()) {
                String l = ModScreenDriver.label(w);
                if (d.isSettingsButton(w) && l.startsWith(ModScreenDriver.CLOSED) && !openedHere.contains(l.substring(2))
                        && deny.button(l) == null) {
                    header = w;
                    break;
                }
            }
            if (header == null) {
                break;
            }
            openedHere.add(ModScreenDriver.label(header).substring(2));
            ModScreenDriver.press(header);
            d.rebuild();
        }
        if (!openedHere.isEmpty()) {
            check(d, where, state + " and " + openedHere + " opened", found);
            n[0]++;
            for (String title : openedHere) {
                for (AbstractWidget w : d.content()) {
                    if (d.isSettingsButton(w) && ModScreenDriver.label(w).equals(ModScreenDriver.OPEN + title)) {
                        ModScreenDriver.press(w);
                        d.rebuild();
                        break;
                    }
                }
            }
        }
    }

    private static List<String> toggleNames(ModScreenDriver d) {
        List<String> out = new ArrayList<>();
        for (AbstractWidget w : d.content()) {
            var m = TabSweep.TOGGLE.matcher(ModScreenDriver.label(w));
            if (d.isSettingsButton(w) && m.matches()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static AbstractWidget toggle(ModScreenDriver d, String name) {
        for (AbstractWidget w : d.content()) {
            var m = TabSweep.TOGGLE.matcher(ModScreenDriver.label(w));
            if (d.isSettingsButton(w) && m.matches() && m.group(1).equals(name)) {
                return w;
            }
        }
        return null;
    }

    /** Every pair of visible content rows whose rectangles intersect (positive area). */
    private static void check(ModScreenDriver d, String where, String state, Set<String> found) {
        List<AbstractWidget> ws = d.content();
        for (AbstractWidget w : ws) {
            SEEN.add(where + "|" + ModScreenDriver.label(w));
        }
        for (int a = 0; a < ws.size(); a++) {
            AbstractWidget p = ws.get(a);
            if (!p.visible || p.getWidth() <= 0 || p.getHeight() <= 0) {
                continue;
            }
            for (int b = a + 1; b < ws.size(); b++) {
                AbstractWidget q = ws.get(b);
                if (!q.visible || q.getWidth() <= 0 || q.getHeight() <= 0) {
                    continue;
                }
                boolean hit = p.getX() < q.getX() + q.getWidth() && q.getX() < p.getX() + p.getWidth()
                        && p.getY() < q.getY() + q.getHeight() && q.getY() < p.getY() + p.getHeight();
                // A gui.PaintedPanel is a painted card that never takes a click, with its buttons placed ON it (mod
                // 438b4c60, the Profiles page: "Add it BEFORE the widgets that sit on it"). A widget wholly inside a
                // card is the design; one sticking out of it, or two cards crossing, is still an overlap.
                if (hit && (backdropHolds(p, q) || backdropHolds(q, p))) {
                    hit = false;
                }
                if (hit) {
                    String pair = "'" + where + "': '" + stripValue(ModScreenDriver.label(p)) + "' and '"
                            + stripValue(ModScreenDriver.label(q)) + "'";
                    boolean known = false;
                    for (String f : found) {
                        known |= f.startsWith(pair);
                    }
                    if (!known) {
                        found.add(pair + " at " + box(p) + " / " + box(q) + state);
                    }
                }
            }
        }
    }

    /** True when {@code card} is a gui.PaintedPanel backdrop and {@code w} (not itself one) lies entirely inside it. */
    private static boolean backdropHolds(AbstractWidget card, AbstractWidget w) {
        if (!card.getClass().getSimpleName().equals("PaintedPanel") || w.getClass().getSimpleName().equals("PaintedPanel")) {
            return false;
        }
        return w.getX() >= card.getX() && w.getY() >= card.getY()
                && w.getX() + w.getWidth() <= card.getX() + card.getWidth()
                && w.getY() + w.getHeight() <= card.getY() + card.getHeight();
    }

    /** "Cooldown: 7 ticks" -> "Cooldown", so a pair is reported once however the values moved. */
    private static String stripValue(String label) {
        int colon = label.indexOf(':');
        return colon > 0 ? label.substring(0, colon) : label;
    }

    private static String box(AbstractWidget w) {
        return "[" + w.getX() + "," + w.getY() + " " + w.getWidth() + "x" + w.getHeight() + "]";
    }
}
