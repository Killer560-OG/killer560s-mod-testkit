package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 1229-hx-plaindoor: an opening wither door is barrier until it goes. Where only the barrier stops the plain teleport on
 * the wanted block, the server may have dropped it already and lands him further, so the hop stays an etherwarp. The same
 * wall in stone takes the plain teleport.
 */
final class HxPlainDoor1229Cases {

    private static final double Y = HxStray1125Cases.Y;
    private static final double X = HxStray1125Cases.XA;
    private static final double Z = HxStray1125Cases.ZA;

    private HxPlainDoor1229Cases() {
    }

    static void register(Session s) {
        s.test("1229-hx-plaindoor", HxPlainDoor1229Cases::run);
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        HxStray1125Cases.area(c);
        BlockPos from = BlockPos.containing(X, Y, Z);
        BlockPos target = from.offset(4, -1, 0);
        c.server().command(String.format(java.util.Locale.ROOT, "tp @p %.2f %.2f %.2f -90 0", X, Y, Z));
        c.ctx().waitTicks(20);
        boolean stone = plain(c, "stone", from, target);
        boolean barrier = plain(c, "barrier", from, target);
        System.out.println("[1229-hx-plaindoor] plain teleport before stone: " + stone + ", before barrier: " + barrier);
        if (!stone) {
            throw new AssertionError("the premise failed: no plain teleport onto " + target + " before a stone wall");
        }
        if (barrier) {
            throw new AssertionError("a plain teleport is taken where only an opening door's barrier stops it on " + target);
        }
    }

    /** Whether the mod takes a plain teleport onto {@code target} with a wall of {@code wall} one block behind it. */
    private static boolean plain(Session c, String wall, BlockPos from, BlockPos target) {
        int x = from.getX() + 5;
        c.server().command("fill " + x + " " + from.getY() + " " + (from.getZ() - 3) + " " + x + " " + (from.getY() + 3) + " "
                + (from.getZ() + 3) + " " + wall);
        c.server().sync(10);
        c.ctx().waitTicks(10);
        return c.onClient(mc -> {
            try {
                var look = Mod.cls("livemap.autoclear.PlainHop")
                        .getDeclaredMethod("look", Level.class, Vec3.class, BlockPos.class);
                look.setAccessible(true);
                return look.invoke(null, mc.level, new Vec3(X, Y, Z), target) != null;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("PlainHop.look: " + e, e);
            }
        });
    }
}
