package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * killer560 2026-12-28: "The blood rush ... needs to be tick perfect on whatever map it finds." The Autopilot's Blood Rush
 * (Clear) with a Hyperion over his recorded floors ({@link RushFloors1223}), every answer held {@value #PING_MS} ms.
 * <ul>
 *   <li>{@code 1228-sim-ac-rush-quiz}, {@code -keys}: each door's first click leaves within
 *   {@value #MAX_CLICK} tick of the landing at it (three on a jar that turns only after landing), and the trip to the Blood
 *   door (or its click) starts within {@value #MAX_BLOOD} ticks of its key. Each prints the ticks to the open Blood door.</li>
 *   <li>{@code 1228-sim-ac-rush-back}: a key room is left on a cast its last mob lives through. He has its key within
 *   {@value #MAX_BACK} ticks of being told, not once the 60 tick wait for the map's clear runs out.</li>
 *   <li>{@code 1228-sim-ac-rush-farkey}: the only Wither Key lies in a walled-in house. The wall goes once he has left the
 *   key twice (a teammate's Superboom): he still gets it, within {@value #MAX_AGAIN} ticks, and the Blood door opens.</li>
 *   <li>{@code 1228-sim-ac-rush-farmob}: the mob with that key lives on in the house and the room is given up. The wall
 *   goes then: he goes back in for it, within {@value #MAX_AGAIN} ticks, instead of waiting at the door for good.</li>
 *   <li>{@code 1228-sim-ac-rush-pair}: no warp or cast behind an opened door is held back by the door's click: the mod
 *   no longer counts it as one that could take them. Prints the ticks from each click to the first cast.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcRushTick1228Tests implements FabricClientGameTest {
    private static final String BACK = "1228-sim-ac-rush-back";
    private static final String FAR_KEY = "1228-sim-ac-rush-farkey";
    private static final String FAR_MOB = "1228-sim-ac-rush-farmob";
    private static final String PAIR = "1228-sim-ac-rush-pair";
    private static final Map<String, RushFloors1223.Floor> FLOORS = new java.util.LinkedHashMap<>();
    static {
        FLOORS.put("1228-sim-ac-rush-quiz", RushFloors1223.QUIZ);
        FLOORS.put("1228-sim-ac-rush-keys", RushFloors1223.QUIZ_KEYS);
        FLOORS.put(BACK, RushFloors1223.QUIZ);
        FLOORS.put(FAR_KEY, RushFloors1223.FAR_KEY);
        FLOORS.put(FAR_MOB, RushFloors1223.FAR_KEY);
        FLOORS.put(PAIR, RushFloors1223.QUIZ_KEYS);
    }
    private static final int PING_MS = 80;
    private static final int MAX_CLICK = 1;
    private static final int MAX_BLOOD = 2;
    private static final int MAX_BACK = 12;
    /** The longest wait between two tries for a left key (320), and one try. */
    private static final int MAX_AGAIN = 400;
    /** The house's wall and stairs between the stand he gets to and the key. */
    private static final BlockPos WALL_FROM = new BlockPos(-122, -30, -126);
    private static final BlockPos WALL_TO = new BlockPos(-118, -27, -125);
    /** The house's room, and the spot in it where the test keeps the room's last mob. */
    private static final AABB HOUSE_ROOM = new AABB(-136, -64, -136, -40, 200, -104);
    private static final net.minecraft.world.phys.Vec3 IN_HOUSE = new net.minecraft.world.phys.Vec3(-119.5, -30, -120.5);
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String DA = "autosecret.DungeonsAutopilot";
    /** The room whose last mob lives, and its tile on the floor. */
    private static final String LIVES = "Beams";
    private static final AABB LIVES_BOX = new AABB(-104, -64, -104, -72, 200, -72);
    private static final Pattern CLICK = Pattern.compile("\\[AutoClear\\] clicked wither door (\\d+) at ");
    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : FLOORS.keySet()) {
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
        for (int i = Integer.getInteger("testkit.rushRepeat", 1); i > 0; i--) {
            rows.forEach(n -> floor(ctx, n));
        }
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
            ctx.runOnClient(mc -> settings(back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(FLOORS.get(name), Map.of(), FLOORS.get(name) == RushFloors1223.FAR_KEY)));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return;
            }
            SimAutoClearTests.setSlot(ctx, 3, "HYPERION");
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            if (name.equals(BACK)) {
                oneThatLives(ctx, facts, bad);
            }
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> Latency.install(PING_MS));
            ctx.waitTicks(20);
            run(ctx, name, bad, facts);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                Latency.remove();
                try {
                    Mod.staticCall(DA, "setOn", false);
                } finally {
                    SimAcRushFirst1223Tests.putBack(back);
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

    private static void settings(Deque<AutoCloseable> back) {
        back.push(Mod.with(AS, "AutoEnable", false));
        back.push(Mod.with(AS, "Mode", Mod.enumValue(AS + "$Mode", "SECRET_THEN_CLEAR")));
        back.push(Mod.with(AS, "BloodRush", Mod.enumValue(AS + "$BloodRush", "CLEAR")));
        back.push(Mod.with(AS, "DisableAfterBloodRush", true));
        back.push(Mod.with(AS, "ClearBeforeSecret", false));
        back.push(Mod.with(AS, "DoPuzzles", false));
        back.push(Mod.with(AC, "Enabled", true));
        back.push(Mod.with(AC, "PickUpKeys", true));
        back.push(Mod.with(AC, "ClearYellowRoom", false));
        back.push(Mod.with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", false));
    }

    /** Leaves one mob in {@link #LIVES}, one no blast hurts: the room's only cast is the one he leaves on. */
    private static void oneThatLives(ClientGameTestContext ctx, List<String> facts, List<String> bad) {
        int[] found = {-1};
        onServer(ctx, () -> {
            List<Mob> mobs = mobs();
            found[0] = mobs.size();
            for (int i = 1; i < mobs.size(); i++) {
                var level = server().overworld();   // (a sim mob refuses the world's damage, kill() with it)
                mobs.get(i).hurtServer(level, level.damageSources().playerAttack(server().getPlayerList().getPlayers().getFirst()), 1.0E9f);
            }
            if (!mobs.isEmpty()) {
                dev.testkit.compat.McEntities.setInvulnerable(mobs.getFirst(), true);
            }
        });
        ctx.waitTicks(20);
        int[] now = {-1};
        onServer(ctx, () -> now[0] = mobs().size());
        facts.add(found[0] + " mob(s) in " + LIVES + ", " + now[0] + " left, that no cast hurts");
        if (now[0] != 1) {
            bad.add("setup: not one mob in " + LIVES);
        }
    }

    private static net.minecraft.server.MinecraftServer server() {
        return Minecraft.getInstance().getSingleplayerServer();
    }

    private static List<Mob> mobs() {
        return mobs(LIVES_BOX);
    }

    private static List<Mob> mobs(AABB box) {
        return server().overworld().getEntitiesOfClass(Mob.class, box, LivingEntity::isAlive).stream()
                .sorted(Comparator.comparingInt(Entity::getId)).toList();
    }

    private static void onServer(ClientGameTestContext ctx, Runnable work) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(work));
        ctx.waitTicks(2);
    }

    /**
     * Keeps one mob of the house's room in the house, where no cast hurts it. {@code dies}: the test
     * kills it there once it is the last one, so the room's key lies in the house. {@code held}: its id, and 1 once dead.
     */
    private static void keepInHouse(ClientGameTestContext ctx, int[] held, boolean dies) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            // Only a starred death drops the key: the mob held is a starred one, a miniboss (a player entity) included.
            java.util.Set<?> starred;
            try {
                var list = Mod.cls("roomsim.SimMobs").getDeclaredField("STARRED");
                list.setAccessible(true);
                starred = new java.util.HashSet<>((java.util.Collection<?>) list.get(null));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            List<LivingEntity> mobs = server().overworld().getEntitiesOfClass(LivingEntity.class, HOUSE_ROOM,
                    e -> e.isAlive() && starred.contains(e.getUUID()));
            LivingEntity m = held[0] < 0 ? mobs.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(IN_HOUSE))).orElse(null)
                    : mobs.stream().filter(e -> e.getId() == held[0]).findFirst().orElse(null);
            if (m == null || held[1] > 0) {
                return;
            }
            held[0] = m.getId();
            boolean last = dies && mobs.size() == 1;
            dev.testkit.compat.McEntities.setInvulnerable(m, !last);
            m.teleportTo(IN_HOUSE.x, IN_HOUSE.y, IN_HOUSE.z);
            m.setPos(IN_HOUSE);   // a miniboss's packet listener ignores a teleport
            m.setHealth(m.getMaxHealth());   // and it ignores the invulnerable flag
            if (last) {
                held[1] = 1;
                var level = server().overworld();
                m.hurtServer(level, level.damageSources().playerAttack(server().getPlayerList().getPlayers().getFirst()), 1.0E9f);
            }
        }));
    }

    private static void run(ClientGameTestContext ctx, String name, List<String> bad, List<String> facts) {
        List<String> clicks = new ArrayList<>();
        java.util.Set<String> clicked = new java.util.HashSet<>();
        int landed = -1;
        int unmade = -1;
        int slow = 0;
        int judged = 0;
        int bloodKey = -1;
        int bloodTrip = -1;
        int doorAt = -1;
        int told = -1;
        int backAt = -1;
        int left = 0;
        int leftAt = -1;
        int openedAt = -1;
        int farKeyAt = -1;
        boolean house = FLOORS.get(name) == RushFloors1223.FAR_KEY;
        int[] held = {-1, 0};
        List<Integer> openUses = new ArrayList<>();
        List<Integer> toCast = new ArrayList<>();
        int doorClick = -1;
        int lived0 = SimAcHopTurn1128Tests.counter(ctx, "castSurvivors");
        long seen = LogTap.mark();
        ctx.runOnClient(mc -> Mod.staticCall(DA, "setOn", true));
        int t = 0;
        for (; t < 4000 && doorAt < 0 && backAt < 0; t++) {
            boolean counted = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("util.RightClick", "unpaired"));
            if (house && openedAt < 0 && held[1] == 0) {
                keepInHouse(ctx, held, name.equals(FAR_KEY));
            }
            ctx.waitTicks(1);
            if (t % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                Matcher c = CLICK.matcher(l);
                if (CLICK.matcher(l).find()) {
                    doorClick = t;
                    openUses.add(0);
                } else if (doorClick >= 0 && l.contains("[RightClick] use seq ") && !l.contains("with DUNGEONBREAKER")) {
                    if (counted) {
                        openUses.set(openUses.size() - 1, openUses.getLast() + 1);
                    }
                    if (l.contains("with HYPERION")) {
                        toCast.add(t - doorClick);
                        doorClick = -1;
                    }
                }
                if (bloodKey >= 0 && bloodTrip < 0 && (l.contains("[Path] running ") || CLICK.matcher(l).find())) {
                    bloodTrip = t;
                }
                if (l.contains("has no mobs yet - clicking once it does")) {
                    unmade = t;   // Hypixel makes them on a 10 tick check; a door opened before it loses the key
                }
                if (name.equals(FAR_MOB) && l.contains("[AutoClear] gave up on Deathmite")) {
                    left = 2;
                    leftAt = t;
                }
                if (l.contains("[Path] arrived: the server confirmed the last landing")) {
                    landed = t;
                } else if (l.contains("[AutoClear] key: ") && l.contains("leaving it")) {
                    left++;
                    leftAt = t;
                } else if (openedAt >= 0 && farKeyAt < 0 && l.contains("has obtained Wither Key")) {
                    farKeyAt = t;
                } else if (c.find() && clicked.add(c.group(1))) {
                    // A door he already stood at when its key came has no landing to be judged by.
                    int gap = landed < 0 ? 999 : t - landed;
                    clicks.add(c.group(1) + ":" + gap + (unmade >= Math.max(landed, 0) ? " (waited for the room's mobs)" : ""));
                    if (gap <= 10 && unmade < landed) {
                        judged++;
                        slow += gap > MAX_CLICK ? 1 : 0;
                    }
                } else if (l.contains("has obtained Blood Key")) {
                    bloodKey = t;
                } else if (l.contains("The BLOOD DOOR has been opened!")) {
                    doorAt = t;
                } else if (told >= 0 && l.contains("[AutoClear] key: a key was picked up in " + LIVES)) {
                    backAt = t;
                }
            }
            seen = upTo;
            if (house && openedAt < 0 && left >= 2 && t - leftAt > 60) {
                openedAt = t;
                onServer(ctx, () -> BlockPos.betweenClosed(WALL_FROM, WALL_TO).forEach(b ->
                        server().overworld().setBlockAndUpdate(b, Blocks.AIR.defaultBlockState())));
                onServer(ctx, () -> mobs(HOUSE_ROOM).forEach(m -> dev.testkit.compat.McEntities.setInvulnerable(m, false)));
                t += 2;
            }
            if (openedAt >= 0 && farKeyAt < 0 && t - openedAt > MAX_AGAIN) {
                break;
            }
            if (name.equals(BACK) && told < 0 && SimAcHopTurn1128Tests.counter(ctx, "castSurvivors") > lived0) {
                told = t;
                onServer(ctx, () -> mobs().forEach(m -> dev.testkit.compat.McEntities.setInvulnerable(m, false)));
                t += 2;
            }
        }
        if (name.equals(BACK)) {
            facts.add("told the mob lived on tick " + told + ", its key in hand on tick " + backAt);
            if (told < 0) {
                bad.add("no mob lived through a cast it was left to: nothing was tested");
            } else if (backAt < 0 || backAt - told > MAX_BACK) {
                bad.add("its key came " + (backAt < 0 ? "never" : backAt - told + " ticks later") + ", want " + MAX_BACK);
            }
            return;
        }
        facts.add("Blood door open after " + doorAt + " ticks; door:ticks from landing to click " + clicks + "; Blood Key on tick "
                + bloodKey + ", its trip or click on tick " + bloodTrip);
        if (house) {
            facts.add((name.equals(FAR_KEY) ? "the walled-in key left " + left + " time(s)" : "the room given up on tick " + leftAt)
                    + ", the wall gone on tick " + openedAt + ", the key in hand on tick "
                    + farKeyAt);
            if (openedAt < 0) {
                bad.add("the key was not left twice, or the room not given up: nothing was tested");
            } else if (farKeyAt < 0) {
                bad.add("the key was given up: not picked up within " + MAX_AGAIN + " ticks of its wall going");
            }
            if (doorAt < 0) {
                bad.add("the Blood door never opened");
            }
            return;
        }
        if (name.equals(PAIR)) {
            facts.add("door click to first cast " + toCast + " ticks, uses before it with that click still counted " + openUses);
            if (doorAt < 0 || toCast.size() < 2) {
                bad.add("the Blood door did not open or under 2 doors led to a cast: nothing was tested");
            }
            if (openUses.stream().anyMatch(n -> n > 0)) {
                bad.add("warps or casts left with the door's click still counted: " + openUses);
            }
            return;
        }
        if (doorAt < 0 || judged < 2) {
            bad.add("the Blood door did not open or under 2 doors were clicked from a landing: nothing was tested");
        }
        if (slow > 0) {
            bad.add(slow + " of " + judged + " door(s) clicked over " + MAX_CLICK + " tick after the landing");
        }
        if (bloodKey >= 0 && (bloodTrip < 0 || bloodTrip - bloodKey > MAX_BLOOD)) {
            bad.add("the trip to the Blood door began " + (bloodTrip - bloodKey) + " ticks after its key, want " + MAX_BLOOD);
        }
    }
}
