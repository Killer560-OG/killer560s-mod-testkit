package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 394-ui-hud-boxes: every HUD element's editor box ({@code width() x height()} at its drawn scale) against what the
 * element actually draws (killer560, 2026-10-07: "those split timers the box is way too large for how big they
 * actually are for the editor portion").
 *
 * <p>With the real {@code HudEditorScreen} as the current screen (so every element draws its editor preview), each
 * registered element's {@code render(g, 0, 0)} is extracted under a translate to (40, 40) and a scale of 2 into a
 * throwaway {@link GuiRenderState}. The drawn bounds are the union of every recorded fill (fully transparent ones
 * skipped), item, and text run (its advance box - see {@link dev.testkit.gametest.TextRuns#box}), read from the render state rather than a
 * screenshot so that 50-odd elements cost one extract each and no world pixels can leak in. The box is (40, 40) plus
 * {@code round(width() * 2) x round(height() * 2)}. Every side's gap is printed in element units.
 *
 * <p>Fails, for each element the editor lists (setting on), when the box is more than {@link #SLACK} units larger
 * than the drawn content on any side, or the content spills more than {@link #SPILL} unit past it. Split Timers,
 * the Secrets HUD and Mask Invincibility Timers (his three) are switched on for the run and must draw something, so
 * the check on them is never vacuous. An element that draws nothing is listed, not judged.
 *
 * <p>Every Health and Mana Bars readout is switched on too (mod hud-editor-bars added Vitality and XP bars and texts),
 * and the four new ones are required to draw when the jar has them.
 */
final class HudBoxCases {

    /** Element units of empty box allowed on any side. */
    static final int SLACK = 3;
    /** Element units the drawing may run past the box (a text shadow is one). */
    static final int SPILL = 1;
    private static final float SCALE = 2f;
    /**
     * Elements that draw CENTERED in their box, so the box's center is where they are anchored and a box that hugged
     * the text would move the text whenever it changed length (and move every saved one when it shrank): Room Alerts
     * center "<room> Cleared!" across the box's width, the blood camp popup centers "KILL"/"Kill in 1.2s" on the
     * box's middle. Judged on the axes that are not centered only.
     */
    static final java.util.Map<String, String> CENTRED = java.util.Map.of(
            "room_alerts", "x", "blood_camp_kill", "xy");
    private static final int X0 = 40;
    private static final int Y0 = 40;

    private HudBoxCases() {
    }

    record Measured(String id, boolean listed, int w, int h, int[] drawn) {
    }

    /**
     * Settings switched on for the run (and put back after), so as many elements as possible draw their editor
     * preview and are judged: {config class, bean property, value}. Split Timers gets his three total lines (the
     * screenshot's Total / No Lag / Lag); the mask timers' location gates are opened because the old jar obeyed
     * them even in the editor. Automation (AP3, Auto Clear, Autopilot) is NOT switched on - their previews draw
     * with the setting off anyway.
     */
    private static final Object[][] SWITCH_ON = {
            {"splittimers.SplitTimersConfig", "Enabled", true},
            {"splittimers.SplitTimersConfig", "TotalWithLag", true},
            {"splittimers.SplitTimersConfig", "TotalWithoutLag", true},
            {"splittimers.SplitTimersConfig", "LagLostLine", true},
            {"dungeoninfo.DungeonInfoConfig", "SecretsHudEnabled", true},
            {"maskinvincibility.MaskInvincibilityConfig", "Enabled", true},
            {"maskinvincibility.MaskInvincibilityConfig", "OnlyInDungeons", false},
            {"maskinvincibility.MaskInvincibilityConfig", "BossOnly", false},
            {"abilitycooldown.AbilityCooldownConfig", "Enabled", true},
            {"abilitytimers.AbilityTimersConfig", "Enabled", true},
            {"speedmeter.SpeedMeterConfig", "Enabled", true},
            {"speedmeter.SpeedMeterConfig", "ShowGraph", true},
            {"speedmeter.SpeedMeterConfig", "ShowAirtime", true},
            {"inventoryhud.InventoryHudConfig", "Enabled", true},
            {"lagdisplay.LagDisplayConfig", "Enabled", true},
            {"melody.MelodyHudConfig", "HudEnabled", true},
            {"playerstats.PlayerStatsConfig", "Enabled", true},
            {"position.PositionConfig", "Enabled", true},
            {"quiver.QuiverDisplayConfig", "Enabled", true},
            {"realtime.RealTimeConfig", "Enabled", true},
            {"scoreboard.CustomScoreboardConfig", "Enabled", true},
            {"scorecalc.ScoreCalculatorConfig", "Enabled", true},
            {"simonsays.SimonSaysConfig", "PartyProgressTrackerEnabled", true},
            {"ticktimers.TickTimersConfig", "Enabled", true},
            {"ragaxe.RagAxeConfig", "Enabled", true},
            {"boss.LividSolverConfig", "Enabled", true},
            {"boss.LividSolverConfig", "ShowTimer", true},
            {"witherdragons.WitherDragonsConfig", "Enabled", true},
            {"witherdragons.WitherDragonsConfig", "DragonTimer", true},
            {"witherdragons.WitherDragonsConfig", "RelicsEnabled", true},
            {"witherdragons.WitherDragonsConfig", "RelicSpawnTimer", true},
            // The Auto Routes Progress HUD (mod trail-hud-1015) draws its sample in the editor once its setting is on.
            {"autoroutes.AutoRoutesConfig", "Enabled", true},
            {"autoroutes.AutoRoutesConfig", "ProgressHud", true},
    };

    static void run(UiCase c) throws Exception {
        List<AutoCloseable> restore = new ArrayList<>();
        List<Measured> all;
        try {
            c.onClient(mc -> {
                readoutsOn(c, restore);
                for (Object[] on : SWITCH_ON) {
                    try {
                        restore.add(0, Mod.with((String) on[0], (String) on[1], on[2]));
                    } catch (RuntimeException | AssertionError e) {
                        c.note("could not set " + on[0] + "." + on[1] + ": " + UiCase.describe(e));
                    }
                }
                try {
                    Screen editor = (Screen) R.cls("hud.HudEditorScreen").getConstructor(Screen.class)
                            .newInstance((Object) null);
                    McCompat.setScreen(mc, editor);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            c.ticks(3);
            all = c.onClient(HudBoxCases::measureAll);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                for (AutoCloseable r : restore) {
                    try {
                        r.close();
                    } catch (Exception e) {
                        c.note("restore failed: " + UiCase.describe(e));
                    }
                }
                return null;
            });
        }

        int judged = 0;
        for (Measured m : all) {
            if (m.drawn() == null) {
                c.note(String.format(Locale.ROOT, "%-28s box %4dx%-4d drew nothing%s", m.id(), m.w(), m.h(),
                        m.listed() ? "" : " (setting off)"));
                continue;
            }
            int[] d = m.drawn();
            float left = (d[0] - X0) / SCALE;
            float top = (d[1] - Y0) / SCALE;
            float right = (Math.round(m.w() * SCALE) + X0 - d[2]) / SCALE;
            float bottom = (Math.round(m.h() * SCALE) + Y0 - d[3]) / SCALE;
            float dw = (d[2] - d[0]) / SCALE;
            float dh = (d[3] - d[1]) / SCALE;
            String centred = CENTRED.getOrDefault(m.id(), "");
            boolean badX = !centred.contains("x") && (left > SLACK || right > SLACK || left < -SPILL || right < -SPILL);
            boolean badY = !centred.contains("y") && (top > SLACK || bottom > SLACK || top < -SPILL || bottom < -SPILL);
            boolean bad = badX || badY;
            String line = String.format(Locale.ROOT,
                    "%-28s box %4dx%-4d drawn %6.1fx%-6.1f gaps L %5.1f T %5.1f R %6.1f B %6.1f%s%s", m.id(), m.w(),
                    m.h(), dw, dh, left, top, right, bottom, (m.listed() ? "" : " (setting off)")
                            + (centred.isEmpty() ? "" : " (centered on " + centred + ", not judged there)"),
                    bad ? (m.listed() ? "  <-- BAD" : "  <-- off by more than the slack") : "");
            c.note(line);
            if (m.listed()) {
                judged++;
                if (bad) {
                    c.problem(m.id() + ": box " + m.w() + "x" + m.h() + " vs drawn " + dw + "x" + dh + " at offset "
                            + left + "," + top + " (gaps R " + right + ", B " + bottom + "; slack " + SLACK + ")");
                }
            }
        }
        for (String id : new String[]{"split_timers", "dungeon_info", "mask_invincibility"}) {
            Measured m = all.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
            if (m == null || m.drawn() == null) {
                c.problem(id + " drew nothing in the HUD editor with its setting on - its box check would be vacuous");
            }
        }
        boolean newReadouts = all.stream().anyMatch(x -> x.id().equals("statbar_vitality"));
        c.note("Vitality / XP readouts in this jar: " + newReadouts);
        if (newReadouts) {
            for (String id : new String[]{"statbar_vitality", "statbar_xp", "stattext_vitality", "stattext_xp"}) {
                Measured m = all.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
                if (m == null || m.drawn() == null || !m.listed()) {
                    c.problem(id + " was not listed or drew nothing with its readout on - its box check would be vacuous");
                }
            }
        }
        if (Mod.has("autoroutes.AutoRoutesProgressHud") && Mod.isCheat()) {
            Measured m = all.stream().filter(x -> x.id().equals("autoroutes_progress")).findFirst().orElse(null);
            if (m == null || m.drawn() == null || !m.listed()) {
                c.problem("autoroutes_progress was not listed or drew nothing with its setting on - its box check would be vacuous");
            }
        }
        c.note("judged " + judged + " listed element(s) that drew; slack " + SLACK + " units a side, spill " + SPILL);
        System.out.println("[394-ui-hud-boxes] " + (c.problemCount() == 0 ? "PASS" : "FAIL") + " (" + judged
                + " judged, " + c.problemCount() + " problem(s))");
    }

    /** Every Stat Bars readout on (Stat Bars itself is in {@link #SWITCH_ON}), each put back after. */
    private static void readoutsOn(UiCase c, List<AutoCloseable> restore) {
        try {
            Object ps = Mod.cfg("playerstats.PlayerStatsConfig");
            Class<?> readout = R.cls("playerstats.StatElements$Readout");
            for (Object r : readout.getEnumConstants()) {
                boolean was = (Boolean) Mod.call(ps, "isReadoutOn", r);
                Mod.call(ps, "setReadoutOn", r, true);
                restore.add(0, () -> Mod.call(ps, "setReadoutOn", r, was));
            }
        } catch (RuntimeException | AssertionError e) {
            c.note("could not switch the Stat Bars readouts on: " + UiCase.describe(e));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Measured> measureAll(net.minecraft.client.Minecraft mc) {
        List<Measured> out = new ArrayList<>();
        try {
            Class<?> reg = R.cls("hud.HudElementRegistry");
            Class<?> elCls = R.cls("hud.HudElement");
            Method enabled = reg.getMethod("isEnabledInSettings", elCls);
            Method render = elCls.getMethod("render", GuiGraphicsExtractor.class, int.class, int.class);
            List<Object> elements = new ArrayList<>((List<Object>) Mod.staticCall("hud.HudElementRegistry", "all"));
            for (Object e : elements) {
                String id = (String) Mod.call(e, "id");
                boolean listed = (Boolean) enabled.invoke(null, e);
                int w;
                int h;
                try {
                    w = (Integer) Mod.call(e, "width");
                    h = (Integer) Mod.call(e, "height");
                } catch (RuntimeException | AssertionError ex) {
                    out.add(new Measured(id + " (width/height threw)", listed, 0, 0, null));
                    continue;
                }
                GuiRenderState state = new GuiRenderState();
                GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, -1, -1);
                g.pose().pushMatrix();
                try {
                    g.pose().translate(X0, Y0);
                    g.pose().scale(SCALE, SCALE);
                    render.invoke(e, g, 0, 0);
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    out.add(new Measured(id + " (render threw)", listed, w, h, null));
                    continue;
                } finally {
                    g.pose().popMatrix();
                }
                int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
                state.forEachElement(el -> {
                    if (transparent(el)) {
                        return;
                    }
                    grow(b, el.bounds());
                }, GuiRenderState.TraverseRange.ALL);
                state.forEachText(t -> grow(b, textBox(t)));
                state.forEachItem(i -> grow(b, i.bounds()));
                out.add(new Measured(id, listed, w, h, b[0] == Integer.MAX_VALUE ? null : b));
            }
        } catch (ReflectiveOperationException ex) {
            throw new RuntimeException(ex);
        }
        return out;
    }

    /** The Vitality Bar's icon: BarPainter draws Hypixel's ♨ as text (mod 815c448f/6e977c45), outlined, sized and
     *  centered by Unifont's 8-unit glyph cell in the icon square. */
    private static final String ICON_GLYPH = "♨";
    /** The ♨'s ink rows inside Unifont's 8-unit cell (BarPainter.GLYPH_ROWS = 6, centered in the cell). */
    private static final float GLYPH_INK_FROM = 1f;
    private static final float GLYPH_INK_TO = 7f;
    /** The ink's width and how far its center sits left of the advance box's (BarPainter GLYPH_NUDGE_X). */
    private static final float GLYPH_INK_W = 4f;
    private static final float GLYPH_NUDGE_X = 1.2f;

    /**
     * A text run's footprint: its advance box ({@link dev.testkit.gametest.TextRuns#box}), except for the ♨ icon, which
     * is measured by its ink rows, the way the mod sizes it. The advance box is {@code font.lineHeight} (9) tall, the extra unit being the
     * line gap under a line of text where its shadow lands; the icon is one glyph with no shadow, centered by its cell,
     * so at the icon's 1.5x the line gap alone read as 1.5 units of "spill" under statbar_vitality (B -2.5 with the
     * outline, 2026-10-22) although the symbol's ink (about 6 of the cell's 8 units) sits inside the box.
     */
    private static ScreenRectangle textBox(net.minecraft.client.renderer.state.gui.GuiTextRenderState t) {
        ScreenRectangle r = dev.testkit.gametest.TextRuns.box(t);
        if (!ICON_GLYPH.equals(dev.testkit.gametest.TextRuns.string(t))) {
            return r;
        }
        // BarPainter.drawGlyph sizes and centers the symbol by its INK, not by its text box (testkit 899's measurement:
        // about 4 units wide and GLYPH_ROWS = 6 of the cell's 8 rows tall, its center 1.2 units left of the advance
        // box's), so the advance box is the wrong footprint both ways: its empty cell rows run past the 12-unit icon
        // square above and below (run 2, 2026-10-22: T -1, B -1), and it starts 4 units into the square while the ink
        // sits centered in it (L 4). The footprint is the ink box; each of the eight outline runs is its own text run at
        // its half-unit offset, so the union still covers the outline.
        net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
        float inkCentre = (font.width(ICON_GLYPH) - 1) / 2f - GLYPH_NUDGE_X;
        org.joml.Vector2f lo = t.pose.transformPosition(new org.joml.Vector2f(inkCentre - GLYPH_INK_W / 2f, GLYPH_INK_FROM));
        org.joml.Vector2f hi = t.pose.transformPosition(new org.joml.Vector2f(inkCentre + GLYPH_INK_W / 2f, GLYPH_INK_TO));
        int left = (int) Math.floor(Math.min(lo.x, hi.x));
        int top = (int) Math.floor(Math.min(lo.y, hi.y));
        int right = (int) Math.ceil(Math.max(lo.x, hi.x));
        int bottom = (int) Math.ceil(Math.max(lo.y, hi.y));
        return new ScreenRectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
    }

    private static void grow(int[] b, ScreenRectangle r) {
        if (r == null || r.width() <= 0 || r.height() <= 0) {
            return;
        }
        b[0] = Math.min(b[0], r.left());
        b[1] = Math.min(b[1], r.top());
        b[2] = Math.max(b[2], r.right());
        b[3] = Math.max(b[3], r.bottom());
    }

    /** A fill whose colors are both fully transparent rasterizes nothing. Read by reflection: the record's
     *  accessors are the same on 26.1.2 and 26.2, but nothing else here needs the class. */
    private static boolean transparent(Object el) {
        try {
            Method c1 = el.getClass().getMethod("col1");
            Method c2 = el.getClass().getMethod("col2");
            return ((Integer) c1.invoke(el) >>> 24) == 0 && ((Integer) c2.invoke(el) >>> 24) == 0;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
