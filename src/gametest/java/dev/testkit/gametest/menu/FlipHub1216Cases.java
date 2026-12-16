package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * fliphub-1216: Bazaar and AH flipping as one Flipper card.
 * <ul>
 *   <li>1216-menu-flipper-card: one switch gates every part, Open Flipper Menu shows only while on, the menu holds the
 *       Shared, Bazaar and Auction House rows (cheat rows only in a cheat jar), Hold Time Scoring hides its two rows
 *       while off, every hub row has a hover, and the hub's settings survive a save and load.</li>
 *   <li>1216-menu-flipper-coordinator: the side that does not go first waits while the other asks; Coin Split and the
 *       Reserve cap what each side may spend, counting what is already out.</li>
 *   <li>1216-menu-flipper-hold-score: a huge flip may wait days, a 100k flip that takes days is refused, a fast 100k
 *       flip is fine, history moves the expected hold, an item given up on twice ranks last, AH scans give the prior.</li>
 *   <li>1216-menu-flipper-same-tick-bz / -ah: the Bazaar Flipper is started and an Auto Relist cycle asked in one
 *       tick; never two commands in a tick, both get their turn, and with Priority: Auction House /ah goes first.</li>
 * </ul>
 */
final class FlipHub1216Cases {

    private static final String HUB = "fliphub.FlipHub";
    private static final String CFG = "fliphub.FlipHubConfig";
    private static final String SPEED = "fliphub.FlipSpeed";
    private static final String RELIST = "ahflip.AhRelistMacro";

