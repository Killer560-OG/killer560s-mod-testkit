package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 62-argrim-1229-latechest* (mod chestlag-1229): a chest Secret Aura clicks on a route while the server lags, Auto Close
 * Chest off, so its window comes 2.5 or 5 s late. The route waits for two secrets: the late window must be closed, or it
 * waits under it for good. {@code -same-*}: his own action in the close's tick. {@code -wayout}: a chest window that
 * answers no click is closed after 5 s. {@code -his}: a chest he clicks himself stays open.
 */
final class LateChest1229Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String CLOSE = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";

    private static volatile int lagMs;
    /** Wall-clock ms the lag started (0: not yet). */
    private static volatile long lagAt;
    private static volatile int closes;

    private enum Extra { NONE, WAYOUT, HIS }

    private LateChest1229Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1229-latechest", c -> run(c, 2500, null, Extra.NONE));
        Pairs1222.both(s, "62-argrim-1229-latechest5", c -> run(c, 5000, null, Extra.NONE));
        Object[][] acts = {{"use", SameTick.Act.USE}, {"attack", SameTick.Act.ATTACK}, {"swap", SameTick.Act.SWAP},
                {"click", SameTick.Act.OPEN_CLICK}, {"tp", SameTick.Act.TP}};
        for (Object[] a : acts) {
            SameTick.Act act = (SameTick.Act) a[1];
            Pairs1222.both(s, "62-argrim-1229-latechest-same-" + a[0], c -> run(c, 2500, act, Extra.NONE));
        }
        Pairs1222.both(s, "62-argrim-1229-latechest-wayout", c -> run(c, 0, null, Extra.WAYOUT));
        Pairs1222.both(s, "62-argrim-1229-latechest-his", c -> run(c, 0, null, Extra.HIS));
    }

    private static void run(Session c, int lag, SameTick.Act act, Extra extra) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        JsonObject wait = node(10, 10, -90f);
        wait.addProperty("start", true);
        wait.addProperty("awaitEnabled", true);
        wait.addProperty("await", "SECRET");
        wait.addProperty("amount", 2);
        GrimAutoRoutesTests.writeRoute(ctx, List.of(wait, node(16, 10, 180f)));
        BlockPos first = real(ctx, 11, 12);
        BlockPos second = real(ctx, 9, 12);
        Consumer<Packet<?>> before = ctx.computeOnClient(mc -> PacketTrace.tap);
        SameTick[] st = {null};
        closes = 0;
        lagMs = 0;
        lagAt = 0;
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(CLOSE), "setEnabled", false);
                ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                        new Class<?>[]{String.class}, new Object[]{"testkit latechest"});
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setSecretAuraEnabled", true);
                PacketTrace.tap = p -> {
                    if (before != null) {
                        before.accept(p);
                    }
                    if (p instanceof ServerboundContainerClosePacket) {
                        closes++;
                    }
                    if (p instanceof ServerboundUseItemOnPacket && lagMs > 0) {
                        int ms = lagMs;
                        lagMs = 0;
                        lagAt = System.currentTimeMillis();
                        Latency.install(ms); // installed ahead of this click's write: its answer comes that late
                    }
                };
            });
            GrimAutoRoutesTests.walkOnto(ctx, 8.5, 10.5, 10, 10);
            check(until(ctx, 40, () -> running(ctx)), "the route never started");
            if (act == SameTick.Act.ATTACK) {
                c.server().command("execute as @a at @s run summon minecraft:interaction ~ ~-1 ~ "
                        + "{width:40f,height:8f,response:true,Tags:[\"sametick\"]}");
                ctx.waitTicks(3);
            }
            if (act != null) {
                st[0] = ctx.computeOnClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClosePacket, 7, 8)
                        .armedBy(() -> lagAt > 0));
                if (act == SameTick.Act.ATTACK) {
                    // at the window, the route stopped first: his left click skips a secret wait, and a sprint starting
                    // under his attack flags by itself
                    int had = windows(ctx);
                    st[0].armedBy(() -> {
                        boolean came = (Integer) ModUnderTest.staticCall("com.killer560.hub.util.ChestWindows", "count") > had;
                        if (came) {
                            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop",
                                    new Class<?>[]{String.class}, new Object[]{"latechest attack"});
                        }
                        return came;
                    }).allow(3); // vanilla drops the one in the close's tick
                }
            }
            int windows = windows(ctx);
            lagMs = lag;
            chest(c, first);
            if (lag > 0) {
                check(until(ctx, 100, () -> lagAt > 0), "Secret Aura never clicked the chest");
                // no second click: under this lag the aura gives the chest up and the route would no longer wait under it
                ctx.runOnClient(mc -> {
                    ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
                });
                ctx.waitTicks(8); // the answer is held by now
                ctx.runOnClient(mc -> Latency.remove()); // what is held still comes late, in order
                check(windows(ctx) == windows, "the window was not held back (nothing tested)");
                if (act == SameTick.Act.TP) {
                    Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
                    float[] look = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                    c.hx().call("dungeon.tp", "x", at.x, "y", at.y, "z", at.z, "yaw", look[0], "pitch", look[1]);
                }
            }
            check(until(ctx, 100, () -> windows(ctx) > windows), "the chest's window never came (nothing tested)");
            if (lag > 0) {
                long late = System.currentTimeMillis() - lagAt;
                c.note("the chest's window came " + late + " ms after the click");
                check(late >= lag - 100, "the window came after " + late + " ms, not " + lag);
            }
            check(until(ctx, 40, () -> shut(ctx) && closes > 0),
                    "the chest's window is still open: the route waits under it");
            ctx.waitTicks(20);
            check(shut(ctx), "a second chest window was left open");
            if (act != null) {
                // vanilla drops an attack in the tick a screen closes: it goes in one of the next two
                boolean atk = act == SameTick.Act.ATTACK;
                SameTick.judge(c, st[0], "latechest close",
                        atk || act == SameTick.Act.TP ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                if (atk) {
                    check(st[0].playerWithinTwoAfterFeature() > 0, "his left click never went out in the two ticks after the close");
                }
                st[0].close();
                st[0] = null;
            }
            if (act == SameTick.Act.ATTACK) {
                return; // his left click skips the secret wait, so this route has run out
            }
            check(running(ctx), "the route stopped");
            if (extra == Extra.WAYOUT) {
                c.hx().call("menu.open", "title", "Chest", "rows", 3);
                check(until(ctx, 40, () -> !shut(ctx)), "the second window never opened");
                ctx.waitTicks(40);
                check(!shut(ctx), "the window was closed at once, not by the way out");
                check(until(ctx, 120, () -> shut(ctx)), "the route still waits under a chest window after 8 s");
                check(running(ctx), "the route stopped under the window");
                return;
            }
            if (extra == Extra.HIS) {
                ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled"));
                chest(c, second);
                ctx.waitTicks(10);
                ctx.runOnClient(mc -> {
                    Vec3 to = Vec3.atBottomCenterOf(second).add(0, 0.5, 0).subtract(mc.player.getEyePosition());
                    mc.player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
                    mc.player.setXRot((float) -Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))));
                });
                ctx.waitTicks(3);
                ctx.getInput().pressKey(o -> o.keyUse);
                check(until(ctx, 40, () -> !shut(ctx)), "his chest never opened (nothing tested)");
                ctx.waitTicks(160);
                check(!shut(ctx), "the chest he opened himself was closed");
                return;
            }
            if (lag > 0) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                        first.getX(), first.getY(), first.getZ()));
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "setSecretAuraEnabled", true));
            }
            chest(c, second);
            chest(c, real(ctx, 10, 12)); // past 3 s of lag the route takes the first chest's count back: a second new one
            check(until(ctx, 160, () -> GrimAutoRoutesTests.relPos(ctx).x > 15.5), "the route never went on after the late chest (at "
                    + GrimAutoRoutesTests.relPos(ctx) + ")");
            check(until(ctx, 40, () -> shut(ctx)), "the second chest's window was left open");
        } finally {
            lagMs = 0;
            ctx.runOnClient(mc -> Latency.remove());
            SameTick open = st[0];
            ctx.runOnClient(mc -> {
                if (open != null) {
                    open.close();
                }
                PacketTrace.tap = before;
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
            });
            c.server().command("kill @e[tag=sametick]");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    private static JsonObject node(int x, int z, float yaw) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "WALK");
        o.addProperty("x", x + 0.5);
        o.addProperty("y", (double) GrimAutoRoutesTests.F);
        o.addProperty("z", z + 0.5);
        o.addProperty("yaw", yaw);
        o.addProperty("pitch", 0f);
        return o;
    }

    private static BlockPos real(ClientGameTestContext ctx, int x, int z) {
        return ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(ModUnderTest.staticCall(FRAME, "current"),
                x, GrimAutoRoutesTests.F, z));
    }

    private static void chest(Session c, BlockPos p) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", p.getX(), p.getY(), p.getZ()));
    }

    private static boolean running(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
    }

    private static int windows(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.util.ChestWindows", "count"));
    }

    private static boolean shut(ClientGameTestContext ctx) {
        return ctx.computeOnClient((Minecraft mc) -> mc.player.containerMenu == mc.player.inventoryMenu);
    }

    private static boolean until(ClientGameTestContext ctx, int ticks, BooleanSupplier cond) {
        for (int i = 0; i < ticks && !cond.getAsBoolean(); i++) {
            ctx.waitTick();
        }
        return cond.getAsBoolean();
    }

    private static void check(boolean ok, String what) {
        GrimAutoRoutesTests.check(ok, what);
    }
}
