package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1229-hx-tallexit-same-*: the trip runner's dug warps on GrimAC (default and experimental checkouts): four warps, the second and
 * third through a block the Dungeon Breaker takes out first, from the stand each leaves (swap, dig, swap back, warp). Six legs,
 * each with both digs and every landing. -idle: nothing of his. -use, -dig, -swap, -click: his right click with the breaker in
 * hand, left click, scroll or inventory click in the server tick of a dig or a warp. -tp: a server teleport he answers in the
 * middle of it. -twice: the same trip asked for twice in one tick.
 * 1231-hx-digout-same-*: the same legs with two blocks one behind the other in the first dug warp, as the way out of a spot no
 * warp leaves (crypt-digout-1231).
 */
final class HxTallExit1229Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String BREAKER = "minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={},"
            + "lore=[{text:\"Charges: 20/20\",italic:false}]]";
    private static final int AOTV_SLOT = 2;
    private static final int STICK_SLOT = 4;
    private static final int BREAKER_SLOT = 6;
    private static final int LEGS = 6;

    private static volatile List<BlockPos> walls = List.of();
    private static volatile int digs;

    private HxTallExit1229Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "click", "tp", "twice"}) {
            s.test("1229-hx-tallexit-same-" + a, c -> same(c, a, false));
            s.test("1231-hx-digout-same-" + a, c -> same(c, a, true));
        }
    }

    /** The trip's own packets: a warp with the AOTV in hand, or the dig of one of its two blocks. */
    private static boolean feature(Packet<?> p) {
        var pl = Minecraft.getInstance().player;
        if (p instanceof ServerboundPlayerActionPacket d && d.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                && walls.contains(d.getPos())) {
            digs++;
            return true;
        }
        return p instanceof ServerboundUseItemPacket && pl != null && pl.getInventory().getSelectedSlot() == AOTV_SLOT;
    }

    private static void same(Session c, String a, boolean deep) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: nothing digs by itself");
            return;
        }
        if (!Mod.has(CE.replace("ClearExecutor", "TallExit"))) {
            c.check(false, "this jar has no dug warps");
            return;
        }
        if (deep && !Mod.has("livemap.autoclear.DigOut")) {
            c.check(false, "this jar digs one block a warp");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        Vec3 start = new Vec3(x + 0.5, 69.0, z - 4.5);
        BlockPos[] stands = {new BlockPos(x + 6, 68, z - 5), new BlockPos(x + 6, 68, z + 5), new BlockPos(x - 4, 68, z + 5),
                new BlockPos(x - 4, 68, z - 3)};
        BlockPos w1 = new BlockPos(x + 6, 70, z - 4);
        BlockPos w2 = new BlockPos(x + 5, 70, z + 5);
        BlockPos behind = w1.south();
        List<BlockPos> all = deep ? List.of(w1, behind, w2) : List.of(w1, w2);
        BlockPos end = stands[3];
        SameTick st = null;
        try {
            c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
            c.server().command("gamemode survival @p");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, s == AOTV_SLOT ? HxChestExit1223Cases.AOTV : s == BREAKER_SLOT ? BREAKER : s == 8 ? "minecraft:air"
                        : "minecraft:stick");
            }
            c.hx().call("dungeon.abilities", "enabled", true);
            List<String> bad = new ArrayList<>();
            int warps0 = HxBeamsExit1129Cases.warps(c);
            List<Object> nodes = new ArrayList<>();
            for (int leg = 0; leg < LEGS; leg++) {
                c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
                c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
                c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", 90f, "pitch", 50f);
                c.waitUntil("standing at the start on an open floor", mc -> mc.player.onGround() && mc.player.position().distanceTo(start) < 0.05
                        && mc.level.getBlockState(w1).isAir() && mc.level.getBlockState(w2).isAir()
                        && mc.level.getBlockState(stands[0]).isSolidRender(), 200);
                if (nodes.isEmpty()) {
                    nodes = c.onClient(mc -> {
                        List<Object> out = new ArrayList<>();
                        Vec3 at = start;
                        for (BlockPos b : stands) {
                            out.addAll(HxBeamsExit1129Cases.path(mc, at, b));
                            at = Vec3.upFromBottomCenterOf(b, 1.05);
                        }
                        return out;
                    });
                }
                for (BlockPos w : all) {
                    c.server().command(String.format("setblock %d %d %d stone", w.getX(), w.getY(), w.getZ()));
                }
                c.waitUntil("both blocks in the way", mc -> all.stream().noneMatch(w -> mc.level.getBlockState(w).isAir()), 200);
                c.ctx().waitTicks(8);
                if (act != null && st == null) {
                    st = c.onClient(mc -> SameTick.start(act,
                            act == SameTick.Act.TP || act == SameTick.Act.OPEN_CLICK ? 1 : 2, HxTallExit1229Cases::feature,
                            act == SameTick.Act.USE_CLICK ? BREAKER_SLOT : STICK_SLOT, STICK_SLOT + 1));
                    st.allow(0);
                    if (act == SameTick.Act.USE_CLICK) {
                        st.heldOnly();
                    }
                }
                SameTick his = st;
                List<Object> run = List.copyOf(nodes);
                c.onClient(mc -> {
                    walls = all;
                    digs = 0;
                    Mod.setField(run.get(1), "dig", w1);
                    Mod.setField(run.get(2), "dig", w2);
                    if (deep) {
                        Mod.setField(run.get(1), "digNext", List.of(behind));
                        Mod.setField(run.get(1), "onlyWay", true);
                    }
                    mc.player.getInventory().setSelectedSlot(AOTV_SLOT);
                    ModUnderTest.staticCall("com.killer560.hub." + CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{true});
                    for (int i = 0; i < ("twice".equals(a) ? 2 : 1); i++) {
                        Mod.staticCall(CE, "startQueue", run, null);
                        Mod.staticCall(CE, "sendFromThisTick", run);
                    }
                    if (his != null) {
                        // Few enough left clicks that he stops before the dig is given up on: each turns the look back to his view.
                        his.allow(act == SameTick.Act.OPEN_CLICK ? 8 : act == SameTick.Act.USE_CLICK ? 6 : 3);
                    }
                    return null;
                });
                int took = -1;
                for (int t = 1; t <= 80 && took < 0; t++) {
                    if (act == SameTick.Act.TP && t == 2 + leg) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                    took = c.onClient(mc -> mc.player.position().distanceTo(Vec3.upFromBottomCenterOf(end, 1.0))) < 1.0 ? t : -1;
                }
                int sent = act == null ? 0 : digs;
                boolean open = c.onClient(mc -> all.stream().allMatch(w -> mc.level.getBlockState(w).isAir()));
                c.note(String.format(Locale.ROOT, "leg %d: %d tick(s) to the last landing, blocks gone %s%s", leg + 1, took, open,
                        act == null ? "" : ", " + sent + " dig(s)"));
                if (took < 0 || !open) {
                    bad.add("leg " + (leg + 1) + ": landed after " + took + " tick(s), blocks gone " + open);
                }
                c.onClient(mc -> {
                    if (his != null) {
                        his.allow(0);
                    }
                    Mod.staticCall(CE, "cancel");
                    return null;
                });
                c.ctx().waitTicks(12);
            }
            int warps = HxBeamsExit1129Cases.warps(c) - warps0;
            c.note("tall exit " + a + ": " + warps + " warp(s) landed on the server");
            c.check(bad.isEmpty(), String.join("; ", bad));
            c.check(warps >= 4 * LEGS, "only " + warps + " warp(s) landed");
            if (st != null) {
                SameTick.judge(c, st, "tall exit", act == SameTick.Act.TP ? SameTick.Expect.ACTED
                        : act == SameTick.Act.OPEN_CLICK ? SameTick.Expect.APART : SameTick.Expect.MET);   // the trip waits out his inventory click
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                Mod.staticCall(CE, "cancel");
                ModUnderTest.staticCall("com.killer560.hub." + CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{false});
                return null;
            });
            c.server().command("gamemode creative @p");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }
}
