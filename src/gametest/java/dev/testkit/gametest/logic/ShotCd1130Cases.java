package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;

/**
 * 1130-logic-shotcd-auto (shotcd-auto-1130; killer560 2026-11-30: "There shouldn't be a blaze shot cooldown. It should
 * just auto-detect how long I can go between shots based off of my current attack speed."): the Blaze, Beams and Ice Path
 * shot interval is the shortbow cooldown {@code ceil(base / (1 + AS/100))} (base 10, Spirit Shortbow 15;
 * hypixelskyblock.minecraft.wiki/w/Attack_Speed) at the Attack Speed the tab list shows, and the Shoot cooldown setting is
 * gone. Two Attack Speed values read off tab lines give two intervals; the gate never opens early. On a jar before the
 * change the setting getter exists and {@code shotTicks} does not.
 */
final class ShotCd1130Cases {

    private static final String AC = "util.AttackCooldown";

    private ShotCd1130Cases() {
    }

    static void shotCd(LogicCase c) throws Exception {
        boolean gone = false;
        try {
            Class.forName("com.killer560.hub.autopuzzles.AutoPuzzlesConfig").getMethod("getShootCooldownMs");
        } catch (NoSuchMethodException e) {
            gone = true;
        }
        c.check("the Shoot cooldown setting is gone", gone, "AutoPuzzlesConfig.getShootCooldownMs still exists");
        int low = (Integer) Mod.staticCall(AC, "parseTabLine", "Attack Speed: ⚔" + 45);
        int cap = (Integer) Mod.staticCall(AC, "parseTabLine", "Attack Speed: ⚔" + 100);
        c.eq("tab line 45", 45, low);
        c.eq("tab line 100", 100, cap);
        c.eq("interval at Attack Speed 45", 7, Mod.staticCall(AC, "shotTicks", low, false));
        c.eq("interval at Attack Speed 100", 5, Mod.staticCall(AC, "shotTicks", cap, false));
        c.eq("interval at Attack Speed 0", 10, Mod.staticCall(AC, "shotTicks", 0, false));
        c.eq("interval at Attack Speed 66", 7, Mod.staticCall(AC, "shotTicks", 66, false));
        c.eq("interval at Attack Speed 67", 6, Mod.staticCall(AC, "shotTicks", 67, false));
        c.eq("Spirit Shortbow at 100", 8, Mod.staticCall(AC, "shotTicks", 100, true));
        c.eq("Spirit Shortbow at 0", 15, Mod.staticCall(AC, "shotTicks", 0, true));
        // Earlier cases in this client (a smoke run before this one) may have left a tab reading or a learned back-off: clear both.
        for (String fld : new String[]{"backoff", "remembered"}) {
            java.lang.reflect.Field ff = Class.forName("com.killer560.hub." + AC).getDeclaredField(fld);
            ff.setAccessible(true);
            ff.setInt(null, "backoff".equals(fld) ? 0 : -1);
        }
        // The live gate, with no stat widget in this world: taken as the cap, 5 ticks = 250 ms.
        Minecraft mc = Minecraft.getInstance();
        c.eq("gate shut 200 ms after a shot", false, Mod.staticCall(AC, "shotReady", mc, 200L));
        c.eq("gate open 250 ms after a shot", true, Mod.staticCall(AC, "shotReady", mc, 250L));
        c.eq("gate open long after a shot", true, Mod.staticCall(AC, "shotReady", mc, 50_000L));
    }

    // ---- 1130-logic-shotcd-latency: the "no arrow" verdict follows the ping and the server's stalls ----

    private static Class<?> ac() throws Exception {
        return Class.forName("com.killer560.hub." + AC);
    }

    private static void reset() throws Exception {
        java.lang.reflect.Field f = ac().getDeclaredField("backoff");
        f.setAccessible(true);
        f.setInt(null, 0);
        java.lang.reflect.Field p = ac().getDeclaredField("PENDING");
        p.setAccessible(true);
        ((java.util.Collection<?>) p.get(null)).clear();
    }

    /** The way shot i looked (and so its arrow flies): shot 1 turns away from the others, so a late arrow can be told apart. */
    private static net.minecraft.world.phys.Vec3 look(int i) {
        return i == 1 ? new net.minecraft.world.phys.Vec3(0, 0, 1) : new net.minecraft.world.phys.Vec3(1, 0, 0);
    }

    private static int backoff() throws Exception {
        return (Integer) ac().getMethod("backoffTicks").invoke(null);
    }