    private FlipHub1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-menu-flipper-card", FlipHub1216Cases::card);
        MenuSuite.test(s, "1216-menu-flipper-coordinator", FlipHub1216Cases::coordinator);
        MenuSuite.test(s, "1216-menu-flipper-hold-score", FlipHub1216Cases::holdScore);
        MenuSuite.test(s, "1216-menu-flipper-same-tick-bz", c -> sameTick(c, false));
        MenuSuite.test(s, "1216-menu-flipper-same-tick-ah", c -> sameTick(c, true));
    }

    private static boolean has(Session c) {
        if (!Mod.has("fliphub.FlipSpeed")) {
            c.note("mod before fliphub-1216: nothing to check");
            return false;
        }
        return true;
    }

    private static Object hub() {
        return Mod.staticCall(CFG, "getInstance");
    }

    private static Object side(boolean ah) {
        return Mod.cls(HUB + "$Side").getEnumConstants()[ah ? 1 : 0];
    }

    /** The hub's settings as they are, put back (and saved) on close. */
    private static AutoCloseable keepHub(Session c) {
        Object[] was = c.onClient(mc -> new Object[]{Mod.field(hub(), "enabled"), Mod.call(hub(), "getBazaarShare"),
                Mod.call(hub(), "isAhFirst"), Mod.call(hub(), "isHoldScoring"), Mod.call(hub(), "getMinProfitPerDay"),
                Mod.call(hub(), "getMaxHoldHours")});
        return () -> c.ctx().runOnClient(mc -> {
            setEnabled(was[0]);
            Mod.call(hub(), "setBazaarShare", was[1]);
            Mod.call(hub(), "setAhFirst", was[2]);
            Mod.call(hub(), "setHoldScoring", was[3]);
            Mod.call(hub(), "setMinProfitPerDay", was[4]);
            Mod.call(hub(), "setMaxHoldHours", was[5]);
            Mod.call(hub(), "save");
            Mod.staticCall(HUB, "resetForTest");
            Mod.staticCall(SPEED, "resetForTest");
        });
    }

    /** The switch's stored value: TRUE, FALSE or null (never set: on while any part is on). */
    private static void setEnabled(Object value) {
        try {
            Field f = Mod.cls(CFG).getDeclaredField("enabled");
            f.setAccessible(true);
            f.set(hub(), value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> sections() {
        try {
            Object s = Mod.cls("gui.tab.FlipperTab$Sections").getDeclaredConstructor().newInstance();
            Runnable none = () -> {
            };
            return BazaarFlipCustomCases.labels((List<AbstractWidget>) Mod.call(s, "build", 0, 0, 320, none));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean any(List<String> labels, String start) {
        return labels.stream().anyMatch(l -> l.startsWith(start));
    }

    // ---- card -----------------------------------------------------------------------------------------------------

    static void card(Session c) throws Exception {
        if (!has(c)) {
            return;
        }
        boolean cheat = Mod.isCheat();
        try (AutoCloseable hub = keepHub(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("bazaaradvisor.BazaarAdvisorConfig", "Enabled", true).set("ahflip.AhFlipConfig", "AdvisorEnabled", true);
            c.ctx().runOnClient(mc -> setEnabled(Boolean.FALSE));
            List<String> off = BazaarFlipCustomCases.labels(c.onClient(mc -> BazaarFlipCustomCases.build("gui.tab.FlipperTab")));
            c.check(off.size() == 1 && off.get(0).startsWith("Flipper"), "the card while off shows " + off);
            boolean[] parts = c.onClient(mc -> new boolean[]{
                    (Boolean) Mod.call(Mod.staticCall("bazaaradvisor.BazaarAdvisorConfig", "getInstance"), "isEnabled"),
                    (Boolean) Mod.call(Mod.staticCall("ahflip.AhFlipConfig", "getInstance"), "isAdvisorEnabled"),
                    (Boolean) Mod.call(Mod.staticCall("bazaaradvisor.BazaarAdvisorConfig", "getInstance"), "isEnabledRaw")});
            c.check(!parts[0] && !parts[1], "with the Flipper switch off the Bazaar Advisor runs: " + parts[0]
                    + ", the AH Advisor: " + parts[1]);
            c.check(parts[2], "the Flipper switch changed the Bazaar Advisor's own switch");

            c.ctx().runOnClient(mc -> setEnabled(Boolean.TRUE));
            List<String> on = BazaarFlipCustomCases.labels(c.onClient(mc -> BazaarFlipCustomCases.build("gui.tab.FlipperTab")));
            c.check(on.size() == 2 && on.get(0).startsWith("Flipper") && on.get(1).equals("Open Flipper Menu"),
                    "the card while on shows " + on);
            parts = c.onClient(mc -> new boolean[]{
                    (Boolean) Mod.call(Mod.staticCall("bazaaradvisor.BazaarAdvisorConfig", "getInstance"), "isEnabled"),
                    (Boolean) Mod.call(Mod.staticCall("ahflip.AhFlipConfig", "getInstance"), "isAdvisorEnabled")});
            c.check(parts[0] && parts[1], "with the Flipper switch on the advisors are " + parts[0] + ", " + parts[1]);

            c.ctx().runOnClient(mc -> Mod.call(hub(), "setHoldScoring", false));
            List<String> rows = c.onClient(mc -> sections());
            for (String want : List.of("Reserve:", "Hold Time Scoring", "Bazaar Advisor", "AH Advisor", "Min Profit Per Cycle",
                    "Max Buy Price")) {
                c.check(any(rows, want), "the Flipper menu has no \"" + want + "\" row: " + rows);
            }
            c.check(!any(rows, "Min Profit Per Day") && !any(rows, "Max Hold Time"),
                    "Hold Time Scoring is off but its rows show: " + rows);
            for (String cheatRow : List.of("Coin Split", "Priority", "Start Both", "Bazaar Flipper", "AH Flipper")) {
                c.check(any(rows, cheatRow) == cheat, (cheat ? "no " : "a legit jar shows ") + "\"" + cheatRow + "\" in " + rows);
            }
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setHoldScoring", true));
            List<String> scored = c.onClient(mc -> sections());
            c.check(any(scored, "Min Profit Per Day: Off") && any(scored, "Max Hold Time: Off"),
                    "Hold Time Scoring is on but its rows are missing: " + scored);

            List<String> tips = new java.util.ArrayList<>(List.of("Flipper", "Open Flipper Menu", "Reserve", "Hold Time Scoring",
                    "Min Profit Per Day", "Max Hold Time"));
            if (cheat) {
                tips.addAll(List.of("Coin Split", "Priority", "Start Both", "Stop Both", "Start Both Key"));
            }
            for (String row : tips) {
                boolean tip = c.onClient(mc -> Mod.staticCall("gui.SettingTooltips", "describeScoped", "Flipper", "Items", row) != null);
                c.check(tip, "no hover text for the Flipper row \"" + row + "\"");
            }

            // The real screen lays the same rows out and opens without a parent.
            int shown = c.onClient(mc -> {
                try {
                    Screen s = (Screen) Mod.cls("gui.FlipperScreen").getConstructor(Screen.class).newInstance((Object) null);
                    McCompat.setScreen(mc, s);
                    return ((List<?>) Mod.call(s, "rows")).size();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.ctx().waitTicks(3);
            boolean open = c.onClient(mc -> McCompat.screen(mc) != null
                    && McCompat.screen(mc).getClass().getSimpleName().equals("FlipperScreen"));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.check(open && shown >= scored.size(), "the Flipper menu opened: " + open + ", rows " + shown + " of " + scored.size());

            // Saved and read back.
            c.ctx().runOnClient(mc -> {
                setEnabled(Boolean.FALSE);
                Mod.call(hub(), "setBazaarShare", 60);
                Mod.call(hub(), "setAhFirst", true);
                Mod.call(hub(), "setMinProfitPerDay", 1_000_000L);
                Mod.call(hub(), "setMaxHoldHours", 24);
                Mod.call(hub(), "save");
                setEnabled(null);
                Mod.call(hub(), "setBazaarShare", 0);
                Mod.call(hub(), "setAhFirst", false);
                Mod.call(hub(), "setHoldScoring", false);
                Mod.call(hub(), "setMinProfitPerDay", 0L);
                Mod.call(hub(), "setMaxHoldHours", 0);
                Mod.staticCall(CFG, "load");
            });
            String back = c.onClient(mc -> Mod.field(hub(), "enabled") + " " + Mod.call(hub(), "getBazaarShare") + " "
                    + Mod.call(hub(), "isAhFirst") + " " + Mod.call(hub(), "isHoldScoring") + " "
                    + Mod.call(hub(), "getMinProfitPerDay") + " " + Mod.call(hub(), "getMaxHoldHours"));
            c.check(back.equals("false 60 true true 1000000 24"), "after save and load the hub reads " + back);
            c.note("card off " + off + ", on " + on + "; menu rows " + scored.size() + "; reloaded " + back);
        }
    }

    // ---- coordinator ----------------------------------------------------------------------------------------------

    static void coordinator(Session c) throws Exception {
        if (!has(c)) {
            return;
        }
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no flippers to coordinate");
            return;
        }
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (AutoCloseable hub = keepHub(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                setEnabled(Boolean.TRUE);
                Mod.staticCall(HUB, "resetForTest");
            });
            cfg.set("bazaarflip.BazaarFlipConfig", "Enabled", true).set("ahflip.AhFlipConfig", "FlipperEnabled", true)
                    .set("bazaarflip.BazaarFlipConfig", "AutopilotReservePercent", 10);
            // Priority: Bazaar. Both ask in one tick; then AH asks alone on the following ticks.
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setAhFirst", false));
            boolean[] t = c.onClient(mc -> new boolean[]{(Boolean) Mod.staticCall(HUB, "myTurn", side(false)),
                    (Boolean) Mod.staticCall(HUB, "myTurn", side(true))});
            c.check(t[0] && !t[1], "Priority Bazaar, both asked in one tick: Bazaar " + t[0] + ", AH " + t[1]);
            c.ctx().waitTicks(4);
            boolean later = c.onClient(mc -> (Boolean) Mod.staticCall(HUB, "myTurn", side(true)));
            c.check(later, "AH still waits 4 ticks after Bazaar last asked");
            // Priority: Auction House, AH only declared (a queued flip); Bazaar, ticking first, must wait.
            c.ctx().waitTicks(4);
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setAhFirst", true));
            boolean[] u = c.onClient(mc -> {
                Mod.staticCall(HUB, "ask", side(true));
                return new boolean[]{(Boolean) Mod.staticCall(HUB, "myTurn", side(false)),
                        (Boolean) Mod.staticCall(HUB, "myTurn", side(true))};
            });
            c.check(!u[0] && u[1], "Priority Auction House, AH declared and Bazaar asked first: Bazaar " + u[0] + ", AH " + u[1]);

            // Coin Split 60 / 40 of what is above a 10% Reserve.
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(HUB, "resetForTest");
                Mod.call(hub(), "setBazaarShare", 0);
            });
            String none = c.onClient(mc -> Mod.staticCall(HUB, "bazaarPurse", 1_000_000.0, 100_000.0) + " "
                    + Mod.staticCall(HUB, "ahPurse", 1_000_000L));
            c.check(none.equals("1000000.0 900000"), "no split: Bazaar plans with / AH may spend " + none);
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setBazaarShare", 60));
            String split = c.onClient(mc -> Mod.staticCall(HUB, "bazaarPurse", 1_000_000.0, 100_000.0) + " "
                    + Mod.staticCall(HUB, "ahPurse", 1_000_000L));
            c.check(split.equals("640000.0 360000"), "60 / 40 split of 1m with a 10% Reserve: " + split);
            String held = c.onClient(mc -> {
                Mod.staticCall(HUB, "ahBought", 300_000L);
                return String.valueOf(Mod.staticCall(HUB, "ahPurse", 700_000L));
            });
            c.check(held.equals("60000"), "AH after a 300k flip it still holds may spend " + held + ", not 60000");
            String sold = c.onClient(mc -> {
                Mod.staticCall(HUB, "ahSold", 400_000L);
                return Mod.staticCall(HUB, "ahHeld") + " " + Mod.staticCall(HUB, "ahPurse", 1_100_000L);
            });
            c.check(sold.equals("0 396000"), "after the flip sold AH holds / may spend " + sold);
            // One flipper alone is not split.
            cfg.set("ahflip.AhFlipConfig", "FlipperEnabled", false);
            String alone = c.onClient(mc -> String.valueOf(Mod.staticCall(HUB, "bazaarPurse", 1_000_000.0, 100_000.0)));
            c.check(alone.equals("1000000.0"), "with the AH Flipper off Bazaar is still split: " + alone);
            c.note("turns " + t[0] + "/" + t[1] + " then " + u[0] + "/" + u[1] + "; split " + split + ", holding " + held
                    + ", sold " + sold);
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", gate));
        }
    }

    // ---- hold score -----------------------------------------------------------------------------------------------

    private static String verdict(boolean ah, String key, double profit, double prior) {
        Object v = Mod.staticCall(SPEED, "verdict", side(ah), key, profit, prior);
        return Mod.call(v, "ok") + " " + Mod.call(v, "struggled") + " "
                + String.format(java.util.Locale.US, "%.2f %.0f", (Double) Mod.call(v, "holdHours"), (Double) Mod.call(v, "perHour"));
    }

    static void holdScore(Session c) throws Exception {
        if (!has(c)) {
            return;
        }
        try (AutoCloseable hub = keepHub(c)) {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(SPEED, "resetForTest");
                Mod.call(hub(), "setHoldScoring", true);
                Mod.call(hub(), "setMinProfitPerDay", 1_000_000L);
                Mod.call(hub(), "setMaxHoldHours", 0);
            });
            String insane = c.onClient(mc -> verdict(true, "BIG", 20_000_000.0, 72.0));
            c.check(insane.equals("true false 72.00 277778"), "a 20m flip that takes 3 days: " + insane);
            String slow = c.onClient(mc -> verdict(true, "SMALL", 100_000.0, 72.0));
            c.check(slow.startsWith("false "), "a 100k flip that takes 3 days was not refused: " + slow);
            String fast = c.onClient(mc -> verdict(false, "SMALL", 100_000.0, 1.0));
            c.check(fast.equals("true false 1.00 100000"), "a 100k flip that takes an hour: " + fast);
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setMaxHoldHours", 48));
            String capped = c.onClient(mc -> verdict(true, "BIG", 20_000_000.0, 72.0));
            c.check(capped.startsWith("false "), "Max Hold Time 2 Days let a 3 day flip through: " + capped);
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setMaxHoldHours", 0));

            // History: three flips of this item took an hour each, the market says three days.
            String learned = c.onClient(mc -> {
                Mod.staticCall(SPEED, "rememberForTest", side(true), "QUICK", 3, 3.0);
                return verdict(true, "QUICK", 100_000.0, 72.0);
            });
            c.check(learned.startsWith("false false 18.75 "), "history of 3 one-hour flips against a 72 h prior: " + learned);
            String proven = c.onClient(mc -> {
                Mod.staticCall(SPEED, "rememberForTest", side(true), "QUICK", 30, 30.0);
                return verdict(true, "QUICK", 200_000.0, 72.0);
            });
            c.check(proven.startsWith("true false 3.29 "), "30 one-hour flips outweigh the prior: " + proven);

            // Given up on twice: ranks last (a quarter of its coins per hour); once does not.
            String once = c.onClient(mc -> {
                Mod.staticCall(SPEED, "struggled", side(false), "STUCK");
                return verdict(false, "STUCK", 5_000_000.0, 2.0);
            });
            c.check(once.equals("true false 2.00 2500000"), "one cancel already ranks it last: " + once);
            String twice = c.onClient(mc -> {
                Mod.staticCall(SPEED, "struggled", side(false), "STUCK");
                return verdict(false, "STUCK", 5_000_000.0, 2.0) + " | " + verdict(false, "FINE", 5_000_000.0, 2.0)
                        + " | " + verdict(true, "STUCK", 5_000_000.0, 2.0);
            });
            c.check(twice.equals("true true 2.00 625000 | true false 2.00 2500000 | true false 2.00 2500000"),
                    "two cancels in a day (this item, another item, the same key on the AH side): " + twice);

            // A flip's own clock: bought, then the sale line names it.
            String clock = c.onClient(mc -> {
                Mod.staticCall(SPEED, "started", side(true), "ZED", "Zed Sword");
                boolean running = (Boolean) Mod.staticCall(SPEED, "runningForTest", side(true), "ZED");
                boolean matched = (Boolean) Mod.staticCall(SPEED, "finishedByName", "Zed Sword");
                boolean other = (Boolean) Mod.staticCall(SPEED, "finishedByName", "Zed Sword");
                return running + " " + matched + " " + other + " " + Mod.staticCall(SPEED, "runningForTest", side(true), "ZED");
            });
            c.check(clock.equals("true true false false"), "bought, sold by name, sold again, still running: " + clock);

            // AH prior: 6 BINs of an item left in one hour of scans; an item never seen leaving is a day.
            String prior = c.onClient(mc -> {
                Map<String, int[]> gone = new HashMap<>();
                gone.put("HOT", new int[]{6});
                Mod.staticCall(SPEED, "ahScan", gone, 1.0);
                return String.format(java.util.Locale.US, "%.3f %.1f", (Double) Mod.staticCall(SPEED, "ahPriorHours", "HOT"),
                        (Double) Mod.staticCall(SPEED, "ahPriorHours", "COLD"));
            });
            c.check(prior.equals("0.167 24.0"), "AH prior hours for an item that leaves 6 an hour, and an unseen one: " + prior);

            // Off: nothing is refused or ranked.
            c.ctx().runOnClient(mc -> Mod.call(hub(), "setHoldScoring", false));
            String off = c.onClient(mc -> verdict(true, "SMALL", 100_000.0, 72.0) + " | " + verdict(false, "STUCK", 5_000_000.0, 2.0));
            c.check(off.equals("true false 72.00 1389 | true false 2.00 2500000"), "with Hold Time Scoring off: " + off);
            c.note("20m/3d " + insane + "; 100k/3d " + slow + "; 100k/1h " + fast + "; history " + learned + " then " + proven
                    + "; struggled " + twice + "; prior " + prior);
        }
    }

    // ---- same tick ------------------------------------------------------------------------------------------------

    static void sameTick(Session c, boolean ahFirst) throws Exception {
        if (!has(c) || BazaarFlipCustomCases.cheatOnly(c) != null || !Relist1102MenuCases.newMod(c)) {
            return;
        }
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.PUFFER;
        double each = 1_900.0;
        double npc = 2_400.0;
        int first = 506;
        try (AutoCloseable hub = keepHub(c); AutoCloseable w = BazaarFlipCustomCases.world(c, p, 5_000, each, npc, 0, 10, false);
             MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(p,
                    BazaarFlipCustomCases.instant(p, BazaarFlipCustomCases.PUFFER_CUT, each, "71,680",
                            BazaarFlipCustomCases.Sign.normal(), 3))));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            JsonObject close = new JsonObject();
            close.addProperty("close", true);
            JsonObject bids = FlipCroesusCases.menu("Your Bids", 6, Map.of(
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), new HashMap<>());
            bids.getAsJsonObject("on").add("49", close);
            JsonObject manage = FlipCroesusCases.menu("Manage Auctions", 6, Map.of(
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), new HashMap<>());
            manage.getAsJsonObject("on").add("49", close);
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", Relist1102MenuCases.mainMenu(bids, manage)));
            cfg.set("ahflip.AhFlipConfig", "FlipperEnabled", false).set("ahflip.AhFlipConfig", "AutoRelist", true);
            c.ctx().runOnClient(mc -> {
                setEnabled(Boolean.TRUE);
                Mod.call(hub(), "setBazaarShare", 0);
                Mod.call(hub(), "setAhFirst", ahFirst);
                Mod.staticCall(RELIST, "resetForTest");
                Mod.staticCall(HUB, "resetForTest");
            });
            long mark = LogTap.mark();
            // Both in one client tick.
            String refusal = c.onClient(mc -> {
                String r = (String) Mod.staticCall("bazaarflip.BazaarFlipFeature", "start");
                Mod.staticCall(RELIST, "requestNow");
                return r;
            });
            c.check(refusal == null, "start refused: " + refusal);
            int seen = c.commands().size();
            int most = 0;
            int bzAt = -1;
            int ahAt = -1;
            for (int i = 0; i < 1500 && (bzAt < 0 || ahAt < 0 || BazaarFlipCustomCases.sold(c) < first)
                    && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
                int now = c.commands().size();
                most = Math.max(most, now - seen);
                seen = now;
                if (bzAt < 0 && FlipMarket.sent(c, "bz") > 0) {
                    bzAt = i;
                }
                if (ahAt < 0 && FlipMarket.sent(c, "ah") > 0) {
                    ahAt = i;
                }
            }
            String stop = BazaarFlipCustomCases.running(c) ? "" : BazaarFlipCustomCases.stopReason(c);
            c.waitUntil("the relist cycle to finish", mc -> {
                String s = String.valueOf(Mod.staticCall(RELIST, "statusForTest"));
                return s.contains("|IDLE|") && !s.endsWith("|");
            }, 1200);
            FlipCroesusCases.requestStop(c);
            c.check(bzAt >= 0 && ahAt >= 0, "a flipper never sent its command: /bz at tick " + bzAt + ", /ah at tick " + ahAt
                    + "; flipper " + stop + "; relist " + Relist1102MenuCases.status(c) + "; commands " + c.commands());
            c.check(bzAt != ahAt, "/bz and /ah went out in the same tick " + bzAt);
            c.check(most <= 1, most + " commands in one tick: " + c.commands());
            if (ahFirst) {
                c.check(ahAt < bzAt, "Priority Auction House, yet /bz (tick " + bzAt + ") went before /ah (tick " + ahAt + ")");
            }
            c.check(stop.isEmpty(), "the Bazaar Flipper stopped: " + stop);
            c.check(BazaarFlipCustomCases.sold(c) >= first, "the Bazaar Flipper sold " + BazaarFlipCustomCases.sold(c) + " of " + first);
            c.check(!FlipCroesusCases.clicksOn(c, Relist1102MenuCases.AH).isEmpty(), "Auto Relist clicked nothing: "
                    + FlipCroesusCases.allClicks(c));
            c.check(!FlipMarket.logged(mark, "unexpected menu"), "an unexpected-menu line in the log");
            c.note("Priority " + (ahFirst ? "Auction House" : "Bazaar") + ": /bz at tick " + bzAt + ", /ah at tick " + ahAt
                    + ", at most " + most + " command a tick, sold " + BazaarFlipCustomCases.sold(c));
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(RELIST, "resetForTest"));
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
        }
    }
}
