package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * items-fix-1216 part 2: findings 4-7 of audit-items-1216.
 * <ul>
 *   <li>1216-menu-autosell-tradewindow: a player trade titled "You   Russell" (and Legacy Trades) is not a sell menu to
 *       Auto Sell; "Trades" still is.</li>
 *   <li>1216-menu-etable-keep-own-item: Click Protection in Ultrasequencer never throws out a carried item that has a
 *       SkyBlock id (his own); an id-less note is still cleared at slot -999.</li>
 *   <li>1216-logic-ahbin-stack-unit: the shared AH lowest BIN is one item's price (a stack of 64 at 64,000 is 1,000).</li>
 *   <li>1216-logic-croesus-pet-tier: a Legendary chest pet is priced at the Legendary lowest BIN, from its stack and from a
 *       chest's lore line, not the cheapest Epic.</li>
 * </ul>
 */
final class ItemsAudit1216bCases {

    private static final String EXP = "experiments.ExperimentsFeature";
    private static final String EXPC = "experiments.ExperimentsConfig";

    private ItemsAudit1216bCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-menu-autosell-tradewindow", ItemsAudit1216bCases::tradeWindow);
        MenuSuite.test(s, "1216-menu-etable-keep-own-item", ItemsAudit1216bCases::etableOwnItem);
        MenuSuite.test(s, "1216-logic-ahbin-stack-unit", ItemsAudit1216bCases::ahStackUnit);
        MenuSuite.test(s, "1216-logic-croesus-pet-tier", ItemsAudit1216bCases::petTier);
    }

    static boolean sellScreen(Session c, String title) {
        MenuKit.show(c, FlipCroesusCases.menu(title, 6, Map.of(), new HashMap<>()));
        MenuKit.awaitScreen(c, title, 100);
        c.ctx().waitTicks(2);
        return c.onClient(mc -> (Boolean) Mod.staticCall("autosell.AutoSellFeature", "isSellScreen",
                (AbstractContainerScreen<?>) McCompat.screen(mc), Mod.staticCall("autosell.AutoSellConfig", "getInstance")));
    }

    static void tradeWindow(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "ScreenTitlePattern", "(?i).*(sell|trade).*"); // the default
            boolean trade = sellScreen(c, "You            Russell");
            boolean legacy = sellScreen(c, "Legacy Trades");
            boolean trades = sellScreen(c, "Trades");
            c.note("Auto Sell sell screen? trade with Russell " + trade + " (want false), Legacy Trades " + legacy
                    + " (want false), Trades " + trades + " (want true)");
            c.check(!trade, "a player trade window with Russell is a sell menu to Auto Sell: it would offer his items");
            c.check(!legacy, "Legacy Trades is a sell menu to Auto Sell");
            c.check(trades, "the /trades menu is no longer a sell menu");
        } finally {
            MenuKit.reset(c);
        }
    }

    static long clears(Session c, int since) {
        List<JsonObject> ev = c.events("container.click");
        return ev.stream().skip(since).filter(e -> e.get("slot").getAsInt() == -999).count();
    }

    static void etableOwnItem(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(EXPC, "Enabled", true).set(EXPC, "AutonomousMode", false).set(EXPC, "ClickProtectionEnabled", true);
            JsonObject st = c.hx().call("menu.experiment", "game", "ULTRASEQUENCER", "seed", 31, "rounds", 3, "watch", 40,
                    "hold", 6).getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            c.ctx().waitTicks(5);
            int since = c.events("container.click").size();
            // What the client holds after Hypixel took the pickup of his own sword from his inventory.
            c.ctx().runOnClient(mc -> {
                CompoundTag data = new CompoundTag();
                data.putString("id", "ASPECT_OF_THE_END");
                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                sword.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
                ((AbstractContainerScreen<?>) McCompat.screen(mc)).getMenu().setCarried(sword);
            });
            c.ctx().waitTicks(8);
            long own = clears(c, since);
            c.ctx().runOnClient(mc -> ((AbstractContainerScreen<?>) McCompat.screen(mc)).getMenu().setCarried(ItemStack.EMPTY));
            c.ctx().waitTicks(3);
            int since2 = c.events("container.click").size();
            c.ctx().runOnClient(mc -> ((AbstractContainerScreen<?>) McCompat.screen(mc)).getMenu()
                    .setCarried(new ItemStack(Items.PAPER)));
            c.ctx().waitTicks(8);
            long note = clears(c, since2);
            c.note("Click Protection in Ultrasequencer: carried own sword -> " + own + " drop click(s) at -999 (want 0); carried"
                    + " id-less note -> " + note + " (want 1)");
            c.check(own == 0, "his own carried sword was thrown out with " + own + " PICKUP at slot -999");
            c.check(note >= 1, "the echoed note was not cleared (Click Protection did not act)");
        } finally {
            c.ctx().runOnClient(mc -> {
                if (McCompat.screen(mc) instanceof AbstractContainerScreen<?> s) {
                    s.getMenu().setCarried(ItemStack.EMPTY);
                }
            });
            MenuKit.reset(c);
        }
    }

    static CompoundTag pet(String type, String tier) {
        CompoundTag e = new CompoundTag();
        e.putString("id", "PET");
        e.putString("petInfo", "{\"type\":\"" + type + "\",\"active\":false,\"exp\":0.0,\"tier\":\"" + tier + "\"}");
        return e;
    }

    static CompoundTag plain(String id) {
        CompoundTag e = new CompoundTag();
        e.putString("id", id);
        return e;
    }

    @SuppressWarnings("unchecked")
    static void ahStackUnit(Session c) throws Exception {
        JsonObject page = ItemsAudit1216Cases.market(
                ItemsAudit1216Cases.bin("TK Stackable", ItemsAudit1216Cases.itemBytes(339, plain("TK_AH_STACK"), "§fTK Stackable", List.of(), 64), 64_000L),
                ItemsAudit1216Cases.bin("TK Stackable", ItemsAudit1216Cases.itemBytes(339, plain("TK_AH_STACK"), "§fTK Stackable", List.of(), 1), 5_000L),
                ItemsAudit1216Cases.bin("[Lvl 1] Spirit", ItemsAudit1216Cases.itemBytes(397, pet("SPIRIT", "EPIC"), "§5Spirit", List.of(), 1), 1_000_000L),
                ItemsAudit1216Cases.bin("[Lvl 1] Spirit", ItemsAudit1216Cases.itemBytes(397, pet("SPIRIT", "LEGENDARY"), "§6Spirit", List.of(), 1), 20_000_000L));
        Map<String, Long> got = c.onClient(mc -> {
            Object shared = Mod.field("rngmeter.HypixelMarketPrices", "SHARED");
            Object before = Mod.field(shared, "ahScanInFlight");
            try {
                Mod.setField(shared, "ahScanInFlight", new java.util.concurrent.ConcurrentHashMap<String, Long>());
                Mod.call(shared, "processAuctionPage", page, Set.of("TK_AH_STACK"));
                return new HashMap<>((Map<String, Long>) Mod.field(shared, "ahScanInFlight"));
            } finally {
                Mod.setField(shared, "ahScanInFlight", before);
            }
        });
        c.note("AH lowest BIN from the scan: " + got);
        c.check(Long.valueOf(1_000L).equals(got.get("TK_AH_STACK")), "TK_AH_STACK lowest BIN " + got.get("TK_AH_STACK")
                + ", want 1,000 (a stack of 64 at 64,000; one alone is 5,000)");
        c.check(Long.valueOf(1_000_000L).equals(got.get("PET_SPIRIT")), "PET_SPIRIT (any rarity) " + got.get("PET_SPIRIT"));
        c.check(Long.valueOf(20_000_000L).equals(got.get("PET_SPIRIT_LEGENDARY")), "PET_SPIRIT_LEGENDARY "
                + got.get("PET_SPIRIT_LEGENDARY") + ", want 20,000,000");
    }

    @SuppressWarnings("unchecked")
    static void petTier(Session c) throws Exception {
        long[] got = c.onClient(mc -> {
            Object shared = Mod.field("rngmeter.HypixelMarketPrices", "SHARED");
            Map<String, Long> bins = (Map<String, Long>) Mod.field(shared, "ahLowestBin");
            Map<String, Long> saved = new HashMap<>();
            for (String k : List.of("PET_SPIRIT", "PET_SPIRIT_LEGENDARY")) {
                if (bins.containsKey(k)) {
                    saved.put(k, bins.get(k));
                }
            }
            try {
                bins.put("PET_SPIRIT", 1_000_000L);
                bins.put("PET_SPIRIT_LEGENDARY", 20_000_000L);
                ItemStack spirit = new ItemStack(Items.PLAYER_HEAD);
                spirit.set(DataComponents.CUSTOM_DATA, CustomData.of(pet("SPIRIT", "LEGENDARY")));
                spirit.set(DataComponents.CUSTOM_NAME, Component.literal("[Lvl 1] Spirit"));
                Object priced = Mod.staticCall("croesus.DungeonChestValuer", "priceStack", spirit);
                long fromStack = priced == null || Mod.call(priced, "unitPrice") == null ? -1
                        : ((Number) Mod.call(priced, "unitPrice")).longValue();
                ItemStack button = new ItemStack(Items.CHEST);
                button.set(DataComponents.LORE, new ItemLore(List.of(
                        Component.literal("Contents"),
                        Component.literal("[Lvl 1] ").withStyle(ChatFormatting.GRAY)
                                .append(Component.literal("Spirit").withStyle(ChatFormatting.GOLD)),
                        Component.literal(""),
                        Component.literal("Cost"),
                        Component.literal("FREE"))));
                List<ItemStack> stacks = new ArrayList<>();
                for (int i = 0; i < 54; i++) {
                    stacks.add(i == 31 ? button : ItemStack.EMPTY);
                }
                Object chestType = Mod.enumValue("croesus.DungeonChestValuer$ChestType", "BEDROCK");
                Object value = Mod.staticCall("croesus.DungeonChestValuer", "fromChestScreen", chestType, stacks);
                List<Object> items = (List<Object>) Mod.call(value, "items");
                long fromLore = items.isEmpty() || Mod.call(items.get(0), "unitPrice") == null ? -1
                        : ((Number) Mod.call(items.get(0), "unitPrice")).longValue();
                return new long[]{fromStack, fromLore, items.size()};
            } finally {
                bins.remove("PET_SPIRIT");
                bins.remove("PET_SPIRIT_LEGENDARY");
                bins.putAll(saved);
            }
        });
        c.note("Legendary Spirit (Epic lowest 1,000,000, Legendary 20,000,000): chest stack priced " + got[0]
                + ", chest lore line priced " + got[1] + " (" + got[2] + " item(s))");
        c.check(got[0] == 20_000_000L, "a Legendary Spirit stack priced " + got[0] + ", want the Legendary 20,000,000");
        c.check(got[1] == 20_000_000L, "a gold '[Lvl 1] Spirit' chest lore line priced " + got[1]
                + ", want the Legendary 20,000,000");
        // Each pet rarity by its section-sign code, then colors no pet has (a code, and a style color).
        String tiers = c.onClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (String code : "f a 9 5 6 d b c 7".split(" ")) {
                out.append(Mod.staticCall("croesus.DungeonChestValuer", "nameTier",
                        Component.literal("§7[Lvl 1] §" + code + "Spirit"))).append(' ');
            }
            return out.append(Mod.staticCall("croesus.DungeonChestValuer", "nameTier",
                    Component.literal("[Lvl 1] Spirit").withStyle(ChatFormatting.AQUA))).toString();
        });
        c.check("COMMON UNCOMMON RARE EPIC LEGENDARY MYTHIC null null null null".equals(tiers), "pet line rarities by color: " + tiers);
    }
}
