package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static dev.testkit.gametest.Ap3RuntimeTests.FLOOR;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;

/**
 * mod burn1212-flake1600 - ShortWalk at high speed (flake 1204-sim-blazewalk-higher): one full key press moves him further
 * than the arrival window is wide, so a walk to a block 1-3 away walked back and forth over it until it ended STUCK. Each
 * walk here must end ARRIVED on the block, and at least one must have sneaked its last steps (the fix acted). GrimAC on.
 */
final class ShortWalkFine1212Cases {

    private ShortWalkFine1212Cases() {
    }

    private static final String WALK = "pathfinding.ShortWalk";
    private static final double[] DISTANCES = {1.1, 1.4, 1.7, 2.0, 2.3, 2.6, 2.9, 3.2};
    private static final int ROD_A = 7;
    private static final int ROD_B = 8;

    /** Run at the start of each client tick, where the mod's own walkers tick. */
    private static volatile Runnable drive;
    private static boolean hooked;

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped("1212-shortwalk-fine-600", "ShortWalk is cheat-only (legit jar)");
            Scenario.skipped("1212-shortwalk-fine-same-use", "ShortWalk is cheat-only (legit jar)");
            Scenario.skipped("1212-shortwalk-fine-same-swap", "ShortWalk is cheat-only (legit jar)");
            return;
        }
        s.test("1212-shortwalk-fine-600", c -> run(c, null));
        s.test("1212-shortwalk-fine-same-use", c -> run(c, SameTick.Act.USE_CLICK));
        s.test("1212-shortwalk-fine-same-swap", c -> run(c, SameTick.Act.SWAP));
    }

    private static void run(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                Runnable r = drive;
                if (r != null) {
                    r.run();
                }
            });
        }
        c.server().command("attribute @p minecraft:movement_speed base set 0.60");
        double z = Math.floor(Ap3RuntimeTests.lane()) + 0.5;
        int gx = LANE_X0 + 20;
        BlockPos goal = new BlockPos(gx, FLOOR + 1, (int) Math.floor(z));
        List<String> fails = new ArrayList<>();
        int[] sneaked = {0};
        SameTick st = null;
        if (act != null) {
            c.server().command("item replace entity @p hotbar." + ROD_A + " with minecraft:blaze_rod");
            c.server().command("item replace entity @p hotbar." + ROD_B + " with minecraft:blaze_rod");
            ctx.waitTicks(3);
            onClient(ctx, mc -> {
                mc.player.getInventory().setSelectedSlot(ROD_A);
                return null;
            });
        }
        try {
            if (act != null) {
                st = onClient(ctx, mc -> SameTick.start(act, 2, p -> p instanceof
                        net.minecraft.network.protocol.game.ServerboundMovePlayerPacket && drive != null, ROD_A, ROD_B));
            }
            for (double d : DISTANCES) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.3f %d %.3f -90 0", gx + 0.5 - d, FLOOR + 1, z));
                c.server().sync(20);
                ctx.waitTicks(10);
                String[] status = {null};
                int[] ticks = {0};
                onClient(ctx, mc -> {
                    Object plan = Mod.staticCall(WALK, "plan", mc.level, mc.player, goal, null);
                    if (plan == null) {
                        status[0] = "NO_PLAN";
                        return null;
                    }
                    Mod.staticCall(WALK, "start", plan, "testkit");
                    drive = () -> step(Minecraft.getInstance(), status, ticks);
                    return null;
                });
                for (int i = 0; i < 60 && status[0] == null; i++) {
                    ctx.waitTick();
                    if (onClient(ctx, mc -> mc.player.input.keyPresses.shift())) {
                        sneaked[0]++;
                    }
                }
                drive = null;
                onClient(ctx, mc -> {
                    Mod.staticCall(WALK, "stop", "testkit done");
                    return null;
                });
                ctx.waitTicks(5);
                double off = onClient(ctx, mc -> Math.hypot(mc.player.getX() - (gx + 0.5), mc.player.getZ() - z));
                c.note(String.format(Locale.ROOT, "from %.1f: %s after %d tick(s), %.2f from the block's center", d,
                        status[0], ticks[0], off));
                if (!"ARRIVED".equals(status[0]) || off > 0.6) {
                    fails.add(String.format(Locale.ROOT, "from %.1f: %s, %.2f off", d, status[0], off));
                }
            }
        } finally {
            drive = null;
            if (st != null) {
                SameTick done = st;
                onClient(ctx, mc -> {
                    done.close();
                    return null;
                });
            }
            onClient(ctx, mc -> {
                Mod.staticCall(WALK, "stop", "testkit done");
                return null;
            });
            c.server().command("attribute @p minecraft:movement_speed base set 0.10");
            c.server().command("clear @p minecraft:blaze_rod");
            c.server().sync(20);
        }
        c.note("ticks with sneak held: " + sneaked[0]);
        if (st != null) {
            c.note(st.report());
            String why = st.verdict("shortwalk " + act, false);
            c.check(why == null, why);
        }
        if (!fails.isEmpty()) {
            throw new AssertionError(String.join("; ", fails));
        }
        c.check(sneaked[0] > 0, "no walk needed the fine finish - nothing tested");
    }

    private static void step(Minecraft mc, String[] status, int[] ticks) {
        if (status[0] != null) {
            return;
        }
        Consumer<Float> turn = yaw -> mc.player.setYRot(yaw);
        Object s = Mod.staticCall(WALK, "tick", mc.level, mc.player, turn);
        ticks[0]++;
        if (!"WALKING".equals(String.valueOf(s))) {
            status[0] = String.valueOf(s);
            Mod.staticCall(WALK, "stop", status[0]);
        }
    }
}
