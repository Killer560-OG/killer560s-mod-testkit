package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1206-modules-cheatauto (mod cheatauto-1206): Dungeons Autopilot (Auto Clear + Auto Secret, module autoclear) and Auto
 * Puzzles (module autopuzzles) are modules. For each, the module's presence in the jar must agree with what it contributes:
 * its Dungeons card (cheat jar), the hooks other features ask it through (ClearHooks / PuzzleHooks owned by the module's
 * lambdas, else the "not installed" defaults that read not running) and its hover text. A jar without them must still
 * answer every hook (Activities say not running, the Auto Clear report line says not installed).
 */
final class ModuleCheatAutoCases {

    static final String NAME = "1206-modules-cheatauto";

    private ModuleCheatAutoCases() {
    }

    static void run(LogicCase c) {
        if (!Mod.has("autoclear.ClearHooks")) {
            c.note("SKIP: needs a jar from cheatauto-1206 on (no autoclear.ClearHooks)");
            return;
        }
        boolean cheat = (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED");
        List<String> dungeons = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Dungeons")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    dungeons.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        boolean clear = Mod.has("autoclear.AutoClearModule");
        boolean puzzles = Mod.has("autopuzzles.AutoPuzzlesModule");
        c.eq("Modules.installed(autoclear) agrees with its class", clear, Mod.staticCall("modules.Modules", "installed", "autoclear"));
        c.eq("Modules.installed(autopuzzles) agrees with its class", puzzles, Mod.staticCall("modules.Modules", "installed", "autopuzzles"));
        c.check("autoclear never without autopuzzles (it requires it)", !clear || puzzles);
        c.eq("Dungeons Autopilot card iff the module is in a cheat jar", clear && cheat, dungeons.contains("Dungeons Autopilot"));
        c.eq("Auto Puzzles card iff the module is in a cheat jar", puzzles && cheat, dungeons.contains("Auto Puzzles"));
        for (String f : List.of("clearBusy", "secretRunning", "status", "autopilotOn", "holdsSecretClicks", "hisUseClicksQueued",
                "noteStand", "onServerPosition", "heldUsePick", "gapAway", "leaveForChest", "partyLoopOn", "partyLoopOffer", "lateRegister")) {
            c.eq("ClearHooks." + f + " set by the module iff it is in the jar", clear, owner("autoclear.ClearHooks", f).startsWith("com.killer560.hub.autoclear.AutoClearModule"));
        }
        for (String f : List.of("working", "workingOn", "what", "note", "boulderPosition", "beamsSound")) {
            c.eq("PuzzleHooks." + f + " set by the module iff it is in the jar", puzzles, owner("autopuzzles.PuzzleHooks", f).startsWith("com.killer560.hub.autopuzzles.AutoPuzzlesModule"));
        }
        c.eq("Dungeons Autopilot hover text comes with the module", clear,
                Mod.staticCall("gui.SettingTooltips", "describeScoped", "Dungeons Autopilot", "Dungeons", "Intentionally Insta Clear Bad Rooms") != null);
        c.eq("Auto Puzzles hover text comes with the module", puzzles,
                Mod.staticCall("gui.SettingTooltips", "describeScoped", "Auto Puzzles", "Dungeons", "Talk To NPCs") != null);
        c.eq("Activities: autoclear not running at the title screen", false, Mod.staticCall("modules.Activities", "isRunning", "autoclear"));
        c.eq("Activities: autosecret not running at the title screen", false, Mod.staticCall("modules.Activities", "isRunning", "autosecret"));
        c.eq("Activities: autopuzzles not running at the title screen", false, Mod.staticCall("modules.Activities", "isRunning", "autopuzzles"));
        Object status = ((java.util.function.Supplier<?>) Mod.field("autoclear.ClearHooks", "status")).get();
        c.check("the Auto Clear report line answers (" + status + ")", status != null && (clear || "not installed".equals(status)));
        c.note("Dungeons cards " + dungeons.size() + "; autoclear " + clear + ", autopuzzles " + puzzles + ", cheat " + cheat);
    }

    private static String owner(String cls, String field) {
        Object v = Mod.field(cls, field);
        return v == null ? "null" : v.getClass().getName();
    }
}
