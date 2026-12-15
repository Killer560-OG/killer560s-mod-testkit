package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.function.Consumer;

/**
 * Mod autodialogue-generic-1214 (his report 12-14: "the auto dialouge still isnt clicking on stuff propperly"). Replays
 * real captures from his logger (12-14 1:34 PM, Susan) with their colors: the green option is clicked even when the red
 * one says "Give", a colored choice with no green option and a lone [GIVE ITEM] button are never clicked, and the
 * Trapper's /chatprompt waits while he walks (experimental Grim ChatC) and goes once he stands still.
 */
final class HxAutoDialogue1214Cases {

    private static final String CFG = "dungeonextras.DungeonExtrasConfig";
    private static final String UUID = "94fb50d8-e11f-4390-a1b7-d2471b8330f8";

    private HxAutoDialogue1214Cases() {
    }

    static void register(Session s) {
        s.test("1214-autodialogue-susan-give", c -> susan(c, true));
        s.test("1214-autodialogue-nogreen", c -> susan(c, false));
        s.test("1214-autodialogue-giveitem-custom", HxAutoDialogue1214Cases::giveItem);
        s.test("1214-autodialogue-walking", HxAutoDialogue1214Cases::walking);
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
        return o;
    }

    private static JsonObject command(String text, String color, String cmd) {
        JsonObject o = text(text, color);
        o.addProperty("bold", true);
        JsonObject click = new JsonObject();
        click.addProperty("action", "run_command");
        click.addProperty("command", cmd);
        o.add("click_event", click);
        return o;
    }

    private static List<WireCapture.Sent> sent() {
        return WireCapture.snapshot().stream().filter(p -> p.className().endsWith("ServerboundCustomClickActionPacket")
                || p.className().endsWith("ServerboundChatCommandPacket") || p.className().endsWith("ServerboundChatCommandSignedPacket")).toList();
    }

    private static void susan(Session c, boolean green) {
        with(c, () -> {
            c.hx().chat("[NPC] Susan: §f§fYou'll need to undergo some training to become a Safety Advocate.");
            c.hx().chat("[NPC] Susan: §f§fIs this fine with you? I promise it won't take long.");
            // As captured: {yellow}Select an option: {green}[Sounds good with me!] {red}[Give me a moment.]
            JsonObject root = text("Select an option: ", "yellow");
            JsonArray extra = new JsonArray();
            if (green) {
                extra.add(custom("[Sounds good with me!] ", "green", "susan", "sounds_good"));
            } else {
                extra.add(custom("[Tell me more about the Safety Squad.] ", "gold", "susan", "tell_more"));
            }
            extra.add(custom("[Give me a moment.] ", "red", "susan", "give_moment"));
            root.add("extra", extra);
            WireCapture.start();
            c.hx().call("chat", "textJson", root, "overlay", false);
            if (green) {
                c.waitUntil("the green option was clicked", mc -> !sent().isEmpty(), 80);
                c.ctx().waitTicks(60);
                List<WireCapture.Sent> s = sent();
                c.check(s.size() == 1, "sent " + s.size() + " answers");
                c.check(s.get(0).text().contains("sounds_good"), "wrong answer: " + s.get(0).text());
                c.note("sent: " + s.get(0).text());
            } else {
                c.ctx().waitTicks(80);
                c.check(sent().isEmpty(), "a colored choice with no green option was answered: " + sent());
            }
        });
    }

    private static void giveItem(Session c) {
        with(c, () -> {
            c.hx().chat("[NPC] Vincent: ✆ §fIf you can bring me one, I'll give you my contact.");
            JsonObject root = text("", null);
            JsonArray extra = new JsonArray();
            JsonObject give = custom("[GIVE ITEM] ", "green", "vincent", "pay");
            give.addProperty("bold", true);
            extra.add(give);
            root.add("extra", extra);
            WireCapture.start();
            c.hx().call("chat", "textJson", root, "overlay", false);
            c.ctx().waitTicks(80);
            c.check(sent().isEmpty(), "[GIVE ITEM] was clicked: " + sent());
        });
    }

    private static void walking(Session c) {
        with(c, () -> {
            c.hx().chat("[NPC] Trevor: You will have 10 minutes to find the mob from when you accept the task.");
            JsonObject root = text("\nAccept the trapper's task to hunt the animal?\nClick an option: ", null);
            JsonArray extra = new JsonArray();
            extra.add(command("[YES]", "green", "/chatprompt " + UUID + " YES"));
            extra.add(text(" - ", null));
            extra.add(command("[NO]", "red", "/chatprompt " + UUID + " NO"));
            root.add("extra", extra);
            c.ctx().runOnClient(mc -> {
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
            });
            try {
                WireCapture.start();
                c.hx().call("chat", "textJson", root, "overlay", false);
                c.ctx().waitTicks(40);
                c.check(c.onClient(mc -> mc.player.isSprinting() || mc.player.input.keyPresses.forward()), "he was not walking");
                c.check(sent().isEmpty(), "a command went out while he walked (experimental Grim ChatC): " + sent());
            } finally {
                c.ctx().runOnClient(mc -> {
                    mc.options.keyUp.setDown(false);
                    mc.options.keySprint.setDown(false);
                });
            }
            c.waitUntil("YES once he stood still", mc -> !sent().isEmpty(), 60);
            c.ctx().waitTicks(40);
            List<WireCapture.Sent> s = sent();
            c.check(s.size() == 1 && s.get(0).text().contains("YES"), "expected one YES: " + s);
            c.note("sent: " + s.get(0).text());
        });
    }

    private static void with(Session c, Runnable body) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/14/26 §8m190CG", "", " §7⏣ §eVillage", "", "§ewww.hypixel.net");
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
