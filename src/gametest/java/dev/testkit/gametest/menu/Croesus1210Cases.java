package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;

/**
 * Mod branch economyfix-1210: a drop with no price is unknown, not worth 0. The Bedrock chest holds "Testkit Unlisted"
 * (no price anywhere) for 550k, which valued at 0 reads as the worst chest there is.
 * <ul>
 *   <li>1210 auto: with Kismets on, Auto Croesus opens the run, neither rerolls Bedrock nor claims the priced Obsidian
 *   beside it, goes back and says so once.</li>
 *   <li>1210 protect: Reroll Protection drops his own reroll press on that chest (legit too).</li>
 * </ul>
 */
final class Croesus1210Cases {

    private Croesus1210Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1210-menu-croesus-unpriced-auto", Croesus1210Cases::auto);
        MenuSuite.test(s, "1210-menu-croesus-unpriced-protect", Croesus1210Cases::protect);
    }

    static JsonObject poorScreen() {
        JsonObject poor = FlipCroesusCases.chestScreen("Bedrock Chest", "Testkit Unlisted", "\u00a76550,000 Coins", false);
        poor.getAsJsonObject("slots").add("50", FlipCroesusCases.item("minecraft:dropper", "\u00a7aReroll Chest",
                "\u00a77Rerolls this chest.", "", "\u00a7eClick to reroll!"));
        poor.getAsJsonObject("on").add("50", new JsonObject());
        return poor;
    }

    static void auto(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Auto Croesus");
            return;
        }
        MenuKit.reset(c);
        @SuppressWarnings("unchecked")
        Map<String, Long> map = (Map<String, Long>) c.onClient(mc ->
                Mod.field(Mod.field("rngmeter.RngMeterEngine", "PRICES"), "bazaarSellPrice"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("croesus.CroesusConfig", "AutoCroesusEnabled", true)
                    .set("croesus.CroesusConfig", "AutoMinProfitK", 100)
                    .set("croesus.CroesusConfig", "AutoUseChestKeys", false)
                    .set("croesus.CroesusConfig", "AutoUseKismets", true)
                    .set("croesus.CroesusConfig", "AutoRerollBelowK", 1000)
                    .set("croesus.CroesusConfig", "AutoMinDelayMs", 100)
                    .set("croesus.CroesusConfig", "AutoMaxDelayMs", 150);
            c.ctx().runOnClient(mc -> {
                map.put("TESTKIT_IDOL", 3_000_000L);
                Mod.call(Mod.cfg("croesus.CroesusConfig"), "setRerollFloor", "F7", true);
            });
            JsonObject empty = FlipCroesusCases.menu(FlipCroesusCases.RUN_TITLE, 6, Map.of(), Map.of());
            JsonObject run = FlipCroesusCases.menu(FlipCroesusCases.RUN_TITLE, 6, Map.of(
                    10, FlipCroesusCases.chest("\u00a74Bedrock Chest", "Testkit Unlisted", "\u00a76550,000 Coins", false, false),
                    11, FlipCroesusCases.chest("\u00a75Obsidian Chest", "Testkit Idol", "\u00a76500,000 Coins", false, false),
                    49, FlipCroesusCases.item("minecraft:arrow", "\u00a7aGo Back")),
                    Map.of(10, FlipCroesusCases.open(poorScreen()),
                            11, FlipCroesusCases.open(FlipCroesusCases.chestScreen("Obsidian Chest", "Testkit Idol",
                                    "\u00a76500,000 Coins", false)),
                            49, FlipCroesusCases.open(FlipCroesusCases.croesusMenu(false, empty))));
            long mark = LogTap.mark();
            c.hx().call("menu.show", FlipCroesusCases.croesusMenu(false, run));
            MenuKit.awaitScreen(c, "Croesus", 100);
            c.ctx().runOnClient(mc -> {
                Mod.setField("croesus.AutoCroesusFeature", "armed", true);
                Mod.setField("croesus.AutoCroesusFeature", "armedAtMs", System.currentTimeMillis());
            });
            // The first price scan may still be running (offline it fails fast); the feature waits up to 30 s for it.
            c.waitUntil("Auto Croesus to open the run and finish", mc -> !c.events("menu.click").isEmpty()
                    && !(Boolean) Mod.staticCall("croesus.AutoCroesusFeature", "isRunning"), 900);
            List<Integer> runClicks = FlipCroesusCases.clicksOn(c, FlipCroesusCases.RUN_TITLE);
            c.check(FlipCroesusCases.clicksOn(c, "Bedrock Chest").isEmpty()
                    && FlipCroesusCases.clicksOn(c, "Obsidian Chest").isEmpty() && runClicks.equals(List.of(49)),
                    "with an unpriced drop in Bedrock it should only go back: " + FlipCroesusCases.allClicks(c));
            long said = CroesusRerollCases.chat(mark, "no price for Testkit Unlisted");
            c.check(said == 1, said + " chat lines naming the unpriced drop, want 1");
            c.note("server got " + FlipCroesusCases.allClicks(c));
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("croesus.AutoCroesusFeature", "requestStop");
                map.remove("TESTKIT_IDOL");
            });
            c.hx().call("menu.onEntity", Hx.args("name", "Croesus", "menu", JsonNull.INSTANCE));
            MenuKit.reset(c);
        }
    }

    static void protect(Session c) throws Exception {
        // prices() only so that prices count as loaded; the chest's own drop stays unpriced.
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable p = CroesusRerollCases.prices(c)) {
            cfg.set(CroesusRerollCases.CFG, "RerollProtection", true).set(CroesusRerollCases.CFG, "RerollProtectAboveK", 5_000);
            long mark = LogTap.mark();
            CroesusRerollCases.open(c, poorScreen());
            int before = CroesusRerollCases.blocked(c);
            int sent = CroesusRerollCases.press(c);
            int blocked = CroesusRerollCases.blocked(c) - before;
            c.note("press reached the server " + sent + " time(s), blocked " + blocked);
            c.check(sent == 0 && blocked == 1, "the reroll of a chest with an unpriced drop went through (" + sent
                    + " clicks, " + blocked + " blocked)");
            c.check(CroesusRerollCases.chat(mark, "no price for Testkit Unlisted") == 1, "no chat line naming the drop");
        } finally {
            MenuKit.reset(c);
        }
    }
}
