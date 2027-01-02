package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;

import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.CONFIG;
import static dev.testkit.gametest.Ap3RuntimeTests.FLOOR;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;
import static dev.testkit.gametest.Ap3RuntimeTests.setChain;

/**
 * mod ap3-edge-nojump-0101: a RUN node with the edge modifier on the F7 stair ledge (P3, x 68..72 z 127, real states): the
 * upper floor, a 0.5 deep half-step, then a long drop. At speed 500 the half-step is crossed inside one tick, and he must
 * still jump. Each case starts at several distances so the ledge is met at every phase of the tick.
 * <ul>
 *   <li>0101-ap3-edge-step: every start whose run enters the edge node's box on the floor jumps (at full speed a 0.5 box
 *   can also be stepped over between two ticks: that node never fires, in either jump mode).</li>
 *   <li>0101-ap3-edge-step-same-use / -swap / -attack: the same with his own right click / scroll / left click in every
 *       tick: a GrimAC tick carries both the jump input and his packet, and GrimAC says nothing.</li>
 * </ul>
 */
final class Ap3EdgeStep0101Cases {

    private Ap3EdgeStep0101Cases() {
    }

    /** {x, y, z, state} of the ledge as the sim's P3 arena has it. */
    private static final Object[][] LEDGE = {
            {68, 107, 124, "minecraft:stone_brick_stairs[facing=east,half=top,shape=straight,waterlogged=false]"},
            {69, 107, 124, "minecraft:stone_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]"},
            {71, 107, 124, "minecraft:stone_bricks"},
            {72, 107, 124, "minecraft:stone_bricks"},
            {68, 107, 125, "minecraft:stone_brick_stairs[facing=east,half=top,shape=straight,waterlogged=false]"},
            {69, 107, 125, "minecraft:stone_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]"},
            {68, 107, 126, "minecraft:stone_brick_stairs[facing=east,half=top,shape=straight,waterlogged=false]"},
            {69, 107, 126, "minecraft:stone_brick_stairs[facing=south,half=top,shape=inner_right,waterlogged=false]"},
            {70, 107, 126, "minecraft:stone_brick_stairs[facing=south,half=top,shape=straight,waterlogged=false]"},
            {71, 107, 126, "minecraft:stone_brick_stairs[facing=south,half=top,shape=straight,waterlogged=false]"},
            {72, 107, 126, "minecraft:stone_brick_stairs[facing=south,half=top,shape=straight,waterlogged=false]"},
            {68, 107, 127, "minecraft:stone_brick_stairs[facing=east,half=top,shape=outer_left,waterlogged=false]"},
            {69, 107, 127, "minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]"},
            {70, 107, 127, "minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]"},
            {71, 107, 127, "minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]"},
            {72, 107, 127, "minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]"},
            {68, 108, 124, "minecraft:stone_brick_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]"},
            {69, 108, 124, "minecraft:stone_brick_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]"},
            {71, 108, 124, "minecraft:stone_bricks"},
            {72, 108, 124, "minecraft:stone"},
            {68, 108, 125, "minecraft:stone_brick_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]"},
            {69, 108, 125, "minecraft:stone_brick_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]"},
            {68, 108, 126, "minecraft:stone_brick_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]"},
            {69, 108, 126, "minecraft:stone_brick_stairs[facing=west,half=bottom,shape=inner_left,waterlogged=false]"},
            {70, 108, 126, "minecraft:stone_brick_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]"},
            {71, 108, 126, "minecraft:stone_brick_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]"},
            {72, 108, 126, "minecraft:stone_brick_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]"},
            {68, 108, 127, "minecraft:stone_brick_stairs[facing=east,half=bottom,shape=outer_left,waterlogged=false]"},
            {69, 108, 127, "minecraft:stone_brick_stairs[facing=north,half=bottom,shape=outer_left,waterlogged=false]"},
            {70, 108, 127, "minecraft:stone_brick_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]"},
            {71, 108, 127, "minecraft:stone_brick_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]"},
            {72, 108, 127, "minecraft:stone_brick_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]"},    };

