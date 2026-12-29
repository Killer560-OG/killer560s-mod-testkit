package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * killer560 2026-12-23: "if I have something for Blood Rush, it shouldn't stop midway and go do Quiz or Icefill. It should
 * do the full Blood Rush before it does any of the other things" and "for some reason it went and did yellow room during
 * the blood rush". Every row is his own 2:50 PM floor in the sim ({@link RushFloors1223#QUIZ}, Ice Fill in place of Three
 * Weirdos), run by the Dungeons Autopilot switch. Until the Blood door opens he may stand in no room off the way to Blood
 * and nothing off it may be picked.
 * <ul>
 *   <li>{@code 1223-sim-rushfirst-clear}: his settings (Secret Then Clear, Blood Rush Clear, Quiz First, Ice Fill First,
 *   Clear Yellow Room). After the door the Quiz is the first of the three, then Quiz and Ice Fill get done.</li>
 *   <li>{@code 1223-sim-rushfirst-door}: Blood Rush Door Only, one Wither Key lying in the first room. The door run fetches
 *   it and opens that door itself; at the next door nobody has a key, so it hands over within seconds and the key rooms are
 *   cleared one by one.</li>
 *   <li>{@code 1223-sim-rushfirst-held}: no key can be had. It does not stand still: one line says why, other work runs, and
 *   with a key on the ground the rush goes on.</li>
 *   <li>{@code 1223-sim-rushfirst-yellow}: Disable After Blood Rush. The yellow room is cleared after the door, then it
 *   switches off. It goes off at the room's last death; the map's clear follows (Hypixel 2-9 ticks, the sim too).</li>
 *   <li>{@code 1223-sim-rushfirst-party}: Party Secrets. The yellow room is the first pick after the door.</li>
 *   <li>{@code 1224-sim-rushfirst-sealed}: the planner fetches the key and the first stand it picks cannot be warped to. It
 *   goes to another stand; the rush never stands aside.</li>
 *   <li>{@code 1224-sim-rushfirst-near}: the key drops just out of pickup range of where he waits, and the stand picked for it, within the planner's
 *   "near" of him, cannot be landed on. A stand further off is tried instead of being told he is already there.</li>
 *   <li>{@code 1224-sim-rushfirst-behind}: the only key was seen lying and is now far out of view. The rush goes for it.</li>
 *   <li>{@code 1225-sim-rushfirst-far}: the same with Keep Chunks Loaded off and a view of 3 chunks: his client has no block
 *   of the key's whole tile. He goes toward it room by room and takes it, and then goes to the shut door, whose chunk he has
 *   no more either, without giving up a room behind it.</li>
 * </ul>
 */
public class SimAcRushFirst1223Tests implements FabricClientGameTest {
    private static final String CLEAR = "1223-sim-rushfirst-clear";
    private static final String DOOR = "1223-sim-rushfirst-door";
    private static final String HELD = "1223-sim-rushfirst-held";
    private static final String YELLOW = "1223-sim-rushfirst-yellow";
    private static final String PARTY = "1223-sim-rushfirst-party";
    private static final String SEALED = "1224-sim-rushfirst-sealed";
    private static final String BEHIND = "1224-sim-rushfirst-behind";
    private static final String NEAR = "1224-sim-rushfirst-near";
    private static final String FAR = "1225-sim-rushfirst-far";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    private static final String CLOSE = "autoclosechest.AutoCloseChestConfig";
    private static final String DA = "autosecret.DungeonsAutopilot";
    private static final String MIDAS = "King Midas";
    private static final Set<String> WAY = Set.of("Entrance", "Red Green", "Beams", "Deathmite", "Fairy", "Redstone Warrior",
            "Cages", "Blood");
    private static final String BLOOD_OPEN = "The BLOOD DOOR has been opened!";
    private static final String WITHER_OPEN = "opened a WITHER door!";
    private static final Pattern PICK = Pattern.compile("\\| pick (?:SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern NEXT_ROOM = Pattern.compile("\\[AutoClear\\] next room (.+?) \\(");
    /** Ticks from the Blood Key's drop to its door's opening line: a trip to the key and one to the door, no 3 s stand between. */
    private static final int KEY_TO_DOOR = 70;
    /** Ticks from the fetched key to its door opening when the door's chunk is not loaded: one trip there. */
    private static final int FAR_KEY_TO_DOOR = 100;
    private static final Pattern CLEARED = Pattern.compile("\\[Sim\\] room cleared: (.+?) \\(");
    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : new String[]{CLEAR, DOOR, HELD, YELLOW, PARTY, SEALED, BEHIND, NEAR, FAR}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        if (!Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "Dungeons Autopilot is cheat build only"));
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        rows.forEach(n -> floor(ctx, n));
        if (!all.isEmpty()) {
            throw new AssertionError(all.size() + " problem(s): " + String.join("; ", all));
        }
    }

