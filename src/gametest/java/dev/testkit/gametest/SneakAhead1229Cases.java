package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 62-argrim-1229-turnsneak-warp-* (mod turnsneak-1229): an Etherwarp stacked behind a Boom or a Breaker node. The sneak
 * goes on the wire in the tick of the node's last click, so the warp never stands waiting for it. {@code -same-*}: his action there.
 */
final class SneakAhead1229Cases {

    private static boolean hooked;
    private static volatile long tick;
    private static volatile long dig = -1;
    private static volatile long last = -1;
    private static volatile long sneak = -1;
    private static volatile long warp = -1;

    private SneakAhead1229Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1229-turnsneak-warp-boom", c -> run(c, true, null));
        Pairs1222.both(s, "62-argrim-1229-turnsneak-warp-breaker", c -> run(c, false, null));
        Pairs1222.both(s, "62-argrim-1229-turnsneak-warp-same-second", c -> {
            run(c, true, null);
            run(c, false, null);
        });
        Object[][] acts = {{"use", SameTick.Act.USE}, {"attack", SameTick.Act.ATTACK}, {"swap", SameTick.Act.SWAP},
                {"click", SameTick.Act.OPEN_CLICK}, {"tp", SameTick.Act.TP}};
        for (Object[] a : acts) {
            Pairs1222.both(s, "62-argrim-1229-turnsneak-warp-same-" + a[0], c -> run(c, false, (SameTick.Act) a[1]));
        }
    }

    private static void run(Session c, boolean boom, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> tick++);
        }
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int f = GrimAutoRoutesTests.F;
        JsonObject first;
        if (boom) {
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{13, f - 1, 13}, "minecraft:cracked_stone_bricks"));
            first = GrimAutoRoutesTests.node("BOOM", 13, 10, GrimAutoRoutesTests.relYawTo(13, 10, 13, 13), 30f);
        } else {
            Map<int[], String> put = new LinkedHashMap<>();
            JsonArray blocks = new JsonArray();
            for (int x = 12; x <= 14; x++) {
                put.put(new int[]{x, f + 1, 12}, "minecraft:snow_block");
                blocks.add(x + " " + (f + 1) + " 12");
            }
            GrimAutoRoutesTests.setBlocks(ctx, put);
            first = GrimAutoRoutesTests.node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
            first.add("blocks", blocks);
        }
        first.addProperty("start", true);
        GrimAutoRoutesTests.writeRoute(ctx, List.of(first, GrimAutoRoutesTests.ew(13, 10, 20, 10, false)));
        Consumer<Packet<?>> before = ctx.computeOnClient(mc -> PacketTrace.tap);
        SameTick[] st = {null};
        long mark = LogTap.mark();
        try {
            ctx.runOnClient(mc -> {
                dig = last = sneak = warp = -1;
                PacketTrace.tap = p -> {
                    if (before != null) {
                        before.accept(p);
                    }
                    if (p instanceof ServerboundPlayerActionPacket a && warp < 0
                            && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
                        dig = dig < 0 ? tick : dig;
                        last = tick;
                    }
                    if (p instanceof ServerboundPlayerInputPacket in && in.input().shift() && sneak < 0) {
                        sneak = tick;
                    }
                    if (p instanceof ServerboundUseItemPacket && warp < 0 && dig >= 0) {
                        warp = tick;
                    }
                };
            });
            if (act == SameTick.Act.ATTACK) {
                c.server().command("execute as @a at @s run summon minecraft:interaction ~ ~-1 ~ "
                        + "{width:40f,height:8f,response:true,Tags:[\"sametick\"]}");
                ctx.waitTicks(3);
            }
            if (act != null) {
                st[0] = ctx.computeOnClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundPlayerActionPacket
                        || p instanceof ServerboundPlayerInputPacket, 7, 8).armedBy(() -> dig >= 0
                        || LogTap.since(mark).stream().anyMatch(l -> l.contains("DUNGEON_BREAKER: ready"))));
                st[0].allow(act == SameTick.Act.SWAP ? 8 : 1);
            }
            GrimAutoRoutesTests.walkOnto(ctx, 13.5, 7.5, 13, 10);
            if (act == SameTick.Act.TP) {
                GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 60, () -> dig >= 0), "the node never clicked");
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> warp >= 0), "the warp never went (click "
                    + "at tick " + dig + ", sneak " + sneak + ")");
            ctx.waitTicks(20);
            c.note((boom ? "boom" : "breaker") + (act == null ? "" : " same " + act) + ": clicks tick " + dig + "-" + last
                    + ", sneak +" + (sneak - dig) + ", warp +" + (warp - dig));
            if (act != null) {
                SameTick.judge(c, st[0], "turnsneak warp", SameTick.Expect.ACTED);
                st[0] = null;
            }
            if (act == null) {
                GrimAutoRoutesTests.check(sneak == last, "the sneak did not go out in the tick of the node's last click: "
                        + "click " + last + ", sneak " + sneak);
                GrimAutoRoutesTests.check(LogTap.since(mark).stream().noneMatch(l -> l.contains("waiting for the sneak to "
                        + "reach the server")), "the warp stood waiting for the sneak");
                GrimAutoRoutesTests.check(GrimAutoRoutesTests.relPos(ctx).x > 19, "the warp did not land: "
                        + GrimAutoRoutesTests.relPos(ctx));
            }
        } finally {
            ctx.runOnClient(mc -> PacketTrace.tap = before);
            if (st[0] != null) {
                ctx.runOnClient(mc -> st[0].close());
            }
            c.server().command("kill @e[tag=sametick]");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
