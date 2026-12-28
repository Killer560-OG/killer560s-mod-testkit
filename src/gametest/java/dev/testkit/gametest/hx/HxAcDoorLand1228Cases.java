package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for the door click on the landing tick (bloodrush-perfect-1228, cheat jar only): while the trip's last
 * warp is in flight Auto Clear turns the body to the door, so its click goes out as the landing is confirmed. Auto
 * Clear is started {@value #ROUNDS} times from {@value #AWAY} blocks off and warps to the door by itself.
 * <ul>
 *   <li>1228-ac-doorland-same-&lt;idle|use|attack|swap|tp&gt;: nothing, his right click, a left click on a zombie, a hotbar
 *       scroll or a server teleport in those ticks. GrimAC (default and experimental) must stay silent, the click and his
 *       action must both reach the wire.</li>
 *   <li>1228-ac-doorpair-same-&lt;same names&gt;: the same with a Dungeon Breaker on the hotbar, his action met with the bare
 *       breaker use that pairs the door click while the door still stands.</li>
 * </ul>
 */
final class HxAcDoorLand1228Cases {
    private static final String AC = HxAcDoorOnly1115Cases.AC;
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String BREAKER = "minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={}]";
    private static final int ROUNDS = 8;
    private static final int AWAY = 13;

    private static java.util.function.Consumer<Packet<?>> outer;
    /** Client tick ends since the last teleport was accepted, and that count at the round's first door click (-1 before it). */
    private static volatile int ends;
    private static volatile int first;

    private HxAcDoorLand1228Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "tp"}) {
            s.test("1228-ac-doorland-same-" + a, c -> same(c, a, false));
            s.test("1228-ac-doorpair-same-" + a, c -> same(c, a, true));
        }
    }

    private static void same(Session c, String a, boolean pair) {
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
            BlockPos d = door = HxAcDoorOnly1115Cases.stage(c, false);
            int x = d.getX();
            int z = d.getZ();
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 3, z, x + 3, z + AWAY + 3));
            c.server().command(String.format("fill %d 69 %d %d 74 %d air", x - 3, z + 1, x + 3, z + AWAY + 3));
            if (act == SameTick.Act.ATTACK) {   // round the stand beside the door, so it is under his crosshair on any look
                c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.1f 69 %.1f "
                        + "{width:4f,height:4f,response:true,Tags:[\"sametick\"]}", x - 0.5, z + 0.5));
            }
            c.hx().give(2, AOTV);
            if (pair) {
                c.hx().give(3, BREAKER);
            }
            int spent0 = c.onClient(mc -> (Integer) Mod.staticCall("util.RightClick", "storedClicksSpent"));
            c.hx().call("dungeon.abilities", "enabled", true);
            built(c);
            c.ctx().waitTicks(40);   // the floor graph warms up
            long since = c.hx().head();
            outer = PacketTrace.tap;
            PacketTrace.tap = p -> {
                if (outer != null) {
                    outer.accept(p);
                }
                if (p instanceof ServerboundClientTickEndPacket) {
                    ends++;
                } else if (p instanceof ServerboundAcceptTeleportationPacket && first < 0) {
                    ends = 0;   // the last teleport before the click is the landing
                } else if (p instanceof ServerboundUseItemOnPacket && first < 0) {
                    first = ends;
                }
            };
            if (act != null) {
                // His right click rides the AOTV and warps him off: seldom, at a step that drifts through the landing tick.
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.USE_CLICK ? 13 : 3,
                        pair ? p -> p instanceof ServerboundUseItemPacket
                                && net.minecraft.client.Minecraft.getInstance().player.getInventory().getSelectedSlot() == 3
                                : p -> p instanceof ServerboundUseItemOnPacket, 4, 5));
            }
            int landed = 0;
            int ahead = 0;
            StringBuilder ticks = new StringBuilder();
            for (int r = 0; r < ROUNDS; r++) {
                c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z + AWAY + 0.5, "yaw", 180f, "pitch", 0f);
                c.waitUntil("back at the start", mc -> mc.player.getZ() > z + AWAY - 1, 60);
                c.ctx().waitTicks(8);
                first = -1;
                HxAcDoorOnly1115Cases.startAc(c);
                for (int i = 0; i < 40; i++) {
                    if (act == SameTick.Act.TP && i % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                }
                landed += c.onClient(mc -> mc.player.getZ() < z + 6) ? 1 : 0;
                ahead += first >= 0 && first <= 1 ? 1 : 0;
                ticks.append(' ').append(first);
                c.onClient(mc -> {
                    if ((Boolean) Mod.staticCall(AC, "isBusy")) {
                        Mod.staticCall(AC, "toggle");
                    }
                    return null;
                });
            }
            int uses = HxAcDoorOnly1115Cases.blockUses(c, since);
            c.note("door landing " + a + ": " + landed + " of " + ROUNDS + " warps landed at the door, ticks from landing to click"
                    + ticks + ", server use_block " + uses);
            c.check(landed >= ROUNDS / 2 && uses > 0, "under half the warps landed or no door click went out (nothing tested)");
            if (pair) {
                int spent = c.onClient(mc -> (Integer) Mod.staticCall("util.RightClick", "storedClicksSpent")) - spent0;
                c.note("door clicks paired by the breaker: " + spent);
                c.check(spent >= (act == null ? ROUNDS - 1 : 2), "only " + spent + " door click(s) paired");
            }
            c.check(ahead >= (act == null ? ROUNDS - 1 : 1), "only " + ahead + " click(s) within a tick of the landing: the look did not go ahead");
            if (st != null) {
                SameTick.judge(c, st, pair ? "Door click pairing" : "Door click on landing", act == SameTick.Act.ATTACK || act == SameTick.Act.USE_CLICK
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
            PacketTrace.tap = outer;
            c.hx().call("dungeon.abilities", "enabled", false);
            c.hx().give(2, "minecraft:air");
            c.hx().give(3, "minecraft:air");
            HxAcDoorOnly1115Cases.clean(c, door);
        }
    }
}
