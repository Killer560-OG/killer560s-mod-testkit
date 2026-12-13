package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.GuardianRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * cbhide-1213. {@code 1213-sim-beams-stays-done}: after the fourth pair Hypixel takes the room's center apart (a joined lantern
 * turns to air about 1.5 s before the tab list says done) and may resend lanterns; the solver must draw nothing on any tick.
 * {@code 1213-sim-beams-hide-beam}: Hide Completed Beams drops the game's beam (an invisible guardian at one lantern aiming at an
 * armor stand half a block under the other, as his logger recorded it) for a pair as the solver pairs them and keeps any other.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBeamsHide1213Tests implements FabricClientGameTest {

    static final String STAYS = "1213-sim-beams-stays-done";
    static final String BEAM = "1213-sim-beams-hide-beam";
    private static final String CREEPER = "roomsim.puzzles.SimCreeperPuzzle";
    private static final String BEAMS = "puzzlesolvers.BeamsSolverFeature";
    private static final String CFG = "puzzlesolvers.BeamsSolverConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean stays = !Scenario.skip(STAYS);
        boolean beam = !Scenario.skip(BEAM);
        if (!stays && !beam) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) {
            if (stays) Scenario.skipped(STAYS, "legit jar: the sim floor graph is cheat-only");
            if (beam) Scenario.skipped(BEAM, "legit jar: the sim floor graph is cheat-only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            if (stays) Scenario.skipped(STAYS, "needs real room captures and room database");
            if (beam) Scenario.skipped(BEAM, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"));
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> staysFail = new ArrayList<>();
        List<String> beamFail = new ArrayList<>();
        try {
            SimPlannerGapsTests.buildFloor(ctx, STAYS, SimBeamsExit1129Tests.floorCode());
            body(ctx, staysFail, beamFail);
        } catch (Throwable t) {
            staysFail.add("scenario threw: " + t);
            beamFail.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                hideSwitch(cfg, false);
                Mod.call(cfg, "setEnabled", false);
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave");
            });
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        List<String> failed = new ArrayList<>();
        if (stays) report(STAYS, staysFail, failed);
        if (beam) report(BEAM, beamFail, failed);
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void report(String name, List<String> fails, List<String> failed) {
        if (fails.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", fails));
            failed.add(name + ": " + String.join("; ", fails));
        }
    }

    private static boolean hideSwitch(Object cfg, boolean on) {
        try {
            Mod.call(cfg, "setHideCompletedBeams", on);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> staysFail, List<String> beamFail) {
        BlockPos start = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            int r = SimAcDomeLever1128Tests.roomNamed(layout, "Creeper Beams");
            int[] cr = r < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            return cr == null ? null : (BlockPos) ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                    new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{16, 74, 14, cr});
        });
        ctx.waitTicks(40);
        if (start == null || !SimPlannerGapsTests.place(ctx, Vec3.atBottomCenterOf(start.above()))) {
            staysFail.add("could not put him on the Creeper Beams platform " + start);
            beamFail.add("could not put him on the Creeper Beams platform " + start);
            return;
        }
        List<BlockPos[]> pairs = ctx.computeOnClient(mc -> {
            List<BlockPos[]> out = new ArrayList<>();
            for (Object p : (List<?>) Mod.field(CREEPER, "worldPairs")) {
                out.add(new BlockPos[]{(BlockPos) Mod.call(p, "a"), (BlockPos) Mod.call(p, "b")});
            }
            return out;
        });
        ctx.runOnClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setShowMode", Mod.enumValue(CFG + "$ShowMode", "ALL"));
        });
        ctx.waitTicks(10);
        if (pairs.size() < 5 || drawn(ctx) < 5) {
            staysFail.add("the solver drew " + drawn(ctx) + " of " + pairs.size() + " pairs before the first beam");
            beamFail.add("fewer than 5 pairs drawn");
            return;
        }
        beams(ctx, pairs, beamFail);

        for (int i = 0; i < 4; i++) {
            BlockPos[] pair = pairs.get(i);
            if (i < 3) {
                ctx.runOnClient(mc -> {
                    Mod.staticCall(CREEPER, "tryConnectAt", pair[0]);
                    Mod.staticCall(CREEPER, "tryConnectAt", pair[1]);
                });
            } else {
                // Client side only, so the sim never completes the puzzle and neither the tab list nor the map says done.
                set(ctx, pair[0], true);
                set(ctx, pair[1], true);
            }
            ctx.waitTicks(10);
        }
        int solved = drawn(ctx);
        System.out.println("[" + STAYS + "] drawn after four beams " + solved);
        if (solved != 0) {
            staysFail.add("still drew " + solved + " pair(s) after four beams");
        }
        // Hypixel's teardown: a joined lantern turns to air. Then a resend: a joined pair reads as lit again.
        ctx.runOnClient(mc -> mc.level.setBlock(pairs.get(0)[0], Blocks.AIR.defaultBlockState(), 3));
        int worst = worstDrawn(ctx, 20);
        System.out.println("[" + STAYS + "] worst drawn with a joined lantern gone " + worst);
        if (worst != 0) {
            staysFail.add("drew " + worst + " pair(s) again once a joined lantern turned to air");
        }
        set(ctx, pairs.get(3)[0], false);
        set(ctx, pairs.get(3)[1], false);
        worst = worstDrawn(ctx, 20);
        System.out.println("[" + STAYS + "] worst drawn after the resend " + worst);
        if (worst != 0) {
            staysFail.add("drew " + worst + " pair(s) again after lanterns were resent");
        }
        // The sim arming the same room again: the latch has to let go.
        ctx.runOnClient(mc -> Mod.staticCall(CREEPER, "reset"));
        ctx.waitTicks(20);
        System.out.println("[" + STAYS + "] drawn after the room was armed again " + drawn(ctx));
        if (drawn(ctx) < 5) {
            staysFail.add("drew " + drawn(ctx) + " pair(s) after the room was armed again, want the solver back");
        }
    }

    private static void beams(ClientGameTestContext ctx, List<BlockPos[]> pairs, List<String> fails) {
        BlockPos[] p = pairs.get(0);
        // {guardian lantern, target lantern}: as paired, as paired the other way round, joined to another pair's lantern.
        BlockPos[][] ends = {{p[0], p[1]}, {p[1], p[0]}, {pairs.get(1)[0], pairs.get(2)[1]}};
        List<Entity> made = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (int i = 0; i < ends.length; i++) {
                made.add(beamEntities(mc, ends[i][0], ends[i][1], 1213000 + i * 2, made));
            }
        });
        List<Entity> guardians = new ArrayList<>();
        for (int i = 1; i < made.size(); i += 2) guardians.add(made.get(i));
        ctx.waitTicks(3);
        String off = shown(ctx, guardians);
        System.out.println("[" + BEAM + "] switch off (default): beams shown " + off);
        if (!off.equals("111")) fails.add("with the switch off the beams read " + off + ", want 111");
        boolean has = ctx.computeOnClient(mc -> hideSwitch(Mod.cfg(CFG), true));
        if (!has) fails.add("the Hide Completed Beams switch does not exist in this jar");
        ctx.waitTicks(3);
        String on = shown(ctx, guardians);
        System.out.println("[" + BEAM + "] switch on: beams shown " + on);
        if (!on.equals("001")) fails.add("with the switch on the beams read " + on + ", want 001");
        if (has) {
            boolean kept = ctx.computeOnClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "save");
                Mod.staticCall(CFG, "load");
                return (Boolean) Mod.call(Mod.cfg(CFG), "isHideCompletedBeams");
            });
            if (!kept) fails.add("the switch did not survive a save and load");
        }
        ctx.runOnClient(mc -> made.forEach(Entity::discard));
    }

    /** Adds the armor stand to {@code made} and returns the guardian aiming at it. */
    @SuppressWarnings("unchecked")
    private static Entity beamEntities(Minecraft mc, BlockPos from, BlockPos to, int id, List<Entity> made) {
        Entity stand = create(mc, "minecraft:armor_stand");
        stand.setId(id);
        stand.setPos(to.getX() + 0.5, to.getY() - 0.5, to.getZ() + 0.5);
        stand.setNoGravity(true);
        mc.level.addEntity(stand);
        made.add(stand);
        Guardian g = (Guardian) create(mc, "minecraft:guardian");
        g.setId(id + 1);
        g.setPos(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        g.setNoGravity(true);
        mc.level.addEntity(g);
        try {
            var f = Guardian.class.getDeclaredField("DATA_ID_ATTACK_TARGET");
            f.setAccessible(true);
            g.getEntityData().set((EntityDataAccessor<Integer>) f.get(null), id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return g;
    }

    private static Entity create(Minecraft mc, String type) {
        return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(type)).create(mc.level, EntitySpawnReason.COMMAND);
    }

    /** One character per guardian: 1 when the renderer would draw its beam. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String shown(ClientGameTestContext ctx, List<Entity> guardians) {
        return ctx.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (Entity g : guardians) {
                EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(g);
                GuardianRenderState state = (GuardianRenderState) renderer.createRenderState(g, 1.0f);
                out.append(state.attackTargetPosition == null ? '0' : '1');
            }
            return out.toString();
        });
    }

    private static void set(ClientGameTestContext ctx, BlockPos pos, boolean joined) {
        ctx.runOnClient(mc -> mc.level.setBlock(pos,
                (joined ? Blocks.PRISMARINE : Blocks.SEA_LANTERN).defaultBlockState(), 3));
    }

    private static int drawn(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc ->
                ((List<?>) Mod.staticCall(BEAMS, "drawnPairsForTest", mc.player.getEyePosition())).size());
    }

    private static int worstDrawn(ClientGameTestContext ctx, int ticks) {
        int worst = 0;
        for (int i = 0; i < ticks; i++) {
            ctx.waitTicks(1);
            worst = Math.max(worst, drawn(ctx));
        }
        return worst;
    }
}
