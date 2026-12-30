package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;

import java.util.List;

/**
 * manaspend-1230: a trip's first hop with the sneak already heard, on {@link HxShortHop1225Cases}' stage, cheat jar only.
 * A second trip (A to B to C) is queued behind the first one's only warp (S to A), so its first hop meets a sneak the
 * server has heard.
 * <ul>
 *   <li>1230-hx-lowbar-first: with 900 mana that hop goes one tick later as a plain teleport.</li>
 *   <li>1230-hx-fullbar-first: with 5,000 mana it stays an etherwarp in its own tick (no tick is spent).</li>
 * </ul>
 */
final class HxLowBar1230Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";

    private HxLowBar1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-lowbar-first", c -> run(c, 900L));
        s.test("1230-hx-fullbar-first", c -> run(c, 5_000L));
    }

    private static void run(Session c, long mana) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        try {
            HxShortHop1225Cases.stage(c);
            HxShortHop1225Cases.stand(c, HxShortHop1225Cases.S);
            int plain0 = HxShortHop1225Cases.stat(c, "transmissions");
            int ether0 = HxShortHop1225Cases.stat(c, "etherwarps");
            int held0 = HxShortHop1225Cases.count(c, "plainForMana");
            int corr0 = HxShortHop1225Cases.count(c, "serverCorrections");
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                HxShortHop1225Cases.onSent(p);
            };
            c.onClient(mc -> {
                HxShortHop1225Cases.shift = mc.player.getLastSentInput().shift();
                HxShortHop1225Cases.reset();
                HxShortHop1225Cases.atFirst = () -> {
                    Minecraft m = Minecraft.getInstance();
                    Mod.setField(STATS, "manaSeen", mana);
                    Mod.staticCall(CE, "cancel");
                    HxStray1125Cases.run(m, HxShortHop1225Cases.nodes(HxShortHop1225Cases.top(HxShortHop1225Cases.A).add(0, 0.05, 0),
                            HxShortHop1225Cases.B, HxShortHop1225Cases.C));
                };
                HxStray1125Cases.run(mc, HxShortHop1225Cases.nodes(mc.player.position(), HxShortHop1225Cases.A));
                return null;
            });
            c.ctx().waitTicks(40);
            List<int[]> uses = HxShortHop1225Cases.uses();
            int plain = HxShortHop1225Cases.stat(c, "transmissions") - plain0;
            int ether = HxShortHop1225Cases.stat(c, "etherwarps") - ether0;
            int held = HxShortHop1225Cases.count(c, "plainForMana") - held0;
            int corr = HxShortHop1225Cases.count(c, "serverCorrections") - corr0;
            net.minecraft.world.phys.Vec3 end = c.onClient(mc -> mc.player.position());
            boolean low = mana < 1_000L;
            c.note(mana + " mana: uses" + HxShortHop1225Cases.show(uses) + "; server " + ether + " etherwarp(s), " + plain
                    + " transmission(s); held for it " + held + "; corrections " + corr + "; ended " + end);
            c.check(uses.size() == 3, "want three uses, got" + HxShortHop1225Cases.show(uses));
            c.check(uses.get(0)[1] == 1 && uses.get(1)[1] == (low ? 0 : 1) && uses.get(2)[1] == 1,
                    "the second trip's first hop " + (low ? "did not go" : "went") + " without sneak:" + HxShortHop1225Cases.show(uses));
            c.check(plain == (low ? 1 : 0) && held == (low ? 1 : 0), "server transmissions " + plain + ", held " + held);
            c.check(uses.get(1)[0] - uses.get(0)[0] == (low ? 2 : 1) && uses.get(2)[0] - uses.get(1)[0] == 1,
                    "not on its tick:" + HxShortHop1225Cases.show(uses));
            c.check(corr == 0 && HxShortHop1225Cases.onBlock(end, HxShortHop1225Cases.C), "did not end on C without a correction: "
                    + corr + ", " + end);
        } finally {
            HxShortHop1225Cases.atFirst = null;
            dev.testkit.harness.PacketTrace.tap = before;
            c.onClient(mc -> {
                Mod.setField(STATS, "manaSeen", -1L);
                return null;
            });
            HxStray1125Cases.cleanup(c);
        }
    }
}
