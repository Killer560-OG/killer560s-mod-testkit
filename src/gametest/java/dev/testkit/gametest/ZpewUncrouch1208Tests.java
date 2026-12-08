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
                            return new double[]{0, cam.y - lastLanding[3], lastLanding[2], lastLanding[3], 0};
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
}
