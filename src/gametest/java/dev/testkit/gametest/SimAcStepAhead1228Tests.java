package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 1228-sim-ac-stepahead (mod roomkill-worst-1228): two starred zombies in line on a flat arena, 17 and 26 blocks off. The
 * room's kill plan is a trip onto the first and a cast across to the second; the planner is asked to keep a plan that only
 * ties with the old choice ({@code keepNextAsk}, what it does after a correction), so that plan is taken. Asserted from both
 * ends, twice: once the first cast has gone ahead of its landing, the next trip leaves from that landing in flight instead of
 * waiting for it to turn and cast across, and both zombies die. An origin jar casts across 5 ticks later: FAIL.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStepAhead1228Tests implements FabricClientGameTest {

    private static final String NAME = "1228-sim-ac-stepahead";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final int ROUNDS = 4;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (room, pad, mob, refused) -> rounds(ctx, room, pad.offset(6, 0, 0), refused));
    }

    private static void rounds(ClientGameTestContext ctx, SimAutoClearTests.Room room, BlockPos mid, List<String> failures) {
        server(ctx, () -> {
            var level = Minecraft.getInstance().getSingleplayerServer().overworld();
            for (BlockPos p : BlockPos.betweenClosed(mid.offset(-14, -1, -7), mid.offset(14, 3, 7))) {
                level.setBlock(p, (p.getY() < mid.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
            }
        });
        List<String> rows = new ArrayList<>();
        int planned = 0;
        int ahead = 0;
        for (int w = 0; w < ROUNDS; w++) {
            int side = w % 2 == 0 ? 1 : -1;
            int z = w < 2 ? -3 : 3;
            Vec3 from = Vec3.atBottomCenterOf(mid.offset(-13 * side, 0, z));
            server(ctx, () -> Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0)
                    .teleportTo(from.x, from.y, from.z));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                    new Class<?>[]{String.class}, new Object[]{room.name()}));
            UUID[] near = SimAcStraySolved1129Tests.spawn(ctx, room.name(), mid.offset(4 * side, 0, z));
            UUID[] far = SimAcStraySolved1129Tests.spawn(ctx, room.name(), mid.offset(13 * side, 0, z));
            if (near == null || far == null) {
                failures.add("setup: could not spawn the zombies");
                return;
            }
            long mark = LogTap.mark();
            keepTies(ctx);
            SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME, () -> ModUnderTest.staticCall(
                    AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                    new Object[]{room.name(), (Runnable) () -> { }, (Consumer<String>) m -> { }}), t -> keepTies(ctx));
            List<String> log = LogTap.since(mark);
            boolean across = log.stream().anyMatch(l -> l.contains("[AutoClear] kill plan for ") && l.contains("cast across"));
            boolean went = log.stream().anyMatch(l -> l.contains("[AutoClear] etherwarp toward ")
                    && l.contains("from the landing in flight"));
            boolean dead = ctx.computeOnClient(mc -> !SimAcLooking1127.aliveOnClient(mc, near[0])
                    && !SimAcLooking1127.aliveOnClient(mc, far[0]));
            planned += across ? 1 : 0;
            ahead += across && went ? 1 : 0;
            rows.add("round " + w + ": plan with a cast across " + across + ", went on in flight " + went + ", " + r.ticks
                    + " ticks, dead " + dead);
            log.stream().filter(l -> l.contains("kill plan for ") || l.contains("(room plan)") || l.contains("etherwarp toward "))
                    .forEach(l -> System.out.println("[" + NAME + "]   " + l));
            if (!dead) {
                failures.add("round " + w + ": a zombie lived");
            }
        }
        System.out.println("[" + NAME + "] " + room.name() + ": " + rows);
        if (planned < 2) {
            failures.add("setup: only " + planned + " round(s) took a plan with a cast across: " + rows);
        } else if (ahead < planned) {
            failures.add("the next trip waited for the landing in " + (planned - ahead) + " of " + planned + " rounds: " + rows);
        }
    }

    private static void keepTies(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Field f = Class.forName(AUTO).getDeclaredField("keepNextAsk");
                f.setAccessible(true);
                f.setBoolean(null, true);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void server(ClientGameTestContext ctx, Runnable task) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            task.run();
            done.set(true);
        }));
        ctx.waitFor(mc -> done.get() != null, 200);
    }
}
