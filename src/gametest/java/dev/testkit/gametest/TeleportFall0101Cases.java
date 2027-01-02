package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * A teleport a few hundredths up that he falls back from in one tick (Hypixel's answer to a Wither Impact straight down):
 * the fall's position has to go before his next turn, else the turn claims the ground where the server has him in the air.
 */
final class TeleportFall0101Cases {

    private TeleportFall0101Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-0101-tpfall", c -> run(c, false));
        Pairs1222.both(s, "62-argrim-0101-tpfall-same-use", c -> run(c, true));
    }

    private static void run(Session c, boolean use) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        List<String> wire = Collections.synchronizedList(new ArrayList<>());
        try {
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            ctx.waitTicks(30);
            double floor = ctx.computeOnClient(mc -> mc.player.getY());
            Consumer<Packet<?>> tap = p -> {
                if (p instanceof ClientboundPlayerPositionPacket) {
                    wire.add("tp");
                } else if (p instanceof ServerboundMovePlayerPacket m) {
                    wire.add((m.hasPosition() ? Math.abs(m.getY(0) - floor) < 1.0E-4 ? "floor" : "pos" : "")
                            + (m.hasRotation() ? "+turn" : "") + (m.isOnGround() ? "+ground" : ""));
                }
            };
            GrimAutoRoutesTests.startSampling(ctx);
            PacketTrace.inTap = tap;
            PacketTrace.tap = tap;
            c.server().command("execute as @a at @s run tp @s ~ ~0.05 ~");
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 40, () -> wire.contains("tp")), "the teleport never came");
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                mc.player.setYRot(mc.player.getYRot() + 25f);
                if (use) {
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                }
            });
            ctx.waitTicks(5);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            List<String> after;
            synchronized (wire) {
                after = new ArrayList<>(wire.subList(wire.indexOf("tp") + 1, wire.size()));
            }
            c.note("tpfall: after the teleport " + after);
            int fell = -1;
            int turned = -1;
            for (int i = 0; i < after.size(); i++) {
                if (fell < 0 && after.get(i).startsWith("floor")) {
                    fell = i;
                }
                if (turned < 0 && after.get(i).contains("+turn")) {
                    turned = i;
                }
            }
            GrimAutoRoutesTests.check(turned >= 0, "his turn never went out (nothing tested): " + after);
            GrimAutoRoutesTests.check(fell >= 0 && fell <= turned, "his turn went before the position he fell back to: " + after);
            GrimAutoRoutesTests.noteFlags(c, s);
        } finally {
            PacketTrace.tap = null;
            PacketTrace.inTap = null;
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
