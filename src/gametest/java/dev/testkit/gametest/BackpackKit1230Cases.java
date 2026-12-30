package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;
import java.util.Map;

/**
 * 62-argrim-1230-backpack-boom (mod gfs-backpack-1230): a BOOM node with the Superboom only in the backpack says so in one
 * chat line, once a run however often the boom is skipped, and nothing is moved. With it in the hotbar the boom goes.
 */
final class BackpackKit1230Cases {

    private static final String TNT = "minecraft:tnt[custom_data={id:\"SUPERBOOM_TNT\"}]";
    private static final String LINE = "Superboom TNT is in your backpack, not your hotbar";

    private BackpackKit1230Cases() {
    }

    static void register(Session s) {
        if (Mod.isCheat()) {
            s.test("62-argrim-1230-backpack-boom", BackpackKit1230Cases::run);
        }
    }

    private static long said(long mark) {
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains(LINE)).count();
    }

    private static void run(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int f = GrimAutoRoutesTests.F;
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{13, f - 1, 14}, "minecraft:cracked_stone_bricks"));
        GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, 14, 10, 14, true),
                GrimAutoRoutesTests.node("BOOM", 10, 14, GrimAutoRoutesTests.relYawTo(10, 14, 13, 14), 30f)));
        try {
            c.hx().give(1, "minecraft:air");
            c.hx().call("give", "slot", 27, "count", 64, "stack", TNT);
            ctx.waitTicks(5);
            long m = LogTap.mark();
            for (int go = 1; go <= 2; go++) {
                long at = LogTap.mark();
                GrimAutoRoutesTests.warpOnto(ctx, 6.5, 18.5, 6, 14);
                c.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> LogTap.since(at).stream()
                        .anyMatch(l -> l.contains("BOOM: no INFINITE_SUPERBOOM_TNT"))), "run " + go + ": the boom was never reached");
                ctx.waitTicks(10);
                c.check(said(m) == 1, "after skip " + go + ": " + said(m) + " backpack line(s), expected 1");
            }
            c.check(ctx.computeOnClient(mc -> mc.player.getInventory().getItem(1).isEmpty()
                    && mc.player.getInventory().getItem(27).getCount() == 64), "the Superboom was moved or used");

            c.hx().call("give", "slot", 1, "count", 64, "stack", TNT);
            c.hx().give(27, "minecraft:air");
            ctx.waitTicks(5);
            long at = LogTap.mark();
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 18.5, 6, 14);
            c.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> LogTap.since(at).stream()
                    .anyMatch(l -> l.contains("Node #2 BOOM acted"))), "with the Superboom in the hotbar the boom did not act");
            c.check(said(m) == 1, "a line with the Superboom in the hotbar: " + said(m));
            c.note("backpack Superboom: skipped twice, one chat line; in the hotbar it acted");
        } finally {
            c.hx().call("give", "slot", 1, "count", 64, "stack", TNT);
            c.hx().give(27, "minecraft:air");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
