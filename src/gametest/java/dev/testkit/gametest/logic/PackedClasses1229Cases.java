package dev.testkit.gametest.logic;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * 1229-logic-packed-classes: a folder on the class path of client or server is asked for every class and resource the game
 * looks up, which made each client start 4 to 6 s longer. testJars=off (testkit.properties) puts them back on purpose.
 */
final class PackedClasses1229Cases {

    private PackedClasses1229Cases() {
    }

    static void run(LogicCase c) throws Exception {
        String from = PackedClasses1229Cases.class.getProtectionDomain().getCodeSource().getLocation().toString();
        if (!from.endsWith(".jar")) {
            c.skip("no folders on the class path", "the test classes come from " + from + ": testJars=off or a perf run");
            return;
        }
        Properties server = new Properties();
        try (var in = Files.newInputStream(Path.of(System.getProperty("testkit.testserver.launch")))) {
            server.load(in);
        }
        folders(c, "client", System.getProperty("java.class.path"));
        folders(c, "server", server.getProperty("classpath"));
    }

    private static void folders(LogicCase c, String side, String path) {
        List<String> parts = Arrays.asList(path.split(File.pathSeparator));
        List<String> folders = parts.stream().filter(p -> !p.endsWith(".jar")).toList();
        c.check("the " + side + "'s class path (" + parts.size() + " parts) holds jars only", parts.size() > 20 && folders.isEmpty(), folders.toString());
    }
}
