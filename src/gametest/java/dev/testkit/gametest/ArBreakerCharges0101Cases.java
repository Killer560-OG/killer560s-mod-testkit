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
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.item.ItemStack;

/**
 * An Auto Routes dig the client takes out of its world itself is still a charge spent, and one the server refuses
 * ("not enough charges", block put back) is dug again once a charge is there. The refusal rows run under his own use,
 * inventory click, attack, swap and teleport, and twice over.
 */
final class ArBreakerCharges0101Cases {

    private static final String CHARGES = "com.killer560.hub.dungeonbreaker.BreakerCharges";
    private static final String REFUSAL = "You don't have enough charges to break this block right now!";

    private ArBreakerCharges0101Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("62-argrim-0101-brcount", ArBreakerCharges0101Cases::count);
        s.test("62-argrim-0101-brrefused", c -> refused(c, null, 1));
        s.test("62-argrim-0101-brrefused-same-again", c -> refused(c, null, 2));
        s.test("62-argrim-0101-brrefused-same-use", c -> refused(c, SameTick.Act.USE_CLICK, 1));
        s.test("62-argrim-0101-brrefused-same-click", c -> refused(c, SameTick.Act.OPEN_CLICK, 1));
        s.test("62-argrim-0101-brrefused-same-attack", c -> refused(c, SameTick.Act.ATTACK, 1));
        s.test("62-argrim-0101-brrefused-same-swap", c -> refused(c, SameTick.Act.SWAP, 1));
        s.test("62-argrim-0101-brrefused-same-tp", c -> refused(c, SameTick.Act.TP, 1));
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

    private static void refused(Session c, SameTick.Act act, int times) {
        ClientGameTestContext ctx = c.ctx();
        String label = "refused" + (act == null ? "" : " " + act) + (times > 1 ? " twice" : "");
        SameTick st = null;
        try {
            net.minecraft.core.BlockPos p = mine(c, new int[][]{{10, 10}}).get(0);
            run(ctx, true);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CHARGES, "reset"));
            if (act == SameTick.Act.OPEN_CLICK) {
                ctx.runOnClient(mc -> Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", true));
            }
            GrimAutoRoutesTests.startSampling(ctx);
            GrimAutoRoutesTests.walkOnto(ctx, 13.5, 7.5, 13, 10);
            c.check(GrimAutoRoutesTests.waitFor(ctx, 60, () -> air(ctx, p)), "premise: the node never mined its block");
            for (int time = 1; time <= times; time++) {
                ctx.waitTicks(3);
                c.server().command("execute as @a at @s run setblock " + p.getX() + " " + p.getY() + " " + p.getZ()
                        + " minecraft:snow_block");
                c.server().command("tellraw @a {\"text\":\"" + REFUSAL + "\"}");
                c.check(GrimAutoRoutesTests.waitFor(ctx, 20, () -> !air(ctx, p)), "premise: the block never came back");
                if (act != null && st == null) {
                    st = SameTick.start(act, act == SameTick.Act.SWAP ? 2 : 1,
                            pk -> pk instanceof ServerboundPlayerActionPacket a
                                    && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, 2, 3)
                            .armedBy(() -> charges(Minecraft.getInstance()) > 0);
                }
                int waited = 0;
                while (!air(ctx, p) && waited < 100) {
                    if (act == SameTick.Act.TP) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    ctx.waitTick();
                    waited++;
                }
                c.note(label + ": refusal " + time + ", block gone again after " + waited + " tick(s)");
                c.check(air(ctx, p), "the refused block still stood 100 ticks later: never dug again");
                c.check(waited >= 10, "dug again " + waited + " tick(s) after the server said it had no charge");
            }
            ctx.waitTicks(5);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            GrimAutoRoutesTests.printTrace(label, s);
            if (st != null) {
                SameTick.judge(c, st, label, act == SameTick.Act.ATTACK || act == SameTick.Act.TP
                        ? SameTick.Expect.ACTED : SameTick.Expect.MET);
            }
            GrimAutoRoutesTests.noteFlags(c, s);
        } finally {
            SameTick open = st;
            ctx.runOnClient(mc -> {
                if (open != null) {
                    open.close();
                }
                if (act == SameTick.Act.OPEN_CLICK) {
                    Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", false);
                    mc.player.closeContainer();
                }
                ModUnderTest.staticCall(CHARGES, "reset");
            });
            run(ctx, false);
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
