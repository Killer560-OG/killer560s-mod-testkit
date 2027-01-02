package dev.testkit.gametest;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * archway-missed-1230: Pick Up Missed Secrets warps one block beside his Archway item and said "no way". The item lies
 * two below its spot, as his run logs show it (the Magnetic Talisman still reaches it), in all four room turns; and,
 * "under", an item at rest on the lower floor, 2.5 below its spot and past the talisman (alpha, 01-01), in all four turns;
 * "late", an item at its spot that is only shown once he has stood by it. Each must end with the item collected. "gone":
 * no item ever shows and the tab counts every crypt, so the route's crypt node is not run again for it.
 */
public class SimArchwayMissed1230Tests implements net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest {

    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SECRET_ITEMS = "com.killer560.hub.roomsim.SimSecretItems";
    private static final String SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";

    static final String R0 = "1230-sim-archway-sunk-r0";
    static final String R90 = "1230-sim-archway-sunk-r90";
    static final String R180 = "1230-sim-archway-sunk-r180";
    static final String R270 = "1230-sim-archway-sunk-r270";
    static final String LATE = "1230-sim-archway-late";
    static final String GONE = "1230-sim-archway-gone";

    private record Case(String name, int rotation, int below) {
        boolean sunk() {
            return below > 0;
        }

        /** On the lower floor: only from down there is it picked up. */
        boolean under() {
            return below == 3;
        }
    }

