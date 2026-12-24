package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.List;

/**
 * 1202-ui-search-split (searchsplit-1202, killer560 12-02: "a more distinct split between the toggleable settings and the
 * subcategory portions"). The search palette lists a "Features" header, the feature hits, a "Settings inside features"
 * header, then the setting hits. For a query with both kinds: features come before every setting, the display rows add
 * exactly one header per group, a click on a header does nothing (search stays open, nothing opens), a click on the last
 * setting row (scrolled to with the wheel) and on the first feature row opens that very tab, the arrow keys skip headers.
 * Screenshots in Amber, Dark and Light.
 */
final class SearchSplit1202Cases {

    static final String[] CASES = {"1202-ui-search-split", "1223-ui-search-no-freeze"};

    private static final String[] QUERIES = {"terminal", "auto", "aura", "map", "dungeon"};

    private SearchSplit1202Cases() {
    }

    private static int num(Screen s, String field) {
        return (Integer) Mod.field(s, field);
    }

    private static void search(Screen s, String q) {
        MenuACases.key(s, InputConstants.KEY_F, InputConstants.MOD_CONTROL);
        MenuACases.type(s, q);
        MenuACases.results(s); // the menu lists the hits when it next draws, or when asked
        Mod.call(s, "layoutPalette");
    }

    private static boolean paletteOpen(Screen s) {
        return (Boolean) Mod.field(s, "paletteOpen");
    }

    /** Scrolls the palette (mouse wheel, as a player would) until display row d is on screen. */
    private static void showRow(Screen s, int d) {
        for (int i = 0; i < 400; i++) {
            int scroll = num(s, "paletteScroll");
            if (d >= scroll && d < scroll + num(s, "palRows")) {
                return;
            }
            s.mouseScrolled(num(s, "palX") + 10, num(s, "palRowsY") + 4, 0, d < scroll ? 1 : -1);
            Mod.call(s, "layoutPalette");
        }
        throw new AssertionError("could not scroll display row " + d + " into view");
    }

    private static void clickRow(Screen s, int d) {
        showRow(s, d);
        MenuACases.press(s, num(s, "palX") + 40, num(s, "palRowsY") + (d - num(s, "paletteScroll")) * 16 + 8);
    }

    private static void shot(UiCase c, String label) {
        Path p = c.ctx().takeScreenshot(Report.fileName(c.name() + "-" + label));
        Report.screenshot(c.name() + "-" + label, p);
        c.note("screenshot " + p);
    }

