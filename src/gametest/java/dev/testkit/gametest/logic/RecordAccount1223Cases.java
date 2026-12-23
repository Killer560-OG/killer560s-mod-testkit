package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * 1223-logic-*-account of carrytracker-account-1223: the in-game account switcher. Each account's records stay its own: what
 * the first account has in memory, or still waiting on the writer, never lands in the second one's file, and the first
 * account finds its own whole on the way back. All run on the client thread, where the switcher runs.
 */
final class RecordAccount1223Cases {
    private static final String RECORDS = "shared.SharedRecords";
    private static final String CATALOG = "shared.RecordCatalog";
    private static final String WRITER = "shared.SharedWriter";
    private static final String CARRY = "carrytracker.CarryTracker";
    private static final String TRADES = "lowball.TradeLog";
    private static final String NPC = "bazaarflip.BazaarFlipNpcLimit";
    private static final String CHOCOLATE = "chocolatefactory.CfData";
    private static final String GUILD = "partyinvites.GuildMembers";
    private static final String NAMES = "players.PlayerNames";

    private RecordAccount1223Cases() {
    }

    /** Two accounts' carries, a run each way at the switch. */
    static void carry(LogicCase c) throws Exception {
        User first = Minecraft.getInstance().getUser();
        Path a = path("CARRY");
        Path b = null;
        try {
            Mod.staticCall(CARRY, "warm", (Object) null);
            drain();
            addCarry(c, "ZzAlpha");
            played("ZzAlpha");
            played("ZzAlpha");
            drain();
            c.check("the first account's carry counts its runs", carries().equals(Map.of("ZzAlpha", 2L)), "carries " + carries());

            signIn(second());
            drain();
            b = path("CARRY");
            c.check("the second account shows its own carries", !a.equals(b) && carries().isEmpty(), "carries " + carries());
            addCarry(c, "ZzBravo");
            played("ZzBravo", "ZzAlpha"); // the first account's customer plays along: not carried by this account
            drain();
            c.check("the second account's file holds its own carries", counts(b).equals(Map.of("zzbravo", 1L)), "in the file: " + counts(b));
            c.check("the first account's file did not move", counts(a).equals(Map.of("zzalpha", 2L)), "in the file: " + counts(a));

            CountDownLatch hold = holdWriter();
            played("ZzBravo"); // saved only after the way back
            signIn(first);
            hold.countDown();
            drain();
            c.check("a run waiting at the switch counts for the account that played it", counts(b).equals(Map.of("zzbravo", 2L)),
                    "in the second account's file: " + counts(b));
            c.check("the first account has its own back", carries().equals(Map.of("ZzAlpha", 2L)) && counts(a).equals(Map.of("zzalpha", 2L)),
                    "carries " + carries() + ", in the file: " + counts(a));
            played("ZzAlpha");
            drain();
            c.check("and goes on counting", counts(a).equals(Map.of("zzalpha", 3L)), "in the file: " + counts(a));
        } finally {
            signIn(first);
            Mod.staticCall(CARRY, "remove", "ZzAlpha", null);
            Mod.staticCall(CARRY, "remove", "ZzBravo", null);
            drain();
            if (b != null) {
                Files.deleteIfExists(b);
            }
        }
    }

