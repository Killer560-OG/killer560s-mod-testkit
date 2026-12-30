package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 1101-fairy-island-*: Auto Fairy Souls over a whole island (killer560, 2026-11-01: "you can essentially recreate an
 * entire island to test it on"). Each island is SkyHanni's real navigation graph and NEU's real soul coordinates, with
 * terrain made up per edge by {@code tools/fairy-islands/gen.py} (block steps, slabs, stairs, ladders up every edge
 * steeper than 1:1, fenced single-wide lanes, open doors, water pools, low tunnels, carpet / snow / path / soul sand
 * floors, villager crowds). The soul stand is a real-size invisible armor stand whose head is at NEU's block - up to
 * 3.6 blocks from its graph node, as on Hypixel.
 * <p>
 * Proof is the server's: a soul counts only when the server received a {@code use_entity} on that soul's stand. The
 * case logs the rate (collected / souls), the time, every soul missed with the mod's own reason, the ways back planned,
 * failsafes and the anticheat lines, appends a row to {@code build/testkit-report/fairy-islands.tsv}, then requires
 * every soul collected and GrimAC silent.
 * <p>
 * Filters: {@code 1101-fairy-island} (all), or one name such as {@code 1101-fairy-island-GOLD_MINES}. System
 * property {@code testkit.fairy.speed} (Hypixel speed, default 100) and {@code testkit.fairy.maxMinutes} (default 15).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class FairyIslandTests implements FabricClientGameTest {

    static final String CFG = "pathfinding.PathfindingConfig";
    static final String RUNNER = "pathfinding.AutoSoulRunner";
    static final String WALKER = "com.killer560.hub.pathfinding.AutoWalker";
    static final String SOUL_LINE = "§d§lSOUL! §fYou found a §dFairy Soul§f!";
    static final List<String> ISLANDS = List.of("GOLD_MINES", "THE_PARK", "BACKWATER_BAYOU", "HUB_EAST", "SPIDER_DEN",
            "BAYOU_SPILL"); // v2 Bayou before the still-water fix: water spilled past a ladder (the GrimAC water-current question)

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Mod.isCheat()) {
            for (String n : ISLANDS) {
                if (!Scenario.skip("1101-fairy-island-" + n)) {
                    Scenario.skipped("1101-fairy-island-" + n, "Auto Fairy Souls is cheat build only");
                }
            }
            for (int i = 1; i <= spillRuns(); i++) {
                if (!Scenario.skip("1102-fairy-spill-ladder-" + i)) {
                    Scenario.skipped("1102-fairy-spill-ladder-" + i, "Auto Fairy Souls is cheat build only");
                }
            }
            for (int i = 1; i <= soul3Runs(); i++) {
                if (!Scenario.skip("1102-fairy-soul3-" + i)) {
                    Scenario.skipped("1102-fairy-soul3-" + i, "Auto Fairy Souls is cheat build only");
                }
            }
            return;
        }
        AssertionError first = null;
        for (String island : ISLANDS) {
            try {
                island(ctx, island);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        for (int i = 1; i <= spillRuns(); i++) {
            try {
                spillLadder(ctx, i);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        for (int i = 1; i <= soul3Runs(); i++) {
            try {
                soul3(ctx, i);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    // ------------------------------------------------------------------ data

    static JsonObject meta(String island) {
        try (InputStream in = FairyIslandTests.class.getResourceAsStream("/fairy-islands/" + island + ".meta.json")) {
            if (in == null) {
                throw new AssertionError("no fairy-islands/" + island + ".meta.json (run tools/fairy-islands/gen.py)");
            }
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    static List<String> blocks(String island) {
        List<String> out = new ArrayList<>();
        try (InputStream raw = FairyIslandTests.class.getResourceAsStream("/fairy-islands/" + island + ".blocks.gz");
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(raw), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (!line.isBlank()) {
                    out.add(line);
                }
            }
        } catch (java.io.IOException | NullPointerException e) {
            throw new AssertionError("could not read fairy-islands/" + island + ".blocks.gz: " + e, e);
        }
        return out;
    }

    /** Sends the island's blocks (supports first, as the file is ordered) in batches through Hx dungeon.blocks. */
    static void place(Hx hx, List<String> lines) {
        for (int i = 0; i < lines.size(); i += 2000) {
            JsonArray batch = new JsonArray();
            for (String l : lines.subList(i, Math.min(lines.size(), i + 2000))) {
                batch.add(l);
            }
            JsonObject a = new JsonObject();
            a.add("blocks", batch);
            hx.call("dungeon.blocks", a);
        }
    }

    // ------------------------------------------------------------------ the case

    private static void island(ClientGameTestContext ctx, String island) {
        String name = "1101-fairy-island-" + island;
        Scenario.run(ctx, name, (server, scenario) -> TestMap.on(server).survival().build(), (server, scenario) -> {
            JsonObject meta = meta(island);
            int speed = Integer.getInteger("testkit.fairy.speed", 100);
            int maxTicks = Integer.getInteger("testkit.fairy.maxMinutes", 15) * 60 * 20;
            Outcome o = runIsland(ctx, server, scenario, island, meta, speed, maxTicks);
            scenario.log(o.line());
            o.missed.forEach(m -> scenario.log("MISSED " + m));
            int flags = scenario.flags().size();
            scenario.log("anticheat lines so far: " + flags);
            appendRow(island, speed, o, flags);
            if (o.collected < o.souls) {
                throw new AssertionError(island + ": collected " + o.collected + "/" + o.souls + " - " + o.missed);
            }
        });
    }

    /** Repeats of 1102-fairy-spill-ladder (-Pfairy.spillRuns, default 8). */
    static int spillRuns() {
        return Integer.getInteger("testkit.fairy.spillRuns", 8);
    }

    /**
     * 1102-fairy-spill-ladder-N: the walker from the foot of BAYOU_SPILL's ladder, whose top runs beside a pool. GrimAC
     * flags the water current on a ladder for plain vanilla keys too, so the walker must never be on that ladder with
     * water in his box. Requires: he climbed it, no tick on a ladder in water, the next soul (62, 186, 5) collected, and
     * GrimAC silent (experimental checks on in this checkout's config).
     */
    private static void spillLadder(ClientGameTestContext ctx, int run) {
        String name = "1102-fairy-spill-ladder-" + run;
        Scenario.run(ctx, name, (server, scenario) -> TestMap.on(server).survival().build(), (server, scenario) -> {
            startOverride = "47.5,186.0,-5.5,-90,-28";
            stopAfterSouls = 1;
            // soul 3 alone: from here the shortest tour of all five opens with soul 1, so the premise is not the planner's to give
            onlySouls = java.util.Set.of(3);
            Outcome o;
            try {
                o = runIsland(ctx, server, scenario, "BAYOU_SPILL", meta("BAYOU_SPILL"), 100, 1800);
            } finally {
                startOverride = null;
                stopAfterSouls = Integer.MAX_VALUE;
                onlySouls = null;
            }
            scenario.log(o.line());
            scenario.log(String.format(Locale.US, "ladder ticks %d, on a ladder in water %d, highest y %.2f, "
                    + "anticheat lines so far %d", o.ladderTicks, o.ladderWaterTicks, o.maxY, scenario.flags().size()));
            if (o.ladderTicks < 10 || o.maxY < 189.5) {
                throw new AssertionError(name + ": the walker never climbed the ladder beside the pool (ladder ticks "
                        + o.ladderTicks + ", highest y " + o.maxY + ") - the run proves nothing");
            }
            if (o.ladderWaterTicks > 0) {
                throw new AssertionError(name + ": " + o.ladderWaterTicks + " tick(s) on a ladder with water in his box");
            }
            if (!o.collectedAt.containsKey(3)) {
                throw new AssertionError(name + ": the walker did not reach soul 3 (62, 186, 5) - collected "
                        + o.collectedAt.keySet() + "; " + o.missed);
            }
        });
    }

    /** Set by a case: start here (x,y,z,yaw,pitch) instead of -Pfairy.start / the spawn. */
    static String startOverride;
    /** FairyHubTests: the island is already in the seeded world, so do not send its blocks again. */
    static boolean skipPlace;
    /** Set by a case: end the run once this many souls are collected. */
    static int stopAfterSouls = Integer.MAX_VALUE;
    /** Soul indexes to route to (the rest are logged found first), or null for all (1105-fairy-hub's -Pfairy.hubOnly). */
    static java.util.Set<Integer> onlySouls;
    /** Set by a case: keep a 45-tick detailed trace and log it when the first anticheat line shows up. */
    static boolean ringTrace;
    /** The soul the guide was leading to just before Auto Fairy Souls started (its node position), or null for no guide. */
    static double[] guideHeadAtStart;
    static final List<String> ring = new ArrayList<>();
    static int ringFlagTick = -1;

    /** Repeats of 1102-fairy-soul3 (-Pfairy.soul3Runs, default 7). */
    static int soul3Runs() {
        return Integer.getInteger("testkit.fairy.soul3Runs", 7);
    }

    /**
     * 1102-fairy-soul3-N: BAYOU_SPILL from beside the pool (53.5, 192, -8.5) to soul 3 (62, 186, 5) - the approach whose stop
     * drew Simulation .046 x0.546 + SprintE* twice in ~50 spill-ladder runs. Requires soul 3 and GrimAC silent; on a line, the
     * 40 ticks before it are logged with keys, sprint state and velocity.
     */
    private static void soul3(ClientGameTestContext ctx, int run) {
        String name = "1102-fairy-soul3-" + run;
        Scenario.run(ctx, name, (server, scenario) -> TestMap.on(server).survival().build(), (server, scenario) -> {
            startOverride = System.getProperty("testkit.fairy.soul3Start", "53.5,192.0,-8.5,180,10");
            stopAfterSouls = 1;
            onlySouls = java.util.Set.of(3);
            ringTrace = true;
            ring.clear();
            ringFlagTick = -1;
            Outcome o;
            try {
                o = runIsland(ctx, server, scenario, "BAYOU_SPILL", meta("BAYOU_SPILL"), 100, 1200);
            } finally {
                startOverride = null;
                stopAfterSouls = Integer.MAX_VALUE;
                onlySouls = null;
                ringTrace = false;
            }
            scenario.log(o.line());
            if (ringFlagTick >= 0 && ringFlagTick + 5 > o.ticks) {
                scenario.log("anticheat line first seen at t" + ringFlagTick + " (run ended); the ticks before it:");
                ring.forEach(l -> scenario.log("  " + l));
            }
            if (!o.collectedAt.containsKey(3)) {
                throw new AssertionError(name + ": the walker did not reach soul 3 - collected " + o.collectedAt.keySet()
                        + "; " + o.missed);
            }
        });
    }

    static final class Outcome {
        int ladderTicks;
        int ladderWaterTicks;
        double maxY = -1e9;
        int souls;
        int collected;
        int ticks;
        double travelled;
        int rescues;
        int rescuesDone;
        int sidesteps;
        int failsafes;
        int skipped;
        int clicks;
        int warps;
        String stopReason = "";
        boolean activeAtEnd;
        final List<String> missed = new ArrayList<>();
        final Map<Integer, Integer> collectedAt = new LinkedHashMap<>();

        String line() {
            return String.format(Locale.US, "ISLAND RESULT: collected %d/%d (%.0f%%) in %d ticks (%.1f min), traveled %.0f "
                            + "blocks, ways back planned %d done %d, sidesteps %d, failsafes %d, skipped %d, soul clicks %d, "
                            + "warps %d, active at end %s, stop '%s'", collected, souls, souls == 0 ? 0 : 100.0 * collected / souls,
                    ticks, ticks / 1200.0, travelled, rescues, rescuesDone, sidesteps, failsafes, skipped, clicks, warps,
                    activeAtEnd, stopReason);
        }
    }

    static void appendRow(String island, int speed, Outcome o, int flags) {
        try {
            Path f = Path.of("build", "testkit-report", "fairy-islands.tsv");
            Files.createDirectories(f.getParent());
            String jar = System.getProperty("testkit.modUnderTest", System.getProperty("fabric.addMods", "?"));
            String row = String.join("\t", java.time.LocalDateTime.now().toString(), island, String.valueOf(speed),
                    o.collected + "/" + o.souls, String.valueOf(o.ticks), String.format(Locale.US, "%.0f", o.travelled),
                    String.valueOf(o.rescues), String.valueOf(o.failsafes), String.valueOf(flags),
                    String.join(" | ", o.missed), jar) + System.lineSeparator();
            Files.writeString(f, row, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // the log line carries the same
        }
    }

    /** The replay's keys: 0 forward, 1 back, 2 left, 3 right, 4 jump, 5 sprint. */
    static void replayKey(ClientGameTestContext ctx, int k, boolean down) {
        java.util.function.Function<net.minecraft.client.Options, net.minecraft.client.KeyMapping> key = switch (k) {
            case 0 -> opt -> opt.keyUp;
            case 1 -> opt -> opt.keyDown;
            case 2 -> opt -> opt.keyLeft;
            case 3 -> opt -> opt.keyRight;
            case 4 -> opt -> opt.keyJump;
            default -> opt -> opt.keySprint;
        };
        if (down) {
            ctx.getInput().holdKey(key::apply);
        } else {
            ctx.getInput().releaseKey(key::apply);
        }
    }

    @SuppressWarnings("unchecked")
    static Outcome runIsland(ClientGameTestContext ctx, TestServer server, Scenario scenario, String island, JsonObject meta,
                             int speed, int maxTicks) {
        Outcome o = new Outcome();
        JsonArray souls = meta.getAsJsonArray("souls");
        o.souls = souls.size();
        JsonArray spawn = meta.getAsJsonArray("spawn");
        try (Hx hx = Hx.connect()) {
            long t0 = System.currentTimeMillis();
            List<String> lines = skipPlace ? List.of() : blocks(island);
            if (!skipPlace) {
                place(hx, lines);
            }
            server.sync(300);
            scenario.log("placed " + lines.size() + " blocks in " + (System.currentTimeMillis() - t0) + " ms");
            for (JsonElement c : meta.has("crowds") ? meta.getAsJsonArray("crowds") : new JsonArray()) {
                JsonArray p = c.getAsJsonArray();
                for (int k = 0; k < 2; k++) {
                    server.command(String.format(Locale.ROOT, "summon minecraft:villager %.2f %d %.2f "
                                    + "{NoAI:1b,Invulnerable:1b,PersistenceRequired:1b,Silent:1b}",
                            p.get(0).getAsDouble() + (k == 0 ? -0.3 : 0.3), p.get(1).getAsInt(), p.get(2).getAsDouble()));
                }
            }
            server.command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %s",
                    new java.math.BigDecimal(speed).movePointLeft(3).toPlainString()));
            server.command("effect clear @p");
            server.command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f 0 0", spawn.get(0).getAsDouble(),
                    spawn.get(1).getAsInt(), spawn.get(2).getAsDouble()));
            server.command("spawnpoint @p " + (int) Math.floor(spawn.get(0).getAsDouble()) + " " + spawn.get(1).getAsInt()
                    + " " + (int) Math.floor(spawn.get(2).getAsDouble()));
            server.sync(60);
            ctx.waitTicks(80);
            double[] at = scenario.playerPosition();
            if (Math.abs(at[1] - spawn.get(1).getAsDouble()) > 1.5) {
                throw new AssertionError("the player is not on the island's spawn pad: " + at[0] + " " + at[1] + " " + at[2]);
            }

            // the graph as the cached HUB graph, island Hub, settings
            String graph = meta.getAsJsonObject("graph").toString();
            ctx.runOnClient(mc -> {
                try {
                    Path dir = (Path) Mod.staticCall("pathfinding.GraphRepository", "dataDir");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve("HUB.json"), graph, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new AssertionError("could not write the island graph: " + e, e);
                }
                ((Map<String, Object>) Mod.field("com.killer560.hub.pathfinding.GraphRepository", "LOADED")).remove("HUB");
                ((Map<String, Object>) Mod.field("com.killer560.hub.pathfinding.GraphRepository", "NEXT_ATTEMPT")).remove("HUB");
                Mod.staticCall(RUNNER, "stop", "testkit setup", false);
                Mod.staticCall("pathfinding.FairySoulsFeature", "stopGuide", false);
                Mod.set(CFG, "setEnabled", true);
                Mod.set(CFG, "setSoulMode", Mod.enumValue("pathfinding.PathfindingConfig$SoulMode", "ROUTE"));
                Mod.set(CFG, "setAutoWalk", true);
                Mod.set(CFG, "setAutoSouls", true);
                Mod.set(CFG, "setAutoMode", Mod.enumValue("pathfinding.PathfindingConfig$AutoMode", "WALK"));
                Mod.set(CFG, "setAutoCollect", true);
                Mod.set(CFG, "setAutoSprint", true);
                Mod.set(CFG, "setChatFeedback", true);
                try {
                    Mod.set(CFG, "setAllowPearls", false);
                } catch (RuntimeException | AssertionError ignored) {
                    // not in this jar
                }
            });
            hx.sidebar("SKYBLOCK", "⏣ Village", "Purse: 0");
            hx.tab(List.of("Area: Hub", "Profile: Test"), null, null);
            ctx.waitFor(mc -> "HUB".equals(Mod.staticCall("pathfinding.IslandDetector", "graphIsland")), 200);
            ctx.waitFor(mc -> "Test".equals(Mod.staticCall("pathfinding.ProfileTracker", "displayName")), 200);
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("pathfinding.GraphRepository", "isLoaded", "HUB"), 400);
            ctx.runOnClient(mc -> Mod.staticCall("pathfinding.FairySoulsFeature", "resetIsland"));
            if (onlySouls != null) {
                // only these souls: log every other soul's node found, so the route holds just the ones asked for
                ctx.runOnClient(mc -> {
                    Object profile = Mod.staticCall("pathfinding.ProfileTracker", "key");
                    for (int i = 0; i < souls.size(); i++) {
                        if (!onlySouls.contains(i)) {
                            String[] p = meta.getAsJsonObject("graph").getAsJsonObject(souls.get(i).getAsJsonObject().get("node")
                                    .getAsString()).get("Position").getAsString().split(":");
                            Mod.staticCall("pathfinding.FairySoulStore", "markFound", profile, "HUB", Double.parseDouble(p[0]),
                                    Double.parseDouble(p[1]), Double.parseDouble(p[2]));
                        }
                    }
                });
                o.souls = onlySouls.size();
                scenario.log("only souls " + onlySouls);
            }
            hx.removeStands();
            Map<String, Integer> stands = new HashMap<>();
            for (int i = 0; i < souls.size(); i++) {
                JsonObject sj = souls.get(i).getAsJsonObject();
                JsonArray head = sj.getAsJsonArray("head");
                // A full-size invisible stand wearing a head: the head renders in NEU's block, sitting on what is under it;
                // "stand" (the hub world's souls) is where Hypixel's own stand stood.
                JsonArray at0 = sj.has("stand") ? sj.getAsJsonArray("stand") : null;
                String uuid = at0 != null
                        ? hx.stand(at0.get(0).getAsDouble(), at0.get(1).getAsDouble(), at0.get(2).getAsDouble(),
                        null, "marker", false, "invisible", true, "helmet", "minecraft:player_head")
                        : hx.stand(head.get(0).getAsInt() + 0.5, head.get(1).getAsInt() - 1.4, head.get(2).getAsInt() + 0.5,
                        null, "marker", false, "invisible", true, "helmet", "minecraft:player_head");
                stands.put(uuid, i);
            }
            ctx.waitTicks(10);
            long since = hx.head();
            long cmdSince = since;
            long logMark = LogTap.mark();
            // -Pfairy.start=x,y,z: start the run there instead of the spawn (a repro of one stretch of an island run)
            String startAt = startOverride != null ? startOverride : System.getProperty("testkit.fairy.start", "");
            if (!startAt.isBlank()) {
                String[] xyz = startAt.split(",");
                // x,y,z or x,y,z,yaw,pitch
                server.command("tp @p " + xyz[0] + " " + xyz[1] + " " + xyz[2]
                        + (xyz.length >= 5 ? " " + xyz[3] + " " + xyz[4] : ""));
                server.sync(30);
                ctx.waitTicks(40);
                scenario.log("started at " + startAt + " (-Pfairy.start)");
            }
            // -Pfairy.record=FILE writes what the walker pressed each tick and the body's look after it;
            // -Pfairy.replay=FILE plays that back with NO automation (the case holds the keys and turns him), the control
            // for "does this movement flag whoever makes it".
            String recordTo = System.getProperty("testkit.fairy.record", "");
            String replayFrom = System.getProperty("testkit.fairy.replay", "");
            List<String> recording = new ArrayList<>();
            List<String[]> replay = new ArrayList<>();
            // -Pfairy.keys=W,J (+ -Pfairy.keysTicks=N): no automation, the case holds those keys (W S A D J and SPR)
            // with the look the start gave him, for N ticks - a human's plain held keys at the same spot.
            String keysOnly = System.getProperty("testkit.fairy.keys", "");
            if (!keysOnly.isBlank()) {
                java.util.Set<String> held = new java.util.HashSet<>(List.of(keysOnly.toUpperCase(Locale.ROOT).split(",")));
                float[] look = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                String line = String.format(Locale.ROOT, "%s %s %s %s %s %s %.5f %.5f", held.contains("W") ? "1" : "0",
                        held.contains("S") ? "1" : "0", held.contains("A") ? "1" : "0", held.contains("D") ? "1" : "0",
                        held.contains("J") ? "1" : "0", held.contains("SPR") ? "1" : "0", look[0], look[1]);
                int n = Integer.getInteger("testkit.fairy.keysTicks", 200);
                for (int k = 0; k < n; k++) {
                    replay.add(line.split(" "));
                }
                scenario.log("keys only: " + held + " for " + n + " ticks, look " + look[0] + " " + look[1]);
                maxTicks = Math.min(maxTicks, n);
            } else if (!replayFrom.isBlank()) {
                try {
                    for (String l : Files.readAllLines(Path.of(replayFrom))) {
                        replay.add(l.split(" "));
                    }
                } catch (java.io.IOException e) {
                    throw new AssertionError("could not read the replay " + replayFrom, e);
                }
                scenario.log("replaying " + replay.size() + " ticks from " + replayFrom + " with Auto Fairy Souls off");
                maxTicks = Math.min(maxTicks, replay.size());
            } else {
                guideHeadAtStart = ctx.computeOnClient(mc -> {
                    Object n = Mod.staticCall("pathfinding.FairySoulsFeature", "currentSoul");
                    return n == null ? null : new double[]{((Number) Mod.field(n, "x")).doubleValue(),
                            ((Number) Mod.field(n, "y")).doubleValue(), ((Number) Mod.field(n, "z")).doubleValue()};
                });
                ctx.runOnClient(mc -> Mod.staticCall(RUNNER, "start"));
            }
            double[] prev = null;
            for (int tick = 0; tick < maxTicks; tick++) {
                if (!replay.isEmpty()) {
                    String[] r = replay.get(tick);
                    // r: W S A D J sprint (1/0), then the look after the previous tick
                    for (int k = 0; k < 6; k++) {
                        replayKey(ctx, k, r[k].equals("1"));
                    }
                    if (tick > 0) {
                        String[] look = replay.get(tick - 1);
                        float yaw = Float.parseFloat(look[6]);
                        float pitch = Float.parseFloat(look[7]);
                        ctx.runOnClient(mc -> {
                            mc.player.setYRot(yaw);
                            mc.player.setYHeadRot(yaw);
                            mc.player.setXRot(pitch);
                        });
                    }
                }
                ctx.waitTick();
                if (!recordTo.isBlank()) {
                    recording.add(ctx.computeOnClient(mc -> String.format(Locale.ROOT, "%s %s %s %s %s %s %.5f %.5f",
                            (Boolean) Mod.field(WALKER, "wantForward") ? "1" : "0", (Boolean) Mod.field(WALKER, "wantBack") ? "1" : "0",
                            (Boolean) Mod.field(WALKER, "wantLeft") ? "1" : "0", (Boolean) Mod.field(WALKER, "wantRight") ? "1" : "0",
                            (Boolean) Mod.field(WALKER, "wantJump") ? "1" : "0", (Boolean) Mod.field(WALKER, "wantSprint") ? "1" : "0",
                            mc.player.getYRot(), mc.player.getXRot())));
                }
                double[] s = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.onClimbable() ? 1 : 0, mc.player.isInWater() ? 1 : 0});
                if (s[3] > 0) {
                    o.ladderTicks++;
                    if (s[4] > 0) {
                        o.ladderWaterTicks++;
                        scenario.log(String.format(Locale.US, "t%d on a ladder in water at %.3f %.3f %.3f", tick, s[0], s[1], s[2]));
                    }
                }
                o.maxY = Math.max(o.maxY, s[1]);
                if (ringTrace) {
                    // The last 40 ticks in detail; dumped (with the 5 after) the first time an anticheat line shows up.
                    int t = tick;
                    ring.add(ctx.computeOnClient(mc -> {
                        var p = mc.player;
                        var in = p.input.keyPresses;
                        return String.format(Locale.US, "t%d pos %.4f %.4f %.4f v %.4f %.4f %.4f yaw %.2f ground %s sprinting %s "
                                        + "speed %.5f hcol %s minor %s water %s keys %s%s%s%s%s%s", t, p.getX(), p.getY(), p.getZ(),
                                p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z, p.getYRot(), p.onGround(),
                                p.isSprinting(), p.getSpeed(), p.horizontalCollision, p.minorHorizontalCollision, p.isInWater(),
                                in.forward() ? "W" : "", in.backward() ? "S" : "", in.left() ? "A" : "", in.right() ? "D" : "",
                                in.jump() ? "J" : "", in.sprint() ? "+spr" : "");
                    }));
                    if (ring.size() > 45) {
                        ring.remove(0);
                    }
                    if (ringFlagTick < 0 && !scenario.flags().isEmpty()) {
                        ringFlagTick = tick;
                    }
                    if (ringFlagTick >= 0 && tick == ringFlagTick + 5) {
                        scenario.log("anticheat line first seen at t" + ringFlagTick + "; the ticks before it:");
                        ring.forEach(l -> scenario.log("  " + l));
                    }
                }
                if (prev != null) {
                    double step = Math.hypot(s[0] - prev[0], s[2] - prev[2]);
                    if (step < 3.0) {
                        o.travelled += step;
                    }
                }
                prev = s;
                // -Pfairy.traceNear=R: also every tick he is within R blocks of a soul not collected yet
                int near = Integer.getInteger("testkit.fairy.traceNear", 0);
                boolean nearSoul = false;
                for (int i = 0; near > 0 && i < souls.size() && !nearSoul; i++) {
                    JsonArray h = souls.get(i).getAsJsonObject().getAsJsonArray("head");
                    nearSoul = !o.collectedAt.containsKey(i) && (onlySouls == null || onlySouls.contains(i))
                            && Math.abs(h.get(0).getAsInt() + .5 - s[0]) < near && Math.abs(h.get(1).getAsInt() - s[1]) < near
                            && Math.abs(h.get(2).getAsInt() + .5 - s[2]) < near;
                }
                if (nearSoul || tick < Integer.getInteger("testkit.fairy.traceTicks", 0)) {
                    // -Pfairy.traceTicks=N: every tick of the first N, what the walker pressed and how he moved
                    String tr = ctx.computeOnClient(mc -> String.format(Locale.US,
                            "pos %.4f %.4f %.4f v %.4f %.4f %.4f yaw %.2f pitch %.2f ground %s ladder %s water %s hcol %s "
                                    + "keys %s%s%s%s%s%s rescue %s", mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.getDeltaMovement().x, mc.player.getDeltaMovement().y, mc.player.getDeltaMovement().z,
                            mc.player.getYRot(), mc.player.getXRot(), mc.player.onGround(), mc.player.onClimbable(),
                            mc.player.isInWater(), mc.player.horizontalCollision,
                            (Boolean) Mod.field(WALKER, "wantForward") ? "W" : "", (Boolean) Mod.field(WALKER, "wantBack") ? "S" : "",
                            (Boolean) Mod.field(WALKER, "wantLeft") ? "A" : "", (Boolean) Mod.field(WALKER, "wantRight") ? "D" : "",
                            (Boolean) Mod.field(WALKER, "wantJump") ? "J" : "", (Boolean) Mod.field(WALKER, "wantSprint") ? "+spr" : "",
                            Mod.staticCall("pathfinding.AutoWalker", "isRescuing")));
                    scenario.log("TRACE t" + tick + " " + tr);
                }
                if (tick % 200 == 0) {
                    String w = ctx.computeOnClient(mc -> "rescue=" + Mod.staticCall("pathfinding.AutoWalker", "isRescuing")
                            + " fwd=" + Mod.field(WALKER, "wantForward") + " jump=" + Mod.field(WALKER, "wantJump")
                            + " ladder=" + mc.player.onClimbable() + " water=" + mc.player.isInWater()
                            + " hcol=" + mc.player.horizontalCollision);
                    scenario.log(String.format(Locale.US, "t%d pos %.2f %.2f %.2f collected %d/%d %s", tick, s[0], s[1], s[2],
                            o.collectedAt.size(), o.souls, w));
                }
                // Hypixel's side of Warp When Stuck: /warp hub puts him on the island's spawn.
                for (JsonObject e : hx.events(cmdSince, "cmd")) {
                    cmdSince = Math.max(cmdSince, e.get("seq").getAsLong());
                    if (e.get("command").getAsString().trim().equals("warp hub")) {
                        o.warps++;
                        server.command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f", spawn.get(0).getAsDouble(),
                                spawn.get(1).getAsInt(), spawn.get(2).getAsDouble()));
                        scenario.log(String.format(Locale.US, "t%d /warp hub from %.1f %.1f %.1f - sent to the spawn", tick,
                                s[0], s[1], s[2]));
                    }
                }
                for (JsonObject e : hx.events(since, "use_entity")) {
                    since = Math.max(since, e.get("seq").getAsLong());
                    Integer idx = stands.get(e.get("uuid").getAsString());
                    if (idx != null && !o.collectedAt.containsKey(idx)) {
                        o.collectedAt.put(idx, tick);
                        hx.chat(SOUL_LINE);
                        hx.call("entity.remove", "uuid", e.get("uuid").getAsString());
                        scenario.log(String.format(Locale.US, "soul %d collected at t%d from %.2f %.2f %.2f", idx, tick,
                                s[0], s[1], s[2]));
                    }
                }
                o.ticks = tick + 1;
                if (o.collectedAt.size() >= Math.min(o.souls, stopAfterSouls)) {
                    ctx.waitTicks(10);
                    break;
                }
                if (replay.isEmpty() && tick > 40 && tick % 20 == 0 && !ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(RUNNER, "isActive"))) {
                    break;
                }
            }
            if (!recordTo.isBlank()) {
                try {
                    Files.write(Path.of(recordTo), recording);
                    scenario.log("recorded " + recording.size() + " ticks to " + recordTo);
                } catch (java.io.IOException e) {
                    scenario.log("could not write the recording: " + e);
                }
            }
            if (!replay.isEmpty()) {
                for (int k = 0; k < 6; k++) {
                    replayKey(ctx, k, false);
                }
            }
            o.collected = o.collectedAt.size();
            o.activeAtEnd = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(RUNNER, "isActive"));
            ctx.runOnClient(mc -> {
                o.rescues = (Integer) Mod.staticCall("pathfinding.AutoWalker", "rescuesPlanned");
                o.rescuesDone = (Integer) Mod.staticCall("pathfinding.AutoWalker", "rescuesDone");
                o.sidesteps = (Integer) Mod.staticCall("pathfinding.AutoWalker", "sidesteps");
                o.failsafes = (Integer) Mod.staticCall("pathfinding.AutoWalker", "failsafes");
                o.clicks = (Integer) Mod.staticCall(RUNNER, "clicksSent");
                Object sk = Mod.field("com.killer560.hub.pathfinding.AutoSoulRunner", "skippedThisRun");
                o.skipped = sk instanceof Integer i ? i : -1;
                Object reason = Mod.staticCall("pathfinding.AutoWalker", "stopReason");
                o.stopReason = reason == null ? "" : reason.toString();
            });
            ctx.runOnClient(mc -> Mod.staticCall(RUNNER, "stop", "testkit end", false));
            // Why each missed soul was missed: the mod's own lines about skipping, in order.
            List<String> why = new ArrayList<>();
            for (String l : LogTap.since(logMark)) {
                if (l.contains("skipping") || l.contains("No way out") || l.contains("no way back") || l.contains("Stopped")
                        || l.contains("could not be reached")) {
                    why.add(l.replaceAll("^.*?\\] ", ""));
                }
            }
            for (int i = 0; i < souls.size(); i++) {
                if (!o.collectedAt.containsKey(i)) {
                    JsonObject sj = souls.get(i).getAsJsonObject();
                    o.missed.add("soul " + i + " head " + sj.getAsJsonArray("head") + " node " + sj.get("node").getAsString());
                }
            }
            if (!why.isEmpty()) {
                o.missed.add("mod said: " + String.join(" / ", why.subList(Math.max(0, why.size() - 12), why.size())));
            }
        }
        return o;
    }
}
