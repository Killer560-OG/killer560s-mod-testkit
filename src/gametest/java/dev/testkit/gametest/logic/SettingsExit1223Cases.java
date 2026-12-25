package dev.testkit.gametest.logic;

import dev.testkit.gametest.HeldFile;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1223-logic-settings-survive-exit: a setting changed right before the game ends is on the disk, whether the program is ended from
 * outside, closed, or crashes; the last two also while the disk does not answer. Settings are written by another thread and the game
 * goes on without them when the disk hangs, so a real program has to end: a child Java runs the mod's own writer with its main thread
 * as the game's thread.
 *
 * <p>1223-logic-profile-work-survives-exit: a game that crashes while a button of the Profiles page is at its files ends only once they
 * are all there, so no profile is left half written.
 */
final class SettingsExit1223Cases {

    static final String NAME = "1223-logic-settings-survive-exit";
    static final String PAGE = "1223-logic-profile-work-survives-exit";
    /** Files the child's button writes, one every 40 ms. */
    private static final int PAGE_FILES = 50;

    private SettingsExit1223Cases() {
    }

    static void run(LogicCase c) throws Exception {
        if (!HeldFile.works()) {
            c.skip(NAME, "holds a file with a Windows lock");
            return;
        }
        Path dir = Files.createTempDirectory("testkit-1223-exit");
        try {
            Path args = arguments(dir);
            for (String how : new String[]{"halt", "exit", "crash"}) {
                end(c, dir, args, how);
            }
        } finally {
            delete(dir);
        }
    }

