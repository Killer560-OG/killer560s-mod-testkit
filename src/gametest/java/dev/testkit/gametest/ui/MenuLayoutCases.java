package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 511-514: the mod menu's layout after killer560's 2026-10-07 report on the New category's removal ("Crosshair should
 * not be its own tab, put it in General"; "Map, Leap and Party, all of those should be their own unique tab, not all
 * grouped under the one"; "Some cheat things are right below their setting instead of being at the bottom like they
 * should be if they are cheats"). All four walk the REAL menu (gui.ModScreen through {@link ModScreenDriver}).
 * <ul>
 *   <li>511 structure: (a) no top-level Crosshair tab, the Custom Crosshair section is in General and its rows build
 *       there; (b) no combined "X, Y &amp; Z" folder, no folder inside a category but Secrets / Puzzle Solvers, no
 *       folder holding a lone tab; (d) every tab of the menu before the change ({@code menu-layout-<variant>.json}) is
 *       in the menu exactly once, and nothing is new but the Correction Alarm section - except what the branches
 *       merged with this one changed on purpose, listed with its commit in {@code menu-layout-merged.json}.</li>
 *   <li>512 cheat order: (c) in every category, folder and tab, every cheat-only entry comes after every legit one - the
 *       red cheat-only tabs after every orange tab, and inside a tab every red section header after every orange one,
 *       in the default layout AND with each toggle flipped (a cheat section behind a master switch only shows then).
 *       On a cheat jar, a row only the cheat jar builds in a tab (both fixtures, default layout) must sit below every
 *       row the legit jar builds there, red header or not. A legit jar has no cheat-only tab and no red header at all,
 *       and no header with nothing under it. On the pre-change cheat jar (mod 6a61dfa8) it fails with 145 findings.</li>
 *   <li>513 tooltips: (e) every row with a tooltip before the change shows the same text now (the Crosshair rows under
 *       their new sub-tab name) or exactly the text {@code menu-layout-merged.json} gives it, and no scoped tooltip key
 *       in gui.SettingTooltipsData names a tab that no longer
 *       exists (a renamed sub-tab orphans its "name/label" keys silently).</li>
 *   <li>514 screenshots: every category's tab list at GUI 2 (1920x1080, Auto Scale off), every page of it, with the
 *       menu asserted on screen first.</li>
 * </ul>
 * On a jar that still has the top-level Crosshair tab (the mod before the change) 511 records the fixture to
 * {@code build/testkit-report/} and fails - which is how the fixture was made (mod 6a61dfa8). A testing jar (mod
 * -PtestingBuild) is walked with every tab counted as tested for the duration, so its normal menu is what is measured;
 * the Untested category itself is 413's. Leaves no mark behind: the marks are put back in memory, never saved.
 */
final class MenuLayoutCases {

