package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

/** 1230-logic-cmdtypo-floor: a floor command no floor has goes to the floor meant; anything two floors could mean stays. */
final class FloorFix1230Cases {

    private FloorFix1230Cases() {
    }

    @SuppressWarnings("unchecked")
    static void floors(LogicCase c) throws Exception {
        Class<?> fixer = Mod.cls("autocorrect.CommandFixer");
        Method fix = fixer.getMethod("fix", String.class, Set.class);
        Set<String> known = new LinkedHashSet<>((Set<String>) fixer.getMethod("baseCommands").invoke(null));
        for (int i = 0; i <= 7; i++) {
            known.add("f" + i);
            if (i > 0) {
                known.add("m" + i);
            }
        }
        String[][] lines = {
                {"f8", "f7"}, {"f9", "f7"}, {"m8", "m7"}, {"m9", "m7"}, {"F8", "f7"}, {"//m9", "m7"}, {"M8 x y", "m7 x y"},
                {"f77", "f7"}, {"m77", "m7"}, {"f88", "f7"}, {"m33", "m3"}, {"f777", "f7"}, {"f78", "f7"}, {"m87", "m7"},
                {"f7", "f7"}, {"m1", "m1"}, {"f0", "f0"}, {"m0", "m0"}, {"m00", "m00"}, {"f67", "f67"}, {"f10", "f10"},
                {"f80", "f80"}, {"f89", "f89"}, {"msg f8 m9", "msg f8 m9"}, {"pc /m8", "pc /m8"}};
        for (String[] l : lines) {
            String got = (String) fix.invoke(null, l[0], known);
            c.check("/" + l[0] + " goes out as /" + l[1], got.equals(l[1]), "got /" + got);
        }
        Set<String> theirs = new LinkedHashSet<>(known);
        theirs.add("f8");
        c.check("a real /f8 of the server or another mod is left alone", "f8".equals(fix.invoke(null, "f8", theirs)), "kept");
        Set<String> off = new LinkedHashSet<>(known);
        off.remove("f7");
        off.remove("m7");
        for (String typed : new String[]{"f7", "f8", "f77", "m9"}) {
            String got = (String) fix.invoke(null, typed, off);
            c.check("/" + typed + " stays as typed with the floor 7 shortcuts off", got.equals(typed), "got /" + got);
        }
    }
}
