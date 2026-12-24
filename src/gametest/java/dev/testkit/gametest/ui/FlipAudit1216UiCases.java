package dev.testkit.gametest.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared-record and turn bugs from the 12-16 diff audit (mod branches auditfix-*-1216). Another game on the same PC is
 * played by writing the shared file between this game's steps.
 * <ul>
 * <li>1216-ui-audit-npc-others: another game's NPC sales today, then this game's finished sale proving the count
 *     (atLeast from the start-of-sale count): the other game's coins are counted once, in memory and on disk.</li>
 * <li>1216-ui-audit-flipspeed-preload: the first flip of a session of an item with saved hold history keeps that
 *     history on disk (5 flips stay 5, then 6 once it finishes).</li>
 * <li>1216-ui-audit-hub-priority: Priority = Bazaar while an AH buy holds the menus: the Bazaar command waits, and its
 *     ask holds back the AH side's next buy in the same tick.</li>
 * <li>1216-ui-audit-tradelog-clear: a trade another game logged and this game adopted does not come back after that
 *     game runs /tradelog clear.</li>
 * </ul>
 */
final class FlipAudit1216UiCases {

    private FlipAudit1216UiCases() {
    }

    private static void drain() {
        Mod.staticCall("shared.SharedWriter", "drain", 10_000L);
    }

    private static Path pathOf(UiCase c, String kind) {
        Object k = Mod.field("shared.RecordCatalog", kind);
        return c.onClient(mc -> (Path) Mod.staticCall("shared.SharedRecords", "pathOf", k));
    }

    private static JsonObject read(Path p) throws Exception {
        return Files.exists(p) ? JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject() : new JsonObject();
    }

