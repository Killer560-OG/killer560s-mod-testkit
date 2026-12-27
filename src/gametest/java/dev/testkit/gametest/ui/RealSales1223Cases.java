package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Value From: Real Sales (mod lowvalue-real-1223). ALPHA has a lowest BIN of 10M; the upgraded one also carries a
 * recombobulator (10M), 10 hot potato books (0.5M), 5 fuming ones (7M) and Sharpness VII (30M): Item Value 57.5M.
 * <ul>
 * <li>1223-ui-lowball-realsales: a plain item is worth the same on both; the upgraded one its base plus each upgrade at the
 *     mod's own share, under Item Value; the tooltip and /lowball offers follow while Est. Item Value stays; a saved choice
 *     survives a reload.</li>
 * <li>1223-ui-tradetotal-lowballrate: Deal Rating counts Bob's upgraded ALPHA by Est. Item Value until Rate By Lowball Value
 *     is on, then by Value From, also when that changes with the trade open; the totals never move; the row needs Deal
 *     Rating.</li>
 * </ul>
 */
final class RealSales1223Cases {

    private static final String CFG = "lowball.LowballConfig";
    private static final String CALC = "lowball.LowballCalc";
    private static final String TT_CFG = "chestvalue.TradeTotalConfig";
    private static final String TIP = "pricetooltip.PriceTooltipConfig";
    private static final String PRICES = "pricetooltip.PriceData";
    private static final String GATE = "util.SkyblockGate";
    private static final double BASE = 10_000_000, RECOMB = 10_000_000, HOT = 50_000, FUMING = 1_400_000, SHARPNESS = 30_000_000;
    private static final double ITEM_VALUE = BASE + RECOMB + 10 * HOT + 5 * FUMING + SHARPNESS;

    private RealSales1223Cases() {
    }

    private static void prices() {
        Mod.staticCall(PRICES, "markStartedForTest");
        Mod.staticCall(PRICES, "clearForTest");
        R.setStatic(Mod.cls(PRICES), "lowestBin", Map.of("ALPHA", BASE, "RECOMBOBULATOR_3000", RECOMB, "HOT_POTATO_BOOK", HOT,
                "FUMING_POTATO_BOOK", FUMING, "ENCHANTMENT_SHARPNESS_7", SHARPNESS));
    }

