package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Auto Debuff's run to all five spots in the boss sim's real arena, its lava included, at Speed 400. The starts are those where a walk
 * that steers by the next waypoint alone ran into lava, swung back and forth round its spot or stopped halfway to plan again. He stands
 * at the start when the dragon's burst shows; judged are the ticks he takes, lava, turning back, and that nothing but his keys moves
 * him. In two of the runs the server puts him back to where he was 5 ticks before, and he has to go on from there.
 */
final class SimBossDebuffStarts1225 {

    static final String FAST = "1225-boss-autodebuff-starts";
    static final String HUMAN = "1225-boss-autodebuff-starts-human";

    private static final String AD = "com.killer560.hub.autodebuff.";
    private static final String FEATURE = AD + "AutoDebuffFeature";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final int FAR_OFF = 1 << 29;
    /** The tick of a run in which the server puts him back. */
    private static final int BACK_AT = 25, BACK = 5;

    /** A dragon (its ordinal), where he stands at its burst, and the ticks he may take to its spot. The Red one from far off is there once
     *  for each tick of the four its walk may plan on again: from two of them it jumped short of the last step and turned back. */
    private record Leg(int dragon, double x, double y, double z, int ticks, boolean back) { }

    private static final Leg[] LEGS = {
            new Leg(0, 4.54, 7, 114.60, 84, false),
            new Leg(1, 99.62, 7, 131.65, 90, false),
            new Leg(2, 86.35, 6, 125.50, 87, false),
            new Leg(3, 20.45, 7, 40.64, 98, true),
            new Leg(4, 86.34, 6, 125.46, 59, false),
            new Leg(0, 87.32, 8, 31.35, 80, false),
            new Leg(0, 87.32, 8, 31.35, 80, false),
            new Leg(0, 87.32, 8, 31.35, 80, false),
            new Leg(0, 87.32, 8, 31.35, 80, false),
            new Leg(1, 103.63, 8, 117.45, 78, false),
            new Leg(2, 6.33, 8, 33.50, 74, false),
            new Leg(3, 38.40, 5, 50.66, 70, false),
            new Leg(4, 9.65, 7, 82.42, 82, true)};

    private static final class Run {
        private int ticks, there = -1, lava, turns, notHisKeys, walked;
        private double left;
        private final Vec3[] at = new Vec3[BACK + 1];
        private Vec3 last, way;
    }

    private SimBossDebuffStarts1225() {
    }

    static void run(String name, ClientGameTestContext ctx, List<String> f) throws Exception {
        boolean human = name.equals(HUMAN);
        Object cfg = ModUnderTest.config(AD + "AutoDebuffConfig");
        Object[] dragons = Class.forName("com.killer560.hub.witherdragons.WitherDragon").getEnumConstants();
        Method spot = Class.forName(FEATURE).getDeclaredMethod("spot", dragons.getClass().getComponentType());
        spot.setAccessible(true);
        Field current = hidden(FEATURE, "current");
        Field walkTicks = hidden(AD + "DebuffWalk", "ticks");
        int phase = 0;
        SimBossDebuff1222.order(new int[]{0, 1, 2, 3, 4});
        SimClasses1116.pick(ctx, "MAGE", 50);
        try {
            SimBossTests.start(ctx, "P5", true);
            SimBossDebuff1222.gear(ctx, false);
            alone(ctx, dragons[0]);
            ctx.runOnClient(mc -> SimBossDebuff1222.on(cfg, human));
            for (Leg leg : LEGS) {
                Object dragon = dragons[leg.dragon];
                BlockPos goal = (BlockPos) spot.invoke(null, dragon);
                Run r = new Run();
                SimBossTests.tp(ctx, leg.x, leg.y, leg.z, 0, 0);
                ctx.waitTicks(10);
                int at = phase++;
                ctx.runOnClient(mc -> {
                    int t = (Integer) value(walkTicks);
                    put(walkTicks, t + (at - t & 3));
                });
                burst(ctx, leg.dragon);
                // Until it is there and he has had his ticks: a burst is 100 ticks ahead of its dragon.
                for (int i = 0; i < 160; i++) {
                    ctx.waitTicks(1);
                    if (ctx.computeOnClient(mc -> tick(mc, leg, goal, dragon == value(current), r) && SimBossTests.dragonIn(mc, dragon) != null)) break;
                }
                killed(ctx, dragon);
                String who = String.format(Locale.ROOT, "%s from %.2f %.0f %.2f", SimBossTests.field(dragon, "colourName"), leg.x, leg.y, leg.z);
                SimBossTests.println(name, String.format(Locale.ROOT, "%s: at its spot %d tick(s) after its burst (want %d at most), %d in lava, turned"
                        + " back %d time(s), at most %.1f blocks off it from then on%s", who, r.there, limit(leg, human), r.lava, r.turns, r.left,
                        leg.back ? ", put back once by the server" : ""));
                want(f, r.walked >= 20, who + ": moved in only " + r.walked + " tick(s)");
                want(f, r.there >= 0 && r.there <= limit(leg, human), who + ": at its spot after " + r.there + " tick(s), want " + limit(leg, human) + " at most");
                want(f, r.lava == 0, who + ": " + r.lava + " tick(s) in lava");
                want(f, r.turns <= 1, who + ": turned back " + r.turns + " times");
                want(f, r.left < 2.5, who + ": left the spot again, " + r.left + " blocks");
                want(f, r.notHisKeys == 0, who + ": " + r.notHisKeys + " tick(s) with an input no keys give");
            }
        } finally {
            ctx.runOnClient(mc -> SimBossDebuff1222.off(cfg, human));
            SimBossDebuff1222.order(null);
            SimBossTests.cleanup(ctx);
        }
    }

