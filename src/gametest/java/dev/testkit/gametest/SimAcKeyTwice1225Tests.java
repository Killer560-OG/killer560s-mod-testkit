package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1225-sim-ac-keytwice</b> (mod ac-keytwice-1225): Hypixel takes a key's stand away one to three ticks after its pickup
 * line. A key whose line has come is no key to go for in that time (origin's Auto Clear stood there to pick it up again and
 * its Autopilot made a trip of it), and one a teammate picked up far off has not left his view (origin kept it listed as
 * lying there). The stands and lines are the harness's own, so every jar gets the same ones.
 * <ul>
 *   <li>near: his own line with the stand still there; a stand still there 25 ticks after a line was not taken, listed again;</li>
 *   <li>far: a teammate's line, then the stand gone; a stand gone with no line still lies there (as on origin);</li>
 *   <li>clear: the key drops at a room's last death, its line comes at once and its stand goes 3 ticks later;</li>
 *   <li>trips: a hop with no ray once he settles takes the stored trips that make it with it (origin dropped none ever).</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcKeyTwice1225Tests implements FabricClientGameTest {

    private static final String KEYS = "doorkeys.DungeonKeys";
    private static final String TRIPS = "livemap.autoclear.TripCache";
    private static final int STAND_STAYS = 3;

    /** Server thread: the mobs whose last death drops the key, then the stand and the ticks until it goes. */
    private static volatile List<UUID> mobs = List.of();
    private static ArmorStand stand;
    private static int standGoesIn = -1;
    private static volatile int standId = -1;
    private static boolean listening;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!listening) {
            listening = true;
            ServerTickEvents.END_SERVER_TICK.register(SimAcKeyTwice1225Tests::serverTick);
        }
        SimAcAudit1216Kit.run(ctx, "1225-sim-ac-keytwice", (c, failures, name) -> {
            near(c, failures);
            far(c, failures);
            clear(c, failures);
            trips(c, failures);
        });
    }

    // ---------------------------------------------------------------- the readers

    private static void near(ClientGameTestContext ctx, List<String> failures) {
        int id = place(ctx, me(ctx).add(3, 0, 0));
        if (!listed(ctx, "dropped", id) || !listed(ctx, "known", id)) {
            failures.add("setup: the key 3 blocks off is not listed before any line");
        }
        line(ctx, ctx.computeOnClient(mc -> mc.player.getGameProfile().name()) + " has obtained Wither Key!");
        boolean there = ctx.computeOnClient(mc -> mc.level.getEntity(id) != null);
        boolean dropped = listed(ctx, "dropped", id);
        boolean known = listed(ctx, "known", id);
        ctx.waitTicks(25);
        boolean again = listed(ctx, "dropped", id);
        println("near: stand there at his line " + there + ", listed then: dropped " + dropped + ", known " + known
                + "; still standing 25 ticks later, listed " + again);
        if (!there || dropped || known) {
            failures.add("the key he just picked up is still listed as lying there (stand there " + there + ", dropped " + dropped
                    + ", known " + known + ")");
        }
        if (!again) {
            failures.add("a stand still there 25 ticks after the line is not listed again");
        }
        remove(ctx, id);
    }

    private static void far(ClientGameTestContext ctx, List<String> failures) {
        int taken = place(ctx, me(ctx).add(40, 0, 0));
        line(ctx, "[MVP+] HxMate has obtained Wither Key!");
        ctx.waitTicks(1);
        remove(ctx, taken);
        boolean ghost = listed(ctx, "known", taken);
        int left = place(ctx, me(ctx).add(40, 0, 0));
        ctx.waitTicks(25);
        remove(ctx, left);
        boolean lying = listed(ctx, "known", left);
        line(ctx, "[MVP+] HxMate has obtained Wither Key!");
        boolean after = listed(ctx, "known", left);
        println("far: a teammate's key gone after its line, known " + ghost + "; one gone with no line, known " + lying
                + ", after a line " + after);
        if (ghost) {
            failures.add("the key a teammate picked up 40 blocks off is still known as lying there");
        }
        if (!lying || after) {
            failures.add("a key that left the view with no line: known " + lying + " (want true), after a line " + after
                    + " (want false)");
        }
    }

    // ---------------------------------------------------------------- Auto Clear

    private static void clear(ClientGameTestContext ctx, List<String> failures) {
        SimAcAudit1216Kit.Prepared p = SimAcAudit1216Kit.prepare(ctx, failures, false);
        if (p == null) {
            return;
        }
        String cfg = "autoclear.AutoClearConfig";
        Object keysWere = ctx.computeOnClient(mc -> Mod.get(cfg, "isPickUpKeys"));
        ctx.runOnClient(mc -> Mod.set(cfg, "setPickUpKeys", true));
        int held = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(KEYS, "witherKeys"));
        int own = own(ctx);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        int[] at = {-1, 0};   // the tick his line was read, ticks since with the stand still on the client
        standId = -1;
        mobs = p.placed().stream().map(SimAutoClearTests.Placed::id).toList();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r;
        try {
            r = SimAcAudit1216Kit.clear(ctx, p, done, gaveUp, null, t -> {
                if (at[0] < 0 && own(ctx) > own) {
                    at[0] = t;
                }
                if (at[0] >= 0 && ctx.computeOnClient(mc -> mc.level.getEntity(standId) != null)) {
                    at[1]++;
                }
            });
        } finally {
            mobs = List.of();
            ctx.runOnClient(mc -> Mod.set(cfg, "setPickUpKeys", keysWere));
        }
        // "team has N" of a go tells whether the line had come: it counts the key.
        Pattern go = Pattern.compile("key: a Wither Key #" + standId + " lies at .*team has (-?\\d+)\\)");
        int goes = 0;
        for (String l : LogTap.since(mark)) {
            Matcher m = go.matcher(l);
            goes += m.find() && Integer.parseInt(m.group(1)) > held ? 1 : 0;
        }
        String line = "clear (" + p.room() + "): his line read at tick " + at[0] + ", " + at[1] + " tick(s) with the stand still"
                + " there, gone for after it " + goes + " time(s), handed back " + (r.ticks - at[0]) + " tick(s) after it; "
                + SimAcAudit1216Kit.alive(ctx, p) + " alive, onDone=" + done.get() + " onGiveUp=" + gaveUp.get();
        println(line);
        if (at[0] < 0 || at[1] < 1) {
            failures.add("setup: no tick of the clear had the line read and the stand still there: " + line);
        }
        if (goes > 0) {
            failures.add("Auto Clear went for the key it had just picked up: " + line);
        }
        if (done.get() == null) {
            failures.add("the room was not cleared: " + line);
        }
    }

    // ---------------------------------------------------------------- the trip cache

    private static void trips(ClientGameTestContext ctx, List<String> failures) {
        for (int i = 0; i < 400 && ctx.computeOnClient(mc -> trip()) == null; i++) {
            ctx.waitTicks(1);
        }
        String line = ctx.computeOnClient(mc -> {
            Object[] t = trip();
            if (t == null) {
                return null;
            }
            int before = ((int[]) Mod.staticCall(TRIPS, "stats"))[3];
            Mod.staticCall(TRIPS, "dropSettledMiss", t[1], t[2]);
            boolean gone = ((Map<?, ?>) Mod.field(TRIPS, "TRIPS")).values().stream()
                    .noneMatch(m -> ((Map<?, ?>) m).containsValue(t[0]));
            return "trips: the hop from " + ((BlockPos) t[1]).toShortString() + " onto " + ((BlockPos) t[2]).toShortString()
                    + " dropped " + (((int[]) Mod.staticCall(TRIPS, "stats"))[3] - before) + " stored trip(s), its own gone " + gone;
        });
        println(line);
        if (line == null) {
            failures.add("setup: no trip was stored in 400 ticks");
        } else if (!line.endsWith("gone true")) {
            failures.add("a hop with no ray once he settles stays in the stored trips: " + line);
        }
    }

    /** A stored trip, the block under his feet at its first hop and that hop's landing, as ClearExecutor names them; or null. */
    private static Object[] trip() {
        for (Object byFrom : ((Map<?, ?>) Mod.field(TRIPS, "TRIPS")).values()) {
            for (Object e : ((Map<?, ?>) byFrom).values()) {
                List<?> path = (List<?>) Mod.field(e, "path");
                Object land = path.size() > 1 ? Mod.field(path.get(1), "pos") : Mod.field(e, "lastLanding");
                if (!path.isEmpty() && land != null) {
                    Object n = path.get(0);
                    return new Object[]{e, BlockPos.containing((Double) Mod.field(n, "x"), (Double) Mod.field(n, "y") - 0.2,
                            (Double) Mod.field(n, "z")), land};
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- the harness's key

    private static void serverTick(MinecraftServer server) {
        if (standGoesIn >= 0 && standGoesIn-- == 0) {
            stand.discard();
        }
        if (mobs.isEmpty() || mobs.stream().map(server.overworld()::getEntity).anyMatch(e -> e != null && e.isAlive())) {
            return;
        }
        mobs = List.of();
        var him = server.getPlayerList().getPlayers().get(0);
        stand = spawn(server, him.position().add(1.5, 0, 0));
        standId = stand.getId();
        standGoesIn = STAND_STAYS;
        server.getPlayerList().broadcastSystemMessage(
                Component.literal(him.getGameProfile().name() + " has obtained Wither Key!"), false);
    }

    private static ArmorStand spawn(MinecraftServer server, Vec3 at) {
        ArmorStand s = new ArmorStand(server.overworld(), at.x, at.y, at.z);
        s.setInvisible(true);
        s.setNoGravity(true);
        s.setCustomName(Component.literal("Wither Key"));
        s.setCustomNameVisible(true);
        server.overworld().addFreshEntity(s);
        return s;
    }

    /** @return the entity id, once the client has the stand. */
    private static int place(ClientGameTestContext ctx, Vec3 at) {
        AtomicInteger id = new AtomicInteger(-1);
        onServer(ctx, server -> id.set(spawn(server, at).getId()));
        ctx.waitFor(mc -> id.get() >= 0 && mc.level.getEntity(id.get()) != null, 100);
        return id.get();
    }

    private static void remove(ClientGameTestContext ctx, int id) {
        onServer(ctx, server -> {
            Entity e = server.overworld().getEntity(id);
            if (e != null) {
                e.discard();
            }
        });
        ctx.waitFor(mc -> mc.level.getEntity(id) == null, 100);
    }

    /** Sends a chat line and waits until the mod has counted its pickup. */
    private static void line(ClientGameTestContext ctx, String text) {
        int before = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(KEYS, "pickups"));
        onServer(ctx, server -> server.getPlayerList().broadcastSystemMessage(Component.literal(text), false));
        ctx.waitFor(mc -> (Integer) Mod.staticCall(KEYS, "pickups") > before, 100);
    }

    private static void onServer(ClientGameTestContext ctx, Consumer<MinecraftServer> job) {
        ctx.runOnClient(mc -> {
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> job.accept(server));
        });
    }

    private static boolean listed(ClientGameTestContext ctx, String reader, int id) {
        return ctx.computeOnClient(mc -> new ArrayList<Object>((List<?>) Mod.staticCall(KEYS, reader, mc)).stream()
                .anyMatch(k -> (Integer) Mod.call(k, "id") == id));
    }

    private static int own(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) Mod.staticCall(KEYS, "ownPickups"));
    }

    private static Vec3 me(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.position());
    }

    private static void println(String s) {
        System.out.println("[1225-sim-ac-keytwice] " + s);
    }
}
