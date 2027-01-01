package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
 * A node waits for a chest the server has not shown yet, and the server shows it only to a look within
 * {@value #LOOK_DEGREES} degrees of it (alpha, 12-31). The body's look goes to the spot and stays there, camera untouched,
 * then the chest is clicked and the route warps on. The look comes and goes {@value #ROUNDS} times before the chest may
 * show, each time beside his own use, attack, swap, menu click or teleport, and asked for twice.
 */
final class HiddenChest1231Cases {

    static final double LOOK_DEGREES = 30;
    private static final int ROUNDS = 4;
    private static final String AURA = "com.killer560.hub.cheatutils.SecretAuraFeature";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String SPOTS = "autosecret.SecretSpots";
    private static final Map<String, Integer> EVERY = Map.of("use", 7, "attack", 7, "swap", 1, "click", 5, "tp", 5);

    private static volatile boolean again;
    private static boolean hooked;
    private static int asks;

    private HiddenChest1231Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1231-hiddenchest", c -> row(c, null));
        for (String how : List.of("use", "attack", "swap", "click", "tp", "second")) {
            Pairs1222.both(s, "62-argrim-1231-hiddenchest-same-" + how, c -> row(c, how));
        }
    }

    /** Degrees between a look from {@code feet}'s standing eye and the middle of {@code at}. */
    static double off(Vec3 feet, float yaw, float pitch, BlockPos at) {
        Vec3 to = Vec3.atCenterOf(at).subtract(feet.add(0, 1.62, 0)).normalize();
        return Math.toDegrees(Math.acos(Math.clamp(to.dot(Vec3.directionFromRotation(pitch, yaw)), -1, 1)));
    }

    /** The look the server was last told meets the rule. */
    static boolean looked(Minecraft mc, BlockPos at) {
        float[] heard = (float[]) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "heardLook");
        return heard != null && off(mc.player.position(), heard[0], heard[1], at) <= LOOK_DEGREES;
    }

    private static void spots(Session c, List<BlockPos> at) {
        c.onClient(mc -> {
            Mod.setField(SPOTS, "chestSpotsForTest", at);
            return null;
        });
    }

    private static void row(Session c, String how) {
        ClientGameTestContext ctx = c.ctx();
        int f = GrimAutoRoutesTests.F;
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("kill @e[type=item]");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                if (again && mc.player != null) {
                    asks++;
                    ModUnderTest.staticCall(AURA, "turnAhead", new Class<?>[]{Minecraft.class}, new Object[]{mc});
                }
            });
        }
        int[] rel = {8, f, 8};   // behind him as he lands
        BlockPos at = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), rel[0], rel[1], rel[2]));
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall(AURA, "reset", new Class<?>[]{String.class}, new Object[]{"testkit hidden chest"});
        });
        JsonObject wait = GrimAutoRoutesTests.ew(6, 6, 14, 6, false);
        wait.addProperty("awaitEnabled", true);
        wait.addProperty("await", "SECRET");
        wait.addProperty("amount", 1);
        SameTick.Act act = how == null ? null : SameTickActs.WORLD.get(how);
        boolean route = act != SameTick.Act.ATTACK; // his left click skips a route's wait: that row looks with nothing waiting
        boolean[] acting = {false};
        BooleanSupplier beat = act == null ? () -> false : SameTickActs.every(EVERY.get(how));
        try {
            spots(c, List.of(at));
            GrimAutoRoutesTests.tpRel(ctx, 10.5, 16.5, 180f, 55f);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(CHEAT);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            long m = LogTap.mark();
            if (route) {
                GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(14, 14, 6, 6, true), wait));
                c.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> GrimAutoRoutesTests.logHas(m, "Loaded 1 route")), "the route never loaded");
            }
            ctx.waitTicks(10);
            GrimAutoRoutesTests.startSampling(ctx);
            asks = 0;
            again = "second".equals(how);
            if (route) {
                GrimAutoRoutesTests.tpRel(ctx, 14.5, 14.5, 180f, 55f);
                c.check(GrimAutoRoutesTests.waitLanded(ctx, 6, 6, 60) != null, "never landed on the node that waits");
            } else {
                GrimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, 180f, 55f);
                ctx.waitTicks(10);
            }
            int rounds = 0;
            int turned = 0;
            String bad = null;
            try (SameTickActs.Round r = SameTickActs.round(c, act, () -> acting[0] && beat.getAsBoolean(), p -> looks(p, at), 7, 8)) {
                acting[0] = true;
                for (; rounds < ROUNDS; rounds++) {
                    spots(c, List.of(at));
                    boolean seen = false;
                    for (int i = 0; i < 24; i++) {
                        if (act == SameTick.Act.TP && (i < 10 || i % EVERY.get(how) == 0)) {
                            c.server().command(SameTickActs.TP_HERE);
                        }
                        ctx.waitTick();
                        seen |= ctx.computeOnClient(mc -> looked(mc, at));
                    }
                    turned += seen ? 1 : 0;
                    spots(c, List.of());
                    ctx.waitTicks(14);
                }
                acting[0] = false;
                r.close();
                String report = r.tick.report();
                c.note((how == null ? "alone" : how) + ": looked in " + turned + " of " + ROUNDS + " rounds, " + report);
                if (act == SameTick.Act.USE_CLICK) {
                    bad = r.tick.done() == 0 || r.tick.playerWindows() == 0 ? "his action never reached the wire"
                            : r.tick.featureWindows() < 2 ? "the look did not come back after his action"
                            : r.tick.both() > 0 ? "the look went in his action's own tick" : null;
                } else if (act != null) {
                    // A held attack may share: the look then rides the movement packet behind his click (GrimAC judges the
                    // hit by the packet before too), so a player who keeps hitting does not block the chest. No flags, below.
                    bad = act == SameTick.Act.ATTACK && r.tick.featureWindows() < 2 ? "the look did not come back after his attack"
                            : r.tick.both() == 0 ? "his action and the look never shared a tick (nothing tested)" : null;
                }
                bad = bad == null ? null : bad + " - " + report;
            }
            c.check(turned == ROUNDS, "the body looked at the hidden chest in " + turned + " of " + ROUNDS + " waits");
            c.check(bad == null, bad);
            c.check(!"second".equals(how) || asks > 0, "the look was never asked for a second time (nothing tested)");
            // Now the chest may show: as soon as the server has heard a look at it.
            spots(c, List.of(at));
            c.check(GrimAutoRoutesTests.waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> looked(mc, at))), "no look at the chest in 40 ticks");
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(rel, "minecraft:chest[facing=north]"));
            for (int i = 0; i < 60 && ctx.computeOnClient(mc -> mc.player.containerMenu == mc.player.inventoryMenu); i++) {
                ctx.waitTick();
            }
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            boolean done = !route || GrimAutoRoutesTests.waitFor(ctx, 80, () -> GrimAutoRoutesTests.logHas(m, "complete"));
            ctx.waitTicks(10);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            c.check(GrimAutoRoutesTests.logHas(m, "click sent: kind=chest"), "the chest was never clicked");
            c.check(done, "the route did not go on after the chest");
            GrimAutoRoutesTests.noteFlags(c, s);
            c.check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            again = false;
            spots(c, null);
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled"));
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(rel, "minecraft:air"));
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    private static boolean looks(Packet<?> p, BlockPos at) {
        Minecraft mc = Minecraft.getInstance();
        return p instanceof ServerboundMovePlayerPacket move && move.hasRotation() && mc.player != null
                && off(mc.player.position(), move.getYRot(0), move.getXRot(0), at) <= LOOK_DEGREES;
    }
}
