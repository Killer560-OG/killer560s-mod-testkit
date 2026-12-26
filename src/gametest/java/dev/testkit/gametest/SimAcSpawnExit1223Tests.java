package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * <b>1223-sim-ac-spawnexit</b> (mod aclt-spawnexit-1223): Auto Clear's trips to far rooms' spawn spots on 1122-sim-ac-killplan's
 * fixed floor, one starred mob on a spot, from one fixed block. Pass 1 at full speed (its ticks are only printed), pass 2 with
 * every way-out search held back {@link #DELAY} ms.
 * <p>
 * Asserts for pass 2, over the rooms whose way-out check really had to search: the trip starts within {@link #START_TICKS}
 * ticks of the clear in all but one of them (origin: only once the answer is in, and then asks for its kill plan a second
 * time), no trip asked for that plan twice, he gets into every room, and none is given up.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSpawnExit1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-spawnexit";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String KILL = "autoclear.KillPlanner";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final long DELAY = 250L;
    /** The kill plan is asked for in the first tick and waited for 2 at most. */
    private static final int START_TICKS = 4;
    private static final Pattern SEARCHED = Pattern.compile("\\[AutoClear\\] (no )?way out of .* on the way-out thread");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcSpawnFar1202Tests.onFloor(ctx, NAME, SimAcSpawnExit1223Tests::body);
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        Vec3 home = SimAcSpawnFar1202Tests.ready(ctx);
        try {
            pass(ctx, home, 0L, failures);
            pass(ctx, home, DELAY, failures);
        } finally {
            delay(ctx, 0L);
        }
    }

    private static void delay(ClientGameTestContext ctx, long ms) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "exitDelayMsForTest", new Class<?>[]{long.class}, new Object[]{ms}));
    }

    private static void pass(ClientGameTestContext ctx, Vec3 home, long ms, List<String> failures) {
        int searched = 0;
        int quick = 0;
        int twice = 0;
        int startSum = 0;
        int entrySum = 0;
        int entered = 0;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            List<AABB> boxes = !r.mob() ? List.of() : ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.boxes(r.name()));
            if (boxes.isEmpty() || boxes.stream().anyMatch(b -> b.getCenter().distanceTo(home) < 75)) {
                continue;
            }
            int[] tiles = ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.tiles(r.name()));
            delay(ctx, 0L);
            SimAcSpawnFar1202Tests.place(ctx, home);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom", new Class<?>[]{String.class},
                        new Object[]{r.name()});
                Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
                ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                        new Object[]{mc, BlockPos.containing(boxes.get(0).getCenter().x, boxes.get(0).minY,
                                boxes.get(0).getCenter().z), k});
            });
            ctx.waitTicks(20);
            delay(ctx, ms);
            int before = count(ctx, "spawnTrips");
            long mark = LogTap.mark();
            AtomicReference<String> gaveUp = new AtomicReference<>();
            long jobs = ctx.computeOnClient(mc -> {
                long j = jobs();
                ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                        new Object[]{r.name(), (Runnable) () -> { }, (Consumer<String>) gaveUp::set});
                return j;
            });
            int start = -1;
            int in = -1;
            long asked = 0;
            for (int t = 1; t <= 160 && in < 0 && gaveUp.get() == null; t++) {
                ctx.waitTick();
                if (start < 0 && count(ctx, "spawnTrips") > before) {
                    start = t;
                    asked = ctx.computeOnClient(mc -> jobs()) - jobs;
                }
                if (ctx.computeOnClient(mc -> SimAcSpawnFar1202Tests.inside(tiles, mc.player.position()))) {
                    in = t;
                }
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            List<String> log = LogTap.since(mark);
            if (start < 0 || log.stream().anyMatch(l -> l.contains("only a wither door"))) {
                println(String.format(Locale.US, "SKIPPED %s: no spawn spot trip (%s)", r.name(), gaveUp.get()));
                continue;
            }
            boolean search = log.stream().anyMatch(l -> SEARCHED.matcher(l).find());
            println(String.format(Locale.US, "ROOM %s | way-out searches held %d ms | %s | start to trip %d | start to entry %d | kill"
                    + " plans asked by then %d | gave up %s", r.name(), ms, search ? "searched" : "answered without a search", start,
                    in, asked, gaveUp.get()));
            if (in < 0) {
                failures.add(r.name() + " (" + ms + " ms): the trip never got into the room (gave up: " + gaveUp.get() + ")");
                continue;
            }
            entered++;
            if (search) {
                searched++;
                quick += start <= START_TICKS ? 1 : 0;
                twice += asked > 2 ? 1 : 0;   // the trip's own plan, and the one from where it lands
                startSum += start;
                entrySum += in;
            }
        }
        println(String.format(Locale.US, "RESULT way-out searches held %d ms: %d room(s) entered, %d with a search; there the trip"
                + " started within %d ticks in %d, asked for its plan twice in %d, start to trip %d ticks and start to entry %d ticks"
                + " in all", ms, entered, searched, START_TICKS, quick, twice, startSum, entrySum));
        if (ms == 0) {
            return;
        }
        if (searched < 4) {
            failures.add("only " + searched + " room(s) whose way-out check had to search (nothing tested)");
        }
        if (quick < searched - 1) {
            failures.add("the trip started within " + START_TICKS + " ticks in only " + quick + " of " + searched + " room(s)");
        }
        if (twice > 0) {
            failures.add(twice + " trip(s) asked for their kill plan a second time");
        }
    }

    private static long jobs() {
        return ((Number) dev.testkit.gametest.mod.Mod.field(KILL, "nextJob")).longValue();
    }

    private static int count(ClientGameTestContext ctx, String counter) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, counter));
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