    /** Human Mode sets off up to 8 ticks later and turns round as a hand does. */
    private static int limit(Leg leg, boolean human) {
        return leg.ticks + (human ? 16 : 0);
    }

    /** One client tick of a run; true once he has had the ticks he may take or is there. */
    private static boolean tick(Minecraft mc, Leg leg, BlockPos goal, boolean on, Run r) {
        if (!on) return r.there >= 0;
        r.ticks++;
        Vec3 now = mc.player.position();
        double off = Math.hypot(now.x - goal.getX() - 0.5, now.z - goal.getZ() - 0.5);
        if (r.there < 0 && off < 1.7) r.there = r.ticks;
        if (r.there >= 0 && r.ticks < 100) r.left = Math.max(r.left, off);
        r.lava += mc.player.isInLava() ? 1 : 0;
        var k = mc.player.input.keyPresses;
        Vec2 keys = new Vec2((k.left() ? 1 : 0) - (k.right() ? 1 : 0), (k.forward() ? 1 : 0) - (k.backward() ? 1 : 0)).normalized();
        Vec2 input = mc.player.input.getMoveVector();
        r.notHisKeys += Math.abs(keys.x - input.x) + Math.abs(keys.y - input.y) > 1.0e-4 ? 1 : 0;
        // A step longer than any run's is the server's, and which way he goes starts afresh behind it.
        Vec3 step = r.last == null ? Vec3.ZERO : now.subtract(r.last).multiply(1, 0, 1);
        boolean put = leg.back && r.ticks >= BACK_AT && r.ticks <= BACK_AT + 3 && r.way != null && step.dot(r.way) < 0;
        if (put) {
            r.way = null;
        } else if (step.length() > 0.15) {
            r.walked++;
            if (r.way != null && step.dot(r.way) < -0.2 * step.length() * r.way.length()) r.turns++;
            r.way = step;
        }
        r.last = now;
        System.arraycopy(r.at, 0, r.at, 1, BACK);
        r.at[0] = now;
        if (leg.back && r.ticks == BACK_AT) {
            Vec3 to = r.at[BACK];
            MinecraftServer s = mc.getSingleplayerServer();
            s.execute(() -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),
                    String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f", to.x, to.y, to.z)));
        }
        return r.there >= 0 || r.ticks > 140;
    }

    /** The fight sends two dragons by itself: the first of them dies as it appears, every other one waits until it is called. */
    private static void alone(ClientGameTestContext ctx, Object first) {
        int[] spawnAt = (int[]) value(hidden(FIGHT, "dragonSpawnAt"));
        if (!SimBossTests.until(ctx, "the first burst", mc -> spawnAt[0] >= 0, 400)) {
            throw new AssertionError("no dragon was on its way");
        }
        SimBossTests.serverRun(ctx, s -> Arrays.fill(spawnAt, 1, spawnAt.length, FAR_OFF));
        SimBossTests.until(ctx, "the first dragon", mc -> SimBossTests.dragonIn(mc, first) != null, 200);
        killed(ctx, first);
    }

    /** Dead, and gone 20 ticks after that, so it can be called again. */
    private static void killed(ClientGameTestContext ctx, Object dragon) {
        if (SimBossTests.until(ctx, "the dragon", mc -> SimBossTests.dragonIn(mc, dragon) != null, 160)) {
            SimBossTests.serverRun(ctx, s -> {
                // The sim ends P5 once all five are dead at once: the next one stays counted as alive.
                ((boolean[]) value(hidden(FIGHT, "dragonDead")))[(((Enum<?>) dragon).ordinal() + 1) % 5] = false;
                ModUnderTest.staticCall(FIGHT, "testHit", new Class<?>[]{String.class}, new Object[]{"dragon"});
            });
        }
        ctx.waitTicks(30);
    }

    private static void burst(ClientGameTestContext ctx, int dragon) {
        SimBossTests.serverRun(ctx, s -> {
            ((Object[]) value(hidden(FIGHT, "dragons")))[dragon] = null;
            ((boolean[]) value(hidden(FIGHT, "dragonDead")))[dragon] = false;
            ((int[]) value(hidden(FIGHT, "dragonHits")))[dragon] = 0;
            ((int[]) value(hidden(FIGHT, "dragonSpawnAt")))[dragon] = (Integer) value(hidden(FIGHT, "t")) + 2;
        });
    }

    private static Field hidden(String cls, String name) {
        try {
            Field f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object value(Field f) {
        try {
            return f.get(null);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static void put(Field f, int v) {
        try {
            f.setInt(null, v);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static void want(List<String> f, boolean ok, String message) {
        if (!ok) f.add(message);
    }
}
