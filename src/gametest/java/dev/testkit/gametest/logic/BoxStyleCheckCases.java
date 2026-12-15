package dev.testkit.gametest.logic;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Mod outline-sweep-1214: 1214-logic-box-style-check runs the mod's tools/box-style-check.py on the mod checkout, which
 * fails on any world box draw site that is not mapped to a box style setting or a written exemption. SKIPs without a
 * mod checkout (modSource).
 */
final class BoxStyleCheckCases {

    private BoxStyleCheckCases() {
    }

    static void check(LogicCase c) throws Exception {
        Path mod = Catalog.modSource();
        Path tool = mod == null ? null : mod.resolve("tools/box-style-check.py");
        if (tool == null || !Files.isRegularFile(tool)) {
            c.skip("box-style-check", "no mod checkout with tools/box-style-check.py (testkit.modSource / TESTKIT_MOD_SOURCE)");
            return;
        }
        Process p = new ProcessBuilder("python", "-I", tool.toString()).directory(mod.toFile()).redirectErrorStream(true)
                .redirectInput(ProcessBuilder.Redirect.from(new java.io.File(System.getProperty("os.name").startsWith("Windows")
                        ? "NUL" : "/dev/null"))).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        boolean ended = p.waitFor(60, TimeUnit.SECONDS);
        c.note(out.length() > 2000 ? out.substring(0, 2000) : out);
        c.check("box-style-check ran", ended && out.startsWith("box-style-check:"), out);
        c.check("every box draw site has a style setting or an exemption", ended && p.exitValue() == 0, out);
    }
}
