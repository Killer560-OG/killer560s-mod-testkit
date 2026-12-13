package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * stairsmini-1202 (killer560 12-02: "In stairs ... you do not need to kill the other mini-boss that is up higher"):
 * <b>1202-sim-stairs-mini</b> - a built sim floor with Stairs pinned and two minibosses in it, one at its low mob spot and one
 * at its high one. Mob ESP's starred list (Auto Clear's target list) holds only the lower one; the lower one walked up to the
 * upper height (server teleport) is still listed. Fails on a jar that ignores no Stairs mini (both listed).
 */
public class SimStairsMini1202Tests implements FabricClientGameTest {

    private static final Set<String> NAMES = Set.of("Lost Adventurer", "Shadow Assassin");
    private static final String LIB = "com.killer560.hub.roomsim.RoomLibrary";

    String name() {
        return "1202-sim-stairs-mini";
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name())) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        List<String> problems = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name(), "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIB, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIB, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
        });
        Report.caseStarted(name());
        try {
            body(ctx, problems, facts);
        } catch (Throwable t) {
            problems.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                SimBloodCampTests.prefs(false, false, false);
                ModUnderTest.staticCall(SimBloodRushTests.LOOKS, "resetForTest", new Class<?>[]{boolean.class}, new Object[]{true});
            });
            SimMobFloorTests.leave(ctx);
        }
        Report.caseFinished(name(), problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                problems.isEmpty() ? String.join("; ", facts) : String.join("; ", problems), List.of(), List.of());
        SuiteVerdict.finished(name());
        if (!problems.isEmpty()) {
            throw new AssertionError(name() + ": " + String.join("; ", problems));
        }
        System.out.println("PASS " + facts);
    }

    /** The y of every miniboss Mob ESP lists, ascending. Client thread. */
    @SuppressWarnings("unchecked")
    private static List<Double> listedYs(net.minecraft.client.Minecraft mc) {
        List<Double> ys = new ArrayList<>();
        for (Object e : (List<Object>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature", "starredMobs",
                new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})) {
            if (e instanceof net.minecraft.world.entity.player.Player p && NAMES.contains(p.getName().getString())) {
                ys.add(p.getY());
            }
        }
        java.util.Collections.sort(ys);
        return ys;
    }

    @SuppressWarnings("unchecked")
    private void body(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        for (int cell : new int[]{14, 15, 20, 9, 21, 8, 3, 10}) {
            String code = ctx.computeOnClient(mc -> SimMiniSpawn1121Tests.plan("Stairs", cell));
            if (code == null) {
                continue;
            }
            SimMinibossIgnored1129Tests.buildFloor(ctx, code);
            List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
            List<double[]> spots = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                List<double[]> out = new ArrayList<>();
                for (UUID[] p : pairs) {
                    Entity e = level.getEntity(p[0]);
                    if (e != null && e.isAlive()) {
                        out.add(new double[]{e.getX(), e.getY(), e.getZ()});
                    }
                }
                return out;
            });
            double[] low = null;
            double[] high = null;
            for (double[] d : spots) {
                String r = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature",
                        "roomNameAt", new Class<?>[]{double.class, double.class}, new Object[]{d[0], d[2]}));
                if (!"Stairs".equals(r)) {
                    continue;
                }
                low = low == null || d[1] < low[1] ? d : low;
                high = high == null || d[1] > high[1] ? d : high;
            }
            if (low == null || high[1] - low[1] < 8) {
                facts.add("cell " + cell + ": Stairs mob spots " + (low == null ? "none" : low[1] + ".." + high[1]) + ", next cell");
                continue;
            }
            check(ctx, low, high, problems, facts);
            return;
        }
        problems.add("Stairs could not be pinned with a low and a high mob spot");
    }

    @SuppressWarnings("unchecked")
    void check(ClientGameTestContext ctx, double[] low, double[] high, List<String> problems, List<String> facts) {
        Object name = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", "LOST_ADVENTURER");
        Object name2 = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", "SHADOW_ASSASSIN");
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            int i = 0;
            for (double[] at : new double[][]{low, high}) {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "placeBoss", new Class<?>[]{
                        net.minecraft.server.level.ServerLevel.class, net.minecraft.core.BlockPos.class, name.getClass(), double.class,
                        float.class}, new Object[]{level, net.minecraft.core.BlockPos.containing(at[0] + 1, at[1], at[2]),
                        i++ == 0 ? name : name2, 20.0, 0f});
            }
            sp.teleportTo(low[0] + 3, low[1], low[2]);
            return true;
        });
        ctx.waitTicks(30);
        List<Double> ys = ctx.computeOnClient(SimStairsMini1202Tests::listedYs);
        facts.add("low " + low[1] + ", high " + high[1] + ": listed " + ys);
        if (ys.size() != 1 || ys.get(0) > low[1] + 4) {
            problems.add("expected only the lower Stairs miniboss listed, saw " + ys);
        }
        // the lower one walks up to the high spot (server teleport): its answer stays, so it is still listed
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
        boolean moved = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e instanceof ServerPlayer b && b.isAlive() && NAMES.contains(b.getName().getString()) && b.getY() < low[1] + 4) {
                    b.teleportTo(high[0] - 6, high[1], high[2]);
                    sp.teleportTo(high[0] - 8, high[1], high[2]);
                    return true;
                }
            }
            return false;
        });
        ctx.waitTicks(30);
        List<Double> ys2 = ctx.computeOnClient(SimStairsMini1202Tests::listedYs);
        facts.add("lower one walked up (" + moved + "): listed " + ys2);
        if (!moved || ys2.size() != 1 || ys2.get(0) < high[1] - 4) {
            problems.add("expected the lower miniboss, now at the high spot, still listed alone, saw " + ys2 + " (moved " + moved + ")");
        }
    }
}
