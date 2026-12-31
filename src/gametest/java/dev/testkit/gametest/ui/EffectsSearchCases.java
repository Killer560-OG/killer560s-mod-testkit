package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1102-ui-hide-effects-* and 1102-ui-search-queries (mod effects-search-1102, killer560 2026-11-02: "find if there is a
 * way to hide these effects as well" and "i keep searching for things we have and I cant find them").
 * <ul>
 *   <li>hide-effects: with six effects on the player, the inventory's effects panel (right of the inventory) is drawn
 *       with Hide Potion Effects OFF and not drawn with it ON, with the Inventory Theme off and on alike - by pixels
 *       against a frame with no effects, and by the mixin's own drawn/canceled counters.</li>
 *   <li>hide-effects-hud: with no screen, Hide Effect Icons (HUD) OFF draws the top-right effect icons and ON does not
 *       (pixels and the HUD layer's counters).</li>
 *   <li>hide-effects-config: defaults (panel hidden, icons shown); an old Inventory Theme file saying
 *       "hidePotionEffects": false does not bring the panel back; both switches survive a save and reload and
 *       ProfileManager.reloadAllConfigs re-reads the file; the Hide Potion Effects card sits in Items with both rows,
 *       each with a tooltip, its switch standing for both, and a press flips and saves.</li>
 *   <li>search-queries: each query of {@link #QUERIES} lists its intended card (an exact card name among the first
 *       three results); a keystroke after the first is matched from memory, each well under the bound.</li>
 * </ul>
 */
final class EffectsSearchCases {

    static final String[] CASES = {"1102-ui-hide-effects", "1102-ui-hide-effects-hud", "1102-ui-hide-effects-config",
            "1102-ui-search-queries", "1102-ui-search-commands", "1102-ui-search-readme", "1125-ui-search-switch-fresh", "1205-modules-registry",
            "1205-modules-activities", "1205-modules-autohooks", "1206-modules-libdungeon", "1206-modules-libitems",
            "1206-modules-libsocial", "1206-modules-libscanner", "1206-modules-cheat2", "1206-modules-sim", "1206-modules-libmovement", "1206-modules-mainmenu", "1206-modules-hiders", "1206-modules-libinventory", "1206-modules-libmarket", "1209-modules-cosmetics", "1206-modules-ap3", "1206-modules-blinkiw"};

    private static final String CFG = "hideeffects.HideEffectsConfig";
    private static final String FEAT = "hideeffects.HideEffectsFeature";
    private static final String THEME = "inventorytheme.InventoryThemeConfig";

    private EffectsSearchCases() {
    }

    private static boolean present(UiCase c) {
        if (!Mod.has(CFG)) {
            c.skipCase("the jar has no Hide Potion Effects card (mod effects-search-1102)");
            return false;
        }
        return true;
    }

    private static Object cfg() {
        return Mod.cfg(CFG);
    }

    private static long counter(String field) {
        return ((Number) Mod.field(FEAT, field)).longValue();
    }

    private static Path path(String cls) {
        return (Path) Mod.field(cls, "CONFIG_PATH");
    }

    private static byte[] read(Path p) {
        try {
            return Files.exists(p) ? Files.readAllBytes(p) : null;
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void write(Path p, byte[] b) {
        try {
            if (b == null) {
                Files.deleteIfExists(p);
            } else {
                Files.createDirectories(p.getParent());
                Files.write(p, b);
            }
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void command(UiCase c, String cmd) {
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        c.onClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
                } finally {
                    done.set(true);
                }
            });
            return null;
        });
        for (int i = 0; i < 100 && !done.get(); i++) {
            c.ticks(1);
        }
    }

    private static final String[] EFFECTS = {"strength 7", "haste 0", "jump_boost 5", "regeneration 8", "night_vision 1",
            "absorption 0"};

    /** For the HUD case: no Night Vision (it brightens the whole world, so a frame without it differs everywhere) and
     *  no Absorption (it adds hearts). */
    private static final String[] HUD_EFFECTS = {"strength 7", "haste 0", "jump_boost 5", "regeneration 8"};

    private static void giveEffects(UiCase c) {
        giveEffects(c, EFFECTS, true);
    }

    /** {@code hideParticles} true also hides the HUD icon: vanilla's MobEffectInstance(effect, duration, amplifier, ambient,
     *  visible) takes showIcon from visible, so the HUD case gives them with particles (its first run drew no icons). */
    private static void giveEffects(UiCase c, String[] effects, boolean hideParticles) {
        for (String e : effects) {
            String[] p = e.split(" ");
            command(c, "effect give @a minecraft:" + p[0] + " 9999 " + p[1] + " " + hideParticles);
        }
        for (int i = 0; i < 100 && c.onClient(mc -> mc.player.getActiveEffects().size()) < effects.length; i++) {
            c.ticks(1);
        }
    }

    private static void clearEffects(UiCase c) {
        command(c, "effect clear @a");
        for (int i = 0; i < 100 && c.onClient(mc -> mc.player.getActiveEffects().size()) > 0; i++) {
            c.ticks(1);
        }
    }

    private static BufferedImage shot(UiCase c, String suffix) {
        c.onClient(mc -> {
            McCompat.clearChatAndToasts(mc);
            return null;
        });
        c.ticks(4);
        try {
            String name = c.name() + "-" + suffix;
            Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
            dev.testkit.harness.Report.screenshot(name, taken);
            return javax.imageio.ImageIO.read(taken.toFile());
        } catch (Exception e) {
            throw new AssertionError(UiCase.describe(e), e);
        }
    }

    private static int changed(BufferedImage a, BufferedImage b, int[] box) {
        int n = 0;
        for (int y = Math.max(0, box[1]); y <= Math.min(Math.min(a.getHeight(), b.getHeight()) - 1, box[3]); y++) {
            for (int x = Math.max(0, box[0]); x <= Math.min(Math.min(a.getWidth(), b.getWidth()) - 1, box[2]); x++) {
                if (MapHeadCases.changed(a.getRGB(x, y), b.getRGB(x, y))) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Opens the inventory and returns the pixel box right of it (where the effects panel goes), or null. */
    private static int[] openInventory(UiCase c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, new InventoryScreen(mc.player));
            return null;
        });
        c.ticks(5);
        return c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            if (!(s instanceof AbstractContainerScreen<?>)) {
                return null;
            }
            double px = mc.getWindow().getWidth() / (double) s.width;
            int left = (Integer) R.get(s, "leftPos");
            int top = (Integer) R.get(s, "topPos");
            int w = (Integer) R.get(s, "imageWidth");
            int h = (Integer) R.get(s, "imageHeight");
            return new int[]{(int) Math.ceil((left + w + 1) * px), (int) (top * px), mc.getWindow().getWidth() - 1,
                    (int) ((top + h) * px)};
        });
    }

    private static void closeScreen(UiCase c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ticks(2);
    }

    // ---- 1102-ui-hide-effects ---------------------------------------------------------------------------------------

    static void panel(UiCase c) {
        if (!present(c)) {
            return;
        }
        Path hp = path(CFG);
        Path tp = path(THEME);
        byte[] hideSaved = read(hp);
        byte[] themeSaved = read(tp);
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        Object cfg = cfg();
        Object theme = Mod.cfg(THEME);
        try {
            HudEditorCases.setWindow(c, 854, 480, 2);
            clearEffects(c);
            int[] box = openInventory(c);
            String screen = c.onClient(mc -> String.valueOf(McCompat.screen(mc) == null ? null
                    : McCompat.screen(mc).getClass().getSimpleName()));
            if (box == null) {
                c.problem("no inventory screen opened (" + screen + ")");
                return;
            }
            c.note("screen " + screen + "; effects panel area px " + box[0] + "," + box[1] + ".." + box[2] + "," + box[3]);
            BufferedImage none = shot(c, "no-effects");
            closeScreen(c);
            giveEffects(c);
            int effects = c.onClient(mc -> mc.player.getActiveEffects().size());
            c.check(effects >= EFFECTS.length, "the player has " + effects + " effect(s), want " + EFFECTS.length);
            for (boolean themeOn : new boolean[]{false, true}) {
                for (boolean hide : new boolean[]{false, true}) {
                    c.onClient(mc -> {
                        Mod.call(theme, "setEnabled", themeOn);
                        Mod.call(cfg, "setHidePotionEffects", hide);
                        return null;
                    });
                    long hid0 = counter("panelHiddenFrames");
                    long shown0 = counter("panelShownFrames");
                    openInventory(c);
                    String tag = "theme-" + (themeOn ? "on" : "off") + "-hide-" + (hide ? "on" : "off");
                    BufferedImage img = shot(c, tag);
                    long hid = counter("panelHiddenFrames") - hid0;
                    long shown = counter("panelShownFrames") - shown0;
                    closeScreen(c);
                    int diff = changed(none, img, box);
                    c.note(String.format(Locale.ROOT, "%s: %d px changed right of the inventory against no effects; panel"
                            + " frames canceled %d, drawn %d", tag, diff, hid, shown));
                    if (hide) {
                        c.check(diff < 40, tag + ": the effects panel still drew (" + diff + " px changed)");
                        c.check(hid > 0 && shown == 0, tag + ": the panel was not canceled (canceled " + hid + ", drawn " + shown + ")");
                    } else {
                        c.check(diff > 400, tag + ": the effects panel did not draw (" + diff + " px changed) - the hidden"
                                + " checks would be vacuous");
                        c.check(shown > 0 && hid == 0, tag + ": the panel was not drawn by vanilla (canceled " + hid
                                + ", drawn " + shown + ")");
                    }
                }
            }
        } finally {
            closeScreen(c);
            clearEffects(c);
            write(hp, hideSaved);
            write(tp, themeSaved);
            c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                Mod.staticCall(THEME, "load");
                return null;
            });
            HudEditorCases.setWindow(c, window[0], window[1], gui);
        }
    }

    // ---- 1102-ui-hide-effects-hud -----------------------------------------------------------------------------------

    static void hud(UiCase c) {
        if (!present(c)) {
            return;
        }
        Path hp = path(CFG);
        byte[] hideSaved = read(hp);
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        Object cfg = cfg();
        try {
            HudEditorCases.setWindow(c, 854, 480, 2);
            closeScreen(c);
            clearEffects(c);
            BufferedImage none = shot(c, "no-effects");
            giveEffects(c, HUD_EFFECTS, false);
            int w = none.getWidth();
            // Vanilla's icons: 24 px squares from the top right, a row for beneficial and one for harmful effects.
            int[] box = {w - 2 * 25 * HUD_EFFECTS.length - 2, 0, w - 1, 2 * 60};
            int[] diffs = new int[2];
            long[][] frames = new long[2][2];
            for (int i = 0; i < 2; i++) {
                boolean hide = i == 1;
                c.onClient(mc -> {
                    Mod.call(cfg, "setHideEffectIcons", hide);
                    return null;
                });
                long h0 = counter("hudHiddenFrames");
                long s0 = counter("hudShownFrames");
                BufferedImage img = shot(c, "icons-hide-" + (hide ? "on" : "off"));
                diffs[i] = changed(none, img, box);
                // The effects' own particles drift past the camera and can land in the box (a legit run read 7030 px with
                // the icons hidden, 2026-11-03). Icons are static and particles move, so the ON check keeps the lowest of
                // three shots.
                for (int k = 2; hide && k <= 3 && diffs[i] >= 40; k++) {
                    diffs[i] = Math.min(diffs[i], changed(none, shot(c, "icons-hide-on-" + k), box));
                }
                frames[i][0] = counter("hudHiddenFrames") - h0;
                frames[i][1] = counter("hudShownFrames") - s0;
                c.note(String.format(Locale.ROOT, "Hide Effect Icons %s: %d px changed in the top right against no effects;"
                        + " HUD layer frames hidden %d, drawn %d", hide ? "ON" : "OFF", diffs[i], frames[i][0], frames[i][1]));
            }
            c.check(diffs[0] > 150, "with Hide Effect Icons OFF the effect icons did not draw (" + diffs[0] + " px) - the"
                    + " hidden check would be vacuous");
            c.check(frames[0][1] > 0 && frames[0][0] == 0, "OFF: the HUD layer did not hand the icons to vanilla");
            c.check(diffs[1] < 40, "with Hide Effect Icons ON the icons still drew (" + diffs[1] + " px)");
            c.check(frames[1][0] > 0 && frames[1][1] == 0, "ON: the HUD layer did not hide the icons");
        } finally {
            clearEffects(c);
            write(hp, hideSaved);
            c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return null;
            });
            HudEditorCases.setWindow(c, window[0], window[1], gui);
        }
    }

    // ---- 1102-ui-hide-effects-config --------------------------------------------------------------------------------

    static void config(UiCase c) {
        if (!present(c)) {
            return;
        }
        Path hp = path(CFG);
        Path tp = path(THEME);
        byte[] hideSaved = read(hp);
        byte[] themeSaved = read(tp);
        try {
            // Defaults: a new install hides neither (both switches OFF).
            write(hp, null);
            Object fresh = c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return cfg();
            });
            c.check(!(Boolean) Mod.call(fresh, "isHidePotionEffectsRaw"), "a new install hides the effects panel");
            c.check(!(Boolean) Mod.call(fresh, "isHideEffectIconsRaw"), "a new install hides the HUD effect icons");

            // The old key in the Inventory Theme's file is not read.
            write(tp, "{\"enabled\":false,\"hidePotionEffects\":true,\"themeChoiceMigrated\":true}".getBytes(StandardCharsets.UTF_8));
            write(hp, null);
            boolean afterOld = c.onClient(mc -> {
                Mod.staticCall(THEME, "load");
                Mod.staticCall(CFG, "load");
                return (Boolean) Mod.call(cfg(), "isHidePotionEffectsRaw");
            });
            c.check(!afterOld, "an old Inventory Theme file with hidePotionEffects true was read");

            // Both switches survive a save and a reload, and a profile apply's reloadAllConfigs re-reads the file.
            c.onClient(mc -> {
                Object x = cfg();
                Mod.call(x, "setHidePotionEffects", false);
                Mod.call(x, "setHideEffectIcons", true);
                Mod.call(x, "save");
                Mod.staticCall(CFG, "load");
                return null;
            });
            Object back = cfg();
            c.check(!(Boolean) Mod.call(back, "isHidePotionEffectsRaw") && (Boolean) Mod.call(back, "isHideEffectIconsRaw"),
                    "the switches did not survive a save and reload");
            String file = new String(read(hp), StandardCharsets.UTF_8);
            c.note("saved " + hp.getFileName() + ": " + file.replaceAll("\\s+", " "));
            c.check(hp.toString().replace('\\', '/').contains("/killer560/"), "the file is not under config/killer560: " + hp);
            write(hp, "{\"hidePotionEffects\":true,\"hideEffectIcons\":false}".getBytes(StandardCharsets.UTF_8));
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
            Object reloaded = cfg();
            c.check((Boolean) Mod.call(reloaded, "isHidePotionEffectsRaw") && !(Boolean) Mod.call(reloaded, "isHideEffectIconsRaw"),
                    "ProfileManager.reloadAllConfigs did not re-read the Hide Potion Effects file");

            // The card: in Items, beside Inventory Theme, both rows with tooltips, its switch standing for both.
            String why = c.onClient(mc -> {
                try {
                    Object tab = MenuACases.leaf("HidePotionEffectsTab");
                    String cat = MenuACases.name(MenuACases.category(tab));
                    if (!"Items".equals(cat)) {
                        return "the card is in " + cat + ", not Items";
                    }
                    @SuppressWarnings("unchecked")
                    List<AbstractWidget> built = (List<AbstractWidget>) tab.getClass()
                            .getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                            .invoke(tab, 10, 10, 330, (Runnable) () -> { });
                    List<String> labels = new ArrayList<>();
                    for (AbstractWidget w : built) {
                        labels.add(ModScreenDriver.label(w));
                    }
                    c.note("Hide Potion Effects rows: " + labels);
                    if (built.size() != 2 || !labels.get(0).startsWith("Hide Potion Effects")
                            || !labels.get(1).startsWith("Hide Effect Icons (HUD)")) {
                        return "the rows are not Hide Potion Effects, Hide Effect Icons (HUD): " + labels;
                    }
                    for (String l : labels) {
                        String cut = l.substring(0, l.indexOf(':')).trim();
                        String tip = (String) Mod.staticCall("gui.SettingTooltips", "describe", "Items", cut);
                        if (tip == null || tip.isBlank()) {
                            return "the row " + cut + " has no tooltip";
                        }
                    }
                    List<?> masters = (List<?>) Mod.call(tab, "masterToggles", built);
                    if (masters.size() != 2) {
                        return "the card's switch stands for " + masters.size() + " row(s), want 2";
                    }
                    Object x = cfg();
                    boolean was = (Boolean) Mod.call(x, "isHidePotionEffectsRaw");
                    ModScreenDriver.press(built.get(0));
                    Mod.staticCall(CFG, "load");
                    boolean now = (Boolean) Mod.call(cfg(), "isHidePotionEffectsRaw");
                    if (now == was) {
                        return "pressing Hide Potion Effects did not flip and save it (" + was + " -> " + now + ")";
                    }
                    return null;
                } catch (Throwable t) {
                    return UiCase.describe(t);
                }
            });
            if (why != null) {
                c.problem(why);
            }
        } finally {
            write(hp, hideSaved);
            write(tp, themeSaved);
            c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                Mod.staticCall(THEME, "load");
                return null;
            });
        }
    }

    // ---- 1102-ui-search-queries -------------------------------------------------------------------------------------

    /** query, then "!" for an exact card name (must be in the first three results), then the tab ids any of which counts. */
    static final String[][] QUERIES = {
            {"potion", "", "HidePotionEffectsTab"},
            {"duplicate class", "", "KitCheckTab"},
            {"effects", "", "HidePotionEffectsTab"},
            {"hide effects", "", "HidePotionEffectsTab"},
            {"hide potion effects", "!", "HidePotionEffectsTab"},
            {"potion effects", "", "HidePotionEffectsTab"},
            {"star mob", "", "MobEspTab"},
            {"starred", "", "MobEspTab"},
            {"starred mobs", "", "MobEspTab"},
            {"wither esp", "", "MobEspTab"},
            {"mob esp", "", "MobEspTab"},
            {"dungeon esp", "", "MobEspTab"},
            {"dungeon mob highlight", "", "MobEspTab"},
            {"esp", "", "MobEspTab"},
            {"mob highlight", "", "MobEspTab"},
            {"bat esp", "", "MobEspTab"},
            {"dungeon map", "!", "LiveMapTab"},
            {"map", "", "LiveMapTab"},
            {"secret waypoints", "!", "SecretWaypointsTab"},
            {"secret waypoint", "", "SecretWaypointsTab"},
            {"secret marker", "", "SecretWaypointsTab"},
            {"chat keybinds", "!", "CommandKeybindsTab"},
            {"chat commands", "", "CommandKeybindsTab"},
            {"chat hotkey", "", "CommandKeybindsTab"},
            {"custom commands", "!", "CustomCommandsTab"},
            {"command shortcuts", "", "CustomCommandsTab"},
            {"reparty", "", "CustomCommandsTab"},
            {"zpew", "", "ZeroPingEtherwarpTab"},
            {"etherwarp overlay", "!", "EtherwarpOverlayTab"},
            {"ew overlay", "", "EtherwarpOverlayTab"},
            {"terminal solver", "!", "TerminalSolverTab"},
            {"terms", "", "TerminalSolverTab", "TerminalTimersTab", "AutoTerminalTab"},
            {"simon says", "!", "SimonSaysTab"},
            {"blood camp", "!", "BloodCampTab"},
            {"hide players", "!", "HidePlayersTab"},
            {"player hider", "", "HidePlayersTab"},
            {"scoreboard", "", "CustomScoreboardTab"},
            {"fullbright", "", "DisplayOptionsTab"},
            {"brightness", "", "DisplayOptionsTab"},
            {"night vision", "", "DisplayOptionsTab"},
            {"fps", "", "LagDisplayTab"},
            {"performance hud", "!", "LagDisplayTab"},
            {"chest sounds", "", "SecretTab", "SecretClickedTab"},
            {"mute chest", "", "SecretTab", "SecretClickedTab"},
            {"click sounds", "!", "ClickSoundsTab"},
            {"auction house", "!", "AuctionHouseTab"},
            {"ah", "", "AuctionHouseTab", "FlipperTab", "AhPriceCopierTab", "AhPriceButtonsTab"},
            {"flipper", "!", "FlipperTab"},
            {"bazaar flip", "", "FlipperTab"},
            {"ah flip", "", "FlipperTab"},
            {"auction flip", "", "FlipperTab"},
            {"bazaar", "!", "BazaarTab"},
            {"bz", "", "BazaarTab", "FlipperTab"},
            {"inventory theme", "!", "InventoryThemeTab"},
            {"inv search", "", "InventorySearchTab"},
            {"rarity backgrounds", "", "ItemRarityTab"},
            {"split timers", "!", "SplitTimersTab"},
            {"splits", "", "SplitTimersTab"},
            {"leap menu", "!", "LeapMenuTab"},
            {"spirit leap", "", "LeapMenuTab", "FastLeapTab"},
            {"crosshair", "", "CrosshairTab"},
            {"free look", "", "FreelookTab"},
            {"chat copy", "", "CopyChatTab"},
            {"party finder", "", "CustomPartyFinderTab", "DungeonQueueTab"},
            {"health bar", "", "HealthAndManaBarsTab"},
            {"hp bar", "", "HealthAndManaBarsTab"},
            {"mana", "", "HealthAndManaBarsTab"},
            {"streamer", "", "StreamerModeTab"},
            {"discord", "", "DiscordRpcTab"},
            {"youtube", "", "ShortsTab"},
            {"hoppity", "", "ChocolateFactoryTab"},
            {"chest profit", "", "CroesusTab"},
            {"storage", "", "StorageOverlayTab", "StorageSearchTab"},
            {"pets", "", "PetWheelTab"},
            {"livid", "", "LividSolverTab"},
            {"water board", "", "WaterSolverTab"},
            {"creeper beams", "", "BeamsSolverTab"},
            {"tic tac toe", "", "TicTacToeSolverTab"},
            {"gyro", "", "GyroOverlayTab"},
            {"class colour", "", "ClassColorsTab"},
            {"teammate glow", "", "TeammatesTab"},
            {"fairy souls", "", "PathfindingTab", "AutoFairySoulsTab"},
            {"boss health", "!", "BossHealthTab"},
            {"motion blur", "!", "MotionBlurTab"},
            // cheat jar only (skipped where the card is not in the menu)
            {"auto routes", "!", "AutoRoutesTab"},
            {"trigger bot", "", "SecretAuraTab", "TerminalTriggerbotTab", "GoldorTriggerbotTab", "ThornTab",
                    "AutoSimonSaysTab", "AutoBloodCampTab"},
            {"auto terms", "", "AutoTerminalTab"},
            {"breaker aura", "!", "BreakerAuraTab"},
            // killer560 2026-11-02: "i search invsort and the inventory sorter doesnt show up even tho it is the command"
            {"invsort", "!", "InventorySorterTab"},
            {"/invsort", "!", "InventorySorterTab"},
            // killer560 2026-12-06: spacing variants and typos find the card (menusearch-fuzzy-1206)
            {"auto pilot", "", "AutoClearTab"},
            {"auto-pilot", "", "AutoClearTab"},
            {"autopilot", "", "AutoClearTab"},
            {"autopliot", "", "AutoClearTab"},
            {"autopilto", "", "AutoClearTab"},
            {"blood rush", "", "BloodRushHelperTab"},
            {"bloodrush", "", "BloodRushHelperTab"},
            {"bloodrsh", "", "BloodRushHelperTab"},
            {"fast leap", "", "FastLeapTab"},
            {"fastleap", "", "FastLeapTab"},
            {"fast lepa", "", "FastLeapTab"},
            {"fast_leap", "", "FastLeapTab"},
            {"inv sorter", "!", "InventorySorterTab"},
            {"inventorysorter", "!", "InventorySorterTab"},
            {"inventroy sorter", "!", "InventorySorterTab"},
            {"inventory sorer", "!", "InventorySorterTab"},
            {"terminl solver", "!", "TerminalSolverTab"},
            {"secrt waypoints", "!", "SecretWaypointsTab"},
            {"bloodcamp", "!", "BloodCampTab"},
            {"simon sayz", "!", "SimonSaysTab"},
    };

    /**
     * Bytes a keystroke after the first may allocate at its leanest: half as much again as the hungriest one does. A search that does
     * its work twice or reads the tabs again needs more, however busy the PC is; its time doubles from other clients alone.
     */
    private static final long KEY_BYTES = 600_000;
    /** Nanoseconds such a key may take at its quickest: for a search that got far slower without allocating more. */
    private static final long KEY_NANOS = 200_000_000;

    private record Found(int index, String line) {
    }

    static void searchQueries(UiCase c) {
        boolean hasEngine = Mod.has("gui.MenuSearch");
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        int[] counts = new int[3]; // ran, passed, skipped
        List<String> table = new ArrayList<>();
        List<Long> keys = new ArrayList<>();
        Map<String, Long> quickest = new LinkedHashMap<>(); // what was typed -> nanoseconds of its quickest try
        Map<String, Long> leanest = new LinkedHashMap<>(); // what was typed -> bytes of its leanest try
        int buildsBefore = hasEngine ? ((Number) Mod.field("gui.MenuSearch", "indexBuilds")).intValue() : 0;
        long[] worstKey = {0};
        long[] firstKey = {0};
        try {
            Map<String, Object> leafById = c.onClient(mc -> {
                Map<String, Object> m = new LinkedHashMap<>();
                for (Object t : MenuACases.leaves()) {
                    m.put(t.getClass().getSimpleName(), t);
                }
                return m;
            });
            for (String[] q : QUERIES) {
                List<String> want = new ArrayList<>();
                for (int i = 2; i < q.length; i++) {
                    if (leafById.containsKey(q[i])) {
                        want.add(q[i]);
                    }
                }
                if (want.isEmpty()) {
                    counts[2]++;
                    table.add("SKIP  '" + q[0] + "' - no " + q[2] + " in this jar's menu");
                    continue;
                }
                counts[0]++;
                Found f = c.onClient(mc -> {
                    setSearch(s, q[0]);
                    List<?> results = MenuACases.results(s);
                    StringBuilder top = new StringBuilder();
                    int at = -1;
                    for (int i = 0; i < results.size(); i++) {
                        Object r = results.get(i);
                        String id = MenuACases.tabId(r);
                        if (i < 3) {
                            top.append(i == 0 ? "" : " | ").append(Mod.call(r, "label")).append(" @ ").append(id);
                        }
                        if (at < 0 && want.contains(id)) {
                            at = i;
                        }
                    }
                    return new Found(at, results.size() + " result(s); top: " + top);
                });
                boolean exact = "!".equals(q[1]);
                boolean ok = f.index() >= 0 && (!exact || f.index() < 3);
                if (ok) {
                    counts[1]++;
                }
                table.add((ok ? "PASS  " : "FAIL  ") + "'" + q[0] + "' -> " + String.join("/", want) + " at "
                        + (f.index() < 0 ? "none" : "#" + (f.index() + 1)) + (exact ? " (exact: top 3)" : "") + "; "
                        + f.line());
                // problem, not check: every query runs, so the report lists them all (the before/after table).
                if (!ok) c.problem("search '" + q[0] + "' does not list " + String.join(" or ", want)
                        + (exact ? " in its first three results" : "") + " (" + (f.index() < 0 ? "absent" : "#" + (f.index() + 1)) + ")");
            }
            // Timing: type a few queries one character at a time, as the box does; the first key reads every tab. Four times
            // over, because a 99th percentile of fewer than 100 keys is just the worst one.
            String[] typed = {"wither esp", "hide potion effects", "secret waypoints", "chat keybinds"};
            for (int turn = 0; turn < 4 * typed.length; turn++) {
                String q = typed[turn % typed.length];
                c.onClient(mc -> {
                    setSearch(s, "");
                    return null;
                });
                for (int i = 1; i <= q.length(); i++) {
                    String prefix = q.substring(0, i);
                    long[] cost = keyCost(c, s, prefix);
                    long ns = cost[0];
                    if (i == 1) {
                        firstKey[0] = Math.max(firstKey[0], ns);
                    } else {
                        worstKey[0] = Math.max(worstKey[0], ns);
                        keys.add(ns);
                        quickest.merge(prefix, ns, Math::min);
                        leanest.merge(prefix, cost[1], Math::min);
                    }
                }
            }
            // A key costs what its best try did: load, a cold JIT and garbage collection only ever add to it.
            Map.Entry<String, Long> slowest = Collections.max(quickest.entrySet(), Map.Entry.comparingByValue());
            Map.Entry<String, Long> hungriest = Collections.max(leanest.entrySet(), Map.Entry.comparingByValue());
            String engine = hasEngine ? String.format(Locale.ROOT, "; index build %.1f ms (%s builds), last query %.2f ms",
                    ((Number) Mod.field("gui.MenuSearch", "lastIndexNanos")).longValue() / 1e6,
                    Mod.field("gui.MenuSearch", "indexBuilds"),
                    ((Number) Mod.field("gui.MenuSearch", "lastQueryNanos")).longValue() / 1e6) : "; old search (no MenuSearch)";
            keys.sort(null);
            c.note(String.format(Locale.ROOT, "keystroke timing: first key %.1f ms, worst later key %.1f ms%s",
                    firstKey[0] / 1e6, worstKey[0] / 1e6, engine));
            c.note(String.format(Locale.ROOT, "%d later keys: median %.1f ms, 99th percentile %.1f ms; '%s' takes %.1f ms at its quickest, "
                            + "'%s' allocates %d KB at its leanest", keys.size(), keys.get(keys.size() / 2) / 1e6,
                    keys.get(keys.size() * 99 / 100) / 1e6, slowest.getKey(), slowest.getValue() / 1e6, hungriest.getKey(),
                    hungriest.getValue() / 1000));
            // 0 or less: this Java does not count them.
            c.check(hungriest.getValue() > 0 && hungriest.getValue() < KEY_BYTES, String.format(Locale.ROOT,
                    "keystrokes after the first: '%s' allocates %d KB (bound %d): the search does more work per key, or the menu grew",
                    hungriest.getKey(), hungriest.getValue() / 1000, KEY_BYTES / 1000));
            c.check(slowest.getValue() < KEY_NANOS && worstKey[0] < 500_000_000L, String.format(Locale.ROOT,
                    "keystrokes after the first: '%s' takes %.1f ms at its quickest (bound %d ms), worst key %.1f ms (bound 500 ms)",
                    slowest.getKey(), slowest.getValue() / 1e6, KEY_NANOS / 1_000_000, worstKey[0] / 1e6));
            if (hasEngine) {
                int builds = ((Number) Mod.field("gui.MenuSearch", "indexBuilds")).intValue() - buildsBefore;
                c.check(builds <= 1 + 4 * typed.length, "the search read every tab " + builds
                        + " times: once for the queries and once per typed query is enough, a later key must not");
            }
            c.check(firstKey[0] < 3_000_000_000L, String.format(Locale.ROOT, "the first keystroke took %.1f ms (bound 3 s)",
                    firstKey[0] / 1e6));
        } finally {
            c.onClient(mc -> {
                setSearch(s, "");
                McCompat.setScreen(mc, null);
                return null;
            });
            for (String line : table) {
                c.note(line);
            }
            c.note(String.format(Locale.ROOT, "queries: %d ran, %d found their card, %d skipped (card not in this jar)",
                    counts[0], counts[1], counts[2]));
        }
        c.check(counts[0] >= 30, "only " + counts[0] + " queries ran - the list or the menu is not what it should be");
    }

    // ---- 1125-ui-search-switch-fresh ----------------------------------------------------------------------------------

    private static final String[] SWITCH_QUERIES = {"hide potion effects", "auto routes", "terminal", "esp", "auto", "dungeon", "map"};

    /** Every feature result row of {@code q}: the switch state the row would draw (FeatureCards.state), by tab id. */
    private static Map<String, Object[]> rowStates(Screen s, String q) {
        setSearch(s, "");
        setSearch(s, q);
        Map<String, Object[]> out = new LinkedHashMap<>();
        for (Object r : MenuACases.results(s)) {
            if (!(Boolean) Mod.call(r, "feature")) {
                continue;
            }
            Object tab = Mod.call(r, "tab");
            out.put(tab.getClass().getSimpleName(), new Object[]{tab, Mod.staticCall("gui.FeatureCards", "state", tab)});
        }
        return out;
    }

    /** The truth the card reads: the tab's switch built fresh from the live config (null = no switch). */
    private static Boolean truth(Object tab) {
        Object m = Mod.staticCall("gui.FeatureCards", "masterSwitch", tab, null);
        return m == null ? null : (Boolean) Mod.call(m, "isOn");
    }

    /**
     * killer560 (2026-11-25): "it shows my auto routes as off but if i click on it then it is actually toggled on". A setting
     * changed outside the menu's own switches (keybind, command, profile) left the search rows' cached switch states old.
     * Every query lists its rows once, a setting is changed behind the menu's back, the queries run again: each row's
     * switch must equal the card's own read, and pressing a row's switch flips the setting and both agree afterwards.
     */
    static void searchSwitchFresh(UiCase c) {
        if (!present(c)) {
            return;
        }
        Object cfg = cfg();
        boolean was = (Boolean) Mod.call(cfg, "isHidePotionEffectsRaw");
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        try {
            Map<String, Boolean> before = new LinkedHashMap<>();
            for (String q : SWITCH_QUERIES) {
                Map<String, Object[]> rows = c.onClient(mc -> rowStates(s, q));
                rows.forEach((id, v) -> before.put(id, (Boolean) v[1]));
            }
            c.onClient(mc -> {
                Mod.call(cfg, "setHidePotionEffects", !was);
                return null;
            });
            int checked = 0;
            Object hideTab = null;
            for (String q : SWITCH_QUERIES) {
                Map<String, Object[]> rows = c.onClient(mc -> rowStates(s, q));
                for (Map.Entry<String, Object[]> e : rows.entrySet()) {
                    Boolean truth = c.onClient(mc -> truth(e.getValue()[0]));
                    checked++;
                    if (e.getKey().equals("HidePotionEffectsTab")) {
                        hideTab = e.getValue()[0];
                    }
                    c.check(java.util.Objects.equals(truth, e.getValue()[1]), "search '" + q + "' row " + e.getKey()
                            + " shows " + e.getValue()[1] + " but the card reads " + truth);
                }
            }
            c.check(checked >= 20, "only " + checked + " switch rows were compared - the queries found too little");
            c.check(hideTab != null, "the Hide Potion Effects row never showed in the results");
            if (hideTab != null) {
                Object tab = hideTab;
                boolean cfgNow = (Boolean) Mod.call(cfg, "isHidePotionEffectsRaw");
                c.check(cfgNow != was, "the setting did not change behind the menu");
                Boolean pressed = c.onClient(mc -> (Boolean) Mod.staticCall("gui.FeatureCards", "toggle", tab, null));
                boolean after = (Boolean) Mod.call(cfg, "isHidePotionEffectsRaw");
                c.check(after == was, "pressing the row's switch did not flip the setting (" + cfgNow + " -> " + after + ")");
                c.check(java.util.Objects.equals(pressed, truth(tab)),
                        "after the press the row shows " + pressed + " but the card reads " + truth(tab));
                c.note("compared " + checked + " rows over " + SWITCH_QUERIES.length + " queries; Hide Potion Effects card "
                        + before.get("HidePotionEffectsTab") + " -> changed behind the menu -> pressed -> " + pressed);
            }
        } finally {
            c.onClient(mc -> {
                Mod.call(cfg, "setHidePotionEffects", was);
                setSearch(s, "");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    // ---- 1102-ui-search-commands --------------------------------------------------------------------------------------

    /** The first result index (or -1) whose tab is {@code id}, after typing {@code q}. */
    private static int rank(Screen s, String q, String id) {
        setSearch(s, q);
        List<?> results = MenuACases.results(s);
        for (int i = 0; i < results.size(); i++) {
            if (MenuACases.tabId(results.get(i)).equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 1205-modules-activities (mod modsplit-3b-1205): every feature other code asks about answers the core activity
     *  registry under its id, and an auto puzzle marked as working reads as running for the group and for itself only. */
    static void modulesActivities(UiCase c) {
        final String act = "modules.Activities";
        final String puz = "autopuzzles.AutoPuzzleActivity";
        boolean hasLabel = false;
        if (Mod.has(act)) {
            for (java.lang.reflect.Method m : Mod.cls(act).getMethods()) {
                hasLabel |= m.getName().equals("label");
            }
        }
        if (!hasLabel || !Mod.has(puz)) {
            c.skipCase(!hasLabel ? "the jar's activity registry has no feature ids (before modsplit-3b-1205)"
                    : "the jar has no auto puzzles (a core-only jar)");
            return;
        }
        for (String id : new String[] {"ap3", "autoroutes", "autoroutes.rotation", "autoroutes.mimic", "autoclear",
                "autosecret", "mapwarps", "blinkcharge", "shortwalk", "bazaarflip", "autosell", "storagescan",
                "loadoutswap", "maskswap", "leap", "autopuzzles", "autopuzzles.icefill", "autopuzzles.water"}) {
            c.check(!"".equals(Mod.staticCall(act, "label", id)), "no activity is registered as '" + id + "'");
            c.check(!Boolean.TRUE.equals(c.onClient(mc -> Mod.staticCall(act, "isRunning", id))),
                    "'" + id + "' reads as running at the menu");
        }
        c.check("".equals(Mod.staticCall(act, "label", "zz-not-there")), "an absent activity has a label");
        String got = c.onClient(mc -> {
            Mod.staticCall(puz, "release", "testkit");
            String before = "" + Mod.staticCall(act, "isRunning", "autopuzzles");
            Mod.staticCall(puz, "note", "Water");
            String during = Mod.staticCall(puz, "isWorking") + "/" + Mod.staticCall(act, "isRunning", "autopuzzles")
                    + "/" + Mod.staticCall(act, "isRunning", "autopuzzles.water")
                    + "/" + Mod.staticCall(act, "isRunning", "autopuzzles.icefill")
                    + "/" + Mod.staticCall(act, "label", "autopuzzles") + "/" + Mod.staticCall(puz, "what");
            Mod.staticCall(puz, "release", "testkit");
            String after = Mod.staticCall(act, "isRunning", "autopuzzles") + "/" + Mod.staticCall(act, "isRunning", "autopuzzles.water");
            return before + " | " + during + " | " + after;
        });
        c.check("false | true/true/true/false/Auto Water/Auto Water | false/false".equals(got),
                "a marked auto puzzle did not read through the registry as itself: " + got);
        c.note("activities: 18 ids registered and idle; a Water mark read as autopuzzles + autopuzzles.water only (" + got + ")");
    }

    /** 1206-modules-libscanner (mod libscanner-1206): the room scanner's hooks in the dungeon library are answered by the
     *  features the way they answered inside the map: the scan consumers (a solver switched on joins the list), the sim's
     *  state, rooms and dummy levers, Clear Wither Doors' real blocks, the map's Keep Chunks Loaded, and the reset / tick /
     *  sim floor hooks set by legacy; the HUD and the map-click cells left the scanner class. */
    static void modulesLibScanner(UiCase c) {
        final String lm = "livemap.LiveMapFeature";
        if (!Mod.has("livemap.MapHooks")) {
            c.skipCase("the room scanner is not in the dungeon library (before libscanner-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            String before = (String) Mod.staticCall(lm, "scanConsumers");
            String with;
            try (AutoCloseable on = Mod.with("puzzlesolvers.BoulderSolverConfig", "Enabled", true)) {
                with = (String) Mod.staticCall(lm, "scanConsumers");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            if (!java.util.Arrays.asList(with.split(",")).contains("Boulder")) bad.append(" boulder-not-listed:").append(with);
            boolean live = Boolean.TRUE.equals(Mod.get("livemap.LiveMapConfig", "isEnabled"));
            if (java.util.Arrays.asList(before.split(",")).contains("LiveMap") != live) bad.append(" livemap:").append(before);
            if (!Mod.staticCall("secrets.DungeonState", "simActive").equals(Mod.staticCall("roomsim.SimState", "isActive"))) bad.append(" sim");
            if (((java.util.function.IntSupplier) Mod.field("secrets.DummyLevers", "simVersion")).getAsInt()
                    != (Integer) Mod.staticCall("roomsim.SimRoomIndex", "version")) bad.append(" simVersion");
            @SuppressWarnings("unchecked")
            java.util.function.ToIntFunction<String> state = (java.util.function.ToIntFunction<String>) Mod.field(lm, "simRoomState");
            if (state.applyAsInt("Zz Room") != (Integer) Mod.staticCall("roomsim.SimRoomState", "stateFor", "Zz Room")) bad.append(" roomState");
            if (mc.level != null && mc.player != null) {
                @SuppressWarnings("unchecked")
                java.util.function.BiFunction<Object, Object, Object> real = (java.util.function.BiFunction<Object, Object, Object>) Mod.field(lm, "realBlock");
                net.minecraft.core.BlockPos pos = mc.player.blockPosition().below();
                if (!real.apply(mc.level, pos).equals(Mod.staticCall("doorhelpers.ClearWitherDoors", "real", mc.level, pos))) bad.append(" realBlock");
            }
            Object live2 = Mod.cfg("livemap.LiveMapConfig");
            boolean keep = ((java.util.function.BooleanSupplier) Mod.field("chunkcache.ChunkCacheManager", "mapKeepsChunks")).getAsBoolean();
            boolean keepRaw = ((java.util.function.BooleanSupplier) Mod.field("chunkcache.ChunkCacheManager", "mapKeepsChunksRaw")).getAsBoolean();
            if (keep != Boolean.TRUE.equals(Mod.call(live2, "isKeepChunksLoaded"))
                    || keepRaw != (Boolean.TRUE.equals(Mod.call(live2, "isKeepChunksLoadedRaw")) && Boolean.TRUE.equals(Mod.call(live2, "isInteractiveMapEnabledRaw")))) {
                bad.append(" keepChunks");
            }
            for (String hook : List.of("onReset", "dungeonTick", "simFloor", "simRoomState", "realBlock")) {
                String set = Mod.field(lm, hook).getClass().getName();
                if (!set.contains("MapHooks") && !set.contains("roomsim.SimModule")) bad.append(" ").append(hook).append("-not-legacy");
            }
            String levers = Mod.field("secrets.DummyLevers", "simRooms").getClass().getName();
            if (!levers.contains("MapHooks") && !levers.contains("roomsim.SimModule")) bad.append(" simRooms-not-legacy");
            if (Mod.has("livemap.LiveMapFeature$LiveMapHudElement") || !Mod.has("livemap.LiveMapHudElement")) bad.append(" hud-class");
            Object hud = Mod.staticCall("hud.HudElementRegistry", "byId", "live_map");
            if (hud == null || !hud.getClass().getName().endsWith("livemap.LiveMapHudElement")) bad.append(" hud-registered:").append(hud);
            return bad.length() == 0 ? "ok consumers=" + before + " boulder=" + with : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "a room scanner hook does not answer as its feature does: " + r);
        c.note("libscanner: " + r);
    }

    /** 1206-modules-hiders (mod menumisc2-1206): Pack Disabler and Object Hider (with Hide Players) are their own modules;
     *  their cards come from them once each, the pack switch the item library reads and the entity hider Teammates asks are
     *  set by them and answer as the classes do, and their tooltips and blurbs come from the modules. */
    static void modulesHiders(UiCase c) {
        if (!Mod.has("packdisabler.PackDisablerModule") || !Mod.has("objecthider.ObjectHiderModule")) {
            c.skipCase("Pack Disabler and Object Hider are not their own modules (before menumisc2-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            for (String id : new String[]{"packdisabler", "objecthider"}) {
                if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", id))) bad.append(" not-present:").append(id);
            }
            java.util.Map<String, Integer> want = new java.util.LinkedHashMap<>();
            want.put("PackDisablerTab", 0);
            want.put("ObjectHiderTab", 0);
            want.put("HidePlayersTab", 0);
            for (Object t : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                want.computeIfPresent(t.getClass().getSimpleName(), (k, v) -> v + 1);
            }
            want.forEach((k, v) -> {
                if (v != 1) bad.append(" leaves:").append(k).append("=").append(v);
            });
            Object hidden = Mod.field("objecthider.ObjectHiderConfig", "hidesEntity");
            if (!hidden.getClass().getName().contains("ObjectHiderModule")) bad.append(" hidesEntity:").append(hidden.getClass().getName());
            boolean packs = Boolean.TRUE.equals(Mod.staticCall("interop.DetectedMods", "isPackDisablerActive"))
                    || Boolean.TRUE.equals(Mod.staticCall("packdisabler.PackDisabler", "isActive"));
            if (!Boolean.valueOf(packs).equals(Mod.staticCall("itembrowser.SkyblockItemStackFactory", "packsOff"))) bad.append(" packsOff");
            if (!"How close an orb must be to stay visible, 1-20 blocks.".equals(Mod.staticCall("modules.Modules", "tooltip", "keep radius"))) bad.append(" tooltip");
            if (!"Hides other players by rule.".equals(Mod.staticCall("modules.Modules", "blurb", "HidePlayersTab"))) bad.append(" blurb");
            return bad.length() == 0 ? "ok hider modules" : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the Pack Disabler / Object Hider modules do not answer as before: " + r);
        c.note("hiders: " + r);
    }

    /** 1209-modules-cosmetics (mod ms1209-cosmetics-1209): Player Cosmetics, Nickhider and Trail are one module and Held Item
     *  Transform another; each card comes from its module once, the tooltips and blurbs come from their menu.json, and the
     *  config files sit in the folders the module registered. */
    static void modulesCosmetics(UiCase c) {
        if (!Mod.has("supporters.CosmeticsModule") || !Mod.has("helditem.HeldItemModule")) {
            c.skipCase("Player Cosmetics and Held Item Transform are not their own modules (before ms1209-cosmetics-1209)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            for (String id : new String[]{"cosmetics", "helditem"}) {
                if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", id))) bad.append(" not-present:").append(id);
            }
            java.util.Map<String, Integer> want = new java.util.LinkedHashMap<>();
            for (String t : new String[]{"CosmeticsTab", "NickhiderTab", "TrailTab", "HeldItemTab"}) {
                want.put(t, 0);
            }
            for (Object t : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                want.computeIfPresent(t.getClass().getSimpleName(), (k, v) -> v + 1);
            }
            want.forEach((k, v) -> {
                if (v != 1) bad.append(" leaves:").append(k).append("=").append(v);
            });
            if (!"Shows other supporters' custom names and scale; turn off to see everyone's real name.".equals(
                    Mod.staticCall("modules.Modules", "tooltip", "toggle global cosmetics"))) bad.append(" tooltip");
            if (!"Name, size, trail and mob looks.".equals(Mod.staticCall("modules.Modules", "blurb", "CosmeticsTab"))) bad.append(" blurb");
            if (!"Moves and sizes held items.".equals(Mod.staticCall("modules.Modules", "blurb", "HeldItemTab"))) bad.append(" blurb2");
            String[][] folders = {{"killer560smod-trail.json", "interface/trail"}, {"killer560smod-ribbontrail.json", "interface/ribbontrail"},
                    {"killer560smod-supporters.json", "social/supporters"}, {"killer560smod-namechanger.json", "social/namechanger"},
                    {"killer560smod-helditem.json", "interface/helditem"}};
            for (String[] f : folders) {
                String p = String.valueOf(Mod.staticCall("util.ModPaths", "config", f[0])).replace('\\', '/');
                if (!p.endsWith("/" + f[1] + "/" + f[0])) bad.append(" path:").append(f[0]).append("=").append(p);
            }
            return bad.length() == 0 ? "ok cosmetics modules" : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the cosmetics modules do not answer as before: " + r);
        c.note("cosmetics: " + r);
    }

    /** 1206-modules-libinventory (mod libinv-1206): the storage page readers, cache and settings are the inventory library
     *  and the Storage Overlay is its own module on it; the readers answer as before, the overlay's card comes from the
     *  module once, and the library's hooks are answered by the overlay, Storage Item Search and legacy and act. */
    static void modulesLibInventory(UiCase c) {
        if (!Mod.has("storageoverlay.StoragePages") || !Mod.has("storageoverlay.StorageOverlayModule")) {
            c.skipCase("the jar has no inventory library (before mod libinv-1206)");
            return;
        }
        final String pages = "storageoverlay.StoragePages";
        final String feat = "storageoverlay.StorageOverlayFeature";
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            // A library registers nothing; it is only in the jar or not.
            if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "installed", "lib-inventory"))) bad.append(" not-installed:lib-inventory");
            if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", "storageoverlay"))) bad.append(" not-present:storageoverlay");
            int leaves = 0;
            for (Object t : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                if (t.getClass().getSimpleName().equals("StorageOverlayTab")) leaves++;
            }
            if (leaves != 1) bad.append(" leaves:StorageOverlayTab=").append(leaves);
            // the readers
            String prefix = (String) Mod.staticCall(pages, "accountProfilePrefix");
            if (prefix == null || prefix.indexOf('|') < 0) bad.append(" prefix:").append(prefix);
            if (!(prefix + "|enderchest_3").equals(Mod.staticCall(pages, "storageKeyForTitle", "Ender Chest (3/9)"))) bad.append(" key-ec");
            if (!(prefix + "|backpack_5").equals(Mod.staticCall(pages, "storageKeyForTitle", "Jumbo Backpack (Slot #5)"))) bad.append(" key-bp");
            if (Mod.staticCall(pages, "storageKeyForTitle", "Large Chest") != null) bad.append(" key-chest");
            if (!Boolean.TRUE.equals(Mod.staticCall(pages, "isStoragePageTitle", "Ender Chest (1/9)"))
                    || Boolean.TRUE.equals(Mod.staticCall(pages, "isStoragePageTitle", "Storage"))) bad.append(" page-title");
            if (!"Backpack #5".equals(Mod.staticCall(pages, "defaultLabelFor", prefix + "|backpack_5", prefix))) bad.append(" label");
            if (!Integer.valueOf(9).equals(Mod.staticCall("storageoverlay.StoragePageSlots", "enderChestSlot", 1))) bad.append(" slot");
            // the overlay's answers, and that they reach the overlay
            Object overlay = Mod.staticCall(pages, "overlay");
            if (!overlay.getClass().getName().contains("StorageOverlayModule")) bad.append(" overlay:").append(overlay.getClass().getName());
            Object focusWas = Mod.field(feat, "focusKey");
            Mod.call(overlay, "setFocus", "libinv-case");
            if (!"libinv-case".equals(Mod.field(feat, "focusKey"))) bad.append(" focus-not-set");
            Mod.setField(feat, "focusKey", focusWas);
            Mod.call(overlay, "highlightItem", "libinv-case", 4, 1L);
            if (!"libinv-case".equals(Mod.field(feat, "highlightKey")) || !Integer.valueOf(4).equals(Mod.field(feat, "highlightIndex"))) bad.append(" highlight-not-set");
            Mod.setField(feat, "highlightKey", null);
            Mod.setField(feat, "highlightIndex", -1);
            Mod.setField(feat, "pendingScrollKey", null);
            // the overlay owns a storage title exactly while its switch is on
            Object cfg = Mod.cfg("storageoverlay.StorageOverlayConfig");
            boolean was = Boolean.TRUE.equals(Mod.field(cfg, "enabled"));
            for (boolean on : new boolean[]{true, false}) {
                Mod.call(cfg, "setEnabled", on);
                boolean enabled = Boolean.TRUE.equals(Mod.call(cfg, "isEnabled"));
                if (!Boolean.valueOf(enabled).equals(Mod.staticCall(pages, "overlayOn"))) bad.append(" overlayOn@").append(on);
                if (!Boolean.valueOf(enabled).equals(Mod.staticCall(pages, "overlayHides", "Ender Chest (2/9)"))) bad.append(" hides@").append(on);
                if (Boolean.TRUE.equals(Mod.staticCall(pages, "overlayHides", "Large Chest"))) bad.append(" hides-chest@").append(on);
            }
            Mod.call(cfg, "setEnabled", was);
            // the hooks the other features answer
            if (Mod.field(pages, "scan") == null) bad.append(" no-scan");
            if (Mod.field(pages, "searchOpener") == null) bad.append(" no-search-opener");
            for (String hook : new String[]{"itemTooltip", "searchBarRect", "gridMarks"}) {
                String by = Mod.field(pages, hook).getClass().getName();
                // Auto Reclaim answers gridMarks from its own module (ms1210-items-c6).
                boolean own = hook.equals("gridMarks") && (by.contains("AutoReclaimModule")
                        || !Mod.isCheat() && by.contains("StoragePages")); // Auto Reclaim is cheat only
                if (!own && !by.matches(".*(Legacy|Feature)InventoryHooks.*")) bad.append(" ").append(hook).append(":").append(by);
            }
            if (!"Scan All".equals(Mod.staticCall(feat, "scanButtonLabel"))) bad.append(" scan-label");
            // the click invoker is core's now and still on every container screen
            if (!Mod.cls("util.mixin.SlotClickInvoker").isAssignableFrom(
                    net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class)) bad.append(" invoker");
            if (Mod.has("storageoverlay.mixin.SlotClickInvoker")) bad.append(" old-invoker");
            if (!"How many storage panels sit side by side.".equals(Mod.staticCall("modules.Modules", "tooltip", "storage overlay/columns"))) bad.append(" tooltip");
            if (!"Ender Chests in a grid.".equals(Mod.staticCall("modules.Modules", "blurb", "StorageOverlayTab"))) bad.append(" blurb");
            return bad.length() == 0 ? "ok inventory library, prefix parts " + prefix.split("\\|").length : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the inventory library / Storage Overlay module do not answer as before: " + r);
        c.note("libinventory: " + r);
    }

    /** 1206-modules-mainmenu (mod menumisc-1206): the main menu, menu themes and fonts are one module; what the menu,
     *  the intro, accounts, Home and the Profile Viewer ask of it comes through UiHooks, the three Menu Theme sections and
     *  the main menu's tooltips come from the module, and the hooks answer as the classes do. */
    static void modulesMainMenu(UiCase c) {
        if (!Mod.has("mainmenu.MainMenuModule")) {
            c.skipCase("the main menu is not its own module (before menumisc-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", "mainmenu"))) bad.append(" not-present");
            Object hook = Mod.field("gui.UiHooks", "mainMenu");
            if (!Boolean.TRUE.equals(Mod.call(hook, "installed"))) bad.append(" hook-not-installed");
            Object cfg = Mod.staticCall("mainmenu.MainMenuThemeConfig", "getInstance");
            if (!Mod.call(hook, "hidePauseIcons").equals(Mod.call(cfg, "isHidePauseIcons"))) bad.append(" pauseIcons");
            String[] styles = (String[]) Mod.call(hook, "styles");
            if (styles.length < 2) bad.append(" styles:").append(styles.length);
            int style = (Integer) Mod.call(hook, "style");
            boolean on = Boolean.TRUE.equals(Mod.call(cfg, "isEnabled"));
            if (on != (style >= 0)) bad.append(" style:").append(style).append("/").append(on);
            if (Mod.call(hook, "themedSwitch", 0, 0, 200) == null) bad.append(" themedSwitch");
            if (((List<?>) Mod.field("gui.UiHooks", "themeSections")).size() != 3) bad.append(" sections");
            Object assets = Mod.field("gui.UiHooks", "assets");
            if (assets == null || Mod.field("util.aimbank.TurnBank", "assets") != assets) bad.append(" assets");
            for (String f : new String[]{"fontVersion", "titleColours", "sceneChip"}) {
                if (!Mod.field("gui.UiHooks", f).getClass().getName().contains("MainMenuModule")) bad.append(" ").append(f);
            }
            String tip = String.valueOf(Mod.staticCall("modules.Modules", "tooltip", "menu theme/font"));
            if (!tip.startsWith("The font text is drawn in")) bad.append(" tooltip:").append(tip);
            if (Mod.staticCall("modules.Modules", "tooltip", "themed main menu") == null) bad.append(" tooltip2");
            return bad.length() == 0 ? "ok mainmenu module styles=" + styles.length : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the main menu module does not answer as the main menu did: " + r);
        c.note("mainmenu: " + r);
    }

    /** 1206-modules-sim (mod sim-1206): the Dungeon Sim is its own module, loaded at its old boot place: present, its
     *  hooks answer as the sim classes do (state, room state, run, keys, menu), the models it shares with Auto Clear, Auto
     *  Superboom and AP3 (dashes, Superboom reach, P3 gates) give the sim's own numbers, the hooks it sets in the libraries
     *  and core come from it, and its card, tooltips, blurb and command owners come from the module's menu.json. */
    static void modulesSim(UiCase c) {
        if (!Mod.has("roomsim.SimModule")) {
            c.skipCase("the sim is not its own module (before sim-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            final String h = "dungeon.SimHooks";
            if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", "sim"))) bad.append(" not-present");
            if (!Boolean.TRUE.equals(Mod.staticCall(h, "installed"))) bad.append(" hooks-not-installed");
            String[][] same = {{"isActive", "roomsim.SimState", "isActive"}, {"isGeneratedFloor", "roomsim.SimState", "isGeneratedFloor"},
                    {"runStarted", "roomsim.SimRun", "hasStarted"}, {"runArmed", "roomsim.SimRun", "isArmed"},
                    {"keysHeld", "roomsim.SimDoors", "keysHeld"}, {"arrivalHolding", "roomsim.SimArrival", "holding"},
                    {"mapHeldForTest", "roomsim.SimKeyRoom", "mapHeldForTest"}};
            for (String[] s : same) {
                if (!String.valueOf(Mod.staticCall(h, s[0])).equals(String.valueOf(Mod.staticCall(s[1], s[2])))) bad.append(" ").append(s[0]);
            }
            if (!Mod.staticCall(h, "canAct", mc).equals(Mod.staticCall("roomsim.SimState", "canAct", mc))) bad.append(" canAct");
            if (!Mod.staticCall(h, "roomState", "Zz Room").equals(Mod.staticCall("roomsim.SimRoomState", "stateFor", "Zz Room"))) bad.append(" roomState");
            if (!Mod.staticCall(h, "puzzleDy", "Zz Room").equals(Mod.staticCall("roomsim.SimRoomPuzzles", "dyFor", "Zz Room"))) bad.append(" puzzleDy");
            if (!Mod.staticCall("secrets.DungeonState", "simActive").equals(Mod.staticCall("roomsim.SimState", "isActive"))) bad.append(" dungeonState");
            net.minecraft.core.BlockPos gate = new net.minecraft.core.BlockPos(100, 120, 122);
            if (!Mod.staticCall("dungeon.P3Gates", "near", gate, 1.5).equals(1) || !Mod.staticCall("bosssim.BossGates", "near", gate, 1.5).equals(1)) bad.append(" gates");
            net.minecraft.core.BlockPos hit = new net.minecraft.core.BlockPos(10, 70, 10);
            Object boom = Mod.staticCall("dungeon.DashModel", "boomPoint", hit, net.minecraft.core.Direction.UP);
            if (!boom.equals(Mod.staticCall("roomsim.SimItems", "boomPoint", hit, net.minecraft.core.Direction.UP))
                    || !Boolean.TRUE.equals(Mod.staticCall("dungeon.DashModel", "boomInReach", boom, hit.above(2)))
                    || Boolean.TRUE.equals(Mod.staticCall("dungeon.DashModel", "boomInReach", boom, hit.above(5)))) bad.append(" boom");
            if (mc.level != null && mc.player != null) {
                Object a = Mod.staticCall("dungeon.DashModel", "dashTarget", mc.level, mc.player, 8.0);
                Object b = Mod.staticCall("roomsim.SimAbilities", "dashTarget", mc.level, mc.player, 8.0);
                if (!java.util.Objects.equals(a, b)) bad.append(" dash:").append(a).append("/").append(b);
            }
            for (Object[] f : new Object[][]{{"livemap.LiveMapFeature", "simFloor"}, {"livemap.LiveMapFeature", "simRoomState"},
                    {"secrets.DummyLevers", "simRooms"}, {"secrets.DummyLevers", "simVersion"}, {"util.ServerCommands", "localServer"}}) {
                String set = Mod.field((String) f[0], (String) f[1]).getClass().getName();
                if (!set.contains("roomsim.SimModule")) bad.append(" ").append(f[1]).append(":").append(set);
            }
            int cards = 0;
            for (Object t : (List<?>) Mod.staticCall("modules.Modules", "cards", "Dungeons")) {
                if (t.getClass().getSimpleName().equals("SimSettingsTab")) cards++;
            }
            int leaves = 0;
            for (Object t : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                if (t.getClass().getSimpleName().equals("SimSettingsTab")) leaves++;
            }
            if (cards != 1 || leaves != 1) bad.append(" cards:").append(cards).append("/").append(leaves);
            String tip = String.valueOf(Mod.staticCall("modules.Modules", "tooltip", "sim armor"));
            if (!tip.startsWith("Dungeon Sim: wear four pieces")) bad.append(" tooltip:").append(tip);
            if (!"Sim charges, mobs, room keys.".equals(Mod.staticCall("modules.Modules", "blurb", "SimSettingsTab"))) bad.append(" blurb");
            if (!"SimSettingsTab".equals(Mod.staticCall("modules.Modules", "commandOwner", "roomsim"))
                    || !"SimSettingsTab".equals(Mod.staticCall("modules.Modules", "commandOwner", "bosssim"))) bad.append(" commands");
            return bad.length() == 0 ? "ok sim module" : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the sim module does not answer as the sim did: " + r);
        c.note("sim: " + r);
    }

    /** 1206-modules-libmarket (mod libmarket-1206): the market library's hooks are set by legacy and answer as the features
     *  they replaced (Croesus's essence and price mode, the scoreboard's Mayor line, bits and powder), a Croesus setting
     *  flipped is seen through the hook at once, and the RNG Meter's price feed is the library's one shared feed. */
    static void modulesLibMarket(UiCase c) {
        final String h = "auction.MarketHooks";
        if (!Mod.has(h)) {
            c.skipCase("the jar has no market library (before libmarket-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            for (String hook : List.of("pricesChanged", "chestEssence", "chestSellOffer", "mayorShown", "bitsRaw", "powder", "profileChanged")) {
                // The three the sidebar answers are set by the scoreboard module where it is one.
                String by = Mod.field(h, hook).getClass().getName();
                boolean sidebar = List.of("mayorShown", "bitsRaw", "powder").contains(hook) && by.contains("ScoreboardModule");
                if (!sidebar && !by.matches(".*(Legacy|Feature)MarketHooks.*")) bad.append(" ").append(hook).append("-not-legacy");
            }
            java.util.function.BooleanSupplier essence = (java.util.function.BooleanSupplier) Mod.field(h, "chestEssence");
            boolean was = Boolean.TRUE.equals(Mod.get("croesus.CroesusConfig", "isIncludeEssence"));
            if (essence.getAsBoolean() != was) bad.append(" essence");
            try (AutoCloseable ignored = Mod.with("croesus.CroesusConfig", "IncludeEssence", !was)) {
                if (essence.getAsBoolean() == was) bad.append(" essence-not-live");
            } catch (Exception e) {
                bad.append(" essence-flip-").append(e);
            }
            Object mode = Mod.get("croesus.CroesusConfig", "getPriceMode");
            if (((java.util.function.BooleanSupplier) Mod.field(h, "chestSellOffer")).getAsBoolean() != Boolean.TRUE.equals(Mod.call(mode, "sellOffer"))) {
                bad.append(" sell-offer");
            }
            Object mayor = Mod.enumValue("scoreboard.ScoreboardEntry", "MAYOR");
            if (((java.util.function.BooleanSupplier) Mod.field(h, "mayorShown")).getAsBoolean()
                    != Boolean.TRUE.equals(Mod.call(Mod.cfg("scoreboard.CustomScoreboardConfig"), "isEntryEnabled", mayor))) bad.append(" mayor");
            if (!java.util.Objects.equals(((java.util.function.Supplier<?>) Mod.field(h, "bitsRaw")).get(),
                    Mod.staticCall("scoreboard.ChunkedStat", "bitsRaw"))) bad.append(" bits");
            if (!java.util.Arrays.equals((long[]) ((java.util.function.Supplier<?>) Mod.field(h, "powder")).get(),
                    (long[]) Mod.staticCall("scoreboard.ScoreboardEntry", "powderAmounts"))) bad.append(" powder");
            Object feed = Mod.field("rngmeter.HypixelMarketPrices", "SHARED");
            if (feed == null || feed != Mod.field("rngmeter.RngMeterEngine", "PRICES")) bad.append(" feed-not-shared");
            return bad.length() == 0 ? "ok essence=" + was + " mayor=" + Mod.field(h, "mayorShown").getClass().getSimpleName() : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "a market library hook does not answer as its feature does: " + r);
        c.note("libmarket: " + r);
    }

    /** 1206-modules-libmovement (mod libmovement-1206): the movement library's hooks are set by legacy and answer as the
     *  features they replaced: who owns and drives movement (AP3, Auto Routes, the walker, Short Walk), the map's client
     *  tick, Blink's hold, the last leap; the moved helpers answer as their old homes. */
    static void modulesLibMovement(UiCase c) {
        final String h = "pathfinding.MoveHooks";
        if (!Mod.has(h)) {
            c.skipCase("the jar has no movement library (before libmovement-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            for (String hook : List.of("ownsMovement", "driving", "clientTick", "refusedLandings", "tripJobWaiting", "plannerRan",
                    "blocksChanged", "lastLeapMs")) {
                if (!Mod.field(h, hook).getClass().getName().matches(".*(Legacy|Feature)MovementHooks.*")) bad.append(" ").append(hook).append("-not-legacy");
            }
            boolean owns = Mod.has("ap3.Ap3Executor") // a cheat module: not in a legit jar
                    && (Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3FreezeState", "isFrozen"))
                    || Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isSessionActive")))
                    || Boolean.TRUE.equals(Mod.staticCall("autoroutes.RouteExecutor", "isSessionActive"))
                    || Boolean.TRUE.equals(Mod.staticCall("pathfinding.AutoWalker", "isSessionActive"))
                    || Boolean.TRUE.equals(Mod.staticCall("pathfinding.ShortWalk", "isActive"));
            if (((java.util.function.BooleanSupplier) Mod.field(h, "ownsMovement")).getAsBoolean() != owns) bad.append(" owns");
            if (!Mod.staticCall("autosprint.AutoSprintFeature", "modOwnsMovement").equals(owns)) bad.append(" sprint-owns");
            if (!Mod.staticCall("autosprint.AutoSprintFeature", "modDriving").equals(
                    ((java.util.function.BooleanSupplier) Mod.field(h, "driving")).getAsBoolean())) bad.append(" sprint-driving");
            if (((java.util.function.LongSupplier) Mod.field(h, "clientTick")).getAsLong()
                    != (Long) Mod.staticCall("livemap.autoclear.ClearExecutor", "clientTick")) bad.append(" tick");
            if (((java.util.function.LongSupplier) Mod.field(h, "lastLeapMs")).getAsLong()
                    != (Long) Mod.staticCall("fastleap.LeapManager", "lastLeapMs")) bad.append(" leap");
            if (!Mod.staticCall("pathfinding.EtherwarpHopper", "range").equals(Mod.staticCall("livemap.autoclear.TeleportUtils", "etherRange"))
                    || !Mod.staticCall("livemap.autoclear.ClearExecutor", "hopRange").equals(Mod.staticCall("livemap.autoclear.TeleportUtils", "hopRange"))) {
                bad.append(" range");
            }
            if (mc.level != null && mc.player != null) {
                net.minecraft.core.BlockPos pos = mc.player.blockPosition().below();
                if (!Mod.staticCall("etherwarpoverlay.EtherwarpOverlayFeature", "standYOn", mc.level, pos)
                        .equals(Mod.staticCall("livemap.autoclear.TeleportUtils", "standYOn", mc.level, pos))) bad.append(" standY");
            }
            if (!Mod.has("cheatutils.CheatUtilsFeatures")) bad.append(" no-cheatutils-features");
            return bad.length() == 0 ? "ok owns=" + owns + " range=" + Mod.staticCall("livemap.autoclear.TeleportUtils", "hopRange") : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "a movement library hook does not answer as its feature does: " + r);
        c.note("libmovement: " + r);
    }

    /** 1206-modules-ap3 (mod modsplit-ap3-1206): AP3 and Freeze State are their own cheat module, loaded at AP3's old boot
     *  place: present, the reads other features make through MoveHooks.ap3 and the path walker Auto Routes drives through
     *  TrapWalk answer as the AP3 classes do, the phase reads moved to Floor7Tracker agree, its two cards, tooltips, blurbs
     *  and command owner come from the module. SKIP on a jar without the module (legit, or before the split). */
    static void modulesAp3(UiCase c) {
        if (!Mod.isCheat() || !Mod.has("ap3.Ap3Module") || !Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", "ap3"))) {
            c.skipCase("the jar has no AP3 module (legit build, or before modsplit-ap3-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            Object reads = Mod.field("pathfinding.MoveHooks", "ap3");
            if (!reads.getClass().getName().contains("Ap3Module")) bad.append(" reads-not-module");
            if (!Mod.field("pathfinding.TrapWalk", "impl").getClass().getName().contains("Ap3Module")) bad.append(" walker-not-module");
            boolean frozen = Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3FreezeState", "isFrozen"));
            boolean session = Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isSessionActive"));
            boolean driving = session && (Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isDriving"))
                    || Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isInputOverridden")));
            if (!Mod.call(reads, "frozen").equals(frozen)) bad.append(" frozen");
            if (!Mod.call(reads, "owns").equals(frozen || session)) bad.append(" owns");
            if (!Mod.call(reads, "driving").equals(driving)) bad.append(" driving");
            if (!Mod.call(reads, "holdsHand").equals(Mod.staticCall("ap3.Ap3Executor", "holdsHisHand"))) bad.append(" hand");
            if (!String.valueOf(Mod.call(reads, "walkYaw")).equals(String.valueOf(Mod.staticCall("ap3.Ap3Executor", "frozenViewYaw")))) bad.append(" walkYaw");
            if (!String.valueOf(Mod.call(reads, "freezeYaw")).equals(String.valueOf(Mod.staticCall("ap3.Ap3FreezeState", "viewYaw")))) bad.append(" freezeYaw");
            if (mc.level != null) {
                net.minecraft.core.BlockPos pos = mc.player != null ? mc.player.blockPosition().below() : new net.minecraft.core.BlockPos(0, 70, 0);
                if (!Mod.call(reads, "keeps", mc.level, pos).equals(Mod.staticCall("ap3.Ap3RouteLean", "keeps", mc.level, pos))) bad.append(" keeps");
            }
            if (!String.valueOf(Mod.staticCall("pathfinding.TrapWalk", "phase")).equals(String.valueOf(Mod.staticCall("ap3.Ap3TrapWalk", "phase")))) bad.append(" phase");
            if (!Boolean.TRUE.equals(Mod.staticCall("fastleap.Floor7Tracker", "inF7Boss"))
                    && (!"UNKNOWN".equals(String.valueOf(Mod.staticCall("fastleap.Floor7Tracker", "currentPhase")))
                    || !Mod.staticCall("fastleap.Floor7Tracker", "currentSectionNumber").equals(0))) bad.append(" phase-outside-boss");
            if (!Mod.staticCall("autoroutes.RouteNode", "snapY", 70.1234).equals(Mod.staticCall("ap3.Ap3Node", "snapY", 70.1234))) bad.append(" snapY");
            int cards = 0;
            for (Object t : (List<?>) Mod.staticCall("modules.Modules", "cards", "Dungeons")) {
                String n = t.getClass().getSimpleName();
                if (n.equals("Ap3Tab") || n.equals("FreezeStateTab")) cards++;
            }
            int leaves = 0;
            for (Object t : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                String n = t.getClass().getSimpleName();
                if (n.equals("Ap3Tab") || n.equals("FreezeStateTab")) leaves++;
            }
            if (cards != 2 || leaves != 2) bad.append(" cards:").append(cards).append("/").append(leaves);
            if (!String.valueOf(Mod.staticCall("modules.Modules", "tooltip", "ap3")).startsWith("Cheat build: walks a hand-placed")) bad.append(" tooltip-ap3");
            if (!String.valueOf(Mod.staticCall("modules.Modules", "tooltip", "freeze state")).contains("Freezes your character")) bad.append(" tooltip-freeze");
            if (!"Node chains through F7/M7 phases.".equals(Mod.staticCall("modules.Modules", "blurb", "Ap3Tab"))) bad.append(" blurb");
            if (!"Ap3Tab".equals(Mod.staticCall("modules.Modules", "commandOwner", "ap3"))) bad.append(" command");
            return bad.length() == 0 ? "ok ap3 module" : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "the AP3 module does not answer as AP3 did: " + r);
        c.note("ap3: " + r);
    }

    /** 1206-modules-blinkiw (mod modsplit-blinkiw-1206): Blink, Inventory Walk, Zero Ping Etherwarp and
     *  Etherwarp Overlay register as modules: their hooks are set by the module (not legacy) and answer as the features do, and
     *  their cards and tooltips (read from the module's menu.json) are served. SKIP on a jar without the cheat modules. */
    static void modulesBlinkIw(UiCase c) {
        if (!Mod.isCheat() || !Mod.has("blink.BlinkModule")) {
            c.skipCase("the jar has no Blink module (legit jar or before modsplit-blinkiw-1206)");
            return;
        }
        final String h = "pathfinding.MoveHooks";
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            for (String id : List.of("blink", "zpew", "etherwarpoverlay")) {
                if (!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", id))) bad.append(" ").append(id).append("-absent");
            }
            for (String hook : List.of("blinkHolding", "invWalkHeld")) {
                if (!Mod.field(h, hook).getClass().getName().contains("BlinkModule")) bad.append(" ").append(hook).append("-not-module");
            }
            if (!Mod.field("util.AutoHooks", "serverStill").getClass().getName().contains("BlinkModule")) bad.append(" serverStill-not-module");
            if (((java.util.function.BooleanSupplier) Mod.field(h, "blinkHolding")).getAsBoolean()
                    != Boolean.TRUE.equals(Mod.staticCall("blink.BlinkFeature", "isHolding"))) bad.append(" blink");
            if (!Mod.field(h, "invWalkHeld").getClass().getName().contains("BlinkModule")
                    || ((java.util.function.IntSupplier) Mod.field(h, "invWalkHeld")).getAsInt()
                    != (Integer) Mod.staticCall("invwalk.InventoryWalkFeature", "heldNow")) bad.append(" held");
            for (String[] t : new String[][]{{"Blink", "Hold Key"}, {"Inventory Walk", "Look Key"}, {"Etherwarp", "Multi Warps"},
                    {"Etherwarp Overlay", "Safe Color"}}) {
                if (Mod.staticCall("gui.SettingTooltips", "describe", t[0], t[1]) == null) bad.append(" no-tip:").append(t[1]);
            }
            return bad.length() == 0 ? "ok" : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "a Blink / Zero Ping Etherwarp module hook or tooltip is wrong: " + r);
        c.note("blinkiw: " + r);
    }

    /** 1206-modules-libsocial (mod libsocial-1206): the social library's hooks answer as their features do: the relay's
     *  room wishes (Song Tag, Team Melody / the Autopilot's party loop, Crystal Hollows sharing), the sim guest test, the lobby hello
     *  (Mod Tag's variant and sharing), a relay data packet for another key left to the listeners, and a Mod Chat line
     *  reaching Party Commands' and Auto Meow's readers. */
    static void modulesLibSocial(UiCase c) {
        if (!Mod.has("LegacySocialHooks") && !Mod.has("FeatureSocialHooks")) {
            c.skipCase("the jar has no social library (before libsocial-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            StringBuilder bad = new StringBuilder();
            Object tag = Mod.cfg("spotify.SongShareConfig");
            boolean songs = Boolean.TRUE.equals(Mod.call(tag, "isShareSong")) || Boolean.TRUE.equals(Mod.call(tag, "isShowOthers"));
            if (((java.util.function.BooleanSupplier) Mod.field("modchat.ModChatFeature", "songs")).getAsBoolean() != songs) bad.append(" songs");
            boolean party = Boolean.TRUE.equals(Mod.call(Mod.cfg("melody.MelodyHudConfig"), "isShareProgress"))
                    || Boolean.TRUE.equals(Mod.staticCall("autosecret.PartyLoop", "on"));
            if (((java.util.function.BooleanSupplier) Mod.field("modchat.ModChatFeature", "partyRoomData")).getAsBoolean() != party) bad.append(" party");
            boolean lobby = Boolean.TRUE.equals(Mod.staticCall("mining.chmap.ChShare", "wantsLobbyRoom"));
            if (((java.util.function.BooleanSupplier) Mod.field("util.MiningHooks", "wantsLobbyRoom")).getAsBoolean() != lobby) bad.append(" lobby");
            @SuppressWarnings("unchecked")
            java.util.function.Predicate<Object> guest = (java.util.function.Predicate<Object>) Mod.field("relay.HypixelLocation", "simGuest");
            if (guest.test(mc) != Boolean.TRUE.equals(Mod.staticCall("roomsim.SimState", "isGuest", mc))) bad.append(" guest");
            Object hello = ((java.util.function.Supplier<?>) Mod.field("relay.RelayTap", "hello")).get();
            String want = "hello/" + Mod.call(Mod.cfg("modusers.ModUserConfig"), "helloVariant");
            String got = hello == null ? "null" : String.valueOf(Mod.call(Mod.call(hello, "get", "type"), "getAsString")) + "/"
                    + Mod.call(Mod.call(hello, "get", "variant"), "getAsString");
            if (!want.equals(got)) bad.append(" hello ").append(got);
            if (takeData("dg.v1.test")) bad.append(" data-taken");
            return bad.length() == 0 ? "ok songs=" + songs + " party=" + party + " lobby=" + lobby + " hello=" + got : "BAD" + bad;
        });
        c.check(r.startsWith("ok"), "a social library hook does not answer as its feature does: " + r);
        // A Mod Chat line goes to Auto Meow's reader: a meow from a party member is answered (or not) as before.
        String meow = c.onClient(mc -> {
            java.util.function.BiConsumer<String, String> lines = (java.util.function.BiConsumer<String, String>) Mod.field("modchat.ModChatFeature", "lineListeners");
            return lines.getClass().getName().matches(".*(Legacy|Feature)SocialHooks.*") ? "legacy" : lines.getClass().getName();
        });
        c.check("legacy".equals(meow), "the Mod Chat line readers are not set by legacy: " + meow);
        c.note("libsocial: " + r);
    }

    /** RelayClient.uuidData.take for a packet of {@code key} with no value, through its public interface (the hook is a lambda). */
    static boolean takeData(String key) {
        try {
            Object hook = Mod.field("relay.RelayClient", "uuidData");
            return (Boolean) Mod.cls("relay.RelayClient$UuidData").getMethod("take", String.class, String.class, String.class,
                    com.google.gson.JsonElement.class).invoke(hook, "Someone", "uuid", key, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("RelayClient.uuidData.take: " + e, e);
        }
    }

    /** 1206-modules-libitems (mod libitems-1206): the item library's hooks answer as their features do: the item browser's
     *  pack check is Pack Disabler's, and a Price Tooltip invalidate bumps the stamp the library keeps. */
    static void modulesLibItems(UiCase c) {
        final String fac = "itembrowser.SkyblockItemStackFactory";
        if (!Mod.has("LegacyItemHooks") && !Mod.has("FeatureItemHooks")) {
            c.skipCase("the jar has no item library (before libitems-1206)");
            return;
        }
        String r = c.onClient(mc -> {
            boolean hook = ((java.util.function.BooleanSupplier) Mod.field(fac, "packsOff")).getAsBoolean();
            boolean want = Boolean.TRUE.equals(Mod.staticCall("interop.DetectedMods", "isPackDisablerActive"))
                    || Boolean.TRUE.equals(Mod.staticCall("packdisabler.PackDisabler", "isActive"));
            long before = (Long) Mod.staticCall("pricetooltip.PriceTooltipConfig", "stamp");
            Mod.staticCall("pricetooltip.PriceTooltipFeature", "invalidate");
            long after = (Long) Mod.staticCall("pricetooltip.PriceTooltipConfig", "stamp");
            return (hook == want ? "packs ok" : "packs " + hook + "/" + want) + (after == before + 1 ? " | stamp ok" : " | stamp " + before + "->" + after);
        });
        c.check("packs ok | stamp ok".equals(r), "an item library hook does not answer as its feature does: " + r);
        c.note("libitems: " + r);
    }

    /** 1206-modules-libdungeon (mod libdungeon-1206): the dungeon library's hooks are answered by the features the way
     *  they answer themselves: the map's rooms through DungeonModel, the Leap Order's class picks (a pick set through
     *  ClassOverrides lands in its file), the sim's floor height, the Chunk Cache and Wither Dragons' settings. */
    static void modulesLibDungeon(UiCase c) {
        final String model = "dungeon.DungeonModel";
        if (!Mod.has(model) || !Mod.has("livemap.LiveMapRooms")) {
            c.skipCase(!Mod.has(model) ? "the jar has no dungeon library (before libdungeon-1206)"
                    : "the jar has no features (a library-only jar)");
            return;
        }
        Object rooms = Mod.field(model, "rooms");
        c.check(rooms != null && rooms.getClass().getName().endsWith("livemap.LiveMapRooms"), "DungeonModel's rooms are not the map's: " + rooms);
        final String lm = "livemap.LiveMapFeature";
        String differs = c.onClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (String q : List.of("isInBoss", "currentRoomIndex", "currentRoomEntry", "currentRoomClayAndRotation",
                    "resetGeneration", "hasRoomStates", "currentRoomType", "identifiedRoomsWithRotation")) {
                Object a = Mod.staticCall(model, q);
                Object b = Mod.staticCall(lm, q);
                boolean same = a instanceof List<?> la && b instanceof List<?> lb ? la.size() == lb.size() : java.util.Objects.deepEquals(a, b);
                if (!same) {
                    sb.append(q).append(' ').append(a).append('/').append(b).append("; ");
                }
            }
            for (int idx : new int[]{0, 12, 60, 120}) {
                if (!java.util.Arrays.equals((int[]) Mod.staticCall(model, "roomWorldBounds", idx), (int[]) Mod.staticCall(lm, "roomWorldBounds", idx))
                        || !java.util.Objects.equals(Mod.staticCall(model, "roomEntryAt", idx), Mod.staticCall(lm, "roomEntryAt", idx))
                        || !java.util.Objects.equals(Mod.staticCall(model, "isRoomCleared", idx), Mod.staticCall(lm, "isRoomCleared", idx))) {
                    sb.append("cell ").append(idx).append("; ");
                }
            }
            if (mc.player != null && !java.util.Objects.equals(Mod.staticCall(model, "roomNameAt", mc.player.getX(), mc.player.getZ()),
                    Mod.staticCall(lm, "roomNameAt", mc.player.getX(), mc.player.getZ()))) {
                sb.append("roomNameAt; ");
            }
            return sb.toString();
        });
        c.check(differs.isEmpty(), "DungeonModel answers differently from the map: " + differs);

        // A class pick goes through the library's store into the Leap Order's data, and back out.
        final String ign = "Zz1206Lib";
        String picks = c.onClient(mc -> {
            Object cfg = Mod.staticCall("leapmenu.LeapMenuConfig", "getInstance");
            Object mage = Mod.enumValue("dungeonclass.DungeonClass", "MAGE");
            Object stored = Mod.staticCall("dungeonclass.ClassOverrides", "set", ign, mage);
            Object inFile = Mod.call(cfg, "pickOf", ign);
            Object seen = Mod.staticCall("leapmenu.PartyTracker", "classOf", ign);
            Object cleared = Mod.staticCall("dungeonclass.ClassOverrides", "clear", ign);
            return stored + " " + inFile + " " + seen + " " + cleared + " " + Mod.call(cfg, "hasPick", ign)
                    + " " + Mod.staticCall("dungeonclass.ClassOverrides", "store").getClass().getSimpleName();
        });
        c.check("true MAGE MAGE true false LeapPartyStore".equals(picks), "a class pick did not go through the Leap Order's data: " + picks);

        String rest = c.onClient(mc -> {
            StringBuilder sb = new StringBuilder();
            Object off = Mod.staticCall("roomsim.SimAltitude", "offset");
            Object lib = Mod.staticCall("secrets.DungeonState", "simYOffset");
            sb.append(off.equals(lib) ? "height ok" : "height " + off + "/" + lib);
            net.minecraft.core.BlockPos near = mc.player == null ? net.minecraft.core.BlockPos.ZERO : mc.player.blockPosition();
            net.minecraft.core.BlockPos far = near.offset(100000, 0, 100000);
            boolean chunks = mc.level != null
                    && Mod.staticCall("util.CachedChunks", "isLoadedOrCached", mc.level, near).equals(Mod.staticCall("chunkcache.ChunkCacheManager", "isLoadedOrCached", mc.level, near))
                    && Mod.staticCall("util.CachedChunks", "isLoadedOrCached", mc.level, far).equals(Mod.staticCall("chunkcache.ChunkCacheManager", "isLoadedOrCached", mc.level, far))
                    && Boolean.TRUE.equals(Mod.staticCall("util.CachedChunks", "isLoadedOrCached", mc.level, near));
            sb.append(chunks ? " | chunks ok" : " | chunks differ");
            Object dcfg = Mod.staticCall("witherdragons.WitherDragonsConfig", "getInstance");
            boolean type = ((java.util.function.BooleanSupplier) Mod.field("witherdragons.WitherDragon", "typeNames")).getAsBoolean();
            sb.append(type == "TYPE".equals(String.valueOf(Mod.call(dcfg, "getNameStyle")))
                    ? " | dragons ok" : " | dragons " + type);
            Object sim = ((java.util.function.Function<String, ?>) Mod.field("leapmenu.PartyTracker", "simClass")).apply(ign);
            sb.append(sim == null ? " | sim ok" : " | sim " + sim);
            return sb.toString();
        });
        c.check("height ok | chunks ok | dragons ok | sim ok".equals(rest), "a library hook does not answer as its feature does: " + rest);
        c.note("libdungeon: " + picks + " | " + rest);
    }

    /** 1205-modules-autohooks (mod modsplit-3c-1205): core's automation hooks are answered by the features (etherwarp rays,
     *  the aim engine, server input, Blink, Streamer Mode), a mod-sent command asks its blockers, the bug report's
     *  automation lines keep their order, and the folded toggle keys and the blank profile's extra switch are registered. */
    static void modulesAutoHooks(UiCase c) {
        final String hooks = "util.AutoHooks";
        if (!Mod.has(hooks) || !Mod.has("autoroutes.RouteRotation")) {
            c.skipCase(!Mod.has(hooks) ? "the jar has no automation hooks (before modsplit-3c-1205)"
                    : "the jar has no features (a core-only jar)");
            return;
        }
        final String tp = "livemap.autoclear.TeleportUtils";
        Object rays = Mod.field(hooks, "etherRays");
        Object engine = Mod.field("util.ViewAim", "engine");
        c.check(rays != null, "AutoHooks.etherRays is not set");
        c.check(engine != null, "ViewAim.engine is not set");
        if (rays == null || engine == null) {
            return;
        }
        String got = c.onClient(mc -> {
            net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(0.5, 70.0, 0.5);
            net.minecraft.world.phys.Vec3 point = new net.minecraft.world.phys.Vec3(3.5, 68.0, 4.5);
            float[] d = (float[]) Mod.call(rays, "direction", eye, point);
            Object r = Mod.staticCall(tp, "getDirection", eye, point);
            Object still = ((java.util.function.BooleanSupplier) Mod.field(hooks, "serverStill")).getAsBoolean();
            Object off = ((java.util.function.BooleanSupplier) Mod.field(hooks, "cheatsDisabled")).getAsBoolean();
            Object blink = Mod.field(hooks, "blink");
            return (Mod.call(rays, "sneakEyeHeight").equals(Mod.staticCall(tp, "eyeHeight", true)) ? "eye ok" : "eye differs")
                    + " | " + (d != null && r != null && Float.valueOf(d[0]).equals(Mod.call(r, "yaw"))
                    && Float.valueOf(d[1]).equals(Mod.call(r, "pitch")) && Math.abs(d[1]) > 1f ? "direction ok" : "direction differs")
                    + " | engine " + Mod.call(engine, "isActive") + "/" + Mod.staticCall("autoroutes.RouteRotation", "isActive")
                    + " | still " + still + "/" + (Mod.has("invwalk.InventoryWalkFeature") // legit: the default, true
                    ? Mod.staticCall("invwalk.InventoryWalkFeature", "serverHasStillInput") : true)
                    + " | off " + off + "/" + Mod.staticCall("streamer.StreamerMode", "disablesCheats")
                    + " | paused " + Mod.call(blink, "shotPaused") + "/" + Mod.staticCall("blink.BlinkCharge", "shotPaused")
                    + " | owed " + Mod.call(blink, "lookOwed") + "/" + Mod.staticCall("blink.BlinkCharge", "lookOwed");
        });
        c.check("eye ok | direction ok | engine false/false | still true/true | off false/false | paused false/false | owed false/false"
                .equals(got), "a hook does not answer as its feature does: " + got);

        // A mod-sent command asks every blocker before anything else, and a blocked one does not go.
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Predicate<String> blocker = cmd -> cmd.equals("zz1205hook") && asked.incrementAndGet() > 0;
        Object sent = c.onClient(mc -> {
            Mod.staticCall("util.ServerCommands", "blocker", blocker);
            try {
                return Mod.staticCall("util.ServerCommands", "toServer", "zz1205hook");
            } finally {
                ((List<?>) Mod.field("util.ServerCommands", "BLOCKERS")).remove(blocker);
            }
        });
        c.check(asked.get() == 1 && Boolean.FALSE.equals(sent), "a blocker was asked " + asked.get() + " time(s), toServer said " + sent);

        @SuppressWarnings("unchecked")
        Map<String, String> report = c.onClient(mc -> (Map<String, String>) Mod.staticCall("bugreport.ReportSnapshot", "take", "t", "d"));
        String auto = report.getOrDefault("automation.txt", "<missing>");
        List<String> labels = new ArrayList<>();
        for (String line : auto.split("\n")) {
            int at = line.indexOf(": ");
            labels.add(at < 0 ? line : line.substring(0, at));
        }
        List<String> want = new ArrayList<>(List.of("In a dungeon", "Dungeon floor", "F7/M7 boss phase", "Dungeon run", "Ping measured (ms)",
                "Server TPS estimate (-1 = unknown)", "Server corrections this session", "Last server correction",
                "Last server move (blocks)", "Sim active", "Sim run running", "Sim co-op host"));
        if (Mod.isCheat()) {
            want.addAll(List.of("Auto Routes running", "Auto Routes room", "Auto Routes last stop", "Auto Routes last completed room",
                    "AP3 running", "AP3 active node", "AP3 last stop", "Auto Clear", "Blink holding", "Blink Charge active"));
        }
        c.check(labels.equals(want), "automation.txt's lines changed: " + labels);
        c.check(!auto.contains("error reading it"), "an automation.txt line could not be read: " + auto);

        Map<?, ?> switches = (Map<?, ?>) Mod.field("profiles.BlankProfile", "EXTRA_SWITCHES");
        c.check("enabled".equals(switches.get("killer560smod-autotrap.json")), "the blank profile's Auto Trap switch is not registered: " + switches);
        c.check("enabled".equals(switches.get("killer560smod-termism.json")), "the blank profile's Termism switch is not registered: " + switches);
        if (Mod.isCheat()) {
            List<Object> keys = new ArrayList<>(((Map<?, ?>) Mod.field("gui.ModuleKeybinds", "EXTRAS")).keySet());
            keys.remove("StructureScannerTab");
            c.check(!keys.isEmpty() && "SecretTriggerbotTab".equals(keys.get(0)) && !keys.contains("ThornTriggerbotTab"),
                    "Secret Triggerbot's folded toggle key is not first, or Thorn Triggerbot has one again: " + keys);
        }
        c.note("auto hooks: " + got + "; a blocker stopped a mod-sent command; automation.txt " + labels.size() + " lines in order");
    }

    /** 1205-modules-registry (modsplit-api-1205): a module registered through ModuleContext adds its card, config reload,
     *  tooltip, blurb, search alias and command, path row, folded keybind, activity and service; unregistering takes them out. */
    static void modulesRegistry(UiCase c) {
        if (!Mod.has("modules.Modules")) {
            c.skipCase("the jar has no module registry (modsplit-api-1205)");
            return;
        }
        final String id = "zz1205test";
        final String modAlias = "zzmodalias1205";
        java.util.concurrent.atomic.AtomicInteger loads = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger derived = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicBoolean key = new java.util.concurrent.atomic.AtomicBoolean();
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        try {
            int cardsBefore = c.onClient(mc -> (int) MenuACases.leaves().stream()
                    .filter(t -> t.getClass().getSimpleName().equals("CrosshairTab")).count());
            c.check(cardsBefore == 1, "expected one Crosshair card before, found " + cardsBefore);
            boolean aliasBefore = c.onClient(mc -> {
                setSearch(s, modAlias);
                return MenuACases.results(s).stream().anyMatch(r -> MenuACases.tabId(r).equals("CrosshairTab"));
            });
            c.check(!aliasBefore, "the test alias already finds Crosshair before the module registered");
            java.util.function.Consumer<Object> body = ctx -> {
                java.util.function.Supplier<Object> tab = () -> {
                    try {
                        return Mod.cls("gui.tab.CrosshairTab").getDeclaredConstructor().newInstance();
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                };
                Mod.call(ctx, "card", "Cosmetics", tab);
                Mod.call(ctx, "config", (Runnable) loads::incrementAndGet);
                Mod.call(ctx, "derived", (Runnable) derived::incrementAndGet);
                Mod.call(ctx, "tooltip", "Zz 1205 Row", "module tooltip text");
                Mod.call(ctx, "blurb", "ZzTestTab", "module blurb text");
                Mod.call(ctx, "searchAlias", modAlias, "crosshair");
                Mod.call(ctx, "searchCommand", "zzmodcmd1205", "CrosshairTab");
                Mod.call(ctx, "path", "killer560smod-zzmod1205", "misc/zzmod1205");
                Mod.call(ctx, "keybindExtra", "ZzKey1205", "Zz Key", "Zz Key Toggle",
                        (java.util.function.BooleanSupplier) key::get, (java.util.function.Consumer<Boolean>) key::set, (Runnable) () -> { });
                Mod.call(ctx, "activity", "zzact1205", (java.util.function.BooleanSupplier) busy::get, (Runnable) () -> busy.set(false));
                Mod.call(ctx, "service", Runnable.class, (Runnable) () -> { });
            };
            c.check(Boolean.TRUE.equals(c.onClient(mc -> Mod.staticCall("modules.Modules", "add", id, body))), "Modules.add refused the test module");
            c.check(Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", id)), "present(id) is false after add");
            c.check(Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", "core")), "present(core) is false");
            int cardsAfter = c.onClient(mc -> (int) MenuACases.leaves().stream()
                    .filter(t -> t.getClass().getSimpleName().equals("CrosshairTab")).count());
            c.check(cardsAfter == 2, "the module's card is not in the menu (Crosshair cards: " + cardsAfter + ")");
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
            c.check(loads.get() >= 1, "the module's config load did not run on a profile reload");
            c.check(derived.get() >= 1, "the module's derived refresh did not run on a profile reload");
            c.check("module tooltip text".equals(Mod.staticCall("gui.SettingTooltips", "describeScoped", null, null, "Zz 1205 Row")),
                    "the module's tooltip is not found");
            c.check("module blurb text".equals(Mod.staticCall("modules.Modules", "blurb", "ZzTestTab")), "the module's blurb is not found");
            boolean aliasAfter = c.onClient(mc -> {
                setSearch(s, modAlias);
                return MenuACases.results(s).stream().anyMatch(r -> MenuACases.tabId(r).equals("CrosshairTab"));
            });
            c.check(aliasAfter, "searching the module's alias does not list the Crosshair card");
            c.check("CrosshairTab".equals(Mod.staticCall("gui.SearchCommands", "owner", "zzmodcmd1205", "com.killer560.hub.gui.Zz")),
                    "the module's command has no owner card");
            c.check("misc/zzmod1205".equals(Mod.staticCall("util.ModPaths", "folderFor", "killer560smod-zzmod1205-x.json")),
                    "the module's path row is not used");
            Object pressed = c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "press", "ZzKey1205"));
            c.check(Boolean.TRUE.equals(pressed) && key.get(), "the module's keybind extra did not toggle: " + pressed + " " + key.get());
            c.check(Boolean.TRUE.equals(Mod.staticCall("modules.Activities", "isRunning", "zzact1205")), "the activity is not running");
            c.check(Boolean.TRUE.equals(Mod.staticCall("modules.Activities", "stop", "zzact1205")) && !busy.get(),
                    "Activities.stop did not stop the module's activity");
            c.check(!Boolean.TRUE.equals(Mod.staticCall("modules.Activities", "isRunning", "zzact1205")), "the activity still runs after stop");
            Object svc = Mod.staticCall("modules.Services", "get", Runnable.class);
            c.check(svc instanceof java.util.Optional<?> o && o.isPresent(), "the module's service is not provided");
            c.note("module registry: card, config, derived, tooltip, blurb, alias, command, path, keybind, activity, service all acted");
        } finally {
            c.onClient(mc -> Mod.staticCall("modules.Modules", "unregister", id));
            c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "removeExtra", "ZzKey1205"));
        }
        int cardsEnd = c.onClient(mc -> (int) MenuACases.leaves().stream()
                .filter(t -> t.getClass().getSimpleName().equals("CrosshairTab")).count());
        c.check(cardsEnd == 1, "the module's card stayed after unregister (" + cardsEnd + ")");
        c.check(Mod.staticCall("gui.SettingTooltips", "describeScoped", null, null, "Zz 1205 Row") == null, "the tooltip stayed after unregister");
        c.check(!Boolean.TRUE.equals(Mod.staticCall("modules.Modules", "present", id)), "present(id) stayed true after unregister");
        c.check(!Boolean.TRUE.equals(Mod.staticCall("modules.Activities", "isRunning", "zzact1205")), "the activity stayed after unregister");
        c.check(!(Mod.staticCall("modules.Services", "get", Runnable.class) instanceof java.util.Optional<?> o && o.isPresent()),
                "the service stayed after unregister");
    }

    /**
     * killer560 (2026-11-02): "i search invsort and the inventory sorter doesnt show up even tho it is the command". Every
     * root chat command the mod registered (its handler's class is the mod's) has an owner card ({@code gui.SearchCommands})
     * or a reason in NO_CARD; typing it, bare and with "/", lists that card in the first three results.
     */
    @SuppressWarnings("unchecked")
    static void searchCommands(UiCase c) {
        if (!Mod.has("gui.SearchCommands")) {
            c.skipCase("the jar has no gui.SearchCommands (mod effects-search-1102)");
            return;
        }
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        int[] n = new int[4]; // commands, found, no card, owner not in this jar
        try {
            Map<String, String> owners = c.onClient(mc -> (Map<String, String>) Mod.staticCall("gui.SearchCommands", "owners"));
            Map<String, String> noCard = (Map<String, String>) Mod.field("gui.SearchCommands", "NO_CARD");
            Map<String, Object> leafById = c.onClient(mc -> {
                Map<String, Object> m = new LinkedHashMap<>();
                for (Object t : MenuACases.leaves()) {
                    m.put(t.getClass().getSimpleName(), t);
                }
                return m;
            });
            c.check(owners.size() > 30, "only " + owners.size() + " mod commands on the dispatcher: " + owners.keySet());
            for (Map.Entry<String, String> e : owners.entrySet()) {
                String cmd = e.getKey();
                String owner = e.getValue();
                n[0]++;
                if (owner == null) {
                    if (noCard.containsKey(cmd)) {
                        n[2]++;
                        c.note("no card  /" + cmd + " (" + noCard.get(cmd) + ")");
                    } else {
                        c.problem("/" + cmd + " has no owner card and no NO_CARD reason");
                    }
                    continue;
                }
                if (!leafById.containsKey(owner)) {
                    n[3]++;
                    c.note("skip     /" + cmd + " -> " + owner + " (card not in this jar's menu)");
                    continue;
                }
                int bare = c.onClient(mc -> rank(s, cmd, owner));
                int slash = c.onClient(mc -> rank(s, "/" + cmd, owner));
                boolean ok = bare >= 0 && bare < 3 && slash >= 0 && slash < 3;
                if (ok) {
                    n[1]++;
                }
                c.note((ok ? "PASS     " : "FAIL     ") + "/" + cmd + " -> " + owner + " at #" + (bare + 1) + " bare, #" + (slash + 1)
                        + " with /");
                if (!ok) {
                    c.problem("searching '" + cmd + "' / '/" + cmd + "' does not list " + owner + " in the first three (#"
                            + (bare + 1) + ", #" + (slash + 1) + ")");
                }
            }
        } finally {
            c.onClient(mc -> {
                setSearch(s, "");
                McCompat.setScreen(mc, null);
                return null;
            });
            c.note(String.format(Locale.ROOT, "commands: %d registered by the mod, %d find their card, %d have no card on purpose,"
                    + " %d belong to a card this jar lacks", n[0], n[1], n[2], n[3]));
        }
    }

    // ---- 1102-ui-search-readme ----------------------------------------------------------------------------------------

    /** README names with no card in the menu, and where they are instead. */
    private static final Map<String, String> NO_CARD_NAMES = Map.of(
            "Mod conflict warnings", "a chat warning, no setting",
            "Proxy Client", "main menu, Swap Accounts page",
            "Account Switcher", "main menu, Swap Accounts page",
            "Favorites", "a sidebar page of the menu itself",
            "Menu Memory", "the menu reopening where it was",
            "Reboot", "the /reboot command",
            "Warp Out", "the /warpout command",
            "Online Count", "always on with no setting; /online is a Discord command");

    private static final java.util.regex.Pattern README_LINE = java.util.regex.Pattern.compile("^\\*\\*([^*]{1,60})\\*\\* - (.+)$");

    /**
     * Every feature name in the mod README's name list (the checkout in TESTKIT_MOD_SOURCE / modSource) finds at least one
     * result. The README's "Cheat Build Only" names are skipped on a legit jar.
     */
    static void searchReadme(UiCase c) throws Exception {
        java.nio.file.Path src = dev.testkit.gametest.Machine.modSource();
        if (src == null || !Files.exists(src.resolve("README.md"))) {
            c.skipCase("no mod checkout with a README (TESTKIT_MOD_SOURCE / modSource)");
            return;
        }
        List<String> names = new ArrayList<>();
        boolean cheat = Mod.isCheat();
        for (String line : Files.readAllLines(src.resolve("README.md"), StandardCharsets.UTF_8)) {
            java.util.regex.Matcher m = README_LINE.matcher(line.trim());
            if (!m.matches() || (!cheat && m.group(1).startsWith("Cheat"))) {
                continue;
            }
            for (String part : m.group(2).split(",(?![^(]*\\))")) {
                // "Auto Dialogue / Breaker Aura" is two features in one entry.
                for (String piece : part.split(" / ")) {
                    String name = piece.replace("\u2020", "").replaceAll("\\([^)]*\\)", "").trim();
                    if (!name.isEmpty() && !NO_CARD_NAMES.containsKey(name)) {
                        names.add(name);
                    } else if (!name.isEmpty()) {
                        c.note("no card  " + name + " (" + NO_CARD_NAMES.get(name) + ")");
                    }
                }
            }
        }
        c.note("README " + src.resolve("README.md") + ": " + names.size() + " names" + (cheat ? "" : " (cheat block skipped)"));
        c.check(names.size() > 100, "only " + names.size() + " README names parsed");
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        int found = 0;
        List<String> missing = new ArrayList<>();
        try {
            for (String name : names) {
                String top = c.onClient(mc -> {
                    setSearch(s, name);
                    List<?> r = MenuACases.results(s);
                    return r.isEmpty() ? null : Mod.call(r.get(0), "label") + " @ " + MenuACases.tabId(r.get(0));
                });
                c.note("search  " + name + " -> " + top);
                if (top == null) {
                    missing.add(name);
                } else {
                    found++;
                }
            }
        } finally {
            c.onClient(mc -> {
                setSearch(s, "");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
        c.note("README names: " + found + " of " + names.size() + " find something; nothing for: " + missing);
        for (String m : missing) {
            c.problem("README name '" + m + "' finds nothing in the menu search");
        }
    }

    /** One keystroke: {@code text} goes into the search box and its results are read. Nanoseconds and bytes of the client thread. */
    private static long[] keyCost(UiCase c, Screen s, String text) {
        return c.onClient(mc -> {
            var thread = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long bytes = thread.getCurrentThreadAllocatedBytes();
            long t0 = System.nanoTime();
            setSearch(s, text);
            MenuACases.results(s);
            long ns = System.nanoTime() - t0;
            return new long[]{ns, thread.getCurrentThreadAllocatedBytes() - bytes};
        });
    }

    private static void setSearch(Screen s, String text) {
        ((EditBox) Mod.field(s, "searchField")).setValue(text);
    }
}
