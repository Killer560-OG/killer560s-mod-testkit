package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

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
        "AutoAcceptInvitesTab||Auto Accept Invites|*",
        "AutoChocolateFactoryTab||Buy Best Upgrade|Upgrade Delay",
        "AutoCorrectTab||Auto Correct Enabled|*",
        "AutoLividTab||Walk To Mid|Set Mid Here",
        "BeaconTunerTab||Auto Tune|Click Delay",
        "BeeheemothHighlightTab||Highlight;ESP (Through Walls)|Color",
        "BlessingsTab||Blessings HUD|*",
        "BloodRushHelperTab||Show Others' Spots|Others' Spots Color",
        "BloodRushHelperTab||Filled Boxes|Fill Opacity",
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
        "F7SpotsTab||Walk Waypoints|Waypoint Color;Waypoint Distance",
        "F7SpotsTab||Aim Spots|Aim Spot Color;Aim Spot Size",
        "I4SensorsTab||Solver|Hit Color;Show Predictions",
        "I4SensorsTab|Solver|Show Predictions|Prediction Color",
        "LagDisplayTab||Color By Value|Good Color;Okay Color;Bad Color;Awful Color",
        "LeapCounterTab||Leap Counter|*",
        "LeapCounterTab||Leap Alert Title|Alert Text",
        "LiveMapTab||Dungeon Map|*",
        "LividSolverTab||Draw Line To Livid|Tracer Color",
        "LockpickHelperTab||Lockpick Helper|*",
        "MaxorAggroSphereTab||Aggro Sphere|*",
        "MaxorTab||Highlight Crystals|Highlight Color;Filled Boxes",
        "MiningCommissionHudTab||Commission Mobs|Commission Mob Color;Commission Mob Style",
        "MiningEventsTab||Event Sound|Event Sound Choice",
        "MiningGoldenGoblinTab||Highlight Box;Tracer|Golden Color;Diamond Color",
        "MiningPowderGhastTab||Highlight Box;Tracer|Box Color",
        "P3NavTab||Gate Highlight|Gate Color;Gate Style;Gate Line Width",
        "P3NavTab||Terminal Highlight|Terminal Color",
        "P3NavTab||Device Highlight|Device Color",
        "P3NavTab||Terminal Highlight;Device Highlight|Highlight Style;Current Section Only",
        "P3StatusTab||P3 Status|*",
        "PackDisablerTab||Pack Disabler|*",
        "PathfindingTab||Show Path|Path Mode;Dim Path;Path Color",
        "PathfindingTab||Target Label|Target Color",
        "PriceTooltipTab||Average BIN|Average Over",
        "PriceTooltipTab||Est. Item Value|Value Breakdown;Value Mode",
        "QuiverDisplayTab||Low Arrow Alert|Low Arrow Sound;Low Arrow Threshold",
        "RunSummaryTab||Announce Personal Bests|PB Minimum Score",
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
    private static String check(String[] f, int[] done) {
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
                if (!pre.isEmpty()) {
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

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> build(Object tab, Runnable rebuild) {
        return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 340, rebuild);
    }

    private static String label(AbstractWidget w) {
        String t = ChatFormatting.stripFormatting(w.getMessage().getString());
        int colon = t.lastIndexOf(": ");
        return (colon < 0 ? t : t.substring(0, colon)).strip();
    }

    private static boolean has(List<AbstractWidget> widgets, String name) {
        for (AbstractWidget w : widgets) {
            String t = ChatFormatting.stripFormatting(w.getMessage().getString()).strip();
            if (t.equals(name) || t.startsWith(name + ":")) {
                return true;
            }
        }
        return false;
    }

    private static void set(Object tab, String name, boolean on, Runnable rebuild) {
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
}
