package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/**
 * 1202-sim-trap-credit (acalpha-1202): with the sim's trap-cleared option on, a second GO on the same floor paid the trap
 * room's secrets again (Old Trap 8 of 4), so every floor of 1020-sim-300 scored 4 secrets nobody found. Two starts on one
 * floor must leave the room at its own secret count.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapCredit1202Tests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-trap-credit";
    private static final String TRAP = "Old Trap";
    private static final String LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SCORE = "com.killer560.hub.roomsim.SimScore";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        int[] ran = {0};
        try {
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, TRAP, 0, (c, f, t, r, tag, north) -> {
                int[] got = c.computeOnClient(mc -> twoStarts(mc));
                ran[0]++;
                System.out.println("[" + NAME + "] after start 1: " + got[0] + ", after start 2: " + got[1]
                        + ", the room has " + got[2]);
                if (got[2] <= 0 || got[0] != got[2] || got[1] != got[2]) {
                    f.add("counted " + got[0] + " then " + got[1] + " of " + got[2]);
                }
            });
            if (ran[0] == 0) {
                failures.add("the floor never ran, the case proved nothing");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** {counted after one start, after two, the room's own secrets}. */
    private static int[] twoStarts(Minecraft mc) {
        Class<?>[] flag = {boolean.class};
        Class<?>[] room = {String.class};
        ModUnderTest.staticCall(LIVE, "setTrapCleared", flag, new Object[]{true});
        try {
            int[] out = new int[3];
            for (int i = 0; i < 2; i++) {
                ModUnderTest.staticCall(LIVE, "onRunStart", new Class<?>[]{Minecraft.class}, new Object[]{mc});
                out[i] = (Integer) ModUnderTest.staticCall(SCORE, "foundInRoom", room, new Object[]{TRAP});
            }
            Object entry = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName", room,
                    new Object[]{TRAP});
            out[2] = entry.getClass().getField("secrets").getInt(entry);
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("room database entry shape: " + e, e);
        } finally {
            ModUnderTest.staticCall(LIVE, "setTrapCleared", flag, new Object[]{false});
        }
    }
}
