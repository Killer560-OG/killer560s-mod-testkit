package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * 1231-logic-item-letgo: how long a wait goes on for an item past vanilla's pickup reach. On Hypixel nearly all of his 157 items
 * taken from 2 or 3 blocks away came within 8 ticks of the wait's start; an item there with no talisman, or no free slot, never comes.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ItemLetGo1231LogicTests implements FabricClientGameTest {

    private static final String NAME = "1231-logic-item-letgo";
    private static final String ROOM = "com.killer560.hub.util.PickupRoom";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> bad = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                for (int t : new int[]{0, 5, 8, 9, 12}) {
                    expect(bad, "room left, " + t + " ticks", may(10, t), true);
                }
                expect(bad, "room left, 13 ticks", may(10, 13), false);
                expect(bad, "room left, 200 ticks", may(1, 200), false);
                expect(bad, "full, 9 ticks", may(0, 9), true);
                expect(bad, "full, 10 ticks", may(0, 10), false);
                expect(bad, "2 blocks beside", in(2, 0, 0), true);
                expect(bad, "3 blocks beside", in(3, 0, 0), true);
                expect(bad, "3 and 3 across", in(3, 0, 3), true);
                expect(bad, "4 blocks beside", in(4, 0, 0), false);
                expect(bad, "1 below", in(1, -1, 1), true);
                expect(bad, "2 below (Archway)", in(1, -2, 1), false);
            } catch (Throwable t) {
                bad.add("threw " + t);
            }
        });
        if (!bad.isEmpty()) {
            throw new AssertionError(NAME + ": " + String.join("; ", bad));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static boolean may(int free, long waited) {
        return (Boolean) ModUnderTest.staticCall(ROOM, "magnetMayTake", new Class<?>[]{int.class, long.class}, new Object[]{free, waited});
    }

    /** An item on the block at this offset from the one he stands on. */
    private static boolean in(int x, int y, int z) {
        AABB body = new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);
        AABB item = new AABB(x - 0.125, y, z - 0.125, x + 0.125, y + 0.25, z + 0.125);
        return (Boolean) ModUnderTest.staticCall(ROOM, "inMagnet", new Class<?>[]{AABB.class, AABB.class}, new Object[]{body, item});
    }

    private static void expect(List<String> bad, String what, boolean got, boolean want) {
        if (got != want) {
            bad.add(what + ": " + got + ", not " + want);
        }
    }
}
