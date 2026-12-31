package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.world.InteractionHand;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * 1230-hx-manahand-split: the clear's mana line names what had the hand at each pulse the sword missed - the packet, the item
 * shown and how long before - where it used to say only that a click took the sword back.
 */
final class HxManaSplit1230Cases {

    private static final String HOOKS = "autoclear.ClearHooks";
    private static final String STATS = "playerstats.PlayerStatsFeature";

    private HxManaSplit1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-manahand-split", HxManaSplit1230Cases::split);
    }

    private static void split(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the server-side hold is cheat-only");
            return;
        }
        Object was = c.onClient(mc -> Mod.field(HOOKS, "secretRunning"));
        try {
            HxStray1125Cases.area(c);
            c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
            c.hx().give(5, "minecraft:stick[custom_data={id:\"TEST_STICK\"}]");
            HxStray1125Cases.standAt(c, HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA);
            for (int i = 0; i < 200 && !c.onClient(mc -> mc.player.getInventory().getItem(4).is(net.minecraft.world.item.Items.IRON_SWORD)
                    && mc.player.getInventory().getItem(5).is(net.minecraft.world.item.Items.STICK)); i++) {
                c.ctx().waitTick();
            }
            c.ctx().waitTicks(105);   // an earlier case's pulses are printed now, not in this one's line
            long mark = LogTap.mark();
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(5);
                Mod.setField(HOOKS, "secretRunning", (BooleanSupplier) () -> true);
                return null;
            });
            int mana = 1000, used = 0;
            for (int i = 0; i < 245; i++) {
                if (i % 20 == 0) {
                    mana += 209;
                    String bar = String.format(Locale.ROOT, "\u00a7c900/900\u2764     \u00a7b%,d/9,494\u270e Mana", mana);
                    c.onClient(mc -> {
                        HxStray1125Cases.manaLore(mc);
                        HxStray1125Cases.bar(mc, bar);
                        return null;
                    });
                }
                // Every other second he uses the item shown in the ticks just ahead of the server's read.
                if (i / 20 % 2 == 1 && c.onClient(mc -> {
                    long ms = (Long) Mod.staticCall(STATS, "msToManaPulse");
                    if (ms < 0 || ms > 160) return false;
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    return true;
                })) {
                    used++;
                }
                c.ctx().waitTick();
            }
            c.onClient(mc -> {
                Mod.setField(HOOKS, "secretRunning", (BooleanSupplier) () -> false);
                return null;
            });
            String line = null;
            for (int i = 0; i < 200 && line == null; i++) {
                c.ctx().waitTick();
                line = LogTap.since(mark).stream().filter(l -> l.contains("[ManaHand] this clear:")).findFirst().orElse(null);
            }
            c.note("uses " + used + "; " + line);
            c.check(used >= 5, "no use went ahead of a read: " + used);
            c.check(line != null, "no line for the clear's pulses");
            c.check(!line.contains("0 with the sword"), "the sword was never held at a pulse: " + line);
            c.check(line.contains("use_item TEST_STICK"), "the line does not name what took the sword back: " + line);
        } finally {
            c.onClient(mc -> {
                Mod.setField(HOOKS, "secretRunning", was);
                Mod.staticCall(STATS, "resetManaReading");
                return null;
            });
            HxStray1125Cases.cleanup(c);
        }
    }
}
