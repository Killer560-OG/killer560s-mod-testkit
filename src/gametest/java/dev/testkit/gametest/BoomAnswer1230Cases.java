package dev.testkit.gametest;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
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
        s.test("62-argrim-1230-boomsound-earlier", BoomAnswer1230Cases::earlierSound);
        Pairs1222.both(s, "62-argrim-1230-boomanswer", c -> row(c, null, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-second", c -> row(c, null, 2));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-use", c -> row(c, SameTick.Act.USE_CLICK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-attack", c -> row(c, SameTick.Act.ATTACK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-swap", c -> row(c, SameTick.Act.SWAP, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-openclick", c -> row(c, SameTick.Act.OPEN_CLICK, 1));
        Pairs1222.both(s, "62-argrim-1230-boomanswer-same-tp", c -> row(c, SameTick.Act.TP, 1));
    }

    /** A second tap goes before the first one's explosion is heard: that sound must still start the cooldown. */
    private static void earlierSound(Session c) {
        String tap = "com.killer560.hub.util.BoomTap";
        int left = c.ctx().computeOnClient(mc -> {
            net.minecraft.core.BlockPos first = mc.player.blockPosition().offset(3, 0, 0);
            for (net.minecraft.core.BlockPos at : new net.minecraft.core.BlockPos[]{first, first.offset(0, 0, 3)}) {
                ModUnderTest.staticCall(tap, "note", new Class<?>[]{net.minecraft.core.BlockPos.class,
                        net.minecraft.core.Direction.class}, new Object[]{at, net.minecraft.core.Direction.UP});
            }
            net.minecraft.world.phys.Vec3 front = net.minecraft.world.phys.Vec3.atCenterOf(first.above());
            ModUnderTest.staticCall(tap, "onSound",
                    new Class<?>[]{net.minecraft.network.protocol.game.ClientboundSoundPacket.class},
                    new Object[]{new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                            net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                            front.x, front.y, front.z, 1f, 1f, 0L)});
            return (Integer) ModUnderTest.staticCall(tap, "cooldownLeft");
        });
        c.note("cooldown after the first tap's late explosion: " + left + " tick(s)");
        c.check(left > 0, "the first tap's explosion, heard after a second tap, started no cooldown");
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
        boolean menu = act == SameTick.Act.OPEN_CLICK;
        try {
            if (menu) {
                // Inventory Walk holds his menu click while the route's sneak is at the server.
                ctx.runOnClient(mc -> Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", true));
            }
            for (int run = 1; run <= runs; run++) {
                GrimAutoRoutesTests.ensureInRoom(ctx);
                int z = run == 1 ? 6 : 12; // a wall blown once is not tapped again, so the second run has its own
                GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{15, F + 1, z}, "minecraft:cracked_stone_bricks"));
                GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, z, 12, z, true),
                        GrimAutoRoutesTests.node("BOOM", 12, z, GrimAutoRoutesTests.relYawTo(12, z, 15, z),
                                (float) Math.toDegrees(Math.atan2(0.27, 3)))));
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                ctx.waitTicks(run == 1 ? 40 : 10);
                JsonObject before = GrimAutoRoutesTests.stats();
                int turnsBefore = answerTurns(ctx);
                long m = LogTap.mark();
                if (act == SameTick.Act.ATTACK) {
                    // In his held camera's line once he has landed, so his click has something to hit.
                    net.minecraft.core.BlockPos at = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 14, F, z));
                    c.server().command("summon husk " + (at.getX() + 0.5) + " " + at.getY() + " " + (at.getZ() + 0.5)
                            + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                    ctx.waitTicks(5);
                }
                if (act != null) {
                    st = ctx.computeOnClient(mc -> SameTick.start(act, act == SameTick.Act.USE_CLICK ? 2 : 1,
                            p -> p instanceof ServerboundPlayerActionPacket a
                                    && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, 0, 4)
                            .armedBy(() -> GrimAutoRoutesTests.logHas(m, "Node #1 ETHERWARP acted")));
                }
                GrimAutoRoutesTests.warpOnto(ctx, 6.5, z + 0.5, 12, z);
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
                    report += " | shared tick(s) " + st.both();
                    // The mod holds the tap for his click or attack and goes beside his swap or menu click: one of the two must show.
                    if (act != SameTick.Act.TP && !report.matches("(?s).*(his input in a feature tick x[1-9]|held its act for his x[1-9]).*")) {
                        bad.add(act + " never met the tap");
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
            if (menu) {
                ctx.runOnClient(mc -> Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", false));
            }
            c.server().command("kill @e[tag=sametick]");
            if (st != null) {
                SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
            }
        }
        c.check(bad.isEmpty(), String.join("; ", bad));
    }
}
