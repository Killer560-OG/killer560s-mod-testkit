package dev.testkit.server;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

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
        List<String> names = new BufferedReader(new InputStreamReader(
                EarlyClasses.class.getResourceAsStream("/testkit-boot-classes.txt"), StandardCharsets.UTF_8)).lines().toList();
        MixinEnvironment environment = MixinEnvironment.getCurrentEnvironment();
        IMixinTransformer mixin = (IMixinTransformer) environment.getActiveTransformer();
        Map<Boolean, List<String>> changed = names.stream()
                .collect(Collectors.partitioningBy(name -> mixin.couldTransformClass(environment, name)));
        AtomicInteger loaded = new AtomicInteger();
        // Every class load needs Mixin's one lock, and Mixin loads further classes while it holds it to change one. A
        // thread halfway into one of those waits for the lock, and its holder for that thread, for good. So the classes
        // with mixins load here, before any helper runs. The helpers' classes load nothing under the lock.
        changed.get(true).forEach(name -> load(name, loaded));
        List<String> plain = changed.get(false);
        AtomicInteger next = new AtomicInteger();
        AtomicInteger running = new AtomicInteger(THREADS);
        for (int i = 1; i <= THREADS; i++) {
            Thread helper = new Thread(() -> {
                for (int at; (at = next.getAndIncrement()) < plain.size(); ) {
                    load(plain.get(at), loaded);
                }
                if (running.decrementAndGet() == 0) {
                    System.out.println("[testkit] " + loaded.get() + " of " + names.size() + " listed classes loaded early");
                }
            }, "testkit-classes-" + i);
            helper.setDaemon(true);
            helper.start();
        }
    }

    private static void load(String name, AtomicInteger loaded) {
        try {
            Class.forName(name, false, EarlyClasses.class.getClassLoader());
            loaded.incrementAndGet();
        } catch (ClassNotFoundException | NoClassDefFoundError gone) {
            // the list is older than the jars
        }
    }
}
