package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * 1210-modules-simhooks (mod ms1210-simhooks): what the Dungeon Sim asks of other features ({@code dungeon.SimHost}) is one
 * slot per answering feature. With legacy in the jar every slot holds the feature's answer (and the answer is the
 * feature's own value); without it every slot holds SimHost's default and the sim's callers still answer. Auto Puzzles
 * sets its slot from its own module.
 */
final class SimHostCases {

    static final String NAME = "1210-modules-simhooks";
    private static final String HOST = "com.killer560.hub.dungeon.SimHost";
    private static final List<String> SLOTS = List.of("ether", "solvers", "runs", "map", "pillarGlass", "deviceRestart",
            "essenceTaken", "roomSpot", "architectDraft", "keyPickupRange", "routeNodes", "modUsers");

    private SimHostCases() {
    }

    static void run(LogicCase c) {
        if (!Mod.has("dungeon.SimHost") || Arrays.stream(Mod.cls("dungeon.SimHost").getFields()).noneMatch(f -> f.getName().equals("ether"))) {
            c.note("SKIP: needs a jar from ms1210-simhooks on (SimHost has no slots)");
            return;
        }
        // From ms1210-final on there is no legacy module: core's FeatureSimHost fills each slot whose module is in the jar.
        boolean split = Mod.has("FeatureSimHost");
        boolean legacy = split || installed("legacy");
        boolean puzzles = installed("autopuzzles");
        boolean sim = installed("sim");
        // From ms1210-routes on these two come from their own modules; an older jar sets them from legacy.
        boolean moved = Mod.has("util.ClickGap");
        boolean pilot = moved ? installed("autoclear") : legacy;
        boolean routes = moved ? installed("autoroutes") : legacy;
        // From ms1210-ap3blink on the sim sets the etherwarp math itself. Told by a library class: a jar without the sim
        // has no roomsim class to look for.
        boolean etherMoved = Mod.has("pathfinding.TrapWalk");
        for (String f : SLOTS) {
            boolean bySim = f.equals("ether") && etherMoved;
            // Legacy fills these only when the feature's own module is in the jar.
            String by = switch (f) {
                case "solvers" -> "puzzlesolvers";
                case "runs" -> "runsummary";
                case "architectDraft" -> "architect";
                case "modUsers" -> "modusers";
                case "pillarGlass" -> "diorite";
                case "map" -> split ? "livemap" : "legacy";
                case "essenceTaken" -> split ? "secretwaypoints" : "legacy";
                case "roomSpot" -> split ? "lib-auto" : "legacy";
                default -> split ? "core" : "legacy";
            };
            boolean want = bySim ? sim : f.equals("keyPickupRange") ? pilot : f.equals("routeNodes") ? routes : legacy && installed(by);
            c.eq("SimHost." + f + " holds a feature's answer iff its owner is in the jar (" + owner(f) + ")", want, !owner(f).startsWith(HOST));
        }
        c.eq("SimHost.puzzleFailed is set by the Auto Puzzles module iff it is in the jar", puzzles,
                owner("puzzleFailed").startsWith("com.killer560.hub.autopuzzles.AutoPuzzlesModule"));
        c.check("PuzzleHooks has no simFailed any more", !Mod.has("autopuzzles.PuzzleHooks")
                || Arrays.stream(Mod.cls("autopuzzles.PuzzleHooks").getDeclaredFields()).noneMatch(f -> f.getName().equals("simFailed")));

        double keyRange = ((DoubleSupplier) Mod.field("dungeon.SimHost", "keyPickupRange")).getAsDouble();
        int[] doors = (int[]) iface("map", "MapLook", "doorColors");
        int[] spot = (int[]) ((Function<String, int[]>) Mod.field("dungeon.SimHost", "roomSpot")).apply("Teleport Maze");
        boolean[] draft = ((Supplier<boolean[]>) Mod.field("dungeon.SimHost", "architectDraft")).get();
        int nodes = ((ToIntFunction<String>) Mod.field("dungeon.SimHost", "routeNodes")).applyAsInt("Zz No Such Room");
        double eye = ((Number) iface("ether", "Ether", "eye")).doubleValue();
        boolean water = (Boolean) iface("solvers", "Solvers", "waterOptimizedPath");
        List<String> users = new ArrayList<>();
        ((java.util.function.Consumer<java.util.function.Consumer<String>>) Mod.field("dungeon.SimHost", "modUsers")).accept(users::add);
        c.eq("architect draft answers three switches", 3, draft.length);
        c.eq("a room with no route has 0 nodes", 0, nodes);
        if (split ? installed("livemap") && installed("lib-auto") : legacy) {
            if (pilot) {
                c.eq("key pickup range is Autopilot's", (Double) Mod.call(Mod.cfg("autosecret.AutoSecretConfig"), "keyPickupRange"), keyRange);
            }
            Object map = Mod.cfg("livemap.LiveMapConfig");
            c.eq("door colors are the map's", Arrays.toString(new int[]{(Integer) Mod.call(map, "getColorWitherDoor"),
                    (Integer) Mod.call(map, "getColorBlood"), (Integer) Mod.call(map, "getColorEntrance")}), Arrays.toString(doors));
            c.eq("the Teleport Maze spot is the Interactive Map's", Arrays.toString((int[]) Mod.staticCall(
                    "livemap.autoclear.AutoClearUtils", "roomOverride", "Teleport Maze")), Arrays.toString(spot));
            if (installed("puzzlesolvers")) {
                c.eq("Water Board's Optimized Path is the solver's", Mod.call(Mod.cfg("puzzlesolvers.WaterSolverConfig"), "isOptimizedPath"), water);
            }
            if (installed("architect")) {
                c.eq("the architect draft is its config's", Mod.call(Mod.cfg("architect.ArchitectDraftConfig"), "isAutoRestart"), draft[1]);
            }
            if (installed("i4sensors")) {
                @SuppressWarnings("unchecked")
                java.util.Set<Object> hits = (java.util.Set<Object>) Mod.field("i4sensors.I4SolverFeature", "hits");
                hits.add(net.minecraft.core.BlockPos.ZERO);
                ((java.util.function.Consumer<Boolean>) Mod.field("dungeon.SimHost", "deviceRestart")).accept(false);
                c.check("an i4 device restart reaches the I4 Solver through the chain (its hits cleared)", hits.isEmpty(), hits.toString());
            }
        } else {
            c.eq("door colors are the default", Arrays.toString(new int[]{0xFF000000, 0xFFB23030, 0xFF00AA00}), Arrays.toString(doors));
            c.check("no Interactive Map spot", spot == null);
            c.eq("no mod users", 0, users.size());
            c.check("key range is Hypixel's default (" + keyRange + ")", keyRange > 0);
        }
        if (etherMoved ? sim : legacy) {
            c.eq("the etherwarp eye is lib-movement's sneaking eye", (Double) Mod.staticCall("livemap.autoclear.TeleportUtils", "eyeHeight", true), eye);
        } else {
            c.eq("eye is the default", 1.62, eye);
        }
        if (sim) {
            c.eq("the sim's key range asks SimHost", keyRange, (Double) Mod.staticCall("roomsim.SimKeys", "pickupRange"));
            c.eq("the sim's route nodes ask SimHost", 0, Mod.staticCall("roomsim.SimRoomRoutes", "routeNodes", "Zz No Such Room"));
            Object names = Mod.staticCall("roomsim.SimMultiplayerScreen", "candidates");
            c.check("the co-op invite list builds (friends, best friends, mod users)", names instanceof List<?>, String.valueOf(names));
        }
        c.note("legacy " + legacy + ", sim " + sim + ", autopuzzles " + puzzles + "; key range " + keyRange + ", eye " + eye
                + ", mod users " + users.size());
    }

    private static boolean installed(String id) {
        return (Boolean) Mod.staticCall("modules.Modules", "installed", id);
    }

    private static String owner(String field) {
        Object v = Mod.field("dungeon.SimHost", field);
        return v == null ? "null" : v.getClass().getName();
    }

    private static Object iface(String field, String type, String method) {
        try {
            return Mod.cls("dungeon.SimHost$" + type).getMethod(method).invoke(Mod.field("dungeon.SimHost", field));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SimHost." + field + "." + method + " threw", e);
        }
    }
}
