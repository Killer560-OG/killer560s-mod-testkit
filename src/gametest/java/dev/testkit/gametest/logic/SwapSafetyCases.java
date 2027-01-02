package dev.testkit.gametest.logic;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.event.Event;
import com.sun.jdi.event.EventSet;
import com.sun.jdi.event.MethodExitEvent;
import com.sun.jdi.event.VMDeathEvent;
import com.sun.jdi.event.VMDisconnectEvent;
import com.sun.jdi.request.EventRequest;
import com.sun.jdi.request.MethodExitRequest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The installer must never leave mods/ without the mod, and a bug report carries its logs.
 *
 * <pre>
 * 0101-logic-swap-killed     the real installer, killed (as a shutdown would) after each of its file writes and moves:
 *                            mods/ holds exactly one whole mod jar every time, same name and new name
 * 0101-logic-swap-removed    the new jar deleted or emptied right after the swap: the previous jar comes back, once
 * 0101-logic-report-updater  the report zip has swap.log, swap-helper-out.log, the records and the mod files listed,
 *                            the home folder masked, a long log cut to its newest end
 * </pre>
 */
final class SwapSafetyCases {

    private static final String MAIN = "com.killer560.hub.autoupdate.SwapHelper";

    private SwapSafetyCases() {
    }

    static void run(ClientGameTestContext ctx) {
        LogicCase.runOffClient(ctx, "0101-logic-swap-killed", SwapSafetyCases::killed);
        LogicCase.runOffClient(ctx, "0101-logic-swap-removed", SwapSafetyCases::removed);
        LogicCase.runOffClient(ctx, "0101-logic-report-updater", SwapSafetyCases::report);
    }

    private record Swap(Path mods, Path staging, Path oldJar, Path newJar, byte[] oldBytes, byte[] newBytes) {

        static Swap in(Path root, boolean renamed) throws IOException {
            Path mods = Files.createDirectories(root.resolve("mods"));
            Path staging = Files.createDirectories(root.resolve("staging"));
            byte[] oldBytes = new byte[200_000];
            byte[] newBytes = new byte[200_000];
            new Random(1).nextBytes(oldBytes);
            new Random(2).nextBytes(newBytes);
            Path oldJar = mods.resolve("killer560smod-1.1.0-26.3-cheat.jar");
            Path newJar = staging.resolve(renamed ? "killer560smod-1.2.0-26.3-cheat.jar" : oldJar.getFileName().toString());
            Files.write(oldJar, oldBytes);
            Files.write(newJar, newBytes);
            Files.writeString(staging.resolve("staged.json"), "{}");
            return new Swap(mods, staging, oldJar, newJar, oldBytes, newBytes);
        }

        /** The mod jars in mods/, each as name=OLD, NEW or BROKEN. */
        List<String> jars() throws IOException {
            List<String> out = new ArrayList<>();
            for (String name : AutoUpdateCases.modJars(mods)) {
                byte[] b = Files.readAllBytes(mods.resolve(name));
                out.add(name + "=" + (Arrays.equals(b, oldBytes) ? "OLD" : Arrays.equals(b, newBytes) ? "NEW" : "BROKEN"));
            }
            return out;
        }

        boolean oneWholeJar() throws IOException {
            List<String> jars = jars();
            return jars.size() == 1 && !jars.get(0).endsWith("BROKEN");
        }

        /** The installer from the mod under test, its parent already gone. */
        Process start(Path classes, String... jvm) throws IOException {
            Path java = Path.of(ProcessHandle.current().info().command().orElse("java"));
            Path javaw = java.resolveSibling("javaw.exe");
            List<String> cmd = new ArrayList<>(List.of((Files.exists(javaw) ? javaw : java).toString()));
            cmd.addAll(List.of(jvm));
            cmd.addAll(List.of("-cp", classes.toString(), MAIN, "999999999", oldJar.toString(), newJar.toString(),
                    staging.toString(), AutoUpdateCases.sha(newBytes)));
            return new ProcessBuilder(cmd).redirectErrorStream(true).start();
        }
    }

    private static Path helperClasses(Path root) throws IOException {
        String rel = MAIN.replace('.', '/') + ".class";
        Path file = root.resolve("classes").resolve(rel);
        Files.createDirectories(file.getParent());
        try (InputStream in = Mod.cls("autoupdate.SwapHelper").getResourceAsStream("/" + rel)) {
            Files.write(file, in.readAllBytes());
        }
        return root.resolve("classes");
    }

