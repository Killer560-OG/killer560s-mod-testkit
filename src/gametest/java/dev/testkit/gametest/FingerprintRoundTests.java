package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fingerprint Scramble rounds the mod's own HUMANIZED look turns (ViewAim's eased turns, Simon Says' Rotate mode) to the
 * fake sensitivity step, and leaves the rest alone (cheat build; the cases skip on legit).
 * <ul>
 *   <li>{@code 1211-fpround-on}: ViewAim turns to two alternating points with the scramble on; every tick's turn is a
 *   whole fake step in both axes, and {@code LookDither.humanized} rounds a direct call.</li>
 *   <li>{@code 1211-fpround-off}: the same turns with it off are not on that grid.</li>
 *   <li>{@code 1211-fpround-excluded}: Auto Routes' own RouteRotation (no ViewAim owner) with the scramble on is not rounded.</li>
 *   <li>{@code 1211-fpround-<act>}: the on turns with use / attack / swap / teleport in the same tick, no GrimAC flag.</li>
 * </ul>
 */
public class FingerprintRoundTests implements FabricClientGameTest {

    private static final String FP = "privacy.Fingerprint";
    private static final String DITHER = "privacy.LookDither";
    private static final int CX = -660, CZ = -660, Y = 150;
    private static final List<float[]> TURNS = new ArrayList<>();
    private static volatile boolean recording;
    private static volatile boolean routeDirect;
    private static boolean hooked;
    private static float lastYaw, lastPitch;
    /** The fake step in degrees picked by the on case, reused by the off and excluded cases. */
    private static double gridDeg;

