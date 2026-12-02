package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/** ragstr-1201: Ragnarock's "Gained strength" line (and the party announce) goes out at the cast, a cancel tells the party. */
final class HxRagStrength1201Cases {

    private static final String CFG = "ragaxe.RagAxeConfig";
    private static final String RAG = "minecraft:iron_axe[custom_data={id:\"RAGNAROCK_AXE\"},lore=[{text:\"Strength: +100\",italic:false}]]";

    private HxRagStrength1201Cases() {
    }

    static void register(Session s) {
        s.test("1201-ragstr-cast-line", HxRagStrength1201Cases::castLine);
    }

    private static void castLine(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "StrengthMessage", true)
                .with(CFG, "AnnounceStrength", true).with(CFG, "SoundIsBuffStart", false)) {
            dungeon(c);
            c.hx().give(0, RAG);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.ctx().waitTicks(5);
            long mark = LogTap.mark();
            c.hx().sound("minecraft:entity.wolf.death", 1.0, 1.4920635);
            // Well inside the 3 s channel: the line must already be there.
            c.waitUntil("the strength line at the cast", mc -> !logLines(mark, "[CHAT]", "Gained strength: 150").isEmpty(), 20);
            String pc = awaitCommand(c, "pc ", 20);
            c.check(pc.equals("pc Gained strength from Ragnarock: 150"), "party line was '/" + pc + "'");
            c.check(commandsStarting(c, "pc Ragnarock canceled").isEmpty(), "canceled sent before any cancel");
            c.hx().chat("§cRagnarock was cancelled due to being hit!");
            String cancel = awaitCommand(c, "pc Ragnarock canceled", 40);
            c.check(cancel.equals("pc Ragnarock canceled"), "cancel line was '/" + cancel + "'");
            c.check(logLines(mark, "[CHAT]", "Gained strength: 150").size() == 1, "the strength line came more than once");
        }
    }
}
