package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 1206-modules-cheat2 (mod modsplit-cheat2-1206): Map Cycler, Lights Device, Terminal Aura, Auto GFS, Auto Ult and Auto
 * Chocolate Factory are modules. Each module's class agrees with Modules.installed, its card shows only on a cheat jar
 * that has it and its hover text comes with it; and the hooks they left behind are answered: the Cheat Utils group's
 * ticks, AP3's Term Aura hook (it reads Terminal Aura's own setting), the Lights lever list, Lever Aura's old Lights
 * options, and Map Cycler's run key and command row. On a legit jar the card rows expect no card.
 */
final class ModuleCheat2Cases {

    static final String NAME = "1206-modules-cheat2";

    private ModuleCheat2Cases() {
    }

    static void run(UiCase c) throws Exception {
        if (!Mod.has("dungeon.LightsLevers")) {
            c.skipCase("the jar is from before modsplit-cheat2-1206");
            return;
        }
        boolean cheat = Mod.isCheat();
        List<String> leaves = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            String cat = String.valueOf(Mod.field(t, "name"));
            if (cat.equals("Items") || cat.equals("Dungeons") || cat.equals("Misc")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    leaves.add(cat + "/" + Mod.field(leaf, "name"));
                }
            }
        }
        // build() re-parents its new cards only: drop the menu's cached tabs, or later cases' drawers never open.
        c.onClient(mc -> {
            Mod.staticCall("gui.ModScreen", "reloadTabs");
            return null;
        });
        c.check(leaves.size() > 30, "the menu was not built: " + leaves.size() + " cards");
        boolean cycler = module(c, cheat, leaves, "mapcycler", "mapcycler.MapCyclerModule", "Dungeons", "Map Cycler", null);
        boolean lights = module(c, cheat, leaves, "lightsdevice", "lightsdevice.LightsDeviceModule", "Dungeons", "Lights Device", "Aura Range");
        boolean term = module(c, cheat, leaves, "terminalaura", "terminalaura.TerminalAuraModule", "Dungeons", "Terminal Aura", "Range");
        boolean gfs = module(c, cheat, leaves, "autogfs", "cheatutils.AutoGfsModule", "Items", "Auto GFS", null);
        boolean ult = module(c, cheat, leaves, "autoult", "cheatutils.AutoUltModule", "Dungeons", "Auto Ult", "Mage");
        boolean choc = module(c, cheat, leaves, "autochocolate", "cheatutils.AutoChocolateModule", "Misc", "Auto Chocolate Factory", "Min Delay");

        // Cheat Utils group: each module's tick and chat joined the group's listeners.
        final String group = "cheatutils.CheatUtilsGroup";
        size(c, "start ticks", Mod.field(group, "START"), (ult ? 1 : 0) + (choc ? 1 : 0));
        size(c, "end ticks", Mod.field(group, "END"), gfs ? 1 : 0);
        size(c, "chat readers", Mod.field(group, "CHAT"), (gfs ? 1 : 0) + (ult ? 1 : 0));

        // Terminal Aura: AP3's hook is set by the module and answers from Terminal Aura's own settings.
        Object hook = Mod.field("util.AutoHooks", "termAura");
        c.check((hook != null) == term, "AutoHooks.termAura set = " + (hook != null) + " but the module is " + (term ? "in" : "out"));
        if (hook != null) {
            final String cfg = "terminalaura.TerminalAuraConfig";
            boolean was = (Boolean) Mod.get(cfg, "isTurnToTerminal");
            try (AutoCloseable back = Mod.with(cfg, "TurnToTerminal", !was)) {
                c.check(Boolean.valueOf(!was).equals(Mod.call(hook, "turnToTerminal")), "the hook does not read Turn To Terminal");
            }
            c.check(Boolean.valueOf(was).equals(Mod.call(hook, "turnToTerminal")), "the hook does not read Turn To Terminal back");
            c.check(Boolean.FALSE.equals(Mod.call(hook, "clickedWithinMs", 1000L)), "a terminal click is reported with none sent");
            String near = c.onClient(mc -> mc.player == null ? "no player"
                    : String.valueOf(Mod.call(hook, "nearest", mc, mc.player)));
            c.check(near.equals("null") || near.equals("no player"), "a terminal was found where none stands: " + near);
        }

        // Lights Device: the lever list is in every jar; the old Lever Aura options wait for the module.
        final String levers = "dungeon.LightsLevers";
        BlockPos corner = new BlockPos(62, 136, 142);
        c.check(Boolean.TRUE.equals(Mod.staticCall(levers, "has", corner)), "the Lights corner lever is not listed");
        c.check(Boolean.FALSE.equals(Mod.staticCall(levers, "has", new BlockPos(62, 137, 142))), "a block beside the device is listed");
        final String lever = "leveraura.LeverAuraConfig";
        Object taker = Mod.field(lever, "lightsMigration");
        c.check((taker != null) == lights, "Lever Aura's Lights taker set = " + (taker != null) + " but the module is " + (lights ? "in" : "out"));
        if (lights) {
            c.check(Boolean.TRUE.equals(Mod.staticCall("lightsdevice.LightsDeviceFeature", "isLightsLever", corner)),
                    "Lights Device does not know its own lever");
            boolean[] handed = {false};
            Consumer<Object> waiting = m -> handed[0] = m == taker;
            Mod.setField(lever, "oldLights", waiting);
            Mod.staticCall(lever, "lightsMigration", taker);
            c.check(handed[0], "options read before the module registered were not handed to it");
            c.check(Mod.field(lever, "oldLights") == null, "the handed options were kept for a second hand-over");
        }

        // Map Cycler: no run key (one switch) and /roomcycle's search owner come from the module, on a cheat jar.
        Map<?, ?> extras = (Map<?, ?>) Mod.field("gui.ModuleKeybinds", "EXTRAS");
        c.check(!extras.containsKey("MapCyclerRun"), "Map Cycler's separate run key is still registered");
        Map<?, ?> commands = (Map<?, ?>) Mod.staticCall("modules.Modules", "commands");
        c.check("MapCyclerTab".equals(commands.get("roomcycle")) == (cycler && cheat), "/roomcycle's card = " + commands.get("roomcycle"));
        c.note("cheat " + cheat + "; modules in: cycler " + cycler + " lights " + lights + " term " + term + " gfs " + gfs + " ult " + ult
                + " choc " + choc + "; cards " + leaves.size());
    }

    private static void size(UiCase c, String what, Object list, int want) {
        int got = ((List<?>) list).size();
        c.check(got == want, "Cheat Utils " + what + ": " + got + " joined, want " + want);
    }

    private static boolean module(UiCase c, boolean cheat, List<String> leaves, String id, String entry, String cat, String tab, String label) {
        boolean in = Mod.has(entry);
        c.check(Boolean.valueOf(in).equals(Mod.staticCall("modules.Modules", "installed", id)), "Modules.installed(" + id + ") disagrees with its class");
        c.check(leaves.contains(cat + "/" + tab) == (in && cheat), tab + " card shows = " + leaves.contains(cat + "/" + tab) + ", module in = " + in + ", cheat = " + cheat);
        c.check((Mod.staticCall("gui.SettingTooltips", "describeScoped", tab, cat, tab) != null) == in, tab + " hover text does not follow the module");
        if (label != null) {
            c.check((Mod.staticCall("gui.SettingTooltips", "describeScoped", tab, cat, label) != null) == in, tab + " / " + label + " hover text does not follow the module");
        }
        return in;
    }
}
