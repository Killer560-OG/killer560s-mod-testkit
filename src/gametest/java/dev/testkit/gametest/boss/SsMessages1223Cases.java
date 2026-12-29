package dev.testkit.gametest.boss;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

import static dev.testkit.gametest.boss.CrystalLeap1112Cases.chatCount;
import static dev.testkit.gametest.boss.SimonSaysCases.CONFIG;
import static dev.testkit.gametest.boss.SimonSaysCases.FEATURE;
import static dev.testkit.gametest.boss.SimonSaysCases.START;
import static dev.testkit.gametest.boss.SimonSaysCases.click;
import static dev.testkit.gametest.boss.SimonSaysCases.state;

/**
 * Simon Says' reset line to the party and its Restart Key. The Announce Key sends the line once per press on F7 with no
 * screen open. Auto Message sends it when a device already under way is started over by a press of the start button, by
 * the Restart Key or by Auto Restart after a break, at most once in 5 s, and never for the first press on a fresh device.
 * The Restart Key presses the start button as often as Auto Start would. The server's own start count and the commands
 * it received decide.
 */
final class SsMessages1223Cases {

    private static final String TEXT = "Simon again tk";
    private static final int ANNOUNCE = 327, RESTART = 328; // keypad 7 and 8, bound to nothing else

