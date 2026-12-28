package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1223-hx-zpew-off-log: with Zero Ping Etherwarp off and Multi Warps on, every etherwarp of Auto Secret and Auto Routes wrote a
 * "[ZPEW] etherwarp use by .. - not predicted" line, 3,930 of them in 54 minutes of play. Off writes none now; on, with Works For
 * off for the sender, the same uses are still written with their reason. Both rounds must be counted as skipped, else nothing was
 * tested. Fails on origin e8f459afce.
 */
final class HxZpewOffLog1223Cases {

    private static final String CFG = "zpew.ZeroPingEtherwarpConfig", ZP = "zpew.ZeroPingEtherwarp";
    private static final int USES = 3;

    private HxZpewOffLog1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-zpew-off-log", HxZpewOffLog1223Cases::offLog);
    }

    private static void offLog(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("Zero Ping Etherwarp is cheat build only");
            return;
        }
        c.hx().give(2, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},unbreakable={}]");
        c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        c.waitUntil("the etherwarp item in hand", mc -> !mc.player.getMainHandItem().isEmpty(), 40);
        boolean works = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "getWorksForByName", "AUTO_ROUTES"));
        try (Settings set = new Settings(c)) {
            set.with(CFG, "DungeonsOnly", false).with(CFG, "MultiWarps", true).with(CFG, "Enabled", false)
                    .custom(() -> Mod.call(Mod.cfg(CFG), "setWorksForByName", "AUTO_ROUTES", false),
                            () -> Mod.call(Mod.cfg(CFG), "setWorksForByName", "AUTO_ROUTES", works));
            c.ctx().waitTicks(5);
            List<String> off = fire(c);
            set.with(CFG, "Enabled", true);
            List<String> on = fire(c);
            c.note("Zero Ping Etherwarp off: " + off.size() + " lines; on: " + on);
            c.check(count(on, "etherwarp use by auto secret - not predicted (Works For: ") == USES && count(on, "use-on-block") == 1,
                    "with Zero Ping Etherwarp on the uses are no longer written with their reason: " + on);
            c.check(off.isEmpty(), "Zero Ping Etherwarp is off and still wrote " + off.size() + " lines: " + off);
        }
    }

    /** {@value #USES} etherwarps as Auto Secret sends them and one click of the item on the floor; the [ZPEW] lines they wrote. */
    private static List<String> fire(Session c) {
        long from = LogTap.mark(), skipped = skipped(c);
        for (int i = 0; i < USES; i++) {
            c.ctx().runOnClient(mc -> {
                Object before = Mod.staticCall(ZP, "sending", Mod.enumValue("zpew.ZpewSource", "AUTO_SECRET"));
                try {
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                } finally {
                    Mod.staticCall(ZP, "done", before);
                }
            });
            c.ctx().waitTicks(5);
        }
        c.ctx().runOnClient(mc -> mc.player.setXRot(90f)); // a click on a block he does not look at is a GrimAC RotationPlace flag
        c.ctx().waitTicks(2);
        c.ctx().runOnClient(mc -> {
            BlockPos floor = mc.player.blockPosition().below();
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        });
        c.ctx().waitTicks(5);
        c.ctx().runOnClient(mc -> mc.player.setXRot(0f));
        c.ctx().waitTicks(2);
        long counted = skipped(c) - skipped;
        c.check(counted == USES, "only " + counted + " of " + USES + " uses were counted as skipped: nothing was tested");
        return LogTap.since(from).stream().filter(l -> l.contains("[ZPEW] ")).toList();
    }

    private static long skipped(Session c) {
        return c.onClient(mc -> ((Number) Mod.staticCall(ZP, "skippedBy", "AUTO_SECRET")).longValue());
    }

    private static long count(List<String> lines, String part) {
        return lines.stream().filter(l -> l.contains(part)).count();
    }
}
