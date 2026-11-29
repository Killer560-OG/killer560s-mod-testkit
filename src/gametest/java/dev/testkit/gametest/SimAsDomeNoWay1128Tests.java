package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * reledger-fixes-c-1128 item 7 (mod rlfc-noway; his 11-27 11:18 PM run, Dome, 47 ticks). Auto Secret's route ended on the
 * Dome's top (-80.5, 77, -67.5), where the only way out is the door the room's lever drops. Its trips found no way
 * (rightly) and each cost a fixed wait: 10 ticks in TRAVEL for a plan that had failed inside one tick, then a 10-tick
 * settle, and the trip planned while the lever was still being taken counted as a failed trip of the room it went to.
 *
 * <p>The Dome case's floor ({@link SimAcDomeLever1128Tests}), a one-node route on the Dome's top and one in the room
 * through the door, Auto Secret started on the top. Two runs, the floor built again between them:
 * <ol>
 *   <li><b>the test's lever</b> (Secret Aura off): the route ends, the trip to the next room finds no way; the test
 *       clicks the lever {@link #LEVER_AFTER_TICKS} ticks after the route's end. The first warp out must go within
 *       {@link #MAX_AFTER_DOOR} ticks of the door's blocks going (origin: the rest of a 10-tick wait or settle, or
 *       both), and the room must not be left out.</li>
 *   <li><b>Secret Aura's lever</b>: the route ends with the lever in the aura's reach, so the last-node wait holds the
 *       next warp. A trip that finds no way during that wait must not be counted, and the warp out goes within
 *       {@link #MAX_AFTER_DOOR} ticks of the door going.</li>
 * </ol>
 * Both runs first prove the reproduction: a trip did fail for want of a way before the door went, and the door went.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAsDomeNoWay1128Tests implements FabricClientGameTest {

    static final String NAME = "1128-sim-as-dome-noway";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String LEVERS = "com.killer560.hub.roomsim.SimRoomLevers";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String OUT_ROOM = "Long Hall";
    /** Run 1: ticks after the Dome route's end that the test clicks the lever (inside origin's first wait or settle). */
    private static final int LEVER_AFTER_TICKS = 12;
    /** Ticks at most from the door's blocks going (on the client) to the first warp out: the search and the sneak. */
    private static final int MAX_AFTER_DOOR = 6;

    private static final Pattern FINISHED = Pattern.compile("\\[AutoSecret\\] route (.+?) finished \\(tick (\\d+)\\)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Secret is cheat build only
            Scenario.skipped(NAME, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            String code = ctx.computeOnClient(mc -> SimAcDomeLever1128Tests.floorCode());
            for (boolean aura : new boolean[]{false, true}) {
                String label = aura ? "Secret Aura's lever" : "the test's lever";
                List<String> f = new ArrayList<>();
                try {
                    SimPlannerGapsTests.buildFloor(ctx, NAME, code);
                    body(ctx, f, aura, label);
                } finally {
                    stopAutoSecret(ctx);
                    ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
                }
                println(label + ": " + (f.isEmpty() ? "ok" : f.size() + " problem(s)"));
                f.forEach(x -> failures.add(label + ": " + x));
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            stopAutoSecret(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void stopAutoSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"scenario over", true});
            }
        });
        ctx.waitTicks(5);
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, boolean aura, String label) {
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        BlockPos lever = ctx.computeOnClient(mc -> captured(22, 75, 7));
        BlockPos doorBlock = ctx.computeOnClient(mc -> captured(21, 79, 5));
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room dome = rooms.stream().filter(r -> r.name().equals("Dome")).findFirst().orElse(null);
        SimAutoSecretTests.Room out = rooms.stream().filter(r -> r.name().equals(OUT_ROOM)).findFirst().orElse(null);
        println(label + ": sim y offset " + off + ", lever " + lever + ", a door block " + doorBlock + ", rooms " + rooms);
        if (dome == null || out == null || lever == null || doorBlock == null || dome.unfound() < 1 || out.unfound() < 1) {
            failures.add("Dome " + dome + " / " + OUT_ROOM + " " + out + " / lever " + lever + " - not a reproduction");
            return;
        }
        Vec3 feet = new Vec3(-80.5, 77.0 + off, -67.5);
        ctx.waitTicks(100);   // the floor graph's warm-up
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CHEAT_CFG);
            // Both off until Auto Secret starts: Auto Routes ran the one-node route the moment he was put on it (so it
            // counted as already run), and Secret Aura took the lever before the door was looked at.
            ModUnderTest.set(cfg, "setSecretAuraEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", false);
            ModUnderTest.set(cfg, "setAuraLevers", true);
            ModUnderTest.set(cfg, "setAuraChests", false);
            ModUnderTest.set(cfg, "setAuraEssence", false);
            ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
            ModUnderTest.set(cfg, "setAuraRange", 4.5);
            ModUnderTest.set(cfg, "setAuraCooldownMs", 100);
            ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
        });
        JsonObject outRoute = SimAutoSecretTests.routeFor(ctx, out);
        if (outRoute == null) {
            failures.add("no stand for a route in " + OUT_ROOM);
            return;
        }
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put("Dome", ctx.computeOnClient(mc -> nodeAt("Dome", dome.id(), feet)));
        routes.put(OUT_ROOM, outRoute);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        if (!SimPlannerGapsTests.place(ctx, feet)) {
            failures.add("could not put him on the Dome's top (" + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        if (!ctx.computeOnClient(mc -> !mc.level.getBlockState(doorBlock).isAir())) {
            failures.add("the Dome's door is already open - not a reproduction");
            return;
        }
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", aura);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            return (Boolean) ModUnderTest.staticCall(AS, "start");
        });
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Auto Secret refused to start");
            return;
        }
        long routeEnd = -1;
        long doorGone = -1;
        long clicked = -1;
        long firstFail = -1;
        long waitOver = -1;
        int failsBeforeDoor = 0;
        int countedInWait = 0;
        int seen = 0;
        String phases = "";
        String lastPhase = "";
        for (int t = 0; t < 400; t++) {
            ctx.waitTicks(1);
            long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(EXECUTOR, "clientTick"));
            if (doorGone < 0 && ctx.computeOnClient(mc -> mc.level.getBlockState(doorBlock).isAir())) {
                doorGone = now;
            }
            String phase = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AS, "phaseName"));
            if (!phase.equals(lastPhase)) {
                phases += (phases.isEmpty() ? "" : " > ") + phase + "@" + now;
                lastPhase = phase;
            }
            List<String> log = LogTap.since(mark);
            for (; seen < log.size(); seen++) {
                String l = log.get(seen);
                Matcher f = FINISHED.matcher(l);
                if (routeEnd < 0 && f.find() && f.group(1).equals("Dome")) {
                    routeEnd = Long.parseLong(f.group(2));
                }
                if (routeEnd < 0 && l.contains("Route \"Dome\" complete")) {
                    routeEnd = now;   // Auto Routes armed it itself, the tick Auto Secret started
                }
                if (l.contains("[AutoSecret] Dome: ") && l.contains("last-node wait") && waitOver < 0) {
                    waitOver = now;
                }
                if (l.contains("[AutoSecret] trip to " + OUT_ROOM + " failed")) {
                    if (firstFail < 0) {
                        firstFail = now;
                    }
                    if (doorGone < 0) {
                        failsBeforeDoor++;
                    }
                    if (aura && waitOver < 0 && l.contains("trying again")) {
                        countedInWait++;
                    }
                }
            }
            if (!aura && clicked < 0 && routeEnd >= 0 && now - routeEnd >= LEVER_AFTER_TICKS) {
                String click = ctx.computeOnClient(mc -> click(mc, lever));
                clicked = now;
                println(label + ": lever click at tick " + now + " (" + (now - routeEnd) + " after the route's end): " + click);
                if (!click.startsWith("ok")) {
                    failures.add("the lever click did not go: " + click);
                    return;
                }
            }
            boolean inOut = ctx.computeOnClient(mc -> OUT_ROOM.equals(roomAt(mc)));
            if (inOut && doorGone >= 0 && now - doorGone > 40
                    || !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        @SuppressWarnings("unchecked")
        List<Long> hops = ctx.computeOnClient(mc -> (List<Long>) ModUnderTest.staticCall(EXECUTOR, "hopSendTicks"));
        long firstOut = -1;
        for (long h : hops) {
            if (doorGone >= 0 && h >= doorGone) {
                firstOut = h;
                break;
            }
        }
        String endRoom = ctx.computeOnClient(SimAsDomeNoWay1128Tests::roomAt);
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoSecret]") && (l.contains("trip to") || l.contains("route ") || l.contains("no way out")
                    || l.contains("target ") || l.contains("last-node wait") || l.contains("route's end")
                    || l.contains("stopped")) || l.contains("[Path] running ") || l.contains("[Path] no way out")
                    || l.contains("[SecretAura] click sent")) {
                String p = l.replaceAll("^.*?(\\[AutoSecret\\]|\\[Path\\]|\\[SecretAura\\])", "$1");
                println(label + " log: " + (p.length() > 260 ? p.substring(0, 260) + "..." : p));
            }
        }
        boolean leftOut = log.stream().anyMatch(l -> l.contains("[AutoSecret] trip to " + OUT_ROOM + " failed")
                && l.contains("leaving it out"));
        println(label + ": RESULT route end " + routeEnd + ", first failed trip seen " + (firstFail < 0 ? "never"
                : "+" + (firstFail - routeEnd)) + ", " + failsBeforeDoor + " failed trip(s) before the door went, door gone "
                + (doorGone < 0 ? "never" : "+" + (doorGone - routeEnd)) + ", first warp out " + (firstOut < 0 ? "never"
                : "+" + (firstOut - routeEnd) + " (" + (firstOut - doorGone) + " tick(s) after the door went)")
                + ", ended in " + endRoom + "; phases " + phases
                + (aura ? "; last-node wait over " + (waitOver < 0 ? "never" : "+" + (waitOver - routeEnd)) + ", "
                + countedInWait + " trip(s) counted as failed during it" : ""));
        if (routeEnd < 0) {
            failures.add("the Dome route never ran to its end - not a reproduction");
            return;
        }
        if (doorGone < 0) {
            failures.add("the lever never dropped the door - the feature under test never had its chance");
            return;
        }
        boolean held = log.stream().anyMatch(l -> l.contains("[AutoSecret] Dome: ") && l.contains("lever")
                && l.contains("still being taken"));
        if (aura && (failsBeforeDoor < 1 || !held)) {
            // The sim drops the door 2 ticks after the aura's click (Hypixel took 20 to 30), so a trip does not always
            // fail inside the wait here. Said, not failed: the first run is the proof of the retry.
            println(label + ": NOT REPRODUCED in this run (" + failsBeforeDoor + " failed trip(s) before the door, last-node "
                    + "wait held " + held + ") - only the exit is checked");
        } else if (failsBeforeDoor < 1) {
            failures.add("no trip failed for want of a way before the door went - not a reproduction");
            return;
        }
        if (firstOut < 0 || "Dome".equals(endRoom)) {
            failures.add("he never got out through the dropped door (first warp out " + firstOut + ", ended in " + endRoom
                    + (leftOut ? ", " + OUT_ROOM + " was left out" : "") + ")");
        } else if (firstOut - doorGone > MAX_AFTER_DOOR && (!aura || failsBeforeDoor >= 1)) {
            failures.add("the first warp out went " + (firstOut - doorGone) + " tick(s) after the door dropped (at most "
                    + MAX_AFTER_DOOR + "): a fixed wait, not the door, decided it");
        }
        if (leftOut) {
            failures.add(OUT_ROOM + " was left out for trips that failed before the door dropped");
        }
        if (countedInWait > 0 && held) {
            failures.add(countedInWait + " trip(s) counted as failed while the lever was still being taken");
        }
    }

    private static String click(net.minecraft.client.Minecraft mc, BlockPos lever) {
        Vec3 eye = mc.player.getEyePosition();
        var shape = mc.level.getBlockState(lever).getShape(mc.level, lever);
        if (shape.isEmpty()) {
            return "no lever block at " + lever + ": " + mc.level.getBlockState(lever);
        }
        Vec3 center = shape.bounds().getCenter().add(lever.getX(), lever.getY(), lever.getZ());
        Vec3 dir = center.subtract(eye).normalize();
        BlockHitResult hit = shape.clip(eye, eye.add(dir.scale(eye.distanceTo(center) + 1.5)), lever);
        if (hit == null) {
            return "no surface hit";
        }
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        return "ok, sneaking " + mc.player.isShiftKeyDown();
    }

    private static String roomAt(net.minecraft.client.Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                new Object[]{mc.player.getX(), mc.player.getZ()});
        return r < 0 ? "no room" : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
    }

    /** A one-node route (a ROTATE start node) with his feet at {@code feet}. Client thread. */
    private static JsonObject nodeAt(String room, int id, Vec3 feet) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{id});
        Object frame;
        try {
            frame = Class.forName("com.killer560.hub.autoroutes.RouteCoords$Frame")
                    .getConstructor(String.class, int.class, int.class, int.class).newInstance(room, cr[0], cr[1], cr[2]);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Vec3 rel = (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toRelative",
                new Class<?>[]{frame.getClass(), Vec3.class}, new Object[]{frame, feet});
        JsonObject node = new JsonObject();
        node.addProperty("type", "ROTATE");
        node.addProperty("x", rel.x);
        node.addProperty("y", rel.y);
        node.addProperty("z", rel.z);
        node.addProperty("yaw", 0f);
        node.addProperty("pitch", 0f);
        node.addProperty("start", true);
        JsonArray nodes = new JsonArray();
        nodes.add(node);
        JsonObject route = new JsonObject();
        route.add("nodes", nodes);
        return route;
    }

    private static BlockPos captured(int x, int y, int z) {
        return (BlockPos) ModUnderTest.staticCall(LEVERS, "capturedWorld",
                new Class<?>[]{String.class, int.class, int.class, int.class}, new Object[]{"Dome", x, y, z});
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
