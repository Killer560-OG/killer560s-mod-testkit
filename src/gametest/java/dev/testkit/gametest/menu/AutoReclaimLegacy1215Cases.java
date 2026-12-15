package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ui.AutoReclaim1117UiCases;

import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * reclaim-legacy-1215 (`200-menu-session:,1215-menu-reclaim-legacy-book`): a Chance IV Enchanted Book whose lore sends it
 * to /legacytrades (the lore of the book /reclaim refused) sits in the inventory and on an Ender Chest page next to real
 * matches. "Reclaim All" must reclaim the real matches (two claims) and never pull the legacy book or put it in the
 * Reclaim Menu; Auto Reclaim counts both books for its /legacytrades notice and Auto Sell gives them no sellable identity.
 */
final class AutoReclaimLegacy1215Cases {

    private static final String CFG = AutoReclaim1117UiCases.CFG;
    private static final String MENU = "autoreclaim.ReclaimMenu";
    private static final String ACC = "minecraft:golden_apple[custom_data={id:\"R_ACC\",rarity_upgrades:1},"
            + "lore=[{text:\"VERY SPECIAL ACCESSORY\",italic:false}]]";
    private static final String BOOK = "minecraft:enchanted_book[custom_data={id:\"R_BOOK\",enchantments:{chance:3}},"
            + "lore=[{text:\"EPIC\",italic:false}]]";
    private static final String[] LORE = {"Combinable in Anvil", "", "Chance IV", "",
            "This book has an enchantment that is", "no longer supported, and can be", "exchanged in your Legacy Trades",
            "menu, accessed through", "/legacytrades.", "", "* Co-op Soulbound *", "COMMON"};

