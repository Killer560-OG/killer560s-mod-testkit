package dev.testkit.gametest.boss;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WireCapture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 1203-boss-r1route-* (ap3-newroutes-1203-r1): AP3 route 1, i4 pad -> the S1 Simon Says align box, on GrimAC. The only way
 * through is a 1-wide Breaker window (x89-91 y119-120 z36) between barriers at y118 and y121: a standing body cannot fit it
 * from the gold platform's carpet, so the route crouches in the air over the gap with the new {@code crouch:<n>} node
 * modifier and drops into the window crouched. The map is the sim's own dump of the stretch
 * ({@code killer560s-mod-logs/ap3finder-1112/r1route/fills.txt}, from tr-n3/n3p3.world by C:/kmtest/r1drv/fills-sim.py); the
 * route's Breaker picks stay in the world and are dug on the way as in 1109-boss-ee3route-grim (setblock air in reach, the
 * client held until the air reaches it). GrimAC must stay silent (Session.test) on the default and experimental configs.
 * <ul>
 *   <li>1203-boss-r1route-grim: the route (b25a: crouched fall down the west face, digs z47-49 x89-92, tunnel at y119) must cross the wall, reach the S1 box with the crouch fired and no setback.</li>
 *   <li>1203-boss-r1route-same-&lt;use|swap|dig&gt; (SAME-TICK GRIM CASES): his right click, hotbar swap or dig in the route's ticks;
 *       his packet must share a server tick with AP3's turn / sneak input at least once.</li>
 * </ul>
 */
final class R1RouteGrim1203Cases {

    /** KM_R1ROUTE_DIR (the second PC: its pushed input folder) or the log folder's r1route-b25a. */
    private static final Path DIR = System.getenv("KM_R1ROUTE_DIR") != null ? Path.of(System.getenv("KM_R1ROUTE_DIR"))
            : Path.of(System.getProperty("user.home"), "killer560s-mod-logs", "ap3finder-1112", "r1route-b25a");
    /** AP3's own packets on this route: a sneak/keys input, or a movement packet carrying a look. */
    private static final Predicate<Packet<?>> AP3_TURN_OR_SNEAK = p -> p instanceof ServerboundPlayerInputPacket
            || p instanceof ServerboundMovePlayerPacket m && m.hasRotation();

