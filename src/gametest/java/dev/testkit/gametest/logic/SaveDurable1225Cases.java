package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import com.sun.nio.file.ExtendedOpenOption;

import jdk.jfr.Event;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;


import java.io.ByteArrayOutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.zip.GZIPOutputStream;

/**
 * What the mod saves survives a crash and a power loss.
 *
 * <p>1225-logic-save-whole: Storage Search, the AH price history, learned Quiz answers and AP3's saved plans take the old file's place
 * whole. Proof: a second name (hard link) of the old file keeps the old bytes; a file written over in place changes under both names.
 *
 * <p>1225-logic-save-flushed: the bytes are on the disk itself before they replace the old file (else a power loss leaves a file of
 * zeros), and the game's thread never waits for that. Proof: Java's own record of every forced file; the settings writer is held
 * from the moment the save returns, and a mark set then lies before the force. Both times come from the record's clock, which in a
 * long session runs seconds apart from {@code Instant.now()}.
 *
 * <p>1225-logic-data-badentry: one damaged AP3 plan costs only itself, and a file that could not be opened when it was read is not
 * saved over with nothing.
 */
final class SaveDurable1225Cases {

    private static final String DISK = "storagesearch.StorageSearchDiskWriter";
    private static final String EXTRAS = "storagesearch.StorageSearchExtraCache";
    private static final String AH = "auction.ah.AhMarket";
    private static final String QUIZ = "puzzlesolvers.QuizSolverFeature";
    private static final String PLANS = "ap3.Ap3RouteCache";

    private SaveDurable1225Cases() {
    }

    private interface Step {
        void run() throws Exception;
    }

    static void whole(LogicCase c) throws Exception {
        whole(c, "Storage Search", (Path) Mod.field(EXTRAS, "CACHE_PATH"), () -> {
            Mod.staticCall(DISK, "write", Mod.field(EXTRAS, "CACHE_PATH"), (Supplier<String>) () -> "{\"tk\":{}}");
            storageSearchWritten();
        });
        whole(c, "AH price history", (Path) Mod.field(AH, "HISTORY_PATH"), SaveDurable1225Cases::saveHistory);
        whole(c, "learned Quiz answers", (Path) Mod.staticCall(QUIZ, "learnedFile"), () -> {
            Mod.staticCall(QUIZ, "save");
            Mod.staticCall("shared.SharedWriter", "drain", 15_000L);
        });
        if (Mod.isCheat()) {
            whole(c, "AP3 plans", (Path) Mod.staticCall(PLANS, "file"), () -> {
                Mod.staticCall(PLANS, "load");
                Mod.staticCall(PLANS, "save");
                Mod.staticCall("shared.SharedWriter", "drain", 15_000L);
            });
        }
    }

    /** {@code save} returns once the file is written; it is not read before that: Windows refuses to replace a file that is open. */
    private static void whole(LogicCase c, String what, Path file, Step save) throws Exception {
        byte[] old = "the old file, whole\n".getBytes(StandardCharsets.UTF_8);
        Path second = file.resolveSibling(file.getFileName() + ".tk1225");
        keeping(file, () -> {
            try {
                Files.write(file, old);
                Files.deleteIfExists(second);
                Files.createLink(second, file);
                save.run();
                byte[] now = Files.readAllBytes(file);
                c.check(what + ": saved, " + now.length + " bytes", now.length > 0 && !Arrays.equals(now, old));
                c.check(what + ": the new file took the old one's place whole", Arrays.equals(Files.readAllBytes(second), old));
            } finally {
                Files.deleteIfExists(second);
            }
        });
    }

