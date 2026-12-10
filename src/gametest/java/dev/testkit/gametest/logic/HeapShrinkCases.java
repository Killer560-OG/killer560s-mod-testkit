package dev.testkit.gametest.logic;

import com.sun.management.HotSpotDiagnosticMXBean;

import dev.testkit.gametest.mod.Mod;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * 1210-logic-heapshrink-guard (mod crashg1-1210, crash report: JVM abort at g1HeapRegionManager.cpp:55). Microsoft's Java
 * 25 shrinks the heap off a timer thread without G1's lock (microsoft/openjdk#677); the mod pushes the idle delay out
 * of reach at boot. The test client's own Java usually has no such flag, so the effect is checked in a child process on
 * the Minecraft launcher's runtime when this PC has it.
 */
final class HeapShrinkCases {

    private static final String GUARD = "crashreport.HeapShrinkGuard";

    private HeapShrinkCases() {
    }

    static void guard(LogicCase c) throws Exception {
        c.check("the mod ran the guard at boot", Boolean.TRUE.equals(Mod.staticField(GUARD, "ran")));
        String here = Probe.delay();
        if (here != null) {
            c.check("this Java has the shrink delay and boot pushed it out of reach", here.equals(Long.toString(Long.MAX_VALUE)), here);
        }

        String env = System.getenv("TESTKIT_MS_JAVA");
        Path launcher = env != null ? Path.of(env)
                : Path.of(String.valueOf(System.getenv("APPDATA")), "PrismLauncher", "java", "java-runtime-epsilon", "bin", "java.exe");
        if (!Files.isRegularFile(launcher)) {
            c.note("no Minecraft launcher Java at " + launcher + "; only the boot check ran");
            return;
        }
        String cp = source(Probe.class) + java.io.File.pathSeparator + source(Mod.cls(GUARD));
        Process p = new ProcessBuilder(launcher.toString(), "-cp", cp, Probe.class.getName()).redirectErrorStream(true).start();
        boolean ended = p.waitFor(30, TimeUnit.SECONDS);
        if (!ended) {
            p.destroyForcibly();
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        c.check("the child Java finished", ended && p.exitValue() == 0, out);
        if (out.contains("before=none")) {
            c.check("that Java has no shrink delay, so the guard reports nothing to do", out.contains("applied=false"), out);
            return;
        }
        c.check("the guard acts on the launcher's Java", out.contains("applied=true"), out);
        c.check("and the shrink delay is now out of reach", out.contains("after=" + Long.MAX_VALUE), out);
    }

    private static String source(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    /** Runs in the child Java, with only the test classes and the mod on the class path. */
    public static final class Probe {
        static String delay() {
            try {
                return ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class)
                        .getVMOption("G1UncommitDelayMillis").getValue();
            } catch (IllegalArgumentException noSuchFlag) {
                return null;
            }
        }

        public static void main(String[] args) throws Exception {
            String before = delay();
            Object applied = Class.forName("com.killer560.hub.crashreport.HeapShrinkGuard").getMethod("apply").invoke(null);
            String after = delay();
            System.out.println("before=" + (before == null ? "none" : before) + " applied=" + applied + " after=" + after);
        }
    }
}
