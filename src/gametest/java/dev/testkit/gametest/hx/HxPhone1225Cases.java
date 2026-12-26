package dev.testkit.gametest.hx;

import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * 1225-hx-phonelink-send (mod phone-app-link-1225): what a phone can put on the wire. A warp goes out once, only after the confirm, only
 * from the list and never while he walks; a chat line goes out behind /ac, so a typed command stays text; Grim stays quiet.
 */
final class HxPhone1225Cases {

    private HxPhone1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-phonelink-send", HxPhone1225Cases::send);
    }

    private static List<String> wire() {
        List<String> out = new ArrayList<>();
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (!s.text().isEmpty()) out.add(s.text());
        }
        return out;
    }

    private static void send(Session c) {
        c.check(PhoneKit.here(), "no Phone App in this jar");
        String oldIp = c.onClient(mc -> mc.getCurrentServer() == null ? null : mc.getCurrentServer().ip);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        WireCapture.describe = p -> p instanceof ServerboundChatCommandPacket cp ? "cmd:" + cp.command()
                : p instanceof ServerboundChatCommandSignedPacket sp ? "cmd:" + sp.command() : p instanceof ServerboundChatPacket m ? "chat:" + m.message() : "";
        try {
            c.ctx().runOnClient(mc -> {
                if (mc.getCurrentServer() != null) mc.getCurrentServer().ip = "mc.hypixel.net";
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            });
            // A warp is taken only on SkyBlock, which the mod reads from the sidebar.
            c.server().command("scoreboard objectives add k560sb dummy \"SKYBLOCK\"");
            c.server().command("scoreboard objectives setdisplay sidebar k560sb");
            c.waitUntil("the SkyBlock sidebar", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 100);
            PhoneKit p = PhoneKit.attach(c.ctx(), true, true);
            WireCapture.start();
            String code = p.code(c.ctx(), p.act("warp", "to", "hub; op Someone"));
            c.check(code.equals("args"), "a warp that is not on the list answered " + code);

            long id = p.act("warp", "to", "dungeon_hub");
            String cid = p.cid(c.ctx(), id);
            c.check(cid != null, "no confirm asked: " + p.result(id));
            c.ctx().waitTicks(10);
            c.check(wire().isEmpty(), "sent before the confirm: " + wire());
            p.say(PhoneKit.body("confirm", "cid", cid));
            code = p.code(c.ctx(), id);
            p.say(PhoneKit.body("confirm", "cid", cid));
            c.ctx().waitTicks(10);
            c.check(code.equals("ok") && wire().equals(List.of("cmd:warp dungeon_hub")), "the warp answered " + code + ", wire " + wire());

            // Walking: refused, nothing sent.
            c.ctx().getInput().holdKey(o -> o.keyUp);
            c.ctx().waitTicks(5);
            id = p.act("warp", "to", "hub");
            p.say(PhoneKit.body("confirm", "cid", String.valueOf(p.cid(c.ctx(), id))));
            code = p.code(c.ctx(), id);
            c.ctx().getInput().releaseKey(o -> o.keyUp);
            c.ctx().waitTicks(30);
            c.check(code.equals("refused") && wire().size() == 1, "walking, the warp answered " + code + ", wire " + wire());

            if (Mod.isCheat()) {
                id = p.act("chat", "to", "all", "text", "/op Someone");
                p.say(PhoneKit.body("confirm", "cid", String.valueOf(p.cid(c.ctx(), id))));
                code = p.code(c.ctx(), id);
                c.check(code.equals("ok") && wire().size() == 2 && wire().get(1).startsWith("cmd:ac ") && wire().get(1).endsWith("op Someone"),
                        "chat answered " + code + ", wire " + wire());
                id = p.act("chat", "to", "all", "text", "again");
                p.say(PhoneKit.body("confirm", "cid", String.valueOf(p.cid(c.ctx(), id))));
                code = p.code(c.ctx(), id);
                c.check(code.equals("rate") && wire().size() == 2, "a second line at once answered " + code + ", wire " + wire());
                code = p.code(c.ctx(), p.act("chat", "to", "Someone", "text", "hi"));
                c.check(code.equals("args"), "a message to a player answered " + code);
            }
            c.note("wire " + wire());
        } finally {
            c.server().command("scoreboard objectives remove k560sb");
            WireCapture.stop();
            WireCapture.describe = null;
            PhoneKit.clean(c.ctx());
            c.ctx().runOnClient(mc -> {
                if (mc.getCurrentServer() != null) mc.getCurrentServer().ip = oldIp;
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            });
        }
    }
}
