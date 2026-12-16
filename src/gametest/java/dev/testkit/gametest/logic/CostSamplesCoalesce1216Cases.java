package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1216-logic-costsamples-coalesce (costsamples-coalesce-1213): CostSamples.add queued one whole-file shared-store save per
 * sample, so 300 samples outlasted reloadForTest's 5 s drain under load. With the shared writer held, 200 samples are
 * added and a probe is queued after each; every probe reads the store file's count for the key. One coalesced save means
 * every probe sees all 200 (one file state); one save per sample means the probes see 1, 2, ... 200 (fails on origin).
 */
final class CostSamplesCoalesce1216Cases {
    private static final int N = 200;

    private CostSamplesCoalesce1216Cases() {
    }

    static void coalesce(LogicCase c) throws Exception {
        Class<?> kindCls = Mod.cls("shared.RecordCatalog$Kind");
        Object kind = Mod.field("shared.RecordCatalog", "ROOM_COSTS");
        Object store = Mod.cls("autoclear.CostSamples").getConstructor(kindCls, int.class, int.class).newInstance(kind, 5, 50);
        Method add = store.getClass().getMethod("add", String.class, double.class);
        Method submit = Mod.cls("shared.SharedWriter").getMethod("submit", Runnable.class);
        Method file = Mod.cls("shared.SharedRecords").getMethod("file", kindCls);
        Method load = Mod.cls("shared.SharedRecords").getMethod("load", file.getReturnType());
        String key = "ZzCoalesce" + System.nanoTime();

        store.getClass().getMethod("median", String.class).invoke(store, key);
        Mod.staticCall("shared.SharedWriter", "drain", 30000L);

        CountDownLatch hold = new CountDownLatch(1);
        submit.invoke(null, (Runnable) () -> {
            try {
                hold.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        Set<Integer> seen = java.util.Collections.synchronizedSet(new HashSet<>());
        Runnable probe = () -> {
            try {
                JsonObject disk = (JsonObject) load.invoke(null, file.invoke(null, kind));
                JsonObject o = disk == null || !disk.has(key) ? null : disk.getAsJsonObject(key);
                seen.add(o == null ? 0 : o.get("n").getAsInt());
            } catch (Exception e) {
                seen.add(-1);
            }
        };
        for (int i = 0; i < N; i++) {
            add.invoke(store, key, 1.0 + i);
            submit.invoke(null, probe);
        }
        hold.countDown();
        Mod.staticCall("shared.SharedWriter", "drain", 60000L);

        c.check("the probes ran", !seen.isEmpty(), "none ran");
        c.check("every probe saw all " + N + " samples (one coalesced save)", seen.size() == 1 && seen.contains(N),
                "file counts seen: " + (seen.size() > 6 ? seen.size() + " distinct values" : seen.toString()));
        double[] m = (double[]) store.getClass().getMethod("median", String.class).invoke(store, key);
        c.check("the store kept its last samples", m != null && m[1] == 5, m == null ? "none" : "held " + m[1]);
    }

    /**
     * 1216-logic-kpdecimal (mod-kpdecimal, 26.3): a keyboard whose numpad '.' reports SDL KP_DECIMAL records the bind as
     * keypad '.' (330), but the poll asked only SDL KP_PERIOD, so the bind never fired. The stored key must also be held
     * by the scancode it was recorded from. On 26.2 (GLFW keys) there is nothing to map.
     */
    static void kpDecimal(LogicCase c) throws Exception {
        if (!Mod.has("compat.McInput") || !java.util.Arrays.stream(Mod.cls("compat.McInput").getMethods()).anyMatch(x -> x.getName().equals("toNativeKey"))) {
            c.skip("kp decimal", "no SDL key mapping in this build");
            return;
        }
        int kp = 330;
        int primary = ((Number) Mod.staticCall("compat.McInput", "toNativeKey", kp)).intValue();
        int recordedFrom = -1;
        for (int sdl = 0; sdl < 512; sdl++) {
            if (sdl != primary && ((Number) Mod.staticCall("compat.McInput", "toStoredKey", sdl)).intValue() == kp) {
                recordedFrom = sdl;
            }
        }
        if (recordedFrom < 0) {
            c.skip("kp decimal", "only one scancode records as keypad '.'");
            return;
        }
        int alt;
        try {
            alt = ((Number) Mod.staticCall("compat.McInput", "altNativeKey", kp)).intValue();
        } catch (Throwable t) {
            alt = -1;
        }
        c.check("keypad '.' recorded from scancode " + recordedFrom + " is also polled on it", alt == recordedFrom,
                "polled on " + primary + " and " + alt);
    }
}
