package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.util.ArrayList;
import java.util.List;

/**
 * One summary row and one verdict per case, for a sim class that runs several cases in one method: a failure is named
 * by its own case instead of by whichever case the class selected last, and it never costs the other cases their run.
 */
final class SimRows {

    /** The case begun over a shared list that has no row yet: a throw that ends the class's body is its failure. */
    private static String open;
    private static int openFrom;

    private SimRows() {
    }

    /** The case's clock starts here, so its row carries its own seconds and not the time since its class began. */
    static void begin(String name) {
        Report.caseStarted(name);
    }

    /** {@link #begin(String)} for a case that adds to a list it shares; returns where its own failures start. */
    static int begin(String name, List<String> shared) {
        begin(name);
        open = name;
        openFrom = shared.size();
        return openFrom;
    }

    /** PASS with no failures, else FAIL listing them. */
    static void row(String name, List<String> failures) {
        row(name, failures.isEmpty(), failures.isEmpty() ? "PASS"
                : failures.size() + " problem(s): " + String.join("; ", failures));
    }

    static void row(String name, boolean pass, String detail) {
        if (name.equals(open)) {
            open = null;
        }
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            SuiteVerdict.failCase(name, new AssertionError(detail));
        }
    }

    /** The row of a case begun over a shared list: the failures it added from {@code from} on leave the list with it. */
    static void inner(String name, List<String> shared, int from) {
        List<String> own = shared.subList(Math.min(from, shared.size()), shared.size());
        row(name, new ArrayList<>(own));
        own.clear();
    }

    /** A throw that ended the body: the failure of the case begun over a shared list with no row yet, else the list's. */
    static void threw(List<String> shared, Throwable t) {
        shared.add("scenario threw: " + t);
        if (open != null) {
            inner(open, shared, openFrom);
        }
    }
}
