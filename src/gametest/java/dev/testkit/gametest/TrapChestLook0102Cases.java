package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * A trap room's held walk to a breaker that waits for a chest the server has not shown: the walk node's own pitch is on the
 * floor, so the body's pitch has to go to the chest on the way (the yaw stays the walk's), each time beside his own use,
 * attack, swap, menu click or teleport, and on a second run.
 */
final class TrapChestLook0102Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final Map<String, Integer> EVERY = Map.of("use", 5, "attack", 5, "swap", 1, "click", 5, "tp", 7);

    private TrapChestLook0102Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-0102-trapchestlook", c -> row(c, null));
        for (String how : List.of("use", "attack", "swap", "click", "tp", "again")) {
            Pairs1222.both(s, "62-argrim-0102-trapchestlook-same-" + how, c -> row(c, how));
        }
    }

    private static void row(Session c, String how) {
        ClientGameTestContext ctx = c.ctx();
        int f = GrimAutoRoutesTests.F;
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("kill @e[type=item]");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        int[] rel = {14, f, 23};   // straight on past the breaker
        BlockPos at = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), rel[0], rel[1], rel[2]));
        JsonObject walk = GrimAutoRoutesTests.node("WALK", 14, 6, 0f, 75f);
        walk.addProperty("start", true);
        JsonObject wait = GrimAutoRoutesTests.node("DUNGEON_BREAKER", 14, 21, 0f, 75f);
        wait.addProperty("awaitEnabled", true);
        wait.addProperty("await", "SECRET");
        wait.addProperty("amount", 1);
        SameTick.Act act = how == null || how.equals("again") ? null : SameTickActs.WORLD.get(how);
        boolean[] acting = {false};
        BooleanSupplier beat = act == null ? () -> false : SameTickActs.every(EVERY.get(how));
        try {
            ctx.runOnClient(mc -> {
                Mod.setField("autosecret.SecretSpots", "chestSpotsForTest", List.of(at));
                Mod.setField("autotrap.AutoTrap", "testTrapRoom", GrimAutoRoutesTests.room);
                Object cfg = ModUnderTest.config(CHEAT);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            for (int run = 1; run <= ("again".equals(how) ? 2 : 1); run++) {
                GrimAutoRoutesTests.setBlocks(ctx, Map.of(rel, "minecraft:air"));
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
                    ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                            new Class<?>[]{String.class}, new Object[]{"testkit trap chest look"});
                });
                GrimAutoRoutesTests.tpRel(ctx, 14.5, 4.5, 0f, 0f);
                ctx.waitTicks(10);
                GrimAutoRoutesTests.writeRoute(ctx, List.of(walk, wait));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
                long m = LogTap.mark();
                boolean seen = false;
                GrimAutoRoutesTests.startSampling(ctx);
                String report = "";
                try (SameTickActs.Round r = SameTickActs.round(c, act, () -> acting[0] && beat.getAsBoolean(),
                        p -> looks(p, at), 7, 8)) {
                    walkOntoLookingDown(ctx);
                    acting[0] = true;
                    for (int i = 0; i < 40 && GrimAutoRoutesTests.relPos(ctx).z < 19.5; i++) {
                        if (act == SameTick.Act.TP && i > 2 && i % EVERY.get(how) == 0) {
                            c.server().command(SameTickActs.TP_HERE);
                        }
                        ctx.waitTick();
                        seen |= ctx.computeOnClient(mc -> HiddenChest1231Cases.looked(mc, at));
                    }
                    acting[0] = false;
                    r.close();
                    if (act != null) {
                        report = r.tick.report();
                        c.check(r.tick.done() > 0, "his action never reached the wire: " + report);
                    }
                }
                c.note("run " + run + ": looked at the chest on the way " + seen + " " + report);
                c.check(seen, "the walk never looked at the hidden chest before he got to the breaker (run " + run + ")");
                GrimAutoRoutesTests.setBlocks(ctx, Map.of(rel, "minecraft:chest[facing=north]"));
                boolean clicked = GrimAutoRoutesTests.waitFor(ctx, 60,
                        () -> GrimAutoRoutesTests.logHas(m, "click sent: kind=chest"));
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop",
                            new Class<?>[]{String.class}, new Object[]{"test over"});
                    if (mc.player.containerMenu != mc.player.inventoryMenu) {
                        mc.player.closeContainer();
                    }
                });
                ctx.waitTicks(5);
                List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
                if ("click".equals(how)) {
                    // his own menu click under the walk's keys, as in 62-argrim-1226-newtrapup-same-click
                    Scenario.acceptedFlag = l -> l.contains("MultiActionsC");
                }
                GrimAutoRoutesTests.noteFlags(c, s);
                c.check(clicked, "the chest was never clicked (run " + run + ")");
            }
            c.check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            ctx.runOnClient(mc -> {
                Mod.setField("autosecret.SecretSpots", "chestSpotsForTest", null);
                Mod.setField("autotrap.AutoTrap", "testTrapRoom", null);
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
            });
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(rel, "minecraft:air"));
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    /** As walkOnto(14.5, 4.5 onto 14, 6), but looking at the floor, as his breaker node leaves him: a level look is already
     *  on the chest without the route turning. */
    private static void walkOntoLookingDown(ClientGameTestContext ctx) {
        GrimAutoRoutesTests.tpRel(ctx, 14.5, 4.5, 0f, 75f);
        ctx.waitTicks(10);
        ctx.getInput().holdKey(o -> o.keyUp);
        try {
            GrimAutoRoutesTests.waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.RouteExecutor", "isRunning")));
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
        }
    }

    private static boolean looks(Packet<?> p, BlockPos at) {
        Minecraft mc = Minecraft.getInstance();
        return p instanceof ServerboundMovePlayerPacket move && move.hasRotation() && mc.player != null
                && HiddenChest1231Cases.off(mc.player.position(), move.getYRot(0), move.getXRot(0), at)
                <= HiddenChest1231Cases.LOOK_DEGREES;
    }
}
