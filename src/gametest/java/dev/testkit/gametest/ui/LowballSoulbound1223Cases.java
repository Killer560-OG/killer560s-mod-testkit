package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1223-ui-lowball-soulbound (killer560 12-23: "soulbound items should not show the lowball amount"): the same priced item
 * free, Co-op Soulbound (styled lore, as the game gets it) and Soulbound (color codes in the text), read from the game's own item tooltip. The free one shows
 * the Lowball line, the soulbound ones do not, and Est. Item Value stays on all three. {@code /lowball} on the held item
 * prices the free one and answers a soulbound one with a single line that it cannot be traded.
 */
final class LowballSoulbound1223Cases {

    private static final String CFG = "lowball.LowballConfig";
    private static final String TIP = "pricetooltip.PriceTooltipConfig";
    private static final String GATE = "util.SkyblockGate";

    private LowballSoulbound1223Cases() {
    }

    /** ALPHA is worth 1,000 in {@link Lowball1216Cases#prices}. */
    private static ItemStack alpha(Component boundLine) {
        ItemStack s = Lowball1216Cases.item("ALPHA", "Ancient Necron Head", 1);
        List<Component> lore = new ArrayList<>(List.of(Component.literal("\u00a77Health: \u00a7a+180"), Component.literal("")));
        if (boundLine != null) {
            lore.add(boundLine);
        }
        lore.add(Component.literal("\u00a76\u00a7lLEGENDARY DUNGEON HELMET"));
        s.set(DataComponents.LORE, new ItemLore(lore));
        return s;
    }

    /** The game's tooltip of {@code stack}, one line each, without color codes. */
    static String tooltip(UiCase c, ItemStack stack) {
        return c.onClient(mc -> String.join("\n", Screen.getTooltipFromItem(mc, stack).stream()
                .map(l -> l.getString().replaceAll("\u00a7.", "")).toList()));
    }

    /** The Lowball chat lines /lowball prints for the item in hotbar slot {@code slot}. */
    static List<String> command(UiCase c, int slot) {
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            McCompat.clearChatAndToasts(mc);
            mc.player.connection.sendCommand("lowball");
            return null;
        });
        c.ticks(5);
        return said(c);
    }

    /** The Lowball lines in chat now. */
    static List<String> said(UiCase c) {
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            List<GuiMessage> all = (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages");
            return all.stream().map(m -> m.content().getString()).filter(l -> l.startsWith("[Lowball]")).toList();
        });
    }

    static void soulbound(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        Object tip = Mod.cfg(TIP);
        boolean wasOn = (Boolean) Mod.call(cfg, "isCalculator");
        boolean wasLine = (Boolean) Mod.call(cfg, "isTooltipLine");
        boolean wasTip = (Boolean) Mod.call(tip, "isEnabled");
        boolean wasValue = (Boolean) Mod.call(tip, "isEstimatedValue");
        boolean wasGate = c.onClient(mc -> (Boolean) Mod.staticCall(GATE, "isEnabled"));
        int wasSlot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
        ItemStack free = alpha(null);
        Component star = Component.literal("*").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.BOLD);
        Map<String, ItemStack> bound = Map.of("Co-op Soulbound", alpha(Component.empty().append(star)
                        .append(Component.literal(" Co-op Soulbound ").withStyle(ChatFormatting.DARK_GRAY)).append(star)),
                "Soulbound", alpha(Component.literal("\u00a78\u00a7l* \u00a78Soulbound \u00a78\u00a7l*")));
        try {
            Lowball1216Cases.prices();
            c.onClient(mc -> Mod.staticCall(GATE, "setEnabled", false));
            Mod.set(TIP, "setEnabled", true);
            Mod.set(TIP, "setEstimatedValue", true);
            Mod.set(CFG, "setCalculator", true);
            Mod.set(CFG, "setTooltipLine", true);

            String plain = tooltip(c, free);
            c.note("free: " + plain.replace('\n', '|'));
            c.check(plain.contains("Est. Item Value: ") && plain.contains("Lowball "),
                    "the free item has no Est. Item Value or no Lowball line - the feature never acted: " + plain);
            bound.forEach((kind, stack) -> {
                String t = tooltip(c, stack);
                c.note(kind + ": " + t.replace('\n', '|'));
                c.check(t.contains("* " + kind + " *"), "premise: the tooltip has the " + kind + " line: " + t);
                c.check(t.contains("Est. Item Value: "), kind + ": Est. Item Value went away too: " + t);
                c.check(!t.contains("Lowball"), kind + " item still shows a Lowball line: " + t);
            });

            InvBatchCases.survival(c);
            List<ItemStack> held = List.of(free, bound.get("Co-op Soulbound"), bound.get("Soulbound"));
            InvBatchCases.inventory(c, Map.of(0, held.get(0), 1, held.get(1), 2, held.get(2)));
            List<String> priced = command(c, 0);
            c.note("/lowball free: " + priced);
            c.check(priced.stream().anyMatch(l -> l.contains("market")) && priced.stream().anyMatch(l -> l.contains("Offer ")),
                    "/lowball on the free item printed no quote - the command never acted: " + priced);
            for (int slot = 1; slot <= 2; slot++) {
                List<String> said = command(c, slot);
                c.note("/lowball slot " + slot + ": " + said);
                c.check(said.size() == 1 && said.get(0).contains("is soulbound and cannot be traded"),
                        "/lowball on a soulbound item: want one line saying so, got " + said);
            }
        } finally {
            Mod.set(CFG, "setTooltipLine", wasLine);
            Mod.set(CFG, "setCalculator", wasOn);
            Mod.set(TIP, "setEstimatedValue", wasValue);
            Mod.set(TIP, "setEnabled", wasTip);
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
            c.onClient(mc -> {
                Mod.staticCall(GATE, "setEnabled", wasGate);
                mc.player.getInventory().setSelectedSlot(wasSlot);
                return null;
            });
            InvBatchCases.inventory(c, Map.of());
        }
    }
}
