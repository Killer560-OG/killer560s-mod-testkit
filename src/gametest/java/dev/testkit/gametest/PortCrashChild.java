package dev.testkit.gametest;

import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Another "game" for {@link PhonePortTests}: a bare Java process with the mod's own classes that opens a port, says so, and waits to be killed. */
public final class PortCrashChild {

    private PortCrashChild() {
    }

    static Process start(String gateway, Path shared) throws java.io.IOException {
        String jar = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow().getOrigin().getPaths().get(0).toString(), mine;
        try {
            mine = Path.of(PortCrashChild.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (java.net.URISyntaxException e) {
            throw new java.io.IOException(e);
        }
        Path args = Path.of("portcrash.args").toAbsolutePath();
        String cp = mine + File.pathSeparator + jar + File.pathSeparator + System.getProperty("java.class.path");
        java.nio.file.Files.writeString(args, "-cp \"" + cp.replace("\\", "\\\\") + "\"");
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx256m", "-Dkiller560.phoneport.gateway=" + gateway,
                "-Dkiller560smod.sharedDir=" + shared, "@" + args, PortCrashChild.class.getName()).directory(java.nio.file.Files.createDirectories(Path.of("portcrash").toAbsolutePath()).toFile()).redirectErrorStream(true).start();
    }

    public static void main(String[] a) throws Exception {
        try {
            // A bare process has no game folder.
            for (String f : new String[]{"gameDir", "configDir"}) {
                var dir = net.fabricmc.loader.impl.FabricLoaderImpl.class.getDeclaredField(f);
                dir.setAccessible(true);
                dir.set(net.fabricmc.loader.impl.FabricLoaderImpl.INSTANCE, Path.of(f).toAbsolutePath());
            }
            Class<?> c = Class.forName("com.killer560.hub.phonelink.PhonePort");
            Method ask = c.getDeclaredMethod("ask"), state = c.getDeclaredMethod("state");
            var ready = c.getDeclaredField("ready");
            ask.setAccessible(true);
            state.setAccessible(true);
            ready.setAccessible(true);
            Object p = ask.invoke(null);
            Thread end = new Thread(() -> { // the way out in good order, whatever is still being asked
                try {
                    System.in.read();
                } catch (java.io.IOException e) {
                    // the same
                }
                System.exit(0);
            });
            end.start();
            ((CompletableFuture<?>) ready.get(p)).get(20, TimeUnit.SECONDS);
            System.out.println("PORT " + state.invoke(p));
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println("PORT failed");
        }
    }
}