    private R1RouteGrim1203Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1203-boss-r1route-grim", c -> run(c, null));
        s.test("1203-boss-r1route-same-use", c -> run(c, SameTick.Act.USE));
        s.test("1203-boss-r1route-same-swap", c -> run(c, SameTick.Act.SWAP));
        s.test("1203-boss-r1route-same-dig", c -> run(c, SameTick.Act.DIG));
        s.test("1203-boss-r1route-same-tp", c -> run(c, SameTick.Act.TP));
        s.test("1203-boss-r1route-twice", c -> {
            run(c, null);
            run(c, null);
        });
    }

    private static double boxDistSq(double ex, double ey, double ez, BlockPos p) {
        double dx = Math.max(0, Math.max(p.getX() - ex, ex - (p.getX() + 1)));
        double dy = Math.max(0, Math.max(p.getY() - ey, ey - (p.getY() + 1)));
        double dz = Math.max(0, Math.max(p.getZ() - ez, ez - (p.getZ() + 1)));
        return dx * dx + dy * dy + dz * dz;
    }

    private static double ahead(BlockPos q, double fx, double fz, double dx, double dz) {
        return (q.getX() + 0.5 - fx) * dx + (q.getZ() + 0.5 - fz) * dz;
    }

    private static boolean inTheWay(BlockPos q, double fx, double fz, double dx, double dz) {
        double ox = q.getX() + 0.5 - fx;
        double oz = q.getZ() + 0.5 - fz;
        return ox * dx + oz * dz >= -0.5 && Math.abs(ox * dz - oz * dx) <= 0.9;
    }

    private static void park(Session c) {
        c.server().command("setblock 62 143 139 minecraft:barrier");
        TerminalAuraCases.tp(c, 62.5, 144, 139, 72f);
    }

    private static final java.util.concurrent.atomic.AtomicInteger setbacks = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.Set<BlockPos> airWait = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Consumer<Packet<?>> airIn = p -> {
        if (p instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket) {
            setbacks.incrementAndGet();
        } else if (p instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket u && u.getBlockState().isAir()) {
            airWait.remove(u.getPos());
        } else if (p instanceof net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket u) {
            u.runUpdates((q, b) -> {
                if (b.isAir()) {
                    airWait.remove(q.immutable());
                }
            });
        }
    };

    static void run(Session c, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        Path route = DIR.resolve("r1.json");
        Path fills = DIR.resolve("fills.txt");
        c.check(Files.isRegularFile(route) && Files.isRegularFile(fills), "missing " + route + " or " + fills);
        SameTick st = null;
        try {
            c.server().command("forceload add 60 29 103 53");
            c.server().command("forceload add 62 139 62 139");
            c.server().sync(30);
            park(c);
            c.ctx().waitTicks(5);
            for (String l : Files.readAllLines(fills)) {
                if (!l.isBlank()) {
                    c.server().command(l);
                }
            }
            c.server().sync(120, () -> c.ctx().waitTick());
            List<BlockPos> live = new ArrayList<>();
            for (String l : Files.readAllLines(DIR.resolve("r1.picks"))) {
                l = l.strip();
                if (!l.isEmpty() && !l.startsWith("#")) {
                    String[] x = l.split(",");
                    live.add(new BlockPos(Integer.parseInt(x[0].strip()), Integer.parseInt(x[1].strip()), Integer.parseInt(x[2].strip())));
                }
            }
            c.server().command("attribute @p minecraft:movement_speed base set 0.6");
            c.server().command("effect give @p minecraft:resistance 600 4 true"); // a missed window is a long fall
            c.server().sync(30);
            if (act != null) {
                SameTickCases.sticks(c);
            }
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            LightsDeviceCases.newRun(c);
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Strafe45", true)));
            c.onClient(mc -> {
                try {
                    Mod.staticCall("ap3.Ap3Executor", "stop", "test lane");
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                    Path dir = (Path) Mod.staticCall("ap3.Ap3Store", "directory");
                    Files.createDirectories(dir);
                    Files.copy(route, dir.resolve("r1-grim.json"), StandardCopyOption.REPLACE_EXISTING);
                    Mod.staticCall("ap3.Ap3Store", "select", "r1-grim.json");
                    Mod.staticCall("ap3.Ap3Store", "reload");
                    Mod.set("ap3.Ap3Config", "setEnabled", false);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            // Placed still on the i4 point with AP3 off, then AP3 on: the Fast Align and the first run node fire from rest.
            c.hx().call("dungeon.tp", "x", 63.5, "y", 127.0, "z", 35.5, "yaw", -56.25f, "pitch", 0f);
            double[] rest = null;
            for (int w = 0; w < 40; w++) {
                c.ctx().waitTick();
                rest = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.onGround() ? 1 : 0,
                        mc.player.getDeltaMovement().horizontalDistance()});
                if (w >= 2 && rest[2] > 0 && rest[3] == 0) {
                    break;
                }
            }
            c.check(rest[2] > 0 && Math.hypot(rest[0] - 63.5, rest[1] - 35.5) < 0.01, "not placed on the i4 point: " + rest[0] + "," + rest[1]);
            List<String> setupFlags = c.scenario().flags();
            if (!setupFlags.isEmpty()) {
                System.out.println("[r1route] setup flags before the run (not judged): " + setupFlags);
            }
            c.server().command("testkit grimtrig pin");
            c.server().mark();
            long mark = LogTap.mark();
            setbacks.set(0);
            c.onClient(mc -> {
                PacketTrace.inTap = airIn;
                return null;
            });
            if (act != null) {
                st = SameTickCases.start(c, act, AP3_TURN_OR_SNEAK, act == SameTick.Act.SWAP ? 3 : 0);
            }
            WireCapture.start();
            c.onClient(mc -> {
                Mod.set("ap3.Ap3Config", "setEnabled", true);
                return null;
            });
            int charges = 20;
            int crouchTicks = 0;
            double px = 63.5;
            double pz = 35.5;
            int recharge = 0;
            java.util.Set<BlockPos> broken = new java.util.HashSet<>();
            int dugAll = 0;
            int lateAir = 0;
            int crossed = -1;
            int arrive = -1;
            double minY = 999;
            StringBuilder path = new StringBuilder();
            for (int t = 0; t < 260 && arrive < 0; t++) {
                if (act == SameTick.Act.TP && t >= 1 && t < 3) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // a teleport accept in AP3's first ticks (Align12LeapCases' window)
                }
                c.ctx().waitTick();
                double[] s = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.onGround() ? 1 : 0, mc.player.isCrouching() ? 1 : 0});
                minY = Math.min(minY, s[1]);
                crouchTicks += s[4] > 0 ? 1 : 0;
                if (charges < 20 && ++recharge >= 10) {
                    recharge = 0;
                    charges++;
                }
                List<BlockPos> dug = new ArrayList<>();
                // The real Breaker's burst order (BreakerAuraFeature): nearest to his feet first, the charges the only limit.
                List<BlockPos> reachable = new ArrayList<>();
                for (BlockPos q : live) {
                    if (!broken.contains(q) && boxDistSq(s[0], s[1] + 1.62, s[2], q) <= 4.5 * 4.5) {
                        reachable.add(q);
                    }
                }
                double fx = s[0], fy = s[1], fz = s[2];
                double vx = fx - px, vz = fz - pz, sp = Math.hypot(vx, vz);
                double dx = sp > 0.05 ? vx / sp : Double.NaN, dz = sp > 0.05 ? vz / sp : Double.NaN;
                // BreakerAuraFeature's order: blocks in the corridor he walks down first (nearest ahead first), then the rest by distance.
                reachable.sort((a, b) -> {
                    if (!Double.isNaN(dx)) {
                        boolean wa = inTheWay(a, fx, fz, dx, dz), wb = inTheWay(b, fx, fz, dx, dz);
                        if (wa != wb) {
                            return wa ? -1 : 1;
                        }
                        if (wa) {
                            return Double.compare(ahead(a, fx, fz, dx, dz), ahead(b, fx, fz, dx, dz));
                        }
                    }
                    return Double.compare(a.distToCenterSqr(fx, fy, fz), b.distToCenterSqr(fx, fy, fz));
                });
                px = fx;
                pz = fz;
                for (BlockPos q : reachable) {
                    if (charges > 0) {
                        charges--;
                        broken.add(q);
                        dug.add(q);
                    }
                }
                if (!dug.isEmpty()) {
                    airWait.addAll(c.onClient(mc -> dug.stream().filter(q -> !mc.level.getBlockState(q).isAir()).toList()));
                    for (BlockPos q : dug) {
                        c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:air");
                    }
                    dugAll += dug.size();
                    long deadline = System.nanoTime() + 3_000_000_000L;
                    while (!airWait.isEmpty() && System.nanoTime() < deadline) {
                        java.util.concurrent.locks.LockSupport.parkNanos(500_000);
                    }
                    lateAir += airWait.size();
                    airWait.clear();
                }
                path.append(String.format(Locale.ROOT, " %d:%.2f,%.2f,%.2f%s%s", t, s[0], s[1], s[2], s[3] > 0 ? "g" : "", s[4] > 0 ? "C" : ""));
                if (crossed < 0 && s[0] > 92.5 && s[1] > 118.9 && s[1] < 119.6 && s[2] > 46.9 && s[2] < 50) { // out of the z47-49 stone-brick wall onto the tunnel floor (feet y 119)
                    crossed = t;
                }
                if (Math.abs(s[0] - 101) <= 1 && Math.abs(s[2] - 50) <= 1 && Math.abs(s[1] - 115.063) <= 0.5 && s[3] > 0) {
                    arrive = t;
                }
                if (s[1] < 110) {
                    c.note(String.format(Locale.ROOT, "fell at t%d to %.2f %.2f %.2f", t, s[0], s[1], s[2]));
                    park(c);
                    break;
                }
            }
            System.out.println("[r1route] path " + (act == null ? "none" : act) + ":" + path);
            List<String> logs = LogTap.since(mark);
            long crouchFired = logs.stream().filter(l -> l.contains("[AP3]") && l.contains(": crouch ")).count();
            c.note(String.format(Locale.ROOT, "crossed the wall t%d, at the S1 box t%d, lowest y %.2f, picks dug %d of %d, crouch fired %d, crouched ticks %d, server position packets %d",
                    crossed, arrive, minY, dugAll, live.size(), crouchFired, crouchTicks, setbacks.get()));
            c.check(lateAir == 0, "fake Breaker: " + lateAir + " air update(s) reached the client late");
            if (st != null) {
                SameTick s2 = st;
                st = null;
                if (act == SameTick.Act.DIG) {
                    // his dig turns the body (HandDigAim) and that look rides the same tick by design: both must reach the wire
                    SameTick.judge(c, s2, "route 1 turns and crouch", SameTick.Expect.ACTED);
                } else {
                    SameTickCases.judge(c, s2, "route 1 turns and crouch");
                }
            }
            List<String> stops = logs.stream().filter(l -> l.contains("[AP3] Stopped:") && !l.contains("test over")).toList();
            if (act == null) {
                // The feature acted: the crouch node fired, the picks were dug and he went through the window.
                c.check(crouchFired > 0, "the crouch node never fired");
                c.check(dugAll >= live.size(), "only " + dugAll + " of the wall's " + live.size() + " picks dug");
                c.check(crouchTicks > 0, "never crouched");
                c.check(crossed >= 0, "never crossed the wall (path above)");
                c.check(arrive >= 0, "not at the S1 box within 260 ticks (path above)");
                c.check(setbacks.get() == 0, "the server sent " + setbacks.get() + " position packet(s) (a setback) on the route");
                c.check(stops.isEmpty(), "AP3 stopped on the route: " + stops);
            } else if (crossed < 0) {
                c.note("route outcome under his " + act + " (not required): never crossed the wall");
            }
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            WireCapture.stop();
            c.onClient(mc -> {
                if (PacketTrace.inTap == airIn) {
                    PacketTrace.inTap = null;
                }
                Mod.staticCall("ap3.Ap3Executor", "stop", "test over");
                return null;
            });
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
            c.server().command("effect clear @p minecraft:resistance");
            c.server().command("forceload remove 60 29 103 53");
            c.server().command("forceload remove 62 139 62 139");
            c.hx().sidebarClear();
        }
    }
}
