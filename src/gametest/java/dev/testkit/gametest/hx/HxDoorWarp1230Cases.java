package dev.testkit.gametest.hx;

import dev.testkit.gametest.DoorWarp1230;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.List;

/**
 * THE WARP THROUGH AN OPENED WITHER DOOR (doorwarp-1230, cheat jar only). Auto Secret stands at a shut door column, the
 * column turns to barriers and then air, and its warp to the block behind it goes at once ({@code doorNextForTest}: the Hx
 * server has no map to decide on). The same-tick rows put his right click, a zombie hit, a hotbar scroll, the server's
 * teleport accept, his inventory click or a second warp beside it, on the GrimAC default and experimental checkouts.
 * No use may go while the door stands; alone, or beside a hit, a scroll or a teleport accept, it goes in the first tick
 * the door reads open.
 */
final class HxDoorWarp1230Cases {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final int CYCLES = 6;
    private static final int AOTV_SLOT = 2;
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";

    private HxDoorWarp1230Cases() {
    }

    static void register(Session s) {
        for (String a : List.of("idle", "use", "attack", "swap", "tp", "click", "rerun")) {
            s.test("1230-hx-doorwarp-same-" + a, c -> same(c, a));
        }
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            case "click" -> SameTick.Act.CLICK;
            default -> null;
        };
        // His use counts as a use itself and his inventory holds the warp: those two are judged by Grim and the landing.
        // Behind his hit the swap to the AOTV waits a tick (one tick late at most); else the warp goes at once.
        int late = a.equals("attack") ? 1 : 0;
        boolean timed = !a.equals("use") && !a.equals("click");
        BlockPos lock = null;
        SameTick st = null;
        try {
            lock = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            BlockPos at = lock;
            BlockPos behind = at.offset(0, -1, -4);
            c.hx().give(AOTV_SLOT, AOTV);
            c.hx().call("dungeon.abilities", "enabled", true);
            int warps0 = HxLeaveWaits1129Cases.warps(c);
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.USE_CLICK ? 2 : 3,
                        HxDoorWarp1230Cases::feature, 4, 5));
            }
            int first = 0;
            int shutUses = 0;
            int through = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                c.onClient(mc -> {
                    Mod.staticCall(AS, "stop", "next cycle", true);
                    Mod.staticCall(CE, "cancel");
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                HxBloodDoor1223Cases.door(c, at, "coal_block");
                c.ctx().waitTicks(3);
                c.server().command(String.format(java.util.Locale.ROOT, "tp @a %.1f 69 %.1f 180 0", at.getX() + 0.5,
                        at.getZ() + 3.5));
                c.waitUntil("back in front of the door", mc -> mc.player.onGround()
                        && Math.abs(mc.player.getZ() - (at.getZ() + 3.5)) < 0.3, 60);
                c.onClient(mc -> {
                    HxBloodDoor1223Cases.begin(at, false);
                    Mod.setField(AS, "phaseTicks", 0);
                    Mod.setField(AS, "doorNextForTest", behind);
                    return null;
                });
                HxBloodDoor1223Cases.door(c, at, "barrier");
                c.ctx().waitTicks(8 + n % 3);
                c.onClient(mc -> {
                    DoorWarp1230.arm(1);
                    return null;
                });
                c.ctx().waitTicks(2);
                HxBloodDoor1223Cases.door(c, at, "air");
                for (int t = 0; t < 30; t++) {
                    if (act == SameTick.Act.TP && t % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (act == SameTick.Act.CLICK && (t == 0 || t == 6)) {
                        boolean open = t == 0;
                        c.onClient(mc -> {
                            dev.testkit.compat.McCompat.setScreen(mc, open
                                    ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player) : null);
                            return null;
                        });
                    }
                    if (a.equals("rerun") && t == 1) {
                        c.onClient(mc -> {
                            Mod.staticCall(CE, "etherDirectFast", behind, null);
                            return null;
                        });
                    }
                    c.ctx().waitTick();
                }
                int[] r = c.onClient(mc -> DoorWarp1230.result());
                first += r[0] >= 0 && r[0] <= late ? 1 : 0;
                shutUses += r[1];
                through += c.onClient(mc -> mc.player.getZ() < at.getZ()) ? 1 : 0;
                per.append(" [").append(r[0]).append(']');
            }
            int landed = HxLeaveWaits1129Cases.warps(c) - warps0;
            c.note("door warp " + a + ": in the first open tick " + first + " of " + CYCLES + ", past the door " + through
                    + ", server etherwarps " + landed + ", uses while shut " + shutUses + "; ticks late:" + per);
            c.check(through >= CYCLES - 1, "he got past the door only " + through + " time(s):" + per);
            c.check(landed >= CYCLES - 1, "the server made only " + landed + " etherwarp(s)");
            c.check(a.equals("use") || shutUses == 0, shutUses + " use(s) went while the door stood");
            c.check(!timed || first >= CYCLES - 1, "the warp went in time only " + first + " of " + CYCLES + " time(s):" + per);
            if (st != null) {
                SameTick.judge(c, st, "Door warp", SameTick.Expect.MET);
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                DoorWarp1230.result();
                Mod.setField(AS, "doorNextForTest", null);
                Mod.staticCall(AS, "stop", "test over", true);
                Mod.setField(AS, "pilot", false);
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.hx().give(AOTV_SLOT, "minecraft:air");
            HxAcDoorOnly1115Cases.clean(c, lock);
        }
    }
}
