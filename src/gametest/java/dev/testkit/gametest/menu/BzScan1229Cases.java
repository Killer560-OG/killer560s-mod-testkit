package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.testkit.gametest.menu.FlipCroesusCases.*;

/** 1223-menu-bzscan and 1223-menu-croesus-reroll-value-*. */
final class BzScan1229Cases {

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-bzscan", BzScan1229Cases::scanCommand);
        // Reroll By Expected Value against a Reroll Below that says the opposite
        MenuSuite.test(s, "1223-menu-croesus-reroll-value-yes", c -> rerollByValue(c, 20_000_000L, 0, true));
        MenuSuite.test(s, "1223-menu-croesus-reroll-value-no", c -> rerollByValue(c, 700_000L, 1000, false));
    }

    /**
     * /bzscan prices the market and only prints: the purse and what the NPCs still pay today, the count, then the best
     * flips in order, as many as asked for. With no Purse line it says so and scans nothing. It never sends a command.
     */
    static void scanCommand(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("/bzscan is not registered on legit");
            return;
        }
        String scanner = "bazaarflip.BazaarFlipScanner";
        String limit = "bazaarflip.BazaarFlipNpcLimit";
        try (AutoCloseable w = flipWorld(c, true, false, 50.0)) {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(scanner, "setTestCandidateForTest", "HX_A", "Hx Best", 64, 100, 35.0, 50.0);
                Mod.staticCall(scanner, "addTestCandidateForTest", "HX_B", "Hx Middle", 64, 50, 20.0, 30.0);
                Mod.staticCall(scanner, "addTestCandidateForTest", "HX_C", "Hx Last", 64, 10, 5.0, 6.0);
            });
            List<String> all = scanned(c, "bzscan", "3. Hx Last");
            c.check(all.stream().anyMatch(l -> l.contains("Scanning with purse 1,000,000")
                    && l.contains("NPCs pay 500,000,000 more today")), "heading: " + all);
            c.check(all.stream().anyMatch(l -> l.contains("3 profitable")), "count: " + all);
            c.check(all.stream().anyMatch(l -> l.contains("1. Hx Best x100 - spend 3,500, profit 1,500 (42.86%)")
                    && l.contains("[35.0/ea vs NPC 50]")), "first flip: " + all);
            c.check(all.stream().anyMatch(l -> l.contains("2. Hx Middle x50 - spend 1,000, profit 500 (50.00%)")
                    && l.contains("[20.0/ea vs NPC 30]")), "second flip: " + all);

            // The NPCs pay 2,500 more today: 50 of the 100 units at 50 each, and one row asked for.
            c.ctx().runOnClient(mc -> Mod.staticCall(limit, "setSoldTodayForTest", 499_997_500.0));
            List<String> one = scanned(c, "bzscan 1", "1. Hx Best");
            c.check(one.stream().anyMatch(l -> l.contains("NPCs pay 2,500 more today")), "limit heading: " + one);
            c.check(one.stream().anyMatch(l -> l.contains("1. Hx Best x50 - spend 1,750, profit 750")), "sized to the limit: " + one);
            c.check(one.stream().noneMatch(l -> l.contains("2. Hx")), "/bzscan 1 printed more than one: " + one);
            c.ctx().runOnClient(mc -> Mod.staticCall(limit, "setSoldTodayForTest", 0.0));

            // No book to read: it says the scan failed, never an empty ranking.
            c.ctx().runOnClient(mc -> Mod.staticCall(scanner, "clearTestCandidateForTest"));
            List<String> failed = scanned(c, "bzscan", "Scan failed: ");
            c.check(failed.stream().noneMatch(l -> l.contains("profitable")), "a failed scan still ranked: " + failed);

            // No Purse line: no scan at all.
            c.ctx().runOnClient(mc -> Mod.staticCall(scanner, "setTestCandidateForTest", "HX_A", "Hx Best", 64, 100, 35.0, 50.0));
            c.hx().sidebar("§e§lSKYBLOCK", "§710/11/26 §8m12AB", "", " §7⏣ §bVillage", "", "§ewww.hypixel.net");
            c.ctx().waitTicks(10);
            List<String> broke = scanned(c, "bzscan", "Couldn't read your purse");
            c.check(broke.stream().noneMatch(l -> l.contains("Scanning") || l.contains("Hx Best")), "scanned with no purse: " + broke);

            c.check(c.commands().isEmpty(), "/bzscan sent " + c.commands());
            c.check(c.events("container.click").isEmpty() && c.events("menu.click").isEmpty(), "/bzscan clicked a menu");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(scanner, "clearTestCandidateForTest"));
        }
    }

    /** Runs {@code command} on a cleared chat and returns the lines once one contains {@code last}, oldest first. */
    private static List<String> scanned(Session c, String command, String last) {
        c.ctx().runOnClient(mc -> dev.testkit.compat.McCompat.clearChatAndToasts(mc));
        dev.testkit.gametest.hx.HxKit.type(c, "/" + command);
        c.waitUntil("\"" + last + "\" after /" + command, mc -> chatNow(mc).stream().anyMatch(l -> l.contains(last)), 200);
        return c.onClient(BzScan1229Cases::chatNow);
    }

    @SuppressWarnings("unchecked")
    private static List<String> chatNow(net.minecraft.client.Minecraft mc) {
        List<String> out = new java.util.ArrayList<>();
        for (var g : (List<net.minecraft.client.multiplayer.chat.GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")) {
            out.add(0, g.content().getString().replaceAll("§.", ""));
        }
        return out;
    }

    /**
     * Reroll By Expected Value: ten past Bedrock chests of this floor worth {@code claim} each and a 1M Kismet decide for the
     * 600k chest, whatever Reroll Below ({@code belowK}) says about its 50k profit.
     */
    static void rerollByValue(Session c, long claim, int belowK, boolean reroll) throws Exception {
        String advice = "croesus.RerollAdvice";
        Object prices = c.onClient(mc -> Mod.field("rngmeter.RngMeterEngine", "PRICES"));
        Object bedrock = c.onClient(mc -> Mod.enumValue("croesus.DungeonChestValuer$ChestType", "BEDROCK"));
        @SuppressWarnings("unchecked")
        Map<String, long[]> kept = (Map<String, long[]>) c.onClient(mc -> Mod.staticField(advice, "CACHE"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("croesus.CroesusConfig", "AutoRerollByValue", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(prices, "putBazaarPriceForTest", "KISMET_FEATHER", 1_000_000L, 1_000_000L);
                // The claims go where the advice keeps them, so the profit log other cases read stays as it is.
                Mod.staticCall(advice, "valuesFor", "F7", bedrock);
                long[] ten = new long[10];
                java.util.Arrays.fill(ten, claim);
                kept.put("F7|Bedrock", ten);
            });
            Object says = c.onClient(mc -> Mod.staticCall(advice, "forChest", "F7", bedrock, 600_000L));
            c.check(says != null && (Boolean) Mod.call(says, "enough") && (Boolean) Mod.call(says, "reroll") == reroll,
                    "premise: the ten claims say " + says);
            kismetFirst(c, true, belowK, reroll);
        } finally {
            c.ctx().runOnClient(mc -> {
                kept.clear();
                Mod.call(prices, "removeBazaarPriceForTest", "KISMET_FEATHER");
            });
        }
    }
}