    private SsMessages1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-boss-ss-announce-key", SsMessages1223Cases::announceKey);
        s.test("1223-boss-ss-auto-message", SsMessages1223Cases::autoMessage);
        s.test("1223-boss-ss-restart-key", SsMessages1223Cases::restartKey);
    }

    private static HxKit.Settings settings(Session c) {
        return new HxKit.Settings(c).with(CONFIG, "Enabled", true).with(CONFIG, "SolverEnabled", true)
                .with(CONFIG, "ResetMessageText", TEXT).with(CONFIG, "AnnounceKeyCode", -1).with(CONFIG, "AutoSendResetMessage", false)
                .with(CONFIG, "AnnounceProgress", false).with(CONFIG, "PreventMisclicksEnabled", false);
    }

    private static void floor(Session c, String floor) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(" + floor + ")");
        c.waitUntil("DungeonState " + floor, mc -> floor.equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
    }

    private static int sent(Session c) {
        int n = 0;
        for (String cmd : c.commands()) {
            if (cmd.equals("pc " + TEXT)) {
                n++;
            }
        }
        return n;
    }

    private static void tap(Session c, int key) {
        c.ctx().getInput().holdKeyFor(McKeys.nat(key), 2); // the binds are polled: a same-tick press is never seen
        c.ctx().waitTicks(6);
    }

    /** The party got {@code want} reset lines in all; the wait lets a late one arrive. */
    private static void want(Session c, int want, String what) {
        c.ctx().waitTicks(10);
        c.server().sync(20);
        c.check(sent(c) == want, what + ": the party got " + sent(c) + " reset lines, want " + want + " " + c.commands());
    }

    private static void announceKey(Session c) throws Exception {
        try (HxKit.Settings on = settings(c).with(CONFIG, "AnnounceKeyCode", ANNOUNCE)) {
            floor(c, "F7");
            tap(c, ANNOUNCE);
            want(c, 1, "one press");
            c.ctx().getInput().holdKeyFor(McKeys.nat(ANNOUNCE), 15);
            want(c, 2, "one press held 15 ticks");
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
            c.ctx().waitTicks(3);
            tap(c, ANNOUNCE);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            want(c, 2, "with chat open");
            c.ctx().runOnClient(mc -> Mod.set(CONFIG, "setEnabled", false));
            tap(c, ANNOUNCE);
            c.ctx().runOnClient(mc -> Mod.set(CONFIG, "setEnabled", true));
            want(c, 2, "with Simon Says off");
            floor(c, "F6");
            tap(c, ANNOUNCE);
            want(c, 2, "on F6");
            floor(c, "M7");
            tap(c, ANNOUNCE);
            want(c, 3, "on M7");
        } finally {
            c.hx().sidebar("SKYBLOCK", "Hub");
        }
    }

    /** The device built, him at it, the mod watching it. */
    private static void device(Session c, int seed) {
        floor(c, "F7");
        c.ctx().runOnClient(mc -> {
            Mod.set(CONFIG, "setEnabled", false);
            Mod.setField(FEATURE, "lastResetAnnounceAtMs", 0L);
        });
        c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", seed);
        SimonSaysCases.tpToDevice(c);
        c.waitUntil("the client to have the device wall and start button", mc ->
                mc.level.getBlockState(new BlockPos(111, 120, 92)).is(Blocks.OBSIDIAN)
                        && mc.level.getBlockState(START).is(Blocks.STONE_BUTTON), 200);
        c.ctx().waitTicks(5);
        // On only now: a wall still on its way reads as a lit lantern.
        c.ctx().runOnClient(mc -> Mod.set(CONFIG, "setEnabled", true));
        c.waitUntil("the mod to be at the device", mc -> (Boolean) Mod.field(FEATURE, "wasActive"), 200);
        c.ctx().waitTicks(5);
    }

    private static void leave(Session c) {
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        c.ctx().waitTicks(5);
        c.hx().call("boss.ss.clear");
        c.hx().sidebar("SKYBLOCK", "Hub");
    }

    private static int starts(Session c) {
        return state(c).get("starts").getAsInt();
    }

    private static void inputRound1(Session c) {
        c.waitUntil("round 1's button", mc -> "INPUT".equals(state(c).get("phase").getAsString()), 200);
        c.waitUntil("the mod to have read round 1's light", mc -> ((List<?>) Mod.field(FEATURE, "clickInOrder")).size() == 1, 60);
    }

    /** His own press of the start button, once it is up again; the server must have counted it. */
    private static void pressStart(Session c, String what) {
        c.waitUntil("the start button up", mc -> !mc.level.getBlockState(START).getValue(BlockStateProperties.POWERED), 60);
        int before = starts(c);
        click(c, START);
        c.waitUntil(what + ": the server to get the press", mc -> starts(c) == before + 1, 60);
    }

    /** One light shows and goes: the mod has a step again, so the next start press is a reset. */
    private static void light(Session c) {
        c.server().command("setblock 111 123 95 minecraft:sea_lantern");
        c.ctx().waitTicks(4);
        c.server().command("setblock 111 123 95 minecraft:obsidian");
        c.waitUntil("the mod to read the light", mc -> !((List<?>) Mod.field(FEATURE, "clickInOrder")).isEmpty(), 60);
    }

    private static void autoMessage(Session c) throws Exception {
        try (HxKit.Settings on = settings(c).with(CONFIG, "AutoRestartEnabled", false).with(CONFIG, "AutoSendResetMessage", true)) {
            device(c, 41);
            pressStart(c, "the first press");
            inputRound1(c);
            want(c, 0, "the first press on a fresh device");
            pressStart(c, "a press with round 1 up");
            long at = System.currentTimeMillis();
            c.waitUntil("the reset line", mc -> sent(c) >= 1, 60);
            want(c, 1, "a press with round 1 up");
            light(c);
            pressStart(c, "another reset at once");
            c.check(System.currentTimeMillis() - at < 4500, "premise: the second reset came " + (System.currentTimeMillis() - at)
                    + " ms after the first, want inside 5 s");
            want(c, 1, "another reset inside 5 s");
            while (System.currentTimeMillis() - at < 6000) {
                c.ctx().waitTicks(5);
            }
            light(c);
            pressStart(c, "a reset after 6 s");
            want(c, 2, "a reset after 6 s");
            c.ctx().runOnClient(mc -> {
                Mod.set(CONFIG, "setAutoSendResetMessage", false);
                Mod.setField(FEATURE, "lastResetAnnounceAtMs", 0L);
            });
            light(c);
            pressStart(c, "a reset with Auto Message off");
            want(c, 2, "a reset with Auto Message off");
            c.note("start presses " + starts(c) + ", reset lines " + sent(c));
        } finally {
            leave(c);
        }
    }

    private static void restartKey(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the Restart Key clicks the start button, cheat-only");
            return;
        }
        try (HxKit.Settings on = settings(c).with(CONFIG, "AutoSendResetMessage", true).with(CONFIG, "AutoSimonSaysEnabled", true)
                .with(CONFIG, "AutoStartEnabled", false).with(CONFIG, "AutoSolveEnabled", false).with(CONFIG, "TriggerBotEnabled", false)
                .with(CONFIG, "AutoSolveRotate", true).with(CONFIG, "AutoStartClicks", 3)
                .custom(() -> Mod.set(CONFIG, "setAutoRestartEnabled", false), () -> Mod.set(CONFIG, "setAutoRestartEnabled", false))
                .custom(() -> Mod.set(CONFIG, "setRestartKeyCode", RESTART), () -> Mod.set(CONFIG, "setRestartKeyCode", -1))) {
            device(c, 42);
            long since = c.hx().head();
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
            c.ctx().waitTicks(3);
            tap(c, RESTART);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.ctx().waitTicks(40);
            c.check(starts(c) == 0 && sent(c) == 0, "with chat open: " + starts(c) + " start presses, " + sent(c) + " reset lines");
            tap(c, RESTART);
            inputRound1(c);
            // Under a server stall round 1 can be up before the burst's last click has gone out.
            for (int i = 0; i < 40 && c.hx().events(since, "use_block").size() < 3; i++) {
                c.ctx().waitTick();
            }
            c.ctx().waitTicks(10); // and a click too many has time to arrive
            int uses = c.hx().events(since, "use_block").size();
            c.check(starts(c) == 1 && uses == 3, "the key's burst: the server started " + starts(c) + " time(s) from " + uses
                    + " clicks, want 1 from 3");
            want(c, 1, "the Restart Key");

            // Round 1 shown before the burst ended leaves the watch dark with the buttons up: that device runs.
            c.waitUntil("round 1 shown, its buttons up", mc -> mc.level.getBlockState(new BlockPos(110, 121, 93)).is(Blocks.STONE_BUTTON)
                    && ((List<?>) Mod.field(FEATURE, "clickInOrder")).size() == 1, 100);
            c.ctx().waitTicks(20);
            c.ctx().runOnClient(mc -> {
                Mod.setField(FEATURE, "startWatchLit", false);
                Mod.setField(FEATURE, "startWatchPressed", false);
                Mod.setField(FEATURE, "startWatchTicks", 0);
            });
            c.waitUntil("the start watch to run out", mc -> (Integer) Mod.field(FEATURE, "startWatchTicks") < 0, 100);
            c.ctx().waitTicks(40);
            c.check(starts(c) == 1 && c.hx().events(since, "use_block").size() == 3, "a running device was started again: "
                    + starts(c) + " starts, " + c.hx().events(since, "use_block").size() + " clicks");

            // A wrong button breaks the device; Auto Restart then starts it over by itself.
            c.ctx().runOnClient(mc -> {
                Mod.set(CONFIG, "setAutoRestartEnabled", true);
                Mod.setField(FEATURE, "lastResetAnnounceAtMs", 0L);
            });
            int said = chatCount(c, "Device broke - restarting.");
            JsonArray step = state(c).getAsJsonArray("sequence").get(0).getAsJsonArray();
            BlockPos right = new BlockPos(110, step.get(1).getAsInt(), step.get(2).getAsInt());
            BlockPos wrong = right.equals(new BlockPos(110, 121, 93)) ? new BlockPos(110, 121, 94) : new BlockPos(110, 121, 93);
            click(c, wrong);
            c.waitUntil("the wrong button to break the device", mc -> !c.events("ss.broke").isEmpty(), 60);
            c.waitUntil("Auto Restart to start it over", mc -> starts(c) == 2, 200);
            inputRound1(c);
            c.check(chatCount(c, "Device broke - restarting.") == said + 1, "the break was not announced once in his own chat");
            want(c, 2, "Auto Restart after a break");

            // Auto Simon Says off as a whole: the key does nothing.
            c.ctx().runOnClient(mc -> {
                Mod.set(CONFIG, "setAutoSimonSaysEnabled", false);
                Mod.setField(FEATURE, "lastResetAnnounceAtMs", 0L);
            });
            c.waitUntil("the start button up", mc -> !mc.level.getBlockState(START).getValue(BlockStateProperties.POWERED), 60);
            tap(c, RESTART);
            c.ctx().waitTicks(40);
            c.check(starts(c) == 2, "the key pressed start with Auto Simon Says off");
            want(c, 2, "the key with Auto Simon Says off");
            JsonObject end = state(c);
            c.note("starts " + end.get("starts") + ", clicks by the key " + uses + ", reset lines " + sent(c));
        } finally {
            leave(c);
        }
    }
}
