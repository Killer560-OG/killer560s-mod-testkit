package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.DependentsProbe;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mod hide-dependents-1214: a color, slider or sub-switch is only in its tab while the switch it belongs to is on, and
 * the switch rebuilds the tab when pressed. Each entry is "tab | switches to turn on first | parents (any one shows the
 * rows) | dependent rows". A dependent "*" means everything under the parent.
 */
final class HideDependentsCases {

    private HideDependentsCases() {
    }

    private static final String[] TABLE = {
        "ArrowPoisonTab||Warn When Taking Out A Bow|Warn Below;Warning Sound",
        "AutoAcceptInvitesTab||Auto Accept Invites|*",
        "AutoChocolateFactoryTab||Buy Best Upgrade|Upgrade Delay",
        "AutoLividTab||Armor Swap|Loadout",
        "BeaconTunerTab||Auto Tune|Click Delay",
        "BeeheemothHighlightTab||Highlight;ESP (Through Walls)|Color",
        "BlessingsTab||Blessings HUD|*",
        "BloodRushHelperTab||Show Others' Spots|Others' Spots Color",
        "BossHealthTab||Boss Health|*",
        "BreakerAuraTab||Legit Multi Break|Burst Multi Break (flags Grim)",
        "BreakerAuraTab||Edit Mode|Pause In Edit Mode",
        "ChatHiderTab||Chat Hider|*",
        "ChestLootCompactTab||Chest Loot Compact|Show;Keep Rare Rewards",
        "ChocolateFactoryTab||Egg ESP|Hide Found Eggs",
        "CrashReportTab||Auto Crash Reports|Include My Minecraft Name;Include My Discord",
        "CrosshairTab||Custom Crosshair|*",
        "DoublePowderAlertTab||2x Powder Alert|*",
        "DungeonInfoTab||Secrets HUD|*",
        "EnderNodesTab||Highlight Boxes|Box Style;Fill Opacity",
        "EnderNodesTab||Tracer Lines|Tracer Count",
        "EnderNodesTab||Path Line|Path Color",
        "LastBreathHelperTab||Last Breath Helper|*",
        "StandingSpotsTab||Standing Spots|*",
        "WitherAimSpotsTab||Wither Aim Spots|Stand Box Color;Aim Marker Color;Marker Size",
        "WitherAimSpotsTab||Only Show On M7|Show i4 Spot In F7",
        "I4SensorsTab||Solver|Hit Color;Show Predictions",
        "I4SensorsTab|Solver|Show Predictions|Prediction Color",
        "LagDisplayTab||Color By Value|Good Color;Okay Color;Bad Color;Awful Color",
        "LeapCounterTab||Leap Counter|*",
        "LeapCounterTab||Leap Alert Title|Alert Text",
        "LiveMapTab||Dungeon Map|*",
        "LividSolverTab||Draw Line To Livid|Tracer Thickness",
        "LockpickHelperTab||Lockpick Helper|*",
        "MaxorAggroSphereTab||Aggro Sphere|*",
        "MaxorTab||Highlight Crystals|Highlight Color;Box Style",
        "MiningCommissionHudTab||Commission Mobs|Commission Mob Color;Commission Mob Style",
        "MiningEventsTab||Event Sound|Event Sound Choice",
        "MiningGoldenGoblinTab||Highlight Box;Tracer|Golden Color;Diamond Color",
        "MiningPowderGhastTab||Highlight Box;Tracer|Box Color",
        "P3NavTab||Gate Highlight|Gate Style;Gate Line Width",
        "P3NavTab||Terminal Highlight;Device Highlight|Highlight Style;Current Section Only",
        "P3StatusTab||P3 Status|*",
        "PackDisablerTab||Pack Disabler|*",
        "PathfindingTab||Show Path|Path Mode;Dim Path;Path Color",
        "PathfindingTab||Target Label|Target Color",
        "PriceTooltipTab||Est. Item Value|Value Breakdown",
        "QuiverDisplayTab||Low Arrow Alert|Low Arrow Sound;Low Arrow Threshold",
        "SecretWaypointsTab||Show Crypts|Crypt Color",
        "SecretWaypointsTab||Show Princes|Prince Color",
        "SimonSaysTab||Show Highlights|Style",
        "SimonSaysTab||Show Highlights;Show Numbers|1st Color;2nd Color;3rd Color",
        "SimonSaysTab||Auto Message|Reset Message",
        "SoundDisablerTab||Sound Disabler|Volume Sliders",
        "StorageSearchTab||Chest ESP|ESP Through Walls;ESP Time;Chest ESP Color",
        "TerminalSolverTab|Terminal Solver|Panes|Panes Color",
        "TerminalSolverTab|Terminal Solver|Starts With|Starts With Color",
        "TerminalSolverTab|Terminal Solver|Select|Select All Color",
        "ThornTab||Stun Spot Waypoints|Stun Spot Color;Stun Spot Labels",
        "ThornTab||Thorn Highlight|Thorn ESP Through Walls",
        "TickTimersTab||Purple Pad Highlight|Show All Pads;Pad Color",
        "TickTimersTab||Goldor Start|Show Total",
        "TreasureChestAlertTab||Treasure Chest Alert|*",
        "TreasureChestHighlightTab||Treasure Chest Highlight|*",
        "WaypointRoutesTab||Line To Next;Route Lines|Line Width",
        "WitherDoorsTab||Fairy Door|Fairy Door Color",
        "WitherDragonsTab||Spawn Timers|Timer Style;Timer Symbol",
        "WitherDragonsTab||Dragon Title|Title For;Title Sound",
        "WitherDragonsTab||Dragon Priority|First Dragon Only;Solo Priority",
        "ZoomTab||Scroll While Zoomed|Scroll Step",
        // The 12-15 walk of every tab.
        "AutoArrowAlignTab||Trigger Bot|Trigger Bot Only During P3;Trigger Bot Delay;Trigger Bot Clicks Per Tick;Leave Last Arrow;Disable Trigger Bot While Crouching",
        "AutoArrowAlignTab||Aura|Aura Only During P3;Disable Aura While Crouching;Aura Clicks Per Tick;Turn And Click Same Tick;Aura Cooldown;Aura Range",
        "AutoClearTab||Hide When Low|Hide Below;Wait Until",
        "AutoClearTab||Leave Rooms Early|Tic Tac Toe;Water Board;Quiz",
        "AutoClearTab||Sell When Nearly Full|Free Slots Left",
        "AutoExperimentsTab||Auto-Solve Superpairs|Superpairs Pairs",
        "AutoLividTab||Armor Swap|Loadout",
        "AutoLividTab||Auto Aim|Aim At Head;Smoothing",
        "AutoSellTab||Quick Drop|Quick Drop Delay",
        "BazaarOrderHelperTab||Highlight Outbid|Outbid Color",
        "BazaarOrderHelperTab||Highlight Filled|Filled Color",
        "BazaarOrderHelperTab||Highlight Expired|Expired Color",
        "BeamsSolverTab||Solver Highlight|Solver Highlight Line Width",
        "BlazeSolverTab||Solver Highlight|Solver Highlight Line Width",
        "BoulderSolverTab||Solver Highlight|Solver Highlight Line Width",
        "IceFillSolverTab||Solver Highlight|Solver Highlight Line Width",
        "IcePathSolverTab||Solver Highlight|Solver Highlight Line Width",
        "IcePathSolverTab||Show Silverfish Hitbox|Silverfish Hitbox Style",
        "LividSolverTab||Solver Highlight|Solver Highlight Line Width",
        "P4PlatformHighlightTab||Solver Highlight|Solver Highlight Line Width",
        "QuizSolverTab||Solver Highlight|Solver Highlight Line Width",
        "TeleportMazeSolverTab||Solver Highlight|Solver Highlight Line Width",
        "TicTacToeSolverTab||Solver Highlight|Solver Highlight Line Width",
        "WaterSolverTab||Solver Highlight|Solver Highlight Line Width",
        "WeirdosSolverTab||Solver Highlight|Solver Highlight Line Width",
        "BlessingsTab||Power|Power Color",
        "BlessingsTab||Time|Time Color",
        "BlessingsTab||Wisdom|Wisdom Color",
        "BlessingsTab||Stone|Stone Color",
        "BlessingsTab||Life|Life Color",
        "BlinkTab||Show HUD|HUD Style",
        "BloodCampTab||Spawn Line|Spawn Line Width",
        "BloodCampTab||Kill Sound|Kill Sound Type;Sound Volume",
        "ChocolateFactoryTab||Upgrade Warning|Warning Sound;Warn Every",
        "ChocolateFactoryTab||Barn Full Warning|Barn Spaces Left;Barn Warning Only In Hunt",
        "ChocolateFactoryTab||Stray Timer|Stray Timer Ding;Keep Menu Open For Timer",
        "CollectionTrackerTab||Only Recent|Recent Window",
        "CrosshairTab||Outline|Outline Thickness;Outline Color",
        "CustomCommandsTab||Reparty|Invite Delay",
        "CustomCommandsTab||Auto Rejoin;Rejoin After Kick|Rejoin Window",
        "CustomCommandsTab||Rejoin After Kick;Auto Rejoin|Rejoin Window",
        "PartyCommandsTab||Reinvite|Reinv Delay",
        "DoorKeysTab||Show Tracer|Tracer Thickness",
        "DungeonQueueTab|Party Finder Overlay|Highlight|Joinable Color;Blocked Color",
        "DungeonQueueTab|Party Finder Overlay|Member Count|Count Color",
        "EtherwarpOverlayTab||Show When Failed|Failed Color",
        "InteractiveMapTab||Interactive Map|*",
        "ItemAlertsTab||Bottle Full Alert|Bottle Sound;Bottle Display",
        "ItemAlertsTab||Runebook Rarity Alert|Runebook Sound;Runebook Display",
        "LeapMenuTab||\"Leaping To\" Message|Leaping To Message",
        "LegitGfsTab||Legit GFS|*",
        "LiveMapTab||Dungeon Map Mini Boss|Mini Boss Map Color",
        "LiveMapTab|Funny Map|Show Mimic Room|Mimic Room Color",
        "LiveMapTab||Extra Info Overlay|Extra Info Scale",
        "MenuThemeTab||Theme Music|Music;Play Preview;Music Volume",
        "MenuThemeTab||Themed Main Menu|Main Menu Style;Main Menu Scene",
        "MobEspTab||Wither Boss Highlight|Wither Style",
        "MobEspTab||Wither ESP;Wither Boss Highlight|Wither Style",
        "ModTagTab||Show Me As A Mod User|Show As",
        "RagAxeTab||M7 Wither King Line|M7 Wither King Line Lead",
        "RagAxeTab||M7 Dragon Spawns|M7 Dragon Spawns Lead",
        "RagAxeTab||M7 Necron Drop-down|M7 Necron Drop-down Lead",
        "RagAxeTab||M7 Storm (P2)|M7 Storm (P2) Lead",
        "RagAxeTab||F5/M5 Livid|F5/M5 Livid Lead",
        "RelicHelpersTab||Relic Spawn Timer|Relic Spawn Ticks",
        "RelicHelpersTab||Relic Triggerbot|Pick Up Relics;Place Relics;Swap To Relic",
        "RelicHelpersTab||Relic Look|Look At Relic;Look At Cauldron;Look Range",
        "RngMeterTab||RNG Meter Overlay Enabled|*",
        "ScoreCalculatorTab||Mimic Killed Msg|Mimic Killed Msg Message",
        "ScoreCalculatorTab||Prince Killed Msg|Prince Killed Msg Message",
        "ScoreCalculatorTab||Bat Killed Msg|Bat Killed Msg Message",
        "ScoreCalculatorTab||270 Title|270 Title Text",
        "ScoreCalculatorTab||270 Party Message|Send 270 Now",
        "ScoreCalculatorTab||300 Title|300 Title Text",
        "ScoreCalculatorTab||300 Party Message|Send 300 Now",
        "ScoreWarningTab||Crypt Reminder|Remind At;Tell Party",
        "SpotifyTab||Send Lyrics To Chat|Chat Destination;Lyrics Mode;Chat Censor",
        "SpotifyTab||My Lyrics In F5;Highlight Word In F5;Song In F5;My Name in F5|F5 Colors",
        "SpotifyTab||Spotify HUD;Send Lyrics To Chat;My Lyrics In F5;Show Others' Songs|Hide In Dungeons",
        "SplitTimersTab||P5 Dragon Lines;P5 Relic Lines|P5 Lines Position",
        "TerracottaTimerTab||Terracotta Timer|*",
        "ThornTab||Thorn Highlight|Thorn Color",
        "ThornTab||Spirit Bear Highlight|Spirit Bear Color",
        "ThornTab||Spirit Mob Highlight|Spirit Mob Color",
        "ThornTab||Spirit Bow Highlight|Spirit Bow Color",
        "ThornTab||Thorn Highlight;Spirit Bear Highlight;Spirit Mob Highlight;Spirit Bow Highlight|Thorn ESP Style;Thorn ESP Line Width",
        "FlipperTab||Flipper|*",
        "FlipperTab||Hold Time Scoring|Min Profit Per Day",
        "FlipperTab||Bazaar Advisor;Bazaar Flipper|Buy With;Sell To;Rank By;Min Profit Per Cycle",
        "FlipperTab||AH Advisor;AH Flipper|Min Profit;Min Profit %;Max Buy Price;Undercut;Min Listings",
        // What a running flipper goes by shows for the flipper alone, with the advisor beside it off.
        "FlipperTab||Bazaar Flipper;Bazaar Advisor|Buy With;Sell To;Rank By;Min Profit Per Cycle;Max New Orders;Target Purse;Menu Speed",
        "FlipperTab||AH Flipper;AH Advisor|Min Profit;Min Profit %;Max Buy Price;Undercut;Min Listings;Max Buys Per Session",
        "FlipperTab||Auto Relist;AH Flipper;AH Advisor|Min Sell Price;Relist at My Last Price;Relist Duration",
        "FlipperTab||Auto Relist;Bazaar Flipper;Hold Time Scoring|Max Hold Time",
        "FlipperTab||Bazaar Flipper;Auto Relist;Hold Time Scoring|Max Hold Time",
        "FlipperTab||AH Flipper;Bazaar Flipper|Start Both;Start Both Key",
        "FlipperTab|AH Flipper|Bazaar Flipper;Auto Relist|Coin Split;Priority",
        "AutoKickTab||F1|Floor 1",
        "AutoKickTab||F2|Floor 2",
        "AutoKickTab||F3|Floor 3",
        "AutoKickTab||F4|Floor 4",
        "AutoKickTab||F5|Floor 5",
        "AutoKickTab||F6|Floor 6",
        "AutoKickTab||F7|Floor 7",
        "AutoKickTab||M1|Master 1",
        "AutoKickTab||M2|Master 2",
        "AutoKickTab||M3|Master 3",
        "AutoKickTab||M4|Master 4",
        "AutoKickTab||M5|Master 5",
        "AutoKickTab||M6|Master 6",
        "AutoKickTab||M7|Master 7",
        "InventoryWalkTab||Arrow Keys Turn|Arrow Turn Speed",
        "InventoryWalkTab||Stop To Click|Pause After Click",
        "TerminalAuraTab||Leap Delay|Leap Delay Time",
        "CorrectionAlarmTab||Correction Alarm|*",
        "ThornTab||Stun Spot Waypoints|Box Style",
        "I4SensorsTab||Solver|Box Style",
        "DungeonAlertsTab||Wither King Statue Box|Box Style",
        "AutoClearTab||Do Puzzles|Puzzle Stall Timeout",
        "DoorKeysTab||Blood Key|Blood Circle Color",
        "DoorKeysTab||Wither Key|Wither Circle Color",
        "DoorKeysTab|Pickup Shape=Sphere|Blood Key|Blood Sphere Color",
        "DoorKeysTab|Pickup Shape=Sphere|Wither Key|Wither Sphere Color",
        "IcePathSolverTab|Solver Highlight|Outline Next Stop|Solver Next Box Color",
        "IcePathSolverTab|Solver Highlight|Show Silverfish Hitbox|Solver Hitbox Color",
        "WeirdosSolverTab|Solver Highlight|Show Ruled-Out Chests|Solver Wrong Chest Color",
    };

