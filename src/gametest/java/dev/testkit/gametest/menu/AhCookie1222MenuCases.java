package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * cookie-commands-1222 (killer560, 12-22: "what keeps running commands even though I don't have a booster cookie? It
 * will run a command a couple times with like a second delay"): AH Relist's timed look at Your Bids sent /ah without a
 * Cookie Buff, sent it again every 1.5 s while no page came up, and closed the harp he had opened meanwhile.
 * <ul>
 *   <li>1222-menu-ahrelist-cookie-off: the tab list footer says the Cookie Buff is not active. A due timed look, Relist
 *       Now and the Auction House browser's own /ah button send NO /ah (the log, then chat, say why); with the buff the
 *       same look sends exactly one.</li>
 *   <li>1222-menu-ahrelist-cookie-refused: nothing in the tab list, /ah answered by Hypixel's "You need the Cookie Buff
 *       to use this command!". One /ah only (the old cycle sent the next 1.5 s later), the shared state reads off, Relist
 *       Now sends nothing, and once the tab list shows the buff the next cycle runs.</li>
 *   <li>1222-menu-ahrelist-foreign-menu: /ah brings no page and a menu of his own (a harp, an auction he clicked in
 *       chat) opens while the cycle waits. It is neither clicked nor closed, on the client and on the server, and no
 *       second /ah goes out. 1222-menu-ah-flipper-foreign-menu (Flip1101MenuCases) is the buying macro's.</li>
 *   <li>1222-menu-ahrelist-world-wait: Relist Now right after a real world change sends no /ah in the first 4 s, where
 *       Hypixel answers "You may only use this command after 4s on the server!", then exactly one.</li>
 *   <li>1222-menu-bzflip-cookie-refused: the Bazaar Flipper's /bz is answered by the refusal. It stops and says why
 *       (it sent /bz once more, then stopped on "the Bazaar menu never opened"). The next session, with the buff,
 *       still sends an unanswered /bz a second time.</li>
 *   <li>1223-menu-ahrelist-between-songs (relist-harp-1223): the timed look comes due while his harp is open, three songs in a
 *       row with 1.5 s between them. No /ah goes out between two songs; once he has had no menu open for 5 s, one does.</li>
 * </ul>
 */
final class AhCookie1222MenuCases {

    private static final String MACRO = "ahflip.AhRelistMacro";
    private static final String CFG = "ahflip.AhFlipConfig";
    private static final String COOKIE = "auction.BoosterCookie";
    private static final String REFUSAL = "You need the Cookie Buff to use this command!";
    private static final String REFUSAL_BZ = "You need the Cookie Buff to use this feature!";
    static final String HARP = "Melody \u266B";
    private static final String VIEW = "BIN Auction View";

    private AhCookie1222MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-menu-ahrelist-cookie-off", AhCookie1222MenuCases::cookieOff);
        MenuSuite.test(s, "1222-menu-ahrelist-cookie-refused", AhCookie1222MenuCases::refused);
        MenuSuite.test(s, "1222-menu-ahrelist-foreign-menu", AhCookie1222MenuCases::foreignMenu);
        MenuSuite.test(s, "1222-menu-ahrelist-world-wait", AhCookie1222MenuCases::worldWait);
        MenuSuite.test(s, "1223-menu-ahrelist-between-songs", AhCookie1222MenuCases::betweenSongs);
        MenuSuite.test(s, "1222-menu-bzflip-cookie-refused", AhCookie1222MenuCases::flipperRefused);
    }

    private static boolean legit(Session c) {
        if (!Relist1102MenuCases.newMod(c)) {
            return true;
        }
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the AH Flipper's macros do not exist");
            return true;
        }
        return false;
    }

    /** A main menu with nothing to do on it: one /ah finishes the cycle. */
    private static JsonObject bareMain() {
        return FlipCroesusCases.menu(Relist1102MenuCases.AH, 4,
                Map.of(11, FlipCroesusCases.item("minecraft:gold_block", "§6Browse Auction House")), Map.of());
    }

    private static long ah(Session c) {
        return c.commands().stream().filter(x -> x.equals("ah")).count();
    }

    private static void tab(Session c, String footer) {
        c.hx().tab(List.of("§b§lArea: §7Hub"), null, footer);
        c.ctx().waitTicks(5);
    }

    /** The shared check's cached read, refusal and "already said" list. A jar before the check has none to forget. */
    private static void forget(Minecraft mc) {
        try {
            Mod.staticCall(COOKIE, "forgetForTest");
        } catch (AssertionError | RuntimeException e) {
            // no shared check in this jar
        }
    }

    private static void setUp(Session c, MenuKit.Cfg cfg, JsonObject onAh, String footer) {
        LogTap.install();
        c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", onAh == null ? JsonNull.INSTANCE : onAh));
        tab(c, footer);
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.staticCall(MACRO, "resetForTest");
            forget(mc);
        });
        cfg.set(CFG, "FlipperEnabled", false).set(CFG, "AutoRelist", true);
        c.ctx().waitTicks(10);
    }

    private static void cleanup(Session c, boolean gate) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            Mod.staticCall(MACRO, "resetForTest");
            forget(mc);
            if (McCompat.screen(mc) != null) {
                McCompat.setScreen(mc, null);
            }
        });
        c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
        c.hx().tab(List.of(), null, "");
        MenuKit.reset(c);
    }

    private static void look(Session c) {
        c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "bidsCheckForTest", 0L));
    }

    private static void awaitFirstAh(Session c) {
        for (int i = 0; i < 200 && ah(c) == 0; i++) {
            c.ctx().waitTicks(1);
        }
        c.check(ah(c) == 1, "the timed look should have sent one /ah: " + c.commands());
    }

    private static void waitDone(Session c, int ticks) {
        c.waitUntil("the cycle to finish", mc -> {
            String s = String.valueOf(Mod.staticCall(MACRO, "statusForTest"));
            return s.contains("|IDLE|") && !s.endsWith("|");
        }, ticks);
    }

    private static String cookie(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.staticCall(COOKIE, "state", mc)));
    }

    static void cookieOff(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setUp(c, cfg, bareMain(), BazaarV3Cases.COOKIE_OFF);
            c.check(cookie(c).equals("INACTIVE"), "the tab list's Cookie Buff reads " + cookie(c));
            long mark = LogTap.mark();
            look(c);
            c.ctx().waitTicks(100);
            c.check(ah(c) == 0, "no Cookie Buff, yet the timed look sent /ah: " + c.commands());
            c.check(Relist1102MenuCases.status(c).endsWith("|"), "a cycle ran: " + Relist1102MenuCases.status(c));
            List<String> quiet = LogTap.since(mark);
            c.check(quiet.stream().filter(l -> !l.contains("[CHAT]") && l.contains("No Cookie Buff: /ah is not sent")).count() == 1,
                    "the held-back /ah should be logged once: " + quiet);
            c.check(quiet.stream().noneMatch(l -> l.contains("[CHAT]") && l.contains("Cookie")),
                    "the timed look spoke in chat: " + quiet);

            // By hand: nothing sent either, and chat says why.
            long hand = LogTap.mark();
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "requestNow"));
            c.ctx().waitTicks(40);
            c.check(ah(c) == 0, "Relist Now sent /ah without a Cookie Buff: " + c.commands());
            c.check(LogTap.since(hand).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("No Cookie Buff")),
                    "Relist Now said nothing in chat: " + LogTap.since(hand));
            long button = LogTap.mark();
            browserAh(c);
            c.ctx().waitTicks(10);
            c.check(c.commands().isEmpty(), "the Auction House browser's button sent " + c.commands());
            c.check(LogTap.since(button).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("No Cookie Buff: /ah needs")),
                    "the Auction House browser's button said nothing in chat: " + LogTap.since(button));

            // With the buff the same look runs, with one /ah.
            tab(c, BazaarV3Cases.COOKIE_ON);
            c.check(cookie(c).equals("ACTIVE"), "the tab list's Cookie Buff reads " + cookie(c));
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "resetForTest"));
            look(c);
            waitDone(c, 600);
            String status = Relist1102MenuCases.status(c);
            c.check(ah(c) == 1, "with the Cookie Buff the timed look should send one /ah: " + c.commands());
            c.check(status.startsWith("0|0|false|IDLE|") && status.endsWith("claimed 0, listed 0"), "status " + status);
            browserAh(c);
            c.waitUntil("the browser button's /ah with the buff", mc -> ah(c) == 2, 40);
            c.note("Cookie Buff off: 0 commands on the timed look, Relist Now and the browser's button; on: " + c.commands()
                    + ", " + status);
        } finally {
            cleanup(c, gate);
        }
    }

    /** The Auction House browser's "Hypixel AH" button (Create, Manage and Bids live in Hypixel's own menu). */
    private static void browserAh(Session c) {
        c.ctx().runOnClient(mc -> {
            try {
                Mod.call(Mod.cls("auction.screen.AuctionHouseScreen").getConstructor(Screen.class)
                        .newInstance((Object) null), "openHypixelAh");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    static void refused(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setUp(c, cfg, null, ""); // /ah opens nothing, as when Hypixel refuses it
            look(c);
            awaitFirstAh(c);
            c.hx().call("chat", "text", REFUSAL);
            c.ctx().waitTicks(160); // 8 s: the old cycle sent /ah again every 1.5 s
            String status = Relist1102MenuCases.status(c);
            c.check(ah(c) == 1, "after Hypixel's refusal /ah went out again: " + c.commands());
            c.check(status.contains("|IDLE|") && status.endsWith("no Cookie Buff"), "status " + status);
            boolean off = c.onClient(mc -> (Boolean) Mod.staticCall(COOKIE, "off", false));
            c.check(off, "the refusal did not turn the shared Cookie Buff state off (tab list reads " + cookie(c) + ")");
            Pattern refusal = c.onClient(mc -> Mod.pattern(COOKIE, "REFUSED"));
            c.check(refusal.matcher("You need the Cookie Buff to use this feature!").matches()
                    && refusal.matcher(REFUSAL).matches() && !refusal.matcher("Bob: " + REFUSAL).matches(),
                    "the refusal pattern must take /ah's and /bz's wording, whole line only: " + refusal);

            // Asked again by hand and by the timer: still nothing until the buff is seen.
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "requestNow"));
            look(c);
            c.ctx().waitTicks(60);
            c.check(ah(c) == 1, "a refused /ah was sent again: " + c.commands());

            // The buff comes back: the tab list takes the refusal back and the next cycle runs.
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", bareMain()));
            tab(c, BazaarV3Cases.COOKIE_ON);
            c.waitUntil("the tab list's Cookie Buff to take the refusal back",
                    mc -> !(Boolean) Mod.staticCall(COOKIE, "off", true), 400);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(MACRO, "resetForTest");
                Mod.staticCall(MACRO, "requestNow");
            });
            waitDone(c, 600);
            c.check(ah(c) == 2, "with the buff back one more /ah should go out: " + c.commands());
            c.note("refused: one /ah, state off, none by hand or timer; buff back: " + c.commands() + ", "
                    + Relist1102MenuCases.status(c));
        } finally {
            cleanup(c, gate);
        }
    }

    private static String title(Minecraft mc) {
        return McCompat.screen(mc) instanceof AbstractContainerScreen<?> s ? s.getTitle().getString() : "";
    }

    static void foreignMenu(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setUp(c, cfg, null, "");
            // His own menus, opened while the cycle waits for a page that never comes.
            hisMenu(c, FlipCroesusCases.menu(HARP, 6,
                    Map.of(37, FlipCroesusCases.item("minecraft:white_wool", "§dC")), Map.of()), HARP, 1);
            c.ctx().runOnClient(mc -> {
                mc.player.closeContainer();
                Mod.staticCall(MACRO, "resetForTest");
            });
            c.ctx().waitTicks(10);
            hisMenu(c, FlipCroesusCases.menu(VIEW, 6, Map.of(
                    13, FlipCroesusCases.item("minecraft:paper", "§fSomeone's Thing"),
                    31, FlipCroesusCases.item("minecraft:gold_nugget", "§6Buy Item Right Now", "§7Price: §61,000 coins"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), Map.of()), VIEW, 2);
            c.note("his own \"" + HARP + "\" and \"" + VIEW + "\" stayed open, no click, one /ah each");
        } finally {
            cleanup(c, gate);
        }
    }

    /** One timed look whose /ah brings {@code menu} instead of a page of its own. {@code sent}: /ah so far, after it. */
    private static void hisMenu(Session c, JsonObject menu, String title, int sent) {
        look(c);
        for (int i = 0; i < 200 && ah(c) < sent; i++) {
            c.ctx().waitTicks(1);
        }
        c.check(ah(c) == sent, "the timed look should have sent one /ah: " + c.commands());
        c.hx().call("menu.show", menu);
        c.waitUntil(title + " on the client", mc -> title(mc).equals(title), 60);
        c.ctx().waitTicks(160); // past the settle, the 1.5 s reopen and the 6 s step timeout
        String shown = c.onClient(AhCookie1222MenuCases::title);
        String status = Relist1102MenuCases.status(c);
        c.check(FlipCroesusCases.clicksOn(c, title).isEmpty(), "clicked in his menu: " + FlipCroesusCases.allClicks(c));
        c.check(shown.equals(title), "his own menu was closed: the screen now shows \"" + shown + "\", " + status);
        JsonObject server = c.hx().call("menu.current").getAsJsonObject();
        c.check(server.has("title") && title.equals(server.get("title").getAsString()),
                "the server no longer has his menu open: " + server);
        c.check(ah(c) == sent, "want " + sent + " /ah in all: " + c.commands());
        c.check(status.contains("|false|IDLE|") && status.endsWith("another menu opened"), "status " + status);
    }

    /** Hypixel's "You may only use this command after 4s on the server!". */
    private static final long SERVER_WAIT_MS = 4_000L;

    static void betweenSongs(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setUp(c, cfg, bareMain(), BazaarV3Cases.COOKIE_ON);
            JsonObject harp = FlipCroesusCases.menu(HARP, 6,
                    Map.of(37, FlipCroesusCases.item("minecraft:white_wool", "§dC")), Map.of());
            for (int song = 1; song <= 3; song++) {
                c.hx().call("menu.show", harp);
                c.waitUntil("his harp on the client", mc -> title(mc).equals(HARP), 60);
                look(c);
                c.ctx().waitTicks(20);
                c.ctx().runOnClient(mc -> mc.player.closeContainer());
                c.ctx().waitTicks(30);
                c.check(ah(c) == 0, "/ah went out right after his song " + song + ", before the next: " + c.commands());
            }
            awaitFirstAh(c); // he is done: the look still comes
            waitDone(c, 400);
            c.check(ah(c) == 1, "a second /ah: " + c.commands());
            c.note("no /ah in three gaps between songs, one after the last; " + Relist1102MenuCases.status(c));
        } finally {
            cleanup(c, gate);
        }
    }

    static void worldWait(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String me = c.onClient(mc -> mc.player.getScoreboardName());
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        String home = c.onClient(AhCookie1222MenuCases::world);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setUp(c, cfg, bareMain(), BazaarV3Cases.COOKIE_ON);
            // A loaded floor with air above: without it the client falls where the server does not (GrimAC Simulation).
            c.server().command("execute in minecraft:the_nether run forceload add -16 -16 15 15");
            c.server().command("execute in minecraft:the_nether run fill -3 100 -3 3 100 3 minecraft:stone");
            c.server().command("execute in minecraft:the_nether run fill -3 101 -3 3 104 3 minecraft:air");
            c.server().command("execute in minecraft:the_nether run tp " + me + " 0.5 101 0.5");
            c.waitUntil("the other world", mc -> !world(mc).equals(home), 200);
            long arrived = System.currentTimeMillis(); // the change itself was a tick or two earlier
            c.check(ah(c) == 0, "premise: /ah went out before the world change: " + c.commands());
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "requestNow"));
            for (int i = 0; i < 240 && ah(c) == 0; i++) {
                c.ctx().waitTicks(1);
            }
            long after = System.currentTimeMillis() - arrived;
            c.check(ah(c) == 1, "want one /ah once the server takes commands, " + after + " ms on: " + c.commands());
            c.check(after >= SERVER_WAIT_MS, "/ah went out " + after + " ms after the world change (Hypixel refuses it for "
                    + SERVER_WAIT_MS + " ms)");
            waitDone(c, 400);
            c.check(ah(c) == 1, "a second /ah: " + c.commands());
            c.note("/ah " + after + " ms after the world change, once; " + Relist1102MenuCases.status(c));
        } finally {
            cleanup(c, gate);
            String back = String.format(Locale.ROOT, "execute in minecraft:overworld run tp %s %.2f %.2f %.2f", me, at[0], at[1], at[2]);
            for (int i = 0; i < 5 && !home(c, home, at); i++) { // the client can miss the tp after a dimension change
                c.server().command(back);
                for (int t = 0; t < 60 && !home(c, home, at); t++) {
                    c.ctx().waitTicks(1);
                }
            }
            c.ctx().waitTicks(20);
        }
        c.check(home(c, home, at), "not back where the case began");
    }

    private static String world(Minecraft mc) {
        return mc.level == null ? "" : mc.level.dimension().toString();
    }

    private static boolean home(Session c, String home, double[] at) {
        return c.onClient(mc -> world(mc).equals(home) && mc.player != null && Math.abs(mc.player.getX() - at[0]) < 2
                && Math.abs(mc.player.getZ() - at[2]) < 2);
    }

    static void flipperRefused(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        double npc = 2_400.0;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, BazaarFlipCustomCases.PUFFER, 5_000, 1_900.0, npc, 0, 10, false)) {
            c.ctx().runOnClient(AhCookie1222MenuCases::forget);
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            for (int i = 0; i < 200 && FlipMarket.sent(c, "bz") < 1; i++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipMarket.sent(c, "bz") == 1, "first /bz not sent: " + c.commands());
            c.hx().call("chat", "text", REFUSAL_BZ); // the tab list still shows the buff, as when it just ran out
            c.ctx().waitTicks(140);
            String why = BazaarFlipCustomCases.stopReason(c);
            c.check(FlipMarket.sent(c, "bz") == 1, "after Hypixel's refusal /bz went out again: " + c.commands());
            c.check(!BazaarFlipCustomCases.running(c) && why.contains("Cookie Buff ran out"), "still running or stopped with: " + why);
            // It stopped where the second /bz was due: the next session has a second one of its own.
            c.ctx().runOnClient(AhCookie1222MenuCases::forget);
            refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "second start refused: " + refusal);
            for (int i = 0; i < 200 && FlipMarket.sent(c, "bz") < 3; i++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipMarket.sent(c, "bz") == 3, "the next session sent its unanswered /bz only once: " + c.commands()
                    + ", stopped with " + BazaarFlipCustomCases.stopReason(c));
            FlipCroesusCases.requestStop(c);
            c.note("/bz refused: sent once, stopped with \"" + why + "\"; the next session sent its own twice");
        } finally {
            c.ctx().runOnClient(AhCookie1222MenuCases::forget);
        }
    }
}
