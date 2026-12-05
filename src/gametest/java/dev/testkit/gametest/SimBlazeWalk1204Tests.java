package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * blazewalk-1204 (killer560, 2026-12-02: "with higher lower, it should be able to walk around to reposition as well, if
 * that would be better than ether warping somewhere. Because maybe it only needs to walk a quarter of a block and then
 * it can fully see everything", and "it should never miss a blaze shot"). The room is solved in the sim on the cheat
 * build; Auto Blaze must have walked at least once instead of warping, every walk must end where the shot is seen
 * (never "stuck" or "off route"), and no volley may be called a miss on a blaze that was alive (no "still alive").
 */
public final class SimBlazeWalk1204Tests {

    private SimBlazeWalk1204Tests() {
    }

    static final class Walk extends SimPuzzleSpeedTests.BlazeTimed {
        int walks;
        int walkEnds;
        int walkBad;
        int stillAlive;

        @Override
        void line(int t, String l) {
            if (l.contains("[AutoPuzzles] Blaze: walking to ")) {
                walks++;
            }
            if (l.contains("[ShortWalk] Auto Blaze: walk to ") && l.contains(" ended - ")) {
                walkEnds++;
                if (l.contains("ended - stuck") || l.contains("ended - off route")) {
                    walkBad++;
                }
            }
            if (l.contains("and it is still alive - trying another spot")) {
                stillAlive++;
            }
            super.line(t, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            String base = super.verdict(ctx, solvedAt);
            if (base != null) {
                bad.add(base);
            }
            if (walks == 0) {
                bad.add("Auto Blaze never walked to reposition (0 'walking to' lines): the feature did not act");
            }
            if (walkEnds < walks) {
                bad.add(walks + " walk(s) started, only " + walkEnds + " ended");
            }
            if (walkBad > 0) {
                bad.add(walkBad + " walk(s) ended stuck or off route");
            }
            if (stillAlive > 0) {
                bad.add(stillAlive + " volley(s) called a miss on a blaze that was alive");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String s = super.summary() + " | walks " + walks + ", ended " + walkEnds + ", bad " + walkBad;
            SimPuzzleSpeedTests.say(name, s);
            return s;
        }
    }

    abstract static class WalkBase extends SimPuzzleSpeedTests.BlazeSpeedBase {
        WalkBase(String slug, String room) {
            super(slug, room);
        }

        @Override
        SolveExtra extra() {
            return new Walk();
        }
    }

    public static final class Higher extends WalkBase {
        public Higher() {
            super("blazewalk-higher-1204", "Higher Blaze");
        }

        @Override
        String scenarioName() {
            return "1204-sim-blazewalk-higher";
        }
    }

    public static final class Lower extends WalkBase {
        public Lower() {
            super("blazewalk-lower-1204", "Lower Blaze");
        }

        @Override
        String scenarioName() {
            return "1204-sim-blazewalk-lower";
        }
    }
}
