package dev.testkit.gametest.hx;

import dev.testkit.harness.WireCapture;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The wire of a same-tick case, client tick by tick, for a GrimAC look check (etherpath-click-1129): every use_item with
 * its look and held item, every movement packet's look, the tick-end packet, swaps, digs, sneaks, teleport accepts, and
 * each GrimAC flag line as it came in. {@link #lookMismatches} counts the ticks whose use_item look the tick's movement
 * packet did not report (GrimAC BadPacketsJ's shape).
 */
final class HxWireDump {

    private static final List<String> IN = new ArrayList<>();
    private static java.util.function.Consumer<Packet<?>> prevIn;

    private HxWireDump() {
    }

    static void start() {
        synchronized (IN) {
            IN.clear();
        }
        WireCapture.describe = HxWireDump::describe;
        WireCapture.start();
        prevIn = dev.testkit.harness.PacketTrace.inTap;
        java.util.function.Consumer<Packet<?>> chain = prevIn;
        dev.testkit.harness.PacketTrace.inTap = p -> {
            if (chain != null) chain.accept(p);
            String s = null;
            if (p instanceof ClientboundSystemChatPacket ch && ch.content().getString().contains("Grim")) {
                s = ch.content().getString();
            } else if (p instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket pp) {
                s = pp.toString();
                s = s.substring(0, Math.min(160, s.length()));
            }
            if (s != null) {
                synchronized (IN) {
                    if (IN.size() < 400) IN.add(System.nanoTime() + " t" + tick() + " <" + s);
                }
            }
        };
    }

    static void stop() {
        WireCapture.stop();
        WireCapture.describe = null;
        dev.testkit.harness.PacketTrace.inTap = prevIn;
    }

    private static long tick() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? -1 : mc.level.getGameTime();
    }

    private static String describe(Object p) {
        String s;
        if (p instanceof ServerboundUseItemPacket u) {
            var pl = Minecraft.getInstance().player;
            s = String.format(Locale.ROOT, "USE %.3f/%.3f %s", dev.testkit.compat.McPackets.useItemYRot(u),
                    dev.testkit.compat.McPackets.useItemXRot(u), pl == null ? "?"
                            : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(pl.getMainHandItem().getItem()).getPath());
        } else if (p instanceof ServerboundMovePlayerPacket m) {
            s = m.hasRotation() ? String.format(Locale.ROOT, "MOVE rot %.3f/%.3f%s", m.getYRot(0f), m.getXRot(0f),
                    m.hasPosition() ? " +pos" : "") : (m.hasPosition() ? "MOVE pos" : "MOVE flag");
        } else if (p instanceof ServerboundSetCarriedItemPacket h) {
            s = "carried " + h.getSlot();
        } else if (p instanceof ServerboundPlayerActionPacket a) {
            s = "action " + a.getAction();
        } else if (p instanceof ServerboundPlayerInputPacket in) {
            s = "input shift=" + in.input().shift();
        } else {
            s = p.getClass().getSimpleName().replace("Serverbound", "").replace("Packet", "");
        }
        return "t" + tick() + " " + s;
    }

    /** Ticks (between two tick-end packets) whose last use_item look differs from the tick's movement look. */
    static int lookMismatches(List<String> out) {
        int bad = 0;
        String use = null;
        String moveRot = null;
        for (WireCapture.Sent w : WireCapture.snapshot()) {
            String t = w.text();
            int sp = t.indexOf(' ');
            String body = sp < 0 ? t : t.substring(sp + 1);
            if (body.startsWith("USE ")) {
                use = body.substring(4, body.lastIndexOf(' '));
            } else if (body.startsWith("MOVE rot ")) {
                moveRot = body.substring(9).replace(" +pos", "");
            } else if (body.equals("ClientTickEnd")) {
                use = null;
                moveRot = null;
            }
            if (use != null && moveRot != null && !use.equals(moveRot) && body.startsWith("MOVE rot ")) {
                bad++;
                if (out != null && out.size() < 40) out.add(t + " after use " + use);
            }
        }
        return bad;
    }

    /** The whole wire and the flags, merged by time, from the first flag minus {@code before} packets (all if no flag). */
    static List<String> lines(int before, int max) {
        List<String> all = new ArrayList<>();
        List<WireCapture.Sent> sent = WireCapture.snapshot();
        List<String> in;
        synchronized (IN) {
            in = new ArrayList<>(IN);
        }
        int i = 0;
        for (WireCapture.Sent s : sent) {
            while (i < in.size() && Long.parseLong(in.get(i).substring(0, in.get(i).indexOf(' '))) < s.nanos()) {
                all.add(in.get(i++).substring(in.get(i - 1).indexOf(' ') + 1));
            }
            if (!s.text().contains("KeepAlive") && !s.text().contains("Pong") && !s.text().contains("ChunkBatch")) {
                long ms = System.currentTimeMillis() - (System.nanoTime() - s.nanos()) / 1_000_000L;
                all.add(new java.text.SimpleDateFormat("HH:mm:ss.SSS").format(new java.util.Date(ms)) + " >" + s.text());
            }
        }
        while (i < in.size()) {
            all.add(in.get(i++).substring(in.get(i - 1).indexOf(' ') + 1));
        }
        int first = 0;
        for (int k = 0; k < all.size(); k++) {
            if (all.get(k).contains("Grim")) {
                first = Math.max(0, k - before);
                break;
            }
        }
        return all.subList(first, Math.min(all.size(), first + max));
    }
}
