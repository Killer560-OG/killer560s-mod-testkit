package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.Set;

/**
 * afterblood-1203 (killer560 12-03: "it just entered blood with 307 score. it should have opened blood then gone to do more
 * secrets left after getting the 300"). Solo's sweep from 300 must go back to every room the map still shows short that
 * it has a way into, once, and never to the blood room. His 12-03 run stopped with Chains 1/2 (route ran to its end, every
 * wait met, the chest just out of reach of the crouched last node), Staircase 1/3 (already gone back to once before 300;
 * a skull click that never registered counted its wait as met) and Tic Tac Toe 0/1 (a finished puzzle, never a secret
 * target). Each is a cause the Autopilot's go-back (AutoSecretFeature.goBackNodes) dropped. Client thread, state made up
 * and put back:
 * <ul>
 *   <li>1203-logic-afterblood-allmet: a room whose route ran with every node met and its secrets still short is gone back
 *       to in the sweep (origin: "no node can be named", none), one more visit only, and not before 300.</li>
 *   <li>1203-logic-afterblood-revisited: a room already gone back to before 300 is gone back to once more in the sweep.</li>
 *   <li>1203-logic-afterblood-puzzle: a finished puzzle room short of its chest is visited in the sweep; an unfinished
 *       puzzle, the blood room and the entrance never are.</li>
 *   <li>1203-logic-afterblood-trap: a trap room is gone to again only while uncleared (its route cut short), once; a
 *       cleared one never (killer560's trap rule).</li>
 * </ul>
 */
final class AfterBlood1203Cases {
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AP = "autosecret.Autopilot";
    private static final String SCORE = "autosecret.AutopilotScore";

    private AfterBlood1203Cases() {
    }

    private static Object room(String name, String type, int secrets, int unfound, boolean cleared) throws Exception {
        return Mod.cls("livemap.RoomStatus$Room").getConstructor(int.class, String.class, String.class, int.class, int.class,
                boolean.class, boolean.class, int.class, int[].class, int[].class)
                .newInstance(90, name, type, secrets, unfound, cleared, false, 0, new int[]{0}, new int[]{0});
    }

    @SuppressWarnings("unchecked")
    private static Set<String> set(String field) {
        return (Set<String>) Mod.field(AS, field);
    }

    /** goBackNodes on {@code room} with the sweep on or off; the state is put back after. */
    private static Object goBack(Object room, boolean sweep) {
        boolean pilot = (Boolean) Mod.field(AS, "pilot");
        Mod.setField(AS, "pilot", true);
        Mod.staticCall(SCORE, "setSweep", sweep);
        try {
            return Mod.staticCall(AS, "goBackNodes", room);
        } finally {
            Mod.staticCall(SCORE, "setSweep", false);
            Mod.setField(AS, "pilot", pilot);
        }
    }

    private static int missing(Object gb) {
        return gb == null ? -1 : (Integer) Mod.call(gb, "missing");
    }

    /** Runs {@code body} with the named test rooms out of every Auto Secret set before and after. */
    private static void clean(Runnable body, String... rooms) {
        String[] sets = {"secreted", "revisited", "sweptAgain"};
        try {
            for (String s : sets) {
                try {
                    set(s).removeAll(Set.of(rooms));
                } catch (AssertionError | RuntimeException absent) {
                    // origin has no sweptAgain
                }
            }
            body.run();
        } finally {
            for (String s : sets) {
                try {
                    set(s).removeAll(Set.of(rooms));
                } catch (AssertionError | RuntimeException absent) {
                    // origin has no sweptAgain
                }
            }
        }
    }

    static void allMet(LogicCase c) throws Exception {
        String n = "Afterblood Chains";
        Object chains = room(n, "NORMAL", 2, 1, true);
        clean(() -> {
            set("secreted").add(n);   // its route ran to its end: every node fired, every wait met
            c.eq("before 300: no go-back (no node can be named, as before)", -1, missing(goBack(chains, false)));
            Object gb = goBack(chains, true);
            c.eq("from 300: gone back to for its 1 missing secret", 1, missing(gb));
            set("sweptAgain").add(n);
            c.eq("one more visit only: not again once gone back to", -1, missing(goBack(chains, true)));
        }, n);
    }

    static void revisited(LogicCase c) throws Exception {
        String n = "Afterblood Staircase";
        Object stairs = room(n, "NORMAL", 3, 1, true);
        clean(() -> {
            set("secreted").add(n);
            set("revisited").add(n);   // gone back to once before 300 already
            c.eq("before 300: not a second time", -1, missing(goBack(stairs, false)));
            c.eq("from 300: once more for its missing secret", 1, missing(goBack(stairs, true)));
        }, n);
    }

    static void puzzle(LogicCase c) throws Exception {
        String n = "Afterblood Puzzle";
        Object done = room(n, "PUZZLE", 1, 1, true);
        Object open = room(n, "PUZZLE", 1, 1, false);
        Object blood = room("Afterblood Blood", "BLOOD", 1, 1, true);
        Object entrance = room("Afterblood Entrance", "ENTRANCE", 1, 1, true);
        clean(() -> {
            c.eq("from 300: a finished puzzle short of its chest is visited", 1, missing(goBack(done, true)));
            c.eq("before 300: never", -1, missing(goBack(done, false)));
            c.eq("an unfinished puzzle: never", -1, missing(goBack(open, true)));
            set("secreted").add("Afterblood Blood");
            set("secreted").add("Afterblood Entrance");
            c.eq("the blood room: never", -1, missing(goBack(blood, true)));
            c.eq("the entrance: never", -1, missing(goBack(entrance, true)));
        }, n, "Afterblood Blood", "Afterblood Entrance");
    }

    static void trap(LogicCase c) throws Exception {
        String n = "Afterblood Trap";
        Object cut = room(n, "TRAP", 3, 2, false);
        Object cleared = room(n, "TRAP", 3, 2, true);
        clean(() -> {
            set("secreted").add(n);
            c.eq("a trap is never a route go-back", -1, missing(goBack(cut, true)));
            Mod.staticCall(SCORE, "setSweep", true);
            try {
                c.check("from 300: an uncleared trap (route cut short) is gone to again",
                        Boolean.TRUE.equals(Mod.staticCall(AP, "trapAgain", cut)));
                c.check("a cleared trap: never again", !Boolean.TRUE.equals(Mod.staticCall(AP, "trapAgain", cleared)));
                set("sweptAgain").add(n);
                c.check("an uncleared trap only once", !Boolean.TRUE.equals(Mod.staticCall(AP, "trapAgain", cut)));
            } finally {
                Mod.staticCall(SCORE, "setSweep", false);
            }
            set("sweptAgain").remove(n);
            c.check("before 300: never again", !Boolean.TRUE.equals(Mod.staticCall(AP, "trapAgain", cut)));
        }, n);
    }
}
