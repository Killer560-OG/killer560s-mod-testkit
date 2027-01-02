package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.TestServer;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;
import dev.testkit.harness.Coverage;
import dev.testkit.harness.Report;
import dev.testkit.harness.ModGate;
import dev.testkit.harness.ScenarioList;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Shared-server mode: ONE server start (~70 s) for many cases, instead of one per scenario.
 *
 * <pre>{@code
 * public class HxSuite implements FabricClientGameTest {
 *     public void runTest(ClientGameTestContext ctx) {
 *         Session.run(ctx, "100-hx-session",
 *             (server, s) -> TestMap.on(server).platform(0, 150, 0, 8).catchFloor(140).survival()
 *                                   .spawn(0.5, 0.5, 0f).build(),
 *             s -> {
 *                 s.test("101-hx-floor-from-sidebar", c -> {
 *                     c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
 *                     c.waitUntil("DungeonState.getFloor()==F7",
 *                             mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
 *                 });
 *                 s.test("102-hx-...", c -> { ... });
 *             });
 *     }
 * }
 * }</pre>
 *
 * <h2>What a session does</h2>
 * Starts the server, labels the connection {@code mc.hypixel.net} (so the mod's server-address gates open; change
 * with {@link #run(ClientGameTestContext, String, String, Setup, Body)}), connects, arms the anticheat, sweeps,
 * connects the {@link Hx} bridge, applies {@link Quiet} (unless {@code -PnoQuiet}), runs {@code setup} (the map),
 * runs the body's cases, then - unless {@link #skipDetectorProof()} was called or {@code -Pnogrim} - runs the
 * anticheat positive control once, so every "clean" verdict in the session is backed by a detector that was shown to
 * work. Teardown (bridge, disconnect, server stop) is in a {@code finally}.
 *
 * <h2>What a case does</h2>
 * Each {@link #test} is its own verdict: a row in {@code build/testkit-report/summary.md}, a {@code cases/<name>.log}
 * with that case's server console and client log slice, a screenshot on failure, an entry in {@code -Pfailed}. A
 * failing case does NOT end the session; the next case runs (the client is re-connected first if the case got it
 * kicked). After the body the case is checked for:
 * <ul>
 *   <li>anticheat flags since the case started - a failure unless the case is {@link #testExpectingFlags};</li>
 *   <li>{@link Mod#assertHealthy}: no FeatureGuard disable, no ChatObserver failure, no killer560smod ERROR line.</li>
 * </ul>
 * A case must still prove its own premise (AGENTS.md section 2): assert the mod ACTED, not just that nothing broke.
 *
 * <h2>Selection</h2>
 * {@code -Pscenario=part,...}: the session runs if a part is contained in its name, contains its name, or equals its
 * tag ({@code -hx-} for {@code 100-hx-session}). A part that selects the session as a whole (contained in its name, or
 * the tag) runs every case; otherwise only cases whose names contain a part run. A part {@code !x} selects nothing and
 * leaves out every case whose name contains {@code x}, whatever else selects it (a ship lane splits one session over clients).
 *
 * <p>Frozen after WP1.
 */
public final class Session {

    /** The map and anything else to do once, after connecting and before the first case. */
    @FunctionalInterface
    public interface Setup {
        void build(TestServer server, Session session) throws Exception;
    }

    /** The cases: calls to {@link Session#test}. */
    @FunctionalInterface
    public interface Body {
        void run(Session session) throws Exception;
    }

    /** One case. */
    @FunctionalInterface
    public interface Case {
        void run(Session session) throws Exception;
    }

    public static final String DEFAULT_LABEL = "mc.hypixel.net";

    private final ClientGameTestContext ctx;
    private final String name;
    private final String tag;
    private final boolean wholeSession;
    private TestServer server;
    private Scenario scenario;
    private Hx hx;
    private boolean proveDetector = true;
    /** List mode: runCase records names and runs nothing. */
    private boolean listing;
    /** The required mod is not loaded: runCase records a SKIP row and runs nothing. */
    private boolean gated;
    private int listed;
    private String currentCase;
    private long caseEventHead;
    private int passed;
    private int failed;
    private final List<String> failedCases = new ArrayList<>();

    private Session(ClientGameTestContext ctx, String name, boolean wholeSession) {
        this.ctx = ctx;
        this.name = name;
        this.tag = tagOf(name);
        this.wholeSession = wholeSession;
    }

    public static void run(ClientGameTestContext ctx, String name, Setup setup, Body body) {
        run(ctx, name, DEFAULT_LABEL, setup, body);
    }

    /** @param label the address the client believes it joined ({@code null} for plain localhost) */
    public static void run(ClientGameTestContext ctx, String name, String label, Setup setup, Body body) {
        Boolean whole = selection(name);
        if (whole == null) {
            if (ScenarioList.active()) {
                ScenarioList.record(name, "no", "session");
            }
            return;
        }
        if (ScenarioList.active()) {
            list(ctx, name, whole, body);
            return;
        }
        if (ModGate.missing() != null) {
            // A @RequiresMod class whose mod is not loaded: the session and every case it would run become SKIP rows.
            // The body only registers cases here (runCase records the skip); one that needs a live world stops early.
            ModGate.skip(name);
            Session gated = new Session(ctx, name, whole);
            gated.gated = true;
            try {
                body.run(gated);
            } catch (Throwable t) {
                System.out.println("[" + name + "] gated body stopped after registering its cases: " + t);
            }
            return;
        }
        SuiteVerdict.expect(name);
        Report.caseStarted(name);
        Coverage.currentCase(name);
        LogTap.install();
        long logMark = LogTap.mark();
        Session session = new Session(ctx, name, whole);
        try {
            try (TestServer server = TestServer.start()) {
                session.server = server;
                if (label != null) {
                    Scenario.labelServerAs(label);
                }
                session.scenario = Scenario.attach(ctx, name, server);
                session.hx = Hx.connect();
                if (Quiet.enabled() && ModUnderTest.loaded("killer560smod")) {
                    List<String> quiet = ctx.computeOnClient(mc -> Quiet.apply());
                    System.out.println("[" + name + "] QUIET profile: " + quiet.size() + " switch(es) off");
                }
                leaveDungeon(ctx);
                setup.build(server, session);
                ctx.waitTicks(40);
                Scenario.settle(ctx);
                body.run(session);
                leaveDungeon(ctx);
                if (session.passed + session.failed == 0) {
                    server.mark(); // with cases, each one's end re-marks (below): a flag after the last case reaches the control's check
                }
                if (session.proveDetector) {
                    session.scenario.assertDetectorWorks();
                }
                SuiteVerdict.finished(name);
                String detail = session.passed + " case(s) passed, " + session.failed + " failed"
                        + (session.failedCases.isEmpty() ? "" : ": " + session.failedCases);
                Report.caseFinished(name, "PASS", session.proveDetector && !Scenario.anticheatMuted()
                                ? "positive control OK" : "detector not proven", detail,
                        server.tail(200).lines().toList(), LogTap.since(logMark));
            }
        } catch (Exception e) {
            reportSessionFailure(session, e, logMark);
            throw new AssertionError("[" + name + "] session failed outside any case: " + e, e);
        } catch (Error e) {
            reportSessionFailure(session, e, logMark);
            throw e;
        } finally {
            if (session.hx != null) {
                session.hx.close();
            }
            if (session.scenario != null) {
                session.scenario.leave();
            }
            Coverage.currentCase("");
        }
    }

    /** The mod's forced dungeon flags outlive a world change: one left on keeps every later case in the dungeon. */
    private static void leaveDungeon(ClientGameTestContext ctx) {
        if (!ModUnderTest.loaded("killer560smod")) {
            return;
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.auraTurns();
            Mod.staticCall("secrets.DungeonState", "simBossEnds");
            Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
            if ((Boolean) Mod.staticCall("secrets.DungeonState", "isSimOverrideActive")) {
                Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
            }
        });
    }

    /**
     * List mode (-PlistScenarios): no server, no client join. The body only REGISTERS cases, so running it with
     * {@link #runCase} recording names instead of running them yields the session's case list. A body that does
     * more than register (it needs the world) throws, and the cases registered before that still count.
     */
    private static void list(ClientGameTestContext ctx, String name, boolean whole, Body body) {
        ScenarioList.record(name, whole ? "all" : "part", "session");
        Session session = new Session(ctx, name, whole);
        session.listing = true;
        try {
            body.run(session);
        } catch (Throwable t) {
            System.out.println("[list] " + name + ": body stopped after " + session.listed
                    + " case(s) (needs a live world): " + t);
        }
    }

    private static void reportSessionFailure(Session session, Throwable t, long logMark) {
        List<String> serverLines = session.server == null ? List.of() : session.server.tail(300).lines().toList();
        Report.caseFinished(session.name, "FAIL", "", t.getClass().getSimpleName() + ": " + t.getMessage(),
                serverLines, LogTap.since(logMark));
    }

    /** Run a case that must leave the anticheat silent. */
    public void test(String caseName, Case body) {
        runCase(caseName, body, false);
    }

    /** Run a case expected to flag: flags are counted into the report instead of failing it. */
    public void testExpectingFlags(String caseName, Case body) {
        runCase(caseName, body, true);
    }

    /**
     * A case whose feature is shelved in the mod (not in the jar): when selected it is a SKIP row giving {@code why},
     * and {@code body} never runs. The body is kept so the case can be restored by changing the call back to test.
     */
    public void shelved(String caseName, String why, Case body) {
        if (listing) {
            ScenarioList.record(caseName, caseSelected(caseName) ? "all" : "no", "case", name);
            listed++;
            return;
        }
        if (gated) {
            if (caseSelected(caseName)) {
                ModGate.skip(caseName);
            }
            return;
        }
        if (!caseSelected(caseName)) {
            return;
        }
        SuiteVerdict.started(caseName);
        SuiteVerdict.finished(caseName);
        System.out.println("[" + caseName + "] SKIPPED - " + why);
        Report.caseFinished(caseName, "SKIP", "", why, java.util.List.of(), java.util.List.of());
    }

    /** Do not run the anticheat positive control at the end (only for a session that never quotes a clean verdict). */
    public void skipDetectorProof() {
        proveDetector = false;
    }

    /** KM_HX_LAG_MS / -Dtestkit.hxLagMs (flaghunt-1110): every case of the session runs with this much latency both ways. */
    public static final int LAG_MS = Integer.getInteger("testkit.hxLagMs",
            System.getenv("KM_HX_LAG_MS") == null ? 0 : Integer.parseInt(System.getenv("KM_HX_LAG_MS").trim()));

    private void runCase(String caseName, Case body, boolean expectFlags) {
        Mod.freezePulse();
        if (gated) {
            if (caseSelected(caseName)) {
                ModGate.skip(caseName);
            }
            return;
        }
        if (listing) {
            ScenarioList.record(caseName, caseSelected(caseName) ? "all" : "no", "case", name);
            listed++;
            return;
        }
        if (!caseSelected(caseName)) {
            return;
        }
        if (removed20) {
            Scenario.skipped(caseName, "Remove for 2.0: this jar has none of Mining, Foraging, Garden");
            return;
        }
        if (Scenario.legitSkip(caseName)) {
            return;
        }
        currentCase = caseName;
        SuiteVerdict.expect(caseName);
        Report.caseStarted(caseName);
        Coverage.currentCase(caseName);
        long logMark = LogTap.mark();
        try {
            if (!scenario.connected()) {
                System.out.println("[" + caseName + "] client was not connected; joining again");
                scenario.reconnect();
            }
            boolean modLoaded = ModUnderTest.loaded("killer560smod");
            Mod.Mark health = modLoaded ? Mod.mark() : null;
            server.mark();
            caseEventHead = hx.head();
            if (LAG_MS > 0) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(LAG_MS));
                ctx.waitTicks(20);
            }
            Scenario.acceptedFlag = null; // a case sets its own owner exception inside its body
            legitSkipWhy = null;
            body.run(this);
            if (legitSkipWhy != null) {
                System.out.println("[" + caseName + "] SKIPPED - " + legitSkipWhy);
                SuiteVerdict.finished(caseName);
                Report.caseFinished(caseName, "SKIP", "", legitSkipWhy, List.of(), List.of());
                return;
            }
            ctx.waitTicks(10);
            String verdict;
            List<String> flags = scenario.flags();
            if (Scenario.anticheatMuted()) {
                verdict = "no anticheat (-Pnogrim)";
            } else if (expectFlags) {
                verdict = "flags expected: " + flags.size() + " line(s)";
            } else if (!flags.isEmpty()) {
                throw new AssertionError("[" + caseName + "] anticheat flagged " + flags.size() + " time(s):\n    "
                        + String.join("\n    ", flags));
            } else {
                verdict = "clean";
            }
            if (health != null) {
                Mod.assertHealthy(health);
            }
            SuiteVerdict.finished(caseName);
            passed++;
            Report.caseFinished(caseName, expectFlags ? "FLAGGED" : "PASS", verdict, "", server.since(),
                    LogTap.since(logMark));
            System.out.println("[" + caseName + "] PASS (" + verdict + ")");
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError fatal) {
                throw fatal;
            }
            failed++;
            failedCases.add(caseName);
            try {
                Path shot = ctx.takeScreenshot(Report.fileName(caseName));
                Report.screenshot(caseName, shot);
            } catch (Throwable shotFailed) {
                System.out.println("[" + caseName + "] no screenshot: " + shotFailed);
            }
            SuiteVerdict.failCase(caseName, t);
            // A kept run log holds only the client's output: say here what the server did to him while the case ran.
            server.since().stream().filter(l -> SERVER_SAID.matcher(l).find()).limit(12)
                    .forEach(l -> System.out.println("[" + caseName + "] server: " + l));
            Report.caseFinished(caseName, "FAIL", "", t.getClass().getSimpleName() + ": " + t.getMessage(),
                    server.since(), LogTap.since(logMark));
        } finally {
            if (LAG_MS > 0) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
            }
            currentCase = null;
            LogTap.EXPECTED_ERRORS.clear();
            server.mark(); // sessionend-simflag-1123: nothing a case already judged is judged again; later flags are the session's
            Coverage.currentCase(name);
        }
    }

    /** Server lines that say why he was moved, held up or dropped. */
    private static final java.util.regex.Pattern SERVER_SAID = java.util.regex.Pattern.compile(
            "moved too quickly|moved wrongly|Can't keep up|lost connection|Disconnecting|Grim \\S{1,3} \\S+ failed|Exception");

    // ---- selection -------------------------------------------------------------------------------------------

    /** null = skip the session; TRUE = every case; FALSE = only cases a filter part names. */
    private static Boolean selection(String name) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank()) {
            SuiteVerdict.started(name);
            return Boolean.TRUE;
        }
        String tag = tagOf(name);
        boolean any = false;
        boolean whole = false;
        for (String raw : filter.split(",")) {
            String part = raw.trim();
            if (part.isEmpty() || part.startsWith("!")) {
                continue;
            }
            if (name.contains(part) || (tag != null && part.equals(tag))) {
                whole = true;
                any = true;
            } else if (part.contains(name)) {
                any = true;
            }
        }
        if (!any) {
            return null;
        }
        SuiteVerdict.started(name);
        return whole;
    }

    private boolean caseSelected(String caseName) {
        if (Scenario.excluded(caseName)) {
            return false;
        }
        if (wholeSession) {
            return true;
        }
        for (String raw : System.getProperty("testkit.scenario", "").split(",")) {
            String part = raw.trim();
            if (!part.isEmpty() && caseName.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** "100-hx-session" -> "-hx-"; null when the name has no second segment. */
    static String tagOf(String name) {
        String[] parts = name.split("-");
        return parts.length >= 3 ? "-" + parts[1] + "-" : null;
    }

    // ---- what a case uses -------------------------------------------------------------------------------------

    public ClientGameTestContext ctx() {
        return ctx;
    }

    public Hx hx() {
        return hx;
    }

    public TestServer server() {
        return server;
    }

    /** The underlying scenario: flags(), assertDetectorWorks(), playerPosition(), attackFor()... */
    public Scenario scenario() {
        return scenario;
    }

    public String name() {
        return currentCase != null ? currentCase : name;
    }

    private boolean removed20;

    /** Registers a Remove-for-2.0 feature's cases: on a jar that carries none of them each selected case is a SKIP row, not an absent one. */
    public void register20(java.util.function.Consumer<Session> register) {
        removed20 = Mod.removedFor20();
        try {
            register.accept(this);
        } finally {
            removed20 = false;
        }
    }

    private String legitSkipWhy;

    /** A cheat-only case on a legit jar: noted, and the case is reported as a SKIP row (never a PASS) when its body returns. */
    public void skipLegit(String why) {
        note(why);
        if (!Mod.isCheat()) {
            legitSkipWhy = why;
        }
    }

    /** The case cannot run on this jar (a removed feature): noted, and reported as a SKIP row when its body returns. */
    public void skipCase(String why) {
        note(why);
        legitSkipWhy = why;
    }

    /** A line in the case's log and report notes. */
    public void note(String text) {
        Report.note(name(), text);
    }

    /** Hx events of the given types since the current case started. */
    public List<JsonObject> events(String... types) {
        return hx.events(caseEventHead, types);
    }

    /** Commands the client sent since the current case started (without the slash). */
    public List<String> commands() {
        return hx.commands(caseEventHead);
    }

    /** Compute on the client thread. */
    public <T> T onClient(Function<Minecraft, T> fn) {
        return ctx.computeOnClient(fn::apply);
    }

    /** Wait until {@code condition} holds, at most {@code ticks}; fails naming {@code what}. */
    public void waitUntil(String what, Predicate<Minecraft> condition, int ticks) {
        try {
            ctx.waitFor(condition, ticks);
        } catch (AssertionError | RuntimeException e) {
            throw new AssertionError("[" + name() + "] timed out after " + ticks + " ticks waiting for: " + what, e);
        }
    }

    /** Assert with a message. */
    public void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("[" + name() + "] " + message);
        }
    }
}
