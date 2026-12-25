package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import dev.testkit.compat.McCompat;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Map Cycler (mod roomcycle-1118, killer560 2026-11-18: "it should run off of a keybind or /roomcycle in which case it
 * toggles till it finds a room or you press it again"), against the testkit server that records every command. The fake
 * server has no dungeon map, so each step hands the cycler its bounds through {@code MapCyclerFeature.boundsForTest};
 * the bounds themselves are 1118-logic-mapcycler-bounds and 1118-sim-mapcycler-live. A new run is a real hub -> dungeon
 * change (the live map's generation moves). Every re-roll is asserted at the server and on the wire:
 * <ul>
 *   <li>found (max <= N): stops, one line, no command; a proven most within N over a lower least: "Kept: Blood is at
 *       most N room(s) away." (mapcycler-keep-1121, never "on a guess"); least over N: one
 *       {@code /joininstance catacombs_floor_seven} 1 s after the creation cooldown, then nothing while it waits for the
 *       new run;</li>
 *   <li>unsure: nothing before the creation cooldown ends, then a re-roll 1 s after it, even from a saved file that still
 *       says the old When Unsure = Keep (mapcycler-unsure-1121), or, when the chance of Blood within the limit is at least
 *       Keep Chance, kept with "Kept: N% likely ..." and no command;</li>
 *   <li>Mort's run-start line stops it quietly with nothing sent after; outside the Entrance room it does nothing until
 *       he is back in it;</li>
 *   <li>a throttle answer backs off (nothing for 5 s) and retries; Max Re-rolls, the blood door, leaving the dungeon,
 *       the server's "Only the instance creator can re-queue!" and another player's "entered" line each stop it with
 *       nothing sent after;</li>
 *   <li>/roomcycle and the card's Toggle Keybind flip the one switch (ON is cycling).</li>
 * </ul>
 * Legit: 1118-hx-mapcycler-legit-absent (the switch never reads ON, /roomcycle starts nothing).
 */
final class HxMapCycler1118Cases {

    private static final String FEAT = "mapcycler.MapCyclerFeature";
    private static final String CFG = "mapcycler.MapCyclerConfig";
    private static final String CMD = "joininstance catacombs_floor_seven";
    private static final String CC = "creationcooldown.CreationCooldownFeature";

    private HxMapCycler1118Cases() {
    }

    static void register(Session s) {
        s.test("1118-hx-mapcycler-loop", HxMapCycler1118Cases::loop);
        s.test("1118-hx-mapcycler-legit-absent", HxMapCycler1118Cases::legitAbsent);
        s.test("1213-hx-mapcycler-hud", HxMapCycler1118Cases::hud);
        s.test("1213-hx-mapcycler-autoenable", HxMapCycler1118Cases::autoEnable);
        s.test("1213-hx-mapcycler-blocks", HxMapCycler1118Cases::blocks);
        s.test("1209-hx-mapcycler-midrun", HxMapCycler1118Cases::midRun);
        s.test("1209-hx-mapcycler-undersized", HxMapCycler1118Cases::undersized);
        s.test("1209-hx-mapcycler-oneswitch", HxMapCycler1118Cases::oneSwitch);
        s.test("1209-hx-mapcycler-undersized-same-screen", c -> undersizedSame(c, dev.testkit.gametest.SameTick.Act.SCREEN_CLICK));
        s.test("1209-hx-mapcycler-undersized-same-click", c -> undersizedSame(c, dev.testkit.gametest.SameTick.Act.CLICK));
    }

    /** A run not yet begun: the template's "Time Elapsed: 01m 23s" reads as a run already going. */
    private static void dungeon(Session c) {
        // Score Calculator keeps the time of an earlier case's run while nothing wants its estimate: a run in progress here.
        run(c, () -> Mod.setField("scorecalc.ScoreCalculatorFeature", "secondsElapsed", -1));
        HxKit.dungeon(c);
        sidebar(c, "template", "dungeon", "floor", "F7", "time", "00s");
        // The fake hub keeps the world, so an earlier case's run in it, begun or over, would still be this one.
        run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
        c.ctx().waitTicks(12);
    }

    private static boolean running(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(FEAT, "isRunning"));
    }

    private static String said(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.field(FEAT, "lastSaid")));
    }

    private static int sent(Session c) {
        return commandsStarting(c, "joininstance").size();
    }

    /** The least and most rooms before Blood, and optionally the chance in percent that they are within the limit. */
    private static void bounds(Session c, int... leastMostChance) {
        run(c, () -> Mod.setField(FEAT, "boundsForTest", leastMostChance));
    }

    /** A send 31 s ago: well inside the 45 s "no new run" window: a 0 here made a SENT re-roll
     *  look 45 s old, so the mod counted a refusal of its own (the 22:21 run of this case). */
    private static void clearDelay(Session c) {
        run(c, () -> Mod.setField(FEAT, "lastSendMs", System.currentTimeMillis() - 31_000L));
    }

    /** The creation cooldown ends {@code fromNowMs} from now (0: now). */
    private static void cooldown(Session c, long fromNowMs) {
        run(c, () -> Mod.setField(CC, "endsAtMs", System.currentTimeMillis() + fromNowMs));
    }

    private static void start(Session c) {
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        run(c, () -> {
            Mod.call(cfg, "setEnabled", true);
            Mod.staticCall(FEAT, "setRunning", true);
        });
        c.check(running(c), "turning the switch on did not start it");
    }

    private static void awaitStop(Session c, String saidPart, int ticks) {
        c.waitUntil("Map Cycler stopped", mc -> !(Boolean) Mod.staticCall(FEAT, "isRunning"), ticks);
        String line = said(c);
        c.check(line.contains(saidPart), "the stop line '" + line + "' does not say '" + saidPart + "'");
    }

    /** No new joininstance for {@code ticks}. */
    private static void quiet(Session c, int ticks, String what) {
        int before = sent(c);
        c.ctx().waitTicks(ticks);
        c.check(sent(c) == before, what + ": " + (sent(c) - before) + " joininstance sent: " + c.commands());
    }

    private static int generation(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("livemap.LiveMapFeature", "resetGeneration"));
    }

    private static void newRun(Session c) {
        int gen = generation(c);
        hub(c);
        dungeon(c);
        c.waitUntil("a new live map generation", mc -> (Integer) Mod.staticCall("livemap.LiveMapFeature", "resetGeneration") != gen, 60);
    }

    private static void loop(Session c) {
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        dev.testkit.harness.WireCapture.describe = p -> p instanceof net.minecraft.network.protocol.game.ServerboundChatCommandPacket cp
                ? "cmd:" + cp.command() : "-";
        try {
            run(c, () -> {
                Mod.call(cfg, "setMaxRooms", 5);
                Mod.setField(FEAT, "entranceForTest", true);
                Mod.call(cfg, "setMaxRerolls", 0);
            });
            dungeon(c);
            dev.testkit.harness.WireCapture.start();

            // Found: max <= N.
            bounds(c, 3, 3);
            start(c);
            awaitStop(c, "Found a map: 3", 40);
            quiet(c, 10, "after a found map");

            // A proven most within N over a lower least: kept as a guarantee, not a guess.
            bounds(c, 2, 5);
            start(c);
            awaitStop(c, "Kept: Blood is at most 5 room(s) away.", 40);
            quiet(c, 10, "after a proven keep");

            // Least over N, the cooldown already over: one re-roll 1 s after the start, then nothing while it waits.
            bounds(c, 7, 9);
            clearDelay(c);
            cooldown(c, 0L);
            long s0 = System.currentTimeMillis();
            start(c);
            c.check(CMD.equals(awaitCommand(c, "joininstance", 60)), "re-roll sent " + c.commands());
            long first = System.currentTimeMillis() - s0;
            c.check(first >= 900, "the re-roll went " + first + " ms after the start (want 1 s past the cooldown)");
            quiet(c, 40, "waiting for the new run");
            c.check(running(c), "it stopped after its re-roll");

            // A new run, unsure: nothing before the creation cooldown ends (5 s), then a re-roll 1 s after it.
            bounds(c, 0, Integer.MAX_VALUE);
            clearDelay(c);
            newRun(c);
            long endsAt = System.currentTimeMillis() + 5_000L;
            run(c, () -> Mod.setField(CC, "endsAtMs", endsAt));
            quiet(c, 80, "unsure, before the creation cooldown ends");
            int before = sent(c);
            c.waitUntil("an unsure re-roll 1 s after the cooldown", mc -> sent(c) > before, 160);
            long late = System.currentTimeMillis() - endsAt;
            c.check(late >= 950 && late <= 2_500, "the unsure re-roll went " + late + " ms after the cooldown ended (want 1 s)");

            // A throttle answer: back off (10 s for the first), then retry.
            c.hx().chat("Command Failed: This command is on cooldown! Try again in about a second!");
            c.waitUntil("one refusal counted", mc -> (Integer) Mod.field(FEAT, "fails") == 1, 40);
            clearDelay(c);
            quiet(c, 100, "backing off after a throttle line");
            int before2 = sent(c);
            c.waitUntil("the retry after the back-off", mc -> sent(c) > before2, 200);

            // Max Re-rolls reached: stops on the next long map, nothing sent.
            int rerolls = c.onClient(mc -> (Integer) Mod.field(FEAT, "rerolls"));
            c.check(rerolls == 3, "re-rolls counted " + rerolls + " (want 3)");
            run(c, () -> Mod.call(cfg, "setMaxRerolls", rerolls));
            bounds(c, 7, 9);
            newRun(c);
            awaitStop(c, "Max Re-rolls (3)", 60);
            quiet(c, 40, "after Max Re-rolls");
            run(c, () -> Mod.call(cfg, "setMaxRerolls", 0));

            // Saved files from before mapcycler-unsure-1121 that still say When Unsure = Keep and an old Delay Between
            // Re-rolls (killer560 11-21: "remove the delay between rerolls it should be a fixed 1s after the cooldown is
            // off"): each loads, and an unproven map is re-rolled 1 s after the creation cooldown on the wire (one tick of
            // slack), never kept on a guess.
            for (int oldDelay : new int[]{0, 32_000, 120_000}) {
                run(c, () -> {
                    try {
                        java.nio.file.Files.writeString((java.nio.file.Path) Mod.field(CFG, "CONFIG_PATH"), "{\"enabled\":true,"
                                + "\"maxRooms\":5,\"rerollWhenUnsure\":false,\"delayMs\":" + oldDelay + ",\"maxRerolls\":0}");
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                    Mod.staticCall(CFG, "load");
                });
                c.check(c.onClient(mc -> Mod.cfg(CFG)) != cfg && (Integer) c.onClient(mc -> Mod.call(Mod.cfg(CFG), "getMaxRooms")) == 5,
                        "the old file (delay " + oldDelay + ") did not load");
                c.check(!(Boolean) c.onClient(mc -> Mod.call(Mod.cfg(CFG), "isEnabledRaw")), "a saved ON loaded ON: it must load OFF");
                bounds(c, 2, Integer.MAX_VALUE);
                clearDelay(c);
                long[] endsNanos = new long[1];
                run(c, () -> {
                    long nano = System.nanoTime();
                    Mod.setField(CC, "endsAtMs", System.currentTimeMillis() + 3_000L);
                    endsNanos[0] = nano + 3_000_000_000L;
                });
                int before5 = sent(c);
                start(c);
                c.ctx().waitTicks(30);
                c.check(sent(c) == before5 && running(c), "acted before the creation cooldown ended: '" + said(c) + "'");
                c.waitUntil("the unproven map re-rolled after the cooldown (old delay " + oldDelay + ")", mc -> sent(c) > before5, 120);
                long wire = -1;
                for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                    if (w.text().startsWith("cmd:joininstance")) {
                        wire = w.nanos();
                    }
                }
                long lateMs = (wire - endsNanos[0]) / 1_000_000L;
                c.check(lateMs >= 990 && lateMs <= 1_100, "old delay " + oldDelay + ": the re-roll left " + lateMs
                        + " ms after the cooldown ended (want 1 s, one tick of slack)");
                c.check(!said(c).contains("guess"), "it said '" + said(c) + "'");
                run(c, () -> {
                    Mod.staticCall(FEAT, "setRunning", false);
                    Mod.setField(CFG, "instance", cfg);
                    Mod.call(cfg, "save");
                });
            }

            // Unproven, the cooldown over: Keep Chance (90) keeps it at 90% with its line and no command, not at 89%.
            run(c, () -> Mod.call(cfg, "setKeepChance", 90));
            bounds(c, 2, Integer.MAX_VALUE, 90);
            clearDelay(c);
            cooldown(c, 0L);
            start(c);
            awaitStop(c, "Kept: 90% likely that Blood is at most 5 room(s) away.", 60);
            quiet(c, 40, "after a map kept by Keep Chance");
            bounds(c, 2, Integer.MAX_VALUE, 89);
            int before89 = sent(c);
            clearDelay(c);
            cooldown(c, 0L);
            start(c);
            c.waitUntil("a map at 89% re-rolled", mc -> sent(c) > before89, 80);
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));

            // The blood door: stops.
            cooldown(c, 60_000L);
            bounds(c, 0, Integer.MAX_VALUE);
            start(c);
            c.ctx().waitTicks(5);
            c.hx().chat("The BLOOD DOOR has been opened!");
            awaitStop(c, "blood door", 40);

            // The run starts (Mort's line): stops for this dungeon without a word, and nothing goes out after.
            newRun(c);
            bounds(c, 7, 9);
            clearDelay(c);
            cooldown(c, 60_000L);
            start(c);
            String startLine = said(c);
            c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            c.waitUntil("the run start stopped it", mc -> !(Boolean) Mod.staticCall(FEAT, "isRunning"), 40);
            c.check(said(c).equals(startLine), "it said '" + said(c) + "' when the run started");
            cooldown(c, 0L);
            quiet(c, 60, "after the run started");

            // Outside the Entrance room: nothing, with the re-roll due; back in it, the re-roll goes.
            newRun(c);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", false));
            clearDelay(c);
            start(c);
            // Ends after the run's arrival (an end before it reads as "no entered line for this run": arrival + 30 s), so
            // the re-roll is due 2 s from now, inside the quiet window.
            cooldown(c, 1_000L);
            quiet(c, 80, "outside the Entrance room");
            c.check(running(c), "it stopped outside the Entrance room");
            int before6 = sent(c);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            c.waitUntil("the re-roll back in the Entrance room", mc -> sent(c) > before6, 60);
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));
            bounds(c, 0, Integer.MAX_VALUE);
            cooldown(c, 60_000L);

            // /roomcycle and the card's one Toggle Keybind flip the same switch.
            newRun(c);
            type(c, "/roomcycle");
            c.waitUntil("/roomcycle started it", mc -> (Boolean) Mod.staticCall(FEAT, "isRunning"), 20);
            Object off = c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "press", "MapCyclerTab"));
            c.check(Boolean.FALSE.equals(off) && !running(c), "the toggle key did not stop it: " + off);
            Object on = c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "press", "MapCyclerTab"));
            c.check(Boolean.TRUE.equals(on) && running(c), "the toggle key did not start it: " + on);
            type(c, "/roomcycle");
            awaitStop(c, "Stopped.", 20);

            // Leaving the dungeon: stops 10 s later.
            start(c);
            hub(c);
            awaitStop(c, "You left the dungeon", 300);

            // The server says only the creator can re-queue: one try, then stop.
            newRun(c);
            respond(c, "joininstance", null, "Only the instance creator can re-queue!");
            bounds(c, 7, 9);
            clearDelay(c);
            int before3 = sent(c);
            start(c);
            // Ends clearly after the run's arrival as the cycler saw it (it can note the arrival a tick after start: an end
            // even 2 ms before it reads as "no entered line for this run" = arrival + 30 s).
            cooldown(c, 500L);
            awaitStop(c, "Only the player who started the run", 80);
            c.check(sent(c) == before3 + 1, "want one re-roll before the refusal, got " + (sent(c) - before3));
            quiet(c, 40, "after the creator refusal");

            // Someone else made the run ("entered" line): stops without sending.
            c.hx().chat("[MVP+] HxMateA entered The Catacombs, Floor VII!");
            c.waitUntil("Creation Cooldown read the creator", mc -> "HxMateA".equals(Mod.staticCall("creationcooldown.CreationCooldownFeature", "creator")), 40);
            clearDelay(c);
            int before4 = sent(c);
            start(c);
            awaitStop(c, "Only HxMateA", 40);
            quiet(c, 20, "after another player's run");
            c.check(sent(c) == before4, "sent a re-roll in another player's run");

            dev.testkit.harness.WireCapture.stop();
            List<Long> at = new ArrayList<>();
            for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                if (w.text().startsWith("cmd:joininstance")) {
                    at.add(w.nanos());
                }
            }
            c.check(at.size() == sent(c), "wire saw " + at.size() + " joininstance, the server " + sent(c));
            long closest = Long.MAX_VALUE;
            for (int i = 1; i < at.size(); i++) {
                closest = Math.min(closest, (at.get(i) - at.get(i - 1)) / 1_000_000L);
            }
            c.check(at.size() < 2 || closest >= 1_000, "two re-rolls " + closest + " ms apart");
            c.note("re-rolls at the server: " + sent(c) + " (found, least>N, unsure, retry, creator answer); closest "
                    + (at.size() < 2 ? "-" : closest + " ms") + " apart; every stop sent nothing after it");
        } finally {
            dev.testkit.harness.WireCapture.stop();
            dev.testkit.harness.WireCapture.describe = null;
            c.hx().call("surface.respond.clear", Hx.args("root", "joininstance"));
            run(c, () -> {
                Mod.staticCall(FEAT, "setRunning", false);
                Mod.setField(FEAT, "boundsForTest", null);
                Mod.setField(FEAT, "entranceForTest", null);
                Mod.setField("creationcooldown.CreationCooldownFeature", "creator", null);
                Mod.setField("creationcooldown.CreationCooldownFeature", "endsAtMs", 0L);
                Mod.call(cfg, "setEnabled", false);
            });
            hub(c);
        }
    }

    private static boolean enabledRaw(Session c) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isEnabledRaw"));
    }

    private static boolean savedOff(Session c) {
        return c.onClient(mc -> {
            try {
                return java.nio.file.Files.readString((java.nio.file.Path) Mod.field(CFG, "CONFIG_PATH")).matches("(?s).*\"enabled\"\\s*:\\s*false.*");
            } catch (java.io.IOException e) {
                return false;
            }
        });
    }

    /** mapcycler-midrun-1209 (killer560 12-09: "I just started Map Cycler while mid-run, and it didn't instantly start a new run"):
     *  a start inside a run that is already going is re-rolled, never judged (his log: "Found a map ... after 0 re-roll(s)"). */
    private static void midRun(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        dev.testkit.harness.WireCapture.describe = p -> p instanceof net.minecraft.network.protocol.game.ServerboundChatCommandPacket cp
                ? "cmd:" + cp.command() : "-";
        try {
            run(c, () -> {
                Mod.call(cfg, "setMaxRooms", 5);
                Mod.call(cfg, "setMaxRerolls", 0);
                Mod.setField(FEAT, "entranceForTest", true);
            });
            dungeon(c);
            dev.testkit.harness.WireCapture.start();

            // Mort's line was seen (the run began), a map reset since moved the generation, the map reads 4 rooms: a re-roll, not "Found".
            c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            c.ctx().waitTicks(5);
            run(c, () -> Mod.staticCall("livemap.LiveMapFeature", "newRun"));
            bounds(c, 4, 4);
            clearDelay(c);
            cooldown(c, 0L);
            start(c);
            c.check(CMD.equals(awaitCommand(c, "joininstance", 60)), "a start in a begun run did not re-roll: " + c.commands());
            c.check(!said(c).contains("Found a map") && running(c) && enabledRaw(c), "it judged the run it was in: '" + said(c) + "'");
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));

            // The sidebar clock reads time elapsed (no Mort line seen, Score Calculator off): the same.
            newRun(c);
            sidebar(c, "template", "dungeon", "floor", "F7", "time", "42s");
            c.ctx().waitTicks(12);
            int before = sent(c);
            clearDelay(c);
            start(c);
            c.waitUntil("a re-roll with the clock running", mc -> sent(c) > before, 60);
            c.check(!said(c).contains("Found a map"), "it judged a run with Time Elapsed 42 s: '" + said(c) + "'");
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));

            // Creation cooldown running: it waits for it, then re-rolls 1 s after, never judging the old map meanwhile.
            newRun(c);
            c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            c.ctx().waitTicks(3);
            long endsAt = System.currentTimeMillis() + 3_000L;
            run(c, () -> Mod.setField(CC, "endsAtMs", endsAt));
            int before2 = sent(c);
            clearDelay(c);
            start(c);
            quiet(c, 40, "before the creation cooldown ended");
            c.check(!said(c).contains("Found a map"), "it judged the old map during the cooldown: '" + said(c) + "'");
            c.waitUntil("the re-roll after the cooldown", mc -> sent(c) > before2, 100);
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));

            // A fresh run (new world, no Mort line, no clock) is still judged as before.
            newRun(c);
            cooldown(c, 60_000L);
            int before3 = sent(c);
            start(c);
            awaitStop(c, "Found a map: 4", 40);
            c.check(sent(c) == before3 && !enabledRaw(c) && savedOff(c), "a fresh map was re-rolled, or the switch stayed ON / unsaved after the find");

            // Not in a dungeon: nothing is sent, it waits for one.
            hub(c);
            start(c);
            quiet(c, 30, "outside a dungeon");
            c.check(running(c), "it stopped outside a dungeon at once");
            run(c, () -> Mod.staticCall(FEAT, "setRunning", false));
        } finally {
            dev.testkit.harness.WireCapture.stop();
            dev.testkit.harness.WireCapture.describe = null;
            run(c, () -> {
                Mod.staticCall(FEAT, "setRunning", false);
                Mod.setField(FEAT, "boundsForTest", null);
                Mod.setField(FEAT, "entranceForTest", null);
                Mod.setField(CC, "endsAtMs", 0L);
            });
            hub(c);
        }
    }

    /** mapcycler-single-toggle-autooff-1209: ON is cycling, a find turns it OFF and saves, OFF stops, the old run key is gone. */
    private static void oneSwitch(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        java.nio.file.Path binds = (java.nio.file.Path) Mod.field("gui.ModuleKeybinds", "CONFIG_PATH");
        String oldBinds = null;
        try {
            oldBinds = java.nio.file.Files.exists(binds) ? java.nio.file.Files.readString(binds) : null;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        try {
            run(c, () -> {
                Mod.call(cfg, "setMaxRooms", 5);
                Mod.call(cfg, "setMaxRerolls", 0);
                Mod.setField(FEAT, "entranceForTest", true);
            });
            dungeon(c);
            // ON starts the cycle: a long map goes out as a re-roll with no run key and no running flag of its own.
            bounds(c, 7, 9);
            clearDelay(c);
            cooldown(c, 0L);
            int before = sent(c);
            run(c, () -> Mod.call(cfg, "setEnabled", true));
            c.check(running(c), "the switch ON did not start cycling");
            c.waitUntil("a re-roll from the switch", mc -> sent(c) > before, 80);
            // OFF by hand stops at once.
            run(c, () -> Mod.call(cfg, "setEnabled", false));
            c.check(!running(c) && !enabledRaw(c), "the switch OFF did not stop it");
            quiet(c, 20, "after OFF");
            // A found map turns the switch OFF and saves it.
            newRun(c);
            bounds(c, 3, 3);
            run(c, () -> Mod.call(cfg, "setEnabled", true));
            awaitStop(c, "Found a map: 3", 40);
            c.check(!enabledRaw(c) && savedOff(c), "the find left the switch ON or unsaved");
            // The old Cycle Keybind: a saved run key moves to the card's toggle key once; an existing toggle key wins.
            run(c, () -> {
                try {
                    java.nio.file.Files.createDirectories(binds.getParent());
                    java.nio.file.Files.writeString(binds, "{\"binds\":{\"MapCyclerRun\":75}}");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                Mod.staticCall("gui.ModuleKeybinds", "load");
            });
            c.check((Integer) c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "get", "MapCyclerTab")) == 75
                    && (Integer) c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "get", "MapCyclerRun"))
                    == (Integer) c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "get", "NoSuchTab")),
                    "the old Cycle Keybind did not move to the toggle key");
            run(c, () -> {
                try {
                    java.nio.file.Files.createDirectories(binds.getParent());
                    java.nio.file.Files.writeString(binds, "{\"binds\":{\"MapCyclerRun\":75,\"MapCyclerTab\":76}}");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                Mod.staticCall("gui.ModuleKeybinds", "load");
            });
            c.check((Integer) c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "get", "MapCyclerTab")) == 76,
                    "the old run key replaced an existing toggle key");
        } finally {
            String restore = oldBinds;
            run(c, () -> {
                try {
                    if (restore == null) {
                        java.nio.file.Files.deleteIfExists(binds);
                    } else {
                        java.nio.file.Files.createDirectories(binds.getParent());
                        java.nio.file.Files.writeString(binds, restore);
                    }
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                Mod.staticCall("gui.ModuleKeybinds", "load");
                Mod.call(cfg, "setEnabled", false);
                Mod.setField(FEAT, "boundsForTest", null);
                Mod.setField(FEAT, "entranceForTest", null);
                Mod.setField(CC, "endsAtMs", 0L);
            });
            hub(c);
        }
    }

    private static ItemStack lored(net.minecraft.world.item.Item item, String name, String... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.literal(l));
        }
        s.set(DataComponents.LORE, new ItemLore(lines));
        return s;
    }

    private static void openMenu(Session c, String title, int id) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(27);
            box.setItem(11, lored(Items.EMERALD, "Undersized party!", "You should party up with 5 players for this instance!",
                    "Your party: Solo", "", "Click to play anyway!"));
            box.setItem(15, lored(Items.BARRIER, "Cancel", "Click to cancel"));
            ChestMenu menu = ChestMenu.threeRows(id, mc.player.getInventory(), box);
            mc.player.containerMenu = menu;
            McCompat.setScreen(mc, new ContainerScreen(menu, mc.player.getInventory(), Component.literal(title)));
            return null;
        });
    }

    /** The fake menu has no server to undo the client-side pickup of the clicked stack: put it back. */
    private static void refill(Session c) {
        c.onClient(mc -> {
            mc.player.containerMenu.getSlot(11).set(lored(Items.EMERALD, "Undersized party!", "Click to play anyway!"));
            mc.player.containerMenu.setCarried(net.minecraft.world.item.ItemStack.EMPTY);
            return null;
        });
    }

    private static void closeMenu(Session c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ctx().waitTicks(3);
    }

    private static List<String> clicks() {
        List<String> out = new ArrayList<>();
        for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
            if (w.text().startsWith("click:")) {
                out.add(w.text());
            }
        }
        return out;
    }

    /** mapcycler-undersized-party-click-1209 (killer560 12-09: "If it ever sees this, it just needs to click that button once"). */
    private static void undersized(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        dev.testkit.harness.WireCapture.describe = p -> p instanceof net.minecraft.network.protocol.game.ServerboundChatCommandPacket cp
                ? "cmd:" + cp.command()
                : p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket k ? "click:" + k.slotNum() : "-";
        try {
            run(c, () -> {
                Mod.call(cfg, "setMaxRooms", 5);
                Mod.call(cfg, "setMaxRerolls", 0);
                Mod.setField(FEAT, "entranceForTest", true);
            });
            dungeon(c);
            dev.testkit.harness.WireCapture.start();

            // Not cycling: his own manual join's screen is never clicked.
            openMenu(c, "Undersized party!", 5);
            c.ctx().waitTicks(30);
            c.check(clicks().isEmpty(), "clicked with Map Cycler off: " + clicks());
            closeMenu(c);

            // Cycling: exactly one click, on the play anyway slot (11), never the barrier (15); no second one within 2 s.
            bounds(c, 7, 9);
            clearDelay(c);
            cooldown(c, 60_000L);
            start(c);
            openMenu(c, "\u00a7aUndersized party!", 6);
            c.waitUntil("the play anyway click", mc -> !clicks().isEmpty(), 40);
            refill(c);
            c.ctx().waitTicks(30);
            c.check(clicks().equals(List.of("click:11")), "want exactly one click on slot 11, got " + clicks());
            c.check(said(c) != null, "no state");
            // The screen stays: one more try after 2 s, then a failure line, then nothing.
            c.waitUntil("the second try", mc -> clicks().size() >= 2, 80);
            c.ctx().waitTicks(100);
            c.check(clicks().equals(List.of("click:11", "click:11")), "want two tries in all, got " + clicks());
            c.check(said(c).contains("did not close"), "no failure line: '" + said(c) + "'");
            closeMenu(c);

            // Another title: untouched. A new undersized screen: one click again.
            openMenu(c, "Sell", 7);
            c.ctx().waitTicks(30);
            c.check(clicks().size() == 2, "clicked a menu that is not Undersized party: " + clicks());
            closeMenu(c);
            openMenu(c, "Undersized party!", 8);
            c.waitUntil("a click on the next screen", mc -> clicks().size() == 3, 40);
            c.ctx().waitTicks(20);
            c.check(clicks().size() == 3 && !clicks().contains("click:15"), "a second screen clicked wrong: " + clicks());
            closeMenu(c);
        } finally {
            dev.testkit.harness.WireCapture.stop();
            dev.testkit.harness.WireCapture.describe = null;
            run(c, () -> {
                Mod.staticCall(FEAT, "setRunning", false);
                Mod.setField(FEAT, "boundsForTest", null);
                Mod.setField(FEAT, "entranceForTest", null);
                Mod.setField(CC, "endsAtMs", 0L);
            });
            closeMenu(c);
            hub(c);
        }
    }

    /** The Undersized party click in the tick of his own container click (a mouse press on the open menu, and a plain click packet):
     *  both must reach the wire and GrimAC (default and experimental) must stay clean. */
    private static void undersizedSame(Session c, dev.testkit.gametest.SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        dev.testkit.gametest.SameTick st = null;
        try {
            run(c, () -> {
                Mod.call(cfg, "setMaxRooms", 5);
                Mod.call(cfg, "setMaxRerolls", 0);
                Mod.setField(FEAT, "entranceForTest", true);
            });
            dungeon(c);
            bounds(c, 7, 9);
            clearDelay(c);
            cooldown(c, 60_000L);
            start(c);
            st = c.onClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket k && k.slotNum() == 11, 0, 1));
            openMenu(c, "Undersized party!", 9);
            int before = (Integer) c.onClient(mc -> Mod.field(FEAT, "undersizedClicks"));
            c.waitUntil("the play anyway click", mc -> (Integer) Mod.field(FEAT, "undersizedClicks") > before, 60);
            c.ctx().waitTicks(20);
            dev.testkit.gametest.SameTick.judge(c, st, "the Undersized party click beside his " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick st0 = st;
                c.onClient(mc -> {
                    st0.close();
                    return null;
                });
            }
            run(c, () -> {
                Mod.staticCall(FEAT, "setRunning", false);
                Mod.setField(FEAT, "boundsForTest", null);
                Mod.setField(FEAT, "entranceForTest", null);
                Mod.setField(CC, "endsAtMs", 0L);
            });
            closeMenu(c);
            hub(c);
        }
    }

    private static void legitAbsent(Session c) {
        if (Mod.isCheat()) {
            c.note("cheat jar: covered by 1118-hx-mapcycler-loop");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        try {
            run(c, () -> Mod.call(cfg, "setEnabled", true));
            c.check(!c.onClient(mc -> (Boolean) Mod.call(cfg, "isEnabled")), "the switch reads ON in a legit jar");
            dungeon(c);
            type(c, "/roomcycle");
            c.ctx().waitTicks(20);
            c.check(!running(c), "/roomcycle started it in a legit jar");
            c.check(sent(c) == 0, "a legit jar sent " + c.commands());
        } finally {
            run(c, () -> Mod.call(cfg, "setEnabled", false));
            hub(c);
        }
    }

    private static final String HUD = "mapcycler.MapCyclerHud";
    private static final String MORT = "[NPC] Mort: Here, I found this map when I first entered the dungeon.";

    private static void set(Session c, String setter, Object value) {
        run(c, () -> Mod.call(Mod.cfg(CFG), setter, value));
    }

    private static void drawn(Session c, String part) {
        c.ctx().waitTicks(10);
        String got = c.onClient(mc -> String.valueOf(Mod.field(HUD, "lastDrawn")));
        c.check(got.contains(part), "the Rooms HUD reads '" + got + "', want '" + part + "'");
    }

    private static void reset(Session c) {
        run(c, () -> {
            Mod.staticCall(FEAT, "setRunning", false);
            Mod.call(Mod.cfg(CFG), "setShowHud", false);
            Mod.call(Mod.cfg(CFG), "setHudGreenOnly", false);
            Mod.call(Mod.cfg(CFG), "setAutoEnable", false);
            Mod.setField(FEAT, "boundsForTest", null);
            Mod.setField(FEAT, "entranceForTest", null);
        });
        hub(c);
    }

    /** mapcycler-hud (killer560 12-13): the Rooms HUD reads the bounds with the cycler off, proven 100 / 0, "-" without an
     *  estimate, and Only In Green Room stops drawing it outside the Entrance. */
    private static void hud(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        try {
            set(c, "setMaxRooms", 5);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            dungeon(c);
            bounds(c, 4, 4);
            set(c, "setShowHud", true);
            drawn(c, "Rooms to Blood: 4 | At most 5: 100% | Cycler: Off");
            bounds(c, 7, 9);
            drawn(c, "Rooms to Blood: 7-9 | At most 5: 0%");
            bounds(c, 2, Integer.MAX_VALUE);
            drawn(c, "Rooms to Blood: 2+ | At most 5: - | Cycler: Off");
            bounds(c, 2, 9, 87);
            drawn(c, "Rooms to Blood: 2-9 | At most 5: 87% | Cycler: Off");
            c.check(!running(c) && sent(c) == 0, "the HUD alone started something");
            set(c, "setHudGreenOnly", true);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", false));
            c.ctx().waitTicks(5);
            long frames = c.onClient(mc -> (Long) Mod.field(HUD, "frames"));
            c.ctx().waitTicks(20);
            c.check(c.onClient(mc -> (Long) Mod.field(HUD, "frames")) == frames, "drawn outside the green room");
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            c.waitUntil("drawn again in the green room", mc -> (Long) Mod.field(HUD, "frames") > frames, 40);
            c.note("HUD drew " + c.onClient(mc -> Mod.field(HUD, "lastDrawn")));
        } finally {
            reset(c);
        }
    }

    /** Auto Enable On Entering A Run: on once per new run, never again after it kept the map or he switched it off, never
     *  after the run started. */
    private static void autoEnable(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        try {
            set(c, "setMaxRooms", 5);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            cooldown(c, 120_000L);
            bounds(c, 3, 3);
            set(c, "setAutoEnable", true);
            newWorld(c);
            dungeon(c);
            awaitStopLine(c, "Found a map: 3");
            c.ctx().waitTicks(30);
            c.check(!running(c), "it started again in the run it kept");

            bounds(c, 0, Integer.MAX_VALUE);
            hub(c);
            newWorld(c);
            dungeon(c);
            c.waitUntil("on in the new run", mc -> (Boolean) Mod.staticCall(FEAT, "isRunning"), 40);
            run(c, () -> Mod.staticCall(FEAT, "toggle"));
            c.ctx().waitTicks(30);
            c.check(!running(c), "it came back after he switched it off");

            run(c, () -> Mod.setField(FEAT, "entranceForTest", false));
            hub(c);
            newWorld(c);
            dungeon(c);
            c.hx().chat(MORT);
            c.ctx().waitTicks(5);
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            c.ctx().waitTicks(30);
            c.check(!running(c), "it started after the run began");
            c.check(sent(c) == 0, "sent " + c.commands());
        } finally {
            reset(c);
        }
    }

    /** A real new run is a new world; the fake hub keeps it, so forget the one the cycler already handled. */
    private static void newWorld(Session c) {
        run(c, () -> Mod.setField(FEAT, "handledLevel", null));
    }

    private static void awaitStopLine(Session c, String part) {
        c.waitUntil("the cycler said " + part, mc -> String.valueOf(Mod.field(FEAT, "lastSaid")).contains(part), 60);
    }

    /** mapcycler-block-movement: while it works automated movement is refused, and free again after. */
    private static void blocks(Session c) {
        if (!Mod.isCheat()) {
            c.note("SKIP: cheat-only feature");
            return;
        }
        try {
            run(c, () -> Mod.setField(FEAT, "entranceForTest", true));
            dungeon(c);
            bounds(c, 0, Integer.MAX_VALUE);
            cooldown(c, 120_000L);
            c.check(!held(c), "held with the cycler off");
            start(c);
            c.check(held(c), "automated movement is not held while the cycler works");
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("autosecret.AutoSecretFeature", "start")), "Auto Secret started");
            run(c, () -> Mod.staticCall("autoclear.AutoClearFeature", "start"));
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("autoclear.AutoClearFeature", "isBusy")), "Auto Clear started");
            c.hx().chat(MORT);
            c.waitUntil("the run start stopped it", mc -> !(Boolean) Mod.staticCall(FEAT, "isRunning"), 40);
            c.check(!held(c), "still held after the run started");
        } finally {
            reset(c);
        }
    }

    private static boolean held(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall("macrostop.MacroStop", "movementHeld"));
    }
}
