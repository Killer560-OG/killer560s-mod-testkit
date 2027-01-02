package dev.testkit.gametest.boss;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WireCapture;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 1203-boss-ap3crouch-* (ap3crouch-1203): AP3's {@code crouch:<n>} node modifier on GrimAC. A straight sprint route on a flat
 * stone strip fires four RUN nodes that each hold sneak a few server ticks (the sneak goes on and off four times: the feature
 * runs again and again), then a STOP. GrimAC must stay silent (Session.test) on the default and experimental configs.
 * A hold counts SERVER ticks (pings), so a server stall can keep one on into the next node: that node re-arms it and sneak
 * does not go on again. Every hold must still end exactly its count of pings after the last node that armed it.
 * <ul>
 *   <li>1203-boss-ap3crouch-grim: every crouch node fired, each got its own sneak or re-armed a held one, every hold ended on
 *       its count, the route reached its STOP.</li>
 *   <li>1203-boss-ap3crouch-same-&lt;use|swap|dig|attack&gt; (SAME-TICK GRIM CASES): his right click, hotbar swap, dig or attack in
 *       the route's ticks; a use or swap must share a server tick with AP3's sneak input at least once, a dig or attack must
 *       reach the wire.</li>
 * </ul>
 */
final class Ap3CrouchGrim1203Cases {

    private static final double Y = 151, Z = 173.5, X0 = 12.5;
    /** Run nodes along +x (yaw -90) with their crouch ticks, then a STOP. */
    private static final double[][] RUNS = {{X0, 3}, {X0 + 10, 4}, {X0 + 20, 2}, {X0 + 30, 3}};
    private static final double STOP_X = X0 + 40;
    /** Box width of the run and stop nodes: at 0.5 speed he covers up to 1.4 blocks a tick, so a 1-wide box can fall between two ticks (only 3 of 4 nodes fired); the 10-block spacing lets one hold end before the next node. */
    private static final double BOX = 3.0;

    private Ap3CrouchGrim1203Cases() {
    }

    static void register(Session s) {
        String skip = Mod.isCheat() ? null : "AP3 is cheat-only";
        add(s, "1203-boss-ap3crouch-grim", skip, c -> run(c, null));
        add(s, "1203-boss-ap3crouch-same-use", skip, c -> run(c, SameTick.Act.USE));
        add(s, "1203-boss-ap3crouch-same-swap", skip, c -> run(c, SameTick.Act.SWAP));
        add(s, "1203-boss-ap3crouch-same-dig", skip, c -> run(c, SameTick.Act.DIG));
        add(s, "1203-boss-ap3crouch-same-attack", skip, c -> run(c, SameTick.Act.ATTACK));
    }

    private static void add(Session s, String name, String skip, Session.Case body) {
        if (skip == null) {
            s.test(name, body);
        } else {
            s.shelved(name, skip, body);
        }
    }

    private static String node(String type, double x, double yaw, double pitch, double w, int crouch) {
        return String.format(Locale.ROOT, "{\"type\":\"%s\",\"x\":%.1f,\"y\":%.1f,\"z\":%.1f,\"yaw\":%.1f,\"pitch\":%.1f,\"width\":%.1f,\"length\":%.1f%s}",
                type, x, Y, Z, yaw, pitch, w, w, crouch > 0 ? ",\"crouch\":" + crouch : "");
    }

    private static String route(double pitch) {
        List<String> n = new ArrayList<>();
        n.add(node("FAST_ALIGN", X0, -90, pitch, 3.6, 0));
        for (double[] r : RUNS) {
            n.add(node("RUN", r[0], -90, pitch, BOX, (int) r[1]));
        }
        n.add(node("STOP", STOP_X, -90, pitch, BOX, 0));
        return "{\"version\":2,\"note\":\"ap3crouch-1203 Grim strip\",\"chains\":{\"BOSS\":{\"class\":\"\",\"nodes\":[" + String.join(",", n) + "]}}}";
    }

    private static void park(Session c) {
        c.server().command("setblock 62 143 139 minecraft:barrier");
        TerminalAuraCases.tp(c, 62.5, 144, 139, 72f);
    }

