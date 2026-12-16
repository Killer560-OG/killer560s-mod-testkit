package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 1211-logic-settings-robust: a config file that fails to parse is copied into config/killer560/retired/ (newest 3 timestamped copies kept) and one
 * warning is held for chat while defaults load; firstKey keeps a renamed setting's value; profile code ignores the copies.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SettingsRobust1211LogicTests implements FabricClientGameTest {
    private static final String NAME = "1211-logic-settings-robust";
    private static final String CJ = "com.killer560.hub.util.ConfigJson";

    private static void check(List<String> problems) throws Exception {
        Class<?> cj = Class.forName(CJ);
        Path dir = Files.createTempDirectory("settings-robust");
        Path f = dir.resolve("killer560smod-tkrobust.json");
        Method read = cj.getMethod("read", Path.class);
        Field notices = cj.getDeclaredField("BROKEN_NOTICES");
        notices.setAccessible(true);
        int before = ((List<?>) notices.get(null)).size();
        Files.writeString(f, "{ not json");
        if (read.invoke(null, f) != null) problems.add("corrupt file did not read as null (defaults)");
        Path kept = ((Path) Class.forName("com.killer560.hub.util.ModPaths").getMethod("root").invoke(null))
                .resolve("retired").resolve(dir.getFileName().toString());
        if (!Files.exists(kept.resolve("killer560smod-tkrobust.broken.json"))) problems.add("no backup in retired/");
        if (Files.exists(dir.resolve("killer560smod-tkrobust.broken.json"))) problems.add("backup written beside the file");
        read.invoke(null, f);
        int held = ((List<?>) notices.get(null)).size() - before;
        if (held != 1) problems.add("expected exactly 1 held warning, got " + held);
        for (int i = 0; i < 6; i++) {
            Files.writeString(f, "{ bad " + i);
            read.invoke(null, f);
            Thread.sleep(3);
        }
        try (Stream<Path> s = Files.list(kept)) {
            long n = s.filter(p -> p.getFileName().toString().contains(".broken-")).count();
            if (n != 3) problems.add("timestamped copies kept: " + n + " (want 3)");
        }
        com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString("{\"old\":7}").getAsJsonObject();
        String k = (String) cj.getMethod("firstKey", com.google.gson.JsonObject.class, String.class, String[].class)
                .invoke(null, o, "new", new String[]{"old"});
        int v = (int) cj.getMethod("getInt", com.google.gson.JsonObject.class, String.class, int.class).invoke(null, o, k, 1);
        if (v != 7) problems.add("renamed key lost its value: " + v);
        o = com.google.gson.JsonParser.parseString("{\"old\":7,\"new\":9}").getAsJsonObject();
        k = (String) cj.getMethod("firstKey", com.google.gson.JsonObject.class, String.class, String[].class)
                .invoke(null, o, "new", new String[]{"old"});
        if (!"new".equals(k)) problems.add("new key did not win");
        Method ex = Class.forName("com.killer560.hub.profiles.ProfileData").getDeclaredMethod("isExcludedFileName", String.class);
        ex.setAccessible(true);
        for (String n : new String[]{"killer560smod-x.broken.json", "killer560smod-x.broken-123.json"}) {
            if (!(boolean) ex.invoke(null, n)) problems.add("profile code does not ignore " + n);
        }
        for (Path d : new Path[]{dir, kept}) {
            try (Stream<Path> s = Files.list(d)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(d);
        }
        ((List<?>) notices.get(null)).clear();
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                check(problems);
            } catch (Exception | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
