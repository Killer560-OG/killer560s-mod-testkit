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
 * ({@code dungeon.oneLook}). Warps Per Tick sends its extras at the look of his click, so all ten must run, also once the
 * mod has learned the rule. Aimed Warps sends each press in a banked tick of its own, so every look must land; with no bank
 * (and an old config naming the removed bankless mode) it sends no tick end of its own. The control is the harness's own
 * three uses at three looks in one tick: one runs.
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
                ZpewMultiTickTests.setWpt(ctx, 10);
                server.mark();
                problems.addAll(ZpewMultiTickTests.shot(ctx, server, hx, scenario, who, LAT, "wpt-10", 1,
                        () -> ctx.getInput().pressKey(o -> o.keyUse), 10, 10, 9));
                if (!scenario.flags().isEmpty()) {
                    problems.add("wpt-10: " + scenario.flags());
                }
                ZpewMultiTickTests.setWpt(ctx, 1);
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setAimedWarps", true));
                gate = BlinkTests.setUp(ctx, 20);
                BlinkTests.chargeOn(ctx);
                ZpewLooksTests.waitAimed = true;
                for (int n : new int[]{3, 5}) {
                    Vec3 at = ZpewLooksTests.feet(0);
                    ZpewCampaignTests.tpTo(ctx, server, who, at.x, at.y, at.z, true);
                    ctx.waitTicks(30); // the bank fills standing still
                    String label = "aimed n=" + n;
                    ZpewLooksTests.Result r = ZpewLooksTests.shot(ctx, server, hx, scenario, who, LAT, label,
                            ZpewLooksTests.presses(ctx, n), n);
                    if (!ZpewLooksTests.landedAll(r, n) || !r.flags().isEmpty()) {
                        problems.add(label + ": " + r);
                    }
                }
                dropped = hx.call("dungeon.oneLook").getAsInt();
                if (dropped != 0) {
                    problems.add("the server dropped " + dropped + " of the mod's uses");
                }
                // No bank: the presses are left to the game, with no tick end of the mod's own behind them.
                BlinkTests.chargeOff(ctx);
                NoBankWire.oldConfig(ctx, true);
                ctx.waitTicks(30);
                NoBankWire.watch(ctx);
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
                ZpewLooksTests.presses(ctx, 5).run();
                ctx.waitTicks(20);
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
                long uses = dev.testkit.harness.WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:use_item")).count();
                int extra = NoBankWire.extraEnds();
                System.out.println("[onelook] aimed n=5 with no bank: " + uses + " use(s), tick ends beyond the client's ticks " + extra);
                if (uses < 1 || extra > 2) {
                    problems.add("aimed with no bank: " + uses + " use(s), " + extra + " extra tick end(s)");
                }
            } finally {
                ZpewLooksTests.waitAimed = false;
                ZpewCampaignTests.atTickStart = null;
                BlinkTests.chargeOff(ctx);
                BlinkTests.tearDown(ctx, gate);
                NoBankWire.oldConfig(ctx, false);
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
}
