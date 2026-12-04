package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * acmodes-1202 (killer560's floors of 2026-12-02), pure, both jars: Blood First is gone (Blood Rush is the one rush
 * switch), a trap in Secret Then Clear is a clear, Secret Room Before Blood on Save For Last is held back while another
 * secret is left, and Tic Tac Toe Gaps starts the board while rooms near it are left.
 */
final class AcModes1202Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String A = "autosecret.Autopilot";
    private static final String CFG = "autosecret.AutoSecretConfig";

    private AcModes1202Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    static void blood(LogicCase c) {
        Object cfg = Mod.cfg(CFG);
        Object saved = Mod.get(CFG, "getBloodRush");
        try {
            Mod.set(CFG, "setBloodRush", Mod.enumValue(CFG + "$BloodRush", "CLEAR"));
            c.check("Blood Rush Clear reads as the rush on", Boolean.TRUE.equals(Mod.call(cfg, "isBloodRushOn")), "");
            Mod.set(CFG, "setBloodRush", Mod.enumValue(CFG + "$BloodRush", "NONE"));
            c.check("Blood Rush None reads as off", Boolean.FALSE.equals(Mod.call(cfg, "isBloodRushOn")), "");
        } finally {
            Mod.set(CFG, "setBloodRush", saved);
        }
        boolean gone = true;
        for (java.lang.reflect.Method m : Mod.cls(CFG).getMethods()) {
            gone &= !m.getName().equals("isBloodFirst") && !m.getName().equals("setBloodFirst");
        }
        c.check("the Blood First switch is gone from the config", gone, "");
    }

    @SuppressWarnings("unchecked")
    static void trap(LogicCase c) throws Exception {
        Map<String, Object> modes = (Map<String, Object>) Mod.field(A, "trapModes");
        modes.put("Old Trap", Mod.enumValue("autotrap.AutoTrap$Mode", "CLEARED"));
        try {
            List<Object> in = List.of(cand("SECRET", "Old Trap", 3.9, 5), cand("SECRET", "Mossy", 3.9, 5));
            List<?> out = (List<?>) Mod.staticCall(A, "trapsAsClears", in);
            c.check("the trap reads as a clear", "CLEAR".equals(String.valueOf(Mod.call(out.get(0), "kind"))),
                    String.valueOf(Mod.call(out.get(0), "kind")));
            c.check("another room's secrets stay secrets", "SECRET".equals(String.valueOf(Mod.call(out.get(1), "kind"))), "");
        } finally {
            modes.remove("Old Trap");
        }
    }

    @SuppressWarnings("unchecked")
    static void saveForLast(LogicCase c) throws Exception {
        List<Object> out = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5), cand("SECRET", "Mossy", 3.9, 5)));
        Mod.staticCall(A, "holdBackPreBlood", out, new ArrayList<Object>(), "Pirate");
        c.check("Pirate is held back while Mossy's secrets are left", out.size() == 1
                && "Mossy".equals(Mod.call(out.get(0), "room")), String.valueOf(out.size()));
        List<Object> only = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5)));
        Mod.staticCall(A, "holdBackPreBlood", only, new ArrayList<Object>(), "Pirate");
        c.check("with nothing else left Pirate is the last visit", only.size() == 1, String.valueOf(only.size()));
        List<Object> late = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5)));
        Mod.staticCall(A, "holdBackPreBlood", late, new ArrayList<Object>(List.of(cand("SECRET", "Gravel", 3.9, 5))), "Pirate");
        c.check("a secret behind a shut door still goes before it", late.isEmpty(), String.valueOf(late.size()));
    }

    static void ttt(LogicCase c) throws Exception {
        // Rooms: 0 Dragon, 1 Higher Blaze, 2 Tic Tac Toe, all near each other; the board last is what the old plan did.
        List<String> keys = List.of("Dragon", "Blaze", "Tic Tac Toe");
        double[] from = {3, 4, 5};
        double[][] between = {{0, 1, 1}, {1, 0, 1}, {1, 1, 0}};
        Map<String, List<Object>> rooms = new java.util.LinkedHashMap<>();
        rooms.put("Dragon", List.of(cand("PUZZLE", "Dragon", 3.9, 6)));
        rooms.put("Blaze", List.of(cand("PUZZLE", "Blaze", 3.9, 6)));
        rooms.put("Tic Tac Toe", List.of(cand("PUZZLE", "Tic Tac Toe", 3.9, 11)));
        int[] got = (int[]) Mod.staticCall(P, "tttGapOrder", new int[]{0, 1, 2}, keys, from, between, rooms);
        c.note("order " + java.util.Arrays.toString(got));
        c.check("Tic Tac Toe is no longer last with two rooms beside it", got.length == 3 && got[2] != 2,
                java.util.Arrays.toString(got));
        // Nothing near: a far room is not worth a trip out and back.
        double[][] far = {{0, 30, 30}, {30, 0, 1}, {30, 1, 0}};
        int[] kept = (int[]) Mod.staticCall(P, "tttGapOrder", new int[]{0, 1, 2}, keys, from, far, rooms);
        c.check("a far room is left in place", kept[0] == 0, java.util.Arrays.toString(kept));
    }
}
