package dev.testkit.gametest;

import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 1222-zpew-onelook: his own warps on a server that runs only the uses at a tick's first look, as Hypixel main does
 * ({@code dungeon.oneLook}). Warps Per Tick sends its extras at the look of his click, so all ten must run in either Multi
 * Warp Mode, also once the mod has learned the rule. Aimed Warps sends each press in a tick of its own (a banked one
 * in Blink, a split chain in No Blink), so every look must land in either mode. The control is the harness's own three uses at three looks in one tick: one runs.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewOneLook1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-zpew-onelook";
    private static final String ZP_CFG = ZpewCampaignTests.ZP_CFG;
    private static final int LAT = 150;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "Multi Warps is cheat-only");
            return;
        }
        // The control draws BadPacketsJ; every shot after it is judged on its own mark.
        Scenario.runExpectingFlags(ctx, NAME, (server, scenario) -> ZpewMultiTickTests.build(server), (server, scenario) -> {
            scenario.assertDetectorWorks();
            Hx hx = null;
            boolean gate = false;
            List<String> problems = new ArrayList<>();
            try {
                hx = ZpewCampaignTests.setUp(ctx, 4);
                ZpewMultiTickTests.hookTicks(ctx);
                String who = ZpewCampaignTests.name(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                ZpewCampaignTests.latency(ctx, LAT);
                hx.call("dungeon.oneLook", "on", true);
                ZpewLooksTests.Result control = ZpewLooksTests.shot(ctx, server, hx, scenario, who, LAT, "bare n=3",
                        ZpewLooksTests.harness("bare", 3), 3);
                int dropped = hx.call("dungeon.oneLook", "on", true).getAsInt();
                if (control.warps() != 1 || dropped != 2) {
                    problems.add("control: the server ran " + control.warps() + " and dropped " + dropped + " of three looks");
                }
                for (boolean noBlink : new boolean[]{false, true}) {
                    mode(ctx, noBlink);
                    ZpewMultiTickTests.setWpt(ctx, 10);
                    server.mark();
                    String label = "wpt-10 " + (noBlink ? "no blink" : "blink");
                    problems.addAll(ZpewMultiTickTests.shot(ctx, server, hx, scenario, who, LAT, label, 1,
                            () -> ctx.getInput().pressKey(o -> o.keyUse), 10, 10, 9));
                    if (!scenario.flags().isEmpty()) {
                        problems.add(label + ": " + scenario.flags());
                    }
                }
                ZpewMultiTickTests.setWpt(ctx, 1);
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setAimedWarps", true));
                gate = BlinkTests.setUp(ctx, 20);
                BlinkTests.chargeOn(ctx);
                ZpewLooksTests.waitAimed = true;
                for (boolean noBlink : new boolean[]{false, true}) {
                    mode(ctx, noBlink);
                    for (int n : new int[]{3, 5}) {
                        Vec3 at = ZpewLooksTests.feet(0);
                        ZpewCampaignTests.tpTo(ctx, server, who, at.x, at.y, at.z, true);
                        ctx.waitTicks(30); // the bank fills standing still
                        String label = "aimed n=" + n + (noBlink ? " no blink" : " blink");
                        ZpewLooksTests.Result r = ZpewLooksTests.shot(ctx, server, hx, scenario, who, LAT, label,
                                ZpewLooksTests.presses(ctx, n), n);
                        // No Blink (flags) sends the presses as a split chain, with no bank.
                        if (!ZpewLooksTests.landedAll(r, n) || !r.flags().stream().allMatch(f -> noBlink
                                && (f.contains("BadPacketsJ") || f.contains("Timer") || f.contains("PacketOrderO")
                                || f.contains("Post")))) {
                            problems.add(label + ": " + r);
                        }
                    }
                }
                dropped = hx.call("dungeon.oneLook").getAsInt();
                if (dropped != 0) {
                    problems.add("the server dropped " + dropped + " of the mod's uses");
                }
            } finally {
                ZpewLooksTests.waitAimed = false;
                ZpewCampaignTests.atTickStart = null;
                BlinkTests.chargeOff(ctx);
                BlinkTests.tearDown(ctx, gate);
                mode(ctx, false);
                ctx.runOnClient(mc -> {
                    Mod.set(ZP_CFG, "setAimedWarps", false);
                    Mod.set(ZP_CFG, "setWarpsPerTick", 1);
                });
                if (hx != null) {
                    hx.call("dungeon.oneLook", "on", false);
                }
                ZpewCampaignTests.tearDown(ctx, hx);
            }
            if (!problems.isEmpty()) {
                throw new AssertionError(NAME + ": " + problems);
            }
        });
    }

    private static void mode(ClientGameTestContext ctx, boolean noBlink) {
        ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setNoBlink", noBlink));
    }
}
