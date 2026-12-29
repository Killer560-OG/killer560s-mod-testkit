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
                if (Mod.has("arrowpoison.ArrowPoison")) { // an IslandConfig: no getInstance for the table above
                    Object poison = Mod.field("arrowpoison.ArrowPoison", "CFG");
                    Mod.call(poison, "setEnabled", true);
                    restore.add(0, () -> Mod.call(poison, "load"));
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

    /** Settings that put the container panels on screen, beside {@link #SWITCH_ON}. */
    private static final Object[][] PANELS_ON = {
            {"chestvalue.ChestValueConfig", "Enabled", true},
            {"chestvalue.ChestValueConfig", "Chests", true},
            {"chestvalue.ChestValueConfig", "EnderChest", true},
            {"chestvalue.ChestValueConfig", "Backpacks", true},
            {"chestvalue.ChestValueConfig", "MaxLines", 10},
            {"chestvalue.TradeTotalConfig", "Enabled", true},
    };

    /** Element units (GUI pixels at scale 1) the box and the drawing may differ by on any side. */
    private static final float USED_SLACK = 2f;

    /**
     * 1213-ui-hud-boxes-used (killer560, 2026-12-13: "The chest value box is very different between the two for
     * sizes"): the same walk as 394 after the elements have been used, judging every element that draws, listed or
     * not. The Chest Value panels are driven live (both boxes, one row and six, at two scales) and their drawn backing
     * compared with where the element says it is; then every element's editor box is measured with that state left
     * behind, and once more after each container element has had a live frame of an unrelated size.
     */
    static void used(UiCase c) throws Exception {
        List<AutoCloseable> restore = new ArrayList<>();
        Object hud = Mod.cfg("hud.HudConfig");
        try {
            c.onClient(mc -> {
                readoutsOn(c, restore);
                for (Object[][] set : List.of(SWITCH_ON, PANELS_ON)) {
                    for (Object[] on : set) {
                        try {
                            restore.add(0, Mod.with((String) on[0], (String) on[1], on[2]));
                        } catch (RuntimeException | AssertionError e) {
                            c.note("could not set " + on[0] + "." + on[1] + ": " + UiCase.describe(e));
                        }
                    }
                }
                return null;
            });
            for (float s : new float[]{1f, 2f}) {
                for (String[] box : new String[][]{{"Chest", "chest_value_panel"},
                        {"Ender Chest (1/9)", "chest_value_storage"},
                        {"Greater Backpack (Slot #2)", "chest_value_storage"}}) {
                    live(c, hud, box[0], box[1], s, ChestValue1119Cases.chest());
                    live(c, hud, box[0], box[1], s, ChestValue1119Cases.chest().subList(0, 1));
                }
            }
            trades(c, hud);
            editor(c, "after use", new float[]{1f, 2f, 3f});
            c.onClient(mc -> {
                try {
                    Class<?> over = R.cls("hud.ContainerOverlayElement");
                    Class<?> drawer = R.cls("hud.ContainerOverlayElement$Drawer");
                    Object nothing = java.lang.reflect.Proxy.newProxyInstance(drawer.getClassLoader(),
                            new Class<?>[]{drawer}, (p, m, a) -> null);
                    Method draw = over.getMethod("draw", GuiGraphicsExtractor.class, int.class, int.class, int.class,
                            int.class, drawer);
                    for (Object e : new ArrayList<>((List<?>) Mod.staticCall("hud.HudElementRegistry", "all"))) {
                        if (over.isInstance(e)) {
                            draw.invoke(e, new GuiGraphicsExtractor(mc, new GuiRenderState(), -1, -1), 0, 0, 231, 17,
                                    nothing);
                        }
                    }
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            editor(c, "after another size", new float[]{2f});
        } finally {
            ChestValue1119Cases.close(c);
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
        System.out.println("[1213-ui-hud-boxes-used] " + (c.problemCount() == 0 ? "PASS" : "FAIL") + " ("
                + c.problemCount() + " problem(s))");
    }

    /** One live Chest Value panel: the fill it draws behind its list against the element's drawn box. */
    private static void live(UiCase c, Object hud, String title, String id, float scale,
            List<net.minecraft.world.item.ItemStack> items) {
        c.onClient(mc -> Mod.call(hud, "setScale", id, scale));
        ChestValue1119Cases.open(c, title, items);
        String bad = liveMismatch(c, id);
        c.check(bad.isEmpty(), "live " + title + ", " + items.size() + " item(s), scale " + scale + ": " + bad);
        ChestValue1119Cases.close(c);
        c.onClient(mc -> Mod.call(hud, "setScale", id, 1f));
    }

    /** A panel's solid backing; vanilla's screen dim starts with the same color but is a gradient. */
    private static boolean panelFill(Object el) throws ReflectiveOperationException {
        return (Integer) el.getClass().getMethod("col1").invoke(el) == 0xC0101010
                && (Integer) el.getClass().getMethod("col2").invoke(el) == 0xC0101010;
    }

    private static String liveMismatch(UiCase c, String id) {
        return c.onClient(mc -> {
            GuiRenderState state = new GuiRenderState();
            GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, -1, -1);
            McCompat.screen(mc).extractRenderStateWithTooltipAndSubtitles(g, -1, -1, 0.5f);
            // Live container panels draw from Fabric's after-extract event, which the screen call above does not fire.
            net.minecraft.client.gui.screens.Screen screen = McCompat.screen(mc);
            net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterExtract(screen).invoker()
                    .afterExtract(screen, g, -1, -1, 0.5f);
            int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            state.forEachElement(el -> {
                try {
                    if (panelFill(el)) {
                        grow(b, el.bounds());
                    }
                } catch (ReflectiveOperationException ignored) {
                    // not a plain fill
                }
            }, GuiRenderState.TraverseRange.ALL);
            Object e = Mod.staticCall("hud.HudElementRegistry", "byId", id);
            float s = (Float) Mod.call(e, "drawnScale");
            int x = (Integer) Mod.call(e, "drawnX");
            int y = (Integer) Mod.call(e, "drawnY");
            int[] box = {x, y, x + Math.round((Integer) Mod.call(e, "width") * s),
                    y + Math.round((Integer) Mod.call(e, "height") * s)};
            if (b[0] == Integer.MAX_VALUE) {
                return "drew no panel";
            }
            for (int i = 0; i < 4; i++) {
                if (Math.abs(box[i] - b[i]) > Math.max(2f, USED_SLACK * s)) {
                    return "box " + java.util.Arrays.toString(box) + " vs drawn " + java.util.Arrays.toString(b);
                }
            }
            return "";
        });
    }

    /**
     * The Trade Total on an open trade at a narrow and a wide list, then Edit HUD opened over that trade, as he does:
     * the panel drawn there must be the edit box, and a name at the screen's top right stays whole and on screen.
     */
    private static void trades(UiCase c, Object hud) throws Exception {
        for (double price : new double[]{1.0, 9.0e8}) {
            Mod.staticCall("pricetooltip.PriceData", "markStartedForTest");
            R.setStatic(Mod.cls("pricetooltip.PriceData"), "lowestBin", java.util.Map.of("ALPHA", price, "BETA", price));
            TradeTotal1211Cases.open(c, "You       Bob");
            String live = liveMismatch(c, "trade_total_panel");
            c.check(live.isEmpty(), "live trade, price " + price + ": " + live);
            Object lag = Mod.staticCall("hud.HudElementRegistry", "byId", "lag_display");
            String name = (String) Mod.call(lag, "displayName");
            int[] was = c.onClient(mc -> (int[]) Mod.call(hud, "savedPosition", "lag_display"));
            c.onClient(mc -> {
                Mod.call(hud, "setPosition", "lag_display", mc.getWindow().getGuiScaledWidth() - 30, 0);
                try {
                    McCompat.setScreen(mc, (Screen) R.cls("hud.HudEditorScreen").getConstructor(Screen.class)
                            .newInstance(McCompat.screen(mc)));
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            c.ticks(4);
            String bad = c.onClient(mc -> {
                GuiRenderState state = new GuiRenderState();
                GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, -1, -1);
                McCompat.screen(mc).extractRenderStateWithTooltipAndSubtitles(g, -1, -1, 0.5f);
                Object e = Mod.staticCall("hud.HudElementRegistry", "byId", "trade_total_panel");
                int[] at = (int[]) Mod.staticCall("hud.HudElementRegistry", "resolvePosition", e);
                float s = (Float) Mod.staticCall("hud.HudElementRegistry", "resolveScale", e);
                int[] box = {at[0], at[1], at[0] + Math.round((Integer) Mod.call(e, "width") * s),
                        at[1] + Math.round((Integer) Mod.call(e, "height") * s)};
                List<String> off = new ArrayList<>();
                int[] panels = {0};
                state.forEachElement(el -> {
                    try {
                        if (!panelFill(el)) {
                            return;
                        }
                    } catch (ReflectiveOperationException ex) {
                        return;
                    }
                    ScreenRectangle r = el.bounds();
                    if (Math.abs(r.left() - box[0]) <= 3 && Math.abs(r.top() - box[1]) <= 3) {
                        panels[0]++;
                        if (Math.abs(r.right() - box[2]) > 2 || Math.abs(r.bottom() - box[3]) > 2) {
                            off.add("box " + java.util.Arrays.toString(box) + " vs panel " + r);
                        }
                    }
                }, GuiRenderState.TraverseRange.ALL);
                boolean[] named = {false};
                state.forEachText(t -> {
                    ScreenRectangle r = dev.testkit.gametest.TextRuns.box(t);
                    String text = dev.testkit.gametest.TextRuns.string(t);
                    if (text.startsWith(name.substring(0, 4)) && r.top() < 40) {
                        named[0] = true;
                        if (!text.startsWith(name) || r.top() < 0 || r.right() > mc.getWindow().getGuiScaledWidth() + 1) {
                            off.add("name '" + text + "' at " + r);
                        }
                    }
                });
                if (panels[0] == 0) {
                    off.add("no Trade Total panel at its box " + java.util.Arrays.toString(box));
                }
                if (!named[0]) {
                    off.add("no " + name + " name near the top");
                }
                return String.join("; ", off);
            });
            if (!bad.isEmpty()) {
                c.problem("Edit HUD over a trade, price " + price + ": " + bad);
            }
            c.onClient(mc -> {
                if (was == null) {
                    ((java.util.Map<?, ?>) R.get(hud, "positions")).remove("lag_display");
                } else {
                    Mod.call(hud, "setPosition", "lag_display", was[0], was[1]);
                }
                McCompat.setScreen(mc, null);
                return null;
            });
            c.ticks(2);
        }
    }

    private static void editor(UiCase c, String when, float[] scales) throws Exception {
        c.onClient(mc -> {
            try {
                McCompat.setScreen(mc, (Screen) R.cls("hud.HudEditorScreen").getConstructor(Screen.class)
                        .newInstance((Object) null));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
            return null;
        });
        c.ticks(3);
        for (float scale : scales) {
            List<Measured> all = c.onClient(mc -> measureAll(mc, scale));
            int judged = 0;
            for (Measured m : all) {
                if (m.drawn() == null) {
                    c.note(when + " x" + scale + ": " + m.id() + " drew nothing");
                    continue;
                }
                judged++;
                int[] d = m.drawn();
                float[] gap = {(d[0] - X0) / scale, (d[1] - Y0) / scale,
                        (Math.round(m.w() * scale) + X0 - d[2]) / scale, (Math.round(m.h() * scale) + Y0 - d[3]) / scale};
                String centred = CENTRED.getOrDefault(m.id(), "");
                boolean bad = false;
                for (int i = 0; i < 4; i++) {
                    bad |= !centred.contains(i % 2 == 0 ? "x" : "y") && Math.abs(gap[i]) > USED_SLACK;
                }
                if (bad) {
                    c.problem(when + " x" + scale + ": " + m.id() + " box " + m.w() + "x" + m.h() + " vs drawn "
                            + (d[2] - d[0]) / scale + "x" + (d[3] - d[1]) / scale + " gaps L,T,R,B "
                            + java.util.Arrays.toString(gap));
                }
            }
            c.note(when + " x" + scale + ": judged " + judged + " of " + all.size());
            c.check(all.stream().anyMatch(m -> m.id().equals("chest_value_panel") && m.drawn() != null),
                    "chest_value_panel drew nothing");
        }
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ticks(2);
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
        return measureAll(mc, SCALE);
    }

    private static List<Measured> measureAll(net.minecraft.client.Minecraft mc, float scale) {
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
                    g.pose().scale(scale, scale);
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
