package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * WARPS NEXT TO AN NPC (weirdos-npcaim-1224, cheat jar only): Hypixel ignores a warp while the look it last heard in a
 * movement packet points at an NPC (the Hx server's {@code dungeon.npcLook} is that server here). A CLICK stand stands 3
 * blocks in front of his start look; each leg puts him back, lets the server hear that look, and asks the shared hop
 * executor (Auto Clear's and the Interactive Map's) for one warp south.
 * <ul>
 *   <li>1224-hx-npcaim-warp: every leg's first use lands (the rule ignores none), the NPC costing at most one held tick
 *       a leg.</li>
 *   <li>1224-hx-npcaim-away: the same NPC behind him costs no tick.</li>
 *   <li>1224-hx-npcaim-same-use, -swap, -attack, -container, -tp, -again: his action (or a teleport accept, or a second
 *       request) in the turn's and the warp's ticks, NPC ahead. Default and experimental Grim. His clicks come every
 *       fifth tick: a click on the NPC turns the server's look back onto it, so clicking faster than every third tick
 *       holds the warp until he pauses (Hypixel would ignore it anyway).</li>
 * </ul>
 */
final class HxNpcWarp1224Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final int LEGS = 5;
    private static volatile int ticks;
    private static volatile int useTick;
    private static volatile int sneakTick;
    private static boolean tapped;
    private static volatile int uses;
    private static int droppedBefore;
    private static java.util.function.Consumer<Packet<?>> prevTap;

    private HxNpcWarp1224Cases() {
    }

    static void register(Session s) {
        s.test("1224-hx-npcaim-warp", c -> timing(c, false));
        s.test("1224-hx-npcaim-away", c -> timing(c, true));
        for (String a : new String[]{"use", "swap", "attack", "container", "tp", "again"}) {
            s.test("1224-hx-npcaim-same-" + a, c -> same(c, a));
        }
    }

    /** Legs' outcome: warps landed, and the fewest and most ticks from the sneak to the first use on the wire (the path
     *  search before the sneak takes as long as it takes). */
    private record Legs(int landed, int uses, int min, int max) {
    }

    private static void timing(Session c, boolean away) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the hop executor is cheat-only");
            return;
        }
        try {
            Stage st = stage(c);
            npc(c, st, true);
            int turns0 = turns(c);
            Legs with = legs(c, st, away ? -90f : 90f, null);
            int turns = turns(c) - turns0;
            int dropped = dropped(c);
            npc(c, st, false);
            Legs without = legs(c, st, away ? -90f : 90f, null);
            c.note(String.format(java.util.Locale.US, "NPC %s: %d warp(s) of %d landed, %d use(s), %d ignored for the NPC, "
                            + "%d-%d tick(s) to the use; no NPC: %d landed, %d-%d tick(s)", away ? "behind him" : "ahead",
                    with.landed, LEGS, with.uses, dropped, with.min, with.max, without.landed, without.min, without.max));
            c.check(dropped == 0, dropped + " use(s) ignored: the server's last heard look was on the NPC");
            c.check(without.landed == LEGS && without.uses == LEGS, "control without an NPC: " + without + " (nothing tested)");
            c.check(with.landed == LEGS && with.uses == LEGS, "with the NPC: " + with + " for " + LEGS + " leg(s)");
            // One held tick a leg at most (the warm-up leg counted too); behind him, none. The tick spread itself varies
            // with the path search, so only the fastest leg is compared.
            c.note("ticks held for the NPC: " + turns + " in " + (LEGS + 1) + " legs");
            c.check(turns <= (away ? 0 : LEGS + 1), turns + " tick(s) held for the NPC in " + (LEGS + 1) + " legs");
            c.check(with.min <= without.min + (away ? 0 : 1),
                    "with the NPC the use left after " + with.min + "-" + with.max + " tick(s), without after " + without.min
                            + "-" + without.max);
        } finally {
            clean(c);
        }
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the hop executor is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "swap" -> SameTick.Act.SWAP;
            case "attack" -> SameTick.Act.ATTACK;
            case "container" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try {
            Stage stage = stage(c);
            npc(c, stage, true);
            int turns0 = turns(c);
            // The turn's movement packet (it carries a rotation), the sneak and the use are the feature's.
            if (act != null) {
                // His inventory click goes right behind the use in its tick; his other actions every fifth tick.
                int every = act == SameTick.Act.OPEN_CLICK ? 1 : act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK
                        ? 5 : 2;
                st = c.onClient(mc -> SameTick.start(act, every, p -> p instanceof ServerboundUseItemPacket
                        || p instanceof ServerboundMovePlayerPacket m && m.hasRotation()
                        || p instanceof ServerboundPlayerInputPacket in && in.input().shift(), 4, 5));
                if (act == SameTick.Act.OPEN_CLICK) {
                    st.behindFeature();
                }
            }
            Legs l = legs(c, stage, 90f, a);
            int turns = turns(c) - turns0;
            c.note(String.format(java.util.Locale.US, "npc warp with his %s: %d warp(s) of %d landed, %d use(s), %d turn(s) "
                    + "for the NPC, %d ignored by the server", a, l.landed, LEGS, l.uses, turns,
                    dropped(c)));
            c.check(turns >= 1, "the NPC rule never turned the body (nothing tested)");
            c.check(l.landed >= 3, "only " + l.landed + " warp(s) landed");
            if (st != null) {
                // His own right click and attack go ahead of the hop by design (it waits a tick), so only those may miss it.
                SameTick.judge(c, st, "npc warp", a.equals("use") || a.equals("attack") ? SameTick.Expect.ACTED
                        : SameTick.Expect.SHARE);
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
            clean(c);
        }
    }

    private static int turns(Session c) {
        return c.onClient(mc -> {
            try {
                return (Integer) Mod.staticCall("util.RightClick", "npcTurns");
            } catch (Throwable older) {
                return 0;
            }
        });
    }

    private static Legs legs(Session c, Stage s, float yaw, String a) {
        int landed = 0;
        int sent = 0;
        int min = 999;
        int max = 0;
        boolean twice = "again".equals(a);
        // Leg -1 warms the path planner and is not counted.
        for (int leg = -1; leg < LEGS; leg++) {
            c.onClient(mc -> {
                Mod.staticCall("livemap.autoclear.TripCache", "clear");
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.hx().call("dungeon.tp", "x", s.x + 0.5, "y", 69.0, "z", s.z - 4.5, "yaw", yaw, "pitch", 0f);
            c.ctx().waitTicks(25);
            int warps0 = warps(c);
            int[] at = c.onClient(mc -> {
                useTick = -1;
                sneakTick = -1;
                int u = uses;
                Mod.staticCall(CE, "setExternalOwner", true);
                Mod.staticCall(CE, "etherPathExact", s.goal, null);
                if (twice) {
                    Mod.staticCall(CE, "etherPathExact", s.goal, null);
                }
                return new int[]{u};
            });
            for (int i = 0; i < 40; i++) {
                if ("tp".equals(a) && i < 4) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            c.onClient(mc -> {
                Mod.staticCall(CE, "cancel");
                return null;
            });
            if (leg < 0) continue;
            landed += warps(c) - warps0;
            sent += uses - at[0];
            if (useTick >= 0 && sneakTick >= 0) {
                min = Math.min(min, useTick - sneakTick);
                max = Math.max(max, useTick - sneakTick);
            }
        }
        return new Legs(landed, sent, min, max);
    }

    private record Stage(int x, int z, BlockPos goal) {
    }

    private static void npc(Session c, Stage s, boolean there) {
        c.server().command("kill @e[type=armor_stand,tag=kmnpc]");
        if (there) {
            // 3 blocks west of his start, as Hypixel's: the CLICK stand a quarter block under the NPC's feet.
            c.server().command(String.format(java.util.Locale.ROOT, "summon armor_stand %.1f 68.75 %.1f {Tags:[\"kmnpc\"],"
                    + "Invisible:1b,NoGravity:1b,Invulnerable:1b,CustomName:\"CLICK\"}", s.x - 2.5, s.z - 4.5));
        }
        c.ctx().waitTicks(10);
    }

    /** A flat floor in the Hx dungeon; he starts at (x+0.5, 69, z-4.5) and warps onto (x, 68, z+5). */
    private static Stage stage(Session c) {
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
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(new BlockPos(x, 68, z + 5)).isAir(), 200);
        c.waitUntil("standing on the floor", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 69) < 0.01, 200);
        c.ctx().waitTicks(20);
        c.hx().call("dungeon.npcLook", "on", true);
        droppedBefore = 0;
        droppedBefore = dropped(c);
        c.onClient(mc -> {
            Mod.staticCall("livemap.autoclear.TripCache", "clear");
            ticks = 0;
            uses = 0;
            java.util.function.Consumer<Packet<?>> before = PacketTrace.tap;
            prevTap = before;
            tapped = true;
            PacketTrace.tap = p -> {
                if (before != null) before.accept(p);
                if (p instanceof ServerboundClientTickEndPacket) ticks++;
                if (p instanceof ServerboundPlayerInputPacket in && in.input().shift() && sneakTick < 0) sneakTick = ticks;
                if (p instanceof ServerboundUseItemPacket && mc.player != null
                        && mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                    uses++;
                    if (useTick < 0) useTick = ticks;
                }
            };
            return null;
        });
        return new Stage(x, z, new BlockPos(x, 68, z + 5));
    }

    private static void clean(Session c) {
        c.onClient(mc -> {
            if (tapped) PacketTrace.tap = prevTap;
            tapped = false;
            Mod.staticCall(CE, "cancel");
            Mod.staticCall(CE, "setExternalOwner", false);
            return null;
        });
        c.server().command("kill @e[type=armor_stand,tag=kmnpc]");
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("forceload remove all");
        for (int slot : new int[]{2, 4, 5}) {
            c.hx().give(slot, "minecraft:air");
        }
        hub(c);
    }

    /** Uses the server ignored for the NPC, since the case began. */
    private static int dropped(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("npcDropped").getAsInt() - droppedBefore;
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }
}