    private static final String TIPS = "gui.SettingTooltips";
    private static final String UNSCOPED = "(unscoped)";
    /** The category holding Custom Crosshair: General until the Option A regroup (mod menu-a, 2026-10-12), HUD since. */
    private static final String CROSSHAIR_HOME = "HUD";
    private static final String CHEAT = "§c§l";
    private static final String LEGIT = "§6§l";
    /** The only folders a category may hold: each was asked for as one tab (killer560, 2026-09-20). */
    private static final Set<String> NESTED_OK = Set.of("Secrets", "Puzzle Solvers", "Commissions and Mithril", "Powder Mining", "General",
            "Dwarven Mines and Glacite", "Crystal Hollows");
    /** Sections added by this change (cheat build): Home's Correction Alarm, out of the middle of Mod & HUD. */
    private static final Set<String> NEW_LEAVES = Set.of("gui.tab.PowderBreakSoundsTab", "gui.tab.CorrectionAlarmTab",
            // The Mining features pulled from staging-mining-3 (mod chport-1104, killer560 2026-11-04); the last two are
            // cheat jar only.
            "gui.tab.MineshaftTab", "gui.tab.FetchurSolverTab", "gui.tab.PuzzlerSolverTab", "gui.tab.ColdOverlayTab", "gui.tab.FossilSolverTab",
            "gui.tab.CrystalHollowsMapTab", "gui.tab.CrystalTrackerTab", "gui.tab.WishingCompassTab",
            "gui.tab.MetalDetectorTab", "gui.tab.WormAlertTab", "gui.tab.LobbyTrackerTab", "gui.tab.NucleusRunProfitTab",
            "gui.tab.MiningEventsTab", "gui.tab.MiningProfitTab", "gui.tab.SkyMallDisplayTab",
            "gui.tab.GhostEspTab",
            // Hide Potion Effects (mod effects-search-1102, killer560 2026-11-02): its own Items card again, legit in both builds.
            "gui.tab.HidePotionEffectsTab",

            // Bazaar Order Helper (mod bzorders-1102, killer560 2026-11-02): its own card in Items.
            "gui.tab.BazaarOrderHelperTab",
            // Reforge Helper (mod reforge-1104, killer560 2026-11-04): pulled from staging-minigames-3, its own Items card.
            "gui.tab.ReforgeHelperTab",
            // Armor HUD (Items) and Wrong Armor Alert (Mining), mod armorhud-1103 (killer560 2026-11-03); legit in both builds.
            "gui.tab.ArmorHudTab", "gui.tab.MiningWrongArmorTab",
            // Inventory Equipment (mod inv-equipment-1130, killer560 2026-11-30): its own Items card, legit in both builds.
            "gui.tab.InventoryEquipmentTab",
            // Thorn Triggerbot (mod doc-auto-1101, killer560 2026-11-01): its own card in Dungeons' cheat block; cheat jar only.
            // Folded into the Thorn tab's cheat section by mod menufix2-1102, 2026-11-02: no longer a card.
            "gui.tab.ThornTriggerbotTab",
            // Held Item Outline (mod held-outline, killer560 2026-10-09): its own tab in Cosmetics.
            "gui.tab.HeldOutlineTab",
            // Hide Armor (mod hidearmor-1205): its own legit tab in Cosmetics.
            "gui.tab.HideArmorTab",
            // Connected Textures (mod connected-textures-1213): its own legit tab in Cosmetics.
            "gui.tab.ConnectedTexturesTab",
            // Auto Update (mod auto-update, killer560 2026-10-11): its own tab in Home, legit in both builds.
            "gui.tab.AutoUpdateTab",
            // Auto Croesus (mod hud-key-2, killer560 2026-10-12): out of the Croesus tab into its own, in Dungeon's cheat
            // block; cheat jar only.
            "gui.tab.AutoCroesusTab",
            // Menu Theme (mod menu-a, killer560 2026-10-12): the Option A menu's color presets, a section of Home.
            "gui.tab.MenuThemeTab",
            // Click Sounds and Descriptions (mod sounds-desc, killer560 2026-10-15): two sections of Home, legit in both builds.
            "gui.tab.ClickSoundsTab", "gui.tab.DescriptionsTab",
            // Ribbon Trail (mod ribbon-cosmetic, killer560 2026-10-14): the ribbon out of Trail into its own Cosmetics tab.
            "gui.tab.RibbonTrailTab",
            // Lights Device (mod lights-aura-1015, killer560 2026-10-15): out of Secret Aura's In Boss into its own tab in
            // Dungeon's cheat block; cheat jar only.
            "gui.tab.LightsDeviceTab",
            // Slot Text and Compactor Preview (mod slottext-compactor-1015, killer560 2026-10-15): two new Items tabs, legit in both builds.
            "gui.tab.SlotTextTab", "gui.tab.CompactorPreviewTab",
            // Custom Party Finder (mod todo-partyfinder-1018, killer560 2026-10-18): its own tab in Dungeons.
            "gui.tab.CustomPartyFinderTab",
            // Chat History (mod menu-hud-1018, killer560 2026-10-18): its own Chat tab, unlimited history.
            "gui.tab.ChatHistoryTab",
            // Streamer Mode (mod 23ef23da, 2026-10-19): its own Home tab, cheat build only.
            "gui.tab.StreamerModeTab",
            // Tabs added 2026-10-18/19, found by the menu run of 2026-10-22 (mod integrate-1021):
            // Bazaar Advisor (b0ad78bf, Items), Mod User Tag (8186accc, Cosmetics), Held Item Transform out of Player
            // Cosmetics into its own card (ba67f9bd), Legit GFS (f9ba82e3, Misc), Pack Disabler back as its own card
            // (39f341e8), Session Recorder (22b1b7b9), Sound Effects (9c437b1d) and Zoom (19363eb7), all in Misc.
            "gui.tab.BazaarAdvisorTab", "gui.tab.ModTagTab", "gui.tab.HeldItemTab", "gui.tab.LegitGfsTab",
            "gui.tab.PackDisablerTab", "gui.tab.SessionRecorderTab", "gui.tab.SoundEffectsTab", "gui.tab.ZoomTab",
            // Auto Nucleus Run (mod 66283eb4, killer560 2026-10-25): the stub back, no switch, in Misc's cheat block
            // (from Helpers); cheat jar only.
            "gui.tab.AutoNucleusRunTab",
            // Blink and Zero Ping Etherwarp (Dungeons cheat block) and Inventory Walk (Misc cheat block), mod blink-1025,
            // killer560 2026-10-25; cheat jar only.
            "gui.tab.BlinkTab", "gui.tab.ZeroPingEtherwarpTab", "gui.tab.InventoryWalkTab",
            // Left Click Etherwarp (Dungeons cheat block), mod cheat-extras-1025, killer560 2026-10-25; cheat jar only.
            // Folded into the Etherwarp tab (ZeroPingEtherwarpTab) by mod doc-menu-1101, 2026-11-01: no longer a card.
            "gui.tab.LeftClickEtherwarpTab",
            // Relic Helpers (Relic Triggerbot + Relic Look, M7 P5), Dungeons cheat block, mod relic-1025; cheat jar only.
            "gui.tab.RelicHelpersTab",
            // Boss Health (Dungeons, legit), mod boss-hp-1025.
            "gui.tab.BossHealthTab",
            // P3 Status (mod p3-chat-1025, 2026-10-25): F7/M7 P3 status HUD and titles, its own Dungeons card, legit.
            "gui.tab.P3StatusTab",
            // Low Health Alert, Score Warning and Breaker Charges (Dungeon) and Secret Clicked (Dungeon > Secrets), mod
            // dungeon-alerts-1025, 2026-10-25; legit in both builds.
            "gui.tab.LowHealthAlertTab", "gui.tab.ScoreWarningTab", "gui.tab.BreakerChargesTab", "gui.tab.SecretClickedTab",
            // Ban Reports (mod doc-ban-1101, to-do Doc "BAN LOGGER", 2026-11-01): Auto Report Bans, a Home section after
            // his ordered cards, legit in both builds, OFF by default.
            "gui.tab.BanReportTab",
            // Crash Reports (mod crashrep-1104, 2026-11-04): Auto Crash Reports, next to Ban Reports, both builds, OFF.
            "gui.tab.CrashReportTab",
            // Discord Link (mod discordlink-1105, 2026-11-05): Home, after Crash Reports, both builds.
            "gui.tab.DiscordLinkTab",
            // Share To Website (mod sharesite-1119, 2026-11-19): Home, after Discord Link, both builds, ON by default.
            "gui.tab.ShareToWebsiteTab",
            // To-do Doc items of 2026-11-01 (mod doc-extras-1101), legit in both builds: Creation Cooldown and Insta Clear
            // Warning (Dungeons), Gyrokinetic Wand Overlay (Items), Chat Tabs (Chat).
            "gui.tab.CreationCooldownTab", "gui.tab.InstaClearWarningTab", "gui.tab.GyroOverlayTab", "gui.tab.ChatTabsTab",
            // Blood Rush Helper (mod bloodrush-1103, killer560 2026-11-03): its own Dungeons card, legit in both builds.
            "gui.tab.BloodRushHelperTab",
            // AH Flipper and AH Price Copier (mod doc-flip-1101, to-do Doc 2026-11-01), Items, legit cards (the flipper's
            // Main macro rows are cheat-only).
            "gui.tab.AhFlipperTab", "gui.tab.AhPriceCopierTab",
            // AH Price Copier became AH Price Buttons (mod ahbuttons-1103, killer560 2026-11-03), same place in Items.
            "gui.tab.AhPriceButtonsTab",
            // Milestone Display and Salvage Helper (mod featF-1108): Dungeons cards, legit in both builds, OFF.
            "gui.tab.MilestoneTab", "gui.tab.DungeonItemHighlighterTab",
            // Accessory Advisor (mod accadvisor-1113, killer560 2026-11-13): Items card, legit in both builds, OFF.
            "gui.tab.AccessoryAdvisorTab",
            // Chest Value (mod chestvalue-1119): Items card, legit in both builds, OFF.
            "gui.tab.ChestValueTab",
            // Craft Cost (mod craftcost-hud-1126): Items card, legit in both builds, OFF.
            "gui.tab.CraftCostTab",
            // Lowball Calculator and Trade Log (mod lowball-1216): Items cards, legit in both builds, OFF.
            "gui.tab.LowballCalcTab", "gui.tab.TradeLogTab",
            // Lowball Ads and Seller Highlight (mod lowball-adhelper): Items cards, legit in both builds, OFF.
            "gui.tab.LowballAdsTab", "gui.tab.SellerHighlightTab",
            // Joiner Stats (mod sweepfeat-join-1225), Player Blacklist (mod sweepfeat-blacklist-1225): Dungeons cards, legit
            // in both builds, OFF.
            "gui.tab.JoinerStatsTab", "gui.tab.PlayerBlacklistTab");
    /** Sub-tabs renamed by this change: old scope -> new scope. */
    static final Map<String, String> RENAMED = Map.of("Crosshair", "Custom Crosshair",
            // Merged into Chat Keybinds (mod chat-keybinds-merge, killer560 2026-10-08): its rows are now built there.
            "Command Shortcuts", "Custom Commands",
            // Croesus / Chest Profit is "Croesus" since mod hud-key-2 (2026-10-12); its Auto rows are in Auto Croesus.
            "Croesus / Chest Profit", "Croesus",
            // One cheat card since mod apmenu-1121 (killer560 2026-11-21): Auto Clear's rows are on Dungeons Autopilot.
            "Auto Clear", "Dungeons Autopilot");
    /** Tabs merged into another since the fixture: old leaf class -> the class that now holds its rows. */
    static final Map<String, String> MERGED = Map.of("gui.tab.CommandShortcutsTab", "gui.tab.CustomCommandsTab",
            // The Secrets HUD is a section of the one Secret tab (mod doc-auto-1101, killer560 2026-11-01); 511 lists it
            // in goneLeaves, 412 (whose New fixture had it) finds its rows there.
            "gui.tab.DungeonInfoTab", "gui.tab.SecretTab",
            // Sim Keybinds is a section of Sim Settings (mod defoff-1104, killer560 2026-11-04).
            "gui.tab.SimKeybindsTab", "gui.tab.SimSettingsTab");
    private static final Pattern COMBINED = Pattern.compile(".*(, | & ).*");
    /**
     * What the branches merged with this change (mod 3744aa32, 2026-10-08: chat-batch, inv-batch, modchat-party)
     * changed on purpose, on top of the 6a61dfa8 fixtures: tabs removed and added, and tooltips
     * changed, moved or removed, each with the commit that did it. 511 and 513 read it; a stale entry fails.
     */
    static final String MERGED_FILE = "menu-layout-merged.json";

