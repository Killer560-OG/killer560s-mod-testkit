package dev.testkit.gametest;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/** An Auto Routes dig the client takes out of its world itself is still a charge spent. */
final class ArBreakerCharges0101Cases {

    private static final String CHARGES = "com.killer560.hub.dungeonbreaker.BreakerCharges";

    private ArBreakerCharges0101Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-0101-brcount", ArBreakerCharges0101Cases::count);
    }

    private static int charges(Minecraft mc) {
        return (Integer) ModUnderTest.staticCall(CHARGES, "charges", new Class<?>[]{ItemStack.class},
                new Object[]{mc.player.getInventory().getItem(2)});
    }

    private static boolean air(ClientGameTestContext ctx, net.minecraft.core.BlockPos p) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(p).isAir());
    }

    /** Builds the blocks and a start breaker node that mines them, and walks him onto it. */
    private static List<net.minecraft.core.BlockPos> mine(Session c, int[][] at) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        JsonArray blocks = new JsonArray();
        for (int[] b : at) {
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{b[0], F, b[1]}, "minecraft:snow_block"));
            blocks.add(b[0] + " " + F + " " + b[1]);
        }
        JsonObject br = GrimAutoRoutesTests.node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
        br.add("blocks", blocks);
        br.addProperty("start", true);
        GrimAutoRoutesTests.writeRoute(ctx, List.of(br));
        List<net.minecraft.core.BlockPos> real = new java.util.ArrayList<>();
        for (int[] b : at) {
            real.add(ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), b[0], F, b[1])));
        }
        return real;
    }

    private static void run(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> GrimAutoRoutesTests.runStartedForTest(on));
    }

    private static void count(Session c) {
        ClientGameTestContext ctx = c.ctx();
        int[][] four = {{12, 11}, {13, 11}, {14, 11}, {12, 12}};
        try {
            List<net.minecraft.core.BlockPos> real = mine(c, four);
            run(ctx, true);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(CHARGES, "reset");
                ModUnderTest.staticCall(CHARGES, "setTestClock", new Class<?>[]{long.class}, new Object[]{1000L});
            });
            int before = ctx.computeOnClient(ArBreakerCharges0101Cases::charges);
            long m = LogTap.mark();
            GrimAutoRoutesTests.walkOnto(ctx, 13.5, 7.5, 13, 10);
            boolean gone = GrimAutoRoutesTests.waitFor(ctx, 60, () -> real.stream().allMatch(p -> air(ctx, p)));
            ctx.waitTicks(10);
            long sent = LogTap.since(m).stream().filter(l -> l.contains("Breaker dig sent")).count();
            int after = ctx.computeOnClient(ArBreakerCharges0101Cases::charges);
            c.note("charges " + before + " -> " + after + " after " + sent + " dig(s), all gone " + gone);
            c.check(before == 20, "premise: the count started at " + before);
            c.check(gone && sent == 4, "premise: " + sent + " dig(s), all gone " + gone);
            c.check(after == 16, "four blocks mined and the count reads " + after + ", not 16");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CHARGES, "reset"));
            run(ctx, false);
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