    private AutoReclaimLegacy1215Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-reclaim-legacy-book", AutoReclaimLegacy1215Cases::run);
        MenuSuite.test(s, "1215-menu-reclaim-protected-bow", AutoReclaimLegacy1215Cases::protectedBow);
    }

    /** The book as a give string: the command line is yellow inside red text, as Hypixel sends it. */
    private static String legacyGive() {
        StringBuilder sb = new StringBuilder("minecraft:enchanted_book[custom_data={id:\"ENCHANTED_BOOK\",enchantments:{chance:4}},lore=[");
        for (int i = 0; i < LORE.length; i++) {
            sb.append(i > 0 ? "," : "").append(LORE[i].startsWith("/")
                    ? "{text:\"/legacytrades\",color:\"yellow\",italic:false,extra:[{text:\".\",color:\"red\"}]}"
                    : "{text:\"" + LORE[i] + "\",color:\"red\",italic:false}");
        }
        return sb.append("]]").toString();
    }

    private static ItemStack legacyStack() {
        ItemStack s = new ItemStack(Items.ENCHANTED_BOOK);
        CompoundTag t = new CompoundTag();
        t.putString("id", "ENCHANTED_BOOK");
        CompoundTag e = new CompoundTag();
        e.putInt("chance", 4);
        t.put("enchantments", e);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        List<Component> lore = new ArrayList<>();
        for (String line : LORE) {
            lore.add(Component.literal(line));
        }
        s.set(DataComponents.LORE, new ItemLore(lore));
        return s;
    }

    private static int count(Session c, String type, String id) {
        int n = 0;
        for (JsonObject e : c.events(type)) {
            if (id == null || id.equals(e.get("skyblockId").getAsString())) {
                n++;
            }
        }
        return n;
    }

    private static final String BOW_NAME = "Spiritual Spirit Shortbow ✪✪✪✪";
    private static final String BOW = "minecraft:bow[custom_data={id:\"ITEM_SPIRIT_BOW\",upgrade_level:4,"
            + "uuid:\"e5b272a9-0000-4040-a0d9-2c1ddc87bfe3\",enchantments:{chance:4,power:6}},custom_name={text:\"" + BOW_NAME
            + "\",italic:false},lore=[{text:\"This item can be reclaimed! Use\",italic:false},{text:\"/reclaim to take back what's\","
            + "italic:false},{text:\"rightfully yours!\",italic:false},{text:\"LEGENDARY DUNGEON BOW\",italic:false}]]";

    private static ItemStack bowStack() {
        ItemStack s = new ItemStack(Items.BOW);
        CompoundTag t = new CompoundTag();
        t.putString("id", "ITEM_SPIRIT_BOW");
        t.putInt("upgrade_level", 4);
        t.putString("uuid", "e5b272a9-0000-4040-a0d9-2c1ddc87bfe3");
        CompoundTag e = new CompoundTag();
        e.putInt("chance", 4);
        e.putInt("power", 6);
        t.put("enchantments", e);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(BOW_NAME));
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("This item can be reclaimed! Use"),
                Component.literal("/reclaim to take back what's"), Component.literal("rightfully yours!"),
                Component.literal("LEGENDARY DUNGEON BOW"))));
        return s;
    }

    /** Opens the Reclaim Menu, presses Reclaim All and serves Ender Chest page 1 ({@code live}) when the run asks for it;
     *  returns {opened ? 1 : 0, ended ? 1 : 0, pulled, reclaimed, refused}. */
    private static int[] reclaimAll(Session c, String accept, Map<Integer, String> live, Map<Integer, String> after) throws Exception {
        c.hx().stub(null, "enderchest", "backpack", "accessories");
        c.hx().call("menu.onCommand", "name", "reclaim", "menu", MenuKit.obj("{\"title\":\"Reclaim Menu\",\"rows\":6,"
                + "\"reclaim\":true,\"accept\":[" + accept + "],\"slots\":{\"49\":{\"item\":\"minecraft:barrier\","
                + "\"name\":\"Close\"}}}"));
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand("reclaim"));
        MenuKit.awaitScreen(c, "Reclaim Menu", 80);
        c.ctx().waitTicks(3);
        long since = c.hx().head();
        boolean eaten = !c.onClient(mc -> {
            int[] b = (int[]) Mod.staticCall("autoreclaim.ReclaimButtons", "boxForTest", 1);
            if (b == null) {
                throw new AssertionError("Reclaim All is not shown");
            }
            var s = dev.testkit.compat.McCompat.screen(mc);
            return ScreenMouseEvents.allowMouseClick(s).invoker().allowMouseClick(s, new MouseButtonEvent(
                    b[0] + b[2] / 2.0, b[1] + b[3] / 2.0, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)));
        });
        c.check(eaten, "the click on Reclaim All was not consumed");
        boolean opened = false;
        boolean ended = false;
        long served = 0;
        for (int i = 0; i < 1200 && !ended; i++) {
            c.ctx().waitTicks(1);
            long asked = c.hx().commands(since).stream().filter(cmd -> cmd.startsWith("enderchest 1")).count();
            if (asked > served) { // the first opening holds the items, the put-back opening what the run left there
                c.hx().menu("Ender Chest (1/9)", 6, served == 0 ? live : after, "storage");
                served = asked;
                opened = true;
            }
            ended = i > 5 && !c.onClient(mc -> (Boolean) Mod.staticCall(MENU, "isRunning"));
        }
        c.ctx().waitTicks(5);
        int[] counts = c.onClient(mc -> (int[]) Mod.staticCall(MENU, "counts"));
        c.note("commands " + c.hx().commands(since) + "; puts " + count(c, "reclaim.put", null) + ", claims "
                + count(c, "reclaim.claim", null) + "; pulled " + counts[0] + ", reclaimed " + counts[1] + ", refused " + counts[2]);
        return new int[]{opened ? 1 : 0, ended ? 1 : 0, counts[0], counts[1], counts[2]};
    }

    private static void cachePage(Session c, Object cache, String key, Map<Integer, ItemStack> stacks) {
        c.ctx().runOnClient(mc -> {
            List<ItemStack> page = new ArrayList<>();
            for (int i = 0; i < 45; i++) {
                page.add(stacks.getOrDefault(i, ItemStack.EMPTY));
            }
            Mod.call(cache, "put", key, page);
        });
    }

    private static void finish(Session c, Object cache, String key) {
        c.hx().call("menu.onCommand", "name", "reclaim", "menu", null);
        c.ctx().runOnClient(mc -> Mod.call(cache, "put", key, new ArrayList<ItemStack>()));
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
    }

    private static void run(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the Reclaim Menu buttons do not exist");
            return;
        }
        String key = c.onClient(mc -> (String) Mod.staticCall(Mod.storagePages(), "storageKeyForTitle", "Ender Chest (1/9)"));
        Object cache = c.onClient(mc -> Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"));
        String legacy = legacyGive();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "PullAndReclaim", true);
            c.hx().give(0, ACC);
            c.hx().give(2, "minecraft:stone_sword[custom_data={id:\"R_PLAIN\"}]");
            c.hx().give(4, legacy);
            c.waitUntil("the stacks", mc -> mc.player.getInventory().getItem(0).is(Items.GOLDEN_APPLE)
                    && mc.player.getInventory().getItem(2).is(Items.STONE_SWORD)
                    && mc.player.getInventory().getItem(4).is(Items.ENCHANTED_BOOK), 60);
            cachePage(c, cache, key, Map.of(3, c.onClient(mc -> AutoReclaim1117UiCases.stack(Items.ENCHANTED_BOOK, "R_BOOK", 0, "EPIC", "chance")),
                    5, c.onClient(mc -> legacyStack())));
            int[] r = reclaimAll(c, "\"R_ACC\",\"R_BOOK\"", Map.of(0, "minecraft:black_stained_glass_pane", 12, BOOK, 14, legacy),
                    Map.of(0, "minecraft:black_stained_glass_pane", 14, legacy));
            int claims = count(c, "reclaim.claim", null);
            int legacyPuts = count(c, "reclaim.put", "ENCHANTED_BOOK");
            c.check(r[1] == 1, "the run never ended");
            // The feature acted: the page was walked and both real matches were claimed.
            c.check(r[0] == 1 && count(c, "reclaim.put", "R_ACC") >= 1 && count(c, "reclaim.put", "R_BOOK") >= 1 && claims == 2,
                    "want the inventory item and the pulled Chance III book claimed; claims " + claims);
            c.check(legacyPuts == 0, "the Legacy Trades book was put in the Reclaim Menu " + legacyPuts + " time(s)");
            c.check(r[2] == 1 && r[4] == 0, "want 1 pulled (the Chance III book) and 0 refused; pulled " + r[2] + ", refused " + r[4]);
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(4).is(Items.ENCHANTED_BOOK)), "the inventory's Legacy Trades book moved");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall("autoreclaim.AutoReclaimFeature", "legacyCount")) == 2,
                    "the /legacytrades notice does not count both books");
            c.check("LEGACY_TRADE_ITEM".equals(c.onClient(mc -> (String) Mod.staticCall("autosell.AutoSellFeature", "identityOf",
                    mc.player.getInventory().getItem(4)))), "Auto Sell gives the Legacy Trades book a sellable identity");
        } finally {
            finish(c, cache, key);
        }
    }

    /** 1215-menu-reclaim-protected-bow: a starred bow with the old Chance enchantment and Hypixel's "can be reclaimed" lore
     *  sits on a storage page while Item Protect's Protect Starred is on. Reclaim All must still pull and reclaim it. */
    private static void protectedBow(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the Reclaim Menu buttons do not exist");
            return;
        }
        String key = c.onClient(mc -> (String) Mod.staticCall(Mod.storagePages(), "storageKeyForTitle", "Ender Chest (1/9)"));
        Object cache = c.onClient(mc -> Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "PullAndReclaim", true)
                    .set("itemprotect.ItemProtectConfig", "Enabled", true)
                    .set("itemprotect.ItemProtectConfig", "ProtectStarredEnabled", true);
            c.hx().give(2, "minecraft:stone_sword[custom_data={id:\"R_PLAIN\"}]");
            c.waitUntil("the sword", mc -> mc.player.getInventory().getItem(2).is(Items.STONE_SWORD), 60);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall("itemprotect.ItemProtect", "isProtectedItem", bowStack())),
                    "setup: Item Protect does not cover the starred bow");
            cachePage(c, cache, key, Map.of(13, c.onClient(mc -> bowStack())));
            int[] r = reclaimAll(c, "\"ITEM_SPIRIT_BOW\"", Map.of(0, "minecraft:black_stained_glass_pane", 22, BOW),
                    Map.of(0, "minecraft:black_stained_glass_pane"));
            int puts = count(c, "reclaim.put", "ITEM_SPIRIT_BOW");
            int claims = count(c, "reclaim.claim", null);
            c.check(r[1] == 1, "the run never ended");
            c.check(r[0] == 1, "Reclaim All never opened /enderchest 1");
            c.check(r[2] == 1 && puts >= 1 && claims == 1, "the protected starred bow was not pulled and reclaimed: pulled " + r[2]
                    + ", puts " + puts + ", claims " + claims);
            c.check(c.onClient(mc -> {
                for (int i = 0; i < 36; i++) {
                    if (mc.player.getInventory().getItem(i).is(Items.BOW)) {
                        return false;
                    }
                }
                return true;
            }), "the bow was not put back on its page");
        } finally {
            finish(c, cache, key);
        }
    }
}
