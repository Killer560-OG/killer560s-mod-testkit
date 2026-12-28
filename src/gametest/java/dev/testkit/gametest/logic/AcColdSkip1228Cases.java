package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A trip that fails while the floor graph is still warming is no proof of anything: not of its stand (every mob within 12
 * blocks of it was skipped the tick after), nor of a roam spot or a Fel. One that fails with the graph's word still counts.
 */
final class AcColdSkip1228Cases {
    private static final String AC = "autoclear.AutoClearFeature";
    private static final String GRAPHS = "livemap.autoclear.EtherwarpPathfinder";
    private static final BlockPos FROM = new BlockPos(-110, 68, -58);
    private static final BlockPos GOAL = new BlockPos(-149, 71, -89);
    private static final BlockPos NEAR = new BlockPos(-154, 66, -80);

    private AcColdSkip1228Cases() {
    }

    @SuppressWarnings("unchecked")
    static void coldTrip(LogicCase c) {
        Map<String, Object> was = new LinkedHashMap<>();
        for (String f : new String[]{"coldFails", "coldWaitUntil", "pathFailures", "travelStarted", "roamTrip", "keyTrip",
                "quizTrip", "keyRoomTrip", "roamSpotsTried", "tripFrom", "lastTripGoal", "noLandFrom", "noLandNear", "roomName",
                "doorTarget", "action", "noChainTrip", "noMobTicks"}) {
            was.put(f, Mod.field(AC, f));
        }
        Object graph = Mod.field(GRAPHS, "graph");
        Map<Integer, Integer> fel = (Map<Integer, Integer>) Mod.field(AC, "felTrips");
        Map<Integer, Integer> felWas = Map.copyOf(fel);
        try {
            Mod.setField(GRAPHS, "graph", null);   // no floor graph: not warm
            c.check("the graph reads as cold", !(Boolean) Mod.staticCall(GRAPHS, "fullWarm"), "warm");
            fel.put(7, 1);
            trip(0, false);
            c.check("the cold failure was not counted against the room", (Integer) Mod.field(AC, "coldFails") == 1
                    && (Integer) Mod.field(AC, "pathFailures") == 0, Mod.field(AC, "coldFails") + ", " + Mod.field(AC, "pathFailures"));
            c.check("a mob near the stand of a cold failure is still tried", !noLand(), "skipped");
            c.check("a cold failure costs a Fel no trip", !fel.containsKey(7), String.valueOf(fel));

            Mod.setField(AC, "roamSpotsTried", 1);
            trip(0, true);
            c.check("a cold failure costs no roam spot", (Integer) Mod.field(AC, "roamSpotsTried") == 0,
                    String.valueOf(Mod.field(AC, "roamSpotsTried")));

            trip((Integer) Mod.field(AC, "MAX_COLD_FAILS"), false);
            c.check("a failure that counts still marks its stand", noLand(), "not marked");
            c.check("and counts against the room", (Integer) Mod.field(AC, "pathFailures") == 1,
                    String.valueOf(Mod.field(AC, "pathFailures")));
        } finally {
            Mod.setField(GRAPHS, "graph", graph);
            was.forEach((f, v) -> Mod.setField(AC, f, v));
            fel.clear();
            fel.putAll(felWas);
        }
    }

    /** A trip that ended where it began, as step() reports it. */
    private static void trip(int coldFails, boolean roam) {
        for (String f : new String[]{"keyTrip", "quizTrip", "keyRoomTrip"}) {
            Mod.setField(AC, f, false);
        }
        Mod.setField(AC, "coldFails", coldFails);
        Mod.setField(AC, "pathFailures", 0);
        Mod.setField(AC, "roomName", null);
        Mod.setField(AC, "doorTarget", -1);
        Mod.setField(AC, "noLandFrom", null);
        Mod.setField(AC, "tripFrom", FROM);
        Mod.setField(AC, "lastTripGoal", GOAL);
        Mod.setField(AC, "roamTrip", roam);
        Mod.setField(AC, "travelStarted", true);
        Mod.staticCall(AC, "noteTripEnd", FROM);
        Mod.staticCall(AC, "tripEnded", null, true);
    }

    private static boolean noLand() {
        return (Boolean) Mod.staticCall(AC, "noLandAt", NEAR, FROM);
    }
}
