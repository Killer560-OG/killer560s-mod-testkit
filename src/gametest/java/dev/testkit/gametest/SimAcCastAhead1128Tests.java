package dev.testkit.gametest;

import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mod ac-cast-ahead-1128 (killer560's 11-27 11:18 PM run, ledger item 4: about 99 ticks stood after the last warp of 37
 * Auto Clear trips, 2 to 3 each, waiting for the landing's answer before the Wither Impact in place). The cast now goes
 * out on the trip's predicted last landing the tick after the last warp. The fixed sim F7 and Hyperion loadout of
 * 1124-sim-ac-presneak; a probe reads, at the END of every tick, the tick the last hop went out
 * ({@code ClearExecutor.hopSendTicks}) and Auto Clear's last use ({@code AutoClearFeature.lastPressTick}).
 * <ul>
 *   <li><b>1128-sim-ac-castahead</b>: every trip whose first use after its last warp came within 10 ticks is a gap. Asserts
 *       the floor cleared, at least {@link #MIN_AHEAD} casts went ahead of their landing ({@code castsAhead}, a use on the
 *       wire per cast: {@code ClearExecutor.usesAhead}) and at least {@link #MIN_ONE_TICK_PCT}% of the gaps are one tick.
 *       Prints the gap histogram and the room ticks for comparing with an origin jar (no counter there, gaps of 2 or more ticks: FAIL).</li>
 *   <li><b>1128-sim-ac-castahead-blocked</b>: the predicted landing is made wrong. On the server thread, as the LAST warp
 *       of a mob trip arrives (before the sim resolves it), a stone block is put in the warp's line 3 blocks short of
 *       where it would land - after the client cast. The warp lands on the stone (or nowhere), the cast sent ahead goes
 *       off where the server has him, and the trip must be planned again from there: at most one correction a trial (no
 *       rubber-band loop), a cast ahead on at least one wrong landing, and the floor still cleared.</li>
 *   <li><b>1228-sim-ac-goonahead</b> (mod roomclear-perfect-1228): after a cast ahead that is trusted to kill its mobs the
 *       next trip in the room starts from that landing, before its answer (the server's packets come 100 ms late). Asserts the floor cleared with no correction, at
 *       least {@link #MIN_TRIPS_AHEAD} such trips ({@code tripsAhead}) and as many warps on the tick after a cast ahead. Prints
 *       the gaps from cast to next warp and the room ticks (origin has no such trip and no one-tick gap: FAIL).</li>
 *   <li><b>1228-sim-ac-castahead-afterclick</b> (mod roomkill-worst-1228): in the tick of each mob trip's last warp the mod
 *       is told of a block click that is still waiting for its second half (a secret or a door clicked on the way; a packet
 *       of it is not sent, so the sim has no click stored). A use in the air goes off with one stored (655 of 655 warps and
 *       27 of 30 casts in his 12-27 and 12-28 recordings). Asserts at least {@link #MIN_AHEAD_CLICKED} casts ahead on the
 *       tick after such a click, no correction, the floor cleared (origin sends none: FAIL).</li>
 * </ul>
 * All give their own PASS row on a legit jar (Auto Clear refuses to start there).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcCastAhead1128Tests implements FabricClientGameTest {

    private static final String SPEED = "1128-sim-ac-castahead";
    private static final String BLOCKED = "1128-sim-ac-castahead-blocked";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String GO_ON = "1228-sim-ac-goonahead";
    private static final int MIN_TRIPS_AHEAD = 5;
    private static final String CLICKED = "1228-sim-ac-castahead-afterclick";
    private static final int MIN_AHEAD_CLICKED = 4;
    private static boolean clickOn;
    private static long clickedTick = -1;
    private static int clicksMade;
    private static int aheadClicked;
    /** The sim answers a warp inside the tick; a real landing comes 2 to 3 ticks after its use. */
    private static final int LAG_MS = 100;
    private static boolean lagWanted;
    private static final int[] NEXT_WARP = new int[6];
    private static int castsSeen;
    private static long castTick = -1;
    private static final int MIN_AHEAD = 15;
    private static final int MIN_ONE_TICK_PCT = 60;
    private static final int MAX_TRIALS = 4;
    /** Ticks a trial is watched after its block went in. */
    private static final int TRIAL_TICKS = 60;
    private static final Identifier EARLY = Identifier.parse("testkit:castahead_block");

    private static boolean registered;
    private static Field acPress;
    private static Field acPhase;
    private static Field acTarget;
    private static Field exNodes;
    private static volatile boolean probing;
    private static long lastPress = Long.MIN_VALUE;
    private static final int[] GAPS = new int[6];
    private static int gapTrips;
    private static long gapTicks;

    /** Blocked case: armed by the probe, taken by the server thread's listener. */
    private static volatile boolean wantTrial;
    private static volatile BlockPos placed;
    private static volatile String placedNote;
    private static long trialTick = -1;
    private static int trialAhead0;
    private static int trialCorr0;
    private static int aheadAtArm;
    private static final List<String> TRIALS = new ArrayList<>();
    private static int trialsAheadOnWrong;
    private static int trialsLooped;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        if (!Scenario.skip(SPEED)) {
            run(ctx, SPEED, false);
        }
        if (!Scenario.skip(BLOCKED)) {
            run(ctx, BLOCKED, true);
        }
        if (!Scenario.skip(GO_ON)) {
            run(ctx, GO_ON, false);
        }
        if (!Scenario.skip(CLICKED)) {
            run(ctx, CLICKED, false);
        }
    }

    void run(ClientGameTestContext ctx, String name, boolean blocked) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            legitRow(ctx, name);
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.runOnClient(mc -> install(name));
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        String[][] props = {{"testkit.acsHype", "true"}, {"testkit.acsHypeWeapon", "true"}, {"testkit.acsMobs", "3"},
                {"testkit.acsMinutes", "4"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        int ahead0 = count(ctx, AUTO, "castsAhead");
        int trips0 = count(ctx, AUTO, "tripsAhead");
        int uses0 = count(ctx, EXEC, "usesAhead");
        int corr0 = count(ctx, EXEC, "serverCorrections");
        long m = LogTap.mark();
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            java.util.Arrays.fill(GAPS, 0);
            java.util.Arrays.fill(NEXT_WARP, 0);
            castsSeen = counter(AUTO, "castsAhead");
            castTick = -1;
            gapTrips = 0;
            gapTicks = 0;
            lastPress = Long.MIN_VALUE;
            TRIALS.clear();
            trialsAheadOnWrong = 0;
            trialsLooped = 0;
            trialTick = -1;
            placed = null;
            wantTrial = false;
            aheadAtArm = -1;
            aheadSoon = false;
            nextTrialAt = 4;
            trialsOn = blocked;
            clickOn = name.equals(CLICKED);
            clickedTick = -1;
            clicksMade = 0;
            aheadClicked = 0;
            lagWanted = goOn(name) || clickOn;
            probing = true;
        });
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        try {
            println(name, "SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, SimAcPreSneakTests.CODE, rooms, problems));
        } finally {
            ctx.runOnClient(mc -> {
                probing = false;
                clickOn = false;
                wantTrial = false;
                lagWanted = false;
                Latency.remove();
            });
            SimAutoClearSpeedTests.leave(ctx);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        int ahead = count(ctx, AUTO, "castsAhead");
        int uses = count(ctx, EXEC, "usesAhead");
        int corr = count(ctx, EXEC, "serverCorrections") - corr0;
        int[] g = ctx.computeOnClient(mc -> GAPS.clone());
        int trips = ctx.computeOnClient(mc -> gapTrips);
        long ticks = ctx.computeOnClient(mc -> gapTicks);
        int total = rooms.stream().mapToInt(SimAutoClearSpeedTests.RoomTime::ticks).sum();
        println(name, "RESULT last warp to first use: trips " + trips + ", ticks " + ticks + ", gaps 0:" + g[0] + " 1:" + g[1]
                + " 2:" + g[2] + " 3:" + g[3] + " 4:" + g[4] + " 5+:" + g[5] + "; casts ahead " + ahead0 + " -> " + ahead
                + ", uses ahead " + uses0 + " -> " + uses + ", corrections " + corr);
        println(name, "RESULT room ticks " + total + " over " + rooms.size() + " rooms");
        int tripsAhead = count(ctx, AUTO, "tripsAhead") - trips0;
        int[] w = ctx.computeOnClient(mc -> NEXT_WARP.clone());
        println(name, "RESULT trips from a landing in flight " + (trips0 < 0 ? "none (no counter)" : tripsAhead)
                + "; cast ahead to next warp, ticks 1:" + w[1] + " 2:" + w[2] + " 3:" + w[3] + " 4:" + w[4] + " 5+:" + w[5]);
        if (goOn(name) && (trips0 < 0 || tripsAhead < MIN_TRIPS_AHEAD || w[1] < MIN_TRIPS_AHEAD)) {
            problems.add("trips from a landing in flight " + (trips0 < 0 ? "none" : tripsAhead) + ", warps on the tick after a"
                    + " cast ahead " + w[1] + ", want at least " + MIN_TRIPS_AHEAD + " of each");
        }
        if (goOn(name)) {
            long again = LogTap.since(m).stream().filter(SimAcCastAhead1128Tests::searchedAgain).count();
            println(name, "RESULT paths searched ahead and thrown away for a trip to the same block " + again);
            if (again > 0) {
                problems.add(again + " path(s) searched ahead were searched again for a trip to the same block");
            }
            int across = castsAcross(LogTap.since(m));
            println(name, "RESULT casts across that waited for a landing its cast had already gone ahead of " + across);
            if (across > 1) {   // 4 or 5 before roomkill-worst-1228, 0 since
                problems.add(across + " casts across waited for the landing where one warp reaches the same mobs");
            }
            int waited = goOnsThatWaited(LogTap.since(m));
            println(name, "RESULT trips from a landing that waited a tick or more for their way-out check " + waited);
            if (name.equals(SimAcGoOnExit1231Tests.NAME) && waited > 3) {   // 6 to 11 asked on the tick they leave in
                problems.add(waited + " trips from a landing waited for a way-out check the cast's tick could have asked");
            }
        }
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (name.equals(CLICKED)) {
            int clicks = ctx.computeOnClient(mc -> clicksMade);
            int after = ctx.computeOnClient(mc -> aheadClicked);
            println(name, "RESULT block clicks waiting at a trip's last warp " + clicks + ", casts ahead on the next tick " + after);
            if (after < MIN_AHEAD_CLICKED) {
                problems.add("casts ahead on the tick after a block click " + after + " of " + clicks + ", want at least "
                        + MIN_AHEAD_CLICKED);
            }
        } else if (ahead0 < 0 || ahead - ahead0 < (blocked ? 1 : MIN_AHEAD)) {
            problems.add("casts ahead of the landing " + ahead0 + " -> " + ahead + ", want at least "
                    + (blocked ? 1 : MIN_AHEAD) + " more");
        }
        if (uses - uses0 != ahead - ahead0) {
            problems.add("uses ahead on the wire " + (uses - uses0) + " for " + (ahead - ahead0) + " cast(s) ahead");
        }
        if (!blocked) {
            if (!name.equals(CLICKED) && (trips < MIN_AHEAD || g[1] * 100 < MIN_ONE_TICK_PCT * trips)) {
                problems.add("one-tick gaps from a trip's last warp to its cast " + g[1] + " of " + trips + ", want at least "
                        + MIN_ONE_TICK_PCT + "%");
            }
            if (corr > 0) {
                problems.add(corr + " server correction(s) on a floor nothing was moved on");
            }
        } else {
            List<String> trials = ctx.computeOnClient(mc -> new ArrayList<>(TRIALS));
            for (String t : trials) {
                println(name, "TRIAL " + t);
            }
            int onWrong = ctx.computeOnClient(mc -> trialsAheadOnWrong);
            int looped = ctx.computeOnClient(mc -> trialsLooped);
            long again = LogTap.since(m).stream().filter(l -> l.contains("[Path] off the plan:")
                    && l.contains("planning again from here")).count();
            println(name, "RESULT trials " + trials.size() + ", a cast ahead went on the wrong landing in " + onWrong
                    + ", with more than one correction " + looped + ", planned again from where he was " + again);
            if (trials.size() < 2) {
                problems.add(trials.size() + " trial(s) ran, want at least 2 (the case tested nothing)");
            }
            if (onWrong < 1) {
                problems.add("no cast went ahead on a landing made wrong (the case tested nothing)");
            }
            if (looped > 0) {
                problems.add(looped + " trial(s) drew more than one correction: a rubber-band loop");
            }
            if (again < 1) {
                problems.add("no trip was planned again from where the server put him");
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println(name, "PASS");
    }

    /** {@code 1228-sim-ac-goonahead} and the same run with slow way-out checks ({@link SimAcGoOnExit1231Tests}). */
    private static boolean goOn(String name) {
        return name.equals(GO_ON) || name.equals(SimAcGoOnExit1231Tests.NAME);
    }

    /** A static int counter of the mod, or -1 on a jar without it (origin). */
    private static int count(ClientGameTestContext ctx, String cls, String method) {
        return ctx.computeOnClient(mc -> counter(cls, method));
    }

    private static int counter(String cls, String method) {
        try {
            return (Integer) ModUnderTest.staticCall(cls, method);
        } catch (RuntimeException | Error e) {
            return -1;
        }
    }

    private static void install(String name) {
        if (registered) {
            return;
        }
        try {
            Class<?> a = Class.forName(AUTO);
            acPress = a.getDeclaredField("lastPressTick");
            acPress.setAccessible(true);
            acPhase = a.getDeclaredField("phase");
            acPhase.setAccessible(true);
            acTarget = a.getDeclaredField("targetId");
            acTarget.setAccessible(true);
            exNodes = Class.forName(EXEC).getDeclaredField("nodes");
            exNodes.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name + ": " + e);
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SimAcCastAhead1128Tests::probe);
        UseItemCallback.EVENT.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
        UseItemCallback.EVENT.register(EARLY, (player, level, hand) -> {
            if (wantTrial && player instanceof ServerPlayer sp) {
                blockTheLine(sp);
            }
            return InteractionResult.PASS;
        });
    }

    /**
     * Server thread, before the sim resolves this use: when it is the last warp of an Auto Clear mob trip (the client's
     * queue is empty and Auto Clear travels to a target), a stone block goes into its line 3 blocks short of where the
     * ray ends, unless that is under 6 blocks away.
     */
    private static void blockTheLine(ServerPlayer sp) {
        try {
            Object nodes = exNodes.get(null);
            if (!sp.isShiftKeyDown() || nodes instanceof List<?> l && !l.isEmpty()
                    || !"TRAVEL".equals(String.valueOf(acPhase.get(null))) || acTarget.getInt(null) < 0) {
                return;
            }
        } catch (IllegalAccessException e) {
            return;
        }
        double eyeY = (Double) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.TeleportUtils", "eyeHeight",
                new Class<?>[]{boolean.class}, new Object[]{true});
        Vec3 eye = sp.position().add(0, eyeY, 0);
        Vec3 look = sp.getLookAngle();
        BlockHitResult hit = sp.level().clip(new ClipContext(eye, eye.add(look.scale(61.0)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, sp));
        double d = hit.getLocation().distanceTo(eye);
        if (hit.getType() != HitResult.Type.BLOCK || d < 6.0) {
            return;
        }
        BlockPos at = BlockPos.containing(eye.add(look.scale(d - 3.0)));
        if (!sp.level().getBlockState(at).isAir()) {
            return;
        }
        sp.level().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        wantTrial = false;
        placedNote = "stone at " + at.toShortString() + " in the line of the warp from " + sp.position() + " toward "
                + hit.getBlockPos().toShortString() + " (" + String.format(java.util.Locale.US, "%.1f", d) + " blocks)";
        placed = at;
    }

    @SuppressWarnings("unchecked")
    private static void probe(Minecraft mc) {
        if (!probing || mc.player == null) {
            return;
        }
        if (lagWanted && (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning")) {
            lagWanted = false;
            Latency.install(LAG_MS);
        }
        long tick;
        long press;
        List<Long> hops;
        try {
            tick = (Long) ModUnderTest.staticCall(EXEC, "clientTick");
            hops = (List<Long>) ModUnderTest.staticCall(EXEC, "hopSendTicks");
            press = acPress.getLong(null);
        } catch (RuntimeException | IllegalAccessException e) {
            return;
        }
        long lastHop = hops.isEmpty() ? Long.MIN_VALUE : hops.get(hops.size() - 1);
        if (press != lastPress) {
            // The first use since a hop: the trip's cast (or whatever Auto Clear did first where it landed).
            if (lastHop > lastPress && press >= lastHop && press - lastHop <= 10) {
                int gap = (int) (press - lastHop);
                GAPS[Math.min(5, gap)]++;
                gapTrips++;
                gapTicks += gap;
            }
            lastPress = press;
        }
        int casts = counter(AUTO, "castsAhead");
        if (casts > castsSeen) {
            castTick = tick;
        } else if (castTick >= 0 && lastHop > castTick) {
            NEXT_WARP[(int) Math.min(5, lastHop - castTick)]++;
            castTick = -1;
        }
        if (clickOn) {
            aheadClicked += casts > castsSeen && clickedTick == tick - 1 ? 1 : 0;
            clickWaits(mc, tick, lastHop);
        }
        castsSeen = casts;
        if (trialsOn) {
            trial(tick);
        }
    }

    /** Casts across that were the next move after a cast ahead trusted to kill all it reached. */
    private static int castsAcross(List<String> log) {
        int n = 0;
        boolean left = false;
        for (String l : log) {
            if (l.contains("left to the Wither Impact just sent - going on")) {
                left = true;
            } else if (l.contains("[AutoClear] etherwarp toward ") || l.contains("room time: ")) {
                left = false;
            } else if (l.contains("[AutoClear] Wither Impact (room plan) toward ")) {
                n += left ? 1 : 0;
                left = false;
            }
        }
        return n;
    }

    /** Trips from a landing whose stand's way-out verdict came a tick or more late, after the go-on could have left. */
    private static int goOnsThatWaited(List<String> log) {
        Pattern late = Pattern.compile("way out of (-?\\d+, -?\\d+, -?\\d+) back to .*answered [1-9]");
        Set<String> since = new HashSet<>();
        int n = 0;
        for (String l : log) {
            Matcher m = late.matcher(l);
            if (l.contains("left to the Wither Impact just sent - going on") || l.contains("[Path] arrived")) {
                since.clear();
            } else if (m.find()) {
                since.add(m.group(1));
            } else if (l.contains("[Path] going on to ")) {
                String to = l.substring(l.indexOf("going on to ") + 12, l.indexOf(" from the landing"));
                n += since.contains(to) ? 1 : 0;
                since.clear();
            }
        }
        return n;
    }

    private static boolean searchedAgain(String l) {
        String[] p = l.split("the path planned ahead was for | - this trip goes to |: searching");
        return p.length > 2 && p[1].equals(p[2]);
    }

    /** Tells the mod of a click on the block under him in the tick a mob trip's last warp went out. */
    private static void clickWaits(Minecraft mc, long tick, long lastHop) {
        try {
            if (lastHop != tick || clickedTick == tick || exNodes.get(null) instanceof List<?> l && !l.isEmpty()
                    || !"TRAVEL".equals(String.valueOf(acPhase.get(null))) || acTarget.getInt(null) < 0) {
                return;
            }
        } catch (IllegalAccessException e) {
            return;
        }
        BlockPos under = mc.player.blockPosition().below();
        ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "onUseOn",
                new Class<?>[]{net.minecraft.client.player.LocalPlayer.class,
                        net.minecraft.network.protocol.game.ServerboundUseItemOnPacket.class},
                new Object[]{mc.player, new net.minecraft.network.protocol.game.ServerboundUseItemOnPacket(
                        net.minecraft.world.InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(under),
                        net.minecraft.core.Direction.UP, under, false), 0)});
        clickedTick = tick;
        clicksMade++;
    }

    /** The blocked case's trials: armed every tenth trip, judged {@link #TRIAL_TICKS} ticks after the block went in. */
    private static void trial(long tick) {
        if (trialTick < 0 && placed != null) {
            trialTick = tick;
            trialAhead0 = aheadAtArm;
            trialCorr0 = counter(EXEC, "serverCorrections");
            return;
        }
        if (trialTick >= 0 && tick - trialTick >= TRIAL_TICKS) {
            int ahead = counter(AUTO, "castsAhead") - trialAhead0;
            int corr = counter(EXEC, "serverCorrections") - trialCorr0;
            TRIALS.add(placedNote + ": casts ahead in the next " + TRIAL_TICKS + " ticks " + ahead + ", corrections " + corr);
            trialsAheadOnWrong += aheadSoon ? 1 : 0;
            trialsLooped += corr > 1 ? 1 : 0;
            trialTick = -1;
            placed = null;
            aheadSoon = false;
            nextTrialAt = gapTrips + 8;
            return;
        }
        if (trialTick >= 0 && tick - trialTick <= 3 && counter(AUTO, "castsAhead") > trialAhead0) {
            aheadSoon = true;   // the cast went out on the landing the block had already made wrong
        }
        if (trialTick < 0 && placed == null && !wantTrial && TRIALS.size() < MAX_TRIALS && gapTrips >= nextTrialAt) {
            aheadAtArm = counter(AUTO, "castsAhead");
            wantTrial = true;
        }
        if (wantTrial) {
            aheadAtArm = counter(AUTO, "castsAhead");
        }
    }

    private static boolean aheadSoon;
    private static boolean trialsOn;
    private static int nextTrialAt = 4;

    private static void legitRow(ClientGameTestContext ctx, String name) {
        ModUnderTest.require("killer560smod");
        boolean busy = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(AUTO, "start");
            return (Boolean) ModUnderTest.staticCall(AUTO, "isBusy");
        });
        if (busy) {
            throw new AssertionError("legit jar: Auto Clear started");
        }
        println(name, "legit jar: Auto Clear is cheat-only and did not start, nothing to judge");
        println(name, "PASS");
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
