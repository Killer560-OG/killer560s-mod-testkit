package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;

/**
 * 1230-logic-ap-cryptprice (mod realprice-1230): a tomb's work is priced as his clears measured it (under 1 s), so where one
 * point is still needed a crypt trip is taken over a secret route that costs more. Pure planner.
 */
final class CryptPrice1230Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private CryptPrice1230Cases() {
    }

    private static Object cand(String kind, String room, double seconds, int crypts) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, 1.0, seconds, false, -1, false, crypts);
    }

    static void cryptprice(LogicCase c) throws Exception {
        double tomb = ((Number) Mod.staticField("autosecret.Autopilot", "CRYPT_SECONDS")).doubleValue();
        Map<String, Double> at = Map.of("A", 4.0, "B", 4.0);
        Object tr = java.lang.reflect.Proxy.newProxyInstance(CryptPrice1230Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> args[0].equals(args[1]) ? 0.0 : 3.0;
                    default -> null;
                });
        // One point short: route A takes 4 s of trip and 2 s of work, the tomb in B the same trip and its own work.
        List<Object> cands = List.of(cand("SECRET", "A", 6.0, 0), cand("CRYPT", "B", 4.0 + tomb, 1));
        Object ch = Mod.staticCall(P, "chooseFastest", false, cands, tr, 1.0, false, 50_000_000L,
                Mod.staticField(P + "$Shape", "NONE"), Map.of(), List.of(), 1);
        String pick = ch == null ? "none" : String.valueOf(Mod.call(Mod.call(ch, "pick"), "room"));
        c.check("one point short: the 1 s tomb in B is taken over the 2 s route in A", "B".equals(pick),
                "picked " + pick + " with a tomb priced " + tomb + " s");
    }
}
