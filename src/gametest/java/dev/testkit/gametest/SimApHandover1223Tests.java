package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 1223-sim-ap-handover-go (aclt-handover-1223; his ten newest full runs: Auto Secret handed Auto Clear 97 rooms, 532 ticks from
 * there to the first use). On the pinned mob floor of {@link SimAcSpawnFar1202Tests} every wither door is open and he stands at
 * the Entrance, Multi Warp on (Blink, a bank from Auto Charge) and the floor's warp graph ready, as in a run. For each far mob room with known spawn spots Auto Secret is put at the end of a last-node wait with that room to
 * be cleared, so its own START hands the room over; the wire then gives the ticks to the trip's sneak and to its first warps.
 * <p>
 * Asserts: 5 rooms or more measured, each trip gets him into its room, the sneak is in the hand-over's own tick (origin: 2 ticks
 * later), and a burst of 3 warps or more leaves at most {@link #GO_BOUND} ticks after the hand-over (origin: 6).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimApHandover1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ap-handover-go";
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AC = "autoclear.AutoClearFeature";
    private static final String EXEC = "livemap.autoclear.ClearExecutor";
    private static final int ROOMS = 8;
    /** The sneak in tick 0, then the 3 ticks the server must have heard it for: tick 4 is the soonest a burst can go. */
    private static final int GO_BOUND = 5;

    /** What left since the hand-over, in order: shift, up, use@N, end (a tick-end packet, banked ones too). */
    private static final List<String> WIRE = new ArrayList<>();
    private static Consumer<Packet<?>> prevTap;
    /** Real client ticks. A banked burst puts a tick-end after each warp, so the wire's ends cannot bound it. */
    private static volatile int realTick;
    private static boolean counting;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcSpawnFar1202Tests.onFloor(ctx, NAME, (c, failures) -> {
            try {
                SimAcPlanMw1203Tests.setMode(c, "blink");
                body(c, failures);
            } finally {
                SimAcPlanMw1203Tests.setMode(c, "off");
                c.runOnClient(mc -> stop());
                dev.testkit.harness.PacketTrace.tap = prevTap;
            }
        });
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        prevTap = dev.testkit.harness.PacketTrace.tap;
        if (!counting) {
            counting = true;
            ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                    .register(c -> realTick++));
        }
        Vec3 home = SimAcSpawnFar1202Tests.ready(ctx);
        Consumer<Packet<?>> chain = prevTap;
        dev.testkit.harness.PacketTrace.tap = p -> {
            if (chain != null) {
                chain.accept(p);
            }
            String what = p instanceof ServerboundClientTickEndPacket ? "end" : p instanceof ServerboundUseItemPacket ? "use@" + realTick
                    : p instanceof ServerboundPlayerInputPacket in ? in.input().shift() ? "shift" : "up" : null;
            if (what != null) {
                synchronized (WIRE) {
                    WIRE.add(what);
                }
            }
        };
        int measured = 0;
        int there = 0;
        int inTick = 0;
        int bursts = 0;
        int onTime = 0;
        StringBuilder per = new StringBuilder();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (measured >= ROOMS || !r.mob() || ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.boxes(r.name()).isEmpty()
                    || SimAcSpawnFar1202Tests.boxes(r.name()).stream().anyMatch(b -> b.getCenter().distanceTo(home) < 75))) {
                continue;
            }
            int[] tiles = ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.tiles(r.name()));
            SimAcSpawnFar1202Tests.place(ctx, home);
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimRoomState", "clearRoom", r.name()));
            ctx.waitTicks(20);
            SimAutoSecretOptimizeTests.awaitWarmGraph(ctx, NAME);
            // a burst spends banked ticks: he stands until Auto Charge has them
            for (int t = 0; t < 200 && SimAcPlanMw1203Tests.charged(ctx) < 8; t++) {
                ctx.waitTicks(1);
            }
            println("bank before " + r.name() + ": " + SimAcPlanMw1203Tests.charged(ctx));
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> {
                Object l = Mod.staticCall("livemap.DungeonLayout", "capture");
                String here = String.valueOf(Mod.call(l, "name", Mod.call(l, "currentRoom")));
                Mod.setField(AS, "level", mc.level);
                Mod.setField(AS, "pilot", false);
                Mod.setField(AS, "target", r.name());
                Mod.setField(AS, "phaseTicks", 0);
                Mod.setField(AS, "leaveWaitRoom", here);
                Mod.setField(AS, "leaveWaitTicks", 0);
                Mod.setField(AS, "clearAfterWait", r.name());
                Mod.setField(AS, "phase", Mod.enumValue(AS + "$Phase", "AUTO_CLEAR"));
                synchronized (WIRE) {
                    WIRE.clear();
                }
            });
            boolean in = false;
            for (int t = 0; t < 120 && !in; t++) {
                ctx.waitTicks(1);
                in = ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.inside(tiles, mc.player.position()));
            }
            List<String> wire;
            synchronized (WIRE) {
                wire = new ArrayList<>(WIRE);
            }
            ctx.runOnClient(mc -> stop());
            boolean handed = LogTap.since(mark).stream().anyMatch(l -> l.contains("[AutoSecret] handing " + r.name() + " to Auto Clear"));
            int ends = 0;
            int sneak = -1;
            int first = -1;
            int burst = 0;
            String firstUse = null;
            for (String w : wire) {
                if (w.equals("end")) {
                    ends++;
                } else if (w.equals("shift") && sneak < 0) {
                    sneak = ends;
                } else if (w.startsWith("use@")) {
                    if (firstUse == null) {
                        firstUse = w;
                        first = ends;
                    }
                    burst += w.equals(firstUse) ? 1 : 0;
                }
            }
            String row = String.format(Locale.US, "%s, %.0f blocks: handed %s, sneak +%d, first warp +%d, %d in that tick, there %s",
                    r.name(), home.distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(SimAcSpawnFar1202Tests.center(tiles[0]))), handed, sneak, first, burst, in);
            println("ROOM " + row);
            if (!handed || first < 0) {
                failures.add("nothing measured: " + row);
                continue;
            }
            measured++;
            there += in ? 1 : 0;
            inTick += sneak == 0 ? 1 : 0;
            bursts += burst >= 3 ? 1 : 0;
            onTime += burst >= 3 && first <= GO_BOUND ? 1 : 0;
            per.append(" [").append(row).append(']');
        }
        println("RESULT " + measured + " hand-over(s), there " + there + ", sneak in the hand-over's tick " + inTick + ", bursts of 3+ "
                + bursts + ", of them within " + GO_BOUND + " ticks " + onTime);
        if (measured < 5 || bursts < 2) {
            failures.add("only " + measured + " hand-over(s) and " + bursts + " burst(s) measured");
        }
        if (there < measured) {
            failures.add((measured - there) + " trip(s) did not get him into the room:" + per);
        }
        if (inTick < measured - 1) {
            failures.add("the trip's sneak was in the hand-over's own tick only " + inTick + " of " + measured + " times:" + per);
        }
        if (onTime < bursts - 1) {
            failures.add("only " + onTime + " of " + bursts + " burst(s) left within " + GO_BOUND + " ticks of the hand-over:" + per);
        }
    }

    private static void stop() {
        Mod.staticCall(AS, "stop", "test over", true);
        Mod.staticCall(AC, "cancel");
        Mod.staticCall(EXEC, "cancel");
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
