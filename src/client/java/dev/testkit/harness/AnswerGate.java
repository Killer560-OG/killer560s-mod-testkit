package dev.testkit.harness;

import dev.testkit.mixin.AccessorConnection;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayDeque;

/**
 * Holds the server's teleport answers (ClientboundPlayerPositionPacket) back from the client while everything else
 * flows, then lets them in at a chosen moment: between two client ticks ({@link #release()}, processed at the start of
 * the next tick, before the mod's START handlers) or the moment the client sends its Nth use_item since
 * {@link #install()} ({@link #releaseOnUse(int)}, from the outbound tap: the answer is processed right after that use
 * went out, in the same tick). A late answer to a warp the server DID make, landing at an exact tick
 * (evestalls-1202: the mod's resend of a lost hop must not double-warp when the answer was only late).
 */
public final class AnswerGate {

    private static final String NAME = "testkit_answergate";
    private static final String BEFORE = "packet_handler";
    private static volatile int uses;
    private static volatile int releaseOnUse = -1;
    private static volatile int held;
    private static volatile boolean holding;
    private static volatile ChannelHandlerContext ctxRef;

    private AnswerGate() {
    }

    /** Starts holding teleport answers and counting uses from zero. */
    public static void install() {
        uses = 0;
        held = 0;
        releaseOnUse = -1;
        holding = true;
        Channel ch = channel();
        if (ch != null && ch.pipeline().get(NAME) == null) {
            ch.pipeline().addBefore(BEFORE, NAME, new Gate());
        }
    }

    /** Lets the held answers in now (and stops holding). */
    public static void release() {
        holding = false;
        ChannelHandlerContext c = ctxRef;
        if (c != null) {
            c.executor().execute(() -> {
                Gate g = (Gate) c.handler();
                g.flushQueue(c);
            });
        }
    }

    /** Releases when the client sends its {@code n}th use_item since {@link #install()}. */
    public static void releaseOnUse(int n) {
        releaseOnUse = n;
    }

    public static int uses() {
        return uses;
    }

    public static int held() {
        return held;
    }

    public static void remove() {
        holding = false;
        releaseOnUse = -1;
        Channel ch = channel();
        if (ch != null) {
            ch.eventLoop().execute(() -> {
                if (ch.pipeline().get(NAME) instanceof Gate g) {
                    g.flushQueue(ch.pipeline().context(g));
                    ch.pipeline().remove(g);
                }
            });
        }
        ctxRef = null;
    }

    /** From the outbound tap. */
    public static void onOutbound(Packet<?> packet) {
        if (packet instanceof ServerboundUseItemPacket && holding) {
            int n = ++uses;
            if (n == releaseOnUse) {
                release();
            }
        }
    }

    private static Channel channel() {
        ClientPacketListener l = Minecraft.getInstance().getConnection();
        return l == null ? null : ((AccessorConnection) l.getConnection()).testkit$channel();
    }

    private static final class Gate extends ChannelDuplexHandler {
        private final ArrayDeque<Object> queue = new ArrayDeque<>();

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            ctxRef = ctx;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (holding && msg instanceof ClientboundPlayerPositionPacket) {
                queue.addLast(msg);
                held++;
                return;
            }
            ctx.fireChannelRead(msg);
        }

        void flushQueue(ChannelHandlerContext ctx) {
            while (!queue.isEmpty()) {
                ctx.fireChannelRead(queue.pollFirst());
            }
        }
    }
}
