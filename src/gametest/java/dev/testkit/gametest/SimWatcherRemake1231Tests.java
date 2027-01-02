package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * sim-watcher-remake-1231: the sim's Watcher against the recorded Hypixel camps, F7.
 * <ul>
 *   <li><b>1231-sim-watcher-door</b> - punching the blood door starts the camp at once, with him still outside Blood.</li>
 *   <li><b>1231-sim-watcher-height</b> - his feet are 3 over the room center's block.</li>
 *   <li><b>1231-sim-watcher-count</b> - 15 mobs, the boss bar "The Watcher" stepping down by fifteenths, two Watchful
 *       Eyes, armed and armored mobs with real health on their tags, all dead to one light hit each.</li>
 *   <li><b>1231-sim-boomer-ring</b> - Move Around with four lit TNTs round him, 3 blocks each way: no single step gets
 *       farther from all of them, so he must walk out between two. Cheat jar only.</li>
 *   <li><b>1231-sim-boomer-corner</b> - one lit TNT behind him and a pillar whose corner his box would clip on the
 *       straight way out: he must not catch on it. Cheat jar only.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWatcherRemake1231Tests implements FabricClientGameTest {

    static final String DOOR = "1231-sim-watcher-door";
    static final String HEIGHT = "1231-sim-watcher-height";
    static final String COUNT = "1231-sim-watcher-count";
    static final String RING = "1231-sim-boomer-ring";
    static final String CORNER = "1231-sim-boomer-corner";
    private static final String BC_CFG = "com.killer560.hub.bloodcamp.BloodCampConfig";
    private static final String CAMP = "com.killer560.hub.roomsim.SimBloodCamp";
    private static final String DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (String name : List.of(DOOR, HEIGHT, COUNT, RING, CORNER)) {
            if (Scenario.skip(name)) {
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            ctx.waitTicks(40);
            if (SimMapTests.copyRoomsForOthers() < 20) {
                Scenario.skipped(name, "needs real room captures and room database");
                continue;
            }
            Scenario.ensureRoomDatabase(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
                SimBloodCampTests.prefs(false, false, true);
            });
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            Report.caseStarted(name);
            try {
                run(ctx, name, problems, facts);
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> {
                    SimBloodCampTests.prefs(false, false, false);
                    moveAround(false);
                });
                SimMobFloorTests.leave(ctx);
            }
            String note = problems.isEmpty() ? String.join("; ", facts) : String.join("; ", problems);
            System.out.println("[SimWatcherRemake1231Tests] " + name + " " + note);
            Report.caseFinished(name, problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", note, List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!problems.isEmpty()) {
                failed.add(name + ": " + note);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void run(ClientGameTestContext ctx, String name, List<String> problems, List<String> facts) {
        long mark = LogTap.mark();
        SimBloodRushTests.startFloor(ctx);
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning"), 400);
        // Blood's center and its door: the first locked-door block in the door's column.
        double[] blood = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
            for (int r = 0; r < n; r++) {
                if ("Blood".equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                    int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                    BlockPos p = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tiles[0]});
                    return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
                }
            }
            return null;
        });
        int doorCell = ctx.computeOnClient(mc -> (Integer) SimKeyDoorTests.inv(ModUnderTest.staticCall(LAYOUT, "current"), "bloodDoor"));
        if (blood == null || doorCell < 0) {
            problems.add("no Blood room or blood door (" + doorCell + ")");
            return;
        }
        if (name.equals(DOOR)) {
            BlockPos door = ctx.computeOnClient(mc -> {
                BlockPos p = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{doorCell});
                // The sim shifts the whole floor down or up: look around Blood's own height.
                for (int y = (int) blood[1] - 20; y < blood[1] + 20; y++) {
                    BlockPos at = new BlockPos(p.getX(), y, p.getZ());
                    if ((Boolean) ModUnderTest.staticCall(DOORS, "isLockedDoorBlock", new Class<?>[]{BlockPos.class}, new Object[]{at})) return at;
                }
                return null;
            });
            if (door == null) {
                problems.add("no locked block in the blood door");
                return;
            }
            if (state(ctx)[0] >= 0) {
                problems.add("the camp ran before the door opened");
                return;
            }
            boolean punched = SimBloodRushTests.onServer(ctx, (level, sp) -> (Boolean) ModUnderTest.staticCall(DOORS, "punch",
                    new Class<?>[]{net.minecraft.server.level.ServerPlayer.class, BlockPos.class}, new Object[]{sp, door}));
            int waited = 0;
            while (waited < 40 && state(ctx)[0] < 0) {
                ctx.waitTicks(1);
                waited++;
            }
            ctx.waitTicks(5);
            boolean greeted = LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[BOSS] The Watcher: Ah, we meet again."));
            facts.add("punched " + punched + ", camp running " + waited + " client ticks later, greeting " + greeted);
            if (!punched || waited >= 10 || !greeted) problems.add("opening the blood door did not start the camp: " + facts);
            return;
        }
        if (name.equals(RING) || name.equals(CORNER)) {
            tnt(ctx, blood, name.equals(CORNER), problems, facts);
            return;
        }
        SimMobFloorTests.teleport(ctx, blood[0] + 4, blood[1], blood[2] + 4);
        for (int i = 0; i < 40 && state(ctx)[0] < 0; i++) {
            ctx.waitTicks(1);
        }
        if (state(ctx)[0] < 0) {
            problems.add("standing in Blood never started the camp");
            return;
        }
        ctx.waitTicks(10);
        if (name.equals(HEIGHT)) {
            double up = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                for (Entity e : level.getAllEntities()) {
                    if (e instanceof LivingEntity && e.hasCustomName() && "The Watcher".equals(e.getCustomName().getString())) {
                        return e.getY() - blood[1];
                    }
                }
                return -99.0;
            });
            facts.add(String.format(Locale.ROOT, "Watcher's feet %.2f over the center", up));
            if (up < 2.5 || up > 3.5) problems.add("want 3, " + facts);
            return;
        }
        count(ctx, problems, facts);
    }

    /** Client thread. */
    private static void moveAround(boolean on) {
        Object c = ModUnderTest.config(BC_CFG);
        ModUnderTest.set(c, "setEnabled", on);
        ModUnderTest.set(c, "setAuraEnabled", on);
        ModUnderTest.set(c, "setMoveAround", on);
    }

    private static void tnt(ClientGameTestContext ctx, double[] blood, boolean corner, List<String> problems, List<String> facts) {
        if (!ctx.computeOnClient(mc -> dev.testkit.gametest.mod.Mod.isCheat())) {
            facts.add("legit jar: no Move Around");
            return;
        }
        ctx.runOnClient(mc -> moveAround(true));
        // Corner: 0.1 inside his block's +z edge, so the pillar two blocks ahead catches only the side of his box.
        int bx = (int) Math.floor(blood[0]), by = (int) Math.floor(blood[1]), bz = (int) Math.floor(blood[2]);
        SimMobFloorTests.teleport(ctx, corner ? bx + 0.5 : blood[0], blood[1], corner ? bz + 0.9 : blood[2]);
        for (int i = 0; i < 40 && state(ctx)[0] < 0; i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20); // before the first skull leaves (121): nothing else moves him
        if (corner) {
            SimBloodRushTests.onServer(ctx, (level, sp) -> level.setBlockAndUpdate(new BlockPos(bx + 2, by, bz + 1), Blocks.STONE.defaultBlockState())
                    && level.setBlockAndUpdate(new BlockPos(bx + 2, by + 1, bz + 1), Blocks.STONE.defaultBlockState()));
            ctx.runOnClient(mc -> mc.player.setYRot(-90f)); // W is exactly +x
            ctx.waitTicks(5);
        }
        List<Integer> ids = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            List<Integer> out = new ArrayList<>();
            for (double[] at : corner ? new double[][]{{-1.5, 0}} : new double[][]{{3, 0}, {-3, 0}, {0, 3}, {0, -3}}) {
                PrimedTnt t = new PrimedTnt(level, sp.getX() + at[0], sp.getY(), sp.getZ() + at[1], null);
                t.setDeltaMovement(Vec3.ZERO);
                t.setFuse(70);
                level.addFreshEntity(t);
                out.add(t.getId());
            }
            return out;
        });
        List<Double> at = new ArrayList<>();
        for (int i = 0; i < 100 && !ids.isEmpty(); i++) {
            ctx.waitTicks(1);
            List<double[]> due = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                List<double[]> out = new ArrayList<>();
                for (int id : ids) {
                    // Taken out a few ticks early, before vanilla blows it.
                    if (level.getEntity(id) instanceof PrimedTnt t && t.getFuse() <= 5) {
                        out.add(new double[]{id, Math.hypot(sp.getX() - t.getX(), sp.getZ() - t.getZ())});
                        t.discard();
                    }
                }
                return out;
            });
            for (double[] d : due) {
                ids.remove(Integer.valueOf((int) d[0]));
                at.add(Math.round(d[1] * 10) / 10.0);
            }
        }
        facts.add("distance from each TNT as it went off: " + at);
        if (at.size() != (corner ? 1 : 4) || at.stream().anyMatch(d -> d < 5.5)) problems.add("Move Around stayed in the blast: " + at);
    }

    @SuppressWarnings("unchecked")
    private static void count(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        int total = state(ctx)[4];
        List<String> tags = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(CAMP, "tags"));
        float full = bar(ctx);
        int eyes = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            int n = 0;
            for (Entity e : level.getAllEntities()) {
                if (e.hasCustomName() && "Watchful Eye".equals(e.getCustomName().getString())) n++;
            }
            return n;
        });
        List<Float> bars = new ArrayList<>();
        int armed = 0, mobs = 0, t = 0;
        List<Integer> seen = new ArrayList<>();
        for (; t < 2400 && state(ctx)[5] == 0; t += 10) {
            ctx.waitTicks(10);
            if (state(ctx)[0] < 480) continue;
            List<Integer> live = ctx.computeOnClient(mc -> (List<Integer>) ModUnderTest.staticCall(CAMP, "liveMobIds"));
            int[] hit = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                int[] out = new int[3];
                for (int id : live) {
                    if (level.getEntity(id) instanceof LivingEntity l) {
                        out[0]++;
                        if (!l.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty() && !l.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) out[1]++;
                        l.hurtServer(level, level.damageSources().playerAttack(sp), 1f);
                        if (l.isAlive()) out[2]++;
                    }
                }
                return out;
            });
            mobs += hit[0];
            armed += hit[1];
            if (hit[2] > 0) problems.add(hit[2] + " mob(s) lived through a hit");
            ctx.waitTicks(3);
            float p = bar(ctx);
            if (!Float.isNaN(p) && (bars.isEmpty() || bars.get(bars.size() - 1) != p)) bars.add(p);
        }
        facts.add(total + " mobs, " + mobs + " hit, " + armed + " armed and armored, " + eyes + " Watchful Eyes, bar " + full + " then " + bars
                + ", tags " + tags);
        if (total != 15 || mobs != 15 || armed != 15) problems.add("want 15 mobs, all armed: " + total + "/" + mobs + "/" + armed);
        if (eyes != 2) problems.add(eyes + " Watchful Eyes, want 2");
        if (full != 1f) problems.add("no full boss bar named The Watcher: " + full);
        if (bars.size() < 5) problems.add("the boss bar did not step down: " + bars);
        for (float p : bars) {
            if (Math.abs(p * 15 - Math.round(p * 15)) > 0.01) problems.add("the bar shows " + p + ", no fifteenth");
        }
        if (tags.stream().anyMatch(l -> l.endsWith(" 1")) || tags.stream().noneMatch(l -> l.endsWith(" 250k"))) {
            problems.add("the tags do not read F7 health");
        }
        if (state(ctx)[5] != 1) problems.add("the camp did not finish");
    }

    private static float bar(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Float) ModUnderTest.staticCall("com.killer560.hub.bloodcamp.WatcherBar", "progress",
                new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc}));
    }

    private static int[] state(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(CAMP, "state"));
    }
}
