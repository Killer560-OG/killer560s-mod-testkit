package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Leave Puzzle Waits' warps (ac-puzzle-interleave-1129, cheat jar only). The Autopilot leaves a
 * puzzle wait on an ordinary map trip and, when a visit runs long, cuts the trip, clear or route under way and warps back in
 * that same tick ({@code AutoSecretFeature.gapRecall}: {@code ClearExecutor.cancel}, then a new trip). The Hx server has no
 * puzzle, so the case warps toward two floor blocks 10 apart through {@code ClearExecutor.etherPathExact} and, three ticks
 * into every other leg, cancels it and starts the leg back in the same tick, with his actions in those ticks. GrimAC (default
 * and experimental checkouts) must stay silent, the warps' use_item must go out (the wire) and land (the server's count),
 * and the cut legs must have happened.
 * <ul>
 *   <li>1129-hx-leavewaits-same-use: his real right click (SameTick USE_CLICK) in the warps' ticks.</li>
 *   <li>1129-hx-leavewaits-same-swap: his hotbar scroll in the warps' ticks.</li>
 *   <li>1129-hx-leavewaits-same-attack: his left click (attack) in the warps' ticks.</li>
 *   <li>1129-hx-leavewaits-same-again: the cut and the leg back asked twice in one tick.</li>
 * </ul>
 * Names: 1129-hx-leavewaits-same-use, 1129-hx-leavewaits-same-swap, 1129-hx-leavewaits-same-attack,
 * 1129-hx-leavewaits-same-again.
 */
final class HxLeaveWaits1129Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    /** use_item packets sent with the AOTV in hand, from the wire tap. */
    private static volatile int aotvUses;
    private static java.util.function.Consumer<Packet<?>> prevTap;

    private HxLeaveWaits1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "swap", "attack", "again"}) {
            s.test("1129-hx-leavewaits-same-" + a, c -> same(c, a));
        }
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.note("legit jar: the Dungeons Autopilot is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "swap" -> SameTick.Act.SWAP;
            case "attack" -> SameTick.Act.ATTACK;
            default -> null;
        };
        SameTick st = null;
        try {
            BlockPos[] ends = stage(c, act == SameTick.Act.ATTACK);
            int warps0 = warps(c);
            c.onClient(mc -> {
                aotvUses = 0;
                prevTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prevTap != null) prevTap.accept(p);
                    if (p instanceof ServerboundUseItemPacket && mc.player != null
                            && mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        aotvUses++;
                    }
                };
                return null;
            });
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, 2, HxLeaveWaits1129Cases::feature, 4, 5));
            }
            int legs = 0;
            int idle = 0;
            int cuts = 0;
            int legTicks = 0;
            boolean twice = a.equals("again");
            for (int i = 0; i < 240; i++) {
                boolean busy = c.onClient(mc -> (Boolean) Mod.staticCall(CE, "isBusy"));
                boolean cut = busy && legs % 2 == 1 && legTicks == 3;
                if (cut || !busy && (idle++ > 6 || legs == 0)) {
                    BlockPos goal = ends[legs % 2];
                    c.onClient(mc -> {
                        for (int n = twice ? 2 : 1; n > 0; n--) {
                            if (cut) {
                                Mod.staticCall(CE, "cancel"); // the recall: the step under way stops ...
                            }
                            Mod.staticCall(CE, "setExternalOwner", true);
                            Mod.staticCall(CE, "etherPathExact", goal, null); // ... and the trip back starts this tick
                        }
                        return null;
                    });
                    cuts += cut ? 1 : 0;
                    legs++;
                    idle = 0;
                    legTicks = 0;
                }
                legTicks++;
                c.ctx().waitTick();
            }
            int landed = warps(c) - warps0;
            int uses = aotvUses;
            c.note(String.format(java.util.Locale.US, "leave-waits warp %s: %d leg(s) asked (%d cut and sent back the same"
                    + " tick), %d AOTV use_item(s) on the wire, %d warp(s) landed on the server", a, legs, cuts, uses, landed));
            c.check(cuts >= 2, "only " + cuts + " leg(s) were cut and sent back (the recall never ran)");
            c.check(uses >= 3, "only " + uses + " AOTV use_item(s) went out (nothing tested)");
            c.check(landed >= 3, "only " + landed + " warp(s) landed on the server");
            if (st != null) {
                SameTick.judge(c, st, "leave-waits warp", SameTick.Expect.ACTED);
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
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            leave(c);
        }
    }

    /** Off the floor of {@link #stage}. */
    static void leave(Session c) {
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("kill @e[tag=sametick]");
        c.server().command("forceload remove all");
        for (int s : new int[]{2, 4, 5}) {
            c.hx().give(s, "minecraft:air");
        }
        hub(c);
    }

    /** The floor (as HxQuizWarp1129Cases); returns the two floor blocks 10 apart. */
    static BlockPos[] stage(Session c, boolean target) {
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
        c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z - 4.5, "yaw", 90f, "pitch", 0f);
        c.hx().give(2, AOTV);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.server().command("kill @e[tag=sametick]");
        if (target) {
            // Something under his crosshair for the attack, as HxGreenWarp1126Cases (an interaction box over the floor).
            c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.2f 66 %.2f "
                    + "{width:30f,height:8f,response:true,Tags:[\"sametick\"]}", x + 0.5, z + 0.5));
        }
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(new BlockPos(x, 68, z + 5)).isAir(), 200);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.waitUntil("standing on the floor", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 69) < 0.01
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
        c.ctx().waitTicks(20);
        return new BlockPos[]{new BlockPos(x, 68, z + 5), new BlockPos(x, 68, z - 5)};
    }

    static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }
}