    static void hide(UiCase c) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        Object[] gate = new Object[1];
        List<String> problems = new ArrayList<>();
        int[] done = new int[1];
        try {
            gate[0] = c.onClient(mc -> {
                Object was = Mod.staticCall("util.SkyblockGate", "isEnabled");
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                // Other players' lines keep the F5 colors on the page, and this switch starts on.
                Mod.set("spotify.SongShareConfig", "setShowOthers", false);
                return was;
            });
            List<String> names = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object t : MenuACases.leaves()) {
                    out.add(t.getClass().getSimpleName());
                }
                return out;
            });
            for (String entry : TABLE) {
                String[] f = entry.split("\\|", -1);
                if (!names.contains(f[0])) {
                    // Remove-for-2.0 tabs are not in the menu.
                    c.note("not in this menu: " + entry);
                    continue;
                }
                String why = c.onClient(mc -> check(f, done));
                if (why != null) {
                    problems.add(f[0] + " [" + f[2] + "] " + why);
                }
            }
            String key = c.onClient(mc -> resetBox());
            if (key != null) {
                problems.add("SimonSaysTab [Announce Key] " + key);
            }
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                if (gate[0] != null) {
                    Mod.staticCall("util.SkyblockGate", "setEnabled", gate[0]);
                }
                McCompat.setScreen(mc, null);
                return null;
            });
        }
        c.note(done[0] + " parent switches checked off and on");
        c.check(done[0] >= 40, "only " + done[0] + " entries ran");
        c.check(problems.isEmpty(), problems.size() + " problem(s): " + String.join(" | ", problems));
    }

    /** Parents off: no dependent row. First parent on: every dependent row, and the press asked for a rebuild. */
    static String check(String[] f, int[] done) {
        try {
            Object tab = MenuACases.leaf(f[0]);
            int[] rebuilds = new int[1];
            Runnable rebuild = () -> rebuilds[0]++;
            String[] parents = f[2].split(";");
            // The card's own switch first: most tabs show nothing under it while it is off.
            for (AbstractWidget w : build(tab, rebuild)) {
                if (w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch")) {
                    if (!List.of(parents).contains(label(w))) {
                        set(tab, label(w), true, rebuild);
                    }
                    break;
                }
            }
            for (String pre : f[1].split(";")) {
                if (pre.contains("=")) {
                    pick(tab, pre.substring(0, pre.indexOf('=')), pre.substring(pre.indexOf('=') + 1), rebuild);
                } else if (!pre.isEmpty()) {
                    set(tab, pre, true, rebuild);
                }
            }
            for (String p : parents) {
                set(tab, p, false, rebuild);
            }
            List<AbstractWidget> off = build(tab, rebuild);
            int before = rebuilds[0];
            set(tab, parents[0], true, rebuild);
            if (rebuilds[0] == before) {
                return "pressing it did not rebuild the tab";
            }
            List<AbstractWidget> on = build(tab, rebuild);
            done[0]++;
            if (f[3].equals("*")) {
                return on.size() > off.size() ? null : "nothing appears under it (" + off.size() + " -> " + on.size() + ")";
            }
            List<String> wrong = new ArrayList<>();
            for (String d : f[3].split(";")) {
                if (has(off, d)) {
                    wrong.add("'" + d + "' shows while off");
                }
                if (!has(on, d)) {
                    wrong.add("'" + d + "' missing while on");
                }
            }
            return wrong.isEmpty() ? null : String.join(", ", wrong);
        } catch (RuntimeException | AssertionError e) {
            return UiCase.describe(e);
        }
    }

    /** tkcover2-smalls-1223: Simon Says' Announce Key sends the Reset Message too, so with only the key set its box is there. */
    private static String resetBox() {
        try {
            Object tab = MenuACases.leaf("SimonSaysTab");
            set(tab, "Auto Message", false, NOOP);
            Mod.call(tab, "onKeyCaptured", 75); // K
            if (!has(build(tab, NOOP), "Reset Message")) {
                return "'Reset Message' missing with the Announce Key set and Auto Message off";
            }
            Mod.call(tab, "onKeyCaptured", (Integer) Mod.field("util.Keys", "ESCAPE"));
            return has(build(tab, NOOP), "Reset Message") ? "'Reset Message' shows with the key cleared and Auto Message off" : null;
        } catch (RuntimeException | AssertionError e) {
            return UiCase.describe(e);
        }
    }

    @SuppressWarnings("unchecked")
    static List<AbstractWidget> build(Object tab, Runnable rebuild) {
        return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 340, rebuild);
    }

    private static String label(AbstractWidget w) {
        String t = ChatFormatting.stripFormatting(w.getMessage().getString());
        int colon = t.lastIndexOf(": ");
        return (colon < 0 ? t : t.substring(0, colon)).strip();
    }

    static boolean has(List<AbstractWidget> widgets, String name) {
        return widgets.stream().anyMatch(w -> DependentsProbe.named(w, name));
    }

    static void set(Object tab, String name, boolean on, Runnable rebuild) {
        for (AbstractWidget w : build(tab, rebuild)) {
            if (w.getClass().getSimpleName().equals("SettingsButtonWidget") && label(w).equals(name)) {
                if ((Boolean) Mod.call(w, "isOn") != on) {
                    Mod.call(w, "press");
                }
                return;
            }
        }
        throw new AssertionError("no switch '" + name + "'");
    }

    /** Steps the selector until it shows {@code value}. */
    private static void pick(Object tab, String name, String value, Runnable rebuild) {
        for (int step = 0; step < 12; step++) {
            AbstractWidget row = build(tab, rebuild).stream().filter(w -> label(w).equals(name)).findFirst()
                    .orElseThrow(() -> new AssertionError("no selector '" + name + "'"));
            if (ChatFormatting.stripFormatting(row.getMessage().getString()).strip().equals(name + ": " + value)) {
                return;
            }
            Mod.call(row, "press");
        }
        throw new AssertionError("'" + name + "' never showed " + value);
    }

    // ---- 1215-ui-hide-dependents-audit ------------------------------------------------------------------------------

    /**
     * Rows the walk may see while their nearest switch is off, "Tab|row label" (a final * on the label matches a
     * prefix, a lone * the whole tab), each group with the reason it is not a dependent of that switch.
     */
    private static final java.util.Set<String> ALLOW = java.util.Set.of(
        // Settings pages and screen themes: under no switch.
        "HomeMainTab|*", "SimSettingsTab|*", "MenuThemeTab|*", "ProfitTrackerTab|*", "WindowLayoutTab|*",
        "AutoUpdateTab|Theme", "CroesusTab|Theme", "CustomItemsTab|Theme", "DisplayOptionsTab|Swap Accounts Theme",
        "FriendsListTab|Theme", "InventoryThemeTab|Theme", "LeapMenuTab|Theme",
        // Picked while off: the card is hidden while Streamer Mode is on (1215-ui-off-banner-live).
        "StreamerModeTab|Option",
        // Keys and tools that work while the switch is off (a toggle keybind is how it is turned on).
        "CustomCommandsTab|Reparty Toggle Keybind", "SpotifyTab|Next Key",
        "SpotifyTab|Play/Pause Key", "SpotifyTab|Previous Key", "SpotifyTab|Rewind Key", "SpotifyTab|Skip Ahead Key",
        "SpotifyTab|Volume Down Key", "SpotifyTab|Volume Up Key", "SpotifyTab|Rewind/Skip Step",
        "SpotifyTab|Volume Key Step", "SpotifyTab|Spotify Volume", "SpotifyTab|Display Censor",
        "SpotifyTab|Music Source", "BreakerAuraTab|Choose Breaker Aura Config", "BreakerAuraTab|Clear Picked",
        "BreakerAuraTab|Pick Block Key", "AutoRoutesTab|Start Recording Key", "SimonSaysTab|Announce Key",
        "StorageSearchTab|Open Bind 1", "InteractiveMapTab|Go + Secret Key", "InteractiveMapTab|Locked Door Key",
        "InventorySorterTab|Dump Key", "BlinkTab|Charge Key", "ShortsTab|Play/Pause",
        "FlipperTab|Bazaar Advisor Toggle Keybind", "FlipperTab|AH Advisor Toggle Keybind",
        "FlipperTab|Bazaar Flipper Toggle Keybind", "FlipperTab|AH Flipper Toggle Keybind",
        // Used by more of the tab than the switch that shares its word.
        "CroesusTab|Price Mode", "LeapMenuTab|Default Order", "TerminalSolverTab|Melody Scale",
        "TerminalSolverTab|Terminal Scale", "TerminalSolverTab|Click Sound", "AutoClearTab|Blood Rush",
        "AutoClearTab|Clear Weapon", "AutoClearTab|Mob Timeout", "AutoClearTab|Mode",
        "AutoClearTab|Route Stall Timeout", "AutoClearTab|Wait Until",
        "ThornTab|Thorn ESP Line Width", "ThornTab|Thorn ESP Style", "LagDisplayTab|Stutter Threshold",
        "SpotifyTab|F5 Colors", "SpotifyTab|F5 Text Color", "SpotifyTab|F5 Highlight Color", // also other players' lines
        "InteractiveMapTab|Double-Press Window", "FlipperTab|Max Hold Time",
        "PriceTooltipTab|Average Over", "PriceTooltipTab|Value Mode", "RunSummaryTab|PB Minimum Score",
        // Applies while that switch is OFF (the switch replaces the row).
        "AutoBloodCampTab|Miss Percent", "AutoBloodCampTab|Trigger Offset", "AutoTerminalTab|First Click Delay",
        "InventorySorterTab|Random Extra Ticks", "InventorySorterTab|Ticks Between Moves",
        // Own selectors and sizes with a word in common, or under no switch of the tab.
        "Ap3Tab|Current Node Color", "AutoRoutesTab|Dungeon Breaker Color", "AutoRoutesTab|Active Node Color",
        "AutoRoutesTab|Start Color", "HealthAndManaBarsTab|Absorption Color", "HealthAndManaBarsTab|Held Item Name",
        "CosmeticsTab|My Size", "CosmeticsTab|Others' Size", "CosmeticsTab|Width", "CosmeticsTab|Height",
        "CosmeticsTab|Thickness",
        // Only a word in common with the switch.
        "AutoKickTab|Floor Source", // picks the floor whose switch and requirements apply, times judged or not
        "AutoKickTab|Runs On The Floor", // a requirement of its own, not the floor time
        "FlipperTab|Sell To", // Bazaar Advisor's section, not the Bazaar Flipper's Claim My Sell Offers
        "Ap3Tab|Default Node Size", "Ap3Tab|Node Messages", "AutoCroesusTab|Reroll Below",
        "ChocolateFactoryTab|Slot Highlight Style", // follows Highlight Best Upgrade / Highlight Strays, not Hitman Slot Costs
        "AutoExperimentsTab|First Click Delay", "AutoI4Tab|Aim Shake", "AutoRoutesTab|Kill Mimic",
        "AutoRoutesTab|Breaker Block Display", "AutoRoutesTab|Breaker Block Style", "AutoRoutesTab|Breaker Style",
        "AutoHarpTab|Count", // Repeat Song's selector, not Count Only 100% Runs'
        "AutoTerminalTab|Click Order", "AutoTerminalTab|Max Delay", "AutoTerminalTab|Min Delay",
        "BlinkTab|Charge Mode", "BlinkTab|Charge Ticks", "BloodRushHelperTab|My Spots Color",
        "WitherAimSpotsTab|Release At Tick", "FreecamTab|Speed", "GoldorTriggerbotTab|Click Type",
        "InteractiveMapTab|Path Timeout", "InteractiveMapTab|Ticks Between Etherwarps",
        "InventoryHudTab|Item Opacity", "LiveMapTab|Room Labels", "MapCyclerTab|Max Rooms Before Blood",
        "PetWheelTab|Page Name", "QuizSolverTab|Solver Answer Color", "RealTimeTab|Time Zone",
        "SecretAuraTab|Click Cooldown", "TerminalAuraTab|Delay", "TooltipScrollTab|Lines Per Scroll",
        "TradeTotalTab|Lowball At", // Deal Rating's percent whichever value rates the deal, not Rate By Lowball Value's
        "WeirdosSolverTab|Solver Correct Chest Color"
    );

    /**
     * Walks every tab of the menu with no table: all switches off, then the card's own switch on alone, then each
     * other switch on alone. In each state a value row (color, slider, selector, text box) that shares a word with
     * switches of its tab must be hidden unless one of them is on; with everything off, any value row is a dependent.
     */
    static void audit(UiCase c) throws Exception {
        java.util.Set<String> suspects = new java.util.TreeSet<>();
        int[] counts = new int[3];
        List<String> errors = everyTab(c, name -> walk(name, suspects, counts));
        List<String> bad = new ArrayList<>();
        for (String s : suspects) {
            String[] f = s.split("\\|", -1);
            boolean ok = ALLOW.contains(f[0] + "|*") || ALLOW.contains(f[0] + "|" + f[3]);
            for (String a : ALLOW) {
                ok |= a.endsWith("*") && (f[0] + "|" + f[3]).startsWith(a.substring(0, a.length() - 1));
            }
            System.out.println("[hideaudit] " + (ok ? "allowed " : "SUSPECT ") + s);
            String line = f[0] + " '" + f[3] + "' shows while '" + f[2] + "' is off";
            if (!ok && !bad.contains(line)) {
                bad.add(line);
            }
        }
        errors.forEach(e -> System.out.println("[hideaudit] ERROR " + e));
        c.note(counts[0] + " tabs walked, " + counts[1] + " switches pressed, " + counts[2] + " value rows seen, "
                + suspects.size() + " suspect rows, " + bad.size() + " tab rows not allowed");
        c.check(counts[0] >= 150 && counts[1] >= 500 && counts[2] >= 80, "the walk did not cover the menu: " + counts[0]
                + " tabs, " + counts[1] + " presses, " + counts[2] + " value rows");
        c.check(errors.isEmpty(), errors.size() + " tab(s) could not be walked: " + String.join(" | ", errors));
        c.check(bad.isEmpty(), bad.size() + " dependent row(s) not hidden: " + String.join(" | ", bad));
    }

    /** Runs {@code visit} for every tab of the menu, off the Skyblock gate, and puts every setting back; returns what threw. */
    private static List<String> everyTab(UiCase c, java.util.function.Consumer<String> visit) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        Object[] gate = new Object[1];
        List<String> errors = new ArrayList<>();
        try {
            gate[0] = c.onClient(mc -> {
                Object was = Mod.staticCall("util.SkyblockGate", "isEnabled");
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return was;
            });
            List<String> names = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object t : MenuACases.leaves()) {
                    out.add(t.getClass().getSimpleName());
                }
                return out;
            });
            for (String name : names) {
                String err = c.onClient(mc -> {
                    try {
                        visit.accept(name);
                        return null;
                    } catch (RuntimeException | AssertionError e) {
                        return name + ": " + UiCase.describe(e);
                    } finally {
                        McCompat.setScreen(mc, null);
                    }
                });
                if (err != null) {
                    errors.add(err);
                }
            }
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                if (gate[0] != null) {
                    Mod.staticCall("util.SkyblockGate", "setEnabled", gate[0]);
                }
                McCompat.setScreen(mc, null);
                return null;
            });
        }
        return errors;
    }

    // ---- 1222-ui-dependents-labels ----------------------------------------------------------------------------------

    /**
     * Every label a tab hands to dependents(), switch or row, is on a row that tab builds. A label no row has hides
     * nothing, so its row stays on screen while the switch is off. Player Cosmetics' own page is not read (its build asks the relay).
     */
    static void labels(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("the lists also name cheat rows");
            return;
        }
        DependentsProbe.LABELS.clear();
        DependentsProbe.calls = 0;
        List<String> errors = everyTab(c, HideDependentsCases::buildAll);
        List<String> missing = new ArrayList<>();
        DependentsProbe.LABELS.forEach((label, found) -> {
            if (!found) {
                missing.add(label);
            }
        });
        missing.forEach(m -> System.out.println("[hidelabels] on no row: " + m));
        c.note(DependentsProbe.calls + " dependents() calls, " + DependentsProbe.LABELS.size() + " labels, "
                + missing.size() + " on no row");
        c.check(DependentsProbe.LABELS.size() >= 300, "the probe saw only " + DependentsProbe.LABELS.size() + " labels");
        c.check(errors.isEmpty(), errors.size() + " tab(s) could not be built: " + String.join(" | ", errors));
        c.check(missing.isEmpty(), missing.size() + " label(s) in a dependents list on no row of the tab: "
                + String.join(", ", missing));
    }

    /** Builds every row of a tab; while a label is still on none, again with its switches on and its selectors stepped. */
    @SuppressWarnings("unchecked")
    private static void buildAll(String name) {
        Object tab = MenuACases.leaf(name);
        DependentsProbe.tab = name;
        try {
            List<AbstractWidget> rows = (List<AbstractWidget>) Mod.call(tab, "searchScanWidgets");
            for (int step = 0; step < 8 && DependentsProbe.missing(); step++) {
                for (AbstractWidget w : rows) {
                    if (isSwitch(w) ? !(Boolean) Mod.call(w, "isOn")
                            : w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isCycling")) {
                        Mod.call(w, "press");
                    }
                }
                rows = (List<AbstractWidget>) Mod.call(tab, "searchScanWidgets");
            }
        } finally {
            DependentsProbe.tab = null;
        }
    }

    private static boolean isSwitch(AbstractWidget w) {
        return w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch");
    }

    /** A row that holds a value: a color, a slider, a selector or a text box (never a switch, header or action). */
    private static boolean isValue(AbstractWidget w) {
        String k = w.getClass().getSimpleName();
        for (Class<?> c = w.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getSimpleName().contains("Slider")) {
                return true;
            }
        }
        if (w instanceof net.minecraft.client.gui.components.EditBox) {
            return true;
        }
        if (!k.equals("SettingsButtonWidget") || isSwitch(w)) {
            return false;
        }
        String raw = w.getMessage().getString();
        return (Boolean) Mod.call(w, "isCycling") || raw.contains("■")
                || ChatFormatting.stripFormatting(raw).contains(": ");
    }

    private static boolean isHeader(AbstractWidget w) {
        return w instanceof net.minecraft.client.gui.components.StringWidget && w.getMessage().getString().contains("\u00a7l");
    }

    private static final Runnable NOOP = () -> { };

    /** Presses the n-th switch named {@code name} when it does not read {@code on}; false when it would not move. */
    private static boolean flip(Object tab, String name, boolean on, int[] counts) {
        for (AbstractWidget w : build(tab, NOOP)) {
            if (isSwitch(w) && label(w).equals(name)) {
                if ((Boolean) Mod.call(w, "isOn") == on) {
                    return true;
                }
                Mod.call(w, "press");
                counts[1]++;
                break;
            }
        }
        for (AbstractWidget w : build(tab, NOOP)) {
            if (isSwitch(w) && label(w).equals(name)) {
                return (Boolean) Mod.call(w, "isOn") == on;
            }
        }
        return !on;
    }

    /** Every visible switch but {@code keep} off, until nothing changes. */
    private static void othersOff(Object tab, String keep, int[] counts) {
        java.util.Set<String> stuck = new java.util.HashSet<>();
        for (int pass = 0; pass < 12; pass++) {
            boolean any = false;
            for (AbstractWidget w : build(tab, NOOP)) {
                String l = label(w);
                if (isSwitch(w) && !l.equals(keep) && (Boolean) Mod.call(w, "isOn") && !stuck.contains(l)) {
                    if (!flip(tab, l, false, counts)) {
                        stuck.add(l);
                    }
                    any = true;
                }
            }
            if (!any) {
                return;
            }
        }
    }

    private static void walk(String name, java.util.Set<String> suspects, int[] counts) {
        Object tab = MenuACases.leaf(name);
        if (System.getProperty("testkit.hidedump") != null || System.getenv("TESTKIT_HIDEDUMP") != null) {
            StringBuilder sb = new StringBuilder();
            for (Object o : (List<?>) Mod.call(tab, "searchScanWidgets")) {
                AbstractWidget w = (AbstractWidget) o;
                sb.append(isSwitch(w) ? "S:" : isValue(w) ? "V:" : isHeader(w) ? "## " : "b:").append(label(w)).append(" | ");
            }
            System.out.println("[hidedump] " + name + " >> " + sb);
        }
        String first = null;
        for (AbstractWidget w : build(tab, NOOP)) {
            if (isSwitch(w)) {
                first = label(w);
                break;
            }
            if (isValue(w)) {
                break;
            }
        }
        List<AbstractWidget> start = build(tab, NOOP);
        boolean anySwitch = false;
        for (AbstractWidget w : start) {
            anySwitch |= isSwitch(w);
            if (isValue(w)) {
                counts[2]++;
            }
        }
        if (!anySwitch) {
            return;
        }
        counts[0]++;
        // A card whose first row is its switch: on alone, then each other switch on alone beside it.
        if (first != null && flip(tab, first, true, counts)) {
            othersOff(tab, first, counts);
            scan(name, "card on", build(tab, NOOP), first, false, suspects);
            List<String> subs = new ArrayList<>();
            for (AbstractWidget w : build(tab, NOOP)) {
                if (isSwitch(w) && !label(w).equals(first) && !subs.contains(label(w))) {
                    subs.add(label(w));
                }
            }
            for (String sub : subs) {
                if (flip(tab, sub, true, counts)) {
                    scan(name, sub + " on", build(tab, NOOP), first, false, suspects);
                    othersOff(tab, first, counts);
                }
            }
        }
        othersOff(tab, null, counts);
        scan(name, "all off", build(tab, NOOP), first, true, suspects);
        if (first == null) {
            // Several features side by side: each switch on alone.
            List<String> subs = new ArrayList<>();
            for (AbstractWidget w : build(tab, NOOP)) {
                if (isSwitch(w) && !subs.contains(label(w))) {
                    subs.add(label(w));
                }
            }
            for (String sub : subs) {
                if (flip(tab, sub, true, counts)) {
                    scan(name, sub + " on", build(tab, NOOP), null, false, suspects);
                    othersOff(tab, null, counts);
                }
            }
        }
    }

    /** Words too common to tie a row to a switch. */
    private static final java.util.Set<String> STOP = java.util.Set.of("show", "hide", "highlight", "auto", "enable",
            "enabled", "custom", "only", "the", "in", "to", "on", "of", "for", "and", "at", "by", "when", "while", "all",
            "my", "use", "hud", "solver", "color", "style", "mode", "key", "text", "size", "scale", "width", "line", "time",
            "sound", "box", "menu", "with", "from", "per", "is", "as", "no", "not");

    private static java.util.Set<String> words(String label) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String t : label.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) {
            String word = t.length() > 3 && t.endsWith("s") ? t.substring(0, t.length() - 1) : t;
            if (word.length() >= 2 && !STOP.contains(word)) {
                out.add(word);
            }
        }
        return out;
    }

    /**
     * Adds "tab|state|owner|row" for each value row that shares a word with switches of its tab while none of those
     * switches is on (Path Line off, Path Color showing); with everything off, for every value row under the card's switch.
     */
    private static void scan(String tab, String state, List<AbstractWidget> rows, String first, boolean allOff,
            java.util.Set<String> suspects) {
        List<java.util.Set<String>> names = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Boolean> on = new ArrayList<>();
        for (AbstractWidget w : rows) {
            if (isSwitch(w)) {
                labels.add(label(w));
                names.add(words(label(w)));
                on.add((Boolean) Mod.call(w, "isOn"));
            }
        }
        boolean seenFirst = false;
        for (AbstractWidget w : rows) {
            if (isSwitch(w)) {
                seenFirst = true;
            } else if (isValue(w)) {
                String l = label(w);
                if (allOff && first != null && seenFirst) {
                    suspects.add(tab + "|all off|" + first + "|" + l);
                    continue;
                }
                if (l.endsWith(" Key") || l.endsWith("Keybind")) {
                    continue;
                }
                java.util.Set<String> mine = words(l);
                String owner = null;
                boolean anyOn = false;
                for (int i = 0; i < names.size(); i++) {
                    if (!java.util.Collections.disjoint(names.get(i), mine)) {
                        anyOn |= on.get(i);
                        owner = owner == null && !on.get(i) ? labels.get(i) : owner;
                    }
                }
                if (owner != null && !anyOn) {
                    suspects.add(tab + "|" + state + "|" + owner + "|" + l);
                }
            }
        }
    }
}
