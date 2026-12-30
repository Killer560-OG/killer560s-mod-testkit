package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1223-sim-ac-ghost</b> (mod ghost-mobs-uncleared-1223; killer560 2026-12-23, Waterfall 11:41 AM: "look at the auto
 * clear actually bugging out, trying to continuously kill them"). A starred Wither Skeleton and Skeleton died to the cast
 * that went off as he landed, the server never told his client, and Auto Clear cast at the two bodies 38 times until he
 * walked. Three parts on one floor, the bodies client-only and every cast the sim accepts answered as Hypixel does:
 * <ol>
 *   <li>one room, the first blast that reaches them kills them (death sounds, hit line), a live zombie standing still at
 *   the other end: few casts at the bodies, the zombie is never taken for a body, it dies and the room is done;</li>
 *   <li>one room with nothing but two bodies no blast ever hits: two answered casts, one more try from another block, and
 *   the run ends by itself;</li>
 *   <li>a whole run over that room and the zombie's: it goes on, comes back once at the end, and finishes.</li>
 * </ol>
 * The origin jar casts at the bodies until the mob timeout. Hide Ghost Mobs is OFF throughout.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcGhostMob1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-ghost";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String GHOSTS = "com.killer560.hub.mobesp.GhostMobs";
    private static final Pattern CAST = Pattern.compile("\\[Sim] Wither Impact at .*: (\\d+) mob\\(s\\) hit");
    private static final int IDS = 914_000;
    /** An F7 floor on which the two bodies are the first thing on his way in, as his were (a random one may put the zombie first). */
    private static final String FLOOR = "MC2:CxUIRW50cmFuY2UFRmxhZ3MFRmFpcnkGQ2hhaW5zBU1vc3N5BlNwaWtlcwVCbG9vZAdCcmlkZ2VzBU1pbmVzCEljZSBQYXRoBUF0"
            + "bGFzCkdyYXNzIFJ1aW4EUXVpeglPdmVyZ3Jvd24IT2xkIFRyYXAGUml0dWFsBUNyeXB0C1dhdGVyIEJvYXJkC1NhcmNvcGhhZ3VzBUFk"
            + "bWluClJhaWwgVHJhY2sAAQEAAAAABQAABQAABQAABQAABQAABQAABQAAAAAAFQMEAAAAAAAAAAAAAAAAAAAAAAABAAAAAAABAAAAAAAB"
            + "AAAAAgMAAgMAAgMBAAAAAwMBAAAABAAAAAAABgAAAAAAFAEAAgMAAgMAAgMAAAAAAAAAAAAAAAAAAAADAAAAAAABAAAAAgMAAgMAAgMB"
            + "AAAACAEBAAAADAEAAAAABwEAAAAAEQEBAAAAAAAAAAAAAAAACAEAAAAADAEAAAAAAAAAAAAAEQEADQEAAAAAEAIAAAAACAEAAAAADAEA"
            + "AAAAEgEBAAAAEQEAAAAAAAABAAAAAAABAAAAAAAAAAAAAAAAAAAAAAABAAAADwABAAAACQAACQAACQAAAAAACwIACwIACwIBAAAADgAA"
            + "AAAAAAAACQAACQAACQAAAAAACwIACwIACwIAAAABAAAACgMBAAAACQAACQAACQABAAAACwIACwIACwIAAAAAEwM";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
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
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.mobesp.MobEspConfig"), "setHideGhostMobs", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        clearOnEntry(ctx, false);
        judgeInSim(ctx, true);
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            judgeInSim(ctx, false);
            clearOnEntry(ctx, true);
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
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    private static void judgeInSim(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(GHOSTS, "setTestInSim", new Class<?>[]{boolean.class}, new Object[]{on});
            } catch (Throwable t) {
                println("this jar has no GhostMobs.setTestInSim: its dead mobs are never judged in the sim");
            }
        });
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        SimPlannerGapsTests.buildFloor(ctx, NAME, FLOOR);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(LIVE_MAP_CONFIG), "setInteractiveMapEnabled", true));
        FloorChunks.await(ctx);
        give(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
            }
        }
        mobRooms.sort((a, b) -> Double.compare(SimAutoClearTests.dist(me, a), SimAutoClearTests.dist(me, b)));
        for (SimAutoClearTests.Room r : mobRooms) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
        }
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            // The mod trusts a blast without a hit line only once it has seen one.
            GhostMobKit.line(mc, "Your Implosion hit 1 enemy for 1,000.0 damage.");
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        List<Spots> rooms = new ArrayList<>();
        for (SimAutoClearTests.Room room : mobRooms) {
            Spots s = rooms.size() < 2 && !room.name().equals(SimAutoClear1020Tests.standingIn(ctx)) ? spots(ctx, room) : null;
            if (s != null) {
                rooms.add(s);
            }
        }
        if (rooms.size() < 2) {
            failures.add("setup: no two mob rooms with floor for two bodies and a zombie 14 blocks off");
            return;
        }

        // ---- 1: his Waterfall. The first blast that reaches the two kills them, only by sound. ----
        Spots one = rooms.get(0);
        // The bodies go on the client before the zombie: Auto Clear's first plan scans its mobs in that order under a time
        // budget, and with the zombie first a slow scan sent him there and the room cleared with nothing cast at the two.
        Watch w = new Watch(ctx, one, IDS, true, null);
        UUID zombie = zombie(ctx, one, failures);
        if (zombie == null) {
            return;
        }
        w.zombie = zombie;
        AtomicReference<String> end = new AtomicReference<>();
        var r = SimAutoClear1020Tests.runCaseWith(ctx, "killed on landing", single(one, end), t -> w.tick());
        String line = w.done("killed on landing", r, end.get());
        if (r.uses == 0 || w.casts == 0) {
            failures.add("Auto Clear never cast at the two bodies: " + line);
        }
        if (w.casts > 6) {
            failures.add("Auto Clear kept casting at two mobs that died to the first blast: " + line);
        }
        if (w.liveJudged || !w.zombieDead()) {
            failures.add("the live zombie standing still was " + (w.liveJudged ? "taken for a dead body: " : "left alive: ") + line);
        }
        if (!"done".equals(end.get())) {
            failures.add("the room was not finished: " + line);
        }

        // ---- 2: a room with only two bodies nothing ever hits. ----
        Spots two = rooms.get(1);
        unclear(ctx, two);
        Watch w2 = new Watch(ctx, two, IDS + 20, false, null);
        end.set(null);
        r = SimAutoClear1020Tests.runCaseWith(ctx, "never hit", single(two, end), t -> w2.tick());
        line = w2.done("never hit", r, end.get());
        if (w2.casts < 2 || w2.casts > 8) {
            failures.add("Auto Clear sent " + w2.casts + " casts at two mobs that never reacted: " + line);
        }
        if (w2.spread() < 2.9) {
            failures.add("no try from another block (casts at most " + w2.spread() + " apart): " + line);
        }
        if (!r.finished || r.ticks > 600) {
            failures.add("the run did not end by itself: " + line);
        }

        // ---- 3: a whole run over both rooms, the zombie's again and the one with the bodies. ----
        UUID again = zombie(ctx, one, failures);
        if (again == null) {
            return;
        }
        unclear(ctx, two);
        Watch w3 = new Watch(ctx, two, IDS + 40, false, again);
        for (SimAutoClearTests.Room r3 : SimAutoClearTests.floor(ctx)) {
            if (r3.cleared() && (r3.name().equals(one.room()) || r3.name().equals(two.room()))) {
                failures.add("setup: " + r3.name() + " counts as cleared before the whole run");
            }
        }
        long log = LogTap.mark();
        r = SimAutoClear1020Tests.runCaseWith(ctx, "whole run", () -> ModUnderTest.staticCall(AUTO, "start"), t -> w3.tick());
        line = w3.done("whole run", r, r.lastLine);
        long visits = LogTap.since(log).stream().filter(l -> l.contains("[AutoClear] next room " + two.room() + " ")).count();
        if (!r.finished) {
            failures.add("the whole run did not end by itself: " + line);
        }
        if (w3.liveJudged || !w3.zombieDead()) {
            failures.add("the other room's zombie was " + (w3.liveJudged ? "taken for a dead body: " : "left alive: ") + line);
        }
        if (w3.casts < 2 || w3.casts > 14) {
            failures.add("the whole run sent " + w3.casts + " casts at two mobs that never reacted: " + line);
        }
        if (visits < 2) {
            failures.add("the room was not looked at again (" + visits + " visit(s)): " + line);
        }
    }

    // ------------------------------------------------------------------------------------------------ the two bodies

    /** Two client-only starred mobs, and the server's side of every cast that reaches them. */
    private static final class Watch {
        final ClientGameTestContext ctx;
        final Spots s;
        final int id;
        UUID zombie;
        boolean dying;
        boolean liveJudged;
        int casts;
        final List<Vec3> from = new ArrayList<>();
        /** Mobs hit by the casts whose answer goes out next tick: his client has the landing by then. */
        final ArrayDeque<Integer> answers = new ArrayDeque<>();
        long mark = LogTap.mark();

        Watch(ClientGameTestContext ctx, Spots s, int id, boolean dying, UUID zombie) {
            this.ctx = ctx;
            this.s = s;
            this.id = id;
            this.dying = dying;
            this.zombie = zombie;
            ctx.runOnClient(mc -> {
                GhostMobKit.mob(mc, "wither_skeleton", id, at(s.a()), 3, "\u272f Healing Withermancer 1.3M\u2764");
                GhostMobKit.mob(mc, "skeleton", id + 5, at(s.b()), 1, "\u272f Speedy Skeleton Master 900k\u2764");
            });
            ctx.waitTicks(25);
        }

        void tick() {
            int due = answers.size();
            long now = LogTap.mark();
            for (String l : LogTap.between(mark, now)) {
                Matcher m = CAST.matcher(l);
                if (m.find()) {
                    answers.add(Integer.parseInt(m.group(1)));
                }
            }
            mark = now;
            ctx.runOnClient(mc -> {
                for (int i = 0; i < due; i++) {
                    answer(mc, answers.poll());
                }
                Entity live = zombie == null ? null : client(mc, zombie);
                liveJudged |= live != null && Arrays.stream((int[]) ModUnderTest.staticCall(GHOSTS, "ghostIdsForTest"))
                        .anyMatch(i -> i == live.getId());
            });
        }

        private void answer(Minecraft mc, int hits) {
            Vec3 center = mc.player.position().add(0, 0.9, 0);
            boolean reached = false;
            for (int body : new int[]{id, id + 5}) {
                Entity e = mc.level.getEntity(body);
                if (e != null && e.getBoundingBox().distanceToSqr(center) <= 36.0) {
                    reached = true;
                    if (dying) {
                        hits++;
                        GhostMobKit.sound(mc, "entity.skeleton.death", e.position(), 1f);
                    }
                }
            }
            if (reached) {
                dying = false;
                casts++;
                from.add(mc.player.position());
            }
            GhostMobKit.impact(mc, hits);
        }

        double spread() {
            double d = 0;
            for (Vec3 v : from) {
                d = Math.max(d, v.distanceTo(from.get(0)));
            }
            return d;
        }

        boolean zombieDead() {
            return "dead".equals(SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(s.room(), false, zombie,
                    s.zombie()))).get(zombie));
        }

        String done(String part, SimAutoClearTests.Result r, String end) {
            ctx.runOnClient(mc -> GhostMobKit.remove(mc, id, id + 3, id + 5, id + 6));
            String line = String.format(Locale.US, "%s (%s): %d cast(s) at the bodies from %s, %d tick(s), uses %d, finished %s,"
                    + " end: %s", part, s.room(), casts, from.stream().distinct().map(v -> String.format(Locale.US,
                    "%.1f %.1f %.1f", v.x, v.y, v.z)).toList(), r.ticks, r.uses, r.finished, end);
            println(line);
            return line;
        }
    }

    private static Entity client(Minecraft mc, UUID id) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getUUID().equals(id)) {
                return e;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------ the floor

    /** Floor for the two bodies (about four blocks apart, as his) and for a zombie at least 14 from both. */
    private record Spots(String room, BlockPos a, BlockPos b, BlockPos zombie) {
    }

    private static Vec3 at(BlockPos feet) {
        return new Vec3(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
    }

    private static Spots spots(ClientGameTestContext ctx, SimAutoClearTests.Room room) {
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<BlockPos> floor = new ArrayList<>(SimAutoClear1020Tests.spreadSpots(ctx, room, 80, 2.0));
        floor.sort((p, q) -> Double.compare(at(p).distanceToSqr(me), at(q).distanceToSqr(me)));
        for (BlockPos a : floor) {
            BlockPos b = null;
            BlockPos z = null;
            for (BlockPos p : floor) {
                double d = at(p).distanceTo(at(a));
                if (b == null && d >= 3.0 && d <= 5.0 && p.getY() == a.getY()) {
                    b = p;
                }
                if (d >= 14.0) {
                    z = p;   // the last one: the farthest from him
                }
            }
            if (b != null && z != null && at(z).distanceTo(at(b)) >= 14.0) {
                return new Spots(room.name(), a, b, z);
            }
        }
        return null;
    }

    private static Runnable single(Spots s, AtomicReference<String> end) {
        return () -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{s.room(), (Runnable) () -> end.set("done"), (Consumer<String>) why -> end.set("gave up: " + why)});
    }

    private static void unclear(ClientGameTestContext ctx, Spots s) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{s.room()}));
        ctx.waitTicks(5);
    }

    /** The zombie comes first: a room opened again with only an earlier part's dead one in it is cleared at the sim's next check. */
    private static UUID zombie(ClientGameTestContext ctx, Spots s, List<String> failures) {
        List<SimAutoClearTests.Placed> placed = SimAutoClear1020Tests.spawnAt(ctx, s.room(), List.of(s.zombie()));
        if (placed.isEmpty()) {
            failures.add("setup: could not spawn the zombie in " + s.room());
            return null;
        }
        unclear(ctx, s);
        return placed.get(0).id();
    }

    static void give(ClientGameTestContext ctx, String... ids) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, i < ids.length ? (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build",
                            new Class<?>[]{String.class}, new Object[]{ids[i]}) : ItemStack.EMPTY);
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
