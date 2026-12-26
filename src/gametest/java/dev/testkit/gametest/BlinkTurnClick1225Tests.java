package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.level.block.LeverBlock;

import java.util.Locale;

import static dev.testkit.gametest.BlinkTests.SURFACE_Y;
import static dev.testkit.gametest.BlinkTests.check;
import static dev.testkit.gametest.BlinkTests.cnum;

/**
 * {@code 1225-blink-turnclick*}: an automated click a turn away while Blink Charge is banking his still ticks, against a
 * real GrimAC. The tick holding the turn must go out, so the click follows in the next tick; banked, the click waited for
 * a look the server never heard. Two levers beside him are clicked in turn through {@code AutoPuzzleUtil.gateWorldClick},
 * the gate every puzzle auto uses. {@code -same-<act>}: his own action in the turn's and the click's ticks;
 * {@code -same-second}: the turn to the other lever starts in the tick of the first click.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BlinkTurnClick1225Tests implements FabricClientGameTest {

    private static final String UTIL = "com.killer560.hub.autopuzzles.AutoPuzzleUtil";
    private static final int GIVE_UP = 60;

    private static boolean hooked;
    /** The levers still to click this round, and the ticks since the first was asked for. */
    private static volatile BlockPos[] todo = {};
    private static volatile int next;
    private static volatile int ticks;
    /** The most ticks one click took from the tick it was first asked for (that one is 1). */
    private static volatile int worst;

    private static void onStart(Minecraft mc) {
        if (next >= todo.length || mc.player == null) {
            return;
        }
        ticks++;
        BlockPos lever = todo[next];
        if (gate(mc, lever)) {
            ModUnderTest.staticCall(UTIL, "interactBlock", new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, lever});
            worst = Math.max(worst, ticks);
            ticks = 0;
            next++;
        }
    }

    private static boolean gate(Minecraft mc, BlockPos lever) {
        return (Boolean) ModUnderTest.staticCall(UTIL, "gateWorldClick", new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, lever});
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, "1225-blink-turnclick", null, false, -9192);
        run(ctx, "1225-blink-turnclick-same-second", null, true, -9288);
        int z = -9384; // mid-chunk: across a chunk border a lever's setblock found its place not loaded
        for (SameTick.Act act : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.OPEN_CLICK,
                SameTick.Act.ATTACK, SameTick.Act.TP}) {
            run(ctx, "1225-blink-turnclick-same-" + act.name().toLowerCase(Locale.ROOT).replace('_', '-'), act, false, z);
            z -= 96;
        }
    }

    /** Uses sent just before a teleport was accepted: the server already waited for that accept and ignores them, as in vanilla. */
    private static long crossedTeleport() {
        var sent = WireCapture.snapshot();
        return sent.stream().filter(u -> u.type().endsWith("use_item_on")).filter(u -> sent.stream().anyMatch(t ->
                t.className().contains("AcceptTeleport") && t.nanos() > u.nanos() && t.nanos() - u.nanos() < 250_000_000L)).count();
    }

    private static void run(ClientGameTestContext ctx, String name, SameTick.Act act, boolean second, int z) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(name, "Blink is cheat-build only");
            return;
        }
        int x = -8200;
        int rounds = second ? 5 : 6; // each lever is clicked an odd number of times, so both must end on
        BlockPos north = new BlockPos(x, SURFACE_Y + 1, z - 2);
        BlockPos south = new BlockPos(x, SURFACE_Y + 1, z + 2);
        Scenario.run(ctx, name, (server, scenario) -> {
            BlinkTests.arena(server, x, z);
            server.command("setblock " + x + " " + (SURFACE_Y + 1) + " " + (z - 3) + " minecraft:stone");
            server.command("setblock " + x + " " + (SURFACE_Y + 1) + " " + (z + 3) + " minecraft:stone");
            server.command("setblock " + x + " " + (SURFACE_Y + 1) + " " + (z - 2) + " minecraft:lever[face=wall,facing=south]");
            server.command("setblock " + x + " " + (SURFACE_Y + 1) + " " + (z + 2) + " minecraft:lever[face=wall,facing=north]");
        }, (server, scenario) -> {
            boolean gate = BlinkTests.setUp(ctx, 20);
            SameTick[] st = {null};
            String who = BlinkTests.playerName(ctx);
            try {
                if (!hooked) {
                    hooked = true;
                    ClientTickEvents.START_CLIENT_TICK.register(BlinkTurnClick1225Tests::onStart);
                }
                server.command("item replace entity @a hotbar.4 with minecraft:blaze_rod");
                server.command("item replace entity @a hotbar.5 with minecraft:blaze_rod");
                if (act == SameTick.Act.ATTACK) {
                    server.command("summon armor_stand " + (x + 2.5) + " " + SURFACE_Y + " " + (z + 0.5)
                            + " {NoGravity:1b,Invulnerable:1b}");
                }
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
                if (act != null) {
                    st[0] = ctx.computeOnClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundUseItemOnPacket
                            || next < todo.length && p instanceof ServerboundMovePlayerPacket m && m.hasRotation(), 4, 5));
                    ctx.runOnClient(mc -> st[0].allow(0));
                }
                StringBuilder log = new StringBuilder();
                worst = 0;
                int late = 0;
                for (int r = 0; r < rounds; r++) {
                    // A full bank sends every tick anyway: the turn must come while the bank is still filling.
                    BlinkTests.chargeOff(ctx);
                    ctx.waitTicks(12);
                    BlinkTests.chargeOn(ctx);
                    for (int i = 0; i < 60 && cnum(ctx, "banked") < 3; i++) {
                        ctx.waitTicks(1);
                    }
                    long bank = cnum(ctx, "banked");
                    check(bank >= 3 && bank <= 12, "round " + (r + 1) + ": Charge banked " + bank + " tick(s) standing still, want 3 to 12 - nothing tested");
                    BlockPos a = r % 2 == 0 ? north : south;
                    BlockPos b = r % 2 == 0 ? south : north;
                    if (act == SameTick.Act.TP) {
                        server.command("execute as " + who + " at @s run tp @s ~ ~ ~");
                    }
                    ctx.runOnClient(mc -> {
                        ticks = 0;
                        next = 0;
                        todo = second ? new BlockPos[]{a, b} : new BlockPos[]{a};
                        if (st[0] != null) {
                            // A use of his after the lever's click in one tick is no vanilla order: his goes in the turn's tick.
                            st[0].allow(act == SameTick.Act.USE ? 1 : 3);
                        }
                    });
                    int waited = 0;
                    while (waited < GIVE_UP && next < todo.length) {
                        ctx.waitTicks(1);
                        waited++;
                    }
                    boolean clicked = next >= todo.length;
                    log.append(String.format(Locale.ROOT, " [round %d: bank %d, %s after %d tick(s)]", r + 1, bank,
                            clicked ? "clicked" : "NOT clicked", waited));
                    late += clicked ? 0 : 1;
                    todo = new BlockPos[]{};
                    next = 0;
                }
                ctx.waitTicks(30);
                if (st[0] != null) {
                    SameTick done = st[0];
                    ctx.runOnClient(mc -> done.close());
                    st[0] = null;
                    scenario.log(name + ": " + done.report());
                    String why = done.verdict("turn and click", false);
                    // His attack waits out the click, and a teleport's accept may land a tick beside it: both out is enough.
                    if (why != null && (act == SameTick.Act.ATTACK || act == SameTick.Act.TP)
                            && done.playerWindows() > 0 && done.featureWindows() > 0) {
                        why = null;
                    }
                    check(why == null, why);
                }
                long uses = WireCapture.snapshot().stream().filter(s -> s.type().endsWith("use_item_on")).count();
                String levers = ctx.computeOnClient(mc -> mc.level.getBlockState(north).getValue(LeverBlock.POWERED) + "/"
                        + mc.level.getBlockState(south).getValue(LeverBlock.POWERED));
                scenario.log(name + ":" + log + "; slowest click " + worst + " tick(s), " + uses + " block use(s) on the wire, levers "
                        + levers);
                check(late == 0, late + " click(s) never went while Charge was banking (the server never heard the turn):" + log);
                // The turn's tick, the click's tick; his own click or a teleport's settle may hold it a little longer.
                int most = act == null || act == SameTick.Act.USE || act == SameTick.Act.SWAP ? 2 : 12;
                check(worst <= most, "a click took " + worst + " ticks, want at most " + most + ":" + log);
                long crossed = act == SameTick.Act.TP ? crossedTeleport() : 0;
                scenario.log(name + ": " + crossed + " click(s) crossed a teleport on the way");
                check(crossed < rounds / 2, crossed + " of " + rounds + " clicks crossed the teleport - too few tested");
                check(uses == (second ? 2 * rounds : rounds) && (crossed > 0 || levers.equals("true/true")), uses
                        + " block use(s), levers " + levers + ": not every click landed");
            } finally {
                todo = new BlockPos[]{};
                if (st[0] != null) {
                    SameTick s = st[0];
                    ctx.runOnClient(mc -> s.close());
                }
                BlinkTests.chargeOff(ctx);
                BlinkTests.tearDown(ctx, gate);
            }
            ctx.waitTicks(40);
        });
    }
}