    static void page(LogicCase c) throws Exception {
        Path dir = Files.createTempDirectory("testkit-1223-page");
        try {
            Path made = Files.createDirectories(dir.resolve("made"));
            Path config = Files.createDirectories(dir.resolve("config"));
            Path out = dir.resolve("page.txt");
            Process p = child(arguments(dir), out, 10_000, "page", config.toString(), made.toString());
            try {
                boolean ended = p.waitFor(120, TimeUnit.SECONDS);
                String log = Files.readString(out).strip();
                c.note(log.replaceAll("\\s*\\R\\s*", " / "));
                c.check("control: the child Java ended the way it was told", ended && p.exitValue() == 0, log);
                Matcher began = Pattern.compile("ending with (\\d+) file").matcher(log);
                c.check("control: it ended while the button was at its files",
                        began.find() && Integer.parseInt(began.group(1)) < PAGE_FILES, log);
                try (var files = Files.list(made)) {
                    long there = files.count();
                    c.check("every file of the button's work is there", there == PAGE_FILES, there + " of " + PAGE_FILES);
                }
            } finally {
                p.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        } finally {
            delete(dir);
        }
    }

    private static Process child(Path args, Path out, int settingsWaitMs, String... what) throws Exception {
        List<String> line = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "@" + args,
                "-Dkiller560.test.settingsWaitMs=" + settingsWaitMs, Child.class.getName()));
        line.addAll(List.of(what));
        return new ProcessBuilder(line).redirectErrorStream(true).redirectOutput(out.toFile()).start();
    }

    /** The child's memory and class path; the event class is Fabric API's, which the mod's own page code starts with. */
    private static Path arguments(Path dir) throws Exception {
        String cp = String.join(File.pathSeparator, source(Child.class), source(Mod.cls("shared.SharedWriter")), source(Minecraft.class),
                source(ClientLifecycleEvents.class), source(Event.class), System.getProperty("java.class.path"));
        return Files.writeString(dir.resolve("java.args"), "-Xmx300m\n-cp\n\"" + cp.replace('\\', '/') + "\"\n");
    }

    private static void delete(Path dir) throws Exception {
        try (var files = Files.walk(dir)) {
            for (Path f : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(f);
            }
        }
    }

    private static void end(LogicCase c, Path dir, Path args, String how) throws Exception {
        boolean slow = !how.equals("halt");
        Path file = dir.resolve(how + ".json");
        Path out = dir.resolve(how + ".txt");
        Files.writeString(file, "{\"v\": \"old\"}");
        HeldFile held = slow ? HeldFile.hold(file, 120_000) : null;
        // an ended program loses nothing on a disk that answers, however busy this PC is: that one waits longer than the game's 50 ms
        Process p = child(args, out, slow ? 50 : 10_000, how, file.toString());
        try {
            if (slow) {
                c.check(how + ": control: the child Java got to its change", until(90_000, () -> Files.readString(out).contains("changing")),
                        Files.readString(out));
                boolean wentOn = until(5000, () -> Files.readString(out).contains("changed after"));
                Thread.sleep(700);
                boolean alive = p.isAlive();
                held.close();
                c.check(how + ": the game goes on while the disk holds the settings file", wentOn, "the change was still being written after 5 s");
                c.check(how + ": the program does not end before the file is written", alive, "it ended while the file was held");
            }
            boolean ended = p.waitFor(60, TimeUnit.SECONDS);
            String log = Files.readString(out).strip();
            c.note(how + ": " + log.replaceAll("\\s*\\R\\s*", " / "));
            c.check(how + ": control: the child Java ended the way it was told", ended && p.exitValue() == (how.equals("crash") ? 1 : 0), log);
            String text = Files.readString(file);
            c.check(how + ": the change made right before the end is on the disk", text.contains("\"new\""), "the file holds " + text);
        } finally {
            if (held != null) {
                held.close();
            }
            p.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static boolean until(long ms, Callable<Boolean> what) throws Exception {
        for (long end = System.nanoTime() + ms * 1_000_000L; System.nanoTime() < end; Thread.sleep(20)) {
            if (what.call()) {
                return true;
            }
        }
        return what.call();
    }

    private static String source(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    /** The child Java: one change saved, or a page button's work started, on the game's thread, then the end. No mod loader and no
     *  window, so reflection throughout. */
    public static final class Child {
        public static void main(String[] args) throws Exception {
            Field unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            unsafe.setAccessible(true);
            Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
            Object game = unsafe.getType().getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), minecraft);
            set(minecraft, "gameThread", game, Thread.currentThread());
            set(minecraft, "instance", null, game);
            // a game that has started: before that the mod waits for every settings file, however long the disk takes
            set(minecraft, "gameLoadFinished", game, true);
            Class.forName("com.mojang.blaze3d.systems.RenderSystem").getMethod("initRenderThread").invoke(null);
            if (args[0].equals("page")) {
                page(Path.of(args[1]), Path.of(args[2]));
                System.exit(0);
            }
            Class<?> json = Class.forName("com.google.gson.JsonObject");
            Object change = json.getConstructor().newInstance();
            json.getMethod("addProperty", String.class, String.class).invoke(change, "v", "new");
            System.out.println("changing");
            System.out.flush();
            long start = System.nanoTime();
            Class.forName("com.killer560.hub.util.ConfigJson").getMethod("write", Path.class, json).invoke(null, Path.of(args[1]), change);
            System.out.println("changed after " + (System.nanoTime() - start) / 1_000_000L + " ms");
            System.out.flush();
            switch (args[0]) {
                case "halt" -> Runtime.getRuntime().halt(0);
                case "exit" -> System.exit(0);
                default -> throw new IllegalStateException("testkit: a crash");
            }
        }

        /** A button's work that writes a file every 40 ms, started the way the page starts it; returns with the first files there. */
        private static void page(Path config, Path made) throws Exception {
            Class<?> loader = Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl");
            Object started = loader.getField("INSTANCE").get(null);
            set(loader, "gameDir", started, config.getParent());
            set(loader, "configDir", started, config);
            Class<?> profiles = Class.forName("com.killer560.hub.profiles.ProfileManager");
            profiles.getMethod("startBackgroundTasks").invoke(null);
            Supplier<Object> work = () -> {
                try {
                    for (int i = 0; i < PAGE_FILES; i++) {
                        Files.writeString(made.resolve(i + ".json"), "{}");
                        Thread.sleep(40);
                    }
                } catch (Exception e) {
                    e.printStackTrace(System.out);
                }
                return null;
            };
            Consumer<Object> done = r -> { };
            profiles.getMethod("inBackground", Supplier.class, Consumer.class).invoke(null, work, done);
            for (long end = System.nanoTime() + 60_000_000_000L; count(made) < 5 && System.nanoTime() < end; ) {
                Thread.sleep(5);
            }
            System.out.println("ending with " + count(made) + " files");
            System.out.flush();
        }

        private static long count(Path dir) throws Exception {
            try (var files = Files.list(dir)) {
                return files.count();
            }
        }

        private static void set(Class<?> type, String field, Object on, Object value) throws Exception {
            Field f = type.getDeclaredField(field);
            f.setAccessible(true);
            f.set(on, value);
        }
    }
}
