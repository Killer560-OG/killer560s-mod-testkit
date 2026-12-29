package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>1222-sim-minirooms</b> (mod nextrooms-spot-coverage-1222). The shared Blood Rush table calls 19 big rooms miniboss rooms
 * and has no box for them, nor for the yellow rooms. In the logged runs the one starred mob of such a room was first seen on
 * the same block every time ({@link #SPOTS}, room coordinates; King Midas's in a small area).
 * <p>
 * Asserts: every one of these rooms has a box around each of its spots and no other box; on 1127-sim-ac-giveup-sealed's
 * floor, where Supertall is a door from the Entrance, the sim puts one starred mob in Supertall, a miniboss, in that box;
 * from the Entrance Dungeon Mob Highlight draws it and, with Include Next Rooms on, not the untagged zombie beside it; in the
 * room Blood Rush draws one box there and it is his own though he plays role 2 of 3, a miniboss room being every role's.
 * A jar without the boxes fails at the first of these.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMiniRooms1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-minirooms";
    private static final String ROOM = "Supertall";
    private static final String BR = "com.killer560.hub.bloodrush.BloodRushHelperFeature";
    private static final String BR_CONFIG = "com.killer560.hub.bloodrush.BloodRushConfig";
    private static final String BOXES = "com.killer560.hub.bloodrush.BloodRushData";
    private static final String ESP = "com.killer560.hub.mobesp.MobEspFeature";
    private static final String ESP_CONFIG = "com.killer560.hub.mobesp.MobEspConfig";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final int ZOMBIE = 932_000;
    /** Room -> the blocks (x,y,z) or, six numbers, the area its starred mob was first seen on. */
    private static final String[] SPOTS = {"Buttons 31,69,50", "Cathedral 26,66,31", "Catwalk 20,69,15", "Deathmite 78,67,15",
            "Default 15,69,10 15,70,5", "Diagonal 20,69,6", "Dino_Site 27,69,47", "Dragon 12,63,22", "Flags 31,67,24",
            "Gravel 49,69,23", "Hallway 17,69,15", "King_Midas 13,67,16,17,67,22", "Market 42,69,47", "Melon 48,69,47",
            "Mossy 63,70,15", "Museum 31,65,32", "Quartz_Knight 15,69,15", "Rails 47,69,15", "Red_Blue 15,69,15",
            "Shadow_Assassin 15,69,19", "Spider 15,69,15", "Supertall 17,69,10", "Well 17,69,45"};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(NAME, "cheat jar only: the miniboss is behind walls, and only the cheat highlight draws through them");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIBRARY, "isReady"), 2400);
        List<String> failures = new ArrayList<>();
        table(ctx, failures);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        SimAcGiveUp1127Tests.liveMobs(ctx, 2);
        boolean fels = ctx.computeOnClient(mc -> ((String) ModUnderTest.staticCall(SIM_LIVE, "describe")).contains("fels on"));
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            mc.options.renderDistance().set(16);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM_LIVE, "setFels", new Class<?>[]{boolean.class}, new Object[]{false});
        });
        try {
            floor(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimAcGiveUp1127Tests.liveMobs(ctx, 0);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(SIM_LIVE, "setFels", new Class<?>[]{boolean.class}, new Object[]{fels});
                if (mc.level != null) {
                    mc.level.removeEntity(ZOMBIE, Entity.RemovalReason.DISCARDED);
                }
                // Nothing here saved the configs, so the files still hold what they held before.
                ModUnderTest.staticCall(ESP_CONFIG, "load");
                Object br = ModUnderTest.config(BR_CONFIG);
                ModUnderTest.set(br, "setEnabled", false);
                ModUnderTest.set(br, "setAllRooms", false);
                ModUnderTest.set(br, "setKillers", 1);
                mc.options.renderDistance().set(renderBefore);
            });
            SimMobFloorTests.leave(ctx);
        }
        String text = failures.isEmpty() ? SPOTS.length + " rooms boxed on their recorded spots; Supertall's miniboss, highlight and"
                + " Blood Rush box all on its spot" : String.join("; ", failures);
        println((failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + text);
        }
    }

    /** Every room's boxes: one around each spot, none other, and no bigger than the shared table's box for a one-block spot. */
    private static void table(ClientGameTestContext ctx, List<String> failures) {
        List<String> none = new ArrayList<>();
        for (String row : SPOTS) {
            String[] part = row.split(" ");
            String room = part[0].replace('_', ' ');
            String got = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(BR, "tableBoxesForTest",
                    new Class<?>[]{String.class}, new Object[]{room}));
            if (got.equals("none")) {
                none.add(room);
                continue;
            }
            List<int[]> boxes = Arrays.stream(got.split(";")).map(SimMiniRooms1222Tests::ints).toList();
            boolean right = boxes.size() == part.length - 1;
            for (int i = 1; i < part.length; i++) {
                int[] s = ints(part[i]);
                int[] last = s.length == 6 ? Arrays.copyOfRange(s, 3, 6) : s;
                right &= boxes.stream().filter(b -> holds(b, s) && holds(b, last)
                        && b[3] - b[0] <= last[0] - s[0] + 2 && b[5] - b[2] <= last[2] - s[2] + 2).count() == 1;
            }
            if (!right) {
                failures.add(room + "'s boxes " + got + " are not one around each recorded spot (" + row + ")");
            }
        }
        println("table: " + (SPOTS.length - none.size()) + " of " + SPOTS.length + " rooms have boxes");
        if (!none.isEmpty()) {
            failures.add("no spawn box for " + none.size() + " room(s) whose starred spawn spot is known: " + none);
        }
    }

    private static void floor(ClientGameTestContext ctx, List<String> failures) {
        long go = LogTap.mark();
        if (!SimAcGiveUp1127Tests.openFloor(ctx, go)) {
            failures.add("setup: the sim placed no live mobs");
            return;
        }
        Map<String, Object> scene = ctx.computeOnClient(mc -> scene());
        String placed = LogTap.since(go).stream().filter(l -> l.contains("[Sim] live mobs placed")).findFirst().orElse("");
        println("scene: " + scene);
        if (!"Entrance".equals(scene.get("here"))) {
            failures.add("setup: he stands in " + scene.get("here") + ", not the Entrance");
            return;
        }
        if (!(scene.get("box") instanceof AABB box)) {
            failures.add("no spawn box in " + ROOM + " on the floor, where the sim put " + scene.get("placed") + " starred mob(s)");
            return;
        }
        if (!Integer.valueOf(1).equals(scene.get("placed")) || !Boolean.TRUE.equals(scene.get("inBox"))
                || !placed.contains(ROOM + " 1+boss")) {
            failures.add("the sim must put " + ROOM + "'s one miniboss in its box " + box + ": " + scene + "; " + placed);
        }

        // ---- from the Entrance: the miniboss is highlighted, a plain mob beside it is not taken for starred ----
        BlockPos at = BlockPos.containing(box.minX + 1, box.minY, box.minZ + 1);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(ESP_CONFIG);
            ModUnderTest.set(cfg, "setStarredMobs", true);
            ModUnderTest.set(cfg, "setHideGhostMobs", false);
            ModUnderTest.set(cfg, "setMobEsp", true);
            ModUnderTest.set(cfg, "setNextRooms", true);
            SimHlNextRoom1222Tests.zombie(mc, ZOMBIE, at.getX() + 1.5, at.getY(), at.getZ() + 0.5);
        });
        ctx.waitTicks(20);
        Map<Integer, Integer> drawn = SimHlNextRoom1222Tests.drawn(ctx);
        List<Integer> onSpot = ctx.computeOnClient(mc -> drawn.keySet().stream().filter(id -> id != ZOMBIE)
                .filter(id -> mc.level.getEntity(id) != null && box.intersects(mc.level.getEntity(id).getBoundingBox())).toList());
        println("from the Entrance: drawn " + drawn.keySet() + ", on the spot " + onSpot + ", the zombie is " + ZOMBIE);
        if (onSpot.size() != 1) {
            failures.add("from the Entrance " + onSpot.size() + " highlighted mob(s) on " + ROOM + "'s spot, want its miniboss");
        }
        if (drawn.containsKey(ZOMBIE)) {
            failures.add("from the Entrance the untagged zombie beside " + ROOM + "'s miniboss is highlighted as starred");
        }

        // ---- in the room: one Blood Rush box, his though he plays role 2 of 3 ----
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            Object br = ModUnderTest.config(BR_CONFIG);
            ModUnderTest.set(br, "setKillers", 3);
            ModUnderTest.set(br, "setRole", 2);
            ModUnderTest.set(br, "setAllRooms", true);
            ModUnderTest.set(br, "setEnabled", true);
        });
        if (!SimHlNextRoom1222Tests.moveTo(ctx, at.offset(4, 0, 0))) {
            failures.add("no floor to stand on in " + ROOM);
            return;
        }
        List<String> shown = ctx.computeOnClient(mc -> {
            @SuppressWarnings("unchecked")
            List<String> all = (List<String>) ModUnderTest.staticCall(BR, "spotsForTest");
            return all.stream().filter(s -> s.startsWith(ROOM + "|")).toList();
        });
        println("Blood Rush in " + ROOM + " as role 2 of 3: " + shown + "; " + ctx.computeOnClient(mc ->
                ModUnderTest.staticCall(BR, "statusForTest")));
        if (shown.size() != 1 || !shown.get(0).startsWith(ROOM + "|1|MINE|")) {
            failures.add("Blood Rush must draw " + ROOM + "'s one box as his own first box, it draws " + shown);
        }
    }

    /** Client thread: where he is, and Supertall's box in the world with what the sim put there. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> scene() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("here", here < 0 ? "no room" : ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{here}));
        out.put("placed", ModUnderTest.staticCall(SIM_LIVE, "placedIn", new Class<?>[]{String.class}, new Object[]{ROOM}));
        Object frame = SimHlNextRoom1222Tests.frame(layout, SimAutoClear1020Tests.roomIndex(layout, ROOM));
        List<AABB> boxes = (List<AABB>) ModUnderTest.staticCall(BOXES, "worldBoxes", new Class<?>[]{String.class, frame.getClass()},
                new Object[]{ROOM, frame});
        List<BlockPos> spots = ((Map<String, List<BlockPos>>) ModUnderTest.staticCall(SIM_LIVE, "boxSpotsPlaced"))
                .getOrDefault(ROOM, List.of());
        out.put("box", boxes.size() == 1 ? boxes.get(0) : "boxes " + boxes);
        out.put("spots", spots);
        out.put("inBox", boxes.size() == 1 && spots.size() == 1 && boxes.get(0).inflate(0, 1, 0).contains(Vec3.atCenterOf(spots.get(0))));
        return out;
    }

    private static int[] ints(String csv) {
        return Arrays.stream(csv.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static boolean holds(int[] box, int[] p) {
        return p[0] >= box[0] && p[0] <= box[3] && p[1] >= box[1] && p[1] <= box[4] && p[2] >= box[2] && p[2] <= box[5];
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
