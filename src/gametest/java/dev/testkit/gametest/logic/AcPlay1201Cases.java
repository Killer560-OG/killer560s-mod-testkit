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
 *   <li>1201-logic-acplay-insta: an insta clear is worth at least the kill clear it replaces, measured from the landing
 *   (Autopilot.instaSave; 1.9 s median kill against 0.55 s insta in his insta-clear.json). Before, a room with a ~1 s
 *   learned clear was credited about 0.4 s or nothing, so Mossy went last and was shown by the Waterfall visit.</li>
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
        c.check("a 1 s learned clear still saves over a second as an insta clear", fast >= 1.0, String.valueOf(fast));
        c.check("a slow room saves more", slow > fast, slow + " vs " + fast);
        c.check("never more than the clear itself", slow < 6.0, String.valueOf(slow));
    }

    private static Object cand(String kind, String room, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, 3.9, seconds, false, -1);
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
        c.check("291 in total (run 2)", json.contains("\"How many total Fairy Souls are there?\": [\"291 Fairy Souls\"]"), "");
    }
}
