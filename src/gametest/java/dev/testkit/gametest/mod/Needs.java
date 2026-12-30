package dev.testkit.gametest.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import dev.testkit.gametest.ModUnderTest;

import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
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
            String[] c = e.getAsString().split("[:#]");
            Object value = read(ModUnderTest.config("com.killer560.hub." + c[1]), c[2]);
            boolean ok = c[0].equals("list") ? !((Collection<?>) value).isEmpty() : Boolean.TRUE.equals(value);
            if (!ok) {
                missing.add(c[1] + "." + c[2] + (c[0].equals("list") ? " is empty" : " is off"));
            }
        }
        if (!missing.isEmpty()) {
            throw new AssertionError("PROVES NOTHING (" + family + "): " + String.join("; ", missing));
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

    private static Object read(Object config, String name) {
        for (Class<?> c = config.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(config);
            } catch (NoSuchFieldException e) {
                // a superclass may hold it
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("test-needs.json names no field " + config.getClass().getName() + "#" + name);
    }
}