    private static double stepDeg(double s) {
        double f = s * 0.6 + 0.2;
        return f * f * f * 8.0 * 0.15;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (String act : List.of("on", "off", "excluded", "use", "attack", "swap", "tp")) {
            try {
                one(ctx, act);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private void one(ClientGameTestContext ctx, String act) {
        String name = "1211-fpround-" + act;
        if (Scenario.skip(name)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.run(ctx, name, (s, sc) -> TestMap.on(s).platform(CX, Y, CZ, 8).survival().build(),
                    (s, sc) -> sc.log("SKIP: cheat-only feature"));
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(m -> {
                if (!recording || m.player == null) {
                    return;
                }
                float y = m.player.getYRot(), p = m.player.getXRot();
                synchronized (TURNS) {
                    TURNS.add(new float[]{y - lastYaw, p - lastPitch});
                }
                lastYaw = y;
                lastPitch = p;
                // two points far apart so every switch is a real turn
                if (routeDirect) {
                    Mod.staticCall("autoroutes.RouteRotation", "frame");
                }
            });
        }
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 8).survival().clearInventory()
                        .spawn(CX + 0.5, CZ + 0.5, 180f, 10f).build(),
                (server, scenario) -> body(ctx, server, scenario, act));
    }

    private void body(ClientGameTestContext ctx, TestServer server, Scenario scenario, String act) {
        boolean on = !act.equals("off");
        SameTick.Act a = switch (act) {
            case "use" -> SameTick.Act.USE;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        if (a == SameTick.Act.USE || a == SameTick.Act.SWAP) {
            server.command("item replace entity @p hotbar.0 with minecraft:blaze_rod");
            server.command("item replace entity @p hotbar.1 with minecraft:blaze_rod");
        }
        if (a == SameTick.Act.ATTACK) {
            server.command(String.format(Locale.ROOT, "summon minecraft:interaction %d %d %d {width:5f,height:5f,response:true}", CX, Y - 1, CZ - 2));
        }
        ctx.waitTicks(10);
        List<String> fails = new ArrayList<>();
        SameTick st = null;
        try {
            ctx.runOnClient(m -> {
                Mod.staticCall(FP, "setForTest", on);
                Mod.staticCall("util.ViewAim", "register");
            });
            ctx.waitTicks(2);
            if (a != null) {
                st = ctx.computeOnClient(m -> SameTick.start(a, 1, p -> p instanceof ServerboundMovePlayerPacket mp && mp.hasRotation(), 0, 1));
            }
            if (on) {
                // a direct call: rounded to whole steps and the pitch kept in range
                float[] r = (float[]) ctx.computeOnClient(m -> Mod.staticCall(DITHER, "humanized", 10f, 0f, 13.37f, 89.99f));
                double fake = ((Number) ctx.computeOnClient(m -> Mod.staticCall(DITHER, "fakeSensitivity"))).doubleValue();
                if (fake < 0) {
                    fails.add("no fake sensitivity was picked by a humanized turn");
                } else {
                    gridDeg = stepDeg(fake);
                    double k = (r[0] - 10f) / gridDeg;
                    if (act.equals("on") && (Math.abs(k - Math.rint(k)) > 0.02 || Math.abs(r[0] - 13.37f) < 1e-6)) {
                        fails.add("a direct humanized call was not rounded: " + r[0] + " " + r[1]);
                    }
                    if (act.equals("on") && r[1] > 90f) {
                        fails.add("pitch left -90..90: " + r[1]);
                    }
                }
            }
            ctx.runOnClient(m -> {
                lastYaw = m.player.getYRot();
                lastPitch = m.player.getXRot();
            });
            synchronized (TURNS) {
                TURNS.clear();
            }
            routeDirect = act.equals("excluded");
            recording = true;
            for (int i = 0; i < 120; i++) {
                final int n = i;
                if (a == SameTick.Act.TP && i % 10 == 5) {
                    server.command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.runOnClient(m -> {
                    boolean left = (n / 30) % 2 == 0;
                    if (routeDirect) {
                        if (n % 30 == 0) {
                            Mod.staticCall("autoroutes.RouteRotation", "beginApproach", left ? 250f : 110f, left ? 30f : -10f, false, 0f, 0f);
                        }
                    } else {
                        Vec3 eye = m.player.getEyePosition();
                        Vec3 pt = eye.add(left ? 6 : -6, left ? 2 : -1, 5);
                        Mod.staticCall("util.ViewAim", "aim", "fpround", m.player, pt, false, false);
                    }
                });
                ctx.waitTick();
            }
            recording = false;
        } finally {
            recording = false;
            routeDirect = false;
            ctx.runOnClient(m -> {
                Mod.staticCall("util.ViewAim", "release", "fpround");
                Mod.staticCall("autoroutes.RouteRotation", "clear");
                Mod.staticCall(FP, "setForTest", false);
            });
            if (st != null) {
                SameTick s = st;
                ctx.runOnClient(m -> s.close());
            }
        }
        List<float[]> turns;
        synchronized (TURNS) {
            turns = new ArrayList<>(TURNS);
        }
        if (gridDeg <= 0) {
            fails.add("no fake step known (the on case did not run first)");
        }
        int moved = 0, onGrid = 0;
        for (float[] t : turns) {
            // a turn under one fake step sits near zero on any grid, so it proves nothing either way
            if (Math.abs(t[0]) < gridDeg && Math.abs(t[1]) < gridDeg) {
                continue;
            }
            moved++;
            double ky = t[0] / gridDeg, kp = t[1] / gridDeg;
            if (Math.abs(ky - Math.rint(ky)) < 0.03 && Math.abs(kp - Math.rint(kp)) < 0.03) {
                onGrid++;
            }
        }
        scenario.log(String.format(Locale.ROOT, "%s: %d ticks turned, %d on the %.5f deg grid", act, moved, onGrid, gridDeg));
        if (moved < 10) {
            fails.add("only " + moved + " ticks turned: the feature did not act");
        } else if (on && !act.equals("excluded") && onGrid < moved) {
            fails.add((moved - onGrid) + " of " + moved + " turns were not whole fake steps");
        } else if (!on || act.equals("excluded")) {
            if (onGrid > moved / 4) {
                fails.add(onGrid + " of " + moved + " turns sat on the fake grid when they must not");
            }
        }
        if (st != null) {
            String v = st.verdict(name(act), false);
            scenario.log(st.report());
            if (v != null) {
                fails.add(v);
            }
        }
        if (!fails.isEmpty()) {
            throw new AssertionError(String.join("; ", fails));
        }
        scenario.log("PASS");
    }

    private static String name(String act) {
        return "1211-fpround-" + act;
    }
}
