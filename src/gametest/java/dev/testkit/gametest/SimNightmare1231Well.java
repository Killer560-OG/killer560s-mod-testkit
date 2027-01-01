package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>96-ar-1231-nightmare-well</b> (mod nightmare-aura-1231): his Well spot under a running route. The route warps from the
 * floor cell beside the first wither essence (7,95,56) to a node that reaches both secrets and awaits two; the second
 * secret is the essence at (2,95,59), or a chest put there. Both must be clicked and the route must finish, at 150 ms with
 * his settings and at 40 ms with killer560's.
 */
final class SimNightmare1231Well {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final int FLOOR = 95;
    private static final int[] FIRST = {7, 95, 56};
    private static final int[] SECOND = {2, 95, 59};
    private static final int[] FROM = {8, 56};
    private static final int[] NODE = {4, 58};

    private SimNightmare1231Well() {
    }

    private record Round(int ping, int cooldown, boolean noRotate, boolean chest) {
    }

    static void run(ClientGameTestContext ctx) {
        List<String> bad = new ArrayList<>();
        try {
            SimAutoRoutesTests.room = "Well";
            for (Round r : List.of(new Round(150, 100, false, false), new Round(150, 100, false, true),
                    new Round(150, 100, true, true), new Round(150, 50, false, true), new Round(40, 50, false, true))) {
                String line = round(ctx, r);
                System.out.println("[96-ar-1231-nightmare-well] " + r + ": " + line);
                if (!line.startsWith("ok")) {
                    bad.add(r + ": " + line);
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                Latency.remove();
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraNoRotate", false);
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraPauseWhileSneaking", true);
                ModUnderTest.call(ModUnderTest.config(CHEAT), "setAuraCooldownMs", new Class<?>[]{int.class}, new Object[]{250});
            });
        }
        if (!bad.isEmpty()) {
            throw new AssertionError(String.join("; ", bad));
        }
    }

    private static String round(ClientGameTestContext ctx, Round r) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled"));
        SimAutoRoutesTests.resetRoutes(ctx);
        SimAutoRoutesTests.buildRoom(ctx, 0);
        SimAutoRoutesTests.giveHotbar(ctx);
        // Taken while he stands in the room: the live map has no frame once he is outside it.
        Object frame = ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"));
        String captured = block(ctx, frame, FIRST) + " / " + block(ctx, frame, SECOND);
        if (!captured.equals("player_head / player_head")) {
            return "setup: the room's essences are not where recorded: " + captured;
        }
        if (r.chest()) {
            AtomicReference<Boolean> done = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                BlockPos at = real(frame, SECOND);
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    server.overworld().setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState());
                    done.set(true);
                });
            });
            ctx.waitFor(mc -> done.get() != null, 200);
        }
        SimAutoRoutesTests.writeRoute(ctx, List.of(warp(), await()));
        ctx.runOnClient(mc -> {
            Latency.remove();
            Latency.install(r.ping());
            Object cfg = ModUnderTest.config(CHEAT);
            for (String on : List.of("setAuraChests", "setAuraEssence", "setAuraRedstoneKey", "setAuraPlaceRedstoneKey",
                    "setAuraSwing", "setAuraLevers")) {
                ModUnderTest.set(cfg, on, true);
            }
            ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
            ModUnderTest.set(cfg, "setAuraNoRotate", r.noRotate());
            ModUnderTest.call(cfg, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
            ModUnderTest.call(cfg, "setAuraSkullRange", new Class<?>[]{double.class}, new Object[]{4.5});
            ModUnderTest.call(cfg, "setAuraCooldownMs", new Class<?>[]{int.class}, new Object[]{r.cooldown()});
            ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
        });
        long mark = LogTap.mark();
        SimAutoRoutesTests.tpRelY(ctx, FROM[0] + 0.5, FLOOR, FROM[1] + 0.5, yaw(), pitch());
        int ticks = 0;
        for (; ticks < 160 && LogTap.since(mark).stream().noneMatch(l -> l.contains("route complete")); ticks++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        List<String> log = LogTap.since(mark);
        log.stream().filter(l -> l.contains("[SecretAura]") || l.contains("[AutoRoutes]") || l.contains("await secret"))
                .forEach(l -> System.out.println("    " + l));
        long clicks = log.stream().filter(l -> l.contains("[SecretAura] click sent") && l.contains(" routeAwait=")).count();
        boolean complete = log.stream().anyMatch(l -> l.contains("route complete"));
        return (clicks >= 2 && complete ? "ok" : "FAILED") + " clicks " + clicks + ", route complete " + complete
                + ", after " + ticks + " ticks";
    }

    private static float yaw() {
        return (float) Math.toDegrees(Math.atan2(-(NODE[0] - FROM[0]), NODE[1] - FROM[1]));
    }

    private static float pitch() {
        return (float) Math.toDegrees(Math.atan2(1.27, Math.hypot(NODE[0] - FROM[0], NODE[1] - FROM[1])));
    }

    private static JsonObject warp() {
        JsonObject o = node(FROM, yaw(), pitch());
        o.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", NODE[0] + 0.5, FLOOR + 0.05, NODE[1] + 0.5));
        o.addProperty("start", true);
        return o;
    }

    /** Held at the reach spot until both secrets are taken. It only turns: a warp from here landed back on the start node and looped. */
    private static JsonObject await() {
        JsonObject o = node(NODE, yaw() + 180f, pitch());
        o.addProperty("type", "ROTATE");
        o.addProperty("awaitEnabled", true);
        o.addProperty("await", "SECRET");
        o.addProperty("amount", 2);
        return o;
    }

    private static JsonObject node(int[] at, float yaw, float pitch) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "ETHERWARP");
        o.addProperty("x", at[0] + 0.5);
        o.addProperty("y", (double) FLOOR);
        o.addProperty("z", at[1] + 0.5);
        o.addProperty("yaw", yaw);
        o.addProperty("pitch", pitch);
        return o;
    }

    private static BlockPos real(Object frame, int[] rel) {
        return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock", new Class<?>[]{frame.getClass(), BlockPos.class},
                new Object[]{frame, new BlockPos(rel[0], rel[1], rel[2])});
    }

    private static String block(ClientGameTestContext ctx, Object frame, int[] rel) {
        return ctx.computeOnClient(mc -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(mc.level.getBlockState(real(frame, rel)).getBlock()).getPath());
    }
}
