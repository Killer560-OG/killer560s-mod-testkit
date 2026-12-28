package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ar-unsneak-node-1223 (his 12-23 Autopilot runs, 11:12:04 and 11:16:27 AM, Chains). The route ended in the crouch of its last
 * warp: the chest at its end is 4.39 blocks from a standing eye and 4.73 from a crouched one, so Auto Secret read "none close -
 * leaving this tick" and the next trip's sneak went down in the tick the route's let go. The chest was left, and to him the
 * unsneak never happened.
 *
 * <p>His exact Chains route ({@link SimAutoRoutesTests.ArUnsneakCases#CHAINS_ROUTE}, its last node the UNSNEAK) with a second
 * routed room through the east door, his Secret Aura settings (4.5 blocks, paused while sneaking), Auto Secret started on the
 * route's first node. After the last landing the server must hear the sneak go up within a tick, Secret Aura must open the end
 * chest, and only then may the trip to the next room warp - which it must. {@link EndChest}: the same with the route as it was
 * then, without the UNSNEAK: he stands up at its end for that chest alone.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAsUnsneakEnd1223Tests implements FabricClientGameTest {

    static final String NAME = "1223-sim-as-unsneak-end";
    static final String CHEST_NAME = "1224-sim-as-end-chest";
    private static final int GRID = 11;
    private static final String ROOM = "Chains";
    private static final String OUT_ROOM = "Long Hall";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String CLEAR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    /** The chest at the route's end, as the room was captured. */
    private static final int[] END_CHEST = {17, 86, 14};

    /** The case running: its name, and whether the route ends with the UNSNEAK node. */
    private static String name = NAME;
    private static boolean withNode = true;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, NAME, true);
    }

    @dev.testkit.harness.RequiresMod("killer560smod")
    public static final class EndChest implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, CHEST_NAME, false);
        }
    }

    private static void run(ClientGameTestContext ctx, String caseName, boolean unsneak) {
        if (Scenario.skip(caseName)) {
            return;
        }
        name = caseName;
        withNode = unsneak;
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 20);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            String code = ctx.computeOnClient(mc -> floorCode());
            SimPlannerGapsTests.buildFloor(ctx, name, code, "F4");   // no mimic: the route's own chest could be it
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"scenario over", true});
                }
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(CLEAR, "cancel");
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
                ModUnderTest.staticCall(SIM_STATE, "leave");
            });
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2400);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** The Dome case's floor (big enough for the floor graph to warm) with Chains in the Dome's place, its doorway east. */
    private static String floorCode() {
        String[] names = {"Entrance", "Pirate", "Beams", "Dueces", "Fairy", OUT_ROOM, ROOM};
        int cells = GRID * GRID;
        int[] room = new int[cells];
        int[] door = new int[cells];
        int[] rot = new int[cells];
        java.util.Arrays.fill(room, -1);
        int[][] rooms = {{10, 8, 0}, {8, 4, 1}, {9, 4, 1}, {10, 4, 1}, {10, 5, 1}, {10, 6, 1}, {8, 6, 2}, {6, 6, 3}, {4, 6, 4}, {8, 8, 5},
                {6, 8, 6}};
        int pirate = Math.floorMod(180 - SimAcDomeLever1128Tests.captureRotation("Pirate"), 360);
        for (int[] r : rooms) {
            room[r[1] * GRID + r[0]] = r[2];
            rot[r[1] * GRID + r[0]] = r[2] == 1 ? pirate : 0;
        }
        rot[8 * GRID + 6] = SimBeamsExit1129Tests.eastDoorRotation(ROOM);
        door[7 * GRID + 10] = 4;
        for (int[] d : new int[][]{{9, 6}, {7, 6}, {5, 6}, {8, 7}, {7, 8}}) {
            door[d[1] * GRID + d[0]] = 1;
        }
        try {
            Class<?> dec = Class.forName("com.killer560.hub.roomsim.MapCode$Decoded");
            Object d = dec.getConstructors()[0].newInstance(names, room, door, rot);
            return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded", new Class<?>[]{dec},
                    new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The world spot of a room-relative one. Client thread. */
    private static Vec3 real(int id, double x, double y, double z) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{id});
        try {
            Object frame = Class.forName(COORDS + "$Frame").getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(ROOM, cr[0], cr[1], cr[2]);
            return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class, double.class,
                    double.class}, new Object[]{frame, x, y, z});
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Vec3 spot(ClientGameTestContext ctx, int id, JsonObject node) {
        return ctx.computeOnClient(mc -> real(id, node.get("x").getAsDouble(), node.get("y").getAsDouble(), node.get("z").getAsDouble()));
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room chains = rooms.stream().filter(r -> r.name().equals(ROOM)).findFirst().orElse(null);
        SimAutoSecretTests.Room out = rooms.stream().filter(r -> r.name().equals(OUT_ROOM)).findFirst().orElse(null);
        println("rooms " + rooms);
        if (chains == null || out == null || chains.unfound() < 1 || out.unfound() < 1) {
            failures.add(ROOM + " " + chains + " / " + OUT_ROOM + " " + out + " - not a reproduction");
            return;
        }
        JsonArray nodes = JsonParser.parseString(SimAutoRoutesTests.ArUnsneakCases.CHAINS_ROUTE).getAsJsonArray();
        JsonObject lastNode = nodes.get(nodes.size() - 1).getAsJsonObject();
        Vec3 start = spot(ctx, chains.id(), nodes.get(0).getAsJsonObject());
        Vec3 last = spot(ctx, chains.id(), lastNode);
        BlockPos chest = BlockPos.containing(ctx.computeOnClient(mc -> real(chains.id(), END_CHEST[0] + 0.5, END_CHEST[1] + 0.5,
                END_CHEST[2] + 0.5)));
        ctx.waitTicks(100);   // the floor graph's warm-up
        ctx.runOnClient(mc -> {
            // Both off until Auto Secret starts: Auto Routes would run the route the moment he is put on its first node.
            ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", false);
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
        });
        SimAutoRoutesTests.giveHotbar(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        JsonObject outRoute = SimAutoSecretTests.routeFor(ctx, out);
        if (outRoute == null) {
            failures.add("no stand for a route in " + OUT_ROOM);
            return;
        }
        JsonObject route = new JsonObject();
        JsonArray copy = new JsonArray();
        for (JsonElement e : nodes) {
            if (withNode || e != lastNode) {
                copy.add(e);
            }
        }
        route.add("nodes", copy);
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put(ROOM, route);
        routes.put(OUT_ROOM, outRoute);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        if (!SimPlannerGapsTests.place(ctx, start)) {
            failures.add("could not put him on the route's first node " + start + " (" + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        // The sim's secret chests appear when he comes near, as Hypixel's do.
        boolean isChest = ctx.computeOnClient(mc -> {
            try {
                return ((java.util.Collection<?>) Class.forName("com.killer560.hub.roomsim.SimSecrets").getField("PLACED_CHESTS")
                        .get(null)).contains(chest);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        println(ROOM + " first node " + start + ", last " + last + ", end chest " + chest + " is a secret chest " + isChest + ": "
                + String.format(java.util.Locale.ROOT, "%.2f from the standing eye, %.2f from the crouched one", reach(last, 1.62, chest),
                reach(last, 1.27, chest)));
        if (!isChest) {
            failures.add("no secret chest at " + chest + " - not a reproduction");
            return;
        }
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> {
            SimAutoRoutesTests.ArUnsneakCases.hisAura();
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
            return (Boolean) ModUnderTest.staticCall(AS, "start");
        });
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Auto Secret refused to start");
            return;
        }
        String clickAt = "pos=" + chest.getX() + "," + chest.getY() + "," + chest.getZ();
        long land = -1;
        long up = -1;
        long clicked = -1;
        long firstOut = -1;
        long arrived = -1;
        StringBuilder sneak = new StringBuilder();
        for (int t = 0; t < 900; t++) {
            ctx.waitTicks(1);
            long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(CLEAR, "clientTick"));
            boolean shift = ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift());
            if (land < 0 && ctx.computeOnClient(mc -> mc.player.position().distanceTo(last) < 0.6)) {
                land = now;
            }
            if (land < 0) {
                if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                    break;
                }
                continue;
            }
            if (sneak.length() < 80) {
                sneak.append(shift ? 'S' : '.');
            }
            if (up < 0 && !shift) {
                up = now;
            }
            if (clicked < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("[SecretAura] click sent") && l.contains(clickAt))) {
                clicked = now;
            }
            if (firstOut < 0) {
                firstOut = firstHop(ctx, land);
            }
            if (OUT_ROOM.equals(ctx.computeOnClient(SimAsDomeNoWay1128Tests::roomAt))) {
                arrived = now;
                break;
            }
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[STDOUT]")) {
                continue;
            }
            if (l.contains("[AutoSecret]") || l.contains("[SecretAura] click sent") || l.contains("[SecretAura] held")
                    || l.contains("[AutoRoutes]") && (l.contains("acted") || l.contains("await") || l.contains("complete")
                    || l.contains("released") || l.contains("Stopped"))) {
                String p = l.replaceAll("^.*?(\\[AutoSecret\\]|\\[SecretAura\\]|\\[AutoRoutes\\])", "$1");
                println("log: " + (p.length() > 260 ? p.substring(0, 260) + "..." : p));
            }
        }
        println("RESULT from the last landing (tick " + land + "): the sneak went up " + after(up, land) + ", end chest clicked "
                + after(clicked, land) + ", first warp out " + after(firstOut, land) + ", in " + OUT_ROOM + " " + after(arrived, land)
                + "; sneak the server heard " + sneak);
        if (land < 0) {
            failures.add("the route never brought him to its last spot - not a reproduction");
            return;
        }
        if (withNode && (up < 0 || up - land > 1)) {
            failures.add("the server heard the sneak go up " + after(up, land) + " after the last landing (" + sneak + ")");
        }
        if (clicked < 0) {
            failures.add("Secret Aura never opened the chest at the route's end (" + LogTap.since(mark).stream()
                    .filter(l -> l.contains("at the route's end") && l.contains(ROOM)).map(l -> l.replaceAll("^.*?\\[AutoSecret\\] ", ""))
                    .findFirst().orElse("no last-node line") + ")");
        } else if (firstOut >= 0 && firstOut < clicked) {
            failures.add("the trip out warped " + (clicked - firstOut) + " tick(s) before the end chest was clicked");
        }
        if (arrived < 0) {
            failures.add("he never went on to " + OUT_ROOM);
        }
    }

    /** The tick of the first map trip warp at or after {@code from}, or -1. */
    @SuppressWarnings("unchecked")
    private static long firstHop(ClientGameTestContext ctx, long from) {
        return ctx.computeOnClient(mc -> ((List<Long>) ModUnderTest.staticCall(CLEAR, "hopSendTicks")).stream()
                .filter(h -> h >= from).findFirst().orElse(-1L));
    }

    private static String after(long tick, long land) {
        return tick < 0 ? "never" : "+" + (tick - land);
    }

    /** From an eye {@code height} over {@code feet} to the nearest point of the chest's box, as Secret Aura measures it. */
    private static double reach(Vec3 feet, double height, BlockPos chest) {
        Vec3 eye = feet.add(0, height, 0);
        double dx = Math.max(Math.max(chest.getX() + 0.0625 - eye.x, 0), eye.x - (chest.getX() + 0.9375));
        double dy = Math.max(Math.max(chest.getY() - eye.y, 0), eye.y - (chest.getY() + 0.875));
        double dz = Math.max(Math.max(chest.getZ() + 0.0625 - eye.z, 0), eye.z - (chest.getZ() + 0.9375));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static void println(String s) {
        System.out.println("[" + name + "] " + s);
    }
}
