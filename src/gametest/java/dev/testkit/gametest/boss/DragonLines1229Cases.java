package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import java.util.List;

import static dev.testkit.gametest.boss.M7Dragons1204Cases.*;

/** 1223-boss-dragon-lines: each Wither Dragons Send switch says its own event once, and nothing when off. */
final class DragonLines1229Cases {

    static void register(Session s) {
        s.test("1223-boss-dragon-lines", DragonLines1229Cases::lines);
    }

    /** Each Send switch says its own event once for Red; with all of them off the same four events of Orange say nothing. */
    private static void lines(Session c) throws Exception {
        try (HxKit.Settings set = new HxKit.Settings(c).with(CFG, "Enabled", true).with(CFG, "DragonTitle", false)
                .with(CFG, "SendArrows", false).with(CFG, "SendSpawned", true).with(CFG, "SendSpray", true)
                .with(CFG, "SendTime", true).with(CFG, "SendConfirmation", true)) {
            c.onClient(mc -> Mod.staticCall("witherdragons.WitherDragon", "resetAll"));
            bossPhase(c);
            c.hx().chat("[BOSS] Wither King: You... again?");
            c.ctx().waitTicks(3);
            c.hx().sidebar("SKYBLOCK", "§707/11/26 §8m123AB", " ", "§fTime Elapsed: §a04m 30s", "§fCleared: §c100%", " ", "§ewww.hypixel.net");
            c.ctx().waitTicks(10);
            List<String> red = dragonLife(c, "RED", 27, 59);
            c.check(red.stream().filter(s -> s.contains("Red dragon spawned (1)")).count() == 1, "spawn line: " + red);
            c.check(red.stream().filter(s -> s.matches(".*Red dragon was sprayed in \\d+ ticks?\\.")).count() == 1, "spray line: " + red);
            c.check(red.stream().filter(s -> s.contains("Red dragon counts.")).count() == 1, "counts line: " + red);
            c.check(red.stream().filter(s -> s.matches(".*Red alive for ~?\\d+\\.\\d\\ds.*")).count() == 1, "time alive line: " + red);
            c.onClient(mc -> {
                for (String line : new String[]{"SendSpawned", "SendSpray", "SendTime", "SendConfirmation"}) {
                    Mod.set(CFG, "set" + line, false);
                }
                return null;
            });
            List<String> orange = dragonLife(c, "ORANGE", 85, 56);
            c.check(orange.stream().noneMatch(s -> s.contains("Orange")), "every Send switch is off: " + orange);
        } finally {
            c.server().command("kill @e[tag=tk1223dragon]");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
        }
    }

    /** One dragon spawned, sprayed with an ice stand and counted by the King's line; the chat it made. */
    private static List<String> dragonLife(Session c, String dragon, int x, int z) {
        c.onClient(mc -> {
            dev.testkit.compat.McCompat.clearChatAndToasts(mc);
            return null;
        });
        int before = chatSize(c);
        c.server().command("summon minecraft:ender_dragon " + x + " 18 " + z + " {NoAI:1b,Silent:1b,Tags:[\"tk1223dragon\"]}");
        c.waitUntil(dragon + " alive", mc -> "ALIVE".equals(WitherDragonsP5Cases.state(dragon)), 60);
        String stand = "tk1223ice" + x;
        c.server().command("summon minecraft:armor_stand " + x + " 18 " + (z + 2) + " {NoGravity:1b,Tags:[\"tk1223dragon\",\"" + stand + "\"]}");
        c.ctx().waitTicks(10);
        c.server().command("item replace entity @e[tag=" + stand + ",limit=1] armor.head with minecraft:packed_ice");
        c.waitUntil(dragon + " sprayed", mc -> (Boolean) Mod.field(Mod.enumValue("witherdragons.WitherDragon", dragon), "sprayed"), 60);
        c.hx().chat("[BOSS] Wither King: Oh, this one hurts!");
        c.waitUntil(dragon + " dead", mc -> "DEAD".equals(WitherDragonsP5Cases.state(dragon)), 60);
        c.ctx().waitTicks(10);
        List<String> chat = plain(WitherDragonsP5Cases.chatSince(c, before));
        c.note(dragon + ": " + chat);
        return chat;
    }
}
