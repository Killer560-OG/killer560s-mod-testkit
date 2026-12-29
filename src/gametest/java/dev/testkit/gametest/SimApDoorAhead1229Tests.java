package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dungeon Autopilot clicks a wither door on the way past, before the room behind it is its turn (mod aclt-doorahead-1229,
 * cheat build). A drawn floor: Entrance, K, X in one row and N below K, one starred mob in N and one in X, K|X the only
 * wither door. The way to N runs through K, beside the door.
 * <ul>
 *   <li>1229-sim-ap-doorahead: the key held from the start. The door is clicked once, before he is in N, and no stand at it
 *       is left when X's turn comes. On the base the click comes after N.</li>
 *   <li>1229-sim-ap-doorahead-nokey: the key dropped only after the run starts: no click without it, and X is still
 *       reached.</li>
 *   <li>1229-sim-ap-doorahead-refused: the server holds no key though the client read one, so the click on the way past is
 *       not taken: he goes on to N without waiting, and opens the door at its turn once the server takes it.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimApDoorAhead1229Tests implements FabricClientGameTest {

    private static final String MAIN = "1229-sim-ap-doorahead";
    private static final String NOKEY = "1229-sim-ap-doorahead-nokey";
    private static final String REFUSED = "1229-sim-ap-doorahead-refused";
    private static final int DOOR = 3;
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : List.of(MAIN, NOKEY, REFUSED)) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && Scenario.named(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "legit jar: no Dungeon Autopilot"));
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isReady"), 2400);
        List<String> failed = new ArrayList<>();
        for (String name : rows) {
            List<String> failures = new ArrayList<>();
            String said = "";
            try {
                said = body(ctx, failures, name);
            } catch (Throwable t) {
                failures.add("threw " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                    ModUnderTest.staticCall(AUTO, "cancel");
                });
                SimApDoorLeave1225Tests.clearOnEntry(ctx, true);
                SimKeyDoorTests.leave(ctx);
            }
            String detail = failures.isEmpty() ? said : String.join("; ", failures);
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
            Report.caseStarted(name);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!failures.isEmpty()) {
                failed.add(name + ": " + detail);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static String body(ClientGameTestContext ctx, List<String> failures, String name) {
        List<String> ones = ctx.computeOnClient(mc -> SimApDoorLeave1225Tests.LIKED.stream()
                .filter(SimApDoorLeave1225Tests::oneCell).toList());
        if (ones.size() < 4) {
            failures.add("the premise failed: one-cell rooms " + ones);
            return "";
        }
        Map<Integer, String> drawn = new LinkedHashMap<>();
        drawn.put(0, "Entrance");
        drawn.put(1, ones.get(0));
        drawn.put(2, ones.get(1));
        drawn.put(7, ones.get(3));
        String behind = ones.get(1);
        String near = ones.get(3);   // not Steps: no warp chain leads back out of it to the door
        System.out.println("[" + name + "] drawn " + drawn);
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            Object map = ModUnderTest.config(MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        SimApDoorLeave1225Tests.clearOnEntry(ctx, false);
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> SimAcDoorFace1202Tests.buildPinned(mc,
                new SimAcDoorFace1202Tests.Pin(name, drawn, behind, 0, null))));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        SimApDoorLeave1225Tests.loadout(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimKeys", "clear");
            ModUnderTest.staticCall(SIM + "SimRun", "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall(SIM + "SimBuilder", "entranceDoor")});
        });
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM + "SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);

        SimAutoClearTests.Room n = null;
        SimAutoClearTests.Room x = null;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.name().equals(near)) {
                n = r;
            } else if (r.name().equals(behind)) {
                x = r;
            } else if (r.mob()) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        int doors = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM + "SimDoors", "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, behind}));
        ctx.waitTicks(40);
        int placed = n == null || x == null ? 0 : SimAutoClearTests.spawnIn(ctx, n, 1, false).size()
                + SimAutoClearTests.spawnIn(ctx, x, 1, false).size();
        long keyMark = LogTap.mark();
        if (!name.equals(NOKEY)) {
            drop(ctx);
            for (int i = 0; i < 100 && !saw(keyMark, "has obtained Wither Key!"); i++) {
                ctx.waitTicks(1);
            }
        }
        if (doors != 1 || placed != 2 || !name.equals(NOKEY) && !saw(keyMark, "has obtained Wither Key!")) {
            failures.add("the premise failed: " + doors + " wither door(s) round " + behind + ", " + placed + " mob(s), key "
                    + saw(keyMark, "has obtained Wither Key!"));
            return "";
        }
        if (name.equals(REFUSED)) {
            serverKeys(ctx, 0);
        }

        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        SimAutopilotTests.writeRoutes(ctx, Map.of());
        ctx.runOnClient(mc -> {
            Object ac = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(ac, "setEnabled", true);
            ModUnderTest.set(ac, "setHyperionHops", true);
            ModUnderTest.set(ac, "setWalkWhenFaster", false);
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setAutoClearRooms", true);
        });
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        BlockPos block = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{DOOR}));
        int opened = -1;   // the first tick its blocks are barriers or gone: the server took a click
        int inNear = -1;
        int inBehind = -1;
        boolean dropped = false;
        boolean restored = false;
        for (int t = 0; t < 1600 && inBehind < 0; t++) {
            ctx.waitTicks(1);
            if (name.equals(NOKEY) && !dropped && t == 10) {
                dropped = true;
                if (saw(mark, "(click ")) {
                    failures.add("it clicked a door with no key");
                }
                drop(ctx);
            }
            if (name.equals(REFUSED) && !restored && saw(mark, "did not open on the way past")) {
                restored = true;
                serverKeys(ctx, 1);
            }
            int[] now = ctx.computeOnClient(mc -> {
                String room = SimApDoorLeave1225Tests.roomAt(mc);
                var at = mc.level.getBlockState(block);
                return new int[]{at.isAir() || at.is(net.minecraft.world.level.block.Blocks.BARRIER) ? 1 : 0,
                        near.equals(room) ? 1 : 0,
                        behind.equals(room) ? 1 : 0};
            });
            opened = opened < 0 && now[0] == 1 ? t : opened;
            inNear = inNear < 0 && now[1] == 1 ? t : inNear;
            inBehind = now[2] == 1 ? t : inBehind;
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoSecret]") || l.contains("[Autopilot]") && l.contains("pick") || l.contains("WITHER door")) {
                System.out.println("[" + name + "]   log: " + l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[CHAT\\])", "$1"));
            }
        }
        int clicks = (int) log.stream().filter(l -> l.contains("opening the wither door at cell " + DOOR + " (click")).count();
        boolean ahead = saw(mark, "on the way, ahead of");
        String said = "in " + near + " at tick " + inNear + ", door opening at " + opened + ", in " + behind + " at " + inBehind
                + ", " + clicks + " click(s), ahead " + ahead;
        System.out.println("[" + name + "] " + said);
        if (inNear < 0 || inBehind < 0 || opened < 0) {
            failures.add("the floor was not run through: " + said);
        } else if (name.equals(MAIN) && (!ahead || opened > inNear || clicks != 1)) {
            failures.add("the door was not opened on the way past: " + said);
        } else if (name.equals(REFUSED) && (!ahead || !restored || opened < inNear || clicks != 2)) {
            failures.add("a refused click ahead did not fall back to the door's turn: " + said);
        }
        return said;
    }

    private static void drop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimKeys", "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                boolean.class}, new Object[]{mc, mc.player.position(), false}));
    }

    /** The server's own count of the team's wither keys; the client keeps what it read in chat. */
    private static void serverKeys(ClientGameTestContext ctx, int count) {
        ctx.runOnClient(mc -> {
            try {
                var f = Class.forName(SIM + "SimKeys").getDeclaredField("witherKeys");
                f.setAccessible(true);
                f.setInt(null, count);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no SimKeys.witherKeys", e);
            }
        });
    }

    private static boolean saw(long mark, String needle) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(needle));
    }
}
