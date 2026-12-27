package dev.testkit.gametest;

import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1223-sim-ac-impact-answer</b> (mod mana-nohit-1223; his 12-23 runs: 227 of 323 repeats of a Wither Impact on one spot
 * left before the server had answered the last cast, 183 of them hit nothing, 120 mana each). The sim answers within a
 * tick or two, so the whole inbound stream is held {@value #PING_MS} ms. On the flat arena, all in his blast:
 * <ol>
 * <li>one zombie, to teach what a cast does (the hit line);</li>
 * <li>three zombies: exactly one cast, and the clear ends no later than {@value #MAX_KILL_TICKS} ticks after it;</li>
 * <li>the same named Lost Adventurer (a miniboss), through three casts: every {@value #REPEAT} ticks, not held.</li>
 * </ol>
 * An origin jar sends two or three casts in round 2. A repeat that is held, and the mob that lives: {@link
 * SimAcCastLeave1223Tests}, which shares the rounds here.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcImpactAnswer1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-impact-answer";
    static final int PING_MS = 150;
    static final int REPEAT = 2;
    private static final int MAX_KILL_TICKS = 6;
    static final int MAX_SECOND_GAP = 7;
    /** Ticks the deaths of the last cast have to show, after a clear that ended before them. */
    private static final int SETTLE_TICKS = 15;
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String BLAST_LOG = "[Sim] Wither Impact at";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (room, pad, mob, failures) -> {
            ctx.runOnClient(mc -> Latency.install(PING_MS));
            try {
                ctx.waitTicks(20);
                clear(ctx, room.name(), "teach", place(ctx, room.name(), null, failures, pad.offset(2, 0, 0)), 0).dead(failures);
                Round kill = clear(ctx, room.name(), "three", place(ctx, room.name(), null, failures, pad.offset(2, 0, 0),
                        pad.offset(0, 0, 2), pad.offset(0, 0, -2)), 0);
                kill.dead(failures);
                if (kill.uses.size() != 1) {
                    failures.add("three zombies took " + kill.uses.size() + " casts, not 1: " + kill);
                }
                if (!kill.uses.isEmpty() && kill.ticks - kill.uses.get(0) > MAX_KILL_TICKS) {
                    failures.add("the kill took " + (kill.ticks - kill.uses.get(0)) + " ticks from its cast: " + kill);
                }
                Round boss = clear(ctx, room.name(), "miniboss", place(ctx, room.name(), "Lost Adventurer", failures,
                        pad.offset(2, 0, 0)), 3);
                boss.dead(failures);
                boss.everyTwoTicks(failures);
            } finally {
                ctx.runOnClient(mc -> Latency.remove());
            }
        });
    }

    /** One clear: the ticks its uses left on, the ticks it took, those a repeat was held, and the mobs left to a cast. */
    static final class Round {
        final String name;
        final List<Integer> uses = new ArrayList<>();
        int ticks;
        int held;
        int left;
        /** Of those, the ones found still standing (some after the clear), and the clear's tick that first told, -1 none. */
        int survivors;
        int survivorAt = -1;
        String done;
        List<String> mobs;

        Round(String name) {
            this.name = name;
        }

        int gap(int i) {
            return uses.size() <= i ? Integer.MAX_VALUE : uses.get(i) - uses.get(i - 1);
        }

        void dead(List<String> failures) {
            if (!"done".equals(done) || mobs.isEmpty() || mobs.stream().anyMatch(s -> !"dead".equals(s))) {
                failures.add("round " + name + " did not kill its mobs: " + this);
            }
        }

        /** A miniboss through three casts: no cast waits for the answer to the one before. */
        void everyTwoTicks(List<String> failures) {
            if (uses.size() < 3 || gap(1) != REPEAT || gap(2) != REPEAT || held != 0) {
                failures.add("a miniboss was not cast at every " + REPEAT + " ticks: " + this);
            }
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s: casts on ticks %s, ended (%s) on tick %d, repeats held for %d tick(s), %d mob(s)"
                    + " left to a cast, %d of them lived (first told on tick %d), after it %s", name, uses, done, ticks, held,
                    left, survivors, survivorAt, mobs);
        }
    }

    /** A starred zombie at each of {@code spots} in {@code room}, uncleared again; the first is a miniboss by {@code named}. */
    static List<SimAutoClearTests.Placed> place(ClientGameTestContext ctx, String room, String named, List<String> failures,
                                                BlockPos... spots) {
        SimAcHopTurn1128Tests.onlyMobsEndIt(ctx, room);
        List<SimAutoClearTests.Placed> mobs = SimAutoClear1020Tests.spawnAt(ctx, room, List.of(spots));
        if (mobs.size() != spots.length) {
            failures.add("setup: spawned " + mobs.size() + " of " + spots.length + " zombies");
        } else if (named != null) {
            onServer(ctx, mobs.get(0), e -> e.setCustomName(Component.literal(named)));
        }
        ctx.waitTicks(20);
        return mobs;
    }

    /** One handed-over clear of {@code room}, as Auto Secret calls it; the first of {@code mobs} lives through {@code lives} blasts. */
    static Round clear(ClientGameTestContext ctx, String room, String label, List<SimAutoClearTests.Placed> mobs, int lives) {
        Round out = new Round(label);
        if (mobs.isEmpty()) {
            out.mobs = List.of();
            return out;
        }
        if (lives > 0) {
            onServer(ctx, mobs.get(0), e -> dev.testkit.compat.McEntities.setInvulnerable(e, true));
            ctx.waitTicks(3);
        }
        int held0 = SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld");
        int left0 = SimAcHopTurn1128Tests.counter(ctx, "castLeaves");
        int lived0 = SimAcHopTurn1128Tests.counter(ctx, "castSurvivors");
        long mark = LogTap.mark();
        boolean[] mortal = {lives == 0};
        AtomicReference<String> end = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME + " " + label, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> end.set("done"), (Consumer<String>) end::set}), t -> {
            SimAcHopTurn1128Tests.onlyMobsEndIt(ctx, room);
            while (out.uses.size() < PacketWatch.itemUses()) {
                out.uses.add(t);
            }
            if (out.survivorAt < 0 && SimAcHopTurn1128Tests.counter(ctx, "castSurvivors") > lived0) {
                out.survivorAt = t;
            }
            if (!mortal[0] && LogTap.since(mark).stream().filter(l -> l.contains(BLAST_LOG)).count() >= lives) {
                mortal[0] = true;
                onServer(ctx, mobs.get(0), e -> dev.testkit.compat.McEntities.setInvulnerable(e, false));
            }
        });
        out.ticks = r.ticks;
        out.done = end.get();
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));   // the sim says again whether it is cleared
        ctx.waitTicks(SETTLE_TICKS);
        out.held = SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld") - held0;
        out.left = SimAcHopTurn1128Tests.counter(ctx, "castLeaves") - left0;
        out.survivors = SimAcHopTurn1128Tests.counter(ctx, "castSurvivors") - lived0;
        out.mobs = List.copyOf(SimAutoClearTests.aliveReport(ctx, mobs).values());
        System.out.println("[" + NAME + "] RESULT " + out);
        return out;
    }

    /** Changes a mob on the server thread. */
    static void onServer(ClientGameTestContext ctx, SimAutoClearTests.Placed mob, Consumer<Entity> change) {
        UUID id = mob.id();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var e = server.overworld().getEntity(id);
                if (e != null) {
                    change.accept(e);
                }
            });
        });
    }
}
