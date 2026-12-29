package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Plain settings that were only in a separate window sit on their card too (mod settings-inline-others-1224): Inventory
 * Theme's Custom look, the Custom Scoreboard's editor settings, the Dungeon Map's Custom scheme and Storage Search's
 * Sort and Show.
 * <ul>
 *   <li>1224-ui-inline-inventorytheme, -scoreboard, -dungeonmap, -storagesearch: the card holds the rows, a press saves,
 *       the window shows the same value. Screenshots of each card.</li>
 *   <li>1224-ui-inline-find: the menu search opens each card at the row searched for, a closed Advanced section too.</li>
 *   <li>1224-ui-inline-reset: each card's Reset puts the moved settings back.</li>
 * </ul>
 */
final class SettingsInline1224Cases {

    private static final String SCREEN = "gui.ModScreen";
    private static final String INV = "inventorytheme.InventoryThemeConfig";
    private static final String BOARD = "scoreboard.CustomScoreboardConfig";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String SEARCH = "storagesearch.StorageSearchConfig";

    private SettingsInline1224Cases() {
    }

    private interface Body {
        void run() throws Exception;
    }

    /** Amber at his window size, settings put back afterwards. */
    private static void framed(UiCase c, Body body) throws Exception {
        int[] was = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.guiScale().get()});
        Object hud = Mod.cfg("hud.HudConfig");
        boolean auto = (Boolean) Mod.call(hud, "isAutoScale");
        String theme = MenuACases.themeName();
        Path root = KeybindMouseCases.configRoot();
        Map<Path, byte[]> files = KeybindMouseCases.snapshot(root);
        try {
            c.ctx().getInput().resizeWindow(1920, 1080);
            c.ticks(3);
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", true);
                mc.options.guiScale().set(3);
                mc.resizeGui();
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", "AMBER"));
                return null;
            });
            c.ticks(3);
            body.run();
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            KeybindMouseCases.restore(c, root, files);
            c.onClient(mc -> {
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                Mod.call(Mod.cfg("hud.HudConfig"), "setAutoScale", auto);
                mc.options.guiScale().set(was[2]);
                return null;
            });
            c.ctx().getInput().resizeWindow(was[0], was[1]);
            c.ticks(3);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    /** A fresh menu with {@code tab}'s drawer open at its top. */
    private static Screen card(Minecraft mc, String tab) {
        try {
            Mod.setField(SCREEN, "scrollOffset", 0);
            Screen s = MenuACases.open(mc);
            Mod.call(s, "openFeature", MenuACases.leaf(tab));
            Mod.setField(SCREEN, "scrollOffset", 0);
            Mod.call(s, "refresh");
            return s;
        } catch (Exception e) {
            throw new AssertionError(UiCase.describe(e), e);
        }
    }

    /** A row's label without formatting, arrows or its value. */
    private static String name(AbstractWidget w) {
        String l = ModScreenDriver.label(w).replaceAll("§.", "").replace("▶", "").replace("▼", "").trim();
        int colon = l.indexOf(": ");
        return colon < 0 ? l : l.substring(0, colon);
    }

    private static List<String> names(Screen s) {
        return MenuACases.paneRows(s).stream().filter(w -> w.visible).map(SettingsInline1224Cases::name).toList();
    }

    private static AbstractWidget row(Screen s, String name) {
        return MenuACases.paneRows(s).stream().filter(w -> w.visible && name(w).equals(name)).findFirst().orElse(null);
    }

    private static void has(UiCase c, Screen s, String... rows) {
        List<String> got = c.onClient(mc -> names(s));
        List<String> missing = new ArrayList<>(List.of(rows));
        missing.removeAll(got);
        if (!missing.isEmpty()) {
            c.problem("the card has no " + missing + " row: " + got);
        }
    }

    /** Presses {@code label} on the open card and asserts the setting changed, then that it is in the file. */
    private static void press(UiCase c, String tab, String label, String cfg, String getter) {
        String why = c.onClient(mc -> {
            Screen s = card(mc, tab);
            AbstractWidget w = row(s, label);
            if (w == null) {
                return "no \"" + label + "\" row to press";
            }
            Object was = Mod.get(cfg, getter);
            ModScreenDriver.press(w);
            Object now = Mod.get(cfg, getter);
            if (was.equals(now)) {
                return "a press on \"" + label + "\" changed nothing";
            }
            Mod.staticCall(cfg, "load");
            Object saved = Mod.get(cfg, getter);
            return now.equals(saved) ? null : "\"" + label + "\" was not saved: " + saved + " after a reload, " + now + " before";
        });
        if (why != null) {
            c.problem(why);
        }
    }

    /** The texts of every widget on the screen that is up. */
    private static List<String> windowRows(Screen s) {
        return s.children().stream().filter(AbstractWidget.class::isInstance).map(w -> name((AbstractWidget) w)).toList();
    }

    private static String value(Screen s, List<AbstractWidget> rows, String label) {
        return rows.stream().filter(w -> name(w).equals(label)).map(w -> ModScreenDriver.label(w).replaceAll("§.", ""))
                .findFirst().orElse("no \"" + label + "\" row");
    }

    private static List<AbstractWidget> widgets(Screen s) {
        return s.children().stream().filter(AbstractWidget.class::isInstance).map(w -> (AbstractWidget) w).toList();
    }

    /** Opens {@code window} with the card's button and compares each row's text with the card's. */
    private static void same(UiCase c, String tab, String button, String window, String... labels) {
        List<String> onCard = c.onClient(mc -> {
            Screen s = card(mc, tab);
            List<String> out = new ArrayList<>();
            for (String l : labels) {
                out.add(value(s, MenuACases.paneRows(s), l));
            }
            AbstractWidget w = row(s, button);
            if (w == null) {
                out.add("no \"" + button + "\" button");
            } else {
                ModScreenDriver.press(w);
            }
            return out;
        });
        c.ticks(5);
        List<String> bad = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            List<String> out = new ArrayList<>();
            if (s == null || !s.getClass().getSimpleName().equals(window)) {
                out.add("\"" + button + "\" opened " + s + ", not " + window);
                return out;
            }
            for (int i = 0; i < labels.length; i++) {
                String there = value(s, widgets(s), labels[i]);
                if (!there.equals(onCard.get(i))) {
                    out.add("the card shows \"" + onCard.get(i) + "\" but " + window + " shows \"" + there + "\"");
                }
            }
            return out;
        });
        bad.forEach(c::problem);
    }

    private static void shots(UiCase c, String tab, String label) throws Exception {
        Screen s = c.onClient(mc -> card(mc, tab));
        c.ctx().getInput().setCursorPos(4, 4);
        int[] size = c.onClient(mc -> new int[]{(Integer) Mod.field(s, "maxScroll"), (Integer) Mod.field(s, "visibleContentHeight")});
        for (int page = 0, at = 0; page < 8; page++, at += size[1] - 24) {
            int offset = Math.min(at, size[0]);
            c.onClient(mc -> {
                Mod.setField(SCREEN, "scrollOffset", offset);
                Mod.call(s, "rebuild");
                return null;
            });
            c.ticks(12);
            MenuACases.shot(c, s, label + "-" + (page + 1), tab);
            if (offset >= size[0]) {
                return;
            }
        }
    }

    // ---- 1224-ui-inline-inventorytheme ------------------------------------------------------------------------------

    private static void customLook() {
        Mod.set(INV, "setEnabled", true);
        Mod.set(INV, "setChoice", "INVENTORY_CUSTOM");
        Mod.set(INV, "setUseCustomSlotColor", true);
        Mod.set(INV, "setUseCustomAccent", true);
        Mod.call(Mod.cfg(INV), "save");
    }

    static void inventoryTheme(UiCase c) throws Exception {
        framed(c, () -> {
            Screen s = c.onClient(mc -> {
                customLook();
                return card(mc, "InventoryThemeTab");
            });
            has(c, s, "Base", "Slot Color Source", "Slot Color", "Accent Source", "Accent Color", "Customize");
            shots(c, "InventoryThemeTab", "inline-inventorytheme");
            press(c, "InventoryThemeTab", "Base", INV, "getTheme");
            press(c, "InventoryThemeTab", "Slot Color Source", INV, "isUseCustomSlotColor");
            same(c, "InventoryThemeTab", "Customize", "InventoryCustomizeScreen", "Base", "Slot Color Source", "Accent Source");
        });
    }

    // ---- 1224-ui-inline-scoreboard ----------------------------------------------------------------------------------

    static void scoreboard(UiCase c) throws Exception {
        framed(c, () -> {
            Screen s = c.onClient(mc -> {
                Mod.set(BOARD, "setEnabled", true);
                Mod.set(BOARD, "setEditorAdvancedOpen", false);
                return card(mc, "CustomScoreboardTab");
            });
            has(c, s, "Open Visual Editor", "Theme", "Text Align", "Numbers", "Number Style", "Date Format", "24h SkyBlock Time",
                    "Line Spacing", "Text Shadow", "Image Background", "Hide With Tab List", "Hide With Chat Open",
                    "Hide In Menus", "Outside Skyblock", "Clickable Lines", "Advanced", "Stats Per Line",
                    "Show All Active Events", "Mayor Perks", "Magical Power", "Party Leader", "Custom Title", "Footer",
                    "Footer Align");
            shots(c, "CustomScoreboardTab", "inline-scoreboard");
            press(c, "CustomScoreboardTab", "Hide With Tab List", BOARD, "isHideWhenTab");
            press(c, "CustomScoreboardTab", "Text Align", BOARD, "getTextAlignment");
            press(c, "CustomScoreboardTab", "Mayor Perks", BOARD, "isShowMayorPerks");
            press(c, "CustomScoreboardTab", "Advanced", BOARD, "isEditorAdvancedOpen");
            Screen open = c.onClient(mc -> card(mc, "CustomScoreboardTab"));
            has(c, open, "Hide Vanilla Scoreboard", "Custom Lines", "Background", "Padding", "Min Width", "Rounded Corners",
                    "Border", "Border Style", "Chroma Border");
            press(c, "CustomScoreboardTab", "Hide Vanilla Scoreboard", BOARD, "isHideVanillaScoreboard");
            shots(c, "CustomScoreboardTab", "inline-scoreboard-advanced");
            // The editor's Settings page shows what the card set.
            String why = c.onClient(mc -> {
                Screen card = card(mc, "CustomScoreboardTab");
                String want = value(card, MenuACases.paneRows(card), "Hide With Tab List");
                AbstractWidget editor = row(card, "Open Visual Editor");
                if (editor == null) {
                    return "no Open Visual Editor button";
                }
                ModScreenDriver.press(editor);
                Screen e = McCompat.screen(mc);
                widgets(e).stream().filter(w -> name(w).equals("Settings")).findFirst().ifPresent(ModScreenDriver::press);
                String there = value(e, widgets(e), "Hide With Tab List");
                return there.equals(want) ? null : "card \"" + want + "\", editor \"" + there + "\": " + windowRows(e);
            });
            if (why != null) {
                c.problem(why);
            }
        });
    }

    // ---- 1224-ui-inline-dungeonmap ----------------------------------------------------------------------------------

    private static void customMap() {
        Mod.set(MAP, "setEnabled", true);
        Mod.set(MAP, "setMapTheme", Mod.enumValue("livemap.MapThemes$Theme", "CUSTOM"));
        if (((List<?>) Mod.get(MAP, "getSchemes")).isEmpty()) {
            Mod.call(Mod.cfg(MAP), "newScheme");
        }
        Mod.call(Mod.cfg(MAP), "save");
    }

    private static int schemes() {
        return ((List<?>) Mod.get(MAP, "getSchemes")).size();
    }

    static void dungeonMap(UiCase c) throws Exception {
        framed(c, () -> {
            Screen s = c.onClient(mc -> {
                customMap();
                Mod.call(Mod.cfg(MAP), "newScheme");
                return card(mc, "LiveMapTab");
            });
            has(c, s, "Scheme name", "Normal", "Entrance", "Puzzle", "Wither Door", "Unopened Door", "Green Text",
                    "Player Name", "Background", "Border", "Reset to Real Map", "Delete Scheme", "Edit Scheme");
            shots(c, "LiveMapTab", "inline-dungeonmap");
            String why = c.onClient(mc -> {
                Screen card = card(mc, "LiveMapTab");
                AbstractWidget name = MenuACases.paneRows(card).stream() // the label above has the same name
                        .filter(w -> w.visible && w instanceof EditBox && name(w).equals("Scheme name")).findFirst().orElse(null);
                if (!(name instanceof EditBox box)) {
                    return "no scheme name box";
                }
                box.setValue("Testkit Colors");
                return null;
            });
            c.ticks(40);
            if (why == null) {
                why = c.onClient(mc -> {
                    Mod.staticCall(MAP, "load");
                    Object scheme = Mod.get(MAP, "activeSchemeOrNull");
                    String got = (String) Mod.field(scheme, "name");
                    return got.equals("Testkit Colors") ? null : "the typed scheme name was saved as " + got;
                });
            }
            if (why != null) {
                c.problem(why);
            }
            why = c.onClient(mc -> {
                int was = schemes();
                Screen card = card(mc, "LiveMapTab");
                AbstractWidget delete = row(card, "Delete Scheme");
                if (delete == null) {
                    return "no Delete Scheme row";
                }
                ModScreenDriver.press(delete);
                AbstractWidget confirm = row(card, "Confirm Delete");
                if (schemes() != was || confirm == null) {
                    return "one press on Delete Scheme left " + schemes() + " of " + was + " schemes, rows " + names(card);
                }
                ModScreenDriver.press(confirm);
                return schemes() == was - 1 ? null : "Confirm Delete left " + schemes() + " of " + was + " schemes";
            });
            if (why != null) {
                c.problem(why);
            }
        });
    }

    // ---- 1224-ui-inline-storagesearch -------------------------------------------------------------------------------

    static void storageSearch(UiCase c) throws Exception {
        framed(c, () -> {
            Screen s = c.onClient(mc -> {
                Mod.set(SEARCH, "setEnabled", true);
                return card(mc, "StorageSearchTab");
            });
            has(c, s, "Sort", "Show");
            shots(c, "StorageSearchTab", "inline-storagesearch");
            press(c, "StorageSearchTab", "Sort", SEARCH, "getSortMode");
            press(c, "StorageSearchTab", "Show", SEARCH, "getSourceFilter");
            same(c, "StorageSearchTab", "Open Search", "StorageSearchScreen", "Sort", "Show");
        });
    }

    // ---- 1224-ui-inline-find ----------------------------------------------------------------------------------------

    static void find(UiCase c) throws Exception {
        List<String[]> wanted = List.of(new String[]{"InventoryThemeTab", "Accent Source"},
                new String[]{"CustomScoreboardTab", "Number Style"}, new String[]{"CustomScoreboardTab", "Mayor Perks"},
                new String[]{"CustomScoreboardTab", "Hide Edge Separators"}, new String[]{"LiveMapTab", "Reset to Real Map"},
                new String[]{"LiveMapTab", "Unopened Door"}, new String[]{"StorageSearchTab", "Sort"});
        framed(c, () -> {
            int found = 0;
            for (String[] want : wanted) {
                Screen[] s = new Screen[1];
                String why = c.onClient(mc -> {
                    try {
                        customLook();
                        customMap();
                        Mod.set(BOARD, "setEnabled", true);
                        Mod.set(BOARD, "setEditorAdvancedOpen", false);
                        Mod.set(SEARCH, "setEnabled", true);
                        s[0] = MenuACases.open(mc);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                    Mod.call(s[0], "focusSearch");
                    ((EditBox) Mod.field(s[0], "searchField")).setValue(want[1]);
                    for (Object r : MenuACases.results(s[0])) {
                        if (MenuACases.tabId(r).equals(want[0]) && !(Boolean) Mod.call(r, "feature")
                                && want[1].equals(Mod.call(r, "label"))) {
                            Mod.call(s[0], "activate", r);
                            return null;
                        }
                    }
                    return "the search has no such row on " + want[0];
                });
                if (why == null) {
                    c.ticks(5);
                    why = c.onClient(mc -> {
                        AbstractWidget lit = (AbstractWidget) Mod.field(s[0], "flashWidget");
                        return lit != null && name(lit).equals(want[1]) ? null
                                : "the hit lit " + (lit == null ? "nothing" : "\"" + name(lit) + "\"");
                    });
                }
                if (why != null) {
                    c.problem("search \"" + want[1] + "\": " + why);
                } else {
                    found++;
                }
            }
            c.note(found + " of " + wanted.size() + " searches opened the card at their own row");
        });
    }

    // ---- 1224-ui-inline-reset ---------------------------------------------------------------------------------------

    static void reset(UiCase c) throws Exception {
        c.check(CardResetCases.ready(c), "the ownership scan never finished");
        framed(c, () -> {
            List<String> bad = c.onClient(mc -> {
                customLook();
                Mod.set(BOARD, "setEnabled", true);
                Mod.set(BOARD, "setHideWhenTab", !(Boolean) Mod.get(BOARD, "isHideWhenTab"));
                Mod.set(BOARD, "setShowMayorPerks", !(Boolean) Mod.get(BOARD, "isShowMayorPerks"));
                Mod.call(Mod.cfg(BOARD), "save");
                Mod.set(SEARCH, "setEnabled", true);
                List<String> out = new ArrayList<>();
                String[][] resets = {{"InventoryThemeTab", INV, "isUseCustomAccent"}, {"CustomScoreboardTab", BOARD, "isHideWhenTab"},
                        {"CustomScoreboardTab", BOARD, "isShowMayorPerks"}};
                Map<String, Object> set = new java.util.HashMap<>();
                for (String[] r : resets) {
                    set.put(r[1] + r[2], Mod.get(r[1], r[2]));
                }
                for (String tab : new String[]{"InventoryThemeTab", "CustomScoreboardTab"}) {
                    Mod.staticCall("gui.CardReset", "reset", MenuACases.leaf(tab));
                }
                for (String[] r : resets) {
                    if (set.get(r[1] + r[2]).equals(Mod.get(r[1], r[2]))) {
                        out.add("Reset on " + r[0] + " left " + r[2] + " at " + Mod.get(r[1], r[2]));
                    }
                }
                return out;
            });
            bad.forEach(c::problem);
        });
    }
}
