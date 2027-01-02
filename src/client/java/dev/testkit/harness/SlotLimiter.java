package dev.testkit.harness;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * Stand-in for a mod that lets one held-slot packet through per client tick: a second one is canceled as the connection
 * sends it and the slot the server has goes back in hand. Its tick ends in a START_CLIENT_TICK handler that runs behind the
 * tested mod's. Off unless a case says; {@link #acts} holds what the server had in hand for each use and dig.
 */
public final class SlotLimiter {
    private static boolean watching;
    private static boolean limits;
    private static boolean hooked;
    private static int server;
    private static boolean swapped;
    private static int refused;
    private static final List<String> ACTS = new ArrayList<>();

    private SlotLimiter() {
    }

    /** Client thread. {@code limit} false: only the record. */
    public static void start(Minecraft mc, boolean limit) {
        server = mc.player.getInventory().getSelectedSlot();
        refused = 0;
        swapped = false;
        ACTS.clear();
        limits = limit;
        watching = true;
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(m -> swapped = false);
        }
    }

    public static void stop() {
        watching = limits = false;
    }

    public static int refused() {
        return refused;
    }

    /** "use ITEM" and "dig ITEM", in order. */
    public static List<String> acts() {
        return new ArrayList<>(ACTS);
    }

    public static boolean drops(Packet<?> packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!watching || player == null || !Minecraft.getInstance().isSameThread()) {
            return false;
        }
        if (packet instanceof ServerboundSetCarriedItemPacket s) {
            if (!limits) {
                server = s.getSlot();
                return false;
            }
            if (s.getSlot() == server) {
                return true;
            }
            if (swapped) {
                refused++;
                player.getInventory().setSelectedSlot(server);
                return true;
            }
            swapped = true;
            server = s.getSlot();
        } else if (packet instanceof ServerboundUseItemPacket) {
            ACTS.add("use " + held(player));
        } else if (packet instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
            ACTS.add("dig " + held(player));
        }
        return false;
    }

    private static String held(LocalPlayer player) {
        var data = player.getInventory().getItem(server).get(DataComponents.CUSTOM_DATA);
        return data == null ? "nothing" : data.copyTag().getStringOr("id", "nothing");
    }
}