    /** Runs the installer under a debugger and kills it as its n-th Files.write or Files.move returns. Null: it ended first. */
    private static String killAfter(Swap swap, Path classes, int n) throws Exception {
        Process p = swap.start(classes, "-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:0");
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String first = in.readLine();
            AttachingConnector socket = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                    .filter(c -> c.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
            Map<String, Connector.Argument> args = socket.defaultArguments();
            args.get("hostname").setValue("127.0.0.1");
            args.get("port").setValue(first.substring(first.lastIndexOf(' ') + 1).trim());
            VirtualMachine vm = socket.attach(args);
            Thread drain = new Thread(() -> in.lines().forEach(line -> { }));
            drain.setDaemon(true);
            drain.start();
            MethodExitRequest exits = vm.eventRequestManager().createMethodExitRequest();
            exits.addClassFilter("java.nio.file.Files");
            exits.setSuspendPolicy(EventRequest.SUSPEND_ALL);
            exits.enable();
            vm.resume();
            int seen = 0;
            while (true) {
                EventSet set = vm.eventQueue().remove(60_000);
                if (set == null) {
                    throw new AssertionError("no event from the installer for 60 s");
                }
                for (Event e : set) {
                    if (e instanceof MethodExitEvent exit) {
                        String method = exit.method().name();
                        if ((method.equals("write") || method.equals("move")) && ++seen == n) {
                            p.destroyForcibly().waitFor(30, TimeUnit.SECONDS);
                            return method;
                        }
                    } else if (e instanceof VMDeathEvent || e instanceof VMDisconnectEvent) {
                        return null;
                    }
                }
                set.resume();
            }
        } catch (VMDisconnectedException e) {
            return null;
        } finally {
            p.destroyForcibly();
        }
    }

    private record Kill(String step, List<String> jars, boolean oneWhole) {
    }

    /** Null and {@code over} set: the installer ended before its n-th step. */
    private static Kill kill(Path root, Path classes, int n, boolean renamed, AtomicBoolean over) throws Exception {
        Swap swap = Swap.in(root.resolve((renamed ? "r" : "s") + n), renamed);
        String step = killAfter(swap, classes, n);
        if (step == null) {
            over.set(true);
            return null;
        }
        return new Kill(step, swap.jars(), swap.oneWholeJar());
    }

