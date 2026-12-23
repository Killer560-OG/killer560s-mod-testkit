package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ahadvisor-purse-1222 (his 12-22 log: "[AH Advisor] Precise Terminator ✪✪✪✪✪ for 353.00M" in the middle of an F7 run,
 * with Max Buy Price at "Your purse" and nowhere near that purse): the dungeon sidebar has no Purse line, and a purse
 * nobody could read was judged as no cap. Both cases fail on a mod before the fix.
 * <ul>
 *   <li>1222-menu-ah-advisor-purse: the real page-0 poll with his settings, an item whose 12 other BINs start at 425M, and
 *       new listings of it at 353M and 8M. No purse seen yet: neither is announced and page 0 is not even asked for. A
 *       10M purse read, then gone from the sidebar: the 8M one is announced, the 353M one is not, and the log says the cap
 *       is the last purse shown. A 400M purse: the 353M one is announced. In a dungeon run and in Kuudra, with that
 *       purse remembered: not one line, not one request.</li>
 *   <li>1222-menu-bazaar-advisor-purse: the Bazaar Advisor's pick with no purse seen (none is made), with a 5,000 purse
 *       (sized by it) and with that purse gone from the sidebar (still sized by it).</li>
 * </ul>
 */
final class AhPurse1222Cases {