    private MenuLayoutCases() {
    }

    /** A content row as built: who built it (sub-tab scope), its raw label (section signs kept) and where. */
    record Row(String owner, String raw, String label, String key, String tip, boolean header, int x, int y) {
        boolean cheatHeader() {
            return header && raw.startsWith(CHEAT);
        }

        boolean legitHeader() {
            return header && raw.startsWith(LEGIT);
        }
    }

    // ---- 511 ------------------------------------------------------------------------------------------------------

    static void structure(UiCase c) throws Exception {
        String variant = Mod.isCheat() ? "cheat" : "legit";
        boolean testingJar = dev.testkit.gametest.mod.Mod.removedFor20(); // no Mining, Foraging, Garden Plot Menu (RemoveFor20)
        try (AutoCloseable all = allTested(c)) {
            ModScreenDriver d = driver(c);
            List<ModScreenDriver.Node> tree = c.onClient(mc -> d.tree());
            List<String> top = new ArrayList<>();
            for (ModScreenDriver.Node n : tree) {
                top.add(n.name());
            }
            c.note("top level (" + variant + "): " + top);
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(tree, flat);
            Map<String, List<String>> leaves = new LinkedHashMap<>();
            for (ModScreenDriver.Node n : flat) {
                if (!n.folder()) {
                    leaves.computeIfAbsent(cls(n), k -> new ArrayList<>()).add(n.path());
                }
            }
            for (ModScreenDriver.Node n : tree) {
                c.note(n.name() + " -> " + describe(n));
            }

            if (top.contains("Crosshair")) {
                record(c, d, tree, flat, variant);
                c.problem("the menu still has a top-level 'Crosshair' tab (recorded the fixture instead)");
                return;
            }

            // The Option A categories (mod menu-a, 2026-10-12): Favorites is a sidebar entry, not a category. Mining since
            // mod doc-mining-1101 (the pre-2.0 mining features).
            c.check(top.equals(testingJar ? List.of("Home", "Dungeons", "HUD", "Chat", "Items", "Social", "Cosmetics", "Misc", "Profiles")
                            : List.of("Home", "Dungeons", "Mining", "Foraging", "HUD", "Chat", "Items", "Social", "Cosmetics", "Misc", "Profiles")),
                    "the categories are " + top);
            // (a) Crosshair: not top level, a card of HUD (General until the 2026-10-12 regroup), and its rows build there.
            for (String t : top) {
                c.check(!t.toLowerCase(java.util.Locale.ROOT).contains("crosshair"), "a top-level tab is still called '" + t + "'");
            }
            List<String> crosshair = leaves.get("gui.tab.CrosshairTab");
            c.note("CrosshairTab at " + crosshair);
            c.check(crosshair != null && crosshair.size() == 1 && crosshair.get(0).equals(CROSSHAIR_HOME + " > Custom Crosshair"),
                    "the crosshair editor is not the " + CROSSHAIR_HOME + " > Custom Crosshair card: " + crosshair);
            int general = top.indexOf(CROSSHAIR_HOME);
            c.check(general >= 0, "no " + CROSSHAIR_HOME + " category");
            List<Row> rows;
            try (AutoCloseable on = allRows(c)) {
                rows = section(c, d, general, "Custom Crosshair");
            }
            List<String> labels = new ArrayList<>();
            for (Row r : rows) {
                if ("Custom Crosshair".equals(r.owner())) {
                    labels.add(r.label());
                }
            }
            c.note(CROSSHAIR_HOME + " > Custom Crosshair builds " + labels.size() + " rows: " + labels);
            c.check(labels.stream().anyMatch(l -> l.startsWith("Custom Crosshair: ")), "no 'Custom Crosshair:' toggle in General");
            c.check(labels.stream().anyMatch(l -> l.startsWith("Style: ")), "no 'Style:' row in General's crosshair section");
            c.check(labels.contains("Crosshair Preview"), "no crosshair preview in General's crosshair section");
            c.check(labels.size() >= 20, "the crosshair section built only " + labels.size() + " rows");
            boolean found = c.onClient(mc -> {
                try {
                    d.search("crosshair");
                    List<Object> vis = d.visibleTabs();
                    boolean g = vis.stream().anyMatch(t -> CROSSHAIR_HOME.equals(R.get(t, "name")));
                    d.search("");
                    return g;
                } catch (Throwable t) {
                    throw new AssertionError(t);
                }
            });
            c.check(found, "searching 'crosshair' does not surface " + CROSSHAIR_HOME);

            // (b) no combined folders, no other nested folder, no lone tab in a folder.
            for (ModScreenDriver.Node n : flat) {
                if (!n.folder()) {
                    continue;
                }
                if (n.depth() > 0) {
                    c.check(!COMBINED.matcher(n.name()).matches(), "combined folder still there: " + n.path());
                    c.check(NESTED_OK.contains(n.name()), "a folder inside a category: " + n.path()
                            + " (only " + NESTED_OK + " are)");
                }
                c.check(n.children().size() >= 2, "folder " + n.path() + " holds " + n.children().size() + " tab(s)");
            }

            // (d) every tab exactly once, against the menu before the change plus what the branches merged with it
            // changed on purpose (menu-layout-merged.json: tabs those branches removed, tabs they added and where).
            JsonObject fixture = Deny.read("menu-layout-" + variant + ".json");
            JsonObject merged = Deny.read(MERGED_FILE);
            JsonObject goneLeaves = merged.getAsJsonObject("goneLeaves").deepCopy();
            // Tabs only the cheat jar had (the legit fixture never listed them): judged on the cheat variant alone.
            if (variant.equals("cheat") && merged.has("goneCheatLeaves")) {
                for (Map.Entry<String, com.google.gson.JsonElement> g : merged.getAsJsonObject("goneCheatLeaves").entrySet()) {
                    goneLeaves.add(g.getKey(), g.getValue());
                }
            }
            JsonObject newLeaves = merged.getAsJsonObject("newLeaves").deepCopy();
            // A testing jar has no Mining or Foraging (mod RemoveFor20, killer560 2026-11-26): those tabs are not expected.
            if (testingJar) {
                newLeaves.entrySet().removeIf(g -> removedForTesting(g.getValue().getAsString()));
                c.check(top.stream().noneMatch(t -> t.equals("Mining") || t.equals("Foraging")),
                        "a jar without the 2.0-removed features still has a Mining or Foraging category: " + top);
            }
            // New tabs only the cheat jar builds (Swap To Drill On Pigeon, 2026-11-04): expected on cheat, absent on legit.
            if (merged.has("newCheatLeaves")) {
                for (Map.Entry<String, com.google.gson.JsonElement> g : merged.getAsJsonObject("newCheatLeaves").entrySet()) {
                    if (variant.equals("cheat") && !(testingJar && removedForTesting(g.getValue().getAsString()))) {
                        newLeaves.add(g.getKey(), g.getValue());
                    } else {
                        c.check(!leaves.containsKey(g.getKey()), g.getKey() + " is cheat-only but is in the legit menu at "
                                + leaves.get(g.getKey()));
                    }
                }
            }
            // Tabs on the "Remove for 2.0" list are in no testing jar (killer560, 2026-11-26): expected everywhere else.
            if (merged.has("newNotTestingLeaves")) {
                for (Map.Entry<String, com.google.gson.JsonElement> g : merged.getAsJsonObject("newNotTestingLeaves").entrySet()) {
                    if (testingJar) {
                        c.check(!leaves.containsKey(g.getKey()), g.getKey() + " is in a testing jar's menu at " + leaves.get(g.getKey()));
                    } else {
                        newLeaves.add(g.getKey(), g.getValue());
                    }
                }
            }
            Set<String> before = new TreeSet<>(fixture.getAsJsonObject("leaves").keySet());
            int retired = 0;
            for (String cls : goneLeaves.keySet()) {
                if (before.remove(cls)) {
                    retired++;
                    c.check(!leaves.containsKey(cls), cls + " was removed by a merged branch ("
                            + goneLeaves.get(cls).getAsString() + ") but is in the menu at " + leaves.get(cls));
                    c.note("removed on purpose: " + cls + " - " + goneLeaves.get(cls).getAsString());
                }
            }
            c.check(retired == goneLeaves.size(), "only " + retired + " of " + goneLeaves.size()
                    + " goneLeaves were in the " + variant + " fixture - menu-layout-merged.json is stale");
            // Waypoint Routes is older than the fixture, so it is dropped from it while held for after 2.0.
            if (testingJar && before.remove("gui.tab.WaypointRoutesTab")) {
                c.check(!leaves.containsKey("gui.tab.WaypointRoutesTab"), "Waypoint Routes is in the menu at "
                        + leaves.get("gui.tab.WaypointRoutesTab"));
            }
            int kept = 0;
            for (String cls : before) {
                List<String> at = leaves.get(cls);
                if (at == null && MERGED.containsKey(cls) && leaves.containsKey(MERGED.get(cls))) {
                    kept++;
                    c.note("merged: " + fixture.getAsJsonObject("leaves").get(cls).getAsString() + "  ->  "
                            + leaves.get(MERGED.get(cls)));
                } else if (at == null) {
                    c.problem(cls + " (was " + fixture.getAsJsonObject("leaves").get(cls).getAsString()
                            + ") is no longer in the menu");
                } else if (at.size() != 1) {
                    c.problem(cls + " is in the menu " + at.size() + " times: " + at);
                } else {
                    kept++;
                    String was = fixture.getAsJsonObject("leaves").get(cls).getAsString();
                    if (!was.equals(at.get(0))) {
                        c.note("moved: " + was + "  ->  " + at.get(0));
                    }
                }
            }
            for (Map.Entry<String, List<String>> e : leaves.entrySet()) {
                if (!before.contains(e.getKey())) {
                    c.note("new tab " + e.getKey() + " at " + e.getValue());
                    c.check(e.getValue().size() == 1, e.getKey() + " is in the menu " + e.getValue().size() + " times");
                    if (newLeaves.has(e.getKey())) {
                        String want = newLeaves.get(e.getKey()).getAsString();
                        c.check(want.equals(e.getValue().get(0)), e.getKey() + " is at " + e.getValue().get(0)
                                + ", a merged branch put it at " + want);
                    } else {
                        c.check(NEW_LEAVES.contains(e.getKey()), "unexpected new tab " + e.getKey() + " at " + e.getValue());
                    }
                }
            }
            for (String cls : newLeaves.keySet()) {
                c.check(leaves.containsKey(cls), cls + " (added by a merged branch at "
                        + newLeaves.get(cls).getAsString() + ") is not in the menu");
            }
            c.note("tabs from before the change found exactly once: " + kept + " of " + before.size());
            c.check(kept == before.size() && kept > 100, "only " + kept + " of " + before.size() + " tabs found once");
            close(c, d);
        }
    }

