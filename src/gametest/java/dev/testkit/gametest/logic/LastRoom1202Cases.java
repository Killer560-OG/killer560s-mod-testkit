package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;

/**
 * killer560's 2026-12-02 floors 3 and 4 (aclastroom-1202, instapick-1202, instaroute-1202), pure, both jars:
 * <ul>
 *   <li>1202-logic-ap-doorpath: a trip between two rooms with a shut wither door on the way is estimated by the rooms it
 *   crosses, not by the straight line through the wall between them (Dragon to Boulder read 0.8 s and took 2.5).</li>
 *   <li>1202-logic-ap-instapick: a much costlier room next to a small insta clear that would show it goes first (Mines
 *   before Overgrown Chains), a cheaper one does not, and the saving is what killing the room takes.</li>
 *   <li>1202-logic-ap-instaroute: a credited insta clear whose secrets are wanted starts with the route; one the map did
 *   not flip by the route's end is cleared next.</li>
 *   <li>1202-logic-ap-tttpuzzle: the travel a puzzle adds later, between two rooms or last, is read right (his Boulder).</li>
 * </ul>
 */
final class LastRoom1202Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private LastRoom1202Cases() {
    }

    /** A and B next to each other with a wall between; the way is A, C, the wither door, D, B. */
    static void doorPath(LogicCase c) throws Exception {
        Class<?> lc = Mod.cls("livemap.DungeonLayout");
        int grid = (Integer) Mod.field("livemap.DungeonLayout", "GRID");
        Constructor<?> make = lc.getDeclaredConstructor(int.class);
        make.setAccessible(true);
        Object layout = make.newInstance(4);
        int[] roomOf = (int[]) get(lc, layout, "roomOf");
        int[] doorType = (int[]) get(lc, layout, "doorType");
        boolean[] locked = (boolean[]) get(lc, layout, "doorLocked");
        roomOf[0] = 0;
        roomOf[2] = 1;
        roomOf[2 * grid] = 2;
        roomOf[2 * grid + 2] = 3;
        int wither = 2 * grid + 1;
        doorType[grid] = 1;
        doorType[grid + 2] = 1;
        doorType[wither] = 2;
        BlockPos a = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", 0, 0);
        BlockPos b = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", 2, 0);
        Vec3 from = new Vec3(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
        double open = (Double) Mod.staticCall("autosecret.RoomTour", "estimate", from, b, layout);
        locked[wither] = true;
        double shut = (Double) Mod.staticCall("autosecret.RoomTour", "estimate", from, b, layout);
        c.note("A to B round by three rooms: " + open + " ticks with the wither door open, " + shut + " with it shut");
        double six = (Double) Mod.field("autosecret.RoomTour", "TRIP_FIXED_TICKS")
                + 6 * (Double) Mod.field("autosecret.RoomTour", "TICKS_PER_WARP");
        c.check("with the door open the trip counts the three rooms (6 warps, " + six + " ticks)", Math.abs(open - six) < 1e-6,
                String.valueOf(open));
        c.check("with the wither door shut it costs the same, not the straight line through the wall", shut == open,
                shut + " vs " + open);
        roomOf[2 * grid + 2] = -1;
        double none = (Double) Mod.staticCall("autosecret.RoomTour", "estimate", from, b, layout);
        c.check("with no way at all the straight line is kept", none > 0 && none < open, String.valueOf(none));
    }

    static void instaPick(LogicCase c) throws Exception {
        // His floor 4: at the Entrance, the way to Mossy goes through Waterfall and shows Overgrown Chains; Mines is behind it.
        Map<String, Double> at = Map.of("Entrance", 0.0, "Waterfall", 0.5, "Mossy", 1.0, "Chains", 1.0, "Mines", 1.5);
        Map<String, List<String>> nb = Map.of("Entrance", List.of("Waterfall"), "Waterfall", List.of("Entrance", "Mossy",
                "Chains"), "Mossy", List.of("Waterfall"), "Chains", List.of("Waterfall", "Mines"), "Mines", List.of("Chains"));
        Object tr = java.lang.reflect.Proxy.newProxyInstance(LastRoom1202Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
        List<Object> cands = List.of(cand("CLEAR", "Chains", 3.9), cand("CLEAR", "Mines", 3.9));
        Object costly = Mod.staticCall(P, "instaBefore", "Mossy", cands, tr, shape(nb, Map.of("Chains", 1.15, "Mines", 3.5)),
                "Entrance");
        c.check("Mines (3.5 s) goes before Overgrown Chains (1.15 s), whose clear would show it", costly != null
                && "Mines".equals(Mod.call(costly, "room")), String.valueOf(costly));
        Object like = Mod.staticCall(P, "instaBefore", "Mossy", cands, tr, shape(nb, Map.of("Chains", 1.15, "Mines", 0.8)),
                "Entrance");
        c.check("a cheaper room behind it (0.8 s) does not stop it", like != null
                && "Chains".equals(Mod.call(like, "room")), String.valueOf(like));
        if (!has("autosecret.Autopilot", "handClear")) {
            c.check("the saving is priced by killing the room (Autopilot.handClear)", false, "missing");
            return;
        }
        double mines = hand("Mines");
        double wizard = hand("Wizard");
        double chains = hand("Overgrown Chains");
        c.note("killing by hand: Mines " + mines + " s, Wizard " + wizard + " s, Overgrown Chains " + chains + " s");
        c.check("Mines costs about its 4.4 s", mines > 3.6 && mines < 5.4, String.valueOf(mines));
        c.check("Mines costs more than Wizard, Wizard more than Overgrown Chains", mines > wizard && wizard > chains, "");
        c.check("a room the table lacks keeps its estimate",
                (Double) Mod.staticCall("autosecret.Autopilot", "handClear", Double.NaN, 2.5) == 2.5, "");
    }

    static void bloodKeyHeld(LogicCase c) throws Exception {
        String a = "autosecret.Autopilot";
        if (!has(a, "bloodKeyHeld")) {
            c.check("an unknown blood key is not held while one is lying there (Autopilot.bloodKeyHeld)", false,
                    "missing: the shut door is clicked without the key");
            return;
        }
        c.check("held: the door", Boolean.TRUE.equals(Mod.staticCall(a, "bloodKeyHeld", 1, true, true)), "");
        c.check("not held: no door", Boolean.FALSE.equals(Mod.staticCall(a, "bloodKeyHeld", 0, false, false)), "");
        c.check("unknown, one lying there: fetched first",
                Boolean.FALSE.equals(Mod.staticCall(a, "bloodKeyHeld", -1, true, false)), "");
        c.check("unknown, its room just cleared: waits for the drop",
                Boolean.FALSE.equals(Mod.staticCall(a, "bloodKeyHeld", -1, false, true)), "");
        c.check("unknown, none in sight: the door is tried",
                Boolean.TRUE.equals(Mod.staticCall(a, "bloodKeyHeld", -1, false, false)), "");
    }

    static void instaRoute(LogicCase c) throws Exception {
        if (!has(P, "instaRoute")) {
            c.check("an expected insta clear starts with the room's route (AutopilotPlanner.instaRoute)", false,
                    "missing: Auto Clear is handed the room");
            return;
        }
        Object clear = cand("CLEAR", "Wizard", 3.9);
        Object secret = cand("SECRET", "Wizard", 2.0);
        Object other = cand("SECRET", "Default", 2.0);
        Object pick = choice(clear, List.of(clear, other, secret));
        Predicate<String> all = r -> true;
        Predicate<String> none = r -> false;
        Object to = Mod.call(Mod.staticCall(P, "instaRoute", pick, Set.of("Wizard"), all), "pick");
        c.check("Wizard's credited clear becomes Wizard's route", to == secret, String.valueOf(to));
        c.check("not when the run leaves its secrets", Mod.staticCall(P, "instaRoute", pick, Set.of("Wizard"), none) == pick, "");
        c.check("not when no insta clear is credited", Mod.staticCall(P, "instaRoute", pick, Set.of("Mines"), all) == pick, "");
        Object noRoute = choice(clear, List.of(clear, other));
        c.check("not when the room has no route left", Mod.staticCall(P, "instaRoute", noRoute, Set.of("Wizard"), all)
                == noRoute, "");
        Object next = choice(other, List.of(other, clear));
        Object back = Mod.staticCall(P, "unflippedFirst", next, List.of(other, clear), "Wizard");
        c.check("not flipped by the route's end: its clear is next", Mod.call(back, "pick") == clear, String.valueOf(back));
        c.check("flipped (no clear left): the plan goes on", Mod.staticCall(P, "unflippedFirst", next, List.of(other), "Wizard")
                == next, "");
        c.check("no such route under way: the plan goes on", Mod.staticCall(P, "unflippedFirst", next, List.of(other, clear),
                (Object) null) == next, "");
    }

    static void tttPuzzle(LogicCase c) throws Exception {
        if (!has("autosecret.AutoSecretFeature", "leastLater")) {
            c.check("a puzzle next to a gap room is weighed (AutoSecretFeature.leastLater)", false, "missing");
            return;
        }
        // On a line: the board at 0, the rooms left at -4 and -8, the puzzle at 5.
        ToDoubleBiFunction<Object, Object> line = (a, b) -> 10 + Math.abs((Double) a - (Double) b);
        double far = (Double) Mod.staticCall("autosecret.AutoSecretFeature", "leastLater", List.of(-4.0, -8.0), (Object) 0.0,
                (Object) 5.0, line);
        c.check("off the way the cheapest is last, or a detour from the board (19 or 20)", far == 19.0, String.valueOf(far));
        double onWay = (Double) Mod.staticCall("autosecret.AutoSecretFeature", "leastLater", List.of(4.0, 8.0), (Object) 0.0,
                (Object) 5.0, line);
        c.check("between two rooms left it adds only the stop", onWay == 10.0, String.valueOf(onWay));
    }

    private static double hand(String room) throws Exception {
        double t = (Double) Mod.staticCall("autoclear.RoomClearTable", "seconds", room);
        return (Double) Mod.staticCall("autosecret.Autopilot", "handClear", t, 1.0);
    }

    private static boolean has(String cls, String method) throws Exception {
        return Arrays.stream(Mod.cls(cls).getDeclaredMethods()).map(Method::getName).anyMatch(method::equals);
    }

    private static Object get(Class<?> cls, Object o, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static Object choice(Object pick, List<Object> ranked) throws Exception {
        return Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class, List.class)
                .newInstance(pick, "test", ranked, List.of());
    }

    private static Object cand(String kind, String room, double gain) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, 5.0, false, -1);
    }

    private static Object shape(Map<String, List<String>> nb, Map<String, Double> saving) throws Exception {
        return Mod.cls(P + "$Shape").getConstructors()[0].newInstance(
                Mod.enumValue("autosecret.AutoSecretConfig$SecretOrder", "LEAST_ETHERWARPS"), Map.of(), nb, "Entrance", saving,
                null);
    }
}
