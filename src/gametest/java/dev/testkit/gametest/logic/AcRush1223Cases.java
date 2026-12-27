package dev.testkit.gametest.logic;

import dev.testkit.gametest.RushFloors1223;
import dev.testkit.gametest.mod.Mod;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * killer560's 2026-12-23 Blood Rush reports ("for some reason it went and did yellow room during the blood rush", "It should
 * do the full Blood Rush before it does any of the other things"), on his two floors read back from his logs:
 * <ul>
 *   <li>1223-logic-rush-order: the Blood Rush Split's next pick at the moments his run took the yellow room, Clear Yellow
 *   Room on and off: the next rush room behind the next wither door, never the yellow room.</li>
 *   <li>1223-logic-rush-first: the one test every other trip asks (AutoSecretFeature.rushFirst): held through a rush run
 *   and a door run, not by one room's clear, and never once the Blood door is open.</li>
 * </ul>
 */
final class AcRush1223Cases {
    private static final String T = "autoclear.AutoClearTargets";
    private static final String C = "autoclear.AutoClearConfig";
    private static final String F = "autoclear.AutoClearFeature";

    private AcRush1223Cases() {
    }

    static void order(LogicCase c) throws Exception {
        RushFloors1223.Floor dragon = RushFloors1223.DRAGON;
        RushFloors1223.Floor quiz = RushFloors1223.QUIZ;
        for (boolean yellow : new boolean[]{true, false}) {
            try (AutoCloseable mode = Mod.with(C, "Mode", Mod.enumValue(C + "$Mode", "BLOOD_RUSH_SPLIT"));
                 AutoCloseable on = Mod.with(C, "ClearYellowRoom", yellow)) {
                String as = " (Clear Yellow Room " + (yellow ? "on" : "off") + ")";
                c.eq("2:44 PM, Lots Of Floors done: Perch behind door 13" + as, "Perch by door 13",
                        pick(c, RushFloors1223.layout(dragon, "Lots Of Floors", Set.of(3, 27, 23), Set.of()),
                                "Lots Of Floors", "Catwalk", "Banners"));
                c.eq("2:50 PM, Red Green done: Beams behind door 83" + as, "Beams by door 83",
                        pick(c, RushFloors1223.layout(quiz, "Red Green", Set.of(37), Set.of()), "Red Green"));
                c.eq("Deathmite done: Redstone Warrior behind door 25" + as, "Redstone Warrior by door 25",
                        pick(c, RushFloors1223.layout(quiz, "Deathmite", Set.of(37, 83, 61), Set.of()), "Red Green", "Beams",
                                "Deathmite"));
                c.eq("every rush room done: nothing before the Blood door" + as, "nothing",
                        pick(c, RushFloors1223.layout(quiz, "Cages", Set.of(37, 83, 61, 25, 33), Set.of()), "Red Green",
                                "Beams", "Deathmite", "Redstone Warrior", "Cages"));
                c.eq("the Blood door not on the map yet: the next wither door's room" + as, "Beams by door 83",
                        pick(c, RushFloors1223.layout(quiz, "Red Green", Set.of(37), Set.of("Blood", 55)), "Red Green"));
                c.eq("the same from a room off the way: not that room" + as, "Beams by door 83",
                        pick(c, RushFloors1223.layout(quiz, "Atlas", Set.of(37), Set.of("Blood", 55)), "Red Green"));
                c.eq("the Blood door not on the map yet, the Fairy room behind the next door" + as, "Tomioka by door 23",
                        pick(c, RushFloors1223.layout(dragon, "Perch", Set.of(3, 27, 13), Set.of("Blood", 69)),
                                "Lots Of Floors", "Catwalk", "Banners", "Perch"));
                List<String> none = names(RushFloors1223.layout(quiz, "Red Green", Set.of(37),
                        Set.of("Blood", 55, 83, 61, 37, 25, 33)), "BLOOD_RUSH_SPLIT");
                c.check("no door on the map yet: other rooms, not the yellow one" + as, none.contains("Atlas")
                        && !none.contains("King Midas"), none.toString());
                List<String> full = names(RushFloors1223.layout(quiz, "Red Green", Set.of(37), Set.of()), "ANY_MOB_ROOM");
                c.check("a whole clear still takes the yellow room" + as, full.contains("King Midas"), full.toString());
            }
        }
    }

