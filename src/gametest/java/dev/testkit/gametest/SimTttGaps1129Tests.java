package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leave Rooms Early's Tic Tac Toe toggle (ac-partial-rooms-1129, killer560 11-29: "did you look into things like leaving mid
 * puzzle and coming back for puzzles"). On Hypixel the computer answers about 62 ticks after each square and the board
 * keeps its state while he is out of the room, so with the switch on the run leaves during the reply for a room that is
 * still to do and comes back for the next square. A sim F7 with live mobs and Tic Tac Toe pinned, run by the Autopilot
 * (Solo, Do Puzzles, no Blood First) until Tic Tac Toe is done:
 * <ul>
 *   <li>1129-sim-tttgaps (switch on): every reply wait is weighed; at least one gap leaves for a room ("ROOM meanwhile",
 *   each sparing 10+ ticks, or a smaller room's whole clear), the Autopilot says it left the puzzle mid-way (the first leave: later visits are the gap's
 *   own trips, not Autopilot actions), Auto Clear clears each room of a gap before the next or "back to the board", and the game is still
 *   played to its end. FAILS on a jar that never leaves the board.</li>
 *   <li>1129-sim-tttgaps-off (switch off): no gap line at all, Tic Tac Toe finished.</li>
 * </ul>
 * 1223-sim-tttgaps-last (his 12-23 2:45 PM run stood all three waits, 8.7 s, with Layers next door uncleared and New Trap still
 * to do): the end of a run on {@link #LAST_FLOOR}, everything done but Tic Tac Toe, two mob rooms the chest rule was told of a
 * chest in (Bridges with its mobs in view, Crypt counted as cleared already) and New Trap. Played with the switch on and off:
 * with it on each of the three waits does one of the three rooms, and all four are done sooner. FAILS on a jar whose gaps take
 * only a mob room that both the map and the chest rule show uncleared.
 */
public class SimTttGaps1129Tests implements FabricClientGameTest {
    private static final String ON = "1129-sim-tttgaps";
    private static final String OFF = "1129-sim-tttgaps-off";
    /** sim-tttchest-1130: the same run with the secret chest trip on; the spot Auto Tic Tac Toe goes to must hold a chest block. */
    private static final String CHEST = "1130-sim-tttchest-click";
    /** The F7 of the first passing run (Tic Tac Toe picked early, Crypt, Bridges and Andesite near it); one floor for
     * every jar, and the same for the switch on and off. -Dtestkit.tttgapsRandom=true plans a random one. */
    static final String FIXED_FLOOR = "MC2:CxYLVGljIFRhYyBUb2UIRW50cmFuY2UFTW9zc3kGTXVzZXVtBUZsYWdzB0J1dHRvbnMGUml0dWFsBUZhaXJ5BlRlbXBsZQVCbG9vZA1UZW"
            + "xlcG9ydCBNYXplBFF1aXoITmV3IFRyYXALUHJpc29uIENlbGwMU21hbGwgU3RhaXJzBUNyeXB0B0JyaWRnZXMEQ2FnZQRMb2dzCEFuZGVzaXRl"
            + "BkxlYXZlcwlUb21ic3RvbmUAAwMEAAAAAgIAAAAAEQEBAAAAEAAAEAAAEAABAAAAFAMAAwMAAAAAAAAAAAAAEQEAAAAAAAAAAAABAAAAAAAAAA"
            + "AAAwMBAAAAEwMAAAAAEQEAAAAAFgIAAAAABgEABgEABgEAAwMAAAAAAAAAAAABAAAAAAABAAAAAAAABgEABgEABgEAAwMBAAAACwMAAAAAAQIA"
            + "AAAAFQMAAAAABgEABgEABgEAAwMAAAAAAAAAAAAAAAAAAAABAAAAAAABAAAAAAABAAAAAwMBAAAABAIABAIABAIAAAAABQIABQIABQIAAAAABw"
            + "IAAAAAAAAABAIABAIABAIAAAAABQIABQIABQIAAAABAAAADAIBAAAABAIABAIABAIBAAAABQIABQIABQIAAAAACAIAAAAAAAABAAAAAAABAAAA"
            + "AAABAAAAAAAAAAAAAAABAAAAEgEBAAAADgIAAAAADQAAAAAADwMAAAAACgIDAAAACQE";
    private static final String LAST = "1223-sim-tttgaps-last";
    /**
     * Mod branch ttt-leave-1226: the board as Hypixel answers him, the button gone at once and the mark on its frame 6 ticks
     * later, the first click lost. The warp to the gap room goes once the button is gone, before the mark shows; a button
     * still there is clicked again and nothing is left before that.
     */
    private static final String CLICK = "1226-sim-tttgaps-click";
    /** Mod branch ttt-leave-1226: Solo 300 with the secret chest air until he is near it; the sweep goes back and opens it. */
    private static final String CHESTFAR = "1226-sim-ttt-chestfar";
    /** {@link #FIXED_FLOOR} with New Trap where the Entrance was, so Bridges is next to Tic Tac Toe and New Trap and Crypt are next
     * to Bridges, every door between them a real doorway. (No floor of the sim can hold Layers, an L of three tiles.) */
    private static final String LAST_FLOOR = "MC2:CxYLVGljIFRhYyBUb2UIRW50cmFuY2UFTW9zc3kGTXVzZXVtBUZsYWdzB0J1dHRvbnMGUml0dWFsBUZhaXJ5BlRlbXBsZQVCbG9vZA1UZWxl"
            + "cG9ydCBNYXplBFF1aXoITmV3IFRyYXALUHJpc29uIENlbGwMU21hbGwgU3RhaXJzBUNyeXB0B0JyaWRnZXMEQ2FnZQRMb2dzCEFuZGVzaXRlBkxl"
            + "YXZlcwlUb21ic3RvbmUAAwMAAAAADQEBAAAAEQEBAAAAEAAAEAAAEAABAAAAFAMAAwMAAAAAAAAAAAAAEQEAAAAAAAAAAAABAAAAAAAAAAAAAwME"
            + "AAAAAgIAAAAAEQEAAAAAFgIAAAAABgEABgEABgEAAwMAAAAAAAAAAAABAAAAAAABAAAAAAAABgEABgEABgEAAwMBAAAACwMAAAAAAQIAAAAAFQMA"
            + "AAAABgEABgEABgEAAwMAAAAAAAAAAAAAAAAAAAABAAAAAAABAAAAAAABAAAAAwMBAAAABAIABAIABAIAAAAABQIABQIABQIAAAAABwIAAAAAAAAA"
            + "BAIABAIABAIAAAAABQIABQIABQIAAAABAAAADAIBAAAABAIABAIABAIBAAAABQIABQIABQIAAAAACAIAAAAAAAABAAAAAAABAAAAAAABAAAAAAAA"
            + "AAAAAAABAAAAEgEBAAAADgIAAAAAEwAAAAAADwMAAAAACgIDAAAACQE";
    /** What is left on it besides the board: the chest rule's two rooms and the trap. */
    private static final List<String> LAST_ROOMS = List.of("Bridges", "Crypt", "New Trap");
    /** The switch has to save at least this many ticks over the whole of it (three waits of about 58, less three trips back). */
    private static final int LAST_SAVES = 40;
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZ_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String CHEST_RULE = "com.killer560.hub.autoclear.ChestClearRule";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final Pattern MEANWHILE = Pattern.compile(
            "Tic Tac Toe gap: (-?\\d+) tick\\(s\\) to the computer's reply - (.+?) meanwhile \\(visit ~(\\d+), back ~(\\d+), spares ~(\\d+)");
    /** A gap room is done: back to the board, or (group 2) on to the plan's next room first. */
    private static final Pattern GAP_DONE = Pattern.compile("Tic Tac Toe gap: (.+?) done - (?:back to the board|(.+?) before the board)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : new String[]{ON, OFF, CHEST, LAST, CLICK, CHESTFAR}) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            if (name.equals(CLICK)) {
                click(ctx);
            } else if (name.equals(CHESTFAR)) {
                chestFar(ctx);
            } else if (name.equals(LAST)) {
                last(ctx);
            } else {
                one(ctx, name, name.equals(ON));
            }
        }
    }

    private static void one(ClientGameTestContext ctx, String name, boolean gaps) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        Report.caseStarted(name);
        String before = System.getProperty("testkit.mobfloorCode", "");
        try {
            if (before.isBlank() && !Boolean.getBoolean("testkit.tttgapsRandom")) {
                System.setProperty("testkit.mobfloorCode", FIXED_FLOOR);
            } else if (before.isBlank()) {
                String code = null;
                for (int i = 0; i < 12 && code == null; i++) {
                    final int n = i;
                    code = ctx.computeOnClient(mc -> planFloor(name, n));
                }
                if (code == null) {
                    failures.add("no F7 with Tic Tac Toe could be planned");
                    return;
                }
                println(name, "floor code " + code);
                System.setProperty("testkit.mobfloorCode", code);
            }
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, facts);
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            body(ctx, name, gaps, failures);
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
                try {
                    Object auto = ModUnderTest.config(PUZ_CONFIG);
                    ModUnderTest.set(auto, "setAutoTicTacToeEnabled", false);
                    ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                    Object as = ModUnderTest.config(AS_CONFIG);
                    ModUnderTest.set(as, "setLeaveTicTacToe", false);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer()));
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (String f : failures) {
                println(name, "FAIL: " + f);
            }
            println(name, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    /** Client thread: Auto Tic Tac Toe as the only puzzle auto, the Autopilot Solo with its gaps {@code gaps}, Auto Clear on. */
    private static void configure(String name, boolean gaps) {
        Object auto = ModUnderTest.config(PUZ_CONFIG);
        for (String s : new String[]{"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled",
                "setAutoBeamsEnabled", "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoBoulderEnabled",
                "setAutoTeleportMazeEnabled", "setAutoIceFillEnabled"}) {
            ModUnderTest.set(auto, s, false);
        }
        ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
        ModUnderTest.set(auto, "setEtherwarpReposition", true);
        ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
        ModUnderTest.set(auto, "setAutoTicTacToeEnabled", true);
        ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", name.equals(CHEST));
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.TicTacToeSolverConfig"), "setEnabled", true);
        Object as = ModUnderTest.config(AS_CONFIG);
        Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
        ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
        ModUnderTest.set(as, "setBloodFirst", false);
        ModUnderTest.set(as, "setDoPuzzles", true);
        ModUnderTest.set(as, "setQuizFirst", false);
        ModUnderTest.set(as, "setIceFillFirst", false);
        ModUnderTest.set(as, "setChatFeedback", true);
        ModUnderTest.set(as, "setLeaveRoomsEarly", true);   // 1225-sim-autocrypt-prince-gap leaves it off
        ModUnderTest.set(as, "setLeaveTicTacToe", gaps);
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
    }

    private static void body(ClientGameTestContext ctx, String name, boolean gaps, List<String> failures) {
        ctx.runOnClient(mc -> configure(name, gaps));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
        ctx.waitTicks(25);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Dungeons Autopilot refused to start");
            return;
        }
        List<String> log = new ArrayList<>();
        int ticks = 0;
        int tttStart = -1;
        int tttDone = -1;
        int heldInGap = 0;   // 5-tick samples of Auto Clear waiting on Auto Tic Tac Toe's grace in a gap room (acwait-1203)
        for (; ticks < 12 * 1200; ticks += 5) {
            ctx.waitTicks(5);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add("the world went away");
                return;
            }
            if (ticks % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            long upTo = LogTap.mark();
            log.addAll(LogTap.between(mark, upTo));
            mark = upTo;
            if (ctx.computeOnClient(mc -> gapHeld())) {
                heldInGap++;
            }
            if (tttStart < 0 && log.stream().anyMatch(l -> l.contains("pick PUZZLE Tic Tac Toe"))) {
                tttStart = ticks;
            }
            if (tttDone < 0 && (tttWon(ctx) || log.stream().anyMatch(l -> l.contains("TicTacToe: game over")))) {
                tttDone = ticks;
            }
            if (tttDone >= 0 && (!name.equals(CHEST) || ticks - tttDone > 1200
                    || log.stream().anyMatch(l -> l.contains("clicked the secret chest") || l.contains("no clickable shape")))) {
                break;
            }
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true}));
        log.addAll(LogTap.since(mark));
        println(name, "Tic Tac Toe first picked at tick " + tttStart + ", done at " + tttDone + " (run tick " + ticks + ")");
        if (tttDone < 0) {
            failures.add("Tic Tac Toe was never done (first picked at tick " + tttStart + ")");
        }
        List<String> weighs = new ArrayList<>();
        for (String l : log) {
            if (l.contains("Tic Tac Toe gap:") || l.contains("left mid-way") || l.contains("TicTacToe: game over")
                    || l.contains("pick PUZZLE Tic Tac Toe")) {
                println(name, "  " + strip(l));
            }
            if (l.contains("Tic Tac Toe gap:") && l.contains("computer's reply")) {
                weighs.add(l);
            }
        }
        if (name.equals(CHEST)) {
            chestCheck(ctx, name, log, failures);
            return;
        }
        if (!gaps) {
            log.stream().filter(l -> l.contains("Tic Tac Toe gap:")).findFirst()
                    .ifPresent(l -> failures.add("a gap with the switch off: " + strip(l)));
            return;
        }
        if (weighs.isEmpty()) {
            failures.add("no reply wait was ever weighed (the gap code never ran)");
        }
        int left = 0;
        boolean pausedAny = false;
        int nearNone = 0;
        Map<String, Integer> openGaps = new HashMap<>();
        for (int i = 0; i < log.size(); i++) {
            String l = log.get(i);
            Matcher m = MEANWHILE.matcher(l);
            if (l.contains("Tic Tac Toe gap:") && l.contains("no room near enough")) {
                nearNone++;
            }
            if (!m.find()) {
                continue;
            }
            left++;
            String room = m.group(2);
            // The Autopilot's plan may spend a wait on a room whose whole clear is under 10 ticks (spares == visit, all of
            // it fits); under 10 ticks of a bigger room is a trip that barely does anything.
            int spare = Integer.parseInt(m.group(5));
            if (spare <= 0 || spare < 10 && spare < Integer.parseInt(m.group(3))) {
                failures.add("a gap sparing under 10 ticks: " + strip(l));
            }
            pausedAny |= gapWorked("", room, i, !l.contains("tick(s); ") || l.contains("tick(s); clear"), log, failures);
            openGaps.merge(room, 1, Integer::sum);
        }
        println(name, "reply waits weighed " + weighs.size() + ": " + left + " left for a room " + openGaps + ", "
                + nearNone + " stayed (no room near enough)");
        if (left > 0 && !pausedAny) {
            failures.add("the Autopilot never noted Tic Tac Toe as left mid-way (its time would be learned short)");
        }
        if (left == 0) {
            failures.add("no gap left the board for a room in " + weighs.size() + " reply wait(s)");
        }
        println(name, "Auto Clear held by Auto Tic Tac Toe's grace in a gap room: " + heldInGap + " sample(s) of 5 ticks");
        if (left > 0 && heldInGap > 1) {
            failures.add("Auto Clear stood " + heldInGap + " sample(s) of 5 ticks waiting on Auto Tic Tac Toe's 40-tick grace"
                    + " in a gap room (max 1; it left the board on purpose, acwait-1203)");
        }
    }

    private static void last(ClientGameTestContext ctx) {
        boolean routesBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "isEnabled",
                new Class<?>[0], new Object[0]));
        Object modeBefore = ctx.computeOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "getMode",
                new Class<?>[0], new Object[0]));
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, LAST);
        if (renderBefore == null) {
            return;
        }
        Report.caseStarted(LAST);
        List<String> failures = new ArrayList<>();
        SimAutoSecretTests.writeRoutes(ctx, Map.of());   // a New Trap route an earlier case saved goes before Auto Trap's own
        // The random spread of New Trap's pearl drops him into its pit about one run in nine (1121-sim-trap-routes).
        dev.testkit.harness.PearlSpread.set(true);
        try {
            int on = lastRun(ctx, true, failures);
            int off = lastRun(ctx, false, failures);
            if (on >= 0 && off - on < LAST_SAVES) {
                // First in a client, the first run also builds the floor's path graphs and has no kill time learned yet (624 ticks
                // against 559 after other cases): the switch is judged by a run as warm as the one without it.
                println(LAST, "the first run took " + on + " tick(s), against " + off + " without: once more, warm");
                on = lastRun(ctx, true, failures);
            }
            println(LAST, "Tic Tac Toe, " + String.join(", ", LAST_ROOMS) + " all done after " + on + " tick(s) with the gaps, " + off
                    + " without: " + (off - on) + " saved");
            if (on >= 0 && off >= 0 && off - on < LAST_SAVES) {
                failures.add("the gaps saved " + (off - on) + " tick(s) over the whole of it, under " + LAST_SAVES);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", routesBefore);
                ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{modeBefore.getClass()},
                        new Object[]{modeBefore});
            });
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
            for (String f : failures) {
                println(LAST, "FAIL: " + f);
            }
            println(LAST, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            Report.caseFinished(LAST, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(LAST);
        }
    }

    // ---- leaving on the click (ttt-leave-1226) ------------------------------------------------------------------------

    private static final int MARK_DELAY = 6;

    /** One square he clicked: client ticks (and the server's, for the delayed mark). */
    private static final class Click {
        net.minecraft.core.BlockPos cell;
        net.minecraft.core.BlockPos wall;
        net.minecraft.world.level.block.state.BlockState button;
        net.minecraft.world.level.block.state.BlockState before;
        net.minecraft.world.level.block.state.BlockState painted;
        int index;
        int tick;
        int gone = -1;
        int marked = -1;
        int warp = -1;
        int age = -1;
        boolean lost;
    }

    private static final List<Click> CLICKS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile boolean watching;
    private static volatile int clientTick;
    private static boolean hooked;

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            clientTick++;
            if (!watching || mc.level == null) {
                return;
            }
            for (Click c : CLICKS) {
                if (c.gone < 0 && mc.level.getBlockState(c.cell).isAir()) {
                    c.gone = clientTick;
                }
                if (c.marked < 0 && !mc.level.getBlockState(c.wall).equals(c.before)) {
                    c.marked = clientTick;
                }
            }
        });
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.core.BlockPos pos = hit.getBlockPos();
            if (watching && level.isClientSide() && player == mc.player && (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle", "isCell",
                    new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{pos})
                    && level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.ButtonBlock) {
                int[] cr = (int[]) ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel", "currentRoomClayAndRotation");
                Class<?>[] types = {net.minecraft.core.BlockPos.class, int[].class};
                net.minecraft.core.BlockPos rel = (net.minecraft.core.BlockPos) ModUnderTest.staticCall(
                        "com.killer560.hub.puzzlesolvers.PuzzleCoords", "relative", types, new Object[]{pos, cr});
                Click c = new Click();
                c.cell = pos.immutable();
                c.wall = (net.minecraft.core.BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords",
                        "real", new Class<?>[]{int.class, int.class, int.class, int[].class},
                        new Object[]{7, rel.getY(), rel.getZ(), cr});
                c.index = (72 - rel.getY()) * 3 + 17 - rel.getZ();
                c.button = level.getBlockState(pos);
                c.before = level.getBlockState(c.wall);
                c.tick = clientTick;
                c.lost = CLICKS.isEmpty();
                CLICKS.add(c);
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (!watching) {
                return;
            }
            var level = server.overworld();
            for (Click c : CLICKS) {
                if (c.painted == null) {
                    var now = level.getBlockState(c.wall);
                    if (now.equals(c.before)) {
                        continue;   // the sim has not painted it yet
                    }
                    c.painted = now;
                    c.age = 0;
                    if (c.lost) {
                        unplay(c.index);
                        level.setBlockAndUpdate(c.cell, c.button);
                        level.setBlockAndUpdate(c.wall, c.before);
                        continue;
                    }
                }
                if (!c.lost && c.age <= MARK_DELAY) {
                    level.setBlockAndUpdate(c.wall, c.age < MARK_DELAY ? c.before : c.painted);
                    c.age++;
                }
            }
        });
    }

    /** The sim forgets the click: its square is empty again and no reply is due. */
    private static void unplay(int index) {
        try {
            Class<?> sim = Class.forName("com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle");
            java.lang.reflect.Field board = sim.getDeclaredField("board");
            board.setAccessible(true);
            ((char[]) board.get(null))[index] = '\0';
            java.lang.reflect.Field reply = sim.getDeclaredField("pendingReply");
            reply.setAccessible(true);
            reply.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void click(ClientGameTestContext ctx) {
        boolean routesBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "isEnabled",
                new Class<?>[0], new Object[0]));
        Object modeBefore = ctx.computeOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "getMode",
                new Class<?>[0], new Object[0]));
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, CLICK);
        if (renderBefore == null) {
            return;
        }
        Report.caseStarted(CLICK);
        List<String> failures = new ArrayList<>();
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
        dev.testkit.harness.PearlSpread.set(true);
        hook();
        // Timed from the click: a cold trip-cache task on the planner thread would sit in front of the gap's search.
        tripCache(ctx, false);
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> tap = dev.testkit.harness.PacketTrace.tap;
        String facts = "";
        try {
            CLICKS.clear();
            ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = p -> {
                if (tap != null) {
                    tap.accept(p);
                }
                if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket && !CLICKS.isEmpty()) {
                    Click last = CLICKS.get(CLICKS.size() - 1);
                    if (last.warp < 0) {
                        last.warp = clientTick;
                    }
                }
            });
            watching = true;
            lastRun(ctx, true, failures);
            watching = false;
            StringBuilder per = new StringBuilder();
            int gaps = 0;
            for (Click c : CLICKS) {
                per.append(" [square ").append(c.index).append(c.lost ? " lost" : "").append(": button gone +")
                        .append(c.gone < 0 ? -1 : c.gone - c.tick).append(", mark +").append(c.marked < 0 ? -1 : c.marked - c.tick)
                        .append(", warp +").append(c.warp < 0 ? -1 : c.warp - c.tick).append(']');
            }
            facts = "clicks:" + per;
            println(CLICK, facts);
            if (CLICKS.size() < 3) {
                failures.add("only " + CLICKS.size() + " click(s): " + facts);
            } else {
                Click lost = CLICKS.get(0);
                if (CLICKS.get(1).index != lost.index) {
                    failures.add("the lost click's square was not clicked again: " + facts);
                }
                if (lost.warp >= 0) {
                    failures.add("he warped on a click the server never took: " + facts);
                }
                // The last square ends the game: the run leaves on that click, which is no gap.
                for (Click c : CLICKS.subList(1, CLICKS.size() - 1)) {
                    if (c.warp < 0 || c.warp - c.tick > 40) {
                        continue;   // no gap for this square (his last one, or nothing near)
                    }
                    gaps++;
                    if (c.gone < 0 || c.warp < c.gone) {
                        failures.add("square " + c.index + ": warped before its button was gone");
                    }
                    if (c.marked < 0 || c.warp > c.marked) {
                        failures.add("square " + c.index + ": warped " + (c.warp - c.tick) + " tick(s) after the click, only after"
                                + " the mark showed at +" + (c.marked - c.tick));
                    }
                }
                if (gaps < 2) {
                    failures.add("only " + gaps + " square(s) left the board: " + facts);
                }
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            watching = false;
            tripCache(ctx, true);
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = tap;
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", routesBefore);
                ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{modeBefore.getClass()},
                        new Object[]{modeBefore});
            });
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
            for (String f : failures) {
                println(CLICK, "FAIL: " + f);
            }
            println(CLICK, failures.isEmpty() ? "PASS " + facts : "FAIL (" + failures.size() + ")");
            Report.caseFinished(CLICK, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                    failures.isEmpty() ? facts : String.join("; ", failures), List.of(), List.of());
            SuiteVerdict.finished(CLICK);
        }
    }

    private static void tripCache(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Class.forName("com.killer560.hub.livemap.autoclear.TripCache").getField("testDisabled").setBoolean(null, !on);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ---- the chest that is air from far away (ttt-leave-1226) --------------------------------------------------------

    private static void chestFar(ClientGameTestContext ctx) {
        Object modeBefore = ctx.computeOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "getMode",
                new Class<?>[0], new Object[0]));
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, CHESTFAR);
        if (renderBefore == null) {
            return;
        }
        Report.caseStarted(CHESTFAR);
        List<String> failures = new ArrayList<>();
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
        String before = System.getProperty("testkit.mobfloorCode");
        System.setProperty("testkit.mobfloorCode", LAST_FLOOR);
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        String facts = "";
        try {
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "DUNGEONBREAKER", "SUPERBOOM_TNT", "ENDER_PEARL");
            for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
                if (r.mob()) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                            new Class<?>[]{String.class}, new Object[]{r.name()}));
                }
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                    new Object[]{"test", (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal") - 2}));
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{"New Trap"});
                ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                        new Object[]{"New Trap", 1});
            });
            String in = null;
            for (int[] d : new int[][]{{0, 0}, {-9, -9}, {9, -9}, {-9, 9}, {9, 9}}) {
                if (!"Tic Tac Toe".equals(in)) {
                    SimTrapRoutes1121Tests.standOnTile(ctx, 2, 2, d[0], d[1]);
                    in = SimTrapRoutes1121Tests.liveRoomName(ctx);
                }
            }
            if (!"Tic Tac Toe".equals(in)) {
                failures.add("he stands in " + in + ", not in Tic Tac Toe");
                return;
            }
            ctx.waitTicks(20);
            SimTttLever1225Tests.Secret chest = SimTttLever1225Tests.build(ctx, false);
            ctx.waitTicks(20);
            if (chest.shown) {
                failures.add("the chest showed before the run began: nothing tested");
                return;
            }
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
            long mark = LogTap.mark();
            boolean started = ctx.computeOnClient(mc -> {
                configure(CHESTFAR, false);
                Object c = ModUnderTest.config(cheat);
                ModUnderTest.set(c, "setSecretAuraEnabled", true);
                ModUnderTest.set(c, "setAuraChests", true);
                ModUnderTest.call(c, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
                Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
                ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
                ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys", "onChat", new Class<?>[]{String.class},
                        new Object[]{"Tester has obtained Blood Key!"});
                return Boolean.TRUE.equals(ModUnderTest.staticCall(AS, "startAutopilot"));
            });
            if (!started) {
                failures.add("Dungeons Autopilot refused to start");
                return;
            }
            int t = 0;
            for (; t < 3600 && chest.opens == 0; t++) {
                ctx.waitTicks(1);
                ctx.computeOnClient(mc -> SimApFix1123Tests.force305());
                if (t > 40 && t % 20 == 0 && !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                    break;
                }
            }
            List<String> log = LogTap.since(mark);
            for (String l : log) {
                if (l.contains("sweep") || l.contains("Tic Tac Toe") && l.contains("[AutoSecret]") || l.contains("game over")
                        || l.contains("| pick ")) {
                    println(CHESTFAR, strip(l));
                }
            }
            boolean solved = log.stream().anyMatch(l -> l.contains("TicTacToe: game over") || l.contains("[TicTacToeSolver] game over"));   // the auto says nothing once it left on its last click
            boolean swept = log.stream().anyMatch(l -> l.contains("sweep: Tic Tac Toe still has the secret"));
            facts = "game solved " + solved + ", sweep went for the chest " + swept + ", chest sent " + chest.shown + ", opened "
                    + chest.opens + " time(s) after " + t + " tick(s)";
            println(CHESTFAR, facts);
            if (!solved) {
                failures.add("Tic Tac Toe was never done");
            }
            if (chest.opens == 0) {
                failures.add("the sweep never went back for the secret chest: " + facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimTttLever1225Tests.secret = null;
            if (before == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                Object auto = ModUnderTest.config(PUZ_CONFIG);
                ModUnderTest.set(auto, "setAutoTicTacToeEnabled", false);
                ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                ModUnderTest.set(ModUnderTest.config(cheat), "setSecretAuraEnabled", false);
                ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{modeBefore.getClass()},
                        new Object[]{modeBefore});
            });
            SimMobFloorTests.leave(ctx);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
            for (String f : failures) {
                println(CHESTFAR, "FAIL: " + f);
            }
            println(CHESTFAR, failures.isEmpty() ? "PASS " + facts : "FAIL (" + failures.size() + ")");
            Report.caseFinished(CHESTFAR, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                    failures.isEmpty() ? facts : String.join("; ", failures), List.of(), List.of());
            SuiteVerdict.finished(CHESTFAR);
        }
    }

    /** One run on a fresh {@link #LAST_FLOOR}; the ticks until the board and the three rooms are done, or -1. */
    private static int lastRun(ClientGameTestContext ctx, boolean gaps, List<String> failures) {
        String tag = gaps ? "gaps on: " : "gaps off: ";
        String before = System.getProperty("testkit.mobfloorCode");
        System.setProperty("testkit.mobfloorCode", LAST_FLOOR);
        try {
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add(tag + "the floor did not load: " + problems);
                return -1;
            }
            return lastBody(ctx, gaps, tag, failures);
        } finally {
            if (before == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                Object auto = ModUnderTest.config(PUZ_CONFIG);
                ModUnderTest.set(auto, "setAutoTicTacToeEnabled", false);
                ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setLeaveTicTacToe", false);
            });
            SimMobFloorTests.leave(ctx);
        }
    }

    private static int lastBody(ClientGameTestContext ctx, boolean gaps, String tag, List<String> failures) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "DUNGEONBREAKER", "SUPERBOOM_TNT", "ENDER_PEARL");
        Map<String, net.minecraft.world.phys.Vec3> at = new HashMap<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            at.put(r.name(), new net.minecraft.world.phys.Vec3(r.x(), 70, r.z()));
            if (r.mob() && !LAST_ROOMS.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        if (!at.keySet().containsAll(LAST_ROOMS)) {
            failures.add(tag + "the map shows no " + LAST_ROOMS + ", only " + at.keySet());
            return -1;
        }
        // Every secret found: what is left is the board, the rooms and the trap, as in the last minute of his run.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                new Object[]{"test", ModUnderTest.staticCall(SIM_SCORE, "secretsTotal")}));
        String in = null;
        for (int[] d : new int[][]{{0, 0}, {-9, -9}, {9, -9}, {-9, 9}, {9, 9}}) {
            if (!"Tic Tac Toe".equals(in)) {
                SimTrapRoutes1121Tests.standOnTile(ctx, 2, 2, d[0], d[1]);
                in = SimTrapRoutes1121Tests.liveRoomName(ctx);
            }
        }
        if (!"Tic Tac Toe".equals(in)) {
            failures.add(tag + "he stands in " + in + ", not in Tic Tac Toe");
            return -1;
        }
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        boolean started = ctx.computeOnClient(mc -> {
            configure(LAST, gaps);
            Object stc = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SECRET_THEN_CLEAR");
            ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{stc.getClass()}, new Object[]{stc});
            if (!Boolean.TRUE.equals(ModUnderTest.staticCall(AS, "startAutopilot"))) {
                return false;
            }
            for (String room : new String[]{"Bridges", "Crypt"}) {
                ModUnderTest.staticCall(CHEST_RULE, "noteChest", new Class<?>[]{net.minecraft.world.phys.Vec3.class, String.class},
                        new Object[]{at.get(room), "test chest"});
                ageChest(room, room.equals("Crypt"));
            }
            return true;
        });
        if (!started) {
            failures.add(tag + "Dungeons Autopilot refused to start");
            return -1;
        }
        List<String> log = new ArrayList<>();
        Map<String, Integer> done = new java.util.LinkedHashMap<>();
        int node6 = -1;
        int lastMove = -1;
        boolean trapOn = false;
        boolean secret = false;
        int t = 0;
        for (; t < 6000 && done.size() < LAST_ROOMS.size() + 1; t++) {
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add(tag + "the world went away");
                return -1;
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(mark, upTo)) {
                log.add(l);
                if (l.contains("TicTacToe: clicked BlockPos")) {
                    lastMove = t;
                }
                for (String room : LAST_ROOMS) {
                    if (l.contains("[AutoClear] done: " + room + " cleared") || trapOut(l) && room.equals("New Trap")) {
                        done.putIfAbsent(room, t);
                    }
                }
                trapOn |= l.contains("route New Trap started");
                if (trapOn && node6 < 0 && l.contains("Node #6 ") && l.contains(" begins: player (")) {
                    node6 = t;
                }
            }
            mark = upTo;
            // Done as of his last move, by any jar: some leave with it, some wait for the board; the computer's last square follows.
            if (lastMove >= 0 && tttWon(ctx)) {
                done.putIfAbsent("Tic Tac Toe", lastMove);
            }
            // New Trap's node #6 awaits a secret and the sim's trap has none: count one by AwaitEvents' own click path.
            if (node6 >= 0 && !secret && t >= node6 + 20) {
                secret = true;
                ctx.runOnClient(mc -> {
                    net.minecraft.core.BlockPos lever = mc.player.blockPosition().above(4);
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState(), 3);
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.AwaitEvents", "onLocalBlockClick",
                            new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{lever});
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                });
            }
            // With nothing left to do the Autopilot stops on his last move, about 60 ticks before the computer's last square.
            if (t % 20 == 19 && !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))
                    && (lastMove < 0 || t - lastMove > 100)) {
                break;
            }
        }
        for (String l : log) {
            if (l.contains("Tic Tac Toe gap:") || l.contains("chest rule: ") || l.contains("[Autopilot] ") && l.contains("| pick ")
                    || l.contains("[AutoSecret] route New Trap") || l.contains("[AutoClear] done:") || l.contains("game over")) {
                println(LAST, tag + strip(l));
            }
        }
        println(LAST, tag + "done at tick " + done + ", ended at " + t);
        for (String room : LAST_ROOMS) {
            if (!done.containsKey(room)) {
                failures.add(tag + room + " was never done");
            }
            if (gaps) {
                gapDid(tag, room, log, failures);
            }
        }
        if (!done.containsKey("Tic Tac Toe")) {
            failures.add(tag + "Tic Tac Toe was never done");
        }
        if (!gaps && log.stream().anyMatch(l -> l.contains("Tic Tac Toe gap:"))) {
            failures.add(tag + "a gap with the switch off");
        }
        if (log.stream().noneMatch(l -> l.contains("chest rule: Bridges does not count as cleared"))) {
            failures.add(tag + "the chest rule counted Bridges as cleared with its starred mobs alive");
        }
        return done.size() == LAST_ROOMS.size() + 1 ? java.util.Collections.max(done.values()) + 1 : -1;
    }

    /** Auto Secret's line as New Trap's route ends at the way out: "ended" or "finished", by the jar. */
    private static boolean trapOut(String l) {
        return l.contains("route New Trap ") && l.contains(": left the trap room");
    }

    /**
     * The gap that goes to {@code room} at line {@code i}, room by room until it is back at the board: the plan may do another room on the
     * way. Each did its work (the clear, or the trap's route to its end) before the next. {@code work}: whether the first has any.
     * True when the Autopilot noted the board as left mid-way in it.
     */
    private static boolean gapWorked(String tag, String room, int i, boolean work, List<String> log, List<String> failures) {
        String at = room;
        boolean needs = work;
        boolean did = false;
        boolean paused = false;
        for (int j = i + 1; j < log.size(); j++) {
            String n = log.get(j);
            paused |= n.contains("left mid-way: PUZZLE Tic Tac Toe");
            needs |= n.contains("Tic Tac Toe gap: clear " + at + " (");
            did |= at.equals("New Trap") ? trapOut(n) : n.contains("[AutoClear] done: " + at + " cleared");
            Matcher e = GAP_DONE.matcher(n);
            if (!e.find() || !e.group(1).equals(at)) {
                continue;
            }
            if (needs && !did) {
                failures.add(tag + "the gap for " + at + " ended without its work done");
            }
            if (e.group(2) == null) {
                return paused;
            }
            at = e.group(2);
            needs = false;
            did = false;
        }
        failures.add(tag + "the gap for " + at + " never came back to the board");
        return paused;
    }

    /** A gap went to {@code room}, from the board or as the plan's next room before it, and did its work ({@link #gapWorked}). */
    private static void gapDid(String tag, String room, List<String> log, List<String> failures) {
        for (int i = 0; i < log.size(); i++) {
            Matcher m = MEANWHILE.matcher(log.get(i));
            Matcher e = GAP_DONE.matcher(log.get(i));
            if (m.find() && m.group(2).equals(room) || e.find() && room.equals(e.group(2))) {
                gapWorked(tag, room, i, true, log, failures);
                return;
            }
        }
        failures.add(tag + "no wait of Tic Tac Toe was spent on " + room);
    }

    /** Client thread: {@code room}'s chest was 3.5 s ago; {@code held}: the rule already counts the room as cleared. */
    private static void ageChest(String room, boolean held) {
        try {
            java.lang.reflect.Field rooms = Class.forName(CHEST_RULE).getDeclaredField("rooms");
            rooms.setAccessible(true);
            Object e = ((Map<?, ?>) rooms.get(null)).get(room);
            if (e == null) {
                throw new IllegalStateException("the chest rule started no clock for " + room);
            }
            java.lang.reflect.Field tick = e.getClass().getDeclaredField("tick");
            tick.setAccessible(true);
            tick.setLong(e, (Long) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "clientTick") - 70);
            if (held) {
                java.lang.reflect.Field state = e.getClass().getDeclaredField("state");
                state.setAccessible(true);
                for (Object s : state.getType().getEnumConstants()) {
                    if (s.toString().equals("CLEARED")) {
                        state.set(e, s);
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A Tic Tac Toe gap is open and Auto Clear's status says it waits for Auto Tic Tac Toe. */
    private static boolean gapHeld() {
        try {
            java.lang.reflect.Field f = Class.forName(AS).getDeclaredField("tttGapRoom");
            f.setAccessible(true);
            return f.get(null) != null && String.valueOf(ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature",
                    "status")).contains("Tic Tac Toe is working");
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** The "secret chest at x, y, z" Auto Tic Tac Toe went for is a chest block on the server, and it clicked it. */
    private static void chestCheck(ClientGameTestContext ctx, String name, List<String> log, List<String> failures) {
        Matcher m = Pattern.compile("TicTacToe: secret chest at (-?\\d+), (-?\\d+), (-?\\d+)").matcher("");
        int[] at = null;
        for (String l : log) {
            if (m.reset(l).find()) {
                at = new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
            }
        }
        if (at == null) {
            failures.add("Auto Tic Tac Toe never named its secret chest (no \"secret chest at\" line)");
            return;
        }
        var server = ctx.computeOnClient(mc -> mc.getSingleplayerServer());
        var pos = new net.minecraft.core.BlockPos(at[0], at[1], at[2]);
        String[] id = new String[1];
        var done = server.submit(() -> id[0] = net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(server.overworld().getBlockState(pos).getBlock()).getPath());
        ctx.waitFor(mc -> done.isDone(), 1200);
        // What his client holds there too: Auto Tic Tac Toe aims by the client's block (a stale cached chunk once held the previous floor's stone bricks).
        String seen = ctx.computeOnClient(mc -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(mc.level.getBlockState(pos).getBlock()).getPath());
        boolean clicked = log.stream().anyMatch(l -> l.contains("clicked the secret chest"));
        println(name, "secret chest spot " + pos.toShortString() + " is " + id[0] + " (client: " + seen + "), clicked " + clicked);
        if (!"chest".equals(id[0])) {
            failures.add("the secret chest spot " + pos.toShortString() + " holds " + id[0] + ", not a chest");
        }
        if (!"chest".equals(seen)) {
            failures.add("the client sees " + seen + " at the secret chest spot " + pos.toShortString() + ", not a chest");
        }
        if (!clicked) {
            failures.add("Auto Tic Tac Toe never clicked its secret chest");
        }
    }

    /** An F7 with Tic Tac Toe pinned; its code, or null when the pin was dropped. Client thread. */
    private static String planFloor(String name, int attempt) {
        int[] cells = {14, 8, 20, 15, 9, 21};
        Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Map<Integer, String> pins = new HashMap<>();
        pins.put(cells[attempt % cells.length], "Tic Tac Toe");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                Map.class}, new Object[]{floor, 3, 6, pins});
        if (planned == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        println(name, "planned an F7 (Tic Tac Toe at " + cells[attempt % cells.length] + "), pins kept: " + kept);
        if (kept == null || kept.isEmpty()) {
            return null;
        }
        return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }

    /** The sim's own word: sent with the last click, he can be gone before the auto logs "game over". */
    private static boolean tttWon(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle", "isComplete"));
    }

    private static String strip(String l) {
        String s = l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[AutoClear\\])", "$1");
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
