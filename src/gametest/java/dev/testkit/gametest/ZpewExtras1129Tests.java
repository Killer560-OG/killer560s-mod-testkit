package dev.testkit.gametest;

import dev.testkit.gametest.ZpewCampaignTests.Shot;
import dev.testkit.gametest.ZpewCampaignTests.Station;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.ZpewCampaignTests.*;

/**
 * 1129-zpex-* (mod zpe-extras-1129): Zero Ping Etherwarp's three new settings and the two ideas that were already true.
 * <ul>
 *   <li>mana-gate: a warp the action bar's mana cannot pay for is not predicted (counted as skipped, the camera never
 *       moves); with the gate off, with enough mana, and with no figure seen it is predicted (the controls).</li>
 *   <li>camera-delay: with 100 ms the view stays on him for the first ticks after the use and then jumps to the landing;
 *       with 0 it is there from the first pending tick (the control).</li>
 *   <li>model: Show Player At Landing puts the own model's render state at the landing in third person while the warp
 *       waits, and back on him when the prediction is dropped; off, and in first person, it never moves.</li>
 *   <li>it-skip: an etherwarp item used without sneak (Instant Transmission) is never predicted, so a cast that lands in
 *       the block he stands in cannot draw a camera jump.</li>
 * </ul>
 * The accepted-position origin (a chained prediction is cast again from where the server really put him) is already
 * 1122-zpew-standeye / 1027-zpewc-chains; these cases do not repeat it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewExtras1129Tests implements FabricClientGameTest {

    private static final String FEATURE = "playerstats.PlayerStatsFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Mod.has("BuildVariant") && !Mod.isCheat()) {
            Scenario.skipped("1129-zpex", "Zero Ping Etherwarp is cheat-only");
            return;
        }
        AssertionError first = null;
        for (Runnable r : new Runnable[]{() -> manaGate(ctx), () -> cameraDelay(ctx), () -> model(ctx), () -> itSkip(ctx)}) {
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

    private static List<Station> lane() {
        return List.of(new Station("zpex", 4, List.of(sb(X0 + 12, Y, Z0, "stone")), null, 0, 0, true, ""));
    }

    private static void bar(ClientGameTestContext ctx, String text) {
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onActionBar", (Object) Component.literal(text)));
    }

    private static String mana(int cur) {
        return "§c900/900❤     §b" + cur + "/500✎ Mana";
    }

    private static void home(ClientGameTestContext ctx, TestServer server, String who) {
        tpTo(ctx, server, who, X0 + 0.5, Y, Z0 + 0.5, true);
    }

    private static Runnable fire(ClientGameTestContext ctx) {
        return pressAt(ctx, new Vec3(X0 + 12.5, Y + 1, Z0 + 0.5));
    }

    // ==== 1129-zpex-mana-gate ======================================================================================

    static void manaGate(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1129-zpex-mana-gate", (server, scenario) -> buildStations(server, lane()), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                String who = name(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                latency(ctx, 0);
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setManaGate", true));
                // each row: what the bar says, the gate switch, whether a prediction must be made
                Object[][] rows = {
                        {"no figure seen", null, true, true},
                        {"500 mana", mana(500), true, true},
                        {"20 mana, gate on", mana(20), true, false},
                        {"NOT ENOUGH MANA, gate on", "§c§lNOT ENOUGH MANA", true, false},
                        {"20 mana, gate off", mana(20), false, true},
                        {"50 mana (exactly one warp), gate on", mana(50), true, true},
                };
                for (Object[] row : rows) {
                    home(ctx, server, who);
                    if (row[1] != null) {
                        bar(ctx, (String) row[1]);
                    }
                    boolean gateOn = (Boolean) row[2];
                    boolean expect = (Boolean) row[3];
                    ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setManaGate", gateOn));
                    Shot sh = shot(ctx, hx, (String) row[0], fire(ctx), 0);
                    scenario.log("mana-gate " + sh.line());
                    if (expect ? sh.preds() != 1 || sh.camFrames() == 0 : sh.preds() != 0 || sh.camFrames() != 0 || sh.skipped() != 1) {
                        problems.add(row[0] + ": " + sh.line());
                    }
                    if (sh.warps() != 1) {
                        problems.add(row[0] + ": the server did not warp (nothing was tested): " + sh.line());
                    }
                }
            } finally {
                bar(ctx, mana(500));
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setManaGate", false));
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), "mana gate: " + problems);
        });
    }

    // ==== 1129-zpex-camera-delay ===================================================================================

    /** Per tick after a use: {pending, camera distance to the predicted eye or -1}. */
    private static List<double[]> trace(ClientGameTestContext ctx, Runnable fire, int ticks) {
        fire.run();
        List<double[]> out = new ArrayList<>();
        for (int t = 0; t < ticks; t++) {
            ctx.waitTicks(1);
            out.add(ctx.computeOnClient(mc -> {
                List<Object> pend = pendingRecords();
                if (pend.isEmpty()) {
                    return new double[]{0, -1};
                }
                Vec3 l = landingOf(pend.get(pend.size() - 1));
                Vec3 eye = new Vec3(l.x, l.y + mc.player.getEyeHeight(), l.z);
                return new double[]{pend.size(), camera(mc).distanceTo(eye)};
            }));
        }
        return out;
    }

    static void cameraDelay(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1129-zpex-camera-delay", (server, scenario) -> buildStations(server, lane()), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                String who = name(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                latency(ctx, 300);
                for (int delay : new int[]{0, 100}) {
                    ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setCameraDelayMs", delay));
                    home(ctx, server, who);
                    List<double[]> tr = trace(ctx, fire(ctx), 14);
                    StringBuilder sb = new StringBuilder();
                    int firstPending = -1;
                    int firstAtLanding = -1;
                    for (int i = 0; i < tr.size(); i++) {
                        double[] s = tr.get(i);
                        sb.append(String.format(Locale.ROOT, " [%d:%.0f/%.2f]", i, s[0], s[1]));
                        if (s[0] > 0 && firstPending < 0) {
                            firstPending = i;
                        }
                        if (s[0] > 0 && s[1] >= 0 && s[1] < 0.05 && firstAtLanding < 0) {
                            firstAtLanding = i;
                        }
                    }
                    scenario.log("camera-delay " + delay + " ms: tick:pending/cam-vs-landing-eye" + sb);
                    if (firstPending < 0 || firstAtLanding < 0) {
                        problems.add("delay " + delay + ": no pending tick with the camera at the landing" + sb);
                    } else if (delay == 0 && firstAtLanding != firstPending) {
                        problems.add("delay 0: camera not at the landing from the first pending tick" + sb);
                    } else if (delay == 100 && (firstAtLanding <= firstPending || tr.get(firstPending)[1] < 0.5)) {
                        problems.add("delay 100: camera was not held at the first pending tick" + sb);
                    }
                    ctx.waitTicks(15);
                }
            } finally {
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setCameraDelayMs", 0));
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), "camera delay: " + problems);
        });
    }

    // ==== 1129-zpex-model ==========================================================================================

    /** {distance of the own model's render state to the landing, to the player} now (the pending prediction's landing). */
    private static double[] modelNow(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            List<Object> pend = pendingRecords();
            var state = mc.getEntityRenderDispatcher().extractEntity(mc.player, 1.0f);
            Vec3 at = new Vec3(state.x, state.y, state.z);
            double toLanding = pend.isEmpty() ? -1 : at.distanceTo(landingOf(pend.get(pend.size() - 1)));
            return new double[]{pend.size(), toLanding, at.distanceTo(mc.player.position())};
        });
    }

    static void model(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1129-zpex-model", (server, scenario) -> buildStations(server, lane()), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                String who = name(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                latency(ctx, 0);
                // {name, setting on, third person, model must be drawn at the landing while pending}
                Object[][] rows = {
                        {"on, third person", true, true, true},
                        {"off, third person", false, true, false},
                        {"on, first person", true, false, false},
                };
                for (Object[] row : rows) {
                    boolean on = (Boolean) row[1];
                    boolean third = (Boolean) row[2];
                    boolean expect = (Boolean) row[3];
                    ctx.runOnClient(mc -> {
                        Mod.set(ZP_CFG, "setShowPlayerAtLanding", on);
                        mc.options.setCameraType(third ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
                    });
                    home(ctx, server, who);
                    ctx.waitTicks(3);
                    // the server ignores the use: the prediction waits out Give Up After (1000 ms) and is dropped
                    hx.call("dungeon.abilities", "enabled", false);
                    fire(ctx).run();
                    int drawn = 0;
                    int pendingTicks = 0;
                    int backOnHim = 0;
                    for (int t = 0; t < 40; t++) {
                        ctx.waitTicks(1);
                        double[] m = modelNow(ctx);
                        if (m[0] > 0) {
                            pendingTicks++;
                            if (m[1] >= 0 && m[1] < 0.01) {
                                drawn++;
                            }
                        } else if (pendingTicks > 0 && m[2] < 0.05) {
                            backOnHim++;
                        }
                    }
                    hx.call("dungeon.abilities", "enabled", true);
                    scenario.log("model " + row[0] + ": pending " + pendingTicks + " ticks, model at the landing in " + drawn
                            + ", back on him after the drop in " + backOnHim + " ticks");
                    if (pendingTicks < 10) {
                        problems.add(row[0] + ": prediction pending only " + pendingTicks + " ticks (nothing was tested)");
                    } else if (expect && (drawn != pendingTicks || backOnHim < 5)) {
                        problems.add(row[0] + ": model at the landing in " + drawn + " of " + pendingTicks
                                + " pending ticks, back on him in " + backOnHim);
                    } else if (!expect && drawn != 0) {
                        problems.add(row[0] + ": model moved to the landing in " + drawn + " ticks");
                    }
                    ctx.waitTicks(5);
                }
            } finally {
                ctx.runOnClient(mc -> {
                    Mod.set(ZP_CFG, "setShowPlayerAtLanding", false);
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                });
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), "model: " + problems);
        });
    }

    // ==== 1129-zpex-it-skip ========================================================================================

    static void itSkip(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1129-zpex-it-skip", (server, scenario) -> buildStations(server, lane()), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                String who = name(ctx);
                latency(ctx, 0);
                home(ctx, server, who);
                ctx.waitTicks(6);
                // no sneak: Instant Transmission. Aimed at the floor under his feet, then level (a real hop: the server's
                // Transmission stops dead on a downward look).
                Runnable[] fires = {pressAt(ctx, new Vec3(X0 + 0.5, Y, Z0 + 0.5)), press(ctx, -90f, 0f)};
                for (int i = 0; i < fires.length; i++) {
                    home(ctx, server, who);
                    Shot sh = shot(ctx, hx, "no sneak", fires[i], 0);
                    scenario.log("it-skip " + sh.line());
                    if (sh.preds() != 0 || sh.camFrames() != 0 || i == 1 && sh.transmissions() != 1) {
                        problems.add("predicted a no-sneak (Instant Transmission) use, or the server never transmitted: " + sh.line());
                    }
                }
            } finally {
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), "it skip: " + problems);
        });
    }
}
