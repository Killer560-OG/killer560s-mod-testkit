package dev.testkit.harness;

import com.google.gson.GsonBuilder;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Several runs in one client (docs/client-reuse.md). run-chain.ps1 names a file of filters in {@code TESTKIT_CHAIN}: each runs
 * with a report of its own, and between two of them the settings, files and harness state of a fresh client are put back.
 * Without that variable nothing here acts.
 *
 * <p>A client that cannot be shown to be like a fresh one ends instead, and the script starts the next filter in a new one.
 */
public final class ClientChain {

    private static final int MAX_RUNS = 10;
    private static final long MAX_MS = 60 * 60_000L;
    private static final int MAX_NEW_THREADS = 60;
    private static final double MAX_HEAP = 0.6;
    private static final String SETTINGS = "config";
    private static final String RECORDS = "killer560smod-shared";
    /** Written by any client that joins a server, or a download cache: no case reads what another left in them. */
    private static final Set<String> ANY_RUN_WRITES = Set.of(RECORDS + "/account-activity.json");

    private record Run(int index, String filter) {
    }

    private static final List<Run> RUNS = read();
    private static final List<Runnable> RESETS = new ArrayList<>();
    private static final long CLIENT_START = System.currentTimeMillis();

    private static ClientGameTestContext ctx;
    private static int at;
    private static long runStart = CLIENT_START;
    /** The files a fresh client has, and every setting file as the mod writes it from a fresh client's memory. */
    private static Map<String, byte[]> freshFiles;
    private static Map<String, byte[]> freshSettings;
    /** What a run that changes no setting leaves in the folder. */
    private static Map<String, byte[]> idleSettings;
    private static String noFresh = "no fresh state was kept";
    private static Map<String, String> freshProperties;
    private static int freshThreads;

    private ClientChain() {
    }

    private static List<Run> read() {
        String file = System.getenv("TESTKIT_CHAIN");
        if (file == null || file.isBlank()) {
            return List.of();
        }
        try {
            return Files.readAllLines(Path.of(file)).stream().filter(l -> l.contains("\t"))
                    .map(l -> new Run(Integer.parseInt(l.substring(0, l.indexOf('\t'))), l.substring(l.indexOf('\t') + 1))).toList();
        } catch (IOException e) {
            throw new AssertionError("TESTKIT_CHAIN names a file that cannot be read: " + file, e);
        }
    }

    /** Runs before each further run of this client: how a class outside this package clears its own per-run state. */
    public static void onReset(Runnable reset) {
        RESETS.add(reset);
    }

    /** Whether another run came before this one in this client. */
    public static boolean reused() {
        return at > 0;
    }

    /** Before every test class; the client's first call keeps what a fresh client looks like. */
    public static void before(ClientGameTestContext context) {
        if (RUNS.size() < 2) {
            return;
        }
        ctx = context;
        if (freshFiles != null) {
            return;
        }
        runStart = System.currentTimeMillis();
        try {
            freshFiles = files(SETTINGS, RECORDS);
            freshProperties = properties();
            // What a load does only once (add a default file, mark a setting as carried over) is behind every run, the first too.
            settings();
            reload();
            freshSettings = settings();
            put(freshFiles, SETTINGS, RECORDS);
            idleSettings = settings();
            put(freshFiles, SETTINGS, RECORDS);
            freshThreads = Thread.getAllStackTraces().size();
        } catch (Exception e) {
            System.out.println("[chain] one run only, no fresh state to go back to: " + e);
            freshSettings = null;
            noFresh += ": " + e;
        }
    }