    /** True for a Remove-for-2.0 tab path (Mining, Foraging, Anti Macro Check, Waypoint Routes): absent while the mod holds those. */
    static boolean removedForTesting(String path) {
        return path.startsWith("Mining") || path.startsWith("Foraging") || path.equals("Misc > Anti Macro Check")
                || path.endsWith("> Waypoint Routes");
    }

    // ---- 512 ------------------------------------------------------------------------------------------------------

    static void cheatOrder(UiCase c, Deny deny) throws Exception {
        boolean cheat = Mod.isCheat();
        // On a cheat jar, which rows of each sub-tab are cheat-only: built by the cheat jar but not the legit one in the
        // same fresh default layout (both fixtures). No legit row may sit below one of those - which also catches a
        // cheat row with no red header over it (Home's Correction Alarm sat in the middle of Mod & HUD). Rows in
        // neither list (a row an earlier case's settings revealed, the testing build's Mark row) are not judged.
        Map<String, Set<String>> legitRows = new LinkedHashMap<>();
        Map<String, Set<String>> cheatRows = new LinkedHashMap<>();
        if (cheat) {
            for (Map.Entry<String, JsonElement> o : Deny.read("menu-layout-legit.json").getAsJsonObject("rows").entrySet()) {
                // Union, not put: two old scopes can map to one (Command Shortcuts into Chat Keybinds).
                legitRows.computeIfAbsent(RENAMED.getOrDefault(o.getKey(), o.getKey()), x -> new HashSet<>())
                        .addAll(o.getValue().getAsJsonObject().keySet());
            }
            for (Map.Entry<String, JsonElement> o : Deny.read("menu-layout-cheat.json").getAsJsonObject("rows").entrySet()) {
                Set<String> only = new HashSet<>(o.getValue().getAsJsonObject().keySet());
                only.removeAll(legitRows.getOrDefault(RENAMED.getOrDefault(o.getKey(), o.getKey()), Set.of()));
                // Home's Correction Alarm rows moved to a sub-tab of their own; judge them wherever they are built.
                for (String k : only) {
                    cheatRows.computeIfAbsent(RENAMED.getOrDefault(o.getKey(), o.getKey()), x -> new HashSet<>()).add(k);
                }
            }
        }
        legitRowsForSweep = legitRows;
        cheatRowsForSweep = cheatRows;
        try (AutoCloseable all = allTested(c)) {
            ModScreenDriver d = driver(c);
            List<ModScreenDriver.Node> tree = c.onClient(mc -> d.tree());
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(tree, flat);
            // Tab order: in every folder, no legit tab after a cheat-only one.
            int cheatTabs = 0;
            for (ModScreenDriver.Node n : flat) {
                boolean isCheat = cheatOnly(c, n);
                if (isCheat) {
                    cheatTabs++;
                    c.check(cheat, "legit jar: cheat-only tab " + n.path());
                }
                if (!n.folder()) {
                    continue;
                }
                String firstCheat = null;
                for (ModScreenDriver.Node k : n.children()) {
                    if (cheatOnly(c, k)) {
                        if (firstCheat == null) {
                            firstCheat = k.name();
                        }
                    } else if (firstCheat != null) {
                        c.problem(n.path() + ": legit '" + k.name() + "' comes after cheat-only '" + firstCheat + "'");
                    }
                }
            }
            c.note("cheat-only tabs and folders in the tree: " + cheatTabs);
            if (cheat) {
                c.check(cheatTabs > 30, "only " + cheatTabs + " cheat-only tabs - the walk is broken");
            }
            for (ModScreenDriver.Node n : tree) {
                List<String> order = new ArrayList<>();
                for (ModScreenDriver.Node k : n.children()) {
                    order.add((cheatOnly(c, k) ? "[C] " : "") + k.name());
                }
                c.note(n.name() + ": " + order);
            }

            // Section order inside each tab, in every layout a toggle opens.
            int[] layouts = {0};
            int[] redHeaders = {0};
            Set<String> found = new LinkedHashSet<>();
            for (int i = 0; i < tree.size(); i++) {
                ModScreenDriver.Node topNode = tree.get(i);
                int sections = topNode.folder() ? topNode.children().size() : 1;
                for (int j = 0; j < sections; j++) {
                    int top = i;
                    int sec = j;
                    String where = topNode.name() + (topNode.folder() ? " > " + topNode.children().get(j).name() : "");
                    c.onClient(mc -> {
                        try {
                            open(d, top, sec, deny);
                            sweep(c, d, where, deny, found, layouts, redHeaders, cheat);
                        } catch (Throwable t) {
                            c.problem("'" + where + "': " + UiCase.describe(t));
                        }
                        return null;
                    });
                }
            }
            c.note("layouts checked: " + layouts[0] + ", red section headers seen: " + redHeaders[0]);
            for (String f : found) {
                c.problem(f);
            }
            c.check(layouts[0] > 100, "only " + layouts[0] + " layouts checked - the sweep did not reach the menu");
            if (cheat) {
                c.check(redHeaders[0] > 10, "only " + redHeaders[0] + " red headers seen on a cheat jar");
            } else {
                c.check(redHeaders[0] == 0, "legit jar shows " + redHeaders[0] + " red header(s)");
            }
            close(c, d);
        }
    }