    static void flushed(ClientGameTestContext ctx, LogicCase c) throws Exception {
        Path dir = Files.createTempDirectory("testkit-1225-flush");
        Path events = dir.resolve("forced.jfr");
        ScheduledExecutorService writer = (ScheduledExecutorService) Mod.field("shared.SharedWriter", "SETTINGS");
        CountDownLatch release = new CountDownLatch(1);
        try {
            try (Recording jfr = new Recording()) {
                jfr.enable("jdk.FileForce").withThreshold(Duration.ZERO).withoutStackTrace();
                jfr.start();
                try (FileChannel control = FileChannel.open(dir.resolve("control.txt"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                    control.force(true);
                }
                Mod.staticCall("shared.SharedWriter", "writeFile", dir.resolve("data.json"), "{\"a\":1}");
                Mod.staticCall("shared.SharedWriter", "drain", 15_000L);
                Mod.staticCall("shared.SharedFile", "writeAtomically", dir.resolve("record.json"), "{\"a\":1}");
                due(writer);
                ctx.runOnClient(mc -> {
                    Mod.staticCall("util.ConfigJson", "write", dir.resolve("setting.json"), "{\"a\":1}");
                    writer.submit(() -> release.await(15, TimeUnit.SECONDS));
                    new SaveReturned().commit();
                });
                release.countDown();
                due(writer);
                jfr.stop();
                jfr.dump(events);
            }
            List<RecordedEvent> all = RecordingFile.readAllEvents(events);
            Instant back = all.stream().filter(e -> e.getEventType().getName().equals(SaveReturned.class.getName()))
                    .map(RecordedEvent::getStartTime).findFirst().orElseThrow();
            List<RecordedEvent> forced = all.stream()
                    .filter(e -> e.getEventType().getName().equals("jdk.FileForce") && e.getString("path") != null
                            && e.getString("path").contains(dir.getFileName().toString())).toList();
            for (RecordedEvent e : forced) {
                c.note(e.getString("path") + " by " + thread(e) + ", " + e.getDuration().toMillis() + " ms");
            }
            c.check("control: the forced files are recorded", !of(forced, "control.txt").isEmpty());
            for (String name : new String[] {"data.json", "record.json"}) {
                List<RecordedEvent> own = of(forced, name);
                c.check(name + " was on the disk itself before it got its name", !own.isEmpty()
                        && own.stream().noneMatch(e -> e.getString("path").endsWith(name)));
            }
            List<RecordedEvent> setting = of(forced, "setting.json");
            c.check("setting.json is on the disk itself soon after the save", !setting.isEmpty());
            c.check("the save did not wait for that", setting.stream().allMatch(e -> e.getStartTime().isAfter(back)));
            c.check("the game's thread forced nothing", forced.stream().noneMatch(e -> thread(e).equals("Render thread")));
            for (String name : new String[] {"data.json", "record.json", "setting.json"}) {
                c.eq(name, "{\"a\":1}", Files.readString(dir.resolve(name)));
            }
        } finally {
            release.countDown();
            try (var files = Files.list(dir)) {
                for (Path f : files.toList()) {
                    Files.deleteIfExists(f);
                }
            }
            Files.deleteIfExists(dir);
        }
    }

    /** When the save call came back, on the same clock as the forced files. */
    private static final class SaveReturned extends Event {
    }

    /** Returns once every flush the settings writer has waiting (250 ms after a write) is done. */
    private static void due(ScheduledExecutorService writer) throws Exception {
        writer.schedule(() -> { }, 400, TimeUnit.MILLISECONDS).get(15, TimeUnit.SECONDS);
    }

    private static List<RecordedEvent> of(List<RecordedEvent> forced, String name) {
        return forced.stream().filter(e -> Path.of(e.getString("path")).getFileName().toString().startsWith(name)).toList();
    }

    private static String thread(RecordedEvent e) {
        return e.getThread() == null || e.getThread().getJavaName() == null ? "?" : e.getThread().getJavaName();
    }

    static void badEntry(LogicCase c) throws Exception {
        if (Mod.isCheat()) {
            badPlan(c);
        }
        heldExtras(c);
        heldHistory(c);
    }

    @SuppressWarnings("unchecked")
    private static void badPlan(LogicCase c) throws Exception {
        Path file = (Path) Mod.staticCall(PLANS, "file");
        Map<String, Object> entries = (Map<String, Object>) Mod.field(PLANS, "ENTRIES");
        Mod.staticCall(PLANS, "load");
        Map<String, Object> real = new HashMap<>(entries);
        try {
            keeping(file, () -> {
                Files.writeString(file, "{\"routes\":[" + plan("tk-first", "1.5") + "," + plan("tk-damaged", "\"x\"") + ","
                        + plan("tk-last", "2.5") + "]}");
                entries.clear();
                Mod.setField(PLANS, "loaded", false);
                Mod.staticCall(PLANS, "load");
                c.check("a damaged AP3 plan costs only itself: " + entries.keySet(),
                        entries.containsKey("tk-first") && entries.containsKey("tk-last") && !entries.containsKey("tk-damaged"));
            });
        } finally {
            entries.clear();
            entries.putAll(real);
            Mod.setField(PLANS, "loaded", true);
        }
    }

    private static String plan(String signature, String x) {
        return "{\"sig\":\"" + signature + "\",\"x\":" + x + ",\"y\":70,\"z\":3,\"v\":0,\"vx\":0,\"vz\":0,\"g\":true,\"sp\":false,\"cr\":false,"
                + "\"steps\":[{\"f\":1,\"s\":0,\"c\":false,\"yaw\":0,\"j\":false,\"sp\":true}]}";
    }

    private static void heldExtras(LogicCase c) throws Exception {
        Path file = (Path) Mod.field(EXTRAS, "CACHE_PATH");
        String saved = "{\"tk|page|1\":{\"b\":\"AAAA\",\"t\":5}}";
        keeping(file, () -> {
            Files.writeString(file, saved);
            try (FileChannel other = hold(file)) {
                Mod.staticCall(EXTRAS, "load");
            }
            Mod.call(Mod.field(EXTRAS, "instance"), "save");
            storageSearchWritten();
            c.eq("Storage Search's chests are still there after a start that could not open them", saved, Files.readString(file));
        });
        Mod.staticCall(EXTRAS, "load");
    }

    private static void heldHistory(LogicCase c) throws Exception {
        Path file = (Path) Mod.field(AH, "HISTORY_PATH");
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(packed)) {
            gz.write("{\"bin\":{\"TK_ITEM\":[1,100,2,200]},\"sales\":{}}".getBytes(StandardCharsets.UTF_8));
        }
        try {
            keeping(file, () -> {
                Files.write(file, packed.toByteArray());
                Mod.setField(AH, "loaded", false);
                try (FileChannel other = hold(file)) {
                    Mod.staticCall(AH, "ensureLoaded");
                }
                saveHistory();
                c.check("the AH price history is still there after a start that could not open it",
                        Arrays.equals(packed.toByteArray(), Files.readAllBytes(file)));
            });
        } finally {
            try {
                Mod.setField(AH, "unread", false);
            } catch (Throwable noSuchField) {
                // a jar that saves over it
            }
        }
    }

    /** Another program that has the file open and shares it with nobody. */
    private static FileChannel hold(Path file) throws Exception {
        return FileChannel.open(file, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE,
                ExtendedOpenOption.NOSHARE_DELETE);
    }

    private static void saveHistory() {
        Mod.setField(AH, "dirty", true);
        Mod.setField(AH, "lastSaveMs", 0L);
        Mod.staticCall(AH, "saveIfDue", System.currentTimeMillis());
    }

    private static void storageSearchWritten() throws Exception {
        ((ExecutorService) Mod.field(DISK, "EXECUTOR")).submit(() -> { }).get(15, TimeUnit.SECONDS);
    }

    /** Runs {@code step} and puts {@code file} back the way it was. */
    private static void keeping(Path file, Step step) throws Exception {
        Files.createDirectories(file.getParent());
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            step.run();
        } finally {
            if (was == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, was);
            }
        }
    }
}
