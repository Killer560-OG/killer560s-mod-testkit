package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * Mod offbanner-1209 (killer560 12-09: a dimmed style with a banner instead of the switch row inside a card).
 * <p>1209-ui-off-banner: in the real drawer of Dungeon Map (long, rows kept while off), Auto Kick (rows hidden while off) and Dungeon
 * Queue (several independent switches), OFF shows the "OFF: these settings do nothing" banner with a Turn on button and
 * draws the card's rows dimmed; the card's own switch row is gone (the drawer's switch is it; Dungeon Queue keeps its
 * three). Turn on switches the feature on and removes banner and dimming; the drawer's switch turns it off (banner back)
 * and on again. Screenshots of each card off and on. Config files are restored byte for byte.
 */
final class OffBannerCases {

    private OffBannerCases() {
    }

    private static final String BANNER = "OFF: these settings do nothing";

    /** Tab -> its own switch row label (single master) or null (independent switches that stay in the card). */
    private static final Map<String, String> CARDS = new java.util.LinkedHashMap<>();

    static {
        CARDS.put("LiveMapTab", "Dungeon Map");
        CARDS.put("AutoKickTab", "Auto Kick");
        CARDS.put("DungeonQueueTab", null);
    }

    static void offBanner(UiCase c) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            for (Map.Entry<String, String> e : CARDS.entrySet()) {
                card(c, e.getKey(), e.getValue());
            }
            census(c);
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    /**
     * 1215-ui-off-banner-live (mod streamer-option-1215): Streamer Mode and Dungeons Autopilot are set while their switch
     * is off (Streamer Mode hides its own card while on; the Autopilot switch is a run that is never saved), so their OFF
     * drawer shows no banner, no Turn on button and no dimmed row, and Streamer Mode's Option row still steps. Dungeon Map
     * keeps its banner. Cheat jar only.
     */
    static void liveWhileOff(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.note("legit jar: both cards are cheat only, skipped");
            return;
        }
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            for (String tabName : new String[]{"StreamerModeTab", "AutoClearTab", "LiveMapTab"}) {
                boolean live = !"LiveMapTab".equals(tabName);
                String[] off = openOff(c, tabName);
                c.note(tabName + " OFF: " + String.join(", ", off));
                c.check("false".equals(off[0]), tabName + ": could not switch it off first");
                String want = live ? "0" : "1";
                c.check(want.equals(off[1]) && want.equals(off[2]), tabName + " OFF: banner/Turn on " + off[1] + "/" + off[2]
                        + ", wanted " + want);
                c.check(live ? "0".equals(off[3]) : Integer.parseInt(off[3]) >= 5, tabName + " OFF: dimmed rows " + off[3]);
                if ("StreamerModeTab".equals(tabName)) {
                    String before = c.onClient(mc -> optionRow(McCompat.screen(mc), true));
                    c.ctx().waitTicks(2);
                    String after = c.onClient(mc -> optionRow(McCompat.screen(mc), false));
                    c.note("Streamer Mode Option while OFF: " + before + " -> " + after);
                    c.check(before.startsWith("Option: ") && after.startsWith("Option: ") && !before.equals(after),
                            "Streamer Mode OFF: the Option row did not step (" + before + " -> " + after + ")");
                    Boolean nowOn = c.onClient(mc -> MenuACases.freshMaster(MenuACases.leaf(tabName)));
                    c.check(Boolean.FALSE.equals(nowOn),
                            "Streamer Mode switched on by stepping its Option");
                }
                shot(c, tabName.replace("Tab", "").toLowerCase(java.util.Locale.ROOT) + "-off");
                c.onClient(mc -> {
                    McCompat.setScreen(mc, null);
                    return null;
                });
            }
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    /** Streamer Mode's Option row label, "(inactive)" appended when it cannot be pressed; pressed first when asked. */
    private static String optionRow(Screen s, boolean press) {
        for (AbstractWidget w : MenuACases.paneRows(s)) {
            String l = ModScreenDriver.label(w);
            if (l.startsWith("Option: ")) {
                if (!w.active || !w.visible) {
                    return l + " (inactive)";
                }
                if (press) {
                    Mod.call(w, "press");
                }
                return l;
            }
        }
        return "no Option row";
    }