    /** The last trades before the switch: one still waiting on the writer, one whose lines had not ended; and an auction sale of a bought item. */
    static void tradeLog(LogicCase c) throws Exception {
        User first = Minecraft.getInstance().getUser();
        String cfg = "lowball.LowballConfig";
        boolean was = (Boolean) Mod.call(Mod.cfg(cfg), "isTradeLog");
        Path a = path("TRADE_LOG");
        byte[] before = Files.exists(a) ? Files.readAllBytes(a) : "{}".getBytes(StandardCharsets.UTF_8);
        Path b = null;
        try {
            Mod.set(cfg, "setTradeLog", true);
            traded("ZzSaved", true, "1x Zz Blade");
            drain();
            c.check("a trade is logged", partners(a).contains("ZzSaved"), "partners " + partners(a));

            CountDownLatch hold = holdWriter();
            traded("ZzWaiting", true);
            auctioned("Zz Blade", "990,000");
            traded("ZzOpen", false);
            signIn(second());
            b = path("TRADE_LOG");
            hold.countDown();
            Mod.staticCall(TRADES, "endLinesForTest"); // the second account's first action bar
            traded("ZzOther", true);
            auctioned("Zz Blade", "880,000"); // no trade of this account holds one
            drain();
            c.check("the second account's log holds its own trades", !a.equals(b) && partners(b).equals(Set.of("ZzOther")), "partners " + partners(b));
            c.check("the first account's log has all of its trades", partners(a).containsAll(Set.of("ZzSaved", "ZzWaiting", "ZzOpen"))
                    && !partners(a).contains("ZzOther"), "partners " + partners(a));
            c.check("a sale waiting at the switch is written onto its own account's trade", soldFor(a, "ZzSaved") == 990_000L,
                    "sold for " + soldFor(a, "ZzSaved"));
            c.check("the second account's sale is matched against its own trades alone", unmatched(b).equals(Set.of("Zz Blade"))
                    && !unmatched(a).contains("Zz Blade"), "unmatched " + unmatched(b) + ", in the first account's log " + unmatched(a));
            signIn(first);
            JsonArray shown = (JsonArray) Mod.staticCall(TRADES, "tradesForTest");
            c.check("/tradelog reads the first account's again", names(shown, "with").contains("ZzOpen") && !names(shown, "with").contains("ZzOther"),
                    "partners " + names(shown, "with"));
        } finally {
            signIn(first);
            Mod.set(cfg, "setTradeLog", was);
            drain();
            Files.write(a, before);
            if (b != null) {
                Files.deleteIfExists(b);
            }
            Mod.setField(TRADES, "root", null); // read afresh
        }
    }

    /** The daily NPC limit is each account's own, also on the way back. */
    static void npcSold(LogicCase c) throws Exception {
        User first = Minecraft.getInstance().getUser();
        Path a = path("NPC_SOLD");
        Path b = null;
        try {
            Mod.staticCall(NPC, "setSoldTodayForTest", 50_000_000.0);
            drain();
            signIn(second());
            b = path("NPC_SOLD");
            Mod.staticCall(NPC, "setSoldTodayForTest", 100_000_000.0);
            drain();
            c.check("both accounts have sold", sold(a) == 50_000_000.0 && sold(b) == 100_000_000.0, "in the files: " + sold(a) + ", " + sold(b));

            signIn(first);
            double back = soldToday();
            drain();
            c.check("the first account's sales still count after the way back", back == 50_000_000.0 && soldToday() == 50_000_000.0
                    && sold(a) == 50_000_000.0, "count " + back + ", then " + soldToday() + ", in the file: " + sold(a));

            CountDownLatch hold = holdWriter();
            Mod.staticCall(NPC, "onSold", 1_000_000.0);
            signIn(second());
            hold.countDown();
            drain();
            soldToday();
            drain();
            c.check("a sale waiting at the switch goes to the account that sold", sold(a) == 51_000_000.0 && sold(b) == 100_000_000.0
                    && soldToday() == 100_000_000.0, "in the files: " + sold(a) + ", " + sold(b) + ", count " + soldToday());
        } finally {
            signIn(first);
            Mod.staticCall(NPC, "setSoldTodayForTest", 0.0);
            drain();
            if (b != null) {
                Files.deleteIfExists(b);
            }
        }
    }

    /** A stray caught in the last second before the switch. */
    static void chocolate(LogicCase c) throws Exception {
        User first = Minecraft.getInstance().getUser();
        Path a = path("CHOCOLATE");
        Path b = null;
        try {
            strays().put("ZzSwitch", 3L);
            Mod.staticCall(CHOCOLATE, "changed");
            signIn(second());
            b = path("CHOCOLATE");
            c.check("the second account has its own strays", !strays().containsKey("ZzSwitch"), "strays " + strays());
            strays().put("ZzOther", 1L);
            Mod.staticCall(CHOCOLATE, "changed");
            Mod.staticCall(CHOCOLATE, "save");
            drain();
            c.check("a stray not yet saved goes to the account that caught it", inFile(a).contains("ZzSwitch") && !inFile(a).contains("ZzOther"),
                    "in the first account's file: " + inFile(a));
            c.check("the second account's file holds its own", inFile(b).equals(Set.of("ZzOther")), "in the file: " + inFile(b));
        } finally {
            signIn(first);
            strays().remove("ZzSwitch");
            Mod.staticCall(CHOCOLATE, "changed");
            Mod.staticCall(CHOCOLATE, "save");
            drain();
            if (b != null) {
                Files.deleteIfExists(b);
            }
        }
    }

