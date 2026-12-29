package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static dev.testkit.gametest.Ap3RuntimeTests.FLOOR;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;
import static dev.testkit.gametest.Ap3RuntimeTests.setChain;

/**
 * 1224-ap3-align-server-echo*: Fast Align from rest beside its point while the server's older copy of his flags (sprint off)
 * lands right after each sprint start ({@code testkit sprintecho}, sent by the server, so GrimAC sees it too; the 1212, 1216
 * and 1203 echo cases write it on the client only). Where the plan stops that sprint on the next tick, vanilla and GrimAC move
 * him at sprint speed for it; putting the sprint back first moved him at walk speed (Simulation .0294, lights run). The mod
 * must have met such a tick, every align must end on its point, and GrimAC must stay silent (Session.test).
 * {@code -same-<use|swap|tp|dig>}: his own action in the same ticks.
 */
final class Ap3ServerEcho1224Cases {

    private static final int TRIALS = 40;
    private static final int ROD_A = 7, ROD_B = 8;

    private Ap3ServerEcho1224Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped("1224-ap3-align-server-echo", "Fast Align's tick-exact plan is cheat-only (legit jar)");
            return;
        }
        s.test("1224-ap3-align-server-echo", c -> run(c, null));
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.TP, SameTick.Act.DIG}) {
            s.test("1224-ap3-align-server-echo-same-" + a.name().toLowerCase(Locale.ROOT), c -> run(c, a));
        }
    }

    private static void run(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        double tx = LANE_X0 + 20.5, tz = Math.floor(Ap3RuntimeTests.lane()) + 0.5, y = FLOOR + 1;
        Random rnd = new Random(1224);
        int oneTickSprints = 0;
        List<String> off = new ArrayList<>();
        long all = LogTap.mark();
        SameTick st = null;
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().command("item replace entity @p hotbar." + ROD_A + " with minecraft:blaze_rod");
        c.server().command("item replace entity @p hotbar." + ROD_B + " with minecraft:blaze_rod");
        c.server().sync(20);
        try {
            c.server().command("testkit sprintecho on");
            c.server().sync(20);
            if (act != null) {
                onClient(ctx, mc -> {
                    mc.player.getInventory().setSelectedSlot(ROD_A);
                    return null;
                });
                st = onClient(ctx, mc -> SameTick.start(act, act == SameTick.Act.DIG ? 2 : 1, p -> p instanceof ServerboundMovePlayerPacket
                        && Boolean.TRUE.equals(dev.testkit.gametest.mod.Mod.staticCall("ap3.Ap3Executor", "isRunning")), ROD_A, ROD_B));
            }
            for (int t = 0; t < TRIALS; t++) {
                onClient(ctx, mc -> {
                    Ap3RuntimeTests.staticCallStop();
                    return null;
                });
                // the lights run's own start first (0.7 / 0.6 off, yaw 117), then spots around it
                double sx = tx + 0.7 + (t == 0 ? 0 : (rnd.nextDouble() - 0.5) * 0.3), sz = tz + 0.6 + (t == 0 ? 0 : (rnd.nextDouble() - 0.5) * 0.3);
                c.server().command(String.format(Locale.ROOT, "tp @p %.4f %.2f %.4f %.3f %d", sx, y, sz, t == 0 ? 117f : rnd.nextFloat() * 360 - 180,
                        act == SameTick.Act.DIG ? 60 : 0));
                c.server().sync(20);
                ctx.waitTicks(8);
                Object align = node("FAST_ALIGN", tx, tz, 0f, 0f, 3.0, 3.0);
                set(align, "y", y);
                onClient(ctx, mc -> {
                    setChain(align);
                    return null;
                });
                List<double[]> tr = new ArrayList<>();
                int sprintTicks = 0;
                for (int i = 0; i < 60; i++) {
                    if (act == SameTick.Act.TP && i % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    ctx.waitTick();
                    tr.add(Align12Cases.sample(ctx, null));
                    if (onClient(ctx, mc -> mc.player.isSprinting())) {
                        sprintTicks++;
                    } else {
                        oneTickSprints += sprintTicks == 1 ? 1 : 0;
                        sprintTicks = 0;
                    }
                    if (tr.size() > 8 && tr.get(tr.size() - 1)[4] == 0 && Align12Cases.same(tr, 5)) {
                        break;
                    }
                }
                double[] e = tr.get(tr.size() - 1);
                if (Math.abs(e[0] - tx) > 2e-4 || Math.abs(e[1] - tz) > 2e-4) {
                    off.add(String.format(Locale.ROOT, "trial %d ended (%+.5f, %+.5f) off the point", t, e[0] - tx, e[1] - tz));
                }
            }
        } finally {
            if (st != null) {
                SameTick done = st;
                onClient(ctx, mc -> {
                    done.close();
                    return null;
                });
            }
            c.server().command("testkit sprintecho off");
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            c.server().command("clear @p minecraft:blaze_rod");
            c.server().sync(20);
        }
        int met = Align12Cases.lines(all, "late copy of his sprint changed").size();
        c.note("sprints of one tick " + oneTickSprints + ", ticks the mod played at the server's speed " + met + ", tick-exact plans "
                + Align12Cases.lines(all, "tick-exact plan").size() + ", handed over " + Align12Cases.lines(all, "tick-exact align handed").size());
        if (st != null) {
            c.note(st.report());
            String why = st.verdict("server echo " + act, false);
            c.check(why == null, why);
        }
        c.check(off.isEmpty(), String.join("; ", off));
        c.check(oneTickSprints > 0, "no align started and stopped a sprint on consecutive ticks - nothing tested");
        c.check(met > 0, "no old flags copy landed between a sprint start and its stop tick - nothing tested");
    }
}
