package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * 1213-logic-safesave: a route or settings file with an entry the loader skips, or one it cannot read, is copied byte for
 * byte into config/killer560/retired/ before anything saves, never beside the file; a waypoint save leaves whole JSON.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SafeSave1213LogicTests implements FabricClientGameTest {
    private static final String NAME = "1213-logic-safesave";
    private static final String HUB = "com.killer560.hub.";

    private static Object call(String cls, String method) throws Exception {
        return Class.forName(HUB + cls).getMethod(method).invoke(null);
    }

    private static Path path(String legacyName) throws Exception {
        return (Path) Class.forName(HUB + "util.ModPaths").getMethod("config", String.class).invoke(null, legacyName);
    }

    /** Writes {@code bad} over {@code file}, runs the loader, checks the copy, then puts the file back. */
    private static void one(String what, Path file, String bad, String cls, String loader, List<String> problems)
            throws Exception {
        byte[] before = Files.exists(file) ? Files.readAllBytes(file) : null;
        Path kept = ((Path) call("util.ModPaths", "root")).resolve("retired").resolve(file.getParent().getFileName().toString());
        String stem = file.getFileName().toString().replace(".json", "");
        Files.createDirectories(file.getParent());
        Files.writeString(file, bad);
        try {
            call(cls, loader);
            Path copy = kept.resolve(stem + ".broken.json");
            if (!Files.exists(copy)) {
                problems.add(what + ": no copy in retired/");
            } else if (!Arrays.equals(Files.readAllBytes(copy), bad.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                problems.add(what + ": the copy differs from the original");
            }
            try (Stream<Path> s = Files.list(file.getParent())) {
                if (s.anyMatch(p -> p.getFileName().toString().startsWith(stem + ".broken"))) {
                    problems.add(what + ": a copy was written beside the file");
                }
            }
            Files.deleteIfExists(copy);
        } finally {
            if (before == null) Files.deleteIfExists(file);
            else Files.write(file, before);
            if (!loader.equals("backupUnreadableSettings")) call(cls, loader);
        }
    }

    private static void check(List<String> problems) throws Exception {
        one("ap3 route", (Path) call("ap3.Ap3Store", "file"), "{\"version\":2,\"chains\":{\"boss\":7}}",
                "ap3.Ap3Store", "load", problems);
        one("auto route", (Path) call("autoroutes.RouteStore", "routesFile"),
                "{\"version\":1,\"routes\":{\"TkRoom\":{\"nodes\":[{\"type\":\"FROM_A_NEWER_JAR\"}]}}}",
                "autoroutes.RouteStore", "load", problems);
        Path waypoints = path("killer560smod-waypointroutes-routes.json");
        one("waypoint route", waypoints, "{\"routes\":[7]}", "routes.RouteStore", "load", problems);
        one("etherwarp waypoint", path("killer560smod-etherwarp-waypoints.json"), "{\"waypoints\":[7]}",
                "etherwarp.EtherwarpWaypointsStore", "load", problems);
        one("settings file", path("killer560smod-tksafesave.json"), "{ not json",
                "util.ConfigJson", "backupUnreadableSettings", problems);

        byte[] before = Files.exists(waypoints) ? Files.readAllBytes(waypoints) : null;
        call("routes.RouteStore", "save");
        Class.forName(HUB + "shared.SharedWriter").getMethod("drain", long.class).invoke(null, 4000L);
        if (!Files.exists(waypoints)) {
            problems.add("waypoint save wrote nothing");
        } else {
            com.google.gson.JsonParser.parseString(Files.readString(waypoints)).getAsJsonObject().getAsJsonArray("routes");
        }
        try (Stream<Path> s = Files.list(waypoints.getParent())) {
            if (s.anyMatch(p -> p.getFileName().toString().endsWith(".tmp"))) problems.add("a temp file was left behind");
        }
        if (before == null) Files.deleteIfExists(waypoints);
        else Files.write(waypoints, before);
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