    /** Switches {@code tabName} off, opens its drawer and returns {@link #state}. */
    private static String[] openOff(UiCase c, String tabName) throws Exception {
        c.onClient(mc -> {
            Object tab = MenuACases.leaf(tabName);
            for (int i = 0; i < 4 && Boolean.TRUE.equals(MenuACases.freshMaster(tab)); i++) {
                Mod.staticCall("gui.FeatureCards", "toggle", tab, (Runnable) () -> { });
            }
            try {
                Mod.call(MenuACases.open(mc), "openFeature", tab);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return null;
        });
        c.ctx().waitTicks(3);
        return c.onClient(mc -> state(McCompat.screen(mc), null));
    }

    private static void card(UiCase c, String tabName, String ownSwitch) throws Exception {
        String slug = tabName.replace("Tab", "").toLowerCase(java.util.Locale.ROOT);
        // Start OFF.
        c.onClient(mc -> {
            Object tab = MenuACases.leaf(tabName);
            for (int i = 0; i < 4 && Boolean.TRUE.equals(MenuACases.freshMaster(tab)); i++) {
                Mod.staticCall("gui.FeatureCards", "toggle", tab, (Runnable) () -> { });
            }
            try {
                Mod.call(MenuACases.open(mc), "openFeature", tab);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return null;
        });
        c.ctx().waitTicks(3);
        String[] off = c.onClient(mc -> state(McCompat.screen(mc), ownSwitch));
        c.note(tabName + " OFF: " + String.join(", ", off));
        c.check("false".equals(off[0]), tabName + ": could not switch it off first");
        c.check("1".equals(off[1]), tabName + " OFF: banner count " + off[1]);
        c.check("1".equals(off[2]), tabName + " OFF: Turn on buttons " + off[2]);
        c.check(Integer.parseInt(off[3]) >= ("LiveMapTab".equals(tabName) ? 5 : 0), tabName + " OFF: dimmed rows " + off[3]);
        c.check("0".equals(off[4]), tabName + " OFF: its own switch row is still in the card");
        if (ownSwitch == null) {
            c.check(Integer.parseInt(off[5]) >= 2, tabName + " OFF: independent switches in the card " + off[5]);
        }
        shot(c, slug + "-off");

        // Turn on.
        String pressed = c.onClient(mc -> {
            for (AbstractWidget w : MenuACases.paneRows(McCompat.screen(mc))) {
                if ("Turn on".equals(ModScreenDriver.label(w))) {
                    Mod.call(w, "press");
                    return "pressed";
                }
            }
            return "no Turn on button";
        });
        c.ctx().waitTicks(3);
        String[] on = c.onClient(mc -> state(McCompat.screen(mc), ownSwitch));
        c.note(tabName + " after Turn on (" + pressed + "): " + String.join(", ", on));
        c.check("true".equals(on[0]), tabName + ": Turn on did not switch it on");
        c.check("0".equals(on[1]) && "0".equals(on[2]) && "0".equals(on[3]), tabName + " ON: banner/button/dimmed " + on[1]
                + "/" + on[2] + "/" + on[3]);
        c.check("0".equals(on[4]), tabName + " ON: its own switch row is in the card");
        shot(c, slug + "-on");

        // The drawer's switch: off (banner back), then on (gone).
        String[] viaDrawerOff = c.onClient(mc -> {
            Mod.call(McCompat.screen(mc), "pressDrawerMaster");
            return state(McCompat.screen(mc), ownSwitch);
        });
        c.check("false".equals(viaDrawerOff[0]) && "1".equals(viaDrawerOff[1]), tabName + " drawer switch OFF: "
                + String.join(", ", viaDrawerOff));
        String[] viaDrawerOn = c.onClient(mc -> {
            Mod.call(McCompat.screen(mc), "pressDrawerMaster");
            return state(McCompat.screen(mc), ownSwitch);
        });
        c.check("true".equals(viaDrawerOn[0]) && "0".equals(viaDrawerOn[1]) && "0".equals(viaDrawerOn[3]),
                tabName + " drawer switch ON: " + String.join(", ", viaDrawerOn));
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
    }

    /** {feature on, banners, Turn on buttons, dimmed rows, own switch rows, switch rows}. Client thread. */
    @SuppressWarnings("unchecked")
    private static String[] state(Screen s, String ownSwitch) {
        Object tab = Mod.field(s, "openFeature");
        Boolean master = MenuACases.freshMaster(tab);
        int banners = 0, turnOn = 0, own = 0, switches = 0;
        for (AbstractWidget w : MenuACases.paneRows(s)) {
            String l = ModScreenDriver.label(w);
            if (w.getClass().getSimpleName().equals("PaintedPanel") && BANNER.equals(w.getMessage().getString())) {
                banners++;
            }
            if ("Turn on".equals(l)) {
                turnOn++;
            }
            if (w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch")) {
                switches++;
                String row = w.getMessage().getString().replaceAll("§.", "");
                int colon = row.indexOf(':');
                if (ownSwitch != null && (colon < 0 ? row : row.substring(0, colon)).trim().equalsIgnoreCase(ownSwitch)) {
                    own++;
                }
            }
        }
        Object pane = Mod.field(s, "contentPane");
        int dimmed = 0;
        try {
            dimmed = pane == null ? 0 : ((Set<Object>) Mod.field(pane, "dimmed")).size();
        } catch (Throwable t) {
            dimmed = 0;
        }
        return new String[]{String.valueOf(master), String.valueOf(banners), String.valueOf(turnOn),
                String.valueOf(dimmed), String.valueOf(own), String.valueOf(switches)};
    }

    /** Counts every tab by what the drawer does with its switch: one switch alone on its line (row dropped, banner
     *  while off), one switch sharing its line (row kept), several switches (kept, banner only while all off), none. */
    @SuppressWarnings("unchecked")
    private static void census(UiCase c) {
        String counts = c.onClient(mc -> {
            ModScreenDriver d;
            try {
                MenuACases.open(mc);
                d = new ModScreenDriver(mc);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            java.util.List<ModScreenDriver.Node> flat = new java.util.ArrayList<>();
            ModScreenDriver.flatten(d.tree(), flat);
            int dropped = 0, shared = 0, several = 0, none = 0;
            java.util.List<String> sharedNames = new java.util.ArrayList<>();
            for (ModScreenDriver.Node n : flat) {
                try {
                    java.util.List<AbstractWidget> built = (java.util.List<AbstractWidget>) Mod.call(n.tab(), "searchScanWidgets");
                    java.util.List<?> parts = (java.util.List<?>) n.tab().getClass().getMethod("masterToggles", java.util.List.class).invoke(n.tab(), built);
                    if (parts.isEmpty()) {
                        none++;
                    } else if (parts.size() > 1) {
                        several++;
                    } else {
                        AbstractWidget m = (AbstractWidget) parts.get(0);
                        boolean alone = true;
                        for (AbstractWidget w : built) {
                            if (w != m && w.getY() < m.getY() + m.getHeight() && m.getY() < w.getY() + w.getHeight()) {
                                alone = false;
                            }
                        }
                        if (alone) {
                            dropped++;
                        } else {
                            shared++;
                            sharedNames.add(n.path());
                        }
                    }
                } catch (Throwable t) {
                    none++;
                }
            }
            return "tabs " + flat.size() + ": one switch dropped " + dropped + ", one switch sharing its line " + shared
                    + " " + sharedNames + ", several switches kept " + several + ", no switch " + none;
        });
        c.note("census " + counts);
        System.out.println("[1209-ui-off-banner] census " + counts);
    }

    private static void shot(UiCase c, String label) {
        Path p = c.ctx().takeScreenshot(Report.fileName(c.name() + "-" + label));
        Report.screenshot(c.name(), p);
    }
}
