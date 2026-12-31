package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Nightmare's setup (his settings screenshot, 12-31): a node awaiting 2 secrets with a wither essence and a chest beside
 * the landing, Pause While Sneaking off, at his ping. Both must be taken and the route must go on.
 */
final class NightmareAura1231Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";

    private NightmareAura1231Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-1231-nightmare-p150-cd100", c -> run(c, 150, 100, false));
        s.testExpectingFlags("62-argrim-1231-nightmare-p150-cd100-norotate", c -> run(c, 150, 100, true));
        s.test("62-argrim-1231-nightmare-p150-cd50", c -> run(c, 150, 50, false));
        s.test("62-argrim-1231-nightmare-p40-cd50", c -> run(c, 40, 50, false));
    }

    private static void run(Session c, int ping, int cooldown, boolean noRotate) {
        var ctx = c.ctx();
        int f = GrimAutoRoutesTests.F;
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        // A case that stopped early can leave "just finished" set, which would latch the next one's start node.
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "clearJustFinished"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                new Class<?>[]{String.class}, new Object[]{"testkit nightmare"}));
        BlockPos[] at = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
            return new BlockPos[]{GrimAutoRoutesTests.real(frame, 15, f, 7), GrimAutoRoutesTests.real(frame, 13, f, 7)};
        });
        String chest = at[0].getX() + " " + at[0].getY() + " " + at[0].getZ();
        String skull = at[1].getX() + " " + at[1].getY() + " " + at[1].getZ();
        try {
            c.server().command("setblock " + chest + " minecraft:chest");
            c.server().command("setblock " + skull + " minecraft:player_head{profile:{id:[I;677717835,815216974,"
                    + "-2125861790,-1670195120],name:\"WitherEssence\"}}");
            var first = GrimAutoRoutesTests.ew(6, 6, 14, 6, true);
            var second = GrimAutoRoutesTests.ew(14, 6, 14, 14, false);
            second.addProperty("awaitEnabled", true);
            second.addProperty("await", "SECRET");
            second.addProperty("amount", 2);
            GrimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, GrimAutoRoutesTests.relYawTo(6, 6, 14, 6),
                    GrimAutoRoutesTests.pitchTo(6, 6, 14, 6));
            ctx.runOnClient(mc -> {
                Latency.remove();
                Latency.install(ping);
                Object cfg = ModUnderTest.config(CHEAT);
                for (String on : List.of("setAuraChests", "setAuraEssence", "setAuraRedstoneKey", "setAuraPlaceRedstoneKey",
                        "setAuraSwing", "setAuraLevers")) {
                    ModUnderTest.set(cfg, on, true);
                }
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraNoRotate", noRotate);
                ModUnderTest.call(cfg, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
                ModUnderTest.call(cfg, "setAuraSkullRange", new Class<?>[]{double.class}, new Object[]{4.5});
                ModUnderTest.call(cfg, "setAuraCooldownMs", new Class<?>[]{int.class}, new Object[]{cooldown});
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            ctx.waitTicks(10);
            long m = LogTap.mark();
            int windows = windows(ctx);
            GrimAutoRoutesTests.startSampling(ctx);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(first, second));
            boolean done = GrimAutoRoutesTests.waitFor(ctx, 120, () -> GrimAutoRoutesTests.logHas(m, "complete"));
            var s = GrimAutoRoutesTests.stopSampling(ctx);
            GrimAutoRoutesTests.printTrace("nightmare", s);
            long clicks = s.stream().flatMap(x -> x.out().stream()).filter("use_item_on"::equals).count();
            int opened = windows(ctx) - windows;
            String line = "route complete " + done + ", chest windows " + opened + ", use_item_on " + clicks;
            c.note(line);
            c.check(opened >= 1, "Secret Aura never opened the chest - " + line);
            c.check(clicks >= 2, "no click on both secrets - " + line);
            c.check(done, "the await was never met - " + line);
            // A bug report's log has to say how each click was made, or a chest the server did not open cannot be explained.
            c.check(GrimAutoRoutesTests.logHas(m, " sneak=") && GrimAutoRoutesTests.logHas(m, " feet=") && GrimAutoRoutesTests.logHas(m, " norotate=" + noRotate
                    + " cooldownMs=" + cooldown + " routeAwait="), "the click line does not say how the click was made - " + line);
            if (!noRotate) {   // No Rotate flags GrimAC and says so on its switch
                GrimAutoRoutesTests.noteFlags(c, s);
            }
        } finally {
            ctx.runOnClient(mc -> {
                Latency.remove();
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraNoRotate", false);
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraPauseWhileSneaking", true);
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraCooldownMs", 250);
            });
            c.server().command("setblock " + chest + " minecraft:air");
            c.server().command("setblock " + skull + " minecraft:air");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    private static int windows(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.util.ChestWindows", "count"));
    }
}
