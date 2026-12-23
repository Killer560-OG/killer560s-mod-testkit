package dev.testkit.server.hx;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.testkit.server.hx.menu.HxMenus;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Container clicks Hypixel refuses, as his wire logs show them. A refused click never reaches the server's own handling
 * (the mixin drops it after recording it), so the client's guess of the click stands until the answer here arrives.
 *
 * <p>{@code drop.doubleTap {on, items?: [item ids], windowTicks?: 20, delayTicks?: 0}} - the "double tap to drop" setting
 * (245 refused presses): a drop press on a protected item is refused - the stack is put back with a set_slot and two chat
 * lines follow - and arms the PLAYER; his next press on any protected item inside the window (about a second) drops it and
 * disarms. Any other item drops on one press and neither arms nor disarms. {@code items} are the protected ids (absent or
 * empty: every item). The refusal reached his client 42-189 ms after the press: {@code delayTicks} holds it back that
 * many server ticks. Event {@code drop.refused}.
 *
 * <p>{@code click.refuse {on, input?: "QUICK_MOVE", delayTicks?: 0}} - a menu that takes no click of that kind, as the
 * Trades menu without the Cookie Buff takes no sale: the click is dropped and the whole open menu sent again, no chat.
 * Event {@code click.refused}.
 */
public final class HxClickRefusals {

    public static final String LINE = "You must double tap the drop button to drop this item!";
    public static final String LINE2 = "§cYou can disable this in the §fSettings§c in your §aSkyBlock Menu§c!";

    private static boolean doubleTap;
    private static final Set<String> ITEMS = new HashSet<>();
    private static int windowTicks = 20;
    private static int delayTicks;
    private static final Map<UUID, Integer> ARMED_UNTIL = new HashMap<>();

    private static String refuseInput;
    private static int refuseDelay;

    private HxClickRefusals() {
    }

    static void register() {
        HxBridge.register("drop.doubleTap", HxClickRefusals::setDoubleTap);
        HxBridge.register("click.refuse", HxClickRefusals::setRefuse);
    }

    private static JsonElement setDoubleTap(MinecraftServer server, JsonObject a) {
        doubleTap = a.has("on") && a.get("on").getAsBoolean();
        ITEMS.clear();
        if (a.has("items")) {
            a.getAsJsonArray("items").forEach(e -> ITEMS.add(e.getAsString()));
        }
        windowTicks = a.has("windowTicks") ? a.get("windowTicks").getAsInt() : 20;
        delayTicks = a.has("delayTicks") ? a.get("delayTicks").getAsInt() : 0;
        ARMED_UNTIL.clear();
        return new JsonPrimitive(doubleTap);
    }

    private static JsonElement setRefuse(MinecraftServer server, JsonObject a) {
        boolean on = a.has("on") && a.get("on").getAsBoolean();
        refuseInput = !on ? null : a.has("input") ? a.get("input").getAsString() : "QUICK_MOVE";
        refuseDelay = a.has("delayTicks") ? a.get("delayTicks").getAsInt() : 0;
        return new JsonPrimitive(on);
    }

    /** Server thread, before the click is handled. True when Hypixel would refuse this click: the caller drops the packet. */
    public static boolean refuses(ServerPlayer player, ServerboundContainerClickPacket packet) {
        AbstractContainerMenu menu = player.containerMenu;
        int slot = packet.slotNum();
        if (packet.containerId() != menu.containerId) {
            return false;
        }
        int now = HxBridge.server().getTickCount();
        if (refuseInput != null && packet.containerInput().name().equals(refuseInput)) {
            JsonObject e = new JsonObject();
            e.addProperty("slot", slot);
            e.addProperty("tick", now);
            HxEvents.custom("click.refused", player, e);
            HxMenus.laterBy(refuseDelay, () -> player.containerMenu.sendAllDataToRemote());
            return true;
        }
        if (!doubleTap || packet.containerInput() != ContainerInput.THROW || slot < 0 || slot >= menu.slots.size()) {
            return false;
        }
        ItemStack stack = menu.getSlot(slot).getItem();
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (stack.isEmpty() || (!ITEMS.isEmpty() && !ITEMS.contains(id))) {
            return false;
        }
        Integer until = ARMED_UNTIL.remove(player.getUUID());
        if (until != null && now <= until) {
            return false; // the second tap of the pair
        }
        ARMED_UNTIL.put(player.getUUID(), now + windowTicks);
        JsonObject e = new JsonObject();
        e.addProperty("slot", slot);
        e.addProperty("tick", now);
        e.addProperty("item", id);
        HxEvents.custom("drop.refused", player, e);
        ItemStack back = stack.copy();
        HxMenus.laterBy(delayTicks, () -> {
            // The client guessed the stack gone: only a set_slot with a new state id puts it back there.
            player.connection.send(new ClientboundContainerSetSlotPacket(menu.containerId, menu.incrementStateId(), slot, back));
            player.connection.send(new ClientboundSystemChatPacket(Component.literal(LINE).withStyle(ChatFormatting.RED), false));
            player.connection.send(new ClientboundSystemChatPacket(Component.literal(LINE2), false));
        });
        return true;
    }
}
