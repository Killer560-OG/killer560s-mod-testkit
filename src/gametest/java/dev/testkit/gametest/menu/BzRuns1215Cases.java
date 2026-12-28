package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * bzflipruns-1215: the four faults of the owner's live NPC flip session (Insta Buy, sell to the NPC).
 * <ul>
 *   <li>1215-menu-bzflip-npc-sold-line: the sale's done line names the units sold (it read "sold 0").</li>
 *   <li>1215-menu-bzflip-loading-page: a search page whose product still reads "Loading..." is waited on, not an
 *       "unknown menu" stop.</li>
 *   <li>1215-menu-bzflip-bz-retry: a /bz the server never answers is sent once more.</li>
 *   <li>1215-menu-bzflip-ah-turn: Auto Relist asked for mid sale waits for the step to end, runs its cycle, and the
 *       flipper carries on after it (it stopped on "an unexpected menu opened: Auction House").</li>
 *   <li>1222-menu-bzflip-own-screen: chat, his inventory or the mod's menu open while it runs: it waits.</li>
 * </ul>
 */
final class BzRuns1215Cases {

    private static final double EACH = 1_900.0;
    private static final double NPC = 2_400.0;
    /** 1,000,000 / 1.04 (the quote) / 1,900. */
    private static final int FIRST = 506;

