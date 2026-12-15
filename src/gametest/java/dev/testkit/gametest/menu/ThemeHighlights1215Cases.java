package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1215-menu-themehl-*: slot highlights that used a fixed color follow the menu theme (theme-highlights-1215). Each case
 * opens the feature's real menu on Amber and on Ocean and reads the color the feature's layer drew
 * ({@code SlotHighlights.drew}, cleared before the menu opens, so a color read back proves a draw): it must be that
 * theme's accent, never the old fixed color, and a color the player picked must stay on Ocean.
 * <ul>
 *   <li>partyfinder: a joinable party (was green).</li>
 *   <li>croesus: an unclaimed run in the run list (was the fixed orange); the Key Chest color by its config value.</li>
 *   <li>bazaar: a 100% filled order in Manage Orders (was green).</li>
 *   <li>loadout: the loadout that is on (was green, no picker); Slot Binds' border by its config value.</li>
 * </ul>
 */
final class ThemeHighlights1215Cases {

    private static final String SH = "util.SlotHighlights";
    private static final String[] THEMES = {"AMBER", "OCEAN"};
    private static final String PF = "partyfinder.PartyFinderOverlayConfig";
    private static final String CR = "croesus.CroesusConfig";
    private static final String BZ = "bazaar.BazaarOrderHelperConfig";
    private static final String LK = "loadoutkeybinds.LoadoutKeybindsConfig";
    private static final String LH = "loadoutkeybinds.LoadoutHighlight";
    private static final String SB = "slotbinds.SlotBindsConfig";

    private ThemeHighlights1215Cases() {
    }

    interface Step {
        void run() throws Exception;
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-themehl-partyfinder", ThemeHighlights1215Cases::partyFinder);
        MenuSuite.test(s, "1215-menu-themehl-croesus", ThemeHighlights1215Cases::croesus);
        MenuSuite.test(s, "1215-menu-themehl-bazaar", ThemeHighlights1215Cases::bazaar);
        MenuSuite.test(s, "1215-menu-themehl-loadout", ThemeHighlights1215Cases::loadout);
    }

