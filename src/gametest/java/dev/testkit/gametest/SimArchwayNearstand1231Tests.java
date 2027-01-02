package dev.testkit.gametest;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * archway-nearstand-1231: his route's end in Archway, asked for the item it leaves while the full floor graph is not warm
 * yet (his Mac log 12:59:40): the quick graph only lands near the stand, on a ledge behind a wall, and the full graph is
 * warm 5 s later. The item must still be collected. His two places of the room on the floor (the quick graph's landings differ with the place).
 */
public class SimArchwayNearstand1231Tests implements net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest {

    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";

    static final String SOUTH = "1231-sim-archway-nearstand";
    static final String NORTH = "1231-sim-archway-nearstand-b";
    private static final String PATHS = "com.killer560.hub.livemap.autoclear.EtherwarpPathfinder";

    private record Case(String name, int[] cells) {
    }

    /** Both as his floors had it, turned 90: the item at -165,85,-94 and at -165,85,-126. */
    private static final List<Case> CASES = List.of(
            new Case(SOUTH, new int[]{68, 79, 90}), new Case(NORTH, new int[]{46, 57, 68}));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (Case c : CASES) {
            try {
                one(ctx, c);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static String floor(int[] cells) {
        int[] room = new int[121];
        int[] turn = new int[121];
        java.util.Arrays.fill(room, -1);
        room[cells[0] - 2] = 0;
        for (int cell : cells) {
            room[cell] = 1;
            turn[cell] = 90;
        }
        int[] door = new int[121];
        door[cells[0] - 1] = 1;
        try {
            Class<?> decoded = Class.forName("com.killer560.hub.roomsim.MapCode$Decoded");
            Object d = decoded.getConstructor(String[].class, int[].class, int[].class, int[].class)
                    .newInstance(new String[]{"Entrance", "Archway"}, room, door, turn);
            return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                    new Class<?>[]{decoded}, new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void setStatic(String cls, String field, Object value) {
        try {
            Field f = Class.forName(cls).getDeclaredField(field);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object getStatic(String cls, String field) {
        try {
            Field f = Class.forName(cls).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object get(Object on, String field) {
        try {
            Field f = on.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.get(on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The warm floor graphs with their full one swapped for a new, empty one over the same floor. */
    private static Object withColdFull(Object graphs) {
        try {
            String dir = "com.killer560.hub.livemap.autoclear.";
            Class<?> warp = Class.forName(dir + "WarpGraph");
            Class<?> rule = Class.forName(dir + "WarpGraph$LandingRule");
            Object full = get(graphs, "full");
            java.lang.reflect.Constructor<?> make = warp.getDeclaredConstructor(double.class, double.class, int.class,
                    rule, int.class, int.class);
            make.setAccessible(true);
            Object cold = make.newInstance(get(full, "range"), get(full, "standOffset"), get(full, "bucket"),
                    getStatic(PATHS, "graphRule"), get(full, "minY"), get(full, "maxY"));
            java.lang.reflect.Method tiles = warp.getDeclaredMethod("setTiles", Class.forName(dir + "WarpGraph$Tiles"));
            tiles.setAccessible(true);
            tiles.invoke(cold, getStatic(PATHS, "graphTiles"));
            java.lang.reflect.Constructor<?> both = graphs.getClass().getDeclaredConstructor(warp, warp);
            both.setAccessible(true);
            return both.newInstance(cold, get(graphs, "quick"));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void one(ClientGameTestContext ctx, Case c) {
        String name = c.name();
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Dungeon Autopilot is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"),
                    "setSecretAuraEnabled", true);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            SimPlannerGapsTests.pasteFloor(ctx, name, floor(c.cells()));
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{net.minecraft.client.Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning"), 400);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                    "setInteractiveMapEnabled", true));
            ctx.waitTicks(200);
            body(ctx, c, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            String before = routesBefore;
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"test over", true});
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                        "setMissedSecrets", false);
                try {
                    if (before == null) {
                        java.nio.file.Files.deleteIfExists(routesFile);
                    } else {
                        java.nio.file.Files.writeString(routesFile, before);
                    }
                } catch (java.io.IOException ignored) {
                    // cleanup must not replace the verdict
                }
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "reload");
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall(SIM_STATE, "leave");
                mc.execute(() -> {
                    if (mc.level != null) {
                        mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                        mc.disconnectWithSavingScreen();
                    }
                });
            });
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() -> dev.testkit.compat.McCompat.setScreen(mc,
                    new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, Case c, List<String> failures) {
        String name = c.name();
        SimAutopilotTests.writeRoutes(ctx, Map.of("Archway",
                JsonParser.parseString(SimMissedSecrets1226Tests.HIS_ROUTE).getAsJsonObject()));
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                String[] ids = {"ASPECT_OF_THE_VOID", "DUNGEONBREAKER", "SUPERBOOM_TNT", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
            });
        });
        ctx.waitTicks(10);
        SimAutopilotTests.Status arch = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Archway")) {
                arch = s;
            }
        }
        BlockPos stand = arch == null ? null : SimAutopilotTests.standOf(ctx, arch);
        if (stand == null || !SimPlannerGapsTests.place(ctx, new Vec3(stand.getX() + 0.5, stand.getY() + 1.0,
                stand.getZ() + 0.5))) {
            failures.add("Archway is not on the floor, or he cannot be put in it - not a reproduction");
            return;
        }
        ctx.waitTicks(20);
        BlockPos spot = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
            return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock",
                    new Class<?>[]{frame.getClass(), BlockPos.class}, new Object[]{frame, new BlockPos(10, 85, 27)});
        });
        System.out.println("[" + name + "] the item secret is at " + spot.toShortString());
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                "setMissedSecrets", true));
        SimAutopilotTests.setMode(ctx, "SOLO", false);
        // As at his run, made here and not left to timing: the quick graph warm, the full graph not begun until 100
        // ticks after the first warp to the item.
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(PATHS, "graphWarm"), 2400);
        Object warmed = ctx.computeOnClient(mc -> getStatic(PATHS, "graph"));
        ctx.runOnClient(mc -> {
            setStatic(PATHS, "warmInFlight", true);
            setStatic(PATHS, "graph", withColdFull(warmed));
        });
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        boolean collected = false;
        int asked = -1;
        boolean released = false;
        for (int t = 0; t < 1600 && !collected; t++) {
            if (asked < 0 && LogTap.since(mark).stream()
                    .anyMatch(l -> l.contains("[MissedSecrets] Archway: WARP for item 10,85,27"))) {
                asked = t;
            }
            if (!released) {
                boolean now = asked >= 0 && t - asked >= 100;
                released = now;
                ctx.runOnClient(mc -> {
                    if (now) {
                        setStatic(PATHS, "graph", warmed);
                        System.out.println("[" + name + "] the full floor graph is warm now");
                    }
                    setStatic(PATHS, "warmInFlight", !now);
                });
            }
            ctx.waitTicks(1);
            collected = found(ctx) >= 3;
            // A run that gave the item up and ended is given until the graph is warm to change its mind.
            if (released && !(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        ctx.runOnClient(mc -> {
            setStatic(PATHS, "graph", null);
            setStatic(PATHS, "warmInFlight", false);
        });
        for (String l : LogTap.since(mark)) {
            if (l.contains("[MissedSecrets]") || l.contains("[AutoSecret]") || l.contains("[Path]")) {
                System.out.println("[" + name + "]   " + l.substring(0, Math.min(330, l.length())));
            }
        }
        List<String> log = LogTap.since(mark);
        int warp = -1;
        for (int i = 0; i < log.size() && warp < 0; i++) {
            if (log.get(i).contains("[MissedSecrets] Archway: WARP for item 10,85,27")) {
                warp = i;
            }
        }
        boolean near = warp >= 0 && log.subList(warp, log.size()).stream()
                .anyMatch(l -> l.contains("near: the block itself cannot be reached") && l.contains("on the quick graph"));
        System.out.println("[" + name + "] collected " + collected + ", near " + near + ", Archway secrets found "
                + found(ctx));
        if (warp < 0) {
            failures.add("the item was never warped to - not a reproduction");
        } else if (!near) {
            failures.add("no plan toward the item ended near on the quick graph - not a reproduction");
        } else if (!collected) {
            failures.add("the item was not picked up (Archway secrets " + found(ctx) + ")");
        }
    }

    private static int found(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SCORE, "foundInRoom",
                new Class<?>[]{String.class}, new Object[]{"Archway"}));
    }
}
