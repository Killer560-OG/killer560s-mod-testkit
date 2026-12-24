package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.testkit.gametest.hx.HxCarry1213Cases.*;
import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch carry-paid-1223 (carry-paid-1223 and carry-hud-alert-1223). A carry with Pay Every blank was paid in full, so
 * nothing of it ever reads as due. Coins count both ways: from finished trades with the player, once, and typed by hand. Show on
 * HUD and Finished Alert are switches on the /carry screen and on the card. Branch carry-markpaid-double-1223: coins counted by
 * Mark Paid are not counted again by the trade that brings them.
 */
final class HxCarryPaid1223Cases {

    private static final String CT = "carrytracker.CarryTracker";
    private static final String CFG = "carrytracker.CarryTrackerConfig";
    private static final String HUD = "carrytracker.CarryHud";

    private HxCarryPaid1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-carry-paid-in-full", HxCarryPaid1223Cases::paidInFull);
        s.test("1223-carry-trades", HxCarryPaid1223Cases::trades);
        s.test("1223-carry-trade-first", HxCarryPaid1223Cases::tradeFirst);
        s.test("1223-carry-by-hand", HxCarryPaid1223Cases::byHand);
        s.test("1223-carry-markpaid-trade", HxCarryPaid1223Cases::markPaidTrade);
        s.test("1223-carry-markpaid-settled", HxCarryPaid1223Cases::markPaidSettled);
        s.test("1223-carry-rows", HxCarryPaid1223Cases::rows);
        s.test("1223-carry-hud-switch", HxCarryPaid1223Cases::hudSwitch);
        s.test("1223-carry-finished-alert", HxCarryPaid1223Cases::finishedAlert);
    }

    // ---- helpers ----

    /** Tracking on, with the two switches as given (a build before they existed draws the HUD and alerts with the tracker). */
    private static Settings tracker(Session c, boolean hud, boolean alert) {
        run(c, () -> Mod.staticCall(CT, "refresh", (Object) null)); // as opening /carry does: an add before the first read is refused
        drain(c);
        Settings set = new Settings(c).with(CFG, "Enabled", true);
        boolean has = c.onClient(mc -> java.util.Arrays.stream(Mod.cls(CFG).getMethods()).anyMatch(m -> m.getName().equals("setHud")));
        return has ? set.with(CFG, "Hud", hud).with(CFG, "FinishedAlert", alert) : set;
    }

    private static void addCarry(Session c, String name, int runs, String floor, int score, int every, long amount) {
        String bad = c.onClient(mc -> (String) Mod.staticCall(CT, "add", name, runs, floor, score, every, amount, null));
        c.check(bad == null, "add " + name + ": " + bad);
        drain(c);
    }

    /** A finished trade as Hypixel's chat tells it; it has to count without another chat line after it. */
    private static void trade(Session c, String who, String... moved) {
        c.hx().chat("Trade completed with " + who + "!");
        for (String line : moved) {
            c.hx().chat(line);
        }
        c.ctx().waitTicks(30);
        drain(c);
    }

    private static AbstractWidget starting(Session c, String label) {
        return c.onClient(mc -> McCompat.screen(mc).children().stream()
                .filter(x -> x instanceof AbstractWidget w && w.getMessage().getString().replaceAll("§.", "").startsWith(label))
                .map(x -> (AbstractWidget) x).findFirst().orElse(null));
    }

    private static String label(AbstractWidget w) {
        return w == null ? null : w.getMessage().getString().replaceAll("§.", "");
    }

    private static void click(Session c, AbstractWidget w) {
        clickAt(c, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
    }

    /** Clicks into the page's box, empties it and types, key by key. */
    private static void type(Session c, String box, String text) {
        AbstractWidget w = starting(c, box);
        c.check(w instanceof EditBox, "the page has no '" + box + "' box");
        click(c, w);
        run(c, () -> {
            ((EditBox) w).setValue("");
            for (char ch : text.toCharArray()) {
                McCompat.screen(Minecraft.getInstance()).charTyped(new CharacterEvent(ch));
            }
        });
        c.ctx().waitTicks(2);
    }

    private static void enter(Session c) {
        run(c, () -> McCompat.screen(Minecraft.getInstance()).keyPressed(McKeys.keyEvent(McKeys.nat(257), 0)));
        c.ctx().waitTicks(2);
        drain(c);
    }

    private static String box(Session c, String label) {
        return ((EditBox) starting(c, label)).getValue();
    }

    private static List<?> rowTexts(Session c) {
        return c.onClient(mc -> (List<?>) Mod.call(McCompat.screen(mc), "rowsForTest"));
    }

    private static void closeMenu(Session c) {
        run(c, () -> McCompat.setScreen(Minecraft.getInstance(), null));
        c.ctx().waitTicks(2);
    }

    /** The HUD rows drawn in the next half second. */
    private static List<?> hudNow(Session c) {
        run(c, () -> Mod.setField(HUD, "lastLines", List.of()));
        c.ctx().waitTicks(10);
        return c.onClient(mc -> (List<?>) Mod.staticCall(HUD, "lastLinesForTest"));
    }

    private static void noDue(Session c, String where, String text) {
        c.check(!java.util.regex.Pattern.compile("(?i)\\b(due|owes?|pay)\\b|no payments").matcher(text).find(),
                where + " of a carry paid in full: " + text);
    }

    /** What the page's Mark Paid button does. */
    private static void markPaid(Session c, String name) {
        run(c, () -> Mod.staticCall(CT, "pay", name, 1, null));
        drain(c);
    }

    private static void typePaid(Session c, String name, long coins) {
        run(c, () -> Mod.staticCall(CT, "setCoins", name, false, coins, null));
        drain(c);
    }

    private static void paid(Session c, String name, long coins, long owed, String when) {
        Object x = carry(c, name);
        c.check(x != null && num(x, "paid") == coins && num(x, "owed") == owed, when + ", expected paid " + coins + " and due " + owed + ": " + x);
    }

    private static int money(Session c, String name) {
        return ((List<?>) c.onClient(mc -> Mod.staticCall(CT, "coins", name))).size();
    }

    // ---- cases ----

    /** Pay Every blank: an Amount is what they paid up front, and no due text or reminder shows anywhere, run after run. */
    private static void paidInFull(Session c) {
        try (Settings set = tracker(c, true, false)) {
            clear(c);
            dungeon(c);
            openMenu(c);
            addInMenu(c, "HxFull", "3", "", "5m");
            Object full = carry(c, "HxFull");
            c.check(full != null, "an Amount with Pay Every blank was refused: " + status(c));
            c.check(num(full, "paid") == 5_000_000L && num(full, "owed") == 0, "5m up front: " + full);
            addInMenu(c, "HxFullB", "3", "", "");
            c.check(carry(c, "HxFullB") != null, "no numbers at all: " + status(c));
            int before = alerts(c);
            for (int run = 1; run <= 3; run++) {
                record(c, "F7", "HxFull", "HxFullB");
                c.check(alerts(c) == before, "a reminder after run " + run + " for carries paid in full: " + lastAlert(c));
            }
            c.check(num(carry(c, "HxFull"), "done") == 3, "the runs did not count: " + carry(c, "HxFull"));
            for (Object row : rowTexts(c)) {
                noDue(c, "the row", String.valueOf(row));
            }
            c.check(rowTexts(c).stream().anyMatch(r -> String.valueOf(r).contains("HxFull") && String.valueOf(r).contains("Paid 5.00M")),
                    "the row does not say what they paid: " + rowTexts(c));
            for (int row = 0; row < 2; row++) {
                openRow(c, row);
                String text = page(c);
                c.check(text.contains("Paid in full"), "the page: " + text);
                noDue(c, "the page", text);
                click(c, starting(c, "< Back"));
            }
            closeMenu(c);
            List<?> hud = hudNow(c);
            c.check(hud.contains("HxFull F7  3/3 done") && hud.contains("HxFullB F7  3/3 done"), "HUD rows: " + hud);
            noDue(c, "the HUD", String.valueOf(hud));
            c.note("3/3 runs, no due text on the list, the page, the HUD or in an alert; HUD " + hud);
            clear(c);
        }
    }

    /** Coins count from a finished trade with the player, both ways and once; they move what is due and survive a restart. */
    private static void trades(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            addCarry(c, "HxTrader", 5, "F7", 270, 1, 5_000_000L);
            long mark = LogTap.mark();
            trade(c, "[MVP+] HxTrader", " + 5M coins", " - 1x Wither Helmet");
            Object t = carry(c, "HxTrader");
            c.check(num(t, "paid") == 5_000_000L, "a 5M trade was not counted as paid: " + t);
            c.check(num(t, "owed") == 0 && num(t, "net") == 5_000_000L, "after 5M: " + t);
            c.check(!logLines(mark, "HxTrader paid you 5.00M").isEmpty(), "no chat line for the 5M");
            record(c, "F7", "HxTrader");
            record(c, "F7", "HxTrader");
            c.check(num(carry(c, "HxTrader"), "owed") == 5_000_000L, "two runs at 5M with 5M paid: " + carry(c, "HxTrader"));

            // Nothing that is not a finished coin trade with them counts, and the first trade never counts twice.
            c.hx().chat(" + 5M coins");
            c.hx().chat("You cancelled the trade!");
            trade(c, "HxTrader", " + 3x Booster Cookie");
            trade(c, "HxOther", " + 9M coins");
            t = carry(c, "HxTrader");
            c.check(num(t, "paid") == 5_000_000L && num(t, "back") == 0 && money(c, "HxTrader") == 1, "counted something else: " + t);

            trade(c, "HxTrader", " - 2M coins");
            t = carry(c, "HxTrader");
            c.check(num(t, "paid") == 5_000_000L && num(t, "back") == 2_000_000L && num(t, "net") == 3_000_000L
                    && num(t, "owed") == 7_000_000L, "2M paid back: " + t);
            c.check(!logLines(mark, "You paid HxTrader back 2.00M").isEmpty(), "no chat line for the 2M paid back");

            // Chat shortens big sums: the payment due, to that rounding, is exactly that payment.
            addCarry(c, "HxRound", 2, "F7", 270, 1, 1_250_000L);
            record(c, "F7", "HxRound");
            trade(c, "HxRound", " + 1.3M coins");
            c.check(num(carry(c, "HxRound"), "paid") == 1_250_000L && num(carry(c, "HxRound"), "owed") == 0,
                    "1.25M due, chat said 1.3M: " + carry(c, "HxRound"));

            run(c, () -> Mod.staticCall(CT, "reloadForTest"));
            c.ctx().waitTicks(3);
            t = carry(c, "HxTrader");
            c.check(num(t, "paid") == 5_000_000L && num(t, "back") == 2_000_000L && num(t, "owed") == 7_000_000L, "after a restart: " + t);
            openMenu(c);
            openRow(c, 0);
            String text = page(c);
            c.check(text.contains("They paid you 5.00M") && text.contains("You paid back 2.00M") && text.contains("Due now: 7.00M")
                    && text.contains("Paid 5.00M, back 2.00M"), "the page: " + text);
            shot(c, "page");
            c.note("5M in, 2M back, net 3M, 7M due after 2 runs, kept over a restart; 1.3M read as the 1.25M due");
            clear(c);
        }
    }

    /** A trade in the hour before the carry is added is its payment; an older one and an earlier carry's coins are not. */
    private static void tradeFirst(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            trade(c, "HxEarly", " + 3M coins");
            trade(c, "HxLate", " + 4M coins");
            addCarry(c, "HxEarly", 3, "F7", 270, 0, 0);
            c.check(num(carry(c, "HxEarly"), "paid") == 3_000_000L, "paid just before they were added: " + carry(c, "HxEarly"));
            run(c, () -> ((JsonObject) Mod.field(CT, "root")).getAsJsonArray("coins").forEach(e -> {
                if (e.getAsJsonObject().get("player").getAsString().equals("HxLate")) {
                    e.getAsJsonObject().addProperty("t", e.getAsJsonObject().get("t").getAsLong() - 61 * 60_000L);
                }
            }));
            addCarry(c, "HxLate", 3, "F7", 270, 0, 0);
            c.check(num(carry(c, "HxLate"), "paid") == 0, "a trade 61 minutes before the add counted: " + carry(c, "HxLate"));

            // Carried again: the new carry starts at zero, the page still knows the total.
            run(c, () -> Mod.staticCall(CT, "remove", "HxEarly", null));
            drain(c);
            addCarry(c, "HxEarly", 2, "F7", 270, 0, 1_000_000L);
            Object again = carry(c, "HxEarly");
            c.check(num(again, "paid") == 1_000_000L, "a second carry took over the first one's coins: " + again);
            openMenu(c);
            openRow(c, 1);
            c.check(page(c).contains("All carries: paid 4.00M, paid back 0, net 4.00M"), "the page: " + page(c));
            c.note("3M before the add counted, 61 minutes old did not, second carry 1M of 4M in all");
            clear(c);
        }
    }

    /** Paid and Paid Back are typed over on the player's page; due follows, and a box being typed in is left alone. */
    private static void byHand(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            addCarry(c, "HxHand", 4, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxHand");
            record(c, "F7", "HxHand");
            openMenu(c);
            openRow(c, 0);
            type(c, "Paid", "7m");
            enter(c);
            Object h = carry(c, "HxHand");
            c.check(num(h, "paid") == 7_000_000L && num(h, "owed") == 3_000_000L, "Paid typed as 7m: " + h);
            c.check(box(c, "Paid").equals("7000000"), "the Paid box after Enter: " + box(c, "Paid"));
            type(c, "Paid Back", "1.5m");
            click(c, starting(c, "Runs")); // leaving the box saves it
            h = carry(c, "HxHand");
            c.check(num(h, "back") == 1_500_000L && num(h, "net") == 5_500_000L && num(h, "owed") == 4_500_000L, "Paid Back typed as 1.5m: " + h);
            c.check(page(c).contains("Paid set by you: +7.00M") && page(c).contains("Paid Back set by you: +1.50M"), "the page: " + page(c));
            type(c, "Paid", "abc");
            enter(c);
            c.check(status(c).startsWith("Paid must be a number") && num(carry(c, "HxHand"), "paid") == 7_000_000L,
                    "a word in Paid: " + status(c) + " " + carry(c, "HxHand"));

            // A trade while the box is being typed in: counted, and the box keeps what was typed.
            type(c, "Paid", "9");
            trade(c, "HxHand", " + 1M coins");
            c.check(num(carry(c, "HxHand"), "paid") == 8_000_000L && box(c, "Paid").equals("9"),
                    "a trade took over the box being typed in: '" + box(c, "Paid") + "' " + carry(c, "HxHand"));
            type(c, "Paid", "6m");
            click(c, starting(c, "Mark Paid")); // the typed 6m counts first, then the 5.00M due payment
            h = carry(c, "HxHand");
            c.check(num(h, "paid") == 11_000_000L && num(h, "owed") == 500_000L, "6m typed, then Mark Paid: " + h);
            click(c, starting(c, "Undo Paid"));
            c.check(num(carry(c, "HxHand"), "paid") == 6_000_000L, "Undo Paid: " + carry(c, "HxHand"));
            shot(c, "page");
            run(c, () -> Mod.staticCall(CT, "reloadForTest"));
            c.check(num(carry(c, "HxHand"), "paid") == 6_000_000L && num(carry(c, "HxHand"), "back") == 1_500_000L,
                    "after a restart: " + carry(c, "HxHand"));
            c.note("Paid and Paid Back typed by hand, due followed: " + carry(c, "HxHand"));
            clear(c);
        }
    }

    /** Mark Paid and the trade that brings those coins count once, whichever comes first; what is over and a later trade count. */
    private static void markPaidTrade(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            addCarry(c, "HxMark", 5, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxMark");
            openMenu(c);
            openRow(c, 0);
            click(c, starting(c, "Mark Paid"));
            paid(c, "HxMark", 5_000_000L, 0, "Mark Paid with 5M due");
            c.check(page(c).contains("Paid set by you: +5.00M"), "the page after Mark Paid: " + page(c));
            long mark = LogTap.mark();
            trade(c, "[MVP+] HxMark", " + 5M coins");
            paid(c, "HxMark", 5_000_000L, 0, "Mark Paid, then the 5M trade");
            c.check(logLines(mark, "HxMark paid you 5.00M").size() == 1, "one chat line for the trade");
            c.check(page(c).contains("They paid you 5.00M") && !page(c).contains("set by you"), "the page after the trade: " + page(c));
            closeMenu(c);
            record(c, "F7", "HxMark");
            trade(c, "HxMark", " + 5M coins");
            paid(c, "HxMark", 10_000_000L, 0, "the trade for the next payment");

            // The trade first: nothing is due then, so Mark Paid adds nothing.
            addCarry(c, "HxAfter", 9, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxAfter");
            trade(c, "HxAfter", " + 5M coins");
            markPaid(c, "HxAfter");
            paid(c, "HxAfter", 5_000_000L, 0, "the trade, then Mark Paid");
            record(c, "F7", "HxAfter");
            c.hx().chat("Trade completed with HxAfter!");
            c.hx().chat(" + 5M coins");
            c.ctx().waitTicks(2);
            markPaid(c, "HxAfter");
            c.ctx().waitTicks(30);
            drain(c);
            paid(c, "HxAfter", 10_000_000L, 0, "Mark Paid in the second after the trade's chat lines");
            record(c, "F7", "HxAfter");
            record(c, "F7", "HxAfter");
            trade(c, "HxAfter", " + 5M coins");
            paid(c, "HxAfter", 15_000_000L, 5_000_000L, "one of two due payments traded");
            markPaid(c, "HxAfter");
            trade(c, "HxAfter", " + 5M coins");
            paid(c, "HxAfter", 20_000_000L, 0, "the other one marked, then traded");

            addCarry(c, "HxMore", 5, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxMore");
            markPaid(c, "HxMore");
            trade(c, "HxMore", " + 12M coins");
            paid(c, "HxMore", 12_000_000L, 0, "5M marked, then a 12M trade");

            addCarry(c, "HxLess", 5, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxLess");
            markPaid(c, "HxLess");
            trade(c, "HxLess", " + 3M coins");
            paid(c, "HxLess", 5_000_000L, 0, "5M marked, then 3M of it traded");
            trade(c, "HxLess", " + 2M coins");
            paid(c, "HxLess", 5_000_000L, 0, "the other 2M traded");
            trade(c, "HxLess", " + 1M coins");
            paid(c, "HxLess", 6_000_000L, 0, "1M on top");
            c.note("mark+trade 5M once, next trade 10M; trade+mark 5M; 5M marked + 12M traded 12M; 5M marked + 3M + 2M 5M, + 1M 6M");
            clear(c);
        }
    }

    /** A typed total, a mark taken back or typed over and one from over an hour ago are not used up; a mark outlives a restart and its carry. */
    private static void markPaidSettled(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            String[] all = {"HxTyped", "HxFixed", "HxUndo", "HxOld", "HxRestart"};
            for (String name : all) {
                addCarry(c, name, 5, "F7", 270, 1, 5_000_000L);
            }
            record(c, "F7", all);
            typePaid(c, "HxTyped", 5_000_000L);
            markPaid(c, "HxFixed");
            typePaid(c, "HxFixed", 0);
            markPaid(c, "HxUndo");
            run(c, () -> Mod.staticCall(CT, "pay", "HxUndo", -1, null));
            markPaid(c, "HxOld");
            run(c, () -> ((JsonObject) Mod.field(CT, "root")).getAsJsonArray("coins").forEach(e -> {
                if (e.getAsJsonObject().get("player").getAsString().equals("HxOld")) {
                    e.getAsJsonObject().addProperty("t", e.getAsJsonObject().get("t").getAsLong() - 61 * 60_000L);
                }
            }));
            markPaid(c, "HxRestart");
            run(c, () -> Mod.staticCall(CT, "reloadForTest"));
            c.ctx().waitTicks(3);
            for (String name : all) {
                paid(c, name, name.equals("HxFixed") || name.equals("HxUndo") ? 0 : 5_000_000L,
                        name.equals("HxFixed") || name.equals("HxUndo") ? 5_000_000L : 0, "before the trades");
                trade(c, name, " + 5M coins");
            }
            paid(c, "HxTyped", 10_000_000L, 0, "5M typed, then a 5M trade");
            paid(c, "HxFixed", 5_000_000L, 0, "Mark Paid, Paid typed as 0, then the trade");
            paid(c, "HxUndo", 5_000_000L, 0, "Mark Paid, Undo Paid, then the trade");
            paid(c, "HxOld", 10_000_000L, 0, "a trade 61 minutes after Mark Paid");
            paid(c, "HxRestart", 5_000_000L, 0, "Mark Paid, a restart, then the trade");

            // Chat says 1.3M for 1.25M: the marked payment, the next one, and one of two that are due.
            addCarry(c, "HxRound", 5, "F7", 270, 1, 1_250_000L);
            record(c, "F7", "HxRound");
            markPaid(c, "HxRound");
            trade(c, "HxRound", " + 1.3M coins");
            paid(c, "HxRound", 1_250_000L, 0, "1.25M marked, chat said 1.3M");
            record(c, "F7", "HxRound");
            record(c, "F7", "HxRound");
            trade(c, "HxRound", " + 1.3M coins");
            paid(c, "HxRound", 2_500_000L, 1_250_000L, "one of two due payments, chat said 1.3M");

            // Remove When Done takes the carry away at Mark Paid; its trade is not a payment for the next carry, what is over is.
            set.with(CFG, "RemoveWhenDone", true);
            addCarry(c, "HxGone", 1, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxGone");
            markPaid(c, "HxGone");
            c.check(carry(c, "HxGone") == null, "still on the list after the last payment: " + carry(c, "HxGone"));
            trade(c, "HxGone", " + 8M coins");
            addCarry(c, "HxGone", 3, "F7", 270, 1, 5_000_000L);
            paid(c, "HxGone", 3_000_000L, 0, "5M marked for the removed carry, an 8M trade, added again");
            c.note("typed 5M + trade 10M; marked and typed over, or undone, + trade 5M; 61 minutes old 10M; over a restart 5M; 1.3M read as 1.25M; removed carry keeps its 5M");
            clear(c);
        }
    }

    /** The rows as he sees them: long and short names, due, paid up front, paid back, finished, at two GUI scales. */
    private static void rows(Session c) {
        int[] old = c.onClient(mc -> new int[]{mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight(), mc.options.guiScale().get()});
        try (Settings set = tracker(c, true, true)) {
            clear(c);
            addCarry(c, "HxLongestName_16", 10, "M7", 300, 2, 5_000_000L);
            trade(c, "HxLongestName_16", " + 5M coins");
            addCarry(c, "HxDone", 2, "F7", 270, 0, 12_000_000L);
            addCarry(c, "HxBack", 5, "E", 0, 0, 0);
            trade(c, "HxBack", " + 10M coins");
            trade(c, "HxBack", " - 2M coins");
            addCarry(c, "HxPlain", 500, "Any", 0, 0, 0);
            addCarry(c, "HxInstallments", 4, "M4", 270, 1, 750_000L);
            for (int i = 0; i < 4; i++) {
                record(c, "M7", "HxLongestName_16");
            }
            record(c, "F7", "HxDone", "HxPlain");
            record(c, "F7", "HxDone", "HxPlain");
            openMenu(c);
            List<?> rows = rowTexts(c);
            for (String want : List.of("HxLongestName_16 M7 S+ 300+ 4/10 runs Due 5.00M Paid 5.00M", "HxDone F7 S 270+ 2/2 runs Paid 12.00M",
                    "HxBack Entrance Any Score 0/5 runs Net 8.00M Paid 10.00M, back 2.00M", "HxPlain Any Floor Any Score 2/500 runs",
                    "HxInstallments M4 S 270+ 0/4 runs Nothing due")) {
                c.check(rows.stream().anyMatch(r -> String.valueOf(r).trim().equals(want)), "no row '" + want + "': " + rows);
            }
            for (int gui : new int[]{2, 4}) {
                c.ctx().getInput().resizeWindow(1920, 1080);
                c.ctx().getInput().setCursorPos(4, 4); // a tooltip would cover the first row
                run(c, () -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.options.guiScale().set(gui);
                    mc.resizeGui();
                });
                shot(c, "list-gui" + gui);
                openRow(c, 0);
                shot(c, "page-gui" + gui);
                click(c, starting(c, "< Back"));
            }
            c.note("rows " + rows);
            clear(c);
        } finally {
            c.ctx().getInput().resizeWindow(old[0], old[1]);
            run(c, () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.options.guiScale().set(old[2]);
                mc.resizeGui();
            });
        }
    }

    /** Show on HUD: one setting on the /carry screen and on the card; on, the HUD shows outside dungeons too, off it never draws. */
    private static void hudSwitch(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            hub(c);
            addCarry(c, "HxHud", 3, "F7", 270, 0, 0);
            openMenu(c);
            AbstractWidget button = starting(c, "Show on HUD");
            c.check("Show on HUD: OFF".equals(label(button)), "the /carry screen's HUD switch: " + label(button));
            closeMenu(c);
            c.check(hudNow(c).isEmpty(), "the HUD drew with Show on HUD off: " + hudNow(c));
            openMenu(c);
            click(c, starting(c, "Show on HUD"));
            c.check("Show on HUD: ON".equals(label(starting(c, "Show on HUD"))), "after the click: " + label(starting(c, "Show on HUD")));
            shot(c, "switches");
            closeMenu(c);
            c.check(hudNow(c).equals(List.of("HxHud F7  0/3 runs")), "the HUD on the hub: " + hudNow(c));
            shot(c, "hud");
            String file = c.onClient(mc -> {
                try {
                    return Files.readString((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-carrytracker.json"));
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            c.check(file.replace(" ", "").contains("\"hud\":true"), "the switch was not saved: " + file);

            // The card's switch is the same setting.
            List<String> card = card(c, null);
            c.check(card.contains("Show on HUD: ON") && card.contains("Finished Alert: OFF"), "the card: " + card);
            card(c, "Show on HUD");
            c.check(hudNow(c).isEmpty(), "the HUD still drew after the card's switch went off: " + hudNow(c));
            openMenu(c);
            c.check("Show on HUD: OFF".equals(label(starting(c, "Show on HUD"))), "the screen after the card: " + label(starting(c, "Show on HUD")));
            c.note("card " + card + "; HUD on the hub only while the switch is on, from either place");
            clear(c);
        }
    }

    /** The Carry Tracker card's rows, colors stripped; the one starting with {@code press} is clicked first. */
    private static List<String> card(Session c, String press) {
        return c.onClient(mc -> {
            Object tab = HxDocDhud1101Cases.newTab("gui.tab.CarryTrackerTab");
            List<?> built = (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 320, (Runnable) () -> { });
            for (Object w : built) {
                if (press != null && label((AbstractWidget) w).startsWith(press)) {
                    Mod.call(w, "press");
                }
            }
            return built.stream().map(w -> label((AbstractWidget) w)).toList();
        });
    }

    /** Finished Alert: once per carry when its last run is done, with what they still owe; you only, never again after a restart. */
    private static void finishedAlert(Session c) {
        try (Settings set = tracker(c, false, false)) {
            clear(c);
            addCarry(c, "HxQuiet", 1, "F7", 270, 0, 0);
            int before = alerts(c);
            record(c, "F7", "HxQuiet");
            c.check(num(carry(c, "HxQuiet"), "done") == 1 && alerts(c) == before, "an alert with Finished Alert off: " + lastAlert(c));

            openMenu(c);
            c.check("Finished Alert: OFF".equals(label(starting(c, "Finished Alert"))), "the /carry screen's alert switch: "
                    + label(starting(c, "Finished Alert")));
            click(c, starting(c, "Finished Alert"));
            closeMenu(c);
            int sounds = c.onClient(mc -> (Integer) Mod.staticCall("util.Alerts", "soundsPlayed"));
            long mark = LogTap.mark();
            addCarry(c, "HxDone", 2, "F7", 270, 0, 0);
            record(c, "F7", "HxDone");
            c.check(alerts(c) == before, "an alert before the last run: " + lastAlert(c));
            record(c, "F7", "HxDone");
            c.check(alerts(c) == before + 1 && lastAlert(c).equals("HxDone is finished: 2/2 runs done."), "at 2/2: " + lastAlert(c));
            c.check(c.onClient(mc -> (Integer) Mod.staticCall("util.Alerts", "soundsPlayed")) == sounds + 1
                    && logLines(mark, "HxDone is finished: 2/2 runs done.").size() == 1, "one sound and one chat line");
            shot(c, "title");

            // The last run taken off and added again, a third run, and the same after a restart: nothing new.
            for (int round = 0; round < 2; round++) {
                run(c, () -> {
                    Mod.staticCall(CT, "adjust", "HxDone", -1, null);
                    Mod.staticCall(CT, "adjust", "HxDone", 1, null);
                });
                drain(c);
                record(c, "F7", "HxDone");
                run(c, () -> {
                    Mod.staticCall(CT, "adjust", "HxDone", -1, null);
                    Mod.staticCall(CT, "reloadForTest");
                });
                c.ctx().waitTicks(3);
            }
            c.check(alerts(c) == before + 1, "the alert came again: " + lastAlert(c));

            addCarry(c, "HxOwes", 2, "F7", 270, 1, 5_000_000L);
            record(c, "F7", "HxOwes");
            c.check(lastAlert(c).equals("HxOwes owes you 5.00M (1/2 runs)"), "the payment reminder: " + lastAlert(c));
            trade(c, "HxOwes", " + 5M coins");
            record(c, "F7", "HxOwes");
            c.check(alerts(c) == before + 3 && lastAlert(c).equals("HxOwes is finished: 2/2 runs done. They still owe you 5.00M."),
                    "finished owing 5M: " + lastAlert(c));

            addCarry(c, "HxTwoA", 1, "F7", 270, 0, 0);
            addCarry(c, "HxTwoB", 1, "F7", 270, 0, 0);
            record(c, "F7", "HxTwoA", "HxTwoB");
            c.check(alerts(c) == before + 4 && lastAlert(c).contains("HxTwoA is finished") && lastAlert(c).contains("HxTwoB is finished"),
                    "two finished in one run: " + (alerts(c) - before) + " alerts, " + lastAlert(c));
            assertNoCommand(c, 10, "p ", "pc", "party", "msg", "tell", "w ", "r ", "whisper");
            c.check(c.events("chat").isEmpty(), "the client sent chat: " + c.events("chat"));
            c.note("one alert per finished carry, none with the switch off or after a restart; nothing sent");
            clear(c);
        }
    }
}
