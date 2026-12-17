package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * mod smallfix-1216 (audit-hud-1216 #4). 1216-logic-hudconfig: a broken HUD layout file is copied to retired/ before the
 * next save can write over it; an element saved with a position and no scale is written with no scale (a written 1.0
 * overrode the element's own default scale after a restart); a hand-edited huge scale is clamped on load.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class HudConfig1216LogicTests implements FabricClientGameTest {

    private static final String CASE = "1216-logic-hudconfig";
    private static final String HUD = "hud.HudConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        List<String> problems = ctx.computeOnClient(mc -> run());
        for (String p : problems) {
            System.out.println("[" + CASE + "] FAIL: " + p);
        }
        boolean pass = problems.isEmpty();
        dev.testkit.harness.Report.caseStarted(CASE);
        dev.testkit.harness.Report.caseFinished(CASE, pass ? "PASS" : "FAIL", "n/a (logic)",
                pass ? "ok" : String.join("; ", problems), List.of(), List.of());
        dev.testkit.harness.SuiteVerdict.finished(CASE);
        System.out.println("[" + CASE + "] " + (pass ? "PASS" : "FAIL"));
        if (!pass) {
            throw new AssertionError(CASE + ": " + String.join("; ", problems));
        }
    }

    private static List<String> run() {
        List<String> problems = new ArrayList<>();
        Path file = (Path) Mod.field(Mod.ROOT + HUD, "CONFIG_PATH");
        byte[] saved = null;
        try {
            saved = Files.exists(file) ? Files.readAllBytes(file) : null;
            Files.createDirectories(file.getParent());

            String broken = "{\"positions\": {\"tk_broken_" + System.nanoTime() + "\": {\"x\": 1";
            Files.writeString(file, broken, StandardCharsets.UTF_8);
            Mod.staticCall(Mod.ROOT + HUD, "load");
            Path retired = (Path) Mod.staticCall(Mod.ROOT + "util.ModPaths", "root");
            retired = retired.resolve((String) Mod.field(Mod.ROOT + "util.ModPaths", "RETIRED"))
                    .resolve(file.toAbsolutePath().getParent().getFileName().toString());
            String stem = file.getFileName().toString().replace(".json", "");
            boolean kept = false;
            if (Files.isDirectory(retired)) {
                try (Stream<Path> st = Files.list(retired)) {
                    for (Path p : st.filter(p -> p.getFileName().toString().startsWith(stem + ".broken")).toList()) {
                        kept |= Files.readString(p, StandardCharsets.UTF_8).equals(broken);
                    }
                }
            }
            if (!kept) {
                problems.add("the broken layout file was not copied to " + retired);
            }

            Files.writeString(file, "{\"positions\": {\"tk_posonly\": {\"x\": 5, \"y\": 6}, \"tk_huge\": {\"scale\": 50.0}}}",
                    StandardCharsets.UTF_8);
            Mod.staticCall(Mod.ROOT + HUD, "load");
            Object cfg = Mod.staticCall(Mod.ROOT + HUD, "getInstance");
            float huge = (Float) Mod.call(cfg, "getScale", "tk_huge", 1.0f);
            if (huge > 10.0f) {
                problems.add("loaded scale 50 kept as " + huge + ", want at most 10");
            }
            Mod.call(cfg, "save");
            String written = Files.readString(file, StandardCharsets.UTF_8);
            com.google.gson.JsonObject pos = com.google.gson.JsonParser.parseString(written).getAsJsonObject()
                    .getAsJsonObject("positions").getAsJsonObject("tk_posonly");
            if (pos == null || !pos.has("x")) {
                problems.add("position-only element lost on save: " + written);
            } else if (pos.has("scale")) {
                problems.add("position-only element written with scale " + pos.get("scale") + " (overrides its default scale)");
            }
        } catch (Exception e) {
            problems.add("threw " + e);
        } finally {
            try {
                if (saved != null) {
                    Files.write(file, saved);
                } else {
                    Files.deleteIfExists(file);
                }
                Mod.staticCall(Mod.ROOT + HUD, "load");
            } catch (Exception e) {
                problems.add("restore threw " + e);
            }
        }
        return problems;
    }
}