    /** Owner sub-tab -> label keys the legit jar builds there (cheat jars only; empty otherwise). */
    private static Map<String, Set<String>> legitRowsForSweep = Map.of();
    /** Owner sub-tab -> label keys only the cheat jar builds there (cheat jars only; empty otherwise). */
    private static Map<String, Set<String>> cheatRowsForSweep = Map.of();

    private static void sweep(UiCase c, ModScreenDriver d, String where, Deny deny, Set<String> found, int[] layouts,
                              int[] red, boolean cheat) throws Throwable {
        checkOrder(d, where, "", found, red, cheat);
        layouts[0]++;
        List<String> seen = new ArrayList<>();
        for (int guard = 0; guard < 200; guard++) {
            AbstractWidget target = null;
            String name = null;
            for (AbstractWidget w : d.content()) {
                var m = TabSweep.TOGGLE.matcher(ModScreenDriver.label(w));
                if (d.isSettingsButton(w) && m.matches() && !seen.contains(m.group(1))) {
                    target = w;
                    name = m.group(1);
                    break;
                }
            }
            if (target == null) {
                return;
            }
            seen.add(name);
            if (deny.button(ModScreenDriver.label(target)) != null) {
                continue;
            }
            ModScreenDriver.press(target);
            d.rebuild();
            checkOrder(d, where, " (with " + name + " flipped)", found, red, cheat);
            layouts[0]++;
            AbstractWidget again = toggle(d, name);
            ModScreenDriver.press(again != null ? again : target);
            d.rebuild();
        }
    }

