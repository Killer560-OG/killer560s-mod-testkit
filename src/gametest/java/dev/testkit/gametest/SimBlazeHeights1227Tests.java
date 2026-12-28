package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 1227-sim-blazeheights-lower / -higher (mod sim-blaze-heights-1227): the sim's ten blaze labels stand where Hypixel's do, in
 * capture y 29, 33 .. 65 (Lower) and 79, 83 .. 115 (Higher), two blocks out from the middle, a quarter turn further each step.
 */
public final class SimBlazeHeights1227Tests implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext ctx) {
        check(ctx, "1227-sim-blazeheights-lower", "Lower Blaze", 29);
        check(ctx, "1227-sim-blazeheights-higher", "Higher Blaze", 79);
    }

    private static void check(ClientGameTestContext ctx, String name, String room, int first) {
        if (Scenario.skip(name)) {
            return;
        }
        SimBeamsExit1129Tests.onFloor(ctx, name, () -> SimBeamsExit1129Tests.floorCode(false, false, room), failures -> {
            List<Vec3> labels = List.of();
            for (int t = 0; t < 200 && labels.size() < 10; t++) {
                ctx.waitTicks(1);
                labels = ctx.computeOnClient(mc -> {
                    List<Vec3> found = new ArrayList<>();
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof ArmorStand && e.getName().getString().contains("Blaze")) {
                            int y = (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAltitude", "toCaptured",
                                    new Class<?>[]{int.class}, new Object[]{e.blockPosition().getY()});
                            found.add(new Vec3(e.blockPosition().getX(), y, e.blockPosition().getZ()));
                        }
                    }
                    found.sort(Comparator.comparingDouble(v -> v.y));
                    return found;
                });
            }
            System.out.println("[" + name + "] RESULT labels " + labels);
            if (labels.size() != 10) {
                failures.add("expected 10 blaze labels, saw " + labels.size());
                return;
            }
            double cx = (labels.stream().mapToDouble(v -> v.x).max().getAsDouble() + labels.stream().mapToDouble(v -> v.x).min().getAsDouble()) / 2;
            double cz = (labels.stream().mapToDouble(v -> v.z).max().getAsDouble() + labels.stream().mapToDouble(v -> v.z).min().getAsDouble()) / 2;
            for (int i = 0; i < 10; i++) {
                Vec3 v = labels.get(i);
                if (v.y != first + 4 * i) {
                    failures.add("label " + i + " stands at capture y " + v.y + ", not " + (first + 4 * i));
                }
                double dx = v.x - cx, dz = v.z - cz;
                if (Math.abs(dx) + Math.abs(dz) != 2 || dx != 0 && dz != 0) {
                    failures.add("label " + i + " is " + dx + "," + dz + " from the middle, not two out along one axis");
                } else if (i < 9) {
                    Vec3 next = labels.get(i + 1);
                    // Hypixel's turn: north, west, south, east.
                    if (next.x - cx != dz || next.z - cz != -dx) {
                        failures.add("label " + (i + 1) + " is not a quarter turn on from label " + i);
                    }
                }
            }
            if (failures.isEmpty()) {
                System.out.println("[" + name + "] PASS");
            }
        }, () -> { });
    }
}