    /** The relay names no guild member, and Mojang answers one id every 0.6 s: names still arrive after a switch. */
    static void guildList(LogicCase c) throws Exception {
        User first = Minecraft.getInstance().getUser();
        UUID stays = UUID.fromString("a1a1a1a1-0000-4000-8000-000000001223");
        UUID late = UUID.fromString("c3c3c3c3-0000-4000-8000-000000001223");
        CountDownLatch gate = new CountDownLatch(1);
        HttpServer mojang = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        mojang.createContext("/", ex -> {
            boolean second = ex.getRequestURI().getPath().endsWith(hex(late));
            if (second) {
                try {
                    gate.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            }
            byte[] body = ("{\"id\":\"x\",\"name\":\"" + (second ? "ZzLateGuildie" : "ZzGuildie") + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        mojang.start();
        String property = Mod.field("util.ModNet", "PROPERTY_PREFIX") + "mojang";
        String was = System.getProperty(property);
        Path b = null;
        try {
            System.setProperty(property, "http://127.0.0.1:" + mojang.getAddress().getPort());
            Mod.setField("util.MojangBudget", "connectAtMs", 0L);
            Mod.setField("util.MojangBudget", "backoffUntilMs", 0L);
            Mod.staticCall(GUILD, "applyApi", guild(stays));
            named(stays);
            c.check("a member's name joins the list when it arrives", inGuild("ZzGuildie"), "guild list " + Mod.field(GUILD, "MEMBERS"));

            Mod.staticCall(GUILD, "applyApi", guild(late));
            signIn(second());
            b = path("GUILD_LIST");
            Mod.staticCall(GUILD, "contains", "ZzNobody"); // the second account's list is read
            gate.countDown();
            named(late);
            drain();
            c.eq("the late name did arrive", "ZzLateGuildie", Mod.staticCall(NAMES, "nameFor", late));
            Set<String> saved = names(read(b).getAsJsonArray("members"), "name");
            c.check("a name arriving after the switch stays off the second account's list", !inGuild("ZzLateGuildie") && !saved.contains("zzlateguildie"),
                    "guild list " + Mod.field(GUILD, "MEMBERS") + ", in the file: " + saved);
        } finally {
            gate.countDown();
            if (was == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, was);
            }
            mojang.stop(0);
            signIn(first);
            Files.deleteIfExists(path("GUILD_LIST"));
            if (b != null) {
                Files.deleteIfExists(b);
            }
            Mod.staticCall(GUILD, "clearForTest");
        }
    }

    // ---- the switch --------------------------------------------------------------------------------------------------

    private static User second() {
        return new User("TkBravo", UUID.fromString("b2b2b2b2-0000-4000-8000-000000001223"), "0", Optional.empty(), Optional.empty());
    }

    /** What AccountApplier does as far as the records go: another signed-in user, then the notice. */
    private static void signIn(User user) throws ReflectiveOperationException {
        Field f = Minecraft.class.getDeclaredField("user");
        f.setAccessible(true);
        if (f.get(Minecraft.getInstance()) != user) {
            f.set(Minecraft.getInstance(), user);
            Mod.staticCall(RECORDS, "accountChanged");
        }
    }

    // ---- the features ------------------------------------------------------------------------------------------------

    private static void addCarry(LogicCase c, String name) {
        Object why = Mod.staticCall(CARRY, "add", name, 9, "F7", 0, 0, 0L, null);
        c.check(name + " is added", why == null, "refused: " + why);
        drain();
    }

    /** A finished F7 with {@code party}; the log keys a run by its time, so never two in one millisecond. */
    private static void played(String... party) throws InterruptedException {
        Mod.staticCall(CARRY, "recordForTest", "F7", 302_000L, 301, List.of(party), true);
        Thread.sleep(5);
    }

    private static Map<String, Long> carries() {
        Map<String, Long> out = new java.util.TreeMap<>();
        for (Object x : (List<?>) Mod.staticCall(CARRY, "carries")) {
            out.put((String) Mod.call(x, "name"), ((Number) Mod.call(x, "done")).longValue());
        }
        return out;
    }

    /** Runs done per carried player in the file; a carry without a run reads 0. */
    private static Map<String, Long> counts(Path p) throws IOException {
        Map<String, Long> out = new java.util.TreeMap<>();
        JsonObject o = read(p);
        for (String map : List.of("carries", "counts")) {
            if (o.has(map)) {
                o.getAsJsonObject(map).entrySet().forEach(e -> out.merge(e.getKey(),
                        e.getValue().isJsonPrimitive() ? e.getValue().getAsLong() : 0L, Long::sum));
            }
        }
        return out;
    }

    private static void traded(String with, boolean ended, String... got) {
        Mod.staticCall(TRADES, "messageForTest", "Trade completed with " + with + "!");
        for (String item : got) {
            Mod.staticCall(TRADES, "messageForTest", " + " + item);
        }
        Mod.staticCall(TRADES, "messageForTest", " - 1,223 coins");
        if (ended) {
            Mod.staticCall(TRADES, "endLinesForTest");
        }
    }

    private static void auctioned(String item, String coins) {
        Mod.staticCall(TRADES, "messageForTest", "You collected " + coins + " coins from selling " + item + " to ZzBuyer in an auction!");
    }

    /** What the first item of the trade with {@code with} sold for in the file, 0 while it is unsold. */
    private static long soldFor(Path p, String with) throws IOException {
        for (JsonElement e : read(p).getAsJsonArray("trades")) {
            JsonObject t = e.getAsJsonObject();
            if (t.get("with").getAsString().equals(with) && t.has("soldFor")) {
                return t.getAsJsonObject("soldFor").get("0").getAsLong();
            }
        }
        return 0;
    }

    private static Set<String> unmatched(Path p) throws IOException {
        return names(read(p).getAsJsonArray("unmatched"), "item");
    }

    private static Set<String> partners(Path p) throws IOException {
        return names(read(p).getAsJsonArray("trades"), "with");
    }

    private static double soldToday() {
        return ((Number) Mod.staticCall(NPC, "soldToday")).doubleValue();
    }

    private static double sold(Path p) throws IOException {
        JsonObject o = read(p);
        return o.has("soldCoins") ? o.get("soldCoins").getAsDouble() : -1;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> strays() {
        return (Map<String, Long>) Mod.field(Mod.staticCall(CHOCOLATE, "get"), "strayCount");
    }

    private static Set<String> inFile(Path p) throws IOException {
        JsonObject o = read(p);
        return o.has("strayCount") ? o.getAsJsonObject("strayCount").keySet() : Set.of();
    }

    private static JsonObject guild(UUID member) {
        return JsonParser.parseString("{\"guild\":{\"members\":[{\"uuid\":\"" + hex(member) + "\",\"rank\":\"Member\"}]}}").getAsJsonObject();
    }

    private static boolean inGuild(String name) {
        return (Boolean) Mod.staticCall(GUILD, "contains", name);
    }

    /** Runs the client's queued tasks until {@code id}'s lookup has ended and its callback has run. */
    private static void named(UUID id) {
        Collection<?> inFlight = (Collection<?>) Mod.field(NAMES, "IN_FLIGHT_UUID");
        serve(() -> !inFlight.contains(id), 15_000L);
        serve(() -> false, 300L);
    }

    private static void serve(BooleanSupplier until, long ms) {
        long end = System.currentTimeMillis() + ms;
        Minecraft.getInstance().managedBlock(() -> until.getAsBoolean() || System.currentTimeMillis() > end);
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------

    private static String hex(UUID id) {
        return id.toString().replace("-", "");
    }

    private static Set<String> names(JsonArray a, String field) {
        Set<String> out = new TreeSet<>();
        if (a != null) {
            for (JsonElement e : a) {
                out.add(e.getAsJsonObject().get(field).getAsString());
            }
        }
        return out;
    }

    private static Path path(String kind) {
        return (Path) Mod.staticCall(RECORDS, "pathOf", Mod.field(CATALOG, kind));
    }

    /** What is queued from here on runs once the latch opens: a slow disk, or another game holding the file. */
    private static CountDownLatch holdWriter() {
        CountDownLatch hold = new CountDownLatch(1);
        Mod.staticCall(WRITER, "submit", (Runnable) () -> {
            try {
                hold.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        return hold;
    }

    private static void drain() {
        Mod.staticCall(WRITER, "drain", 30000L);
    }

    private static JsonObject read(Path p) throws IOException {
        return Files.exists(p) ? JsonParser.parseString(Files.readString(p)).getAsJsonObject() : new JsonObject();
    }
}
