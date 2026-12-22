package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod warpout-cmd-1222: {@code /warpout <ign>} puts exactly one guild chat line ({@code gc !warpout <ign>}) on the wire.
 * A bare {@code /warpout}, a text that is no Minecraft name, a second ask inside the cooldown and an ask off Hypixel put
 * no chat or command packet on the wire and say why in chat. Judged on the packets the client encoded (WireCapture) and
 * on what the server received, never on the mod's own word.
 */
final class HxWarpout1222Cases {

    private static final String CMD = "warpout.WarpOutCommand";
    private static final String LINE = "gc !warpout Steve_01";

    private HxWarpout1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-warpout-command", HxWarpout1222Cases::command);
    }

    /** Every chat line and command the client encoded since the capture started. */
    private static List<String> wire() {
        List<String> out = new ArrayList<>();
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (!s.text().isEmpty()) {
                out.add(s.text());
            }
        }
        return out;
    }

    /** Every chat line and command the server received since {@code head}. */
    private static List<String> server(Session c, long head) {
        List<String> out = new ArrayList<>();
        for (JsonObject e : c.hx().events(head, "cmd", "chat")) {
            out.add(e.has("command") ? e.get("command").getAsString() : "chat:" + e.get("text").getAsString());
        }
        return out;
    }

    private static GuiMessage newest(Session c) {
        GuiMessage[] out = new GuiMessage[1];
        c.ctx().runOnClient(mc -> {
            List<GuiMessage> all = HxSplitChat1102Cases.allMessages(mc);
            out[0] = all.isEmpty() ? null : all.get(0);
        });
        return out[0];
    }

    /** The chat lines added after {@code mark} (newest first). Client thread. */
    private static List<String> lines(Minecraft mc, GuiMessage mark) {
        List<String> out = new ArrayList<>();
        for (GuiMessage g : HxSplitChat1102Cases.allMessages(mc)) {
            if (g == mark) {
                break;
            }
            out.add(g.content().getString());
        }
        return out;
    }

    private static List<String> since(Session c, GuiMessage mark) {
        return c.onClient(mc -> lines(mc, mark));
    }

    private static void type(Session c, String command) {
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(command));
    }

    /** The command sends nothing: no chat or command packet encoded, none at the server, and {@code line} in chat. */
    private static void silent(Session c, String command, String line) {
        long head = c.hx().head();
        GuiMessage mark = newest(c);
        WireCapture.start();
        type(c, command);
        c.ctx().waitTicks(15);
        List<String> wire = wire();
        List<String> got = server(c, head);
        List<String> said = since(c, mark);
        c.note("/" + command + " -> wire " + wire + ", server " + got + ", chat " + said);
        c.check(wire.isEmpty(), "/" + command + " put " + wire + " on the wire, wanted nothing");
        c.check(got.isEmpty(), "/" + command + " reached the server as " + got + ", wanted nothing");
        c.check(said.stream().anyMatch(l -> l.contains(line)), "/" + command + " printed " + said + ", wanted \"" + line + "\"");
    }

    /** The command sends exactly the one guild chat line, and says so. */
    private static void sends(Session c) {
        long head = c.hx().head();
        GuiMessage mark = newest(c);
        WireCapture.start();
        type(c, "warpout Steve_01");
        c.waitUntil("the guild chat line at the server", mc -> server(c, head).contains(LINE), 40);
        c.ctx().waitTicks(15);
        List<String> wire = wire();
        List<String> got = server(c, head);
        List<String> said = since(c, mark);
        c.note("/warpout Steve_01 -> wire " + wire + ", server " + got + ", chat " + said);
        c.check(wire.equals(List.of("cmd:" + LINE)), "/warpout Steve_01 put " + wire + " on the wire, wanted exactly [cmd:" + LINE + "]");
        c.check(got.equals(List.of(LINE)), "the server received " + got + ", wanted exactly [" + LINE + "]");
        c.check(said.stream().anyMatch(l -> l.contains("[Warp Out] Sent !warpout Steve_01 to guild chat.")),
                "/warpout Steve_01 printed " + said);
    }

    private static long sentAt(Session c) {
        return c.onClient(mc -> (Long) Mod.field(CMD, "sentAtMs"));
    }

    private static void command(Session c) {
        WireCapture.describe = p -> p instanceof ServerboundChatCommandPacket cp ? "cmd:" + cp.command()
                : p instanceof ServerboundChatCommandSignedPacket sp ? "cmd:" + sp.command()
                : p instanceof ServerboundChatPacket m ? "chat:" + m.message() : "";
        String label = c.onClient(mc -> mc.getConnection().getServerData().ip);
        try {
            c.check(label.contains("hypixel.net"), "control: the session's server label is not Hypixel's: " + label);
            // A bare /warpout does nothing but print the usage.
            silent(c, "warpout", "[Warp Out] Usage: /warpout <ign>");
            // Text that is no Minecraft name never reaches a command.
            silent(c, "warpout not-a-name", "[Warp Out] That is not a Minecraft name. Usage: /warpout <ign>");
            silent(c, "warpout Steve_01 extra", "[Warp Out] That is not a Minecraft name. Usage: /warpout <ign>");
            silent(c, "warpout SeventeenLetters_", "[Warp Out] That is not a Minecraft name. Usage: /warpout <ign>");
            c.check(sentAt(c) == 0L, "a refused ask started the cooldown");
            // A name: the one line.
            sends(c);
            c.check(sentAt(c) > 0L, "control: the sent line did not start the cooldown");
            // Again inside the cooldown: not sent, not queued, and it says so.
            silent(c, "warpout Steve_01", "s before asking again; nothing was sent.");
            c.ctx().waitTicks(20);
            c.check(wire().isEmpty(), "the ask refused by the cooldown went out later: " + wire());
            // Hypixel's "not in a guild" answer to the line: said plainly, and the cooldown is given back.
            c.ctx().runOnClient(mc -> Mod.setField(CMD, "sentAtMs", 0L));
            sends(c);
            GuiMessage mark = newest(c);
            c.hx().chat("You must be in a guild to use this command!");
            c.waitUntil("the not-in-a-guild line", mc -> lines(mc, mark).stream()
                    .anyMatch(l -> l.contains("[Warp Out] You are not in a guild, so nothing was asked.")), 40);
            c.check(sentAt(c) == 0L, "the refused line kept its cooldown");
            // The same server line with no ask pending is nobody's answer.
            GuiMessage idle = newest(c);
            c.hx().chat("You must be in a guild to use this command!");
            c.ctx().waitTicks(15);
            c.check(since(c, idle).stream().noneMatch(l -> l.contains("[Warp Out]")),
                    "a not-in-a-guild line with no ask pending was answered: " + since(c, idle));
            // Off Hypixel, with the cooldown free: nothing goes out.
            c.ctx().runOnClient(mc -> mc.getConnection().getServerData().ip = "127.0.0.1");
            silent(c, "warpout Steve_01", "[Warp Out] /warpout only works on Hypixel.");
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            c.ctx().runOnClient(mc -> {
                ServerData data = mc.getConnection().getServerData();
                data.ip = label;
                if (Mod.has(CMD)) {
                    Mod.setField(CMD, "sentAtMs", 0L);
                }
            });
        }
    }
}
