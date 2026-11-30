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
 * ac-ignore-miniboss-1129 (killer560 11-29: "layers has one that should be ignored same for waterfall ... include wizard"):
 * <b>1129-sim-miniboss-ignored</b> - a built sim floor whose miniboss stands in Layers, Waterfall or Wizard: Mob ESP's
 * starred list (Auto Clear's target list) does not hold it with the player beside it; the miniboss of a room not on the
 * list does. Fails on a jar without the fixed set.
 */
public class SimMinibossIgnored1129Tests implements FabricClientGameTest {

    static final String CASE = "1129-sim-miniboss-ignored";
    private static final Set<String> LISTED = Set.of("Layers", "Waterfall", "Wizard", "Balcony");
    private static final Set<String> NAMES = Set.of("Lost Adventurer", "Shadow Assassin", "Angry Archaeologist",
            "Frozen Adventurer", "King Midas");
    private static final String LIB = "com.killer560.hub.roomsim.RoomLibrary";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        List<String> problems = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIB, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIB, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
        });
        Report.caseStarted(CASE);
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
        Report.caseFinished(CASE, problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                problems.isEmpty() ? String.join("; ", facts) : String.join("; ", problems), List.of(), List.of());
        SuiteVerdict.finished(CASE);
        if (!problems.isEmpty()) {
            throw new AssertionError(CASE + ": " + String.join("; ", problems));
        }
        System.out.println("PASS " + facts);
    }

    /** Pins {@code room} on a built floor, puts the player beside its miniboss; how many minibosses Mob ESP lists (-2: not pinnable). */
    @SuppressWarnings("unchecked")
    private static int listed(ClientGameTestContext ctx, String room, List<String> problems, List<String> facts) {
        for (int cell : new int[]{14, 15, 20, 9, 21, 8}) {
            String code = ctx.computeOnClient(mc -> SimMiniSpawn1121Tests.plan(room, cell));
            if (code == null) {
                continue;
            }
            int before = problems.size();
            int[] cr = SimMiniSpawn1121Tests.run(ctx, room, code, true, problems, facts);
            if (cr == null || problems.size() > before) {
                return -1;
            }
            List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
            boolean moved = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                for (UUID[] p : pairs) {
                    Entity e = level.getEntity(p[0]);
                    if (e instanceof ServerPlayer b && b.isAlive() && NAMES.contains(b.getName().getString())) {
                        sp.teleportTo(b.getX() + 2, b.getY(), b.getZ());
                        return true;
                    }
                }
                return false;
            });
            if (!moved) {
                problems.add(room + ": no miniboss on the server");
                return -1;
            }
            ctx.waitTicks(30);
            return ctx.computeOnClient(mc -> {
                int n = 0;
                for (Object e : (List<Object>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature", "starredMobs",
                        new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})) {
                    if (e instanceof net.minecraft.world.entity.player.Player p && NAMES.contains(p.getName().getString())) {
                        n++;
                    }
                }
                return n;
            });
        }
        return -2;
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        List<String> champions = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (String n : (List<String>) ModUnderTest.staticCall(LIB, "names")) {
                if ("CHAMPION".equalsIgnoreCase((String) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimFloorGen", "typeOf",
                        new Class<?>[]{String.class}, new Object[]{n}))
                        && (Boolean) ModUnderTest.staticCall(LIB, "isUsable", new Class<?>[]{String.class}, new Object[]{n})
                        && (Integer) ModUnderTest.staticCall(LIB, "cellFootprint", new Class<?>[]{String.class}, new Object[]{n}) == 1) {
                    out.add(n);
                }
            }
            return out;
        });
        String other = champions.stream().filter(n -> !LISTED.contains(n)).findFirst().orElse(null);
        if (other == null) {
            problems.add("no usable one-cell miniboss room outside the list: " + champions);
            return;
        }
        int shown = listed(ctx, other, problems, facts);
        facts.add(other + " (not listed): " + shown + " miniboss(es) in the starred list");
        if (shown != 1) {
            problems.add(other + ": expected its miniboss in the starred list, saw " + shown);
        }
        int tried = 0;
        for (String room : LISTED) {
            int n = listed(ctx, room, problems, facts);
            if (n == -2) {
                facts.add(room + ": the sim would not pin it");
                continue;
            }
            tried++;
            facts.add(room + " (listed): " + n + " miniboss(es) in the starred list");
            if (n != 0) {
                problems.add(room + ": its miniboss is in the starred list (" + n + ")");
            }
        }
        if (tried == 0) {
            problems.add("none of the listed rooms could be pinned");
        }
    }
}