    private void floor(ClientGameTestContext ctx, String name) {
        List<String> bad = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        Deque<AutoCloseable> back = new ArrayDeque<>();
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            ctx.runOnClient(mc -> settings(name, back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.QUIZ,
                    Map.of("Three Weirdos", "Ice Fill"))));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return;
            }
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
            if (name.equals(YELLOW) || name.equals(PARTY)) {
                SimAutoClearTests.setSlot(ctx, 2, "SUPERBOOM_TNT");   // for King Midas's altar
                SimAutoClearTests.setSlot(ctx, 3, "HYPERION");        // the Crypt Weapon: a crypt opened with the Superboom wants it
            }
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            ctx.runOnClient(mc -> {
                if (name.equals(DOOR) || name.equals(SEALED)) {
                    Mod.staticCall("roomsim.SimKeyRoom", "dropWithoutMobs", "Red Green", spot(mc));
                    // no room left to clear: a clear beside the key would pick it up and hide a trip that gave up
                    if (name.equals(SEALED)) Mod.staticCall("roomsim.SimRoomState", "markCleared", "Red Green");
                } else if (name.equals(HELD) || behind(name) || name.equals(NEAR)) {
                    Mod.staticCall("roomsim.SimKeyRoom", "disarm");
                    Mod.staticCall("roomsim.SimRoomState", "markCleared", "Red Green");
                }
            });
            ctx.waitTicks(20);
            if (behind(name)) {
                leaveKeyBehind(ctx, back, facts, name.equals(FAR));
            }
            run(ctx, name, bad, facts);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    Mod.staticCall(DA, "setOn", false);
                } finally {
                    putBack(back);
                }
                SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer());
            });
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimMobFloor", "setEnabled", false));
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
            String detail = String.join("; ", facts) + (bad.isEmpty() ? "" : " | FAILED: " + String.join("; ", bad));
            System.out.println("[" + name + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
            Report.caseStarted(name);
            Report.caseFinished(name, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            bad.forEach(b -> all.add(name + ": " + b));
        }
    }

    /** The rows whose only key was seen lying and then left far behind. */
    private static boolean behind(String name) {
        return name.equals(BEHIND) || name.equals(FAR);
    }

    private static void settings(String name, Deque<AutoCloseable> back) {
        boolean puzzles = name.equals(CLEAR);
        if (name.equals(FAR)) {
            // Either one keeps every chunk he has had. Mod.with would put back what the getters say, which is false while the
            // Interactive Map is off.
            Object map = Mod.cfg("livemap.LiveMapConfig"), cache = Mod.cfg("chunkcache.ChunkCacheConfig");
            boolean kept = (Boolean) Mod.call(map, "isKeepChunksLoadedRaw"), cached = (Boolean) Mod.call(cache, "isEnabledRaw");
            Mod.call(map, "setKeepChunksLoaded", false);
            Mod.call(cache, "setEnabled", false);
            back.push(() -> {
                Mod.call(map, "setKeepChunksLoaded", kept);
                Mod.call(cache, "setEnabled", cached);
            });
        }
        String mode = name.equals(PARTY) ? "PARTY_SECRETS" : name.equals(HELD) || behind(name) ? "CLEAR_THEN_SECRET"
                : "SECRET_THEN_CLEAR";
        back.push(Mod.with(AS, "AutoEnable", false));
        back.push(Mod.with(AS, "Mode", Mod.enumValue(AS + "$Mode", mode)));
        back.push(Mod.with(AS, "BloodRush", Mod.enumValue(AS + "$BloodRush", name.equals(DOOR) || name.equals(SEALED) || name.equals(NEAR) ? "DOOR" : "CLEAR")));
        back.push(Mod.with(AS, "DisableAfterBloodRush", name.equals(YELLOW)));
        back.push(Mod.with(AS, "ClearBeforeSecret", false));
        back.push(Mod.with(AS, "InstaClear", true));
        back.push(Mod.with(AS, "BadRoomsInsta", true));
        back.push(Mod.with(AS, "DoPuzzles", puzzles));
        back.push(Mod.with(AS, "QuizFirst", puzzles));
        back.push(Mod.with(AS, "IceFillFirst", puzzles));
        back.push(Mod.with(AC, "Enabled", true));
        // Sealed: Auto Clear leaves the key to Auto Secret's trip, the one under test.
        back.push(Mod.with(AC, "PickUpKeys", !name.equals(SEALED) && !name.equals(NEAR)));
        back.push(Mod.with(AC, "ClearYellowRoom", true));
        back.push(Mod.with(AP, "AutoPuzzlesMasterEnabled", puzzles));
        back.push(Mod.with(AP, "EtherwarpReposition", true));
        back.push(Mod.with(AP, "AutoPuzzlePathingEnabled", true));
        back.push(Mod.with(AP, "AutoQuizEnabled", puzzles));
        back.push(Mod.with(AP, "AutoIceFillEnabled", puzzles));
        back.push(Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true));
        back.push(Mod.with("puzzlesolvers.IceFillSolverConfig", "Enabled", true));
        // Ice Fill's reward chest: its window left open holds the next step.
        back.push(Mod.with(CLOSE, "Enabled", puzzles));
        back.push(Mod.with(CLOSE, "Auto", puzzles));
    }

    static void putBack(Deque<AutoCloseable> back) {
        while (!back.isEmpty()) {
            try {
                back.pop().close();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Where a key can lie in Red Green: a mob's own spot there. */
    private static Vec3 spot(Minecraft mc) {
        BlockPos at = (BlockPos) Mod.staticCall("roomsim.SimLiveMobs", "firstSpot", "Red Green");
        return at == null ? mc.player.position() : Vec3.atBottomCenterOf(at);
    }

    private static Vec3 lyingKey(Minecraft mc) {
        List<?> keys = (List<?>) Mod.staticCall("doorkeys.DungeonKeys", "dropped", mc);
        if (keys.isEmpty()) {
            return null;
        }
        Object k = keys.getFirst();
        return new Vec3((Double) Mod.call(k, "x"), (Double) Mod.call(k, "y"), (Double) Mod.call(k, "z"));
    }

    private static void teleport(ClientGameTestContext ctx, Vec3 to) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(to.x, to.y, to.z));
        });
        ctx.waitFor(mc -> mc.player.position().distanceTo(to) < 3, 200);
        ctx.waitTicks(40);
    }

    /** A Wither Key dropped in King Midas while he is near enough to be shown it, then he is put back, out of its view;
     *  {@code far}: until his client has no chunk of that tile left. */
    private static void leaveKeyBehind(ClientGameTestContext ctx, Deque<AutoCloseable> back, List<String> facts, boolean far) {
        int render = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        back.push(() -> Minecraft.getInstance().options.renderDistance().set(render));
        ctx.runOnClient(mc -> mc.options.renderDistance().set(5));
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        Vec3 key = new Vec3(-179.5, -31.9, -44.5);
        teleport(ctx, new Vec3(-125.5, -31.9, -29.5));
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, key, false));
        ctx.waitFor(mc -> lyingKey(mc) != null, 200);
        if (far) {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
        }
        teleport(ctx, start);
        ctx.waitFor(mc -> lyingKey(mc) == null, 200);
        if (far) {
            ctx.waitFor(mc -> !keyTileOnClient(mc), 400);
        }
        facts.add("the key was seen, then left " + (int) start.distanceTo(key) + " blocks behind");
    }

    /** Whether the client has any chunk of the tile {@link #leaveKeyBehind}'s key lies in. */
    private static boolean keyTileOnClient(Minecraft mc) {
        for (int cx = -200 >> 4; cx <= -170 >> 4; cx++) {
            for (int cz = -72 >> 4; cz <= -42 >> 4; cz++) {
                if ((Boolean) Mod.staticCall("util.ClientChunks", "isLoaded", mc.level, cx, cz)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Walls and a lid round the stand a key trip from here would pick, so no warp lands on it. */
    private static BlockPos sealStand(ClientGameTestContext ctx) {
        BlockPos stand = ctx.computeOnClient(mc -> {
            Object cfg = Mod.staticCall(AS, "getInstance");
            double reach = Math.max(1.0, (Double) Mod.call(cfg, "keyPickupRange")
                    - (Double) Mod.field("livemap.autoclear.TeleportUtils", "STAND_MARGIN"));
            return (BlockPos) Mod.staticCall("livemap.autoclear.TeleportUtils", "standWithin", lyingKey(mc), reach,
                    mc.player.position());
        });
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                // Solid on every side, two deep, but for his head room: the stand still reads as standable, and a warp's
                // ray meets an outer block that has stone on top of it (a lid alone is warped to from below).
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        for (int y = -3; y <= 4; y++) {
                            if (x == 0 && z == 0 && y >= 0 && y <= 2) continue;
                            server.overworld().setBlockAndUpdate(stand.offset(x, y, z),
                                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                        }
                    }
                }
            });
        });
        return stand;
    }

    /** What one look at the client says: the room he stands in, and which parts run or are done. */
    private record Now(String room, boolean on, boolean pilot, boolean puzzlesDone) {
        static Now read(boolean puzzles) {
            Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
            int room = (Integer) Mod.call(layout, "currentRoom");
            return new Now(room < 0 ? null : (String) Mod.call(layout, "name", room), (Boolean) Mod.staticCall(DA, "isOn"),
                    (Boolean) Mod.staticCall("autosecret.AutoSecretFeature", "isRunning"),
                    puzzles && (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "done")
                            && (Boolean) Mod.staticCall("roomsim.puzzles.SimIceFillPuzzle", "isComplete"));
        }
    }

    /** The room {@code line} sends him to, from Auto Clear's own picks and the planner's; null for any other line. */
    private static String picked(String line) {
        Matcher m = PICK.matcher(line);
        Matcher n = NEXT_ROOM.matcher(line);
        return m.find() ? m.group(1) : n.find() ? n.group(1) : line.contains("Quiz first: going to it") ? "Quiz" : null;
    }

    private static String sec(int tick) {
        return tick < 0 ? "never" : tick / 20.0 + " s";
    }

    private static void run(ClientGameTestContext ctx, String name, List<String> bad, List<String> facts) {
        Map<String, Integer> visits = new LinkedHashMap<>();
        List<String> cleared = new ArrayList<>();
        String firstPick = null;
        boolean fetched = false;
        boolean goesOn = false;
        boolean done = false;
        int picks = 0;
        int doors = 0;
        int doorsByRun = -1;
        int stuckLines = 0;
        int doorAt = -1;
        int waitAt = -1;
        int stuckAt = -1;
        int pilotAt = -1;
        int keyAt = -1;
        int bloodKeyAt = -1;
        BlockPos sealed = null;
        boolean triedSealed = false;
        boolean obtained = false;
        boolean own = name.equals(SEALED) || behind(name) || name.equals(NEAR);
        boolean stepped = false;
        int farTrips = 0;
        int offAt = -1;
        int gotAt = -1;
        int openedAt = -1;
        boolean doorAway = false; // no chunk of the shut door on the client at the last look before the key was his
        String gaveUp = null;
        long seen = LogTap.mark();
        // Asked in the tick it is turned on: with a chunk of the key's tile there, FAR is the ordinary key trip.
        boolean on = ctx.computeOnClient(mc -> {
            boolean ready = !name.equals(FAR) || !keyTileOnClient(mc);
            if (ready) {
                Mod.staticCall(DA, "setOn", true);
            }
            return ready;
        });
        if (!on) {
            bad.add("premise: the client has a chunk of the key's tile as the autopilot starts");
            return;
        }
        if (name.equals(FAR)) {
            facts.add("no chunk of the key's tile on the client as the autopilot starts");
        }
        int t = 0;
        for (; t < 5000 && !done && bad.isEmpty(); t += 2) {
            ctx.waitTicks(2);
            if (t % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                String pick = picked(l);
                Matcher c = CLEARED.matcher(l);
                if (pick != null) {
                    picks++;
                    if (doorAt >= 0 && firstPick == null) {
                        firstPick = pick;
                    }
                    if (doorAt < 0 && stuckAt < 0 && !behind(name) && !WAY.contains(pick)) {
                        bad.add("picked " + pick + " at " + sec(t) + ", the Blood door still shut");
                    }
                } else if (c.find()) {
                    cleared.add(c.group(1));
                } else if (l.contains(BLOOD_OPEN)) {
                    doorAt = doorAt < 0 ? t : doorAt;
                } else if (l.contains("its Blood Key drops at ")) {
                    bloodKeyAt = bloodKeyAt < 0 ? t : bloodKeyAt;
                } else if (stepped && l.contains("[AutoSecret] key: going for")) {
                    triedSealed = true;
                } else if (sealed != null && l.contains("[AutoSecret] key: going for") && l.contains(sealed.toShortString())) {
                    triedSealed = true;
                } else if (l.contains("[AutoSecret] key: #") && l.contains("trip toward it into")) {
                    farTrips++;
                } else if (l.contains(" has obtained Wither Key")) {
                    obtained = true;
                    gotAt = gotAt < 0 ? t : gotAt;
                } else if (l.contains(WITHER_OPEN)) {
                    doors++;
                    openedAt = openedAt < 0 ? t : openedAt;
                } else if (l.contains("[AutoClear] gave up on ")) {
                    gaveUp = gaveUp == null ? l.substring(l.indexOf("gave up on ")) : gaveUp;
                } else if (l.contains("a Wither Key lies in view - going for it")) {
                    fetched = true;
                } else if (l.contains("[AutoClear] at wither door ") && l.contains(" with no key - waiting")) {
                    waitAt = waitAt < 0 ? t : waitAt;
                } else if (l.contains("[Autopilot] the Blood Rush cannot go on (")) {
                    stuckLines++;
                    stuckAt = stuckAt < 0 ? t : stuckAt;
                    if (!name.equals(HELD)) {
                        bad.add("the rush stood aside at " + sec(t) + ": " + l);
                    }
                } else if (l.contains("[Autopilot] the Blood Rush can go on")) {
                    goesOn = true;
                }
            }
            seen = upTo;
            if (name.equals(FAR) && !obtained) {
                // the first shut door on the way, between Red Green and Beams
                doorAway = ctx.computeOnClient(mc -> !(Boolean) Mod.staticCall("util.ClientChunks", "isLoaded", mc.level,
                        -89 >> 4, -73 >> 4));
            }
            Now now = ctx.computeOnClient(mc -> Now.read(name.equals(CLEAR)));
            if (now.room() != null && visits.putIfAbsent(now.room(), t) == null && doorAt < 0 && stuckAt < 0
                    && !behind(name) && !WAY.contains(now.room())) {
                bad.add("in " + now.room() + " at " + sec(t) + ", the Blood door still shut");
            }
            if (now.pilot() && pilotAt < 0) {
                pilotAt = t;
                doorsByRun = doors;
            }
            if (name.equals(SEALED) && sealed == null && waitAt >= 0) {
                sealed = sealStand(ctx);
            }
            if (name.equals(NEAR) && !stepped && waitAt >= 0) {
                stepped = true;
                // Down the room from where he waits at the door: past the pickup range, a few blocks from a stand in it.
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, mc.player.position().add(0, 0, 8.5), false));
                // The stand picked for it walled in: the planner answers "already there" for one that close that it cannot
                // land on, so only a stand further from him moves him.
                ctx.waitTicks(5);
                sealed = sealStand(ctx);
            }
            // (put down during the other work: from the room after it a key in Red Green is out of his view)
            if (name.equals(HELD) && keyAt < 0 && stuckAt >= 0 && visits.keySet().stream().anyMatch(r -> !WAY.contains(r))) {
                keyAt = t;
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, spot(mc), false));
            }
            if (offAt < 0 && !now.on()) {
                offAt = t;
            }
            done = switch (name) {
                case CLEAR -> now.puzzlesDone();
                case DOOR -> doorAt >= 0;
                case HELD -> keyAt >= 0 && doors > 0;
                case SEALED, BEHIND, NEAR, FAR -> doors > 0;
                case YELLOW -> offAt >= 0 && (cleared.contains(MIDAS) || t - offAt >= 20);
                default -> cleared.contains(MIDAS);
            };
        }
        facts.add("rooms " + String.join(", ", visits.entrySet().stream().map(e -> e.getKey() + " " + sec(e.getValue())).toList())
                + "; cleared " + cleared + "; Blood Key down " + sec(bloodKeyAt) + ", Blood door open " + sec(doorAt)
                + ", over at " + sec(t));
        if (!bad.isEmpty()) {
            return;
        }
        if (!done) {
            bad.add("not finished in " + sec(t));
        }
        if (own) {
            facts.add((name.equals(SEALED) ? "stand " + (sealed == null ? "not sealed" : sealed.toShortString()) + " sealed, tried "
                    + triedSealed + "; " : "") + "key taken " + obtained + ", wither doors " + doors);
            if (!obtained || (name.equals(SEALED) || name.equals(NEAR)) && !triedSealed) {
                bad.add("the key was not taken after a try at the sealed stand, or not taken at all: nothing was tested");
            }
            if (name.equals(FAR)) {
                facts.add(farTrips + " trip(s) toward the key's unloaded chunk");
                // Auto Clear's own fetch of a remembered key counts too: the client had no chunk of it either way.
                if (farTrips == 0 && !fetched) {
                    bad.add("no trip toward a chunk he does not have: nothing was tested");
                }
                facts.add("door chunk away when the key was his " + doorAway + ", key " + sec(gotAt) + ", door " + sec(openedAt));
                if (!doorAway) {
                    bad.add("premise: the client had the shut door's chunk when the key was his");
                }
                if (gaveUp != null) {
                    bad.add("with the key he gave up rooms instead of going to the shut door: " + gaveUp);
                }
                if (openedAt < 0 || openedAt - gotAt > FAR_KEY_TO_DOOR) {
                    bad.add("the door opened " + (openedAt - gotAt) + " ticks after the key, want " + FAR_KEY_TO_DOOR + " at most");
                }
            }
            return;
        }
        if (picks == 0 || !name.equals(HELD) && doorAt < 0) {
            bad.add(picks + " pick(s), Blood door open " + sec(doorAt) + ": nothing was tested");
        }
        if (!name.equals(DOOR) && !name.equals(HELD) && (bloodKeyAt < 0 || doorAt - bloodKeyAt > KEY_TO_DOOR)) {
            bad.add("the Blood door opened " + (doorAt - bloodKeyAt) + " ticks after its key dropped in the last room, want "
                    + KEY_TO_DOOR + " at most: the rush did not go for the key at once");
        }
        switch (name) {
            case CLEAR -> {
                List<String> three = visits.keySet().stream().filter(Set.of("Quiz", "Ice Fill", MIDAS)::contains).toList();
                if (three.isEmpty() || !three.getFirst().equals("Quiz")) {
                    bad.add("after the rush the Quiz was not first: " + three);
                }
            }
            case DOOR -> {
                facts.add("the door run opened " + doorsByRun + " door(s), stood at the next from " + sec(waitAt)
                        + ", the planner took over at " + sec(pilotAt));
                if (!fetched || doorsByRun != 1) {
                    bad.add("the door run did not fetch the key lying there and open one door with it");
                }
                if (waitAt < 0 || pilotAt < waitAt || pilotAt - waitAt > 120) {
                    bad.add("no hand-over within 6 s of standing at a door without a key");
                }
                if (!cleared.containsAll(List.of("Beams", "Deathmite", "Redstone Warrior", "Cages"))) {
                    bad.add("a key room was not cleared");
                }
            }
            case HELD -> {
                facts.add("at the door from " + sec(waitAt) + ", other work from " + sec(stuckAt) + ", a key down at " + sec(keyAt));
                if (cleared.isEmpty()) {
                    bad.add("no other room was cleared before the rush went on");
                }
                if (waitAt < 0 || stuckAt < waitAt || stuckAt - waitAt > 140 || stuckLines != 1 || !goesOn) {
                    bad.add("want one line within 7 s saying why the rush cannot go on (got " + stuckLines
                            + "), and the rush going on with a key on the ground (" + goesOn + ")");
                }
            }
            case YELLOW -> {
                String why = String.valueOf(Mod.field(DA, "lastOffReason"));
                facts.add("off: " + why + " at " + sec(offAt) + (cleared.contains(MIDAS) ? ", map clear seen " + (t - offAt) + " ticks later" : ""));
                if (!cleared.contains(MIDAS) || !why.equals("Disable After Blood Rush") || visits.containsKey("Quiz")
                        || visits.containsKey("Ice Fill")) {
                    bad.add("wanted the yellow room cleared, then off by Disable After Blood Rush, no puzzle visited");
                }
            }
            default -> {
                facts.add("first pick after the door " + firstPick);
                if (!MIDAS.equals(firstPick)) {
                    bad.add("the yellow room was not the first pick after the Blood door");
                }
            }
        }
    }
}
