package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/** 1208-logic-icepath-clip: the Ice Path line drops the part the silverfish has passed, cut continuously along its segment. */
final class IcePathClip1208Cases {
    private static final String F = "puzzlesolvers.IcePathSolverFeature";

    private IcePathClip1208Cases() {
    }

    @SuppressWarnings("unchecked")
    private static List<Vec3> clip(List<Vec3> line, double x, double z) {
        return (List<Vec3>) Mod.staticCall(F, "clipAhead", line, x, z);
    }

    static void clip(LogicCase c) {
        List<Vec3> line = List.of(new Vec3(0.5, 70, 0.5), new Vec3(0.5, 70, 8.5), new Vec3(5.5, 70, 8.5), new Vec3(5.5, 70, 2.5));
        List<Vec3> start = clip(line, 0.5, 0.5);
        c.eq("fish at the start keeps the whole line", 4, start.size());
        List<Vec3> mid = clip(line, 0.5, 4.5);
        c.eq("fish mid first segment: cut point plus 3 stops", 4, mid.size());
        c.eq("cut z follows the fish", 4.5, mid.get(0).z);
        c.eq("cut keeps the line's height", 70.0, mid.get(0).y);
        c.eq("next stop untouched", 8.5, mid.get(1).z);
        List<Vec3> second = clip(line, 3.0, 8.5);
        c.eq("fish on the second segment: passed corner gone", 3, second.size());
        c.eq("second segment cut x", 3.0, second.get(0).x);
        List<Vec3> corner = clip(line, 0.5, 8.5);
        c.eq("fish exactly at a stop: no duplicate point", 3, corner.size());
        c.eq("fish off the path draws the whole line", 4, clip(line, 20, 20).size());
        c.eq("fish at the end leaves nothing to draw", 1, clip(line, 5.5, 2.5).size());
    }
}
