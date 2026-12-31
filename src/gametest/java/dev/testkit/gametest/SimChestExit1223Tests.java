package dev.testkit.gametest;

import dev.testkit.compat.McPackets;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * A puzzle's last click to his first warp out (mod puzzlespeed-chest-1223, cheat build). Dungeon Autopilot plays one puzzle on
 * {@link SimBeamsExit1129Tests}' floor and leaves for the next room, 40 ms before his client hears the server. The reward chests
 * answer as on Hypixel: the lid, no window.
 * <ul>
 *   <li>1223-exit-icepath, 1223-exit-icefill, 1223-exit-tictactoe, 1223-exit-weirdos: the last click goes from the run's
 *       {@link Hand} and the first warp {@link #LEAVE_MAX} ticks or less after it, never inside that hand's gap (Hypixel drops many warps sent sooner
 *       after a click), and the server takes it; every click went once, and he is not sent back. Fails on a jar from before that
 *       branch. Tic Tac Toe's solved line comes with him rooms away and is filed under Tic Tac Toe alone.</li>
 *   <li>1223-exit-higherblaze, 1223-exit-lowerblaze (mod puzzlespeed-blaze-1223): the same for the secret chest, which as on Hypixel
 *       stands only {@link #CHEST_AFTER} ticks after the last kill, and the ten blazes' names reach him {@link #NAMES_AT} ticks and
 *       more after he starts, at another point of the solver's old five-tick beat each run. His first shot or warp goes within
 *       {@link #ENTRY_MAX} tick(s) of all ten being there (0: in the tick they arrive) (older jars: up to 6), the chest is clicked at most a tick after he and it
 *       are both there.</li>
 *   <li>1223-lostexit-icepath, 1223-lostexit-icefill, 1223-lostexit-tictactoe, 1223-lostexit-higherblaze: the server never gets one
 *       click (Ice Path's, the first of Ice Fill's two, his last square, the secret chest's): he comes back for that one alone, it is
 *       done, and he leaves again.</li>
 *   <li>1223-icepath-speed (mod puzzlespeed-icepath-1223): the silverfish is hit from stop to stop, no shot, and rests
 *       {@link #REST_MAX} ticks or less on average before the next slide (older jars shoot it and take longer); Auto Clear's melee does
 *       not take it for a mob. 1223-icepath-miss: the first hit does nothing and is sent again, and after the third slide no hit works:
 *       two tries, then the shortbow finishes the room.</li>
 *   <li>1227-exit-icepath-stay (mod ac-worse-1227): the silverfish stands at the exit for three ticks before it is taken away and the
 *       chest unlocks, as on Hypixel: the chest is not clicked before that, never answers "That chest is locked!", and he leaves on it.
 *   <li>1225-icepath-sword, -mixed, -bow, -refused (mod icepath-sword-1225): at {@link #HIS_SPEED} Attack Speed, 9 ticks between hits, and
 *       with a Spirit Shortbow, 14 ticks between shots. -sword: one hit a slide, never inside the 9 ticks, no shot, in {@link #SWORD_MAX}
 *       ticks from the first slide to the last (a jar that shoots waits for its bow after the short slides). -mixed is -miss, and in -bow no
 *       hit ever works. -refused: a slide counts as running {@link #LATE_STOP} ticks past its end: each refused hit goes again at once and the
 *       later ones wait, {@link #MAX_REFUSED} refusals at most, no shot.</li>
 * </ul>
 * {@code -PsolveRepeat=N} plays each N times: odd runs at step height 0.6, even ones at 1.0; the hands go round every four runs.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimChestExit1223Tests implements FabricClientGameTest {

    /** {@code clicks}: his clicks on the room's chests or buttons; {@code lost}: the one (1 = the first) the server never gets. */
    private record Case(String name, String room, String setter, String solver, String puzzle, int clicks, int lost) {
    }

    /** What his hotbar offers the last click, and the tick ends until a warp may follow it (util/ClickGap). */
    private enum Hand {
        BREAKER("DUNGEONBREAKER", 2), EMPTY("an empty hand", 2), WARP("ASPECT_OF_THE_VOID", 3);

        final String with;
        final int gap;

        Hand(String with, int gap) {
            this.with = with;
            this.gap = gap;
        }

        static Hand of(int run) {
            return run % 4 == 3 ? EMPTY : run % 4 == 0 ? WARP : BREAKER;
        }
    }

    private static final Case[] CASES = {
            new Case("1223-exit-icepath", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1223-exit-icefill", "Ice Fill", "setAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", 2, 0),
            new Case("1223-exit-tictactoe", "Tic Tac Toe", "setAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 4, 0),
            new Case("1223-exit-weirdos", "Three Weirdos", "setAutoWeirdosEnabled", "WeirdosSolverConfig", "SimQuizPuzzle", 1, 0),
            new Case("1223-exit-higherblaze", "Higher Blaze", "setAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, 0),
            new Case("1223-exit-lowerblaze", "Lower Blaze", "setAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, 0),
            new Case("1223-icepath-speed", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1223-icepath-miss", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1225-icepath-sword", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1225-icepath-mixed", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1225-icepath-bow", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1225-icepath-refused", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1227-exit-icepath-stay", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 0),
            new Case("1223-lostexit-higherblaze", "Higher Blaze", "setAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, 1),
            new Case("1223-lostexit-icepath", "Ice Path", "setAutoIcePathEnabled", "IcePathSolverConfig", "SimIcePathPuzzle", 1, 1),
            new Case("1223-lostexit-icefill", "Ice Fill", "setAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", 2, 1),
            new Case("1223-lostexit-tictactoe", "Tic Tac Toe", "setAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 4, 4)};
    private static final int PING_MS = 40;
    /** Ticks he is watched once everything is done and he is out: longer than an unanswered click is given. */
    private static final int AWAY_TICKS = 40;
    /** Tic Tac Toe: the computer's last square comes 62 ticks after his, and the small floor may be cleared by then. */
    private static final int COMPUTER_TICKS = 62 + AWAY_TICKS + 10;
    /** Blaze: ticks after his start that the ten names go up (one to four more by run and room), and a chest after the last kill. */
    private static final int NAMES_AT = 6;
    private static final int CHEST_AFTER = 5;
    /** Blaze: tick ends from all ten names being on the client to his first shot or warp. */
    private static final int ENTRY_MAX = 2;
    /** The blazes' places: the first one due can be shot after one warp in both rooms. At the shaft's far end the two-warp search is timed instead. */
    private static final long LAYOUT = 75;
    /** Tick ends from the last click to the first warp: Auto Clear's plan and the path search are each handed over on a tick of their own. */
    private static final int LEAVE_MAX = 4;
    /** Ice Path: ticks at rest before a slide, on average. */
    private static final double REST_MAX = 7.5;
    /** The 1225 cases' Attack Speed, ticks between hits at it, and ticks for all slides by hits. */
    private static final int HIS_SPEED = 10;
    private static final int HIT_GAP = 9;
    private static final int SWORD_MAX = 200;
    private static final int LATE_STOP = 3;
    private static final int MAX_REFUSED = 3;
    private static final String ICE = "roomsim.puzzles.SimIcePathPuzzle";
    private static final String SPEED = "util.AttackCooldown";
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String PUZZLES = "autopuzzles.AutoPuzzlesConfig";
    private static final String ACTIVITY = "autopuzzles.AutoPuzzleActivity";

    private static boolean hooked;
    /** The room under test; null: the block callbacks do nothing. */
    private static volatile String room;
    private static volatile int lose;
    private static final AtomicInteger CLICKS = new AtomicInteger();
    private static final Set<BlockPos> LIDS = ConcurrentHashMap.newKeySet();
    /** A Blaze room's chests, taken away until its last blaze is dead. */
    private static final Map<BlockPos, BlockState> HIDDEN = new ConcurrentHashMap<>();
    private static final List<String> WIRE = new ArrayList<>();
    private static Consumer<Packet<?>> prevTap;
    private static boolean tapped;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        int runs = Math.max(1, Integer.getInteger("testkit.solveRepeat", 1));
        int warmWait = SimPlannerGapsTests.warmWaitTicks;
        SimPlannerGapsTests.warmWaitTicks = 300; // only the client's first floor reports a warm graph
        for (Case c : CASES) {
            for (int k = 1; k <= runs && !Scenario.skip(c.name); k++) {
                int run = k;
                String label = runs == 1 ? c.name : c.name + "#" + k;
                try {
                    SimBeamsExit1129Tests.onFloor(ctx, label, () -> {
                                ((java.util.Random) Mod.field("roomsim.puzzles.SimBlazePuzzle", "RNG")).setSeed(LAYOUT);
                                return SimBeamsExit1129Tests.floorCode(false, false, c.room);
                            },
                            failures -> {
                                play(ctx, c, label, run, failures);
                                if (failures.isEmpty()) {
                                    println(label, "PASS - the last click, the warp out and the room done");
                                }
                            }, () -> off(ctx, c));
                } catch (AssertionError e) {
                    println(label, "FAIL - " + e.getMessage());
                    failed.add(label + ": " + e.getMessage());
                }
            }
        }
        SimPlannerGapsTests.warmWaitTicks = warmWait;
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static boolean here(BlockPos at) {
        String r = room;
        return r != null && r.equals(ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "roomNameAt",
                new Class<?>[]{int.class, int.class}, new Object[]{at.getX(), at.getZ()}));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        Identifier first = Identifier.fromNamespaceAndPath("testkit", "chestexit_first");
        UseBlockCallback.EVENT.addPhaseOrdering(first, Event.DEFAULT_PHASE);
        // The sim judges Tic Tac Toe's buttons and Three Weirdos' chest on the client, every other chest on the server
        // (and changes Weirdos' blocks before a late packet lands): one count, and one loss, per click.
        UseBlockCallback.EVENT.register(first, (player, level, hand, hit) -> {
            Block b = level.getBlockState(hit.getBlockPos()).getBlock();
            boolean chest = b instanceof ChestBlock && level.isClientSide() == "Three Weirdos".equals(room);
            if (!(chest || level.isClientSide() && b instanceof ButtonBlock) || !here(hit.getBlockPos())) {
                return InteractionResult.PASS;
            }
            return CLICKS.incrementAndGet() == lose ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        // After the sim's own handlers: Hypixel's whole answer to a puzzle's reward chest is its lid.
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            BlockPos at = hit.getBlockPos();
            Block b = level.getBlockState(at).getBlock();
            if (level.isClientSide() || !(b instanceof ChestBlock) || !here(at)) {
                return InteractionResult.PASS;
            }
            level.blockEvent(at, b, 1, 1);
            LIDS.add(at.immutable());
            return InteractionResult.SUCCESS;
        });
    }

    private static void play(ClientGameTestContext ctx, Case c, String label, int run, List<String> failures) {
        double step = run % 2 == 1 ? 0.6 : 1.0;
        Hand hand = Hand.of(run);
        hook();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                for (int i = 0; i < 9; i++) {
                    sp.getInventory().setItem(i, new ItemStack(Items.STICK));
                }
                sp.getInventory().setItem(0, item("ASPECT_OF_THE_VOID"));
                ItemStack bow = item("TERMINATOR");
                if (his(c)) {
                    bow.set(DataComponents.CUSTOM_NAME, Component.literal("Spirit Shortbow"));
                }
                sp.getInventory().setItem(1, bow);
                if (hand != Hand.WARP) {
                    sp.getInventory().setItem(7, hand == Hand.EMPTY ? ItemStack.EMPTY : item("DUNGEONBREAKER"));
                }
                sp.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(step);
            });
        });
        if (blaze(c)) {
            names(ctx, 10, 1_000_000); // none is up when he comes in
        }
        ctx.waitTicks(10);
        Vec3 spot = ctx.computeOnClient(mc -> doorway(mc, c.room));
        if (spot == null || !SimPlannerGapsTests.place(ctx, spot)) {
            failures.add("could not put him inside the doorway of " + c.room + " (" + spot + ", he is at "
                    + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        Shoves shoves = his(c) || c.name.startsWith("1223-icepath-") ? new Shoves(c.name) : null;
        long mark = LogTap.mark();
        if (shoves != null) {
            ctx.runOnClient(mc -> tapOn()); // from the doorway the first hit goes within these five ticks
        }
        ctx.runOnClient(mc -> {
            CLICKS.set(0);
            LIDS.clear();
            lose = c.lost;
            room = c.room;
            puzzle(c, true);
            if (blaze(c)) {
                mc.getSingleplayerServer().execute(() -> hideChests(mc.getSingleplayerServer().overworld(), BlockPos.containing(spot)));
            }
            if (c.name.endsWith("-miss") || c.name.endsWith("-mixed")) {
                Mod.setField(ICE, "ignorePunches", 1);
            } else if (c.name.endsWith("-bow")) {
                Mod.setField(ICE, "ignorePunches", 1000);
            } else if (c.name.endsWith("-refused")) {
                Mod.setField(ICE, "lateStop", LATE_STOP);
            }
            if (his(c)) {
                Mod.setField(SPEED, "rememberedFor", mc.getConnection());
                Mod.setField(SPEED, "remembered", HIS_SPEED);
            }
            Latency.install(PING_MS);
        });
        if (shoves == null) {
            ctx.waitTicks(5);
            mark = LogTap.mark();
            ctx.runOnClient(mc -> tapOn());
        }
        int t = 0;
        boolean started = false;
        boolean running = true;
        int namesAt = NAMES_AT + (run + (c.room.startsWith("Lower") ? 2 : 0)) % 5;
        int chestAt = -1;
        int over = 0; // ticks since the autopilot had nothing left: the computer's last square may still be to come
        for (int away = 0; t < 2400 && away < AWAY_TICKS && over <= COMPUTER_TICKS; t++) {
            // Once the puzzle's auto is at work: started sooner, the autopilot clears the other rooms first and has none left to leave for.
            if (!started && ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("modules.Activities", "isRunning", "autopuzzles"))) {
                started = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "startAutopilot"));
                if (!started) {
                    failures.add("Dungeon Autopilot refused to start");
                    return;
                }
                println(label, "the auto is at work: Dungeon Autopilot started at t=" + t);
                // Its own walk here would leave him waiting at the board; started elsewhere it clears the other rooms in
                // the computer's first turn, finds nothing left and stops before the game is over.
                if ("Tic Tac Toe".equals(c.room)) {
                    ctx.runOnClient(mc -> {
                        ((Set<Object>) (Set<?>) Mod.field(AS, "puzzlesDone")).add(c.room); // as its goPuzzle: not chosen a second time
                        Mod.setField(AS, "target", c.room);
                        Mod.setField(AS, "puzzleSince", Mod.staticCall(ACTIVITY, "clock"));
                        Mod.staticCall(AS, "setPhase", Mod.staticCall(AS + "$Phase", "valueOf", "PUZZLE_WAIT"));
                    });
                }
            }
            if (blaze(c)) {
                if (t == namesAt) {
                    names(ctx, 0, 0);
                }
                if (chestAt < 0 && ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("roomsim.puzzles." + c.puzzle, "isComplete"))) {
                    chestAt = t + CHEST_AFTER;
                }
                if (t == chestAt) {
                    ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> HIDDEN.forEach((at, state) ->
                            mc.getSingleplayerServer().overworld().setBlockAndUpdate(at, state))));
                }
            }
            ctx.waitTicks(1);
            if (shoves != null) {
                ctx.runOnClient(shoves::tick);
            }
            running = !started || ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "isRunning"));
            over = running ? 0 : over + 1;
            away = ctx.computeOnClient(mc -> done(c) && !c.room.equals(liveRoom())) ? away + 1 : 0;
        }
        ctx.runOnClient(mc -> tapOff());
        List<String> sent;
        synchronized (WIRE) {
            sent = new ArrayList<>(WIRE);
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoSecret]") || l.contains("[AutoPuzzles]") || l.contains("mustTurn") || l.contains("[RightClick]")
                    || shoves != null && l.contains("IcePath")) {
                String p = l.replaceAll("^.*?\\[(AutoSecret|AutoPuzzles|RightClick|AutoIcePath|IcePathSolver)\\]", "[$1]");
                println(label, "  log: " + (p.length() > 230 ? p.substring(0, 230) + "..." : p));
            }
        }
        int click = -1;
        for (int i = 0; i < sent.size(); i++) {
            if (sent.get(i).startsWith("click")) {
                click = i;
            }
        }
        int warp = -1;
        int ends = 0;
        for (int i = click + 1; click >= 0 && i < sent.size() && warp < 0; i++) {
            if (sent.get(i).startsWith("end")) {
                ends++;
            } else if (sent.get(i).startsWith("use ASPECT_OF_THE_VOID")) {
                warp = i;
            }
        }
        double carried = warp < 0 ? 0 : carried(sent, warp);
        boolean back = log.stream().anyMatch(l -> l.contains("got no answer - going back to it"));
        boolean done = ctx.computeOnClient(mc -> done(c));
        String endRoom = ctx.computeOnClient(mc -> liveRoom());
        String filed = ctx.computeOnClient(mc -> String.valueOf(((Map<?, ?>) Mod.field(ACTIVITY, "solvedRooms")).keySet()));
        println(label, String.format(Locale.ROOT, "RESULT %s step %.1f: last click to first warp %s tick(s) (want %d), carried %.1f"
                        + " [%s -> %s]; %d click(s), %d lid(s), done %s; went back %s; solved line filed under %s; ended in %s at t=%d",
                c.room, step, warp < 0 ? "no warp," : ends, hand.gap, carried,
                click < 0 ? "no click" : sent.get(click), warp < 0 ? "none" : sent.get(warp), CLICKS.get(), LIDS.size(), done, back,
                filed, endRoom, t));
        int entry = 0;
        int sameTick = -1;
        int late = 0;
        if (blaze(c)) {
            int first = 0;
            while (first < sent.size() && !sent.get(first).endsWith(NAMES)) {
                first++;
            }
            // A use after the last tick end without the names went in the very tick they got there: 0 ticks.
            int before = first - 1;
            while (before >= 0 && !sent.get(before).startsWith("end")) {
                sameTick = sent.get(before).startsWith("use ") ? before : sameTick;
                before--;
            }
            if (sent.subList(0, before + 1).stream().anyMatch(l -> l.startsWith("use TERMINATOR"))) {
                failures.add("he shot before the ten blazes were there");
                return;
            }
            if (sameTick >= 0) {
                first = sameTick;
            }
            while (first < sent.size() && !sent.get(first).startsWith("use ")) {
                entry += sent.get(first++).endsWith(NAMES) ? 1 : 0;
            }
            int stood = click - 1;
            while (stood >= 0 && !sent.get(stood).startsWith("end ")) {
                stood--;
            }
            double[] at = stood < 0 ? null : SimBeamsExit1129Tests.at(sent.get(stood));
            int shot = click;
            for (int i = click - 1; at != null && i >= 0; i--) {
                double[] q = SimBeamsExit1129Tests.at(sent.get(i));
                if (q != null && (!sent.get(i).contains(CHEST) || Math.abs(q[0] - at[0]) + Math.abs(q[1] - at[1]) + Math.abs(q[2] - at[2]) > 0.3)) {
                    break;
                }
                late += q != null ? 1 : 0;
            }
            while (shot >= 0 && !sent.get(shot).startsWith("use TERMINATOR")) {
                shot--;
            }
            println(label, String.format(Locale.ROOT, "RESULT %s: names up at t=%d, first shot or warp %d tick(s) after all ten (%s); last shot"
                            + " to chest click %d tick(s), the click %d tick(s) after he and the chest were there", c.room, namesAt, entry,
                    first < sent.size() ? sent.get(first) : "none", shot < 0 || click < 0 ? -1
                            : sent.subList(shot, click).stream().filter(l -> l.startsWith("end")).count(), late));
        }
        if (!done || CLICKS.get() < c.clicks) {
            failures.add(c.room + " was not done: " + CLICKS.get() + " click(s), " + LIDS.size() + " lid(s)"
                    + (running ? "" : ", the autopilot stopped"));
            return;
        }
        if (c.room.equals(endRoom)) {
            failures.add("he was still in " + c.room);
        }
        // Sent back he clicks again, and once more when the chest (4 ticks, as on Hypixel) answers later than the round trip the
        // auto knows of: its ping tracker does not see this test's latency.
        int extra = CLICKS.get() - c.clicks;
        if (c.lost > 0 ? extra < 1 || extra > 2 : extra != 0) {
            failures.add(CLICKS.get() + " click(s), want " + c.clicks + (c.lost > 0 ? " and the lost one again, at most twice" : ""));
        }
        if (back != c.lost > 0) {
            failures.add(back ? "he was sent back though every click was answered" : "the lost click never brought him back");
        }
        if (shoves != null) {
            shoves.judge(label, sent, log, failures);
        }
        if (c.name.endsWith("-stay")) {
            boolean stays = java.util.Arrays.stream(Mod.cls(ICE).getDeclaredFields()).anyMatch(f -> f.getName().equals("EXIT_STAY"));
            long locked = log.stream().filter(l -> l.contains("That chest is locked!")).count();
            long gone = log.stream().filter(l -> l.contains("[AutoIcePath] solved: fish=gone")).count();
            println(label, "RESULT the silverfish stays at the exit " + stays + "; " + locked + " locked line(s); " + gone
                    + " time(s) solved with it gone");
            if (!stays || gone != 1 || locked != 0) {
                failures.add("the reward chest was not waited for: stays " + stays + ", " + locked + " locked line(s), solved with the"
                        + " silverfish gone " + gone + " time(s)");
            }
        }
        if (c.lost > 0 || shoves != null) {
            return;
        }
        if (click >= 0 && !sent.get(click).endsWith("with " + hand.with)) {
            failures.add("the last click was not made with " + hand.with + ": " + sent.get(click));
        }
        if (blaze(c) && (entry < 1 && sameTick < 0 || entry > ENTRY_MAX)) {
            failures.add("the first shot or warp went " + entry + " tick(s) after the ten blazes were there (want at most " + ENTRY_MAX + ")");
        }
        if (late > 1) {
            failures.add("the chest was clicked " + late + " tick(s) after he and it were there (want 1 or less)");
        }
        if (warp < 0) {
            failures.add("no warp went out after the last click");
        } else if (ends < hand.gap || ends > LEAVE_MAX + (blaze(c) ? 1 : 0)) { // the way out of a Blaze shaft may take longer to search
            failures.add("the first warp went " + ends + " tick(s) after the last click (want " + hand.gap + " to " + LEAVE_MAX + ")");
        } else if (carried < 3.0) {
            failures.add(String.format(Locale.ROOT, "the server did not take the first warp: carried %.1f blocks", carried));
        }
        if ("Tic Tac Toe".equals(c.room) && !"[Tic Tac Toe]".equals(filed)) {
            failures.add("the solved line of Tic Tac Toe was filed under " + filed);
        }
    }

    /** Ice Path at his own Attack Speed and with his bow. */
    private static boolean his(Case c) {
        return c.name.startsWith("1225-icepath-");
    }

    /** Ice Path's slides, read off the sim once a tick. */
    private static final class Shoves {
        private final String name;
        /** Hits stop working after the third slide. */
        private final boolean miss;
        private final List<Integer> rests = new ArrayList<>();
        private int t;
        private int slides;
        private int first;
        private int last;
        private int rest;
        private boolean sliding;
        private boolean mob;

        Shoves(String name) {
            this.name = name;
            this.miss = name.endsWith("-miss") || name.endsWith("-mixed");
        }

        void tick(Minecraft mc) {
            t++;
            boolean now = Mod.field(ICE, "targetCell") != null;
            if (now && !sliding) {
                if (slides++ > 0) {
                    rests.add(rest);
                } else {
                    first = t;
                }
                if (miss && slides == 3) {
                    Mod.setField(ICE, "ignorePunches", 1000);
                }
            }
            sliding = now;
            rest = now ? 0 : rest + 1;
            last = now ? t : last;
            Object fish = Mod.staticCall("puzzlesolvers.IcePathSolverFeature", "getSilverfish");
            mob |= fish != null && (Boolean) Mod.staticCall("autoclear.DefendMelee", "mob", mc.player, fish);
        }

        void judge(String label, List<String> sent, List<String> log, List<String> failures) {
            long hits = sent.stream().filter(l -> l.startsWith("hit with")).count();
            long shots = sent.stream().filter(l -> l.startsWith("use TERMINATOR")).count();
            double average = rests.stream().mapToInt(Integer::intValue).average().orElse(99);
            long refused = log.stream().filter(l -> l.contains("the hit came before the end of the slide")).count();
            int took = last - first + 1;
            int gap = 99;
            int ends = 99;
            for (String l : sent) {
                if (l.startsWith("end")) {
                    ends++;
                } else if (l.startsWith("hit with")) {
                    gap = Math.min(gap, ends);
                    ends = 0;
                }
            }
            println(label, String.format(Locale.ROOT, "RESULT silverfish: %d slides in %d tick(s), at rest before each next one %s, on average"
                    + " %.1f; %d hit(s), %d tick(s) apart or more, %d refused, %d shot(s)", slides, took, rests, average, hits, gap, refused, shots));
            if (mob) {
                failures.add("Auto Clear's melee takes the puzzle's silverfish for a mob");
            }
            if (miss || name.endsWith("-bow")) {
                if (hits < (miss ? 6 : 2) || shots < 1 || log.stream().noneMatch(l -> l.contains("the shortbow from now on"))) {
                    failures.add(hits + " hit(s) and " + shots + " shot(s): want the unanswered hits sent again, then the shortbow");
                }
                return;
            }
            if (slides < 8 || hits != slides + refused || shots > 0) {
                failures.add(slides + " slides by " + hits + " hit(s) and " + shots + " shot(s), want one hit each and no shot");
            }
            if (name.endsWith("-refused")) {
                if (refused < 1 || refused > MAX_REFUSED) {
                    failures.add(refused + " hit(s) were refused, want 1 to " + MAX_REFUSED);
                }
                return;
            }
            if (name.startsWith("1225") && gap < HIT_GAP) {
                failures.add("a hit went " + gap + " tick(s) after the one before: the silverfish is immune for " + HIT_GAP);
            }
            if (name.startsWith("1225") && took > SWORD_MAX) {
                failures.add("the slides took " + took + " tick(s) (limit " + SWORD_MAX + ")");
            }
            if (average > REST_MAX) {
                failures.add(String.format(Locale.ROOT, "the silverfish rested %.1f ticks on average before the next slide (limit %.1f)",
                        average, REST_MAX));
            }
        }
    }

    private static final String CHEST = " chest";
    private static final String NAMES = " names";

    private static boolean blaze(Case c) {
        return c.room.endsWith("Blaze");
    }

    /** All name stands down but the {@code count} due last, those {@code count} up {@code ticks} server ticks later. */
    private static void names(ClientGameTestContext ctx, int count, int ticks) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle", "stageLabelsForTest",
                new Class<?>[]{int.class, int.class}, new Object[]{count, ticks}));
    }

    private static void hideChests(ServerLevel level, BlockPos near) {
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (BlockPos at : level.getChunk((near.getX() >> 4) + x, (near.getZ() >> 4) + z).getBlockEntities().keySet()) {
                    if (level.getBlockState(at).getBlock() instanceof ChestBlock && here(at)) {
                        HIDDEN.put(at.immutable(), level.getBlockState(at));
                    }
                }
            }
        }
        HIDDEN.keySet().forEach(at -> level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState()));
    }

    /** What an "end" row of a Blaze room says after the position: a chest of the room is there, all ten names are. */
    private static String blazeRow(Minecraft mc) {
        if (HIDDEN.isEmpty()) {
            return "";
        }
        int names = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            names += e instanceof ArmorStand && e.getName().getString().contains("Blaze") ? 1 : 0;
        }
        return (HIDDEN.keySet().stream().anyMatch(at -> mc.level.getBlockState(at).getBlock() instanceof ChestBlock) ? CHEST : "")
                + (names >= 10 ? NAMES : "");
    }

    /** Distance from where the warp at {@code use} went out to the farthest of the next 10 tick ends. */
    private static double carried(List<String> sent, int use) {
        double[] from = null;
        for (int i = use - 1; i >= 0 && from == null; i--) {
            from = SimBeamsExit1129Tests.at(sent.get(i));
        }
        double most = 0;
        int seen = 0;
        for (int i = use + 1; from != null && i < sent.size() && seen < 10; i++) {
            double[] q = SimBeamsExit1129Tests.at(sent.get(i));
            if (q != null) {
                seen++;
                most = Math.max(most, new Vec3(q[0], q[1], q[2]).distanceTo(new Vec3(from[0], from[1], from[2])));
            }
        }
        return most;
    }

    /** Every lid is up, or for the rooms the sim itself ends on the click, the sim calls the puzzle solved. */
    private static boolean done(Case c) {
        return c.room.startsWith("Ice ") || blaze(c) ? LIDS.size() >= c.clicks : (Boolean) Mod.staticCall("roomsim.puzzles." + c.puzzle,
                "Three Weirdos".equals(c.room) ? "isWeirdosComplete" : "isComplete");
    }

    private static ItemStack item(String id) {
        return (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class},
                new Object[]{id});
    }

    private static String liveRoom() {
        Object e = Mod.staticCall("livemap.LiveMapFeature", "currentRoomEntry");
        return e == null ? "none" : String.valueOf(Mod.field(e, "name"));
    }

    /** Standing room two or three blocks inside the room's doorway, which the floor turns east. */
    private static Vec3 doorway(Minecraft mc, String room) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int r = SimAcDomeLever1128Tests.roomNamed(layout, room);
        int[] cr = r < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
        if (cr == null) {
            return null;
        }
        BlockPos middle = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{15, 69, 15, cr});
        for (int in = 13; in >= 10; in--) {
            for (int dy : new int[]{0, 1, -1, 2, -2, 3}) {
                BlockPos p = middle.offset(in, dy, 0);
                if (mc.level.getBlockState(p.below()).isCollisionShapeFullBlock(mc.level, p.below())
                        && mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty()
                        && mc.level.getBlockState(p.above()).getCollisionShape(mc.level, p.above()).isEmpty()) {
                    return Vec3.atBottomCenterOf(p);
                }
            }
        }
        return null;
    }

    /** Auto Puzzles with only this room's auto (and its solver) on. */
    private static void puzzle(Case c, boolean on) {
        Object auto = ModUnderTest.config(Mod.ROOT + PUZZLES);
        for (String s : new String[]{"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled", "setAutoBeamsEnabled",
                "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoTicTacToeEnabled", "setAutoIceFillEnabled",
                "setAutoBoulderEnabled", "setAutoTeleportMazeEnabled", "setTicTacToeAuraChestEnabled", "setIceFillAdaptive"}) {
            ModUnderTest.set(auto, s, false);
        }
        ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", on);
        ModUnderTest.set(auto, "setEtherwarpReposition", true);
        ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
        ModUnderTest.set(auto, "setIceFillDelayTicks", 2);
        ModUnderTest.set(auto, c.setter, on);
        Object solver = ModUnderTest.config(Mod.ROOT + "puzzlesolvers." + c.solver);
        ModUnderTest.set(solver, "setEnabled", on);
        if ("Ice Fill".equals(c.room)) {
            ModUnderTest.set(solver, "setOptimizedPath", false);
        }
        ModUnderTest.set(auto, "setAutoBlazeSecretEnabled", on && blaze(c));
        boolean weirdos = c.room.endsWith("Weirdos");
        ModUnderTest.set(auto, "setWeirdosTalkToNpcs", on && weirdos);
        ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "autosecret.AutoSecretConfig"), "setLeaveTicTacToe", false); // he stays for all of his moves
        // Their trips to the chest and to the three weirdos.
        ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "livemap.LiveMapConfig"), "setInteractiveMapEnabled", on && (blaze(c) || weirdos));
    }

    private static void off(ClientGameTestContext ctx, Case c) {
        ctx.runOnClient(mc -> {
            tapOff();
            room = null;
            HIDDEN.clear();
            puzzle(c, false);
            if (his(c)) {
                Mod.setField(SPEED, "remembered", -1);
            }
            if (mc.getConnection() != null) {
                Latency.remove();
            }
        });
    }

    private static void tapOn() {
        synchronized (WIRE) {
            WIRE.clear();
        }
        prevTap = PacketTrace.tap;
        Consumer<Packet<?>> chain = prevTap;
        PacketTrace.tap = p -> {
            if (chain != null) {
                chain.accept(p);
            }
            String s = describe(p);
            if (s != null) {
                synchronized (WIRE) {
                    WIRE.add(s);
                }
            }
        };
        tapped = true;
    }

    private static void tapOff() {
        if (tapped) {
            PacketTrace.tap = prevTap;
            tapped = false;
        }
    }

    private static String describe(Packet<?> p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (p instanceof ServerboundClientTickEndPacket) {
            return String.format(Locale.ROOT, "end %.2f %.2f %.2f", mc.player.getX(), mc.player.getY(), mc.player.getZ()) + blazeRow(mc);
        }
        if (p instanceof ServerboundUseItemPacket) {
            return "use " + held(mc);
        }
        if (HxAttack.is(p)) {
            return "hit with " + held(mc);
        }
        if (p instanceof ServerboundUseItemOnPacket u) {
            BlockPos at = McPackets.useItemOnHitResult(u).getBlockPos();
            Block b = mc.level.getBlockState(at).getBlock();
            if ((b instanceof ChestBlock || b instanceof ButtonBlock) && here(at)) {
                return "click " + (b instanceof ChestBlock ? "chest " : "button ") + at.toShortString() + " with " + held(mc);
            }
        }
        return null;
    }

    private static String held(Minecraft mc) {
        ItemStack stack = mc.player.getMainHandItem();
        return stack.isEmpty() ? "an empty hand" : String.valueOf(ModUnderTest.staticCall("com.killer560.hub.util.ItemNbt", "skyblockId",
                new Class<?>[]{ItemStack.class}, new Object[]{stack}));
    }

    private static void println(String label, String s) {
        System.out.println("[" + label + "] " + s);
    }
}
