package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.LagSpike;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * landings-1230, 1230-hx-ahead-answer: a use sent ahead of a trip's landing (Auto Clear's Wither Impact) is answered in
 * the landing's own tick, as after a server stall, and moves him off the landing: no correction, the trip ends as arrived.
 * Cheat jar only.
 */
final class HxAhead1230Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";

    private HxAhead1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-ahead-answer", HxAhead1230Cases::ahead);
    }

    private static void ahead(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        BlockPos to = HxShortHop1225Cases.B;
        try {
            HxShortHop1225Cases.stage(c);
            HxShortHop1225Cases.stand(c, HxShortHop1225Cases.S);
            int corr0 = HxShortHop1225Cases.count(c, "serverCorrections");
            int[] done = new int[1];
            Vec3[] land = new Vec3[1];
            boolean[] spiked = new boolean[1];
            c.onClient(mc -> {
                Mod.staticCall(CE, "setExternalOwner", true);
                Mod.staticCall(CE, "etherPathArrive", to, (Runnable) () -> done[0]++);
                return null;
            });
            for (int i = 0; i < 60; i++) {
                c.onClient(mc -> {
                    List<?> issued = (List<?>) Mod.field(CE, "issued");
                    if (land[0] != null || issued.isEmpty()) {
                        return null;
                    }
                    if (!spiked[0]) {
                        spiked[0] = true;
                        LagSpike.start(250L);   // the warp's answer waits for the use's
                    }
                    Vec3 ahead = (Vec3) Mod.staticCall(CE, "landingAhead");
                    if (ahead != null) {
                        // As the mod's caller: his look is turned first, the movement packet after the use reports it.
                        mc.player.setYRot(-90f);
                        mc.player.setXRot(20f);
                    }
                    if (ahead != null && (Boolean) Mod.staticCall(CE, "useAhead", mc, mc.player, -90f, 20f)) {
                        land[0] = ahead;
                    }
                    return null;
                });
                c.ctx().waitTick();
            }
            c.ctx().waitTicks(30);
            Vec3 end = c.onClient(mc -> mc.player.position());
            int corr = HxShortHop1225Cases.count(c, "serverCorrections") - corr0;
            c.note(String.format(Locale.ROOT, "landing %s, ended %.2f,%.2f,%.2f, completions %d, corrections %d",
                    land[0], end.x, end.y, end.z, done[0], corr));
            c.check(land[0] != null, "no use went ahead of the landing");
            c.check(corr == 0, "a correction for his own use: " + corr);
            c.check(end.distanceTo(land[0]) > 2, "the use ahead did not move him off the landing: " + end);
            c.check(done[0] == 1, "the trip did not end as arrived: completions " + done[0]);
        } finally {
            HxStray1125Cases.cleanup(c);
        }
    }
}
