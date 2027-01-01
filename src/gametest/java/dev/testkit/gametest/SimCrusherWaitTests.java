package dev.testkit.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

/**
 * A saved path warp whose line a crusher sweeps: a Flags route with such a warp, at twelve phases of the walls. No phase
 * may stand out the wall where warps round it are sooner. Each RESULT row pairs with the same phase on another jar.
 */
public class SimCrusherWaitTests implements FabricClientGameTest {

    private static final String NAME = "1230-sim-crusherwait";
    private static final String FIXTURE = "/testkit-fixtures/crusher-wait-1230.json";
    private static final int PHASES = 12;
    /** The two walls' cycles (135 and 150 ticks) meet every 1350. */
    private static final int PHASE_STEP = 113;
    /** The leg is 11 ticks with the line free and 13 round the wall; a full wait was 118. */
    private static final int LEG_MOST = 25;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        SimMapTests.copyRoomsForOthers();
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        Report.caseStarted(NAME);
        List<String> failures = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        String before = SimAutoRoutesTests.room;
        SimAutoRoutesTests.room = "Flags";
        try {
            for (int phase = 0; phase < PHASES; phase++) {
                one(ctx, phase, failures, facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimAutoRoutesTests.resetRoutes(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled");
                ModUnderTest.auraTurns();
            });
            SimAutoRoutesTests.room = before;
            SimMobFloorTests.leave(ctx);
            String text = String.join("; ", failures) + " | " + facts;
            System.out.println("[" + NAME + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(NAME);
        }
    }

    /** Puts every mover {@code phase} ticks into the room's cycle. */
    private static void setPhase(ClientGameTestContext ctx, int phase) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    var list = Class.forName("com.killer560.hub.roomsim.SimCrushers").getDeclaredField("PISTONS");
                    list.setAccessible(true);
                    for (Object piston : (List<?>) list.get(null)) {
                        var start = piston.getClass().getDeclaredField("start");
                        start.setAccessible(true);
                        start.setLong(piston, server.getTickCount() - phase);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        });
    }

    /** A trapped mimic chest would hold the route for a kill that is luck of the floor, not of the leg. */
    private static void noMimic(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                var at = (net.minecraft.core.BlockPos) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMimic", "chosen");
                if (at != null && level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)) {
                    var facing = level.getBlockState(at).getValue(net.minecraft.world.level.block.ChestBlock.FACING);
                    level.setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.ChestBlock.FACING, facing));
                }
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMimic", "reset");
                try {
                    var f = Class.forName("com.killer560.hub.roomsim.SimSecretItems").getDeclaredField("PENDING_CHESTS");
                    f.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    var pending = (java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>) f.get(null);
                    var held = at == null ? null : pending.get(at);
                    if (held != null) {
                        pending.put(at, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState().setValue(
                                net.minecraft.world.level.block.ChestBlock.FACING,
                                held.getValue(net.minecraft.world.level.block.ChestBlock.FACING)));
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        });
        ctx.waitTicks(5);
    }

    /** His 26.3 settings that the route depends on. */
    private static void settings(ClientGameTestContext ctx) {
        String ar = "com.killer560.hub.autoroutes.AutoRoutesConfig";
        SimAutoRoutesTests.setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
        ctx.runOnClient(mc -> {
            Object c = ModUnderTest.config(ar);
            ModUnderTest.set(c, "setEnabled", true);
            ModUnderTest.set(c, "setStartFromStartNodeOnly", false);
            ModUnderTest.set(c, "setBreakOneTick", true);
            Object cheat = ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig");
            for (String s : new String[]{"setSecretAuraEnabled", "setAuraChests", "setAuraLevers", "setAuraEssence",
                    "setAuraRedstoneKey", "setAuraPauseWhileSneaking", "setAuraNoRotate"}) {
                ModUnderTest.set(cheat, s, true);
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setChain", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);
        });
    }

    private static List<JsonObject> nodes() {
        try (var in = SimCrusherWaitTests.class.getResourceAsStream(FIXTURE)) {
            JsonObject root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            List<JsonObject> out = new ArrayList<>();
            for (JsonElement e : root.getAsJsonObject("Flags").getAsJsonArray("nodes")) {
                out.add(e.getAsJsonObject());
            }
            return out;
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void one(ClientGameTestContext ctx, int phase, List<String> failures, StringBuilder facts) {
        SimAutoRoutesTests.resetRoutes(ctx);
        SimAutoRoutesTests.buildRoom(ctx, 0);
        noMimic(ctx);
        SimMobFloorTests.giveItems(ctx, "HYPERION", "ASPECT_OF_THE_VOID", "BAT_WAND", "SUPERBOOM_TNT", "ENDER_PEARL",
                "DUNGEONBREAKER");
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
        settings(ctx);
        SimAutoRoutesTests.writeRoute(ctx, nodes());
        setPhase(ctx, phase * PHASE_STEP);
        ctx.waitTicks(80); // the movers are learned again from their next moves
        long m = LogTap.mark();
        SimAutoRoutesTests.tpRelY(ctx, 48.5, 69.0, 24.5, -87.5f, 62f);
        Vec3 end = new Vec3(27.5, 71, 46.5);
        int ticks = 0;
        boolean arrived = false;
        while (ticks < 700 && !arrived) {
            ctx.waitTicks(1);
            ticks++;
            arrived = SimAutoRoutesTests.relPos(ctx).distanceTo(end) < 0.6 && ticks > 20;
        }
        ctx.waitTicks(10);
        int at13 = -1;
        int at14 = -1;
        int secrets = 0;
        int holds = 0;
        int rounds = 0;
        Pattern begins = Pattern.compile("Node #(\\d+) \\w+ begins:.*run tick (\\d+)");
        for (String l : LogTap.since(m)) {
            Matcher b = begins.matcher(l);
            if (b.find()) {
                if (b.group(1).equals("13")) at13 = Integer.parseInt(b.group(2));
                if (b.group(1).equals("14")) at14 = Integer.parseInt(b.group(2));
            }
            if (l.contains("secret signal:")) secrets++;
            if (l.contains("a crusher is in the line")) holds++;
            if (l.contains("a crusher holds it - going round")) rounds++;
            if (l.contains("crusher")) System.out.println("  " + l.substring(Math.max(0, l.indexOf("["))));
        }
        int leg = at13 < 0 || at14 < 0 ? -1 : at14 - at13;
        String row = "phase=" + phase + " leg=" + leg + " room=" + ticks + " secrets=" + secrets + " holds=" + holds
                + " rounds=" + rounds;
        System.out.println("RESULT crusherwait " + row);
        facts.append(row).append("; ");
        if (!arrived || secrets < 7) {
            failures.add("phase " + phase + ": arrived=" + arrived + " secrets=" + secrets);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]")) System.out.println("  fail " + l);
            }
        }
        if (leg < 0 || leg > LEG_MOST) {
            failures.add("phase " + phase + ": the leg took " + leg + " ticks");
        }
        SimAutoRoutesTests.stopRoute(ctx);
    }
}
