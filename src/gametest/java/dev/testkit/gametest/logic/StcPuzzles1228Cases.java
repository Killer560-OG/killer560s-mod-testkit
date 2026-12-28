package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** stc-puzzles-1228, pure: Secret Then Clear's order with Puzzles With Secrets off and on, and the switch itself. */
final class StcPuzzles1228Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String CFG = "autosecret.AutoSecretConfig";

    private StcPuzzles1228Cases() {
    }

    private static Object cand(String kind, String room, boolean mate, boolean goBack) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class, boolean.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, 5.0, 3.0, mate, -1, goBack);
    }

    private static List<String> rooms(List<Object> in, boolean puzzles) throws Exception {
        Map<String, Double> at = Map.of("Secrets", 30.0, "Board", 40.0, "Rails", 2.0);
        Object travel = java.lang.reflect.Proxy.newProxyInstance(StcPuzzles1228Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
        Object shape = Mod.cls(P + "$Shape").getField("NONE").get(null);
        Object choice = Mod.staticCall(P, "chooseOrdered", false, in, travel, false, 50_000_000L, shape, puzzles);
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add((String) Mod.call(k, "room"));
        }
        java.util.Collections.sort(out);
        return out;
    }

    static void order(LogicCase c) throws Exception {
        Object secret = cand("SECRET", "Secrets", false, false);
        Object puzzle = cand("PUZZLE", "Board", false, false);
        Object clear = cand("CLEAR", "Rails", false, false);
        List<Object> all = List.of(secret, puzzle, clear);
        c.eq("off: the secrets alone come first", List.of("Secrets"), rooms(all, false));
        c.eq("off: the puzzle goes with the clears", List.of("Board", "Rails"), rooms(List.of(puzzle, clear), false));
        c.eq("on: secrets and puzzle first, no clear", List.of("Board", "Secrets"), rooms(all, true));
        c.eq("on: the puzzle before the clears", List.of("Board"), rooms(List.of(puzzle, clear), true));
        c.eq("on: a puzzle no longer listed (tried or failed) holds nothing", List.of("Rails"), rooms(List.of(clear), true));
        c.eq("on: a teammate's puzzle holds nothing", List.of("Rails"),
                rooms(List.of(cand("PUZZLE", "Board", true, false), clear), true));
        c.eq("on: only Water Board's chest left: the clears fill its wait", List.of("Board", "Rails"),
                rooms(List.of(cand("PUZZLE", "Board", false, true), clear), true));
        c.eq("on: a go-back stays behind a fresh route only, a puzzle does not drop it", List.of("Board", "Secrets"),
                rooms(List.of(cand("SECRET", "Secrets", false, true), puzzle, clear), true));
    }

    static void config(LogicCase c) {
        Object cfg = Mod.cfg(CFG);
        Object mode = Mod.get(CFG, "getMode");
        Object doPuzzles = Mod.get(CFG, "isDoPuzzles");
        Object with = Mod.get(CFG, "isPuzzlesWithSecrets");
        try {
            Object stc = Mod.enumValue(CFG + "$Mode", "SECRET_THEN_CLEAR");
            Mod.set(CFG, "setMode", stc);
            Mod.set(CFG, "setDoPuzzles", true);
            Mod.set(CFG, "setPuzzlesWithSecrets", false);
            c.check("off counts nowhere", Boolean.FALSE.equals(Mod.call(cfg, "puzzlesGoWithSecrets")), "");
            Mod.set(CFG, "setPuzzlesWithSecrets", true);
            c.check("on counts in Secret Then Clear", Boolean.TRUE.equals(Mod.call(cfg, "puzzlesGoWithSecrets")), "");
            for (String other : new String[]{"SOLO_300", "CLEAR_THEN_SECRET", "PARTY_SECRETS"}) {
                Mod.set(CFG, "setMode", Mod.enumValue(CFG + "$Mode", other));
                c.check("not in " + other, Boolean.FALSE.equals(Mod.call(cfg, "puzzlesGoWithSecrets")), "");
            }
            Mod.set(CFG, "setMode", stc);
            Mod.set(CFG, "setDoPuzzles", false);
            c.check("not with Do Puzzles off", Boolean.FALSE.equals(Mod.call(cfg, "puzzlesGoWithSecrets")), "");
            Mod.call(cfg, "save");
            Mod.set(CFG, "setPuzzlesWithSecrets", false);
            Mod.staticCall(CFG, "load");
            c.check("the switch survives a reload", Boolean.TRUE.equals(Mod.get(CFG, "isPuzzlesWithSecrets")), "");
        } finally {
            Mod.set(CFG, "setMode", mode);
            Mod.set(CFG, "setDoPuzzles", doPuzzles);
            Mod.set(CFG, "setPuzzlesWithSecrets", with);
            Mod.call(Mod.cfg(CFG), "save");
        }
    }
}