    private AhPurse1222Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-menu-ah-advisor-purse", AhPurse1222Cases::ahAdvisor);
        MenuSuite.test(s, "1222-menu-bazaar-advisor-purse", AhPurse1222Cases::bazaarAdvisor);
    }

    private static final String HUB = "§bVillage";
    /** A place whose sidebar has an area and no Purse line (the Rift shows Motes). */
    private static final String RIFT = "§dWizard Tower";
    private static final long DEAR = 352_999_999L;
    private static final long CHEAP = 8_000_000L;

    static void ahAdvisor(Session c) throws Exception {
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String oldUrl = System.getProperty("killer560.net.hypixel");
        Flip1101MenuCases.FakePage fake = new Flip1101MenuCases.FakePage();
        fake.publish(Flip1101MenuCases.page());
        AtomicBoolean scanning = c.onClient(mc -> (AtomicBoolean) Mod.field("auction.AuctionHouseApi", "scanning"));
        boolean held = false;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            sidebar(c, RIFT, null);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("auction.AuctionHouseApi", "ensureAutoScanStarted");
            });
            c.ctx().waitTicks(100);
            // No full scan may run through the fake page: it would replace the market below with the page's few listings.
            c.waitUntil("the full AH scan to be idle", mc -> !scanning.get(), 400);
            held = scanning.compareAndSet(false, true);
            c.check(held, "a full AH scan started in the tick it was held off");
            Object[] m = Flip1101MenuCases.seedMarket(c, 1, false);
            JsonObject base = m == null ? null : Flip1101MenuCases.fixtureAuction((String) m[2]);
            c.check(base != null, "no item with a BIN in the fixture");
            if (base == null) {
                return;
            }
            String key = (String) m[0];
            JsonObject[] others = new JsonObject[12];
            for (int i = 0; i < others.length; i++) {
                others[i] = listing(base, 425_000_000L + i);
            }
            String market = Flip1101MenuCases.page(others);
            long[] seeded = c.onClient(mc -> {
                Mod.staticCall("auction.AuctionHouseApi", "applyPagesForTest", List.of(market));
                Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.staticCall("auction.AuctionHouseApi", "getListings"));
                Object entry = ((Map<?, ?>) Mod.field("ahflip.AhMarketIndex", "markets")).get(key);
                return entry == null ? new long[]{0, 0} : new long[]{((Number) Mod.call(entry, "lowest")).longValue(),
                        ((Number) Mod.call(entry, "count")).longValue()};
            });
            c.check(seeded[0] == 425_000_000L && seeded[1] == 12, "the market of " + key + " is " + seeded[1]
                    + " BINs from " + seeded[0] + ", want 12 from 425,000,000");
            // His settings of 12-22 (killer560smod-ahflip.json): Max Buy Price 0 is "Your purse".
            cfg.set("ahflip.AhFlipConfig", "MinListings", 10)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 1_000_000L)
                    .set("ahflip.AhFlipConfig", "MinProfit", 5_000_000L)
                    .set("ahflip.AhFlipConfig", "MinProfitPercent", 2)
                    .set("ahflip.AhFlipConfig", "UndercutTenths", 1)
                    .set("ahflip.AhFlipConfig", "MaxBuyPrice", 0L)
                    .set("bazaarflip.BazaarFlipConfig", "AutopilotReservePercent", 10)
                    .set("ahflip.AhFlipConfig", "AdvisorEnabled", false)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false);
            System.setProperty("killer560.net.hypixel", fake.url());

            // 1. No purse seen yet.
            awaitPurse(c, null);
            forgetPurse(c);
            fake.publish(Flip1101MenuCases.page(listing(base, DEAR), listing(base, CHEAP)));
            restartScan(c);
            long mark = LogTap.mark();
            int asked = fake.requests.get();
            cfg.set("ahflip.AhFlipConfig", "AdvisorEnabled", true);
            Flip1101MenuCases.sleepTicks(c, 12_000);
            List<String> unread = flipLines(mark);
            int unreadAsked = fake.requests.get() - asked;
            c.check(unread.isEmpty(), "no purse seen yet: announced " + unread);
            c.check(unreadAsked == 0, "no purse seen yet: page 0 asked for " + unreadAsked + " times");

            // 2. A 10M purse on the sidebar (9M above the Reserve), then a sidebar without the line.
            sidebar(c, HUB, "10,000,000");
            awaitPurse(c, 10_000_000.0);
            sidebar(c, RIFT, null);
            awaitPurse(c, null);
            c.ctx().waitTicks(30);
            fake.publish(Flip1101MenuCases.page(listing(base, DEAR), listing(base, CHEAP)));
            mark = LogTap.mark();
            restartScan(c);
            List<String> remembered = awaitFlipLine(c, mark, CHEAP);
            c.check(count(remembered, CHEAP) >= 1 && count(remembered, DEAR) == 0, "a 10M purse gone from the sidebar: "
                    + "want the 8M listing announced and not the 353M one, got " + remembered);
            boolean said = LogTap.since(mark).stream().anyMatch(l -> !l.contains("[CHAT]") && l.contains("[AH Advisor]")
                    && l.contains("last purse") && l.contains("9.00M"));
            c.check(said, "no log line saying the cap is the last purse shown (9.00M)");

            // 3. A 400M purse (360M above the Reserve): the 353M listing is a flip he can pay for.
            sidebar(c, HUB, "400,000,000");
            awaitPurse(c, 400_000_000.0);
            fake.publish(Flip1101MenuCases.page(listing(base, DEAR)));
            mark = LogTap.mark();
            restartScan(c);
            List<String> rich = awaitFlipLine(c, mark, DEAR);
            c.check(count(rich, DEAR) >= 1, "a 400M purse: the 353M listing was not announced: " + rich);

            // 4. In a dungeon run, that purse remembered (the dungeon sidebar has no Purse line): not one line.
            DungeonMenuCases.inDungeon(c);
            c.ctx().waitTicks(30);
            List<String> run = quiet(c, fake, base);
            c.check(run.isEmpty(), "in a dungeon run: " + run);
            DungeonMenuCases.leaveDungeon(c);

            // 5. Kuudra.
            sidebar(c, "§cKuudra's Hollow §8(T5)", null);
            c.waitUntil("the sidebar area to read Kuudra's Hollow", mc -> String.valueOf(
                    Mod.staticCall("pathfinding.IslandDetector", "scoreboardArea")).startsWith("Kuudra's Hollow"), 100);
            c.ctx().waitTicks(30);
            List<String> kuudra = quiet(c, fake, base);
            c.check(kuudra.isEmpty(), "in Kuudra: " + kuudra);
            c.note("no purse seen: " + unread.size() + " lines, " + unreadAsked + " requests; 10M remembered: " + remembered
                    + "; 400M: " + rich + "; dungeon: " + run.size() + " lines; Kuudra: " + kuudra.size() + " lines");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
            });
            forgetPurse(c);
            c.hx().sidebarClear();
            if (held) {
                scanning.set(false);
            }
            if (oldUrl == null) {
                System.clearProperty("killer560.net.hypixel");
            } else {
                System.setProperty("killer560.net.hypixel", oldUrl);
            }
            fake.server.stop(0);
        }
    }

    /** A dear and a cheap listing published where nothing may be offered: the flip lines of the next 12 s. */
    private static List<String> quiet(Session c, Flip1101MenuCases.FakePage fake, JsonObject base) throws Exception {
        fake.publish(Flip1101MenuCases.page(listing(base, DEAR), listing(base, CHEAP)));
        long mark = LogTap.mark();
        int asked = fake.requests.get();
        restartScan(c);
        Flip1101MenuCases.sleepTicks(c, 12_000);
        int n = fake.requests.get() - asked;
        c.check(n == 0, "page 0 asked for " + n + " times where nothing is offered");
        return flipLines(mark);
    }

    /** A fresh poll timer and nothing judged yet, so the page just published is asked for at once (the purse is kept). */
    private static void restartScan(Session c) {
        c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipper", "resetForTest"));
    }

    private static JsonObject listing(JsonObject base, long price) {
        JsonObject clone = base.deepCopy();
        clone.addProperty("uuid", UUID.randomUUID().toString().replace("-", ""));
        clone.addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
        clone.addProperty("starting_bid", price);
        return clone;
    }

    private static void sidebar(Session c, String area, String purse) {
        if (purse == null) {
            c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ " + area, "", "Motes: §d1,234", "", "§ewww.hypixel.net");
        } else {
            c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ " + area, "", "Purse: §6" + purse, "",
                    "§ewww.hypixel.net");
        }
    }

    private static void awaitPurse(Session c, Double want) {
        c.waitUntil("the sidebar purse to read " + want,
                mc -> Objects.equals(want, Mod.staticCall("bazaarflip.BazaarFlipFeature", "readPurse")), 100);
    }

    /** Forgets the purse the mod remembers (a mod before ahadvisor-purse-1222 remembers none). */
    private static void forgetPurse(Session c) {
        c.ctx().runOnClient(mc -> {
            try {
                Mod.staticCall("bazaarflip.BazaarFlipFeature", "forgetPurseForTest");
            } catch (AssertionError | RuntimeException e) {
                // older mod: nothing to forget
            }
        });
    }

    /** The AH Advisor's flip lines in chat since {@code mark}. */
    private static List<String> flipLines(long mark) {
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains("[Open]")).toList();
    }

    private static String priced(long price) {
        return " for " + String.format(java.util.Locale.US, "%.2fM ", Math.round(price / 10_000.0) / 100.0);
    }

    private static long count(List<String> lines, long price) {
        return lines.stream().filter(l -> l.contains(priced(price))).count();
    }

    /** Waits up to 15 s for a flip line at {@code price}, then a moment more for any other of the same page. */
    private static List<String> awaitFlipLine(Session c, long mark, long price) throws Exception {
        long end = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < end && count(flipLines(mark), price) == 0) {
            Flip1101MenuCases.sleepTicks(c, 100);
        }
        Flip1101MenuCases.sleepTicks(c, 1_000);
        return flipLines(mark);
    }

    // ---- 1222-menu-bazaar-advisor-purse ---------------------------------------------------------------------------

    private static final Pattern SPEND = Pattern.compile("Spend ~([\\d,]+(?:\\.\\d+)?)");

    static void bazaarAdvisor(Session c) throws Exception {
        BazaarFlipCustomCases.Product a = BazaarFlipCustomCases.PUFFER;
        BazaarFlipCustomCases.Product b = BazaarFlipCustomCases.MAGMA;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, a, 10, 100.0, 200.0, 0, 10, false, b.market(120.0, 100.0, 1_000));
             MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            cfg.set("bazaarflip.BazaarFlipConfig", "AutopilotReservePercent", 10)
                    .set("bazaarflip.BazaarFlipConfig", "MinProfitPerCycle", 0L);
            // No purse seen yet: no pick (before the fix: sized with no purse cap).
            sidebar(c, RIFT, null);
            awaitPurse(c, null);
            forgetPurse(c);
            List<String> unread = advise(c);
            c.check(spend(unread) < 0, "no purse seen yet, and a pick was made: " + unread);
            c.check(unread.stream().anyMatch(l -> l.contains("No pick")), "no purse seen yet: no line says why: " + unread);
            // A 5,000 purse: 4,500 above the Reserve.
            sidebar(c, HUB, "5,000");
            awaitPurse(c, 5_000.0);
            List<String> live = advise(c);
            double liveSpend = spend(live);
            c.check(liveSpend > 0 && liveSpend <= 4_500, "a 5,000 purse: spend " + liveSpend + " in " + live);
            // The same purse, no longer on the sidebar.
            sidebar(c, RIFT, null);
            awaitPurse(c, null);
            long mark = LogTap.mark();
            List<String> gone = advise(c);
            double goneSpend = spend(gone);
            c.check(goneSpend > 0 && goneSpend <= 4_500, "a 5,000 purse gone from the sidebar: spend " + goneSpend + " in " + gone);
            c.check(LogTap.since(mark).stream().anyMatch(l -> !l.contains("[CHAT]") && l.contains("[Bazaar Advisor]")
                    && l.contains("last purse")), "no log line saying the pick is sized by the last purse shown");
            c.note("no purse seen: " + unread + "; 5,000 live: spend " + liveSpend + "; gone: spend " + goneSpend);
        } finally {
            forgetPurse(c);
        }
    }

    /** The Bazaar Advisor's chat lines for one look at the market, as a Bazaar menu opening gives. */
    private static List<String> advise(Session c) {
        long mark = LogTap.mark();
        c.ctx().runOnClient(mc -> Mod.staticCall("bazaaradvisor.BazaarAdvisorFeature", "advise", (Object) null));
        c.ctx().waitTicks(5);
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains("[Bazaar Advisor]")).toList();
    }

    /** The "Spend ~N" of a recommendation, or -1 when none was made. */
    private static double spend(List<String> lines) {
        for (String l : lines) {
            Matcher m = SPEND.matcher(l);
            if (m.find()) {
                return Double.parseDouble(m.group(1).replace(",", ""));
            }
        }
        return -1;
    }
}
