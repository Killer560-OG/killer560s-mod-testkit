package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1222-sim-trap-pearl-back (trappearl-1202-w22): a New Trap pearl that strikes a block on its way up leaves him on the
 * shaft floor it was thrown from, a block or two from the pearl node and 14 under the node it was to land on. In his runs
 * (five of thirty throws from 12-02 to 12-15) the route then stood there until he walked back himself.
 *
 * <p>Per rotation the first pearl is thrown too weak to rise ({@code PearlSpread.misses}), which lands him on that floor
 * the same way. The mod must say the pearl missed, walk back onto the pearl node, throw again from its point (within
 * {@link #BACK} of where the first throw was made, not from where the miss left him) and then play the whole of 1121's
 * New Trap body. On the origin jar the gap walk aims at the node 14 above and the route never leaves the floor.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlBack1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-trap-pearl-back";
    private static final double BACK = 0.35;
    private static final Pattern THROWN = Pattern.compile(
            "ENDER_PEARL with body look \\S+ / \\S+ from \\((-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+)\\)");
    /** The first pearl may go on the run, short of the node; the one after a miss goes from the node's own point. */
    private static final Pattern NODE = Pattern.compile("Node #3 USE_ITEM begins: .* node \\((-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+)\\)");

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
        // no random spread, as in 1121: with it the second throw's landing alone fails the body about 1 rotation in 9
        dev.testkit.harness.PearlSpread.set(true);
        int floors = 0;
        int back = 0;
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                dev.testkit.harness.PearlSpread.misses = 1;
                long mark = LogTap.mark();
                int before = failures.size();
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                floors++;
                String tag = "rot " + rot + ": ";
                if (dev.testkit.harness.PearlSpread.misses != 0) {
                    failures.add(tag + "the short throw was never made");
                }
                List<String> missed = SimTrapRoutes1121Tests.grep(mark, " to throw again (");
                if (missed.isEmpty()) {
                    failures.add(tag + "no \"missed ... to throw again\" line - the route never went back to its pearl node");
                }
                if (SimTrapRoutes1121Tests.grep(mark, "walk gap in a trap room: walking onto #3 ").isEmpty()) {
                    failures.add(tag + "no gap walk onto the pearl node #3");
                }
                List<double[]> throwsAt = new ArrayList<>();
                double[] point = null;
                for (String l : LogTap.since(mark)) {
                    Matcher n = NODE.matcher(l);
                    if (n.find()) {
                        point = new double[] {Double.parseDouble(n.group(1)), Double.parseDouble(n.group(3))};
                    }
                    Matcher m = THROWN.matcher(l);
                    if (m.find()) {
                        throwsAt.add(new double[] {Double.parseDouble(m.group(1)), Double.parseDouble(m.group(3))});
                    }
                }
                String spots = "";
                if (throwsAt.size() < 2 || point == null) {
                    failures.add(tag + throwsAt.size() + " pearl throw(s) on the wire log - it was never thrown again");
                } else {
                    double[] last = throwsAt.get(throwsAt.size() - 1);
                    double off = Math.hypot(last[0] - point[0], last[1] - point[1]);
                    spots = String.format(java.util.Locale.ROOT, "%d throws, the last %.2f from the node's point",
                            throwsAt.size(), off);
                    if (off > BACK) {
                        failures.add(tag + "the pearl was thrown again " + String.format(java.util.Locale.ROOT, "%.2f", off)
                                + " from the pearl node's point - he was not walked back onto it first");
                    } else {
                        back++;
                    }
                }
                System.out.println("[" + NAME + "] " + tag + (failures.size() == before ? "route played" : "FAILED") + " | "
                        + spots + " | " + String.join(" | ", missed));
            }
            if (dev.testkit.harness.PearlSpread.removed < 8) {
                failures.add("the no-spread pearl hook acted on " + dev.testkit.harness.PearlSpread.removed + " of 8 throws");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.misses = 0;
            dev.testkit.harness.PearlSpread.set(false);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        System.out.println("[" + NAME + "] " + floors + " New Trap run(s) with a missed first pearl, walked back and thrown again in "
                + back);
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
