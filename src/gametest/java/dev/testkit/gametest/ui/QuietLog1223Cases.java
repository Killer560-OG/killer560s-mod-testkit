package dev.testkit.gametest.ui;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 1223-ui-quiet-other-game (logspam-1223): one hour of Bed Wars wrote 4155 "[RightClick]" and 1950 "[AwaitEvents] block
 * click ... refused" lines, two thirds of killer560's log. Block clicks (each refused client-side: he stands where the
 * block would go) and item uses under a BED WARS sidebar write none of them; the same clicks under SkyBlock's do.
 */
final class QuietLog1223Cases {

    private static final int CLICKS = 10;

    private QuietLog1223Cases() {
    }

    static void otherGame(UiCase c) {
        try {
            long[] game = clicks(c, "BED WARS");
            long[] sky = clicks(c, "SKYBLOCK CO-OP");
            c.note("lines for " + CLICKS + " refused block clicks and uses: BED WARS " + game[0] + " [RightClick], " + game[1]
                    + " [AwaitEvents]; SKYBLOCK " + sky[0] + " [RightClick], " + sky[1] + " [AwaitEvents]");
            c.check(game[2] == 2 * CLICKS && sky[2] == 2 * CLICKS, "the clicks did not leave the client: " + game[2] + " and "
                    + sky[2] + " packets of " + 2 * CLICKS);
            c.check(sky[0] == 2 * CLICKS, "SkyBlock clicks wrote " + sky[0] + " [RightClick] lines, not " + 2 * CLICKS);
            c.check(!Mod.isCheat() || sky[1] == CLICKS, "SkyBlock clicks wrote " + sky[1] + " [AwaitEvents] lines, not " + CLICKS);
            c.check(game[0] == 0 && game[1] == 0, "another game's clicks wrote " + game[0] + " [RightClick] and " + game[1]
                    + " [AwaitEvents] lines");
        } finally {
            c.onClient(mc -> {
                SafeWorld.sidebar(mc, "SKYBLOCK");
                mc.player.getInventory().setItem(mc.player.getInventory().getSelectedSlot(), ItemStack.EMPTY);
                return null;
            });
            c.ticks(2);
        }
    }

    /**
     * [RightClick] lines, [AwaitEvents] refused lines, and the packets sent for {@link #CLICKS} block clicks and uses. DEBUG
     * lines do not count: they never reach a player's log.
     */
    private static long[] clicks(UiCase c, String title) {
        c.onClient(mc -> {
            SafeWorld.sidebar(mc, title);
            mc.player.getInventory().setItem(mc.player.getInventory().getSelectedSlot(), new ItemStack(Items.STONE, 64));
            return null;
        });
        c.ticks(3);
        long mark = LogTap.mark();
        int before = (Integer) Mod.staticCall("util.RightClick", "usesSent");
        for (int i = 0; i < CLICKS; i++) {
            InteractionResult got = c.onClient(mc -> {
                BlockPos feet = mc.player.blockPosition();
                InteractionResult r = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(feet), Direction.UP, feet, false));
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                return r;
            });
            c.check(got == InteractionResult.FAIL, "the block click was not refused but " + got);
            c.ticks(1);
        }
        int sent = (Integer) Mod.staticCall("util.RightClick", "usesSent") - before;
        List<String> lines = LogTap.since(mark).stream().filter(l -> !l.contains(" DEBUG ")).toList();
        return new long[]{lines.stream().filter(l -> l.contains("[RightClick] ")).count(),
                lines.stream().filter(l -> l.contains("[AwaitEvents] block click")).count(), sent};
    }
}
