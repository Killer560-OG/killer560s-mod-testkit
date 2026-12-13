package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.FLOOR;
import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;
import static dev.testkit.gametest.SimKit.logSince;

/**
 * mod ap3-auditfix-1210 (audit-1210-ap3, his 2026-12-05 Hypixel log). In the 63-ap3 session (cheat jar, GrimAC on; any flag
 * fails), Blink on.
 * <ul>
 *   <li>1210-ap3-blink-quiet: Hypixel rules on; a full bank is released 3-4 ticks after a teleport (Hypixel's in-place
 *       re-sync), inside the 750 ms quiet time in which Blink holds the shot. AP3 must hold him on the Blink Release node
 *       until the shot can fire (origin finished the node and ran the route on live while the bank stayed held: set back,
 *       bank 20 -> 6), and the node must end within a tick of the quiet time ending.</li>
 *   <li>1210-ap3-fastalign-wall-plain: a RUN slides him along a wall into a Fast Align whose point is on that wall (node #353:
 *       x on the wall face). The tick-exact plan hands off ("against a wall"); the align must land on the point within 13
 *       ticks (origin jittered for ~2 s, its open-ground plans pushing into the wall), at speeds 0.4-0.6 from two
 *       headings.</li>
 *   <li>1210-ap3-fastalign-wall-use / -swap / -tp: the same with his own use, hotbar swap or teleport accept in the align's
 *       ticks; at least one server tick carries both.</li>
 * </ul>
 */
final class Ap3AuditFix1210Cases {

    private static final String CHARGE = "blink.BlinkCharge";
    private static final String CFG = "blink.BlinkConfig";
    private static final String EX = "ap3.Ap3Executor";
    private static final int ROD_A = 7;
    private static final int ROD_B = 8;

    private Ap3AuditFix1210Cases() {
    }

    static void register(Session s) {
        s.test("1210-ap3-blink-quiet", Ap3AuditFix1210Cases::blinkQuiet);
        s.test("1210-ap3-fastalign-wall-plain", c -> wall(c, null));
        s.test("1210-ap3-fastalign-wall-use", c -> wall(c, SameTick.Act.USE));
        s.test("1210-ap3-fastalign-wall-swap", c -> wall(c, SameTick.Act.SWAP));
        s.test("1210-ap3-fastalign-wall-tp", c -> wall(c, SameTick.Act.TP));
    }

    private static String activeType() {
        Object n = Mod.field(EX, "activeNode");
        return n == null ? "none" : String.valueOf(Ap3RuntimeTests.field(n, "type"));
    }

    // ---------------------------------------------------------------------------------------------- 1: blink quiet