    private static volatile int shiftOn;
    private static volatile boolean lastShift;
    private static volatile Consumer<Packet<?>> prevTap;
    /** Client thread: pings answered since the newest arm, its count, arms seen, arms that landed on a held sneak. */
    private static int pings, count, arms, rearmed;
    /** Client ticks with a ping while the sneak was out at the server, and the hold's wire trace (p ping, . tick end). */
    private static int pinged;
    private static boolean pingThisTick;
    private static final StringBuilder wire = new StringBuilder();
    private static volatile long logMark;
    private static final List<String> holds = new ArrayList<>();
    private static final List<String> badHolds = new ArrayList<>();
    private static final Consumer<Packet<?>> tap = p -> {
        if (p instanceof ServerboundPongPacket pong && pong.getId() != 0) {
            pings++;
            pingThisTick = true;
            wire.append('p');
        } else if (p instanceof ServerboundClientTickEndPacket) {
            List<String> fired = LogTap.since(logMark).stream().filter(l -> l.contains("[AP3]") && l.contains(": crouch ")).toList();
            if (fired.size() > arms) {
                if (lastShift && arms > 0) {
                    rearmed++;
                }
                arms = fired.size();
                String l = fired.get(arms - 1);
                count = Integer.parseInt(l.substring(l.indexOf(": crouch ") + 9).split(" ")[0]);
                pings = 0;
                pinged = 0;
                pingThisTick = false; // answered before the node fired: no tick of this hold
                wire.setLength(0);
                wire.append('A');
            }
            if (pingThisTick && lastShift) {
                pinged++;
            }
            pingThisTick = false;
            wire.append('.');
        }
        if (p instanceof ServerboundPlayerInputPacket i) {
            boolean sh = i.input().shift();
            if (sh != lastShift) {
                wire.append(sh ? 'S' : 's');
            }
            if (sh && !lastShift) {
                shiftOn++;
            }
            if (!sh && lastShift && count > 0) {
                int ticks = pinged + (pingThisTick ? 1 : 0);
                String hold = "node " + arms + " crouch " + count + " ended after " + pings + " ping(s), " + ticks
                        + " pinged tick(s) sneaking [" + wire + "]";
                holds.add(hold);
                // AP3 counts a ping only once the sneak is out, and once a client tick while a stall has it on the client
                // clock: never fewer pings than asked, never more than one pinged tick past it.
                if (pings < count || ticks > count + 1) {
                    badHolds.add(hold);
                }
                count = 0;
            }
            lastShift = sh;
        }
        Consumer<Packet<?>> n = prevTap;
        if (n != null) {
            n.accept(p);
        }
    };

