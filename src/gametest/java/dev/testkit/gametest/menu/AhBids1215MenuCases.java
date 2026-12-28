package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ahflip-bids-1215: a flip the AH Flipper bought that lands in Your Bids is collected from there.
 * Hypixel's real Your Bids lore was never recorded: the fake entries carry only what the macro reads (the bought item's
 * key, a "Status: Sold!" line, or lore saying ended! / claim / collect), so these cases prove the flow, not Hypixel's wording.
 * <ul>
 *   <li>1215-menu-ahbids-claim: Auto Relist OFF, the buying macro bought a flip. The cycle starts by itself, opens
 *       /ah, View Bids, collects the flip (its lore has NO status line: it is known by what the macro bought), then a
 *       second won entry ("Status: Sold!"), opens an entry with nothing to collect only once, and never touches
 *       Manage Auctions.</li>
 *   <li>1215-menu-ahbids-timed: Auto Relist ON with nothing known to do: nothing runs until the timed look at Your Bids
 *       is due, then it collects a won entry.</li>
 *   <li>1224-menu-ahbids-moved: the server moves him for 3 s from the moment Your Bids opens, so the mod's gate holds every
 *       click. The won flip is still collected in that cycle; it used to give up once 30 held tries were counted as clicks.</li>
 *   <li>1215-menu-ahbids-same-{click,swap,use}: the claim case with his own container click, hotbar swap or right click
 *       in the ticks of the automated clicks (SameTick); the harness fails any GrimAC flag.</li>
 * </ul>
 */
final class AhBids1215MenuCases {

    private static final String MACRO = "ahflip.AhRelistMacro";
    private static final String CFG = "ahflip.AhFlipConfig";
    private static final String KEY = "TK_BIDS_FLIP";

