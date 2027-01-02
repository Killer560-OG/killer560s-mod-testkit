package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * simblood-1110 (killer560, 2026-11-10: "would it be possible for you to fully recreate the blood camp and the mobs in each
 * room ... as an option to have them spawn or not spawn"; "for regular mobs i only want starred to spawn").
 * <ul>
 *   <li><b>1110-sim-reallooks</b> - Spawn Starred Mobs and Real Mob Looks on, a recorded look (a skeleton in a blue leather
 *       chestplate, room yaw 0) put on the spawn boxes of up to two mob rooms per rotation: on the server every starred mob
 *       of a look room is that skeleton in that chestplate, turned by a whole quarter per room rotation (the same turn for one
 *       rotation, different ones across rotations), and every starred mob of the other rooms is a dummy without it. Then
 *       Real Mob Looks off, the same looks in memory, a new floor: no starred mob wears the chestplate.</li>
 *   <li><b>1110-sim-bloodcamp</b> - Watcher Blood Camp on, Blood Camp helper on: standing in Blood, the Watcher greets the
 *       room, 16 skulls (F7) fly out of the cases 16.1 blocks (first wave of 4) or 11.9, each lands as a one-HP mob that a
 *       player hit cannot kill before the floor's move time and can after; the helper predicts every landing within a block
 *       and tags the landed mobs (Blood Mobs ESP's list); after the last kill "You have proven yourself. You may pass.",
 *       the camp census line counts the trips, and BossPortal opens on the Watcher's line.</li>
 *   <li><b>1110-sim-bloodcamp-off</b> - both switches off (today's behavior): in Blood no Watcher, no camp, and the portal
 *       opens on the five-second stand-in.</li>
 *   <li><b>1110-sim-switches</b> - the two switches save, a profile reload re-reads them, and the Sim Settings tab shows
 *       Watcher Blood Camp always and Real Mob Looks only while Spawn Starred Mobs is on.</li>
 * </ul>
 *   <li><b>1121-sim-watcher-real</b> - sim-watcher-real-1121 (killer560, 2026-11-21: "look at how the sim watcher works as well
 *       it is nothing like the real watcher"). The camp with every mob killed as soon as it can die, checked on the server
 *       against the median of 136 real camps (ranges are their spread): the greeting "Ah, we meet again. As I foresaw...", the
 *       first wave's four trips leave inside the real ranges, "Let's see how you can handle this." at 300 or after the fourth skull, the first
 *       later trip 134-200 after it, every later trip has its summon line on its own tick (the last "That will be enough for
 *       now."), a kill line comes 4-30 ticks after a kill, the pass line 5-30 after the last kill and is the last line. The
 *       Watcher greets from the room's center 4-5 up, is within 3 blocks of each case (1.5-3 above the skull) when its skull
 *       leaves, waits at the center 5-6 up after the move line, never moves more than a block a tick and flies at least 60
 *       blocks in all.</li>
 *   <li><b>1129-sim-boomer</b> - bloodcamp-boomer-1129 (killer560, 2026-11-29: "those tnt that they drop on death will 1
 *       tap me"). Every trip a Boomer: a mob killed next to him with Move Around OFF drops a TNT that goes off ~60 ticks
 *       later and says "Boomer <name> 'sploded on you for N!" (his death, reproduced); then with the Aura and Move Around
 *       ON, three more killed next to him and the rest anywhere: Move Around walks out of every one (flee ticks counted)
 *       and no TNT hits him. Cheat jar only (Move Around is cheat).</li>
 * Only when named. GrimAC does not apply (the sim's integrated server).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBloodCampTests implements FabricClientGameTest {

    static final String LOOKS_CASE = "1110-sim-reallooks";
    static final String CAMP = "1110-sim-bloodcamp";
    static final String OFF = "1110-sim-bloodcamp-off";
    static final String SWITCHES = "1110-sim-switches";
    static final String WATCHER = "1121-sim-watcher-real";
    static final String BOOMER = "1129-sim-boomer";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String CAMP_CLS = "com.killer560.hub.roomsim.SimBloodCamp";
    private static final String LOOKS = SimBloodRushTests.LOOKS;
    static final String BR_DATA = "com.killer560.hub.bloodrush.BloodRushData";
    private static final String BC = "com.killer560.hub.bloodcamp.BloodCampFeature";
    private static final String BC_CFG = "com.killer560.hub.bloodcamp.BloodCampConfig";
    private static final String PORTAL = "com.killer560.hub.bosssim.BossPortal";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (String name : List.of(SWITCHES, LOOKS_CASE, CAMP, OFF, WATCHER, BOOMER)) {
            if (Scenario.skip(name)) {
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
            if (!name.equals(SWITCHES)) {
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
            }
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            Report.caseStarted(name);
            try {
                switch (name) {
                    case SWITCHES -> switches(ctx, problems, facts);
                    case LOOKS_CASE -> realLooks(ctx, problems, facts);
                    case CAMP -> camp(ctx, problems, facts);
                    case WATCHER -> watcher(ctx, problems, facts);
                    case BOOMER -> boomer(ctx, problems, facts);
                    default -> campOff(ctx, problems, facts);
                }
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> {
                    prefs(false, false, false);
                    ModUnderTest.staticCall(LOOKS, "resetForTest", new Class<?>[]{boolean.class}, new Object[]{true});
                    ModUnderTest.staticCall(BR_DATA, "resetForTest");
                    ModUnderTest.set(ModUnderTest.config(BC_CFG), "setEnabled", false);
                    if (name.equals(BOOMER)) {
                        ModUnderTest.set(ModUnderTest.config(BC_CFG), "setAuraEnabled", false);
                        ModUnderTest.set(ModUnderTest.config(BC_CFG), "setMoveAround", false);
                        ModUnderTest.staticCall(CAMP_CLS, "setBoomerEvery", new Class<?>[]{int.class}, new Object[]{-1});
                    }
                });
                if (!name.equals(SWITCHES)) {
                    SimMobFloorTests.leave(ctx);
                }
            }
            for (String f : facts) {
                println("FACT " + f);
            }
            String verdict = problems.isEmpty() ? "PASS" : "FAIL";
            Report.caseFinished(name, verdict, "n/a (singleplayer)",
                    problems.isEmpty() ? String.join("; ", facts) : String.join("; ", problems), List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!problems.isEmpty()) {
                for (String p : problems) {
                    println("PROBLEM " + p);
                }
                failed.add(name + ": " + String.join("; ", problems));
                continue;
            }
            println("PASS");
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    /** Client thread: the three saved sim switches, as the Sim Settings rows set them. */
    static void prefs(boolean mobs, boolean realMobs, boolean bloodCamp) {
        Object p = ModUnderTest.staticCall(PREFS, "load");
        try {
            p.getClass().getField("realMobs").setBoolean(p, realMobs);
            p.getClass().getField("bloodCamp").setBoolean(p, bloodCamp);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SimMenuPrefs.realMobs / bloodCamp (old jar?)", e);
        }
        ModUnderTest.call(p, "save", new Class<?>[0], new Object[0]);
        SimBloodRushTests.setSpawnStarred(mobs);
    }

    private static boolean field(Object o, String f) {
        try {
            return o.getClass().getField(f).getBoolean(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SimMenuPrefs." + f, e);
        }
    }

    // ---- 1110-sim-switches ------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void switches(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> {
            Object fresh = ModUnderTest.staticCall(PREFS, "cached");
            prefs(false, true, true);
            java.nio.file.Path file = ModUnderTest.modConfig("killer560smod-sim-menu.json");
            String text;
            try {
                text = java.nio.file.Files.readString(file);
            } catch (java.io.IOException e) {
                text = "";
            }
            ModUnderTest.staticCall(PREFS, "reload");
            Object again = ModUnderTest.staticCall(PREFS, "cached");
            facts.add("saved file has realMobs " + text.contains("\"realMobs\": true") + ", bloodCamp "
                    + text.contains("\"bloodCamp\": true") + "; after reload realMobs " + field(again, "realMobs")
                    + ", bloodCamp " + field(again, "bloodCamp") + " (a new object " + (again != fresh) + ")");
            if (!text.contains("\"realMobs\": true") || !text.contains("\"bloodCamp\": true")) {
                problems.add("the switches were not written to " + file.getFileName() + ": " + text);
            }
            if (!field(again, "realMobs") || !field(again, "bloodCamp") || again == fresh) {
                problems.add("reload() did not re-read the saved switches");
            }
            for (boolean mobs : new boolean[]{false, true}) {
                SimBloodRushTests.setSpawnStarred(mobs);
                ModUnderTest.staticCall(PREFS, "load");
                Object tab;
                try {
                    tab = Class.forName("com.killer560.hub.gui.tab.SimSettingsTab").getConstructor().newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("SimSettingsTab", e);
                }
                List<Object> w = (List<Object>) ModUnderTest.call(tab, "buildWidgets",
                        new Class<?>[]{int.class, int.class, int.class, Runnable.class}, new Object[]{0, 0, 300, (Runnable) () -> { }});
                List<String> labels = new ArrayList<>();
                for (Object o : w) {
                    labels.add(((net.minecraft.client.gui.components.AbstractWidget) o).getMessage().getString());
                }
                boolean looks = labels.stream().anyMatch(l -> l.startsWith("Real Mob Looks"));
                boolean camp = labels.stream().anyMatch(l -> l.startsWith("Watcher Blood Camp"));
                facts.add("Spawn Starred Mobs " + mobs + ": rows Real Mob Looks " + looks + ", Watcher Blood Camp " + camp);
                if (looks != mobs || !camp) {
                    problems.add("Sim Settings rows with Spawn Starred Mobs " + mobs + ": " + labels);
                }
            }
            prefs(false, false, false);
            Object off = ModUnderTest.staticCall(PREFS, "load");
            if (field(off, "realMobs") || field(off, "bloodCamp")) {
                problems.add("the switches did not save OFF");
            }
        });
    }

    // ---- 1110-sim-reallooks ------------------------------------------------------------------------------------------

    private static void realLooks(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        Map<String, Integer> rotation = new HashMap<>();
        Map<String, List<int[]>> rel = new HashMap<>();
        Set<String> lookRooms = new HashSet<>();
        Map<String, List<Object[]>> mobs = floorWithLooks(ctx, true, rotation, rel, lookRooms, facts, problems);
        if (mobs == null) {
            return;
        }
        Map<Integer, Set<Integer>> turnByRotation = new HashMap<>();
        int looked = 0, dummies = 0;
        for (Map.Entry<String, List<Object[]>> e : mobs.entrySet()) {
            boolean want = lookRooms.contains(e.getKey());
            for (Object[] m : e.getValue()) {
                boolean skeleton = "skeleton".equals(m[0]);
                boolean chest = (Boolean) m[1];
                if (want) {
                    if (!skeleton || !chest) {
                        problems.add(e.getKey() + ": a starred mob is " + m[0] + (chest ? " in" : " without") + " the recorded chestplate");
                    }
                    int turn = Math.floorMod(Math.round((Float) m[2]), 360);
                    if (turn % 90 > 1 && turn % 90 < 89) {
                        problems.add(e.getKey() + ": yaw " + m[2] + " is not the recorded 0 turned by a quarter");
                    }
                    turnByRotation.computeIfAbsent(rotation.get(e.getKey()), k -> new HashSet<>()).add(Math.round(turn / 90f) % 4);
                    looked++;
                } else {
                    if (chest) {
                        problems.add(e.getKey() + ": a room with no recorded look got one");
                    }
                    dummies++;
                }
            }
        }
        facts.add(looked + " starred mob(s) as recorded, " + dummies + " dummies; quarter turns by room rotation " + turnByRotation);
        if (looked < 3 || dummies < 1) {
            problems.add("too little to judge: " + looked + " recorded-look mobs, " + dummies + " dummies");
        }
        Set<Integer> distinct = new HashSet<>();
        for (Set<Integer> t : turnByRotation.values()) {
            if (t.size() != 1) {
                problems.add("one room rotation gave different turns: " + turnByRotation);
            }
            distinct.addAll(t);
        }
        if (turnByRotation.size() < 2 || distinct.size() != turnByRotation.size()) {
            problems.add("the look's yaw does not follow the room rotation: " + turnByRotation);
        }
        // Real Mob Looks off: the same looks stay in memory and change nothing.
        Map<String, List<Object[]>> off = floorWithLooks(ctx, false, new HashMap<>(), new HashMap<>(), new HashSet<>(), facts,
                problems);
        if (off == null) {
            return;
        }
        int offMobs = 0;
        for (List<Object[]> l : off.values()) {
            for (Object[] m : l) {
                offMobs++;
                if ((Boolean) m[1]) {
                    problems.add("Real Mob Looks off still dressed a mob as recorded");
                    break;
                }
            }
        }
        facts.add("Real Mob Looks off: " + offMobs + " starred mob(s), none dressed");
        if (offMobs < 3) {
            problems.add("Real Mob Looks off: only " + offMobs + " starred mobs to judge");
        }
    }

    /**
     * A new F7 floor with Spawn Starred Mobs on and, before GO, a look put on every spawn box of up to two mob rooms per
     * rotation; returns each placed room's server starred mobs as {type, wears the chestplate, yaw}, or null on a failure.
     */
    private static Map<String, List<Object[]>> floorWithLooks(ClientGameTestContext ctx, boolean realMobs,
            Map<String, Integer> rotation, Map<String, List<int[]>> rel, Set<String> lookRooms, List<String> facts,
            List<String> problems) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(BR_DATA, "resetForTest");
            ModUnderTest.staticCall(LOOKS, "resetForTest", new Class<?>[]{boolean.class}, new Object[]{false});
            prefs(true, realMobs, false);
        });
        long mark = LogTap.mark();
        SimBloodRushTests.startFloor(ctx);
        for (int i = 0; i < 40 && rel.isEmpty(); i++) {
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> SimBloodRushTests.seedBoxes(rotation, rel));
        }
        ctx.runOnClient(mc -> {
            List<String> rooms = new ArrayList<>(rel.keySet());
            java.util.Collections.sort(rooms);
            // The first two rooms of each rotation get a recorded look, so every rotation is judged however few of them stand.
            Map<Integer, Integer> perRotation = new HashMap<>();
            for (int i = 0; i < rooms.size(); i++) {
                if (perRotation.merge(rotation.get(rooms.get(i)), 1, Integer::sum) > 2) {
                    continue;
                }
                lookRooms.add(rooms.get(i));
                for (int[] p : rel.get(rooms.get(i))) {
                    ModUnderTest.staticCall(LOOKS, "putForTest", new Class<?>[]{String.class, int.class, int.class, int.class,
                            String.class, String.class, String.class, float.class}, new Object[]{rooms.get(i), p[0], p[1], p[2],
                            "minecraft:skeleton", "Skeleton Master", null, 0f});
                }
            }
        });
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
        String looksLine = LogTap.since(mark).stream().filter(l -> l.contains("[Sim] real mob looks:")).findFirst().orElse("(none)");
        facts.add("Real Mob Looks " + realMobs + ": " + rel.size() + " room(s) with spawn boxes, looks for " + lookRooms.size()
                + "; " + looksLine.replaceAll("^.*\\[Sim\\] ", ""));
        if (placedLine == null) {
            problems.add("no mobs were placed at GO");
            return null;
        }
        if (realMobs == looksLine.equals("(none)")) {
            problems.add("the 'real mob looks' line " + (realMobs ? "is missing" : "showed with the switch off"));
        }
        @SuppressWarnings("unchecked")
        Map<String, List<BlockPos>> placed = ctx.computeOnClient(mc ->
                (Map<String, List<BlockPos>>) ModUnderTest.staticCall(SIM_LIVE, "boxSpotsPlaced"));
        @SuppressWarnings("unchecked")
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
        List<Object[]> all = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            List<Object[]> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e instanceof LivingEntity l && e.isAlive() && !dev.testkit.compat.McEntities.endermanClass().isInstance(e)) {
                    out.add(new Object[]{e.getType().toShortString(), l.getItemBySlot(EquipmentSlot.CHEST).is(Items.LEATHER_CHESTPLATE),
                            e.getYRot(), e.getX(), e.getZ()});
                }
            }
            return out;
        });
        Map<String, List<Object[]>> byRoom = new HashMap<>();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            for (Object[] m : all) {
                int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{m[3], m[4]});
                String room = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
                if (room != null && placed.containsKey(room)) {
                    byRoom.computeIfAbsent(room, k -> new ArrayList<>()).add(m);
                }
            }
        });
        return byRoom;
    }

    // ---- 1110-sim-bloodcamp / -off ----------------------------------------------------------------------------------

    /** A new F7 floor (no room mobs), GO, then teleported into Blood; returns Blood's center, or null. */
    private static double[] intoBlood(ClientGameTestContext ctx, boolean camp, List<String> problems) {
        ctx.runOnClient(mc -> prefs(false, false, camp));
        SimBloodRushTests.startFloor(ctx);
        boolean running = false;
        for (int i = 0; i < 400 && !running; i++) {
            ctx.waitTicks(1);
            running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning"));
        }
        double[] c = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
            for (int r = 0; r < n; r++) {
                if ("Blood".equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                    int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                    BlockPos p = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                            new Object[]{tiles[0]});
                    return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
                }
            }
            return null;
        });
        if (!running || c == null) {
            problems.add("no run to judge (running " + running + ", Blood room " + (c != null) + ")");
            return null;
        }
        SimMobFloorTests.teleport(ctx, c[0] + 4, c[1], c[2] + 4);
        return c;
    }

    private static int[] state(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(CAMP_CLS, "state"));
    }

    @SuppressWarnings("unchecked")
    private static void camp(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(BC_CFG), "setEnabled", true));
        long mark = LogTap.mark();
        double[] c = intoBlood(ctx, true, problems);
        if (c == null) {
            return;
        }
        int[] st = state(ctx);
        for (int i = 0; i < 40 && st[0] < 0; i++) {
            ctx.waitTicks(1);
            st = state(ctx);
        }
        if (st[0] < 0) {
            problems.add("standing in Blood never started the camp");
            return;
        }
        int total = st[4];
        // Every landing the helper predicts, by stand id (sampled until the trip ends).
        Map<Integer, Vec3> predicted = new HashMap<>();
        Set<Integer> tagged = new HashSet<>();
        Set<Integer> seenMobs = new HashSet<>();
        Map<Integer, Integer> firstSeen = new HashMap<>(); // a mob is hit only once the ESP had a chance to tag it
        boolean earlyHitSurvived = false, earlyHitTried = false;
        int kills = 0;
        // Heights over the floor he stands on: where each mob is first seen, and where it is 40 ticks later.
        double floor = c[1] - 1;
        Map<Integer, Double> appeared = new HashMap<>();
        Map<Integer, Integer> appearedAt = new HashMap<>();
        Map<Integer, Double> rested = new HashMap<>();
        for (int t = 0; t < 2400 && st[5] == 0; t++) {
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> {
                Map<?, ?> m;
                try {
                    var f = Class.forName(BC).getDeclaredField("bloodMobs");
                    f.setAccessible(true);
                    m = new HashMap<>((Map<?, ?>) f.get(null));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("BloodCampFeature.bloodMobs", e);
                }
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    try {
                        var ef = e.getValue().getClass().getDeclaredField("endVector");
                        ef.setAccessible(true);
                        Object end = ef.get(e.getValue());
                        if (end != null) {
                            predicted.put(((Entity) e.getKey()).getId(), (Vec3) end);
                        }
                    } catch (ReflectiveOperationException ex) {
                        throw new AssertionError("BloodMobState.endVector", ex);
                    }
                }
            });
            List<Integer> live = ctx.computeOnClient(mc -> (List<Integer>) ModUnderTest.staticCall(CAMP_CLS, "liveMobIds"));
            st = state(ctx);
            final int tick = t;
            List<Integer> look = live.stream().filter(id -> !appeared.containsKey(id)
                    || !rested.containsKey(id) && tick - appearedAt.get(id) >= 40).toList();
            if (!look.isEmpty()) {
                Map<Integer, Double> ys = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                    Map<Integer, Double> out = new HashMap<>();
                    for (int id : look) {
                        Entity e = level.getEntity(id);
                        if (e != null) out.put(id, e.getY() - floor);
                    }
                    return out;
                });
                ys.forEach((id, y) -> {
                    if (appeared.putIfAbsent(id, y) == null) appearedAt.put(id, tick);
                    else rested.put(id, y);
                });
            }
            if (live.isEmpty() || t % 5 != 0) {
                continue;
            }
            Set<Integer> esp = ctx.computeOnClient(mc -> new HashSet<>((Set<Integer>) ModUnderTest.staticCall(BC, "bloodMobIds")));
            int killableAt = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                    "com.killer560.hub.bloodcamp.BloodCampMoveTimer", "fastWatcherMoveTicksForTest",
                    new Class<?>[]{String.class}, new Object[]{"F7"}));
            boolean canKill = st[0] >= killableAt + 2;
            for (int id : live) {
                if (esp.contains(id)) {
                    tagged.add(id);
                }
                seenMobs.add(id);
                firstSeen.putIfAbsent(id, t);
            }
            if (!canKill && earlyHitTried) {
                continue;
            }
            // Under load the ESP tags a landed mob a tick or two after the server has it; killing it in the sample that
            // first saw it left it untagged (14 of 16, simblood run2). Hit a mob once it is tagged or 10 ticks old.
            final int now = t;
            List<Integer> targets = canKill ? live.stream().filter(id -> esp.contains(id) || now - firstSeen.get(id) >= 10).toList()
                    : List.of(live.get(0));
            int dead = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                int n = 0;
                for (int id : targets) {
                    Entity e = level.getEntity(id);
                    if (e instanceof LivingEntity l) {
                        l.hurtServer(level, level.damageSources().playerAttack(sp), 5f);
                        if (!l.isAlive()) n++;
                    }
                }
                return n;
            });
            if (!canKill) {
                earlyHitTried = true;
                earlyHitSurvived = dead == 0;
            } else {
                kills += dead;
            }
        }
        List<double[]> paths = ctx.computeOnClient(mc -> (List<double[]>) ModUnderTest.staticCall(CAMP_CLS, "paths"));
        List<String> log = LogTap.since(mark);
        boolean greeted = log.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[BOSS] The Watcher: Ah, we meet again. As I foresaw..."));
        boolean moveLine = log.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[BOSS] The Watcher: Let's see how you can handle this."));
        boolean pass = log.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[BOSS] The Watcher: You have proven yourself. You may pass."));
        String census = log.stream().filter(l -> l.contains("camp census:")).findFirst().orElse("(none)");
        boolean portalByLine = false;
        for (int i = 0; i < 100 && !portalByLine; i += 5) {
            ctx.waitTicks(5);
            portalByLine = LogTap.since(mark).stream().anyMatch(l -> l.contains("[BossSim] Blood done (the Watcher's line)"));
        }
        int[] portal = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(PORTAL, "portal", new Class<?>[0], new Object[0]));
        // The helper's predictions against the real ends: every path has a prediction within a block.
        int matched = 0, firstLen = 0, laterLen = 0;
        double worst = 0;
        for (int i = 0; i < paths.size(); i++) {
            double[] p = paths.get(i);
            Vec3 to = new Vec3(p[3], p[4], p[5]);
            double len = new Vec3(p[0], p[1], p[2]).distanceTo(to);
            if (i < 4 && Math.abs(len - 16.1) < 0.01) firstLen++;
            if (i >= 4 && Math.abs(len - 11.9) < 0.01) laterLen++;
            double best = Double.MAX_VALUE;
            for (Vec3 v : predicted.values()) {
                best = Math.min(best, v.distanceTo(to));
            }
            worst = Math.max(worst, best);
            if (best <= 1.0) matched++;
        }
        st = state(ctx);
        facts.add(String.format(Locale.ROOT, "camp: %d mobs, %d sent, %d landed, %d killed (%d by this test), done %s; greeting %s,"
                        + " move line %s, pass line %s; paths %d (first 16.1: %d/4, later 11.9: %d/%d); helper predicted %d,"
                        + " %d/%d within 1 block (worst %.2f); Blood Mobs ESP tagged %d/%d landed mobs; early hit survived %s;"
                        + " census '%s'; portal %s by line %s",
                total, st[1], st[2], st[3], kills, st[5] == 1, greeted, moveLine, pass, paths.size(), firstLen, laterLen,
                paths.size() - 4, predicted.size(), matched, paths.size(), worst, tagged.size(), seenMobs.size(), earlyHitSurvived,
                census.replaceAll("^.*\\[BloodCamp\\] ", ""), portal == null ? "null" : portal[0] + "," + portal[1] + "," + portal[2],
                portalByLine));
        double endLow = paths.stream().mapToDouble(p -> p[4] - floor).min().orElse(0);
        double endHigh = paths.stream().mapToDouble(p -> p[4] - floor).max().orElse(0);
        double appearLow = appeared.values().stream().mapToDouble(y -> y).min().orElse(0);
        double restHigh = rested.values().stream().mapToDouble(y -> y).max().orElse(99);
        facts.add(String.format(Locale.ROOT, "heights over the floor: skulls stop %.2f-%.2f, %d mobs first seen at %.2f or higher,"
                + " %d resting at %.2f or lower", endLow, endHigh, appeared.size(), appearLow, rested.size(), restHigh));
        if (endLow < 3 || endHigh > 7) problems.add("skulls stop " + endLow + "-" + endHigh + " over the floor, real camps 3.6");
        if (appeared.isEmpty() || appearLow < 4) problems.add("a mob appeared " + appearLow + " over the floor, real camps 5.8");
        if (rested.isEmpty() || restHigh > 0.1) problems.add("a mob did not drop to the floor (" + restHigh + ", " + rested.size() + " seen)");
        if (total != 15) problems.add("F7 camp has " + total + " mobs, want 15 (8 + floor)");
        if (st[5] != 1 || st[3] != total || st[2] != total) problems.add("the camp did not finish: " + java.util.Arrays.toString(st));
        if (!greeted || !moveLine || !pass) problems.add("Watcher lines missing (greeting " + greeted + ", move " + moveLine + ", pass " + pass + ")");
        if (!earlyHitTried || !earlyHitSurvived) problems.add("a mob hit before the move time died (or was never tried)");
        if (paths.size() != total || firstLen != 4 || laterLen != total - 4) problems.add("trip lengths are not 16.1 / 11.9");
        if (matched != paths.size()) problems.add("the Blood Camp helper predicted " + matched + " of " + paths.size() + " landings within a block");
        if (tagged.size() < seenMobs.size() - 1 || tagged.isEmpty()) problems.add("Blood Mobs ESP tagged only " + tagged.size() + " of " + seenMobs.size());
        if (!census.contains(total + " skull trips (4 first wave)")) problems.add("no matching camp census line: " + census);
        if (portal == null || !portalByLine) problems.add("the portal did not open on the Watcher's line");
    }

    // ---- 1129-sim-boomer ---------------------------------------------------------------------------------------------

    private static final String WALK = "com.killer560.hub.bloodcamp.BloodCampWalk";

    /** 1129-sim-boomer: see the class doc. */
    @SuppressWarnings("unchecked")
    private static void boomer(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        if (!ctx.computeOnClient(mc -> dev.testkit.gametest.mod.Mod.isCheat())) {
            facts.add("legit jar: no Move Around");
            return;
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(CAMP_CLS, "setBoomerEvery", new Class<?>[]{int.class}, new Object[]{1});
            ModUnderTest.set(ModUnderTest.config(BC_CFG), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config(BC_CFG), "setAuraEnabled", false);
            ModUnderTest.set(ModUnderTest.config(BC_CFG), "setMoveAround", false);
        });
        long mark = LogTap.mark();
        double[] c = intoBlood(ctx, true, problems);
        if (c == null) {
            return;
        }
        int killableAt = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                "com.killer560.hub.bloodcamp.BloodCampMoveTimer", "fastWatcherMoveTicksForTest",
                new Class<?>[]{String.class}, new Object[]{"F7"}));
        int[] st = state(ctx);
        for (int i = 0; i < 1200 && (st[0] < killableAt + 2 || ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(CAMP_CLS, "liveMobIds")).isEmpty())); i++) {
            ctx.waitTicks(1);
            st = state(ctx);
        }
        int[] b0 = boomers(ctx);
        if (b0[0] != st[4] || st[4] == 0) {
            problems.add("setBoomerEvery(1) did not make every trip a Boomer: " + java.util.Arrays.toString(b0) + " of " + st[4]);
            return;
        }
        // Move Around OFF: one mob killed right next to him. Its TNT must go off ~60 ticks later and hit him.
        int fuse = killNextTo(ctx, c);
        int[] a = boomers(ctx);
        boolean line = LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("'sploded on you for "));
        // Aura + Move Around ON: three more killed next to him, then the rest wherever they stand.
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(WALK, "resetStats");
            ModUnderTest.set(ModUnderTest.config(BC_CFG), "setAuraEnabled", true);
            ModUnderTest.set(ModUnderTest.config(BC_CFG), "setMoveAround", true);
        });
        int near = 0;
        for (int i = 0; i < 8; i++) {
            if (killNextTo(ctx, c) >= 0) near++;
        }
        for (int t = 0; t < 1600 && state(ctx)[5] == 0; t += 5) {
            for (int k = 0; k < 5; k++) tick(ctx);
            List<Integer> live = ctx.computeOnClient(mc -> (List<Integer>) ModUnderTest.staticCall(CAMP_CLS, "liveMobIds"));
            if (t % 100 == 0 && !live.isEmpty()) {
                SimBloodRushTests.onServer(ctx, (level, sp) -> {
                    for (int id : live) {
                        if (level.getEntity(id) instanceof LivingEntity l) l.hurtServer(level, level.damageSources().playerAttack(sp), 5f);
                    }
                    return null;
                });
            }
        }
        for (int k = 0; k < 80; k++) tick(ctx);
        int[] b = boomers(ctx);
        int flees = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(WALK, "tntFlees"));
        facts.add(String.format(Locale.ROOT, "boomers %d; Move Around OFF: TNT went off %d ticks after the kill, hits %d, chat line %s;"
                + " Move Around ON: %d killed next to him, TNTs %d, hits %d, flee ticks %d; camp done %s",
                b0[0], fuse, a[2], line, near, b[1] - a[1], b[2] - a[2], flees, state(ctx)[5] == 1));
        if (a[1] < 1 || a[2] < 1 || !line) problems.add("Move Around OFF: the Boomer's TNT did not hit him (booms " + a[1] + ", hits " + a[2] + ", chat " + line + ")");
        if (fuse < 55 || fuse > 66) problems.add("the TNT went off " + fuse + " ticks after the kill, want ~60");
        if (near < 8 || b[1] - a[1] < 8) problems.add("Move Around ON: only " + near + " kills next to him, " + (b[1] - a[1]) + " TNTs - nothing tested");
        if (flees == 0) problems.add("Move Around never walked out of a TNT");
        if (b[2] != a[2]) problems.add("Move Around ON: " + (b[2] - a[2]) + " Boomer TNT(s) still hit him");
    }

    private static int[] boomers(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(CAMP_CLS, "boomerState"));
    }

    private static final java.util.ArrayDeque<String> TRACE = new java.util.ArrayDeque<>();
    private static int hitsSeen;

    /** One tick, kept in a short trace (him, every lit TNT, his keys) that is printed with the floor when a TNT hits him. */
    private static void tick(ClientGameTestContext ctx) {
        ctx.waitTicks(1);
        TRACE.add(ctx.computeOnClient(mc -> {
            var p = mc.player;
            StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "me %.2f,%.2f,%.2f yaw %.0f keys %s%s%s%s%s flees %d tnt", p.getX(), p.getY(), p.getZ(),
                    p.getYRot(), mc.options.keyUp.isDown() ? "W" : "", mc.options.keyDown.isDown() ? "S" : "", mc.options.keyLeft.isDown() ? "A" : "",
                    mc.options.keyRight.isDown() ? "D" : "", mc.options.keyJump.isDown() ? "J" : "", (Integer) ModUnderTest.staticCall(WALK, "tntFlees")));
            for (var t : mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.PrimedTnt.class, p.getBoundingBox().inflate(20))) {
                b.append(String.format(Locale.ROOT, " #%d %.2f,%.2f f%d", t.getId(), t.getX(), t.getZ(), t.getFuse()));
            }
            return b.toString();
        }));
        while (TRACE.size() > 70) TRACE.removeFirst();
        int hits = boomers(ctx)[2];
        if (hits > hitsSeen && ctx.computeOnClient(mc -> (Boolean) mc.options.keyUp.isDown() || (Integer) ModUnderTest.staticCall(WALK, "tntFlees") > 0)) {
            TRACE.forEach(l -> System.out.println("[boomtrace] " + l));
            String floor = ctx.computeOnClient(mc -> {
                var at = mc.player.blockPosition();
                StringBuilder b = new StringBuilder("[boomtrace] floor around " + at.toShortString() + " (rows z-12..z+12, cols x-12..x+12; # wall, . floor, _ hole)");
                for (int dz = -12; dz <= 12; dz++) {
                    b.append("\n[boomtrace] ");
                    for (int dx = -12; dx <= 12; dx++) {
                        var q = at.offset(dx, 0, dz);
                        boolean wall = !mc.level.getBlockState(q).getCollisionShape(mc.level, q).isEmpty();
                        b.append(dx == 0 && dz == 0 ? '@' : wall ? '#' : mc.level.getBlockState(q.below()).getCollisionShape(mc.level, q.below()).isEmpty() ? '_' : '.');
                    }
                }
                return b.toString();
            });
            System.out.println(floor);
        }
        hitsSeen = hits;
    }

    /** Puts him 1.5 blocks from a live mob, kills it on the server and waits for its TNT: the ticks from the kill to the
     *  boom, or -1 when no mob was alive. */
    @SuppressWarnings("unchecked")
    private static int killNextTo(ClientGameTestContext ctx, double[] c) {
        List<Integer> live = List.of();
        for (int i = 0; i < 600 && live.isEmpty(); i++) {
            ctx.waitTicks(1);
            live = ctx.computeOnClient(mc -> (List<Integer>) ModUnderTest.staticCall(CAMP_CLS, "liveMobIds"));
        }
        if (live.isEmpty()) return -1;
        int id = live.get(0);
        double[] at = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            Entity e = level.getEntity(id);
            return e == null ? null : new double[]{e.getX(), e.getY(), e.getZ()};
        });
        if (at == null) return -1;
        double dx = Math.signum(c[0] - at[0]), dz = Math.signum(c[2] - at[2]);
        SimMobFloorTests.teleport(ctx, at[0] + (dx == 0 ? 1.5 : dx * 1.06), c[1], at[2] + (dz == 0 ? 0 : dz * 1.06));
        ctx.waitTicks(3);
        int before = boomers(ctx)[1];
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            if (level.getEntity(id) instanceof LivingEntity l) l.hurtServer(level, level.damageSources().playerAttack(sp), 5f);
            return null;
        });
        for (int t = 1; t <= 90; t++) {
            tick(ctx);
            if (boomers(ctx)[1] > before) return t;
        }
        return 90;
    }

    private static final List<String> KILL_LINES = List.of("I'm impressed.", "That one was weak anyway.",
            "Aw, I liked that one.", "Very nice.", "Not bad.");
    private static final List<String> SUMMON_LINES = List.of("This guy looks like a fighter.", "Go and live again!", "Not bad.",
            "You'll do.", "Go, fight!", "Hmmm... this one!");

    /** 1121-sim-watcher-real: the camp's timing and the Watcher's flight against the real camps (see the class doc). */
    @SuppressWarnings("unchecked")
    private static void watcher(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        long mark = LogTap.mark(); // before intoBlood: the greeting is said on the teleport in
        double[] c = intoBlood(ctx, true, problems);
        if (c == null) {
            return;
        }
        int[] wid = {-1};
        List<int[]> lineTicks = new ArrayList<>();   // {camp tick, index into lines}
        List<String> lines = new ArrayList<>();
        List<Integer> tripStarts = new ArrayList<>(), killTicks = new ArrayList<>();
        List<double[]> tripWatcher = new ArrayList<>();   // Watcher {x, y, z} on each trip's start tick
        double maxStep = 0, path = 0;
        double[] prev = null;
        int prevTick = -1, lastTick = -1, sent = 0, killed = 0;
        String greetAt = "none", midAt = "none";
        int moveAt = -1;
        boolean done = false;
        for (int t = 0; t < 3000 && !done; t++) {
            ctx.waitTicks(1);
            // One server-thread read: camp state and the Watcher's position at the same tick.
            Object[] snap = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                int[] st = (int[]) ModUnderTest.staticCall(CAMP_CLS, "state");
                Entity w = wid[0] >= 0 ? level.getEntity(wid[0]) : null;
                if (w == null) {
                    for (Entity e : level.getAllEntities()) {
                        if (e.hasCustomName() && "The Watcher".equals(e.getCustomName().getString())) {
                            w = e;
                            wid[0] = e.getId();
                            break;
                        }
                    }
                }
                return new Object[]{st, w == null ? null : new double[]{w.getX(), w.getY(), w.getZ()}};
            });
            int[] st = (int[]) snap[0];
            double[] w = (double[]) snap[1];
            for (String l : LogTap.since(mark)) {
                int i = l.indexOf("[BOSS] The Watcher: ");
                if (l.contains("[CHAT]") && i >= 0) {
                    lineTicks.add(new int[]{lastTick, lines.size()});
                    lines.add(l.substring(i + 20).trim());
                    if (lines.get(lines.size() - 1).equals("Let's see how you can handle this.")) moveAt = lastTick;
                }
            }
            mark = LogTap.mark();
            done = st[5] == 1;
            if (st[0] < 0) {
                continue;
            }
            lastTick = st[0];
            if (w != null) {
                double dx = w[0] - c[0], dz = w[2] - c[2], dy = w[1] - c[1];
                if (st[0] <= 5 && greetAt.equals("none")) greetAt = String.format(Locale.ROOT, "%.1f/%.1f", Math.hypot(dx, dz), dy);
                if (moveAt >= 0 && st[0] >= moveAt + 10 && midAt.equals("none")) midAt = String.format(Locale.ROOT, "%.1f/%.1f", Math.hypot(dx, dz), dy);
                if (st[0] <= 5 && (Math.hypot(dx, dz) > 1 || dy < 2.5 || dy > 3.5)) problems.add("greeting: Watcher " + greetAt + " (horizontal/up) from the center, want <=1 and 2.5-3.5 up");
                if (prev != null && st[0] > prevTick) {
                    double d = Math.sqrt(Math.pow(w[0] - prev[0], 2) + Math.pow(w[1] - prev[1], 2) + Math.pow(w[2] - prev[2], 2));
                    maxStep = Math.max(maxStep, d / (st[0] - prevTick));
                    path += d;
                }
                prev = w;
                prevTick = st[0];
            }
            while (sent < st[1]) {
                tripStarts.add(st[0]);
                tripWatcher.add(w);
                sent++;
            }
            while (killed < st[3]) {
                killTicks.add(st[0]);
                killed++;
            }
            int killableAt = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                    "com.killer560.hub.bloodcamp.BloodCampMoveTimer", "fastWatcherMoveTicksForTest",
                    new Class<?>[]{String.class}, new Object[]{"F7"}));
            if (st[0] >= killableAt + 2) {
                SimBloodRushTests.onServer(ctx, (level, sp) -> {
                    for (int id : (List<Integer>) ModUnderTest.staticCall(CAMP_CLS, "liveMobIds")) {
                        if (level.getEntity(id) instanceof LivingEntity l) l.hurtServer(level, level.damageSources().playerAttack(sp), 5f);
                    }
                    return null;
                });
            }
        }
        ctx.waitTicks(5);
        for (String l : LogTap.since(mark)) {
            int i = l.indexOf("[BOSS] The Watcher: ");
            if (l.contains("[CHAT]") && i >= 0) {
                lineTicks.add(new int[]{lastTick, lines.size()});
                lines.add(l.substring(i + 20).trim());
            }
        }
        List<double[]> paths = ctx.computeOnClient(mc -> (List<double[]>) ModUnderTest.staticCall(CAMP_CLS, "paths"));
        int[] st = state(ctx);
        StringBuilder timeline = new StringBuilder();
        for (int[] lt : lineTicks) timeline.append(lt[0]).append(' ').append(lines.get(lt[1])).append(" | ");
        facts.add(String.format(Locale.ROOT, "watcher: done %s, %d mobs, trips at %s, kills at %s; lines %s; Watcher greet %s,"
                        + " after the move line %s, fastest %.2f b/t, flew %.0f blocks",
                done, st[4], tripStarts, killTicks, timeline, greetAt, midAt, maxStep, path));
        if (!done || st[4] != 15 || st[3] != 15) {
            problems.add("the camp did not finish with 15 kills: " + java.util.Arrays.toString(st));
            return;
        }
        if (lines.isEmpty() || !lines.get(0).equals("Ah, we meet again. As I foresaw...")) {
            problems.add("first Watcher line is '" + (lines.isEmpty() ? "none" : lines.get(0)) + "', want 'Ah, we meet again. As I foresaw...'");
        }
        int[][] first = {{114, 228}, {132, 281}, {142, 292}, {173, 301}};
        for (int i = 0; i < 4 && i < tripStarts.size(); i++) {
            int k = tripStarts.get(i);
            if (k < first[i][0] || k > first[i][1]) problems.add("first-wave trip " + (i + 1) + " left at " + k + ", real " + first[i][0] + "-" + first[i][1]);
        }
        int move = -1;
        for (int[] lt : lineTicks) if (lines.get(lt[1]).equals("Let's see how you can handle this.")) move = lt[0];
        // The real F7 line follows the fourth skull (alpha camps: 4th at 292, line at 332); early ones leave it near 307.
        int latest = Math.max(316, (tripStarts.size() > 3 ? tripStarts.get(3) : 0) + 45);
        if (move < 300 || move > latest) problems.add("'Let's see how you can handle this.' at " + move + ", want 300-" + latest);
        if (tripStarts.size() == 15 && move > 0) {
            int gap = tripStarts.get(4) - move;
            if (gap < 134 || gap > 200) problems.add("first later trip " + gap + " after the move line, real 134-200");
        }
        // He comments on some skulls and kills, not all, and never within 40 ticks of his last line.
        int summons = 0, enough = 0, last = -1000;
        for (int[] lt : lineTicks) {
            String l = lines.get(lt[1]);
            if (l.equals("That will be enough for now.")) enough++;
            if (!SUMMON_LINES.contains(l) && !KILL_LINES.contains(l)) continue;
            if (SUMMON_LINES.contains(l) && !l.equals("Not bad.")) {
                summons++;
                if (tripStarts.stream().noneMatch(k -> Math.abs(lt[0] - k) <= 3)) problems.add("summon line '" + l + "' at " + lt[0] + " with no skull leaving");
            }
            if (lt[0] - last < 37) problems.add("two Watcher lines " + (lt[0] - last) + " ticks apart at " + lt[0]);
            last = lt[0];
        }
        facts.add(summons + " summon line(s) for 15 skulls");
        if (summons < 2 || summons > 11) problems.add(summons + " summon lines for 15 skulls, real camps about 8 of every kind");
        if (enough > 1) problems.add("'That will be enough for now.' said " + enough + " times");
        for (int[] lt : lineTicks) {
            if (SUMMON_LINES.contains(lines.get(lt[1])) || !KILL_LINES.contains(lines.get(lt[1]))) continue;
            boolean near = false;
            for (int k : killTicks) if (lt[0] - k >= 4 && lt[0] - k <= 30) near = true;
            if (!near) problems.add("kill line '" + lines.get(lt[1]) + "' at " + lt[0] + " is not 4-30 after a kill");
        }
        int pass = -1;
        for (int[] lt : lineTicks) if (lines.get(lt[1]).equals("You have proven yourself. You may pass.")) pass = lt[0];
        int lastKill = killTicks.isEmpty() ? -1 : killTicks.get(killTicks.size() - 1);
        if (pass < 0 || pass - lastKill < 5 || pass - lastKill > 30) problems.add("pass line at " + pass + ", last kill " + lastKill + ", want 5-30 after it");
        if (!lines.isEmpty() && !lines.get(lines.size() - 1).equals("You have proven yourself. You may pass.")) problems.add("last line is '" + lines.get(lines.size() - 1) + "', want the pass line");
        for (int i = 0; i < tripWatcher.size() && i < paths.size(); i++) {
            double[] w = tripWatcher.get(i), p = paths.get(i);
            if (w == null) {
                problems.add("no Watcher found on the server at trip " + (i + 1));
                break;
            }
            double h = Math.hypot(w[0] - p[0], w[2] - p[2]), up = w[1] - p[1];
            if (h > 3 || up < 0.4 || up > 1.6) problems.add(String.format(Locale.ROOT, "trip %d: Watcher %.1f blocks from its case, %.1f above the skull (want <=3, 0.4-1.6)", i + 1, h, up));
        }
        if (!midAt.equals("none")) {
            String[] hv = midAt.split("/");
            double h = Double.parseDouble(hv[0]), up = Double.parseDouble(hv[1]);
            if (h > 1 || up < 2.5 || up > 3.5) problems.add("after the move line the Watcher is " + midAt + " (horizontal/up) from the center, want <=1 and 2.5-3.5 up");
        }
        if (maxStep > 1.0) problems.add(String.format(Locale.ROOT, "the Watcher moved %.2f blocks in one tick", maxStep));
        if (path < 60) problems.add(String.format(Locale.ROOT, "the Watcher flew only %.0f blocks (he flies to the cases)", path));
    }

    private static void campOff(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        long mark = LogTap.mark();
        double[] c = intoBlood(ctx, false, problems);
        if (c == null) {
            return;
        }
        boolean standIn = false;
        for (int i = 0; i < 200 && !standIn; i += 5) {
            ctx.waitTicks(5);
            standIn = LogTap.since(mark).stream().anyMatch(l -> l.contains("[BossSim] Blood done (stand-in)"));
        }
        int[] st = state(ctx);
        boolean watcher = LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[BOSS] The Watcher"));
        int starred = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_MOBS, "starredCount"));
        facts.add("off: camp state " + java.util.Arrays.toString(st) + ", Watcher line " + watcher + ", stand-in portal " + standIn
                + ", starred " + starred);
        if (st[0] != -1 || st[4] != 0 || watcher) problems.add("the camp ran with Watcher Blood Camp off");
        if (!standIn) problems.add("the five-second stand-in did not open the portal");
        if (starred != 0) problems.add(starred + " starred mobs with Spawn Starred Mobs off");
    }

    private static void println(String s) {
        System.out.println("[" + SimBloodCampTests.class.getSimpleName() + "] " + s);
    }
}