    static void run(Session c, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        // His dig needs a block under the crosshair: the route looks down at the strip a block ahead.
        double pitch = act == SameTick.Act.DIG ? 50 : 0;
        try {
            c.server().command("forceload add 0 160 63 187");
            c.server().command("forceload add 62 139 62 139");
            c.server().sync(30);
            park(c);
            c.ctx().waitTicks(5);
            c.server().command(String.format(Locale.ROOT, "fill 8 %d 170 62 %d 177 minecraft:stone", (int) Y - 1, (int) Y - 1));
            c.server().command(String.format(Locale.ROOT, "fill 8 %d 170 62 %d 177 minecraft:air", (int) Y, (int) Y + 4));
            c.server().sync(60, () -> c.ctx().waitTick());
            c.server().command("attribute @p minecraft:movement_speed base set 0.5");
            c.server().sync(30);
            if (act != null) {
                SameTickCases.sticks(c);
            }
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            LightsDeviceCases.newRun(c);
            // On for a few ticks with no route, then off and on with one: the nodes he stands in must still fire.
            c.onClient(mc -> {
                try {
                    Path dir = (Path) Mod.staticCall("ap3.Ap3Store", "directory");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve("crouch-empty.json"), "{\"version\":2,\"chains\":{}}");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                Mod.set("ap3.Ap3Config", "setEnabled", false);
                Mod.staticCall("ap3.Ap3Store", "select", "crouch-empty.json");
                Mod.staticCall("ap3.Ap3Store", "reload");
                Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                return null;
            });
            c.ctx().waitTicks(2);
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Enabled", true)));
            c.ctx().waitTicks(3);
            String json = route(pitch);
            c.onClient(mc -> {
                try {
                    Mod.staticCall("ap3.Ap3Executor", "stop", "test lane");
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                    Path dir = (Path) Mod.staticCall("ap3.Ap3Store", "directory");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve("crouch-grim.json"), json);
                    Mod.staticCall("ap3.Ap3Store", "select", "crouch-grim.json");
                    Mod.staticCall("ap3.Ap3Store", "reload");
                    Mod.set("ap3.Ap3Config", "setEnabled", false);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            // Placed still on the first node with AP3 off, then AP3 on: the Fast Align and the first run node fire from rest.
            c.hx().call("dungeon.tp", "x", X0, "y", Y, "z", Z, "yaw", -90f, "pitch", (float) pitch);
            double[] rest = null;
            for (int w = 0; w < 40; w++) {
                c.ctx().waitTick();
                rest = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.onGround() ? 1 : 0,
                        mc.player.getDeltaMovement().horizontalDistance()});
                if (w >= 2 && rest[2] > 0 && rest[3] == 0) {
                    break;
                }
            }
            c.check(rest[2] > 0 && Math.hypot(rest[0] - X0, rest[1] - Z) < 0.01, "not placed on the first node: " + rest[0] + "," + rest[1]);
            List<String> setupFlags = c.scenario().flags();
            if (!setupFlags.isEmpty()) {
                System.out.println("[ap3crouch] setup flags before the run (not judged): " + setupFlags);
            }
            c.server().command("testkit grimtrig pin");
            c.server().mark();
            long mark = LogTap.mark();
            logMark = mark;
            pings = count = arms = rearmed = 0;
            holds.clear();
            badHolds.clear();
            shiftOn = 0;
            lastShift = false;
            c.onClient(mc -> {
                prevTap = PacketTrace.tap;
                PacketTrace.tap = tap;
                return null;
            });
            if (act != null) {
                st = SameTickCases.start(c, act, p -> p instanceof ServerboundPlayerInputPacket, act == SameTick.Act.SWAP ? 3 : 0);
                if (act == SameTick.Act.ATTACK) {
                    st.digAnywhereWhen(() -> true).armedBy(() -> true); // nothing to hit on the strip: his click is a swing in the air, counted as his from the first tick
                }
            }
            WireCapture.start();
            c.onClient(mc -> {
                Mod.set("ap3.Ap3Config", "setEnabled", true);
                return null;
            });
            int crouchedTicks = 0;
            int stopped = -1;
            StringBuilder path = new StringBuilder();
            for (int t = 0; t < 120 && stopped < 0; t++) {
                c.ctx().waitTick();
                double[] s = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.isCrouching() ? 1 : 0, mc.player.getDeltaMovement().horizontalDistance()});
                crouchedTicks += (int) s[3];
                path.append(String.format(Locale.ROOT, " %d:%.2f,%.2f%s", t, s[0], s[2], s[3] > 0 ? "C" : ""));
                if (s[0] > STOP_X - BOX / 2 && s[4] < 0.01) { // the STOP brakes him a little past its centre at this speed
                    stopped = t;
                }
            }
            System.out.println("[ap3crouch] path " + (act == null ? "none" : act) + ":" + path);
            List<String> logs = LogTap.since(mark);
            if (logs.stream().noneMatch(l -> l.contains(": crouch "))) {
                c.note("AP3 state: " + c.onClient(mc -> "enabled=" + Mod.get("ap3.Ap3Config", "isEnabled") + " live=" + Mod.staticCall("ap3.Ap3Feature", "isBossLive")
                        + " armed=" + Mod.staticCall("ap3.Ap3Executor", "isArmed") + " running=" + Mod.staticCall("ap3.Ap3Executor", "isRunning")));
            }
            long crouchFired = logs.stream().filter(l -> l.contains("[AP3]") && l.contains(": crouch ")).count();
            c.note(String.format(Locale.ROOT, "crouch fired %d, sneak on at the server %d time(s), crouched ticks %d, stopped t%d",
                    crouchFired, shiftOn, crouchedTicks, stopped));
            c.note("holds: " + holds + ", re-armed while held " + rearmed);
            if (st != null) {
                SameTick s2 = st;
                st = null;
                SameTick.Expect want = act == SameTick.Act.USE || act == SameTick.Act.SWAP ? SameTick.Expect.SHARE : SameTick.Expect.MET;
                SameTick.judge(c, s2, "AP3 crouch sneak input", want);
            }
            List<String> stops = logs.stream().filter(l -> l.contains("[AP3] Stopped:") && !l.contains("test over")).toList();
            // The feature acted: every crouch node fired and the server heard each sneak.
            c.check(crouchFired >= RUNS.length, "only " + crouchFired + " of " + RUNS.length + " crouch nodes fired (path above)");
            c.check(shiftOn + rearmed >= RUNS.length, "sneak went on at the server only " + shiftOn + " time(s) with " + rearmed
                    + " node(s) re-arming a held one, want " + RUNS.length);
            c.check(!holds.isEmpty() && badHolds.isEmpty(), "a crouch hold did not end on its server-tick count: " + badHolds + " of " + holds);
            c.check(crouchedTicks > 0, "the player never crouched");
            if (act == null) {
                c.check(stopped >= 0, "the route never reached its STOP (path above)");
                c.check(stops.isEmpty(), "AP3 stopped on the route: " + stops);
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
                if (PacketTrace.tap == tap) {
                    PacketTrace.tap = prevTap;
                }
                Mod.staticCall("ap3.Ap3Executor", "stop", "test over");
                return null;
            });
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
            c.server().command("forceload remove 0 160 63 187");
            c.server().command("forceload remove 62 139 62 139");
            c.hx().sidebarClear();
        }
    }
}
