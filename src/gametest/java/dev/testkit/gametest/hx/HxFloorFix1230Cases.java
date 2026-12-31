package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/** 1230-hx-cmdtypo-floor: a typed /f8 and /m9 reach the server as the floor 7 joininstance, with the correction notice. */
final class HxFloorFix1230Cases {

    private static final String CFG = "commandshortcuts.CommandShortcutsConfig";
    private static final String AC = "autocorrect.AutoCorrectConfig";

    private HxFloorFix1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-cmdtypo-floor", HxFloorFix1230Cases::floor);
    }

    private static void floor(Session c) {
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        boolean commandsWas = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isEnabledRaw"));
        boolean fixWas = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(AC), "isCorrectCommands"));
        try {
            run(c, () -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.call(Mod.cfg(CFG), "setEnabled", true);
                Mod.call(Mod.cfg(AC), "setCorrectCommands", true);
            });
            c.waitUntil("/f7 and /m7 in the command tree", mc -> mc.getConnection().getCommands().getRoot().getChild("f7") != null
                    && mc.getConnection().getCommands().getRoot().getChild("m7") != null, 40);
            long mark = LogTap.mark();
            type(c, "/f8");
            String f = awaitCommand(c, "joininstance catacombs", 40);
            c.check(f.equals("joininstance catacombs_floor_seven"), "/f8 sent /" + f);
            type(c, "/m9");
            String m = awaitCommand(c, "joininstance master", 40);
            c.check(m.equals("joininstance master_catacombs_floor_seven"), "/m9 sent /" + m);
            c.check(commandsStarting(c, "f8").isEmpty() && commandsStarting(c, "m9").isEmpty(),
                    "the typo reached the server: " + c.commands());
            c.waitUntil("the correction notice in chat", mc -> !logLines(mark, "/f8 -> /f7").isEmpty(), 40);
            c.note("/f8 -> /" + f + ", /m9 -> /" + m + "; server saw " + c.commands());
        } finally {
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setEnabled", commandsWas);
                Mod.call(Mod.cfg(AC), "setCorrectCommands", fixWas);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
            });
        }
    }
}
