package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ZpewMultiTickTests.GapMeter;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import static dev.testkit.gametest.hx.HxKit.*;

import static dev.testkit.gametest.hx.HxPartyFloor1104Cases.*;

/** 1223-partycmd-*: party commands in guild, co-op and DMs, and the long !reinvite word. */
final class PartyWords1229Cases {

    static void register(Session s) {
        s.test("1223-partycmd-reinvite-word", PartyWords1229Cases::reinviteWord);
        s.test("1223-partycmd-guild-coop-dm", PartyWords1229Cases::otherChats);
    }

    /** A teammate's "!coords" in guild, co-op or a DM: nothing with that chat off, answered into that same chat with it on. */
    private static void otherChats(Session c) {
        Object cfg = c.onClient(mc -> Mod.cfg(PCC));
        Object coords = c.onClient(mc -> Mod.enumValue(PCC + "$Command", "COORDS"));
        boolean wasCoords = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", coords));
        String[][] chats = {{"GUILD", "§2Guild > §b[MVP§c+§b] HxMateA §e[Member]§f: !coords", "gc "},
                {"COOP", "§bCo-op > §b[MVP§c+§b] HxMateA§f: !coords", "cc "},
                {"PRIVATE", "§dFrom §b[MVP§c+§b] HxMateA§7: §7!coords", "msg HxMateA "}};
        Settings set = ptSettings(c).custom(() -> Mod.call(cfg, "setOn", coords, true), () -> Mod.call(cfg, "setOn", coords, wasCoords));
        for (String[] chat : chats) {
            Object ch = c.onClient(mc -> Mod.enumValue(PCC + "$Channel", chat[0]));
            boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", ch));
            set.custom(() -> Mod.call(cfg, "setChannelOn", ch, false), () -> Mod.call(cfg, "setChannelOn", ch, was));
        }
        try (set) {
            ptPrepare(c);
            c.hx().stub(null, "gc", "cc", "msg");
            for (String[] chat : chats) {
                c.hx().chat(chat[1]);
            }
            assertNoCommand(c, 60, "gc ", "cc ", "msg ", "pc ");
            for (String[] chat : chats) {
                run(c, () -> Mod.call(cfg, "setChannelOn", Mod.enumValue(PCC + "$Channel", chat[0]), true));
                c.hx().chat(chat[1]);
                String answer = awaitCommand(c, chat[2], 60);
                double[] at = c.scenario().playerPosition();
                String want = chat[2] + String.format(java.util.Locale.US, "%.0f, %.0f, %.0f", at[0], at[1], at[2]);
                c.check(answer.equals(want), chat[0] + ": /" + answer + ", want /" + want);
            }
            c.ctx().waitTicks(20);
            c.check(commandsStarting(c, "gc ").size() == 1 && commandsStarting(c, "cc ").size() == 1
                            && commandsStarting(c, "msg ").size() == 1 && commandsStarting(c, "pc ").isEmpty(),
                    "one answer each, in its own chat: " + c.commands());
        }
    }

    /** The long word does what !reinv does, in any letter case; a word that only starts with it does nothing. */
    private static void reinviteWord(Session c) {
        try (Settings set = reinvSettings(c, false)) {
            ptPrepare(c);
            c.hx().chat(PARTY_LINE + "HxMateA§f: !reinvited");
            assertNoCommand(c, 60, "p kick HxMateA", "p invite HxMateA");
            c.hx().chat(PARTY_LINE + "HxMateA§f: !Reinvite");
            awaitCommand(c, "p kick HxMateA", 80);
            awaitCommand(c, "p invite HxMateA", 160);
            c.ctx().waitTicks(20);
            c.check(count(c, "p kick HxMateA") == 1 && count(c, "p invite HxMateA") == 1, "sent more than once: " + c.commands());
        }
    }
}
