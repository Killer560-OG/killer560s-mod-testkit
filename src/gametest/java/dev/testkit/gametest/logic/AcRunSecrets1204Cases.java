package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * acrun-1204-secrets (killer560 12-04: "It is leaving lots of rooms partly secreted"). Pure pieces of two causes found in
 * his latest.log:
 * <ul>
 *   <li>1204-logic-acsecrets-landing: Chains' route ended with a warp in flight; the second chest (-123,86,-24) is 4.4 from
 *       the landing (-123.5,80.05,-22.5) and Secret Aura only sees it after landing, so the last-node wait must name it
 *       from the landing (origin has no such wait: Auto Secret warped out the same tick). A taken chest and one out of reach
 *       are not waited for.</li>
 *   <li>1204-logic-acsecrets-rotation: a room whose rotation is not known after its one visit (his Pipes) is offered as no
 *       pick; before the visit as the visit; with the rotation as the secret pick.</li>
 * </ul>
 */
final class AcRunSecrets1204Cases {
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AP = "autosecret.Autopilot";

    private AcRunSecrets1204Cases() {
    }

    static void landing(LogicCase c) {
        Vec3 land = new Vec3(-123.5, 80.05, -22.5);
        BlockPos chest = new BlockPos(-123, 86, -24);
        BlockPos taken = new BlockPos(-133, 69, -20);
        Object near = Mod.staticCall(AS, "chestInReachOf", land, 1.62, 4.5, List.of(taken, chest),
                (java.util.function.Predicate<BlockPos>) taken::equals);
        c.check("the chest 4.4 from the landing is waited for", near != null && near.toString().contains("-123, 86, -24"),
                "got " + near);
        Object none = Mod.staticCall(AS, "chestInReachOf", land, 1.62, 4.5, List.of(taken, chest),
                (java.util.function.Predicate<BlockPos>) p -> true);
        c.check("a chest already taken is not", none == null, "got " + none);
        Object far = Mod.staticCall(AS, "chestInReachOf", new Vec3(-123.5, 69.05, -17.5), 1.62, 4.5, List.of(chest),
                (java.util.function.Predicate<BlockPos>) p -> false);
        c.check("a chest out of reach of the landing is not", far == null, "got " + far);
    }

    static void rotation(LogicCase c) {
        c.eq("rotation known: the secret pick", "SECRET", String.valueOf(Mod.staticCall(AP, "secretKind", false, true)));
        c.eq("rotation unknown, not visited: the visit", "EXPLORE", String.valueOf(Mod.staticCall(AP, "secretKind", true, false)));
        c.eq("rotation unknown after the visit: no pick", "null", String.valueOf(Mod.staticCall(AP, "secretKind", true, true)));
    }

    /** 1204-logic-acsecrets-gone-item: a pickup whose item entity is already gone is no secret (Flags 7/7 on the run, 6/7 on the map). */
    static void goneItem(LogicCase c) {
        Object why = Mod.staticCall("autoroutes.AwaitEvents", "notASecretItem", new Object[]{null});
        c.check("an item already gone from the world is not counted", why != null, "got " + why);
    }

    /** 1204-logic-acsecrets-letgo: an await is not let go in the tick it began (Spider #12 gave up its chest at 0 ticks). */
    static void letGo(LogicCase c) {
        c.eq("0 ticks: too soon", "true", String.valueOf(Mod.staticCall("autoroutes.RouteExecutor", "letGoTooSoon", 0L)));
        c.eq("1 tick: may be let go", "false", String.valueOf(Mod.staticCall("autoroutes.RouteExecutor", "letGoTooSoon", 1L)));
    }

    /** 1204-logic-acsecrets-trap: a trap room is one secret for the planners, done once any chest is found (origin: 3 and owed). */
    static void trap(LogicCase c) {
        c.eq("New Trap 0 of 3 found: 1 secret, 1 owed", "[1, 1]", java.util.Arrays.toString((int[]) Mod.staticCall("livemap.RoomStatus", "countFor", "TRAP", 3, 0)));
        c.eq("New Trap 1 of 3 found: done", "[1, 0]", java.util.Arrays.toString((int[]) Mod.staticCall("livemap.RoomStatus", "countFor", "TRAP", 3, 1)));
        c.eq("a normal room is counted as before", "[7, 5]", java.util.Arrays.toString((int[]) Mod.staticCall("livemap.RoomStatus", "countFor", "NORMAL", 7, 2)));
    }
}
