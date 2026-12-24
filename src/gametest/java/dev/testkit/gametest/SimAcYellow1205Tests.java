package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * acyellow-1205 (killer560 12-05: "auto clear needs a separate setting to do yellow room as well"):
 * <b>1205-sim-ac-yellow</b> - a sim floor with a mob room on the blood rush and the yellow (CHAMPION) room off it, every
 * other mob room marked cleared. Blood Rush Split clears the rush room and leaves the yellow room's mob alive, with Clear
 * Yellow Room OFF and ON (killer560 2026-12-23: "for some reason it went and did yellow room during the blood rush").
 * Turned ON, the yellow room is what is left for after the rush ({@code yellowRoomLeft}), and its own clear kills the mob.
 */
public class SimAcYellow1205Tests implements FabricClientGameTest {

    static final String CASE = "1205-sim-ac-yellow";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String LIB = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE) || Scenario.legitSkip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(CASE, "cheat-build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIB, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIB, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> problems = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        Report.caseStarted(CASE);
        try {
            body(ctx, problems, facts);
        } catch (Throwable t) {
            problems.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.staticCall(AUTO, "cancel");
                Object cfg = ModUnderTest.config(AUTO_CONFIG);
                ModUnderTest.set(cfg, "setEnabled", false);
                try {
                    ModUnderTest.set(cfg, "setClearYellowRoom", false);
                } catch (Throwable ignored) {
                    // an old jar has no such setter; the body already failed on it
                }
                mc.options.renderDistance().set(renderBefore);
            });
            SimMobFloorTests.leave(ctx);
        }
        Report.caseFinished(CASE, problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                problems.isEmpty() ? String.join("; ", facts) : String.join("; ", problems), List.of(), List.of());
        SuiteVerdict.finished(CASE);
        if (!problems.isEmpty()) {
            throw new AssertionError(CASE + ": " + String.join("; ", problems));
        }
        System.out.println("[" + CASE + "] PASS " + facts);
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setClearYellowRoom", false));
        } catch (Throwable t) {
            problems.add("AutoClearConfig.setClearYellowRoom missing (a jar without Clear Yellow Room): " + t);
            return;
        }
        // A floor generated at random has no yellow room about half the time: pin a one-cell one.
        List<String> champions = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (String n : (List<String>) ModUnderTest.staticCall(LIB, "names")) {
                if ("CHAMPION".equalsIgnoreCase((String) ModUnderTest.staticCall(FLOOR_GEN, "typeOf", new Class<?>[]{String.class},
                        new Object[]{n})) && (Boolean) ModUnderTest.staticCall(LIB, "isUsable", new Class<?>[]{String.class}, new Object[]{n})
                        && (Integer) ModUnderTest.staticCall(LIB, "cellFootprint", new Class<?>[]{String.class}, new Object[]{n}) == 1) {
                    out.add(n);
                }
            }
            return out;
        });
        if (champions.isEmpty()) {
            problems.add("no usable one-cell yellow room in the room library");
            return;
        }
        List<SimAutoClearTests.Room> rooms = null;
        SimAutoClearTests.Room rush = null;
        SimAutoClearTests.Room yellow = null;
        for (int attempt = 1; attempt <= 8 && (rush == null || yellow == null); attempt++) {
            String pin = champions.get((attempt - 1) % champions.size());
            int cell = new int[]{14, 15, 20, 9, 21, 8, 16, 26}[attempt - 1];
            String code = ctx.computeOnClient(mc -> {
                Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
                Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                        Map.class}, new Object[]{floor, 3, 4, Map.of(cell, pin)});
                if (planned == null || ((List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0])).isEmpty()) {
                    return null;
                }
                return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
            });
            if (code == null) {
                SimAutoClearTests.println("floor " + attempt + ": " + pin + " could not be pinned at cell " + cell);
                continue;
            }
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> {
                ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
                java.util.function.Consumer<Minecraft> build = c -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                        "build", new Class<?>[]{Minecraft.class, String.class}, new Object[]{c, code});
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                        java.util.function.Consumer.class, String.class}, new Object[]{mc, code, build, "Generating Floor 7"});
            }));
            ctx.waitFor(mc -> mc.level != null);
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitTicks(80);
            SimAutoClearTests.awaitFloorChunks(ctx);
            rooms = SimAutoClearTests.floor(ctx);
            rush = null;
            yellow = null;
            for (SimAutoClearTests.Room r : rooms) {
                if (r.mob() && !r.cleared() && r.rush() && rush == null && !"CHAMPION".equalsIgnoreCase(r.type())) {
                    rush = r;
                } else if (r.mob() && !r.cleared() && !r.rush() && "CHAMPION".equalsIgnoreCase(r.type())) {
                    yellow = r;
                }
            }
            SimAutoClearTests.println("floor " + attempt + ": rush mob room " + (rush == null ? "none" : rush.name())
                    + ", yellow room " + (yellow == null ? "none" : yellow.name()));
        }
        if (rush == null || yellow == null) {
            problems.add("no generated floor in 8 had a mob room on the blood rush and a yellow room off it");
            return;
        }
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "BAT_WAND"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        List<String> keep = List.of(rush.name(), yellow.name());
        for (SimAutoClearTests.Room r : rooms) {
            if (r.mob() && !keep.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(5);
        List<SimAutoClearTests.Placed> rushMobs = SimAutoClearTests.spawnIn(ctx, rush, 1, false);
        List<SimAutoClearTests.Placed> yellowMobs = SimAutoClearTests.spawnIn(ctx, yellow, 1, false);
        if (rushMobs.isEmpty() || yellowMobs.isEmpty()) {
            problems.add("could not place the mobs (rush " + rushMobs.size() + ", yellow " + yellowMobs.size() + ")");
            return;
        }
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });

        // OFF: the rush run clears the rush room and leaves the yellow room alone.
        SimAutoClearTests.setMode(ctx, "BLOOD_RUSH_SPLIT", "HYPERION");
        SimAutoClearTests.Result off = SimAutoClearTests.runCase(ctx, "yellow-off", () -> ModUnderTest.staticCall(AUTO, "start"));
        Map<UUID, String> aliveOff = SimAutoClearTests.aliveReport(ctx, concat(rushMobs, yellowMobs));
        facts.add("OFF: " + off + ", mobs " + aliveOff.values());
        if (!off.finished) {
            problems.add("OFF: still running at the time limit");
        }
        for (SimAutoClearTests.Placed p : rushMobs) {
            if (!"dead".equals(aliveOff.get(p.id()))) {
                problems.add("OFF: the rush room " + rush.name() + "'s mob is " + aliveOff.get(p.id()) + " (nothing was cleared)");
            }
        }
        for (SimAutoClearTests.Placed p : yellowMobs) {
            if (!"alive".equals(aliveOff.get(p.id()))) {
                problems.add("OFF: the yellow room " + yellow.name() + "'s mob is " + aliveOff.get(p.id()) + ", must be left alone");
            }
        }
        if (!problems.isEmpty()) {
            return;
        }

        // ON: a rush run still leaves it, and after the rush it is the room left to clear.
        Object leftOff = ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "yellowRoomLeft"));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setClearYellowRoom", true));
        SimAutoClearTests.setMode(ctx, "BLOOD_RUSH_SPLIT", "HYPERION");
        SimAutoClearTests.Result rushOn = SimAutoClearTests.runCase(ctx, "yellow-on-rush", () -> ModUnderTest.staticCall(AUTO, "start"));
        Map<UUID, String> aliveRush = SimAutoClearTests.aliveReport(ctx, yellowMobs);
        Object leftOn = ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "yellowRoomLeft"));
        facts.add("ON, rush run: " + rushOn + ", yellow mob " + aliveRush.values() + "; left to clear OFF " + leftOff + ", ON " + leftOn);
        if (!rushOn.finished || aliveRush.containsValue("dead")) {
            problems.add("ON: the rush run did not leave the yellow room alone: " + aliveRush.values());
        }
        if (leftOff != null || !yellow.name().equals(leftOn)) {
            problems.add("the yellow room left to clear reads " + leftOff + " with it OFF and " + leftOn + " with it ON");
        }
        Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
        String yellowName = yellow.name();
        SimAutoClearTests.Result on = SimAutoClearTests.runCase(ctx, "yellow-on", () -> dev.testkit.gametest.mod.Mod.staticCall(
                "autoclear.AutoClearFeature", "clearRoom", yellowName, (Runnable) () -> { },
                (java.util.function.Consumer<String>) why -> SimAutoClearTests.println("yellow-on gave up: " + why)));
        Map<UUID, String> aliveOn = SimAutoClearTests.aliveReport(ctx, yellowMobs);
        facts.add("ON: " + on + ", yellow mob " + aliveOn.values() + ", moved from " + from);
        if (!on.finished) {
            problems.add("ON: still running at the time limit");
        }
        if (on.travelled < 5.0 || on.uses == 0) {
            problems.add("ON: traveled " + on.travelled + " blocks with " + on.uses + " use(s) - it never went to the yellow room");
        }
        for (SimAutoClearTests.Placed p : yellowMobs) {
            if (!"dead".equals(aliveOn.get(p.id()))) {
                problems.add("ON: the yellow room " + yellow.name() + "'s mob is " + aliveOn.get(p.id()));
            }
        }
    }

    private static List<SimAutoClearTests.Placed> concat(List<SimAutoClearTests.Placed> a, List<SimAutoClearTests.Placed> b) {
        List<SimAutoClearTests.Placed> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }
}
