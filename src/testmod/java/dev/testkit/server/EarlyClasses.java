package dev.testkit.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Loads the classes a start needs on threads of their own, ahead of the main thread, which otherwise loads some ten
 * thousand one after another: a third of the whole start.
 *
 * <p>{@code testkit-boot-classes.txt} names them in the order a start asks for them (docs/LESSONS-RUNNING.md says how to
 * write it again). A name the jars no longer have only costs speed. {@code -Dtestkit.earlyClasses=false} turns this off.
 */
public class EarlyClasses implements PreLaunchEntrypoint {

    private static final int THREADS = 3;

    @Override
    public void onPreLaunch() {
        if ("false".equals(System.getProperty("testkit.earlyClasses"))) {
            return;
        }
        // Mixin loads MixinExtras classes while it holds the lock every class load needs. A helper halfway into one of
        // them would wait for that lock, and its holder for the helper, for good. Loaded here, before any helper runs,
        // none is left to wait for.
        for (Path root : FabricLoader.getInstance().getModContainer("mixinextras").orElseThrow().getRootPaths()) {
            try (Stream<Path> files = Files.walk(root)) {
                files.map(file -> root.relativize(file).toString()).filter(name -> name.endsWith(".class"))
                        .forEach(name -> load(name.substring(0, name.length() - 6).replace('/', '.')));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        List<String> names = new BufferedReader(new InputStreamReader(
                EarlyClasses.class.getResourceAsStream("/testkit-boot-classes.txt"), StandardCharsets.UTF_8)).lines().toList();
        AtomicInteger next = new AtomicInteger();
        AtomicInteger loaded = new AtomicInteger();
        AtomicInteger running = new AtomicInteger(THREADS);
        for (int i = 1; i <= THREADS; i++) {
            Thread helper = new Thread(() -> {
                for (int at; (at = next.getAndIncrement()) < names.size(); ) {
                    if (load(names.get(at))) {
                        loaded.incrementAndGet();
                    }
                }
                if (running.decrementAndGet() == 0) {
                    System.out.println("[testkit] " + loaded.get() + " of " + names.size() + " listed classes loaded early");
                }
            }, "testkit-classes-" + i);
            helper.setDaemon(true);
            helper.start();
        }
    }

    private static boolean load(String name) {
        try {
            Class.forName(name, false, EarlyClasses.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | NoClassDefFoundError gone) {
            return false;
        }
    }
}