    /** In each sub-tab's rows (top to bottom): no orange header after a red one, and no header with nothing under it. */
    private static void checkOrder(ModScreenDriver d, String where, String state, Set<String> found, int[] red,
                                   boolean cheat) throws Exception {
        Map<String, List<Row>> byOwner = new LinkedHashMap<>();
        for (Row r : rows(d, null)) {
            byOwner.computeIfAbsent(r.owner(), k -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<String, List<Row>> e : byOwner.entrySet()) {
            List<Row> rs = e.getValue();
            rs.sort(Comparator.comparingInt(Row::y).thenComparingInt(Row::x));
            Set<String> legit = state.isEmpty() && !UNSCOPED.equals(e.getKey()) ? legitRowsForSweep.get(e.getKey()) : null;
            Set<String> cheatOnly = cheatRowsForSweep.getOrDefault(e.getKey(), Set.of());
            if (legit != null) {
                // Default layout, cheat jar: no row the legit jar builds here may sit below a cheat-only one.
                Row firstCheatRow = null;
                for (Row r : rs) {
                    if (r.key().isEmpty()) {
                        continue;
                    }
                    if (cheatOnly.contains(r.key()) && !legit.contains(r.key())) {
                        if (firstCheatRow == null) {
                            firstCheatRow = r;
                        }
                    } else if (legit.contains(r.key()) && firstCheatRow != null && r.y() > firstCheatRow.y()) {
                        found.add("'" + where + "' > " + e.getKey() + ": legit row '" + r.label()
                                + "' sits below cheat-only row '" + firstCheatRow.label() + "'");
                    }
                }
            }
            String firstRed = null;
            for (int k = 0; k < rs.size(); k++) {
                Row r = rs.get(k);
                if (r.cheatHeader()) {
                    red[0]++;
                    if (!cheat) {
                        found.add("'" + where + "' > " + e.getKey() + ": red header '" + r.label() + "' on a legit jar" + state);
                    }
                    if (firstRed == null) {
                        firstRed = r.label();
                    }
                } else if (r.legitHeader() && firstRed != null) {
                    found.add("'" + where + "' > " + e.getKey() + ": legit section '" + r.label()
                            + "' comes after cheat section '" + firstRed + "'" + state);
                }
                if ((r.cheatHeader() || r.legitHeader()) && k == rs.size() - 1) {
                    found.add("'" + where + "' > " + e.getKey() + ": header '" + r.label() + "' has nothing under it" + state);
                }
            }
        }
    }

    // ---- 513 ------------------------------------------------------------------------------------------------------

    static void tooltips(UiCase c, Deny deny) throws Exception {
        String variant = Mod.isCheat() ? "cheat" : "legit";
        JsonObject fixture = Deny.read("menu-layout-" + variant + ".json");
        try (AutoCloseable all = allTested(c)) {
            ModScreenDriver d = driver(c);
            List<ModScreenDriver.Node> tree = c.onClient(mc -> d.tree());
            Map<String, Map<String, String>> now = collect(c, d, tree, deny);
            close(c, d);
            // What every row shows now (owner sub-tab -> label key -> tooltip), so an intended change can be written into
            // menu-layout-merged.json from what the menu really says rather than from a truncated failure line.
            Path nowFile = Report.dir().resolve("menu-tooltips-now-" + variant + ".json");
            Files.createDirectories(nowFile.getParent());
            Files.writeString(nowFile, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                    .toJson(new java.util.TreeMap<>(now)), StandardCharsets.UTF_8);
            // No scoped key names a tab that the change took away (it would never be found again).
            Set<String> namesNow = new HashSet<>();
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(tree, flat);
            for (ModScreenDriver.Node n : flat) {
                namesNow.add(n.name().toLowerCase(java.util.Locale.ROOT));
            }
            // The Option A regroup (mod menu-a) renamed every category, but each tab keeps its old category for the
            // category-scoped keys (gui.tab.MenuCategories.legacyCategory): those names still resolve.
            c.onClient(mc -> {
                for (ModScreenDriver.Node n : flat) {
                    if (!n.folder()) {
                        namesNow.add(((String) Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", n.tab()))
                                .toLowerCase(java.util.Locale.ROOT));
                    }
                }
                return null;
            });
            Set<String> gone = new TreeSet<>();
            for (JsonElement e : fixture.getAsJsonArray("names")) {
                String n = e.getAsString().toLowerCase(java.util.Locale.ROOT);
                if (!namesNow.contains(n)) {
                    gone.add(n);
                }
            }
            // The four flipper cards live on as sections of the Flipper card, which files their rows under the old names.
            if (Mod.has("gui.tab.FlipperTab")) {
                gone.removeAll(List.of("bazaar flipper", "bazaar advisor", "ah flipper", "ah advisor"));
            }
            // Tooltips the merged branches changed on purpose: "owner\0key" -> {text, to?, why} or {gone}.
            Map<String, JsonObject> intended = new LinkedHashMap<>();
            for (JsonElement e : Deny.read(MERGED_FILE).getAsJsonArray("tooltips")) {
                JsonObject o = e.getAsJsonObject();
                // An entry with "variant" applies to that jar only (map-overhaul-1015: Funny Map is real on the cheat
                // jar and gone on the legit one).
                if (o.has("variant") && !o.get("variant").getAsString().equals(variant)) {
                    continue;
                }
                intended.put(o.get("owner").getAsString() + "\0" + o.get("key").getAsString(), o);
            }
            Set<String> applicable = new LinkedHashSet<>();
            Set<String> used = new HashSet<>();
            int compared = 0;
            int moved = 0;
            for (Map.Entry<String, JsonElement> o : fixture.getAsJsonObject("rows").entrySet()) {
                String owner = RENAMED.getOrDefault(o.getKey(), o.getKey());
                for (Map.Entry<String, JsonElement> r : o.getValue().getAsJsonObject().entrySet()) {
                    String key = r.getKey();
                    String was = r.getValue().getAsString();
                    if (was.isEmpty()) {
                        continue;
                    }
                    compared++;
                    Map<String, String> m = now.get(owner);
                    String got = m == null ? null : m.get(key);
                    JsonObject change = intended.get(o.getKey() + "\0" + key);
                    if (change != null) {
                        applicable.add(o.getKey() + "\0" + key);
                    }
                    if (was.equals(got)) {
                        continue;
                    }
                    if (change != null) {
                        used.add(o.getKey() + "\0" + key);
                        if (change.has("gone")) {
                            // Removed with its setting: its sub-tab no longer builds the row.
                            if (got != null) {
                                c.problem("'" + owner + "' row '" + key + "' was removed on purpose ("
                                        + change.get("gone").getAsString() + ") but still shows \"" + got + "\"");
                            } else {
                                c.note("row '" + owner + "/" + key + "' removed on purpose: " + change.get("gone").getAsString());
                            }
                            continue;
                        }
                        String to = change.has("to") ? change.get("to").getAsString() : owner;
                        // "renamed": the row's label (its tooltip key) changed, e.g. the British-spelling sweep's
                        // "center dot" -> "centre dot"; the new key must carry the text.
                        String newKey = change.has("renamed") ? change.get("renamed").getAsString() : key;
                        String want = change.get("text").getAsString();
                        Map<String, String> there = now.get(to);
                        String gotThere = there == null ? null : there.get(newKey);
                        if (want.equals(gotThere)) {
                            c.note("row '" + owner + "/" + key + "' changed on purpose" + (to.equals(owner) ? "" : " (now in '"
                                    + to + "')") + (newKey.equals(key) ? "" : " (now '" + newKey + "')") + ": "
                                    + change.get("why").getAsString());
                        } else {
                            c.problem("tooltip for '" + owner + "' row '" + key + "'"
                                    + (newKey.equals(key) ? "" : " (now '" + newKey + "')") + " should now be (in '" + to + "') \""
                                    + want + "\" (" + change.get("why").getAsString() + "), shows "
                                    + (gotThere == null ? "none (row not built there)" : "\"" + gotThere + "\""));
                        }
                        continue;
                    }
                    if (got == null && gone.contains(key)) {
                        // The accordion header of a folder this change removed (Map, Leap & Party; Timers, Score &
                        // Boss): there is no such row any more, so nothing to show a tooltip on.
                        c.note("header row '" + key + "' went with its folder");
                        continue;
                    }
                    // A row that moved to another sub-tab (Correction Alarm out of Mod & HUD) or a header now drawn by
                    // another folder: the same key showing the same text anywhere counts.
                    String elsewhere = null;
                    for (Map.Entry<String, Map<String, String>> e : now.entrySet()) {
                        if (was.equals(e.getValue().get(key))) {
                            elsewhere = e.getKey();
                            break;
                        }
                    }
                    if (elsewhere != null) {
                        moved++;
                        c.note("row '" + key + "' moved from '" + owner + "' to '" + elsewhere + "', same tooltip");
                        continue;
                    }
                    c.problem("tooltip changed for '" + owner + "' row '" + key + "': was \"" + was + "\", now "
                            + (got == null ? "none (row not built there)" : "\"" + got + "\""));
                }
            }
            for (String k : applicable) {
                if (!used.contains(k)) {
                    c.problem("menu-layout-merged.json lists '" + k.replace('\0', '/') + "' as changed, but it shows the "
                            + "fixture's text: the entry is stale");
                }
            }
            c.note("intended tooltip changes from merged branches: " + used.size() + " of " + intended.size()
                    + " listed (the rest are rows this variant never had)");
            c.check(!used.isEmpty(), "no intended tooltip change applied - menu-layout-merged.json was not read");
            c.note("rows with a tooltip compared: " + compared + " (" + moved + " moved to another sub-tab)");
            c.check(compared > 500, "only " + compared + " tooltips compared - the walk is broken");

            c.note("tab names gone since the fixture: " + gone);
            @SuppressWarnings("unchecked")
            Map<String, String> descriptions = (Map<String, String>) R.getStatic(R.cls(TIPS), "DESCRIPTIONS");
            int orphans = 0;
            for (String key : new TreeSet<>(descriptions.keySet())) {
                for (String g : gone) {
                    if (key.startsWith(g + "/")) {
                        orphans++;
                        c.problem("orphaned scoped tooltip '" + key + "': no tab is called '" + g + "' any more");
                    }
                }
            }
            c.note("orphaned scoped tooltips: " + orphans);
        }
    }

    // ---- 514 ------------------------------------------------------------------------------------------------------

    static void screenshots(UiCase c) throws Exception {
        String variant = Mod.isCheat() ? "cheat" : "legit";
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = (Boolean) Mod.call(hud, "isAutoScale");
        int[] oldWindow = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        try (AutoCloseable all = allTested(c)) {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", false);
                return null;
            });
            c.ctx().getInput().resizeWindow(1920, 1080);
            c.ticks(3);
            c.onClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
                return null;
            });
            c.ticks(3);
            ModScreenDriver d = driver(c);
            int tops = c.onClient(mc -> {
                McCompat.setScreen(mc, d.screen);
                return d.topTabs().size();
            });
            c.ticks(3);
            int shots = 0;
            for (int i = 0; i < tops; i++) {
                int top = i;
                // Option A menu (mod menu-a): a category is a grid of cards, scrolled by gridScroll; a single-tab
                // entry (Profiles) is a page in the content pane, scrolled by scrollOffset.
                Object[] st = c.onClient(mc -> {
                    try {
                        d.select(top);
                        d.rebuild();
                        boolean grid = d.isFolder(d.topTabs().get(top));
                        return new Object[]{R.get(d.topTabs().get(top), "name"),
                                grid ? (Integer) R.get(d.screen, "gridMax") : d.maxScroll(),
                                grid ? (Integer) R.get(d.screen, "gridH") - 20 : d.visibleContentHeight(), grid};
                    } catch (Throwable t) {
                        throw new AssertionError(t);
                    }
                });
                String name = (String) st[0];
                int max = (Integer) st[1];
                int step = Math.max(20, (Integer) st[2] - 20);
                boolean grid = (Boolean) st[3];
                int page = 0;
                for (int off = 0; ; off += step) {
                    int o = Math.min(off, max);
                    c.onClient(mc -> {
                        try {
                            if (grid) {
                                R.setStatic(d.screenCls, "gridScroll", o);
                            } else {
                                d.scrollTo(o);
                            }
                            d.rebuild();
                        } catch (Throwable t) {
                            throw new AssertionError(t);
                        }
                        return null;
                    });
                    c.ticks(3);
                    // Assert the menu is what is on screen, on this category, with rows in it, before the shot.
                    String why = c.onClient(mc -> {
                        if (McCompat.screen(mc) != d.screen) {
                            return "the mod menu is not on screen (" + McCompat.screen(mc) + ")";
                        }
                        int sel = (Integer) R.getStatic(d.screenCls, "selectedTab");
                        if (sel != top) {
                            return "selected tab " + sel + ", wanted " + top;
                        }
                        if (grid) {
                            return ((List<?>) Mod.call(d.screen, "cards")).isEmpty() ? "the category shows no cards" : null;
                        }
                        return d.content().isEmpty() ? "the content pane is empty" : null;
                    });
                    if (why != null) {
                        c.problem(name + ": " + why);
                        break;
                    }
                    String shot = c.name() + "-" + variant + "-" + String.format("%02d", i) + "-"
                            + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-") + "-p" + (++page);
                    Path taken = c.ctx().takeScreenshot(Report.fileName(shot));
                    Path kept = Report.screenshot(shot, taken);
                    c.check(kept != null, "no screenshot for " + shot);
                    shots++;
                    if (o >= max) {
                        break;
                    }
                }
                c.note(name + ": " + page + " page(s) at GUI 2");
            }
            c.note("screenshots taken: " + shots);
            c.check(shots >= tops, "only " + shots + " screenshots for " + tops + " categories");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", oldAuto);
                mc.options.guiScale().set(oldGui);
                return null;
            });
            c.ctx().getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            c.ticks(5);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    // ---- shared ---------------------------------------------------------------------------------------------------

    static ModScreenDriver driver(UiCase c) {
        return c.onClient(mc -> {
            try {
                R.setStatic(R.cls(ModScreenDriver.MOD_SCREEN), "tabs", null);
                return new ModScreenDriver(mc);
            } catch (Throwable t) {
                throw new AssertionError("could not open gui.ModScreen: " + UiCase.describe(t), t);
            }
        });
    }

    /**
     * A testing jar (mod -PtestingBuild) shows untested tabs in its Untested category; for the duration, count every
     * tab tested (TestedFeatures' repo list, in memory only) so the normal menu is what is walked. A no-op otherwise.
     */
    @SuppressWarnings("unchecked")
    static AutoCloseable allTested(UiCase c) {
        if (JarIndex.peek(JarIndex.ROOT + "testing.TestedFeatures") == null) {
            return () -> { };
        }
        Object[] saved = c.onClient(mc -> {
            try {
                R.setStatic(R.cls(ModScreenDriver.MOD_SCREEN), "tabs", null);
                new ModScreenDriver(mc); // runs TestingMenu.arrange, which records the normal leaves
                Class<?> tf = R.cls("testing.TestedFeatures");
                Set<String> repo = (Set<String>) R.getStatic(tf, "repo");
                Set<String> untested = (Set<String>) R.getStatic(tf, "markedUntested");
                Map<String, String> normal = (Map<String, String>) R.cls("testing.TestingMenu")
                        .getMethod("normalLeaves").invoke(null);
                Set<String> everything = new HashSet<>(repo);
                everything.addAll(normal.keySet());
                Object[] keep = {repo, new HashSet<>(untested)};
                R.setStatic(tf, "repo", everything);
                untested.clear();
                R.setStatic(R.cls(ModScreenDriver.MOD_SCREEN), "tabs", null);
                return keep;
            } catch (Throwable t) {
                throw new AssertionError("could not count every tab tested: " + UiCase.describe(t), t);
            }
        });
        c.note("testing jar: every tab counted as tested while this case walks the menu");
        return () -> c.onClient(mc -> {
            Class<?> tf = R.cls("testing.TestedFeatures");
            R.setStatic(tf, "repo", saved[0]);
            Set<String> untested = (Set<String>) R.getStatic(tf, "markedUntested");
            untested.addAll((Set<String>) saved[1]);
            R.setStatic(R.cls(ModScreenDriver.MOD_SCREEN), "tabs", null);
            return null;
        });
    }

    private static String cls(ModScreenDriver.Node n) {
        return n.tab().getClass().getName().replace(Mod.ROOT, "");
    }

    static boolean cheatOnly(UiCase c, ModScreenDriver.Node n) {
        return c.onClient(mc -> {
            try {
                return (Boolean) n.tab().getClass().getMethod("isCheatOnly").invoke(n.tab());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static String describe(ModScreenDriver.Node n) {
        if (!n.folder()) {
            return "(a tab)";
        }
        List<String> out = new ArrayList<>();
        for (ModScreenDriver.Node k : n.children()) {
            out.add(k.folder() ? k.name() + " " + describe(k) : k.name());
        }
        return out.toString();
    }

    /** Select top-level tab {@code top}, open its section {@code sec} (and every folder inside), and every collapsible. */
    static void open(ModScreenDriver d, int top, int sec, Deny deny) throws Throwable {
        Object topTab = d.topTabs().get(top);
        d.select(top);
        if (d.isFolder(topTab)) {
            d.expanded(topTab).add(sec);
            d.expandAll(d.subTabs(topTab).get(sec));
        }
        d.rebuild();
        d.openCollapsibles(deny, new ArrayList<>());
    }

    /** The rows of {@code top}'s section named {@code sectionName} (its only section when the tab is not a folder). */
    private static List<Row> section(UiCase c, ModScreenDriver d, int top, String sectionName) {
        return c.onClient(mc -> {
            try {
                Object topTab = d.topTabs().get(top);
                int sec = 0;
                if (d.isFolder(topTab)) {
                    List<Object> subs = d.subTabs(topTab);
                    sec = -1;
                    for (int i = 0; i < subs.size(); i++) {
                        if (sectionName.equals(R.get(subs.get(i), "name"))) {
                            sec = i;
                        }
                    }
                    if (sec < 0) {
                        return List.of();
                    }
                }
                open(d, top, sec, Deny.load());
                return rows(d, (String) R.get(topTab, "name"));
            } catch (Throwable t) {
                throw new AssertionError(UiCase.describe(t), t);
            }
        });
    }

    /** What the selected tab built, with each row's owner and (when {@code topName} is given) its tooltip. */
    static List<Row> rows(ModScreenDriver d, String topName) throws Exception {
        Method describe = R.cls(TIPS).getMethod("describe", String.class, AbstractWidget.class, String.class);
        Method key = R.cls(TIPS).getMethod("key", String.class);
        @SuppressWarnings("unchecked")
        Map<AbstractWidget, String> scopes = (Map<AbstractWidget, String>) R.getStatic(R.cls(TIPS), "SCOPES");
        List<Row> out = new ArrayList<>();
        for (AbstractWidget w : d.content()) {
            String raw = w.getMessage().getString();
            String label = ModScreenDriver.label(w);
            String k = (String) key.invoke(null, raw);
            String owner = scopes.get(w);
            // The category the menu itself looks the tooltip up under (the tab's category before the 2026-10-12
            // regroup, so category-scoped keys still answer): gui.ModScreen.tooltipCategory.
            String tip = topName == null || k.isEmpty() ? null
                    : (String) describe.invoke(null, Mod.staticCall("gui.ModScreen", "tooltipCategory", w), w, raw);
            out.add(new Row(owner == null ? UNSCOPED : owner, raw, label, k, tip == null ? "" : tip,
                    w instanceof StringWidget, w.getX(), w.getY()));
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

    /** {@link DefaultsOff1104Cases#allOn} plus the menu search's scan flag, so a row hidden while its switch or choice
     *  is off (hide-dependents-1214) is built too. */
    static AutoCloseable allRows(UiCase c) throws Exception {
        AutoCloseable on = DefaultsOff1104Cases.allOn(c);
        c.onClient(mc -> {
            R.setStatic(Mod.cls("gui.tab.BaseTab"), "searchScan", true);
            return null;
        });
        return () -> {
            c.onClient(mc -> {
                R.setStatic(Mod.cls("gui.tab.BaseTab"), "searchScan", false);
                return null;
            });
            on.close();
        };
    }

    /** owner sub-tab -> label key -> tooltip, every section of every category opened in turn (default layout). */
    private static Map<String, Map<String, String>> collect(UiCase c, ModScreenDriver d, List<ModScreenDriver.Node> tree,
                                                            Deny deny) {
        Map<String, Map<String, String>> out = new TreeMap<>();
        // The switches that start OFF since defoff-1104 are put ON for the walk: their rows hide while off, and the
        // fixtures were recorded with them on.
        try (AutoCloseable on = allRows(c)) {
            walk(c, d, tree, deny, out, null);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return out;
    }

    private static void walk(UiCase c, ModScreenDriver d, List<ModScreenDriver.Node> tree, Deny deny,
                             Map<String, Map<String, String>> out, java.util.function.Consumer<Row> sink) {
        for (int i = 0; i < tree.size(); i++) {
            ModScreenDriver.Node topNode = tree.get(i);
            // The accordion's header rows are cards since the Option A menu (mod menu-a): their hover text.
            Map<String, String> cards = c.onClient(mc -> d.cardTips(topNode));
            for (Map.Entry<String, String> e : cards.entrySet()) {
                out.computeIfAbsent(UNSCOPED, x -> new TreeMap<>()).putIfAbsent(e.getKey(), e.getValue());
            }
            int sections = topNode.folder() ? topNode.children().size() : 1;
            for (int j = 0; j < sections; j++) {
                int top = i;
                int sec = j;
                c.onClient(mc -> {
                    try {
                        open(d, top, sec, deny);
                        for (Row r : rows(d, topNode.name())) {
                            if (!r.key().isEmpty()) {
                                out.computeIfAbsent(r.owner(), x -> new TreeMap<>()).putIfAbsent(r.key(), r.tip());
                                if (sink != null) {
                                    sink.accept(r);
                                }
                            }
                        }
                    } catch (Throwable t) {
                        c.problem("walking " + topNode.name() + " section " + sec + " threw " + UiCase.describe(t));
                    }
                    return null;
                });
            }
        }
    }

    // ---- 1209 -----------------------------------------------------------------------------------------------------

    /** Rows that may show no hover text, with the reason: key (or "owner/key") -> why. Read from tooltip-allow.json. */
    private static Map<String, String> tipAllow() {
        Map<String, String> m = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : Deny.read("tooltip-allow.json").getAsJsonObject("keys").entrySet()) {
            m.put(e.getKey(), e.getValue().getAsString());
        }
        return m;
    }

    /** Every control (not a plain text label) on every card shows a real hover description: not empty, not the label again. */
    static void tooltipsAll(UiCase c, Deny deny) throws Exception {
        String variant = Mod.isCheat() ? "cheat" : "legit";
        Map<String, String> allow = tipAllow();
        Map<String, String> bad = new TreeMap<>();
        Set<String> seen = new HashSet<>();
        int[] controls = {0};
        try (AutoCloseable all = allTested(c)) {
            ModScreenDriver d = driver(c);
            List<ModScreenDriver.Node> tree = c.onClient(mc -> d.tree());
            java.util.function.Consumer<Row> check = r -> {
                int colon = r.label().indexOf(':');
                String name = colon > 0 ? r.label().substring(0, colon).trim() : r.label().trim();
                // Like the menu search: a long label or a sentence is a line of explanation, not a setting.
                if (r.header() || name.length() > 48 || name.contains(". ") || !seen.add(r.owner() + " " + r.key())) {
                    return;
                }
                controls[0]++;
                String tip = r.tip().strip();
                String why = tip.isEmpty() ? "no tooltip"
                        : tip.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "")
                        .equals(r.key().replaceAll("[^a-z0-9]", "")) ? "tooltip only repeats the label"
                        : tip.length() < 20 ? "tooltip too short: " + tip : null;
                if (why != null && !allow.containsKey(r.key()) && !allow.containsKey(r.owner().toLowerCase(java.util.Locale.ROOT) + "/" + r.key())) {
                    bad.put(r.owner() + " / " + r.key(), why);
                }
            };
            try (AutoCloseable on = allRows(c)) {
                walk(c, d, tree, deny, new TreeMap<>(), check);
                // The menu search's own scan builds every row of every tab, also the ones a switch hides while it is off.
                List<ModScreenDriver.Node> flat = new ArrayList<>();
                ModScreenDriver.flatten(tree, flat);
                Method describeScoped = R.cls(TIPS).getMethod("describeScoped", String.class, String.class, String.class);
                Method describeLive = R.cls(TIPS).getMethod("describe", String.class, AbstractWidget.class, String.class);
                Method key = R.cls(TIPS).getMethod("key", String.class);
                for (ModScreenDriver.Node n : flat) {
                    if (n.folder()) {
                        continue;
                    }
                    c.onClient(mc -> {
                        try {
                            String name = (String) R.get(n.tab(), "name");
                            String category = (String) Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", n.tab());
                            @SuppressWarnings("unchecked")
                            List<AbstractWidget> scan = (List<AbstractWidget>) n.tab().getClass().getMethod("searchScanWidgets").invoke(n.tab());
                            for (AbstractWidget w : scan) {
                                String text = w.getMessage().getString();
                                String plain = net.minecraft.ChatFormatting.stripFormatting(text);
                                String k = (String) key.invoke(null, text);
                                int colon = plain == null ? -1 : plain.indexOf(':');
                                String label = plain == null ? "" : colon > 0 ? plain.substring(0, colon).trim() : plain.trim();
                                if (k.isEmpty() || label.length() > 48 || label.contains(". ")) {
                                    continue;
                                }
                                String tip = (String) describeScoped.invoke(null, name, category, text);
                                if (tip == null || tip.isBlank()) {
                                    tip = (String) describeLive.invoke(null, category, w, text); // a hover set on the widget itself
                                }
                                check.accept(new Row(name, text, plain, k, tip == null ? "" : tip, w instanceof StringWidget, 0, 0));
                            }
                        } catch (Throwable t) {
                            c.problem("scanning " + n.path() + " threw " + UiCase.describe(t));
                        }
                        return null;
                    });
                }
            }
            close(c, d);
        }
        Path file = Report.dir().resolve("tooltip-audit-" + variant + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(bad), StandardCharsets.UTF_8);
        c.check(controls[0] > 500, "the walk saw only " + controls[0] + " controls - the menu was not walked");
        c.note(controls[0] + " controls walked, " + bad.size() + " without a real tooltip (list: " + file + ")");
        int n = 0;
        for (Map.Entry<String, String> e : bad.entrySet()) {
            if (n++ < 60) {
                c.problem("'" + e.getKey() + "': " + e.getValue());
            }
        }
        if (bad.size() > 60) {
            c.problem((bad.size() - 60) + " more rows without a tooltip; the full list is " + file);
        }
    }

    private static void record(UiCase c, ModScreenDriver d, List<ModScreenDriver.Node> tree,
                               List<ModScreenDriver.Node> flat, String variant) throws Exception {
        Map<String, String> leaves = new TreeMap<>();
        Set<String> names = new TreeSet<>();
        for (ModScreenDriver.Node n : flat) {
            names.add(n.name());
            if (!n.folder()) {
                leaves.put(cls(n), n.path());
            }
        }
        Map<String, Map<String, String>> rows = collect(c, d, tree, Deny.load());
        close(c, d);
        JsonObject out = new JsonObject();
        out.addProperty("_doc", "Recorded by 511-ui-menu-layout from the menu before killer560's 2026-10-07 layout "
                + "report (Crosshair still top level): every node name, every leaf tab (class -> path) and the tooltip "
                + "each row showed (owner sub-tab -> label key -> tooltip). Variant " + variant + ".");
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        out.add("names", gson.toJsonTree(names));
        out.add("leaves", gson.toJsonTree(leaves));
        out.add("rows", gson.toJsonTree(rows));
        Path file = Report.dir().resolve("menu-layout-" + variant + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, gson.toJson(out), StandardCharsets.UTF_8);
        c.note("recorded " + leaves.size() + " leaf tabs and " + rows.size() + " row owners to " + file);
    }

    static void close(UiCase c, ModScreenDriver d) {
        c.onClient((Minecraft mc) -> {
            McCompat.setScreen(mc, null);
            d.select(0);
            return null;
        });
    }
}