    /** After a run's verdict: files its result, and returns true when this client is clean and ready for the next filter. */
    public static boolean next() {
        if (RUNS.isEmpty()) {
            return false;
        }
        Run run = RUNS.get(at);
        // Some cases file a SKIP row whatever the filter is.
        int rows = (int) Report.rows().stream().filter(r -> !"SKIP".equals(r.status())).count();
        boolean failed = SuiteVerdict.anyFailed() || rows == 0;
        double seconds = (System.currentTimeMillis() - runStart) / 1000.0;
        List<String> leaked = new ArrayList<>();
        String stop = at + 1 == RUNS.size() ? "last filter" : failed ? "a case failed" : reset(leaked);
        file(run, rows, failed, seconds, leaked, stop);
        System.out.println("[chain] run " + run.index() + " (" + run.filter() + ") " + (failed ? "FAILED" : "passed") + " in "
                + seconds + " s" + (leaked.isEmpty() ? "" : ", left changed: " + leaked)
                + (stop.isEmpty() ? "" : "; this client ends: " + stop));
        if (!stop.isEmpty()) {
            return false;
        }
        SuiteVerdict.reset();
        Report.reset();
        Coverage.reset();
        ModGate.reset();
        RESETS.forEach(Runnable::run);
        at++;
        System.setProperty("testkit.scenario", RUNS.get(at).filter());
        System.out.println("[chain] run " + RUNS.get(at).index() + " (" + RUNS.get(at).filter() + ") starts in the same client");
        runStart = System.currentTimeMillis();
        return true;
    }

    /** Puts a fresh client's state back and checks that it took: "" when it did, else why this client may not run again. */
    private static String reset(List<String> leaked) {
        if (at + 1 >= MAX_RUNS) {
            return MAX_RUNS + " runs in one client";
        }
        if (System.currentTimeMillis() - CLIENT_START > MAX_MS) {
            return "the client is over " + MAX_MS / 60_000 + " min old";
        }
        if (freshSettings == null) {
            return noFresh;
        }
        if (ProcessHandle.current().children().anyMatch(p -> p.info().command().orElse("").matches("(?i).*javaw?(\\.exe)?"))) {
            return "a server this run started is still running";
        }
        try {
            Map<String, byte[]> records = files(RECORDS);
            leaked.addAll(differences(idleSettings, settings()));
            List<String> kept = differences(only(freshFiles, RECORDS), records);
            // Every setting file, not only the few a fresh client has: a load() without a file may leave memory as it is.
            put(freshSettings, SETTINGS);
            reload();
            List<String> left = differences(freshSettings, settings());
            put(freshFiles, SETTINGS, RECORDS);
            leaked.addAll(kept);
            if (!left.isEmpty()) {
                return "settings did not go back: " + left;
            }
            // A record the mod holds in memory outlives its file.
            if (!kept.isEmpty()) {
                return "records changed: " + kept;
            }
        } catch (Exception e) {
            return "the reset failed: " + e;
        }
        Map<String, String> now = properties();
        now.keySet().stream().filter(k -> !freshProperties.containsKey(k)).forEach(System::clearProperty);
        freshProperties.forEach(System::setProperty);
        ctx.setScreen(TitleScreen::new);
        ctx.waitTicks(2);
        System.gc();
        Runtime vm = Runtime.getRuntime();
        long usedMb = (vm.totalMemory() - vm.freeMemory()) >> 20;
        if (usedMb > (vm.maxMemory() >> 20) * MAX_HEAP) {
            return "the heap holds " + usedMb + " MB after a collection";
        }
        int threads = Thread.getAllStackTraces().size() - freshThreads;
        return threads > MAX_NEW_THREADS ? threads + " more threads than a fresh client" : "";
    }

    /** The setting files as the mod writes them now from memory. */
    private static Map<String, byte[]> settings() throws Exception {
        onClient(() -> {
            for (Object name : (List<?>) mod("profiles.BlankProfile", "configClassNames").invoke(null)) {
                Class<?> cls = Class.forName((String) name);
                Object config = mod(cls, "getInstance").invoke(null);
                if (config != null) {
                    mod(cls, "save").invoke(config);
                }
            }
        });
        return files(SETTINGS);
    }

    /** Has the mod load every setting file, as a profile switch does. */
    private static void reload() throws Exception {
        onClient(() -> mod("profiles.ProfileManager", "reloadAllConfigs").invoke(null));
    }

    private interface Step {
        void run() throws Exception;
    }

    /** Runs {@code step} on the client thread, then waits for the mod's writer thread. */
    private static void onClient(Step step) throws Exception {
        ctx.runOnClient(mc -> step.run());
        mod("shared.SharedWriter", "drain", long.class).invoke(null, 5_000L);
    }

