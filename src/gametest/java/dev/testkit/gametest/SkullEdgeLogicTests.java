package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 1202-logic-skulledge (mod auraedge-1202): Secret Aura's Skull Range is measured to the block's EDGE like every aura slider,
 * saved under a NEW key ("auraSkullEdgeRange"). An old file's center value is read once: an untouched 4.7 becomes the new
 * default (the 4.5 cap), a lowered one loses 0.5 (clamped to the slider's 2.1), the new key wins over the old one when both
 * are there, a save writes only the new key, a restart (load) keeps it and so does applying a profile saved with it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SkullEdgeLogicTests implements FabricClientGameTest {
    private static final String NAME = "1202-logic-skulledge";
    private static final String CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String PM = "com.killer560.hub.profiles.ProfileManager";

    private static Object call(Object target, String cls, String method, Class<?>[] types, Object... args) {
        try {
            Class<?> c = Class.forName(cls);
            java.lang.reflect.Method m = c.getMethod(method, types);
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object cfg() {
        return call(null, CFG, "getInstance", new Class<?>[]{});
    }

    private static double skull() {
        return (Double) call(cfg(), CFG, "getAuraSkullRange", new Class<?>[]{});
    }

    private static void load(Path file, String json) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json, StandardCharsets.UTF_8);
        call(null, CFG, "load", new Class<?>[]{});
    }

    private static void expect(String what, double want) {
        double got = skull();
        if (Math.abs(got - want) > 1e-9) {
            throw new AssertionError(what + ": Skull Range reads " + got + ", wanted " + want);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        java.util.List<String> problems = new java.util.ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                Path file = (Path) call(null, "com.killer560.hub.util.ModPaths", "config", new Class<?>[]{String.class},
                        "killer560smod-cheatutils.json");
                Path backup = file.resolveSibling(file.getFileName() + ".skulledge-bak");
                boolean had = Files.exists(file);
                if (had) {
                    Files.copy(file, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                try {
                    load(file, "{\"auraSkullRange\":4.7}");
                    expect("an untouched old 4.7", 4.5);
                    load(file, "{\"auraSkullRange\":4.0}");
                    expect("an old 4.0", 3.5);
                    load(file, "{\"auraSkullRange\":2.3}");
                    expect("an old 2.3 (clamped to the slider)", 2.1);
                    load(file, "{}");
                    expect("no key at all", 4.5);
                    load(file, "{\"auraSkullEdgeRange\":3.3,\"auraSkullRange\":4.7}");
                    expect("the new key beside an old one", 3.3);
                    // Save writes only the new key, and a restart (load) keeps it.
                    call(cfg(), CFG, "setAuraSkullRange", new Class<?>[]{double.class}, 3.7);
                    call(cfg(), CFG, "save", new Class<?>[]{});
                    String saved = Files.readString(file, StandardCharsets.UTF_8);
                    if (!saved.contains("\"auraSkullEdgeRange\": 3.7") && !saved.contains("\"auraSkullEdgeRange\":3.7")) {
                        throw new AssertionError("the save has no auraSkullEdgeRange 3.7: " + saved);
                    }
                    if (saved.contains("\"auraSkullRange\"")) {
                        throw new AssertionError("the save still writes the old center key");
                    }
                    call(null, CFG, "load", new Class<?>[]{});
                    expect("after a restart (load)", 3.7);
                    // A profile saved with 3.7 puts it back after the setting moved.
                    call(null, PM, "saveCurrentAsProfile", new Class<?>[]{String.class}, "skulledge1202");
                    call(cfg(), CFG, "setAuraSkullRange", new Class<?>[]{double.class}, 2.5);
                    call(cfg(), CFG, "save", new Class<?>[]{});
                    expect("before the profile apply", 2.5);
                    call(null, PM, "applyProfile", new Class<?>[]{String.class}, "skulledge1202");
                    expect("after applying a profile saved at 3.7", 3.7);
                } finally {
                    call(null, PM, "deleteProfile", new Class<?>[]{String.class}, "skulledge1202");
                    if (had) {
                        Files.copy(backup, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        Files.deleteIfExists(backup);
                    } else {
                        Files.deleteIfExists(file);
                    }
                    call(null, CFG, "load", new Class<?>[]{});
                }
            } catch (Exception | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
