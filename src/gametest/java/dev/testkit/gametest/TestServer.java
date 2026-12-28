package dev.testkit.gametest;

import dev.testkit.harness.Speed;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * A real dedicated Minecraft server, with GrimAC on it, run as a <b>separate process</b> for the
 * duration of a scenario.
 *
 * <h2>Why a separate process</h2>
 * The obvious approach — the client gametest API's own {@code createServer()} — runs the server inside
 * the client's JVM, and that JVM is {@code EnvType.CLIENT}. In that environment the PacketEvents build
 * GrimAC bundles installs client-side hooks that are incomplete on 26.1.2:
 * {@code FabricPacketEventsAPIManagerFactory.getClientLazyPlayerManagerHolder()} returns null and the
 * client's own connection dies with <i>Invalid player data</i> the instant it joins. Its pre-launch
 * additionally calls {@code addAll} on the immutable list {@code FabricLoader.getEntrypoints} returns,
 * but only down the client branch. Neither happens in {@code EnvType.SERVER}. So the anticheat gets its
 * own process and the client stays clean — which is also how it runs in production, and therefore what
 * the test should be reproducing anyway.
 *
 * <p>The launch spec (java binary, classpath, main class, working directory) is written by Gradle's
 * {@code writeTestServerLaunch} task from loom's own {@code runTestServer} configuration, so this
 * replays exactly what {@code ./gradlew runTestServer} would do rather than guessing at a dev launch.
 */
public final class TestServer implements AutoCloseable {

    /** The server's whole console, mirrored here: a failed startup explains itself hundreds of lines
     * above wherever a tail happens to begin. */
    private static Path consoleLog = Path.of("testserver-console.log");
    private static Path world;

