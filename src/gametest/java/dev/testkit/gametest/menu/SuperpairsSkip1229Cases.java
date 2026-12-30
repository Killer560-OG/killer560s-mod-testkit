package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.world.inventory.ContainerInput;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.menu.ExperimentCases.*;

/** 1223-menu-exp-superpairs-skip-value: Explore Before Claiming's coin limit. */
final class SuperpairsSkip1229Cases {

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-exp-superpairs-skip-value", SuperpairsSkip1229Cases::skipValue);
    }

    /**
     * Explore Before Claiming's coin limit, on Sharpness V, Power VI, Sharpness V, Growth V, Power VI, Growth V priced at
     * 300k, 900k and 2M: only a pair worth more than the limit is taken as soon as it is known. So the first claim is
     * Sharpness V at a limit of 0, Power VI at 500k and Growth V at 1M, and the held pairs still come at the end.
     */
    static void skipValue(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        String g5 = "Growth V";
        java.util.Map<String, Long> worth = java.util.Map.of("ENCHANTMENT_SHARPNESS_5", 300_000L, "ENCHANTMENT_POWER_6", 900_000L,
                "ENCHANTMENT_GROWTH_5", 2_000_000L);
        Object prices = c.onClient(mc -> Mod.field("rngmeter.RngMeterEngine", "PRICES"));
        c.ctx().runOnClient(mc -> worth.forEach((id, v) -> Mod.call(prices, "putBazaarPriceForTest", id, v, v)));
        try {
            String read = c.onClient(mc -> List.of(S5, P6, g5).stream()
                    .map(n -> String.valueOf(Mod.staticCall("experiments.ExperimentsProfitTracker", "unitPriceOf", n))).toList().toString());
            c.check(read.equals("[300000.0, 900000.0, 2000000.0]"), "premise: the three books are priced " + read);
            double[] limits = {0, 500_000, 1_000_000};
            List<String> first = List.of(S5, P6, g5);
            for (int i = 0; i < limits.length; i++) {
                try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
                    cfg.set(CONFIG, "SuperpairsSkipValueCoins", limits[i]);
                    // Power VI's pair is known before Growth V shows, with no turned card left to spend on it.
                    Played p = play(c, board(book(S5), book(P6), book(S5), book(P6), book(g5), book(g5)), 30, false, false, false,
                            null, true, null);
                    c.note("limit " + (long) limits[i] + ": " + p.line());
                    c.check(p.claims().size() == 3 && p.names().get(0).equals(first.get(i)), "limit " + (long) limits[i]
                            + ": want " + first.get(i) + " first and all three pairs - got " + p.line());
                }
            }
        } finally {
            c.ctx().runOnClient(mc -> worth.keySet().forEach(id -> Mod.call(prices, "removeBazaarPriceForTest", id)));
        }
    }
}
