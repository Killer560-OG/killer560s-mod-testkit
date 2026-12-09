package dev.testkit.gametest;

import dev.testkit.gametest.ZpewCampaignTests.Station;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.ZpewCampaignTests.*;

/**
 * 1208-zpew-uncrouch-camera: a Zero Ping Etherwarp use, then crouch released (in the use's own tick and one tick later),
 * while the prediction waits on a slow server. The camera's height above the landing may only glide up (vanilla's
 * sneak-to-stand glide): no jump bigger than 0.2 in one tick and no step back down, through the handover to the server's
 * real position.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewUncrouch1208Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Mod.has("BuildVariant") && !Mod.isCheat()) {
            Scenario.skipped("1208-zpew-uncrouch-camera", "Zero Ping Etherwarp is cheat-only");
            return;
        }
        AssertionError first = null;
        for (Runnable r : new Runnable[]{() -> uncrouchCamera(ctx), () -> sameTick(ctx)}) {
            try {
                r.run();
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void uncrouchCamera(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-zpew-uncrouch-camera", (server, scenario) -> buildStations(server,
                List.of(new Station("zpuc", 4, List.of(sb(X0 + 12, Y, Z0, "stone")), null, 0, 0, true, ""))), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                String who = name(ctx);
                latency(ctx, 300);
                for (int release : new int[]{0, 1}) {
                    ctx.getInput().holdKey(o -> o.keyShift);
                    tpTo(ctx, server, who, X0 + 0.5, Y, Z0 + 0.5, true);
                    ctx.waitTicks(10);
                    Runnable fire = pressAt(ctx, new Vec3(X0 + 12.5, Y + 1, Z0 + 0.5));
                    fire.run();
                    if (release == 0) {
                        ctx.getInput().releaseKey(o -> o.keyShift);
                    }
                    List<double[]> tr = new ArrayList<>();
                    double[] landing = null;
                    for (int t = 0; t < 30; t++) {
                        if (t == release && release > 0) {
                            ctx.getInput().releaseKey(o -> o.keyShift);
                        }
                        ctx.waitTicks(1);
                        final double[] lastLanding = landing;
                        double[] s = ctx.computeOnClient(mc -> {
                            List<Object> pend = pendingRecords();
                            Vec3 cam = camera(mc);
                            if (!pend.isEmpty()) {
                                Vec3 l = landingOf(pend.get(pend.size() - 1));
                                return new double[]{1, cam.y - l.y, l.x, l.y, cam.distanceTo(new Vec3(l.x, cam.y, l.z))};
                            }
                            if (lastLanding == null) {
                                return new double[]{0, 0, 0, 0, 0};
                            }
                            // the prediction lands 0.05 above the block; the test server stands him on the block itself
                            return new double[]{0, cam.y - (mc.player.getY() + 0.05), lastLanding[2], lastLanding[3], 0};
                        });
                        if (s[0] > 0) {
                            landing = s;
                        }
                        tr.add(s);
                    }
                    int firstPending = -1;
                    int pendingTicks = 0;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < tr.size(); i++) {
                        sb.append(String.format(Locale.ROOT, " %d:%.0f/%.3f", i, tr.get(i)[0], tr.get(i)[1]));
                        if (tr.get(i)[0] > 0) {
                            pendingTicks++;
                            if (firstPending < 0) {
                                firstPending = i;
                            }
                        }
                    }
                    scenario.log("uncrouch release@" + release + " tick:pending/eyeOverLanding" + sb);
                    if (firstPending < 0 || pendingTicks < 3) {
                        problems.add("release@" + release + ": no prediction pending (nothing tested)" + sb);
                        continue;
                    }
                    if (tr.get(firstPending)[1] > 1.5) {
                        problems.add(String.format(Locale.ROOT, "release@%d: eye already %.3f over the landing when the warp went out (vanilla still glides up from 1.27):%s",
                                release, tr.get(firstPending)[1], sb));
                    }
                    for (int i = firstPending + 1; i < tr.size(); i++) {
                        double d = tr.get(i)[1] - tr.get(i - 1)[1];
                        if (d > 0.2 || d < -0.02) {
                            problems.add(String.format(Locale.ROOT, "release@%d: camera height stepped %.3f at tick %d:%s",
                                    release, d, i, sb));
                            break;
                        }
                    }
                    ctx.waitTicks(15);
                }
            } finally {
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), "uncrouch camera: " + problems);
        });
    }

    /**
     * 1208-zpew-uncrouch-sametick: the use, the crouch release and a hotbar swap to a second etherwarp item all land in
     * one client tick. The wire must carry the use_item, the crouch change and the set_carried_item in that tick, the warp
     * must still be predicted and answered, and the anticheat summary must show no flag (default and experimental Grim).
     */
    private static void sameTick(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-zpew-uncrouch-sametick", (server, scenario) -> buildStations(server,
                List.of(new Station("zpus", 4, List.of(sb(X0 + 12, Y, Z0, "stone")), null, 0, 0, true, ""))), (server, scenario) -> {
            Hx hx = null;
            try {
                hx = setUp(ctx, 4);
                hx.give(1, aotv(4));
                String who = name(ctx);
                latency(ctx, 0);
                java.util.Map<Long, java.util.List<String>> byTick = java.util.Collections.synchronizedMap(new java.util.TreeMap<>());
                long p0 = num(ctx, "predictions");
                int pos0 = POSITIONS.get();
                ctx.getInput().holdKey(o -> o.keyShift);
                tpTo(ctx, server, who, X0 + 0.5, Y, Z0 + 0.5, true);
                ctx.waitTicks(10);
                ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = p -> {
                    if (mc.level != null) {
                        byTick.computeIfAbsent(mc.level.getGameTime(), k -> new java.util.ArrayList<>())
                                .add(p.type().id().getPath());
                    }
                });
                Runnable fire = pressAt(ctx, new Vec3(X0 + 12.5, Y + 1, Z0 + 0.5));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
                ctx.getInput().releaseKey(o -> o.keyShift);
                fire.run();
                ctx.waitTicks(25);
                ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = null);
                long preds = num(ctx, "predictions") - p0;
                int positions = POSITIONS.get() - pos0;
                String all = byTick.toString();
                scenario.log("uncrouch sametick predictions=" + preds + " serverPositions=" + positions + " wire=" + all);
                boolean sameTick = false;
                for (java.util.List<String> ids : byTick.values()) {
                    boolean use = ids.contains("use_item");
                    boolean carried = ids.contains("set_carried_item");
                    boolean crouch = ids.contains("player_input") || ids.contains("player_command");
                    sameTick |= use && carried && crouch;
                }
                check(sameTick, "use_item, set_carried_item and the crouch change never went out in one tick: " + all);
                check(preds >= 1, "no warp was predicted (nothing tested): " + all);
                check(positions >= 1, "the server never teleported him (nothing tested): " + all);
            } finally {
                ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = null);
                tearDown(ctx, hx);
            }
        });
    }
}
