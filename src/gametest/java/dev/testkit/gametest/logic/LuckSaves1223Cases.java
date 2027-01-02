package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1223-logic-luck-kill-saves (mod luck-kill-saves-1223): in killer560's Auto Clear run of 12-23 at 11:31:55 AM two mobs died
 * in one tick and {@code LuckKills.onTick} held the client thread for 121 ms, almost none of it processor time. Every counted
 * kill looked up its record file on that thread (a disk read under the shared store's lock) and queued a rewrite of the whole
 * file. A kill must not wait for that lock, kills that come together are one save, and none of them may get lost, not even
 * when the account changes before the save.
 */
final class LuckSaves1223Cases {
    private static final String LS = "luck.LuckStore";
    private static final int KILLS = 200;

    private LuckSaves1223Cases() {
    }

    static void saves(LogicCase c) throws Exception {
        Object file = Mod.staticCall("shared.SharedRecords", "file", Mod.field("shared.RecordCatalog", "LUCK"));
        Path disk = (Path) Mod.call(file, "path");
        String mob = "mob:ZzLuckSaves" + System.nanoTime();
        Mod.staticCall(LS, "load");
        Mod.staticCall(LS, "attempt", mob, 100);
        Mod.staticCall(LS, "drain");
        byte[] before = Files.readAllBytes(disk);
        try {
            CountDownLatch held = new CountDownLatch(1);
            CountDownLatch free = new CountDownLatch(1);
            Thread other = new Thread(() -> {
                synchronized (Mod.cls("shared.SharedRecords")) { // what another record's file work holds
                    held.countDown();
                    await(free);
                }
            }, "testkit-luck-lock");
            Thread kill = new Thread(() -> Mod.staticCall(LS, "attempt", mob, 100), "testkit-luck-kill");
            other.start();
            held.await(10, TimeUnit.SECONDS);
            kill.start();
            kill.join(3000);
            c.check("a kill does not wait for the store's file work", !kill.isAlive(), "it still waited after 3 s");
            free.countDown();
            kill.join(10_000);
            other.join(10_000);
            settle(); // that kill's save may not have run yet: it would take the first kills below into a save of its own

            CountDownLatch writer = new CountDownLatch(1);
            submit(() -> await(writer));
            Set<Long> seen = Collections.synchronizedSet(new TreeSet<>());
            for (int i = 0; i < KILLS; i++) {
                Mod.staticCall(LS, "attempt", mob, 100);
                submit(() -> seen.add(count(file, mob)));
            }
            writer.countDown();
            settle();
            c.check(KILLS + " kills while the writer is busy are one save", seen.equals(Set.of(KILLS + 2L)), "counts in the file: "
                    + (seen.size() > 6 ? seen.size() + " different ones" : seen));

            CountDownLatch again = new CountDownLatch(1);
            submit(() -> await(again));
            Mod.staticCall(LS, "attempt", mob, 100);
            Mod.staticCall(LS, "load"); // what an account change calls
            again.countDown();
            settle();
            c.eq("the kill before an account change is saved", KILLS + 3L, count(file, mob));
            Mod.staticCall(LS, "load");
            c.eq("and there after a restart", KILLS + 3L, ((Map<?, ?>) Mod.staticCall(LS, "attempts", (Object) null)).get(mob));
        } finally {
            settle();
            Files.write(disk, before);
            Mod.staticCall(LS, "load");
        }
    }

    private static void submit(Runnable r) {
        Mod.staticCall("shared.SharedWriter", "submit", r);
    }

    private static void settle() {
        Mod.staticCall("shared.SharedWriter", "drain", 60_000L);
        Mod.staticCall(LS, "drain");
    }

    private static void await(CountDownLatch l) {
        try {
            l.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The kills of {@code mob} in the file, over every profile; -1 if it cannot be read. */
    private static long count(Object file, String mob) {
        JsonObject root = (JsonObject) Mod.staticCall("shared.SharedRecords", "load", file);
        long n = 0;
        for (var p : root.has("profiles") ? root.getAsJsonObject("profiles").entrySet() : Set.<Map.Entry<String, com.google.gson.JsonElement>>of()) {
            JsonObject mobs = p.getValue().getAsJsonObject().getAsJsonObject("mobs");
            JsonObject a = mobs == null ? null : mobs.getAsJsonObject("attempts");
            n += a != null && a.has(mob) ? a.get(mob).getAsLong() : 0;
        }
        return n;
    }
}
