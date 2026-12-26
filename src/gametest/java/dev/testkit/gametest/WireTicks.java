package dev.testkit.gametest;

import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The play wire cut into GrimAC's ticks, for a case that has to show two automations acted in ONE of them. {@link SameTick}
 * puts HIS action beside one feature; this only listens, so both sides are the mod's own packets as they left (a Blink's held
 * ones when they are flushed). Start it while he stands still: the input the server holds is read from the wire.
 */
public final class WireTicks {

    /**
     * One packet. {@code tick}: a movement packet ends a tick, or client_tick_end when none went before it (a teleport's echo
     * is not one). {@code client}: the client tick it left in. {@code held}: when it came, the server held a movement key, sneak
     * or sprint of his (GrimAC MultiActionsC's test). A right click's text ends in the hotbar slot the server had him hold.
     */
    public record Sent(int tick, int client, String text, boolean held) {
        public boolean is(String prefix) {
            return text.startsWith(prefix);
        }
    }

    private static final String SPRINT_ON = "cmd " + (ServerboundPlayerCommandPacket.Action.START_SPRINTING.ordinal() + 1);
    private static final String SPRINT_OFF = "cmd " + (ServerboundPlayerCommandPacket.Action.STOP_SPRINTING.ordinal() + 1);

    /** When each client tick since {@link #start} began (System.nanoTime). */
    private static final List<Long> STARTS = new ArrayList<>();
    private static boolean hooked;
    private static int firstSlot;

    private WireTicks() {
    }

    public static void start() {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                if (WireCapture.armed()) {
                    synchronized (STARTS) {
                        STARTS.add(System.nanoTime());
                    }
                }
            });
        }
        synchronized (STARTS) {
            STARTS.clear();
        }
        firstSlot = Minecraft.getInstance().player.getInventory().getSelectedSlot();
        WireCapture.describe = WireTicks::describe;
        WireCapture.start();
    }

    public static void stop() {
        WireCapture.stop();
        WireCapture.describe = null;
    }

    /** "input &lt;bits&gt;" (forward 1, backward 2, left 4, right 8, jump 16, shift 32, sprint 64), "cmd &lt;action+1&gt;", null for any other packet. */
    public static String movement(Object p) {
        if (p instanceof ServerboundPlayerInputPacket in) {
            net.minecraft.world.entity.player.Input i = in.input();
            return "input " + ((i.forward() ? 1 : 0) | (i.backward() ? 2 : 0) | (i.left() ? 4 : 0) | (i.right() ? 8 : 0)
                    | (i.jump() ? 16 : 0) | (i.shift() ? 32 : 0) | (i.sprint() ? 64 : 0));
        }
        return p instanceof ServerboundPlayerCommandPacket cmd ? "cmd " + (cmd.getAction().ordinal() + 1) : null;
    }

    private static String describe(Object o) {
        String m = movement(o);
        if (m != null) {
            return m;
        }
        return switch (o) {
            case ServerboundMovePlayerPacket p -> String.format(Locale.ROOT, "move %.4f %.4f %.4f %.3f %.3f", p.getX(Double.NaN),
                    p.getY(Double.NaN), p.getZ(Double.NaN), p.getYRot(Float.NaN), p.getXRot(Float.NaN));
            case ServerboundClientTickEndPacket p -> "end";
            case ServerboundAcceptTeleportationPacket p -> "accept";
            case ServerboundContainerClickPacket p -> "click " + p.containerId() + " " + p.slotNum();
            case ServerboundSetCarriedItemPacket p -> "swap " + p.getSlot();
            case ServerboundPlayerActionPacket p -> "dig " + p.getAction() + " " + at(p.getPos());
            case ServerboundUseItemOnPacket p -> "useon " + at(dev.testkit.compat.McPackets.useItemOnHitResult(p).getBlockPos());
            case ServerboundChatCommandPacket p -> "command " + p.command();
            case Packet<?> p -> p.type().id().getPath();
            default -> String.valueOf(o);
        };
    }

    /** A block as the texts name it, for a predicate on its digs or clicks. */
    public static String at(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }

    /** Every play packet since {@link #start}, without the network thread's own answers. */
    public static List<Sent> packets() {
        List<Sent> out = new ArrayList<>();
        List<Long> starts;
        synchronized (STARTS) {
            starts = new ArrayList<>(STARTS);
        }
        int client = 0;
        int slot = firstSlot;
        int tick = 0;
        int keys = 0;
        boolean sprint = false;
        boolean moved = false;
        boolean echo = false;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            String t = s.text();
            if (!s.phase().equals("play") || t.equals("pong") || t.equals("keep_alive")) {
                continue;
            }
            while (client < starts.size() && starts.get(client) <= s.nanos()) {
                client++;
            }
            if (t.startsWith("swap ")) {
                slot = Integer.parseInt(t.substring(5));
            } else if (t.equals("use_item")) {
                t += " " + slot;
            }
            out.add(new Sent(tick, client, t, sprint || (keys & 63) != 0));
            boolean move = t.startsWith("move ");
            boolean end = t.equals("end");
            if (t.startsWith("input ")) {
                keys = Integer.parseInt(t.substring(6));
            } else if (t.equals(SPRINT_ON) || t.equals(SPRINT_OFF)) {
                sprint = t.equals(SPRINT_ON);
            }
            if (move && !echo || end && !moved) {
                tick++;
            }
            moved = !end && (moved || move && !echo);
            echo = t.equals("accept");
        }
        return out;
    }

    /** The ticks with a packet {@code what} holds for. */
    public static Set<Integer> ticks(List<Sent> wire, Predicate<Sent> what) {
        Set<Integer> out = new TreeSet<>();
        for (Sent p : wire) {
            if (what.test(p)) {
                out.add(p.tick());
            }
        }
        return out;
    }

    /** The ticks that carried both. */
    public static Set<Integer> shared(List<Sent> wire, Predicate<Sent> a, Predicate<Sent> b) {
        Set<Integer> out = ticks(wire, a);
        out.retainAll(ticks(wire, b));
        return out;
    }

    /** The client ticks with a packet {@code what} holds for. */
    public static Set<Integer> clientTicks(List<Sent> wire, Predicate<Sent> what) {
        Set<Integer> out = new TreeSet<>();
        for (Sent p : wire) {
            if (what.test(p)) {
                out.add(p.client());
            }
        }
        return out;
    }

    /** The client ticks the server heard no end of: Blink Charge kept them for its bank. */
    public static Set<Integer> banked(List<Sent> wire) {
        Set<Integer> out = new TreeSet<>();
        for (int i = 1; !wire.isEmpty() && i < wire.getLast().client(); i++) {
            out.add(i);
        }
        out.removeAll(clientTicks(wire, p -> p.is("end")));
        return out;
    }

    /** One tick as text, for a note. */
    public static String show(List<Sent> wire, int tick) {
        StringBuilder b = new StringBuilder("#").append(tick);
        for (Sent p : wire) {
            if (p.tick() == tick) {
                b.append(" | ").append(p.text());
            }
        }
        return b.toString();
    }
}
