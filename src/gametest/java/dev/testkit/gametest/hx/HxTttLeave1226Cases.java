package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

/**
 * SAME-TICK GRIM CASES for mod branch ttt-leave-1226 (cheat jar only): leaving Tic Tac Toe on the click. The mod's own three
 * steps, in the ticks the feature takes them: the square's click ({@code AutoPuzzleUtil.interactBlock}, at a tick's start),
 * {@code ClearExecutor.primeNextWarp()} between ticks while the button stands (AOTV in hand, sneak down), and the Interactive
 * Map's trip to the gap room once the server has taken the button. His right click, a left click on a zombie, a hotbar
 * scroll, a teleport accept or a click in his inventory goes in the same ticks; {@code -rerun} asks the prime twice a tick.
 */
final class HxTttLeave1226Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final int ROUNDS = 6;

    private static volatile BlockPos button;
    /** 0 idle, 1 click at the next start, 2 priming while the button stands, 3 the trip asked for. */
    private static volatile int step;
    private static volatile int asks = 1;
    private static volatile int clicks;
    private static volatile int primed;
    private static volatile int trips;
    private static boolean hooked;

    private HxTttLeave1226Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "click", "attack", "swap", "tp", "rerun"}) {
            s.test("1226-hx-tttleave-same-" + a, c -> same(c, a));
        }
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (step == 1 && mc.player != null) {
                Mod.staticCall("autopuzzles.AutoPuzzleUtil", "interactBlock", mc, button);
                clicks++;
                step = 2;
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (step != 2 || mc.player == null) {
                return;
            }
            boolean stands = !mc.level.getBlockState(button).isAir();
            for (int k = 0; k < (stands ? asks : 1); k++) {
                Mod.staticCall(CE, "primeNextWarp");
            }
            primed++;
            if (!stands) {
                Mod.staticCall(CE, "setExternalOwner", true);
                Mod.staticCall(CE, "etherPath", HxAcSpawnTrip1202Cases.center(1).below(), null);
                trips++;
                step = 3;
            }
        });
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemOnPacket u && dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().equals(button)
                || p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundPlayerInputPacket in && in.input().shift()
                || p instanceof ServerboundSetCarriedItemPacket;
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "click" -> SameTick.Act.CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> SameTick.Act.USE_CLICK;
        };
        hook();
        asks = a.equals("rerun") ? 2 : 1;
        SameTick st = null;
        try {
            HxAcSpawnTrip1202Cases.stage(c, false);
            BlockPos a0 = HxAcSpawnTrip1202Cases.center(0);
            button = a0.offset(0, 1, 3);
            c.server().command("setblock " + xyz(button.south()) + " stone");
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.server().command("kill @e[tag=sametick]");
            clicks = 0;
            primed = 0;
            trips = 0;
            int arrived = 0;
            for (int n = 0; n < ROUNDS; n++) {
                c.server().command("setblock " + xyz(button) + " stone_button[face=wall,facing=north]");
                c.hx().call("dungeon.tp", "x", a0.getX() + 0.5, "y", (double) a0.getY() + 1, "z", a0.getZ() + 0.5, "yaw", 0f, "pitch", 20f);
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                c.waitUntil("him to stand by the button", mc -> mc.player.onGround()
                        && mc.level.getBlockState(button).getBlock() instanceof net.minecraft.world.level.block.ButtonBlock, 100);
                c.ctx().waitTicks(10);
                if (act == SameTick.Act.ATTACK) {
                    c.server().command("summon zombie " + (a0.getX() + 0.5) + " " + (a0.getY() + 1) + " " + (a0.getZ() + 2.0)
                            + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                    c.ctx().waitTicks(5);
                }
                if (st == null) {
                    st = c.onClient(mc -> SameTick.start(act, 1, HxTttLeave1226Cases::feature, 4, 5));
                }
                // His action every other round starts with the click's tick, else with the prime's after it.
                st.allow(0);
                step = 1;
                for (int i = 0; i < 12; i++) {
                    if (i == n % 2) {
                        st.allow(act == SameTick.Act.SWAP || act == SameTick.Act.CLICK ? 2 : 1);
                    }
                    if (act == SameTick.Act.TP && i == n % 2) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (act == SameTick.Act.CLICK && (i == n % 2 || i == 3)) {
                        boolean open = i == n % 2;
                        c.onClient(mc -> {
                            dev.testkit.compat.McCompat.setScreen(mc, open
                                    ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player) : null);
                            return null;
                        });
                    }
                    if (i == 4) {
                        c.server().command("setblock " + xyz(button) + " air");
                    }
                    c.ctx().waitTick();
                }
                st.allow(0);
                BlockPos b = HxAcSpawnTrip1202Cases.center(1);
                for (int i = 0; i < 80; i++) {
                    if (c.onClient(mc -> mc.player.position().distanceTo(new Vec3(b.getX() + 0.5, b.getY(), b.getZ() + 0.5)) < 1.5)) {
                        arrived++;
                        break;
                    }
                    c.ctx().waitTick();
                }
                step = 0;
                c.server().command("kill @e[tag=sametick]");
                c.onClient(mc -> {
                    Mod.staticCall(CE, "cancel");
                    return null;
                });
                c.ctx().waitTicks(12);
            }
            String line = a + ": " + clicks + " click(s), primed " + primed + " tick(s), " + trips + " trip(s), arrived " + arrived;
            c.note(line);
            c.check(clicks == ROUNDS && primed > ROUNDS && trips == ROUNDS && arrived >= ROUNDS - 1,
                    "the leave did not run (" + line + ")");
            SameTick.judge(c, st, "Tic Tac Toe leave", act == SameTick.Act.CLICK ? SameTick.Expect.APART : SameTick.Expect.ACTED);
            st = null;
        } finally {
            step = 0;
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.server().command("kill @e[tag=sametick]");
            for (int s : new int[]{4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            HxAcSpawnTrip1202Cases.clean(c);
        }
    }

    private static String xyz(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }
}