    private AhBids1215MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-ahbids-claim", c -> claim(c, null));
        MenuSuite.test(s, "1215-menu-ahbids-timed", AhBids1215MenuCases::timed);
        MenuSuite.test(s, "1224-menu-ahbids-moved", AhBids1215MenuCases::moved);
        MenuSuite.test(s, "1215-menu-ahbids-same-click", c -> claim(c, SameTick.Act.SCREEN_CLICK));
        MenuSuite.test(s, "1215-menu-ahbids-same-swap", c -> claim(c, SameTick.Act.SWAP));
        MenuSuite.test(s, "1215-menu-ahbids-same-use", c -> claim(c, SameTick.Act.USE));
        // grim-sametick-gaps-1222: the clicks around a teleport, and /ah with his hotbar key, right click or left click in its tick
        for (String how : List.of("tp", "swap", "use", "attack")) {
            MenuSuite.test(s, "1222-menu-ahrelist-same-" + how, c -> claim(c, null, how));
        }
    }

    private static JsonObject goBackCloses() {
        JsonObject close = new JsonObject();
        close.addProperty("close", true);
        return close;
    }

    private static JsonObject bidsPage(Map<Integer, JsonObject> entries, Map<Integer, JsonObject> on) {
        Map<Integer, JsonObject> slots = new HashMap<>(entries);
        Map<Integer, JsonObject> actions = new HashMap<>(on);
        slots.put(49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back"));
        actions.put(49, goBackCloses());
        return FlipCroesusCases.menu("Your Bids", 6, slots, actions);
    }

    /** A BIN Auction View whose Collect Auction closes it, gives the item and makes the next /ah open {@code next}. */
    private static JsonObject view(String stack, String name, JsonObject next) {
        JsonObject collect = Relist1102MenuCases.rebind(FlipCroesusCases.closeWith("You claimed " + name + " from Alice's auction!"), next);
        JsonArray give = new JsonArray();
        give.add(FlipCroesusCases.item(stack, "§f" + name));
        collect.add("give", give);
        return FlipCroesusCases.menu("BIN Auction View", 6, Map.of(
                13, FlipCroesusCases.item(stack, "§f" + name),
                31, FlipCroesusCases.item("minecraft:gold_nugget", "§6Collect Auction", "§7This item is yours!"),
                49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                Map.of(31, collect));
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

    private static void waitDone(Session c, int ticks) throws Exception {
        c.waitUntil("the cycle to finish", mc -> cycleOver(), ticks);
    }

    private static boolean cycleOver() {
        String s = String.valueOf(Mod.staticCall(MACRO, "statusForTest"));
        return s.contains("|IDLE|") && !s.endsWith("|");
    }

    private static void cleanup(Session c, boolean gate) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            Mod.staticCall(MACRO, "resetForTest");
            if (McCompat.screen(mc) != null) {
                McCompat.setScreen(mc, null);
            }
        });
        c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
        c.server().command("clear @a");
        MenuKit.reset(c);
    }

    static void claim(Session c, SameTick.Act act) throws Exception {
        claim(c, act, null);
    }

    /** {@code how} (1222-menu-ahrelist-same-*): his own action beside the macro's, see {@link SameTickActs#menuRound}. */
    static void claim(Session c, SameTick.Act act, String how) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        SameTick tick = null;
        SameTickActs.Round round = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            String flip = Relist1102MenuCases.stack(KEY);
            // Third /ah: only an ended entry with nothing to collect is left; it may be opened once.
            JsonObject deadView = FlipCroesusCases.menu("Auction View", 6, Map.of(
                    13, FlipCroesusCases.item("minecraft:stick", "§fLost Stick"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), Map.of(49, goBackCloses()));
            JsonObject lost = FlipCroesusCases.item("minecraft:stick", "§fLost Stick", "§7Top bid: §6500 coins", "§7Ends in: §cEnded!");
            JsonObject bids3 = bidsPage(Map.of(12, lost), Map.of(12, FlipCroesusCases.open(deadView)));
            JsonObject main3 = Relist1102MenuCases.mainMenu(bids3, bids3);
            // Second /ah: a won entry Hypixel marks "Status: Sold!".
            JsonObject sold = FlipCroesusCases.item("minecraft:feather", "§fWon Feather", "§7Seller: §bAlice", "", "§7Status: §aSold!");
            JsonObject bids2 = bidsPage(Map.of(11, sold, 12, lost),
                    Map.of(11, FlipCroesusCases.open(view("minecraft:feather", "Won Feather", main3))));
            JsonObject main2 = Relist1102MenuCases.mainMenu(bids2, bids3);
            // First /ah: the flip the macro bought, with no status line at all.
            JsonObject won = FlipCroesusCases.item(flip, "§fPaper", "§7Seller: §bAlice", "§7Buy it now: §61,000 coins", "", "§eClick to inspect!");
            JsonObject bids1 = bidsPage(Map.of(10, won, 11, sold, 12, lost),
                    Map.of(10, FlipCroesusCases.open(view(flip, "Paper", main2))));
            JsonObject main1 = Relist1102MenuCases.mainMenu(bids1, bids3);
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", main1));

            cfg.set(CFG, "MaxBuyPrice", 1L).set(CFG, "AutoRelist", false).set(CFG, "FlipperEnabled", true);
            if (act != null) {
                tick = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            }
            if (how != null) {
                round = SameTickActs.menuRound(c, how);
            }
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(MACRO, "resetForTest");
                Mod.staticCall(MACRO, "noteBoughtForTest", KEY, "Paper"); // what the buying macro leaves after a buy
            });
            if (round != null) {
                round.until("the first listing page clicked", mc -> !c.events("menu.click").isEmpty(), 600);
                if ("tp".equals(how)) {
                    round.until("the relist cycle over", mc -> cycleOver(), 2400);
                }
                round.judgeMenu("AH relist, his " + how);
            }
            waitDone(c, 2400);
            String status = Relist1102MenuCases.status(c);
            List<Integer> onBids = FlipCroesusCases.clicksOn(c, "Your Bids");
            boolean strict = act != SameTick.Act.SCREEN_CLICK; // his own click also lands on the pages
            c.note("cycle: " + status + "; clicks " + FlipCroesusCases.allClicks(c) + "; commands " + c.commands());
            c.check(status.startsWith("0|2|false|IDLE|") && status.endsWith("claimed 2, listed 0"), "status " + status);
            c.check(onBids.contains(10), "the bought flip (no status line) was never clicked on Your Bids: " + onBids);
            c.check(onBids.contains(11), "the Sold! entry was never clicked on Your Bids: " + onBids);
            c.check(onBids.stream().filter(s -> s == 12).count() == 1, "the entry with nothing to collect should be opened once: " + onBids);
            c.check(FlipCroesusCases.clicksOn(c, "BIN Auction View").stream().filter(s -> s == 31).count() == 2,
                    "Collect Auction clicks " + FlipCroesusCases.clicksOn(c, "BIN Auction View"));
            c.check(!strict || FlipCroesusCases.clicksOn(c, "Auction House").stream().allMatch(s -> s == 13),
                    "Auto Relist is off: only View Bids may be clicked on the main page: " + FlipCroesusCases.clicksOn(c, "Auction House"));
            c.check(FlipCroesusCases.clicksOn(c, "Manage Auctions").isEmpty(), "Manage Auctions was clicked with Auto Relist off");
            c.check(c.commands().stream().filter(cmd -> cmd.equals("ah")).count() == 4, "want /ah four times: " + c.commands());
            boolean got = c.onClient(mc -> mc.player.getInventory().countItem(Items.PAPER) == 1
                    && mc.player.getInventory().countItem(Items.FEATHER) == 1);
            c.check(got, "the two collected items are not in the inventory");
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1 || act != null,
                    "more than one automated click in a tick: " + MenuKit.cadence(c));
            if (tick != null) {
                SameTick.judge(c, tick, "ah bids " + act, SameTick.Expect.SHARE);
                tick = null;
            }
        } finally {
            if (round != null) {
                round.close();
            }
            if (tick != null) {
                SameTick t = tick;
                c.onClient(mc -> {
                    t.close();
                    return null;
                });
            }
            cleanup(c, gate);
        }
    }

    static void moved(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            String flip = Relist1102MenuCases.stack(KEY);
            JsonObject none = bidsPage(Map.of(), Map.of());
            JsonObject won = FlipCroesusCases.item(flip, "§fPaper", "§7Seller: §bAlice", "§7Buy it now: §61,000 coins", "", "§eClick to inspect!");
            JsonObject bids = bidsPage(Map.of(10, won), Map.of(10, FlipCroesusCases.open(view(flip, "Paper",
                    Relist1102MenuCases.mainMenu(none, none)))));
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", Relist1102MenuCases.mainMenu(bids, none)));

            cfg.set(CFG, "MaxBuyPrice", 1L).set(CFG, "AutoRelist", false).set(CFG, "FlipperEnabled", true);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(MACRO, "resetForTest");
                Mod.staticCall(MACRO, "noteBoughtForTest", KEY, "Paper");
            });
            for (int i = 0; i < 1200 && !FlipCroesusCases.clicksOn(c, "Auction House").contains(13); i++) {
                c.ctx().waitTicks(1);
            }
            for (int i = 0; i < 64; i++) {
                if (i % 4 == 0) {
                    MenuSuite.stand(c, i % 8 == 0 ? 5 : -5);
                }
                c.ctx().waitTicks(1);
            }
            List<Integer> meanwhile = FlipCroesusCases.clicksOn(c, "Your Bids");
            c.check(meanwhile.isEmpty(), "premise: clicked " + meanwhile + " on Your Bids while he was being moved");
            waitDone(c, 1200);
            String status = Relist1102MenuCases.status(c);
            c.note("moved for 64 ticks: " + status + "; clicks " + FlipCroesusCases.allClicks(c));
            c.check(status.startsWith("0|1|false|IDLE|") && status.endsWith("claimed 1, listed 0"), "the server moved him for 3 s as"
                    + " Your Bids opened, and the cycle ended with " + status);
            c.check(FlipCroesusCases.clicksOn(c, "Your Bids").equals(List.of(10)), "clicks on Your Bids "
                    + FlipCroesusCases.clicksOn(c, "Your Bids") + ", want the won flip once");
            c.check(c.onClient(mc -> mc.player.getInventory().countItem(Items.PAPER)) == 1, "the flip is not in the inventory");
        } finally {
            cleanup(c, gate);
            MenuSuite.stand(c, 0);
        }
    }

    static void timed(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            JsonObject manageEmpty = FlipCroesusCases.menu("Manage Auctions", 6, Map.of(
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), new HashMap<>());
            JsonObject bidsEmpty = bidsPage(Map.of(), Map.of());
            JsonObject mainDone = Relist1102MenuCases.mainMenu(bidsEmpty, manageEmpty);
            JsonObject sold = FlipCroesusCases.item("minecraft:feather", "§fWon Feather", "§7Seller: §bAlice", "", "§7Status: §aSold!");
            JsonObject bids = bidsPage(Map.of(10, sold), Map.of(10, FlipCroesusCases.open(view("minecraft:feather", "Won Feather", mainDone))));
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", Relist1102MenuCases.mainMenu(bids, manageEmpty)));

            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(MACRO, "resetForTest");
            });
            cfg.set(CFG, "FlipperEnabled", false).set(CFG, "AutoRelist", true);
            c.ctx().waitTicks(60);
            c.check(!c.commands().contains("ah") && Relist1102MenuCases.status(c).endsWith("|"),
                    "a cycle ran with nothing known and no timed look due: " + Relist1102MenuCases.status(c) + " " + c.commands());
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "bidsCheckForTest", 0L));
            waitDone(c, 1600);
            String status = Relist1102MenuCases.status(c);
            c.note("timed look: " + status + "; clicks " + FlipCroesusCases.allClicks(c) + "; commands " + c.commands());
            c.check(status.startsWith("0|1|false|IDLE|") && status.endsWith("claimed 1, listed 0"), "status " + status);
            c.check(FlipCroesusCases.clicksOn(c, "Your Bids").contains(10), "Your Bids clicks " + FlipCroesusCases.clicksOn(c, "Your Bids"));
            c.check(FlipCroesusCases.clicksOn(c, "BIN Auction View").equals(List.of(31)),
                    "BIN Auction View clicks " + FlipCroesusCases.clicksOn(c, "BIN Auction View"));
            boolean got = c.onClient(mc -> mc.player.getInventory().countItem(Items.FEATHER) == 1);
            c.check(got, "the collected item is not in the inventory");
        } finally {
            cleanup(c, gate);
        }
    }
}
