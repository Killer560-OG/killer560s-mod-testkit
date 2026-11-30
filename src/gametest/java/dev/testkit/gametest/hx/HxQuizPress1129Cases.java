package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Quiz's press (quiz-fast-click-1129: the press no longer waits for the answer holograms, so it
 * can now go on the tick after he walks in, next to whatever he does). GrimAC's server has no Quiz room, so the mod's own press
 * ({@code AutoPuzzlesFeature.quizPressForTest}: the same gate, turn-first and block use) is driven at a stone button two blocks
 * ahead every 4th client tick (every tick for the dig case) from START, where the autos run. Cheat jar only.
 * <ul>
 *   <li>1129-same-quizpress-use / -swap / -dig: his right click every tick / scroll 4-5 every tick / left click every third
 *       tick; at least 8 presses reach the server as use_block, his action and a press share a server tick (use, swap) or are
 *       held apart by ActionGate (dig), and GrimAC (default and experimental checks) says nothing.</li>
 *   <li>1129-same-quizpress-twice: the press run twice in every driven tick: never two presses in one client tick on the wire.</li>
 * </ul>
 */
final class HxQuizPress1129Cases {

    private static final String AUTO = "autopuzzles.AutoPuzzlesFeature";
    private static volatile boolean driving;
    private static volatile boolean twice;
    private static volatile int pressEvery = 4;
    private static volatile int tickNo;
    private static volatile int pressed;
    private static volatile BlockPos button;
    private static final java.util.List<Integer> PRESS_TICKS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static boolean hooked;

    private HxQuizPress1129Cases() {
    }

    static void register(Session s) {
        s.test("1129-same-quizpress-use", c -> same(c, SameTick.Act.USE));
        s.test("1129-same-quizpress-swap", c -> same(c, SameTick.Act.SWAP));
        s.test("1129-same-quizpress-dig", c -> same(c, SameTick.Act.DIG));
        // quiz-1tick-1130: Auto Quiz's press no longer waits out ActionGate's teleport settle (its own actor, QUIZ_PRESS); the quiet tick
        // after a server position packet stays. Every tick asked; his attack and his teleport accept land in the same ticks.
        s.test("1130-same-quizpress-attack", c -> same(c, SameTick.Act.ATTACK));
        s.test("1130-same-quizpress-tp", c -> same(c, SameTick.Act.TP));
        s.test("1129-same-quizpress-twice", c -> {
            twice = true;
            try {
                same(c, SameTick.Act.USE);
            } finally {
                twice = false;
            }
        });
    }

    private static void same(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.note("legit jar: the auto puzzles are cheat-only");
            return;
        }
        // His queued dig click makes the mod hold its press for that tick (ActionGate), and he digs every 2nd tick: asking every
        // 4th tick lands on his dig ticks forever, so a dig case asks every tick, as the feature itself does.
        pressEvery = act == SameTick.Act.DIG || act == SameTick.Act.ATTACK || act == SameTick.Act.TP ? 1 : 4;
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                tickNo++;
                if (driving && mc.player != null && tickNo % pressEvery == 0) {
                    for (int i = 0; i < (twice ? 2 : 1); i++) {
                        if ((Boolean) Mod.staticCall(AUTO, "quizPressForTest", button)) {
                            pressed++;
                            PRESS_TICKS.add(tickNo);
                        }
                    }
                }
            });
        }
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]) + 2;
        SameTick st = null;
        try {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            if (act == SameTick.Act.DIG) {
                c.server().command("gamemode survival @p");
            }
            setblock(c, x, y, z, "minecraft:stone");
            setblock(c, x, y + 1, z, "minecraft:air");
            setblock(c, x, y, z - 1, "minecraft:stone_button[face=wall,facing=north]");
            BlockPos btn = new BlockPos(x, y, z - 1);
            c.waitUntil("the button on the client", mc -> mc.level.getBlockState(btn)
                    .getBlock() instanceof net.minecraft.world.level.block.ButtonBlock, 100);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                double dx = btn.getX() + 0.5 - mc.player.getX(), dy = btn.getY() + 0.5 - mc.player.getEyeY(),
                        dz = btn.getZ() + 0.5 - mc.player.getZ();
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
                return null;
            });
            c.ctx().waitTicks(3);
            long since = c.hx().head();
            PRESS_TICKS.clear();
            pressed = 0;
            button = btn;
            st = c.onClient(mc -> {
                driving = true;
                return SameTick.start(act, act == SameTick.Act.USE || act == SameTick.Act.SWAP || act == SameTick.Act.TP ? 1 : 3,
                        p -> p instanceof ServerboundUseItemOnPacket, 4, 5);
            });
            for (int i = 0; i < 80; i++) {
                if (act == SameTick.Act.TP && i % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            driving = false;
            c.ctx().waitTicks(3);
            int served = c.hx().events(since, "use_block").size();
            c.note("quiz presses " + pressed + ", server use_block " + served);
            c.check(pressed >= 8 && served >= 8, "Auto Quiz's press went " + pressed + " time(s), the server saw " + served);
            if (twice) {
                long dup;
                synchronized (PRESS_TICKS) {
                    dup = PRESS_TICKS.stream().distinct().count();
                    c.check(PRESS_TICKS.size() == dup, "two presses left in one client tick: " + PRESS_TICKS);
                }
            }
            SameTick.judge(c, st, "auto quiz press", act == SameTick.Act.DIG ? SameTick.Expect.APART
                    : act == SameTick.Act.ATTACK || act == SameTick.Act.TP ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
            st = null;
        } finally {
            driving = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close();
                }
                return null;
            });
            setblock(c, x, y, z - 1, "minecraft:air");
            setblock(c, x, y, z, "minecraft:air");
            if (act == SameTick.Act.DIG) {
                c.server().command("gamemode creative @p");
            }
            for (int s : new int[]{4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    private static void setblock(Session c, int x, int y, int z, String block) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d %s", x, y, z, block));
    }
}
