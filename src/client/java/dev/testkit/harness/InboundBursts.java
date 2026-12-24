package dev.testkit.harness;

import dev.testkit.mixin.AccessorConnection;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.ArrayDeque;

/**
 * Everything the server sends waits and reaches the client together, in the order it was sent, each time {@link #flush} is
 * called: what a busy PC does to a sim's packets. The whole stream, for the reason {@link Latency} gives. Client thread only;
 * {@link #stop} hands on what still waits and takes the stage out.
 */
public final class InboundBursts {

    private static final String NAME = "testkit_bursts";

    private InboundBursts() {
    }

    public static void start() {
        Channel channel = channel();
        if (channel == null) {
            throw new IllegalStateException("no connection to hold packets on");
        }
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(NAME) == null) {
                channel.pipeline().addBefore("packet_handler", NAME, new Gate());
            }
        });
    }

    public static void flush() {
        release(false);
    }

    public static void stop() {
        release(true);
    }

    private static void release(boolean leave) {
        Channel channel = channel();
        if (channel == null) {
            return;
        }
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(NAME) instanceof Gate gate) {
                ChannelHandlerContext ctx = channel.pipeline().context(NAME);
                while (!gate.held.isEmpty()) {
                    ctx.fireChannelRead(gate.held.pollFirst());
                }
                if (leave) {
                    channel.pipeline().remove(NAME);
                }
            }
        });
    }

    private static Channel channel() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        return listener == null ? null : ((AccessorConnection) listener.getConnection()).testkit$channel();
    }

    /** Used on the channel's event loop only. */
    private static final class Gate extends ChannelInboundHandlerAdapter {
        private final ArrayDeque<Object> held = new ArrayDeque<>();

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            held.addLast(msg);
        }
    }
}