    static void partyFinder(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(PF, "Enabled", true).set(PF, "Highlight", true).set(PF, "IgnoreCataRequirement", true)
                    .set(PF, "IgnoreRoleLevel", true).set(PF, "IgnoreOwnRole", true)
                    .set(PF, "JoinableColor", Mod.field(PF, "DEFAULT_JOINABLE_COLOR"));
            followsTheme(c, "Party Finder joinable", "PARTY_FINDER", 0xFFFFAA00, 0x00FF00, () -> {
                MenuKit.reset(c);
                MenuKit.show(c, MenuKit.menu("menus.party-finder"));
                MenuKit.awaitScreen(c, "Party Finder", 100);
                c.waitUntil("PartyFinderOverlay to parse the party in slot 10", mc ->
                        ((Object[]) Mod.field("partyfinder.PartyFinderOverlay", "parties"))[10] != null, 100);
            }, () -> cfg.set(PF, "JoinableColor", 0xFF123456), () -> (Integer) Mod.call(Mod.cfg(PF), "drawnJoinableColor"));
        } finally {
            MenuKit.reset(c);
        }
    }

    static void croesus(Session c) throws Exception {
        try (AutoCloseable w = CroesusStableCases.world(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CR, "RunUnclaimedColor", Mod.field(CR, "DEFAULT_RUN_UNCLAIMED_COLOR"))
                    .set(CR, "ChestKeyColor", Mod.field(CR, "DEFAULT_CHEST_KEY_COLOR"));
            Map<Integer, JsonObject> heads = new LinkedHashMap<>();
            heads.put(10, CroesusColorCases.head("minecraft:green_concrete", "Gnew", "§cNo chests opened yet!", "2d 1h!"));
            JsonObject list = CroesusStableCases.list(heads, Map.of());
            followsTheme(c, "Croesus unclaimed run", "CROESUS_RUN", 0xFFFF8C1A, -1, () -> {
                MenuKit.reset(c);
                CroesusStableCases.showList(c, list, 8);
                byte[] st = c.onClient(mc -> (byte[]) Mod.staticCall("croesus.ChestProfitFeature", "runStatesForTest"));
                c.check(st[10] == 1, "the run in slot 10 is state " + st[10] + ", want 1 (unclaimed)");
            }, () -> cfg.set(CR, "RunUnclaimedColor", 0x123456), () -> (Integer) Mod.call(Mod.cfg(CR), "drawnRunUnclaimedColor"));
            // The Key Chest color, by its value only (its chest view is covered by 903-905 on Amber).
            valueFollows(c, "Croesus Key Chest Color", CR, "ChestKeyColor", "drawnChestKeyColor", 0xFF9A1F);
        } finally {
            MenuKit.reset(c);
        }
    }

    static void bazaar(Session c) throws Exception {
        MenuKit.reset(c);
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("auction.AuctionConfig", "BazaarEnabled", false);
            cfg.set(BZ, "Enabled", true).set(BZ, "HighlightFilled", true).set(BZ, "HighlightOutbid", false)
                    .set(BZ, "HighlightExpired", false).set(BZ, "FilledColor", Mod.field(BZ, "DEFAULT_FILLED_COLOR"));
            BazaarOrderHelperCases.feedPrices(c, 5_000L);
            followsTheme(c, "Order Helper filled order", "BAZAAR_ORDER", 0xFFFF8A1F, 0x55FF55, () -> {
                MenuKit.reset(c);
                MenuKit.show(c, BazaarOrderHelperCases.menu());
                MenuKit.awaitScreen(c, "Your Bazaar Orders", 100);
            }, () -> cfg.set(BZ, "FilledColor", 0x60123456), () -> (Integer) Mod.call(Mod.cfg(BZ), "drawnFilledColor"));
        } finally {
            MenuKit.reset(c);
            c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
        }
    }

    static void loadout(Session c) throws Exception {
        MenuKit.reset(c);
        int was = c.onClient(mc -> ((Number) Mod.staticCall(LH, "lastEquippedLoadout")).intValue());
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(LK, "Enabled", true).set(LK, "HighlightSelected", true);
            c.ctx().runOnClient(mc -> Mod.staticCall(LH, "setLastEquippedForTest", 0));
            Map<Integer, JsonObject> slots = new LinkedHashMap<>();
            slots.put(14, FlipCroesusCases.item("minecraft:iron_chestplate", "§aLoadout 1", "§7Armor: Iron", "", "§eLeft-click to equip!", "§eRight-click to edit"));
            slots.put(15, FlipCroesusCases.item("minecraft:diamond_chestplate", "§aLoadout 2", "§7Armor: Diamond", "", "§eRight-click to edit"));
            followsTheme(c, "Loadout highlight", "LOADOUT", 0xFFFFAA00, 0x55FF55, () -> {
                MenuKit.reset(c);
                MenuKit.show(c, FlipCroesusCases.menu("(1/3) Loadouts", 6, slots, Map.of()));
                MenuKit.awaitScreen(c, "(1/3) Loadouts", 100);
            }, null, null);
            cfg.set(SB, "OverlayColor", 0xFFFFAA00);
            valueFollows(c, "Slot Binds Border Color", SB, "OverlayColor", "drawnOverlayColor", 0xFFFFAA00);
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(LH, "setLastEquippedForTest", was));
            MenuKit.reset(c);
        }
    }

    /**
     * {@code show} on Amber and on Ocean: what {@code layer} drew is the theme's accent for {@code amber}, never
     * {@code old}; then, still on Ocean, {@code pick} sets a color of the player's and that one is drawn.
     */
    private static void followsTheme(Session c, String what, String layer, int amber, int old, Step show, Step pick,
                                     java.util.function.Supplier<Integer> drawnValue) throws Exception {
        Object menuCfg = Mod.cfg("gui.MenuConfig");
        String was = c.onClient(mc -> ((Enum<?>) Mod.call(menuCfg, "getTheme")).name());
        int[] accents = new int[THEMES.length];
        try {
            for (int t = 0; t < THEMES.length; t++) {
                String theme = THEMES[t];
                accents[t] = setTheme(c, theme, amber);
                int drew = drawn(c, layer, show);
                c.note(what + " on " + theme + ": drew " + Integer.toHexString(drew) + ", accent " + Integer.toHexString(accents[t]));
                c.check(drew != 0, what + " drew no highlight on " + theme + " - the feature never acted");
                c.check((drew & 0xFFFFFF) == accents[t], what + " on " + theme + " is " + Integer.toHexString(drew & 0xFFFFFF)
                        + ", not the theme accent " + Integer.toHexString(accents[t]));
                c.check((drew & 0xFFFFFF) != old, what + " on " + theme + " is still the old fixed color");
            }
            c.check(accents[0] != accents[1], "Amber and Ocean gave the same accent: the theme change did not take");
            if (!"CROESUS_RUN".equals(layer)) { // that layer reports its color without the fill's alpha
                steady(c, what, layer);
            }
            if (pick != null) {
                pick.run();
                int value = c.onClient(mc -> drawnValue.get());
                int drew = drawn(c, layer, show);
                c.note(what + " with a picked color on Ocean: drew " + Integer.toHexString(drew));
                c.check((drew & 0xFFFFFF) == 0x123456 && (value & 0xFFFFFF) == 0x123456, what + ": a picked color did not stay on Ocean (drew "
                        + Integer.toHexString(drew) + ", value " + Integer.toHexString(value) + ")");
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(menuCfg, "resetCustom");
                Mod.call(menuCfg, "setTheme", Mod.enumValue("gui.MenuTheme", was));
            });
        }
    }

    /** No pulse: with the menu still open, the fill {@code layer} draws is the same ARGB at four points of the pulse's second. */
    private static void steady(Session c, String what, String layer) {
        Object l = Mod.enumValue(SH + "$Layer", layer);
        int[] seen = new int[4];
        try {
            for (int i = 0; i < seen.length; i++) {
                long at = i * 250L;
                c.ctx().runOnClient(mc -> {
                    pulseClock(at);
                    Mod.staticCall(SH, "drew", l, 0);
                });
                c.ctx().waitTicks(4);
                seen[i] = c.onClient(mc -> (Integer) Mod.staticCall(SH, "drewForTest", l));
            }
        } finally {
            c.ctx().runOnClient(mc -> pulseClock(750L));
        }
        c.note(what + " fill at 0/250/500/750 ms of the pulse: " + Integer.toHexString(seen[0]) + " " + Integer.toHexString(seen[1])
                + " " + Integer.toHexString(seen[2]) + " " + Integer.toHexString(seen[3]));
        c.check(seen[0] != 0, what + " drew nothing while its menu was open - the steady check saw no frame");
        c.check(seen[0] == seen[1] && seen[1] == seen[2] && seen[2] == seen[3], what + " still pulses: its fill changes across frames");
    }

    /** The harness holds the pulse clock at 750 for every case; this moves it. */
    private static void pulseClock(long ms) {
        Mod.setField("util.HighlightPulse", "clockForTest", ms);
    }

    /** A color setting with no menu here: on Ocean its untouched default is the accent, a picked value stays. */
    private static void valueFollows(Session c, String what, String cfgClass, String property, String drawnGetter, int amber) {
        Object menuCfg = Mod.cfg("gui.MenuConfig");
        String was = c.onClient(mc -> ((Enum<?>) Mod.call(menuCfg, "getTheme")).name());
        try {
            int rgb = amber & 0xFFFFFF;
            int amberAccent = setTheme(c, "AMBER", 0xFF000000 | amber);
            int onAmber = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(cfgClass), drawnGetter)) & 0xFFFFFF;
            int accent = setTheme(c, "OCEAN", 0xFF000000 | amber);
            int onOcean = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(cfgClass), drawnGetter)) & 0xFFFFFF;
            c.ctx().runOnClient(mc -> Mod.set(cfgClass, "set" + property, 0xFF123456));
            int picked = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(cfgClass), drawnGetter)) & 0xFFFFFF;
            c.note(what + ": Amber " + Integer.toHexString(onAmber) + ", Ocean " + Integer.toHexString(onOcean) + ", picked "
                    + Integer.toHexString(picked));
            c.check(onAmber == amberAccent && onAmber == rgb, what + " on Amber is " + Integer.toHexString(onAmber));
            c.check(onOcean == accent && onOcean != rgb, what + " on Ocean is " + Integer.toHexString(onOcean)
                    + ", not the theme accent " + Integer.toHexString(accent));
            c.check(picked == 0x123456, what + ": a picked color did not stay on Ocean (" + Integer.toHexString(picked) + ")");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(menuCfg, "resetCustom");
                Mod.call(menuCfg, "setTheme", Mod.enumValue("gui.MenuTheme", was));
            });
        }
    }

    /** Switches the menu theme; returns its accent for {@code amber} (RGB). */
    private static int setTheme(Session c, String theme, int amber) {
        Object menuCfg = Mod.cfg("gui.MenuConfig");
        return c.onClient(mc -> {
            Mod.call(menuCfg, "resetCustom");
            Mod.call(menuCfg, "setTheme", Mod.enumValue("gui.MenuTheme", theme));
            return (Integer) Mod.staticCall("gui.ThemeAccent", "accent", amber) & 0xFFFFFF;
        });
    }

    /** Clears what {@code layer} last drew, runs {@code show}, and returns what it drew since (0 = nothing). */
    private static int drawn(Session c, String layer, Step show) throws Exception {
        Object l = Mod.enumValue(SH + "$Layer", layer);
        try {
            c.ctx().runOnClient(mc -> Mod.staticCall(SH, "drew", l, 0));
        } catch (RuntimeException e) {
            c.check(false, "the mod has no SlotHighlights.drew: its highlights do not report a theme color (" + e + ")");
            return 0;
        }
        show.run();
        c.ctx().getInput().setCursorPos(2, 2);
        c.ctx().waitTicks(8);
        return c.onClient(mc -> (Integer) Mod.staticCall(SH, "drewForTest", l));
    }
}
