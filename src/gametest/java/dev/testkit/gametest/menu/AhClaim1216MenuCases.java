package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ahclaim-1216: Auto Relist on the Auction House as recorded on Hypixel (12-15): the main menu's Bids button reads
 * "Manage Bids" (slot 13), it opens "Your Bids" (3 rows) whose "Claim All" (slot 21) closes the menu and says
 * "You claimed X from Y's auction!" per item.
 * <ul>
 *   <li>1216-menu-ahclaim-managebids: three bought flips sit in Your Bids (two the macro bought, one bought by hand off a
 *       flip line: only its "You purchased" chat line says so). One cycle claims 3 and lists 3 at their flip prices.</li>
 *   <li>1216-menu-ahclaim-nobids: the Bids button opens nothing (nothing bid on): the cycle moves on to Manage Auctions
 *       and ends clean, not failed.</li>
 *   <li>1216-menu-ahclaim-same-{click,swap,use}: the first case with his own action in the ticks of the automated clicks.</li>
 * </ul>
 */
final class AhClaim1216MenuCases {

    private static final String MACRO = "ahflip.AhRelistMacro";
    private static final String CFG = "ahflip.AhFlipConfig";
    private static final String KEY_A = "TK_CLAIM_A";
    private static final String KEY_B = "TK_CLAIM_B";

