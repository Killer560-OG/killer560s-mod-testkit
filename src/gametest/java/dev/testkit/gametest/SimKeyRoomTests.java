package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1020-sim-ac-keyroom</b> (mod autoclear-keys-1020; killer560, 2026-10-20: "for any auto clear it needs to be very
 * careful about etherwarping into the room before any unopened wither door too early or too fast. Any room before a wither
 * door is insta cleared, then you can no longer get a wither key. Once the wither door is opened, it is no issue at all.").
 *
 * <p>A generated sim F7 with clear-on-entry off. A leaf mob room X (one door, an ordinary one) gets its door turned into a
 * shut wither door ({@code SimDoors.witherDoorsAround}), which makes the room on its other side, K, the room in front of
 * the wither door: the key room. The sim is told K holds the Wither Key ({@code SimKeyRoom.armForTest}): judged on the sim
 * SERVER from the player's own positions, a first entry into K by a teleport insta clears it and loses the key (what the
 * insta-clear tracker's evidence has Hypixel do: 13 of 15 etherwarps into an undiscovered room, 15 of 74 into an unopened
 * one); a first entry on foot leaves it to clear when its starred mob dies, and its Wither Key then drops there. One more
 * mob room O, reachable without crossing K, is a room nothing guards. Every other mob room is marked cleared. A starred
 * zombie stands in each of K, O and X.
 *
 * <ol>
 *   <li><b>control</b> - the key-room rule switched off ({@code KeyRooms.testSetEnabled(false)}): Auto Clear etherwarps into
 *       K as into any room, the sim insta clears it and the key is lost, and no key is ever picked up. This case FAILS the
 *       scenario if it does not happen: without it, a pass of the next case would prove nothing.</li>
 *   <li><b>keyroom</b> - the rule on (a fresh floor): (a) K is entered on foot, never by a teleport, and not insta cleared;
 *       (b) K is cleared by its mob's death; (c) its Wither Key drops and is picked up ("has obtained Wither Key!"), the
 *       wither door is clicked open with it and X behind it is cleared; (d) O is still reached by an etherwarp trip ("trip
 *       to room O"), with no key-room walk for it - every room the rule does not cover goes on as before. The counters
 *       ({@code keyRoomWalkIns}, {@code keyRoomApproachTrips}) must move.</li>
 * </ol>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimKeyRoomTests implements FabricClientGameTest {

    private static final String NAME = "1020-sim-ac-keyroom";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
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
    private static final int CASE_TICKS = 3600;
    /** The last phase: the key room handed over (clearRoom, as Auto Secret and Autopilot do) instead of a whole clear. */
    private static boolean handover;
    /** The handover's key lies out of pickup range: left for the door, not walked to. */
    private static boolean handoverFar;

    /** The rooms of one case: the leaf behind the wither door, the key room in front of it, an unguarded one. */
    record Setup(String leaf, String key, String other, int door) {
    }

    /** 1216-sim-ac-keyledge: he starts on a pillar near the key room's door, with no way down on foot. */
    private static boolean ledge;
    /** 1228-sim-ac-keyroom-shownwalk: the map shows the key room as discovered while he walks toward its door. */
    private static boolean shown;

    /** Only the shown phase, as its own case {@code name}. */
    static void runShown(ClientGameTestContext ctx, String name) {
        shown = true;
        try {
            run(ctx, name, false);
        } finally {
            shown = false;
        }
    }

    /** The sim's armed room {@code name} reads as discovered from now on, as Hypixel's map item does. */
    private static void showOnMap(String name) {
        try {
            var armed = dev.testkit.gametest.mod.Mod.cls("roomsim.SimKeyRoom").getDeclaredField("ARMED");
            armed.setAccessible(true);
            Object room = ((Map<?, ?>) armed.get(null)).get(name.toLowerCase(Locale.ROOT));
            var discovered = room.getClass().getDeclaredField("discovered");
            discovered.setAccessible(true);
            discovered.setBoolean(room, true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, NAME, false);
    }

    /** {@code ledgeOnly}: only the ledge phase, as its own case {@code name} (SimAcKeyLedge1216Tests). */
    static void run(ClientGameTestContext ctx, String name, boolean ledgeOnly) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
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
        // An earlier case can leave mobs on (SimMobFloor, SimLiveMobs): rooms marked cleared below keep them alive, and
        // Auto Clear then counts them as the key room's wanderers. Turning live mobs off puts back the clear-on-entry
        // they saved, so clear-on-entry goes off after.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                new Object[]{false}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{0, 1.0, false, true}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            if (ledgeOnly) {
                ledge = true;
                withRetry(ctx, failures, "ledge", true);
            } else if (shown) {
                withRetry(ctx, failures, "shown", true);
            } else {
            withRetry(ctx, failures, "control", false);
            withRetry(ctx, failures, "keyroom", true);
            handover = true;
            // The key drops under him (the pickup line comes at once) and the map's clear trails it by 5 ticks, as on Hypixel.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "dropFarForTest", new Class<?>[]{double.class},
                    new Object[]{-1.0}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "clearLagForTest", new Class<?>[]{int.class},
                    new Object[]{5}));
            withRetry(ctx, failures, "handover", true);
            // The key lying 6 blocks off (left lying, fetched when its door is next); the clear trails by 40 ticks.
            handoverFar = true;
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "dropFarForTest", new Class<?>[]{double.class},
                    new Object[]{6.0}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "clearLagForTest", new Class<?>[]{int.class},
                    new Object[]{40}));
            withRetry(ctx, failures, "handover-far", true);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ledge = false;
            handover = false;
            handoverFar = false;
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOMS, "testSetEnabled", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "dropFarForTest", new Class<?>[]{double.class},
                    new Object[]{0.0}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "clearLagForTest", new Class<?>[]{int.class},
                    new Object[]{0}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "disarm"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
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
        if (!failures.isEmpty()) {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    /**
     * A case whose floor turned out not to fit (the premise: one wither door, K the only key room besides ones nothing
     * here goes to) is run again on a fresh floor, up to three floors; any other failure counts at once.
     */
    private static void withRetry(ClientGameTestContext ctx, List<String> failures, String label, boolean rule) {
        for (int i = 1; i <= 3; i++) {
            List<String> mine = new ArrayList<>();
            oneCase(ctx, mine, label, rule);
            boolean premise = !mine.isEmpty() && mine.stream().allMatch(f -> f.contains("the premise failed"));
            if (!premise || i == 3) {
                failures.addAll(mine);
                return;
            }
            println(label + ": " + mine + " - a fresh floor (" + (i + 1) + " of 3)");
        }
    }

    private static void oneCase(ClientGameTestContext ctx, List<String> failures, String label, boolean rule) {
        // ---- a floor with a leaf mob room whose one door leads to another mob room, and a third mob room off that way ----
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
            failures.add(label + ": no generated floor in 8 had a leaf mob room off another mob room and a third mob room");
            return;
        }
        final Setup setup = s;

        // ---- loadout: AOTV for the trips, Hyperion; no key of any kind ----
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
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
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
        // On for the premise check (the control turns it off only after it, and a case before may have left it off).
        ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOMS, "testSetEnabled", new Class<?>[]{boolean.class},
                new Object[]{true}));

        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);

        // ---- every other mob room cleared ----
        // The ledge phase: the unguarded room cleared too, so the first trip is the one into the key room.
        List<String> keep = ledge ? List.of(setup.leaf(), setup.key()) : List.of(setup.leaf(), setup.key(), setup.other());
        for (SimAutoClearTests.Room r : rooms) {
            if (r.mob() && !keep.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(5);

        // ---- the wither door, the mobs, the key room ----
        int doors = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, setup.leaf()}));
        ctx.waitTicks(40);
        List<SimAutoClearTests.Placed> placed = new ArrayList<>();
        for (String name : keep) {
            SimAutoClearTests.Room r = rooms.stream().filter(x -> x.name().equals(name)).findFirst().orElseThrow();
            placed.addAll(SimAutoClearTests.spawnIn(ctx, r, 1, false));
        }
        ctx.waitTicks(30);
        @SuppressWarnings("unchecked")
        List<String> guards = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testGuards"));
        boolean armed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_KEY_ROOM, "armForTest",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, setup.key()}));
        println(label + ": " + doors + " wither door(s) round " + setup.leaf() + "; key room " + setup.key() + ", unguarded "
                + setup.other() + "; guards " + guards + "; sim key room armed " + armed + "; placed " + placed);
        String keyGuard = setup.key() + "|" + setup.door() + "|wither|false";
        if (doors != 1 || !guards.contains(keyGuard) || !armed || placed.size() != keep.size()) {
            failures.add(label + ": the premise failed (" + doors + " wither door(s), guards " + guards + ", wanted "
                    + keyGuard + ", armed " + armed + ", " + placed.size() + " mob(s) placed)");
            return;
        }
        for (String g : guards) {
            if (g.startsWith(setup.other() + "|")) {
                failures.add(label + ": the premise failed - " + setup.other() + " is a key room too (" + g + ")");
                return;
            }
        }
        if (!rule) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOMS, "testSetEnabled", new Class<?>[]{boolean.class},
                    new Object[]{false}));
        }

        // ---- Auto Clear: Any Mob Room, Hyperion ----
        int doors0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "doorsRemaining"));
        int walkIns0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "keyRoomWalkIns"));
        int trips0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "keyRoomApproachTrips"));
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.set(cfg, "setPickUpKeys", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        if (ledge && !onLedge(ctx, setup, failures)) {
            return;
        }
        long mark = LogTap.mark();
        PacketWatch.start();
        if (handover) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                    java.util.function.Consumer.class}, new Object[]{setup.key(), (Runnable) () -> { },
                    (java.util.function.Consumer<String>) why -> { }}));
        } else {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        }
        int pickedAt = -1;
        int leftAt = -1;
        int droppedAt = -1;
        boolean finished = false;
        int ticks = 0;
        int waitingSince = -1;
        int shownAt = -1;
        for (int t = 0; t < CASE_TICKS; t++) {
            ctx.waitTicks(1);
            ticks = t + 1;
            if (shown && shownAt < 0) {
                for (String l : LogTap.since(mark)) {
                    if (l.contains("[AutoClear] key room: walking into " + setup.key() + " ")) {
                        shownAt = t;
                        ctx.runOnClient(mc -> showOnMap(setup.key()));
                        break;
                    }
                }
            }
            if (handover) {
                for (String l : LogTap.since(mark)) {
                    if (droppedAt < 0 && l.contains("its Wither Key drops at")) {
                        droppedAt = t;
                    }
                    if (pickedAt < 0 && (l.contains("[AutoClear] key: Wither Key #") && l.contains("picked up")
                            || l.contains("[AutoClear] key: a key was picked up in "))) {
                        pickedAt = t;
                    }
                    if (leftAt < 0 && (l.contains("[AutoClear] " + setup.key() + ": every starred mob seen here is dead")
                            || l.contains("[AutoClear] done: " + setup.key() + " cleared"))) {
                        leftAt = t;
                    }
                }
                if (leftAt >= 0) {
                    break;
                }
            }
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "isBusy"))) {
                finished = true;
                break;
            }
            if (!rule && waitingSince < 0) {
                for (String l : LogTap.since(mark)) {
                    if (l.contains("with no key - waiting")) {
                        waitingSince = t;
                        break;
                    }
                }
            }
            if (waitingSince >= 0 && t - waitingSince > 60) {
                break;   // control: at the door with no key, as without the rule; nothing more will happen
            }
            if (t % 200 == 199) {
                println(label + " t=" + (t + 1) + ": " + ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "status")));
            }
        }
        if (!finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        }
        PacketWatch.stop();
        if (handover && handoverSetupFailed(ctx, failures, label, setup, mark, droppedAt, pickedAt, leftAt)) {
            return;
        }
        if (handoverFar) {
            println("handover-far: key dropped at tick " + droppedAt + ", picked up at " + pickedAt + ", room left at "
                    + leftAt);
            if (droppedAt < 0 || leftAt < 0 || leftAt - droppedAt > 2 || pickedAt >= 0) {
                failures.add("handover-far: the key room was not left on the drop with its far key lying (drop "
                        + droppedAt + ", picked " + pickedAt + ", left " + leftAt + ")");
                return;
            }
            fetchedForDoor(ctx, failures);
            return;
        }
        if (handover) {
            println("handover: key picked up at tick " + pickedAt + ", room left at tick " + leftAt);
            if (pickedAt < 0) {
                failures.add("handover: Auto Clear never logged the Wither Key pickup (nothing ran)");
            } else if (leftAt < 0 || leftAt - pickedAt > 1) {
                failures.add("handover: the key room was not left on the pickup tick or the next (pickup " + pickedAt
                        + ", left " + leftAt + ") - it waited for the map's clear");
            }
            return;
        }
        int uses = PacketWatch.itemUses();
        int interacts = PacketWatch.entityInteracts();
        int walkIns = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "keyRoomWalkIns")) - walkIns0;
        int trips = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "keyRoomApproachTrips")) - trips0;
        String state = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
        int doorsLeft = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "doorsRemaining"));
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, placed);
        List<SimAutoClearTests.Room> after = SimAutoClearTests.floor(ctx);

        String lastLine = null;
        boolean keyObtained = false;
        boolean keyPicked = false;
        boolean doorClicked = false;
        boolean doorOpened = false;
        boolean otherTrip = false;
        boolean otherWalk = false;
        boolean keyWalk = false;
        boolean insta = false;
        boolean diedFirst = false;
        boolean onFoot = false;
        boolean dropped = false;
        boolean noFootWay = false;
        boolean gaveUp = false;
        boolean walkCut = false;
        for (String l : LogTap.since(mark)) {
            walkCut |= l.contains("[AutoClear] key room: the map shows " + setup.key() + " at ");
            noFootWay |= l.contains("[AutoClear] key room: no way on foot from") && l.contains(setup.key());
            gaveUp |= l.contains("the key room " + setup.key() + " cannot be walked into");
            if (l.contains("[AutoClear]") || l.contains("Sim key room") || l.contains("Wither Key") || l.contains("WITHER door")
                    || l.contains("[Sim] room cleared")) {
                println("  log: " + l.replaceAll("^.*?(\\[AutoClear\\]|\\[Sim\\]|Sim key room|\\[CHAT\\])", "$1"));
            }
            keyObtained |= l.matches(".*\\b[A-Za-z0-9_]{1,16} has obtained Wither Key!.*");
            keyPicked |= l.contains("[AutoClear] key: Wither Key #") && l.contains("picked up");
            doorClicked |= l.contains("clicked wither door");
            doorOpened |= l.contains("opened a WITHER door!");
            // Reached by an etherwarp: a room trip, or the room's clock line counting a trip with warp uses in it.
            otherTrip |= l.contains("[AutoClear] trip to room " + setup.other() + " ")
                    || l.contains("[AutoClear] trip to room " + setup.other() + ":")
                    || l.matches(".*\\[AutoClear\\] room time: " + java.util.regex.Pattern.quote(setup.other())
                    + " .*trips [1-9][0-9]* \\([0-9]+ ticks, [1-9][0-9]* warp use.*");
            otherWalk |= l.contains("[AutoClear] key room: walking into " + setup.other() + " ");
            keyWalk |= l.contains("[AutoClear] key room: walking into " + setup.key() + " ");
            insta |= l.contains("Sim key room: " + setup.key() + " insta cleared");
            onFoot |= l.contains("Sim key room: " + setup.key() + " entered on foot");
            boolean died = l.contains("Sim key room: " + setup.key() + "'s last starred mob died");
            diedFirst |= died && !insta;
            dropped |= died;
            if (l.contains("[AutoClear] done:") || l.contains("[AutoClear] stopped:")) {
                lastLine = l.replaceAll("^.*\\[AutoClear\\] ", "");
            }
        }
        println(String.format(Locale.ROOT, "%s: %s after %d ticks; uses %d, entity interactions %d; key room state %s; "
                        + "walk-ins %d, door trips %d; sim: insta %s, on foot %s, key dropped %s; key obtained %s, picked %s;"
                        + " door clicked %s, opened %s, wither doors left %d; %s by trip %s, by key walk %s; mobs %s; last %s",
                label, finished ? "finished" : "stopped", ticks, uses, interacts, state, walkIns, trips, insta, onFoot, dropped,
                keyObtained, keyPicked, doorClicked, doorOpened, doorsLeft, setup.other(), otherTrip, otherWalk, alive,
                lastLine));
        String[] st = state == null ? new String[0] : state.split("\\|");
        String enteredBy = st.length > 2 ? st[2] : null;
        boolean lost = st.length > 3 && st[3].equals("true");
        boolean keyDropped = st.length > 4 && st[4].equals("true");
        if (interacts > 0) {
            failures.add(label + ": " + interacts + " entity interaction packet(s)");
        }
        if (uses == 0) {
            failures.add(label + ": no use-item packet at all - nothing ran");
        }
        // A one-mob key room can die to the arrival cast before the insta clear's 3 ticks: then there was no key to lose.
        if (!rule && diedFirst) {
            failures.add("control: the premise failed - " + setup.key() + "'s mob died before the insta clear");
            return;
        }
        if (!rule) {
            // The control must show the loss the rule is there to prevent, or the next case proves nothing.
            if (!"teleport".equals(enteredBy) || !lost || !insta) {
                failures.add("control: without the rule " + setup.key() + " was not insta cleared by an etherwarp (entered by "
                        + enteredBy + ", lost " + lost + ") - the scenario cannot tell the rule's work apart");
            }
            if (keyObtained || keyDropped) {
                failures.add("control: a Wither Key dropped or was obtained with the key room insta cleared");
            }
            if (walkIns != 0) {
                failures.add("control: " + walkIns + " key-room walk(s) with the rule off");
            }
            return;
        }
        // (a) never warped into, not insta cleared
        if (shown) {
            println("shown: the map showed " + setup.key() + " at tick " + shownAt + ", the walk ended there " + walkCut
                    + ", entered by " + enteredBy);
            if (shownAt < 0 || !walkCut) {
                failures.add("shown: he walked on although the map showed " + setup.key() + " (shown at tick " + shownAt + ")");
            }
            if (lost || insta) {
                failures.add("shown: " + setup.key() + " was insta cleared, its key is lost");
            }
        } else if (!"walk".equals(enteredBy) || lost || insta) {
            failures.add("keyroom: " + setup.key() + " was entered by " + enteredBy + (lost || insta ? " and insta cleared -"
                    + " the key is lost" : ""));
        }
        if (!shown && !onFoot || !keyWalk || walkIns < 1) {
            failures.add("keyroom: no walk into " + setup.key() + " (sim on foot " + onFoot + ", walk line " + keyWalk
                    + ", walk-ins " + walkIns + ")");
        }
        // (b) cleared by its mob
        for (SimAutoClearTests.Placed p : placed) {
            if (!"dead".equals(alive.get(p.id()))) {
                failures.add("keyroom: the starred mob in " + p.room() + " is " + alive.get(p.id()));
            }
        }
        for (SimAutoClearTests.Room r : after) {
            if (keep.contains(r.name()) && !r.cleared()) {
                failures.add("keyroom: " + r.name() + " never read cleared");
            }
        }
        // (c) the key: dropped, obtained, the door opened with it, the room behind it cleared
        if (!keyDropped || !dropped) {
            failures.add("keyroom: " + setup.key() + "'s Wither Key never dropped");
        }
        // The obtained line is the server's; Auto Clear's own pickup trip is only needed when the key drops out of reach.
        if (!keyObtained) {
            failures.add("keyroom: the Wither Key was not picked up (no 'has obtained Wither Key!' line; Auto Clear's"
                    + " pickup trip " + keyPicked + ")");
        }
        // The server's own line (SimDoors.doorsRemaining keeps a door registered after it opens).
        if (!doorClicked || !doorOpened) {
            failures.add("keyroom: the wither door was not opened with the key (clicked " + doorClicked + ", opened line "
                    + doorOpened + "; " + doorsLeft + " of " + doors0 + " sim doors registered)");
        }
        if (ledge) {
            // He started on the pillar: the first foot plan found no way, then the near-side stand and a walk in.
            if (!noFootWay) {
                failures.add("ledge: the premise failed - no 'no way on foot' line from the pillar");
            }
            if (gaveUp) {
                failures.add("ledge: " + setup.key() + " was given up from the pillar, never tried from its door's near side");
            }
        }
        // (d) the unguarded room still by an etherwarp trip, no key-room walk for it
        if (!ledge && (!otherTrip || otherWalk)) {
            failures.add("keyroom: " + setup.other() + " (no key in it) was not reached as before (trip line " + otherTrip
                    + ", key-room walk " + otherWalk + ")");
        }
        if (!finished || lastLine == null || !lastLine.contains("nothing left")) {
            failures.add("keyroom: did not finish with 'nothing left' (" + lastLine + ")");
        }
    }

    /**
     * A leaf mob room X whose one (ordinary) door leads to a mob room K, neither the room he stands in nor the Entrance,
     * and a third mob room O whose room path from him does not cross K or X. Null when the floor has none.
     */
    @SuppressWarnings("unchecked")
    /**
     * The handover parts test leaving on the key's drop, so a floor where no such drop happened is run again. The walk
     * into the key room is the "keyroom" part's to prove.
     */
    private static boolean handoverSetupFailed(ClientGameTestContext ctx, List<String> failures, String label, Setup setup,
            long mark, int droppedAt, int pickedAt, int leftAt) {
        if (pickedAt >= 0) {
            return false;
        }
        ctx.waitTicks(5);
        boolean walked = false;
        boolean insta = false;
        boolean obtained = false;
        boolean roamed = false;
        boolean roamedBeforeDrop = false;
        for (String l : LogTap.since(mark)) {
            walked |= l.contains("[AutoClear] key room: walked into " + setup.key() + " at");
            insta |= l.contains("Sim key room: " + setup.key() + " insta cleared");
            obtained |= l.contains("has obtained Wither Key!");
            roamed |= l.contains("[AutoClear] roam ");
            roamedBeforeDrop |= roamed && l.contains("its Wither Key drops at");
        }
        String why = null;
        if (walked && insta) {
            // The sim looks once a server tick: a slow one takes the walk in and the next warp together.
            why = "the sim never saw him walk in and insta cleared the room";
        } else if (handoverFar && roamedBeforeDrop && leftAt - droppedAt > 2) {
            // The sim drops on its 10-tick clear pass (Hypixel: on the death), with a roam already in the air.
            why = "the key dropped during a warp (drop " + droppedAt + ", left " + leftAt + ")";
        } else if (!handoverFar && droppedAt >= 0 && !obtained) {
            why = "the key dropped behind him, mid-warp, and was never his (drop " + droppedAt + ", left " + leftAt + ")";
        }
        if (why != null) {
            failures.add(label + ": the premise failed - " + why);
        }
        return why != null;
    }

    /** The key the handover left lying is fetched by the next run, and opens the door it is for. */
    private static void fetchedForDoor(ClientGameTestContext ctx, List<String> failures) {
        ctx.waitTicks(100);   // the map shows the key room cleared first: only the door sends him back
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        boolean picked = false;
        boolean opened = false;
        for (int t = 0; t < CASE_TICKS && !(picked && opened); t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                picked |= l.contains("[AutoClear] key: Wither Key #") && l.contains("picked up");
                opened |= l.contains("the server took the key");
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        println("handover-far: the left key fetched " + picked + ", its door opened " + opened);
        if (!picked || !opened) {
            failures.add("handover-far: the key left lying was not fetched for its door (picked " + picked
                    + ", opened " + opened + ")");
        }
    }

    private static Setup pick(ClientGameTestContext ctx, List<SimAutoClearTests.Room> rooms) {
        List<String> pairs = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testLeafPairs"));
        String here = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int cur = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
            return (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{cur});
        });
        List<String> guarded = new ArrayList<>();
        for (String g : ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS, "testGuards"))) {
            guarded.add(g.split("\\|")[0]);   // already a key room (the blood door's, say): not the unguarded one
        }
        List<String> mob = new ArrayList<>();
        for (SimAutoClearTests.Room r : rooms) {
            // Trap rooms are left out of tests until the owner says otherwise (CLAUDE.md).
            if (r.mob() && !r.cleared() && !r.name().contains("Trap") && !"TRAP".equalsIgnoreCase(r.type())) {
                mob.add(r.name());
            }
        }
        for (String p : pairs) {
            String[] f = p.split("\\|");
            String leaf = f[0];
            String key = f[1];
            if (!mob.contains(leaf) || !mob.contains(key) || leaf.equals(here) || key.equals(here)) {
                continue;
            }
            for (String other : mob) {
                if (other.equals(leaf) || other.equals(key) || other.equals(here) || guarded.contains(other)) {
                    continue;
                }
                List<String> way = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(KEY_ROOMS,
                        "testRoomPath", new Class<?>[]{String.class, String.class}, new Object[]{here, other}));
                if (!way.isEmpty() && !way.contains(key) && !way.contains(leaf)) {
                    return new Setup(leaf, key, other, Integer.parseInt(f[2]));
                }
            }
        }
        return null;
    }

    /**
     * Puts him on a 10-high stone pillar 6 blocks out from the key room's door on the side he comes from (the way-in
     * door of the room path from where he stands): within KEY_WALK_FROM of the door, and higher than any drop a walk
     * takes. False (a premise failure added) when no such spot is found.
     */
    private static boolean onLedge(ClientGameTestContext ctx, Setup setup, List<String> failures) {
        int[] at = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            Class<?> lc = layout.getClass();
            int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
            int k = (Integer) ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearTargets", "roomByName",
                    new Class<?>[]{lc, String.class}, new Object[]{layout, setup.key()});
            if (here < 0 || k < 0) {
                return null;
            }
            List<?> path = (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.DungeonMapPathfinder",
                    "findPath", new Class<?>[]{lc, int.class, int.class, boolean.class}, new Object[]{layout, here, k, false});
            if (path == null || path.size() < 2) {
                return null;
            }
            int door = (Integer) ModUnderTest.call(path.get(path.size() - 2), "door", new Class<?>[]{}, new Object[]{});
            int cell = (Integer) ModUnderTest.staticCall(KEY_ROOMS, "sideCell", new Class<?>[]{lc, int.class, int.class},
                    new Object[]{layout, door, k});
            if (door < 0 || cell < 0) {
                return null;
            }
            int grid = 11;
            int dx = cell % grid - door % grid;
            int dz = cell / grid - door / grid;
            BlockPos gap = ((BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class},
                    new Object[]{door})).below();
            return new int[]{gap.getX() - dx * 6, gap.getY(), gap.getZ() - dz * 6, door};
        });
        if (at == null) {
            failures.add("ledge: the premise failed - no way-in door of " + setup.key() + " on the room path");
            return false;
        }
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var lvl = server.overworld();
                for (int y = 1; y <= 13; y++) {
                    lvl.setBlock(new BlockPos(at[0], at[1] + y, at[2]), y <= 10
                            ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()
                            : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(at[0] + 0.5, at[1] + 11, at[2] + 0.5);
                }
                done.set(sp != null);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
        ctx.waitTicks(20);
        double y = ctx.computeOnClient(mc -> mc.player.getY());
        boolean ground = ctx.computeOnClient(mc -> mc.player.onGround());
        println("ledge: pillar at " + at[0] + "," + at[2] + " (door " + at[3] + ", gap y " + at[1] + "); he stands at y "
                + y + ", on ground " + ground);
        if (!ground || Math.abs(y - (at[1] + 11)) > 0.1) {
            failures.add("ledge: the premise failed - not standing on the pillar (y " + y + ", on ground " + ground + ")");
            return false;
        }
        return true;
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
