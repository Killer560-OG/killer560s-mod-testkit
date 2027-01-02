package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.mixin.AccessorConnection;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.inventory.MenuType;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 62-argrim-1231-closeorder: a chest's window arrives while the input that lets the sneak go is still queued for the network
 * thread. Auto Close Chest's close must reach the server behind that input, or GrimAC's MultiActionsD sees it sent sneaking.
 */
final class CloseOrder1231Cases {

    private CloseOrder1231Cases() {
    }

    static void register(Session s) {
        if (Mod.isCheat()) {
            Pairs1222.both(s, "62-argrim-1231-closeorder", CloseOrder1231Cases::run);
        }
    }

    private static void run(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        ctx.waitTicks(20); // a close waits out the gap behind the one before it
        List<String> wire = new CopyOnWriteArrayList<>();
        CountDownLatch up = new CountDownLatch(1);
        Consumer<Packet<?>> before = ctx.computeOnClient(mc -> PacketTrace.tap);
        ctx.getInput().holdKey(o -> o.keyShift);
        boolean held = true;
        try {
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> {
                PacketTrace.wire = p -> {
                    if (p instanceof ServerboundPlayerInputPacket in) {
                        wire.add(in.input().shift() ? "sneak" : "still");
                    } else if (p instanceof ServerboundContainerClosePacket) {
                        wire.add("close");
                    }
                };
                PacketTrace.tap = p -> {
                    if (before != null) {
                        before.accept(p);
                    }
                    if (p instanceof ServerboundPlayerInputPacket in && !in.input().shift()) {
                        up.countDown();
                    }
                };
                ClientboundOpenScreenPacket open = new ClientboundOpenScreenPacket(0, MenuType.GENERIC_9x3, Component.literal("Chest"));
                ((AccessorConnection) mc.getConnection().getConnection()).testkit$channel().eventLoop().execute(() -> {
                    try {
                        // The window is read in the moment the client thread hands over its input.
                        if (up.await(2, TimeUnit.SECONDS)) {
                            Thread.sleep(5);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    ModUnderTest.staticCall("com.killer560.hub.autoclosechest.AutoCloseChestFeature", "autoClose",
                            new Class<?>[]{ClientboundOpenScreenPacket.class}, new Object[]{open});
                });
            });
            ctx.getInput().releaseKey(o -> o.keyShift);
            held = false;
            GrimAutoRoutesTests.waitFor(ctx, 40, () -> wire.contains("close"));
            ctx.waitTicks(10);
        } finally {
            if (held) {
                ctx.getInput().releaseKey(o -> o.keyShift);
            }
            ctx.runOnClient(mc -> {
                PacketTrace.wire = null;
                PacketTrace.tap = before;
            });
        }
        c.note("on the wire: " + wire);
        GrimAutoRoutesTests.check(wire.contains("still") && wire.contains("close"), "the sneak or the close never went out: " + wire);
        GrimAutoRoutesTests.check(wire.indexOf("still") < wire.indexOf("close"), "the close passed the input that let the sneak go: " + wire);
    }
}
