package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1129-logic-arpathedit (mod arpathedit-1129): deleting one Auto Routes path node leaves every other path pair exactly
 * as it was (same partner, same saved warps, same saved JSON), the surviving half stays marked as missing its partner,
 * and a new path node takes the missing half's place in the role the survivor lacks (start or end), wherever in the
 * list it is placed. Undo brings the deleted node back at its index with its saved warps; an older file with no pair
 * ids loads as the old 1st+2nd, 3rd+4th pairing; the pair survives a save and a load.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ArPathEdit1129LogicTests implements FabricClientGameTest {
    private static final String NAME = "1129-logic-arpathedit";
    private static final String PKG = "com.killer560.hub.autoroutes.";
    private static final String ROOM = "arpathedit-1129-test-room";

    private static Object type(String name) {
        return ModUnderTest.enumValue(PKG + "RouteNode$Type", name);
    }

    private static Object node(String type, double x) throws ReflectiveOperationException {
        Class<?> t = Class.forName(PKG + "RouteNode$Type");
        return Class.forName(PKG + "RouteNode").getConstructor(t, double.class, double.class, double.class, float.class,
                float.class, int.class).newInstance(type(type), x, 70.0, 10.0, 0f, 0f, 0);
    }

    /** A path node with one saved warp whose landing x is {@code mark}, so each pair's walk is its own. */
    private static Object path(double x, double mark) throws ReflectiveOperationException {
        Object n = node("PATH", x);
        Class<?> hop = Class.forName(PKG + "RouteNode$PathHop");
        Object h = hop.getConstructors()[0].newInstance(x, 70.0, 10.0, 0f, 0f, new net.minecraft.core.BlockPos((int) mark, 69, 10),
                mark, 70.0, 10.0);
        ((List<Object>) n.getClass().getField("pathHops").get(n)).add(h);
        return n;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nodes(Object route) {
        return (List<Object>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
    }

    private static Object dest(Object route, Object n) {
        return ModUnderTest.call(route, "pathDestination", new Class<?>[]{n.getClass()}, new Object[]{n});
    }

    private static Object source(Object route, Object n) {
        return ModUnderTest.call(route, "pathSource", new Class<?>[]{n.getClass()}, new Object[]{n});
    }

    private static boolean isSource(Object route, Object n) {
        return (Boolean) ModUnderTest.call(route, "isPathSource", new Class<?>[]{n.getClass()}, new Object[]{n});
    }

    private static boolean missing(Object route, Object n) {
        return (Boolean) ModUnderTest.call(route, "pathMissingPartner", new Class<?>[]{n.getClass()}, new Object[]{n});
    }

    private static String json(Object n) {
        return String.valueOf(ModUnderTest.staticCall(PKG + "RouteStore", "writeNode", new Class<?>[]{n.getClass()},
                new Object[]{n}));
    }

    private static boolean hasHops(Object n) throws ReflectiveOperationException {
        return !((List<?>) n.getClass().getField("pathHops").get(n)).isEmpty();
    }

    /** Route: 0 ETHERWARP, 1 P1, 2 P2, 3 ETHERWARP, 4 P3, 5 P4, 6 ETHERWARP (pairs P1+P2, P3+P4). */
    private static Object[] build(Object route) throws ReflectiveOperationException {
        List<Object> l = nodes(route);
        l.clear();
        Object[] n = {node("ETHERWARP", 0), path(1, 101), path(2, 102), node("ETHERWARP", 3), path(4, 104), path(5, 105),
                node("ETHERWARP", 6)};
        l.addAll(java.util.Arrays.asList(n));
        missing(route, n[1]);   // the pairs are assigned (and saved with each node) on the first question
        return n;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            Object store = ModUnderTest.staticCall(PKG + "RouteStore", "getInstance");
            try {
                Object route = ModUnderTest.call(store, "forRoomOrCreate", new Class<?>[]{String.class}, new Object[]{ROOM});
                Object[] n = build(route);
                Object p1 = n[1], p2 = n[2], p3 = n[4], p4 = n[5];
                if (dest(route, p1) != p2 || dest(route, p3) != p4 || source(route, p4) != p3 || missing(route, p1)) {
                    problems.add("base: pairs are not P1+P2 and P3+P4");
                }
                String other3 = json(p3);
                String other4 = json(p4);

                // 1. delete the START half of pair one
                nodes(route).remove(p1);
                if (dest(route, p3) != p4 || source(route, p4) != p3 || !isSource(route, p3) || !hasHops(p3) || !json(p3).equals(other3)
                        || !json(p4).equals(other4)) {
                    problems.add("delete start: the other pair was re-paired or its saved walk changed");
                }
                if (isSource(route, p2) || dest(route, p2) != null || source(route, p2) != null || !missing(route, p2)) {
                    problems.add("delete start: P2 should be an end with no partner, marked missing a path");
                }
                // a new path node at the front of the list is the missing START
                Object a = path(7, 107);
                nodes(route).add(0, a);
                if (!isSource(route, a) || dest(route, a) != p2 || source(route, p2) != a || missing(route, p2) || missing(route, a)) {
                    problems.add("re-add after a deleted start: the new node is not the start of P2's pair");
                }
                if (dest(route, p3) != p4 || !json(p3).equals(other3) || !json(p4).equals(other4)) {
                    problems.add("re-add start: the other pair changed");
                }

                // 2. delete the END half of pair one
                n = build(route);
                p1 = n[1];
                p2 = n[2];
                p3 = n[4];
                p4 = n[5];
                String keep1 = json(p1);
                other3 = json(p3);
                other4 = json(p4);
                nodes(route).remove(p2);
                if (!isSource(route, p1) || dest(route, p1) != null || !missing(route, p1) || !json(p1).equals(keep1)
                        || dest(route, p3) != p4 || !json(p3).equals(other3) || !json(p4).equals(other4)) {
                    problems.add("delete end: P1 should stay a start missing its end with its walk kept; the other pair unchanged");
                }
                // a new path node at the end of the list is the missing END (same pair as P1)
                Object b = path(8, 108);
                nodes(route).add(b);
                if (isSource(route, b) || source(route, b) != p1 || dest(route, p1) != b || missing(route, p1)) {
                    problems.add("re-add after a deleted end: the new node is not the end of P1's pair");
                }
                if (dest(route, p3) != p4 || !json(p3).equals(other3) || !json(p4).equals(other4)) {
                    problems.add("re-add end: the other pair changed");
                }

                // 3. undo restores the deleted node at its index with its walk
                n = build(route);
                p1 = n[1];
                p2 = n[2];
                p3 = n[4];
                p4 = n[5];
                String before1 = json(p1);
                other3 = json(p3);
                ModUnderTest.staticCall(PKG + "RouteHistory", "removed", new Class<?>[]{route.getClass(), p1.getClass(), int.class},
                        new Object[]{route, p1, 1});
                nodes(route).remove(p1);
                ModUnderTest.staticCall(PKG + "RouteHistory", "undo", new Class<?>[]{}, new Object[]{});
                if (nodes(route).indexOf(p1) != 1 || !json(p1).equals(before1) || dest(route, p1) != p2 || source(route, p2) != p1
                        || missing(route, p2) || !json(p3).equals(other3)) {
                    problems.add("undo: P1 was not restored at its index with its pair and walk");
                }

                // 4. an older file (no pair ids) pairs 1st+2nd, 3rd+4th, and a fifth is a lone start
                n = build(route);
                Object p5 = path(9, 109);
                nodes(route).add(p5);
                for (Object o : n) {
                    for (String f : new String[]{"pairId", "pathEnd"}) {
                        if (o.getClass().getField(f).getType() == int.class) {
                            o.getClass().getField(f).setInt(o, 0);
                        } else {
                            o.getClass().getField(f).setBoolean(o, false);
                        }
                    }
                }
                p5.getClass().getField("pairId").setInt(p5, 0);
                if (dest(route, n[1]) != n[2] || dest(route, n[4]) != n[5] || !isSource(route, p5) || dest(route, p5) != null) {
                    problems.add("old file: the unnumbered path nodes did not pair 1+2, 3+4 with a lone fifth");
                }

                // 5. save and load keep the pairs, also after a delete
                n = build(route);
                nodes(route).remove(n[1]);
                Object back2 = ModUnderTest.staticCall(PKG + "RouteStore", "readNode",
                        new Class<?>[]{com.google.gson.JsonObject.class},
                        new Object[]{com.google.gson.JsonParser.parseString(json(n[2]))});
                Object back3 = ModUnderTest.staticCall(PKG + "RouteStore", "readNode",
                        new Class<?>[]{com.google.gson.JsonObject.class},
                        new Object[]{com.google.gson.JsonParser.parseString(json(n[4]))});
                int id2 = back2.getClass().getField("pairId").getInt(back2);
                boolean end2 = back2.getClass().getField("pathEnd").getBoolean(back2);
                int id3 = back3.getClass().getField("pairId").getInt(back3);
                if (id2 <= 0 || !end2 || id3 <= 0 || id3 == id2) {
                    problems.add("a saved and loaded path node lost its pair (" + id2 + "/" + end2 + ", " + id3 + ")");
                }
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("threw " + e);
            } finally {
                ModUnderTest.call(store, "remove", new Class<?>[]{String.class}, new Object[]{ROOM});
            }
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