    /** Writes {@link #consoleLog}. Not the reader: an append can wait seconds for a busy disk, and the lines behind it
     * (the answer a case is waiting for) then reached {@link #log} after the case had given up. */
    private static final ExecutorService CONSOLE_FILE = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("anticheat-server-log-file").factory());

    /** Whether this client JVM has started a server yet, so the console log starts fresh once per run. */
    private static boolean startedOnce;

    static {
        dev.testkit.harness.ClientChain.onReset(() -> {
            startedOnce = false;
            seedWorldFrom(null, null);
            Scenario.acceptedFlag = null;
        });
    }

    /** Read from the staged {@code server.properties} on every start, so changing it there is all it takes. */
    private static int port = 25565;

    /** A saved world to start the next server on instead of a generated one, and where to spawn in it. */
    private static Path seedWorld;
    private static int[] seedSpawn;

    /** Long enough for a cold dev-classpath server with an anticheat on it. */
    private static final int START_TIMEOUT_SECONDS = 180;
    private static final int STOP_TIMEOUT_SECONDS = 30;
    /** No {@link #sync} gives up sooner: on a busy PC the server needs 15 s for the chunks of a first far arena. */
    private static final int MIN_SYNC_SECONDS = 60;

    /** Filter parts whose cases join a server: smoke, sessions, and the blink and breaker cases on GrimAC. */
    private static final java.util.regex.Pattern NEEDS_SERVER = java.util.regex.Pattern.compile(
            "(^|,)(00-)?smoke(,|$)|00-smoke|-session(?![a-z])"
                    + "|(^|,)\\d*-?(same-(burst|breaker)|blink(?!-(legit|release|tab|ui))|breaker-(aura(?!-modscreen)|walkpast|floor))");

    /** Started while the client boots, see {@link #startEarly}. */
    private static TestServer early;
    /** Closed by a case that called {@link #leaveUp}, and still running. */
    private static TestServer spare;
    private static final int SPARE_MILLIS = 15_000;
    /** How long the player of the case before may take to leave. */
    private static final int LEAVE_MILLIS = 10_000;

    private final Process process;
    private final CountDownLatch ready = new CountDownLatch(1);
    private boolean staysUp;
    /** The commands that empty the boxes this server was told to fill. */
    private final List<String> undo = new ArrayList<>();
    private final Writer console;
    private final Thread reader = new Thread(this::pump, "anticheat-server-log");
    private final List<String> log = new ArrayList<>();
    private int marked;
    private int syncCounter;

    private TestServer(Process process) {
        this.process = process;
        this.console = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
    }

    /**
     * Where the client should connect: the {@code server-port} in the staged {@code server.properties}, 25565
     * unless it says otherwise. Change it there if something else on the machine holds 25565 — a server of
     * your own, or a second checkout running its suite at the same time.
     */
    public static String address() {
        return "localhost:" + port;
    }

    /**
     * The Hx RPC bridge's loopback port: {@code -Dtestkit.hx.port}, which build.gradle sets to the server port + 5 in
     * both JVMs. Falls back to the server port + 5 for a client launched some other way.
     */
    public static int hxPort() {
        return Integer.getInteger("testkit.hx.port", port + 5);
    }

    /** The server port this checkout's server uses (read from its server.properties at each start). */
    public static int port() {
        return port;
    }

    /**
     * Start the <b>next</b> server on a copy of a saved world instead of a generated one — a map you built,
     * or one downloaded from the server your mod is meant for. Consumed by the next {@link #start}, so a
     * scenario sets it after {@code Scenario.skip(name)} has said it runs, right before {@code Scenario.run},
     * and clears it ({@code null, null}) in a {@code finally}: a seed left behind by a scenario that was
     * skipped would otherwise start the scenario after it on the wrong world.
     *
     * <p>The copy takes {@code level.dat}, {@code data/} (which on 26.1.2 holds the world generator settings)
     * and {@code dimensions/} (the region files), and leaves out the session lock, the player data, the legacy
     * folders and the saved entities and points of interest: a scenario spawns what it needs. The server's
     * world is wiped before the copy as always, so the save itself is never touched.
     *
     * @param save  the save folder, or null to clear
     * @param spawn where to put the world spawn once the server is up, or null to keep the save's own — which
     *              is wherever the save happened to be made from, often over nothing, and a player who joins
     *              there falls until the scenario's first teleport
     */
    public static void seedWorldFrom(Path save, int[] spawn) {
        seedWorld = save;
        seedSpawn = spawn;
    }

    /**
     * The save named by {@code -Pworld=<name>}: a folder under {@link #savesDir()}, or an absolute path.
     * Null when no {@code -Pworld} was given, so a scenario can fall back to a default of its own.
     */
    public static Path worldFromProperty() {
        String world = System.getProperty("testkit.world", "");
        if (world.isBlank()) {
            return null;
        }
        Path given = Path.of(world);
        return given.isAbsolute() ? given : savesDir().resolve(world);
    }

    /** Where saved worlds live: {@code run/saves}, next to the staged server's own {@code run/testserver}. */
    public static Path savesDir() {
        String spec = System.getProperty("testkit.testserver.launch");
        if (spec == null) {
            return Path.of("run", "saves");
        }
        Properties props = new Properties();
        try (var in = Files.newInputStream(Path.of(spec))) {
            props.load(in);
        } catch (IOException e) {
            return Path.of("run", "saves");
        }
        String dir = props.getProperty("dir");
        return dir == null ? Path.of("run", "saves") : Path.of(dir).resolveSibling("saves");
    }

    /**
     * The preLaunch entrypoint: when the filter is sure to need a server, the first one loads beside the client instead of
     * after it. It holds before its first tick (the server's MixinHoldFirstTick) until {@link #start} takes it, so the case
     * finds a server as fresh as one started for it.
     */
    public static void startEarly() {
        String filter = System.getProperty("testkit.scenario", "");
        if (System.getProperty("testkit.testserver.launch") == null || dev.testkit.harness.ScenarioList.active()
                || !(filter.isBlank() || NEEDS_SERVER.matcher(filter).find())) {
            return;
        }
        try {
            early = launch(null, null, true);
        } catch (RuntimeException | Error e) {
            // The case starts one of its own, and reports what is wrong if that fails too.
            System.out.println("[anticheat] no server ahead of the first case: " + e);
        }
    }

    /**
     * Launch the server and block until it reports itself ready.
     *
     * @throws AssertionError if it never becomes ready — with the tail of its log, because a server
     *                        that failed to start is a mod-loading problem and the reason is in there
     */
    public static TestServer start() {
        Speed.real();
        Path seed = seedWorld;
        int[] spawn = seedSpawn;
        seedWorld = null;
        seedSpawn = null;
        TestServer left = takeSpare();
        if (left != null && seed == null && left.emptied()) {
            System.out.println("[anticheat] test server ready on " + address() + ", the last case's");
            return left;
        }
        if (left != null) {
            left.close();
        }
        TestServer server = early;
        early = null;
        boolean ahead = server != null && seed == null && server.process.isAlive();
        if (ahead) {
            server.command("testkit ping go"); // any line ends its hold
        } else {
            if (server != null) {
                // It died, or this case wants another world: both need the run folder to themselves.
                // Not onExit().join(): the JDK's "process reaper" thread completes it, and when that thread dies (seen:
                // StackOverflowError in it) the join never returns and the run hangs until its watchdog.
                try {
                    server.process.destroyForcibly().waitFor(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            server = launch(seed, null, false);
        }
        for (int attempt = 1; !server.awaitReady(attempt < 3); attempt++) {
            server = launch(seed, "failed to bind (attempt " + attempt + ")", false);
        }
        System.out.println("[anticheat] test server ready on " + address() + (ahead ? ", started with the client" : ""));
        if (seed != null) {
            System.out.println("[anticheat] world seeded from " + seed.getFileName());
            if (spawn != null) {
                // Before the client joins: the join puts a new player at the world spawn.
                server.command("setworldspawn " + spawn[0] + " " + spawn[1] + " " + spawn[2]);
                server.sync(30);
            }
        }
        return server;
    }

    /**
     * Stage the world and the configuration and start the process, without waiting for it.
     *
     * @param portTaken why the port must move, or null to move it only when something holds it
     * @param hold      load everything, then wait for the first console line before the first tick
     */
    private static TestServer launch(Path seed, String portTaken, boolean hold) {
        String spec = System.getProperty("testkit.testserver.launch");
        if (spec == null) {
            throw new AssertionError("No test server launch spec. Run via Gradle so writeTestServerLaunch "
                    + "has produced one, or pass -Dtestkit.testserver.launch=<file>.");
        }
        Properties props = new Properties();
        try (var in = Files.newInputStream(Path.of(spec))) {
            props.load(in);
        } catch (IOException e) {
            throw new AssertionError("Could not read the test server launch spec at " + spec, e);
        }

        // Beside the launch spec, i.e. in the project's build directory -- the client's working
        // directory is its own run folder, which is not where anyone goes looking.
        consoleLog = Path.of(spec).resolveSibling("testserver-console.log");
        if (!startedOnce) {
            // One file per run, every scenario's server appended in order. Never truncated, it grew by every
            // run ever made on the machine, and the lines worth reading sat under all of them.
            startedOnce = true;
            try {
                Files.deleteIfExists(consoleLog);
            } catch (IOException ignored) {
                // an old log left in place is only untidy
            }
        }

        List<String> command = new ArrayList<>();
        command.add(props.getProperty("java"));
        command.addAll(split(props.getProperty("jvmArgs")));
        command.add("-cp");
        command.add(props.getProperty("classpath"));
        command.add(props.getProperty("main"));
        command.addAll(split(props.getProperty("args")));
        command.add("nogui");
        command.add(1, "-Dtestkit.client=" + ProcessHandle.current().pid());
        if (hold) {
            command.add(1, "-Dtestkit.hold=true");
        }

        File dir = new File(props.getProperty("dir"));
        world = dir.toPath().resolve("world");
        dir.mkdirs();
        wipeWorld(dir);
        if (seed != null) {
            copyWorld(seed, world);
        }
        enableVerboseToConsole(dir);
        port = readPortAndStayOffline(dir);
        // A port moved by an earlier start of this run lives on in server.properties; the launch spec still holds the
        // old bridge port, so the bridge follows server.properties on every start.
        pointHx(command, port);
        // lanedoctor-1115: on 11-15, 31 lane runs lost whole sessions to "exited with code 0 before it was ready", every
        // one a FAILED TO BIND: another checkout's server held this checkout's port (two checkouts picked the same port
        // within a minute; the port is chosen when Gradle configures, a minute or more before the server binds). A taken
        // port is now moved here, right before the bind, and a bind failure retries on a new port.
        if (portTaken == null && !portsFree(port)) {
            portTaken = "is taken before the start";
        }
        if (portTaken != null) {
            movePort(dir, command, portTaken);
        }
        try {
            TestServer server = new TestServer(new ProcessBuilder(command)
                    .directory(dir)
                    .redirectErrorStream(true)
                    .start());
            server.reader.setDaemon(true);
            server.reader.start();
            return server;
        } catch (IOException e) {
            throw new AssertionError("Could not start the anticheat test server", e);
        }
    }

    /** Block until the server takes players. False when its port was taken and {@code retry} allows another go. */
    private boolean awaitReady(boolean retry) {
        // Polled rather than one long await, because a server that dies during startup never signals
        // readiness and the useful information is its own output. Counting down when the stream closes
        // would be worse than useless: it makes a dead server report itself ready, and the client then
        // fails with a bare "connection refused" that says nothing about the real cause.
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(START_TIMEOUT_SECONDS);
            while (!ready.await(500, TimeUnit.MILLISECONDS)) {
                if (!process.isAlive()) {
                    reader.join(2000);
                    boolean bindFailed = logContains("FAILED TO BIND");
                    if (bindFailed && retry) {
                        return false;
                    }
                    String hint = bindFailed
                            ? "Port " + port + " is taken — another server, or another checkout running its "
                                    + "suite. Stop it, or change server-port in run/testserver/server.properties.\n"
                            : "";
                    throw new AssertionError("Anticheat test server exited with code "
                            + process.exitValue() + " before it was ready:\n" + hint + tail(25));
                }
                if (System.nanoTime() > deadline) {
                    close();
                    throw new AssertionError("Anticheat test server did not start within "
                            + START_TIMEOUT_SECONDS + "s:\n" + tail(25));
                }
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            close();
            throw new AssertionError("Interrupted waiting for the anticheat test server", e);
        }
    }

    /** Copy a saved world into the server's world folder. See {@link #seedWorldFrom} for what is left out. */
    private static void copyWorld(Path save, Path world) {
        if (!Files.isRegularFile(save.resolve("level.dat"))) {
            throw new AssertionError("No level.dat in the saved world at " + save.toAbsolutePath());
        }
        try (var walk = Files.walk(save)) {
            for (Path source : (Iterable<Path>) walk::iterator) {
                Path relative = save.relativize(source);
                if (relative.getNameCount() == 0 || !worthCopying(relative)) {
                    continue;
                }
                Path target = world.resolve(relative.toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target);
                }
            }
        } catch (IOException e) {
            throw new AssertionError("Could not copy the saved world " + save + " into " + world, e);
        }
    }

    /** Only what the server needs to stand the world up: the level, its data, and the region files. */
    private static boolean worthCopying(Path relative) {
        String first = relative.getName(0).toString();
        if (!(first.equals("level.dat") || first.equals("data") || first.equals("dimensions"))) {
            return false;
        }
        for (Path part : relative) {
            String name = part.toString();
            if (name.equals("entities") || name.equals("poi") || name.endsWith(".dat_old")) {
                return false;
            }
        }
        return true;
    }

    /**
     * Read the port from the staged {@code server.properties}, and put {@code online-mode} and
     * {@code enforce-secure-profile} back to false if anything turned them on.
     *
     * <p>The gametest client has no Mojang session, so an online-mode server cannot complete its login: the
     * connection arrives and drops a second later, and the only thing either side logs is the client's
     * {@code Failed to retrieve profile key pair} — which also appears on healthy runs. Every scenario then
     * fails at the connect, with nothing pointing at the file. The server rewrites the file on every start, so
     * one hand edit, or one manual {@code runTestServer} with the setting changed, breaks every run after it.
     * Put back here, where it is cheap, rather than diagnosed later.
     */
    private boolean logContains(String text) {
        synchronized (log) {
            return log.stream().anyMatch(l -> l.contains(text));
        }
    }

    /** The server port and its Hx bridge (+5) can both be bound right now (the client's own fake HTTP holds +6). */
    private static boolean portsFree(int p) {
        for (int q : new int[]{p, p + 5}) {
            try (java.net.ServerSocket s = new java.net.ServerSocket()) {
                s.setReuseAddress(false);
                s.bind(new java.net.InetSocketAddress(q));
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }

    /**
     * Moves this checkout's server to a free port in build.gradle's range (26000-26899, step 10), claimed in the same
     * locked registry build.gradle uses, and points server.properties, the server's -Dtestkit.hx.port and this
     * client's testkit.hx.port at it.
     */
    private static void movePort(File dir, List<String> command, String why) {
        File root = dir.getAbsoluteFile().getParentFile().getParentFile();
        String myKey = root.getAbsolutePath().replace('\\', '/');
        File registry = new File(System.getProperty("user.home"), "killer560s-mod-logs/testkit-ports.txt");
        int old = port;
        int chosen = -1;
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(
                new File(registry.getParentFile(), "testkit-ports.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             java.nio.channels.FileLock ignored = ch.lock()) {
            java.util.Map<Integer, String> owners = new java.util.LinkedHashMap<>();
            if (registry.isFile()) {
                for (String l : Files.readAllLines(registry.toPath(), StandardCharsets.UTF_8)) {
                    String[] parts = l.split("\t", 2);
                    if (parts.length == 2 && parts[0].matches("\\d+")
                            && (parts[1].equals(myKey) || new File(parts[1]).isDirectory())) {
                        owners.put(Integer.parseInt(parts[0]), parts[1]);
                    }
                }
            }
            // build.gradle's slots plus its overflow (26000-29990, step 10). An unowned free port first; with every slot
            // registered (lane checkouts pile up), any port free right now, since the bind follows within seconds.
            int start = Math.floorMod(old - 26000 + 10, 4000);
            for (int pass = 0; pass < 2 && chosen < 0; pass++) {
                for (int i = 0; i < 400 && chosen < 0; i++) {
                    int p = 26000 + Math.floorMod(start + 10 * i, 4000);
                    String owner = owners.get(p);
                    if (p != old && (pass == 1 || owner == null || owner.equals(myKey)) && portsFree(p)) {
                        chosen = p;
                    }
                }
            }
            if (chosen < 0) {
                throw new AssertionError("Port " + old + " " + why + " and no free test server port is left in 26000-29999");
            }
            owners.values().removeIf(myKey::equals);
            owners.put(chosen, myKey);
            StringBuilder sb = new StringBuilder();
            owners.forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
            Files.writeString(registry.toPath(), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("Port " + old + " " + why + "; could not claim another", e);
        }
        Path file = dir.toPath().resolve("server.properties");
        try {
            String text = Files.readString(file, StandardCharsets.ISO_8859_1);
            text = text.replaceAll("(?m)^server-port=.*$", "server-port=" + chosen)
                    .replaceAll("(?m)^query\\.port=.*$", "query.port=" + chosen);
            Files.writeString(file, text, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new AssertionError("Could not move the server port in " + file, e);
        }
        pointHx(command, chosen);
        port = chosen;
        System.out.println("[anticheat] port " + old + " " + why + "; moved this checkout's server to " + chosen
                + " (Hx bridge " + (chosen + 5) + ")");
    }

    /** The server's -Dtestkit.hx.port and this client's testkit.hx.port follow the server port (+5). */
    private static void pointHx(List<String> command, int serverPort) {
        String hx = "-Dtestkit.hx.port=" + (serverPort + 5);
        command.replaceAll(a -> a.startsWith("-Dtestkit.hx.port=") ? hx : a);
        if (!command.contains(hx)) {
            command.add(1, hx);
        }
        System.setProperty("testkit.hx.port", Integer.toString(serverPort + 5));
    }

    private static int readPortAndStayOffline(File dir) {
        Path file = dir.toPath().resolve("server.properties");
        if (!Files.isRegularFile(file)) {
            return 25565;
        }
        try {
            String text = Files.readString(file, StandardCharsets.ISO_8859_1);
            String patched = text;
            for (String key : new String[]{"online-mode", "enforce-secure-profile"}) {
                String next = patched.replaceAll("(?m)^" + key + "=true", key + "=false");
                if (!next.equals(patched)) {
                    System.out.println("[anticheat] server.properties had " + key + "=true; set it back to false");
                }
                patched = next;
            }
            if (!patched.equals(text)) {
                Files.writeString(file, patched, StandardCharsets.ISO_8859_1);
            }
            Properties props = new Properties();
            try (var in = Files.newInputStream(file)) {
                props.load(in);
            }
            return Integer.parseInt(props.getProperty("server-port", "25565").trim());
        } catch (IOException | NumberFormatException e) {
            throw new AssertionError("Could not read " + file, e);
        }
    }

    /**
     * Delete the saved world so every scenario starts on untouched ground.
     *
     * <p>Scenarios each get their own server process but shared one world folder, so whatever the last
     * one built was still standing when the next one arrived. That is how a scaffold run scored
     * "bridged=812, placed=0": the 812 was the previous scenario's arena platform, the module had
     * nothing to bridge over because the ground was already solid, and the barrier walls penned it in.
     * Player data goes too, which is also how a fake player from an earlier run stops coming back.
     */
    private static void wipeWorld(File dir) {
        for (String name : new String[]{"world", "world_nether", "world_the_end"}) {
            File world = new File(dir, name);
            if (world.exists()) {
                deleteTree(world);
            }
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        if (!file.delete()) {
            file.deleteOnExit();
        }
    }

    /**
     * Point GrimAC's verbose output at the server console.
     *
     * <p>Without this the harness cannot see check output at all, and every scenario reports clean — the
     * positive control catches it, but only if someone runs it. The config does not exist until the
     * server has started once, so a fresh clone would otherwise need a throwaway run before any result
     * meant anything. Patching here rather than in the build means it self-heals: whatever state the
     * config is in when a scenario starts, verbose is on by the time the server launches.
     *
     * <p>Console rather than chat because the alternative is granting the test player the alerts
     * permission, and a player with permissions is a player GrimAC treats as EXEMPT.
     */
    private static void enableVerboseToConsole(File dir) {
        File config = new File(dir, "config/GrimAC/config.yml");
        try {
            if (!config.exists()) {
                // First run on this machine: seed the one setting we need. Grim fills in every other key
                // with its defaults on load and rewrites the file.
                config.getParentFile().mkdirs();
                Files.writeString(config.toPath(),
                        "# Seeded by the anticheat test kit; GrimAC fills in the rest on first load."
                                + System.lineSeparator()
                                + "verbose:" + System.lineSeparator()
                                + "    print-to-console: true" + System.lineSeparator(),
                        StandardCharsets.UTF_8);
                return;
            }
            String text = Files.readString(config.toPath(), StandardCharsets.UTF_8);
            String patched = text.replaceAll(
                    "(?m)^(verbose:\\s*\\R(?:\\s*#.*\\R)*\\s*print-to-console:\\s*)false", "$1true");
            if (!patched.equals(text)) {
                Files.writeString(config.toPath(), patched, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new AssertionError("Could not enable anticheat verbose output at " + config, e);
        }
    }

    private void pump() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                synchronized (log) {
                    log.add(line);
                }
                // Mirrored to a file as well: the useful part of a failed startup is usually hundreds
                // of lines above wherever the tail happens to start.
                String text = line + System.lineSeparator();
                CONSOLE_FILE.execute(() -> {
                    try {
                        Files.writeString(consoleLog, text,
                                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (IOException ignored) {
                        // logging must never be the reason a test fails
                    }
                });
                // The companion mod prints this in its first tick; a login at vanilla's "Done" is still turned away.
                if (line.contains("[testkit] taking players")) {
                    ready.countDown();
                }
            }
        } catch (IOException ignored) {
            // the process died; start() notices via isAlive and reports its tail
        }
    }

    /**
     * Block until the server has processed everything sent so far.
     *
     * <p>Commands are handled in order, so a sentinel that replies proves the queue ahead of it is done.
     * This is the only reliable way to know a map has finished building: waiting a fixed number of ticks
     * is a race that a large fill loses, and losing it means a scenario measures a player standing on
     * whatever the world generated instead of on the map.
     */
    public void sync(int timeoutSeconds) {
        sync(timeoutSeconds, null);
    }

    /**
     * {@link #sync(int)} that runs {@code betweenPolls} (a client tick) instead of sleeping. simstreak-1123: a blocking sync
     * freezes the lockstep client, and while a long command queue runs (ee3route's 1563 fills, 2-3 s) it sends no movement
     * at all; repeated each run, experimental GrimAC flagged NegativeTimer -3.9 s. No real client stops ticking for seconds.
     */
    public void sync(int timeoutSeconds, Runnable betweenPolls) {
        String token = "sync" + (++syncCounter);
        command("testkit ping " + token);
        int limit = Math.max(timeoutSeconds, MIN_SYNC_SECONDS);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(limit);
        while (System.nanoTime() < deadline && process.isAlive()) {
            if (logged("pong " + token)) {
                return;
            }
            if (betweenPolls != null) {
                betweenPolls.run();
                continue;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError((process.isAlive() ? "Server did not finish its command queue within " + limit
                + "s" : "Server process ended before it finished its command queue") + " — the map may be half-built:"
                + System.lineSeparator() + tail(15));
    }

    /** Run a command on the server console, as the console. */
    public void command(String command) {
        if (command.startsWith("testkit fill ")) {
            undo.add(command.substring(0, command.lastIndexOf(' ')) + " minecraft:air");
        }
        try {
            console.write(command);
            console.write("\n");
            console.flush();
        } catch (IOException e) {
            throw new AssertionError("Could not send '" + command + "' to the test server", e);
        }
    }

    /**
     * Draw a line under the console output so far. {@link #since()} reports only what came after, which
     * is how a scenario measures its own body rather than everything since the server booted.
     */
    public void mark() {
        synchronized (log) {
            marked = log.size();
        }
    }

    /** How many lines since the last {@link #mark()} contain {@code needle}. */
    public int countSince(String needle) {
        int count = 0;
        for (String line : since()) {
            if (line.contains(needle)) {
                count++;
            }
        }
        return count;
    }

    /** Server output since the last {@link #mark()}. */
    public List<String> since() {
        synchronized (log) {
            return new ArrayList<>(log.subList(Math.min(marked, log.size()), log.size()));
        }
    }

    /** The last {@code lines} lines of server output — the first place to look when a scenario breaks. */
    public String tail(int lines) {
        synchronized (log) {
            int from = Math.max(0, log.size() - lines);
            return String.join("\n", log.subList(from, log.size()));
        }
    }

    /** Whether the server printed anything matching {@code needle} — for asserting on its own log. */
    public boolean logged(String needle) {
        synchronized (log) {
            for (String line : log) {
                if (line.contains(needle)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void close() {
        if (!process.isAlive()) {
            return;
        }
        if (staysUp) {
            staysUp = false;
            mark();
            synchronized (TestServer.class) {
                spare = this;
            }
            Thread end = new Thread(this::endSpare, "testkit-spare-server");
            end.setDaemon(true);
            end.start();
            return;
        }
        try {
            command("stop");
            if (!process.waitFor(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        } catch (AssertionError e) {
            process.destroyForcibly();
        }
    }

    /**
     * For a case that changed nothing on this server but its own player and boxes of air it filled: {@link #close} hands it to
     * the next {@link #start}, which takes it instead of starting one (13 s and more). With no such start soon after, it ends.
     */
    public void leaveUp() {
        staysUp = true;
    }

    /** Whether {@link #close} left this server running for the next case. */
    boolean leftUp() {
        synchronized (TestServer.class) {
            return spare == this;
        }
    }

    /** After {@link #leaveUp}: takes out what that case built and all that was kept of its player. False when that cannot be done. */
    private boolean emptied() {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LEAVE_MILLIS);
        while (countSince(" left the game") == 0) {
            if (!process.isAlive() || System.nanoTime() > end) {
                return false;
            }
            LockSupport.parkNanos(20_000_000L);
        }
        List.copyOf(undo).forEach(this::command);
        undo.clear();
        sync(30); // he is saved in the tick he leaves in, so that is done too
        for (File kind : folder(world.resolve("players"))) {
            for (File file : folder(kind.toPath())) {
                file.delete();
            }
        }
        return true;
    }

    private static File[] folder(Path path) {
        File[] files = path.toFile().listFiles();
        return files == null ? new File[0] : files;
    }

    private static synchronized TestServer takeSpare() {
        TestServer left = spare;
        spare = null;
        return left;
    }

    private void endSpare() {
        try {
            Thread.sleep(SPARE_MILLIS);
        } catch (InterruptedException e) {
            return;
        }
        synchronized (TestServer.class) { // the next server needs the run folder, so its start waits for this end
            if (spare == this) {
                spare = null;
                close();
            }
        }
    }

    private static List<String> split(String packed) {
        List<String> out = new ArrayList<>();
        if (packed == null || packed.isEmpty()) {
            return out;
        }
        for (String part : packed.split("\u0000")) {
            if (!part.isEmpty()) {
                out.add(part);
            }
        }
        return out;
    }
}
