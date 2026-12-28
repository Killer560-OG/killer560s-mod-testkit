package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for the door click on the landing tick (bloodrush-perfect-1228, cheat jar only): while the trip's last
 * warp is in flight Auto Clear turns the body to the door, so its click goes out as the landing is confirmed. The Hx server
 * has no dungeon map to plan the trip from, so the case starts the warp to the stand and hands Auto Clear the trip
 * ({@code phase}), {@value #ROUNDS} times from {@value #AWAY} blocks off.
 * <ul>
 *   <li>1228-ac-doorland-same-&lt;idle|use|attack|swap|tp&gt;: nothing, his right click, a left click on a zombie, a hotbar
 *       scroll or a server teleport in those ticks. GrimAC (default and experimental) must stay silent, the click and his
 *       action must both reach the wire.</li>
 * </ul>
 */
final class HxAcDoorLand1228Cases {
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String AC = HxAcDoorOnly1115Cases.AC;
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},item_name=\"Aspect of the Void\"]";
    private static final int ROUNDS = 8;
    private static final int AWAY = 13;

    private HxAcDoorLand1228Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "tp"}) {
            s.test("1228-ac-doorland-same-" + a, c -> same(c, a));
        }
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear Door Only is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        BlockPos door = null;
        SameTick st = null;
        try (Settings set = new Settings(c).with(HxAcDoorOnly1115Cases.CFG, "Enabled", true)
                .with(HxAcDoorOnly1115Cases.CFG, "DoorOnly", true)) {
            BlockPos d = door = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            int x = d.getX();
            int z = d.getZ();
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 3, z, x + 3, z + AWAY + 3));
            c.server().command(String.format("fill %d 69 %d %d 74 %d air", x - 3, z + 1, x + 3, z + AWAY + 3));
            c.hx().give(2, AOTV);
            built(c);
            long since = c.hx().head();
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.USE_CLICK ? 2 : 3,
                        p -> p instanceof ServerboundUseItemOnPacket, 4, 5));
            }
            int landed = 0;
            int ahead = 0;
            for (int r = 0; r < ROUNDS; r++) {
                c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z + AWAY + 0.5, "yaw", 180f, "pitch", 0f);
                c.waitUntil("back at the start", mc -> mc.player.getZ() > z + AWAY - 1, 60);
                c.ctx().waitTicks(8);
                HxAcDoorOnly1115Cases.startAc(c);
                c.ctx().waitTicks(3);   // it takes the door as its target and finds no map to plan a trip from
                c.onClient(mc -> {
                    Mod.staticCall(CE, "etherPathFast", new BlockPos(x, 68, z + 3), null);
                    Mod.setField(AC, "phase", Mod.enumValue(AC + "$Phase", "TRAVEL"));
                    return null;
                });
                boolean faced = false;
                for (int i = 0; i < 40; i++) {
                    if (act == SameTick.Act.TP && i % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                    // Turned to the door from far off: the look went ahead of the landing.
                    faced |= c.onClient(mc -> mc.player.getZ() > z + AWAY - 1 && Math.abs(mc.player.getXRot()) > 0.5f
                            && mc.player.getXRot() < 6f && (Boolean) Mod.call(Mod.field(AC, "BODY"), "isHeld"));
                }
                landed += c.onClient(mc -> mc.player.getZ() < z + 6) ? 1 : 0;
                ahead += faced ? 1 : 0;
                c.onClient(mc -> {
                    if ((Boolean) Mod.staticCall(AC, "isBusy")) {
                        Mod.staticCall(AC, "toggle");
                    }
                    return null;
                });
            }
            int uses = HxAcDoorOnly1115Cases.blockUses(c, since);
            c.note("door landing " + a + ": " + landed + " of " + ROUNDS + " warps landed at the door, " + ahead
                    + " with the body turned to it before, server use_block " + uses);
            c.check(landed >= ROUNDS / 2 && uses >= landed, "under half the warps landed or a landing had no door click (nothing tested)");
            if (st != null) {
                SameTick.judge(c, st, "Door click on landing", act == SameTick.Act.ATTACK || act == SameTick.Act.USE_CLICK
                        ? SameTick.Expect.APART : SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.hx().give(2, "minecraft:air");
            HxAcDoorOnly1115Cases.clean(c, door);
        }
    }
}
