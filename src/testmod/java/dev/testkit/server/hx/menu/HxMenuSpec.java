package dev.testkit.server.hx.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.testkit.server.hx.HxChestMenu;
import dev.testkit.server.hx.HxEvents;
import dev.testkit.server.hx.HxPrimitives;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Data-driven Hypixel menus: {@code menu.show {title, rows, slots, on, sell?}}.
 *
 * <p>{@code slots}: {@code {"13": <slot>}} where a slot is either vanilla item syntax ({@code "minecraft:diamond"}) or
 * {@code {item, count?, name?, lore?: [..], glint?, filler?}} - {@code name}/{@code lore} take section-sign codes, sent as
 * STYLED components ({@link HxMenus#legacy}) so the mod's {@code getString()} sees plain text, as from Hypixel. {@code "fill": true} fills every unset slot with Hypixel's filler (black pane, empty name).
 *
 * <p>{@code on}: what a click on a top slot does, {@code {"13": {open: <spec>} | {close: true} | {chat: "..."} |
 * {set: {"13": <slot>}} | {give: <slot> | [<slot>, ...]} | {experiment: <menu.experiment args>} | {opens: <menu.onCommand name>}}} (give puts stacks in the
 * player's inventory and logs {@code menu.give}, a Bazaar instant buy delivering; several keys may combine; chat is a system line sent after the click). A click on any slot
 * is recorded by {@link HxChestMenu} as {@code menu.click}; the action table adds {@code menu.action}.
 *
 * <p>{@code sell: true}: a QUICK_MOVE (shift-click) on one of the player's own slots SELLS that stack - it leaves the
 * player's inventory and a {@code sell.sold} event names it - the way an NPC shop takes items. A PICKUP on a player slot
 * does nothing, like Hypixel. With {@code sellPrice} the shop also sends Hypixel's "You sold X xN for C Coins!"; with
 * {@code sellLimit} a sale that would take its total past that many coins is refused ({@code sell.refused}, the stack
 * stays) and {@code limitChat} is sent - the daily NPC sell limit. With {@code limitClose: true} that also goes as on
 * Hypixel (his 12-15 logger file): the shop closes in the same tick and the client gets the refused stack back only 4
 * ticks later. {@code ghostSells: N} makes the first N sales ghost
 * sells: nothing sold, the menu re-sent so the stack is back where it was ({@code sell.ghost}).
 *
 * <p>Two more actions (2026-10-16, Bazaar Custom Amount): {@code {sign: {...}}} closes the menu and opens a sign prompt
 * ({@link HxSigns}), and {@code {deliver: {...}}} is a Confirm Instant Buy button that does the purchase it states.
 */
final class HxMenuSpec {

    static final String SCRIPT = "hx.spec";

    record State(JsonObject spec) {
    }

    private HxMenuSpec() {
    }

    static void register() {
        HxChestMenu.registerScript(SCRIPT, HxMenuSpec::onClick);
    }

    static JsonElement show(MinecraftServer server, JsonObject a) {
        ServerPlayer player = HxPrimitives.player(server, a);
        HxChestMenu menu = open(server, player, a);
        JsonObject out = new JsonObject();
        out.addProperty("containerId", menu.containerId);
        return out;
    }

    /** The last stack a "listSlot" click moved into a menu, per player ("keepListed" puts it back on the next page). */
    static final java.util.Map<java.util.UUID, ItemStack> LISTED = new java.util.concurrent.ConcurrentHashMap<>();

    static HxChestMenu open(MinecraftServer server, ServerPlayer player, JsonObject spec) {
        int rows = spec.has("rows") ? spec.get("rows").getAsInt() : 6;
        // "late": the items come that many server ticks behind the window, as a slow Hypixel menu fills
        int late = spec.has("late") ? spec.get("late").getAsInt() : 0;
        List<ItemStack> items = items(server, late > 0 ? new JsonObject() : spec, rows);
        // Hypixel's Create BIN Auction after its price sign: the item he put in is still in the item slot.
        if (spec.has("keepListed") && spec.get("keepListed").getAsBoolean() && spec.has("listSlot")) {
            ItemStack kept = LISTED.get(player.getUUID());
            int at = spec.get("listSlot").getAsInt();
            if (kept != null && at >= 0 && at < items.size()) {
                items.set(at, kept.copy());
            }
        }
        Component title = HxPrimitives.text(server, spec, "title");
        HxChestMenu menu = HxMenus.open(player, rows, title, items, SCRIPT, new State(spec.deepCopy()));
        if (late > 0) {
            HxMenus.laterBy(late, () -> {
                if (HxMenus.current(player) == menu) {
                    List<ItemStack> filled = items(server, spec, rows);
                    for (int i = 0; i < filled.size(); i++) {
                        menu.setItem(i, filled.get(i));
                    }
                }
            });
        }
        return menu;
    }

    static List<ItemStack> items(MinecraftServer server, JsonObject spec, int rows) {
        boolean fill = spec.has("fill") && spec.get("fill").getAsBoolean();
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < rows * 9; i++) {
            items.add(fill ? HxMenus.filler(server) : ItemStack.EMPTY);
        }
        if (spec.has("slots")) {
            for (var e : spec.getAsJsonObject("slots").entrySet()) {
                items.set(Integer.parseInt(e.getKey()), slot(server, e.getValue()));
            }
        }
        return items;
    }

    static ItemStack slot(MinecraftServer server, JsonElement el) {
        if (el == null || el.isJsonNull()) {
            return ItemStack.EMPTY;
        }
        if (el.isJsonPrimitive()) {
            String s = el.getAsString();
            return s.isEmpty() ? ItemStack.EMPTY : HxMenus.stack(server, s, 1);
        }
        JsonObject o = el.getAsJsonObject();
        if (o.has("filler") && o.get("filler").getAsBoolean()) {
            return HxMenus.filler(server);
        }
        ItemStack s = HxMenus.stack(server, o.get("item").getAsString(), o.has("count") ? o.get("count").getAsInt() : 1);
        if (o.has("name")) {
            s.set(DataComponents.CUSTOM_NAME, HxMenus.legacy(o.get("name").getAsString()));
        }
        if (o.has("lore")) {
            List<Component> lines = new ArrayList<>();
            for (JsonElement l : o.getAsJsonArray("lore")) {
                lines.add(HxMenus.legacy(l.getAsString()));
            }
            s.set(DataComponents.LORE, new ItemLore(lines));
        }
        if (o.has("glint") && o.get("glint").getAsBoolean()) {
            HxMenus.glint(s);
        }
        return s;
    }

    /** Hypixel's Reclaim Menu (captured 2026-11-17): a shift-click of an inventory item moves it to slot 22; when it is
     *  accepted ("accept": [skyblock ids], none = all) the surrounding panes turn lime and slot 25 is an anvil "Reclaim item";
     *  a click on that anvil says "Processing your Legacy Enchant Reclaim claim..." and "Your Legacy Enchant Reclaim claim has
     *  been processed!", the panes turn red and slot 25 a black pane; closing the menu returns the item. Events reclaim.put /
     *  reclaim.claim. Every other click is ignored. */
    private static boolean reclaimClick(HxChestMenu menu, ServerPlayer player, int slot, ContainerInput input,
                                        JsonObject spec, MinecraftServer server) {
        var items = menu.items();
        int[] panes = {12, 13, 14, 21, 23, 30, 31, 32};
        if (slot >= items.getContainerSize() && input == ContainerInput.QUICK_MOVE && items.getItem(22).isEmpty()) {
            Slot s = menu.slots.get(slot);
            ItemStack stack = s.getItem();
            if (stack.isEmpty()) {
                return true;
            }
            var data = stack.get(DataComponents.CUSTOM_DATA);
            String id = data == null ? "" : data.copyTag().getStringOr("id", "");
            boolean ok = !spec.has("accept") || spec.getAsJsonArray("accept").contains(new com.google.gson.JsonPrimitive(id));
            int home = s.getContainerSlot();
            items.setItem(22, stack.copy());
            player.getInventory().setItem(home, ItemStack.EMPTY);
            menu.closeHook = p -> {
                ItemStack back = items.getItem(22);
                if (!back.isEmpty()) {
                    items.setItem(22, ItemStack.EMPTY);
                    if (player.getInventory().getItem(home).isEmpty()) {
                        player.getInventory().setItem(home, back);
                    } else {
                        player.getInventory().add(back);
                    }
                }
            };
            if (ok) {
                for (int i : panes) {
                    items.setItem(i, pane(server, "lime"));
                }
                ItemStack anvil = new ItemStack(net.minecraft.world.item.Items.ANVIL);
                anvil.set(DataComponents.CUSTOM_NAME, Component.literal("Reclaim item"));
                items.setItem(25, anvil);
            }
            JsonObject e = new JsonObject();
            e.addProperty("skyblockId", id);
            e.addProperty("accepted", ok);
            HxEvents.custom("reclaim.put", player, e);
            menu.broadcastChanges();
        } else if (slot == 25 && items.getItem(25).is(net.minecraft.world.item.Items.ANVIL)) {
            for (int i : panes) {
                items.setItem(i, pane(server, "red"));
            }
            items.setItem(25, pane(server, "black"));
            JsonObject e = new JsonObject();
            e.addProperty("item", items.getItem(22).getHoverName().getString());
            HxEvents.custom("reclaim.claim", player, e);
            HxMenus.later(() -> {
                player.connection.send(new ClientboundSystemChatPacket(Component.literal("Processing your Legacy Enchant Reclaim claim..."), false));
                player.connection.send(new ClientboundSystemChatPacket(Component.literal("Your Legacy Enchant Reclaim claim has been processed!"), false));
            });
            menu.broadcastChanges();
        }
        return true;
    }

    private static ItemStack pane(MinecraftServer server, String color) {
        ItemStack p = HxMenus.stack(server, "minecraft:" + color + "_stained_glass_pane", 1);
        p.set(DataComponents.CUSTOM_NAME, Component.literal(""));
        return p;
    }

    private static void onClick(HxChestMenu menu, ServerPlayer player, int slot, int button, ContainerInput input) {
        State st = HxMenus.state(menu.containerId, State.class);
        if (st == null) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        int top = menu.items().getContainerSize();
        JsonObject spec = st.spec();
        if (spec.has("reclaim") && reclaimClick(menu, player, slot, input, spec, server)) {
            return;
        }
        if (slot >= top && slot < menu.slots.size()) {
            if (spec.has("sell") && spec.get("sell").getAsBoolean() && input == ContainerInput.QUICK_MOVE) {
                Slot s = menu.slots.get(slot);
                ItemStack stack = s.getItem();
                if (!stack.isEmpty()) {
                    JsonObject e = new JsonObject();
                    e.addProperty("slot", slot);
                    e.addProperty("inventorySlot", s.getContainerSlot());
                    e.addProperty("item", HxTerminals.id(stack));
                    e.addProperty("count", stack.getCount());
                    var data = stack.get(DataComponents.CUSTOM_DATA);
                    e.addProperty("skyblockId", data == null ? "" : data.copyTag().getStringOr("id", ""));
                    e.addProperty("name", stack.getHoverName().getString());
                    // "sellPrice": coins per unit - the shop then says "You sold <name> x<n> for <coins> Coins!" as
                    // Hypixel's do. "sellLimit": coins this menu will pay in all (the daily NPC sell limit); a sale
                    // past it is refused - the stack stays - and "limitChat", if given, is sent instead.
                    double price = spec.has("sellPrice") ? spec.get("sellPrice").getAsDouble() : -1;
                    double coins = price > 0 ? price * stack.getCount() : 0;
                    double paid = spec.has("paid") ? spec.get("paid").getAsDouble() : 0;
                    if (spec.has("sellLimit") && paid + coins > spec.get("sellLimit").getAsDouble()) {
                        e.addProperty("limit", spec.get("sellLimit").getAsDouble());
                        HxEvents.custom("sell.refused", player, e);
                        if (spec.has("limitChat")) {
                            String line = spec.get("limitChat").getAsString();
                            HxMenus.later(() -> player.connection.send(
                                    new ClientboundSystemChatPacket(Component.literal(line), false)));
                        }
                        if (spec.has("limitClose") && spec.get("limitClose").getAsBoolean()) {
                            int id = menu.containerId;
                            int at = s.getContainerSlot();
                            ItemStack back = stack.copy();
                            player.getInventory().setItem(at, ItemStack.EMPTY);
                            HxMenus.later(() -> {
                                if (player.containerMenu.containerId == id) {
                                    player.closeContainer();
                                }
                            });
                            HxMenus.laterBy(4, () -> player.getInventory().setItem(at, back));
                        }
                        menu.broadcastChanges();
                        return;
                    }
                    // "ghostSells": N - the first N sales are ghost sells (doc-auto-1101, killer560: "it goes into the menu
                    // quickly then back into the inventory"): nothing is sold, and the whole menu is sent again, so the
                    // client's predicted move of the stack is undone and it is back in its slot.
                    int ghosts = spec.has("ghostSells") ? spec.get("ghostSells").getAsInt() : 0;
                    if (ghosts > 0) {
                        spec.addProperty("ghostSells", ghosts - 1);
                        HxEvents.custom("sell.ghost", player, e);
                        menu.sendAllDataToRemote();
                        return;
                    }
                    spec.addProperty("paid", paid + coins);
                    player.getInventory().setItem(s.getContainerSlot(), ItemStack.EMPTY);
                    HxEvents.custom("sell.sold", player, e);
                    if (price > 0) {
                        String line = String.format(java.util.Locale.US, "You sold %s x%d for %,.0f Coin%s!",
                                stack.getHoverName().getString(), stack.getCount(), coins, coins == 1 ? "" : "s");
                        HxMenus.later(() -> player.connection.send(
                                new ClientboundSystemChatPacket(Component.literal(line), false)));
                    }
                }
            }
            // Hypixel's equipment menu (/stats, "Your Equipment and Stats"): a click on a helmet in his own inventory puts it
            // on and the worn one goes where it was. "equipHelmet": true makes any player-inventory click do that, with a
            // "menu.equip" event naming both, so a mask swap is judged by the helmet the SERVER put on (testkit 1880-1886).
            if (spec.has("equipHelmet") && spec.get("equipHelmet").getAsBoolean()) {
                Slot s = menu.slots.get(slot);
                ItemStack clicked = s.getItem();
                if (!clicked.isEmpty()) {
                    ItemStack worn = player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                    JsonObject e = new JsonObject();
                    e.addProperty("slot", slot);
                    e.addProperty("inventorySlot", s.getContainerSlot());
                    var data = clicked.get(DataComponents.CUSTOM_DATA);
                    e.addProperty("skyblockId", data == null ? "" : data.copyTag().getStringOr("id", ""));
                    var wornData = worn.get(DataComponents.CUSTOM_DATA);
                    e.addProperty("previous", wornData == null ? "" : wornData.copyTag().getStringOr("id", ""));
                    player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, clicked.copy());
                    player.getInventory().setItem(s.getContainerSlot(), worn.copy());
                    player.inventoryMenu.broadcastChanges();
                    menu.broadcastChanges();
                    HxEvents.custom("menu.equip", player, e);
                }
            }
            // Hypixel's Create (BIN) Auction: a click on an item in his inventory moves it into the menu's item slot
            // ("listSlot": N, ahrelist-1101). "menu.list" names what moved.
            if (spec.has("listSlot")) {
                Slot s = menu.slots.get(slot);
                ItemStack clicked = s.getItem();
                int to = spec.get("listSlot").getAsInt();
                if (!clicked.isEmpty() && to >= 0 && to < top) {
                    JsonObject e = new JsonObject();
                    e.addProperty("slot", slot);
                    e.addProperty("inventorySlot", s.getContainerSlot());
                    e.addProperty("item", HxTerminals.id(clicked));
                    e.addProperty("count", clicked.getCount());
                    var data = clicked.get(DataComponents.CUSTOM_DATA);
                    e.addProperty("skyblockId", data == null ? "" : data.copyTag().getStringOr("id", ""));
                    menu.items().setItem(to, clicked.copy());
                    LISTED.put(player.getUUID(), clicked.copy());
                    player.getInventory().setItem(s.getContainerSlot(), ItemStack.EMPTY);
                    player.containerMenu.setCarried(ItemStack.EMPTY);
                    player.inventoryMenu.broadcastChanges();
                    menu.sendAllDataToRemote();
                    HxEvents.custom("menu.list", player, e);
                    return;
                }
            }
            // A player-inventory slot may carry an action too (Hypixel's Bazaar opens the product of an item clicked in
            // his inventory: testkit 490); otherwise nothing happens, as before.
            if (!spec.has("on") || !spec.getAsJsonObject("on").has(String.valueOf(slot))) {
                return;
            }
        }
        if (!spec.has("on") || !spec.getAsJsonObject("on").has(String.valueOf(slot))) {
            return;
        }
        JsonObject action = spec.getAsJsonObject("on").getAsJsonObject(String.valueOf(slot));
        JsonObject e = new JsonObject();
        e.addProperty("slot", slot);
        e.addProperty("button", button);
        e.addProperty("input", input.name());
        e.add("action", action.deepCopy());
        HxEvents.custom("menu.action", player, e);
        if (action.has("set")) {
            for (var se : action.getAsJsonObject("set").entrySet()) {
                menu.items().setItem(Integer.parseInt(se.getKey()), slot(server, se.getValue()));
            }
        }
        if (action.has("rebind")) {
            JsonObject rb = action.getAsJsonObject("rebind");
            HxMenuModule.rebind(rb.get("name").getAsString(),
                    rb.has("menu") && rb.get("menu").isJsonObject() ? rb.getAsJsonObject("menu") : null);
        }
        if (action.has("give")) {
            // Items into the player's own inventory (a Bazaar instant buy delivering), one slot spec per stack.
            JsonArray gives = action.get("give").isJsonArray() ? action.getAsJsonArray("give") : null;
            List<JsonElement> list = new ArrayList<>();
            if (gives != null) {
                gives.forEach(list::add);
            } else {
                list.add(action.get("give"));
            }
            for (JsonElement g : list) {
                ItemStack given = slot(server, g);
                JsonObject ge = new JsonObject();
                ge.addProperty("item", HxTerminals.id(given));
                ge.addProperty("count", given.getCount());
                player.getInventory().add(given);
                HxEvents.custom("menu.give", player, ge);
            }
            player.inventoryMenu.broadcastChanges();
            menu.broadcastChanges();
        }
        if (action.has("chat")) {
            JsonArray lines = action.get("chat").isJsonArray() ? action.getAsJsonArray("chat") : null;
            List<String> texts = new ArrayList<>();
            if (lines != null) {
                lines.forEach(l -> texts.add(l.getAsString()));
            } else {
                texts.add(action.get("chat").getAsString());
            }
            HxMenus.later(() -> texts.forEach(t -> player.connection.send(
                    new ClientboundSystemChatPacket(Component.literal(t), false))));
        }
        if (action.has("deliver")) {
            // The Confirm Instant Buy page's buy button (HxSigns): the purchase it states.
            JsonObject deliver = action.getAsJsonObject("deliver");
            HxMenus.later(() -> HxSigns.deliver(server, player, deliver));
            return;
        }
        if (action.has("sign")) {
            // A sign prompt (the Bazaar's Custom Amount): HxSigns closes this menu and opens the sign.
            JsonObject sign = action.getAsJsonObject("sign");
            HxMenus.later(() -> HxSigns.open(server, player, sign));
            return;
        }
        if (action.has("tp")) {
            // queueleap-1119: a leap head's click teleports, as Hypixel's does (absolute look), then the menu closes
            JsonObject tp = action.getAsJsonObject("tp");
            player.teleportTo(player.level(), tp.get("x").getAsDouble(), tp.get("y").getAsDouble(), tp.get("z").getAsDouble(),
                    java.util.Set.<net.minecraft.world.entity.Relative>of(), 0f, 0f, false);
        }
        if (action.has("experiment")) {
            JsonObject next = action.getAsJsonObject("experiment");
            HxMenus.later(() -> HxExperiments.start(server, player, next));
        } else if (action.has("open")) {
            JsonObject next = action.getAsJsonObject("open");
            HxMenus.later(() -> open(server, player, next));
        } else if (action.has("opens")) {
            // The menu a menu.onCommand name opens, so two menus can point at each other (a Go Back arrow).
            JsonObject next = HxMenuModule.commandMenu(action.get("opens").getAsString());
            if (next != null) {
                HxMenus.later(() -> open(server, player, next));
            }
        } else if (action.has("close") && action.get("close").getAsBoolean()) {
            int id = menu.containerId;
            HxMenus.later(() -> {
                if (player.containerMenu.containerId == id) {
                    player.closeContainer();
                }
            });
        }
    }
}
