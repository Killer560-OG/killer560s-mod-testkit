package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * acplay-1201 (killer560's four Auto Clear runs of 2026-12-01), pure, both jars:
 * <ul>
 *   <li>1201-logic-acplay-insta: an insta clear is credited what it saves of the clear the plan charges, times how often it
 *   comes (Autopilot.instaSave; 26 of 41 in 37 clears of 2026-12-29 and 30), never nothing. Credited 1.2 s flat for a fast
 *   room, the plan took detours for insta clears that saved 0.5 s.</li>
 *   <li>1201-logic-acplay-keyhold: "nothing left" after a clear does not wait for a key that was already picked up during
 *   it (Autopilot.keyHoldAfterClear; run 1 held 19 ticks after Granite with the Blood Key in hand).</li>
 *   <li>1201-logic-acplay-quiz: the Quiz Solver never takes Oruo's "Question #1" header as the question (run 2 learned an
 *   answer under it), and the bundled Fairy Souls answers are the server's (Hub 81, total 291).</li>
 * </ul>
 */
final class AcPlay1201Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String A = "autosecret.Autopilot";

    private AcPlay1201Cases() {
    }

    static void insta(LogicCase c) {
        double fast = ((Number) Mod.staticCall(A, "instaSave", 1.0)).doubleValue();
        double slow = ((Number) Mod.staticCall(A, "instaSave", 6.0)).doubleValue();
        c.note("insta saving: 1.0 s clear " + fast + " s, 6.0 s clear " + slow + " s");
        double tiny = ((Number) Mod.staticCall(A, "instaSave", 0.1)).doubleValue();
        c.check("a 1 s clear saves about half a second, not more than it costs", fast > 0.4 && fast < 0.7, String.valueOf(fast));
        c.check("the fastest room is still credited", tiny > 0 && tiny < fast, String.valueOf(tiny));
        c.check("a slow room saves more", slow > fast, slow + " vs " + fast);
        c.check("never more than the clear itself", slow < 6.0, String.valueOf(slow));
    }

    private static Object cand(String kind, String room, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, 3.9, seconds, false, -1);
    }

    static void bloodKey(LogicCase c) throws Exception {
        if (java.util.Arrays.stream(Mod.cls(P).getDeclaredMethods()).noneMatch(m -> m.getName().equals("bloodKeyFirst"))) {
            // f240a1785 (acmodes-1202): Solo 300 no longer plans around the blood key; that is Blood First's job, and Blood
            // First was removed. Nothing to check on a jar without the method.
            c.check("the planner has no blood key detour any more (Solo 300 leaves the blood key to Blood Rush)", true, "");
            return;
        }
        // His run 3 shape: H, rooms A..E across the map, K in front of the blood door far from H. Tour A > B > C > D > E > K.
        Map<String, Double> at = Map.of("A", 2.0, "B", 4.0, "C", 6.0, "D", 8.0, "E", 10.0, "K", 5.0);
        Object tr = java.lang.reflect.Proxy.newProxyInstance(AcPlay1201Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
        List<Object> tour = new ArrayList<>();
        for (String r : List.of("A", "B", "C", "D", "E")) {
            tour.add(cand("CLEAR", r, 9.0));
        }
        tour.add(cand("CLEAR", "K", 6.0));
        Object choice = Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class,
                List.class).newInstance(tour.get(0), "test", tour, tour);
        Object got = Mod.staticCall(P, "bloodKeyFirst", choice, "K", tr, 56.0);
        Object pick = Mod.call(got, "pick");
        c.check("the blood key room K goes first (45 s of clear left beside the Watcher)",
                "K".equals(Mod.call(pick, "room")), String.valueOf(Mod.call(got, "why")));
        List<?> newTour = (List<?>) Mod.call(got, "tour");
        c.check("the rest of the tour keeps its order behind K", newTour.size() == 6
                && "A".equals(Mod.call(newTour.get(1), "room")), String.valueOf(newTour.size()));
        // One short step left: the detour costs more than the Watcher time it wins.
        List<Object> two = List.of(cand("CLEAR", "A", 1.0), cand("CLEAR", "K", 6.0));
        Object small = Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class,
                List.class).newInstance(two.get(0), "test", two, two);
        Object kept = Mod.staticCall(P, "bloodKeyFirst", small, "K", tr, 56.0);
        c.check("with 1 s of clear left the detour is not worth it", "A".equals(Mod.call(Mod.call(kept, "pick"), "room")),
                String.valueOf(Mod.call(kept, "why")));
        c.check("no blood key room known: unchanged", Mod.staticCall(P, "bloodKeyFirst", choice, null, tr, 56.0) == choice, "");
    }

    static void keyHold(LogicCase c) {
        c.check("a key room's clear with no pickup since it began waits for the key",
                (Boolean) Mod.staticCall(A, "keyHoldAfterClear", true, 3, 3), "");
        c.check("a key picked up during the clear: no wait (run 1, Granite)",
                !(Boolean) Mod.staticCall(A, "keyHoldAfterClear", true, 3, 4), "");
        c.check("a room that cannot drop a key never waits", !(Boolean) Mod.staticCall(A, "keyHoldAfterClear", false, 3, 3), "");
        c.check("DungeonKeys counts pickups", Mod.staticCall("doorkeys.DungeonKeys", "pickups") instanceof Integer, "");
    }

    static void quiz(LogicCase c) throws Exception {
        String q = "puzzlesolvers.QuizSolverFeature";
        for (String h : List.of("Question #1", "Question #3", "Final Question", "Question")) {
            c.check("\"" + h + "\" is Oruo's header, not the question", (Boolean) Mod.staticCall(q, "isHeaderLine", h), "");
        }
        c.check("a real question is not a header",
                !(Boolean) Mod.staticCall(q, "isHeaderLine", "How many Fairy Souls are there in Hub?"), "");
        String json;
        try (InputStream in = Mod.cls(q).getClassLoader()
                .getResourceAsStream("assets/killer560smod/puzzles/quiz-answers.json")) {
            c.check("the bundled quiz answers are in the jar", in != null, "");
            json = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        c.check("Hub has 81 Fairy Souls (run 2: options 85/77/81, 81 was right)",
                json.contains("\"How many Fairy Souls are there in Hub?\": [\"81 Fairy Souls\"]"), "");
        c.check("The Hub too", json.contains("\"How many Fairy Souls are there in The Hub?\": [\"81 Fairy Souls\"]"), "");
        c.check("295 in total", json.contains("\"How many total Fairy Souls are there?\": [\"295 Fairy Souls\"]"), "");
        // quiz-loadorder-1202: a learned answer on disk is read when the class loads fresh (HEADER was null then).
        java.nio.file.Path lf = (java.nio.file.Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-quizsolver-learned.txt");
        byte[] old = java.nio.file.Files.isRegularFile(lf) ? java.nio.file.Files.readAllBytes(lf) : null;
        try {
            java.nio.file.Files.createDirectories(lf.getParent());
            java.nio.file.Files.writeString(lf, "Zz loadorder test question?\tZz loadorder answer\n");
            ClassLoader parent = Mod.cls(q).getClassLoader();
            String qn = Mod.cls(q).getName();
            String pkg = qn.substring(0, qn.lastIndexOf('.') + 1); // its package-private helpers must load beside it
            ClassLoader fresh = new ClassLoader(parent) {
                @Override protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException {
                    if (!n.startsWith(pkg)) return super.loadClass(n, r);
                    synchronized (getClassLoadingLock(n)) {
                        Class<?> k = findLoadedClass(n);
                        if (k != null) return k;
                        try (InputStream in = parent.getResourceAsStream(n.replace('.', '/') + ".class")) {
                            byte[] b = in.readAllBytes();
                            return defineClass(n, b, 0, b.length);
                        } catch (java.io.IOException e) { throw new ClassNotFoundException(n, e); }
                    }
                }
            };
            Class<?> k = Class.forName(qn, true, fresh);
            java.lang.reflect.Field f = k.getDeclaredField("LEARNED");
            f.setAccessible(true);
            c.check("a fresh class load reads the learned answer on disk (separate copy of the class)",
                    k.getClassLoader() == fresh && "Zz loadorder answer".equals(((Map<?, ?>) f.get(null)).get("Zz loadorder test question?")),
                    String.valueOf(f.get(null)));
        } finally {
            if (old != null) java.nio.file.Files.write(lf, old); else java.nio.file.Files.deleteIfExists(lf);
        }
    }
}