    private static void write(Path p, JsonObject o) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, o.toString(), StandardCharsets.UTF_8);
    }

    // ---- A

    static void npcOthers(UiCase c) throws Exception {
        String lim = "bazaarflip.BazaarFlipNpcLimit";
        try {
            c.onClient(mc -> Mod.staticCall(lim, "setSoldTodayForTest", 1000.0));
            drain();
            Path p = pathOf(c, "NPC_SOLD");
            JsonObject disk = read(p);
            double own = disk.has("soldCoins") ? disk.get("soldCoins").getAsDouble() : -1;
            c.check(own == 1000.0, "the test count was not saved: disk reads " + disk);
            disk.addProperty("soldCoins", own + 1_000_000.0); // another game sold 1M to the NPC
            write(p, disk);
            c.onClient(mc -> Mod.staticCall(lim, "onSold", 0.0));
            drain();
            double before = c.onClient(mc -> ((Number) Mod.staticCall(lim, "soldToday")).doubleValue());
            c.check(before == 1_001_000.0, "the other game's 1M sale is not seen: count " + before + ", want 1,001,000 - nothing to check");
            // What finishNpcSell does: the count at the sale's start plus what the units that left are worth.
            c.onClient(mc -> Mod.staticCall(lim, "atLeast", before + 5000.0));
            drain();
            double after = c.onClient(mc -> ((Number) Mod.staticCall(lim, "soldToday")).doubleValue());
            double onDisk = read(p).get("soldCoins").getAsDouble();
            c.note("NPC count: before the sale " + before + ", after " + after + ", on disk " + onDisk);
            c.check(after == before + 5000, "after a 5,000 sale the count is " + after + ", want " + (before + 5000)
                    + " (the other game's 1M counted twice)");
            c.check(onDisk == before + 5000, "the shared file reads " + onDisk + ", want " + (before + 5000));
        } finally {
            c.onClient(mc -> Mod.staticCall(lim, "setSoldTodayForTest", 0.0));
            drain();
            // The other game's 1M too: a save only takes this game's own coins back out, and the next case would count it.
            Path p = pathOf(c, "NPC_SOLD");
            JsonObject disk = read(p);
            disk.addProperty("soldCoins", 0.0);
            write(p, disk);
            c.onClient(mc -> Mod.staticCall(lim, "onSold", 0.0));
            drain();
        }
    }

    // ---- B

    static void flipSpeedPreload(UiCase c) throws Exception {
        String fs = "fliphub.FlipSpeed";
        String key = "AUDIT_1216_ITEM";
        Object ah = Mod.enumValue("fliphub.FlipHub$Side", "AH");
        Path p = pathOf(c, "FLIP_SPEED");
        try {
            drain();
            c.onClient(mc -> {
                Mod.staticCall(fs, "resetForTest");
                Mod.setField(fs, "loaded", false); // a fresh session: the history file is not read yet
                Mod.setField(fs, "loading", false);
                return null;
            });
            JsonObject item = new JsonObject();
            item.addProperty("n", 5);
            item.addProperty("h", 10.0);
            item.addProperty("s1", 0);
            item.addProperty("s2", 0);
            item.addProperty("start", 0);
            item.addProperty("seen", System.currentTimeMillis() - 3_600_000L);
            item.addProperty("name", "Audit Item");
            JsonObject side = new JsonObject();
            side.add(key, item);
            JsonObject file = new JsonObject();
            file.add("ah", side);
            file.add("bz", new JsonObject());
            write(p, file);

            c.onClient(mc -> Mod.staticCall(fs, "started", ah, key, "Audit Item"));
            drain();
            boolean running = c.onClient(mc -> (Boolean) Mod.staticCall(fs, "runningForTest", ah, key));
            c.check(running, "the flip never started - the feature never acted");
            JsonObject j = read(p).getAsJsonObject("ah").getAsJsonObject(key);
            c.note("after the first buy of the session: " + j);
            c.check(j.get("n").getAsInt() == 5 && Math.abs(j.get("h").getAsDouble() - 10.0) < 1e-6,
                    "the first buy of the session erased the saved history: n " + j.get("n") + " h " + j.get("h") + ", want 5 and 10");
            c.check(j.get("start").getAsLong() > 0, "the running flip's start is not saved: " + j);

            c.onClient(mc -> Mod.staticCall(fs, "finished", ah, key));
            drain();
            j = read(p).getAsJsonObject("ah").getAsJsonObject(key);
            c.note("after it finished: " + j);
            c.check(j.get("n").getAsInt() == 6, "after the flip finished n is " + j.get("n") + ", want 6");
        } finally {
            c.onClient(mc -> Mod.staticCall(fs, "resetForTest"));
            drain();
        }
    }

    // ---- C

    static void hubPriority(UiCase c) throws Exception {
        String hubCfg = "fliphub.FlipHubConfig";
        String bf = "bazaarflip.BazaarFlipFeature";
        boolean wasAhFirst = (Boolean) Mod.call(Mod.cfg(hubCfg), "isAhFirst");
        Object ah = Mod.enumValue("fliphub.FlipHub$Side", "AH");
        try {
            Mod.set(hubCfg, "setAhFirst", false);
            c.ticks(2);
            Boolean[] r = c.onClient(mc -> {
                if (dev.testkit.compat.McCompat.screen(mc) != null) {
                    return null;
                }
                Mod.staticCall("fliphub.FlipHub", "resetForTest");
                // An AH buy runs: it lends the menus every tick.
                boolean lent = (Boolean) Mod.staticCall(bf, "lendMenus");
                // The Bazaar autopilot wants its next command in the same tick.
                boolean sent = (Boolean) Mod.staticCall(bf, "sendCommand", "bz");
                // The AH macro's next buy asks for its turn.
                boolean ahTurn = (Boolean) Mod.staticCall("fliphub.FlipHub", "myTurn", ah);
                return new Boolean[]{lent, sent, ahTurn};
            });
            c.check(r != null, "a screen is open: the command path under test needs none");
            if (r == null) {
                return;
            }
            c.note("lent " + r[0] + ", Bazaar command sent " + r[1] + ", AH turn " + r[2]);
            c.check(r[0], "an idle Bazaar Flipper did not lend the menus - nothing to check");
            c.check(!r[1], "the Bazaar command went out under the AH buy that holds the menus");
            c.check(!r[2], "Priority = Bazaar: the AH macro's next buy got its turn although Bazaar asked this tick");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall("fliphub.FlipHub", "resetForTest");
                Mod.setField(bf, "waitingTurn", false);
                Mod.setField(bf, "grantedAtMs", 0L);
                Mod.setField(bf, "lentAtMs", 0L);
                return null;
            });
            Mod.set(hubCfg, "setAhFirst", wasAhFirst);
        }
    }

    // ---- D

    private static JsonObject trade(long t, String with) {
        JsonObject e = new JsonObject();
        e.addProperty("t", t);
        e.addProperty("with", with);
        e.add("gave", new JsonArray());
        e.add("got", new JsonArray());
        e.addProperty("gaveValue", 0);
        e.addProperty("gotValue", 0);
        e.addProperty("priced", false);
        return e;
    }

    private static JsonObject log(JsonObject... trades) {
        JsonArray a = new JsonArray();
        for (JsonObject t : trades) {
            a.add(t);
        }
        JsonObject o = new JsonObject();
        o.add("trades", a);
        return o;
    }

    private static List<String> withs(JsonObject o) {
        List<String> out = new ArrayList<>();
        if (o.has("trades")) {
            for (JsonElement e : o.getAsJsonArray("trades")) {
                out.add(e.getAsJsonObject().get("with").getAsString());
            }
        }
        return out;
    }

    private static void trade(UiCase c, String with, String coins) {
        c.onClient(mc -> {
            Mod.staticCall("lowball.TradeLog", "messageForTest", "Trade completed with " + with + "!");
            Mod.staticCall("lowball.TradeLog", "messageForTest", " - " + coins + " coins");
            Mod.staticCall("lowball.TradeLog", "endLinesForTest");
            return null;
        });
    }

    static void tradeLogClear(UiCase c) throws Exception {
        String cfg = "lowball.LowballConfig";
        String tt = "chestvalue.TradeTotalConfig";
        boolean wasLog = (Boolean) Mod.call(Mod.cfg(cfg), "isTradeLog");
        boolean wasTotal = (Boolean) Mod.call(Mod.cfg(tt), "isEnabled");
        Path p = pathOf(c, "TRADE_LOG");
        try {
            Mod.set(tt, "setEnabled", false);
            Mod.set(cfg, "setTradeLog", true);
            Mod.staticCall("lowball.TradeLog", "tradesForTest");
            drain();
            long now = System.currentTimeMillis();
            write(p, log(trade(now - 60_000, "Mine1")));
            Mod.setField("lowball.TradeLog", "root", null); // this game reads the file fresh
            Mod.staticCall("lowball.TradeLog", "tradesForTest");
            // Another game logs a trade.
            write(p, log(trade(now - 60_000, "Mine1"), trade(now - 30_000, "OtherGame")));
            trade(c, "Carl", "1k");
            List<String> adopted = new ArrayList<>();
            JsonArray a = (JsonArray) Mod.staticCall("lowball.TradeLog", "tradesForTest");
            for (JsonElement e : a) {
                adopted.add(e.getAsJsonObject().get("with").getAsString());
            }
            c.note("this game's log after its trade: " + adopted);
            c.check(adopted.contains("OtherGame") && adopted.contains("Carl"),
                    "this game did not save its trade beside the other game's: " + adopted + " - nothing to check");
            // The other game runs /tradelog clear.
            write(p, log());
            c.ticks(2);
            trade(c, "Dave", "2k");
            Mod.staticCall("lowball.TradeLog", "tradesForTest");
            drain();
            List<String> disk = withs(read(p));
            c.note("on disk after the other game's clear and this game's next trade: " + disk);
            c.check(disk.equals(List.of("Dave")), "the cleared log came back: " + disk + ", want [Dave]");
        } finally {
            Mod.set(cfg, "setTradeLog", wasLog);
            Mod.set(tt, "setEnabled", wasTotal);
        }
    }
}
