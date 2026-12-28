package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Auto Clear looking for starred mobs where there are none (mod starsearch-1223, killer560's 19 runs of 2026-12-23).
 * <ul>
 * <li><b>1223-sim-ac-outlived</b>: a room A next door is cleared on the map with two of its starred mobs alive (what an
 * insta clear leaves). Room B is left at its own last death and A's two are not touched. Then the map never clears B: on
 * the visit after that, with B's own mob out of sight, A's two are still not taken (they are never another room's).</li>
 * <li><b>1223-sim-ac-unmade</b>: he lands in a room nobody has stood in or next to. The first roam to its unseen end goes
 * once the server has made the room's mobs, not a few ticks after the landing, and the mob there dies.</li>
 * <li><b>1223-sim-ac-watch</b>: a starred mob passed on a secret route, out of sight again when its room is handed over, is
 * gone to by its last place, in the tick after the last mob in sight died. A jar that watches nothing on a route flies to
 * spots or quadrants after its look.</li>
 * <li><b>1223-sim-ac-warpedoff</b>: during the clear a warp takes him from 16 blocks off a starred mob to the room's other
 * end, out of its range. It is gone back to and dies; a jar that takes every mob gone from nearby for killed hands the room
 * back with it alive, or looks for it elsewhere. A second mob dies in the server tick of that warp: it counts as dead, not as
 * out of view. His chat is open until he is there, so no trip to the mob is on its way: one would plan itself again from the
 * new place and be back at the mob before the clear asked what became of it.</li>
 * </ul>
 * Cheat build only (Auto Clear); a legit jar prints its own skipped rows.
 */
public class SimAcStarSearch1223 {

    private static final String AUTO = SimAcLooking1127.AUTO;
    private static final String ROOM_STATE = SimAcLooking1127.SIM_ROOM_STATE;
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    private static final Pattern ROAM = Pattern.compile("\\[AutoClear\\] roam (\\d+/\\d+ in |to a known mob )");
    /** Ticks he stood in the tile at the first roam: Hypixel makes the mobs at a check every 10 ticks, the packets take one. */
    private static final int MIN_STOOD = 11;
    private static final int MAX_STOOD = 20;

    @dev.testkit.harness.RequiresMod("killer560smod")
    public static class Outlived implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            String name = "1223-sim-ac-outlived";
            SimAcStraySolved1129Tests.runCase(ctx, name, true, (failures, p) -> outlived(ctx, name, failures, p));
        }
    }

    public static class Unmade implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            SimAcLooking1127.run(ctx, "1223-sim-ac-unmade", SimAcStarSearch1223::unmade);
        }
    }

    public static class Watch implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            SimAcLooking1127.run(ctx, "1223-sim-ac-watch", SimAcStarSearch1223::watch);
        }
    }

    public static class WarpedOff implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            SimAcLooking1127.run(ctx, "1223-sim-ac-warpedoff", SimAcStarSearch1223::warpedOff);
        }
    }

    // ---- 1223-sim-ac-outlived ----

    private static void outlived(ClientGameTestContext ctx, String name, List<String> failures,
                                 SimAcStraySolved1129Tests.Pair p) {
        roomState(ctx, "clearRoom", p.a());
        UUID[] a1 = SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
        UUID[] a2 = SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
        roomState(ctx, "markCleared", p.a());
        UUID[] own = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        // B's second mob, out of everything's sight: the map keeps B open at the first one's death.
        UUID[] parked = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        BlockPos far = SimAcLooking1127.farFloor(ctx, SimAutoClearTests.floor(ctx), p.in());
        if (a1 == null || a2 == null || own == null || parked == null || far == null) {
            failures.add("setup: could not place the four zombies (far floor " + far + ")");
            return;
        }
        SimAutoClear1020Tests.moveMob(ctx, parked, Vec3.atBottomCenterOf(far));
        ctx.waitTicks(20);
        boolean aCleared = SimAcStraySolved1129Tests.isCleared(ctx, p.a());
        boolean bCleared = SimAcStraySolved1129Tests.isCleared(ctx, p.b());
        if (!aCleared || bCleared || !alive(ctx, p.a(), a1, p.deep()) || !alive(ctx, p.a(), a2, p.deep())) {
            failures.add("setup: " + p.a() + " cleared " + aCleared + ", " + p.b() + " cleared " + bCleared
                    + ", or its two mobs are not alive, so the case proves nothing");
            return;
        }
        SimAcStraySolved1129Tests.Outcome o = SimAcStraySolved1129Tests.clear(ctx, p.b(), t -> { });
        boolean ownDead = !alive(ctx, p.b(), own, p.in());
        boolean a1Alive = alive(ctx, p.a(), a1, p.deep());
        boolean a2Alive = alive(ctx, p.a(), a2, p.deep());
        String line = String.format(Locale.US, "%s next to %s (cleared with its mobs alive): own mob dead %s, %s's mobs alive"
                + " %s %s, %s", p.b(), p.a(), ownDead, p.a(), a1Alive, a2Alive, o);
        println(name, line);
        if (!ownDead || o.r.uses == 0) {
            failures.add("Auto Clear did not kill " + p.b() + "'s own mob (the case did not act): " + line);
        }
        if (o.took || !a1Alive || !a2Alive) {
            failures.add("the mobs of the cleared " + p.a() + " were taken for " + p.b() + "'s: " + line);
        }
        if (o.done == null) {
            failures.add(p.b() + " was not done at its last death: " + line);
            return;
        }

        // The map never clears B, so it is handed back. A's two are still A's: on that visit too they are left alone, with B's
        // own last mob out of sight (his 12-28 run: the visit after took all of an insta cleared Layers' 18 for Overgrown).
        boolean back = false;
        int waited = 0;
        while (!back && waited < 300) {
            ctx.waitTicks(1);
            waited++;
            back = ((List<?>) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "drainHandBackReturns"))).contains(p.b());
        }
        if (!back) {
            failures.add(p.b() + " was never handed back although the map does not clear it");
            return;
        }
        long mark = LogTap.mark();
        SimAcStraySolved1129Tests.Outcome o2 = SimAcStraySolved1129Tests.clear(ctx, p.b(), t -> { });
        boolean took = o2.took;
        a1Alive = alive(ctx, p.a(), a1, p.deep());
        a2Alive = alive(ctx, p.a(), a2, p.deep());
        long roams = LogTap.since(mark).stream().filter(l -> ROAM.matcher(l).find()).count();
        String line2 = String.format(Locale.US, "handed back after %d tick(s): %s's mobs alive %s %s, %d roam(s), %s", waited,
                p.a(), a1Alive, a2Alive, roams, o2);
        println(name, line2);
        if (roams == 0 || o2.r.uses == 0) {
            failures.add("the visit after did not go looking for " + p.b() + "'s own mob (the case did not act): " + line2);
        }
        if (took || !a1Alive || !a2Alive) {
            failures.add("on the visit after, the mobs of the cleared " + p.a() + " were taken for " + p.b() + "'s: " + line2);
        }
        // B's own last mob still ends B.
        SimAutoClear1020Tests.moveMob(ctx, parked, Vec3.atBottomCenterOf(p.in()));
        ctx.waitTicks(20);
        SimAcStraySolved1129Tests.Outcome o3 = SimAcStraySolved1129Tests.clear(ctx, p.b(), t -> { });
        for (int i = 0; i < 40 && !SimAcStraySolved1129Tests.isCleared(ctx, p.b()); i++) {
            ctx.waitTicks(1);
        }
        boolean parkedDead = !alive(ctx, p.b(), parked, p.in());
        boolean cleared = SimAcStraySolved1129Tests.isCleared(ctx, p.b());
        String line3 = String.format(Locale.US, "its last mob back in %s: dead %s, cleared %s, %s", p.b(), parkedDead, cleared, o3);
        println(name, line3);
        if (!parkedDead || !cleared) {
            failures.add("the room's own last mob did not end it: " + line3);
        }
    }

    // ---- 1223-sim-ac-unmade ----

    private static void unmade(ClientGameTestContext ctx, String name, List<String> failures) {
        Ends r = longRoom(ctx, name, failures, true);
        if (r == null) {
            return;
        }
        SimAcLooking1127.killFloorMobs(ctx, r.room);
        UUID[] z = SimAcLooking1127.spawnZombie(ctx, r.far);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        try {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
            ctx.waitTicks(60);
            countsInSim(ctx, true);
            SimAcLooking1127.teleport(ctx, r.near);
            Vec3 stand = Vec3.atBottomCenterOf(r.near);
            ctx.waitFor(mc -> mc.player.position().distanceTo(stand) < 1.5, 200);
            AtomicReference<String> done = new AtomicReference<>();
            AtomicReference<String> gaveUp = new AtomicReference<>();
            int[] roamAt = {-1};
            boolean[] loaded = {false};
            String[] roam = {"none"};
            long mark = LogTap.mark();
            SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "unmade",
                    () -> SimAcLooking1127.startClear(r.room, done, gaveUp), t -> {
                        if (roamAt[0] >= 0) {
                            return;
                        }
                        loaded[0] |= z != null && ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]));
                        String l = firstRoam(mark);
                        if (l != null) {
                            roamAt[0] = ctx.computeOnClient(mc -> stood(r.near));
                            roam[0] = l;
                        }
                    });
            boolean dead = z != null && !alive(ctx, r.room, z, r.far);
            String line = String.format(Locale.US, "%s: first roam after %d tick(s) in the room (%s), far mob %.0f blocks off"
                            + " dead %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d", r.room, roamAt[0], roam[0],
                    stand.distanceTo(Vec3.atBottomCenterOf(r.far)), dead, done.get(), gaveUp.get(), res.ticks, res.uses);
            println(name, line);
            if (z == null || loaded[0]) {
                failures.add("premise: the far mob was " + (z == null ? "not spawned" : "in sight before the roam") + ": " + line);
            }
            if (roamAt[0] < 0) {
                failures.add("no roam to the unseen end: " + line);
            } else if (roamAt[0] < MIN_STOOD) {
                failures.add("the roam left before the server could have made the room's mobs (want " + MIN_STOOD + " to "
                        + MAX_STOOD + " ticks in it): " + line);
            } else if (roamAt[0] > MAX_STOOD) {
                failures.add("the roam went long after the room was made (want at most " + MAX_STOOD + "): " + line);
            }
            if (!dead) {
                failures.add("the mob at the far end was not killed: " + line);
            }
        } finally {
            countsInSim(ctx, false);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
    }

    /** Ticks he has stood in the tile of {@code p}, by the mod's own count. Client thread. */
    private static int stood(BlockPos p) {
        String c = "com.killer560.hub.instaclearwarning.BlockInstaClear";
        int cell = (Integer) ModUnderTest.staticCall(c, "roomCell", new Class<?>[]{double.class, double.class},
                new Object[]{p.getX() + 0.5, p.getZ() + 0.5});
        return (Integer) ModUnderTest.staticCall(c, "testStood", new Class<?>[]{int.class}, new Object[]{cell});
    }

    /** The mod's test switch: the sim's rooms are made by who stood where, as on Hypixel. An older jar has none. */
    static void countsInSim(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Class.forName(KEY_ROOMS).getMethod("testCountsInSim", boolean.class).invoke(null, on);
            } catch (ReflectiveOperationException e) {
                System.out.println("[starsearch-1223] this jar has no testCountsInSim");
            }
        });
    }

    // ---- 1223-sim-ac-watch ----

    private static void watch(ClientGameTestContext ctx, String name, List<String> failures) {
        Ends r = longRoom(ctx, name, failures, false);
        if (r == null) {
            return;
        }
        BlockPos[] by = SimAcLooking1127.floors(ctx, r.far.offset(4, 0, 0), r.near.offset(3, 0, 0));
        if (by[0] == null || by[1] == null) {
            failures.add("premise: no floor beside the two ends of " + r.room);
            return;
        }
        Object hook = SecretHook.get();
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        try {
            SimAcLooking1127.teleport(ctx, by[0]);
            ctx.waitTicks(40);
            SimAcLooking1127.killFloorMobs(ctx, r.room);
            UUID[] z = SimAcLooking1127.spawnZombie(ctx, r.far);
            UUID[] a = SimAcLooking1127.spawnZombie(ctx, by[1]);
            if (z == null || a == null) {
                failures.add("premise: could not spawn the two zombies in " + r.room);
                return;
            }
            SecretHook.set((BooleanSupplier) () -> true);   // Auto Secret runs a route, Auto Clear is off
            ctx.waitTicks(20);
            boolean saw = ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]) && SimAcLooking1127.aliveOnClient(mc, z[1]));
            perf(ctx, name);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
            SimAcLooking1127.teleport(ctx, r.near);
            ctx.waitTicks(40);
            boolean gone = !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]));
            AtomicReference<String> done = new AtomicReference<>();
            AtomicReference<String> gaveUp = new AtomicReference<>();
            long mark = LogTap.mark();
            SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "watch",
                    () -> SimAcLooking1127.startClear(r.room, done, gaveUp), t -> { });
            String roam = firstRoam(mark);
            int look = roam == null ? -1 : SimAcLooking1127.looked(LogTap.since(mark), roam);
            boolean aDead = !alive(ctx, r.room, a, by[1]);
            boolean zDead = !alive(ctx, r.room, z, r.far);
            String line = String.format(Locale.US, "%s: seen on the route %s, out of sight at the start %s, near mob dead %s, far mob"
                            + " dead %s, first roam after %d tick(s) of looking (%s), onDone=%s onGiveUp=%s, %d tick(s), uses %d", r.room, saw,
                    gone, aDead, zDead, look, roam, done.get(), gaveUp.get(), res.ticks, res.uses);
            println(name, line);
            if (!saw || !gone) {
                failures.add("premise: the far mob was not seen on the route, or still in sight at the start: " + line);
            }
            if (!aDead || !zDead) {
                failures.add("a mob of the room is alive: " + line);
            }
            if (roam == null || !roam.contains("roam to a known mob") || roam.contains("spawn spot")) {
                failures.add("the first roam did not go to the mob seen on the route: " + line);
            } else if (look > SimAcLooking1127.MAX_LOOK) {
                failures.add("the roam to the known mob waited " + look + " ticks (want at most " + SimAcLooking1127.MAX_LOOK + "): "
                        + line);
            }
        } finally {
            SecretHook.set(hook);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
    }

    // ---- 1223-sim-ac-warpedoff ----

    private static void warpedOff(ClientGameTestContext ctx, String name, List<String> failures) {
        Ends r = longRoom(ctx, name, failures, false);
        if (r == null) {
            return;
        }
        double len = Math.hypot(r.near.getX() - r.far.getX(), r.near.getZ() - r.far.getZ());
        double dx = (r.near.getX() - r.far.getX()) / len, dz = (r.near.getZ() - r.far.getZ()) / len;
        BlockPos[] at = SimAcLooking1127.floors(ctx, r.far.offset((int) Math.round(16 * dx), 0, (int) Math.round(16 * dz)),
                r.far.offset((int) Math.round(5 * dx), 0, (int) Math.round(5 * dz)));
        BlockPos from = at[0];
        if (from == null || at[1] == null) {
            failures.add("premise: no floor 5 and 16 blocks from the far end of " + r.room);
            return;
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        try {
            SimAcLooking1127.teleport(ctx, from);
            ctx.waitTicks(40);
            SimAcLooking1127.killFloorMobs(ctx, r.room);
            UUID[] z = SimAcLooking1127.spawnZombie(ctx, r.far);
            UUID[] k = SimAcLooking1127.spawnZombie(ctx, at[1]);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
            ctx.waitTicks(40);
            if (z == null || k == null) {
                failures.add("premise: could not spawn the two zombies in " + r.room);
                return;
            }
            double off = Vec3.atBottomCenterOf(from).distanceTo(Vec3.atBottomCenterOf(r.far));
            boolean saw = off < 20 && ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0])
                    && SimAcLooking1127.aliveOnClient(mc, z[1]) && SimAcLooking1127.aliveOnClient(mc, k[0])
                    && SimAcLooking1127.aliveOnClient(mc, k[1]));
            boolean[] gone = {false};
            boolean[] seenDying = {false};
            int[] away = {0};
            AtomicReference<String> done = new AtomicReference<>();
            AtomicReference<String> gaveUp = new AtomicReference<>();
            long mark = LogTap.mark();
            SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "warpedoff",
                    () -> {
                        setScreen(new net.minecraft.client.gui.screens.ChatScreen("", false));
                        SimAcLooking1127.startClear(r.room, done, gaveUp);
                    }, t -> {
                        if (t == 3) {   // the clear has seen them
                            killAndTeleport(ctx, k[0], r.near);
                        }
                        seenDying[0] |= !gone[0] && ctx.computeOnClient(mc -> onClientDead(mc, k[0]));
                        gone[0] = gone[0] || !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]))
                                && alive(ctx, r.room, z, r.far);
                        if (gone[0] && ++away[0] == 2 || t == 60) {
                            ctx.runOnClient(mc -> setScreen(null));
                        }
                    });
            String roam = firstRoam(mark);
            boolean dead = !alive(ctx, r.room, z, r.far);
            boolean killed = !alive(ctx, r.room, k, at[1]);
            String lost = "alive at " + at[1].toShortString();
            boolean keptAsLost = LogTap.since(mark).stream().anyMatch(l -> l.contains("left the client's view") && l.contains(lost));
            String line = String.format(Locale.US, "%s: seen %.1f blocks off %s, out of view alive after the warp %s, first roam %s,"
                    + " mob dead %s, the one killed in that tick dead %s (its death seen before it was gone %s) and remembered as"
                    + " alive %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d", r.room, off, saw, gone[0], roam, dead, killed,
                    seenDying[0], keptAsLost, done.get(), gaveUp.get(), res.ticks, res.uses);
            println(name, line);
            if (!saw || !gone[0]) {
                failures.add("premise: the mob was not seen near him, or never out of view alive: " + line);
            }
            if (seenDying[0]) {
                failures.add("premise: the second mob's death reached him before the warp did: " + line);
            }
            if (!dead) {
                failures.add("the mob he was warped away from is still alive: " + line);
            }
            if (roam == null || !roam.contains("roam to a known mob") || roam.contains("spawn spot")) {
                failures.add("the first roam did not go back to the mob he was warped away from: " + line);
            }
            if (!killed || keptAsLost) {
                failures.add("the mob that died in the tick of the warp was not taken for dead: " + line);
            }
        } finally {
            ctx.runOnClient(mc -> {
                setScreen(null);
                mc.options.renderDistance().set(renderBefore);
            });
        }
    }

    private static void setScreen(net.minecraft.client.gui.screens.Screen s) {
        dev.testkit.compat.McCompat.setScreen(Minecraft.getInstance(), s);
    }

    private static volatile Runnable atTickStart;
    private static boolean tickStartHooked = false;

    /** Kills {@code mob} and teleports him in one server tick, sent to him in one flush at its end. */
    private static void killAndTeleport(ClientGameTestContext ctx, UUID mob, BlockPos to) {
        if (!tickStartHooked) {
            tickStartHooked = true;
            ServerTickEvents.START_SERVER_TICK.register(server -> {
                Runnable r = atTickStart;
                atTickStart = null;
                if (r != null) r.run();
            });
        }
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            atTickStart = () -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp == null) return;
                sp.connection.suspendFlushing();
                SimAcLooking1127.hit(server.overworld(), sp, mob);
                sp.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
            };
        });
    }

    /** Whether his client has {@code id} as a dead mob. */
    private static boolean onClientDead(Minecraft mc, UUID id) {
        for (var e : mc.level.entitiesForRendering()) {
            if (id.equals(e.getUUID())) return !e.isAlive();
        }
        return false;
    }

    /** What one look on a route costs (it runs every other tick there). */
    private static void perf(ClientGameTestContext ctx, String name) {
        String s = ctx.computeOnClient(mc -> {
            int entities = 0;
            for (var ignored : mc.level.entitiesForRendering()) {
                entities++;
            }
            try {
                var m = Class.forName(AUTO).getDeclaredMethod("watchMobs", Minecraft.class,
                        net.minecraft.client.player.LocalPlayer.class);
                m.setAccessible(true);
                for (int i = 0; i < 2000; i++) {
                    m.invoke(null, mc, mc.player);
                }
                long t0 = System.nanoTime();
                for (int i = 0; i < 1000; i++) {
                    m.invoke(null, mc, mc.player);
                }
                return String.format(Locale.US, "one look on a route: %.1f us with %d entities loaded",
                        (System.nanoTime() - t0) / 1e6, entities);
            } catch (ReflectiveOperationException e) {
                return "this jar watches nothing on a route";
            }
        });
        println(name, s);
    }

    /** {@code ClearHooks.secretRunning}, what Auto Clear asks for "Auto Secret runs". */
    private static final class SecretHook {
        private static final String HOOKS = "com.killer560.hub.autoclear.ClearHooks";

        static Object get() {
            return dev.testkit.gametest.mod.Mod.field(HOOKS, "secretRunning");
        }

        static void set(Object v) {
            dev.testkit.gametest.mod.Mod.setField(HOOKS, "secretRunning", v);
        }
    }

    // ---- shared ----

    /** A mob room and floor in two of its tiles 60+ blocks apart. */
    private record Ends(String room, BlockPos near, BlockPos far) {
    }

    /** The first such room, prepared (every other mob room cleared, the kit given); {@code untouched}: he has not been near it. */
    private static Ends longRoom(ClientGameTestContext ctx, String name, List<String> failures, boolean untouched) {
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        for (SimAutoClearTests.Room r : rooms) {
            if (!r.mob() || r.name().equals(standing) || r.name().equals("King Midas")) continue;
            BlockPos[] ends = ctx.computeOnClient(mc -> {
                if (SimAcLooking1127.guarded(r.name())) return null;
                int[] e = SimAcRoamUnseen1127.farTiles(r.name());
                if (e == null || untouched && nearest(r.name(), mc.player.position()) < 56) return null;
                return new BlockPos[]{SimAcLooking1127.center(e[0]), SimAcLooking1127.center(e[1])};
            });
            if (ends == null) continue;
            BlockPos[] f = SimAcLooking1127.floors(ctx, ends);
            if (f[0] == null || f[1] == null) continue;
            SimAcLooking1127.prepare(ctx, rooms, r.name());
            println(name, r.name() + ": ends " + f[0].toShortString() + " and " + f[1].toShortString());
            return new Ends(r.name(), f[0], f[1]);
        }
        failures.add("premise: no mob room without a key guard with floor in tiles 60+ blocks apart"
                + (untouched ? ", 56+ blocks from where he starts" : ""));
        return null;
    }

    private static double nearest(String room, Vec3 from) {
        Object layout = ModUnderTest.staticCall(SimAcLooking1127.LAYOUT, "capture");
        double best = Double.MAX_VALUE;
        for (int t : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class},
                new Object[]{SimAutoClear1020Tests.roomIndex(layout, room)})) {
            BlockPos c = SimAcLooking1127.center(t);
            best = Math.min(best, Math.hypot(c.getX() - from.x, c.getZ() - from.z));
        }
        return best;
    }

    private static String firstRoam(long mark) {
        for (String l : LogTap.since(mark)) {
            if (ROAM.matcher(l).find()) {
                return l.replaceAll("^.*?\\[AutoClear\\] ", "");
            }
        }
        return null;
    }

    private static void roomState(ClientGameTestContext ctx, String method, String room) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_STATE, method, new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** On the server: a mob it no longer has is dead. */
    private static boolean alive(ClientGameTestContext ctx, String room, UUID[] pair, BlockPos at) {
        Map<UUID, String> m = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room, false, pair[0], at)));
        return !"dead".equals(m.get(pair[0]));
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
