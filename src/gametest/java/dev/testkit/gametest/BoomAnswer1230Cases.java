package dev.testkit.gametest;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.LogTap;
import dev.testkit.harness.ModUnderTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

/**
 * A warp lands on a Superboom node: the tap's look rides the landing's teleport answer, so no tick is spent turning to it.
 * Under his own use, attack, swap and teleport, and a second run straight after.
 */
final class BoomAnswer1230Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";

    private BoomAnswer1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1230-boomanswer", c -> row(c, null, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-second", c -> row(c, null, 2));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-use", c -> row(c, SameTick.Act.USE_CLICK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-attack", c -> row(c, SameTick.Act.ATTACK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-swap", c -> row(c, SameTick.Act.SWAP, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-openclick", c -> row(c, SameTick.Act.OPEN_CLICK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-tp", c -> row(c, SameTick.Act.TP, 1));
    }

    private static int answerTurns(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(EXECUTOR, "boomAnswerTurns");
            } catch (AssertionError e) {
                return 0;
            }
        });
    }

    private static void row(Session c, SameTick.Act act, int runs) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        List<String> bad = new ArrayList<>();
        SameTick st = null;
        try {
            for (int run = 1; run <= runs; run++) {
                GrimAutoRoutesTests.ensureInRoom(ctx);
                GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{15, F + 1, 6}, "minecraft:cracked_stone_bricks"));
                GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, 6, 12, 6, true),
                        GrimAutoRoutesTests.node("BOOM", 12, 6, GrimAutoRoutesTests.relYawTo(12, 6, 15, 6),
                                (float) Math.toDegrees(Math.atan2(0.27, 3)))));
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                ctx.waitTicks(run == 1 ? 40 : 10);
                JsonObject before = GrimAutoRoutesTests.stats();
                int turnsBefore = answerTurns(ctx);
                long m = LogTap.mark();
                if (act != null) {
                    st = ctx.computeOnClient(mc -> SameTick.start(act, 1,
                            p -> p instanceof ServerboundPlayerActionPacket a
                                    && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, 0, 4)
                            .armedBy(() -> GrimAutoRoutesTests.logHas(m, "Node #1 ETHERWARP acted")));
                }
                GrimAutoRoutesTests.warpOnto(ctx, 6.5, 6.5, 12, 6);
                GrimAutoRoutesTests.waitFor(ctx, 100, () -> GrimAutoRoutesTests.delta(before, "superbooms") > 0);
                ctx.waitTicks(10);
                String report = "";
                if (st != null) {
                    SameTick done = st;
                    ctx.runOnClient(mc -> done.close());
                    report = st.report();
                    if (st.done() == 0) {
                        bad.add(act + " never went in (nothing tested)");
                    }
                    st = null;
                }
                List<String> log = LogTap.since(m);
                boolean acted = log.stream().anyMatch(l -> l.contains("Node #2 BOOM acted"));
                long turned = log.stream().filter(l -> l.contains("turning to the tap's look")).count();
                int inAnswer = answerTurns(ctx) - turnsBefore;
                int booms = GrimAutoRoutesTests.delta(before, "superbooms");
                String line = log.stream().filter(l -> l.contains("Node #2 BOOM acted")).findFirst().orElse("no acted line");
                c.note("boom answer run " + run + ": " + booms + " superboom(s), " + inAnswer + " look(s) in the answer, "
                        + turned + " turn(s) after landing | " + line + (act == null ? "" : " | " + report));
                if (!acted || booms > 1) {
                    bad.add("run " + run + ": the boom node did not act once (" + booms + " superboom(s))");
                }
                // His own click or warp may move the look; the plain runs must tap on the landing's own look.
                if (act == null && (booms != 1 || inAnswer != 1 || turned != 0)) {
                    bad.add("run " + run + ": " + booms + " superboom(s), " + inAnswer + " look(s) in the answer, " + turned
                            + " turn(s) after landing, want 1, 1 and 0");
                }
                ctx.waitTicks(40); // the Superboom's own cooldown
            }
        } finally {
            if (st != null) {
                SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
            }
        }
        c.check(bad.isEmpty(), String.join("; ", bad));
    }
}
