package dev.testkit.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What failed in this run, so one failure does not end the whole suite.
 *
 * <p>Fabric's own test loop rethrows the first failure, which takes the client down with it: every test class
 * registered after the failing one never runs, and finding out what else is broken means relaunching the client
 * and the anticheat server once per failure. {@code MixinClientGameTestRunner} catches each test's failure,
 * records it here, puts the client back on the title screen and carries on. The run still fails at the end,
 * listing every failure at once.
 *
 * <p>The failed scenario names are written to {@link #failedFile()}, and {@code -Pfailed} reads them back as the
 * scenario filter, so the next run is only what failed.
 *
 * <p>It also catches a scenario that <b>started and never finished</b> — got past its filter, never threw, and
 * never reached its verdict. That is the worst failure a suite like this can have: a scenario that did nothing,
 * reported as a green build. Every name {@code Scenario.run} starts must either finish or fail.
 */
public final class SuiteVerdict {

    private static final List<String> failures = new ArrayList<>();
    private static final Set<String> failedNames = new LinkedHashSet<>();
    private static final Set<String> expected = new LinkedHashSet<>();
    private static final Set<String> finished = new LinkedHashSet<>();
    /** Every name that got past its filter, so one that wrote no row of its own still shows in the report. */
    private static final Set<String> startedNames = new LinkedHashSet<>();

    /** The scenario that last got past the filter, so a failure is filed under its name, not its class. */
    private static volatile String current;

    private SuiteVerdict() {
    }

    /** For another run in the same client (see {@link ClientChain}). */
    static void reset() {
        failures.clear();
        failedNames.clear();
        expected.clear();
        finished.clear();
        startedNames.clear();
        current = null;
    }

    /** Where the failed names go. Set by Gradle to a file in {@code build/}; relative to the run dir otherwise. */
    public static Path failedFile() {
        return Path.of(System.getProperty("testkit.failedFile", "gametest-failed.txt"));
    }

    /** A scenario got past the filter. Failures from here on are filed under its name. */
    public static void started(String name) {
        current = name;
        if (startedNames.add(name)) {
            Report.caseStarted(name);
        }
    }

    /** A scenario is about to run a body, and must reach {@link #finished} or fail. */
    public static void expect(String name) {
        current = name;
        expected.add(name);
    }

    /** A scenario reached its verdict. */
    public static void finished(String name) {
        finished.add(name);
    }

    /** Called before each test class, so a failure is never pinned on the previous class's scenario. */
    public static void beginTest() {
        ScenarioList.nextUnit();
        // The previous class is done: close a row-less scenario now, so its RAN row carries its own duration.
        if (current != null) {
            ranRow(current);
        }
        // Every name the class selected, not only the last: a class that selects thirteen cases up front (96-ar)
        // otherwise gave all of them the time until the END OF THE RUN, which run-sharded.ps1 balanced on (499 s
        // reported for a class that took 226 s).
        for (String name : startedNames) {
            ranRow(name);
        }
        current = null;
    }

    private static void ranRow(String name) {
        if (startedNames.contains(name) && !failedNames.contains(name) && !Report.recorded(name)) {
            Report.caseFinished(name, "RAN", "", "finished without throwing; this scenario writes no verdict "
                    + "row of its own - its PASS/SKIPPED line is in the log", List.of(), List.of());
        }
    }

    /**
     * Record a test's failure. {@code test} is the test class, used when no scenario name ran. A class that selects
     * several cases up front and throws once at the end names them in its message ({@code "a: ... | b: ..."}): each
     * named case takes its own part, not the last one selected.
     */
    public static void fail(String test, Throwable failure) {
        String message = String.valueOf(failure.getMessage());
        Map<String, String> byCase = new LinkedHashMap<>();
        String unnamed = null;
        for (String part : message.split(" \\| |\n(?=\\[)")) {
            String named = namedIn(part);
            if (named != null) {
                byCase.merge(named, part.lines().findFirst().orElse(part), (first, more) -> first);
            } else if (unnamed == null) {
                unnamed = part.lines().findFirst().orElse(failure.toString());
            }
        }
        // A part that names no case stays with the last one selected, so no failure ends as a RAN row.
        if (unnamed != null) {
            byCase.putIfAbsent(current != null ? current : test, unnamed);
        }
        failure.printStackTrace(System.out);
        byCase.forEach((name, why) -> {
            failedNames.add(name);
            failures.add(name + " (" + test + "): " + failure.getClass().getSimpleName() + ": " + why);
            System.out.println("[suite] FAILED " + name + " — " + why + " — carrying on with the rest");
            if (!Report.recorded(name)) {
                Report.caseFinished(name, "FAIL", "", failure.getClass().getSimpleName() + ": " + why, List.of(),
                        List.of());
            }
        });
    }

    /** The started case {@code part} opens with, as "name: ", "[name] ", "name floor 2: " or the bare name. */
    private static String namedIn(String part) {
        String text = part.startsWith("[") ? part.substring(1) : part;
        for (String name : startedNames) {
            if (text.startsWith(name)
                    && (text.length() == name.length() || ":] ".indexOf(text.charAt(name.length())) >= 0)) {
                return name;
            }
        }
        return null;
    }

    /**
     * Record one Session case's failure under its own name without ending the test class it runs in: the session
     * carries on with its next case. The case must have been {@link #expect}ed.
     */
    public static void failCase(String name, Throwable failure) {
        failedNames.add(name);
        String why = String.valueOf(failure.getMessage()).lines().findFirst().orElse(failure.toString());
        failures.add(name + ": " + failure.getClass().getSimpleName() + ": " + why);
        System.out.println("[suite] FAILED " + name + " — " + why + " — the session carries on");
        failure.printStackTrace(System.out);
    }

    public static boolean anyFailed() {
        return !failures.isEmpty();
    }

    /** Fail every scenario that started and never finished, write (or clear) the failed-names file, summarize. */
    public static String finish() {
        if (ScenarioList.active()) {
            ScenarioList.write();
        }
        for (String name : expected) {
            if (!finished.contains(name) && !failedNames.contains(name)) {
                failedNames.add(name);
                failures.add(name + ": started and never finished — it threw nothing and reached no verdict, "
                        + "so it tested nothing");
                System.out.println("[suite] FAILED " + name + " — started and never finished");
                if (!Report.recorded(name)) {
                    Report.caseFinished(name, "FAIL", "", "started and never finished", List.of(), List.of());
                }
            }
        }
        // Scenarios that only call Scenario.skip (most sim scenarios) never wrote a row, so the summary said
        // "1 passed" for a run where nineteen finished. They get a RAN row: it finished without throwing, which is
        // all the harness knows - the verdict is the scenario's own PASS line in the log.
        for (String name : startedNames) {
            ranRow(name);
        }
        Path file = failedFile();
        try {
            if (failedNames.isEmpty()) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, String.join(",", failedNames), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            System.out.println("[suite] could not write " + file.toAbsolutePath() + ": " + e);
        }
        String summary;
        if (failures.isEmpty()) {
            summary = "[suite] " + finished.size() + " scenario(s) reached a verdict, none failed";
        } else {
            StringBuilder out = new StringBuilder("[suite] " + failures.size()
                    + " failure(s); re-run only these with -Pfailed:");
            for (String line : failures) {
                out.append("\n  ").append(line);
            }
            summary = out.toString();
        }
        // summary.md / summary.json / coverage.md (build/testkit-report).
        Report.finish(summary);
        return summary;
    }
}