    private static void killed(LogicCase c) throws Exception {
        Path root = AutoUpdateCases.tempDir("killed");
        try {
            Path classes = helperClasses(root);
            List<Callable<Kill>> runs = new ArrayList<>();
            AtomicBoolean[] ended = {new AtomicBoolean(), new AtomicBoolean()};
            for (int n = 1; n <= 20; n++) {
                for (int kind = 0; kind < 2; kind++) {
                    int step = n;
                    boolean renamed = kind == 1;
                    AtomicBoolean over = ended[kind];
                    runs.add(() -> over.get() ? null : kill(root, classes, step, renamed, over));
                }
            }
            // each kill has its own folder and installer, which mostly waits: side by side they take a fifth of the time
            List<Future<Kill>> results;
            try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
                results = pool.invokeAll(runs);
            }
            for (boolean renamed : new boolean[]{false, true}) {
                int kills = 0;
                boolean sawNew = false;
                List<String> bad = new ArrayList<>();
                for (int n = 1; n <= 20; n++) {
                    Kill kill = results.get((n - 1) * 2 + (renamed ? 1 : 0)).get();
                    if (kill == null) {
                        break;
                    }
                    kills++;
                    c.note((renamed ? "new name" : "same name") + ", killed after step " + n + " (" + kill.step + "): " + kill.jars);
                    sawNew |= kill.jars.stream().anyMatch(j -> j.endsWith("NEW"));
                    if (!kill.oneWhole) {
                        bad.add("step " + n + " (" + kill.step + "): " + kill.jars);
                    }
                }
                String what = renamed ? "new name" : "same name";
                c.check(what + ": it was killed at three steps or more, some after the swap", kills >= 3 && sawNew,
                        kills + " kills, new jar seen " + sawNew);
                c.check(what + ": one whole mod jar in mods/ after every kill", bad.isEmpty(), String.join("; ", bad));
            }
        } finally {
            AutoUpdateCases.deleteTree(root);
        }
    }

    private static void removed(LogicCase c) throws Exception {
        Path root = AutoUpdateCases.tempDir("removed");
        try {
            Path classes = helperClasses(root);
            for (String what : new String[]{"deleted", "emptied"}) {
                Swap swap = Swap.in(root.resolve(what), false);
                Process p = swap.start(classes);
                try {
                    BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    boolean acted = false;
                    while ((line = in.readLine()) != null) {
                        if (!acted && line.contains("swapped:")) {
                            acted = true;
                            if (what.equals("deleted")) {
                                Files.delete(swap.oldJar());
                            } else {
                                Files.write(swap.oldJar(), new byte[0]);
                            }
                        }
                    }
                    c.check(what + ": the installer swapped and the jar was then " + what, acted);
                    c.check(what + ": installer ended", p.waitFor(60, TimeUnit.SECONDS));
                } finally {
                    p.destroyForcibly();
                }
                String log = AutoUpdateCases.read(swap.staging().resolve("swap.log"));
                c.eq(what + ": the previous jar is back",
                        List.of("killer560smod-1.1.0-26.3-cheat.jar=OLD"), swap.jars());
                c.check(what + ": logged, restored once, exit 7", log.contains("putting the previous jar back")
                        && log.split("the previous jar is back", -1).length == 2 && log.contains("exit 7"), log);
                c.check(what + ": not recorded as installed", !Files.exists(swap.staging().resolve("installed.json")));
            }
        } finally {
            AutoUpdateCases.deleteTree(root);
        }
    }

    @SuppressWarnings("unchecked")
    private static void report(LogicCase c) throws Exception {
        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        Path mods = Files.createDirectories(FabricLoader.getInstance().getGameDir().resolve("mods"));
        Path marker = mods.resolve("killer560smod-0101-marker.jar.disabled");
        Files.createDirectories(staging);
        String[] names = {"swap.log", "swap-helper-out.log", "installed.json", "staged.json"};
        Map<Path, byte[]> before = new LinkedHashMap<>();
        for (String name : names) {
            Path f = staging.resolve(name);
            before.put(f, Files.exists(f) ? Files.readAllBytes(f) : null);
        }
        try {
            Files.writeString(marker, "12345");
            Files.writeString(staging.resolve("swap.log"), "oldest-line\n" + "x".repeat(200_000)
                    + "\nold C:\\Users\\zed-name\\curseforge\\mods\\a.jar newest-line\n");
            Files.writeString(staging.resolve("swap-helper-out.log"), "helper-output-line\n");
            Files.writeString(staging.resolve("installed.json"), "{\"commit\":\"planted-installed\"}");
            Files.writeString(staging.resolve("staged.json"), "{\"commit\":\"planted-staged\"}");
            Method collect = Mod.cls("bugreport.BugReportFeature").getDeclaredMethod("collect", Map.class, String.class,
                    String.class, String.class);
            collect.setAccessible(true);
            Map<String, String> files = (Map<String, String>) collect.invoke(null, new LinkedHashMap<String, String>(),
                    "report", "Steve", "00000000-0000-4000-8000-000000000000");
            String log = (String) Mod.staticCall("bugreport.BugReportFeature", "redactShapes",
                    files.getOrDefault("updater/swap.log", "missing"));
            c.check("swap.log is in the report, its newest end, capped", log.contains("newest-line")
                    && !log.contains("oldest-line") && log.length() <= 65_000, log.length() + " chars");
            c.check("the home folder is masked", log.contains("<home>") && !log.contains("zed-name"),
                    log.substring(Math.max(0, log.length() - 200)));
            c.check("the helper's output and both records", files.getOrDefault("updater/swap-helper-out.log", "").contains("helper-output-line")
                    && files.getOrDefault("updater/installed.json", "").contains("planted-installed")
                    && files.getOrDefault("updater/staged.json", "").contains("planted-staged"), files.keySet().toString());
            String list = files.getOrDefault("updater/files.txt", "missing");
            c.check("the mod files in mods/ are listed with their size", list.contains("killer560smod-0101-marker.jar.disabled  5 bytes"), list);
        } finally {
            Files.deleteIfExists(marker);
            for (Map.Entry<Path, byte[]> e : before.entrySet()) {
                if (e.getValue() == null) {
                    Files.deleteIfExists(e.getKey());
                } else {
                    Files.write(e.getKey(), e.getValue());
                }
            }
        }
    }
}
