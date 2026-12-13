package dev.testkit.harness;

import dev.testkit.mixin.AccessorConnection;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;

import net.fabricmc.fabric.api.event.Event;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.util.ArrayDeque;

/**
 * Holds the server's teleport answers (ClientboundPlayerPositionPacket) back from the client, and with them every packet
 * behind them, then lets them in at a chosen moment: between two client ticks ({@link #release()}, processed at the start of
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
    private static volatile int tick;
    private static volatile int pass;
    private static volatile int releaseAfter = -1;
    private static volatile int startAfter = -1;
    private static final Identifier EARLY = Identifier.fromNamespaceAndPath("testkit", "answergate_early");
    private static volatile long passedNanos;
    private static final int[] USE_TICK = {-1, -1};
    private static boolean ticking;

    private AnswerGate() {
    }

    /** Starts holding teleport answers and counting uses from zero. */
    public static void install() {
        install(0);
    }

    /**
     * Like {@link #install()}, but the first {@code passFirst} answers go through (a hand warp's own landing) and the
     * use count, use ticks and {@link #passedNanos()} start from the moment the last of them passes, so the route that
     * fires on that landing is gated from its first use.
     */
    public static void install(int passFirst) {
        uses = 0;
        held = 0;
        releaseOnUse = -1;
        releaseAfter = -1;
        startAfter = -1;
        pass = passFirst;
        passedNanos = 0L;
        USE_TICK[0] = -1;
        USE_TICK[1] = -1;
        holding = true;
        if (!ticking) {
            ticking = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(EARLY, mc -> {
                int f = USE_TICK[0];
                ChannelHandlerContext c = ctxRef;
                if (holding && startAfter >= 0 && f >= 0 && tick == f + startAfter && c != null) {
                    holding = false;
                    ((Gate) c.handler()).flushQueue(c);
                    mc.packetProcessor().processQueuedPackets();
                }
            });
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                int f = USE_TICK[0];
                if (holding && releaseAfter >= 0 && f >= 0 && tick == f + releaseAfter) {
                    release();
                }
                tick++;
            });
        }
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

    /** On the client thread: lets the held answers in and processes them now, before whatever this tick does next. */
    public static void releaseNow(Minecraft mc) {
        holding = false;
        ChannelHandlerContext c = ctxRef;
        if (c != null) {
            // fireChannelRead off the event loop only schedules the read: wait for it, then the packets are queued here.
            c.executor().submit(() -> ((Gate) c.handler()).flushQueue(c)).awaitUninterruptibly(1000L);
            mc.packetProcessor().processQueuedPackets();
        }
    }

    /** Releases when the client sends its {@code n}th use_item since {@link #install()}. */
    public static void releaseOnUse(int n) {
        releaseOnUse = n;
    }

    /** Lets the held answers in at the end of the client tick {@code n} ticks after the first use (processed at the start of the next). */
    public static void releaseAfterFirstUse(int n) {
        releaseAfter = n;
    }

    /**
     * Lets the held answers in on the client thread at the very start of the client tick {@code n} ticks after the first use,
     * ahead of every mod's tick handler: the answer is known to the mod before anything it does in that tick.
     */
    public static void releaseAtStartAfterFirstUse(int n) {
        startAfter = n;
    }

    /** Client tick numbers of the first and second use_item since the gate started, -1 until they go out. */
    public static int useTick(int index) {
        return USE_TICK[index];
    }

    public static long passedNanos() {
        return passedNanos;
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
            if (n <= 2) {
                USE_TICK[n - 1] = tick;
            }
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

        private Object next() {
            synchronized (queue) {
                return queue.pollFirst();
            }
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            ctxRef = ctx;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (holding && msg instanceof ClientboundPlayerPositionPacket && pass > 0) {
                if (--pass == 0) {
                    uses = 0;
                    USE_TICK[0] = -1;
                    USE_TICK[1] = -1;
                    passedNanos = System.nanoTime();
                }
                ctx.fireChannelRead(msg);
                return;
            }
            boolean position = holding && msg instanceof ClientboundPlayerPositionPacket;
            if (position || queued()) {
                // Everything behind a held answer waits behind it, in order, as on a real connection: the pings after it too, so
                // GrimAC sees the client's moves before the answer as moves before the teleport.
                synchronized (queue) {
                    queue.addLast(msg);
                }
                if (position) {
                    held++;
                }
                return;
            }
            ctx.fireChannelRead(msg);
        }

        private boolean queued() {
            synchronized (queue) {
                return !queue.isEmpty();
            }
        }

        void flushQueue(ChannelHandlerContext ctx) {
            for (Object m = next(); m != null; m = next()) {
                ctx.fireChannelRead(m);
            }
        }
    }
}
