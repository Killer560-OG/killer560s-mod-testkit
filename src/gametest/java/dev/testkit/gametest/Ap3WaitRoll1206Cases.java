package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import static dev.testkit.gametest.Ap3RuntimeTests.EXEC;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;

/**
 * s4stop-1206 (killer560 12-06: at the S4 wall he sits charging, no brake; a full bank rolls one tick at a time until the
 * phase ends, then he runs on at full speed). A Run with the phase suffix, a 12-tick Blink Charge and a Blink Release share
 * one box on the lane. He must stay on the spot with his speed kept for a 60-tick wait (past the 12 banked, so the bank
 * rolls for ~2.4 s), never bank past 12, and the shot after the phase must start at his kept speed. GrimAC clean (Session;
 * also on an experimental checkout). The -use / -swap / -tp variants put his own action into every tick of the wait.
 */
final class Ap3WaitRoll1206Cases {

    private static final String MAXOR = "com.killer560.hub.maxor.MaxorCrystalsFeature";
    private static final int ROD_A = 7, ROD_B = 8;

    private Ap3WaitRoll1206Cases() {
    }

    static void register(Session s) {
        s.test("1206-ap3-wait-roll", c -> roll(c, null));
        s.test("1206-ap3-wait-roll-use", c -> roll(c, SameTick.Act.USE_KEY));
        s.test("1206-ap3-wait-roll-swap", c -> roll(c, SameTick.Act.SWAP));
        s.test("1206-ap3-wait-roll-tp", c -> roll(c, SameTick.Act.TP));
        s.test("1206-ap3-wait-roll-long", c -> roll(c, null, 240)); // a 12 s wait: no position goes out in it
    }

    private static void active(Session c, int n) {
        c.server().command("tellraw @a \"" + n + "/2 Energy Crystals are now active!\"");
        c.server().sync(20);
        c.ctx().waitTicks(3);
    }

    private static void roll(Session c, SameTick.Act act) {
        roll(c, act, 60);
    }

    private static void roll(Session c, SameTick.Act act, int waitTicks) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 Blink is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().command("effect give @p minecraft:saturation 30 10 true");
        if (act != null) {
            c.server().command("item replace entity @p hotbar." + ROD_A + " with minecraft:blaze_rod");
            c.server().command("item replace entity @p hotbar." + ROD_B + " with minecraft:blaze_rod");
            c.server().sync(20);
            onClient(ctx, mc -> {
                mc.player.getInventory().setSelectedSlot(ROD_A);
                return null;
            });
        }
        double z = Ap3RuntimeTests.lane();
        boolean gate = Ap3ShotSteer1027Cases.blinkOn(ctx);
        onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
        long mark = LogTap.mark();
        double bx = LANE_X0 + 8.0;
        SameTick st = null;
        try {
            active(c, 1); // a phase finished before he arrives does not open the wait
            Object wait = node("RUN", bx, z, -90f, 0f, 2.0, 2.0);
            set(wait, "phaseWait", true);
            Object charge = node("BLINK_CHARGE", bx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 12);
            Object release = node("BLINK_RELEASE", bx, z, 0f, 0f, 2.0, 2.0);
            Object stop = node("STOP", LANE_X0 + 30.5, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, Ap3RuntimeTests.runNode(z), wait, charge, release, stop);
            c.waitUntil("the phase wait to hold", mc -> ModUnderTest.staticCall(EXEC, "leapGateNode") == wait, 80);
            ctx.waitTick();
            double[] a = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getDeltaMovement().horizontalDistance()});
            if (act != null) {
                Predicate<Packet<?>> feature = p -> p instanceof ServerboundClientTickEndPacket;
                st = onClient(ctx, mc -> SameTick.start(act, act == SameTick.Act.USE_KEY ? 2 : 1, feature, ROD_A, ROD_B));
            }
            double drift = 0;
            int maxBank = 0;
            for (int t = 0; t < waitTicks; t++) {
                if (act == SameTick.Act.TP && t % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // an in-place teleport he answers inside the wait
                }
                ctx.waitTick();
                double[] p = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ(),
                        ((Number) Mod.staticCall("blink.BlinkCharge", "banked")).intValue()});
                drift = Math.max(drift, Math.hypot(p[0] - a[0], p[1] - a[1]));
                maxBank = Math.max(maxBank, (int) p[2]);
            }
            if (st != null) {
                SameTick.judge(c, st, "his " + act + " during the rolling wait", SameTick.Expect.ACTED);
                st = null;
            }
            long rolled = onClient(ctx, mc -> ((Number) Mod.staticCall("blink.BlinkCharge", "rolledTicks")).longValue());
            active(c, 2);
            double x0 = onClient(ctx, mc -> mc.player.getX());
            for (int t = 0; t < 80; t++) {
                ctx.waitTick();
                boolean fired = !Ap3ShotSteer1027Cases.logSince(mark, ": fired ").isEmpty();
                if (fired) {
                    break;
                }
            }
            List<String> lines = Ap3ShotSteer1027Cases.logSince(mark, "blink");
            lines.stream().filter(l -> l.contains("[AP3]") || l.contains("rolling")).limit(40).forEach(l -> c.note("  " + l));
            String fire = lines.stream().filter(l -> l.contains(": fired ")).findFirst().orElse("");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("fired ([0-9]+) tick.s., moved ([0-9.]+) blocks").matcher(fire);
            boolean shot = m.find();
            double moved = shot ? Double.parseDouble(m.group(2)) : -1;
            int ticks = shot ? Integer.parseInt(m.group(1)) : 0;
            c.note(String.format(Locale.ROOT, "speed kept %.4f, drift %.4f over the wait, max bank %d, rolled %d, shot %d tick(s) %.3f blocks "
                    + "(%.3f a tick), x at release %.3f", a[2], drift, maxBank, rolled, ticks, moved, ticks == 0 ? 0 : moved / ticks, x0));
            c.check(lines.stream().anyMatch(l -> l.contains("charge started") && l.contains("momentum frozen")
                    || l.contains("charge started under the wait")), "the charge did not keep his momentum");
            c.check(a[2] > 0.15, "his speed was not kept into the wait (" + a[2] + ")");
            c.check(act != null && act != SameTick.Act.TP || drift < 0.05, "he moved " + drift + " during the wait");
            c.check(rolled > 0, "the bank never rolled (the case did not act)");
            c.check(maxBank > 0 && maxBank <= 12, "the bank went past the node's 12 (max " + maxBank + ")");
            // a teleport answer sends the bank first, so after his last TP it holds only the ticks since
            c.check(act == SameTick.Act.TP ? ticks > 0 && ticks <= 12 : ticks == 12, "the shot did not fire the 12 banked ticks: " + fire);
            c.check(act != null && act != SameTick.Act.TP || moved / Math.max(1, ticks) >= a[2] * 0.95, "the shot did not start at his kept speed");
        } finally {
            if (st != null) {
                SameTick s2 = st;
                onClient(ctx, mc -> {
                    s2.close();
                    return null;
                });
            }
            onClient(ctx, mc -> ModUnderTest.staticCall(MAXOR, "reset"));
            Ap3ShotSteer1027Cases.blinkOff(ctx, gate);
        }
    }
}
