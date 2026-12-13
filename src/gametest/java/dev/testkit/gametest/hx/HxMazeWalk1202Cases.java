package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * mazeleft-1202: the run Auto Boulder now makes into and out of its room (turn at the cap, forward on the tick the turn ends on
 * the line, sprint; {@code AutoBoulder.testRunTo} drives the room's own code with no room around it) on the Grim server, default
 * and experimental config, with his own action in the run's ticks: 1202-walk-line (nothing of his; ends on the point on one
 * straight line after a 172 degree turn) and 1202-same-walk-use / -swap / -attack / -tp (a use_item, a hotbar swap, an
 * attack (no inventory click: opening a screen releases the run's keys, the auto holds with a screen open), a teleport accept; SameTick checks on the wire that the run's movement packet and his action shared a
 * server tick). The Teleport Maze walks' changes (stop at the first spot in reach, resume in the entrance, his key ends the walk) send
 * only the forward key and the look through the same calls, and have no Grim-session room: they are in the 93-solve cases. Cheat jar.
 */
final class HxMazeWalk1202Cases {

    private static final String BOULDER = "com.killer560.hub.autopuzzles.AutoBoulder";
    private static final double X0 = -465.5;
    private static final double X1 = -437.5;
    private static final double Y = 151;
    private static final double Z = -420.5;

    private HxMazeWalk1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-walk-line", c -> run(c, null));
        s.test("1202-same-walk-use", c -> run(c, SameTick.Act.USE));
        s.test("1202-same-walk-swap", c -> run(c, SameTick.Act.SWAP));
        s.test("1202-same-walk-attack", c -> run(c, SameTick.Act.ATTACK));
        s.test("1202-same-walk-tp", c -> run(c, SameTick.Act.TP));
    }

    private static void target(Session c, Vec3 t) {
        c.onClient(mc -> ModUnderTest.staticCall(BOULDER, "testRunTo", new Class<?>[]{Vec3.class}, new Object[]{t}));
    }

    private static void run(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        c.server().command("fill -470 150 -440 -430 150 -400 smooth_stone");
        c.server().command("fill -470 151 -440 -430 163 -400 air");
        c.server().sync(10);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        if (act == SameTick.Act.ATTACK) {
            // a scale-16 husk round the run (the run looks at the floor, so his click needs the mob to enclose it), on a no-collision team
            c.server().command("team add mazewalk");
            c.server().command("team modify mazewalk collisionRule never");
            c.server().command("team join mazewalk @p");
            c.server().command(String.format(Locale.ROOT, "summon minecraft:husk %.2f %.2f %.2f {NoAI:1b,Silent:1b,Invulnerable:1b,NoGravity:1b,"
                    + "PersistenceRequired:1b,attributes:[{id:\"minecraft:scale\",base:16.0d}],Tags:[\"sametick\"]}", (X0 + X1) / 2, Y, Z)); // 9.6 wide: the attack run is the 8 blocks in it
            c.server().command("team join mazewalk @e[type=minecraft:husk,tag=sametick]");
        }
        SameTick st = null;
        try {
            double x0 = act == SameTick.Act.ATTACK ? (X0 + X1) / 2 - 4 : X0;
            Vec3 goal = new Vec3(act == SameTick.Act.ATTACK ? (X0 + X1) / 2 + 4 : X1, Y, Z);
            for (int trial = 0; trial < 3; trial++) {
                // standing at the west end facing west: the run east is a 180 degree turn first (his landing, 172 off)
                c.server().command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f 90 0", x0, Y, Z));
                c.ctx().waitTicks(12);
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                if (act != null && st == null) {
                    st = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundMovePlayerPacket, 4, 5));
                }
                double[] from = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                double dev = 0;
                double left = 99;
                target(c, goal);
                for (int t = 0; t < 120 && left > (act == SameTick.Act.ATTACK ? 0.4 : 1.0); t++) { // an attack needs the husk in reach: run to the point
                    if (act == SameTick.Act.TP && t >= 3 && t < 14) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // a teleport accept in the run's ticks
                    }
                    c.ctx().waitTick();
                    double[] p = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                    left = Math.hypot(p[0] - goal.x, p[1] - goal.z);
                    dev = Math.max(dev, Math.abs(p[1] - from[1]));
                }
                target(c, null);
                c.ctx().waitTicks(10);
                if (act == SameTick.Act.ATTACK) {
                    c.note(c.onClient(mc -> {
                        long n = 0;
                        for (var e : mc.level.entitiesForRendering()) {
                            n += e.getType().getDescriptionId().endsWith("husk") ? 1 : 0;
                        }
                        return "husks seen " + n + ", crosshair " + (mc.hitResult == null ? "null" : mc.hitResult.getType())
                                + ", yaw " + mc.player.getYRot();
                    }));
                }
                c.note(String.format(Locale.ROOT, "trial %d: %.2f from the point, off the line by at most %.2f", trial, left, dev));
                c.check(left <= 1.5, "trial " + trial + ": the run never got to its point (" + left + " away) - nothing tested");
                c.check(dev <= 0.5, "trial " + trial + ": the run bent " + dev + " blocks off the straight line");
            }
            if (st != null) {
                SameTick.judge(c, st, "boulder run", act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                st.close();
                st = null;
            }
        } finally {
            target(c, null);
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close();
                }
                return null;
            });
            c.server().command("kill @e[tag=sametick]");
        }
    }
}