    private BzRuns1215Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-bzflip-npc-sold-line", BzRuns1215Cases::soldLine);
        MenuSuite.test(s, "1215-menu-bzflip-loading-page", BzRuns1215Cases::loadingPage);
        MenuSuite.test(s, "1215-menu-bzflip-bz-retry", BzRuns1215Cases::bzRetry);
        MenuSuite.test(s, "1215-menu-bzflip-ah-turn", BzRuns1215Cases::ahTurn);
        MenuSuite.test(s, "1215-menu-bzflip-order-cooldown", BzRuns1215Cases::orderCooldown);
        MenuSuite.test(s, "1222-menu-bzflip-own-screen", BzRuns1215Cases::ownScreen);
    }

    private static AutoCloseable world(Session c) {
        return BazaarFlipCustomCases.world(c, BazaarFlipCustomCases.PUFFER, 5_000, EACH, NPC, 0, 10, false);
    }

    private static JsonObject bazaar() {
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.PUFFER;
        return BazaarFlipCustomCases.bazaar(p, BazaarFlipCustomCases.instant(p, BazaarFlipCustomCases.PUFFER_CUT, EACH,
                "71,680", BazaarFlipCustomCases.Sign.normal(), 3));
    }

    private static void menus(Session c) {
        c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", bazaar()));
        c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(NPC, 0, null)));
    }

    private static void awaitSold(Session c, int units) {
        for (int i = 0; i < 1200 && BazaarFlipCustomCases.sold(c) < units && BazaarFlipCustomCases.running(c); i++) {
            c.ctx().waitTicks(1);
        }
        c.check(BazaarFlipCustomCases.sold(c) >= units, "sold " + BazaarFlipCustomCases.sold(c) + " of " + units
                + ", bought " + BazaarFlipCustomCases.given(c) + ", stopped with " + BazaarFlipCustomCases.stopReason(c)
                + "; clicks " + FlipCroesusCases.allClicks(c) + "; commands " + c.commands());
    }

    static void soldLine(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        try (AutoCloseable w = world(c)) {
            menus(c);
            // Hypixel's Trades menu has empty slots, so the client's own prediction moves a shift-clicked stack up at once.
            JsonObject trades = BazaarFlipCustomCases.trades(NPC, 0, null);
            trades.addProperty("fill", false);
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", trades));
            long mark = LogTap.mark();
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            awaitSold(c, FIRST);
            String[] line = {null};
            for (int i = 0; i < 100 && line[0] == null; i++) {
                c.ctx().waitTicks(1);
                line[0] = LogTap.since(mark).stream().filter(l -> l.contains("Autopilot done: NPC sale of")).findFirst()
                        .orElse(null);
            }
            FlipCroesusCases.requestStop(c);
            c.check(line[0] != null, "no done line for the NPC sale");
            c.check(line[0].endsWith(": sold " + FIRST), "the done line is \"" + line[0] + "\", want ... sold " + FIRST
                    + " (the server sold " + BazaarFlipCustomCases.sold(c) + ")");
            long stacks = FlipCroesusCases.clicksOn(c, "Trades").size();
            c.check(stacks == (FIRST + 63) / 64, "Trades clicks " + stacks + ", want " + (FIRST + 63) / 64);
            c.note("NPC sale of " + FIRST + ": " + stacks + " shift-clicks, done line \""
                    + line[0].substring(line[0].indexOf("Autopilot done")) + "\"");
        }
    }

    static void loadingPage(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String search = BazaarFlipCustomCases.PUFFER.searchTitle();
        try (AutoCloseable w = world(c)) {
            menus(c);
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            // The first /bz page: its product reads "Loading..." (as Hypixel sends it before the prices) for a second.
            ItemStack[] real = {null};
            c.waitUntil("the search page", mc -> {
                if (!(McCompat.screen(mc) instanceof AbstractContainerScreen<?> s) || !s.getTitle().getString().equals(search)
                        || s.getMenu().slots.get(11).getItem().isEmpty()) {
                    return false;
                }
                ItemStack shown = s.getMenu().slots.get(11).getItem();
                real[0] = shown.copy();
                shown.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Uncommon commodity"),
                        Component.literal(""), Component.literal("Loading..."))));
                return true;
            }, 600);
            c.ctx().waitTicks(20);
            c.check(BazaarFlipCustomCases.running(c), "stopped on the loading page: " + BazaarFlipCustomCases.stopReason(c));
            c.check(FlipCroesusCases.clicksOn(c, search).isEmpty(), "clicked the loading page: "
                    + FlipCroesusCases.allClicks(c));
            boolean still = c.onClient(mc -> {
                if (McCompat.screen(mc) instanceof AbstractContainerScreen<?> s && s.getTitle().getString().equals(search)) {
                    s.getMenu().slots.get(11).set(real[0]);
                    return true;
                }
                return false;
            });
            c.check(still, "the loading page was left: " + c.commands());
            awaitSold(c, FIRST);
            FlipCroesusCases.requestStop(c);
            c.note("search page read Loading... for 20 ticks: no click, no stop; then bought and sold " + FIRST);
        }
    }

    static void bzRetry(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        try (AutoCloseable w = world(c)) {
            // No /bz menu yet: the first command opens nothing, as when Hypixel drops it.
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(NPC, 0, null)));
            long mark = LogTap.mark();
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            for (int i = 0; i < 200 && FlipMarket.sent(c, "bz") < 1; i++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipMarket.sent(c, "bz") == 1, "first /bz not sent: " + c.commands());
            c.ctx().waitTicks(20);
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", bazaar()));
            int ticks = 20;
            for (; ticks < 200 && FlipMarket.sent(c, "bz") < 2 && BazaarFlipCustomCases.running(c); ticks++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipMarket.sent(c, "bz") == 2, "/bz sent " + FlipMarket.sent(c, "bz") + " time(s) in " + ticks
                    + " ticks, stopped with " + BazaarFlipCustomCases.stopReason(c));
            c.check(ticks >= 50 && ticks <= 90, "the second /bz came after " + ticks + " ticks, want about 60 (3 s)");
            awaitSold(c, FIRST);
            FlipCroesusCases.requestStop(c);
            c.check(FlipMarket.logged(mark, "sending it once more"), "no retry line in the log");
            c.note("/bz unanswered: sent again after " + ticks + " ticks, then bought and sold " + FIRST);
        }
    }

    /**
     * Hypixel's "Placing orders is on cooldown for up to 1 minute!" in the middle of a cycle: an Insta Buy places no
     * order, so the session keeps selling to the NPC and Insta Buying during the pause (his 07-09 log: one went through
     * 19 s into it). A line that answers an Insta Buy itself, with no order placed before it, holds those back too until
     * the pause is over, and then it buys again by itself.
     */
    static void orderCooldown(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String ap = "bazaarflip.BazaarFlipAutopilot";
        try (AutoCloseable w = world(c)) {
            menus(c);
            long mark = LogTap.mark();
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            for (int i = 0; i < 1200 && FlipCroesusCases.clicksOn(c, "Trades").isEmpty() && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            c.hx().chat("§6[Bazaar] §cPlacing orders is on cooldown for up to 1 minute!");
            awaitSold(c, FIRST);
            for (int i = 0; i < 400 && BazaarFlipCustomCases.given(c) < 2 * FIRST && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            int during = BazaarFlipCustomCases.given(c);
            long left = c.onClient(mc -> (Long) Mod.field(ap, "cooldownUntilMs") - System.currentTimeMillis());
            c.check(BazaarFlipCustomCases.running(c), "stopped on the cooldown: " + BazaarFlipCustomCases.stopReason(c));
            c.check(during >= 2 * FIRST, "no Insta Buy during the cooldown: bought " + during + ", " + left + " ms left");
            c.check(left > 10_000 && left <= 60_000, "the pause has " + left + " ms left: the second buy did not come during it");

            // The line again while an Insta Buy is under way and no order was placed: that trade is what it refused.
            awaitSold(c, during);
            for (int i = 0; i < 1200 && !c.onClient(mc -> buying(ap)) && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            c.check(c.onClient(mc -> buying(ap)), "no third Insta Buy began: " + BazaarFlipCustomCases.stopReason(c));
            c.hx().chat("§6[Bazaar] §cPlacing orders is on cooldown for up to 1 minute!");
            c.ctx().waitTicks(5);
            int before = BazaarFlipCustomCases.given(c);
            c.ctx().waitTicks(160);
            c.check(BazaarFlipCustomCases.running(c), "stopped on the refused Insta Buy: " + BazaarFlipCustomCases.stopReason(c));
            c.check(BazaarFlipCustomCases.given(c) == before, "an Insta Buy ran though the line refused one: " + before + " to "
                    + BazaarFlipCustomCases.given(c));
            // The rest of the minute is skipped: the pause now ends in a second.
            c.ctx().runOnClient(mc -> Mod.setField(ap, "cooldownUntilMs", System.currentTimeMillis() + 1_000L));
            for (int i = 0; i < 600 && BazaarFlipCustomCases.given(c) <= before && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            int given = BazaarFlipCustomCases.given(c);
            String reason = BazaarFlipCustomCases.stopReason(c);
            FlipCroesusCases.requestStop(c);
            c.check(given > before, "no buy after the cooldown: bought " + given + ", stop " + reason);
            c.check(FlipMarket.logged(mark, "order cooldown over"), "no \"cooldown over\" line");
            c.note("order cooldown mid sale: sold and bought again during it (" + during + ", " + left
                    + " ms left); refused mid Insta Buy: waited, then bought again (" + given + ")");
        }
    }

    /**
     * Chat, the mod's menu (each ended a session in his 12-15 logs) or his inventory open while the flipper runs: at its
     * start (Start Both is a button of that menu), in the middle of a step (its /bz sent, nothing opened yet) and between
     * two steps it waits, sending and clicking nothing and leaving the screen open, and carries on once he closes it with
     * the key he always uses.
     */
    static void ownScreen(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        try (AutoCloseable w = world(c)) {
            // No /bz menu yet: the first command opens nothing, so chat can open in the middle of the step.
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(NPC, 0, null)));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, modMenu()));
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            c.ctx().waitTicks(20);
            c.check(BazaarFlipCustomCases.running(c), "started under the mod's menu, it stopped: "
                    + BazaarFlipCustomCases.stopReason(c));
            c.check(FlipMarket.sent(c, "bz") == 0, "it worked under the mod's menu: " + c.commands());
            c.ctx().getInput().pressKey(dev.testkit.compat.McKeys.nat(256));
            for (int i = 0; i < 200 && FlipMarket.sent(c, "bz") < 1; i++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipMarket.sent(c, "bz") == 1, "first /bz not sent: " + c.commands());
            under(c, "mid step", 256, mc -> new ChatScreen("", false), true);
            awaitSold(c, FIRST);
            under(c, "between steps", 256, mc -> new ChatScreen("", false), false);
            awaitSold(c, 2 * FIRST);
            under(c, "between steps", 256, mc -> modMenu(), false);
            awaitSold(c, 3 * FIRST);
            under(c, "between steps", 69, mc -> new InventoryScreen(mc.player), false); // E
            for (int i = 0; i < 600 && BazaarFlipCustomCases.given(c) < 4 * FIRST && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            int given = BazaarFlipCustomCases.given(c);
            String reason = BazaarFlipCustomCases.stopReason(c);
            FlipCroesusCases.requestStop(c);
            c.check(given >= 4 * FIRST, "did not carry on: bought " + given + ", stop " + reason);
            c.note("the mod's menu at the start, chat mid step, then chat, the mod's menu and his inventory between steps: "
                    + "waited under each, bought " + given);
        }
    }

    private static Screen modMenu() {
        try {
            return (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class).newInstance((Object) null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * Opens {@code screen} as he would for 4 s, longer than the flipper's own waits between two steps, then closes it with
     * {@code key} (GLFW). {@code midStep}: at once, and the fake /bz menu is set up just before it closes; else as soon as
     * no step is under way (the unchanged fake purse holds the next buy 2.5 s).
     */
    private static void under(Session c, String when, int key, java.util.function.Function<Minecraft, Screen> screen,
                              boolean midStep) {
        String name = null;
        for (int i = 0; i < 100 && name == null; i++) {
            name = c.onClient(mc -> {
                if (!midStep && (Boolean) Mod.staticCall("bazaarflip.BazaarFlipAutopilot", "midStep")) {
                    return null;
                }
                Screen s = screen.apply(mc);
                McCompat.setScreen(mc, s);
                return s.getClass().getSimpleName();
            });
            if (name == null) {
                c.ctx().waitTicks(1);
            }
        }
        c.check(name != null, "premise: no moment between two steps");
        int commands = c.commands().size();
        int clicks = c.events("menu.click").size();
        c.ctx().waitTicks(80);
        c.check(BazaarFlipCustomCases.running(c), name + " " + when + " stopped it: " + BazaarFlipCustomCases.stopReason(c));
        String now = c.onClient(mc -> McCompat.screen(mc) == null ? "nothing" : McCompat.screen(mc).getClass().getSimpleName());
        c.check(now.equals(name), name + " " + when + " was replaced by " + now);
        c.check(c.commands().size() == commands && c.events("menu.click").size() == clicks, "it worked under " + name + " "
                + when + ": " + c.commands().subList(Math.min(commands, c.commands().size()), c.commands().size()));
        if (midStep) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", bazaar()));
        }
        c.ctx().getInput().pressKey(dev.testkit.compat.McKeys.nat(key));
        c.ctx().waitTicks(2);
        c.check(!name.equals(c.onClient(mc -> McCompat.screen(mc) == null ? "" : McCompat.screen(mc).getClass().getSimpleName())),
                "key " + key + " did not close " + name);
        c.check(BazaarFlipCustomCases.running(c), "closing " + name + " stopped it: " + BazaarFlipCustomCases.stopReason(c));
    }

    /** Whether the autopilot's job under way is an Insta Buy. */
    private static boolean buying(String ap) {
        Object a = Mod.field(ap, "action");
        return a != null && Mod.cls("bazaarflip.autopilot.FlipAction$InstaBuy").isInstance(a);
    }

    static void ahTurn(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !Relist1102MenuCases.newMod(c)) {
            return;
        }
        String relist = "ahflip.AhRelistMacro";
        try (AutoCloseable w = world(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            menus(c);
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
            c.ctx().runOnClient(mc -> Mod.staticCall(relist, "resetForTest"));
            long mark = LogTap.mark();
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            // Mid sale: the Trades menu is open and its first stacks are clicked.
            for (int i = 0; i < 1200 && FlipCroesusCases.clicksOn(c, "Trades").size() < 2 && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            c.check(FlipCroesusCases.clicksOn(c, "Trades").size() >= 2, "the NPC sale never began: "
                    + BazaarFlipCustomCases.stopReason(c));
            c.ctx().runOnClient(mc -> Mod.staticCall(relist, "requestNow"));
            int[] soldAtAh = {-1};
            for (int i = 0; i < 600 && soldAtAh[0] < 0 && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
                if (FlipMarket.sent(c, "ah") > 0) {
                    soldAtAh[0] = BazaarFlipCustomCases.sold(c);
                }
            }
            c.check(soldAtAh[0] >= 0, "Auto Relist never got its turn; flipper " + BazaarFlipCustomCases.stopReason(c)
                    + "; relist " + Relist1102MenuCases.status(c));
            c.check(soldAtAh[0] == FIRST, "/ah went out with " + soldAtAh[0] + " of " + FIRST
                    + " sold: in the middle of the NPC sale");
            c.waitUntil("the relist cycle to finish", mc -> {
                String s = String.valueOf(Mod.staticCall(relist, "statusForTest"));
                return s.contains("|IDLE|") && !s.endsWith("|");
            }, 1200);
            // The flipper carries on: a second Insta Buy after the AH cycle.
            for (int i = 0; i < 900 && BazaarFlipCustomCases.given(c) < 2 * FIRST && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            String stop = BazaarFlipCustomCases.running(c) ? "" : BazaarFlipCustomCases.stopReason(c);
            FlipCroesusCases.requestStop(c);
            c.check(stop.isEmpty(), "the flipper stopped: " + stop);
            c.check(BazaarFlipCustomCases.given(c) >= 2 * FIRST, "no second buy after the AH cycle: bought "
                    + BazaarFlipCustomCases.given(c) + "; commands " + c.commands());
            c.check(!FlipCroesusCases.clicksOn(c, Relist1102MenuCases.AH).isEmpty(), "Auto Relist clicked nothing: "
                    + FlipCroesusCases.allClicks(c));
            c.check(!FlipMarket.logged(mark, "unexpected menu"), "an unexpected-menu line in the log");
            c.note("Auto Relist asked mid sale: /ah after all " + FIRST + " sold, cycle " + Relist1102MenuCases.status(c)
                    + ", then the flipper bought again (" + BazaarFlipCustomCases.given(c) + ")");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(relist, "resetForTest"));
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
        }
    }
}