    private static final List<Case> CASES = List.of(
            new Case(R0, 0, 2), new Case(R90, 90, 2),
            new Case(R180, 180, 2), new Case(R270, 270, 2),
            new Case("0101-sim-archway-under-r0", 0, 3), new Case("0101-sim-archway-under-r90", 90, 3),
            new Case("0101-sim-archway-under-r180", 180, 3), new Case("0101-sim-archway-under-r270", 270, 3),
            new Case(LATE, 0, 0),
            new Case(GONE, 0, 0));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> bad = new ArrayList<>();
        for (Case c : CASES) {
            try {
                one(ctx, c);
            } catch (AssertionError e) {
                bad.add(c.name() + ": " + e.getMessage());   // each under its own name in the report
            }
        }
        if (!bad.isEmpty()) {
            throw new AssertionError(String.join(" | ", bad));
        }
    }

    private static String floor(int rotation) {
        int[] room = new int[121];
        int[] turn = new int[121];
        java.util.Arrays.fill(room, -1);
        room[0] = 0;
        for (int cell : rotation % 180 == 0 ? new int[]{2, 3, 4} : new int[]{2, 13, 24}) {
            room[cell] = 1;
            turn[cell] = rotation;
        }
        int[] door = new int[121];
        door[1] = 1;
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

    private static Object secretItems(String field) {
        try {
            Field f = Class.forName(SECRET_ITEMS).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void spawn(ServerLevel level, BlockPos at) {
        try {
            Method m = Class.forName(SECRET_ITEMS).getDeclaredMethod("spawn", ServerLevel.class, BlockPos.class);
            m.setAccessible(true);
            m.invoke(null, level, at);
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
        List<String> facts = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            SimPlannerGapsTests.pasteFloor(ctx, name, floor(c.rotation()));
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{net.minecraft.client.Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning"), 400);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                    "setInteractiveMapEnabled", true));
            ctx.waitTicks(200);
            body(ctx, c, failures, facts);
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
        dev.testkit.harness.Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                String.join("; ", failures.isEmpty() ? facts : failures), List.of(), List.of());
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** Warps ordered onto the floor the item lies on; the item can show before he has to wait, so no WAIT line is needed. */
    private static long downWarps(List<String> log, BlockPos lies) {
        java.util.regex.Pattern down = java.util.regex.Pattern.compile("WARP for item .* it lies at -?\\d+, " + (lies.getY() + 1) + ", ");
        return log.stream().filter(l -> down.matcher(l).find()).count();
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, Case c, List<String> failures, List<String> facts) {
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
        BlockPos lies = spot.below(c.below());
        System.out.println("[" + name + "] the item secret is at " + spot.toShortString() + ", it will lie at "
                + lies.toShortString());
        // The sim's own drop is taken over: this case decides when it is shown and where it lies.
        Map<BlockPos, Integer> pending = (Map<BlockPos, Integer>) secretItems("PENDING");
        if (pending.remove(spot) == null) {
            failures.add("the sim has no item waiting at " + spot.toShortString() + " - not a reproduction");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                "setMissedSecrets", true));
        SimAutopilotTests.setMode(ctx, "SOLO", false);
        boolean gone = GONE.equals(name);
        if (gone) {
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
                for (int i = 0; i < 5; i++) {
                    ModUnderTest.staticCall(SCORE, "cryptBlown");
                }
            }));
            ctx.waitTicks(40);
        }
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        Map<UUID, BlockPos> live = (Map<UUID, BlockPos>) secretItems("LIVE");
        boolean[] shown = new boolean[1];
        int[] near = new int[1];
        int[] shownAt = {-1};
        // Where the server had him the tick before, and where a warp of his first put him on the item's floor.
        Vec3[] was = new Vec3[1];
        Vec3[] landed = new Vec3[1];
        boolean collected = false;
        int ticks = 0;
        for (int t = 0; t < 1600 && !collected; t++) {
            ctx.waitTicks(1);
            int tick = t;
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                    if (sp == null) {
                        return;
                    }
                    Vec3 now = sp.position();
                    if (shown[0] && landed[0] == null && was[0] != null && was[0].y - now.y > 1.5
                            && Math.abs(now.y - lies.getY() - 1.05) < 0.1   // a warp lands a whole block over the slab's base
                            && Math.hypot(now.x - lies.getX() - 0.5, now.z - lies.getZ() - 0.5) < 6.0) {
                        landed[0] = now;
                    }
                    was[0] = now;
                    if (gone || shown[0]) {
                        return;
                    }
                    double flat = Math.hypot(sp.getX() - spot.getX() - 0.5, sp.getZ() - spot.getZ() - 0.5);
                    boolean by = flat < 1.5 && Math.abs(sp.getY() - spot.getY()) < 1.0;
                    near[0] = by ? near[0] + 1 : 0;
                    // Sunk: there as he lands beside it. Late: only once he has stood by it.
                    if (c.sunk() ? by : near[0] >= 8) {
                        ServerLevel level = (ServerLevel) sp.level();
                        spawn(level, lies);
                        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(lies).inflate(0.5))) {
                            e.setPickUpDelay(20);
                        }
                        shown[0] = true;
                        shownAt[0] = tick;
                        System.out.println("[" + name + "] item shown, he is at " + sp.position());
                    }
                });
            });
            ctx.waitTicks(1);
            collected = shown[0] && !live.containsValue(lies);
            ticks = shown[0] ? 2 * (t - shownAt[0]) : 0;
            if (!(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[MissedSecrets]") || l.contains("[AutoSecret]")) {
                System.out.println("[" + name + "]   " + l.substring(0, Math.min(230, l.length())));
            }
        }
        int found = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SCORE, "foundInRoom",
                new Class<?>[]{String.class}, new Object[]{"Archway"}));
        System.out.println("[" + name + "] shown " + shown[0] + " at loop " + shownAt[0] + ", collected " + collected
                + ", Archway secrets found " + found + ", landed under at " + landed[0] + ", " + ticks + " ticks from shown to the end");
        facts.add("item at " + lies.toShortString() + " shown " + shown[0] + ", landed under at " + landed[0] + ", secrets " + found + ", " + ticks + " ticks from shown to the end");
        if (gone) {
            List<String> log = LogTap.since(mark);
            if (log.stream().noneMatch(l -> l.contains("tab counts every crypt"))
                    || log.stream().noneMatch(l -> l.contains("[MissedSecrets] Archway:") && l.contains(" for item "))) {
                failures.add("the crypt node was not skipped, or the item never gone to - not a reproduction");
            } else if (log.stream().anyMatch(l -> l.contains("go-back in Archway: warping onto"))) {
                failures.add("the route's crypt node was run again for an item no node takes");
            }
        } else if (!shown[0]) {
            failures.add("he did not get to, or stay, beside the item's spot");
        } else if (!collected) {
            failures.add("the item was not picked up (Archway secrets " + found + ")");
        } else if (c.under() && landed[0] == null) {
            failures.add("collected, but no warp put him on the item's own floor (y " + (lies.getY() + 1.05) + ")");
        } else if (c.under() && downWarps(LogTap.since(mark), lies) != 1) {
            failures.add(downWarps(LogTap.since(mark), lies) + " warps to the lower floor, not 1");
        } else if (found < 3) {
            failures.add("Archway counts " + found + " secret(s), not 3");
        }
    }
}
