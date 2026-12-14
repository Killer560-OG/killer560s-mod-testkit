package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WireCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.world.InteractionHand;

import java.util.List;

/**
 * Mod autodialogue-susan (12-13): Hypixel's dialogue options are custom clicks (skyblock:dialogue_response), not
 * commands. Replays his Susan lines and reads the wire: the first option only, sent with Fingerprint Scramble on and
 * with the player's own use and swing in the same tick; a purchase response key and another custom id are never sent.
 */
final class HxAutoDialogue1213Cases {

    private static final String CFG = "dungeonextras.DungeonExtrasConfig";

    private HxAutoDialogue1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-autodialogue-susan", c -> run(c, "skyblock:dialogue_response", "absolutely", true));
        s.test("1213-autodialogue-custom-cost", c -> run(c, "skyblock:dialogue_response", "buy_it", false));
        s.test("1213-autodialogue-custom-other", c -> run(c, "skyblock:other_action", "absolutely", false));
    }

    private static JsonObject option(String text, String id, String key) {
        JsonObject click = new JsonObject();
        click.addProperty("action", "custom");
        click.addProperty("id", id);
        JsonObject payload = new JsonObject();
        payload.addProperty("npcId", "susan");
        payload.addProperty("responseKey", key);
        click.add("payload", payload);
        JsonObject o = new JsonObject();
        o.addProperty("text", text);
        o.add("click_event", click);
        return o;
    }

    private static List<WireCapture.Sent> clicks() {
        return WireCapture.snapshot().stream().filter(p -> p.className().endsWith("ServerboundCustomClickActionPacket")).toList();
    }

    private static void run(Session c, String id, String key, boolean expectSend) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/13/26 §8m190CG", "", " §7⏣ §eVillage", "", "§ewww.hypixel.net");
        c.hx().tab(List.of("Area: Hub", "Profile: Test"), null, null);
        Object cfg = c.onClient(mc -> Mod.staticCall(CFG, "getInstance"));
        Object scramble = c.onClient(mc -> Mod.field("privacy.Fingerprint", "CFG"));
        boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isAutoDialogueEnabledRaw"));
        boolean scrambleWas = c.onClient(mc -> (Boolean) Mod.call(scramble, "isEnabledRaw"));
        int delay = c.onClient(mc -> (Integer) Mod.call(cfg, "getAutoDialogueDelayTicks"));
        c.ctx().runOnClient(mc -> {
            Mod.call(cfg, "setAutoDialogueEnabled", true);
            Mod.call(cfg, "setAutoDialogueDelayTicks", 1);
            Mod.call(scramble, "setEnabled", true);
        });
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> before = PacketTrace.tap;
        boolean[] acted = {false};
        // The player's own right click and swing, from inside the send of the dialogue click: the same tick by construction.
        PacketTrace.tap = p -> {
            if (p instanceof ServerboundCustomClickActionPacket && !acted[0]) {
                acted[0] = true;
                Minecraft mc = Minecraft.getInstance();
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                dev.testkit.compat.McCompat.swingArm(mc.player);
            }
        };
        try {
            c.waitUntil("Skyblock gate", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows"), 100);
            if (!c.onClient(mc -> (Boolean) Mod.call(cfg, "isAutoDialogueEnabled"))) {
                c.skipLegit("legit build: Auto Dialogue does not exist there, nothing to test");
                return;
            }
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall("privacy.Fingerprint", "active")), "Fingerprint Scramble is not on");
            c.hx().chat("[NPC] Susan: §f§fHey, are you here to volunteer for the Safety Squad?");
            JsonArray msg = new JsonArray();
            msg.add("Select an option: ");
            msg.add(option("[Absolutely!] ", id, key));
            msg.add(option("[Tell me more about the Safety Squad.] ", "skyblock:dialogue_response", "tell_more"));
            msg.add(option("[Not right now.] ", "skyblock:dialogue_response", "not_now"));
            WireCapture.start();
            c.hx().call("chat", "textJson", msg, "overlay", false);
            if (expectSend) {
                c.waitUntil("the dialogue click was sent", mc -> !clicks().isEmpty(), 60);
                c.ctx().waitTicks(40);
                List<WireCapture.Sent> sent = clicks();
                c.check(sent.size() == 1, "sent more than one click: " + sent.size());
                String text = sent.get(0).text();
                c.check(text.contains("skyblock:dialogue_response") && text.contains("absolutely") && text.contains("susan"),
                        "wrong click: " + text);
                List<String> wire = WireCapture.snapshot().stream().map(WireCapture.Sent::className)
                        .map(n -> n.substring(n.lastIndexOf('.') + 1)).toList();
                int click = wire.indexOf("ServerboundCustomClickActionPacket");
                int use = wire.indexOf("ServerboundUseItemPacket");
                c.check(use >= 0 && !wire.subList(Math.min(click, use), Math.max(click, use)).contains("ServerboundClientTickEndPacket"),
                        "the use was not in the click's tick: " + click + "/" + use);
                c.note("sent: " + text);
            } else {
                c.ctx().waitTicks(60);
                c.check(clicks().isEmpty(), id + " / " + key + " was clicked");
            }
        } finally {
            WireCapture.stop();
            PacketTrace.tap = before;
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setAutoDialogueEnabled", was);
                Mod.call(cfg, "setAutoDialogueDelayTicks", delay);
                Mod.call(scramble, "setEnabled", scrambleWas);
            });
        }
    }
}
