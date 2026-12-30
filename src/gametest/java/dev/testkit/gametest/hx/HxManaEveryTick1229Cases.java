package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1229-hx-manahand-everytick (manawait-1229, his 12-28 17:53 run stood 13 s for mana): his mana figures (the Aspect's
 * maximum 9,301 gives 205 a second, the Hyperion's 12,935 gives 285) and a warp chain that spends 280 a second, with a use
 * 550 ms before each bar line and the server reading the hand 400 ms before it. The server holds the Hyperion at every
 * read, so the chain never stands for mana; every warp still goes in its own tick, behind the Aspect's slot.
 */
final class HxManaEveryTick1229Cases {

    private static final String HOOKS = "autoclear.ClearHooks";
    private static final int AOTV = 2, HYPE = 4, LOW = 9301, HIGH = 12935, COST = 280, SEED = 3, PULSES = 23;
    private static boolean hooked;
    private static volatile Runnable tick;

    private HxManaEveryTick1229Cases() {
    }

    static void register(Session s) {
        s.test("1229-hx-manahand-everytick", HxManaEveryTick1229Cases::run);
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the clears and routes that spend the mana are cheat-only");
            return;
        }
        dungeon(c);
        c.hx().give(AOTV, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},unbreakable={}]");
        c.hx().give(HYPE, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        c.ctx().waitTicks(20);
        Object wasRunning = c.onClient(mc -> Mod.field(HOOKS, "secretRunning"));
        // server: the slot it was last told. state: tick, mana, pulses, stalled ticks, uses asked, reads with the sword.
        int[] server = {AOTV};
        int[] st = {0, 300, 0, 0, 0, 0, 0};
        boolean[] wanted = {false};
        int[] wrong = {0, 0};   // uses with another slot at the server, uses seen
        var prev = dev.testkit.harness.PacketTrace.tap;
        try {
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    if (p instanceof ServerboundSetCarriedItemPacket h) {
                        server[0] = h.getSlot();
                    } else if (p instanceof ServerboundUseItemPacket) {
                        wrong[1]++;
                        if (server[0] != AOTV) wrong[0]++;
                    }
                };
                mc.player.getInventory().setSelectedSlot(AOTV);
                Mod.setField(HOOKS, "secretRunning", (java.util.function.BooleanSupplier) () -> true);
                if (!hooked) {
                    hooked = true;
                    ClientTickEvents.END_CLIENT_TICK.register(m -> {
                        Runnable r = tick;
                        if (r != null) r.run();
                    });
                }
                return null;
            });
            Minecraft client = c.onClient(mc -> mc);
            tick = () -> {
                if (client.player == null) return;
                HxStray1125Cases.manaLore(client);
                int at = st[0]++ % 20;
                if (at == 0) {
                    if (st[2] == SEED) st[1] = 300;   // the clock is learned; the chain starts near empty
                    int max = server[0] == HYPE ? HIGH : LOW;
                    st[1] = Math.min(max, st[1] + st[6]);
                    HxStray1125Cases.bar(client, String.format(Locale.ROOT,
                            "\u00a7c900/900\u2764     \u00a7b%,d/%,d\u270e Mana", st[1], max));
                    st[2]++;
                }
                if (at == 8 && st[2] > SEED) wanted[0] = true;
                if (wanted[0]) {
                    if (st[1] >= COST) {
                        wanted[0] = false;
                        st[1] -= COST;
                        st[4]++;
                        dev.testkit.harness.KeybindHook.at = mc -> {
                            dev.testkit.harness.KeybindHook.at = null;
                            mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
                        };
                    } else {
                        st[3]++;
                    }
                }
                if (at == 12) {   // the server sizes the next pulse by what it holds now
                    st[6] = (int) Math.round((server[0] == HYPE ? HIGH : LOW) * 0.022);
                    if (st[2] > SEED && server[0] == HYPE) st[5]++;
                }
            };
            c.ctx().waitTicks(PULSES * 20);
            tick = null;
            c.ctx().waitTicks(3);
            int pulses = PULSES - SEED;
            c.note("pulses " + pulses + ", read with the Hyperion " + st[5] + ", warps " + wrong[1] + " of " + st[4]
                    + ", ticks stood for mana " + st[3] + ", warps with another item " + wrong[0]);
            c.check(st[4] >= pulses / 2 && wrong[1] == st[4], "the chain's warps: " + wrong[1] + " sent of " + st[4]);
            c.check(wrong[0] == 0, wrong[0] + " warp(s) went out without the Aspect at the server");
            c.check(st[5] >= pulses - 1, "the server read the Hyperion for only " + st[5] + " of " + pulses + " pulses");
            c.check(st[3] == 0, "stood " + st[3] + " tick(s) for mana");
        } finally {
            tick = null;
            c.onClient(mc -> {
                dev.testkit.harness.KeybindHook.at = null;
                dev.testkit.harness.PacketTrace.tap = prev;
                Mod.setField(HOOKS, "secretRunning", wasRunning);
                Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
                return null;
            });
            c.hx().give(AOTV, "minecraft:air");
            c.hx().give(HYPE, "minecraft:air");
            hub(c);
        }
    }
}
