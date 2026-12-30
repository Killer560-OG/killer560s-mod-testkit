package dev.testkit.gametest.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import dev.testkit.harness.Acted;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The preflight and the "did it record anything" check of a case family, from {@code test-needs.json}: a run that lacks a
 * switch or a list, or that recorded nothing it was for, fails as PROVES NOTHING and never passes.
 */
public final class Needs {

    private Needs() {
    }

    /** Client thread. Fails naming every switch that is off and every list that is empty (field values, not gated getters). */
    public static void before(String family) {
        List<String> missing = new ArrayList<>();
        for (JsonElement e : checks(family)) {
            String why = Acted.missing(e.getAsString());
            if (why != null) {
                missing.add(why);
            }
        }
        if (!missing.isEmpty()) {
            throw new AssertionError("PROVES NOTHING (" + family + "): " + String.join("; ", missing));
        }
    }

    /**
     * Client thread, from a family's shared setup once its switches are set: fails the case at once, naming what is off.
     * {@code key} is the case name or slug the area's rows are matched against; a word of it like "off" lets it through.
     */
    public static void need(String area, String key) {
        String why = Acted.lacking(area, key);
        if (why != null) {
            throw new AssertionError(why);
        }
    }

    /** After: {@code count} of what the run was for. */
    public static String recorded(String what, long count) {
        return count > 0 ? null : "PROVES NOTHING: no " + what + " recorded";
    }

    private static Iterable<JsonElement> checks(String family) {
        try (Reader r = new InputStreamReader(Needs.class.getResourceAsStream("/test-needs.json"), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject().getAsJsonObject("families").getAsJsonObject(family)
                    .getAsJsonArray("before");
        } catch (java.io.IOException e) {
            throw new AssertionError("test-needs.json not read: " + e);
        }
    }
}