    private static ItemStack upgraded() {
        ItemStack s = Lowball1216Cases.item("ALPHA", "Alpha", 1);
        CompoundTag tag = s.get(DataComponents.CUSTOM_DATA).copyTag();
        tag.putInt("rarity_upgrades", 1);
        tag.putInt("hot_potato_count", 15);
        CompoundTag ench = new CompoundTag();
        ench.putInt("sharpness", 7);
        tag.put("enchantments", ench);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    private static Object basis(String name) {
        return Mod.enumValue(CFG + "$Basis", name);
    }

    private static double market(UiCase c, ItemStack s, String basis) {
        CompoundTag tag = s.get(DataComponents.CUSTOM_DATA).copyTag();
        return (Double) c.onClient(mc -> Mod.staticCall(CALC, "market", tag, "ALPHA", basis(basis)));
    }

    /** The upgraded item by hand, from the shares the mod ships. */
    @SuppressWarnings("unchecked")
    private static double byShares() {
        Map<String, Double> share = (Map<String, Double>) Mod.staticField("lowball.RealSales", "SHARES");
        return BASE + RECOMB * share.get("Recombobulator") + 10 * HOT * share.get("Hot Potato Books")
                + 5 * FUMING * share.get("Fuming Potato Books") + SHARPNESS * share.get("Enchantments");
    }

    private static String line(List<String> lines, String part) {
        return lines.stream().filter(l -> l.contains(part)).findFirst().orElse("");
    }

    static void realSales(UiCase c) throws Exception {
        Object wasBasis = Mod.get(CFG, "getBasis");
        boolean wasGate = c.onClient(mc -> (Boolean) Mod.staticCall(GATE, "isEnabled"));
        int wasSlot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
        try (var tip = Mod.with(TIP, "Enabled", true); var est = Mod.with(TIP, "EstimatedValue", true);
             var calc = Mod.with(CFG, "Calculator", true); var tipLine = Mod.with(CFG, "TooltipLine", true)) {
            prices();
            c.onClient(mc -> Mod.staticCall(GATE, "setEnabled", false));
            ItemStack plain = Lowball1216Cases.item("ALPHA", "Alpha", 1), up = upgraded();
            c.check(market(c, plain, "REAL_SALES") == BASE && market(c, plain, "ITEM_VALUE") == BASE,
                    "a plain item is not worth its lowest BIN: " + market(c, plain, "REAL_SALES"));
            double item = market(c, up, "ITEM_VALUE"), real = market(c, up, "REAL_SALES"), want = byShares();
            c.note("upgraded: Item Value " + item + ", Real Sales " + real + ", base plus shares " + want);
            c.check(Math.abs(item - ITEM_VALUE) < 1, "premise: Item Value " + item + ", expected " + ITEM_VALUE);
            c.check(Math.abs(real - want) < 1 && real > BASE && real < item,
                    "Real Sales " + real + ", expected " + want + " (between the base and Item Value)");

            Mod.set(CFG, "setBasis", basis("ITEM_VALUE"));
            List<String> before = Arrays.asList(LowballSoulbound1223Cases.tooltip(c, up).split("\n"));
            Mod.set(CFG, "setBasis", basis("REAL_SALES"));
            List<String> after = Arrays.asList(LowballSoulbound1223Cases.tooltip(c, up).split("\n"));
            c.note("by Item Value: " + before + "  by Real Sales: " + after);
            c.check(!line(after, "Est. Item Value").isEmpty() && line(before, "Est. Item Value").equals(line(after, "Est. Item Value")),
                    "Est. Item Value moved with Value From");
            Object quote = Mod.staticCall(CALC, "quote", want, Mod.get(CFG, "getLowPercent"), Mod.get(CFG, "getHighPercent"), false);
            String low = (String) Mod.staticCall(CALC, "coins", Mod.call(quote, "low"));
            c.check(line(after, "Lowball ").contains(low) && !line(before, "Lowball ").contains(low),
                    "the Lowball line does not offer " + low + ": " + line(after, "Lowball "));
            InvBatchCases.survival(c);
            InvBatchCases.inventory(c, Map.of(0, up));
            List<String> said = LowballSoulbound1223Cases.command(c, 0);
            c.check(line(said, "market").contains("(Real Sales)"), "/lowball does not name Real Sales: " + said);
        } finally {
            Mod.staticCall(PRICES, "clearForTest");
            c.onClient(mc -> {
                Mod.staticCall(GATE, "setEnabled", wasGate);
                mc.player.getInventory().setSelectedSlot(wasSlot);
                return null;
            });
            InvBatchCases.inventory(c, Map.of());
        }
        try {
            for (String saved : List.of("LOWEST_BIN", "REAL_SALES", "ITEM_VALUE")) {
                reload(basis(saved));
                c.check(Mod.get(CFG, "getBasis") == basis(saved), saved + " did not survive a reload");
            }
        } finally {
            reload(wasBasis);
        }
    }

    private static void reload(Object basis) {
        Mod.set(CFG, "setBasis", basis);
        Mod.call(Mod.cfg(CFG), "save");
        Mod.staticCall(CFG, "load");
    }

    @SuppressWarnings("unchecked")
    private static List<String> panel(UiCase c) {
        return c.onClient(mc -> List.copyOf((List<String>) Mod.staticCall("chestvalue.TradeTotal", "linesForTest")));
    }

    @SuppressWarnings("unchecked")
    private static boolean row(UiCase c) throws Exception {
        Object tab = Mod.cls("gui.tab.TradeTotalTab").getConstructor().newInstance();
        return c.onClient(mc -> ((List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { })).stream()
                .anyMatch(w -> ModScreenDriver.label(w).startsWith("Rate By Lowball Value")));
    }

    /**
     * The relay's recent sales (a local stand-in): three sales like the upgraded ALPHA, sold 30M, 31M and 32M above their
     * upgrades, move its Real Sales base from the 10M lowest BIN to 31M without the caller ever waiting; a plain item asks
     * nothing, two sales change nothing, an old relay (404) is asked once, and /lowball and the Deal Rating take the answer.
     */
    static void recentSales(UiCase c) throws Exception {
        List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        int[] mode = {3}; // sales per answer, 0 = 404
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sales", ex -> {
            asked.add(ex.getRequestURI().getQuery());
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            double upgrades = byShares() - BASE;
            String sales = java.util.stream.IntStream.range(0, mode[0]).mapToObj(i -> "{\"p\":" + (long) (30_000_000 + i * 1_000_000 + upgrades)
                    + ",\"x\":{\"rarity_upgrades\":1,\"hot_potato_count\":15,\"enchantments\":{\"sharpness\":7}}}")
                    .collect(java.util.stream.Collectors.joining(","));
            byte[] body = ("{\"v\":1,\"sales\":[" + sales + "]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(mode[0] == 0 ? 404 : 200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        System.setProperty("killer560.net.sales-relay", "http://127.0.0.1:" + server.getAddress().getPort());
        boolean wasGate = c.onClient(mc -> (Boolean) Mod.staticCall(GATE, "isEnabled"));
        int wasSlot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
        try (var calc = Mod.with(CFG, "Calculator", true); var from = Mod.with(CFG, "Basis", basis("REAL_SALES"));
             var on = Mod.with(TT_CFG, "Enabled", true); var rating = Mod.with(TT_CFG, "DealRating", true);
             var by = Mod.with(TT_CFG, "LowballValue", true)) {
            prices();
            forgetSales();
            c.onClient(mc -> Mod.staticCall(GATE, "setEnabled", false));
            double today = byShares(), want = today - BASE + 31_000_000;
            c.check(market(c, Lowball1216Cases.item("ALPHA", "Alpha", 1), "REAL_SALES") == BASE, "a plain item moved");
            c.ticks(20);
            c.check(asked.isEmpty(), "a plain item asked for sales: " + asked);

            long t0 = System.currentTimeMillis();
            double first = market(c, upgraded(), "REAL_SALES");
            long took = System.currentTimeMillis() - t0;
            c.check(Math.abs(first - today) < 1 && took < 600, "the first ask waited or moved: " + first + " in " + took + " ms");
            c.ticks(40);
            double real = market(c, upgraded(), "REAL_SALES");
            c.note("first " + first + ", with sales " + real + ", asked " + asked);
            c.check(Math.abs(real - want) < 1, "Real Sales with three sales " + real + ", expected " + want);
            c.check(asked.equals(List.of("id=ALPHA&rec=1&lvl=0")), "asked " + asked);

            forgetSales();
            InvBatchCases.survival(c);
            InvBatchCases.inventory(c, Map.of(0, upgraded()));
            LowballSoulbound1223Cases.command(c, 0);
            c.ticks(30);
            List<String> said = LowballSoulbound1223Cases.said(c);
            String market = (String) Mod.staticCall(CALC, "coins", Math.round(want));
            c.check(line(said, "market").contains(market), "/lowball did not wait for the sales (" + market + "): " + said);

            forgetSales();
            Lowball1216Cases.open(c, "20,000,000", upgraded());
            c.ticks(30);
            List<String> panel = panel(c);
            c.note("trade: " + panel);
            c.check(line(panel, "You pay").contains(Math.round(2e9 / want) + "%"), "the Deal Rating did not take the sales: " + panel);
            Lowball1216Cases.close(c);

            mode[0] = 2;
            forgetSales();
            market(c, upgraded(), "REAL_SALES");
            c.ticks(40);
            c.check(Math.abs(market(c, upgraded(), "REAL_SALES") - today) < 1, "two sales moved the value");

            mode[0] = 0;
            forgetSales();
            asked.clear();
            market(c, upgraded(), "REAL_SALES");
            c.ticks(40);
            ItemStack other = upgraded();
            CompoundTag tag = other.get(DataComponents.CUSTOM_DATA).copyTag();
            tag.putInt("upgrade_level", 3);
            other.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            market(c, other, "REAL_SALES");
            c.ticks(20);
            c.check(Math.abs(market(c, upgraded(), "REAL_SALES") - today) < 1, "a 404 moved the value");
            c.check(asked.size() == 1, "an old relay was asked again: " + asked);
        } finally {
            System.clearProperty("killer560.net.sales-relay");
            server.stop(0);
            forgetSales();
            Lowball1216Cases.close(c);
            Mod.staticCall(PRICES, "clearForTest");
            c.onClient(mc -> {
                Mod.staticCall(GATE, "setEnabled", wasGate);
                mc.player.getInventory().setSelectedSlot(wasSlot);
                return null;
            });
            InvBatchCases.inventory(c, Map.of());
        }
    }

    /** Nothing held over from another case; absent in a mod without the recent sales, which then fails on the value. */
    private static void forgetSales() {
        try {
            Mod.staticCall("lowball.RecentSales", "clearForTest");
        } catch (Throwable absent) {
            // the older mod
        }
    }

    static void dealRating(UiCase c) throws Exception {
        try (var on = Mod.with(TT_CFG, "Enabled", true); var rating = Mod.with(TT_CFG, "DealRating", false);
             var by = Mod.with(TT_CFG, "LowballValue", false); var from = Mod.with(CFG, "Basis", basis("REAL_SALES"))) {
            prices();
            c.check(!row(c), "Rate By Lowball Value is on the tab with Deal Rating off");
            Mod.set(TT_CFG, "setDealRating", true);
            c.check(row(c), "no Rate By Lowball Value row with Deal Rating on");

            Lowball1216Cases.open(c, "20,000,000", upgraded());
            List<String> off = panel(c);
            c.note("off: " + off);
            c.check(line(off, "You pay").contains(Math.round(2e9 / ITEM_VALUE) + "%") && !line(off, "You pay").contains(" by "),
                    "Deal Rating with the switch off is not by Est. Item Value: " + off);
            Mod.set(TT_CFG, "setLowballValue", true);
            for (Object[] want : new Object[][]{{"REAL_SALES", "Real Sales", byShares()}, {"LOWEST_BIN", "Lowest BIN", BASE}}) {
                Mod.set(CFG, "setBasis", basis((String) want[0]));
                c.ticks(4);
                List<String> panel = panel(c);
                c.note(want[1] + ": " + panel);
                c.check(line(panel, "You pay").contains(Math.round(2e9 / (Double) want[2]) + "%")
                        && line(panel, "You pay").contains(" by " + want[1]), "Deal Rating is not by " + want[1] + ": " + panel);
                c.check(!line(off, "You get").isEmpty() && line(panel, "You get").equals(line(off, "You get")),
                        "the total moved: " + panel);
            }
        } finally {
            Lowball1216Cases.close(c);
            Mod.staticCall(PRICES, "clearForTest");
        }
    }
}
