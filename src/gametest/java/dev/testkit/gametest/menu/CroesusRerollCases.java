package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;


import java.util.List;
import java.util.Map;

/**
 * 1092-1094 (mod branch clickguards-1025, dungeon-gaps-1025 item 5): Croesus extras. All legit - they drop his own click or
 * show a number. The server's own record of menu clicks ({@code menu.click}) is the proof a click did or did not go out.
 * <ul>
 *   <li>1092 Reroll Protection: a Bedrock Chest screen whose chest makes 6M (an 8M reward, 2M cost). A real mouse press on
 *   the Kismet "Reroll Chest" button (slot 50) with Protect Above at 5M never reaches the server and one chat line says
 *   why; the same press with Ctrl held does; with Protect Above at 10M a plain press does; with the setting off it does.
 *   A button saying "You already rerolled a chest!" is never blocked.</li>
 *   <li>1093 Kismet Count: three Kismet Feathers in his inventory are drawn as "3" on the reroll button; none, "0".</li>
 *   <li>1094 Croesus Chests HUD: Hypixel's tab line " Unclaimed chests: 57" shows as 57/60 on the HUD and, with Chest
 *   Warning At 55, warns once in chat; 50 shows and does not warn; 58 warns again.</li>
 * </ul>
 */
final class CroesusRerollCases {