    private static void blinkQuiet(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 Blink is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        c.server().sync(20);
        boolean gate = onClient(ctx, mc -> {
            Mod.staticCall("blink.BlinkFeature", "end", "test setup");
            Mod.staticCall(CHARGE, "reset", "test setup");
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
            Mod.setField(CHARGE, "keyHeldForTest", null);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setChargeMode", Mod.enumValue(CFG + "$Mode", "TOGGLE"));
            Mod.set(CFG, "setChargeTicks", 20);
            Mod.set(CFG, "setChargeKeyCode", -1);
            Mod.set(CFG, "setChatMessages", false);
            Mod.setField(CHARGE, "hypixelForTest", Boolean.TRUE);
            return g;
        });
        double cx = LANE_X0 + 10.5;
        double relX = cx + 9;
        Object run = Ap3RuntimeTests.runNode(z);
        Object charge = node("BLINK_CHARGE", cx, z, 0f, 0f, 2.0, 2.0);
        set(charge, "blinkTicks", 0);
        Object run2 = node("RUN", cx, z, -90f, 0f, 2.0, 2.0);
        Object release = node("BLINK_RELEASE", relX, z, 0f, 0f, 2.0, 2.0);
        set(release, "blinkTicks", 0);
        Object stop = node("STOP", relX + 10, z, 0f, 0f, 2.0, 2.0);
        ctx.waitTicks(45);
        long mark = LogTap.mark();
        long shots0 = onClient(ctx, mc -> ((Number) Mod.staticCall(CHARGE, "shots")).longValue());
        StringBuilder trace = new StringBuilder();
        try {
            Ap3RuntimeTests.walkIntoRun(c, z, run, charge, run2, release, stop);
            boolean tpSet = false;
            long tpAt = 0;
            int waitTicks = 0;
            int liveTicks = 0;
            double liveMoved = 0;
            int heldOnNode = 0;
            int shotTick = -1;
            int quietEndTick = -1;
            double[] prev = null;
            for (int t = 0; t < 400; t++) {
                if (!tpSet) {
                    boolean near = onClient(ctx, mc -> mc.player.getX() >= relX - 2.0 && !"BLINK_CHARGE".equals(activeType()));
                    if (near) {
                        // Hypixel's in-place re-sync teleport (it starts the quiet time), as in his log 3 of 3 times.
                        tpAt = System.currentTimeMillis();
                        long at = tpAt;
                        onClient(ctx, mc -> {
                            Mod.setField(CHARGE, "lastTpMs", at);
                            return null;
                        });
                        tpSet = true;
                    }
                }
                ctx.waitTick();
                Object[] r = onClient(ctx, mc -> new Object[]{activeType(), (Boolean) Mod.staticCall(CHARGE, "shotWaiting"),
                        ((Number) Mod.staticCall(CHARGE, "shots")).longValue(), mc.player.getX(), mc.player.getZ(),
                        ((Number) Mod.staticCall(CHARGE, "banked")).intValue()});
                String type = (String) r[0];
                boolean waiting = (Boolean) r[1];
                long shots = (Long) r[2];
                double[] pos = {(Double) r[3], (Double) r[4]};
                if (tpSet && quietEndTick < 0 && System.currentTimeMillis() - tpAt >= 750) {
                    quietEndTick = t;
                }
                if (waiting) {
                    waitTicks++;
                    if ("BLINK_RELEASE".equals(type)) {
                        heldOnNode++;
                    } else {
                        liveTicks++;
                        if (prev != null) {
                            liveMoved += Math.hypot(pos[0] - prev[0], pos[1] - prev[1]);
                        }
                    }
                }
                if (shotTick < 0 && shots > shots0) {
                    shotTick = t;
                }
                if (tpSet && trace.length() < 4000) {
                    trace.append(String.format(Locale.ROOT, " t%d %s w=%b bank=%d x=%.2f;", t, type, waiting, (Integer) r[5], pos[0]));
                }
                prev = pos;
                if ("STOP".equals(type) || shotTick >= 0 && t > shotTick + 30) {
                    break;
                }
            }
            for (String l : logSince(mark, "[AP3] blinkrelease")) {
                c.note("  " + l);
            }
            for (String l : logSince(mark, "charge: shot")) {
                c.note("  " + l);
            }
            c.note("trace:" + trace);
            c.note(String.format(Locale.ROOT, "shot waited %d tick(s): %d held on the Release node, %d with the route running "
                    + "on (moved %.2f blocks); shot at t%d, quiet time over at t%d", waitTicks, heldOnNode, liveTicks, liveMoved,
                    shotTick, quietEndTick));
            c.check(tpSet, "he never came near the Release node (nothing tested)");
            c.check(waitTicks > 0, "the shot never waited for Hypixel's quiet time (nothing tested)");
            c.check(shotTick >= 0, "the shot never fired");
            c.check(liveTicks <= 1, String.format(Locale.ROOT, "the route ran on for %d tick(s) (%.2f blocks) while the bank was "
                    + "held for the quiet time: Hypixel sets that shot back", liveTicks, liveMoved));
            c.check(quietEndTick < 0 || shotTick <= quietEndTick + 2, "the shot fired at t" + shotTick
                    + ", more than 2 ticks after the quiet time ended (t" + quietEndTick + ")");
        } finally {
            onClient(ctx, mc -> {
                Mod.setField(CHARGE, "hypixelForTest", null);
                Ap3RuntimeTests.staticCallStop();
                Mod.staticCall(CHARGE, "reset", "test end");
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }

    // ---------------------------------------------------------------------------------------------- 2: wall align

    /** Trials: {speed attribute, the RUN's yaw}. The RUN starts where its heading meets the wall 0.5 short of the box. */
    private static final double[][] PLAIN = {{0.4, -60}, {0.5, -60}, {0.6, -60}, {0.4, -50}, {0.5, -50}, {0.6, -50}};
    private static final double[][] SAME = {{0.5, -60}, {0.5, -50}};
    private static final int MAX_TICKS = 13;

    private static void wall(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        if (act == SameTick.Act.USE || act == SameTick.Act.SWAP) {
            c.server().command("item replace entity @p hotbar." + ROD_A + " with minecraft:blaze_rod");
            c.server().command("item replace entity @p hotbar." + ROD_B + " with minecraft:blaze_rod");
            ctx.waitTicks(3);
            onClient(ctx, mc -> {
                mc.player.getInventory().setSelectedSlot(ROD_A);
                return null;
            });
        }
        SameTick st = null;
        List<String> fails = new ArrayList<>();
        int handed = 0;
        try {
            if (act != null) {
                st = onClient(ctx, mc -> SameTick.start(act, 1, p -> p instanceof
                        net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
                        && "FAST_ALIGN".equals(activeType()), ROD_A, ROD_B));
            }
            for (double[] trial : act == null ? PLAIN : SAME) {
                int r = wallTrial(c, act, trial[0], (float) trial[1], fails);
                if (r > 0) {
                    handed++;
                }
            }
            c.check(handed > 0, "no trial handed the tick-exact align off against the wall: the 12-05 case was not rebuilt");
            c.check(fails.isEmpty(), String.join("; ", fails));
            if (st != null) {
                SameTick.judge(c, st, "his " + act + " in the wall align's ticks", SameTick.Expect.SHARE);
                st = null;
            }
        } finally {
            if (st != null) {
                SameTick s2 = st;
                onClient(ctx, mc -> {
                    s2.close();
                    return null;
                });
            }
            c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        }
    }

    /** One approach; returns 1 when the tick-exact plan was handed off against the wall, 0 when not. */
    private static int wallTrial(Session c, SameTick.Act act, double speed, float yaw, List<String> fails) {
        ClientGameTestContext ctx = c.ctx();
        c.server().command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.2f", speed));
        c.server().sync(20);
        double z = Ap3RuntimeTests.lane();
        int zb = (int) Math.floor(z);
        int wx = LANE_X0 + 12;
        double px = wx - 0.3; // his feet's x against the face: the point is on the wall
        double pz = z + 4.0;
        double slope = Math.cos(Math.toRadians(yaw)) / -Math.sin(Math.toRadians(yaw)); // dz per dx of the RUN's heading
        double runX = px - 2.5 / slope;
        String tag = String.format(Locale.ROOT, "speed %.1f yaw %.0f", speed, yaw);
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", wx, FLOOR + 1, zb - 1, wx,
                FLOOR + 3, zb + 6));
        c.server().sync(20);
        long mark = LogTap.mark();
        try {
            Object run1 = Ap3RuntimeTests.runNode(z);
            Object run2 = node("RUN", runX, z, yaw, 0f, 2.0, 2.0);
            Object align = node("FAST_ALIGN", px, pz, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, run1, run2, align);
            int entry = -1;
            int end = -1;
            List<String> trace = new ArrayList<>();
            for (int t = 0; t < 200; t++) {
                if (act == SameTick.Act.TP && entry >= 0 && t % 2 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTick();
                Object[] r = onClient(ctx, mc -> new Object[]{activeType(), mc.player.getX(), mc.player.getZ(),
                        mc.player.horizontalCollision});
                String type = (String) r[0];
                if (entry < 0 && "FAST_ALIGN".equals(type)) {
                    entry = t;
                }
                if (entry >= 0 && trace.size() < 40) {
                    trace.add(String.format(Locale.ROOT, "t%d %s (%.5f, %.5f)%s", t - entry, type, r[1], r[2],
                            (Boolean) r[3] ? " wall" : ""));
                }
                if (entry >= 0 && !"FAST_ALIGN".equals(type)) {
                    end = t;
                    break;
                }
            }
            double[] at = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getZ()});
            boolean handed = !logSince(mark, "handed to the regular Fast Align - not walking on flat ground at his plain speed "
                    + "(against a wall)").isEmpty();
            int ticks = end < 0 ? -1 : end - entry;
            c.note(String.format(Locale.ROOT, "%s: handed off against the wall %b, align took %d tick(s), ended (%.5f, %.5f), "
                    + "point (%.5f, %.5f); %s", tag, handed, ticks, at[0], at[1], px, pz, String.join(" ", trace)));
            for (String l : logSince(mark, "[AP3] Align #")) {
                c.note("  " + l);
            }
            if (entry < 0) {
                fails.add(tag + ": the Fast Align never ran");
            } else if (!logSince(mark, "couldn't align").isEmpty()) {
                fails.add(tag + ": the align timed out");
            } else if (end < 0 || ticks > MAX_TICKS) {
                fails.add(tag + ": the align on the wall took " + (end < 0 ? "over 200" : ticks) + " ticks (most " + MAX_TICKS
                        + "; origin jittered ~2 s on Hypixel)");
            } else if (Math.abs(at[1] - pz) > 0.002 || Math.abs(at[0] - px) > 0.002) {
                fails.add(String.format(Locale.ROOT, "%s: ended off the point (%.5f, %.5f)", tag, at[0], at[1]));
            }
            return handed ? 1 : 0;
        } finally {
            onClient(ctx, mc -> {
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", wx, FLOOR + 1, zb - 1, wx,
                    FLOOR + 3, zb + 6));
        }
    }
}