    /** What the split does next with {@code cleared} done: "room", "room by door N" or "nothing". */
    private static String pick(LogicCase c, Object layout, String... cleared) {
        List<?> cands = (List<?>) Mod.staticCall(T, "candidates", layout, Mod.enumValue(C + "$Mode", "BLOOD_RUSH_SPLIT"),
                new HashSet<>(Arrays.asList(cleared)));
        Object choice = cands.isEmpty() ? null : Mod.staticCall(T, "choose", layout, cands);
        if (choice == null) {
            return "nothing";
        }
        int door = (Integer) Mod.call(choice, "door");
        String out = Mod.call(layout, "name", Mod.call(choice, "room")) + (door < 0 ? "" : " by door " + door);
        c.note("after " + Arrays.asList(cleared) + ": " + out + " of " + cands.stream().map(r -> Mod.call(layout, "name", r)).toList());
        return out;
    }

    private static List<String> names(Object layout, String mode) {
        List<?> cands = (List<?>) Mod.staticCall(T, "candidates", layout, Mod.enumValue(C + "$Mode", mode), new HashSet<String>());
        return cands.stream().map(r -> (String) Mod.call(layout, "name", r)).toList();
    }

    static void first(LogicCase c) throws Exception {
        if (Arrays.stream(Mod.cls("autosecret.AutoSecretFeature").getDeclaredMethods()).noneMatch(m -> m.getName().equals("rushFirst"))) {
            c.check("one test holds everything else for the rush (AutoSecretFeature.rushFirst)", false,
                    "missing: Auto Clear's own Quiz trip, come-backs and gap rooms run in the middle of it");
            return;
        }
        Object shut = RushFloors1223.layout(RushFloors1223.QUIZ, "Red Green", Set.of(37), Set.of());
        Object open = RushFloors1223.layout(RushFloors1223.QUIZ, "Cages", Set.of(37, 83, 61, 25, 33, 55), Set.of());
        Object unseen = RushFloors1223.layout(RushFloors1223.QUIZ, "Red Green", Set.of(37), Set.of("Blood", 55));
        c.eq("nothing runs: not held", false, rushFirst(shut));
        boolean running = (Boolean) Mod.field(F, "running");
        boolean doorOnly = (Boolean) Mod.field(F, "doorOnly");
        Object single = Mod.field(F, "singleRoom");
        try (AutoCloseable mode = Mod.with(C, "Mode", Mod.enumValue(C + "$Mode", "BLOOD_RUSH_SPLIT"))) {
            Mod.setField(F, "running", true);
            Mod.setField(F, "doorOnly", false);
            Mod.setField(F, "singleRoom", null);
            c.eq("a split run, the Blood door shut", true, rushFirst(shut));
            c.eq("a split run, the Blood door not seen yet", true, rushFirst(unseen));
            c.eq("a split run, the Blood door open", false, rushFirst(open));
            Mod.setField(F, "singleRoom", "Atlas");
            c.eq("one room's clear", false, rushFirst(shut));
            Mod.setField(F, "singleRoom", null);
            Mod.set(C, "setMode", Mod.enumValue(C + "$Mode", "ANY_MOB_ROOM"));
            c.eq("a whole clear", false, rushFirst(shut));
            Mod.setField(F, "doorOnly", true);
            c.eq("a door run, the Blood door shut", true, rushFirst(shut));
            c.eq("a door run, the Blood door open", false, rushFirst(open));
        } finally {
            Mod.setField(F, "running", running);
            Mod.setField(F, "doorOnly", doorOnly);
            Mod.setField(F, "singleRoom", single);
        }
    }

    private static Object rushFirst(Object layout) {
        return Mod.staticCall("autosecret.AutoSecretFeature", "rushFirst", layout);
    }
}
