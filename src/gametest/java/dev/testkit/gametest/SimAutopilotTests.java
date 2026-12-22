package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static dev.testkit.gametest.SimKit.solid;

/**
 * 141-sim-autopilot: Dungeon Autopilot (mod 2026-10-06, cheat build) on a generated sim F7, judged on what it did.
 *
 * <p>One floor. Mob rooms: R on the Blood Rush Split path, O1 and O2 off it, one starred zombie each (every other mob room
 * is marked cleared, as the map would show it). Routes are SEEDED for O1 and two secret rooms S1/S2 (102's one-node
 * ROTATE start node). Score Calculator on, Auto Puzzles off (the sim's puzzles are 93-solve's business). Three runs:
 * <ol>
 *   <li><b>party</b> - Run Mode Party, a teammate "in" O2 ({@code testSetTeammateRooms}). While any route is left the
 *       pick is a route; the clears come after; O2 is never cleared (its zombie stays alive); it never touches the blood
 *       door and stops "nothing left".</li>
 *   <li><b>solo</b> - Run Mode Solo, R's zombie back. Every pick is the best score per second of what it logged; R and
 *       O2 are cleared; with nothing left it goes to the blood door, opens it (the sim's blood door needs no key), and
 *       stops handing back for the blood camp.</li>
 *   <li><b>blood first</b> - the blood door shut again (its blocks put back) and R's and O1's zombies back, Solo +
 *       Blood First: the first pick is R (the rush path), then the blood door, BEFORE anything off the path.</li>
 * </ol>
 * Each run must have moved him and ended by itself. Only when named (several minutes).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutopilotTests implements FabricClientGameTest {

    private static final String NAME = "141-sim-autopilot";
    /** Runs in 141's world after blood first, so naming it alone runs 141's setup too (train lanes run it alone). */
    private static final String DOOR_OUT = "1115-acslow2-doorout";
    private static boolean doorOut;
    /** The shared Status HUD on an Autopilot run ({@link StatusHudCase}); same world setup as 141. */
    static final String HUD_CASE = "147-sim-autostatus-hud";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String ROOM_STATUS = "com.killer560.hub.livemap.RoomStatus";
    private static final String TELEPORT_UTILS = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AUTO_CLEAR = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CLEAR_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SCORE_CONFIG = "com.killer560.hub.scorecalc.ScoreCalculatorConfig";
    /** Score Calculator as this case found it; put back in the finally, so later cases see a fresh config. */
    private static boolean scoreWasOn;
    private static final int GRID = 11;
    private static final int CASE_TICKS = 20 * 240;

    /** "pick CLEAR Mushroom 4.67/9.0s=0.519" and each "; "-separated ranked entry. */
    private static final Pattern CAND = Pattern.compile("(SECRET|CLEAR|PUZZLE|EXPLORE|KEY) (.+?) (-?[\\d.]+)/([\\d.]+)s=(-?[\\d.]+)((?: \\([a-z -]+\\))*)$");   // "(teammate)", "(go-back)"

    record Room(String name, String type, boolean mob, boolean cleared, boolean rush, int x, int z) {
        static Room parse(String line) {
            String[] p = line.split("\\|");
            return new Room(p[0], p[1], p[2].equals("1"), p[3].equals("1"), p[4].equals("1"),
                    Integer.parseInt(p[5]), Integer.parseInt(p[6]));
        }
    }

    /** RoomStatus's view: id, name, type, unfound, main tile. */
    record Status(int id, String name, String type, int unfound, int mainTile) {
    }

    private record Cand(String kind, String room, double gain, double seconds, double rate, boolean teammate) {
        static Cand parse(String s) {
            Matcher m = CAND.matcher(s.trim());
            if (!m.find()) {
                return null;
            }
            return new Cand(m.group(1), m.group(2), Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)),
                    Double.parseDouble(m.group(5)), m.group(6).contains("(teammate)"));
        }
    }

    /** One logged decision: the pick (null for a door/finish line), every ranked candidate, and the tour it planned
     *  (mod ac-optimize-1015: the order of the tier's candidates; empty when the pick was by rate alone). */
    private record Decision(Cand pick, List<Cand> ranked, String line, List<String> tour) {
    }

    static final class Result {
        double travelled;
        int ticks;
        boolean finished;
        String stopReason;
        List<String> log = new ArrayList<>();
        List<Decision> decisions = new ArrayList<>();
        /** The Auto Routes Progress HUD's rows, sampled every 5 ticks of the run. */
        List<List<String>> hud = new ArrayList<>();
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Scenario.skip(LOGIC)) {
            ModUnderTest.require("killer560smod");
            logicCase(ctx);
        }
        if (!Scenario.skip(ETA_LOGIC)) {
            ModUnderTest.require("killer560smod");
            etaLogicCase(ctx);
        }
        doorOut = Scenario.named(DOOR_OUT) && !Scenario.legitSkip(DOOR_OUT);
        boolean named = !Scenario.skip(NAME);
        boolean mainCase = named || doorOut;
        boolean hudCase = !Scenario.skip(HUD_CASE);
        if (System.getProperty("testkit.scenario", "").isBlank() || !mainCase && !hudCase) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Dungeon Autopilot drives Auto Clear: cheat build only
            Scenario.skipped(NAME, "Autopilot is cheat build only");
            Scenario.skipped(HUD_CASE, "Autopilot is cheat build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            scoreWasOn = ModUnderTest.getBoolean(ModUnderTest.config(SCORE_CONFIG), "isEnabled");
            ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", true);
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setDoPuzzles", true);
            setStatusHud(as);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));

        List<String> failures = new ArrayList<>();
        // This case clears mob rooms by killing their mobs, and judges which rooms got cleared: the sim's "every room
        // counts as cleared on entry" (mod main, 2026-10-14) clears any room a trip passes through and is turned off here.
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "setClearRoomsOnEntry",
                new Class<?>[]{boolean.class}, new Object[]{false}));
        List<String> hudFailures = new ArrayList<>();
        boolean inHud = false;
        try {
            if (mainCase) {
                body(ctx, failures);
            }
            if (hudCase) {
                inHud = true;
                SimRows.begin(HUD_CASE);
                StatusHudCase.run(ctx, hudFailures);
            }
        } catch (Throwable t) {
            SimRows.threw(inHud ? hudFailures : failures, t);
            if (hudCase && !inHud) {
                hudFailures.add("never ran: the main case threw first");
            }
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "setClearRoomsOnEntry",
                    new Class<?>[]{boolean.class}, new Object[]{true}));
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                ModUnderTest.staticCall(AS, "testSetTeammateRooms", new Class<?>[]{java.util.Collection.class},
                        new Object[]{null});
                ModUnderTest.staticCall(AUTO_CLEAR, "cancel");
                ModUnderTest.set(ModUnderTest.config(AUTO_CLEAR_CONFIG), "setEnabled", false);
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", scoreWasOn);
            });
            writeRoutes(ctx, Map.of());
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
        for (String f : failures) {
            println("FAIL: " + f);
        }
        for (String f : hudFailures) {
            println("FAIL: " + HUD_CASE + ": " + f);
        }
        if (hudCase) {
            SimRows.row(HUD_CASE, hudFailures);
        }
        if (named) {
            SimRows.row(NAME, failures);
        } else if (!failures.isEmpty()) {
            // Only the inner case was named: what is left is the shared floor's own failure, which it does not own.
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        if (failures.isEmpty() && hudFailures.isEmpty()) {
            println("PASS");
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        // ---- a floor with a mob room on the blood rush, two off it, and two more secret rooms ----------------------
        List<Room> rooms = null;
        Room rush = null;
        List<Room> off = new ArrayList<>();
        List<Status> secretRooms = new ArrayList<>();
        for (int attempt = 1; attempt <= 4; attempt++) {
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
            awaitFloorChunks(ctx);
            rooms = floor(ctx);
            rush = null;
            off.clear();
            Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
            List<Room> offAll = new ArrayList<>();
            for (Room r : rooms) {
                if (strands(r.name())) {
                    continue;
                }
                if (r.mob() && !r.cleared() && r.rush() && rush == null) {
                    rush = r;
                } else if (r.mob() && !r.cleared() && !r.rush()) {
                    offAll.add(r);
                }
            }
            offAll.sort((a, b) -> Double.compare(dist(me, a), dist(me, b)));
            for (int i = 0; i < Math.min(2, offAll.size()); i++) {
                off.add(offAll.get(i));
            }
            secretRooms.clear();
            // Any other room with secrets (most are mob rooms too; those are marked cleared, so only their route counts).
            List<String> taken = new ArrayList<>();
            if (rush != null) {
                taken.add(rush.name());
            }
            off.forEach(o -> taken.add(o.name()));
            for (Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
                if (s.unfound() > 0 && !taken.contains(s.name()) && !s.name().equals("Unknown") && !strands(s.name())
                        && !List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(s.type()) && secretRooms.size() < 2) {
                    secretRooms.add(s);
                }
            }
            println("floor " + attempt + ": " + rooms.size() + " rooms; rush path "
                    + rooms.stream().filter(Room::rush).map(Room::name).toList() + "; R " + (rush == null ? "none" : rush.name())
                    + "; O " + off.stream().map(Room::name).toList() + "; secret rooms "
                    + secretRooms.stream().map(s -> s.name() + "=" + s.unfound()).toList());
            if (rush != null && off.size() == 2 && secretRooms.size() == 2) {
                break;
            }
            rush = null;
        }
        if (rush == null) {
            failures.add("no generated floor in 4 had a rush mob room, two off it and two secret rooms");
            return;
        }
        Room roomR = rush;
        Room roomO1 = off.get(0);
        Room roomO2 = off.get(1);

        // ---- loadout, then the run starts --------------------------------------------------------------------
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(40);
        ground(ctx);

        List<String> keep = List.of(roomR.name(), roomO1.name(), roomO2.name());
        int marked = 0;
        for (Room r : rooms) {
            if (r.mob() && !keep.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
                marked++;
            }
        }
        println(marked + " other mob room(s) marked cleared; R=" + roomR.name() + " O1=" + roomO1.name() + " O2="
                + roomO2.name());

        // ---- routes ---------------------------------------------------------------------------------------------
        Map<String, JsonObject> routes = new HashMap<>();
        List<Status> statuses = ctx.computeOnClient(SimAutopilotTests::readStatus);
        List<String> routed = new ArrayList<>();
        for (Status s : statuses) {
            boolean want = s.name().equals(roomO1.name()) && s.unfound() > 0
                    || secretRooms.stream().anyMatch(x -> x.name().equals(s.name()));
            if (!want) {
                continue;
            }
            JsonObject route = routeFor(ctx, s);
            if (route != null) {
                routes.put(s.name(), route);
                routed.add(s.name());
            }
        }
        writeRoutes(ctx, routes);
        println("routes seeded: " + routed);
        if (routed.size() < 2) {
            failures.add("fewer than two routes could be seeded (" + routed + ")");
            return;
        }

        // ---- starred mobs and Auto Clear ---------------------------------------------------------------------
        Map<String, UUID> mobs = new LinkedHashMap<>();
        for (Room r : List.of(roomR, roomO1, roomO2)) {
            UUID id = spawnOne(ctx, r);
            if (id == null) {
                failures.add("could not place a starred zombie in " + r.name());
                return;
            }
            mobs.put(r.name(), id);
        }
        ctx.waitTicks(40);
        println("mobs: " + aliveReport(ctx, mobs));
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CLEAR_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(AUTO_CLEAR_CONFIG + "$Weapon",
                    "HYPERION").getClass()}, new Object[]{ModUnderTest.enumValue(AUTO_CLEAR_CONFIG + "$Weapon", "HYPERION")});
        });

        int bloodCell = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "bloodDoor", new Class<?>[]{}, new Object[]{}));
        if (bloodCell < 0) {
            failures.add("the floor has no blood door on the map");
            return;
        }
        BlockPos bloodLock = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{bloodCell}));
        Map<BlockPos, BlockState> bloodBlocks = snapshotDoor(ctx, bloodLock);
        println("blood door at cell " + bloodCell + ", lock " + bloodLock.toShortString() + ", " + bloodBlocks.size()
                + " door block(s) recorded");

        // ==== case 1: Party, a teammate in O2 ====
        setMode(ctx, "PARTY", false);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "testSetTeammateRooms", new Class<?>[]{java.util.Collection.class},
                new Object[]{List.of(roomO2.name())}));
        Result party = runCase(ctx, "party");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "testSetTeammateRooms", new Class<?>[]{java.util.Collection.class},
                new Object[]{null}));
        Map<String, String> alive1 = aliveReport(ctx, mobs);
        println("party: mobs " + alive1);
        checkActed(failures, "party", party);
        boolean secretLeft = true;
        int firstClear = -1;
        int lastSecret = -1;
        for (int i = 0; i < party.decisions.size(); i++) {
            Decision d = party.decisions.get(i);
            if (d.pick() == null) {
                continue;
            }
            boolean anySecret = d.ranked().stream().anyMatch(c -> c.kind().equals("SECRET"));
            if (anySecret && !d.pick().kind().equals("SECRET")) {
                failures.add("party: picked " + d.pick().kind() + " " + d.pick().room() + " while a route was left: " + d.line());
            }
            if (d.pick().kind().equals("SECRET")) {
                lastSecret = i;
                double best = d.ranked().stream().filter(c -> c.kind().equals("SECRET")).mapToDouble(Cand::rate).max().orElse(0);
                if (!d.tour().isEmpty()) {
                    if (!d.tour().get(0).equals(d.pick().room())) {
                        failures.add("party: route pick " + d.pick().room() + " is not its tour's first (" + d.tour() + ")");
                    }
                } else if (d.pick().rate() + 1e-6 < best) {
                    failures.add("party: route pick " + d.pick().room() + " rate " + d.pick().rate() + " < best route " + best);
                }
            } else if (firstClear < 0) {
                firstClear = i;
            }
            if (!d.pick().kind().equals("SECRET") && (d.pick().teammate() || d.pick().room().equals(roomO2.name()))) {
                failures.add("party: picked " + d.pick().kind() + " " + d.pick().room() + ", a room a teammate is in");
            }
        }
        println("party: " + party.decisions.size() + " decision(s), last route pick #" + lastSecret + ", first other pick #"
                + firstClear);
        if (firstClear >= 0 && lastSecret > firstClear) {
            failures.add("party: a route was picked after a clear");
        }
        for (String r : routed) {
            if (party.log.stream().noneMatch(l -> l.contains("[AutoSecret] route " + r + " finished"))) {
                failures.add("party: the route in " + r + " never finished");
            }
        }
        Map<String, Boolean> cleared1 = cleared(ctx);
        println("party: cleared on the map " + cleared1);
        if (!cleared1.get(roomR.name()) || !cleared1.get(roomO1.name())) {
            failures.add("party: R/O1 not cleared once the routes were done (" + cleared1 + ")");
        }
        if (cleared1.get(roomO2.name())) {
            failures.add("party: O2 (teammate inside) was cleared");
        }
        if (party.log.stream().anyMatch(l -> l.contains("-clicked the blood door"))) {
            failures.add("party: it clicked the blood door");
        }
        if (party.stopReason == null || !party.stopReason.contains("nothing left")) {
            failures.add("party: did not stop with 'nothing left' (" + party.stopReason + ")");
        }

        // ==== case 2: Solo, R's zombie back ====
        UUID r2 = respawn(ctx, roomR);
        if (r2 == null) {
            failures.add("solo: could not put R's zombie back");
            return;
        }
        mobs.put(roomR.name(), r2);
        setMode(ctx, "SOLO", false);
        Result solo = runCase(ctx, "solo");
        Map<String, String> alive2 = aliveReport(ctx, mobs);
        println("solo: mobs " + alive2);
        checkActed(failures, "solo", solo);
        checkBestRate(failures, "solo", solo);
        Map<String, Boolean> cleared2 = cleared(ctx);
        if (!cleared2.get(roomR.name()) || !cleared2.get(roomO2.name())) {
            failures.add("solo: R/O2 not cleared on the map (" + cleared2 + ")");
        }
        boolean clicked = solo.log.stream().anyMatch(l -> l.contains("-clicked the blood door"));
        boolean bloodOpen = ctx.computeOnClient(mc -> mc.level.getBlockState(bloodLock).isAir());
        int lastPick = -1;
        int bloodLine = -1;
        for (int i = 0; i < solo.log.size(); i++) {
            String l = solo.log.get(i);
            if (l.contains("| pick ")) {
                lastPick = i;
            }
            if (bloodLine < 0 && l.contains("going to the blood door")) {
                bloodLine = i;
            }
        }
        println("solo: blood door clicked " + clicked + ", lock block air " + bloodOpen + ", blood trip at line " + bloodLine
                + ", last pick at line " + lastPick + ", stopped: " + solo.stopReason);
        if (!clicked || !bloodOpen) {
            failures.add("solo: it did not open the blood door (clicked " + clicked + ", air " + bloodOpen + ")");
        }
        // killer560, 2026-12-02: Solo 300 plans no blood door and no Watcher time, so the door is always the last thing.
        if (solo.log.stream().anyMatch(l -> l.contains("blood any time") || l.contains("blood key first"))) {
            failures.add("solo: Solo 300 planned the blood door or its key around the Watcher");
        }
        if (bloodLine >= 0 && lastPick > bloodLine) {
            failures.add("solo: it picked more work after going to the blood door");
        }
        if (solo.stopReason == null || !solo.stopReason.contains("blood camp")) {
            failures.add("solo: did not hand back for the blood camp (" + solo.stopReason + ")");
        }

        // ==== case 3: Blood First (Solo), the blood door shut again, R and O1 back ====
        restoreDoor(ctx, bloodBlocks);
        boolean shut = ctx.computeOnClient(mc -> !mc.level.getBlockState(bloodLock).isAir());
        UUID r3 = respawn(ctx, roomR);
        UUID o3 = respawn(ctx, roomO1);
        if (!shut || r3 == null || o3 == null) {
            failures.add("blood first: could not set up (door shut " + shut + ", R " + r3 + ", O1 " + o3 + ")");
            return;
        }
        mobs.put(roomR.name(), r3);
        mobs.put(roomO1.name(), o3);
        setMode(ctx, "SOLO", true);
        Result bf = runCase(ctx, "bloodfirst");
        Map<String, String> alive3 = aliveReport(ctx, mobs);
        println("blood first: mobs " + alive3);
        checkActed(failures, "bloodfirst", bf);
        Decision first = bf.decisions.stream().filter(d -> d.pick() != null).findFirst().orElse(null);
        int doorAt = -1;
        int firstOff = -1;
        int seen = 0;
        for (int i = 0; i < bf.log.size(); i++) {
            String l = bf.log.get(i);
            if (doorAt < 0 && l.contains("| pick DOOR") && l.contains("(blood)")) {
                doorAt = i;
            }
            if (l.contains("| pick ") && !l.contains("| pick DOOR")) {
                Cand c = Cand.parse(l.substring(l.indexOf("| pick ") + 7, l.indexOf(" - ", l.indexOf("| pick ")) < 0
                        ? l.length() : l.indexOf(" - ", l.indexOf("| pick "))));
                seen++;
                if (c != null && !c.room().equals(roomR.name()) && firstOff < 0) {
                    firstOff = i;
                }
            }
        }
        // The mod logs what the Run Mode alone would have picked beside a Blood First pick ("| by rate alone: ...").
        String byRate = null;
        if (first != null) {
            int at = first.line().indexOf("| by rate alone: ");
            int end = first.line().indexOf(" | pick ");
            if (at >= 0 && end > at) {
                byRate = first.line().substring(at + 17, end);
            }
        }
        Cand normal = byRate == null ? null : Cand.parse(byRate);
        boolean wouldDiffer = normal != null && !normal.room().equals(roomR.name());
        println("blood first: first pick " + (first == null ? "none" : first.pick().kind() + " " + first.pick().room())
                + ", blood door picked at line " + doorAt + ", first off-path pick at line " + firstOff + " (" + seen
                + " room pick(s)); blood door air " + ctx.computeOnClient(mc -> mc.level.getBlockState(bloodLock).isAir())
                + ", stopped: " + bf.stopReason);
        if (first == null || !first.pick().room().equals(roomR.name())) {
            failures.add("blood first: the first pick was not R (" + (first == null ? "none" : first.pick().room()) + ")");
        }
        if (doorAt < 0) {
            failures.add("blood first: it never went for the blood door");
        } else if (firstOff >= 0 && firstOff < doorAt) {
            failures.add("blood first: an off-path room was picked before the blood door");
        }
        if (!ctx.computeOnClient(mc -> mc.level.getBlockState(bloodLock).isAir())) {
            failures.add("blood first: the blood door is still shut");
        }
        Map<String, Boolean> cleared3 = cleared(ctx);
        if (!cleared3.get(roomR.name()) || !cleared3.get(roomO1.name())) {
            failures.add("blood first: R and O1 not both cleared on the map (" + cleared3 + ")");
        }
        println("blood first: by rate alone the first pick would have been " + byRate + " - Blood First changed the order: "
                + wouldDiffer + (wouldDiffer ? "" : " (R was first by rate anyway; the push is still checked above)"));
        if (doorOut && !Scenario.skip(DOOR_OUT)) {
            int doorOutFrom = SimRows.begin(DOOR_OUT, failures);
            doorOutCase(ctx, failures, bloodBlocks, bloodLock, bloodCell);
            SimRows.inner(DOOR_OUT, failures, doorOutFrom);
        }
    }

    /**
     * acslow2-1115 (his 11-15 log, Altar 15:28:22-30): Blood First picked the door at cell 61 again ~16 times after its
     * trip had failed and been left out, ~13 ticks a go (~200 ticks). The blood door shut again and every door trip
     * failing ({@code failDoorTripsForTest}): the door is picked until its trip is given up (3 tries), then "out of reach"
     * is logged and it is never picked again in that run. Main: picked until the case's timeout.
     */
    private static void doorOutCase(ClientGameTestContext ctx, List<String> failures, Map<BlockPos, BlockState> bloodBlocks,
                                    BlockPos bloodLock, int bloodCell) {
        restoreDoor(ctx, bloodBlocks);
        if (!ctx.computeOnClient(mc -> !mc.level.getBlockState(bloodLock).isAir())) {
            failures.add("doorout: could not shut the blood door again");
            return;
        }
        setMode(ctx, "SOLO", true);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "failDoorTripsForTest", new Class<?>[]{boolean.class},
                new Object[]{true}));
        Result r;
        try {
            r = runCase(ctx, "doorout");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "failDoorTripsForTest", new Class<?>[]{boolean.class},
                    new Object[]{false}));
        }
        int picks = 0;
        int picksAfterOut = 0;
        boolean out = false;
        java.util.Set<String> outCells = new java.util.HashSet<>();
        java.util.regex.Pattern outLine = java.util.regex.Pattern.compile("the door at cell (\\d+) is out of reach");
        java.util.regex.Pattern pickLine = java.util.regex.Pattern.compile("\\| pick DOOR cell (\\d+) ");
        for (String l : r.log) {
            java.util.regex.Matcher o = outLine.matcher(l);
            java.util.regex.Matcher p = pickLine.matcher(l);
            if (o.find()) {
                out = true;
                outCells.add(o.group(1));
            } else if (p.find()) {
                picks++;
                picksAfterOut += outCells.contains(p.group(1)) ? 1 : 0;
            }
        }
        println("acslow2-doorout: blood door cell " + bloodCell + "; door picks " + picks + ", " + picksAfterOut
                + " after \"out of reach\"; run " + (r.finished ? "ended after " + r.ticks + " tick(s): " + r.stopReason
                : "still going at the timeout") + " (his log: ~16 picks, ~200 ticks)");
        if (picks == 0) {
            failures.add("doorout: the blood door was never picked - the case proves nothing");
        }
        if (!out) {
            failures.add("doorout: no \"out of reach\" line after its trips failed (" + picks + " picks)");
        }
        if (picksAfterOut > 0) {
            failures.add("doorout: the door whose trip failed was picked again (" + picks + " picks, " + picksAfterOut
                    + " after out of reach)");
        }
    }

    // ================================================================================================ logic

    private static final String LOGIC = "362-logic-autopilot";
    private static final String PLANNER = "com.killer560.hub.autosecret.AutopilotPlanner";
    private static final String SCORE = "com.killer560.hub.autosecret.AutopilotScore";

    /**
     * 362-logic-autopilot: the planner and score model with made-up candidates and runs - no world. Solo takes the best
     * score per second and drops what is worth nothing; Party takes a route over anything faster and never a teammate's
     * room; Blood First takes the rush path in order; the secret value stops at the S+ need (plus one), per the floor's
     * required percentage.
     */
    private static void logicCase(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            Object a = cand("CLEAR", "A", 4.0, 10.0, false, -1);   // 0.40/s
            Object b = cand("SECRET", "B", 3.0, 5.0, false, -1);   // 0.60/s
            Object c = cand("PUZZLE", "C", 14.0, 30.0, false, -1); // 0.47/s
            check(problems, "solo: best rate (SECRET B)", pickOf(choose(false, a, b, c)), "SECRET B");
            Object b0 = cand("SECRET", "B", 0.0, 5.0, false, -1);
            check(problems, "solo: a zero-gain route is dropped (PUZZLE C)", pickOf(choose(false, a, b0, c)), "PUZZLE C");
            Object slow = cand("SECRET", "S", 0.5, 20.0, false, -1); // 0.025/s
            check(problems, "party: a slow route beats a fast clear", pickOf(choose(true, a, slow, c)), "SECRET S");
            Object aMate = cand("CLEAR", "A", 40.0, 10.0, true, -1);
            check(problems, "party: no route left, the teammate's room is skipped", pickOf(choose(true, aMate, c)),
                    "PUZZLE C");
            check(problems, "party: only a teammate's room - nothing", pickOf(choose(true, aMate)), "none");
            check(problems, "solo: a teammate marker does not matter alone", pickOf(choose(false, aMate, c)), "CLEAR A");
            Object y = cand("CLEAR", "Y", 1.0, 30.0, false, 1);
            Object x = cand("CLEAR", "X", 9.0, 3.0, false, 2);
            Object z = cand("CLEAR", "Z", 50.0, 1.0, false, -1);
            check(problems, "blood first: the rush room nearest the Entrance", pickOf(chooseBloodFirst(x, y, z)), "CLEAR Y");
            check(problems, "blood first: nothing on the path - nothing", pickOf(chooseBloodFirst(z)), "none");
            Object t1 = cand("CLEAR", "T1", 2.0, 4.0, false, -1);
            Object t2 = cand("CLEAR", "T2", 1.0, 2.0, false, -1);
            check(problems, "tie: the shorter one", pickOf(choose(false, t1, t2)), "CLEAR T2");

            Object f7 = state("F7", 28, 10, 100, 50, 5, 0, 0, 100, 250);
            check(problems, "room value 140/28", String.format(Locale.US, "%.3f", (Double) score("roomValue", f7)), "5.000");
            check(problems, "puzzle value room + 10", String.format(Locale.US, "%.3f", (Double) score("puzzleValue", f7)),
                    "15.000");
            // F7: need ceil(100 x 1.0 x (40 - 5) / 40) = 88, + margin 1, - 50 found = 39.
            check(problems, "F7 useful secrets", String.valueOf(score("usefulSecrets", f7)), "39");
            check(problems, "F7 solo gain of 50 secrets (39 x 0.4)", String.format(Locale.US, "%.2f",
                    (Double) secretGain(f7, 50, false)), "15.60");
            check(problems, "F7 party gain of 50 secrets (+11 x 0.4 x 0.25)", String.format(Locale.US, "%.2f",
                    (Double) secretGain(f7, 50, true)), "16.70");
            Object f5 = state("F5", 28, 10, 100, 50, 5, 0, 0, 100, 250);
            // F5: need ceil(100 x 0.7 x 35 / 40) = 62, + 1 - 50 = 13.
            check(problems, "F5 useful secrets", String.valueOf(score("usefulSecrets", f5)), "13");
            Object done = state("F5", 28, 10, 100, 63, 5, 0, 0, 100, 250);
            check(problems, "F5 past the need: solo gain 0", String.format(Locale.US, "%.2f",
                    (Double) secretGain(done, 10, false)), "0.00");
            check(problems, "300 reached", String.valueOf(score("reached300", state("F7", 28, 28, 100, 90, 5, 0, 0, 100, 300))),
                    "true");
            check(problems, "250 not reached", String.valueOf(score("reached300", f7)), "false");
            // autopilot2: crypt nodes (5 cap, less what is blown) and keys in Party's first tier.
            Object c2 = state("F7", 28, 10, 100, 50, 5, 0, 0, 100, 250, 2);
            check(problems, "crypt gain: 4 nodes, 2 blown -> 3", String.format(Locale.US, "%.1f", (Double) cryptGain(c2, 4)),
                    "3.0");
            check(problems, "crypt gain: 1 node, 2 blown -> 1", String.format(Locale.US, "%.1f", (Double) cryptGain(c2, 1)),
                    "1.0");
            Object c5 = state("F7", 28, 10, 100, 50, 5, 0, 0, 100, 250, 5);
            check(problems, "crypt gain: 5 blown -> 0", String.format(Locale.US, "%.1f", (Double) cryptGain(c5, 3)), "0.0");
            // acscore-1202: below 300 with the S+'s secrets in hand a crypt is spare work (0 gain); from 300 / while sweeping
            // every secret left and every crypt counts, and a route is never stopped at "the need".
            Object met = state("F7", 28, 10, 100, 90, 5, 0, 0, 100, 250);
            check(problems, "need met: no useful secrets", String.valueOf(score("usefulSecrets", met)), "0");
            check(problems, "need met: a crypt node is worth nothing", String.format(Locale.US, "%.1f",
                    (Double) cryptGain(met, 2)), "0.0");
            Object met300 = state("F7", 28, 28, 100, 90, 5, 0, 0, 100, 300);
            ModUnderTest.staticCall(SCORE, "setSweep", new Class<?>[]{boolean.class}, new Object[]{true});
            check(problems, "sweep: every secret left counts", String.valueOf(score("usefulSecrets", met300)), "10");
            check(problems, "sweep: crypts count", String.format(Locale.US, "%.1f", (Double) cryptGain(met300, 2)), "2.0");
            check(problems, "sweep: the route is not stopped at 300", String.valueOf(ModUnderTest.staticCall(SCORE,
                    "routeDoneAtNeed", new Class<?>[]{met300.getClass(), boolean.class, int.class},
                    new Object[]{met300, false, 0})), "false");
            ModUnderTest.staticCall(SCORE, "setSweep", new Class<?>[]{boolean.class}, new Object[]{false});
            check(problems, "no sweep, 300 read: the route is not stopped there either", String.valueOf(ModUnderTest.staticCall(
                    SCORE, "routeDoneAtNeed", new Class<?>[]{met300.getClass(), boolean.class, int.class},
                    new Object[]{met300, false, 0})), "false");
            check(problems, "no sweep, under 300, need met: the route stops", String.valueOf(ModUnderTest.staticCall(SCORE,
                    "routeDoneAtNeed", new Class<?>[]{met.getClass(), boolean.class, int.class},
                    new Object[]{met, false, 0})), "true");
            Object key = cand("KEY", "Wither Key#7", 10.0, 3.0, false, -1);
            check(problems, "party: a key beside a slower route", pickOf(choose(true, slow, key, a)), "KEY Wither Key#7");
            check(problems, "party: a key before a clear when no route", pickOf(choose(true, key, aMate, a)),
                    "KEY Wither Key#7");
            // keys-range: base + 5 (0.27.2); the Magnetic Talisman does not apply to keys.
            check(problems, "key range base 1.0", String.format(Locale.US, "%.1f", (Double) ModUnderTest.staticCall(
                    "com.killer560.hub.doorkeys.DungeonKeys", "pickupRange", new Class<?>[]{double.class},
                    new Object[]{1.0})), "6.0");
        });
        for (String p : problems) {
            System.out.println("[" + LOGIC + "] FAIL: " + p);
        }
        if (problems.isEmpty()) {
            System.out.println("[" + LOGIC + "] PASS");
        }
        SimRows.row(LOGIC, problems);
    }

    private static final String ETA_LOGIC = "1018-autopilot-eta";

    /**
     * 1018-autopilot-eta (mod blood-ap3-1018, doc item 27): Autopilot's time-to-finish estimate, which the Auto Clear
     * Status HUD and the Progress HUD count down from. With made-up candidates and trip times: the tour in order (trip from
     * here, work, trips between), then every other ranked candidate at its own seconds, a dropped key not counted.
     */
    private static void etaLogicCase(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            Object a = cand("SECRET", "A", 3.0, 10.0, false, -1);   // 4 s from here + 6 s of route
            Object b = cand("CLEAR", "B", 2.0, 6.0, false, -1);     // 3 s from here + 3 s of clear
            Object c = cand("PUZZLE", "C", 5.0, 7.0, false, -1);
            Object k = cand("KEY", "Wither Key#1", 9.0, 3.0, false, -1);
            Object travel = java.lang.reflect.Proxy.newProxyInstance(SimAutopilotTests.class.getClassLoader(),
                    new Class<?>[]{cls(PLANNER + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                        case "fromHere" -> switch ((String) args[0]) {
                            case "A" -> 4.0;
                            case "B" -> 3.0;
                            default -> 2.0;
                        };
                        case "between" -> 2.0;
                        default -> null;
                    });
            Object toured = choice(a, List.of(a, b, c, k), List.of(a, b));
            // A: 4 + 6, then the trip A -> B 2 + B's 3 of work = 15; C not in the tour: its 7; the key: nothing. 22.
            check(problems, "tour then the rest", String.format(Locale.US, "%.1f", eta(toured, travel)), "22.0");
            Object plain = choice(a, List.of(a, c, k), List.of());
            check(problems, "no tour: each at its own seconds", String.format(Locale.US, "%.1f", eta(plain, travel)), "17.0");
            check(problems, "no choice: no estimate", String.valueOf(eta(null, travel)), "NaN");
        });
        for (String p : problems) {
            System.out.println("[" + ETA_LOGIC + "] FAIL: " + p);
        }
        if (problems.isEmpty()) {
            System.out.println("[" + ETA_LOGIC + "] PASS");
        }
        SimRows.row(ETA_LOGIC, problems);
    }

    private static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object choice(Object pick, List<Object> ranked, List<Object> tour) {
        try {
            return cls(PLANNER + "$Choice").getConstructor(cls(PLANNER + "$Candidate"), String.class, List.class, List.class)
                    .newInstance(pick, "test", ranked, tour);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static double eta(Object choice, Object travel) {
        return (Double) ModUnderTest.staticCall(PLANNER, "estimateSeconds",
                new Class<?>[]{cls(PLANNER + "$Choice"), cls(PLANNER + "$Travel")}, new Object[]{choice, travel});
    }

    private static void check(List<String> problems, String what, String got, String want) {
        System.out.println("[" + LOGIC + "] " + what + ": " + got + (got.equals(want) ? "" : " (want " + want + ")"));
        if (!got.equals(want)) {
            problems.add(what + ": got " + got + ", want " + want);
        }
    }

    private static Object cand(String kind, String room, double gain, double seconds, boolean mate, int rush) {
        try {
            Class<?> k = Class.forName(PLANNER + "$Kind");
            Class<?> c = Class.forName(PLANNER + "$Candidate");
            return c.getConstructor(k, String.class, double.class, double.class, boolean.class, int.class)
                    .newInstance(ModUnderTest.enumValue(PLANNER + "$Kind", kind), room, gain, seconds, mate, rush);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object choose(boolean party, Object... cands) {
        return ModUnderTest.staticCall(PLANNER, "choose", new Class<?>[]{boolean.class, List.class},
                new Object[]{party, List.of(cands)});
    }

    private static Object chooseBloodFirst(Object... cands) {
        return ModUnderTest.staticCall(PLANNER, "chooseBloodFirst", new Class<?>[]{List.class}, new Object[]{List.of(cands)});
    }

    private static String pickOf(Object choice) {
        if (choice == null) {
            return "none";
        }
        Object pick = ModUnderTest.call(choice, "pick", new Class<?>[]{}, new Object[]{});
        return ModUnderTest.call(pick, "kind", new Class<?>[]{}, new Object[]{}) + " "
                + ModUnderTest.call(pick, "room", new Class<?>[]{}, new Object[]{});
    }

    private static Object state(String floor, int totalRooms, int completed, int totalSecrets, int found, int bonus,
                                int deathPenalty, int failed, int speed, int total) {
        return state(floor, totalRooms, completed, totalSecrets, found, bonus, deathPenalty, failed, speed, total, 0);
    }

    private static Object cryptGain(Object state, int nodes) {
        return ModUnderTest.staticCall(SCORE, "cryptGain", new Class<?>[]{state.getClass(), int.class},
                new Object[]{state, nodes});
    }

    private static Object state(String floor, int totalRooms, int completed, int totalSecrets, int found, int bonus,
                                int deathPenalty, int failed, int speed, int total, int crypts) {
        try {
            Class<?> c = Class.forName(SCORE + "$State");
            Class<?>[] t = {String.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class,
                    int.class, int.class, int.class};
            return c.getConstructor(t).newInstance(floor, totalRooms, completed, totalSecrets, found, bonus, deathPenalty,
                    failed, speed, total, crypts);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object score(String method, Object state) {
        return ModUnderTest.staticCall(SCORE, method, new Class<?>[]{state.getClass()}, new Object[]{state});
    }

    private static Object secretGain(Object state, int n, boolean party) {
        return ModUnderTest.staticCall(SCORE, "secretGain", new Class<?>[]{state.getClass(), int.class, boolean.class},
                new Object[]{state, n, party});
    }

    /** The one Status HUD switch (mod autoclear-hud-1015); an older jar only has Autopilot HUD. */
    static void setStatusHud(Object asConfig) {
        try {
            ModUnderTest.set(asConfig, "setStatusHud", true);
        } catch (AssertionError e) {
            ModUnderTest.set(asConfig, "setAutopilotHud", true);
        }
    }

    // ================================================================================================ the run

    static void setMode(ClientGameTestContext ctx, String mode, boolean bloodFirst) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AS_CONFIG);
            Object m = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", mode);
            ModUnderTest.call(cfg, "setRunMode", new Class<?>[]{m.getClass()}, new Object[]{m});
            ModUnderTest.set(cfg, "setBloodFirst", bloodFirst);
        });
        ground(ctx);
    }

    static Result runCase(ClientGameTestContext ctx, String label) {
        Result r = new Result();
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        if (!Boolean.TRUE.equals(started)) {
            r.stopReason = "refused to start";
            r.log = LogTap.since(mark);
            return r;
        }
        Vec3 last = ctx.computeOnClient(mc -> mc.player.position());
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                "setProgressHudRooms", 15));
        for (int t = 0; t < CASE_TICKS; t += 5) {
            ctx.waitTicks(5);
            r.hud.add(ctx.computeOnClient(mc -> hudRows()));
            Vec3 now = ctx.computeOnClient(mc -> mc.player.position());
            r.travelled += now.distanceTo(last);
            last = now;
            r.ticks = t + 5;
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                r.finished = true;
                break;
            }
            if (t % 400 == 395) {
                println(label + " t=" + (t + 5) / 20 + "s: " + ctx.computeOnClient(mc -> String.join(" | ",
                        (String[]) ModUnderTest.staticCall(AS, "autopilotHud"))));
            }
        }
        if (!r.finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"test timeout", true}));
        }
        ctx.waitTicks(5);
        r.log = LogTap.since(mark);
        List<String> lastTour = List.of();
        for (String l : r.log) {
            int tl = l.indexOf("[Autopilot] tour: ");
            if (tl >= 0) {
                String body = l.substring(tl + 18);
                lastTour = List.of(body.substring(0, Math.max(0, body.indexOf(" | "))).split(" > "));
                continue;
            }
            if (l.contains("[AutoSecret] stopped: ")) {
                r.stopReason = l.substring(l.indexOf("[AutoSecret] stopped: ") + 22);
            }
            int p = l.indexOf("| pick ");
            if (p >= 0) {
                int end = l.indexOf(" - ", p);
                Cand pick = Cand.parse(l.substring(p + 7, end < 0 ? l.length() : end));
                List<Cand> ranked = new ArrayList<>();
                int rk = l.indexOf("| ranked: ");
                if (rk >= 0) {
                    for (String part : l.substring(rk + 10).split("; ")) {
                        Cand c = Cand.parse(part);
                        if (c != null) {
                            ranked.add(c);
                        }
                    }
                }
                r.decisions.add(new Decision(pick, ranked, l.replaceAll("^.*?\\[Autopilot\\]", "[Autopilot]"), lastTour));
                lastTour = List.of();
            }
        }
        println(String.format(Locale.US, "%s: %.1f s, traveled %.1f blocks, %d decision(s), stopped: %s", label,
                r.ticks / 20.0, r.travelled, r.decisions.size(), r.stopReason));
        for (String l : r.log) {
            if (l.contains("[Autopilot]") || l.contains("[AutoSecret]") || l.contains("[AutoClear] done")
                    || l.contains("[AutoClear] stopped")) {
                String s = l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[AutoClear\\])", "$1");
                println("  " + (s.length() > 600 ? s.substring(0, 600) + "..." : s));
            }
        }
        return r;
    }

    private static final String PROGRESS_HUD = "com.killer560.hub.autoroutes.AutoRoutesProgressHud";

    /** The rows the Auto Routes Progress HUD would draw right now; one "<no hud ...>" row when the jar has none. */
    @SuppressWarnings("unchecked")
    private static List<String> hudRows() {
        try {
            return new ArrayList<>((List<String>) ModUnderTest.staticCall(PROGRESS_HUD, "shownText"));
        } catch (RuntimeException | Error e) {
            return List.of("<no hud: " + e + ">");
        }
    }

    // The header ends in the planner's countdown, "  ~0:06 left", whenever it has an estimate and rooms ahead (mod 4893a558,
    // 2026-10-18, AutoRoutesProgressHud.planLines); optional, because a plan with no estimate or no rooms left has none.
    private static final Pattern HUD_PILOT_HEAD = Pattern.compile(
            "Autopilot (\\d+)%  \\((\\d+)/(\\d+)\\)(?:  ~\\d+:\\d\\d left)?");

    /**
     * The Auto Routes Progress HUD against Autopilot's own decisions (mod trail-hud-1015): every decision logs the
     * candidates it ranked, best first, and the HUD must draw exactly those (a dropped key is not a room) under an
     * "Autopilot N%  (done/total)" header whose percent is done over done plus left, with the pick on the "> " row. Every
     * plan the HUD drew must be one a decision made, the decisions it drew must be more than the first, and the count
     * done must never go down.
     */
    private static void checkHud(List<String> failures, String label, Result r) {
        if (!r.hud.isEmpty() && r.hud.get(0).size() == 1 && r.hud.get(0).get(0).startsWith("<no hud")) {
            failures.add(label + ": hud: " + r.hud.get(0).get(0));
            return;
        }
        List<List<String>> wanted = new ArrayList<>();
        for (Decision d : r.decisions) {
            List<String> rooms = new ArrayList<>();
            for (Cand k : d.ranked()) {
                if (k.kind().equals("KEY")) {
                    continue;
                }
                String tag = k.kind().charAt(0) + k.kind().substring(1).toLowerCase(Locale.ROOT);
                rooms.add(tag + " " + (k.room().startsWith("Unknown@") ? "an unexplored room" : k.room()));
            }
            wanted.add(rooms);
        }
        java.util.Set<Integer> matched = new java.util.TreeSet<>();
        int withPlan = 0;
        int withClock = 0;
        int lastDone = 0;
        for (List<String> rows : r.hud) {
            if (rows.isEmpty() || !rows.get(0).startsWith("Autopilot ")) {
                continue;
            }
            withPlan++;
            if (rows.get(0).endsWith(" left")) {
                withClock++;
            }
            Matcher m = HUD_PILOT_HEAD.matcher(rows.get(0));
            if (!m.matches()) {
                failures.add(label + ": hud: the top row is not 'Autopilot N%  (done/total)[  ~M:SS left]': '"
                        + rows.get(0) + "'");
                continue;
            }
            int pct = Integer.parseInt(m.group(1)), done = Integer.parseInt(m.group(2)), total = Integer.parseInt(m.group(3));
            if (pct != Math.round(done * 100f / total)) {
                failures.add(label + ": hud: " + pct + "% does not match " + done + "/" + total);
            }
            if (done < lastDone) {
                failures.add(label + ": hud: the count done went down, " + lastDone + " to " + done);
            }
            lastDone = done;
            List<String> shownRooms = new ArrayList<>();
            for (int i = 1; i < rows.size(); i++) {
                if (rows.get(i).endsWith(" more")) {
                    continue;
                }
                shownRooms.add(rows.get(i).replaceFirst("^(> |  )", "").replaceFirst("  \\d+%$", ""));
            }
            int hit = -1;
            for (int i = 0; i < wanted.size(); i++) {
                List<String> w = wanted.get(i);
                if (shownRooms.equals(w.subList(0, Math.min(w.size(), 16)))) {
                    hit = i;
                }
            }
            if (hit < 0) {
                failures.add(label + ": hud: a plan no decision made: " + rows + " (decisions ranked "
                        + wanted.stream().map(w -> w.size() + " rooms, first " + (w.isEmpty() ? "-" : w.get(0))).toList() + ")");
            } else {
                matched.add(hit);
                if (rows.size() < 2 || !rows.get(1).startsWith("> ")) {
                    failures.add(label + ": hud: no '> ' row for the pick: " + rows);
                }
            }
        }
        println(label + ": hud: " + withPlan + " of " + r.hud.size() + " samples drew a plan (" + withClock
                + " with the '~M:SS left' countdown); matched decision(s) " + matched
                + " of " + r.decisions.size() + "; most done " + lastDone);
        if (r.decisions.size() > 0 && withPlan == 0) {
            failures.add(label + ": hud: the run made " + r.decisions.size() + " decision(s) but the HUD never drew a plan");
        }
        if (r.decisions.size() >= 3 && matched.size() < 2) {
            failures.add(label + ": hud: only decision(s) " + matched + " of " + r.decisions.size()
                    + " ever reached the HUD - the plan is not following the planner");
        }
    }

    private static void checkActed(List<String> failures, String label, Result r) {
        checkHud(failures, label, r);
        if (!r.finished) {
            failures.add(label + ": still running after " + CASE_TICKS / 20 + " s");
        }
        if (r.travelled < 10) {
            failures.add(String.format(Locale.US, "%s: traveled only %.1f blocks - nothing happened", label, r.travelled));
        }
        if (r.decisions.isEmpty()) {
            failures.add(label + ": no [Autopilot] decision was logged");
        }
        if (r.log.stream().anyMatch(l -> l.contains("Exception") && l.contains("autosecret"))) {
            failures.add(label + ": an exception mentioning autosecret was logged");
        }
    }

    /**
     * Every pick is the first of the tour it logged (mod ac-optimize-1015: the order that is best for the score by the
     * second over all of them, not the best per second next), or - picked by rate alone - the logged best score per
     * second; and every logged rate is gain/seconds.
     */
    private static void checkBestRate(List<String> failures, String label, Result r) {
        for (Decision d : r.decisions) {
            if (d.pick() == null || d.ranked().isEmpty()) {
                continue;
            }
            double best = d.ranked().stream().mapToDouble(Cand::rate).max().orElse(0);
            if (!d.tour().isEmpty()) {
                if (!d.tour().get(0).equals(d.pick().room())) {
                    failures.add(label + ": pick " + d.pick().room() + " is not its tour's first " + d.tour() + ": "
                            + d.line());
                }
            } else if (d.pick().rate() + 1e-6 < best) {
                failures.add(label + ": pick " + d.pick().room() + " rate " + d.pick().rate() + " below the best " + best
                        + ": " + d.line());
            }
            for (Cand c : d.ranked()) {
                double recomputed = c.gain() / Math.max(0.5, c.seconds());
                // The log rounds gain and seconds, so allow their rounding (2%) on top of the rate's own.
                if (Math.abs(recomputed - c.rate()) > 0.02 * Math.abs(c.rate()) + 0.002) {
                    failures.add(label + ": " + c.room() + " logged rate " + c.rate() + " but gain/seconds is " + recomputed);
                }
            }
        }
    }

    // ================================================================================================ the world

    static void ground(ClientGameTestContext ctx) {
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
            ctx.waitTicks(1);
        }
    }

    @SuppressWarnings("unchecked")
    static List<Room> floor(ClientGameTestContext ctx) {
        List<String> lines = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(AUTO_CLEAR, "floorReport"));
        List<Room> out = new ArrayList<>();
        for (String l : lines) {
            out.add(Room.parse(l));
        }
        return out;
    }

    static List<Status> readStatus(Minecraft mc) {
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) ModUnderTest.staticCall(ROOM_STATUS, "rooms");
        List<Status> out = new ArrayList<>();
        for (Object r : list) {
            out.add(new Status((Integer) ModUnderTest.call(r, "room", new Class<?>[]{}, new Object[]{}),
                    (String) ModUnderTest.call(r, "name", new Class<?>[]{}, new Object[]{}),
                    (String) ModUnderTest.call(r, "type", new Class<?>[]{}, new Object[]{}),
                    (Integer) ModUnderTest.call(r, "unfound", new Class<?>[]{}, new Object[]{}),
                    (Integer) ModUnderTest.call(r, "mainTile", new Class<?>[]{}, new Object[]{})));
        }
        return out;
    }

    /** The mod leaves these out (the map cannot path out of them): Autopilot.strands. */
    static boolean strands(String name) {
        return name.contains("Maze") || name.contains("Boulder") || name.contains("Trap");
    }

    static double dist(Vec3 me, Room r) {
        double dx = me.x - r.x();
        double dz = me.z - r.z();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** A one-node route: a ROTATE start node standing on a standable block of the room's main tile (102's). */
    /** The block {@link #routeFor} stands its start node on (the node is one above it), or null. */
    static BlockPos standOf(ClientGameTestContext ctx, Status r) {
        return ctx.computeOnClient(mc -> {
            BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{r.mainTile()});
            return (BlockPos) ModUnderTest.staticCall(TELEPORT_UTILS, "etherwarpableInTile",
                    new Class<?>[]{BlockPos.class, Vec3.class}, new Object[]{centre, Vec3.atCenterOf(centre)});
        });
    }

    static JsonObject routeFor(ClientGameTestContext ctx, Status r) {
        return ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r.id()});
            if (cr == null) {
                return null;
            }
            BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{r.mainTile()});
            BlockPos stand = (BlockPos) ModUnderTest.staticCall(TELEPORT_UTILS, "etherwarpableInTile",
                    new Class<?>[]{BlockPos.class, Vec3.class}, new Object[]{centre, Vec3.atCenterOf(centre)});
            if (stand == null) {
                return null;
            }
            Object frame;
            try {
                frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                        .newInstance(r.name(), cr[0], cr[1], cr[2]);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            Vec3 rel = (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                    new Object[]{frame, new Vec3(stand.getX() + 0.5, stand.getY() + 1, stand.getZ() + 0.5)});
            JsonObject node = new JsonObject();
            node.addProperty("type", "ROTATE");
            node.addProperty("x", rel.x);
            node.addProperty("y", rel.y);
            node.addProperty("z", rel.z);
            node.addProperty("yaw", 0f);
            node.addProperty("pitch", 0f);
            node.addProperty("start", true);
            JsonArray nodes = new JsonArray();
            nodes.add(node);
            JsonObject route = new JsonObject();
            route.add("nodes", nodes);
            return route;
        });
    }

    static void writeRoutes(ClientGameTestContext ctx, Map<String, JsonObject> routes) {
        ctx.runOnClient(mc -> {
            try {
                Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
                JsonObject all = new JsonObject();
                routes.forEach(all::add);
                JsonObject root = new JsonObject();
                root.addProperty("version", 1);
                root.add("routes", all);
                Files.createDirectories(file.getParent());
                Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
                ModUnderTest.staticCall(STORE, "reload");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(2);
    }

    /** One starred zombie on an open floor spot near the room's first tile's center; its UUID, or null. */
    static UUID spawnOne(ClientGameTestContext ctx, Room room) {
        AtomicReference<BlockPos> spot = new AtomicReference<>();
        AtomicReference<Boolean> done = new AtomicReference<>();
        int yHint = ctx.computeOnClient(mc -> ((BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{0})).getY());
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                search:
                for (int ring = 2; ring <= 10; ring += 2) {
                    for (int dx = -ring; dx <= ring; dx += 2) {
                        for (int dz = -ring; dz <= ring; dz += 2) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                                continue;
                            }
                            for (int y = yHint - 6; y <= yHint + 6; y++) {
                                BlockPos feet = new BlockPos(room.x() + dx, y, room.z() + dz);
                                if (solid(level, feet.below()) && !solid(level, feet) && !solid(level, feet.above())
                                        && !solid(level, feet.above(2))) {
                                    spot.set(feet);
                                    break search;
                                }
                            }
                        }
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        if (spot.get() == null) {
            return null;
        }
        int before = starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, spot.get(), k});
        });
        ctx.waitTicks(3);
        return newestStarred(ctx, before);
    }

    /** A new zombie in a room that was cleared, then the room un-cleared (the sim re-clears it when that zombie dies). */
    private static UUID respawn(ClientGameTestContext ctx, Room room) {
        UUID id = spawnOne(ctx, room);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room.name()}));
        ctx.waitTicks(30);
        return id;
    }

    /** Every non-air block in the blood door's 5x5x5 box around its lock block, to put the door back later. */
    private static Map<BlockPos, BlockState> snapshotDoor(ClientGameTestContext ctx, BlockPos lock) {
        AtomicReference<Map<BlockPos, BlockState>> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                Map<BlockPos, BlockState> m = new LinkedHashMap<>();
                BlockState at = level.getBlockState(lock);
                for (BlockPos p : BlockPos.betweenClosed(lock.offset(-2, -1, -2), lock.offset(2, 4, 2))) {
                    BlockState s = level.getBlockState(p);
                    if (s.getBlock() == at.getBlock()) {
                        m.put(p.immutable(), s);
                    }
                }
                out.set(m);
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get();
    }

    private static void restoreDoor(ClientGameTestContext ctx, Map<BlockPos, BlockState> blocks) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                blocks.forEach(level::setBlockAndUpdate);
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(20);
    }

    @SuppressWarnings("unchecked")
    private static int starredPairCount(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs")).size());
    }

    @SuppressWarnings("unchecked")
    private static UUID newestStarred(ClientGameTestContext ctx, int before) {
        for (int i = 0; i < 40; i++) {
            List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
            if (pairs.size() > before) {
                return pairs.get(pairs.size() - 1)[0];
            }
            ctx.waitTicks(1);
        }
        return null;
    }

    private static Map<String, String> aliveReport(ClientGameTestContext ctx, Map<String, UUID> mobs) {
        AtomicReference<Map<String, String>> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                Map<String, String> m = new LinkedHashMap<>();
                mobs.forEach((room, id) -> {
                    Entity e = level.getEntity(id);
                    // Info only: a null is dead OR an unloaded section; the checks read the map's clears instead.
                    m.put(room, e != null ? (e.isAlive() ? "alive" : "dead") : "gone-or-unloaded");
                });
                out.set(m);
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get();
    }

    /** Room name -> cleared on the map, as Auto Clear reads it. */
    static Map<String, Boolean> cleared(ClientGameTestContext ctx) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (Room r : floor(ctx)) {
            m.put(r.name(), r.cleared());
        }
        return m;
    }

    static void awaitFloorChunks(ClientGameTestContext ctx) {
        int missing = -1;
        int waited = 0;
        for (; waited < 1800; waited += 10) {
            missing = ctx.computeOnClient(mc -> {
                BlockPos first = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                        new Object[]{0});
                BlockPos last = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                        new Object[]{GRID * GRID - 1});
                int n = 0;
                for (int cx = (first.getX() - 16) >> 4; cx <= (last.getX() + 16) >> 4; cx++) {
                    for (int cz = (first.getZ() - 16) >> 4; cz <= (last.getZ() + 16) >> 4; cz++) {
                        if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
                            n++;
                        }
                    }
                }
                return n;
            });
            if (missing == 0) {
                break;
            }
            ctx.waitTicks(10);
        }
        println("floor chunks on the client: " + (missing == 0 ? "all, after " + waited / 20.0 + " s"
                : missing + " still missing after 90 s"));
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
