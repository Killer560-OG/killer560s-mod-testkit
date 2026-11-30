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
    private static final Set<String> LISTED = Set.of("Layers", "Waterfall", "Wizard", "Balcony", "Pit", "Chambers", "Atlas", "Duncan", "Perch",
            "Golden Oasis", "Small Waterfall", "Long Hall", "Mirror");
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
            int n = placed(ctx, room, problems, facts);
            if (n == -2) {
                facts.add(room + ": the sim would not pin it");
                continue;
            }
            tried++;
            if (n != 0) {
                problems.add(room + ": its miniboss is in the starred list (" + n + ")");
            }
        }
        if (tried == 0) {
            problems.add("none of the listed rooms could be pinned");
        }
        wander(ctx, other, problems, facts);
    }

    /** Builds the F7 {@code code} with starred mobs (no Real Mob Looks) and waits for GO plus a second's settle. */
    private static void buildFloor(ClientGameTestContext ctx, String fcode) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SimBloodRushTests.LOOKS, "resetForTest", new Class<?>[]{boolean.class}, new Object[]{false});
            SimBloodCampTests.prefs(true, false, false);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            java.util.function.Consumer<net.minecraft.client.Minecraft> build = c -> ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimBuilder", "build", new Class<?>[]{net.minecraft.client.Minecraft.class, String.class},
                    new Object[]{c, fcode});
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open", new Class<?>[]{net.minecraft.client.Minecraft.class,
                    String.class, java.util.function.Consumer.class, String.class}, new Object[]{mc, fcode, build, "Generating Floor 7"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(60);
    }

    /**
     * The sim gives a miniboss only to CHAMPION rooms, and Layers, Waterfall, Wizard and the rest of the list are NORMAL rooms
     * on Hypixel that carry one anyway: pins {@code room}, places a Shadow Assassin on a starred mob's spot inside it
     * (server side, as the sim's own miniboss) with the player beside it; how many minibosses Mob ESP lists (-2: not pinnable).
     */
    @SuppressWarnings("unchecked")
    private static int placed(ClientGameTestContext ctx, String room, List<String> problems, List<String> facts) {
        for (int cell : new int[]{14, 15, 20, 9, 21, 8}) {
            String code = ctx.computeOnClient(mc -> SimMiniSpawn1121Tests.plan(room, cell));
            if (code == null) {
                continue;
            }
            buildFloor(ctx, code);
            double[] at = spotIn(ctx, room);
            if (at == null) {
                problems.add(room + ": no starred mob stands in it to borrow a spot from");
                return -1;
            }
            Object name = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", "SHADOW_ASSASSIN");
            Object name2 = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", "LOST_ADVENTURER");
            boolean ok = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                // two minibosses of different names: the room decides, never the name
                for (Object nm : new Object[]{name, name2}) {
                    double dx = nm == name ? 0 : 1;
                    ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "placeBoss", new Class<?>[]{
                            net.minecraft.server.level.ServerLevel.class, net.minecraft.core.BlockPos.class, name.getClass(), double.class,
                            float.class}, new Object[]{level, net.minecraft.core.BlockPos.containing(at[0] + dx, at[1], at[2]), nm, 20.0, 0f});
                }
                sp.teleportTo(at[0] + 2, at[1], at[2]);
                return true;
            });
            ctx.waitTicks(30);
            int n = ctx.computeOnClient(mc -> minis(mc));
            facts.add(room + " (listed, miniboss placed " + ok + "): " + n + " miniboss(es) in the starred list");
            return n;
        }
        return -2;
    }

    /** A standing spot of a starred mob inside {@code room} on the built floor, or null. */
    @SuppressWarnings("unchecked")
    private static double[] spotIn(ClientGameTestContext ctx, String room) {
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
        List<double[]> all = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            List<double[]> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e != null && e.isAlive()) {
                    out.add(new double[]{e.getX(), e.getY(), e.getZ()});
                }
            }
            return out;
        });
        for (double[] d : all) {
            String r = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature",
                    "roomNameAt", new Class<?>[]{double.class, double.class}, new Object[]{d[0], d[2]}));
            if (room.equals(r)) {
                return d;
            }
        }
        return null;
    }

    /** A miniboss first seen in a room that keeps it, then walked (server teleport) into a listed room: still listed there. */
    @SuppressWarnings("unchecked")
    private static void wander(ClientGameTestContext ctx, String home, List<String> problems, List<String> facts) {
        String away = null;
        String code = null;
        for (String room : LISTED) {
            for (int[] cells : new int[][]{{14, 15}, {20, 21}, {9, 8}}) {
                if (code == null) {
                    String c = ctx.computeOnClient(mc -> twoPins(home, cells[0], room, cells[1]));
                    if (c != null) {
                        code = c;
                        away = room;
                    }
                }
            }
        }
        if (code == null) {
            problems.add("wander: no listed one-cell room could be pinned with " + home);
            return;
        }
        final String fcode = code;
        final String fa = away;
        buildFloor(ctx, fcode);
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
        List<Object[]> bosses = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            List<Object[]> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e instanceof ServerPlayer b && b.isAlive() && NAMES.contains(b.getName().getString())) {
                    out.add(new Object[]{p[0], b.getX(), b.getY(), b.getZ()});
                }
            }
            return out;
        });
        UUID homeId = null;
        double[] homeAt = null;
        double[] awayAt = null;
        for (Object[] b : bosses) {
            String room = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature",
                    "roomNameAt", new Class<?>[]{double.class, double.class}, new Object[]{b[1], b[3]}));
            if (home.equals(room)) {
                homeId = (UUID) b[0];
                homeAt = new double[]{(Double) b[1], (Double) b[2], (Double) b[3]};
            }
        }
        awayAt = spotIn(ctx, fa);
        facts.add("wander: " + bosses.size() + " miniboss(es); " + home + " has one " + (homeAt != null) + ", " + fa + " has a mob spot " + (awayAt != null));
        if (homeAt == null || awayAt == null) {
            problems.add("wander: no " + (homeAt == null ? "miniboss in " + home : "starred mob spot in " + fa));
            return;
        }
        final double[] h = homeAt;
        final double[] a = awayAt;
        final UUID id = homeId;
        // beside the home miniboss: listed (its home keeps it)
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            sp.teleportTo(h[0] + 2, h[1], h[2]);
            return true;
        });
        ctx.waitTicks(30);
        int atHome = ctx.computeOnClient(mc -> minis(mc));
        // it walks into the listed room: still listed there, that room's own one is not
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            level.getEntity(id).teleportTo(a[0] + 4, a[1], a[2]);
            sp.teleportTo(a[0] + 2, a[1], a[2]);
            return true;
        });
        ctx.waitTicks(30);
        int inAway = ctx.computeOnClient(mc -> minis(mc));
        facts.add("wander: at home " + atHome + ", after walking into " + fa + " " + inAway);
        if (atHome < 1) {
            problems.add("wander: the home miniboss was not listed beside it in " + home);
        }
        if (inAway != 1) {
            problems.add("wander: in " + fa + " expected only the wanderer from " + home + " listed, saw " + inAway);
        }
    }

    @SuppressWarnings("unchecked")
    private static int minis(net.minecraft.client.Minecraft mc) {
        int n = 0;
        for (Object e : (List<Object>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature", "starredMobs",
                new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})) {
            if (e instanceof net.minecraft.world.entity.player.Player p && NAMES.contains(p.getName().getString())) {
                n++;
            }
        }
        return n;
    }

    /** An F7 plan with two rooms pinned, its code, or null when a pin was dropped. Client thread. */
    @SuppressWarnings("unchecked")
    private static String twoPins(String a, int cellA, String b, int cellB) {
        String fg = "com.killer560.hub.roomsim.SimFloorGen";
        Object floor = ModUnderTest.enumValue(fg + "$Floor", "F7");
        java.util.Map<Integer, String> pins = new java.util.HashMap<>();
        pins.put(cellA, a);
        pins.put(cellB, b);
        Object planned = ModUnderTest.staticCall(fg, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                java.util.Map.class}, new Object[]{floor, 3, 6, pins});
        if (planned == null) {
            return null;
        }
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        return kept == null || kept.size() < 2 ? null : (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }
}
