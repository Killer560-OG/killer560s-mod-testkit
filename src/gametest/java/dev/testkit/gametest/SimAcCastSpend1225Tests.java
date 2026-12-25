package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1225-sim-ac-cast-spend</b> (mod mana-spend-1225; his runs of 12-24 and 12-25: of 227 repeats of a Wither Impact on
 * one spot 119 hit nothing, 110 of them right after a cast that had hit). Inbound held {@value #PING_MS} ms, on the flat arena:
 * <ol>
 * <li>a Lost Adventurer (a miniboss) through two casts with a full bar: a cast every {@value #REPEAT} ticks, none held;</li>
 * <li>then its small damage line, and three zombies: one cast, they are left to it or its repeat is held;</li>
 * <li>three zombies whose tags show no health: one cast, the repeat held;</li>
 * <li>a Lost Adventurer through one cast with a tenth of his mana left: two casts, the second once the first is answered.</li>
 * </ol>
 * An origin jar sends two or three casts in rounds 2 and 3, and three or four in round 4.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcCastSpend1225Tests implements FabricClientGameTest {

    private static final String NAME = "1225-sim-ac-cast-spend";
    private static final int PING_MS = 150;
    private static final int REPEAT = 2;
    /** An answer takes longer than this many ticks at {@link #PING_MS}, so a repeat that waited for one goes later. */
    private static final int BEFORE_ANSWER = 3;
    private static final String BOSS = "Lost Adventurer";
    private static final String BLAST_LOG = "[Sim] Wither Impact at";
    /** What Hypixel says for a cast at a miniboss that takes next to no damage: under the sim zombies' one health. */
    private static final String SMALL_HIT = "Your Implosion hit 1 enemy for 1 damage.";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (room, pad, mob, failures) -> {
            List<BlockPos> three = List.of(pad.offset(2, 0, 0), pad.offset(0, 0, 2), pad.offset(0, 0, -2));
            List<BlockPos> one = List.of(pad.offset(2, 0, 0));
            ctx.runOnClient(mc -> Latency.install(PING_MS));
            try {
                ctx.waitTicks(20);
                bar(ctx, 9301);
                Round boss = round(ctx, room.name(), "miniboss, full bar", one, 2, true, false, null, failures);
                if (boss.uses.size() < 3 || boss.gap(1) != REPEAT || boss.gap(2) != REPEAT || boss.held != 0) {
                    failures.add("a miniboss was not cast at every " + REPEAT + " ticks with a full bar: " + boss);
                }
                once(round(ctx, room.name(), "three after a miniboss", three, 0, false, false, SMALL_HIT, failures), failures);
                once(round(ctx, room.name(), "three with no health read", three, 0, false, true, null, failures), failures);
                bar(ctx, 930);
                Round low = round(ctx, room.name(), "miniboss, low bar", one, 1, true, false, null, failures);
                if (low.uses.size() != 2 || low.gap(1) <= BEFORE_ANSWER || low.held == 0) {
                    failures.add("with little mana left the second cast did not wait for the first one's answer: " + low);
                }
            } finally {
                ctx.runOnClient(mc -> {
                    Latency.remove();
                    Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
                });
            }
        });
    }

    private static void once(Round r, List<String> failures) {
        if (r.uses.size() != 1 || r.held + r.left == 0) {
            failures.add("one cast should have been enough: " + r);
        }
    }

    /** The action bar shows this much of his mana. */
    private static void bar(ClientGameTestContext ctx, int mana) {
        ctx.runOnClient(mc -> Mod.staticCall("playerstats.PlayerStatsFeature", "onActionBar",
                (Object) Component.literal("§c900/900❤     §b" + mana + "/9301✎ Mana")));
        long read = ctx.computeOnClient(mc -> (Long) Mod.staticCall("playerstats.PlayerStatsFeature", "manaNow"));
        if (read != mana) {
            throw new AssertionError("setup: the bar's " + mana + " mana was read as " + read);
        }
    }

    /** One clear: the ticks its uses left on, the ticks it took, those a repeat was held, and the mobs left to a cast. */
    private record Round(String name, List<Integer> uses, int ticks, int held, int left) {
        int gap(int i) {
            return uses.size() <= i ? Integer.MAX_VALUE : uses.get(i) - uses.get(i - 1);
        }

        @Override
        public String toString() {
            return name + ": casts on ticks " + uses + ", done on tick " + ticks + ", repeats held for " + held + " tick(s), "
                    + left + " mob(s) left to a cast";
        }
    }

    /**
     * Clears {@code room} with starred zombies at {@code spots} that live through the first {@code lives} blasts, named as a
     * miniboss ({@code boss}) or with no health on their tags ({@code bare}); {@code line} is said as the clear starts.
     */
    private static Round round(ClientGameTestContext ctx, String room, String label, List<BlockPos> spots, int lives, boolean boss,
                               boolean bare, String line, List<String> failures) {
        SimAcHopTurn1128Tests.onlyMobsEndIt(ctx, room);
        List<SimAutoClearTests.Placed> mobs = SimAutoClear1020Tests.spawnAt(ctx, room, spots);
        List<UUID> ids = mobs.stream().map(SimAutoClearTests.Placed::id).toList();
        List<UUID> tags = new ArrayList<>();
        for (Object o : ctx.computeOnClient(mc -> (List<?>) Mod.staticCall("roomsim.SimMobs", "starredPairs"))) {
            UUID[] pair = (UUID[]) o;
            if (ids.contains(pair[0])) {
                tags.add(pair[1]);
            }
        }
        if (mobs.size() != spots.size() || tags.size() != spots.size()) {
            failures.add("setup: " + mobs.size() + " zombies and " + tags.size() + " tags of " + spots.size() + " for round " + label);
        }
        onServer(ctx, ids, e -> {
            dev.testkit.compat.McEntities.setInvulnerable(e, lives > 0);
            if (boss) {
                e.setCustomName(Component.literal(BOSS));
            }
        });
        if (bare) {
            onServer(ctx, tags, e -> e.setCustomName(Component.literal(" ✯ Zombie ❤")));
        }
        ctx.waitTicks(20);
        int held0 = SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld");
        int left0 = SimAcHopTurn1128Tests.counter(ctx, "castLeaves");
        long mark = LogTap.mark();
        boolean[] mortal = {lives == 0};
        List<Integer> uses = new ArrayList<>();
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME + " " + label, () -> {
            Mod.staticCall("autoclear.AutoClearFeature", "clearRoom", room, (Runnable) () -> done.set("done"),
                    (Consumer<String>) gaveUp::set);
            if (line != null) {
                GhostMobKit.line(net.minecraft.client.Minecraft.getInstance(), line);
            }
        }, t -> {
            SimAcHopTurn1128Tests.onlyMobsEndIt(ctx, room);
            while (uses.size() < PacketWatch.itemUses()) {
                uses.add(t);
            }
            if (!mortal[0] && LogTap.since(mark).stream().filter(l -> l.contains(BLAST_LOG)).count() >= lives) {
                mortal[0] = true;
                onServer(ctx, ids, e -> dev.testkit.compat.McEntities.setInvulnerable(e, false));
            }
        });
        // The sim says again whether the room is cleared, and mobs left to a cast have the time to die.
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimRoomState", "clearRoom", room));
        ctx.waitTicks(20);
        Round out = new Round(label, uses, r.ticks, SimAcHopTurn1128Tests.counter(ctx, "repeatsHeld") - held0,
                SimAcHopTurn1128Tests.counter(ctx, "castLeaves") - left0);
        var alive = SimAutoClearTests.aliveReport(ctx, mobs);
        System.out.println("[" + NAME + "] RESULT " + out + ", mobs " + alive.values() + ", onDone=" + done.get()
                + " onGiveUp=" + gaveUp.get());
        if (done.get() == null || alive.values().stream().anyMatch(s -> !"dead".equals(s))) {
            failures.add("the round did not kill its mobs: " + out);
        }
        return out;
    }

    private static void onServer(ClientGameTestContext ctx, List<UUID> ids, Consumer<net.minecraft.world.entity.Entity> change) {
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
