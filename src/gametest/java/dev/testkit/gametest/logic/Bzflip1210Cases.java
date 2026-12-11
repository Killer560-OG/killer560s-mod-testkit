package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mod branch economyfix-1210: the Bazaar Flipper's own scan (Autopilot off) sizes by Hypixel's stacking. A reforge stone
 * drawn as paper holds one per slot, so 36 is the most it may plan, never 36 x 64.
 */
final class Bzflip1210Cases {

    private Bzflip1210Cases() {
    }

    static final String REPO = "itembrowser.SkyblockItemRepository";

    static Object entry(String id, String category) {
        try {
            Class<?> cls = Mod.cls("itembrowser.SkyblockItemEntry");
            RecordComponent[] rc = cls.getRecordComponents();
            Class<?>[] types = new Class<?>[rc.length];
            Object[] args = new Object[rc.length];
            for (int i = 0; i < rc.length; i++) {
                types[i] = rc[i].getType();
                args[i] = switch (rc[i].getName()) {
                    case "id", "name" -> id;
                    case "material" -> "PAPER";
                    case "category" -> category;
                    case "npcSellPrice" -> 2_000.0;
                    default -> types[i] == int.class ? (Object) 0 : List.class.isAssignableFrom(types[i]) ? List.of() : null;
                };
            }
            var make = cls.getDeclaredConstructor(types);
            make.setAccessible(true);
            return make.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void run(LogicCase c) {
        Object oldItems = Mod.field(REPO, "items");
        Object tried = Mod.field(REPO, "triedCache");
        Object fetchedAt = Mod.field(REPO, "lastFetchAtMs");
        try {
            Mod.setField(REPO, "triedCache", true);
            Mod.setField(REPO, "lastFetchAtMs", System.currentTimeMillis());
            List<Object> items = new ArrayList<>();
            items.add(entry("TESTKIT_STONE", "REFORGE_STONE"));
            items.add(entry("TESTKIT_PAPER", null));
            Mod.staticCall(REPO, "setItems", items);
            Object mode = Mod.enumValue("bazaarflip.BazaarFlipConfig$RankingMode", "PERCENTAGE_MARGIN");
            Object scan = Mod.staticCall("bazaarflip.BazaarFlipScanner", "cost",
                    Map.of("TESTKIT_STONE", DomainCases.book(1_000, 5_000), "TESTKIT_PAPER", DomainCases.book(1_000, 5_000)),
                    1e12, mode, 1e12);
            int found = 0;
            for (Object cand : (List<?>) Mod.call(scan, "ranked")) {
                boolean stone = "TESTKIT_STONE".equals(Mod.call(cand, "productId"));
                found++;
                c.eq(stone ? "unstackable: one per slot" : "control, paper: stack size", stone ? 1 : 64,
                        Mod.call(cand, "stackSize"));
                c.eq(stone ? "unstackable: units planned" : "control, paper: units planned", stone ? 36 : 36 * 64,
                        Mod.call(cand, "units"));
            }
            c.eq("both products costed", 2, found);
        } finally {
            Mod.staticCall(REPO, "setItems", oldItems);
            Mod.setField(REPO, "triedCache", tried);
            Mod.setField(REPO, "lastFetchAtMs", fetchedAt);
        }
    }
}
