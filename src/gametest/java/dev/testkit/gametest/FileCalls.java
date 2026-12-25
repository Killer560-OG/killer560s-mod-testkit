package dev.testkit.gametest;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every file call the client makes while it is open (open, look at, list, move, delete), with its thread and its stack, through
 * JFR's method trace. A file call on the render thread is a freeze whenever the disk is busy, however short it is
 * otherwise, so a case can ask for none at all from the code it is about: {@code FileCalls f = FileCalls.start(); ... f.stop()}.
 * Starting takes about a third of a second and a call costs nothing worth counting.
 */
public final class FileCalls {

    /** What the JDK's file APIs come down to on Windows. An open covers the reads and writes after it. */
    private static final String FILTER = String.join(";",
            "sun.nio.fs.WindowsNativeDispatcher::CreateFile", "sun.nio.fs.WindowsNativeDispatcher::GetFileAttributesEx",
            "sun.nio.fs.WindowsNativeDispatcher::FindFirstFile", "sun.nio.fs.WindowsNativeDispatcher::MoveFileEx",
            "sun.nio.fs.WindowsNativeDispatcher::DeleteFile", "sun.nio.fs.WindowsNativeDispatcher::CreateDirectory",
            "java.io.WinNTFileSystem::getBooleanAttributes", "java.io.WinNTFileSystem::hasBooleanAttributes",
            "java.io.WinNTFileSystem::getLastModifiedTime", "java.io.WinNTFileSystem::getLength", "java.io.WinNTFileSystem::list",
            "java.io.FileInputStream::open", "java.io.FileOutputStream::open", "java.io.RandomAccessFile::open");

    private static final String ROOT = "com.killer560.hub.";

    /** One file call: the thread, how long it took, and the stack ({@code Class.method}, the mod's without its root package). */
    public record Call(String thread, double ms, List<String> stack) {

        /** Whether a frame holds {@code part}, e.g. {@code "livemap.MapMarks."}. */
        public boolean in(String part) {
            return stack.stream().anyMatch(f -> f.contains(part));
        }

        public boolean onRenderThread() {
            return thread.equals("Render thread");
        }

        /** The mod's frames nearest the call, or "" for a call that is not the mod's. */
        public String mod() {
            return String.join(" < ", stack.stream().filter(f -> f.startsWith("~")).map(f -> f.substring(1)).limit(5).toList());
        }
    }

    private final Recording recording;

    private FileCalls(Recording recording) {
        this.recording = recording;
    }

    public static FileCalls start() {
        Recording r = new Recording();
        r.enable("jdk.MethodTrace").with("filter", FILTER).with("stackTrace", "true").with("threshold", "0 ns");
        r.start();
        return new FileCalls(r);
    }

    /** Ends the recording: every call since {@link #start}. */
    public List<Call> stop() {
        List<Call> out = new ArrayList<>();
        try (recording) {
            recording.stop();
            Path file = Files.createTempFile("testkit-file-calls", ".jfr");
            try {
                recording.dump(file);
                for (RecordedEvent e : RecordingFile.readAllEvents(file)) {
                    if (!e.getEventType().getName().equals("jdk.MethodTrace") || e.getStackTrace() == null || e.getThread() == null) {
                        continue;
                    }
                    List<String> stack = new ArrayList<>();
                    for (RecordedFrame f : e.getStackTrace().getFrames()) {
                        String type = f.getMethod().getType().getName();
                        stack.add((type.startsWith(ROOT) ? "~" + type.substring(ROOT.length()) : type) + "." + f.getMethod().getName());
                    }
                    out.add(new Call(String.valueOf(e.getThread().getJavaName()), e.getDuration().toNanos() / 1e6, stack));
                }
            } finally {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            throw new AssertionError("file calls: " + e, e);
        }
        return out;
    }

    /** One line per place in the mod, the most frequent first: "12x, longest 0.35 ms: livemap.MapMarks.refresh < ...". */
    public static List<String> byPlace(List<Call> calls) {
        Map<String, double[]> places = new TreeMap<>();
        for (Call c : calls) {
            if (c.mod().isEmpty()) {
                continue;
            }
            double[] n = places.computeIfAbsent(c.mod(), k -> new double[2]);
            n[0]++;
            n[1] = Math.max(n[1], c.ms());
        }
        return places.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[0], a.getValue()[0]))
                .map(e -> String.format(Locale.ROOT, "%.0fx, longest %.2f ms: %s", e.getValue()[0], e.getValue()[1], e.getKey())).toList();
    }
}
