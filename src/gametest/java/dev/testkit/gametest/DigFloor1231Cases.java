package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 62-argrim-1231-digfloor* (mod digfloor-warp-1231): a breaker node digs the seven-high column he stands on in a shaft,
 * and an etherwarp stacked on the same spot follows. Its block is only seen from the bottom. The warp waits for the fall
 * while the linger mines the blocks out of the node's reach, then goes from where he stands: every block gone, one use,
 * on its landing. -same-*: his use, attack, slot swap or a server teleport's accept in the warp's own server tick.
 */
final class DigFloor1231Cases {

    private static final int F = GrimAutoRoutesTests.F;
    private static final int TOP = 7;

    private DigFloor1231Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-1231-digfloor", c -> run(c, null));
        s.test("62-argrim-1231-digfloor-same-use", c -> run(c, SameTick.Act.USE));
        s.test("62-argrim-1231-digfloor-same-attack", c -> run(c, SameTick.Act.ATTACK));
        s.test("62-argrim-1231-digfloor-same-swap", c -> run(c, SameTick.Act.SWAP));
        s.test("62-argrim-1231-digfloor-same-tp", c -> run(c, SameTick.Act.TP));
    }

    private static void stage(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig"),
                "setBreakerAuraMultiBreak", true));
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int y = 0; y < TOP; y++) {
            put.put(new int[]{13, F + y, 12}, "minecraft:snow_block");
            blocks.add("13 " + (F + y) + " 12");
        }
        // The shaft: open at the bottom two blocks only, so no look reaches the landing from above them.
        for (int y = 2; y <= TOP + 2; y++) {
            for (int[] w : new int[][]{{12, 12}, {14, 12}, {13, 11}, {13, 13}}) {
                put.put(new int[]{w[0], F + y, w[1]}, "minecraft:stone");
            }
        }
        GrimAutoRoutesTests.setBlocks(ctx, put);
        JsonObject br = GrimAutoRoutesTests.node("DUNGEON_BREAKER", 13, 12, 0f, 0f);
        br.addProperty("y", (double) (F + TOP));
        br.add("blocks", blocks);
        br.addProperty("start", true);
        JsonObject warp = GrimAutoRoutesTests.ew(13, 12, 13, 18, false);
        warp.addProperty("y", (double) (F + TOP));
        GrimAutoRoutesTests.writeRoute(ctx, List.of(br, warp));
    }

    private static void onTop(Session c) {
        var at = c.ctx().computeOnClient(mc -> GrimAutoRoutesTests.real(ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 13, F + TOP, 12));
        c.hx().call("dungeon.tp", "x", at.getX() + 0.5, "y", (double) at.getY(), "z", at.getZ() + 0.5, "yaw", 0f,
                "pitch", 10f);
    }

    /** Relative teleports in every tick from the bottom of the drop until the warp's use is out, eight at most. */
    private static void teleportWhileFalling(Session c) {
        ClientGameTestContext ctx = c.ctx();
        java.util.function.IntSupplier uses = () -> ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                "com.killer560.hub.util.RightClick", "itemUsesSent"));
        int before = uses.getAsInt();
        for (int t = 0, sent = 0; t < 60 && sent < 8 && uses.getAsInt() == before; t++) {
            if (GrimAutoRoutesTests.relPos(ctx).y < F + 2) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                sent++;
            }
            ctx.waitTicks(1);
        }
    }

    private static void run(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        SameTick st = null;
        try {
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    // Every other tick: a click or scroll in every tick holds the digs for good (his click goes first).
                    SameTick s = SameTick.start(act, 2, p -> p instanceof ServerboundUseItemPacket, 0, 4).phaseWalk();
                    if (act == SameTick.Act.ATTACK) {
                        // His left click is also the route's "warp now": a few from the fall on, not one every tick.
                        s.digAnywhereWhen(() -> true).untilMet(4).armedBy(() -> mc.player.getY()
                                < GrimAutoRoutesTests.real(ModUnderTest.staticCall(
                                        "com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 13, F + TOP, 12).getY() - 1);
                    }
                    if (act == SameTick.Act.USE) {
                        s.behindFeature().allow(2);
                    }
                    return s;
                });
            }
            String line = "";
            for (int round = 0; round < (act == null ? 1 : 4) && (st == null || st.both() == 0); round++) {
                stage(c);
                long m = LogTap.mark();
                GrimAutoRoutesTests.startSampling(ctx);
                onTop(c);
                // The last round left him on the landing: wait until he is on the column, or that stale spot passes.
                GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 60, () -> {
                    Vec3 p = GrimAutoRoutesTests.relPos(ctx);
                    return Math.abs(p.z - 12.5) < 0.3 && p.y > F + 3;
                }), "premise: he never got on top of the column");
                if (act == SameTick.Act.TP) {
                    teleportWhileFalling(c);
                }
                boolean there = GrimAutoRoutesTests.waitFor(ctx, 120, () -> {
                    Vec3 p = GrimAutoRoutesTests.relPos(ctx);
                    return Math.abs(p.x - 13.5) < 0.3 && Math.abs(p.y - F) < 0.2 && Math.abs(p.z - 18.5) < 0.3;
                });
                ctx.waitTicks(10);
                var samples = GrimAutoRoutesTests.stopSampling(ctx);
                GrimAutoRoutesTests.printTrace("digfloor", samples);
                int firstDig = -1;
                int warpAt = -1;
                int uses = 0;
                for (var x : samples) {
                    if (firstDig < 0 && x.out().contains("player_action")) {
                        firstDig = x.tick();
                    }
                    for (String p : x.out()) {
                        if (p.equals("use_item")) {
                            uses++;
                            warpAt = x.tick();
                        }
                    }
                }
                int left = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
                    int n = 0;
                    for (int y = 0; y < TOP; y++) {
                        n += mc.level.getBlockState(GrimAutoRoutesTests.real(frame, 13, F + y, 12)).isAir() ? 0 : 1;
                    }
                    return n;
                });
                boolean waited = GrimAutoRoutesTests.logHas(m, "waiting for the drop");
                line = String.format(Locale.ROOT, "%s: landed %s, %d column block(s) left, %d use(s), first dig to warp %d "
                        + "tick(s), waited %s", act == null ? "alone" : act.name(), there, left, uses, warpAt - firstDig, waited);
                System.out.println("[62-argrim-1231-digfloor] " + line);
                c.note(line);
                if (act == null) {
                    GrimAutoRoutesTests.check(firstDig >= 0, "the breaker never dug: " + line);
                    GrimAutoRoutesTests.check(there, "the warp never reached its landing: " + line);
                    GrimAutoRoutesTests.check(left == 0, "blocks of the breaker node were left standing: " + line);
                    GrimAutoRoutesTests.check(waited && uses == 1, "not one warp after a wait: " + line);
                    GrimAutoRoutesTests.check(warpAt - firstDig <= 30, "the warp was late: " + line);
                } else {
                    GrimAutoRoutesTests.check(there && left == 0, "the route did not finish: " + line);
                }
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop",
                        new Class<?>[]{String.class}, new Object[]{"test"}));
            }
            if (st != null) {
                SameTick.judge(c, st, "Warp after a dug floor", act == SameTick.Act.SWAP ? SameTick.Expect.ACTED
                        : act == SameTick.Act.TP
                        || act == SameTick.Act.ATTACK ? SameTick.Expect.MET : SameTick.Expect.SHARE);
                st = null;
            }
            GrimAutoRoutesTests.check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop", new Class<?>[]{String.class},
                        new Object[]{"test"});
                dev.testkit.compat.McCompat.setScreen(mc, null);
                mc.player.getInventory().setSelectedSlot(3);
            });
        }
    }
}
