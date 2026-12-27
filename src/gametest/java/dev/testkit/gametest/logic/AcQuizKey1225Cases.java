package dev.testkit.gametest.logic;

import dev.testkit.gametest.RushFloors1223;
import dev.testkit.gametest.mod.Mod;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * killer560 2026-12-25 ("I have do quiz on, but it didn't go out of its way to open quiz"), on his floor read back from his
 * log. 1225-logic-quizkey-room: which room is cleared for a shut wither door's key (KeyRooms.roomFor), and which door of the
 * way to a room is the one that wants a key (Autopilot.witherDoorToward).
 */
final class AcQuizKey1225Cases {
    private static final RushFloors1223.Floor FLOOR = RushFloors1223.QUIZ_KEYS;

    private AcQuizKey1225Cases() {
    }

    static void room(LogicCase c) throws Exception {
        if (Arrays.stream(Mod.cls("autoclear.KeyRooms").getDeclaredMethods()).noneMatch(m -> m.getName().equals("roomFor"))) {
            c.check("a room is named for a shut door's key (KeyRooms.roomFor)", false,
                    "missing: Quiz First waits for a key that nothing goes to get");
            return;
        }
        Object start = RushFloors1223.layout(FLOOR, "Entrance", Set.of(), Set.of());
        Object second = RushFloors1223.layout(FLOOR, "Overgrown", Set.of(29), Set.of());
        Object fairy = RushFloors1223.layout(FLOOR, "Fairy", Set.of(29, 27, 37, 47), Set.of());
        Object last = RushFloors1223.layout(FLOOR, "Raccoon", Set.of(29, 27, 37, 47, 45), Set.of());
        c.eq("door 29: the room in front of it", "Well", roomFor(start, 29));
        c.eq("door 27, door 29 open: the room in front of it", "Overgrown", roomFor(second, 27));
        c.eq("door 45, in front of it the Fairy room, which drops none: the room before", "Basement", roomFor(fairy, 45));
        c.eq("door 29, Well given up: none", "none", roomFor(start, 29, "Well"));
        c.eq("door 29, Well not on the map yet: none", "none",
                roomFor(RushFloors1223.layout(FLOOR, "Entrance", Set.of(), Set.of("Well")), 29));
        c.eq("the way to the Quiz from the Entrance", 29, doorTo(start, "Quiz"));
        c.eq("the way to the Quiz with door 29 open", 27, doorTo(second, "Quiz"));
        c.eq("the way to the Quiz with both open", -1,
                doorTo(RushFloors1223.layout(FLOOR, "Overgrown", Set.of(29, 27), Set.of()), "Quiz"));
        c.eq("behind the Blood door: no wither door to open", -1, doorTo(last, "Blood"));
        c.eq("the Quiz's own door not on the map yet", -1,
                doorTo(RushFloors1223.layout(FLOOR, "Entrance", Set.of(), Set.of(3)), "Quiz"));
    }

    private static String roomFor(Object layout, int door, String... givenUp) {
        Predicate<String> out = List.of(givenUp)::contains;
        int room = (Integer) Mod.staticCall("autoclear.KeyRooms", "roomFor", layout, door, out);
        return room < 0 ? "none" : (String) Mod.call(layout, "name", room);
    }

    private static Object doorTo(Object layout, String to) {
        int room = 0;
        while (!to.equals(Mod.call(layout, "name", room))) {
            room++;
        }
        return Mod.staticCall("autosecret.Autopilot", "witherDoorToward", layout, room);
    }
}
