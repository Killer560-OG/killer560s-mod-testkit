package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1216-logic-water-anchor (mod ab2-water-1216, audit-boss2-1216 finding 1): after a replan the anchor lever (the click the
 * timed ones count from) can be any lever. Its 0.0 click must come after every other 0.0 click (the gates it waits for);
 * the order ranked zero-time clicks by lever ordinal only, so an anchor COAL went before a GOLD still to set, Auto Water
 * clicked it and the timed clicks started from wrong gates. Installs a plan state by hand: GOLD and QUARTZ to set,
 * anchor COAL, then WATER at 1.5 s; the click order and nextClick's comparator must put COAL third.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class WaterAnchor1216LogicTests implements FabricClientGameTest {
    private static final String NAME = "1216-logic-water-anchor";
    private static final String WS = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String LB = "com.killer560.hub.puzzlesolvers.WaterBoards$LeverBlock";

    private static Field field(String cls, String name) throws ReflectiveOperationException {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void check(List<String> problems) throws ReflectiveOperationException {
        Class<? extends Enum> lb = (Class<? extends Enum>) Class.forName(LB);
        Object coal = Enum.valueOf(lb, "COAL");
        Object gold = Enum.valueOf(lb, "GOLD");
        Object quartz = Enum.valueOf(lb, "QUARTZ");
        Object water = Enum.valueOf(lb, "WATER");
        Map<Object, List<Double>> solutions = (Map<Object, List<Double>>) field(WS, "solutions").get(null);
        Field anchor = field(WS, "anchor");
        Field opened = field(WS, "openedWaterTick");
        Field cache = field(WS, "remainingCache");
        Field clicked = field(LB, "clicked");
        Field coalLast = field(WS, "coalLast");   // left on by an Auto Water board earlier in the client
        boolean coalLastWas = coalLast.getBoolean(null);
        Map<Object, List<Double>> solWas = new java.util.LinkedHashMap<>(solutions);
        Object anchorWas = anchor.get(null);
        long openedWas = opened.getLong(null);
        Object[] all = lb.getEnumConstants();
        int[] clickedWas = new int[all.length];
        for (int i = 0; i < all.length; i++) clickedWas[i] = clicked.getInt(all[i]);
        try {
            coalLast.setBoolean(null, false);
            solutions.clear();
            for (Object l : all) clicked.setInt(l, 0);
            solutions.put(gold, new ArrayList<>(List.of(0.0)));
            solutions.put(quartz, new ArrayList<>(List.of(0.0)));
            solutions.put(coal, new ArrayList<>(List.of(0.0)));
            solutions.put(water, new ArrayList<>(List.of(1.5)));
            anchor.set(null, coal);
            opened.setLong(null, -1L);
            cache.set(null, null);
            List<Map.Entry<Object, Double>> order = (List<Map.Entry<Object, Double>>) ModUnderTest.staticCall(WS,
                    "remainingClicks", new Class<?>[0], new Object[0]);
            List<String> names = new ArrayList<>();
            for (Map.Entry<Object, Double> e : order) names.add(e.getKey() + "@" + e.getValue());
            System.out.println("[" + NAME + "] anchor COAL, click order " + names);
            if (order.size() != 4 || order.get(2).getKey() != coal || order.get(3).getKey() != water) {
                problems.add("click order " + names + " does not put the anchor COAL after GOLD and QUARTZ");
            }
            int cmp = (Integer) ModUnderTest.staticCall(WS, "compareClick",
                    new Class<?>[]{lb, double.class, lb, double.class}, new Object[]{coal, 0.0, gold, 0.0});
            System.out.println("[" + NAME + "] compareClick(COAL anchor, GOLD) = " + cmp);
            if (cmp <= 0) problems.add("nextClick's order ranks the anchor COAL before GOLD (" + cmp + ")");
            // With the plain WATER anchor nothing changes: gates in lever order, water last.
            anchor.set(null, water);
            int plain = (Integer) ModUnderTest.staticCall(WS, "compareClick",
                    new Class<?>[]{lb, double.class, lb, double.class}, new Object[]{coal, 0.0, gold, 0.0});
            if (plain >= 0) problems.add("with the WATER anchor COAL no longer goes before GOLD (" + plain + ")");
        } finally {
            solutions.clear();
            solutions.putAll(solWas);
            for (int i = 0; i < all.length; i++) clicked.setInt(all[i], clickedWas[i]);
            anchor.set(null, anchorWas);
            coalLast.setBoolean(null, coalLastWas);
            opened.setLong(null, openedWas);
            cache.set(null, null);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                check(problems);
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