    static void register(Session s) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped("0101-ap3-edge-step", "AP3 is cheat-only (legit jar)");
            return;
        }
        s.test("0101-ap3-edge-step", c -> run(c, null));
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE_KEY, SameTick.Act.SWAP, SameTick.Act.ATTACK}) {
            s.test("0101-ap3-edge-step-same-" + (a == SameTick.Act.USE_KEY ? "use" : a.name().toLowerCase(Locale.ROOT)),
                    a != SameTick.Act.ATTACK ? c -> run(c, a) : c -> SameTickActs.tries(c, () -> run(c, a)));
        }
    }

    private static void cmd(Session c, String f, Object... a) {
        c.server().command(String.format(Locale.ROOT, f, a));
    }

    private static void run(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        int dx = LANE_X0 - 56;
        int dy = FLOOR + 6 - 108;
        int dz = (int) Math.floor(z) - 126;
        double top = 109 + dy;
        for (Object[] b : LEDGE) {
            cmd(c, "setblock %d %d %d %s", (int) b[0] + dx, (int) b[1] + dy, (int) b[2] + dz, b[3]);
        }
        cmd(c, "attribute @p minecraft:movement_speed base set 0.5");
        cmd(c, "effect give @p minecraft:resistance infinite 4 true");
        boolean strafeWas = (Boolean) onClient(ctx, mc -> {
            Object cfg = ModUnderTest.config(CONFIG);
            boolean was = (Boolean) ModUnderTest.call(cfg, "isStrafe45", new Class<?>[]{}, new Object[]{});
            ModUnderTest.set(cfg, "setStrafe45", true);
            return was;
        });
        SameTick st = null;
        StringBuilder missed = new StringBuilder();
        try {
            if (act != null) {
                Ap3SameTick1105Cases.rods(c);
                st = Ap3SameTick1105Cases.start(c, act, p -> p instanceof ServerboundPlayerInputPacket i && i.input().jump());
                if (act == SameTick.Act.ATTACK) st.digAnywhereWhen(() -> true).armedBy(() -> true); // his swing in the air is counted only when armed
            }
            int fired = 0;
            for (int n = 0; n < 16; n++) {
                // His own start (70.23, 108.5, 125.32) and steps of 0.07 toward node 376.
                double d = n * 0.07;
                onClient(ctx, mc -> {
                    Ap3RuntimeTests.staticCallStop();
                    return null;
                });
                cmd(c, "tp @p %.3f %.3f %.3f 85.2 12", 70.23 - 0.588 * d + dx, 109.05 + dy, 125.32 + 0.809 * d + dz);
                c.server().sync(20);
                ctx.waitTicks(15);
                Object first = node("RUN", 70.5 + dx, 125.5 + dz, 36.149f, 0f, 2.2, 2.2);
                set(first, "y", 108.5 + dy);
                Object edge = node("RUN", 68.0 + dx, 128.0 + dz, 96.749f, 0f, 0.5, 0.5);
                set(edge, "y", top);
                set(edge, "jumpMod", ModUnderTest.enumValue("com.killer560.hub.ap3.Ap3Node$JumpMod", "EDGE"));
                onClient(ctx, mc -> {
                    setChain(first, edge);
                    return null;
                });
                StringBuilder path = new StringBuilder();
                double max = 0;
                boolean jumped = false;
                boolean entered = false;
                for (int t = 0; t < 30 && !jumped; t++) {
                    ctx.waitTick();
                    double[] p = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.onGround() ? 1 : 0});
                    max = Math.max(max, p[1]);
                    jumped = p[1] > top + 0.3;
                    entered |= p[3] > 0 && onClient(ctx, mc -> ((java.util.Set<?>) Ap3RuntimeTests.staticField(
                            "com.killer560.hub.ap3.Ap3Executor", "inside")).contains(edge));
                    path.append(String.format(Locale.ROOT, " %.2f,%.2f,%.2f%s", p[0] - dx, p[1] - dy, p[2] - dz,
                            p[3] > 0 ? "g" : "a"));
                    if (p[1] < top - 3) {
                        break;
                    }
                }
                c.note("start +" + String.format(Locale.ROOT, "%.2f", d) + ": " + (jumped ? "jumped" : entered ? "NO JUMP" : "stepped over the box") + path);
                fired += entered || jumped ? 1 : 0;
                if (entered && !jumped) {
                    missed.append(String.format(Locale.ROOT, " +%.2f", d));
                }
                onClient(ctx, mc -> {
                    Ap3RuntimeTests.staticCallStop();
                    return null;
                });
                ctx.waitTicks(25);
            }
            if (st != null) {
                Ap3SameTick1105Cases.close(c, st);
                SameTick done = st;
                st = null;
                c.note("same tick " + done.report());
                done.check("edge jump", false);
            }
            c.check(fired >= 3, "only " + fired + " start(s) entered the edge node's box: the ledge was not tested");
            c.check(missed.length() == 0, "the edge modifier did not jump from start(s)" + missed);
        } finally {
            Ap3SameTick1105Cases.close(c, st);
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setStrafe45", strafeWas);
                return null;
            });
            cmd(c, "attribute @p minecraft:movement_speed base set 0.1");
            cmd(c, "effect clear @p");
            c.server().command("clear @p minecraft:blaze_rod");
            for (Object[] b : LEDGE) {
                cmd(c, "setblock %d %d %d minecraft:air", (int) b[0] + dx, (int) b[1] + dy, (int) b[2] + dz);
            }
        }
    }
}
