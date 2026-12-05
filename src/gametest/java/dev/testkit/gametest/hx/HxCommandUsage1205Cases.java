package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod textfix-1201: a bare /ew, /posmsg or /translate, and a /posmsg add with too few words, print a usage line in chat
 * (the bare ones gave vanilla's "Unknown or incomplete command", the add one a 4 s overlay that cannot be copied).
 */
final class HxCommandUsage1205Cases {

    private HxCommandUsage1205Cases() {
    }

    static void register(Session s) {
        s.test("1205-hx-command-usage", HxCommandUsage1205Cases::usage);
    }

    @SuppressWarnings("unchecked")
    private static List<String> chatLines(Session c) {
        return c.onClient(mc -> {
            List<GuiMessage> all = (List<GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages");
            List<String> out = new ArrayList<>();
            for (GuiMessage g : all) {
                out.add(g.content().getString());
            }
            return out;
        });
    }

    /** The chat lines the command added (newest first). */
    private static List<String> run(Session c, String command) {
        int before = chatLines(c).size();
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(command));
        c.ctx().waitTicks(10);
        List<String> now = chatLines(c);
        return new ArrayList<>(now.subList(0, Math.max(0, now.size() - before)));
    }

    private static void expect(Session c, String command, String line) {
        List<String> got = run(c, command);
        c.note("/" + command + " -> " + got);
        c.check(got.stream().anyMatch(l -> l.contains(line)), "/" + command + " printed " + got + ", wanted \"" + line + "\"");
    }

    private static void usage(Session c) {
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try {
            c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
            expect(c, "ew", "[Etherwarp] Usage: /ew waypoint add [name], /ew delete [number], /ew clear, /ew undo, /ew redo");
            expect(c, "posmsg", "[Posmsg] Usage: /posmsg add <message> <x> <y> <z> <radius>, /posmsg send <name>");
            expect(c, "translate", "[Translate] Usage: /translate <language> (/language opens the list)");
            expect(c, "posmsg add hello 1 2", "[Posmsg] Usage: /posmsg add <message> <x> <y> <z> <radius>");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", gate));
        }
    }
}
