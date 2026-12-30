package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1122-sim-ac-witherkey-unseen</b> and <b>1122-sim-ap-witherkey-unseen</b> (mod ap-witherkey-1122; killer560,
 * 2026-11-22: "it keeps insta clearing rooms on the way to blood which means i cannot get the wither key and bricks the
 * run"). His log: the autopilot etherwarped to a wither door and clicked it ~110 ms after landing, before Hypixel had put
 * the room he stood in on the map (392-756 ms late). The room BEHIND the door was still undiscovered, and a door opened
 * into an undiscovered room makes Hypixel count it cleared at once: its mobs keep standing and its key never drops
 * (map lines {@code undiscovered->cleared} at five door opens, sidebar +3/+4 tiles at the click).
 *
 * <p>A generated F7: a leaf mob room X behind one door D from a mob room K; D is made a shut wither door, every mob room but
 * X (K included) is marked cleared, one starred zombie stands in X, and the sim arms X as a key room entered through D from
 * K ({@code SimKeyRoom.armForTest(mc, X, K, D)}): opening D before he has stood in K for {@code SEEN_TICKS} insta clears X.
 * He is given a Wither Key. The run (Auto Clear Any Mob Room, or Dungeons Autopilot Solo 300 / Blood Rush None / Insta Clear
 * on) must send its first key click on D at or after the server tick the sim shows X on the map (8-15 ticks after he
 * stands in K, Hypixel's delay), and X must not be lost: its mob dies, X reads cleared, its key drops and is picked up.
 *
 * <p><b>1122-sim-ap-door-go</b> (mod acrev-door-1122): the AP row, timed on D's own blocks. After our one click the sim
 * turns D to barriers and then air, as Hypixel does (his log: barriers 3 ticks after the click, air 14 after that); the
 * next trip must be decided in the tick the door is seen open (an origin jar: the tick after) with the next etherwarp's
 * sneak already heard as the blocks go, its first use within {@code MAX_GO_TICKS}, with no
 * second click and no item use while D still stands, and X must still be reached and cleared as above.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWitherKeyUnseenTests implements FabricClientGameTest {

    private static final String AC = "1122-sim-ac-witherkey-unseen";
    private static final String AP = "1122-sim-ap-witherkey-unseen";
    private static final String RACE = "1122-sim-ap-keyrace";
    private static final String BK = "1122-sim-ap-bloodkey-late";
    /** acrev-door-1122: the AP row, timed from the door's blocks going to the next warp. */
    private static final String GO = "1122-sim-ap-door-go";
    /**
     * acperfect-1204 (his 12-03 15:55:20 run: the wither door was opened on his way in, and at it he said "No wither key"
     * for 14 ticks with the next warp not made ready): the GO row with the door opened by the sim (barriers, then air, and
     * the key spent) its coal barred while he is on his way and its opening run from the tick he reaches it, before any click of his. He must not wait "no wither key", must not
     * click it, must decide in the tick it reads open with the next etherwarp's sneak already heard, and a warp must go.
     */
    private static final String PREOPEN = "1204-sim-ap-door-preopened";
    private static final java.util.regex.Pattern AT_DOOR =
            java.util.regex.Pattern.compile("\\[AutoSecret\\] at the wither door at cell (\\d+)");
    /** simkeyroom-judge-1122: an unshown key room is judged at the door CLICK, not when the blocks go. */
    private static final java.util.regex.Pattern GOING_DOOR =
            java.util.regex.Pattern.compile("\\[AutoSecret\\] going to the wither door at cell (\\d+)");
    private static final String JUDGE = "1122-sim-keyroom-judge-click";
    /**
     * ac-keyroom-1129 (his 11-29 runs 7 and 11: the key room was insta cleared as its wither door opened and the Autopilot
     * then stood at the next wither door "No wither key" until he stopped it). STOP: the same floor with NO Wither Key
     * anywhere and every mob room on his side cleared - the Autopilot must say once that no key is left to get and stop,
     * never go and wait at the door. ATDOOR: with a key, the sim insta clears the SHOWN room X at the door's click (as
     * Hypixel did there); the mod must record X as lost at the door within the watch window.
     */
    private static final String STOP = "1129-sim-ap-keylost-stop";
    private static final String ATDOOR = "1129-sim-ap-keylost-atdoor";
    /**
     * keyroom-insta-1202 (his 12-02 run: Mural cleared as its door opened, 288 ms after he entered the tile in front of it,
     * with Mural long on the map): X's mobs are made {@link #UNMADE_TICKS} server ticks after he enters the tile in front of
     * D, whatever the map shows. The first key click must come at or after that tick and at most {@link #MAX_LATE_TICKS}
     * after it when it was held: no wait past the one that is needed.
     */
    private static final String UNMADE_AP = "1202-sim-ap-keyroom-unmade";
    private static final String UNMADE_AC = "1202-sim-ac-keyroom-unmade";
    private static final int UNMADE_TICKS = 11;
    private static final int MAX_LATE_TICKS = 6;
    /**
     * Client ticks at most from the door's blocks going to the next trip's first use: only proof that a trip went. The
     * time is the planner's, not the door's (acrev-door-1122, random floors: 2, 3 and 6 on the branch, 4 on origin; the 6
     * was Auto Clear's first warp queued behind a 291 ms room-order search), so the door part is judged on the decision
     * tick and the primed sneak instead.
     */
    private static final int MAX_GO_TICKS = 20;
    /**
     * Ticks Auto Clear itself reports waiting on way-out checks once the door is open (each "answered N tick(s) after it was
     * asked", plus the tick it plans again after a block with no way out). That is the planner's cost in a room whose
     * candidate blocks are mostly pockets (origin: Criss Cross, 17 refusals, the next warp 37 ticks on), not the door's, so
     * the warp bound grows by exactly what the mod says it waited.
     */
    private static int wayOutWaitTicks(List<String> lines, int cell) {
        int open = -1;
        for (int i = 0; i < lines.size() && open < 0; i++) {
            if (lines.get(i).contains("the wither door at cell " + cell + " is open (")) {
                open = i;
            }
        }
        int sum = 0;
        for (int i = Math.max(open, 0); open >= 0 && i < lines.size(); i++) {
            String l = lines.get(i);
            int a = l.indexOf("answered ");
            if (l.contains("[AutoClear]") && a >= 0 && l.contains(" tick(s) after it was asked")) {
                sum += Integer.parseInt(l.substring(a + 9, l.indexOf(' ', a + 9))) + (l.contains("no way out of") ? 1 : 0);
            }
        }
        return sum;
    }
    /**
     * witherkey-later-1227: a Wither Key lies out of pickup range, no key held. Room K (before the wither door) still has a
     * mob, so the next room needs no door: no trip to the key until K's mob is dead; then the door is next and the key is
     * fetched, the door opened and X cleared. RACE is the other half: X's own key lands out of range with no door left to
     * open, and is left lying.
     */
    private static final String LATER_AC = "1227-sim-ac-keylater";
    private static final String LATER_AP = "1227-sim-ap-keylater";
    /**
     * The same floor, Auto Clear. GIVEN: K's mob dies to no cast, so K is given up with the far key left; its door is next
     * then, and the key is fetched, with no second go at K before or behind it. MATE: a teammate takes the left key while K's mob lives:
     * no trip to a key that is gone, and the door is opened within {@link #MATE_TICKS} ticks of K's mob dying.
     */
    private static final String GIVEN = "1228-sim-ac-keylater-given";
    private static final String MATE = "1228-sim-ac-keylater-mate";
    private static final int MATE_TICKS = 160;
    private static final String TAG = "1122-witherkey-unseen";
    private static final String DUNGEON_STATE = "com.killer560.hub.secrets.DungeonState";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String SIM_KEY_ROOM = "com.killer560.hub.roomsim.SimKeyRoom";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_KEYS = "com.killer560.hub.roomsim.SimKeys";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String RIGHT_CLICK = "com.killer560.hub.util.RightClick";
    private static final java.util.regex.Pattern DOOR_CLICK =
            java.util.regex.Pattern.compile("\\[AutoSecret\\] opening the wither door at cell (\\d+) \\(click 1 of");
    private static final int CASE_TICKS = 2400;

    record Setup(String leaf, String key, int door) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Map<String, Boolean> rows = new LinkedHashMap<>();
        if (!System.getProperty("testkit.scenario", "").isBlank()) {
            if (Scenario.named(AC)) rows.put(AC, false);
            if (Scenario.named(AP)) rows.put(AP, true);
            if (Scenario.named(LATER_AC)) rows.put(LATER_AC, false);
            if (Scenario.named(LATER_AP)) rows.put(LATER_AP, true);
            if (Scenario.named(GIVEN)) rows.put(GIVEN, false);
            if (Scenario.named(MATE)) rows.put(MATE, false);
            if (Scenario.named(RACE)) rows.put(RACE, true);
            if (Scenario.named(BK)) rows.put(BK, true);
            if (Scenario.named(GO)) rows.put(GO, true);
            if (Scenario.named(DoorWarp1230.AP)) rows.put(DoorWarp1230.AP, true);
            if (Scenario.named(DoorWarp1230.AC)) rows.put(DoorWarp1230.AC, false);
            if (Scenario.named(PREOPEN)) rows.put(PREOPEN, true);
            if (Scenario.named(JUDGE)) rows.put(JUDGE, false);
            if (Scenario.named(STOP)) rows.put(STOP, true);
            if (Scenario.named(ATDOOR)) rows.put(ATDOOR, true);
            if (Scenario.named(UNMADE_AP)) rows.put(UNMADE_AP, true);
            if (Scenario.named(UNMADE_AC)) rows.put(UNMADE_AC, false);
            if (Scenario.named(SimDoorFace1213.AP)) rows.put(SimDoorFace1213.AP, true);
            if (Scenario.named(SimDoorFace1213.AC)) rows.put(SimDoorFace1213.AC, false);
            if (Scenario.named(SimDoorFace1213.IMAP)) rows.put(SimDoorFace1213.IMAP, false);
            if (Scenario.named(SimDoorFace1213.AC_UNMADE)) rows.put(SimDoorFace1213.AC_UNMADE, false);
            if (Scenario.named(SimDoorFace1213.AC_OFF)) rows.put(SimDoorFace1213.AC_OFF, false);
            if (Scenario.named(SimDoorFace1213.AP_OFF)) rows.put(SimDoorFace1213.AP_OFF, true);
        }
        if (rows.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            rows.keySet().forEach(n -> Scenario.skipped(n, "legit jar: no Auto Clear"));
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.keySet().forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failed = new ArrayList<>();
        try {
            for (Map.Entry<String, Boolean> e : rows.entrySet()) {
                List<String> failures = new ArrayList<>();
                try {
                    boolean floors = e.getKey().startsWith("1230-");   // every one of three floors is judged
                    for (int i = 1; i <= 3; i++) {
                        List<String> mine = new ArrayList<>();
                        oneCase(ctx, mine, e.getKey(), e.getValue());
                        boolean premise = !mine.isEmpty() && mine.stream().allMatch(f -> f.contains("the premise failed"));
                        if (floors) {
                            failures.addAll(mine);
                            stopAll(ctx);
                        } else if (!premise || i == 3) {
                            failures.addAll(mine);
                            break;
                        }
                        println(e.getKey() + ": " + mine + " - a fresh floor (" + (i + 1) + " of 3)");
                    }
                } catch (Throwable t) {
                    failures.add("threw " + t);
                    t.printStackTrace(System.out);
                } finally {
                    stopAll(ctx);
                }
                boolean pass = failures.isEmpty();
                String detail = pass ? "acted as asserted" : String.join("; ", failures);
                System.out.println("[" + e.getKey() + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
                Report.caseStarted(e.getKey());
                Report.caseFinished(e.getKey(), pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
                SuiteVerdict.finished(e.getKey());
                if (!pass) {
                    failed.add(e.getKey() + ": " + detail);
                }
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "disarm"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false);
                Object as = ModUnderTest.config(AS_CONFIG);
                ModUnderTest.set(as, "setInstaClear", false);
                ModUnderTest.set(as, "setAutoClearRooms", false);
            });
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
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
        if (!failed.isEmpty()) {
            throw new AssertionError(failed.size() + " row(s) failed: " + String.join("; ", failed));
        }
    }

    private static void oneCase(ClientGameTestContext ctx, List<String> failures, String label, boolean pilot) {
        // ---- a floor with a leaf mob room X off a mob room K that the run reaches through open doors ----
        Setup s = null;
        List<SimAutoClearTests.Room> rooms = null;
        for (int attempt = 1; attempt <= 8 && s == null; attempt++) {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> {
                Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
                ModUnderTest.staticCall(FLOOR_GEN, "generate",
                        new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                        new Object[]{mc, floor, 3, 4});
            }));
            ctx.waitFor(mc -> mc.level != null);
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitTicks(80);
            FloorChunks.await(ctx);
            rooms = SimAutoClearTests.floor(ctx);
            s = pick(ctx, rooms);
            println(label + ": floor " + attempt + " - " + rooms.size() + " rooms; setup " + s);
        }
        if (s == null) {
            failures.add(label + ": no generated floor in 8 had a leaf mob room off a reachable mob room");
            return;
        }
        final Setup setup = s;

        // ---- loadout ----
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "BAT_WAND"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "clear"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);

        // ---- every mob room but X cleared (K too, so nothing walks into K for its own key; not for the later rows) ----
        boolean both = label.equals(GIVEN) || label.equals(MATE);
        boolean later = both || label.equals(LATER_AC) || label.equals(LATER_AP);
        for (SimAutoClearTests.Room r : rooms) {
            if (r.mob() && !r.name().equals(setup.leaf()) && !(later && r.name().equals(setup.key()))) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(5);
        int doors = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, setup.leaf()}));
        ctx.waitTicks(40);
        SimAutoClearTests.Room roomX = rooms.stream().filter(x -> x.name().equals(setup.leaf())).findFirst().orElseThrow();
        List<SimAutoClearTests.Placed> placed = SimAutoClearTests.spawnIn(ctx, roomX, 1, false);
        ctx.waitTicks(30);
        List<SimAutoClearTests.Placed> mobsInK = !later ? List.of()
                : SimAutoClearTests.spawnIn(ctx, find(rooms, setup.key()), 1, false);
        // X entered through D from K: the sim shows X on the map only 8-15 server ticks after he stands in K (Hypixel's
        // 392-756 ms), stamps that tick and the first key click on D, and insta clears X when D opens before it shows.
        boolean armed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_KEY_ROOM, "armForTest",
                new Class<?>[]{Minecraft.class, String.class, String.class, int.class},
                new Object[]{mc, setup.leaf(), setup.key(), setup.door()}));
        println(label + ": " + doors + " wither door(s) round " + setup.leaf() + " (door " + setup.door() + " from "
                + setup.key() + "); armed " + armed + "; placed " + placed);
        if (doors != 1 || !armed || placed.size() != 1) {
            failures.add(label + ": the premise failed (" + doors + " wither door(s), armed " + armed + ", " + placed.size()
                    + " mob(s) placed)");
            return;
        }

        boolean unmade = label.equals(UNMADE_AP) || label.equals(UNMADE_AC) || label.equals(SimDoorFace1213.AC_UNMADE)
                || label.equals(SimDoorFace1213.AC_OFF) || label.equals(SimDoorFace1213.AP_OFF);
        if (unmade && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_KEY_ROOM, "madeAfterForTest",
                new Class<?>[]{String.class, int.class}, new Object[]{setup.leaf(), UNMADE_TICKS}))) {
            failures.add(label + ": the premise failed (no tile in front of door " + setup.door() + ")");
            return;
        }

        if (label.equals(JUDGE)) {
            judgeAtClick(ctx, failures, label, setup);
            return;
        }

        // ---- a Wither Key for the team ----
        long keyMark = LogTap.mark();
        // The STOP row has no Wither Key anywhere.
        boolean haveKey = label.equals(STOP) || later;
        if (!haveKey) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                    boolean.class}, new Object[]{mc, mc.player.position(), false}));
        }
        for (int i = 0; i < 100 && !haveKey; i++) {
            ctx.waitTicks(1);
            haveKey = LogTap.since(keyMark).stream().anyMatch(l -> l.contains("has obtained Wither Key!"));
        }
        if (!haveKey) {
            failures.add(label + ": the premise failed (the Wither Key dropped at his feet was not picked up)");
            return;
        }

        // ---- the run ----
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            // The race row leaves the key to the Autopilot: with Auto Clear's own pickup on, a clear that runs on past the
            // drop (random floor) takes the key itself and the row never reaches the decision it judges (lane 11-22).
            ModUnderTest.set(cfg, "setPickUpKeys", true);
            ModUnderTest.set(cfg, "setWalkWhenFaster", false);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        if (pilot) {
            SimAutopilotTests.writeRoutes(ctx, Map.of());
            ctx.runOnClient(mc -> {
                Object as = ModUnderTest.config(AS_CONFIG);
                Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
                ModUnderTest.call(as, "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
                Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
                ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
                ModUnderTest.set(as, "setInstaClear", true);
                ModUnderTest.set(as, "setAutoClearRooms", true);
                ModUnderTest.set(as, "setBloodFirst", false);
                ModUnderTest.set(as, "setChatFeedback", true);
            });
        }
        boolean race = label.equals(RACE);
        boolean bloodLate = label.equals(BK);
        if (bloodLate) {
            // The sim has no Keys line: the sidebar reads "no Blood Key" (0), as Hypixel's does, so the door wait is a real one.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(DUNGEON_STATE, "testSidebarBloodKey",
                    new Class<?>[]{int.class}, new Object[]{0}));
        }
        if (race || bloodLate) {
            // A key is picked up by being near it: with the smallest range one lying where its mob died is not picked up
            // for free, so it is the run's target (or left behind) - never a lucky pass.
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setKeyBaseRange", 0.5));
        }
        if (race) {
            // The key lands 9 blocks further from him than its mob stood (outside the pickup range even after the perk's bonus),
            // so only a run that goes for it gets it.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "dropFarForTest", new Class<?>[]{double.class},
                    new Object[]{9.0}));
        }
        if (label.equals(ATDOOR)) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "flipAtClickForTest", new Class<?>[]{boolean.class},
                    new Object[]{true}));
        }
        if (SimDoorFace1213.named(label)) {
            SimDoorFace1213.run(ctx, failures, label, setup, pilot);
            return;
        }
        if (later && (mobsInK.size() != 1 || !dropKeyAway(ctx, rooms, setup))) {
            failures.add(label + ": the premise failed (" + mobsInK.size() + " mob(s) in " + setup.key() + ", or no room to"
                    + " drop the key in off the way there)");
            return;
        }
        if (both) {
            hurtable(ctx, mobsInK.get(0).id(), false);
        }
        if (label.startsWith("1230-")) {
            DoorWarp1230.run(ctx, failures, label, pilot);
            return;
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            if (pilot) {
                ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true});
            } else {
                ModUnderTest.staticCall(AUTO, "start");
            }
        });
        if (both) {
            keyLeftThen(ctx, failures, label, setup, mobsInK, placed, mark);
            return;
        }
        if (later) {
            keyLater(ctx, failures, label, setup, mobsInK, placed, pilot, mark);
            return;
        }
        if (label.equals(STOP)) {
            keyLostStop(ctx, failures, label, setup, mark);
            return;
        }
        if (label.equals(ATDOOR)) {
            keyLostAtDoor(ctx, failures, label, setup, mark);
            return;
        }
        boolean preopen = PREOPEN.equals(label);
        boolean timed = GO.equals(label) || preopen;
        boolean clickedFirst = false;
        int preBarred = -1;
        int doorCell = -1;
        int clickTick = -1;
        int barrierTick = -1;
        int airTick = -1;
        int goTick = -1;
        int usesAtClick = -1;
        int usesWhileShut = 0;
        int slotAtAir = -1;
        int slotAtGo = -1;
        int shiftAtAir = -1;
        int openLogTick = -1;
        int decideTick = -1;
        boolean toBlood = false;
        StringBuilder trace = new StringBuilder();
        int inK = 0;
        int inKAtOpen = -1;
        int openTick = -1;
        int keysAfter = 0;
        int ticks = 0;
        boolean bloodDropped = false;
        int bloodDropTick = 0;
        for (int t = 0; t < CASE_TICKS; t++) {
            ctx.waitTicks(1);
            ticks = t + 1;
            String here = ctx.computeOnClient(mc -> roomNameAt(mc.player.getX(), mc.player.getZ()));
            inK = setup.key().equals(here) ? inK + 1 : 0;
            if (openTick < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("opened a WITHER door!"))) {
                openTick = t;
                inKAtOpen = inK;
            }
            if (timed && goTick < 0) {
                if (doorCell < 0) {
                    for (String l : LogTap.since(mark)) {
                        if (preopen) {
                            java.util.regex.Matcher m = AT_DOOR.matcher(l);
                            java.util.regex.Matcher g = GOING_DOOR.matcher(l);
                            if (preBarred < 0 && g.find()) {
                                // His case: opened by a teammate while he was on his way, so the barriers already stand
                                // when he gets there. The door's coal goes to barrier now (and the chat line), and the
                                // sim's own barrier-then-air opening runs from the tick he reaches it.
                                preBarred = Integer.parseInt(g.group(1));
                                final int c = preBarred;
                                int barred = ctx.computeOnClient(mc -> barDoor(mc, c));
                                println(label + ": door " + c + " barred while he is on his way (t=" + t + ", " + barred
                                        + " block(s) by the time it was asked)");
                                continue;
                            }
                            if (!m.find()) {
                                continue;
                            }
                            doorCell = Integer.parseInt(m.group(1));
                            final int cell = doorCell;
                            clickedFirst = LogTap.since(mark).stream().anyMatch(x -> x.contains("opening the wither door at cell "
                                    + cell + " (click"));
                            clickTick = t;
                            usesAtClick = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(RIGHT_CLICK, "itemUsesSent"));
                            // Opened by someone else and the key spent, as Hypixel says it: "<name> opened a WITHER door!".
                            // The key room stays armed, so his own click is still held for its mobs (the sim may count the
                            // room lost; this row judges the door alone) until the barriers and the chat line reach him.
                            final boolean announce = preBarred != cell;
                            boolean opened = ctx.computeOnClient(mc -> {
                                boolean ok = (Boolean) ModUnderTest.staticCall(SIM_DOORS, "openDoorAtCell",
                                        new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, cell});
                                if (announce) {
                                    announceOpen(mc);
                                }
                                return ok;
                            });
                            println(label + ": at door " + cell + " (t=" + t + "), opened by the test " + opened
                                    + ", clicked by him first " + clickedFirst);
                            break;
                        }
                        java.util.regex.Matcher m = DOOR_CLICK.matcher(l);
                        if (m.find()) {
                            doorCell = Integer.parseInt(m.group(1));
                            clickTick = t;
                            usesAtClick = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(RIGHT_CLICK,
                                    "itemUsesSent"));
                            break;
                        }
                    }
                }
                if (doorCell >= 0) {
                    final int cell = doorCell;
                    int[] now = ctx.computeOnClient(mc -> {
                        BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class},
                                new Object[]{cell});
                        boolean shut = (Boolean) ModUnderTest.staticCall(LAYOUT, "doorShut",
                                new Class<?>[]{int.class, boolean.class}, new Object[]{cell, false});
                        boolean barrier = mc.level.getBlockState(c).is(net.minecraft.world.level.block.Blocks.BARRIER);
                        return new int[]{shut ? 1 : 0, barrier ? 1 : 0,
                                (Integer) ModUnderTest.staticCall(RIGHT_CLICK, "itemUsesSent"),
                                mc.player.getInventory().getSelectedSlot(), mc.player.getLastSentInput().shift() ? 1 : 0};
                    });
                    if (barrierTick < 0 && now[1] == 1) {
                        barrierTick = t;
                    }
                    if (airTick < 0 && now[0] == 0) {
                        airTick = t;
                        slotAtAir = now[3];
                        shiftAtAir = now[4];
                    }
                    if (airTick >= 0 || barrierTick >= 0 && t >= airTickGuess(barrierTick)) {
                        trace.append(" t").append(t).append(":shut").append(now[0]).append("/slot").append(now[3])
                                .append("/shift").append(now[4]).append("/uses").append(now[2]);
                    }
                    if (decideTick < 0) {
                        // Read on the client thread, so both lines of one tick are seen in the same sample.
                        int[] at = ctx.computeOnClient(mc -> {
                            List<String> ls = LogTap.since(mark);
                            int open = -1;
                            for (int i = 0; i < ls.size(); i++) {
                                if (open < 0 && ls.get(i).contains("the wither door at cell " + cell + " is open (")) {
                                    open = i;
                                } else if (open >= 0 && (ls.get(i).contains("[AutoSecret] autopilot:")
                                        // Solo opens the blood door whenever its detour is cheapest there, which the random
                                        // floor decides: that trip is the decision too, and says only this line.
                                        || ls.get(i).contains("[AutoSecret] going to the blood door at cell "))) {
                                    return new int[]{1, 1, ls.get(i).contains("going to the blood door") ? 1 : 0};
                                }
                            }
                            return new int[]{open >= 0 ? 1 : 0, 0, 0};
                        });
                        if (openLogTick < 0 && at[0] == 1) {
                            openLogTick = t;
                        }
                        if (at[1] == 1) {
                            decideTick = t;
                            toBlood = at[2] == 1;
                        }
                    }
                    if (airTick < 0) {
                        usesWhileShut = now[2] - usesAtClick;
                    } else if (now[2] > usesAtClick + usesWhileShut) {
                        goTick = t;
                        slotAtGo = now[3];
                    }
                }
            }
            if (preopen && goTick >= 0 && t > goTick + 5) {
                break;
            }
            keysAfter = (int) LogTap.since(mark).stream().filter(l -> l.contains("has obtained Wither Key!")).count();
            if (keysAfter > 0 && openTick >= 0 && !race && !bloodLate) {
                ctx.waitTicks(10);
                break;
            }
            if (bloodLate && !bloodDropped
                    && LogTap.since(mark).stream().anyMatch(l -> l.contains("no blood key"))) {
                // Standing at the blood door with no Blood Key: one drops 6 blocks off now (its stand reaches the client later).
                bloodDropped = true;
                bloodDropTick = t;
                // 6 blocks off in a direction that stays inside the room he stands in: a random floor can put +6 in a wall
                // or past the room, where the Autopilot has no route to it and decides "nothing left" (lane 11-22).
                ctx.runOnClient(mc -> {
                    Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
                    Class<?>[] dd = {double.class, double.class};
                    Vec3 p = mc.player.position();
                    int mine = (Integer) ModUnderTest.call(layout, "roomAtWorld", dd, new Object[]{p.x, p.z});
                    Vec3 at = p.add(3, 0, 0);
                    for (double[] o : new double[][]{{6, 0}, {-6, 0}, {0, 6}, {0, -6}, {4, 4}, {-4, -4}, {4, -4}, {-4, 4}}) {
                        if ((Integer) ModUnderTest.call(layout, "roomAtWorld", dd, new Object[]{p.x + o[0], p.z + o[1]}) == mine) {
                            at = p.add(o[0], 0, o[1]);
                            break;
                        }
                    }
                    ModUnderTest.staticCall(SIM_KEYS, "drop", new Class<?>[]{Minecraft.class, Vec3.class, boolean.class},
                            new Object[]{mc, at, true});
                });
            }
            if (bloodLate && bloodDropped && t - bloodDropTick > 300) {
                break;
            }
            if (bloodLate && bloodDropped && LogTap.since(mark).stream().anyMatch(l -> l.contains("has obtained Blood Key!"))) {
                break;
            }
            boolean busy = ctx.computeOnClient(mc -> pilot ? (Boolean) ModUnderTest.staticCall(PILOT, "isOn")
                    : (Boolean) ModUnderTest.staticCall(AUTO, "isBusy"));
            if (!busy && t > 40 && !(bloodLate && !bloodDropped && openTick < 0)) {
                break;
            }
            if (t % 200 == 199) {
                println(label + " t=" + (t + 1) + ": in " + here + ", " + ctx.computeOnClient(mc ->
                        ModUnderTest.staticCall(AUTO, "status")));
            }
        }
        if (bloodLate) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(DUNGEON_STATE, "testSidebarBloodKey",
                    new Class<?>[]{int.class}, new Object[]{-2}));
        }
        if (race) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "dropFarForTest", new Class<?>[]{double.class},
                    new Object[]{0.0}));
        }
        if (race || bloodLate) {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setKeyBaseRange", 1.0));
        }
        if (race || bloodLate) {
            List<String> lines = LogTap.since(mark);
            for (String l : lines) {
                if (l.contains("[Autopilot]") || l.contains("[AutoSecret]") || l.contains("has obtained")
                        || l.contains("Sim key room")) {
                    println("  log: " + l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[Sim\\]|Sim key room|\\[CHAT\\])",
                            "$1"));
                }
            }
            int pick = indexOf(lines, "pick KEY Wither Key");
            long lying = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys",
                    "known", new Class<?>[]{Minecraft.class}, new Object[]{mc})).stream()
                    .filter(k -> !(Boolean) ModUnderTest.call(k, "blood", new Class<?>[0], new Object[0])).count());
            // Only a blood trip after the drop leaves the key behind: on a floor whose blood door is already reachable the
            // Autopilot may open it before X ("blood any time"), and the key must still be picked afterward (keyroom-insta-1202).
            int drop = indexOf(lines, "last starred mob died");
            int after = drop < 0 ? -1 : indexOf(lines.subList(drop, lines.size()), "going to the blood door");
            int bloodTrip = after < 0 ? -1 : drop + after;
            if (race) {
                println(label + ": pick KEY wither line " + pick + ", going to the blood door line " + bloodTrip
                        + ", wither keys lying " + lying);
                if (drop < 0) {
                    failures.add(label + ": the premise failed (X's last starred mob never died)");
                } else if (pick >= 0 || indexOf(lines, "key: going for the wither") >= 0
                        || indexOf(lines, "key: a Wither Key") >= 0) {
                    failures.add(label + ": it went for the far Wither Key with no wither door left to open");
                } else if (indexOf(lines, "has obtained Wither Key!") >= 0) {
                    failures.add(label + ": the premise failed (the key was picked up by standing near it)");
                } else if (lying != 1) {
                    failures.add(label + ": " + lying + " Wither Key(s) lying at the end, not the one dropped");
                } else if (ticks >= CASE_TICKS) {
                    failures.add(label + ": still running after " + CASE_TICKS + " ticks");
                }
            } else {
                boolean waited = indexOf(lines, "no blood key") >= 0;
                boolean decidedAgain = lines.stream().anyMatch(l -> l.contains("key #") && l.contains("appeared - deciding again")
                        && l.contains("blood door"));
                boolean got = indexOf(lines, "has obtained Blood Key!") >= 0;
                println(label + ": waited at the blood door " + waited + ", dropped " + bloodDropped + ", decided again "
                        + decidedAgain + ", Blood Key obtained " + got);
                if (!waited || !bloodDropped) {
                    failures.add(label + ": the premise failed (it never waited at the blood door with no Blood Key)");
                } else if (!decidedAgain || !got) {
                    failures.add(label + ": a Blood Key appeared at the blood door wait but it was not decided on again (decided again "
                            + decidedAgain + ", obtained " + got + ")");
                }
            }
            return;
        }
        String state = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, placed);
        List<SimAutoClearTests.Room> after = SimAutoClearTests.floor(ctx);
        boolean waitLine = false;
        boolean insta = false;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoClear]") || l.contains("[AutoSecret]") || l.contains("Sim key room")
                    || l.contains("Wither Key") || l.contains("WITHER door") || l.contains("[Sim] room cleared")) {
                println("  log: " + l.replaceAll("^.*?(\\[AutoClear\\]|\\[AutoSecret\\]|\\[Sim\\]|Sim key room|\\[CHAT\\])",
                        "$1"));
            }
            waitLine |= l.contains("has no mobs yet");
            insta |= l.contains("Sim key room: " + setup.leaf() + " insta cleared");
        }
        String[] st = state == null ? new String[0] : state.split("\\|");
        boolean lost = st.length > 3 && st[3].equals("true");
        boolean keyDropped = st.length > 4 && st[4].equals("true");
        long reveal = st.length > 6 ? Long.parseLong(st[6]) : -1;
        long click = st.length > 7 ? Long.parseLong(st[7]) : -1;
        boolean xCleared = after.stream().anyMatch(r -> r.name().equals(setup.leaf()) && r.cleared());
        println(label + ": " + ticks + " ticks; door opened at t=" + openTick + " after " + inKAtOpen + " tick(s) in "
                + setup.key() + "; mobs made tick " + reveal + ", first key click tick " + click + "; wait line " + waitLine + "; sim state " + state + ", insta " + insta + "; mobs " + alive
                + "; " + setup.leaf() + " cleared " + xCleared + "; keys obtained after the start " + keysAfter);
        if (preopen) {
            judgePreopen(failures, label, mark, doorCell, clickedFirst, airTick, goTick, openLogTick, decideTick, shiftAtAir,
                    usesWhileShut);
            return;
        }
        if (openTick < 0) {
            failures.add(label + ": the wither door into " + setup.leaf() + " never opened");
            return;
        }
        if (unmade && waitLine && click - reveal > MAX_LATE_TICKS) {
            failures.add(label + ": the held click went " + (click - reveal) + " tick(s) after the mobs were made (at most "
                    + MAX_LATE_TICKS + ")");
        }
        if (timed) {
            final int cell = doorCell;
            long clicks = LogTap.since(mark).stream().filter(l -> l.contains("opening the wither door at cell " + cell
                    + " (click")).count();
            int wayOutWait = wayOutWaitTicks(LogTap.since(mark), cell);
            println(label + ": way-out checks cost the planner " + wayOutWait + " tick(s) after the door opened");
            println(label + ": door " + cell + " clicked at t=" + clickTick + ", barriers at t=" + barrierTick + " ("
                    + (barrierTick - clickTick) + " server), gone at t=" + airTick + " (" + (airTick - barrierTick)
                    + " server), next warp at t=" + goTick + " (" + (goTick - airTick) + " after the blocks went, "
                    + (goTick - clickTick) + " from the click); open seen t=" + openLogTick + ", decided t=" + decideTick
                    + (toBlood ? " (the blood door)" : "")
                    + ", sneak heard at the air " + shiftAtAir + "; " + clicks + " click(s); uses while shut " + usesWhileShut
                    + "; per tick from the last barrier ticks:" + trace);
            if (cell < 0 || barrierTick < 0 || airTick < 0) {
                failures.add(label + ": the door's open was not seen on its blocks (cell " + cell + ", barriers t="
                        + barrierTick + ", air t=" + airTick + ")");
            } else if (goTick < 0) {
                failures.add(label + ": no warp went after door " + cell + " opened");
            } else if (goTick - airTick > MAX_GO_TICKS + wayOutWait) {
                failures.add(label + ": the next warp went " + (goTick - airTick) + " tick(s) after door " + cell
                        + "'s blocks went (at most " + MAX_GO_TICKS + " + " + wayOutWait + " the planner waited on way-out checks, slot "
                        + slotAtAir + " -> " + slotAtGo + ")");
            }
            if (openLogTick < 0 || decideTick != openLogTick) {
                failures.add(label + ": the next trip was decided at t=" + decideTick + ", not in the tick door " + cell
                        + " was seen open (t=" + openLogTick + ")");
            }
            if (shiftAtAir != 1) {
                failures.add(label + ": the next etherwarp's sneak was not already heard when door " + cell
                        + "'s blocks went (primed while the barriers stood)");
            }
            if (clicks != 1) {
                failures.add(label + ": door " + cell + " was clicked " + clicks + " time(s), not once");
            }
            if (usesWhileShut != 0) {
                failures.add(label + ": " + usesWhileShut + " item use(s) went while door " + cell + " still stood");
            }
        }
        // The cause itself: the first key click on the door must come at or after the tick the map showed the room behind.
        if (click < 0) {
            failures.add(label + ": no key click on the wither door was stamped (sim state " + state + ")");
        } else if (reveal < 0 || reveal > click) {
            failures.add(label + ": the wither door was clicked at server tick " + click + " while " + setup.leaf()
                    + "'s mobs were not made yet (made tick " + reveal + ") - a door opened then insta clears it");
        }
        if (lost || insta) {
            failures.add(label + ": " + setup.leaf() + " was insta cleared - its key is lost");
        }
        for (SimAutoClearTests.Placed p : placed) {
            if (!"dead".equals(alive.get(p.id()))) {
                failures.add(label + ": the starred mob in " + p.room() + " is " + alive.get(p.id()));
            }
        }
        if (!xCleared) {
            failures.add(label + ": " + setup.leaf() + " never read cleared");
        }
        // The room kept its key: it dropped. Auto Clear alone ends at "nothing left" and fetches a key only for a door it
        // still has to open, so whether it walks over this one depends on where it fell (lane1122-1028/1056: dropped, not
        // fetched, Auto Clear done). The autopilot goes on to Blood and needs it: there it must be picked up.
        if (!keyDropped) {
            failures.add(label + ": " + setup.leaf() + "'s Wither Key never dropped");
        }
        // X's key drops with no wither door left to open: it is left lying unless it fell in range (keyrace row).
        println(label + ": " + setup.leaf() + "'s Wither Key obtained " + keysAfter + " time(s)");
    }

    /** {@link #PREOPEN}: the shut door's coal round cell {@code cell} turned to barrier, as an opening door stands, and the
     *  team's "opened a WITHER door!" line. Client thread; the blocks change on the integrated server. */
    private static int barDoor(Minecraft mc, int cell) {
        BlockPos cc = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "cellCenter",
                new Class<?>[]{int.class}, new Object[]{cell});
        var server = mc.getSingleplayerServer();
        java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
        server.execute(() -> {
        var level = server.overworld();
        java.util.List<BlockPos> coal = new java.util.ArrayList<>();
        for (int y = level.getMinY(); y < level.getMaxY(); y++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos q = new BlockPos(cc.getX() + dx, y, cc.getZ() + dz);
                    if (level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.COAL_BLOCK)) {
                        coal.add(q);
                    }
                }
            }
        }
        for (BlockPos q : coal) {
            level.setBlockAndUpdate(q, net.minecraft.world.level.block.Blocks.BARRIER.defaultBlockState());
        }
        n.set(coal.size());
        });
        announceOpen(mc);
        return n.get();
    }

    private static void announceOpen(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        String name = mc.player.getGameProfile().name();
        server.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimCoop", "broadcast",
                new Class<?>[]{net.minecraft.server.MinecraftServer.class, net.minecraft.network.chat.Component.class},
                new Object[]{server, net.minecraft.network.chat.Component.literal(name + " opened a WITHER door!")}));
    }

    /** {@link #PREOPEN}: the door opened by the test the tick after he reached it; nothing of his may treat it as shut. */
    private static void judgePreopen(List<String> failures, String label, long mark, int cell, boolean clickedFirst, int airTick,
                                     int goTick, int openLogTick, int decideTick, int shiftAtAir, int usesWhileShut) {
        List<String> lines = LogTap.since(mark);
        // A "no wither key" said before the barriers reached him is fair; he must not stay on it once they stand.
        int lastNoKey = -1;
        int lastOpening = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("waiting at the wither door at cell " + cell + ": no wither key")) lastNoKey = i;
            if (lines.get(i).contains("the wither door at cell " + cell + " is opening (")) lastOpening = i;
        }
        boolean noKey = lastNoKey > lastOpening;
        long clicks = lines.stream().filter(l -> l.contains("opening the wither door at cell " + cell + " (click")).count();
        println(label + ": door " + cell + " air t=" + airTick + ", next warp t=" + goTick + ", open seen t=" + openLogTick
                + ", decided t=" + decideTick + ", sneak heard at the air " + shiftAtAir + ", \"no wither key\" " + noKey
                + ", clicks " + clicks + ", uses while shut " + usesWhileShut);
        if (cell < 0 || clickedFirst) {
            failures.add(label + ": the premise failed (" + (cell < 0 ? "he never reached a wither door" : "he clicked door "
                    + cell + " in the tick he reached it") + ")");
            return;
        }
        if (airTick < 0) {
            failures.add(label + ": the premise failed (door " + cell + " opened by the test was never seen open)");
            return;
        }
        if (noKey) {
            failures.add(label + ": he waited at door " + cell + " saying \"no wither key\" and never took it as opening");
        }
        if (clicks != 0) {
            failures.add(label + ": door " + cell + " opening on its own was clicked " + clicks + " time(s)");
        }
        if (goTick < 0) {
            failures.add(label + ": no warp went after door " + cell + " opened");
        }
        if (openLogTick < 0 || decideTick != openLogTick) {
            failures.add(label + ": the next trip was decided at t=" + decideTick + ", not in the tick door " + cell
                    + " was seen open (t=" + openLogTick + ")");
        }
        if (shiftAtAir != 1) {
            failures.add(label + ": the next etherwarp's sneak was not already heard when door " + cell + "'s blocks went");
        }
        if (usesWhileShut != 0) {
            failures.add(label + ": " + usesWhileShut + " item use(s) went while door " + cell + " still stood");
        }
    }

    /** A leaf mob room whose one ordinary door leads to a mob room the run reaches through open doors. */
    /**
     * The door into the unshown room K-side X is clicked open (the same path a key takes) while he is not in the room
     * before it: the sim must mark X lost at that tick, a barrier-then-air 20 ticks before the blocks go.
     */
    private static void judgeAtClick(ClientGameTestContext ctx, List<String> failures, String label, Setup setup) {
        final int cell = setup.door();
        String pre = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
        if (pre == null || !pre.split("\\|")[3].equals("false")) {
            failures.add(label + ": the premise failed (the room was already lost before the click: " + pre + ")");
            return;
        }
        boolean opened = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_DOORS, "openDoorAtCell",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, cell}));
        if (!opened) {
            failures.add(label + ": the premise failed (no shut door at cell " + cell + ")");
            return;
        }
        int lostTick = -1;
        int airTick = -1;
        boolean barrier = false;
        for (int t = 0; t < 60 && airTick < 0; t++) {
            ctx.waitTicks(1);
            int tt = t;
            String st = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
            if (lostTick < 0 && st != null && st.split("\\|")[3].equals("true")) {
                lostTick = tt;
            }
            boolean[] now = ctx.computeOnClient(mc -> {
                BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class},
                        new Object[]{cell});
                return new boolean[]{mc.level.getBlockState(c).is(net.minecraft.world.level.block.Blocks.BARRIER),
                        (Boolean) ModUnderTest.staticCall(LAYOUT, "doorShut", new Class<?>[]{int.class, boolean.class},
                                new Object[]{cell, false})};
            });
            barrier |= now[0];
            if (!now[1]) {
                airTick = tt;
            }
        }
        println(label + ": lost at tick " + lostTick + ", barrier seen " + barrier + ", blocks gone at tick " + airTick);
        if (!barrier || airTick < 0) {
            failures.add(label + ": the door did not open (barrier " + barrier + ", blocks gone at tick " + airTick + ")");
        } else if (lostTick < 0 || lostTick > 3 || airTick - lostTick < 8) {
            failures.add(label + ": the room was not judged at the click (lost at tick " + lostTick + ", blocks gone at "
                    + airTick + ")");
        }
    }

    /**
     * No Wither Key anywhere, every mob room on his side cleared, the only way on a shut wither door: the Autopilot ran,
     * said once that no key is left to get, never went to wait at the door and stopped.
     */
    private static void keyLostStop(ClientGameTestContext ctx, List<String> failures, String label, Setup setup, long mark) {
        boolean ran = false;
        int stopTick = -1;
        int waitTick = -1;
        for (int t = 0; t < 1200 && waitTick < 0 && (stopTick < 0 || t < stopTick + 160); t++) {
            ctx.waitTicks(1);
            boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
            ran |= running;
            if (stopTick < 0 && ran && !running) {
                stopTick = t;
            }
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("] waiting at the wither door at cell")
                    || l.contains("- waiting at the wither door"))) {
                waitTick = t;
            }
        }
        List<String> lines = LogTap.since(mark);
        long decided = lines.stream().filter(l -> l.contains("cannot be opened: no Wither Key and none left to get")).count();
        long said = lines.stream().filter(l -> l.contains("No wither key and none left to get")).count();
        long trips = lines.stream().filter(l -> l.contains("going to the wither door at cell")).count();
        String reason = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AS, "lastStopReason"));
        boolean runningEnd = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        String here = ctx.computeOnClient(mc -> roomNameAt(mc.player.getX(), mc.player.getZ()));
        println(label + ": ran " + ran + ", stopped at t=" + stopTick + " (\"" + reason + "\"), running at the end "
                + runningEnd + ", door wait at t=" + waitTick + ", decision line(s) " + decided + ", chat line(s) " + said
                + ", door trip(s) " + trips + ", he is in " + here);
        if (!ran) {
            failures.add(label + ": the premise failed (the Autopilot never ran)");
            return;
        }
        if (waitTick >= 0) {
            failures.add(label + ": with no Wither Key and none left to get it went to wait at the wither door (t=" + waitTick
                    + ") instead of saying so and stopping");
        }
        if (decided != 1 || said < 1) {
            failures.add(label + ": \"No wither key and none left to get\" was not said once (decision line(s) " + decided
                    + ", chat line(s) " + said + ")");
        }
        if (stopTick < 0 || runningEnd || reason == null || !reason.contains("no wither key left to get")) {
            failures.add(label + ": it did not stop for the missing key (stopped at t=" + stopTick + ", running at the end "
                    + runningEnd + ", reason \"" + reason + "\")");
        }
        if (trips != 0) {
            failures.add(label + ": it went to the wither door " + trips + " time(s) with no key to get");
        }
    }

    /**
     * With a key, the sim insta clears the shown room X at the door's click: the mod's door watch must name X as lost at
     * the door (log line and {@code KeyRooms.lostAtDoor()}), which is what the "none left to get" line then quotes.
     */
    private static void keyLostAtDoor(ClientGameTestContext ctx, List<String> failures, String label, Setup setup, long mark) {
        int clickTick = -1;
        int lostTick = -1;
        for (int t = 0; t < CASE_TICKS && lostTick < 0 && (clickTick < 0 || t < clickTick + 100); t++) {
            ctx.waitTicks(1);
            List<String> lines = LogTap.since(mark);
            if (clickTick < 0 && lines.stream().anyMatch(l -> DOOR_CLICK.matcher(l).find())) {
                clickTick = t;
            }
            if (lines.stream().anyMatch(l -> l.contains("[AutoClear] key room: " + setup.leaf()
                    + " went straight to cleared on the map"))) {
                lostTick = t;
            }
        }
        String state = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
        String named = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(KEY_ROOMS, "lostAtDoor"));
        println(label + ": door clicked at t=" + clickTick + ", recorded lost at t=" + lostTick + ", KeyRooms.lostAtDoor "
                + named + ", sim state " + state);
        if (clickTick < 0) {
            failures.add(label + ": the premise failed (the wither door into " + setup.leaf() + " was never clicked)");
            return;
        }
        if (state == null || !state.split("\\|")[3].equals("true")) {
            failures.add(label + ": the premise failed (the sim did not insta clear " + setup.leaf() + " at the click: " + state
                    + ")");
            return;
        }
        if (lostTick < 0 || !setup.leaf().equals(named)) {
            failures.add(label + ": " + setup.leaf() + " was insta cleared at its door's click and the mod did not record it"
                    + " (log line at t=" + lostTick + ", KeyRooms.lostAtDoor " + named + ")");
        }
    }

    @SuppressWarnings("unchecked")
    static Setup pick(ClientGameTestContext ctx, List<SimAutoClearTests.Room> rooms) {
        List<String> pairs = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testLeafPairs"));
        String start = ctx.computeOnClient(mc -> roomNameAt(mc.player.getX(), mc.player.getZ()));
        for (String p : pairs) {
            String[] f = p.split("\\|");
            SimAutoClearTests.Room x = find(rooms, f[0]);
            SimAutoClearTests.Room k = find(rooms, f[1]);
            if (x == null || k == null || !x.mob() || !k.mob() || x.rush() || f[1].equals(start)) {
                continue;
            }
            List<String> path = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testRoomPath",
                    new Class<?>[]{String.class, String.class}, new Object[]{start, f[1]}));
            if (start != null && !path.isEmpty() && !path.contains(f[0])) {
                return new Setup(f[0], f[1], Integer.parseInt(f[2]));
            }
        }
        return null;
    }

    /** A Wither Key in a room other than K and X, off the way to K, 10 to 38 blocks from him. */
    private static boolean dropKeyAway(ClientGameTestContext ctx, List<SimAutoClearTests.Room> rooms, Setup s) {
        String start = ctx.computeOnClient(mc -> roomNameAt(mc.player.getX(), mc.player.getZ()));
        List<String> way = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testRoomPath",
                new Class<?>[]{String.class, String.class}, new Object[]{start, s.key()}));
        for (SimAutoClearTests.Room r : rooms) {
            if (r.name().equals(s.key()) || r.name().equals(s.leaf()) || way.contains(r.name()) || r.name().endsWith("Trap") // (no warp out of one)
                    || !r.name().equals(start) && ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(KEY_ROOMS,
                    "testRoomPath", new Class<?>[]{String.class, String.class}, new Object[]{start, r.name()})).isEmpty())) {
                continue;
            }
            Vec3 at = ctx.computeOnClient(mc -> {
                int y = ((BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                        new Object[]{0})).getY();
                BlockPos c = new BlockPos(r.x(), y, r.z());
                BlockPos on = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.TeleportUtils",
                        "etherwarpableInTile", new Class<?>[]{BlockPos.class, Vec3.class},
                        new Object[]{c, Vec3.atCenterOf(c)});
                return on == null ? null : new Vec3(on.getX() + 0.5, on.getY() + 1.0, on.getZ() + 0.5);
            });
            double d = at == null ? 0 : ctx.computeOnClient(mc -> mc.player.position().distanceTo(at));
            if (d < 10 || d > 38) {
                continue;
            }
            println("key dropped in " + r.name() + " at " + BlockPos.containing(at).toShortString() + ", "
                    + Math.round(d) + " blocks from him in " + start);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                    boolean.class}, new Object[]{mc, at, false}));
            ctx.waitTicks(20);
            return true;
        }
        return false;
    }

    private static void keyLater(ClientGameTestContext ctx, List<String> failures, String label, Setup s,
                                 List<SimAutoClearTests.Placed> inK, List<SimAutoClearTests.Placed> inX, boolean pilot,
                                 long mark) {
        boolean kAliveAtTrip = false;
        int tripAt = -1;
        int t = 0;
        for (; t < CASE_TICKS; t++) {
            ctx.waitTicks(1);
            List<String> lines = LogTap.since(mark);
            if (tripAt < 0 && (indexOf(lines, "key: a Wither Key") >= 0 || indexOf(lines, "key: going for the wither") >= 0)) {
                tripAt = t;
                kAliveAtTrip = !"dead".equals(SimAutoClearTests.aliveReport(ctx, inK).get(inK.get(0).id()));
            }
            if (t > 40 && !ctx.computeOnClient(mc -> pilot ? (Boolean) ModUnderTest.staticCall(PILOT, "isOn")
                    : (Boolean) ModUnderTest.staticCall(AUTO, "isBusy"))) {
                break;
            }
        }
        List<String> lines = LogTap.since(mark);
        for (String l : lines) {
            if (l.contains("[AutoClear]") || l.contains("[AutoSecret]") || l.contains("[Autopilot]")
                    || l.contains("[Keys]") || l.contains("Wither Key") || l.contains("WITHER door")) {
                println("  log: " + l.replaceAll("^.*?(\\[AutoClear\\]|\\[AutoSecret\\]|\\[Autopilot\\]|\\[Keys\\]|\\[CHAT\\])",
                        "$1"));
            }
        }
        Map<UUID, String> x = SimAutoClearTests.aliveReport(ctx, inX);
        println(label + ": " + t + " ticks; key trip at t=" + tripAt + ", " + s.key() + "'s mob alive then " + kAliveAtTrip
                + "; X's mob " + x);
        if (tripAt < 0) {
            failures.add(label + ": no trip went for the key with the wither door the only way on");
        } else if (kAliveAtTrip) {
            failures.add(label + ": it went for the key before " + s.key() + " (no door needed) was cleared");
        }
        if (indexOf(lines, "has obtained Wither Key!") < 0 || indexOf(lines, "opened a WITHER door") < 0) {
            failures.add(label + ": the key was not obtained or the wither door not opened");
        }
        if (!"dead".equals(x.get(inX.get(0).id()))) {
            failures.add(label + ": the mob behind the door is " + x.get(inX.get(0).id()));
        }
        if (t >= CASE_TICKS) {
            failures.add(label + ": still running after " + CASE_TICKS + " ticks (stood somewhere)");
        }
    }

    private static void hurtable(ClientGameTestContext ctx, UUID id, boolean on) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var e = mc.getSingleplayerServer().overworld().getEntity(id);
            if (e != null) {
                dev.testkit.compat.McEntities.setInvulnerable(e, !on);
            }
        }));
        ctx.waitTicks(2);
    }

    /** A teammate picks the lying key up: its stand goes, the team holds one, and the server says who has it. */
    private static void mateTakesKey(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var server = mc.getSingleplayerServer();
            Map<?, ?> dropped = (Map<?, ?>) dev.testkit.gametest.mod.Mod.field("roomsim.SimKeys", "DROPPED");
            for (Object id : List.copyOf(dropped.keySet())) {
                var stand = server.overworld().getEntity((UUID) id);
                if (stand != null) {
                    stand.discard();
                }
            }
            dropped.clear();
            dev.testkit.gametest.mod.Mod.setField("roomsim.SimKeys", "witherKeys", 1);
            server.getPlayerList().broadcastSystemMessage(net.minecraft.network.chat.Component.literal(
                    "[MVP+] HxMate has obtained Wither Key!"), false);
        }));
        ctx.waitTicks(2);
    }

    private static void keyLeftThen(ClientGameTestContext ctx, List<String> failures, String label, Setup s,
                                    List<SimAutoClearTests.Placed> inK, List<SimAutoClearTests.Placed> inX, long mark) {
        boolean mate = label.equals(MATE);
        int gaveUpAt = -1;
        int tripAt = -1;
        int keyAt = -1;
        int mateAt = -1;
        int kDeadAt = -1;
        int doorAt = -1;
        int backAt = -1;
        boolean xDead = false;
        long seen = mark;
        int t = 0;
        for (; t < CASE_TICKS && !xDead; t++) {
            ctx.waitTicks(1);
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                if (l.contains("[AutoClear]") || l.contains("Wither Key") || l.contains("WITHER door")) {
                    println("  t=" + t + " " + l.replaceAll("^.*?(\\[AutoClear\\]|\\[CHAT\\])", "$1"));
                }
                if (l.contains("[AutoClear] gave up on " + s.key()) && gaveUpAt < 0) {
                    gaveUpAt = t;
                } else if (l.contains("[AutoClear] key: a Wither Key") && tripAt < 0) {
                    tripAt = t;
                } else if (l.contains("has obtained Wither Key!") && keyAt < 0) {
                    keyAt = t;
                } else if (l.contains("opened a WITHER door!") && doorAt < 0) {
                    doorAt = t;
                } else if (l.contains("[AutoClear] " + s.key() + " was given up on") && backAt < 0) {
                    backAt = t;
                }
            }
            seen = upTo;
            if (mate && mateAt < 0 && t >= 20 && s.key().equals(ctx.computeOnClient(mc ->
                    roomNameAt(mc.player.getX(), mc.player.getZ())))) {
                mateAt = t;
                mateTakesKey(ctx);
                hurtable(ctx, inK.get(0).id(), true);
                t += 4;
            }
            if (mateAt >= 0 && kDeadAt < 0 && "dead".equals(SimAutoClearTests.aliveReport(ctx, inK).get(inK.get(0).id()))) {
                kDeadAt = t;
            }
            xDead = doorAt >= 0 && t % 5 == 0 && "dead".equals(SimAutoClearTests.aliveReport(ctx, inX).get(inX.get(0).id()));
        }
        println(label + ": " + t + " ticks; " + s.key() + " given up t=" + gaveUpAt + ", its mob dead t=" + kDeadAt
                + "; teammate's pickup t=" + mateAt + "; key trip t=" + tripAt + ", key had t=" + keyAt + ", gone back to t="
                + backAt + "; door open t=" + doorAt + "; X's mob dead " + xDead);
        if (mate) {
            if (mateAt < 0 || kDeadAt < 0) {
                failures.add(label + ": the teammate never took the key, or K's mob never died: nothing was tested");
            }
            if (tripAt >= 0) {
                failures.add(label + ": a trip went for the key at t=" + tripAt + " (the teammate's pickup t=" + mateAt + ")");
            }
            if (doorAt < 0 || doorAt - kDeadAt > MATE_TICKS) {
                failures.add(label + ": the door opened at t=" + doorAt + ", want " + MATE_TICKS + " ticks from t=" + kDeadAt);
            }
        } else {
            if (gaveUpAt < 0) {
                failures.add(label + ": " + s.key() + " was never given up: nothing was tested");
            } else if (tripAt < gaveUpAt || keyAt < tripAt) {
                failures.add(label + ": the left key was not fetched once its door was next (trip t=" + tripAt + ", had t="
                        + keyAt + ", given up t=" + gaveUpAt + ")");
            }
            if (backAt >= 0) {
                failures.add(label + ": it went back to " + s.key() + " at t=" + backAt + " with the key lying in view, in hand"
                        + " or just spent on the door");
            }
        }
        if (doorAt < 0 || !xDead) {
            failures.add(label + ": the wither door never opened or the mob behind it lives");
        }
    }

    private static int indexOf(List<String> lines, String part) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
    }

    private static SimAutoClearTests.Room find(List<SimAutoClearTests.Room> rooms, String name) {
        return rooms.stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
    }

    /** The tick to start the per-tick trace: two before the sim's barriers usually go (19 ticks after they come). */
    private static int airTickGuess(int barrierTick) {
        return barrierTick + 17;
    }

    private static String roomNameAt(double x, double z) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                new Object[]{x, z});
        return r < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
    }

    private static void stopAll(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
            }
            ModUnderTest.staticCall(AUTO, "cancel");
        });
    }

    static void println(String s) {
        System.out.println("[" + TAG + "] " + s);
    }
}
