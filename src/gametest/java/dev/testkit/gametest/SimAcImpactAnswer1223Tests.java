package dev.testkit.gametest;

import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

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
 * <li>a zombie the harness lets live through the first cast: the second goes once that is answered, at most
 * {@value #MAX_SECOND_GAP} ticks after it, and kills;</li>
 * <li>the same named Lost Adventurer (a miniboss), through three casts: every {@value #REPEAT} ticks, not held.</li>
 * </ol>
 * An origin jar sends two or three casts in round 2.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcImpactAnswer1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-impact-answer";
    private static final int PING_MS = 150;
    private static final int REPEAT = 2;
    private static final int MAX_KILL_TICKS = 6;
    private static final int MAX_SECOND_GAP = 7;
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String BLAST_LOG = "[Sim] Wither Impact at";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (room, pad, mob, failures) -> {
            ctx.runOnClient(mc -> Latency.install(PING_MS));
            try {
                ctx.waitTicks(20);
                round(ctx, room.name(), "teach", List.of(pad.offset(2, 0, 0)), 0, null, failures);
                Round kill = round(ctx, room.name(), "three", List.of(pad.offset(2, 0, 0), pad.offset(0, 0, 2),
                        pad.offset(0, 0, -2)), 0, null, failures);
                if (kill.uses.size() != 1) {
                    failures.add("three zombies took " + kill.uses.size() + " casts, not 1: " + kill);
                }
                if (kill.held == 0) {
                    failures.add("no repeat was held: " + kill);
                }
                if (!kill.uses.isEmpty() && kill.ticks - kill.uses.get(0) > MAX_KILL_TICKS) {
                    failures.add("the kill took " + (kill.ticks - kill.uses.get(0)) + " ticks from its cast: " + kill);
                }
                Round lives = round(ctx, room.name(), "lives", List.of(pad.offset(2, 0, 0)), 1, null, failures);
                if (lives.uses.size() != 2 || lives.gap(1) > MAX_SECOND_GAP) {
                    failures.add("a zombie that lived through one cast did not get its second within " + MAX_SECOND_GAP
                            + " ticks: " + lives);
                }
                Round boss = round(ctx, room.name(), "miniboss", List.of(pad.offset(2, 0, 0)), 3, "Lost Adventurer", failures);
                if (boss.uses.size() < 3 || boss.gap(1) != REPEAT || boss.gap(2) != REPEAT || boss.held != 0) {
                    failures.add("a miniboss was not cast at every " + REPEAT + " ticks: " + boss);
                }
            } finally {
                ctx.runOnClient(mc -> Latency.remove());
            }
        });
    }

    /** One clear: the ticks its uses left on, the ticks it took, and the ticks a repeat was held. */
    private static final class Round {
        String name;
        final List<Integer> uses = new ArrayList<>();
        int ticks;
        int held;

        int gap(int i) {
            return uses.size() <= i ? Integer.MAX_VALUE : uses.get(i) - uses.get(i - 1);
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s: casts on ticks %s, done on tick %d, repeats held for %d tick(s)", name, uses,
                    ticks, held);
        }
    }

    /** Clears {@code room} with starred zombies at {@code spots} that live through the first {@code lives} blasts. */
    private static Round round(ClientGameTestContext ctx, String room, String label, List<BlockPos> spots, int lives,
                               String named, List<String> failures) {
        Round out = new Round();
        out.name = label;
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));
        List<SimAutoClearTests.Placed> mobs = SimAutoClear1020Tests.spawnAt(ctx, room, spots);
        if (mobs.size() != spots.size()) {
            failures.add("setup: spawned " + mobs.size() + " of " + spots.size() + " zombies for round " + label);
            return out;
        }
        if (lives > 0 || named != null) {
            onServer(ctx, mobs, e -> {
                dev.testkit.compat.McEntities.setInvulnerable(e, lives > 0);
                if (named != null) {
                    e.setCustomName(Component.literal(named));
                }
            });
        }
        ctx.waitTicks(20);
        int held0 = SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld");
        long mark = LogTap.mark();
        boolean[] mortal = {lives == 0};
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME + " " + label, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
            while (out.uses.size() < PacketWatch.itemUses()) {
                out.uses.add(t);
            }
            if (!mortal[0] && LogTap.since(mark).stream().filter(l -> l.contains(BLAST_LOG)).count() >= lives) {
                mortal[0] = true;
                onServer(ctx, mobs, e -> dev.testkit.compat.McEntities.setInvulnerable(e, false));
            }
        });
        out.ticks = r.ticks;
        out.held = SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld") - held0;
        var alive = SimAutoClearTests.aliveReport(ctx, mobs);
        System.out.println("[" + NAME + "] RESULT " + out + ", mobs " + alive.values() + ", onDone=" + done.get()
                + " onGiveUp=" + gaveUp.get());
        if (done.get() == null || alive.values().stream().anyMatch(s -> !"dead".equals(s))) {
            failures.add("round " + label + " did not kill its mobs: " + out);
        }
        ctx.waitTicks(20);
        return out;
    }

    private static void onServer(ClientGameTestContext ctx, List<SimAutoClearTests.Placed> mobs,
                                 Consumer<net.minecraft.world.entity.Entity> change) {
        List<UUID> ids = mobs.stream().map(SimAutoClearTests.Placed::id).toList();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (UUID id : ids) {
                    var e = server.overworld().getEntity(id);
                    if (e != null) {
                        change.accept(e);
                    }
                }
            });
        });
    }
}