    private AhClaim1216MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-menu-ahclaim-managebids", c -> manageBids(c, null));
        MenuSuite.test(s, "1216-menu-ahclaim-nobids", AhClaim1216MenuCases::noBids);
        MenuSuite.test(s, "1216-menu-ahclaim-same-click", c -> manageBids(c, SameTick.Act.SCREEN_CLICK));
        MenuSuite.test(s, "1216-menu-ahclaim-same-swap", c -> manageBids(c, SameTick.Act.SWAP));
        MenuSuite.test(s, "1216-menu-ahclaim-same-use", c -> manageBids(c, SameTick.Act.USE));
    }

    /** Hypixel's main menu as recorded; a null page leaves its button without an answer. */
    private static JsonObject mainMenu(JsonObject bids, JsonObject manage) {
        Map<Integer, JsonObject> slots = new HashMap<>();
        Map<Integer, JsonObject> on = new HashMap<>();
        slots.put(11, FlipCroesusCases.item("minecraft:gold_block", "§6Auctions Browser"));
        slots.put(13, FlipCroesusCases.item("minecraft:golden_carrot", "§aManage Bids"));
        slots.put(15, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aManage Auctions"));
        slots.put(31, FlipCroesusCases.item("minecraft:barrier", "§cClose"));
        slots.put(32, FlipCroesusCases.item("minecraft:map", "§aAuction Stats"));
        if (bids != null) {
            on.put(13, FlipCroesusCases.open(bids));
        }
        on.put(15, FlipCroesusCases.open(manage));
        return FlipCroesusCases.menu(Relist1102MenuCases.AH, 4, slots, on);
    }

    /** Manage Auctions with nothing listed, whose Create Auction runs one whole listing (price sign, create, confirm). */
    private static JsonObject manageWithCreate() {
        JsonObject confirm = FlipCroesusCases.menu("Confirm BIN Auction", 3, Map.of(
                11, FlipCroesusCases.item("minecraft:green_terracotta", "§aConfirm"),
                15, FlipCroesusCases.item("minecraft:red_terracotta", "§cCancel")),
                Map.of(11, FlipCroesusCases.closeWith("BIN Auction started for Paper!")));
        JsonObject priced = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item price: §6{price} coins"),
                29, FlipCroesusCases.item("minecraft:green_terracotta", "§aCreate BIN Auction")),
                Map.of(29, FlipCroesusCases.open(confirm)));
        priced.addProperty("listSlot", 13);
        priced.addProperty("keepListed", true);
        JsonObject sign = new JsonObject();
        JsonArray lines = new JsonArray();
        lines.add("");
        lines.add("^^^^^^^^^^^^^^^");
        lines.add("Your auction");
        lines.add("starting bid");
        sign.add("lines", lines);
        sign.add("then", priced);
        JsonObject signAction = new JsonObject();
        signAction.add("sign", sign);
        JsonObject create = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                13, FlipCroesusCases.item("minecraft:stone_button", "§eClick an item in your inventory!"),
                31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item price: §60 coins"),
                29, FlipCroesusCases.item("minecraft:red_terracotta", "§cCreate BIN Auction")),
                Map.of(31, signAction));
        create.addProperty("listSlot", 13);
        return FlipCroesusCases.menu("Manage Auctions", 3, Map.of(
                22, FlipCroesusCases.item("minecraft:arrow", "§aGo Back"),
                24, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aCreate Auction")),
                Map.of(24, FlipCroesusCases.open(create)));
    }

    private static boolean skip(Session c) {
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
        c.waitUntil("the cycle to finish", mc -> {
            String s = String.valueOf(Mod.staticCall(MACRO, "statusForTest"));
            return s.contains("|IDLE|") && !s.endsWith("|");
        }, ticks);
    }

    private static void cleanup(Session c, boolean gate) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            Mod.staticCall(MACRO, "resetForTest");
            Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
            if (McCompat.screen(mc) != null) {
                McCompat.setScreen(mc, null);
            }
        });
        c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
        c.server().command("clear @a");
        MenuKit.reset(c);
    }

    static void manageBids(Session c, SameTick.Act act) throws Exception {
        if (skip(c)) {
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        SameTick tick = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            // Unstackable, as Hypixel's items are: two buys of one item are two listings.
            String a = Relist1102MenuCases.stack(KEY_A).replace("[", "[minecraft:max_stack_size=1,");
            String b = Relist1102MenuCases.stack(KEY_B).replace("[", "[minecraft:max_stack_size=1,");
            // After Claim All: nothing left to claim, the Bids button answers nothing.
            JsonObject mainAfter = mainMenu(null, manageWithCreate());
            JsonArray said = new JsonArray();
            said.add("You claimed Paper from [MVP+] Alice's auction!");
            said.add("You claimed Paper from [MVP+] Alice's auction!");
            said.add("You claimed Scroll from Bob's auction!");
            JsonObject claimAll = new JsonObject();
            claimAll.addProperty("close", true);
            claimAll.add("chat", said);
            JsonArray give = new JsonArray();
            give.add(FlipCroesusCases.item(a, "§5Paper"));
            give.add(FlipCroesusCases.item(a, "§5Paper"));
            give.add(FlipCroesusCases.item(b, "§5Scroll"));
            claimAll.add("give", give);
            Relist1102MenuCases.rebind(claimAll, mainAfter);
            // Your Bids as recorded: the entries from slot 10, Claim All at 21, Go Back at 22. No status lore.
            JsonObject bids = FlipCroesusCases.menu("Your Bids", 3, Map.of(
                    10, FlipCroesusCases.item(a, "§5Paper"),
                    11, FlipCroesusCases.item(a, "§5Paper"),
                    12, FlipCroesusCases.item(b, "§5Scroll"),
                    21, FlipCroesusCases.item("minecraft:cauldron", "§aClaim All"),
                    22, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(21, claimAll));
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", mainMenu(bids, manageWithCreate())));

            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(MACRO, "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
            });
            cfg.set(CFG, "CopierUndercut", 1L).set(CFG, "CopierOwnPrice", true).set(CFG, "MinSellPrice", 0L)
                    .set(CFG, "FlipperEnabled", false).set(CFG, "AutoRelist", false);
            // The flipper announced the Scroll; he bought it by hand (only the chat line says so).
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "offeredForTest", KEY_B, "Scroll", 7_000L));
            c.server().command("tellraw @a [{\"text\":\"You purchased \",\"color\":\"yellow\"},{\"text\":\"Scroll \",\"color\":\"dark_purple\"},"
                    + "{\"text\":\"for \",\"color\":\"yellow\"},{\"text\":\"1,000 coins\",\"color\":\"gold\"},{\"text\":\"!\",\"color\":\"yellow\"}]");
            c.ctx().waitTicks(20);
            if (act != null) {
                tick = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            }
            c.ctx().runOnClient(mc -> {
                // What the buying macro leaves after two buys of one item.
                Mod.staticCall("ahflip.AhPriceCopier", "remember", KEY_A, 5_000L);
                Mod.staticCall(MACRO, "noteBoughtForTest", KEY_A, "Paper");
                Mod.staticCall(MACRO, "noteBoughtForTest", KEY_A, "Paper");
            });
            cfg.set(CFG, "AutoRelist", true);
            c.waitUntil("the cycle to start by itself", mc -> (Boolean) Mod.staticCall(MACRO, "isRunning"), 200);
            waitDone(c, 3600);

            String status = Relist1102MenuCases.status(c);
            List<String> typed = new ArrayList<>(Relist1102MenuCases.signLines(c));
            List<String> listed = new ArrayList<>();
            for (JsonObject e : c.events("menu.list")) {
                listed.add(e.get("skyblockId").getAsString());
            }
            typed.sort(null);
            listed.sort(null);
            List<Integer> onMain = FlipCroesusCases.clicksOn(c, Relist1102MenuCases.AH);
            boolean strict = act != SameTick.Act.SCREEN_CLICK; // his own click also lands on the pages
            c.note("cycle: " + status + "; put up " + listed + " at " + typed + "; clicks " + FlipCroesusCases.allClicks(c)
                    + "; commands " + c.commands());
            c.check(status.startsWith("3|3|false|IDLE|") && status.endsWith("claimed 3, listed 3"), "status " + status);
            c.check(strict ? !onMain.isEmpty() && onMain.get(0) == 13 : onMain.contains(13),
                    "Manage Bids (slot 13) is the first click on the main menu: " + onMain);
            c.check(!strict || onMain.stream().filter(s -> s == 13).count() == 1,
                    "Your Bids is opened once (Claim All took everything): " + onMain);
            c.check(FlipCroesusCases.clicksOn(c, "Your Bids").stream().filter(s -> s == 21).count() == 1,
                    "Claim All (slot 21) clicks on Your Bids: " + FlipCroesusCases.clicksOn(c, "Your Bids"));
            c.check(listed.equals(List.of(KEY_A, KEY_A, KEY_B)), "items put up " + listed);
            c.check(typed.equals(List.of("4999", "4999", "6999")), "prices typed " + typed + " (flip price - 1)");
            boolean empty = c.onClient(mc -> mc.player.getInventory().countItem(Items.PAPER) == 0);
            c.check(empty, "a claimed item was left in the inventory");
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1 || act != null,
                    "more than one automated click in a tick: " + MenuKit.cadence(c));
            if (tick != null) {
                SameTick.judge(c, tick, "ah claim " + act, SameTick.Expect.SHARE);
                tick = null;
            }
        } finally {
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

    static void noBids(Session c) throws Exception {
        if (skip(c)) {
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", mainMenu(null, manageWithCreate())));
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(MACRO, "resetForTest");
            });
            cfg.set(CFG, "FlipperEnabled", false).set(CFG, "AutoRelist", true);
            c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "requestNow"));
            c.waitUntil("the cycle to start", mc -> (Boolean) Mod.staticCall(MACRO, "isRunning"), 200);
            waitDone(c, 1200);
            String status = Relist1102MenuCases.status(c);
            List<Integer> onMain = FlipCroesusCases.clicksOn(c, Relist1102MenuCases.AH);
            c.note("cycle: " + status + "; clicks " + FlipCroesusCases.allClicks(c) + "; commands " + c.commands());
            c.check(status.startsWith("0|0|false|IDLE|") && status.endsWith("claimed 0, listed 0"), "status " + status);
            c.check(onMain.equals(List.of(13, 15)), "want Manage Bids once, then Manage Auctions: " + onMain);
            c.check(c.commands().stream().filter(cmd -> cmd.equals("ah")).count() == 1, "want /ah once: " + c.commands());
        } finally {
            cleanup(c, gate);
        }
    }
}
