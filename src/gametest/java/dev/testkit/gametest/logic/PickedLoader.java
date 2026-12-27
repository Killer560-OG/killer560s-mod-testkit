package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A second copy of the mod, out of a jar the running full jar cuts for a pick of modules; everything else comes from the
 * game. A class the pick lacks is a NoClassDefFoundError in the copy, exactly as for a player with that jar, which the full
 * jar every ordinary run uses never shows. Nothing of the copy is registered with the game: a case calls what it tests.
 */
public final class PickedLoader extends ClassLoader {

    static final String CLASSES = "com/killer560/hub/";
    private final Map<String, byte[]> files;

    PickedLoader(Map<String, byte[]> files) {
        super(Minecraft.class.getClassLoader());
        this.files = files;
    }

    /** The mod's classes and its own data files in a jar, by entry name. */
    static Map<String, byte[]> read(Path jar) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (ZipEntry e : Collections.list(z.entries())) {
                if (e.getName().startsWith(CLASSES) && e.getName().endsWith(".class") || e.getName().startsWith("killer560smod")) {
                    out.put(e.getName(), z.getInputStream(e).readAllBytes());
                }
            }
        }
        return out;
    }

    /** Null in a jar that can be cut; else why a case on a pick has to be skipped. */
    public static String cannot() {
        return Mod.has("modules.pack.ModulePack") && (Boolean) Mod.staticCall("modules.Modules", "full") ? null
                : "needs a full jar with the module assembler";
    }

    /** The running jar cut down to {@code ids} and what they require. */
    public static PickedLoader of(String... ids) throws IOException {
        Path dir = Files.createTempDirectory(FabricLoader.getInstance().getGameDir(), "k560-pick-");
        try {
            Path jar = dir.resolve("pick.jar");
            try (var out = Files.newOutputStream(jar)) {
                Mod.staticCall("modules.pack.ModulePack", "pick",
                        Mod.staticCall("modules.pack.ZipRaw", "read", PickedJarCases.ownJar()), List.of(ids), out);
            }
            return new PickedLoader(read(jar));
        } finally {
            AutoUpdateCases.deleteTree(dir);
        }
    }

    /** A second copy of the whole running jar, for a class that reads a test setting once, when it loads. */
    public static PickedLoader whole() throws IOException {
        return new PickedLoader(read(PickedJarCases.ownJar()));
    }

    /** Whether the pick holds a class or package of the mod ({@code "mainmenu/"}, {@code "gui/ModScreen.class"}). */
    public boolean holds(String prefix) {
        return files.keySet().stream().anyMatch(n -> n.startsWith(CLASSES + prefix));
    }

    /** The copy's {@code com.killer560.hub.<name>}. */
    public Class<?> cls(String name) throws ClassNotFoundException {
        return loadClass(Mod.ROOT + name);
    }

    /** Calls the copy's static method, whatever its visibility; what it throws comes out as it is. */
    public Object call(String cls, String method, Object... args) throws Throwable {
        for (Method m : cls(cls).getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == args.length && !m.isSynthetic()) {
                m.setAccessible(true);
                try {
                    return m.invoke(null, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(cls + "." + method + " with " + args.length + " arguments");
    }

    /** A field of the copy, static when {@code target} is null. */
    public Field field(String cls, String name) throws ReflectiveOperationException {
        Field f = cls(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith(Mod.ROOT)) {
            return super.loadClass(name, resolve);
        }
        byte[] b = files.get(name.replace('.', '/') + ".class");
        if (b == null) {
            throw new ClassNotFoundException(name);
        }
        // The game's classes implement the game's own accessors, so a mixin interface can only be that one.
        if (name.contains(".mixin.")) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                c = defineClass(name, b, 0, b.length);
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        byte[] b = files.get(name);
        return b == null ? super.getResourceAsStream(name) : new ByteArrayInputStream(b);
    }
}