    /**
     * One shot every {@code every} ticks for {@code shots} shots; shot i's arrow shows {@code delay(i)} ticks after it (-1: never);
     * the server stalls for ticks [spikeAt, spikeAt + spike) (the lag a shot sees is the stalled ticks since it). Returns the
     * largest back-off seen over the run and leaves the final one readable.
     */
    private static int run(int every, int shots, int pingMs, java.util.function.IntUnaryOperator delay, int spikeAt, int spike) throws Exception {
        reset();
        java.lang.reflect.Method fire = ac().getMethod("fire", long.class, long.class, net.minecraft.world.phys.Vec3.class, net.minecraft.world.phys.Vec3.class);
        java.lang.reflect.Method step = ac().getMethod("step", long.class, int.class, java.util.function.LongToIntFunction.class, boolean.class);
        int worst = 0;
        java.lang.reflect.Method credit = ac().getMethod("credit", net.minecraft.world.phys.Vec3.class);
        long end = (long) every * shots + 80;
        for (long now = 0; now < end; now++) {
            final long n = now;
            // a shot's mark is the number of stalled ticks that had passed when it went out
            java.util.function.LongToIntFunction lag = m -> (int) Math.max(0, stalledUpTo(n, spikeAt, spike) - m);
            if (now % every == 0 && now / every < shots) {
                fire.invoke(null, now, stalledUpTo(now, spikeAt, spike), null, look((int) (now / every)));
            }
            boolean stalled = now >= spikeAt && now < spikeAt + spike;
            for (int i = 0; i < shots; i++) {
                if (!stalled && delay.applyAsInt(i) >= 0 && now == arrivalTick(i, every, delay.applyAsInt(i), spikeAt, spike)) {
                    credit.invoke(null, look(i));
                }
            }
            step.invoke(null, now, pingMs, lag, stalled);
            worst = Math.max(worst, backoff());
        }
        return worst;
    }

    /** The client tick shot i's arrow shows: {@code d} SERVER ticks after the shot, so a stall pushes it out; none while stalled. */
    private static long arrivalTick(int i, int every, int d, int spikeAt, int spike) {
        long serverShot = (long) i * every - stalledUpTo((long) i * every, spikeAt, spike);
        for (long x = (long) i * every; ; x++) {
            boolean stalledNow = x >= spikeAt && x < spikeAt + spike;
            if (!stalledNow && x - stalledUpTo(x, spikeAt, spike) >= serverShot + d) {
                return x;
            }
        }
    }

    private static long stalledUpTo(long now, int spikeAt, int spike) {
        return Math.max(0, Math.min(now, spikeAt + spike) - spikeAt);
    }

    static void latency(LogicCase c) throws Exception {
        // arrival = 3 ticks (the sim) + the round trip in ticks
        for (int ping : new int[]{0, 100, 250}) {
            int delay = 3 + ping / 50;
            c.eq("ping " + ping + " ms: every arrow on time, interval stays at the attack speed's value", 0,
                    run(5, 12, ping, i -> delay, 9999, 0));
        }
        // a 600 ms server stall (12 ticks) while a shot is in the air: the arrow comes after it
        c.eq("600 ms spike: interval stays", 0, run(5, 12, 50, i -> 4, 22, 12));
        c.eq("600 ms spike, back-off at the end", 0, backoff());
        // a shot the server refused (clicked too soon): backs off, and the shots after it bring it back to the base
        int worst = run(6, 8, 50, i -> i == 2 ? -1 : 4, 9999, 0);
        c.eq("a refused shot backs off by one tick", 1, worst);
        c.eq("and the next arrows recover it to the base", 0, backoff());
        // an arrow later than the deadline for an older shot is that shot's: it undoes that shot's verdict, and the newer
        // shot (which has no arrow of its own) is the one left with the back-off
        run(5, 2, 0, i -> i == 0 ? 9 : -1, 9999, 0);
        c.eq("late arrow of shot 0 undoes its own no-arrow verdict, shot 1 (no arrow) keeps its own", 1, backoff());
        reset(); // later cases in this client start from the base interval
    }
    /**
     * His 12-04 Blaze (Spirit Shortbow, Attack Speed 11): every second shot at the computed interval made no arrow, because
     * an arrow lowered the learned back-off by the tick the last refusal had added. A refusal must stay learned until
     * several arrows in a row prove the interval safe.
     */
    static void alternate(LogicCase c) throws Exception {
        int worst = run(14, 10, 50, i -> i % 2 == 1 ? -1 : 4, 9999, 0);
        c.check("every second shot refused: the interval keeps growing (largest back-off " + worst + ")", worst >= 3, "back-off stayed at " + worst);
        run(6, 3, 50, i -> i == 0 ? -1 : 4, 9999, 0);
        c.eq("one refusal then two arrows: the tick stays", 1, backoff());
        run(6, 6, 50, i -> i == 0 ? -1 : 4, 9999, 0);
        c.eq("one refusal then five arrows: the tick is given back", 0, backoff());
        reset();
    }
}
