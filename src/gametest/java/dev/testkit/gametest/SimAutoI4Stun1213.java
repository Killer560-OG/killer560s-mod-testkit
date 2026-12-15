package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.tp;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1213-sim-autoi4-stun-goldor}: two real crushes in the sim's P2, then Storm's death line. From the i4 plate, Auto
 * Stun Goldor swaps to the Last Breath, draws, releases once and swaps back, and its arrow reaches Goldor within 5 ticks
 * of P3 starting.
 */
final class SimAutoI4Stun1213 {

    static final String NAME = "1213-sim-autoi4-stun-goldor";
    private static final String CFG = "com.killer560.hub.i4sensors.I4SensorsConfig";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final String STUN = "com.killer560.hub.i4sensors.GoldorStun";

    private SimAutoI4Stun1213() {
    }

    private static int shots() {
        return (Integer) ModUnderTest.staticCall(STUN, "shots");
    }

    private static void hitStorm(ClientGameTestContext ctx) {
        serverRun(ctx, s -> ModUnderTest.staticCall(FIGHT, "testWeaponHit", new Class<?>[]{String.class},
                new Object[]{"Storm"}));
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        Object cfg = ModUnderTest.config(CFG);
        try {
            SimArmor1115.selectNone(ctx);
            long mark = SimBossTests.start(ctx, "P2", false);
            command(ctx, "item replace entity @p hotbar.0 with bow[custom_data={id:\"TERMINATOR\"}]");
            command(ctx, "item replace entity @p hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
            command(ctx, "give @p arrow 64");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            if (!until(ctx, "Storm up", mc -> ModUnderTest.staticCall(FIGHT, "bossPos", new Class<?>[]{String.class},
                    new Object[]{"Storm"}) != null, 300)) {
                f.add("Storm never appeared");
                return;
            }
            String[][] pads = {{"Purple", "114.5", "94.5"}, {"Yellow", "32.5", "94.5"}};
            for (int i = 0; i < 2; i++) {
                String pillar = pads[i][0];
                serverRun(ctx, s -> ModUnderTest.staticCall(FIGHT, "testParkStorm", new Class<?>[]{String.class},
                        new Object[]{pillar}));
                tp(ctx, Double.parseDouble(pads[i][1]), 170, Double.parseDouble(pads[i][2]), 0, 0);
                int want = i + 1;
                if (!until(ctx, "crush " + want, mc -> (Integer) ModUnderTest.staticCall(FIGHT, "stormCrushes") >= want, 260)) {
                    f.add("Storm was never crushed on the " + pillar + " pad (" + call(FIGHT, "stormState") + ")");
                    return;
                }
                tp(ctx, 73.5, 169, 50.5, 0, 0);
                ctx.waitTicks(5);
                // A crush pins him until a player hits him; crush 2's hit comes after the plate, for his death line.
                if (i == 0) {
                    hitStorm(ctx);
                    if (!until(ctx, "Storm free", mc -> ((String) call(FIGHT, "stormState")).contains("pinned=false"), 100)) {
                        f.add("Storm never took off after crush 1's hit (" + call(FIGHT, "stormState") + ")");
                        return;
                    }
                }
            }
            // On the plate before Storm's death line: the shot is planned from that line.
            tp(ctx, 63.5, 127, 35.5, 0, 0);
            int before = shots();
            long fire = LogTap.mark();
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setStunGoldor", true);
                ModUnderTest.set(cfg, "setAutoI4Enabled", true);
            });
            hitStorm(ctx);
            boolean hit = until(ctx, "Goldor hit", mc -> LogTap.since(fire).stream()
                    .anyMatch(l -> l.contains("[BossSim] Goldor hit at P3 t")), 400);
            ctx.waitTicks(20);
            List<String> lines = LogTap.since(fire);
            String said = lines.stream().filter(l -> l.contains("Goldor stun") || l.contains("Auto Stun Goldor")
                    || l.contains("Goldor hit at P3")).reduce("", (a, b) -> a + " | " + b);
            println(NAME, "shots " + (shots() - before) + ", release at " + ModUnderTest.staticCall(STUN, "lastReleaseTick")
                    + said);
            expect(f, "one Last Breath release", shots() - before, 1);
            expect(f, "the arrow reached Goldor", hit, true);
            if (hit) {
                int at = lines.stream().filter(l -> l.contains("[BossSim] Goldor hit at P3 t")).findFirst()
                        .map(l -> Integer.parseInt(l.replaceAll(".*Goldor hit at P3 t (\\d+).*", "$1"))).orElse(-1);
                expect(f, "hit within 5 ticks of P3 (t " + at + ")", at >= 0 && at <= 5, true);
            }
            int slot = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
            expect(f, "the hotbar went back to the Terminator", slot, 0);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setAutoI4Enabled", false);
                ModUnderTest.set(cfg, "setStunGoldor", false);
            });
        }
    }
}