    static void split(UiCase c) {
        Object menuCfg = Mod.cfg("gui.MenuConfig");
        Object oldTheme = c.onClient(mc -> Mod.call(menuCfg, "getTheme"));
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        try {
            String q = null;
            int nf = 0;
            int ns = 0;
            for (String cand : QUERIES) {
                int[] n = c.onClient(mc -> {
                    search(s, cand);
                    int f = 0;
                    int st = 0;
                    boolean settingSeen = false;
                    for (Object r : MenuACases.results(s)) {
                        if ((Boolean) Mod.call(r, "feature")) {
                            f++;
                            if (settingSeen) {
                                throw new AssertionError("a feature hit comes after a setting hit for '" + cand + "'");
                            }
                        } else {
                            st++;
                            settingSeen = true;
                        }
                    }
                    return new int[]{f, st};
                });
                if (n[0] > 0 && n[1] > 0 && n[0] + n[1] > 12) {
                    q = cand;
                    nf = n[0];
                    ns = n[1];
                    break;
                }
            }
            c.check(q != null, "no query found both feature and setting hits (more than 12 rows)");
            if (q == null) {
                return;
            }
            c.note("query '" + q + "': " + nf + " features, " + ns + " settings");
            final String query = q;
            final int nfeat = nf;
            final int nset = ns;
            c.onClient(mc -> {
                c.check((Integer) Mod.call(s, "palRowCount") == nfeat + nset + 3, "display rows are not hits + 2 headers + a gap row");
                c.check((Integer) Mod.call(s, "palResultAt", 0) == -1, "row 0 is not the Features header");
                c.check((Integer) Mod.call(s, "palResultAt", 1) == 0, "row 1 is not the first feature");
                c.check((Integer) Mod.call(s, "palResultAt", 1 + nfeat) == -3, "no gap row between the features and the Settings header");
                c.check((Integer) Mod.call(s, "palResultAt", 2 + nfeat) == -2, "no Settings header after the gap");
                c.check((Integer) Mod.call(s, "palResultAt", 3 + nfeat) == nfeat, "the first setting does not follow its header");
                c.check((Integer) Mod.call(s, "palResultAt", nfeat + nset + 2) == nfeat + nset - 1, "the last row is not the last hit");
                Object open0 = Mod.call(s, "openFeature");
                clickRow(s, 0);
                c.check(paletteOpen(s) && Mod.call(s, "openFeature") == open0, "a click on the Features header did something");
                clickRow(s, 1 + nfeat);
                c.check(paletteOpen(s) && Mod.call(s, "openFeature") == open0, "a click on the gap row did something");
                clickRow(s, 2 + nfeat);
                c.check(paletteOpen(s) && Mod.call(s, "openFeature") == open0, "a click on the Settings header did something");
                c.check(MenuACases.results(s).size() == nfeat + nset, "a header click changed the results");
                showRow(s, 0);
                return null;
            });
            c.ticks(3);
            shot(c, "amber");
            // keyboard: Down from the last feature lands on the first setting, never on a header
            c.onClient(mc -> {
                for (int i = 0; i < nfeat + nset; i++) {
                    MenuACases.key(s, InputConstants.KEY_UP, 0);
                }
                for (int i = 0; i < nfeat - 1; i++) {
                    MenuACases.key(s, InputConstants.KEY_DOWN, 0);
                }
                c.check((Integer) Mod.field(s, "paletteSel") == nfeat - 1, "Down did not walk the feature rows");
                MenuACases.key(s, InputConstants.KEY_DOWN, 0);
                c.check((Integer) Mod.field(s, "paletteSel") == nfeat, "Down from the last feature skipped or hit a header");
                MenuACases.key(s, InputConstants.KEY_UP, 0);
                c.check((Integer) Mod.field(s, "paletteSel") == nfeat - 1, "Up did not return to the last feature");
                return null;
            });
            for (String theme : new String[]{"DARK", "LIGHT"}) {
                c.onClient(mc -> {
                    Mod.call(menuCfg, "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                    Mod.call(menuCfg, "save");
                    showRow(s, 0);
                    return null;
                });
                c.ticks(3);
                shot(c, theme.toLowerCase());
                c.onClient(mc -> {
                    showRow(s, nfeat + nset + 2);
                    for (int i = 0; i < 400 && num(s, "paletteScroll") < nfeat; i++) {
                        s.mouseScrolled(num(s, "palX") + 10, num(s, "palRowsY") + 4, 0, -1);
                        Mod.call(s, "layoutPalette");
                    }
                    return null;
                });
                c.ticks(3);
                shot(c, theme.toLowerCase() + "-scrolled");
            }
            // clicks after scrolling open the right thing
            Object lastTab = c.onClient(mc -> {
                List<Object> res = MenuACases.results(s);
                Object last = res.get(res.size() - 1);
                clickRow(s, nfeat + nset + 2);
                c.check(!paletteOpen(s), "a click on the last setting row left the search open");
                return Mod.call(last, "tab");
            });
            c.ticks(2);
            c.check(c.onClient(mc -> Mod.call(s, "openFeature")) == lastTab, "the last setting row opened another tab than its own");
            Object firstTab = c.onClient(mc -> {
                search(s, query);
                Object first = MenuACases.results(s).get(0);
                clickRow(s, 1);
                c.check(!paletteOpen(s), "a click on the first feature row left the search open");
                return Mod.call(first, "tab");
            });
            c.ticks(2);
            c.check(c.onClient(mc -> Mod.call(s, "openFeature")) == firstTab, "the first feature row opened another tab than its own");
        } finally {
            c.onClient(mc -> {
                Mod.call(menuCfg, "setTheme", oldTheme);
                Mod.call(menuCfg, "save");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }
}