    private CroesusRerollCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1092-menu-croesus-reroll-protect", CroesusRerollCases::protect);
        MenuSuite.test(s, "1093-menu-croesus-kismet-count", CroesusRerollCases::kismets);
        MenuSuite.test(s, "1094-menu-croesus-chests-hud", CroesusRerollCases::chestsHud);
        MenuSuite.test(s, "1124-menu-croesus-reroll-advice", CroesusRerollCases::advice);
        Croesus1210Cases.register(s);
    }

    static final String CFG = "croesus.CroesusConfig";
    static final String EXTRAS = "croesus.CroesusExtras";
    static final String TITLE = "Bedrock Chest";

    static JsonObject chestScreen(String rerollLastLine) {
        return FlipCroesusCases.menu(TITLE, 6, Map.of(
                13, FlipCroesusCases.item("minecraft:nether_star[minecraft:custom_data={id:\"TESTKIT_RELIC\"}]", "§aTestkit Relic"),
                31, FlipCroesusCases.item("minecraft:chest", "§aOpen Reward Chest", "§7Cost", "§62,000,000 Coins"),
                49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back"),
                50, FlipCroesusCases.item("minecraft:feather", "§aReroll Chest", "§7Rerolls the contents of this chest.", "",
                        rerollLastLine)),
                Map.of(50, new JsonObject(), 31, new JsonObject()));
    }

    static AutoCloseable prices(Session c) {
        c.ctx().runOnClient(mc -> Mod.call(Mod.field("rngmeter.RngMeterEngine", "PRICES"), "putBazaarPriceForTest",
                "TESTKIT_RELIC", 8_000_000L, 8_000_000L));
        return () -> c.ctx().runOnClient(mc -> Mod.call(Mod.field("rngmeter.RngMeterEngine", "PRICES"),
                "removeBazaarPriceForTest", "TESTKIT_RELIC"));
    }

    static void open(Session c, JsonObject screen) {
        MenuKit.reset(c);
        MenuKit.show(c, screen);
        MenuKit.awaitScreen(c, TITLE, 100);
        c.ctx().waitTicks(8);
    }

    /** A real mouse press on slot 50; returns how many clicks the server recorded on it. */
    static int press(Session c) {
        int before = FlipCroesusCases.clicksOn(c, TITLE).stream().filter(s -> s == 50).toList().size();
        CroesusUiCases.hover(c, 50);
        c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ctx().waitTicks(10);
        return (int) FlipCroesusCases.clicksOn(c, TITLE).stream().filter(s -> s == 50).count() - before;
    }

    static int blocked(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(EXTRAS, "blockedRerolls"));
    }

    static long chat(long mark, String needle) {
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains(needle)).count();
    }

    static void protect(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable p = prices(c)) {
            cfg.set(CFG, "PriceMode", Mod.enumValue("croesus.CroesusConfig$PriceMode", "INSTA_SELL"))
                    .set(CFG, "RerollProtection", true).set(CFG, "RerollProtectAboveK", 5_000);
            open(c, chestScreen("§eClick to reroll this chest!"));
            long profit = c.onClient(mc -> {
                var s = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) dev.testkit.compat.McCompat.screen(mc);
                Object type = Mod.staticCall("croesus.DungeonChestValuer$ChestType", "fromName", TITLE);
                Object v = Mod.staticCall("croesus.DungeonChestValuer", "fromChestScreen", type,
                        Mod.staticCall("croesus.ChestProfitFeature", "containerStacks", s));
                return (Long) Mod.call(v, "profit");
            });
            c.note("the chest's profit as the mod values it: " + profit);
            c.check(profit == 6_000_000L, "the fixture chest is worth " + profit + ", want 6M (8M reward, 2M cost)");
            int b0 = blocked(c);
            long mark = LogTap.mark();
            int first = press(c);
            int second = press(c);
            int afterBlocked = blocked(c) - b0;
            long lines = chat(mark, "Reroll blocked");
            c.note("Protect Above 5M: presses reached the server " + first + " + " + second + " time(s); blocked "
                    + afterBlocked + "; chat lines " + lines);
            c.check(first == 0 && second == 0, "a reroll of a 6M chest reached the server with Protect Above at 5M: "
                    + FlipCroesusCases.allClicks(c));
            c.check(afterBlocked == 2, "blocked " + afterBlocked + ", want 2");
            c.check(lines == 1, lines + " chat lines for two blocked presses, want 1");

            // Ctrl held: through.
            c.ctx().getInput().holdKey(dev.testkit.compat.McKeys.nat(341));
            c.ctx().waitTicks(2);
            int ctrl;
            try {
                ctrl = press(c);
            } finally {
                c.ctx().getInput().releaseKey(dev.testkit.compat.McKeys.nat(341));
            }
            c.note("with Ctrl held: " + ctrl + " click(s) reached the server");
            c.check(ctrl == 1, "Ctrl did not let the reroll through (" + ctrl + " clicks)");

            // Threshold above the profit: through.
            open(c, chestScreen("§eClick to reroll this chest!"));
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setRerollProtectAboveK", 10_000));
            int under = press(c);
            c.check(under == 1, "a 6M chest's reroll was blocked with Protect Above at 10M (" + under + " clicks)");

            // A reroll the button already refuses is left alone.
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setRerollProtectAboveK", 5_000));
            open(c, chestScreen("§cYou already rerolled a chest!"));
            int used = press(c);
            c.check(used == 1, "an already-used reroll button was blocked (" + used + " clicks)");

            // Off: through.
            open(c, chestScreen("§eClick to reroll this chest!"));
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setRerollProtection", false));
            int off = press(c);
            c.check(off == 1, "with Reroll Protection off the press did not reach the server (" + off + " clicks)");
            // The claim button beside it was never touched by the guard.
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setRerollProtection", true));
            int claimBefore = (int) FlipCroesusCases.clicksOn(c, TITLE).stream().filter(s -> s == 31).count();
            CroesusUiCases.hover(c, 31);
            c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
            c.ctx().waitTicks(10);
            int claim = (int) FlipCroesusCases.clicksOn(c, TITLE).stream().filter(s -> s == 31).count() - claimBefore;
            c.check(claim == 1, "the claim button's click did not reach the server with Reroll Protection on");
        } finally {
            MenuKit.reset(c);
        }
    }

    static void kismets(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "KismetCount", true);
            c.hx().call("give", "slot", 20, "stack", "minecraft:feather[minecraft:custom_data={id:\"KISMET_FEATHER\"}]",
                    "count", 3);
            c.waitUntil("three Kismet Feathers counted", mc -> (Integer) Mod.staticCall(EXTRAS, "kismets") == 3, 60);
            open(c, chestScreen("§eClick to reroll this chest!"));
            c.ctx().runOnClient(mc -> Mod.setField(Mod.ROOT + EXTRAS, "lastDrawnKismetText", null));
            c.waitUntil("the count drawn on the reroll button",
                    mc -> Mod.staticCall(EXTRAS, "lastDrawnKismetText") != null, 40);
            String drawn = c.onClient(mc -> (String) Mod.staticCall(EXTRAS, "lastDrawnKismetText"));
            c.note("drawn on the reroll button with 3 feathers: \"" + drawn + "\"");
            c.check("3".equals(drawn), "drew \"" + drawn + "\", want 3");
            CroesusUiCases.shot(c, "kismet-3");
            MenuKit.reset(c);
            c.hx().give(20, "minecraft:air");
            c.waitUntil("no Kismet Feathers counted", mc -> (Integer) Mod.staticCall(EXTRAS, "kismets") == 0, 60);
            open(c, chestScreen("§eClick to reroll this chest!"));
            c.ctx().runOnClient(mc -> Mod.setField(Mod.ROOT + EXTRAS, "lastDrawnKismetText", null));
            c.waitUntil("the count drawn again", mc -> Mod.staticCall(EXTRAS, "lastDrawnKismetText") != null, 40);
            String none = c.onClient(mc -> (String) Mod.staticCall(EXTRAS, "lastDrawnKismetText"));
            c.check("0".equals(none), "drew \"" + none + "\" with no feathers, want 0");
            // Off: nothing drawn.
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(CFG), "setKismetCount", false);
                Mod.setField(Mod.ROOT + EXTRAS, "lastDrawnKismetText", null);
            });
            c.ctx().waitTicks(10);
            Object offDrawn = c.onClient(mc -> Mod.staticCall(EXTRAS, "lastDrawnKismetText"));
            c.check(offDrawn == null, "with Kismet Count off it still drew \"" + offDrawn + "\"");
        } finally {
            c.hx().give(20, "minecraft:air");
            MenuKit.reset(c);
        }
    }

    static List<String> hud(Session c) {
        @SuppressWarnings("unchecked")
        List<String> l = c.onClient(mc -> (List<String>) Mod.staticCall(EXTRAS, "lastHudLines"));
        return l;
    }

    /** On the client thread already (a waitUntil predicate): read it directly. */
    @SuppressWarnings("unchecked")
    static List<String> hudNow() {
        return (List<String>) Mod.staticCall(EXTRAS, "lastHudLines");
    }

    static void chestsHud(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            MenuKit.reset(c);
            cfg.set(CFG, "ChestCountHud", true).set(CFG, "ChestWarnAt", 55);
            c.ctx().runOnClient(mc -> {
                Mod.setField(Mod.ROOT + EXTRAS, "warnedAt", -1);
                Mod.setField(Mod.ROOT + EXTRAS, "lastHudLines", List.of());
            });
            long mark = LogTap.mark();
            // The HUD draws only on SkyBlock.
            c.hx().sidebar("§e§lSKYBLOCK", "§7⏣ Catacombs Entrance");
            c.hx().tab(List.of("§r§b§lDungeons:§r", "§r Unclaimed chests: §r§e57§r", "§r Kismet Feathers: ?"), null, null);
            c.waitUntil("the HUD to show 57", mc -> hudNow().stream().anyMatch(l -> l.contains("57")), 100);
            c.ctx().waitTicks(30);
            long warns57 = chat(mark, "57/60 unclaimed chests");
            List<String> lines57 = hud(c);
            c.note("tab 57: HUD " + lines57 + ", warnings " + warns57);
            c.check(lines57.stream().anyMatch(l -> l.contains("§c57§7/60")), "57 is not drawn red as over the warning: " + lines57);
            c.check(warns57 == 1, warns57 + " warnings at 57, want exactly 1 (it reads the tab twice a second)");

            c.hx().tab(List.of("§r Unclaimed chests: §r§e50§r"), null, null);
            c.waitUntil("the HUD to show 50", mc -> hudNow().stream().anyMatch(l -> l.contains("50")), 100);
            long warns50 = chat(mark, "50/60 unclaimed chests");
            c.check(warns50 == 0, "warned at 50 with the warning at 55");
            c.check(hud(c).stream().anyMatch(l -> l.contains("§a50§7/60")), "50 is not drawn green: " + hud(c));

            c.hx().tab(List.of("§r Unclaimed chests: §r§e58§r"), null, null);
            c.waitUntil("the HUD to show 58", mc -> hudNow().stream().anyMatch(l -> l.contains("58")), 100);
            c.ctx().waitTicks(10);
            long warns58 = chat(mark, "58/60 unclaimed chests");
            c.check(warns58 == 1, warns58 + " warnings at 58, want 1");
            // A player-shaped tab name cannot set it.
            c.hx().tab(List.of("§r[MVP+] Bob: Unclaimed chests: 3"), null, null);
            c.ctx().waitTicks(30);
            int now = c.onClient(mc -> (Integer) Mod.staticCall(EXTRAS, "unclaimed"));
            c.check(now == 58, "a tab entry not shaped like Hypixel's line moved the count to " + now);
            c.check(hud(c).stream().anyMatch(l -> l.startsWith("§6Kismets: ")), "no Kismets line: " + hud(c));
        } finally {
            c.hx().tabClear();
            c.hx().sidebarClear();
        }
    }

    static final String ADVICE = "croesus.RerollAdvice";
    static final String FLOOR = "T9";

    /** The first line Reroll Advice drew on a freshly opened chest screen (null if it drew nothing within 40 ticks). */
    static String drawn(Session c, String chestRelicPrice) {
        c.ctx().runOnClient(mc -> {
            Mod.call(Mod.field("rngmeter.RngMeterEngine", "PRICES"), "putBazaarPriceForTest", "TESTKIT_RELIC",
                    Long.parseLong(chestRelicPrice), Long.parseLong(chestRelicPrice));
            Mod.setField(Mod.ROOT + ADVICE, "lastDrawn", null);
        });
        open(c, chestScreen("§eClick to reroll this chest!"));
        c.ctx().waitTicks(40);
        return c.onClient(mc -> (String) Mod.staticCall(ADVICE, "lastDrawn"));
    }

    static Object chestValue(Session c) {
        return c.onClient(mc -> {
            var s = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) dev.testkit.compat.McCompat.screen(mc);
            return Mod.staticCall("croesus.DungeonChestValuer", "fromChestScreen",
                    Mod.staticCall("croesus.DungeonChestValuer$ChestType", "fromName", TITLE),
                    Mod.staticCall("croesus.ChestProfitFeature", "containerStacks", s));
        });
    }

    /** 1124: Reroll Advice reads his own claim log. Ten 20M claims on a made-up floor, a 1M Kismet: an 8M chest says reroll
     *  (+11M expected), a 25M chest says keep, a floor with no claims says not enough data, off draws nothing, and the
     *  verdict maths (average, median) and Auto Croesus's verdict follow the same numbers. */
    static void advice(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable p = prices(c)) {
            cfg.set(CFG, "PriceMode", Mod.enumValue("croesus.CroesusConfig$PriceMode", "INSTA_SELL"))
                    .set(CFG, "RerollAdvice", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.field("rngmeter.RngMeterEngine", "PRICES"), "putBazaarPriceForTest", "KISMET_FEATHER", 1_000_000L, 1_000_000L);
                Mod.staticCall("croesus.ChestProfitFeature", "rememberRunFloor", FLOOR);
            });
            // Ten claims worth 20M each, logged the way a real claim is.
            drawn(c, "20000000");
            long v20 = (Long) Mod.call(chestValue(c), "value");
            c.check(v20 == 20_000_000L, "the fixture chest is worth " + v20 + ", want 20M");
            Object chest20 = chestValue(c);
            for (int i = 0; i < 10; i++) {
                c.ctx().runOnClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "record", FLOOR, chest20, "testkit"));
            }
            String reroll = drawn(c, "8000000");
            c.note("8M chest, ten 20M claims, 1M Kismet: \"" + reroll + "\"");
            c.check(reroll != null && reroll.startsWith("Reroll: +11"), "8M chest drew \"" + reroll + "\", want Reroll: +11M expected");
            String keep = drawn(c, "25000000");
            c.note("25M chest: \"" + keep + "\"");
            c.check(keep != null && keep.startsWith("Keep"), "25M chest drew \"" + keep + "\", want Keep");
            // Auto Croesus uses the same verdict; null without enough claims.

            drawn(c, "8000000");
            Object c8 = chestValue(c);
            Boolean auto = c.onClient(mc -> (Boolean) Mod.staticCall(ADVICE, "autoVerdict", FLOOR, c8));
            Object none = c.onClient(mc -> Mod.staticCall(ADVICE, "autoVerdict", "T8", c8));
            c.check(Boolean.TRUE.equals(auto), "Auto Croesus verdict for the 8M chest was " + auto + ", want true");
            c.check(none == null, "Auto Croesus verdict with no claims was " + none + ", want null (fixed Reroll Below applies)");
            // A floor with no claims.
            c.ctx().runOnClient(mc -> Mod.staticCall("croesus.ChestProfitFeature", "rememberRunFloor", "T8"));
            String few = drawn(c, "8000000");
            c.note("floor without claims: \"" + few + "\"");
            c.check(few != null && few.contains("not enough data yet (0/10"), "no-claims floor drew \"" + few + "\"");
            c.ctx().runOnClient(mc -> Mod.staticCall("croesus.ChestProfitFeature", "rememberRunFloor", FLOOR));
            // The maths: nine 1M chests and one 100M: average 10.9M, median 1M; an 8M chest with a 1M Kismet is a reroll on
            // the average (+1.9M) but the median says keep.
            long[] vals = {1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L,
                    1_000_000L, 100_000_000L};
            Object adv = c.onClient(mc -> Mod.staticCall(ADVICE, "advise", 8_000_000L, 1_000_000L, vals));
            long gain = (Long) Mod.call(adv, "gain");
            long median = (Long) Mod.call(adv, "median");
            boolean keeps = (Boolean) Mod.call(adv, "medianKeeps");
            c.note("skewed log: gain " + gain + ", median " + median + ", medianKeeps " + keeps);
            c.check(gain == 1_900_000L && median == 1_000_000L && keeps, "skewed-log verdict wrong: " + gain + "/" + median + "/" + keeps);
            Object few9 = c.onClient(mc -> Mod.staticCall(ADVICE, "advise", 8_000_000L, 1_000_000L, new long[9]));
            c.check(!(Boolean) Mod.call(few9, "enough"), "nine claims counted as enough");
            // Off: nothing drawn.
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setRerollAdvice", false));
            String off = drawn(c, "8000000");
            c.check(off == null, "with Reroll Advice off it drew \"" + off + "\"");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(Mod.field("rngmeter.RngMeterEngine", "PRICES"), "removeBazaarPriceForTest", "KISMET_FEATHER"));
            MenuKit.reset(c);
        }
    }
}
