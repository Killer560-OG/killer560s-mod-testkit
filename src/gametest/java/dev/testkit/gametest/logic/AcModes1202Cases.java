package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * acmodes-1202 (killer560's floors of 2026-12-02), pure, both jars: Blood First is gone (Blood Rush is the one rush
 * switch), a trap in Secret Then Clear is a clear, Save Room Before Blood holds that room's secrets back while another
 * room has work left, and Leave Rooms Early's Tic Tac Toe starts the board while rooms near it are left.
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
        Object pirate = Mod.staticCall(A, "holdBackPreBlood", out, new ArrayList<Object>(), "Pirate");
        c.check("Pirate is held back while Mossy's secrets are left", out.size() == 1
                && "Mossy".equals(Mod.call(out.get(0), "room")), String.valueOf(out.size()));
        // ap-order-1223: the last room of the plan, not of the floor; the run went to a far room for the secrets Pirate holds.
        Object[] saved = {Mod.staticField(A, "heldBack"), Mod.staticField(A, "skipPlan"), Mod.staticField(A, "laterWork")};
        try {
            Mod.setField(A, "heldBack", pirate);
            Mod.setField(A, "laterWork", List.of());
            Mod.setField(A, "skipPlan", java.util.Set.of("Pirate", "Mossy"));
            c.eq("rooms with Mossy in the plan", 1, ((List<?>) Mod.staticCall(A, "withLastRoom", out)).size());
            Mod.setField(A, "skipPlan", java.util.Set.of("Pirate"));
            List<?> last = (List<?>) Mod.staticCall(A, "withLastRoom", out);
            c.check("Pirate comes in when it is the plan's last room", last.size() == 2 && "Pirate".equals(Mod.call(last.get(1), "room")), last.toString());
            Mod.setField(A, "laterWork", List.of(cand("SECRET", "Gravel", 3.9, 5)));
            Mod.setField(A, "skipPlan", java.util.Set.of("Pirate", "Gravel"));
            c.eq("rooms with one of the plan behind a shut door", 1, ((List<?>) Mod.staticCall(A, "withLastRoom", out)).size());
        } finally {
            Mod.setField(A, "heldBack", saved[0]);
            Mod.setField(A, "skipPlan", saved[1]);
            Mod.setField(A, "laterWork", saved[2]);
        }
        List<Object> only = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5)));
        Mod.staticCall(A, "holdBackPreBlood", only, new ArrayList<Object>(), "Pirate");
        c.check("with nothing else left Pirate is the last visit", only.size() == 1, String.valueOf(only.size()));
        List<Object> late = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5)));
        Mod.staticCall(A, "holdBackPreBlood", late, new ArrayList<Object>(List.of(cand("SECRET", "Gravel", 3.9, 5))), "Pirate");
        c.check("a secret behind a shut door still goes before it", late.isEmpty(), String.valueOf(late.size()));
    }

    /** A clear, a puzzle or a room to explore goes before it as a secret does; its own clear and a dropped key do not hold it. */
    static void saveRoom(LogicCase c) throws Exception {
        for (String kind : new String[]{"CLEAR", "PUZZLE", "EXPLORE"}) {
            List<Object> out = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5), cand(kind, "Rails", 5, 5)));
            Object held = Mod.staticCall(A, "holdBackPreBlood", out, new ArrayList<Object>(), "Pirate");
            c.check("Pirate's secrets wait for the " + kind + " in Rails", held != null && out.size() == 1
                    && "Rails".equals(Mod.call(out.get(0), "room")), out.toString());
        }
        List<Object> own = new ArrayList<>(List.of(cand("SECRET", "Pirate", 3.9, 5), cand("CLEAR", "Pirate", 5, 5),
                cand("KEY", "Rails", 5, 5)));
        Object held = Mod.staticCall(A, "holdBackPreBlood", own, new ArrayList<Object>(), "Pirate");
        c.check("its own clear and a key on the floor do not hold it", held == null && own.size() == 3, own.toString());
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

    // stcback-1202: Secret Then Clear starts no clear but an insta clear before every needed secret is in.
    static void stcNeeded(LogicCase c) throws Exception {
        Object stc = Mod.enumValue(CFG + "$Mode", "SECRET_THEN_CLEAR");
        Object clearThen = Mod.enumValue(CFG + "$Mode", "CLEAR_THEN_SECRET");
        List<Object> open = List.of(cand("SECRET", "Mossy", 3.9, 5));
        List<Object> none = List.of(cand("CLEAR", "Rails", 3.9, 5));
        c.check("a secret left holds the clears", Boolean.TRUE.equals(Mod.staticCall(A, "secretsLeft", false, stc, open, none)), "");
        c.check("a secret behind a door still holds them", Boolean.TRUE.equals(Mod.staticCall(A, "secretsLeft", false, stc, none, open)), "");
        c.check("no secret left: the clears phase", Boolean.FALSE.equals(Mod.staticCall(A, "secretsLeft", false, stc, none, none)), "");
        c.check("Clear Then Secret is unchanged", Boolean.FALSE.equals(Mod.staticCall(A, "secretsLeft", false, clearThen, open, none)), "");
        c.check("Party is unchanged", Boolean.FALSE.equals(Mod.staticCall(A, "secretsLeft", true, stc, open, none)), "");
    }

    static void stcMissedInsta(LogicCase c) throws Exception {
        Object slime = cand("CLEAR", "Slime", 3.9, 5);
        Object other = cand("SECRET", "Lava Ravine", 3.9, 5);
        List<Object> all = List.of(slime, other);
        Object choice = Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class,
                List.class).newInstance(other, "test", all, all);
        Object before = Mod.field(A, "stcSecretsLeft");
        try {
            Mod.setField(A, "stcSecretsLeft", true);
            Mod.setField(A, "instaRouted", "Slime");
            Object held = Mod.staticCall(A, "unflipped", choice, all);
            c.check("a missed insta clear is left for the clears phase", held == choice, String.valueOf(Mod.call(Mod.call(held, "pick"), "room")));
            Mod.setField(A, "stcSecretsLeft", false);
            Mod.setField(A, "instaRouted", "Slime");
            Object now = Mod.staticCall(A, "unflipped", choice, all);
            c.check("in the clears phase it is cleared at once", "Slime".equals(Mod.call(Mod.call(now, "pick"), "room")), "");
        } finally {
            Mod.setField(A, "stcSecretsLeft", before);
            Mod.setField(A, "instaRouted", null);
        }
    }

    static void stcComeBack(LogicCase c) {
        Object before = Mod.field(A, "stcSecretsLeft");
        try {
            Mod.setField(A, "stcSecretsLeft", true);
            c.check("Auto Clear's and the Autopilot's come-back read the hold",
                    Boolean.TRUE.equals(Mod.staticCall("autosecret.AutoSecretFeature", "stcSecretsLeft")), "");
            Mod.setField(A, "stcSecretsLeft", false);
            c.check("the hold ends with the secrets", Boolean.FALSE.equals(Mod.staticCall("autosecret.AutoSecretFeature", "stcSecretsLeft")), "");
        } finally {
            Mod.setField(A, "stcSecretsLeft", before);
        }
    }
}
