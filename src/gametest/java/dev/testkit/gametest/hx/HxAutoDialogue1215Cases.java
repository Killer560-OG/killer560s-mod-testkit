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
 * Mod autodialogue-stuck-1215 (his report 12-15 11:44 AM: "auto dialouge just got stuck again"). Replays his Brigette
 * capture (log 11:43:28-11:43:50 and the logger's chatclick line): her talk before a lone option says "pay close
 * attention" and "steal your coins", and the lone red [That doesn't sound good.] must still be clicked, with the
 * player's own use and swing in the same tick. A choice whose question names a price and a lone option that itself
 * pays stay unanswered, and a command option outlives 10 s of him moving.
 */
final class HxAutoDialogue1215Cases {

    private static final String CFG = "dungeonextras.DungeonExtrasConfig";
    private static final String UUID = "94fb50d8-e11f-4390-a1b7-d2471b8330f8";

    private HxAutoDialogue1215Cases() {
    }

    static void register(Session s) {
        s.test("1215-autodialogue-brigette-lone", HxAutoDialogue1215Cases::brigette);
        s.test("1215-autodialogue-lone-pays", c -> refused(c, false));
        s.test("1215-autodialogue-choice-price", c -> refused(c, true));
        s.test("1215-autodialogue-still-long", HxAutoDialogue1215Cases::stillLong);
    }

    private static JsonObject text(String text, String color) {
        JsonObject o = new JsonObject();
        o.addProperty("text", text);
        if (color != null) o.addProperty("color", color);
        return o;
    }

    private static JsonObject custom(String text, String color, String npc, String key) {
        JsonObject o = text(text, color);
        JsonObject click = new JsonObject();
        click.addProperty("action", "custom");
        click.addProperty("id", "skyblock:dialogue_response");
        JsonObject payload = new JsonObject();
        payload.addProperty("npcId", npc);
        payload.addProperty("responseKey", key);
        click.add("payload", payload);
        o.add("click_event", click);
        JsonObject hover = new JsonObject();
        hover.addProperty("action", "show_text");
        hover.addProperty("value", "Click to select!");
        o.add("hover_event", hover);
        return o;
    }

    private static List<WireCapture.Sent> sent() {
        return WireCapture.snapshot().stream().filter(p -> p.className().endsWith("ServerboundCustomClickActionPacket")
                || p.className().endsWith("ServerboundChatCommandPacket") || p.className().endsWith("ServerboundChatCommandSignedPacket")).toList();
    }

    private static void options(Session c, JsonObject... options) {
        JsonObject root = text("Select an option: ", "yellow");
        JsonArray extra = new JsonArray();
        for (JsonObject o : options) extra.add(o);
        root.add("extra", extra);
        WireCapture.start();
        c.hx().call("chat", "textJson", root, "overlay", false);
    }

    private static void brigette(Session c) {
        with(c, () -> {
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
                c.hx().chat("[NPC] Brigette: §f§fAnd that's why you should pay close attention to today's briefing.");
                c.hx().chat("[NPC] Brigette: §f§fSkyBlock has a lot of players.");
                c.hx().chat("[NPC] Brigette: §f§fYou will meet a lot of them throughout playing SkyBlock.");
                c.hx().chat("[NPC] Brigette: §f§fYou could even make some very good friends!");
                c.hx().chat("[NPC] Brigette: §f§fHowever, not everyone is here to make friends.");
                c.hx().chat("[NPC] Brigette: §f§fSome of them are here to steal your coins, items, or even your account!");
                options(c, custom("[That doesn't sound good.] ", "red", "brigette", "not_good"));
                c.waitUntil("the lone option was clicked", mc -> !sent().isEmpty(), 80);
                c.ctx().waitTicks(60);
                List<WireCapture.Sent> s = sent();
                c.check(s.size() == 1, "sent " + s.size() + " answers");
                c.check(s.get(0).text().contains("not_good") && s.get(0).text().contains("brigette"), "wrong answer: " + s.get(0).text());
                List<String> wire = WireCapture.snapshot().stream().map(WireCapture.Sent::className)
                        .map(n -> n.substring(n.lastIndexOf('.') + 1)).toList();
                int click = wire.indexOf("ServerboundCustomClickActionPacket");
                int use = wire.indexOf("ServerboundUseItemPacket");
                c.check(use >= 0 && !wire.subList(Math.min(click, use), Math.max(click, use)).contains("ServerboundClientTickEndPacket"),
                        "the use was not in the click's tick: " + click + "/" + use);
                c.note("sent: " + s.get(0).text());
            } finally {
                PacketTrace.tap = before;
            }
        });
    }

    private static void refused(Session c, boolean choice) {
        with(c, () -> {
            if (choice) {
                c.hx().chat("[NPC] Susan: §f§fThe training kit is 5,000 coins.");
                c.hx().chat("[NPC] Susan: §f§fIs this fine with you?");
                options(c, custom("[Sounds good with me!] ", "green", "susan", "sounds_good"),
                        custom("[Give me a moment.] ", "red", "susan", "give_moment"));
            } else {
                c.hx().chat("[NPC] Susan: §f§fIs this fine with you?");
                options(c, custom("[Pay 5,000 coins] ", "green", "susan", "accept"));
            }
            c.ctx().waitTicks(80);
            c.check(sent().isEmpty(), (choice ? "a choice with a price in its question" : "a lone option that pays") + " was answered: " + sent());
        });
    }

    private static void stillLong(Session c) {
        with(c, () -> {
            c.hx().chat("[NPC] Trevor: You will have 10 minutes to find the mob from when you accept the task.");
            JsonObject root = text("\nAccept the trapper's task to hunt the animal?\nClick an option: ", null);
            JsonArray extra = new JsonArray();
            for (String answer : new String[] {"YES", "NO"}) {
                JsonObject o = text("[" + answer + "]", answer.equals("YES") ? "green" : "red");
                JsonObject click = new JsonObject();
                click.addProperty("action", "run_command");
                click.addProperty("command", "/chatprompt " + UUID + " " + answer);
                o.add("click_event", click);
                extra.add(o);
                if (answer.equals("YES")) extra.add(text(" - ", null));
            }
            root.add("extra", extra);
            // Sneaking counts as moving for the command and keeps him on the spot.
            c.ctx().runOnClient(mc -> mc.options.keyShift.setDown(true));
            try {
                WireCapture.start();
                c.hx().call("chat", "textJson", root, "overlay", false);
                c.ctx().waitTicks(260);
                c.check(c.onClient(mc -> mc.player.input.keyPresses.shift()), "he was not sneaking");
                c.check(sent().isEmpty(), "a command went out while he moved (experimental Grim ChatC): " + sent());
            } finally {
                c.ctx().runOnClient(mc -> mc.options.keyShift.setDown(false));
            }
            c.waitUntil("YES once he stood still", mc -> !sent().isEmpty(), 60);
            c.ctx().waitTicks(40);
            List<WireCapture.Sent> s = sent();
            c.check(s.size() == 1 && s.get(0).text().contains("YES"), "expected one YES: " + s);
            c.note("sent: " + s.get(0).text());
        });
    }

    private static void with(Session c, Runnable body) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/15/26 §8m190CG", "", " §7⏣ §eElection Room", "", "§ewww.hypixel.net");
        c.hx().tab(List.of("Area: Hub", "Profile: Test"), null, null);
        Object cfg = c.onClient(mc -> Mod.staticCall(CFG, "getInstance"));
        boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isAutoDialogueEnabledRaw"));
        int delay = c.onClient(mc -> (Integer) Mod.call(cfg, "getAutoDialogueDelayTicks"));
        c.ctx().runOnClient(mc -> {
            Mod.call(cfg, "setAutoDialogueEnabled", true);
            Mod.call(cfg, "setAutoDialogueDelayTicks", 1);
        });
        try {
            c.waitUntil("Skyblock gate", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows"), 100);
            if (!c.onClient(mc -> (Boolean) Mod.call(cfg, "isAutoDialogueEnabled"))) {
                c.skipLegit("legit build: Auto Dialogue does not exist there, nothing to test");
                return;
            }
            // Clear the previous case's NPC context (10 s) so its question does not leak into this one.
            c.ctx().waitTicks(220);
            body.run();
        } finally {
            WireCapture.stop();
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setAutoDialogueEnabled", was);
                Mod.call(cfg, "setAutoDialogueDelayTicks", delay);
            });
        }
    }
}
