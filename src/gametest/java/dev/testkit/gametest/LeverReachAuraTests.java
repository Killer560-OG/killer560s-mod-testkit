package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * leverreach-rest-1202: how far the REAL Secret Aura clicks a lever, a chest and an essence skull on GrimAC (default and
 * experimental, by the checkout's config), standing still at a measured distance from the block's full cube, 4.30 to
 * 4.60. Aura Range is 4.5 (its cap). Each row: box distance, clicks that went out, whether the block answered, GrimAC
 * lines. Fails on any GrimAC line, on a click past 4.5, and when the control (4.30) was not clicked (the feature acted).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class LeverReachAuraTests implements FabricClientGameTest {

    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    private static final int FLOOR_Y = 150;
    private static final int FEET_Y = 151;
    private static final double EYE = 1.62;
    private static final int X0 = -800;
    private static final int Z0 = -500;
    private static final String ESSENCE_ID = "[I;677717835,815216974,-2125861790,-1670195120]";
    private static final double[] DISTS = {4.30, 4.40, 4.45, 4.48, 4.49, 4.495, 4.499, 4.50, 4.52, 4.55, 4.60};
    private static final String[] KINDS = {"lever", "chest", "skull"};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String name = "1202-leverreach-aura";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Scenario.labelServerAs(DUNGEON_LABEL);
        Scenario.runJudgingOwnFlags(ctx, name,
                (server, scenario) -> {
                    TestMap map = TestMap.on(server)
                            .floor(X0 - 4, FLOOR_Y, Z0 - 8, X0 + 4 * DISTS.length + 4, Z0 + 6 * 12 + 4)
                            .catchFloor(120).survival().clearInventory().skyblockSidebar("F7");
                    for (int r = 0; r < 6; r++) {
                        int y = r % 2 == 0 ? FEET_Y + 1 : FEET_Y + 3;
                        int z = Z0 + r * 12;
                        for (int i = 0; i < DISTS.length; i++) {
                            int x = X0 + 4 * i;
                            switch (KINDS[r / 2]) {
                                case "lever" -> map.command("setblock " + x + " " + y + " " + (z + 1) + " minecraft:stone")
                                        .command("setblock " + x + " " + y + " " + z + " minecraft:lever[face=wall,facing=north,powered=false]");
                                case "chest" -> map.command("setblock " + x + " " + y + " " + z + " minecraft:chest[facing=north]");
                                default -> map.command("setblock " + x + " " + y + " " + z
                                        + " minecraft:player_head[rotation=8]{profile:{id:" + ESSENCE_ID + ",name:\"WitherEssence\"}}");
                            }
                        }
                    }
                    map.spawn(X0 + 0.5, Z0 - 5.5, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(30);
                    ctx.runOnClient(mc -> {
                        Object cfg = ModUnderTest.config(CHEAT_CFG);
                        ModUnderTest.set(cfg, "setAuraChests", true);
                        ModUnderTest.set(cfg, "setAuraLevers", true);
                        ModUnderTest.set(cfg, "setAuraEssence", true);
                        ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                        ModUnderTest.set(cfg, "setAuraRange", 4.5);
                    });
                    List<String> rows = new ArrayList<>();
                    List<String> bad = new ArrayList<>();
                    PacketWatch.start();
                    for (int r = 0; r < 6; r++) {
                        boolean above = r % 2 == 1;
                        int y = above ? FEET_Y + 3 : FEET_Y + 1;
                        int z = Z0 + r * 12;
                        for (int i = 0; i < DISTS.length; i++) {
                            double d = DISTS[i];
                            int x = X0 + 4 * i;
                            BlockPos cell = new BlockPos(x, y, z);
                            double dy = Math.max(0, y - (FEET_Y + EYE));
                            double h = Math.sqrt(d * d - dy * dy);
                            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
                            server.command(String.format(Locale.ROOT, "tp @p %.6f %d %.6f 0 0", x + 0.5, FEET_Y, z - h));
                            ctx.waitFor(mc -> Math.abs(mc.player.getZ() - (z - h)) < 0.01 && mc.player.onGround(), 200);
                            ctx.waitTicks(14);
                            double box = ctx.computeOnClient(mc -> Math.sqrt(new AABB(cell).distanceToSqr(mc.player.getEyePosition())));
                            int f0 = scenario.flags().size();
                            int u0 = PacketWatch.totalUses();
                            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", true));
                            int first = -1;
                            for (int t = 1; t <= 40; t++) {
                                ctx.waitTick();
                                if (first < 0 && PacketWatch.totalUses() > u0) {
                                    first = t;
                                }
                                if (first >= 0 && t >= first + 12) {
                                    break;
                                }
                            }
                            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
                            int uses = PacketWatch.totalUses() - u0;
                            boolean answered = ctx.computeOnClient(mc -> {
                                var s = mc.level.getBlockState(cell);
                                return s.hasProperty(LeverBlock.POWERED) ? s.getValue(LeverBlock.POWERED) : dev.testkit.compat.McCompat.screen(mc) != null || uses > 0;
                            });
                            ctx.runOnClient(mc -> {
                                dev.testkit.compat.McCompat.setScreen(mc, null);
                                return;
                            });
                            ctx.waitTicks(4);
                            List<String> fl = scenario.flags();
                            List<String> mine = new ArrayList<>(fl.subList(Math.min(f0, fl.size()), fl.size()));
                            String row = String.format(Locale.ROOT, "%-5s %-5s box %.4f  uses %d (first at tick %d)  answered %s  flags %d %s",
                                    KINDS[r / 2], above ? "above" : "level", box, uses, first, answered, mine.size(),
                                    mine.isEmpty() ? "" : mine.get(0).replaceAll("\\s+", " "));
                            rows.add(row);
                            scenario.log("ROW " + row);
                            if (!mine.isEmpty()) {
                                bad.add(row);
                            } else if (box > 4.5 + 1e-9 && uses > 0) {
                                bad.add("CLICK PAST 4.5: " + row);
                            } else if (box > 4.481 && uses > 0) {
                                bad.add("CLICK PAST THE 4.48 HOLD (a block this far must wait): " + row);
                            } else if (d == 4.30 && uses == 0) {
                                bad.add("CONTROL NOT CLICKED (the feature did not act): " + row);
                            }
                        }
                    }
                    PacketWatch.stop();
                    ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
                    scenario.log("leverreach-rest-1202 Secret Aura sweep:\n" + String.join("\n", rows));
                    if (!bad.isEmpty()) {
                        throw new AssertionError(bad.size() + " bad row(s):\n" + String.join("\n", bad));
                    }
                });
    }
}