    private static Method mod(String cls, String name, Class<?>... args) throws Exception {
        return mod(Class.forName(Coverage.ROOT + cls), name, args);
    }

    private static Method mod(Class<?> cls, String name, Class<?>... args) throws Exception {
        Method m;
        try {
            m = cls.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            m = cls.getDeclaredMethod(name, args);
        }
        m.setAccessible(true);
        return m;
    }

    /** Relative path to content of every file under {@code dirs}; lock files and download caches are left out. */
    private static Map<String, byte[]> files(String... dirs) throws IOException {
        Map<String, byte[]> out = new TreeMap<>();
        for (String dir : dirs) {
            if (!Files.isDirectory(Path.of(dir))) {
                continue;
            }
            List<Path> found;
            try (Stream<Path> walk = Files.walk(Path.of(dir))) {
                found = walk.filter(Files::isRegularFile).toList();
            }
            for (Path p : found) {
                String name = p.toString().replace('\\', '/');
                if (!name.endsWith(".lock") && !name.startsWith(RECORDS + "/theme-assets/") && !ANY_RUN_WRITES.contains(name)) {
                    out.put(name, Files.readAllBytes(p));
                }
            }
        }
        return out;
    }

    private static Map<String, byte[]> only(Map<String, byte[]> all, String dir) {
        Map<String, byte[]> out = new TreeMap<>(all);
        out.keySet().removeIf(k -> !k.startsWith(dir + "/"));
        return out;
    }

    private static void put(Map<String, byte[]> want, String... dirs) throws IOException {
        Map<String, byte[]> now = files(dirs);
        for (String extra : now.keySet()) {
            if (!want.containsKey(extra)) {
                Files.delete(Path.of(extra));
            }
        }
        for (Map.Entry<String, byte[]> e : want.entrySet()) {
            if (Arrays.stream(dirs).anyMatch(d -> e.getKey().startsWith(d + "/")) && !Arrays.equals(e.getValue(), now.get(e.getKey()))) {
                Files.createDirectories(Path.of(e.getKey()).getParent());
                Files.write(Path.of(e.getKey()), e.getValue());
            }
        }
    }

    private static List<String> differences(Map<String, byte[]> a, Map<String, byte[]> b) {
        Set<String> names = new java.util.TreeSet<>(a.keySet());
        names.addAll(b.keySet());
        return names.stream().filter(n -> !Arrays.equals(a.get(n), b.get(n))).map(n -> n.substring(n.lastIndexOf('/') + 1)).toList();
    }

    /** The system properties cases set: the mod's test hooks and the harness's own. */
    private static Map<String, String> properties() {
        Map<String, String> out = new TreeMap<>();
        System.getProperties().stringPropertyNames().stream().filter(k -> k.startsWith("killer560") || k.startsWith("testkit."))
                .forEach(k -> out.put(k, System.getProperty(k)));
        return out;
    }

    /** {@code <n>/report} (this run's own summary.md, cases/, screens/), the server console and {@code <n>/result.json}. */
    private static void file(Run run, int rows, boolean failed, double seconds, List<String> leaked, String stop) {
        Path dir = Path.of(System.getenv("TESTKIT_CHAIN")).resolveSibling(String.valueOf(run.index()));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("run", run.index());
        result.put("filter", run.filter());
        result.put("failed", failed);
        result.put("rows", rows);
        result.put("reused", reused());
        result.put("seconds", seconds);
        result.put("pid", ProcessHandle.current().pid());
        result.put("leaked", leaked);
        result.put("stop", stop);
        try {
            Path report = Report.dir();
            List<Path> all;
            try (Stream<Path> walk = Files.walk(report)) {
                all = walk.toList();
            }
            for (Path p : all) {
                Path to = dir.resolve("report").resolve(report.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(to);
                } else {
                    Files.move(p, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Path console = Path.of(System.getProperty("testkit.testserver.launch", "x")).resolveSibling("testserver-console.log");
            if (Files.exists(console)) {
                Files.copy(console, dir.resolve("testserver-console.log"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(dir.resolve("result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (IOException e) {
            // The script counts a run without a result as failed.
            System.out.println("[chain] could not file run " + run.index() + ": " + e);
        }
    }
}
