package dev.testkit.gametest.ui;

import com.google.gson.GsonBuilder;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 1213-ui-hover-every-control (mod hovertext-1213, killer560 12-12: "some settings ... if i hover them they do not have
 * descriptions"). Opens every card's drawer the way he does, opens its collapsed sections, scrolls through it and hovers
 * the center of every control (and the drawer's own switch, star, reset and close) through the menu's own
 * {@code ModScreen.hoverTextAt}, so a description that exists but sits under another widget, or a control with no label
 * to key one by, fails too. Rows a parent switch hides are checked from the tab's search scan the same way. A control
 * fails when it shows no text, only its own label, or under 20 characters. Exceptions: tooltip-allow.json.
 */
final class HoverEveryControlCases {

    private HoverEveryControlCases() {
    }

    static void run(UiCase c, Deny deny) throws Exception {
        String variant = Mod.isCheat() ? "cheat" : "legit";
        Map<String, String> allow = new java.util.HashMap<>();
        for (var e : Deny.read("tooltip-allow.json").getAsJsonObject("keys").entrySet()) {
            allow.put(e.getKey(), e.getValue().getAsString());
        }
        Map<String, String> bad = new TreeMap<>();
        Map<String, String> all = new TreeMap<>();
        Set<String> seen = new HashSet<>();
        int[] hovered = {0, 0};
        int[] leafCount = {0};
        try (AutoCloseable tested = MenuLayoutCases.allTested(c);
             AutoCloseable on = DefaultsOff1104Cases.allOn(c)) {
            ModScreenDriver d = MenuLayoutCases.driver(c);
            List<Object> leaves = c.onClient(mc -> d.leaves());
            leafCount[0] = leaves.size();
            for (Object leaf : leaves) {
                c.onClient(mc -> {
                    try {
                        walkLeaf(d, leaf, deny, allow, bad, all, seen, hovered);
                    } catch (Throwable t) {
                        c.problem("hovering " + R.get(leaf, "name") + " threw " + UiCase.describe(t));
                    }
                    return null;
                });
            }
            MenuLayoutCases.close(c, d);
            for (Object[] sc : SCREENS) {
                c.onClient(mc -> {
                    try {
                        screen(mc, sc, allow, bad, all, hovered);
                    } catch (Throwable t) {
                        c.problem("opening " + sc[0] + " threw " + UiCase.describe(t));
                    }
                    McCompat.setScreen(mc, null);
                    return null;
                });
            }
        }
        Path file = Report.dir().resolve("hover-audit-" + variant + ".json");
        Files.createDirectories(file.getParent());
        var gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        Files.writeString(file, gson.toJson(bad), StandardCharsets.UTF_8);
        Files.writeString(Report.dir().resolve("hover-all-" + variant + ".json"), gson.toJson(all), StandardCharsets.UTF_8);
        c.check(leafCount[0] > 100 && hovered[0] > 1000, "only " + hovered[0] + " controls hovered - the menu was not walked");
        c.note(hovered[0] + " controls hovered on screen, " + hovered[1] + " more from the search scan, " + bad.size()
                + " without a real hover description (list: " + file + ")");
        int n = 0;
        for (Map.Entry<String, String> e : bad.entrySet()) {
            if (n++ < 80) {
                c.problem("'" + e.getKey() + "': " + e.getValue());
            }
        }
        if (bad.size() > 80) {
            c.problem((bad.size() - 80) + " more; the full list is " + file);
        }
    }

    @SuppressWarnings("unchecked")
    private static void walkLeaf(ModScreenDriver d, Object leaf, Deny deny, Map<String, String> allow,
                                 Map<String, String> bad, Map<String, String> all, Set<String> seen, int[] hovered)
            throws Throwable {
        Screen s = d.screen;
        String name = (String) R.get(leaf, "name");
        R.setStatic(d.screenCls, "scrollOffset", 0);
        Mod.call(s, "openFeature", leaf);
        boolean topPage = Mod.staticCall("gui.tab.MenuCategories", "category", leaf) == leaf; // a top-level page (Profiles)
        if (!topPage && Mod.call(s, "openFeature") != leaf) {
            bad.put(name + " / (card)", "the card's drawer did not open");
            return;
        }
        openSections(d, deny);
        Method hoverText = hoverMethod(s);
        Method hoveredChild = null;
        // the drawer's header: its switch, star, reset and close
        for (String b : topPage ? new String[0]
                : new String[]{"drawerSwitchBounds", "drawerStarBounds", "drawerResetBounds", "drawerCloseBounds"}) {
            Method m = s.getClass().getDeclaredMethod(b);
            m.setAccessible(true);
            if (b.equals("drawerSwitchBounds") && R.get(s, "drawerMaster") == null) {
                continue;
            }
            int[] r = (int[]) m.invoke(s);
            if (r != null) {
                judge(name + " / (header " + b.replace("drawer", "").replace("Bounds", "").toLowerCase(Locale.ROOT) + ")",
                        "", hover(hoverText, s, r[0] + r[2] / 2, r[1] + r[3] / 2), allow, bad, all);
                hovered[0]++;
            }
        }
        int max = (Integer) R.get(s, "maxScroll");
        for (int off = 0, page = 0; page < 60; page++) {
            R.setStatic(d.screenCls, "scrollOffset", off);
            R.call0(s, "rebuild");
            Object pane = R.get(s, "contentPane");
            if (pane == null) {
                break;
            }
            if (hoveredChild == null) {
                hoveredChild = pane.getClass().getDeclaredMethod("hoveredChild", int.class, int.class);
                hoveredChild.setAccessible(true);
            }
            AbstractWidget pw = (AbstractWidget) pane;
            int top = pw.getY() + 4;
            int bottom = pw.getY() + pw.getHeight() - 2;
            int i = 0;
            for (AbstractWidget w : new ArrayList<>((java.util.Collection<AbstractWidget>) R.get(pane, "children"))) {
                i++;
                if (!w.visible || w instanceof StringWidget || w.getClass().getSimpleName().equals("PaintedPanel")
                        || ModScreenDriver.isOffBanner(w) && !w.getMessage().getString().equals("Turn on")) {
                    continue;
                }
                int cx = w.getX() + w.getWidth() / 2;
                int cy = w.getY() + w.getHeight() / 2;
                if (cy < top || cy > bottom) {
                    continue;
                }
                String raw = w.getMessage().getString();
                String label = label(raw);
                if (label.length() > 48 || label.contains(". ")) {
                    continue; // a line of explanation drawn as a row, not a setting
                }
                String id = name + " / " + (label.isEmpty() ? "(no label: " + w.getClass().getSimpleName() + " #" + i + ")"
                        : label.toLowerCase(Locale.ROOT));
                if (!seen.add(id)) {
                    continue;
                }
                hovered[0]++;
                Object under = hoveredChild.invoke(pane, cx, cy);
                String text = hoverText != null ? (String) hoverText.invoke(s, cx, cy)
                        : (String) Mod.staticCall("gui.SettingTooltips", "describe",
                        Mod.staticCall("gui.ModScreen", "tooltipCategory", w), w, raw);
                if (under != w) {
                    String other = under == null ? "nothing" : "'" + label(((AbstractWidget) under).getMessage().getString()) + "'";
                    putBad(id, "hovering it lands on " + other + " instead, so its text never shows", allow, bad);
                    all.put(id, "(covered) " + text);
                    continue;
                }
                judge(id, label, text, allow, bad, all);
            }
            int maxNow = (Integer) R.get(s, "maxScroll");
            int vis = (Integer) R.get(s, "visibleContentHeight");
            if (off >= Math.max(max, maxNow)) {
                break;
            }
            off += Math.max(20, vis - 30);
        }
        // Rows a parent switch hides while it is off: the tab's search scan builds them, judged by the menu's own lookup.
        String category = (String) Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", leaf);
        Method describe = R.cls("gui.SettingTooltips").getMethod("describe", String.class, AbstractWidget.class, String.class);
        int i = 0;
        for (AbstractWidget w : (List<AbstractWidget>) leaf.getClass().getMethod("searchScanWidgets").invoke(leaf)) {
            i++;
            if (w instanceof StringWidget || w.getClass().getSimpleName().equals("PaintedPanel")) {
                continue;
            }
            String raw = w.getMessage().getString();
            String label = label(raw);
            if (label.length() > 48 || label.contains(". ") || label.startsWith("▶") || label.startsWith("▼")) {
                continue;
            }
            String id = name + " / " + (label.isEmpty() ? "(no label: " + w.getClass().getSimpleName() + " #" + i + ", hidden)"
                    : label.toLowerCase(Locale.ROOT));
            if (!seen.add(id)) {
                continue;
            }
            hovered[1]++;
            Mod.staticCall("gui.SettingTooltips", "scope", w, name);
            judge(id + " (shown only under a parent switch)", label, (String) describe.invoke(null, category, w, raw), allow, bad, all);
        }
    }

    /** The mod's own screens a card opens: class (from the mod root) and the constructor's arguments after the parent. */
    private static final Object[][] SCREENS = {
            {"ap3.Ap3ConfigScreen"}, {"dungeonextras.BreakerAuraConfigScreen"}, {"autosell.AutoSellListScreen"}, {"thorn.StunSpotListScreen"},
            {"social.BestFriendsScreen"}, {"social.FriendsListScreen"}, {"gui.CapeDesignerScreen"},
            {"sounddisabler.CustomSoundsScreen"}, {"inventorytheme.InventoryCustomizeScreen"}, {"lfg.LfgScreen"},
            {"luck.LuckScreen"}, {"livemap.MapSchemeEditorScreen", 0}, {"modlist.ModsScreen"},
            {"storagesearch.StorageSearchScreen", ""}, {"termism.TermismMenuScreen"}, {"scoreboard.ScoreboardEditorScreen"},
            {"gui.ColorPickerScreen", "Color", 0xFFFF8800, 0xFFFF8800, (java.util.function.IntConsumer) v -> { }}};

    /** Opens one of {@link #SCREENS} for real and judges every control's hover: a vanilla tooltip set on it, or the
     *  screen's own lookup under its {@code TOOLTIP_SCOPE}. A screen the jar does not have (cheat-only) is skipped. */
    private static void screen(net.minecraft.client.Minecraft mc, Object[] sc, Map<String, String> allow,
                               Map<String, String> bad, Map<String, String> all, int[] hovered) throws Throwable {
        Class<?> cls;
        try {
            cls = R.cls((String) sc[0]);
        } catch (Throwable t) {
            return;
        }
        Screen screen = null;
        for (var ctor : cls.getConstructors()) {
            if (ctor.getParameterCount() == sc.length && ctor.getParameterTypes()[0] == Screen.class) {
                Object[] args = new Object[sc.length];
                System.arraycopy(sc, 1, args, 1, sc.length - 1);
                screen = (Screen) ctor.newInstance(args);
            }
        }
        if (screen == null) {
            bad.put(sc[0] + " / (screen)", "no (Screen parent, ...) constructor to open it with");
            return;
        }
        McCompat.setScreen(mc, screen);
        String scope = null;
        try {
            var f = cls.getDeclaredField("TOOLTIP_SCOPE");
            f.setAccessible(true);
            scope = (String) f.get(null);
        } catch (NoSuchFieldException ignored) {
            // no lookup of its own
        }
        String name = cls.getSimpleName();
        int i = 0;
        for (var child : screen.children()) {
            i++;
            if (!(child instanceof AbstractWidget w) || !w.visible || w instanceof StringWidget) {
                continue;
            }
            String raw = w.getMessage().getString();
            String label = label(raw);
            String id = name + " / " + (label.isEmpty() ? "(no label: " + w.getClass().getSimpleName() + " #" + i + ")"
                    : label.toLowerCase(Locale.ROOT));
            if (all.containsKey(id)) {
                continue;
            }
            hovered[0]++;
            Object holder = R.get(w, "tooltip");
            Object tooltip = holder == null ? null : R.call0(holder, "get");
            String text = tooltip != null ? ((net.minecraft.network.chat.Component) R.get(tooltip, "message")).getString()
                    : scope != null ? (String) Mod.staticCall("gui.SettingTooltips", "describe", scope, raw) : null;
            judge(id, label, text, allow, bad, all);
        }
    }

    /** The menu's own hover lookup, or null on a jar from before it (the case then reads the rows as that menu did,
     *  and the drawer's header as silent, which it was). */
    private static Method hoverMethod(Screen s) {
        try {
            return s.getClass().getMethod("hoverTextAt", int.class, int.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static String hover(Method m, Screen s, int x, int y) throws ReflectiveOperationException {
        return m == null ? null : (String) m.invoke(s, x, y);
    }

    /** Opens every collapsed section header of the open drawer (a HEADER-look SettingsButtonWidget that is closed). */
    @SuppressWarnings("unchecked")
    private static void openSections(ModScreenDriver d, Deny deny) throws Throwable {
        Set<String> tried = new HashSet<>();
        for (int round = 0; round < 40; round++) {
            AbstractWidget next = null;
            Object pane = R.get(d.screen, "contentPane");
            if (pane == null) {
                return;
            }
            for (AbstractWidget w : (java.util.Collection<AbstractWidget>) R.get(pane, "children")) {
                String l = ModScreenDriver.label(w);
                if (d.isSettingsButton(w) && !tried.contains(l) && closedHeader(w)) {
                    next = w;
                    break;
                }
            }
            if (next == null) {
                return;
            }
            String l = ModScreenDriver.label(next);
            tried.add(l);
            if (deny.button(l) == null) {
                ModScreenDriver.press(next);
                R.call0(d.screen, "rebuild");
            }
        }
    }

    private static boolean closedHeader(AbstractWidget w) {
        try {
            Object parts = w.getClass().getMethod("parts").invoke(w);
            Object look = parts.getClass().getMethod("look").invoke(parts);
            return (String.valueOf(look).equals("HEADER") && !(Boolean) parts.getClass().getMethod("on").invoke(parts))
                    || ModScreenDriver.label(w).startsWith(ModScreenDriver.CLOSED);
        } catch (ReflectiveOperationException e) {
            return ModScreenDriver.label(w).startsWith(ModScreenDriver.CLOSED);
        }
    }

    private static String label(String raw) {
        String plain = net.minecraft.ChatFormatting.stripFormatting(raw);
        plain = plain == null ? "" : plain.trim();
        if (plain.length() > 1 && (plain.charAt(0) == '▶' || plain.charAt(0) == '▼')) {
            plain = plain.substring(1).trim();
        }
        int colon = plain.indexOf(':');
        return colon > 0 ? plain.substring(0, colon).trim() : plain;
    }

    private static void judge(String id, String label, String text, Map<String, String> allow, Map<String, String> bad,
                              Map<String, String> all) {
        String tip = text == null ? "" : text.strip();
        all.put(id, tip);
        String why = tip.isEmpty() ? "no hover text"
                : !label.isEmpty() && tip.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "")
                .equals(label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "")) ? "hover only repeats the label"
                : tip.length() < 20 ? "hover too short: " + tip : null;
        if (why != null) {
            putBad(id, why, allow, bad);
        }
    }

    private static void putBad(String id, String why, Map<String, String> allow, Map<String, String> bad) {
        String key = id.replaceAll(" \\(shown only under a parent switch\\)$", "").toLowerCase(Locale.ROOT);
        String row = key.substring(key.indexOf(" / ") + 3);
        if (!allow.containsKey(key.replace(" / ", "/")) && !allow.containsKey(row)) {
            bad.put(id, why);
        }
    }
}
