package dev.testkit.gametest;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Reaches into the mod being tested by reflection.
 *
 * <p>The mod arrives through {@code -PmodUnderTest=...}, which puts it on the runtime classpath only - the
 * scenarios compile without it, so the harness still builds and its own tests still run on a machine that
 * has no copy of the mod. Reflection is the cost of that, and it is the right trade: a harness that only
 * compiles when one particular mod is present stops being a harness.
 *
 * <p>It also means what gets driven is the mod's <b>real public surface</b> - the same methods its own
 * menus and commands call - rather than a test-only hook added to make it drivable. Nothing here can
 * accidentally exercise a path the shipped mod does not have.
 *
 * <p>Every miss is loud. A renamed setter silently doing nothing would turn into a scenario that reports a
 * module clean because it never turned it on, which is the single worst failure this harness can have.
 */
public final class ModUnderTest {

    private ModUnderTest() {
    }

    /** One jar passed with -PmodUnderTest, read from its own fabric.mod.json - whatever mod it is. */
    public record JarMod(String id, String version, java.nio.file.Path jar) {

        public boolean loaded() {
            return FabricLoader.getInstance().isModLoaded(id);
        }

        /** Keys of the jar's assets/&lt;id&gt;/lang/en_us.json, sorted; empty when it has none. */
        public java.util.List<String> langKeys() {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
                java.util.zip.ZipEntry e = zip.getEntry("assets/" + id + "/lang/en_us.json");
                if (e == null) {
                    return java.util.List.of();
                }
                try (java.io.Reader r = new java.io.InputStreamReader(zip.getInputStream(e),
                        java.nio.charset.StandardCharsets.UTF_8)) {
                    com.google.gson.JsonElement el = com.google.gson.JsonParser.parseReader(r);
                    if (!el.isJsonObject()) {
                        return java.util.List.of();
                    }
                    return new java.util.TreeSet<>(el.getAsJsonObject().keySet()).stream().toList();
                }
            } catch (Exception ex) {
                return java.util.List.of();
            }
        }
    }

    /**
     * The mods under test: one per jar in {@code fabric.addMods} (what -PmodUnderTest passes), read from each jar's
     * fabric.mod.json. Empty for a -NoMod run. Nothing here assumes which mod it is.
     */
    public static java.util.List<JarMod> jarMods() {
        java.util.List<JarMod> out = new java.util.ArrayList<>();
        for (String part : System.getProperty("fabric.addMods", "").split(java.io.File.pathSeparator)) {
            if (part.isBlank()) {
                continue;
            }
            java.nio.file.Path jar = java.nio.file.Path.of(part.trim());
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
                java.util.zip.ZipEntry e = zip.getEntry("fabric.mod.json");
                if (e == null) {
                    continue;
                }
                try (java.io.Reader r = new java.io.InputStreamReader(zip.getInputStream(e),
                        java.nio.charset.StandardCharsets.UTF_8)) {
                    com.google.gson.JsonObject o = com.google.gson.JsonParser.parseReader(r).getAsJsonObject();
                    out.add(new JarMod(o.get("id").getAsString(),
                            o.has("version") ? o.get("version").getAsString() : "?", jar));
                }
            } catch (Exception ex) {
                System.out.println("[mod-under-test] could not read " + jar + ": " + ex);
            }
        }
        return out;
    }

    private static final String MOD_PATHS = "com.killer560.hub.util.ModPaths";

    /**
     * Where the mod keeps config file or folder {@code legacyName} (e.g. {@code "killer560smod-rooms"}) in THIS
     * client's config dir. Since 2026-10-04 the mod files everything under {@code config/killer560/<category>/
     * <feature>/}, and seeding the old root location after the mod has started is never picked up - so this asks
     * the mod's own {@code ModPaths.config}, which is the exact folder it reads. An older jar without ModPaths gets
     * the old root location.
     */
    public static java.nio.file.Path modConfig(String legacyName) {
        try {
            Class<?> cls = Class.forName(MOD_PATHS);
            return (java.nio.file.Path) cls.getMethod("config", String.class).invoke(null, legacyName);
        } catch (ReflectiveOperationException e) {
            return FabricLoader.getInstance().getConfigDir().resolve(legacyName);
        }
    }

    /**
     * {@code legacyName} inside another Prism instance's config folder ({@code instanceConfigDir}): its
     * {@code killer560/<category>/<feature>/} location if that instance has already run a build that moved it there,
     * otherwise the old root location.
     */
    public static String instanceConfig(String instanceConfigDir, String legacyName) {
        java.nio.file.Path dir = java.nio.file.Path.of(instanceConfigDir);
        try {
            Class<?> cls = Class.forName(MOD_PATHS);
            String folder = (String) cls.getMethod("folderFor", String.class).invoke(null, legacyName);
            java.nio.file.Path moved = dir.resolve("killer560").resolve(folder).resolve(legacyName);
            if (java.nio.file.Files.exists(moved)) {
                return moved.toString().replace('\\', '/');
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // No ModPaths in this jar (or no mod at all): only the old layout can exist.
        }
        return dir.resolve(legacyName).toString().replace('\\', '/');
    }

    public static boolean loaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    public static void require(String modId) {
        if (!loaded(modId) && modId.equals(dev.testkit.harness.ModGate.missing())) {
            // The gate already turns every scenario of this class into a SKIP row; let the class reach them.
            return;
        }
        if (!loaded(modId)) {
            throw new AssertionError("Mod '" + modId + "' is not loaded. Pass it with "
                    + "-PmodUnderTest=C:/path/to/the.jar - without it this scenario would test nothing "
                    + "and report it as clean.");
        }
    }

    /** The singleton behind a {@code getInstance()} config class. */
    public static Object config(String className) {
        try {
            Class<?> type = Class.forName(className);
            return type.getMethod("getInstance").invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not reach " + className + ".getInstance()", e);
        }
    }

    /**
     * Calls a static method that takes arguments.
     *
     * <p>The no-argument {@link #staticCall(String, String)} cannot reach the sim, whose entry points all take a
     * Minecraft or a map code. Parameter types are given explicitly rather than derived from the arguments,
     * because deriving them picks the concrete class and misses every method declared against an interface or a
     * supertype - which is most of them.
     */
    /** One constant of an enum the mod owns, by name - the test cannot import the mod's classes. */
    public static Object enumValue(String enumClassName, String constant) {
        try {
            Class<?> cls = Class.forName(enumClassName);
            for (Object o : cls.getEnumConstants()) {
                if (((Enum<?>) o).name().equals(constant)) {
                    return o;
                }
            }
            throw new AssertionError("no constant " + constant + " on " + enumClassName);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("no enum " + enumClassName, e);
        }
    }

    public static Object staticCall(String className, String method, Class<?>[] types, Object[] args) {
        try {
            Class<?> cls = Class.forName(className);
            var m = cls.getDeclaredMethod(method, types);
            m.setAccessible(true);
            return m.invoke(null, args);
        } catch (Exception e) {
            throw new AssertionError("could not call " + className + "." + method, e);
        }
    }

    public static Object staticCall(String className, String method) {
        try {
            return Class.forName(className).getMethod(method).invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not call static " + className + "." + method + "()", e);
        }
    }

    /**
     * Switch a feature back off, for a scenario that turned it on.
     *
     * <p>A scenario must leave the mod as it found it. These configs are live singletons that outlive a
     * scenario, so one that enables an aura and walks away leaves it running through the NEXT scenario's setup -
     * and the next scenario then finds its lever already clicked and reports having sent nothing, which reads as
     * a broken feature rather than a dirty fixture. That cost three debugging rounds on one scenario.
     *
     * <p>Failures are swallowed on purpose: this runs in cleanup, where throwing would replace a real result
     * with a teardown error.
     */
    public static void turnOff(String configClass, String setter) {
        try {
            set(config(configClass), setter, false);
        } catch (Throwable ignored) {
            // cleanup must not become the failure
        }
    }

    /** Secret Aura turns for its clicks, as by default: a case before this one may have left its "No Rotate (flags Grim)" on. */
    public static void auraTurns() {
        turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setAuraNoRotate");
    }

    public static void set(Object target, String setter, boolean value) {
        if ("setBloodFirst".equals(setter)) {
            // acmodes-1202: the Autopilot's Blood First switch is gone, Blood Rush Clear is what it was (false: None).
            Object rush = enumValue(target.getClass().getName() + "$BloodRush", value ? "CLEAR" : "NONE");
            call(target, "setBloodRush", new Class<?>[]{rush.getClass()}, new Object[]{rush});
            return;
        }
        invoke(target, setter, boolean.class, value);
    }

    /**
     * {@link #set(Object, String, boolean)} for a setting a newer mod may have removed: false (and nothing set) when the
     * setter does not exist. Mod gridexp-1102 removed Breaker Aura's Multi Break ({@code setBreakerAuraMultiBreak}).
     */
    public static boolean setIfPresent(Object target, String setter, boolean value) {
        try {
            target.getClass().getDeclaredMethod(setter, boolean.class);
        } catch (NoSuchMethodException e) {
            return false;
        }
        set(target, setter, value);
        return true;
    }

    /**
     * Whether the mod's Multi Break is the one-a-server-tick kind (mod multibreak-1102, which added util/DigWindow): it
     * breaks blocks back to back, never two in one tick. False on a jar whose Multi Break sends a burst on one tick (before
     * gridexp-1102) and on one without the setting.
     */
    public static boolean multiBreakOneATick() {
        try {
            staticCall("com.killer560.hub.util.DigWindow", "digs");
            return hasMultiBreak();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Whether the mod still has Breaker Aura's Multi Break (removed in mod gridexp-1102: GrimAC MultiBreak, restored in
     *  multibreak-1102 at one block a server tick). */
    public static boolean hasMultiBreak() {
        try {
            config("com.killer560.hub.dungeonextras.DungeonExtrasConfig").getClass()
                    .getDeclaredMethod("setBreakerAuraMultiBreak", boolean.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    public static void set(Object target, String setter, int value) {
        invoke(target, setter, int.class, value);
    }

    public static void set(Object target, String setter, double value) {
        invoke(target, setter, double.class, value);
    }

    public static boolean getBoolean(Object target, String getter) {
        return (Boolean) call(target, getter);
    }

    public static int getInt(Object target, String getter) {
        return (Integer) call(target, getter);
    }

    /** Calls an instance method on a live config singleton, for a setter the typed helpers do not cover. */
    public static Object call(Object target, String method, Class<?>[] types, Object[] args) {
        try {
            var m = target.getClass().getDeclaredMethod(method, types);
            m.setAccessible(true);
            return m.invoke(target, args);
        } catch (Exception e) {
            throw new AssertionError("could not call " + target.getClass().getName() + "." + method, e);
        }
    }

    private static Object call(Object target, String getter) {
        try {
            return target.getClass().getMethod(getter).invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not read " + target.getClass().getName() + "." + getter + "()", e);
        }
    }

    private static void invoke(Object target, String setter, Class<?> type, Object value) {
        try {
            target.getClass().getMethod(setter, type).invoke(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not call " + target.getClass().getName() + "." + setter
                    + "(" + type.getSimpleName() + ")", e);
        }
    }
}
