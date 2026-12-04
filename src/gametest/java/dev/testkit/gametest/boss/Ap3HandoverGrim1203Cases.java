package dev.testkit.gametest.boss;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * 1203-boss-ap3handover-* (ap3r1-sprint-1203): AP3's align -> RUN hand-over when the server's copy of his shared flags comes
 * back with a stale sprint bit. The server sends that byte to the player himself whenever any flag in it changes (on
 * Hypixel the sneak a tick after an align's crouch tap); a copy that lands just after he stopped sprinting turned sprinting
 * back on without its speed modifier, so the first RUN move went at walk speed (r1trace-1203g). When that copy lands is
 * network timing, so the case writes what it writes, at the start of each client tick after the align until the mod acts:
 * the shared sprint flag on with no modifier (exactly what the packet's assignValues does). The mod must clear it
 * ({@code Ap3Executor.clearEchoedSprint}), the run's first move must go at sprint speed, and the strip must run to its STOP.
 * GrimAC must stay silent (Session.test) on the default and experimental configs.
 * <ul>
 *   <li>1203-boss-ap3handover-grim: the repair acted at least once, the route reached its STOP, AP3 never stopped.</li>
 *   <li>1203-boss-ap3handover-same-&lt;use|swap|attack|tp|click&gt; (SAME-TICK GRIM CASES): his right click, hotbar swap,
 *       swing, teleport accept, or a container click (his inventory opened on the hand-over tick, which stops AP3) in the
 *       route's ticks, the hand-over included.</li>
 * </ul>
 */
final class Ap3HandoverGrim1203Cases {

    private static final double Y = 151, Z = 173.5, X0 = 12.5;
    /** The first RUN sits on the align point (a RUN fires when he is in its box), the rest along +x. */
    private static final double[] RUNS = {X0, X0 + 5, X0 + 10};
    private static final double STOP_X = X0 + 17;
    /** AP3's own packets: its keys input or a movement packet. */
    private static final Predicate<Packet<?>> AP3_MOVE = p -> p instanceof ServerboundPlayerInputPacket
            || p instanceof ServerboundMovePlayerPacket;

    private Ap3HandoverGrim1203Cases() {
    }

    static void register(Session s) {
        String skip = Mod.isCheat() ? null : "AP3 is cheat-only";
        add(s, "1203-boss-ap3handover-grim", skip, c -> run(c, null));
        add(s, "1203-boss-ap3handover-same-use", skip, c -> run(c, SameTick.Act.USE));
        add(s, "1203-boss-ap3handover-same-swap", skip, c -> run(c, SameTick.Act.SWAP));
        add(s, "1203-boss-ap3handover-same-attack", skip, c -> run(c, SameTick.Act.ATTACK));
        add(s, "1203-boss-ap3handover-same-tp", skip, c -> run(c, SameTick.Act.TP));
        add(s, "1203-boss-ap3handover-same-click", skip, c -> run(c, SameTick.Act.CLICK));
    }

    private static void add(Session s, String name, String skip, Session.Case body) {
        if (skip == null) {
            s.test(name, body);
        } else {
            s.shelved(name, skip, body);
        }
    }

    private static String node(String type, double x, double w) {
        return String.format(Locale.ROOT, "{\"type\":\"%s\",\"x\":%.1f,\"y\":%.1f,\"z\":%.1f,\"yaw\":-90.0,\"pitch\":0.0,\"width\":%.1f,\"length\":%.1f}",
                type, x, Y, Z, w, w);
    }

    private static String route() {
        List<String> n = new ArrayList<>();
        n.add(node("FAST_ALIGN", X0, 3.6));
        for (double x : RUNS) {
            n.add(node("RUN", x, 1.0));
        }
        n.add(node("STOP", STOP_X, 1.0));
        return "{\"version\":2,\"note\":\"ap3r1-sprint-1203 Grim strip\",\"chains\":{\"BOSS\":{\"class\":\"\",\"nodes\":[" + String.join(",", n) + "]}}}";
    }

    private static void park(Session c) {
        c.server().command("setblock 62 143 139 minecraft:barrier");
        TerminalAuraCases.tp(c, 62.5, 144, 139, 72f);
    }

    private static volatile boolean echoOn, alignSeen, hooked;
    /** The first run move after the echo was put in (blocks), NaN until then. */
    private static volatile double firstMove = Double.NaN;
    private static volatile int echoes;
    private static volatile boolean cleared;

    /** From the start of each client tick: after the align, until the mod clears it once, the echoed state goes in. */
    private static void echoArm(boolean on) {
        alignSeen = false;
        echoes = 0;
        cleared = false;
        firstMove = Double.NaN;
        echoOn = on;
        if (on && !hooked) {
            hooked = true;
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(Ap3HandoverGrim1203Cases::echoTick);
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(Ap3HandoverGrim1203Cases::moveTick);
        }
    }

    private static double lastX, lastZ;
    private static int clearsAt = -1;

    private static void echoTick(net.minecraft.client.Minecraft mc) {
        var p = mc.player;
        if (!echoOn || p == null) {
            return;
        }
        lastX = p.getX();
        lastZ = p.getZ();
        if (Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isInputOverridden"))) {
            // the count while the align holds the input (the mod never clears then): a clear past it may come in a
            // predicted step between two ticks, so the first tick that sees it carries the run's first move
            clearsAt = (Integer) Mod.staticCall("ap3.Ap3Executor", "echoSprintClears");
            alignSeen = true;
            return;
        }
        if (!alignSeen || cleared || p.isSprinting() || !Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isRunning"))) {
            return;
        }
        try {
            java.lang.reflect.Method m = net.minecraft.world.entity.Entity.class.getDeclaredMethod("setSharedFlag", int.class, boolean.class);
            m.setAccessible(true);
            m.invoke(p, 3, true); // the sprint bit only: the speed modifier stays off, as after the server's copy
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        echoes++;
    }

    private static void moveTick(net.minecraft.client.Minecraft mc) {
        var p = mc.player;
        if (!echoOn || p == null || !alignSeen || cleared
                || Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isInputOverridden"))) {
            return;
        }
        double move = Math.hypot(p.getX() - lastX, p.getZ() - lastZ);
        if (move > 0.01) {
            firstMove = move; // the run's first move after the align let go (sprint from rest 0.637, walk 0.49)
            cleared = true; // done: nothing more goes in (the server's own echo may have set it, with no injection)
        }
    }

    static void run(Session c, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        try {
            c.server().command("forceload add 0 160 47 187");
            c.server().command("forceload add 62 139 62 139");
            c.server().sync(30);
            park(c);
            c.ctx().waitTicks(5);
            c.server().command(String.format(Locale.ROOT, "fill 8 %d 170 40 %d 177 minecraft:stone", (int) Y - 1, (int) Y - 1));
            c.server().command(String.format(Locale.ROOT, "fill 8 %d 170 40 %d 177 minecraft:air", (int) Y, (int) Y + 4));
            c.server().sync(60, () -> c.ctx().waitTick());
            c.server().command("attribute @p minecraft:movement_speed base set 0.5");
            c.server().sync(30);
            if (act != null) {
                SameTickCases.sticks(c);
            }
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            LightsDeviceCases.newRun(c);
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Enabled", true)));
            String json = route();
            c.onClient(mc -> {
                try {
                    Mod.staticCall("ap3.Ap3Executor", "stop", "test lane");
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                    Path dir = (Path) Mod.staticCall("ap3.Ap3Store", "directory");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve("handover-grim.json"), json);
                    Mod.staticCall("ap3.Ap3Store", "select", "handover-grim.json");
                    Mod.staticCall("ap3.Ap3Store", "reload");
                    Mod.set("ap3.Ap3Config", "setEnabled", false);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            c.ctx().waitTicks(10); // the first case of a session: the P3 state settles before AP3 is armed (it fired nothing otherwise, 2 of 3 runs)
            // Placed still 1.6 blocks off the align point (inside its box) with AP3 off, then AP3 on: the align walks to its point.
            c.hx().call("dungeon.tp", "x", X0 - 1.15, "y", Y, "z", Z - 1.15, "yaw", 0f, "pitch", 0f);
            double[] rest = null;
            for (int w = 0; w < 40; w++) {
                c.ctx().waitTick();
                rest = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.onGround() ? 1 : 0,
                        mc.player.getDeltaMovement().horizontalDistance()});
                if (w >= 2 && rest[2] > 0 && rest[3] == 0) {
                    break;
                }
            }
            c.check(rest[2] > 0 && Math.hypot(rest[0] - (X0 - 1.15), rest[1] - (Z - 1.15)) < 0.01, "not placed at the start: " + rest[0] + "," + rest[1]);
            List<String> setupFlags = c.scenario().flags();
            if (!setupFlags.isEmpty()) {
                System.out.println("[ap3handover] setup flags before the run (not judged): " + setupFlags);
            }
            if (act == SameTick.Act.ATTACK) {
                // A real mob round the hand-over for his left click (an interaction entity's attack drew Simulation, as in
                // Ap3SameTick1105Cases): a scale-16 husk (9.6 wide, no AI, unhurtable) on a no-collision team with him.
                c.server().command("team add ap3handover");
                c.server().command("team modify ap3handover collisionRule never");
                c.server().command("team join ap3handover @p");
                c.server().command(String.format(Locale.ROOT, "summon minecraft:husk %.1f %.1f %.1f {NoAI:1b,Silent:1b,Invulnerable:1b,"
                        + "NoGravity:1b,PersistenceRequired:1b,attributes:[{id:\"minecraft:scale\",base:16.0d}],Tags:[\"ap3handover\"]}",
                        X0 + 3, Y, Z));
                c.server().command("team join ap3handover @e[type=minecraft:husk,tag=ap3handover]");
                c.ctx().waitTicks(3);
            }
            c.server().command("testkit grimtrig pin");
            c.server().mark();
            long mark = LogTap.mark();
            int clears0 = c.onClient(mc -> (Integer) Mod.staticCall("ap3.Ap3Executor", "echoSprintClears"));
            if (act != null && act != SameTick.Act.CLICK) {
                st = SameTickCases.start(c, act, AP3_MOVE, act == SameTick.Act.SWAP ? 3 : 0);
            }
            WireCapture.start();
            c.onClient(mc -> {
                Mod.set("ap3.Ap3Config", "setEnabled", true);
                return null;
            });
            c.ctx().waitTicks(1);
            int stopped = -1;
            int handover = -1;
            echoArm(true);
            boolean wasAlign = false;
            double runMove = Double.NaN, prevX = Double.NaN, prevZ = Double.NaN;
            StringBuilder path = new StringBuilder();
            for (int t = 0; t < 120 && stopped < 0; t++) {
                if (t == 15 && !wasAlign) { // AP3 armed but nothing fired: arm it again once
                    System.out.println("[ap3handover] no align by t15: AP3 off and on again");
                    c.onClient(mc -> {
                        Mod.set("ap3.Ap3Config", "setEnabled", false);
                        return null;
                    });
                    c.ctx().waitTick();
                    c.onClient(mc -> {
                        Mod.set("ap3.Ap3Config", "setEnabled", true);
                        return null;
                    });
                }
                if (act == SameTick.Act.TP && handover >= 0 && t <= handover + 2) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // a teleport accept on the hand-over and the ticks after it
                }
                c.ctx().waitTick();
                double[] s = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getDeltaMovement().horizontalDistance(),
                        mc.player.isSprinting() ? 1 : 0, Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isInputOverridden")) ? 1 : 0,
                        Boolean.TRUE.equals(Mod.staticCall("ap3.Ap3Executor", "isRunning")) ? 1 : 0});
                path.append(String.format(Locale.ROOT, " %d:%.2f,%.2f%s%s", t, s[0], s[1], s[3] > 0 ? "S" : "", s[4] > 0 ? "A" : ""));
                if (s[4] > 0) {
                    wasAlign = true;
                } else if (wasAlign && handover < 0 && s[5] > 0) {
                    handover = t;
                    if (act == SameTick.Act.TP) {
                        st = SameTickCases.start(c, act, AP3_MOVE, 0);
                    }
                    if (act == SameTick.Act.CLICK) {
                        // his inventory opened and clicked on the hand-over tick (the screen stops AP3)
                        st = SameTickCases.start(c, act, AP3_MOVE, 0);
                        c.onClient(mc -> {
                            dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                            return null;
                        });
                    }
                }
                if (handover >= 0 && Double.isNaN(runMove) && !Double.isNaN(prevX) && Math.hypot(s[0] - prevX, s[1] - prevZ) > 0.01) {
                    runMove = Math.hypot(s[0] - prevX, s[1] - prevZ); // the run's first move, read from the test thread's own samples
                }
                prevX = s[0];
                prevZ = s[1];
                if (act == SameTick.Act.CLICK && handover >= 0 && t >= handover + 6) {
                    break;
                }
                if (s[0] > STOP_X - 0.6 && s[2] < 0.01) {
                    stopped = t;
                }
            }
            echoArm(false);
            System.out.println("[ap3handover] path " + (act == null ? "none" : act) + ":" + path);
            int clears = c.onClient(mc -> (Integer) Mod.staticCall("ap3.Ap3Executor", "echoSprintClears")) - clears0;
            List<String> logs = LogTap.since(mark);
            double move = runMove; // (the tick hook's own reading, firstMove, never arrived on PC2: kept only as a log value)
            System.out.println("[ap3handover] tick-hook first move " + firstMove);
            c.note(String.format(Locale.ROOT, "hand-over t%d, echoed state put in %d time(s), cleared %d time(s), first run move after it %.3f, stopped t%d",
                    handover, Math.abs(echoes), clears, move, stopped));
            if (st != null) {
                SameTick s2 = st;
                st = null;
                SameTick.Expect want = act == SameTick.Act.USE || act == SameTick.Act.SWAP ? SameTick.Expect.SHARE : SameTick.Expect.ACTED;
                SameTick.judge(c, s2, "AP3 hand-over move", want);
            }
            // The feature acted: an align handed over to the run and the echoed sprint was cleared.
            c.check(handover >= 0, "the align never handed over to the run (path above)");
            if (act == null) {
                c.check(clears > 0, "the mod never cleared the echoed sprint flag");
                // speed base 0.5 from rest on stone: a sprinting first move is 0.5 x 1.3 x 0.98 = 0.637, a walking one 0.49
                c.check(move > 0.56, "the run's first move after the hand-over went at walk speed or not at all: " + move);
                c.check(stopped >= 0, "the route never reached its STOP (path above)");
                List<String> stops = logs.stream().filter(l -> l.contains("[AP3] Stopped:") && !l.contains("test over")).toList();
                c.check(stops.isEmpty(), "AP3 stopped on the route: " + stops);
            }
        } finally {
            echoArm(false);
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[type=minecraft:husk,tag=ap3handover]");
                c.server().command("team remove ap3handover");
            }
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            WireCapture.stop();
            c.onClient(mc -> {
                if (dev.testkit.compat.McCompat.screen(mc) != null) {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                }
                Mod.staticCall("ap3.Ap3Executor", "stop", "test over");
                return null;
            });
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
            c.server().command("forceload remove 0 160 47 187");
            c.server().command("forceload remove 62 139 62 139");
            c.hx().sidebarClear();
        }
    }
}
