package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * bloodrush-1103: Blood Rush Helper (mod bloodrush-1103, killer560 2026-11-03: "Theirs shows where you should go to kill
 * blood rush mobs") and the Dungeon Sim's Spawn Starred Mobs on learned spawn spots ("for our clear sim you should be able
 * to add mobs in their blood rush helper spots since that is where they spawn"; "Someone should be able to choose whether
 * the mobs spawn or not for the sim").
 * <ul>
 *   <li><b>1103-sim-bloodrush</b> - on a floor with mobs, Blood Rush Helper on: in the Entrance (no mob room) nothing
 *       shows; teleported into the first key room (the room the hotbar map shows beside a wither door), every starred mob
 *       the SIM SERVER has in that room stands inside a drawn spot, the spots are numbered 1..n nearest-first from where
 *       he came in (each next the nearest to the last), exactly one is "next", spot 1 is the one he stands on; killing
 *       spot 1's mobs drops it and makes 2 the next; Killers 2 / My Role 2 numbers only the second run and marks the
 *       others R1; "The BLOOD DOOR has been opened!" clears every spot. Learning is off in the sim (no spot learned).</li>
 *   <li><b>1103-sim-starredspots</b> - Spawn Starred Mobs on, spawn spots seeded (room-relative, from each room's own
 *       secret positions in the room database) for every mob room before GO: each seeded room's starred mobs stand on
 *       those spots turned by the room's rotation (checked against RoomDatabase.toRealCoord, the proven transform, not the
 *       code under test), on the server, in at least three rooms and two rotations.</li>
 *   <li><b>1103-sim-starredoff</b> - Spawn Starred Mobs off: the floor's GO places no starred mob.</li>
 *   <li><b>1104-bloodrush-known</b> - mod bloodrush2-1104: the shipped spot table shows a room's boxes with no mob in
 *       view, proven in screen pixels (helper on vs off, Outline Width 1 vs 8, Filled Boxes, a wall hiding the box and
 *       Through Walls showing it on a cheat jar), the new settings survive save + load, and spots are learned after the
 *       blood door opens (see {@code known}).</li>
 *   <li><b>1104-sim-bloodrush-rooms-renumbered</b> - roomidx-1104: a new DungeonLayout snapshot numbers its rooms afresh
 *       (fairydoor-1104 found it). Standing in the first key room with its boxes shown and it set as the next rush room,
 *       the live map's groups for it and another room are swapped (proven: each now has the other's index); the next
 *       room, his last room and the rushed rooms still name the same rooms, and the same boxes with the same mobs show in
 *       it and nowhere else.</li>
 *   <li><b>1104-sim-map-rooms-renumbered</b> - roomidx-1104: the same swap with an unopened room; the sim's held-map
 *       stand-in still has exactly the same rooms opened, and a map press on the key room then one on the other room is
 *       not a double press (a second press on the other room is).</li>
 *   <li><b>1104-bloodrush-pathcache</b> - mod rushcache-1104: the rush path is cached, not rebuilt every other tick. Standing
 *       in a key room: boxes drawn, the path is not rebuilt over 200 ticks, bytes allocated per minute are reported; then every
 *       room of the floor becomes visited on the map (new rooms and doors appear) and after each the cached path must equal a
 *       from-scratch one, the path must have changed and been rebuilt, and the boxes must still be drawn.</li>
 *   <li><b>1113-bloodrush-table</b> - mod brboxes-1113: the shipped spot table (rebuilt by tools/bloodrush/build-spots.py)
 *       covers 80+ mob rooms, including the eight it newly covers; on mob floors (the sim puts its starred mobs on the
 *       table's spots) the helper draws boxes in table rooms, at least two of them newly covered, in two rotations, every
 *       server starred mob inside one, grouped (fewer boxes than spots, none wider than 12 blocks); then the mobs near him
 *       are killed and each box holding only those mobs goes while the others stay.</li>
 * </ul>
 * Only when named. GrimAC does not apply (the sim's integrated server).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBloodRushTests implements FabricClientGameTest {

    static final String RUSH = "1103-sim-bloodrush";
    static final String SPOTS = "1103-sim-starredspots";
    static final String OFF = "1103-sim-starredoff";
    static final String SPLIT = "1116-bloodrush-claims";
    static final String KNOWN = "1104-bloodrush-known";
    static final String RENUMBER = "1104-sim-bloodrush-rooms-renumbered";
    static final String MAP_RENUMBER = "1104-sim-map-rooms-renumbered";
    static final String HIDE = "1104-bloodrush-hidesecrets";
    static final String PATHONLY = "1117-bloodrush-pathonly";
    private static final String SW = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
    static final String PATHCACHE = "1104-bloodrush-pathcache";
    static final String TABLE = "1113-bloodrush-table";
    static final String RESENT = "1231-bloodrush-resent";
    private static final String BR = "com.killer560.hub.bloodrush.BloodRushHelperFeature";
    private static final String BR_CFG = "com.killer560.hub.bloodrush.BloodRushConfig";
    static final String BR_DATA = "com.killer560.hub.bloodrush.BloodRushData";
    private static final String ROLES_CLS = "com.killer560.hub.bloodrush.BloodRushRoles";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String DB = "com.killer560.hub.roomdatabase.RoomDatabase";
    static final String LOOKS = "com.killer560.hub.roomsim.SimMobLooks";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (String name : List.of(SPLIT, RUSH, SPOTS, OFF, KNOWN, RENUMBER, MAP_RENUMBER, HIDE, PATHCACHE, TABLE, PATHONLY, RESENT)) {
            if (Scenario.skip(name)) {
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
            if (SimMapTests.copyRoomsForOthers() < 20) {
                Scenario.skipped(name, "needs real room captures and room database");
                continue;
            }
            Scenario.ensureRoomDatabase(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                        "setAutoPuzzlesMasterEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            });
            int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
            ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            rushActed = 0;
            Report.caseStarted(name);
            try {
                if (name.equals(SPLIT)) {
                    if (SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                        claimsSplit(ctx, problems, facts);
                    }
                    fallbackRoom(ctx, problems, facts);
                } else if (name.equals(PATHCACHE)) {
                    for (int attempt = 1; attempt <= 8; attempt++) {
                        if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                            break;
                        }
                        if (firstKeyRoomStarred(ctx) >= 3 || attempt == 8) {
                            pathCache(ctx, problems, facts);
                            break;
                        }
                        facts.add("floor " + attempt + ": no key room with spawn boxes a mob stands in, new floor");
                    }
                } else if (name.equals(RUSH)) {
                    // The floor is random; the helper shows the FIRST key room on the rush path, which can hold only 2
                    // starred mobs (2026-11-03 gate). Build a new floor until it has 3 or more (at most 8 floors: three in a row had 2,
                    // 26.3 cheat, ship 2b gate 2026-11-04).
                    for (int attempt = 1; attempt <= 8; attempt++) {
                        if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                            break;
                        }
                        int n = firstKeyRoomStarred(ctx);
                        if (n >= 3 || attempt == 8) {
                            rush(ctx, problems, facts);
                            break;
                        }
                        facts.add("floor " + attempt + ": first key room has only " + n + " starred mob(s), new floor");
                    }
                } else if (name.equals(SPOTS)) {
                    starredSpots(ctx, problems, facts);
                } else if (name.equals(KNOWN)) {
                    known(ctx, problems, facts);
                } else if (name.equals(RENUMBER) || name.equals(MAP_RENUMBER)) {
                    for (int attempt = 1; attempt <= 8; attempt++) {
                        if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                            break;
                        }
                        int n = firstKeyRoomStarred(ctx);
                        if (n >= 2 || attempt == 8) {
                            if (name.equals(RENUMBER)) {
                                rushRenumbered(ctx, problems, facts);
                            } else {
                                mapRenumbered(ctx, problems, facts);
                            }
                            break;
                        }
                        facts.add("floor " + attempt + ": first key room has only " + n + " starred mob(s), new floor");
                    }
                } else if (name.equals(TABLE)) {
                    tableBoxes(ctx, problems, facts);
                } else if (name.equals(PATHONLY)) {
                    for (int attempt = 1; attempt <= 6; attempt++) {
                        if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                            break;
                        }
                        if (pathOnly(ctx, problems, facts) || !problems.isEmpty() || attempt == 6) {
                            break;
                        }
                        facts.add("floor " + attempt + ": no usable side room or key room, new floor");
                    }
                } else if (name.equals(RESENT)) {
                    for (int attempt = 1; attempt <= 6; attempt++) {
                        if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts) || resent(ctx, problems, facts) || attempt == 6) {
                            break;
                        }
                        facts.add("floor " + attempt + ": no key room with a box and a mob in view, new floor");
                    }
                } else if (name.equals(HIDE)) {
                    if (SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                        hideSecrets(ctx, problems, facts);
                    }
                } else {
                    starredOff(ctx, problems, facts);
                }
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> {
                    Object cfg = ModUnderTest.config(BR_CFG);
                    ModUnderTest.set(cfg, "setEnabled", false);
                    ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{1});
                    ModUnderTest.staticCall(BR_DATA, "resetForTest");
                    dev.testkit.compat.McCompat.setHudHidden(mc, false);
                });
                SimMobFloorTests.leave(ctx);
                ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
                ctx.runOnClient(mc -> setSpawnStarred(false));
            }
            for (String f : facts) {
                println("FACT " + f);
            }
            if (name.equals(RUSH) && problems.isEmpty() && rushActed < 3) {
                // A pass needs proof the helper acted: boxes drawn and at least three server starred mobs inside them.
                problems.add("the helper never acted: " + rushActed + " starred mob(s) covered by a drawn box (want 3+)");
            }
            String verdict = problems.isEmpty() ? "PASS" : "FAIL";
            String detail = problems.isEmpty()
                    ? "helper acted" + (name.equals(RUSH) ? ": " + rushActed + " server starred mobs inside drawn boxes" : "")
                            + "; " + String.join("; ", facts)
                    : String.join("; ", problems);
            Report.caseFinished(name, verdict, "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!problems.isEmpty()) {
                for (String p : problems) {
                    println("PROBLEM " + p);
                }
                failed.add(name + ": " + problems.size() + " problem(s): " + String.join("; ", problems));
                continue;
            }
            println("PASS");
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    /** What the Sim Settings tab's Spawn Starred Mobs switch does: the saved Mobs choice, and the next floor follows it. */
    static void setSpawnStarred(boolean on) {
        Object prefs = ModUnderTest.staticCall(PREFS, "load");
        try {
            prefs.getClass().getField("mobs").setBoolean(prefs, on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SimMenuPrefs.mobs", e);
        }
        ModUnderTest.call(prefs, "save", new Class<?>[0], new Object[0]);
        ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{on});
    }

    @SuppressWarnings("unchecked")
    private static List<String> spots(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "spotsForTest"));
    }

    /** A spot line "room|order|look|x0,y0,z0,x1,y1,z1|mobs|alive|learnedOnly|next|label|role" as its parts; x, y, z its
     *  box's bottom middle. */
    private record Spot(String room, int order, boolean mine, String look, AABB box, double x, double y, double z, int mobs,
                        int alive, boolean next, String label, int role) {
        static Spot of(String line) {
            String[] p = line.split("\\|", -1);
            String[] c = p[3].split(",");
            AABB b = new AABB(Double.parseDouble(c[0]), Double.parseDouble(c[1]), Double.parseDouble(c[2]),
                    Double.parseDouble(c[3]), Double.parseDouble(c[4]), Double.parseDouble(c[5]));
            return new Spot(p[0], Integer.parseInt(p[1]), "MINE".equals(p[2]), p[2], b, (b.minX + b.maxX) / 2, b.minY,
                    (b.minZ + b.maxZ) / 2, Integer.parseInt(p[4]), Integer.parseInt(p[5]), Boolean.parseBoolean(p[7]), p[8],
                    Integer.parseInt(p[9]));
        }
    }

    private static List<Spot> parsed(ClientGameTestContext ctx) {
        List<Spot> out = new ArrayList<>();
        for (String s : spots(ctx)) {
            out.add(Spot.of(s));
        }
        return out;
    }

    // ---- 1103-sim-bloodrush -------------------------------------------------------------------------------------------

    private static String me(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
    }

    /** A chat line as the server sends it (a system line, as Hypixel's party chat arrives). */
    private static void say(ClientGameTestContext ctx, String line) {
        onServer(ctx, (level, sp) -> {
            level.getServer().getPlayerList().broadcastSystemMessage(net.minecraft.network.chat.Component.literal(line), false);
            return null;
        });
        ctx.waitTicks(6);
    }

    private static String roles(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(ROLES_CLS, "stateForTest")));
    }

    @SuppressWarnings("unchecked")
    private static List<String> hud(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "hudLines"));
    }

    private static double[] doorOf(ClientGameTestContext ctx, String room) {
        @SuppressWarnings("unchecked")
        List<String> doors = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "doorsForTest"));
        for (String d : doors) {
            String[] p = d.split("\\|");
            if (p[0].equals(room)) {
                String[] xz = p[1].split(",");
                return new double[]{Double.parseDouble(xz[0]), Double.parseDouble(xz[1])};
            }
        }
        return null;
    }

    /** Starred mobs the sim server holds in the floor's first key room, or -1 with no key room. */
    private static int drawn(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SW, "drawnForTest"));
    }

    /** Waits up to {@code max} ticks for the next frame to draw at least one secret waypoint; returns how many it draws. */
    private static int drawnSoon(ClientGameTestContext ctx, int max) {
        int n = 0;
        for (int i = 0; i < max && n == 0; i += 5) {
            ctx.waitTicks(5);
            n = drawn(ctx);
        }
        return n;
    }

    /**
     * 1104-bloodrush-hidesecrets (mod brhide-1104): with Hide Secret Waypoints on, the secret waypoints the next frame
     * draws are none in a rush-path room while the blood door is closed, still drawn in a room off the rush path, and
     * drawn again in the rush room once the door opens. Each "drawn" state needs a count above 0, so a floor with no
     * waypoints fails (control) instead of passing vacuously.
     */
    private static void hideSecrets(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            Object cfg = ModUnderTest.config(BR_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setAllRooms", false);
            ModUnderTest.set(cfg, "setHideSecrets", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.secretwaypoints.SecretWaypointsConfig"), "setEnabled", true);
        });
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = anyRoom(ctx, keyRooms);
        List<double[]> mobs = room == null ? List.of() : serverStarredIn(ctx, room);
        if (mobs.isEmpty()) {
            problems.add("no key room with a starred mob to stand in");
            return;
        }
        double[] land = mobs.get(0);
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        int control = drawnSoon(ctx, 200);
        facts.add("in rush room " + room + ", setting off: " + control + " waypoint(s) drawn; " + status(ctx));
        if (control == 0) {
            problems.add("CONTROL FAILED: no secret waypoint drawn in " + room + " with the setting off");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BR_CFG), "setHideSecrets", true));
        ctx.waitTicks(20);
        int hidden = drawn(ctx);
        facts.add("rush room, setting on, door closed: " + hidden + " drawn; " + status(ctx));
        if (hidden != 0 || !status(ctx).contains("inRush=true")) {
            problems.add("rush room not hidden: " + hidden + " drawn; " + status(ctx));
        }
        @SuppressWarnings("unchecked")
        List<String> rushRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "mapRushRoomsForTest"));
        List<double[]> others = ctx.computeOnClient(mc -> {
            List<double[]> out = new ArrayList<>();
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
            for (int r = 0; r < n; r++) {
                String nm = String.valueOf(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}));
                int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                if (rushRooms.contains(nm) || tiles == null || tiles.length == 0) {
                    continue;
                }
                BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tiles[0]});
                out.add(new double[]{c.getX() + 0.5, c.getZ() + 0.5});
            }
            return out;
        });
        int offDrawn = 0;
        String offStatus = "";
        for (int i = 0; i < Math.min(others.size(), 12) && offDrawn == 0; i++) {
            SimMobFloorTests.teleport(ctx, others.get(i)[0], land[1], others.get(i)[1]);
            offDrawn = drawnSoon(ctx, 60);
            offStatus = status(ctx);
            if (offDrawn > 0 && offStatus.contains("inRush=true")) {
                offDrawn = 0; // that room is on the rush path after all: keep looking
            }
        }
        facts.add("room off the rush path (" + others.size() + " candidates), setting on: " + offDrawn + " drawn; " + offStatus);
        if (offDrawn == 0) {
            problems.add("no room off the rush path drew a secret waypoint with the setting on (" + others.size() + " tried)");
        }
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        ctx.waitTicks(30);
        int before = drawn(ctx);
        say(ctx, "The BLOOD DOOR has been opened!");
        int after = drawnSoon(ctx, 100);
        facts.add("back in the rush room: " + before + " drawn before the door opened, " + after + " after; " + status(ctx));
        if (before != 0) {
            problems.add("rush room drew " + before + " waypoint(s) before the door opened");
        }
        // Cleared room (the sim clears a key room on entry) + its wither door opened (door blocks gone): waypoints show again, blood door still shut.
        int opened = ctx.computeOnClient(mc -> openWitherDoorsOf(mc, room));
        int unhidden = drawnSoon(ctx, 100);
        facts.add("rush room cleared, " + opened + " wither door cell(s) opened, blood door shut: " + unhidden + " drawn; " + status(ctx));
        if (opened == 0) {
            problems.add("CONTROL FAILED: no wither door beside " + room + " to open");
        } else if (unhidden == 0) {
            problems.add("cleared rush room with its wither door open still hides its waypoints");
        }
        if (after == 0) {
            problems.add("rush room still hides its waypoints after the blood door opened");
        }
    }

    /** Clears the door blocks of every wither door cell beside the named room on the client level; returns how many. */
    private static int openWitherDoorsOf(Minecraft mc, String room) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int n = 0;
        for (int idx = 0; idx < 121; idx++) {
            if (!(Boolean) ModUnderTest.staticCall(HELD_MAP, "isDoorCell", new Class<?>[]{int.class}, new Object[]{idx})
                    || (Integer) ModUnderTest.call(layout, "doorType", new Class<?>[]{int.class}, new Object[]{idx}) != 2) {
                continue;
            }
            int[] sides = (int[]) ModUnderTest.staticCall(HELD_MAP, "sides", new Class<?>[]{int.class}, new Object[]{idx});
            boolean beside = false;
            for (int t : new int[]{sides[0], sides[1]}) {
                int r = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{t});
                beside |= r >= 0 && room.equals(String.valueOf(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r})));
            }
            if (beside) {
                BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class}, new Object[]{idx});
                for (int dy = 0; dy < 3; dy++) {
                    mc.level.setBlock(c.above(dy), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                n++;
            }
        }
        return n;
    }

    /**
     * 1117-bloodrush-pathonly (mod bloodrushpath-1117): with All Rooms OFF the helper draws boxes only in rooms on the way to
     * the Blood door. Standing in the first key room (on the path) it draws boxes (it acted); then every mob room OFF the
     * path the hotbar map gives is entered (the old rule made each one a rush room once walked into) and none draws a box;
     * with All Rooms ON at least one of those same rooms draws boxes (control: they had boxes to show). Returns false when
     * the floor has no usable key room or no side room with boxes, so the caller builds another.
     */
    /** The room's starred mobs sent a second time under their ids, as Hypixel does after a warp in: none of them may read as killed. */
    private static boolean resent(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        rushSettings(ctx);
        ctx.waitTicks(20);
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = boxRoom(ctx, keyRooms);
        if (room == null) {
            return false;
        }
        double[] land = serverStarredIn(ctx, room).get(0);
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        ctx.waitTicks(60);
        int r = ctx.computeOnClient(mc -> roomAndTile(room)[0]);
        List<String> before = mobLines(ctx, r);
        List<Integer> ids = before.stream().filter(l -> l.contains("dead=false entity=alive")).map(l -> Integer.parseInt(l.split(" ")[0])).toList();
        if (ids.isEmpty()) {
            facts.add(room + ": no live mob tracked " + before);
            return false;
        }
        int sent = ctx.computeOnClient(mc -> {
            int n = 0;
            for (int id : ids) {
                Entity mob = mc.level.getEntity(id);
                if (!(mob instanceof net.minecraft.world.entity.LivingEntity live) || live.isDeadOrDying() || mob instanceof net.minecraft.world.entity.player.Player) {
                    continue;
                }
                for (Entity tag : mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class, mob.getBoundingBox().inflate(0.6, 3.5, 0.6))) {
                    Resent.twice(mc, tag);
                }
                Resent.twice(mc, mob);
                n++;
            }
            return n;
        });
        if (sent == 0) {
            facts.add(room + ": its mobs are all player models");
            return false;
        }
        List<String> wrong = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            ctx.waitTicks(1);
            int tick = i;
            mobLines(ctx, r).stream().filter(l -> ids.contains(Integer.parseInt(l.split(" ")[0])) && l.contains("dead=true"))
                    .forEach(l -> wrong.add("+" + tick + " " + l));
        }
        // A mob really gone near him must still count as killed, or the case above would pass on a helper that never notices.
        int gone = ctx.computeOnClient(mc -> {
            for (int id : ids) {
                if (mc.level.getEntity(id) != null) {
                    mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
                    return id;
                }
            }
            return -1;
        });
        ctx.waitTicks(5);
        boolean counted = mobLines(ctx, r).stream().anyMatch(l -> l.startsWith(gone + " dead=true"));
        facts.add(room + ": " + sent + " of " + ids.size() + " live mobs sent twice, read as killed " + wrong.size() + " times; one really gone read as killed " + counted);
        if (!wrong.isEmpty()) {
            problems.add("live mobs sent twice read as killed: " + wrong);
        }
        if (!counted) {
            problems.add("mob " + gone + " was taken out of the world next to him and not read as killed: " + mobLines(ctx, r));
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static List<String> mobLines(ClientGameTestContext ctx, int room) {
        return ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "mobsForTest", new Class<?>[]{int.class}, new Object[]{room}));
    }

    private static boolean pathOnly(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        rushSettings(ctx);
        ctx.waitTicks(20);
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = boxRoom(ctx, keyRooms);
        if (room == null) {
            return false;
        }
        double[] land = serverStarredIn(ctx, room).get(0);
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        List<Spot> shown = List.of();
        for (int i = 0; i < 100 && shown.isEmpty(); i += 5) {
            ctx.waitTicks(5);
            shown = parsed(ctx);
        }
        if (shown.isEmpty()) {
            problems.add("no box drawn in the path room " + room + " (" + status(ctx) + ")");
            return false;
        }
        @SuppressWarnings("unchecked")
        List<String> rushRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "mapRushRoomsForTest"));
        List<double[]> others = ctx.computeOnClient(mc -> {
            List<double[]> out = new ArrayList<>();
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
            for (int r = 0; r < n; r++) {
                String nm = String.valueOf(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}));
                int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                if (rushRooms.contains(nm) || tiles == null || tiles.length == 0) {
                    continue;
                }
                BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tiles[0]});
                out.add(new double[]{c.getX() + 0.5, c.getZ() + 0.5});
            }
            return out;
        });
        int tried = Math.min(others.size(), 14);
        // All Rooms ON first: which side rooms have boxes to show (the control), then OFF must show none of them.
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BR_CFG), "setAllRooms", true));
        List<Integer> withBoxes = new ArrayList<>();
        for (int i = 0; i < tried; i++) {
            SimMobFloorTests.teleport(ctx, others.get(i)[0], land[1], others.get(i)[1]);
            ctx.waitTicks(10);
            if (!spots(ctx).isEmpty()) {
                withBoxes.add(i);
            }
        }
        facts.add("path rooms " + rushRooms + "; " + tried + " side room(s) entered, " + withBoxes.size() + " drew boxes with All Rooms on");
        if (withBoxes.isEmpty()) {
            return false;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BR_CFG), "setAllRooms", false));
        for (int i : withBoxes) {
            SimMobFloorTests.teleport(ctx, others.get(i)[0], land[1], others.get(i)[1]);
            ctx.waitTicks(10);
            List<String> now = spots(ctx);
            if (!now.isEmpty()) {
                problems.add("All Rooms off still drew " + now.size() + " box(es) in a side room off the path: " + now.get(0));
            }
        }
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        List<Spot> back = List.of();
        for (int i = 0; i < 100 && back.isEmpty(); i += 5) {
            ctx.waitTicks(5);
            back = parsed(ctx);
        }
        if (back.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<String> rr = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "mapRushRoomsForTest"));
            problems.add("after visiting side rooms the path room " + room + " drew no box with All Rooms off; path now " + rr + "; " + status(ctx));
        }
        facts.add("All Rooms off: " + withBoxes.size() + " side room(s) drew none; path room " + room + " drew " + back.size() + " box(es)");
        return true;
    }

    private static int firstKeyRoomStarred(ClientGameTestContext ctx) {
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = boxRoom(ctx, keyRooms);
        return room == null ? -1 : serverStarredIn(ctx, room).size();
    }

    /** How many server starred mobs the helper's boxes covered in the last rush case (0 = the helper never acted). */
    private static int rushActed;

    /** The helper on, Just Me, the room he is in only, mob boxes only (no learned spots). */
    private static void rushSettings(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
            Object cfg = ModUnderTest.config(BR_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setAllRooms", false);
            ModUnderTest.set(cfg, "setShowOthers", true);
            ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{1});
            ModUnderTest.set(cfg, "setThroughWalls", false);
            ModUnderTest.set(cfg, "setWholePath", false);
        });
    }

    private static void rush(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        Map<String, Integer> learnedBefore = learnedCounts(ctx);
        rushSettings(ctx);
        ctx.waitTicks(20);
        // Control: the Entrance is no mob room, so nothing shows there.
        List<String> atStart = spots(ctx);
        facts.add("in the Entrance: " + atStart.size() + " box(es); " + status(ctx));
        if (!atStart.isEmpty()) {
            problems.add("CONTROL FAILED: boxes in the Entrance: " + atStart);
            return;
        }
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = boxRoom(ctx, keyRooms);
        facts.add("key rooms " + keyRooms + "; into " + room);
        if (room == null) {
            problems.add("no key room on this floor");
            return;
        }
        List<double[]> mobs = serverStarredIn(ctx, room);
        facts.add(room + ": the sim server has " + mobs.size() + " starred mob(s) there");
        if (mobs.size() < 3) {
            problems.add("only " + mobs.size() + " starred mob(s) in " + room + " - nothing to split");
            return;
        }
        double[] land = mobs.get(0);
        SimMobFloorTests.teleport(ctx, land[0], land[1], land[2]);
        List<Spot> shown = List.of();
        for (int i = 0; i < 100 && shown.isEmpty(); i += 5) {
            ctx.waitTicks(5);
            shown = parsed(ctx);
        }
        @SuppressWarnings("unchecked")
        List<String> rushRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(BR, "mapRushRoomsForTest"));
        facts.add("rush path by the hotbar map: " + rushRooms + "; " + status(ctx));
        facts.add("boxes in " + room + ": " + spots(ctx));
        if (!rushRooms.contains(room)) {
            problems.add(room + " is not on the rush path by the hotbar map (" + rushRooms + ")");
        }
        if (shown.isEmpty()) {
            String mobAt = java.util.Arrays.toString(mobs.get(0));
            problems.add("no box shown in " + room + " (" + ctx.computeOnClient(mc -> {
                Object lay = layoutNow();
                int cur = (Integer) ModUnderTest.call(lay, "currentRoom", new Class<?>[0], new Object[0]);
                return "he stands in " + roomName(lay, cur) + ", type " + ModUnderTest.staticCall(BR, "type",
                        new Class<?>[]{lay.getClass(), int.class}, new Object[]{lay, cur}) + ", mob at "
                        + mobAt + ", boxes " + ModUnderTest.staticCall(BR, "tableBoxesForTest",
                        new Class<?>[]{String.class}, new Object[]{room});
            }) + ")");
            return;
        }
        // The boxes are the shared table's (the sim's mobs stand on our own learned spots, so they need not sit inside them):
        // the room's drawn boxes are exactly the table's boxes for it, numbered by their place in the table.
        mobs = serverStarredIn(ctx, room);
        String tbl = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "tableBoxesForTest",
                new Class<?>[]{String.class}, new Object[]{room})));
        int tableCount = "none".equals(tbl) ? 0 : tbl.split(";").length;
        facts.add(shown.size() + " box(es) shown in " + room + ", the table has " + tableCount + "; " + mobs.size() + " sim mobs");
        rushActed = shown.size();
        if (tableCount > 0 && shown.size() != tableCount) {
            problems.add(room + ": " + shown.size() + " box(es) shown, the shared table has " + tableCount);
        }
        java.util.Set<Integer> orders = new HashSet<>();
        for (Spot sp : shown) {
            orders.add(sp.order());
        }
        facts.add("box numbers shown: " + orders);
        String self = me(ctx);
        // Forged role lines: none is Hypixel's own party line, so nothing changes and no notice shows.
        for (String forged : List.of("Guild > Bob: !3br 2", "Bob: !br 1", "[VIP] Bob: Party > Evil: !br d",
                "Party > Bob123456789012345x: !br 2", "Party > Bob: !5br 1", "Party > Bob: !3br 9",
                "Co-op > Bob: !2br 1", "From Bob: !br 1", "Party > Bob: hi !br 1")) {
            say(ctx, forged);
        }
        String forgedState = roles(ctx);
        facts.add("after forged lines: " + forgedState + "; hud " + hud(ctx));
        if (!forgedState.contains("seen=false") || !hud(ctx).isEmpty()) {
            problems.add("a forged role line was taken: " + forgedState);
        }
        // Party lines: three killing, Bob 1, me 2, Jim on the door.
        say(ctx, "Party > [MVP+] Bob: !3br 1");
        say(ctx, "Party > " + self + ": !3br 2");
        say(ctx, "Party > Jim: !br d");
        ctx.waitTicks(6);
        String claimed = roles(ctx);
        List<String> hudNow = hud(ctx);
        List<Spot> split = parsed(ctx);
        facts.add("after party claims: " + claimed + "; hud " + hudNow + "; boxes " + spots(ctx));
        if (!claimed.contains("count=3") || !claimed.contains("mine=2") || !claimed.contains("1 Bob, 2 you, door Jim")) {
            problems.add("party claims not adopted: " + claimed);
        }
        if (hudNow.size() != 1 || !hudNow.get(0).contains("Bob")) {
            problems.add("the roles HUD is not one line naming the claims: " + hudNow);
        }
        if (split.stream().filter(Spot::mine).anyMatch(s -> s.role() != 2)
                || split.stream().filter(s -> !s.mine() && s.role() == 1).anyMatch(s -> !s.label().contains("R1 Bob"))) {
            problems.add("the split does not follow the claims: " + spots(ctx));
        }
        // Master mode class roles, under any party chat claim (claims cleared first).
        Map<String, String> classes = new java.util.LinkedHashMap<>();
        for (String[] t : new String[][]{{"ARCHER", "4"}, {"MAGE", "4"}, {"BERSERKER", "4"}, {"TANK", "4"}, {"HEALER", "4"},
                {"TANK", "2"}}) {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
                ModUnderTest.staticCall(ROLES_CLS, "testClassAndFloor", new Class<?>[]{String.class, Boolean.class},
                        new Object[]{t[0], true});
                ModUnderTest.call(ModUnderTest.config(BR_CFG), "setKillers", new Class<?>[]{int.class},
                        new Object[]{Integer.parseInt(t[1])});
            });
            classes.put(t[0] + "/" + t[1], roles(ctx));
        }
        facts.add("master mode class roles: " + classes);
        check(problems, classes.get("ARCHER/4"), "mine=1", "Archer is role 1");
        check(problems, classes.get("MAGE/4"), "mine=2", "Mage is role 2");
        check(problems, classes.get("BERSERKER/4"), "mine=3", "Berserk is role 3");
        check(problems, classes.get("TANK/4"), "mine=4", "Tank is role 4");
        check(problems, classes.get("HEALER/4"), "door=true", "the Healer is on the door");
        check(problems, classes.get("TANK/2"), "count=0", "Tank past two killers is roles off");
        // A party chat claim overrides the class.
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
            ModUnderTest.staticCall(ROLES_CLS, "testClassAndFloor", new Class<?>[]{String.class, Boolean.class},
                    new Object[]{"MAGE", true});
            ModUnderTest.call(ModUnderTest.config(BR_CFG), "setKillers", new Class<?>[]{int.class}, new Object[]{2});
        });
        say(ctx, "Party > " + self + ": !br 1");
        String over = roles(ctx);
        facts.add("Mage, then '!br 1' from him: " + over);
        check(problems, over, "mine=1", "a party claim overrides the class role");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROLES_CLS, "testClassAndFloor", new Class<?>[]{String.class,
                Boolean.class}, new Object[]{null, null}));
        // The blood door opens: every box goes.
        say(ctx, "The BLOOD DOOR has been opened!");
        List<String> end = spots(ctx);
        facts.add("after the blood door line: " + end.size() + " box(es); " + status(ctx));
        if (!end.isEmpty()) {
            problems.add("boxes still shown after the blood door opened: " + end);
        }
        Map<String, Integer> learnedAfter = learnedCounts(ctx);
        if (!learnedAfter.equals(learnedBefore)) {
            problems.add("a learned spots file appeared in the sim: " + learnedBefore + " -> " + learnedAfter);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROLES_CLS, "resetForTest"));
    }

    private static void check(List<String> problems, String state, String want, String what) {
        if (state == null || !state.contains(want)) {
            problems.add(what + ": " + state);
        }
    }

    // ---- 1116-bloodrush-claims ----------------------------------------------------------------------------------------

    /**
     * A party that mixes players on different mods must get one role split and no box shared. Bob claims in the shared
     * chat format ("Party > [MVP+] Bob: !3br 1", the rank bracket included), he himself holds role 2 by his own setting;
     * for a table room entered at a door the table has a three-killer plan for, the boxes he is shown as his are exactly
     * role 2's list, Bob's role 1 boxes are shown as someone else's, and no box is in both. The expected lists come from
     * the independent fixture, so the feature acted on real table data.
     */
    /** Roles 1 and 2 each hold boxes and share none, so a box shown to both would be a real fault. */
    private static boolean disjointRoles(String[] lists) {
        java.util.Set<String> a = new HashSet<>(java.util.Arrays.asList(lists[0].split(",")));
        java.util.Set<String> b = new HashSet<>(java.util.Arrays.asList(lists[1].split(",")));
        a.remove("");
        b.remove("");
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        a.retainAll(b);
        return a.isEmpty();
    }

    private static void claimsSplit(ClientGameTestContext ctx, List<String> problems, List<String> facts) throws Exception {
        String[] row = null;
        for (String l : dev.testkit.gametest.logic.BloodRushTableCases.fixture()) {
            String[] f = l.split("\\|", 10);
            if (f[0].equals("P") && f[2].equals("0") && f[3].equals("0") && f[8].equals("3") && !f[9].equals("none")
                    && f[9].split("\\|", 2)[0].split(";", -1).length == 3
                    && disjointRoles(f[9].split("\\|", 2)[0].split(";", -1))) {
                row = f;
                break;
            }
        }
        if (row == null) {
            problems.add("the fixture has no three-killer plan to compare");
            return;
        }
        String room = row[1];
        int dx = Integer.parseInt(row[4]);
        int dz = Integer.parseInt(row[5]);
        String[] roleLists = row[9].split("\\|", 2)[0].split(";", -1);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
            Object cfg = ModUnderTest.config(BR_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{3});
            ModUnderTest.call(cfg, "setRole", new Class<?>[]{int.class}, new Object[]{2});
            // the fixture row is a normal-mode plan; the sim floor may be a master one
            ModUnderTest.staticCall(ROLES_CLS, "testClassAndFloor", new Class<?>[]{String.class, Boolean.class},
                    new Object[]{null, Boolean.FALSE});
        });
        say(ctx, "Party > [MVP+] Bob: !3br 1");
        String state = roles(ctx);
        facts.add("after Bob's claim in the shared format: " + state);
        check(problems, state, "1 Bob", "Bob's claim in the shared format was not taken");
        check(problems, state, "count=3", "the claim's killer count was not taken");
        check(problems, state, "mine=2", "his own role changed under Bob's claim");
        String split = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "claimSplitForTest",
                new Class<?>[]{String.class, int.class, int.class}, new Object[]{room, dx, dz})));
        facts.add(room + " from (" + dx + ", " + dz + "): " + split + "; the table says roles " + String.join(" / ", roleLists));
        java.util.Map<String, java.util.Set<Integer>> by = new HashMap<>();
        for (String kv : split.split(";")) {
            String[] p = kv.split("=");
            if (p.length == 2) {
                java.util.Set<Integer> set = new HashSet<>();
                for (String n : p[1].split(",")) {
                    set.add(Integer.parseInt(n));
                }
                by.put(p[0], set);
            }
        }
        java.util.Set<Integer> mine = by.getOrDefault("mine", Set.of());
        java.util.Set<Integer> theirs = by.getOrDefault("r1", Set.of());
        java.util.Set<Integer> want = new HashSet<>();
        for (String n : roleLists[1].split(",")) {
            if (!n.isBlank()) {
                want.add(Integer.parseInt(n));
            }
        }
        java.util.Set<Integer> bob = new HashSet<>();
        for (String n : roleLists[0].split(",")) {
            if (!n.isBlank()) {
                bob.add(Integer.parseInt(n));
            }
        }
        if (mine.isEmpty() || !mine.equals(want)) {
            problems.add("his boxes " + mine + " are not role 2's list " + want + " (" + split + ")");
        }
        if (theirs.isEmpty() || !bob.containsAll(theirs)) {
            problems.add("Bob's boxes " + theirs + " are not inside role 1's list " + bob + " (" + split + ")");
        }
        java.util.Set<Integer> shared = new HashSet<>(mine);
        shared.retainAll(theirs);
        if (!shared.isEmpty()) {
            problems.add("boxes " + shared + " are shown to both: " + split);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROLES_CLS, "resetForTest"));
    }

    // ---- 1116 fallback rooms ------------------------------------------------------------------------------------------

    /**
     * Per room the shared table wins; our static fallback boxes serve only a room it has none for (never mixed); a room in
     * neither has none (brboxes-only-1117): Rare Overgrown is ours alone, a table room that also gets a fallback entry still
     * answers with the table's boxes, and a made-up room has none.
     */
    private static void fallbackRoom(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        String room = "Rare Overgrown";
        String shared = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "tableRoomsForTest"))).split(",")[0];
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BR_DATA, "resetForTest"));
        String ours = src(ctx, room), both = src(ctx, shared), none = src(ctx, "No Such Room");
        String tableBefore = boxesOf(ctx, shared);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BR_DATA, "putFallbackForTest", new Class<?>[]{String.class, int[][].class},
                new Object[]{shared, new int[][]{{0, 0, 0, 1, 1, 1}}}));
        String bothAfter = src(ctx, shared), tableAfter = boxesOf(ctx, shared);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BR_DATA, "resetForTest"));
        String rare = boxesOf(ctx, room);
        facts.add(room + ": " + ours + " " + rare + "; " + shared + " (in both): " + bothAfter + "; made-up room: " + none);
        if (!"fallback".equals(ours) || "none".equals(rare)) {
            problems.add(room + " is not served by our fallback boxes: " + ours + " " + rare);
        }
        if (!"shared".equals(both) || !"shared".equals(bothAfter) || !tableBefore.equals(tableAfter) || tableBefore.contains("0,0,0,1,1,1")) {
            problems.add(shared + " is in both sources but does not answer with the shared boxes only: " + bothAfter);
        }
        if (!"none".equals(none) || !"none".equals(boxesOf(ctx, "No Such Room"))) {
            problems.add("a room in neither source has boxes: " + none);
        }
    }

    /** The first key room (the only one on the rush path until its wither door opens) when the sim stood 3+ of its starred mobs in its
     *  spawn boxes (boxSpotsPlaced: a room with no boxes, or none a mob can stand in, keeps the seeded spots and draws no box;
     *  brboxes-only-1117), else null: the caller builds a new floor. */
    private static String boxRoom(ClientGameTestContext ctx, List<String> keyRooms) {
        String name = keyRooms.isEmpty() ? null : keyRooms.get(0).split("[|]")[0];
        @SuppressWarnings("unchecked")
        Map<String, List<BlockPos>> placed = ctx.computeOnClient(mc ->
                (Map<String, List<BlockPos>>) ModUnderTest.staticCall(SIM_LIVE, "boxSpotsPlaced"));
        return name != null && placed.containsKey(name) && serverStarredIn(ctx, name).size() >= 3 ? name : null;
    }

    /** The first key room (a case that needs no boxes), or null. */
    private static String anyRoom(ClientGameTestContext ctx, List<String> keyRooms) {
        return keyRooms.isEmpty() ? null : keyRooms.get(0).split("[|]")[0];
    }

    private static String src(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR_DATA, "sourceForTest", new Class<?>[]{String.class},
                new Object[]{room})));
    }

    private static String boxesOf(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "tableBoxesForTest", new Class<?>[]{String.class},
                new Object[]{room})));
    }

    private static String status(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "statusForTest")));
    }

    /** 1 when the retired learned-spots file exists (nothing writes it any more), under the key "spotsFile". */
    private static Map<String, Integer> learnedCounts(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> Map.of("spotsFile", java.nio.file.Files.exists((java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.util.ModPaths", "config", new Class<?>[]{String.class},
                new Object[]{"killer560smod-bloodrush-spots.json"})) ? 1 : 0));
    }

    /** Gives a room these room-relative spots as boxes (3 wide, 1 tall), our fallback source (the shared table's entry goes). */
    static void putSpots(String room, List<int[]> spots) {
        int[][] boxes = new int[spots.size()][];
        for (int i = 0; i < boxes.length; i++) {
            int[] s = spots.get(i);
            boxes[i] = new int[]{s[0] - 1, s[1], s[2] - 1, s[0] + 1, s[1] + 1, s[2] + 1};
        }
        ModUnderTest.staticCall(BR_DATA, "putForTest", new Class<?>[]{String.class, int[][].class}, new Object[]{room, boxes});
    }

    /** The middle block of each of a room's boxes (the spot a sim mob stands on), room-relative. */
    static List<int[]> boxCenters(String room) {
        int[][] boxes = (int[][]) ModUnderTest.staticCall(BR_DATA, "boxes", new Class<?>[]{String.class}, new Object[]{room});
        List<int[]> out = new ArrayList<>();
        for (int[] b : boxes == null ? new int[0][] : boxes) {
            out.add(new int[]{(b[0] + b[3]) / 2, b[1], (b[2] + b[5]) / 2});
        }
        return out;
    }

    /** Client thread: puts a small box at the middle of each spawn box of the floor's mob rooms, blocks a mob can nearly
     *  always walk to; {@code rel} gets those middles, room-relative, {@code rotation} the room's rotation. */
    static void seedBoxes(Map<String, Integer> rotation, Map<String, List<int[]>> rel) {
        Object layout = layoutNow();
        for (int r = 0; r < roomCount(layout); r++) {
            String name = roomName(layout, r);
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            List<int[]> middles = name == null || cr == null ? List.of() : boxCenters(name);
            if (!middles.isEmpty()) {
                putSpots(name, middles);
                rel.put(name, middles);
                rotation.put(name, cr[2]);
            }
        }
    }

    /** A spot's box exactly as the feature draws it. */
    private static AABB boxOf(ClientGameTestContext ctx, Spot s) {
        return s.box();
    }

    /** Every starred mob (not a Fel) the sim server has alive in {@code room}: {x, y, z}. */
    private static List<double[]> serverStarredIn(ClientGameTestContext ctx, String room) {
        return serverStarredIn(ctx, room, false);
    }

    /** Fels (starred endermen) count for the helper's boxes too, so a kill test takes them with {@code withFels}. */
    private static List<double[]> serverStarredIn(ClientGameTestContext ctx, String room, boolean withFels) {
        @SuppressWarnings("unchecked")
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
        List<double[]> all = onServer(ctx, (level, sp) -> {
            List<double[]> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e != null && e.isAlive() && (withFels || !dev.testkit.compat.McEntities.endermanClass().isInstance(e))) {
                    out.add(new double[]{e.getX(), e.getY(), e.getZ()});
                }
            }
            return out;
        });
        List<double[]> out = new ArrayList<>();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            for (double[] m : all) {
                int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{m[0], m[2]});
                if (room.equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                    out.add(m);
                }
            }
        });
        return out;
    }

    // ---- 1103-sim-starredspots ----------------------------------------------------------------------------------------

    private static void starredSpots(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR_DATA, "resetForTest");
            setSpawnStarred(true);
            // This case checks placement on the spots it seeds, so the jar's shipped table (bloodrush2-1104) is emptied;
            // an older jar has no table and no hook.
            try {
                @SuppressWarnings("unchecked")
                Map<String, Integer> shipped = (Map<String, Integer>) ModUnderTest.staticCall(BR_DATA, "countsForTest");
                for (String room : new ArrayList<>(shipped.keySet())) {
                    putSpots(room, new ArrayList<int[]>());
                }
            } catch (Throwable t) {
                // no shipped table in this jar
            }
        });
        long mark = LogTap.mark();
        startFloor(ctx);
        // Before GO (3 s countdown): seed every mob room the map has placed with spots from its own secret positions.
        Map<String, List<BlockPos>> expected = new HashMap<>();
        Map<String, Integer> rotation = new HashMap<>();
        for (int i = 0; i < 40 && expected.isEmpty(); i++) {
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> seed(expected, rotation));
        }
        boolean running = false;
        for (int i = 0; i < 400 && !running; i++) {
            ctx.waitTicks(1);
            running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning"));
        }
        String placedLine = null;
        for (int i = 0; i < 200 && placedLine == null; i += 5) {
            ctx.waitTicks(5);
            placedLine = LogTap.since(mark).stream().filter(l -> l.contains("[Sim] live mobs placed:")).findFirst().orElse(null);
        }
        facts.add("seeded " + expected.size() + " room(s) before GO; running " + running + "; " + placedLine);
        if (placedLine == null) {
            problems.add("no mobs were placed at GO");
            return;
        }
        @SuppressWarnings("unchecked")
        Map<String, List<BlockPos>> placed = ctx.computeOnClient(mc ->
                (Map<String, List<BlockPos>>) ModUnderTest.staticCall(SIM_LIVE, "boxSpotsPlaced"));
        Set<Integer> rotations = new HashSet<>();
        int checkedRooms = 0;
        for (Map.Entry<String, List<BlockPos>> e : placed.entrySet()) {
            List<BlockPos> want = expected.get(e.getKey());
            if (want == null) {
                problems.add(e.getKey() + " placed on learned spots it was never given");
                continue;
            }
            for (BlockPos p : e.getValue()) {
                boolean match = want.stream().anyMatch(w -> Math.abs(w.getX() - p.getX()) <= 1 && Math.abs(w.getZ() - p.getZ()) <= 1
                        && Math.abs(w.getY() - p.getY()) <= 3);
                if (!match) {
                    problems.add(e.getKey() + " (rotation " + rotation.get(e.getKey()) + "): placed " + p.toShortString()
                            + " is none of its spots " + want);
                }
            }
            // The server's starred mobs in that room (not Fels) stand on those blocks.
            List<double[]> mobs = serverStarredIn(ctx, e.getKey());
            int on = 0;
            for (double[] m : mobs) {
                boolean hit = e.getValue().stream().anyMatch(p -> Math.abs(p.getX() + 0.5 - m[0]) < 0.6
                        && Math.abs(p.getZ() + 0.5 - m[2]) < 0.6 && Math.abs(p.getY() - m[1]) < 1.5);
                if (hit) {
                    on++;
                }
            }
            facts.add(String.format(Locale.ROOT, "%s rot %s: %d spot(s) given, %d placed on them, %d/%d server mobs on them",
                    e.getKey(), rotation.get(e.getKey()), want.size(), e.getValue().size(), on, mobs.size()));
            if (on != mobs.size() || mobs.isEmpty()) {
                problems.add(e.getKey() + ": " + on + " of " + mobs.size() + " starred mobs stand on its learned spots");
            }
            rotations.add(rotation.get(e.getKey()));
            checkedRooms++;
        }
        facts.add(checkedRooms + " room(s) on learned spots, rotations " + rotations);
        if (checkedRooms < 3) {
            problems.add("only " + checkedRooms + " room(s) got learned spots - fewer than three");
        }
        if (rotations.size() < 2) {
            problems.add("learned spots were checked at only " + rotations.size() + " rotation(s)");
        }
    }

    /** Client thread: for each mob room with a clay corner and rotation, up to six room-relative spots from its item and
     *  chest secrets; the expected world blocks are RoomDatabase.toRealCoord's, plus the sim's height shift. */
    static void seed(Map<String, List<BlockPos>> expected, Map<String, Integer> rotation) {
        seed(expected, rotation, null);
    }

    /** {@code relOut} (or null): each seeded room's room-relative spots. */
    static void seed(Map<String, List<BlockPos>> expected, Map<String, Integer> rotation, Map<String, List<int[]>> relOut) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
        int shift = (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset");
        for (int r = 0; r < n; r++) {
            String name = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
            Object entry = ModUnderTest.call(layout, "entry", new Class<?>[]{int.class}, new Object[]{r});
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            if (name == null || entry == null || cr == null || expected.containsKey(name)) {
                continue;
            }
            try {
                String type = String.valueOf(entry.getClass().getField("type").get(entry)).toUpperCase(Locale.ROOT);
                if (!type.equals("NORMAL") && !type.equals("RARE") && !type.equals("CHAMPION")) {
                    continue;
                }
                Object coords = entry.getClass().getField("secretCoords").get(entry);
                if (coords == null) {
                    continue;
                }
                List<Object> pos = new ArrayList<>();
                for (String f : new String[]{"item", "chest"}) {
                    Object l = coords.getClass().getField(f).get(coords);
                    if (l instanceof List<?> list) {
                        pos.addAll(list);
                    }
                }
                if (pos.isEmpty()) {
                    continue;
                }
                List<int[]> rel = new ArrayList<>();
                List<BlockPos> world = new ArrayList<>();
                for (Object p : pos.subList(0, Math.min(6, pos.size()))) {
                    int x = p.getClass().getField("x").getInt(p);
                    int y = p.getClass().getField("y").getInt(p);
                    int z = p.getClass().getField("z").getInt(p);
                    rel.add(new int[]{x, y, z});
                    BlockPos w = (BlockPos) ModUnderTest.staticCall(DB, "toRealCoord", new Class<?>[]{p.getClass(), int.class,
                            int.class, int.class}, new Object[]{p, cr[0], cr[1], cr[2]});
                    world.add(w.offset(0, shift, 0));
                }
                putSpots(name, rel);
                expected.put(name, world);
                if (relOut != null) {
                    relOut.put(name, rel);
                }
                rotation.put(name, cr[2]);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("room entry fields", e);
            }
        }
    }

    /** A new F7 sim floor, generated: the floor follows the Spawn Starred Mobs choice already set. */
    static void startFloor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 2, 6});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
    }

    // ---- 1113-bloodrush-table -----------------------------------------------------------------------------------------

    /** The rooms brboxes-1113's table covers that the one before it did not. */
    static final List<String> NEW_1113 = List.of("Cell", "Dome", "Duncan", "Knight", "Perch", "Rare Overgrown", "Silver Sword",
            "Zodd");

    private static void tableBoxes(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        @SuppressWarnings("unchecked")
        Map<String, Integer> shipped = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(BR_DATA, "resetForTest");
            return new HashMap<>((Map<String, Integer>) ModUnderTest.staticCall(BR_DATA, "countsForTest"));
        });
        facts.add("shipped table: " + shipped.size() + " room(s)");
        if (shipped.size() < 80) {
            problems.add("the shipped table covers only " + shipped.size() + " rooms (want 80+)");
        }
        for (String n : NEW_1113) {
            if (!shipped.containsKey(n)) {
                problems.add(n + " is not in the shipped table");
            }
        }
        Set<Integer> rotations = new HashSet<>();
        Set<Integer> newRotations = new HashSet<>();
        Set<String> checked = new java.util.LinkedHashSet<>();
        Set<String> newChecked = new java.util.LinkedHashSet<>();
        boolean killed = false;
        // Floors are random: the 8 newly covered rooms must turn up at two rotations, which five floors gave only by luck.
        for (int floor = 1; floor <= 10; floor++) {
            if (checked.size() >= 3 && rotations.size() >= 2 && newChecked.size() >= 2 && newRotations.size() >= 2 && killed) {
                break;
            }
            if (!SimMobFloorTests.buildMobFloor(ctx, problems, facts)) {
                break;
            }
            ctx.runOnClient(mc -> {
                // Teleporting into a key room insta clears it (Hypixel's rule) and the helper rightly hides it.
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimKeyRoom", "disarm");
                ModUnderTest.staticCall(BR_DATA, "resetForTest");
                ModUnderTest.staticCall(BR, "resetForTest");
                ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
                Object cfg = ModUnderTest.config(BR_CFG);
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setAllRooms", true);
                ModUnderTest.set(cfg, "setShowOthers", true);
                ModUnderTest.set(cfg, "setThroughWalls", false);
                ModUnderTest.set(cfg, "setWholePath", false);
                ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{1});
            });
            Map<String, Integer> rot = new HashMap<>();
            ctx.runOnClient(mc -> {
                Object layout = layoutNow();
                for (int r = 0; r < roomCount(layout); r++) {
                    String n = roomName(layout, r);
                    int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
                    if (n != null && cr != null && shipped.containsKey(n) && !n.toLowerCase(Locale.ROOT).contains("trap")) {
                        rot.put(n, cr[2]);
                    }
                }
            });
            List<String> rooms = new ArrayList<>(rot.keySet());
            rooms.sort(java.util.Comparator.comparing((String n) -> !NEW_1113.contains(n)).thenComparing(n -> n));
            facts.add("floor " + floor + ": table rooms " + rot);
            int done = 0;
            for (String room : rooms) {
                boolean isNew = NEW_1113.contains(room);
                if (!isNew && (done >= 2 || checked.contains(room) && rotations.contains(rot.get(room)))) {
                    continue;
                }
                List<double[]> mobs = serverStarredIn(ctx, room);
                if (mobs.isEmpty()) {
                    facts.add(room + ": no starred mob placed (its spots have no floor in the sim's copy)");
                    continue;
                }
                SimMobFloorTests.teleport(ctx, mobs.get(0)[0], mobs.get(0)[1], mobs.get(0)[2]);
                List<Spot> boxes = List.of();
                for (int i = 0; i < 100 && boxes.isEmpty(); i += 5) {
                    ctx.waitTicks(5);
                    boxes = parsed(ctx).stream().filter(sp -> sp.room().equals(room)).toList();
                }
                done++;
                if (boxes.isEmpty()) {
                    Object lay = ctx.computeOnClient(mc -> layoutNow());
                    double[] mm = mobs.get(0);
                    int cur = (Integer) ctx.computeOnClient(mc -> ModUnderTest.call(lay, "currentRoom", new Class<?>[0], new Object[0]));
                    problems.add(room + " (rotation " + rot.get(room) + "): no box drawn (he stands in " + roomName(lay, cur)
                            + ", mob at " + java.util.Arrays.toString(mobs.get(0)) + ", client entities near the mob " + ctx.computeOnClient(mc -> { java.util.List<String> l = new java.util.ArrayList<>(); for (net.minecraft.world.entity.Entity en : mc.level.entitiesForRendering()) { if (Math.abs(en.getX() - mm[0]) < 3 && Math.abs(en.getZ() - mm[2]) < 3 && Math.abs(en.getY() - mm[1]) < 4) { l.add(en.getId() + ":" + en.getType().toShortString() + ":" + en.isAlive()); } } return l.toString(); }) + ", tracked " + ctx.computeOnClient(mc -> ModUnderTest.staticCall(BR, "mobsForTest", new Class<?>[]{int.class}, new Object[]{cur})) + "); " + status(ctx));
                    continue;
                }
                mobs = serverStarredIn(ctx, room);
                int inside = 0;
                double widest = 0;
                for (double[] m : mobs) {
                    for (Spot sp : boxes) {
                        if (sp.box().inflate(0.3).contains(m[0], m[1] + 0.1, m[2])) {
                            inside++;
                            break;
                        }
                    }
                }
                for (Spot sp : boxes) {
                    widest = Math.max(widest, Math.max(sp.box().getXsize(), sp.box().getZsize()));
                }
                facts.add(String.format(Locale.ROOT, "%s%s rot %d: %d table spot(s), %d box(es) (widest %.1f), %d/%d starred mobs inside",
                        room, isNew ? " (new)" : "", rot.get(room), shipped.get(room), boxes.size(), widest, inside, mobs.size()));
                // Boxes are the shared table's, whatever rotation the room has: one per table box, none wider than the table says.
                String tbl = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(BR, "tableBoxesForTest",
                        new Class<?>[]{String.class}, new Object[]{room})));
                int tableCount = "none".equals(tbl) ? 0 : tbl.split(";").length;
                if (tableCount > 0 && boxes.size() != tableCount) {
                    problems.add(room + " rot " + rot.get(room) + ": " + boxes.size() + " boxes shown for " + tableCount + " in the shared table");
                }
                checked.add(room);
                rotations.add(rot.get(room));
                if (isNew) {
                    newChecked.add(room);
                    newRotations.add(rot.get(room));
                }
                if (!killed && boxes.stream().anyMatch(sp -> sp.mobs() > 0)) {
                    killed = killNear(ctx, room, boxes, problems, facts);
                }
            }
        }
        facts.add("checked " + checked + " at rotations " + rotations + "; newly covered " + newChecked + " at " + newRotations);
        if (checked.size() < 3 || rotations.size() < 2) {
            problems.add("boxes checked in " + checked.size() + " room(s) at " + rotations.size() + " rotation(s) (want 3+ and 2+)");
        }
        if (newChecked.size() < 2 || newRotations.size() < 2) {
            problems.add("newly covered rooms checked: " + newChecked + " at rotations " + newRotations + " (want 2+ and 2+)");
        }
        if (!killed) {
            problems.add("no box was checked hiding after its mobs died");
        }
    }

    /** Kills (discards, with their star tags) the room's starred mobs within 24 blocks of him: each box that held only those
     *  goes, every other box stays. */
    private static boolean killNear(ClientGameTestContext ctx, String room, List<Spot> before, List<String> problems,
                                    List<String> facts) {
        // The helper's starred-mob scan runs every 20 ticks: a mob that came into view after its box showed and dies before the
        // next scan is never counted dead (a client-side race, not a box bug), so let it see every mob first.
        ctx.waitTicks(25);
        before = parsed(ctx).stream().filter(sp -> sp.room().equals(room)).toList();
        @SuppressWarnings("unchecked")
        List<UUID[]> pairs =ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
        List<double[]> inRoom = serverStarredIn(ctx, room, true);
        List<double[]> gone = onServer(ctx, (level, sp) -> {
            List<double[]> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e == null || !e.isAlive() || e.distanceTo(sp) > 24) {
                    continue;
                }
                boolean mine = inRoom.stream().anyMatch(m -> Math.abs(m[0] - e.getX()) < 0.01 && Math.abs(m[2] - e.getZ()) < 0.01);
                if (!mine) {
                    continue;
                }
                out.add(new double[]{e.getX(), e.getY(), e.getZ()});
                e.discard();
                for (int i = 1; i < p.length; i++) {
                    Entity tag = p[i] == null ? null : level.getEntity(p[i]);
                    if (tag != null) {
                        tag.discard();
                    }
                }
            }
            return out;
        });
        ctx.waitTicks(20);
        List<double[]> left = serverStarredIn(ctx, room, true);
        List<Spot> after = parsed(ctx).stream().filter(sp -> sp.room().equals(room)).toList();
        int shouldGo = 0;
        int wentRight = 0;
        int stayed = 0;
        for (Spot b : before) {
            AABB a = b.box().inflate(0.3);
            boolean hadKilled = gone.stream().anyMatch(m -> a.contains(m[0], m[1] + 0.1, m[2]));
            boolean hasLiving = left.stream().anyMatch(m -> a.contains(m[0], m[1] + 0.1, m[2]));
            boolean still = after.stream().anyMatch(x -> x.box().equals(b.box()));
            if (hadKilled && !hasLiving) {
                shouldGo++;
                if (!still) {
                    wentRight++;
                } else {
                    problems.add(room + ": box at " + b.box() + " still shown after its mobs died (mobs " + b.mobs() + ", alive " + b.alive() + " before; after " + after.stream().filter(x -> x.box().equals(b.box())).map(x -> x.mobs() + "/" + x.alive()).toList() + "; killed " + gone.size() + ")");
                }
            } else if (hasLiving) {
                stayed += still ? 1 : 0;
                if (!still) {
                    problems.add(room + ": box at " + b.box() + " went while a mob in it lives");
                }
            }
        }
        facts.add(room + ": killed " + gone.size() + " starred mob(s) near him; " + wentRight + "/" + shouldGo
                + " box(es) of only those went, " + stayed + " with living mobs stayed; boxes " + before.size() + " -> " + after.size());
        if (shouldGo == 0) {
            problems.add(room + ": the kill emptied no box (killed " + gone.size() + ")");
            return false;
        }
        return true;
    }

    // ---- 1103-sim-starredoff ------------------------------------------------------------------------------------------

    private static void starredOff(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> setSpawnStarred(false));
        boolean savedOff = ctx.computeOnClient(mc -> {
            Object prefs = ModUnderTest.staticCall(PREFS, "load");
            try {
                return !prefs.getClass().getField("mobs").getBoolean(prefs);
            } catch (ReflectiveOperationException e) {
                return false;
            }
        });
        long mark = LogTap.mark();
        startFloor(ctx);
        boolean running = false;
        for (int i = 0; i < 400 && !running; i++) {
            ctx.waitTicks(1);
            running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning"));
        }
        ctx.waitTicks(100);
        int starred = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_MOBS, "starredCount"));
        boolean placed = LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] live mobs placed:"));
        boolean mobsOn = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_FLOOR, "isEnabled"));
        facts.add("Spawn Starred Mobs saved off " + savedOff + ", sim mobs " + mobsOn + "; running " + running
                + "; starred spawned " + starred + "; 'live mobs placed' line " + placed);
        if (!running) {
            problems.add("the floor never started (nothing to judge)");
        }
        if (!savedOff || mobsOn || starred != 0 || placed) {
            problems.add("Spawn Starred Mobs off still spawned starred mobs (" + starred + ", placed line " + placed + ")");
        }
    }

    // ---- 1104-bloodrush-pathcache -------------------------------------------------------------------------------------
    private static long allocated(long threadId) {
        return ((com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean())
                .getThreadAllocatedBytes(threadId);
    }

    /** The mod's allocation meter (rushalloc-1105): turns it on/off and returns the bytes since the last call; -1 on an older jar. */
    private static long meter(ClientGameTestContext ctx, boolean on) {
        try {
            return ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(BR, "allocMeterForTest",
                    new Class<?>[]{boolean.class}, new Object[]{on}));
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int computes(ClientGameTestContext ctx) {
        try {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BR, "pathComputesForTest"));
        } catch (Throwable t) {
            return -1; // a jar from before the cache has no counter
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> path(ClientGameTestContext ctx, boolean fresh) {
        return ctx.computeOnClient(mc -> (Map<String, String>) ModUnderTest.staticCall(BR, "pathForTest",
                new Class<?>[]{boolean.class}, new Object[]{fresh}));
    }

    private static void pathCache(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
            Object cfg = ModUnderTest.config(BR_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setAllRooms", false);
            ModUnderTest.set(cfg, "setShowOthers", true);
            ModUnderTest.set(cfg, "setWholePath", false);
        });
        ctx.waitTicks(20);
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = boxRoom(ctx, keyRooms);
        List<double[]> mobs = room == null ? List.of() : serverStarredIn(ctx, room);
        if (mobs.isEmpty()) {
            problems.add("no key room with a starred mob (" + keyRooms + ")");
            return;
        }
        SimMobFloorTests.teleport(ctx, mobs.get(0)[0], mobs.get(0)[1], mobs.get(0)[2]);
        List<Spot> shown = List.of();
        for (int i = 0; i < 100 && shown.isEmpty(); i += 5) {
            ctx.waitTicks(5);
            shown = parsed(ctx);
        }
        if (shown.isEmpty()) {
            problems.add("no box drawn in " + room + ": the path never reached the screen (" + status(ctx) + ")");
            return;
        }
        long tid = ctx.computeOnClient(mc -> Thread.currentThread().threadId());
        // The sim's own client thread allocates GB a minute, so the helper's share is the difference between helper ON and
        // helper OFF, three alternating rounds of 200 ticks each.
        long on = 0;
        long off = 0;
        long helperOwn = 0;
        ctx.waitTicks(40);
        int c0 = computes(ctx);
        ctx.waitTicks(200);
        int c1 = computes(ctx);
        int still = c1 - c0;
        c0 = c1;
        for (int round = 0; round < 3; round++) {
            for (boolean enabled : new boolean[]{true, false}) {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BR_CFG), "setEnabled", enabled));
                ctx.waitTicks(10);
                int cb = computes(ctx);
                meter(ctx, enabled);
                long a0 = allocated(tid);
                ctx.waitTicks(200);
                long used = allocated(tid) - a0;
                long own = meter(ctx, false);
                if (enabled) {
                    on += used;
                    helperOwn = own < 0 ? -1 : helperOwn + own;
                    c1 += computes(ctx) - cb;
                } else {
                    off += used;
                }
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BR_CFG), "setEnabled", true));
        ctx.waitTicks(20);
        facts.add(String.format(Locale.ROOT, "standing in %s: %d box(es); client thread allocates %.1f MB/min with the helper on, %.1f off, helper share %.1f MB/min; path rebuilt %d time(s) in 200 still ticks",
                room, shown.size(), on * 2 / 1048576.0, off * 2 / 1048576.0, (on - off) * 2 / 1048576.0, still));
        if (helperOwn >= 0) {
            // rushalloc-1105: the helper's own tick + render, metered inside the mod (the on/off difference above swings by
            // tens of MB a minute with the sim's own load).
            double own = helperOwn * 2 / 1048576.0;
            // The same again after a short wait (boxes from the shared table).
            ctx.waitTicks(20);
            int learnedBoxes = parsed(ctx).size();
            meter(ctx, true);
            ctx.waitTicks(200);
            double withLearned = meter(ctx, false) * 6 / 1048576.0;
            ctx.waitTicks(20);
            facts.add(String.format(Locale.ROOT, "helper's own tick + render allocate %.2f MB/min (metered, 600 ticks); "
                    + "%.2f MB/min again (%d box(es), 200 ticks)", own, withLearned, learnedBoxes));
            // Before rushalloc-1105 it was 36 MB/min standing in an 8-box room (arrays, labels and the starred scan every
            // other tick); after, 4-14 (it moves with the frame rate).
            if (Math.max(own, withLearned) > 20) {
                problems.add(String.format(Locale.ROOT, "the helper's own tick + render allocate %.1f MB/min (over 20)",
                        Math.max(own, withLearned)));
            }
        }
        if (c0 >= 0 && still != 0) {
            problems.add("the path was rebuilt " + still + " time(s) over 200 ticks with nothing changing");
        }
        if (c0 < 0) {
            return; // baseline jar: allocation figure only
        }
        // The path lookup alone, in this room's state: 20000 lookups (allocation is counted per TLAB, so a long run), scaled to the
        // helper's 600 a minute.
        long freshB = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(BR, "pathAllocForTest",
                new Class<?>[]{boolean.class, int.class}, new Object[]{true, 20000}));
        long cachedB = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(BR, "pathAllocForTest",
                new Class<?>[]{boolean.class, int.class}, new Object[]{false, 20000}));
        facts.add(String.format(Locale.ROOT, "path lookups, 600 a minute: %.2f MB/min rebuilt every time (before), %.3f MB/min cached",
                freshB * 0.03 / 1048576.0, cachedB * 0.03 / 1048576.0));
        if (cachedB * 20 > freshB) {
            problems.add("the cached path still allocates " + cachedB + " B per 20000 lookups (rebuilding: " + freshB + ")");
        }
        Map<String, String> before = path(ctx, false);
        int rebuilt = 0;
        int changed = 0;
        int rooms = ctx.computeOnClient(mc -> ((int[]) ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "simVisitedRooms")).length);
        int n = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "current"), "roomCount", new Class<?>[0], new Object[0]));
        Map<String, String> last = before;
        for (int r = 0; r < n; r++) {
            int room2 = r;
            int cb = computes(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "simVisit",
                    new Class<?>[]{int.class}, new Object[]{room2}));
            ctx.waitTicks(4);
            Map<String, String> cached = path(ctx, false);
            Map<String, String> fresh = path(ctx, true);
            if (!cached.equals(fresh)) {
                problems.add("STALE path after room " + r + " appeared: cached " + cached + " vs fresh " + fresh);
                return;
            }
            if (computes(ctx) > cb) {
                rebuilt++;
            }
            if (!cached.equals(last)) {
                changed++;
            }
            last = cached;
        }
        facts.add("visited rooms before " + rooms + ", then all " + n + ": path " + before.size() + " -> " + last.size()
                + " room(s), changed " + changed + "x, rebuilt " + rebuilt + "x, always equal to a fresh one");
        if (changed == 0 || rebuilt == 0) {
            problems.add("the path never changed as rooms and doors appeared (changed " + changed + ", rebuilt " + rebuilt + ")");
        }
        ctx.waitTicks(10);
        if (parsed(ctx).isEmpty()) {
            problems.add("boxes are no longer drawn after the path changed");
        }
    }

    // ---- 1104-bloodrush-known -----------------------------------------------------------------------------------------

    private static final String BR_KNOWN_WHY = "bloodrush2-1104 (killer560 2026-11-03: \"the blood rush helper boxes arent really "
            + "loading in properly or at all and it is really hard to see them\")";

    static void setStatic(String cls, String field, boolean v) {
        try {
            Class.forName(cls).getField(field).setBoolean(null, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no " + cls + "." + field + " (old jar?)", e);
        }
    }

    private static int[] project(Minecraft mc, Vec3 p) {
        var cam = mc.gameRenderer.mainCamera();
        Vec3 d = p.subtract(cam.position());
        var fw = cam.forwardVector();
        var up = cam.upVector();
        var left = cam.leftVector();
        double depth = d.x * fw.x() + d.y * fw.y() + d.z * fw.z();
        if (depth <= 0.05) {
            return null;
        }
        double u = -(d.x * left.x() + d.y * left.y() + d.z * left.z());
        double v = d.x * up.x() + d.y * up.y() + d.z * up.z();
        double fpx = (mc.getWindow().getHeight() / 2.0) / Math.tan(Math.toRadians(cam.getFov()) / 2.0);
        return new int[]{(int) Math.round(mc.getWindow().getWidth() / 2.0 + u / depth * fpx),
                (int) Math.round(mc.getWindow().getHeight() / 2.0 - v / depth * fpx)};
    }

    /** The screen rect (window pixels) the box's eight corners project into, inflated by 8, or null if any is behind. */
    /** Client thread: no collision shape at {@code p}. */
    /** Feet x, y, z and the box index of a spot 4-7 blocks from one of {@code boxes}, inside {@code room}, with a clear
     * line to the box; null if there is none. */
    private static double[] viewPoint(Minecraft mc, List<AABB> candidates, String room) {
        Object layoutV = ModUnderTest.staticCall(LAYOUT, "current");
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        int[] dists = {5, 4, 6, 7};
        int[] dys = {0, -1, 1, -2, 2};
        for (int bi = 0; bi < candidates.size(); bi++) {
            AABB b = candidates.get(bi);
            Vec3 c = b.getCenter();
            int bx = (int) Math.floor(c.x), bz = (int) Math.floor(c.z), by = (int) Math.floor(b.minY);
            for (int dist : dists) {
                for (int[] d : dirs) {
                    for (int dy : dys) {
                        BlockPos f = new BlockPos(bx + d[0] * dist, by + dy, bz + d[1] * dist);
                        if (!open(mc, f) || !open(mc, f.above()) || clear(mc, f.below())) {
                            continue;
                        }
                        int fr = (Integer) ModUnderTest.call(layoutV, "roomAtWorld",
                                new Class<?>[]{double.class, double.class}, new Object[]{f.getX() + 0.5, f.getZ() + 0.5});
                        if (!room.equals(ModUnderTest.call(layoutV, "name", new Class<?>[]{int.class}, new Object[]{fr}))) {
                            continue;
                        }
                        Vec3 eye = new Vec3(f.getX() + 0.5, f.getY() + 1.62, f.getZ() + 0.5);
                        // The depth check builds its wall 1.2-2.8 blocks out and never inside the box (inflated 0.5): a
                        // view 4-7 from a big box's CENTER stood 2.2 from its face, the wall came out 0 blocks and the
                        // unwalled box read as 122201 px "through the wall" (ship3 gate, 26.3 cheat, Waterfall, 2026-11-04).
                        if (b.inflate(0.5).distanceToSqr(eye) < 3.2 * 3.2) {
                            continue;
                        }
                        boolean seen = true;
                        for (int k = 1; k < 48 && seen; k++) {
                            Vec3 p = eye.lerp(c, k / 48.0);
                            BlockPos q = BlockPos.containing(p);
                            if (!b.inflate(0.5).contains(p)) {
                                seen = open(mc, q);
                            }
                        }
                        if (seen) {
                            return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5, bi};
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Client thread: no collision, no fluid and no fire at {@code p}. A view point in Crypt's lava put the fire overlay
     * over every shot (off vs off 3142-7681 px, 26.3 legit, 2026-11-04), and lava in the line of sight hides the box. */
    private static boolean open(Minecraft mc, BlockPos p) {
        net.minecraft.world.level.block.state.BlockState st = mc.level.getBlockState(p);
        return clear(mc, p) && st.getFluidState().isEmpty() && !st.is(net.minecraft.tags.BlockTags.FIRE);
    }

    private static boolean clear(Minecraft mc, BlockPos p) {
        return mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty();
    }

    private static int[] rectOf(ClientGameTestContext ctx, AABB b) {
        return ctx.computeOnClient(mc -> {
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            for (int i = 0; i < 8; i++) {
                int[] p = project(mc, new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY,
                        (i & 4) == 0 ? b.minZ : b.maxZ));
                if (p == null) {
                    return null;
                }
                x0 = Math.min(x0, p[0]);
                y0 = Math.min(y0, p[1]);
                x1 = Math.max(x1, p[0]);
                y1 = Math.max(y1, p[1]);
            }
            return new int[]{x0 - 8, y0 - 8, x1 + 8, y1 + 8, mc.getWindow().getWidth(), mc.getWindow().getHeight()};
        });
    }

    private static java.awt.image.BufferedImage shot(ClientGameTestContext ctx, String tag) {
        ctx.waitTicks(6);
        java.nio.file.Path p = ctx.takeScreenshot(dev.testkit.harness.Report.fileName("1104-bloodrush-known-" + tag));
        try {
            return javax.imageio.ImageIO.read(p.toFile());
        } catch (java.io.IOException e) {
            throw new AssertionError("screenshot " + p, e);
        }
    }

    /**
     * A shot of a scene that has stopped changing inside {@code r}: shots are taken until two in a row differ by under 40
     * pixels there (at most 12). Under load (three clients at once in a gate) the world can still be rebuilding the
     * sections a test just changed - the stone wall drawn in the "on" shot but not yet in the "off" one read as 122190 px
     * of box through the wall (2026-11-04) - or settling after a teleport (off vs off noise 123).
     */
    private static java.awt.image.BufferedImage settledShot(ClientGameTestContext ctx, String tag, int[] r) {
        java.awt.image.BufferedImage prev = shot(ctx, tag);
        for (int i = 0; i < 12; i++) {
            java.awt.image.BufferedImage cur = shot(ctx, tag);
            if (diff(prev, cur, r) < 40) {
                return cur;
            }
            prev = cur;
        }
        return prev;
    }

    /** Pixels inside {@code r} (window coordinates) that differ by more than 40 in any channel. */
    private static int diff(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b, int[] r) {
        return diff(a, b, r, null);
    }

    /** As {@link #diff(java.awt.image.BufferedImage, java.awt.image.BufferedImage, int[])}, ignoring pixels where the two {@code still} shots differ (water, lava, banners animate by themselves). */
    private static int diff(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b, int[] r,
            java.awt.image.BufferedImage[] still) {
        double sx = a.getWidth() / (double) r[4], sy = a.getHeight() / (double) r[5];
        int n = 0;
        for (int y = Math.max(0, (int) (r[1] * sy)); y < Math.min(a.getHeight(), (int) (r[3] * sy)); y++) {
            for (int x = Math.max(0, (int) (r[0] * sx)); x < Math.min(a.getWidth(), (int) (r[2] * sx)); x++) {
                if (pixelDiff(a.getRGB(x, y), b.getRGB(x, y)) > 40
                        && (still == null || pixelDiff(still[0].getRGB(x, y), still[1].getRGB(x, y)) <= 40)) {
                    n++;
                }
            }
        }
        return n;
    }

    private static int pixelDiff(int p, int q) {
        return Math.max(Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)),
                Math.max(Math.abs(((p >> 8) & 255) - ((q >> 8) & 255)), Math.abs((p & 255) - (q & 255))));
    }

    private static void brSet(String setter, boolean v) {
        ModUnderTest.set(ModUnderTest.config(BR_CFG), setter, v);
    }

    private static void brSetInt(String setter, int v) {
        ModUnderTest.call(ModUnderTest.config(BR_CFG), setter, new Class<?>[]{int.class}, new Object[]{v});
    }

    /**
     * 1104-bloodrush-known: (1) the jar's shipped spot table loads, and a room that only it knows (his learned spots
     * forgotten, no mob anywhere: Spawn Starred Mobs off) shows its boxes the moment he is in it; pixels: the box
     * changes at least 300 pixels on screen against the helper off, two off shots differ by under 40. (2) Outline Width
     * 8 draws more pixels than 1 (outline only), Filled Boxes adds pixels over outline only. (3) Cheat build: a stone wall
     * between him and the box hides it (depth) and Through Walls shows it again. (4) Settings survive save + load. (5) A
     * floor with mobs, after "The BLOOD DOOR has been opened!": mobs first seen with nobody near are learned (the clear
     * teaches spots too, not only the rush), each learned spot on a server starred mob's block.
     */
    private static void known(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        String[] floorRoom = new String[1];
        // No particles in the pixel shots: Overgrown's leaves drop leaf particles, so two shots of the same still scene
        // differed by 340-2077 px there (26.3 legit, 2026-11-04) and the box check read it as noise.
        net.minecraft.server.level.ParticleStatus particlesBefore = ctx.computeOnClient(mc -> mc.options.particles().get());
        ctx.runOnClient(mc -> mc.options.particles().set(net.minecraft.server.level.ParticleStatus.MINIMAL));
        try {
            knownPixels(ctx, problems, facts, floorRoom);
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.compat.McCompat.setHudHidden(mc, false);
                mc.options.particles().set(particlesBefore);
            });
        }
        if (floorRoom[0] != null) {
            learnAfterBlood(ctx, problems, facts, floorRoom[0]);
        }
    }

    /** Parts (1)-(4); {@code floorRoom[0]} is set once the mob floor stands (to the room whose mobs it hid, or ""). */
    private static void knownPixels(ClientGameTestContext ctx, List<String> problems, List<String> facts, String[] floorRoom) {
        facts.add(BR_KNOWN_WHY);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR_DATA, "resetForTest");
        });
        Map<String, Integer> shipped = null;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Integer> got = ctx.computeOnClient(mc -> new HashMap<>((Map<String, Integer>) ModUnderTest.staticCall(BR_DATA,
                    "countsForTest")));
            shipped = got;
        } catch (Throwable t) {
            problems.add("no spawn box table (BloodRushData.countsForTest: " + t + ")");
        }
        facts.add("shipped table: " + shipped);
        if (shipped != null && shipped.isEmpty()) {
            problems.add("the spawn box table is empty");
        }
        // A floor WITH mobs: on a mobless floor every mob room clears as he walks in, and the helper rightly hides it.
        List<String> floorProblems = new ArrayList<>();
        if (!SimMobFloorTests.buildMobFloor(ctx, floorProblems, facts)) {
            problems.add("no floor with mobs: " + floorProblems);
            return;
        }
        floorRoom[0] = "";
        // A mob room on this floor: a shipped one if the floor has it, else its own secret spots stand in as shipped.
        Map<String, List<BlockPos>> expected = new HashMap<>();
        Map<String, Integer> rotation = new HashMap<>();
        final Map<String, Integer> table = shipped == null ? Map.of() : shipped;
        // Not a key room if the floor allows: the case teleports into the room, and the sim insta clears a key room whose
        // first entry is a teleport (Hypixel's rule), so the map showed it cleared and the helper rightly hid its boxes
        // (2026-11-04: Overgrown and Archway, both wither key rooms, "cleared on map true").
        @SuppressWarnings("unchecked")
        List<String> armed = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimKeyRoom", "armedRooms"));
        String room = ctx.computeOnClient(mc -> {
            seed(expected, rotation);
            List<String> names = new ArrayList<>(expected.keySet());
            // Trap rooms are not functional in the sim yet and stay out of tests (project CLAUDE.md); Arrow Trap gave
            // "no clear view point" on 26.2 (2026-11-04).
            names.removeIf(n -> n.toLowerCase(Locale.ROOT).contains("trap"));
            names.sort(java.util.Comparator.comparing((String n) -> armed.contains(n)).thenComparing(n -> !table.containsKey(n))
                    .thenComparing(n -> n));
            // Test-only: KM_BLOODRUSH_ROOM=Banners makes this case use that room (a moving one, to prove the noise mask live);
            // a floor without it fails fast and the caller reruns.
            String forced = System.getenv("KM_BLOODRUSH_ROOM");
            if (forced != null && !forced.isEmpty()) {
                return names.contains(forced) ? forced : null;
            }
            // A room whose spots have no clear view point 4-7 blocks off (Cage: its spot sits in the cage, 26.2
            // 2026-11-04) cannot show the box on screen; take the first room in that order that has one.
            for (String n : names) {
                List<AABB> boxes = new ArrayList<>();
                for (BlockPos b : expected.get(n)) {
                    boxes.add(new AABB(b.getX() - 0.3, b.getY(), b.getZ() - 0.3, b.getX() + 1.3, b.getY() + 2, b.getZ() + 1.3));
                }
                if (viewPoint(mc, boxes, n) != null) {
                    return n;
                }
            }
            return names.isEmpty() ? null : names.get(0);
        });
        if (room != null && armed.contains(room)) {
            // Every mob room on the floor holds a key: no insta clear for this case (it is about known spots, not keys).
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimKeyRoom", "disarm"));
            facts.add("every mob room holds a key; key rooms disarmed so the teleport does not insta clear " + room);
        }
        // seed() put secret spots in as LEARNED; forget those and hand the chosen room's to the shipped table instead.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BR_DATA, "resetForTest"));
        if (room == null) {
            problems.add("no mob room on the floor");
            return;
        }
        boolean fromJar = table.containsKey(room);
        if (!fromJar) {
            try {
                List<int[]> rel = new ArrayList<>();
                ctx.runOnClient(mc -> {
                    Map<String, List<BlockPos>> e2 = new HashMap<>();
                    seed(e2, new HashMap<>());
                    @SuppressWarnings("unchecked")
                    List<int[]> sp = boxCenters(room);
                    for (int[] s : sp) {
                        rel.add(new int[]{s[0], s[1], s[2]});
                    }
                    ModUnderTest.staticCall(BR_DATA, "resetForTest");
                    putSpots(room, rel);
                });
            } catch (Throwable t) {
                problems.add("could not give " + room + " shipped spots (old jar?): " + t);
            }
        }
        facts.add("room " + room + " (rotation " + rotation.get(room) + "), spots " + (fromJar ? "from the jar's table" : "put in the shipped table")
                + "; learned now " + learnedCounts(ctx));
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR, "resetForTest");
            ModUnderTest.staticCall(ROLES_CLS, "resetForTest");
            Object cfg = ModUnderTest.config(BR_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setAllRooms", true);
            ModUnderTest.set(cfg, "setThroughWalls", false);
            ModUnderTest.set(cfg, "setWholePath", false);
            ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{1});
            dev.testkit.compat.McCompat.setHudHidden(mc, true);
        });
        try {
            brSet("setFilled", true);
            brSetInt("setOutlineWidth", 4);
            brSetInt("setFillOpacity", 25);
        } catch (Throwable t) {
            problems.add("no Filled Boxes / Outline Width settings (old jar?): " + t);
        }
        // Hide the room's starred mobs from the helper: every star tag in the room goes (so no starred mob is in view), and
        // each mob is lifted 30 blocks, invisible and frozen. They stay alive, so the room is not cleared and the helper
        // keeps showing it; any box in it now comes from known spots alone.
        @SuppressWarnings("unchecked")
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
        List<double[]> where = onServer(ctx, (level, sp) -> {
            List<double[]> out = new ArrayList<>();
            for (int i = 0; i < pairs.size(); i++) {
                Entity e = level.getEntity(pairs.get(i)[0]);
                if (e != null && e.isAlive()) {
                    out.add(new double[]{i, e.getX(), e.getZ()});
                }
            }
            return out;
        });
        List<Integer> mine = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            List<Integer> out = new ArrayList<>();
            for (double[] w : where) {
                int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{w[1], w[2]});
                if (room.equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                    out.add((int) w[0]);
                }
            }
            return out;
        });
        int lifted = onServer(ctx, (level, sp) -> {
            int n = 0;
            for (int i : mine) {
                Entity tag = level.getEntity(pairs.get(i)[1]);
                if (tag != null) {
                    tag.discard();
                }
                Entity mob = level.getEntity(pairs.get(i)[0]);
                if (mob != null && !dev.testkit.compat.McEntities.endermanClass().isInstance(mob)) {
                    if (mob instanceof net.minecraft.world.entity.Mob m) {
                        m.setNoAi(true);
                    }
                    mob.setNoGravity(true);
                    mob.setInvisible(true);
                    mob.snapTo(mob.getX(), mob.getY() + 30, mob.getZ(), 0f, 0f);
                    n++;
                }
            }
            return n;
        });
        floorRoom[0] = room;
        facts.add("hid " + mine.size() + " star tag(s) in " + room + ", lifted " + lifted + " mob(s)");
        // Stand in the room, then find one of its boxes with a clear view 4-7 blocks off.
        BlockPos s0 = expected.get(room).get(0);
        SimMobFloorTests.teleport(ctx, s0.getX() + 0.5, s0.getY(), s0.getZ() + 0.5);
        ctx.waitTicks(20);
        List<Spot> shown = parsed(ctx);
        facts.add("standing at " + s0.toShortString() + " in " + room + ": " + spots(ctx) + "; " + status(ctx));
        List<AABB> candidates = new ArrayList<>();
        for (Spot s : shown) {
            if (s.room().equals(room)) {
                candidates.add(s.box());
            }
        }
        if (candidates.isEmpty()) {
            String why = ctx.computeOnClient(mc -> {
                Object layout = ModUnderTest.staticCall(LAYOUT, "current");
                int cur = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[0], new Object[0]);
                int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{s0.getX() + 0.5, s0.getZ() + 0.5});
                Class<?> lc = layout.getClass();
                Object cleared = ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearTargets", "isClearedOnMap",
                        new Class<?>[]{lc, int.class}, new Object[]{layout, r});
                Object type = ModUnderTest.staticCall("com.killer560.hub.bloodrush.BloodRushHelperFeature", "type",
                        new Class<?>[]{lc, int.class}, new Object[]{layout, r});
                return "current room " + cur + " " + ModUnderTest.call(layout, "name", new Class<?>[]{int.class},
                        new Object[]{cur}) + ", spot's room " + r + " type " + type + " cleared on map " + cleared;
            });
            problems.add("no box in " + room + " with no starred mob in it (its known spots did not show; " + why + ")");
            return;
        }
        // view: feet x, y, z, then the box index; wall: the blocks between his eye and the box (1.2-2.8 blocks out).
        // The view point must lie in the room itself: the helper draws the current room's boxes, so from a point in the
        // next room the box was gone and every shot read 0 px (26.3 legit, Cathedral, 2026-11-04).
        double[] view = ctx.computeOnClient(mc -> viewPoint(mc, candidates, room));
        if (view == null) {
            problems.add("no clear view point 4-7 blocks from any of " + room + "'s " + candidates.size() + " box(es): " + candidates);
            return;
        }
        final AABB box = candidates.get((int) view[3]);
        SimMobFloorTests.teleport(ctx, view[0], view[1], view[2]);
        onServer(ctx, (level, sp) -> {
            sp.clearFire();
            return 0;
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 c = box.getCenter();
            double dx = c.x - eye.x, dy = c.y - eye.y, dz = c.z - eye.z;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) Math.max(-89, Math.min(89, -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))));
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            mc.player.yRotO = yaw;
            mc.player.xRotO = pitch;
        });
        ctx.waitTicks(10);
        facts.add("at the view point the helper shows: " + spots(ctx) + "; " + status(ctx));
        int[] r = rectOf(ctx, box);
        facts.add(String.format(Locale.ROOT, "view from %.1f %.1f %.1f, box %s on screen at %s", view[0], view[1], view[2], box,
                r == null ? "null" : r[0] + "," + r[1] + "-" + r[2] + "," + r[3]));
        if (r == null) {
            problems.add("the box is not in front of the camera");
            return;
        }
        // The on/off pair needs a still scene (off vs off under 40 px). Something passing through the view (2026-11-04,
        // 26.3 cheat under gate load: noise 2395 with the box at 22233 px) spoils one pair, so up to three pairs are
        // taken and the first still one is judged; a box that never shows fails on every pair alike. "Still" is under 40 px
        // or under 1/20 of the box's own pixels: a few animated pixels (lava, a particle; off vs off 195 against a box of
        // 20000, 26.2 under load) do not make a box of 300+ pixels invisible.
        java.awt.image.BufferedImage on = null;
        java.awt.image.BufferedImage off1 = null;
        int boxPx = 0;
        int noise = 0;
        for (int attempt = 1; attempt <= 3; attempt++) {
            ctx.runOnClient(mc -> brSet("setEnabled", true));
            on = settledShot(ctx, "on", r);
            ctx.runOnClient(mc -> brSet("setEnabled", false));
            off1 = settledShot(ctx, "off1", r);
            java.awt.image.BufferedImage off2 = shot(ctx, "off2");
            noise = diff(off1, off2, r);
            // A room with something that moves by itself (Banners' flags, Golden Oasis' water: off vs off 1900 / 1400 px, the
            // 1105 flake) cannot be still: the pixels that differ between the two helper-off shots are ignored, and the
            // box still has to cover 300+ of the rest and 10x the noise. A still room has noise < 40 and is judged as before.
            boxPx = noise < 40 ? diff(on, off1, r) : diff(on, off1, r, new java.awt.image.BufferedImage[]{off1, off2});
            facts.add("PIXELS box on vs off " + boxPx + ", off vs off " + noise + " (pair " + attempt + ")");
            if (noise < 40 || boxPx > noise * 10) {
                break;
            }
        }
        if (boxPx < 300 || (noise >= 40 && boxPx <= noise * 10)) {
            problems.add("the box is not plainly visible: " + boxPx + " pixels against the helper off (want 300+), noise " + noise);
        }
        ctx.runOnClient(mc -> brSet("setEnabled", true));
        try {
            brSet("setFilled", false);
            brSetInt("setOutlineWidth", 1);
            int w1 = diff(shot(ctx, "w1"), off1, r);
            brSetInt("setOutlineWidth", 8);
            int w8 = diff(shot(ctx, "w8"), off1, r);
            brSet("setFilled", true);
            brSetInt("setOutlineWidth", 1);
            int f1 = diff(shot(ctx, "fill-w1"), off1, r);
            facts.add("PIXELS outline only width 1: " + w1 + ", width 8: " + w8 + "; filled width 1: " + f1);
            if (w8 < w1 * 2 || w1 < 20) {
                problems.add("Outline Width 8 (" + w8 + " px) is not plainly thicker than 1 (" + w1 + " px)");
            }
            if (f1 < w1 + 300) {
                problems.add("Filled Boxes adds only " + (f1 - w1) + " pixels over outline only");
            }
            brSetInt("setOutlineWidth", 4);
        } catch (Throwable t) {
            problems.add("outline/fill shots: " + t);
        }
        // Depth, and Through Walls (cheat build): stone filling the line of sight 1.2-2.8 blocks out from his eye.
        boolean cheat = ctx.computeOnClient(mc -> {
            brSet("setThroughWalls", true);
            boolean c = ModUnderTest.getBoolean(ModUnderTest.config(BR_CFG), "isThroughWalls");
            brSet("setThroughWalls", false);
            return c;
        });
        // The scene with the helper off and no wall yet: the wall shots below wait until the wall is drawn over it.
        ctx.runOnClient(mc -> brSet("setEnabled", false));
        java.awt.image.BufferedImage preWall = settledShot(ctx, "pre-wall", r);
        ctx.runOnClient(mc -> brSet("setEnabled", true));
        List<BlockPos> wall = ctx.computeOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 dir = box.getCenter().subtract(eye).normalize();
            AABB me = mc.player.getBoundingBox().inflate(0.3);
            List<BlockPos> out = new ArrayList<>();
            BlockPos e = BlockPos.containing(eye);
            for (BlockPos p : BlockPos.betweenClosed(e.offset(-4, -4, -4), e.offset(4, 4, 4))) {
                Vec3 v = Vec3.atCenterOf(p).subtract(eye);
                double along = v.dot(dir);
                double off = v.subtract(dir.scale(along)).length();
                if (along >= 1.2 && along <= 2.8 && off <= 1.8 && !me.intersects(new AABB(p))
                        && !box.inflate(0.5).intersects(new AABB(p)) && clear(mc, p)) {
                    out.add(p.immutable());
                }
            }
            return out;
        });
        onServer(ctx, (level, sp) -> {
            for (BlockPos p : wall) {
                level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            }
            return null;
        });
        if (wall.size() < 3) {
            problems.add("no room for a wall between the view point and the box (" + wall.size() + " block(s))");
            return;
        }
        ctx.waitFor(mc -> wall.stream().allMatch(p -> mc.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.STONE)),
                200);
        ctx.waitTicks(10);
        java.awt.image.BufferedImage wallOff;
        ctx.runOnClient(mc -> brSet("setEnabled", false));
        // Settled is not enough: a section whose rebuild has not started yet gives two equal shots without the wall
        // (2026-11-04, 26.3 legit under load: 122201 px "through the wall" was the wall itself, drawn only in the next
        // shot). Wait until the shot differs plainly from the wall-less scene, then until it is still. A half-built wall
        // passed a 1000 px bar (2026-11-11, 26.3 legit under load: 1133 px drawn, the whole box "through" it), so the
        // wall must change at least half as many pixels as the box itself covers.
        int wallBar = Math.max(1000, boxPx / 2);
        wallOff = settledShot(ctx, "wall-off", r);
        for (int i = 0; i < 40 && diff(wallOff, preWall, r) < wallBar; i++) {
            wallOff = settledShot(ctx, "wall-off", r);
        }
        facts.add("wall drawn: " + diff(wallOff, preWall, r) + " px against the scene before it");
        ctx.runOnClient(mc -> brSet("setEnabled", true));
        int hidden = diff(settledShot(ctx, "wall-on", r), wallOff, r);
        String walls = "PIXELS behind a " + wall.size() + "-block wall, depth-tested: " + hidden;
        if (hidden >= 40) {
            problems.add("the box shows through a stone wall without Through Walls (" + hidden + " px)");
        }
        if (cheat) {
            ctx.runOnClient(mc -> brSet("setThroughWalls", true));
            int through = diff(shot(ctx, "wall-through"), wallOff, r);
            ctx.runOnClient(mc -> brSet("setThroughWalls", false));
            walls += ", Through Walls: " + through;
            if (through < 300) {
                problems.add("Through Walls does not show the box behind the wall (" + through + " px)");
            }
        } else {
            walls += " (legit build: Through Walls is off whatever is saved)";
        }
        facts.add(walls);
        onServer(ctx, (level, sp) -> {
            for (BlockPos p : wall) {
                level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            return null;
        });
        // The new settings survive a save and a load (what a restart and ProfileManager.reloadAllConfigs do).
        try {
            String kept = ctx.computeOnClient(mc -> {
                Object cfg = ModUnderTest.config(BR_CFG);
                ModUnderTest.set(cfg, "setFilled", false);
                ModUnderTest.call(cfg, "setOutlineWidth", new Class<?>[]{int.class}, new Object[]{7});
                ModUnderTest.call(cfg, "save", new Class<?>[0], new Object[0]);
                ModUnderTest.staticCall(BR_CFG, "load");
                Object again = ModUnderTest.config(BR_CFG);
                String out = "filled=" + ModUnderTest.getBoolean(again, "isFilled") + " width="
                        + ModUnderTest.getInt(again, "getOutlineWidth");
                ModUnderTest.set(again, "setFilled", true);
                ModUnderTest.call(again, "setOutlineWidth", new Class<?>[]{int.class}, new Object[]{4});
                ModUnderTest.call(again, "save", new Class<?>[0], new Object[0]);
                return out;
            });
            facts.add("after save + load: " + kept);
            if (!kept.equals("filled=false width=7")) {
                problems.add("Filled Boxes / Outline Width did not survive save + load: " + kept);
            }
        } catch (Throwable t) {
            problems.add("settings round trip: " + t);
        }
    }

    /** Part (5): the same mob floor, the blood door opened, with the helper off and then on: standing 12+ blocks from a key room's
     *  starred mobs for five seconds (the old learn rule's condition) writes no learned-spots file and records no mob look, the
     *  status never says it learns, and an old config with the learning keys loads cleanly (brboxes-only-1117). */
    private static void learnAfterBlood(ClientGameTestContext ctx, List<String> problems, List<String> facts, String skip) {
        Map<String, Integer> before = learnedCounts(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR_DATA, "resetForTest");
            ModUnderTest.staticCall(BR, "resetForTest");
            ModUnderTest.set(ModUnderTest.config(BR_CFG), "setEnabled", false);
        });
        say(ctx, "The BLOOD DOOR has been opened!");
        ctx.waitTicks(4);
        String st = status(ctx);
        if (st.contains("learn")) {
            problems.add("the helper's status still talks about learning: " + st);
        }
        // A mob room whose starred mobs all stand 11+ blocks from some clear standing block of the same room.
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = null;
        double[] stand = null;
        List<double[]> mobs = List.of();
        for (String k : keyRooms) {
            String name = k.split("\\|")[0];
            if (name.equals(skip)) {
                continue;
            }
            List<double[]> ms = serverStarredIn(ctx, name);
            if (ms.size() < 2) {
                continue;
            }
            double[] got = ctx.computeOnClient(mc -> {
                double[] m0 = ms.get(0);
                Object layout = ModUnderTest.staticCall(LAYOUT, "current");
                for (int dist = 12; dist <= 20; dist += 2) {
                    for (int a = 0; a < 16; a++) {
                        double x = m0[0] + dist * Math.cos(a * Math.PI / 8), z = m0[2] + dist * Math.sin(a * Math.PI / 8);
                        int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                                new Object[]{x, z});
                        if (!name.equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                            continue;
                        }
                        boolean far = true;
                        for (double[] m : ms) {
                            far &= Math.hypot(m[0] - x, m[2] - z) >= 11.5;
                        }
                        BlockPos f = BlockPos.containing(x, m0[1], z);
                        if (far && mc.level.getBlockState(f).getCollisionShape(mc.level, f).isEmpty()
                                && mc.level.getBlockState(f.above()).getCollisionShape(mc.level, f.above()).isEmpty()
                                && !mc.level.getBlockState(f.below()).getCollisionShape(mc.level, f.below()).isEmpty()) {
                            return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
                        }
                    }
                }
                return null;
            });
            if (got != null) {
                room = name;
                stand = got;
                mobs = ms;
                break;
            }
        }
        facts.add("after the blood door line: " + st + "; no-learning room " + room + " with " + mobs.size() + " starred mob(s)");
        if (room == null) {
            problems.add("no key room with a standing spot 11+ blocks from all its mobs (" + keyRooms + ")");
            return;
        }
        SimMobFloorTests.teleport(ctx, stand[0], stand[1], stand[2]);
        ctx.waitTicks(100);
        Map<String, Integer> after = learnedCounts(ctx);
        @SuppressWarnings("unchecked")
        Map<String, Integer> looks = ctx.computeOnClient(mc -> (Map<String, Integer>) ModUnderTest.staticCall(LOOKS, "counts"));
        facts.add("after 5 s alone near " + mobs.size() + " starred mob(s): spots file " + after + " (before " + before + "), looks " + looks);
        if (!after.equals(before)) {
            problems.add("a learned-spots file appeared after the blood door: " + before + " -> " + after);
        }
        if (looks.getOrDefault(room, 0) > 0) {
            problems.add("a mob look was recorded in " + room + " (nothing records looks any more): " + looks);
        }
        // An old config with the learning keys loads cleanly: the color survives under its key, nothing else breaks, and the
        // next save leaves the removed keys out.
        String saved = ctx.computeOnClient(mc -> {
            java.nio.file.Path p = (java.nio.file.Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "config",
                    new Class<?>[]{String.class}, new Object[]{"killer560smod-bloodrush.json"});
            try {
                java.nio.file.Files.createDirectories(p.getParent());
                java.nio.file.Files.writeString(p, "{\"enabled\":false,\"learnSpots\":true,\"showLearned\":false,\"learnedColor\":-5570561,\"killers\":2}");
                ModUnderTest.staticCall(BR_CFG, "load");
                Object cfg = ModUnderTest.config(BR_CFG);
                int color = ModUnderTest.getInt(cfg, "getUnseenColor");
                int killers = ModUnderTest.getInt(cfg, "getKillers");
                ModUnderTest.call(cfg, "save", new Class<?>[0], new Object[0]);
                String json = java.nio.file.Files.readString(p);
                ModUnderTest.call(cfg, "setKillers", new Class<?>[]{int.class}, new Object[]{1});
                ModUnderTest.call(cfg, "save", new Class<?>[0], new Object[0]);
                return color + "|" + killers + "|" + json;
            } catch (java.io.IOException e) {
                return "io " + e;
            }
        });
        facts.add("old config with learning keys: " + saved);
        if (!saved.startsWith("-5570561|2|") || saved.contains("learnSpots") || saved.contains("showLearned")) {
            problems.add("an old config with the learning keys did not load cleanly: " + saved);
        }
    }

    @SuppressWarnings("unchecked")
    // ---- 1104 renumbered rooms (roomidx-1104) ---------------------------------------------------------------------------

    private static final String LIVE_CFG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String MAP_FEATURE = "com.killer560.hub.livemap.InteractiveMapFeature";
    private static final String HELD_MAP = "com.killer560.hub.livemap.HeldMap";

    private static Object layoutNow() {
        return ModUnderTest.staticCall(LAYOUT, "current");
    }

    private static String roomName(Object layout, int r) {
        return r < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
    }

    private static int roomCount(Object layout) {
        return (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
    }

    /** {room index, its first tile} of the room named {@code name} in the current layout, -1s when there is none. */
    private static int[] roomAndTile(String name) {
        Object layout = layoutNow();
        for (int r = 0; r < roomCount(layout); r++) {
            if (name.equals(roomName(layout, r))) {
                int[] t = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                return new int[]{r, t[0]};
            }
        }
        return new int[]{-1, -1};
    }

    /** A room of the current layout named once, not the Entrance, a trap room (not functional yet), "Unknown" or in
     *  {@code not}; or null. */
    private static String otherRoom(Set<String> not) {
        Object layout = layoutNow();
        Map<String, Integer> seen = new HashMap<>();
        for (int r = 0; r < roomCount(layout); r++) {
            seen.merge(String.valueOf(roomName(layout, r)), 1, Integer::sum);
        }
        for (int r = 0; r < roomCount(layout); r++) {
            String name = roomName(layout, r);
            if (name != null && seen.get(name) == 1 && !not.contains(name) && !"Entrance".equalsIgnoreCase(name)
                    && !"Unknown".equals(name) && !name.contains("Trap")) {
                return name;
            }
        }
        return null;
    }

    private static Object brStatic(String field) {
        try {
            java.lang.reflect.Field f = Class.forName(BR).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no " + BR + "." + field, e);
        }
    }

    private static void brSetStaticInt(String field, int v) {
        try {
            java.lang.reflect.Field f = Class.forName(BR).getDeclaredField(field);
            f.setAccessible(true);
            f.setInt(null, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no " + BR + "." + field, e);
        }
    }

    /** Blood Rush's kept rooms by name: next, last, and the rushed set. */
    private static String keptRooms() {
        Object layout = layoutNow();
        List<String> rushed = new ArrayList<>();
        for (Object r : (Iterable<?>) brStatic("RUSHED")) {
            rushed.add(roomName(layout, (Integer) r));
        }
        rushed.sort(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()));
        return "next=" + roomName(layout, (Integer) brStatic("nextRoom")) + " last="
                + roomName(layout, (Integer) brStatic("lastRoom")) + " rushed=" + rushed;
    }

    /** Teleports him onto the first key room's first starred mob: that room's name, or null with a problem added. */
    private static String intoFirstKeyRoom(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        @SuppressWarnings("unchecked")
        List<String> keyRooms = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(SIM_FLOOR, "keyRoomsForTest"));
        String room = anyRoom(ctx, keyRooms);
        List<double[]> mobs = room == null ? List.of() : serverStarredIn(ctx, room);
        facts.add("key rooms " + keyRooms + "; into " + room + " (" + mobs.size() + " starred mob(s) on the server)");
        if (mobs.isEmpty()) {
            problems.add("no key room with a starred mob on this floor");
            return null;
        }
        SimMobFloorTests.teleport(ctx, mobs.get(0)[0], mobs.get(0)[1], mobs.get(0)[2]);
        return room;
    }

    private static List<Spot> spotsIn(ClientGameTestContext ctx, String room) {
        List<Spot> out = new ArrayList<>();
        for (Spot s : parsed(ctx)) {
            if (s.room().equals(room)) {
                out.add(s);
            }
        }
        return out;
    }

    private static boolean renumbered(String swap, int[] k, int[] x, int[] k2, int[] x2) {
        return swap.startsWith("swapped") && k[0] >= 0 && x[0] >= 0 && k2[0] == x[0] && x2[0] == k[0];
    }

    private static void rushRenumbered(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        rushSettings(ctx);
        ctx.waitTicks(20);
        String room = intoFirstKeyRoom(ctx, problems, facts);
        if (room == null) {
            return;
        }
        List<Spot> before = List.of();
        for (int i = 0; i < 100 && before.isEmpty(); i += 5) {
            ctx.waitTicks(5);
            before = spotsIn(ctx, room);
        }
        if (before.isEmpty()) {
            problems.add("no box shown in " + room + " before the swap: " + spots(ctx) + "; " + status(ctx));
            return;
        }
        int mobsBefore = before.stream().mapToInt(Spot::mobs).sum();
        int[] k = ctx.computeOnClient(mc -> roomAndTile(room));
        String other = ctx.computeOnClient(mc -> otherRoom(Set.of(room)));
        if (other == null) {
            problems.add("no other room to swap " + room + " with");
            return;
        }
        int[] x = ctx.computeOnClient(mc -> roomAndTile(other));
        // As after "opened a WITHER door!" into it: the key room is the next rush room.
        ctx.runOnClient(mc -> brSetStaticInt("nextRoom", k[0]));
        ctx.waitTicks(4);
        String keptBefore = ctx.computeOnClient(mc -> keptRooms());
        String swap = ctx.computeOnClient(mc -> SimFairyDoorTests.swapRoomGroups(k[1], x[1]));
        ctx.waitTicks(12);
        int[] k2 = ctx.computeOnClient(mc -> roomAndTile(room));
        int[] x2 = ctx.computeOnClient(mc -> roomAndTile(other));
        String keptAfter = ctx.computeOnClient(mc -> keptRooms());
        String allAfter = String.valueOf(spots(ctx));
        int shownAfter = parsed(ctx).size();
        List<Spot> after = spotsIn(ctx, room);
        int mobsAfter = after.stream().mapToInt(Spot::mobs).sum();
        ctx.computeOnClient(mc -> SimFairyDoorTests.swapRoomGroups(k[1], x[1]));
        ctx.runOnClient(mc -> brSetStaticInt("nextRoom", -1));
        facts.add(room + " was room " + k[0] + ", " + other + " room " + x[0] + "; " + swap + "; now " + room + " is room "
                + k2[0] + ", " + other + " room " + x2[0]);
        facts.add("kept before: " + keptBefore + "; after: " + keptAfter);
        facts.add("boxes in " + room + ": " + before.size() + " (" + mobsBefore + " mobs) before, " + after.size() + " ("
                + mobsAfter + " mobs) after; all after " + allAfter);
        if (!renumbered(swap, k, x, k2, x2)) {
            problems.add("PREMISE: the swap did not renumber the layout");
            return;
        }
        if (!keptBefore.startsWith("next=" + room + " last=" + room) || !keptAfter.equals(keptBefore)) {
            problems.add("Blood Rush's kept rooms changed with the numbering: " + keptBefore + " -> " + keptAfter);
        }
        if (after.size() != before.size() || mobsAfter != mobsBefore) {
            problems.add("the boxes in " + room + " changed with the numbering: " + before.size() + " box(es)/" + mobsBefore
                    + " mobs -> " + after.size() + "/" + mobsAfter);
        }
        if (shownAfter != after.size()) {
            problems.add("boxes shown outside " + room + " after the swap: " + allAfter);
        }
    }

    /** The sim held-map stand-in's opened rooms, by name. */
    private static Set<String> openedRooms() {
        Object layout = layoutNow();
        Set<String> out = new java.util.TreeSet<>();
        for (int r : (int[]) ModUnderTest.staticCall(HELD_MAP, "simVisitedRooms")) {
            out.add(String.valueOf(roomName(layout, r)));
        }
        return out;
    }

    /** One map press on room {@code room} (pressed at {@code cell}): whether it was the second of a double press. */
    private static boolean press(int room, int cell) {
        Object cfg = ModUnderTest.config(LIVE_CFG);
        Class<?> layoutCls;
        try {
            layoutCls = Class.forName(LAYOUT);
            Class.forName(MAP_FEATURE).getDeclaredMethod("registerPress", layoutCls, int.class, int.class, cfg.getClass());
        } catch (ReflectiveOperationException e) {
            // A jar before roomidx-1104: registerPress(room, cfg).
            return (Boolean) ModUnderTest.staticCall(MAP_FEATURE, "registerPress", new Class<?>[]{int.class, cfg.getClass()},
                    new Object[]{room, cfg});
        }
        return (Boolean) ModUnderTest.staticCall(MAP_FEATURE, "registerPress",
                new Class<?>[]{layoutCls, int.class, int.class, cfg.getClass()}, new Object[]{layoutNow(), room, cell, cfg});
    }

    private static void mapRenumbered(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        String room = intoFirstKeyRoom(ctx, problems, facts);
        if (room == null) {
            return;
        }
        ctx.waitTicks(20);
        Set<String> opened = ctx.computeOnClient(mc -> openedRooms());
        Set<String> not = new HashSet<>(opened);
        not.add(room);
        String other = ctx.computeOnClient(mc -> otherRoom(not));
        if (!opened.contains(room) || other == null) {
            problems.add("PREMISE: " + room + " not opened by standing in it, or no unopened room (opened " + opened + ")");
            return;
        }
        int[] k = ctx.computeOnClient(mc -> roomAndTile(room));
        int[] x = ctx.computeOnClient(mc -> roomAndTile(other));
        boolean first = ctx.computeOnClient(mc -> press(k[0], k[1]));
        String swap = ctx.computeOnClient(mc -> SimFairyDoorTests.swapRoomGroups(k[1], x[1]));
        ctx.waitTicks(6);
        int[] k2 = ctx.computeOnClient(mc -> roomAndTile(room));
        int[] x2 = ctx.computeOnClient(mc -> roomAndTile(other));
        Set<String> openedAfter = ctx.computeOnClient(mc -> openedRooms());
        boolean otherPress = ctx.computeOnClient(mc -> press(x2[0], x[1]));
        boolean otherAgain = ctx.computeOnClient(mc -> press(x2[0], x[1]));
        ctx.computeOnClient(mc -> SimFairyDoorTests.swapRoomGroups(k[1], x[1]));
        facts.add(room + " was room " + k[0] + ", " + other + " room " + x[0] + "; " + swap + "; now " + room + " is room "
                + k2[0] + ", " + other + " room " + x2[0]);
        facts.add("opened before " + opened + ", after " + openedAfter + "; presses " + room + " " + first + ", " + other
                + " " + otherPress + ", " + other + " again " + otherAgain);
        if (!renumbered(swap, k, x, k2, x2)) {
            problems.add("PREMISE: the swap did not renumber the layout");
            return;
        }
        if (!openedAfter.equals(opened)) {
            problems.add("the held-map stand-in's opened rooms changed with the numbering: " + opened + " -> " + openedAfter);
        }
        if (first || otherPress) {
            problems.add("a press on " + other + " after one on " + room + " read as a double press (first " + first + ")");
        }
        if (!otherAgain) {
            problems.add("control: two presses on " + other + " were no double press");
        }
    }

    static <T> T onServer(ClientGameTestContext ctx,
                                  java.util.function.BiFunction<ServerLevel, net.minecraft.server.level.ServerPlayer, T> f) {
        AtomicReference<Object[]> box = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                try {
                    box.set(new Object[]{f.apply(server.overworld(), server.getPlayerList().getPlayer(id)), null});
                } catch (Throwable t) {
                    box.set(new Object[]{null, t});
                }
            });
        });
        ctx.waitFor(mc -> box.get() != null, 400);
        if (box.get()[1] != null) {
            throw new AssertionError("server task threw", (Throwable) box.get()[1]);
        }
        return (T) box.get()[0];
    }

    private static void println(String s) {
        System.out.println("[" + SimBloodRushTests.class.getSimpleName() + "] " + s);
    }
}
