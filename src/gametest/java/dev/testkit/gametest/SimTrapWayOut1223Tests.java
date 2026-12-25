package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 1223-sim-trap-wayout: his own New Trap route (1205's fixture), whose exit pair #7 -> #8 ends on a node inside the room with
 * a walk node on it, at speeds of his runs, one per rotation. Counted from the tick he lands in the pit until Auto Trap sees
 * him leave the room. The pair must take the bundled walk out: his second node cost an align in the pit, one at #8 and a
 * start from standing (48 to 75 ticks in all). No align, search or re-plan may run on the way. The last run's walk is cut two
 * ticks short of the doorway (as one that is a hair slower in the game): its last keys must run on, in the same ticks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapWayOut1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-trap-wayout";
    private static final String PAIR = "Path #7 -> #8 in New Trap";
    /** An align, a search (live or ahead) or a re-plan of the pair. "pre-planned walk" and "where it was planned" are none of them. */
    private static final Pattern WAITED = Pattern.compile("aligning|aligned in|ran out|re-planning|planning it|planned (ahead )?\\d+ ticks");
    /** {speed, most ticks from the landing to out of the room}: the bundled walk's own ticks and 3. */
    private static final int[][] RUNS = {{274, 35}, {303, 33}, {317, 31}, {346, 30}, {317, 31}};
    private static final int CUT_RUN = 4;

    private static boolean registered;
    private static boolean on;
    private static long seen;
    private static int tick;
    private static int landed;
    private static int left;
    private static double y6;
    /** The bundled walks as read, while the cut ones are in. */
    private static Object whole;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            String own = ctx.computeOnClient(mc -> SimNewTrapHisRoute1205Tests.install());
            if (!own.startsWith("ok")) {
                failures.add("could not install his New Trap route (" + own + ")");
            }
            for (int i = 0; i < RUNS.length && own.startsWith("ok"); i++) {
                int speed = RUNS[i][0];
                int most = RUNS[i][1];
                boolean cut = i == CUT_RUN;
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", i % 4 * 90, (c, f, trap, rot, tag, north) -> {
                    SimTrapPrePlan1130Tests.setSpeed(c, speed);
                    if (cut) {
                        c.runOnClient(mc -> cutWalksOut(2));
                    }
                    c.runOnClient(mc -> arm());
                    long mark = LogTap.mark();
                    SimTrapRoutes1121Tests.body(c, f, trap, rot, tag + " speed " + speed, north);
                    int ticks = c.computeOnClient(mc -> {
                        on = false;
                        wholeWalks();
                        return landed < 0 || left < 0 ? -1 : left - landed;
                    });
                    List<String> pair = SimTrapRoutes1121Tests.grep(mark, PAIR);
                    boolean bundled = pair.stream().anyMatch(l -> l.contains("pre-planned walk out of the room"));
                    List<String> bad = pair.stream().filter(l -> WAITED.matcher(l).find()).map(l -> l.substring(l.indexOf(PAIR))).toList();
                    if (cut && pair.stream().noneMatch(l -> l.contains("its last keys run on"))) {
                        bad = List.of("the cut walk's last keys did not run on: " + bad);
                    }
                    String res = tag + " speed " + speed + (cut ? " cut" : "") + ": " + ticks + " ticks from the pit's floor to out of the room (at most "
                            + most + "), bundled walk out " + bundled + ", " + (bad.isEmpty() ? "no align or search" : String.join(" | ", bad));
                    System.out.println("[" + NAME + "] " + res);
                    if (ticks < 0 || ticks > most || !bundled || !bad.isEmpty()) {
                        f.add(res);
                    }
                });
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> wholeWalks());
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"),
                    "remove", new Class<?>[]{String.class}, new Object[]{"New Trap"}));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** Takes the last {@code n} steps off New Trap's bundled walks out, until {@link #wholeWalks}. */
    private static void cutWalksOut(int n) {
        try {
            Object was = tableField().get(null);
            List<Object> now = new ArrayList<>();
            for (Object pair : (List<?>) was) {
                java.lang.reflect.RecordComponent[] parts = pair.getClass().getRecordComponents();
                Object[] v = new Object[parts.length];
                Class<?>[] types = new Class<?>[parts.length];
                boolean trap = false;
                boolean out = false;
                for (int i = 0; i < parts.length; i++) {
                    v[i] = parts[i].getAccessor().invoke(pair);
                    types[i] = parts[i].getType();
                    trap |= "New Trap".equals(v[i]);
                    out |= parts[i].getName().equals("dz") && (Double) v[i] < 0;
                    if (trap && out && parts[i].getName().equals("plans")) {
                        v[i] = ((List<?>) v[i]).stream().map(p -> ((List<?>) p).subList(0, ((List<?>) p).size() - n)).toList();
                    }
                }
                now.add(pair.getClass().getDeclaredConstructor(types).newInstance(v));
            }
            tableField().set(null, now);
            whole = was;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not cut the bundled walks", e);
        }
    }

    private static void wholeWalks() {
        try {
            if (whole != null) {
                tableField().set(null, whole);
                whole = null;
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not put the bundled walks back", e);
        }
    }

    private static java.lang.reflect.Field tableField() throws ReflectiveOperationException {
        java.lang.reflect.Field f = Class.forName("com.killer560.hub.autotrap.TrapPrePlans").getDeclaredField("pairs");
        f.setAccessible(true);
        return f;
    }

    private static void arm() {
        seen = LogTap.mark();
        tick = 0;
        landed = -1;
        left = -1;
        y6 = Double.NaN;
        on = true;
        if (!registered) {
            registered = true;
            ClientTickEvents.END_CLIENT_TICK.register(SimTrapWayOut1223Tests::sample);
        }
    }

    private static void sample(Minecraft mc) {
        if (!on || mc.player == null) {
            return;
        }
        tick++;
        for (String l : LogTap.since(seen)) {
            if (l.contains("Node #6 ") && l.contains(" begins: player (")) {
                y6 = mc.player.getY();
            } else if (left < 0 && l.contains("[AutoTrap] left New Trap")) {
                left = tick;
            }
        }
        seen = LogTap.mark();
        if (landed < 0 && mc.player.getY() < y6 - 20 && mc.player.onGround()) {
            landed = tick;
        }
    }
}
