package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mod branch economyfix-1210: the Bazaar Flipper's own scan (Autopilot off) sizes by Hypixel's stacking. A reforge stone
 * drawn as paper holds one per slot, so 36 is the most it may plan, never 36 x 64. {@link #mostProfit} is mod
 * bzscan-saved-rank-1222: /bzscan lists the most coins per run first, whatever ranking an old settings file holds.
 */
final class Bzflip1210Cases {

    private Bzflip1210Cases() {
    }

    static final String REPO = "itembrowser.SkyblockItemRepository";
    private static final String CFG = "bazaarflip.BazaarFlipConfig";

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

    /** The flips /bzscan would list for these books, as the command asks for them: a jar before bzscan-saved-rank-1222
     *  also hands the scanner the saved ranking. */
    private static List<?> scan(Map<String, ?> books) {
        Object scan = Mod.has(CFG + "$RankingMode")
                ? Mod.staticCall("bazaarflip.BazaarFlipScanner", "cost", books, 1e12, Mod.get(CFG, "getRankingMode"), 1e12)
                : Mod.staticCall("bazaarflip.BazaarFlipScanner", "cost", books, 1e12, 1e12);
        return (List<?>) Mod.call(scan, "ranked");
    }

    static void mostProfit(LogicCase c) {
        Object oldItems = Mod.field(REPO, "items");
        Object tried = Mod.field(REPO, "triedCache");
        Object fetchedAt = Mod.field(REPO, "lastFetchAtMs");
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-bazaarflip.json");
        byte[] was = null;
        try {
            was = Files.exists(file) ? Files.readAllBytes(file) : null;
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"rankingMode\":\"PERCENTAGE_MARGIN\",\"speed\":4}", StandardCharsets.UTF_8);
            Mod.staticCall(CFG, "load");
            c.eq("control: the old settings file was read", 4, Mod.get(CFG, "getSpeed"));
            Mod.setField(REPO, "triedCache", true);
            Mod.setField(REPO, "lastFetchAtMs", System.currentTimeMillis());
            Mod.staticCall(REPO, "setItems", new ArrayList<>(List.of(entry("TESTKIT_SMALL", null), entry("TESTKIT_BIG", null))));
            // The NPC pays 2,000: SMALL makes 10,000 coins at 100%, BIG 200,000 at about 11%.
            List<String> order = new ArrayList<>();
            for (Object cand : scan(Map.of("TESTKIT_SMALL", DomainCases.book(1_000, 10), "TESTKIT_BIG", DomainCases.book(1_800, 1_000)))) {
                order.add(Mod.call(cand, "productId") + " " + Math.round(((Number) Mod.call(cand, "profit")).doubleValue()));
            }
            c.eq("most coins per run first, with a saved ranking by margin", "[TESTKIT_BIG 200000, TESTKIT_SMALL 10000]", order.toString());
            Mod.call(Mod.cfg(CFG), "save");
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            c.check("the saved ranking is gone after the next save", !saved.contains("rankingMode") && saved.contains("speed"), saved);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            Mod.staticCall(REPO, "setItems", oldItems);
            Mod.setField(REPO, "triedCache", tried);
            Mod.setField(REPO, "lastFetchAtMs", fetchedAt);
            try {
                if (was != null) {
                    Files.write(file, was);
                } else {
                    Files.deleteIfExists(file);
                }
            } catch (java.io.IOException e) {
                c.note("the settings file was not put back: " + e);
            }
            Mod.staticCall(CFG, "load");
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
            int found = 0;
            for (Object cand : scan(Map.of("TESTKIT_STONE", DomainCases.book(1_000, 5_000), "TESTKIT_PAPER", DomainCases.book(1_000, 5_000)))) {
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
