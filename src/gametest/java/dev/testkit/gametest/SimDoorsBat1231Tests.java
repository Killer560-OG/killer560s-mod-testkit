package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * killer560's Doors route in the sim, all four rotations: a BAT node, then a PATH that waits for the two levers of the
 * gate his later warp goes through.
 * <ul>
 *   <li>1231-sim-doorsbat-kill: his Hyperion kills the bat 8.4 blocks off, as on Hypixel, and the route ends.</li>
 *   <li>1231-sim-doorsbat-lost: the bat cannot die, so the node gives up; both levers are still pulled and the route
 *       ends.</li>
 *   <li>1231-ar-batlost-only: an await for nothing but the given-up bat is still met at once (arena).</li>
 * </ul>
 */
public class SimDoorsBat1231Tests implements FabricClientGameTest {

    private static final String KILL = "1231-sim-doorsbat-kill";
    private static final String LOST = "1231-sim-doorsbat-lost";
    private static final String ONLY = "1231-ar-batlost-only";
    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final Pattern STOP = Pattern.compile("stop called: reason=(.*?) by=.*next=(\\d+)/(\\d+)");
    private static final Pattern LEVER = Pattern.compile("secret signal: lever at (-?\\d+, -?\\d+, -?\\d+)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean kill = !Scenario.skip(KILL);
        boolean lost = !Scenario.skip(LOST);
        boolean only = !Scenario.skip(ONLY);
        if (!kill && !lost && !only) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        SimMapTests.copyRoomsForOthers();
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        String before = SimAutoRoutesTests.room;
        SimAutoRoutesTests.room = "Doors";
        try {
            if (kill) {
                run(ctx, KILL, false);
            }
            if (lost) {
                run(ctx, LOST, true);
            }
            if (only) {
                batOnly(ctx);
            }
        } finally {
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.room = before;
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR), "setBatAttackTicks", 100);
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
            });
            SimMobFloorTests.leave(ctx);
        }
    }

    private static void run(ClientGameTestContext ctx, String name, boolean unkillable) {
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        for (int rotation = 0; rotation < 360; rotation += 90) {
            try {
                String bad = one(ctx, rotation, unkillable);
                System.out.println("[" + name + "] rotation " + rotation + ": " + (bad.isEmpty() ? "ok" : bad));
                if (!bad.isEmpty()) {
                    failures.add("rotation " + rotation + ": " + bad);
                }
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                failures.add("rotation " + rotation + " threw " + t);
            }
            SimAutoRoutesTests.stopRoute(ctx);
        }
        verdict(name, failures);
    }

    private static void verdict(String name, List<String> failures) {
        String text = failures.isEmpty() ? "all held" : String.join("; ", failures);
        System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
        Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(name);
    }

    /** One run of the route on a fresh room; what was wrong, or empty. */
    private static String one(ClientGameTestContext ctx, int rotation, boolean unkillable) throws Exception {
        List<JsonObject> nodes = new ArrayList<>();
        try (var in = new InputStreamReader(SimDoorsBat1231Tests.class.getResourceAsStream("/doorsbat-route-1231.json"),
                StandardCharsets.UTF_8)) {
            JsonParser.parseReader(in).getAsJsonArray().forEach(e -> nodes.add(e.getAsJsonObject()));
        }
        JsonObject start = nodes.get(0);
        aura(ctx, false);   // the sim spawn can be in reach of a secret, which the aura would take before the route
        SimAutoRoutesTests.resetRoutes(ctx);
        SimAutoRoutesTests.buildRoom(ctx, rotation);
        live(ctx, false, true);   // the chests stand first: a pending mimic chest would slip past noMimic
        ctx.waitTicks(3);
        noMimic(ctx);
        SimMobFloorTests.giveItems(ctx, "HYPERION", "ASPECT_OF_THE_VOID", "BAT_WAND", "SUPERBOOM_TNT", "ENDER_PEARL",
                "DUNGEONBREAKER");
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
        ctx.waitTicks(40);
        settings(ctx);
        SimAutoRoutesTests.writeRoute(ctx, nodes);
        int found0 = found(ctx);
        live(ctx, unkillable, true);
        ctx.waitTicks(3);
        long m = LogTap.mark();
        aura(ctx, true);
        SimAutoRoutesTests.tpRelY(ctx, start.get("x").getAsDouble(), start.get("y").getAsDouble(),
                start.get("z").getAsDouble(), start.get("yaw").getAsFloat(), start.get("pitch").getAsFloat());
        String stop = null;
        String at = "";
        for (int i = 0; stop == null && i < 500; i++) {
            live(ctx, unkillable, false);
            ctx.waitTicks(1);
            for (String l : LogTap.since(m)) {
                Matcher s = STOP.matcher(l);
                if (s.find()) {
                    stop = s.group(1);
                    at = s.group(2) + "/" + s.group(3);
                }
            }
        }
        int secrets = unkillable ? 4 : 5;
        for (int i = 0; i < 40 && found(ctx) - found0 < secrets; i++) {
            ctx.waitTicks(1);
        }
        Set<String> levers = new HashSet<>();
        for (String l : LogTap.since(m)) {
            Matcher lever = LEVER.matcher(l);
            if (lever.find()) {
                levers.add(lever.group(1));
            }
        }
        List<String> bad = new ArrayList<>();
        if (!"null".equals(stop)) {
            bad.add("the route did not end by itself (stop " + stop + " " + at + ")");
        }
        if (levers.size() != 2) {
            bad.add(levers.size() + " lever(s) pulled, 2 wanted");
        }
        if (found(ctx) - found0 < secrets) {
            bad.add((found(ctx) - found0) + " secret(s), " + secrets + " wanted");
        }
        if (unkillable ? !SimAutoRoutesTests.logHas(m, "gave up on") : !SimAutoRoutesTests.logHas(m, "BAT: 1 kill(s)")) {
            bad.add(unkillable ? "premise: the bat node never gave up" : "the bat node counted no kill");
        }
        if (!bad.isEmpty()) {
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]")) {
                    System.out.println("  doorsbat " + l);
                }
            }
        }
        return String.join(", ", bad);
    }

    /** A BAT node with no bat, then a JUMP on its tile that waits for that bat alone. */
    private static void batOnly(ClientGameTestContext ctx) {
        Report.caseStarted(ONLY);
        List<String> failures = new ArrayList<>();
        try {
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.buildRoom(ctx, 0);   // run alone there is no world for the arena yet
            SimAutoRoutesTests.arena(ctx, false);
            SimAutoRoutesTests.giveHotbar(ctx);
            SimAutoRoutesTests.giveSlot(ctx, 4, "HYPERION");
            SimAutoRoutesTests.setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset");
                ModUnderTest.set(ModUnderTest.config(AR), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config(AR), "setBatAttackTicks", 20);
                mc.player.getInventory().setSelectedSlot(3);
            });
            aura(ctx, true);
            SimAutoRoutesTests.tpRel(ctx, 19.5, 8.5, 0f, 30f);
            JsonObject bat = SimAutoRoutesTests.node("BAT", 19, 10, 0f, 30f);
            bat.addProperty("start", true);
            JsonObject jump = SimAutoRoutesTests.node("JUMP", 19, 10, 0f, 30f);
            jump.addProperty("awaitEnabled", true);
            jump.addProperty("await", "SECRET");
            jump.addProperty("amount", 1);
            SimAutoRoutesTests.writeRoute(ctx, List.of(bat, jump));
            long m = LogTap.mark();
            SimAutoRoutesTests.tpRel(ctx, 19.5, 10.5, 0f, 30f);
            for (int i = 0; i < 100 && !SimAutoRoutesTests.logHas(m, "secrets met"); i++) {
                ctx.waitTicks(1);
            }
            if (!SimAutoRoutesTests.logHas(m, "await counts the bat this run gave up on")
                    || !SimAutoRoutesTests.logHas(m, "secrets met")) {
                failures.add("the await for the given-up bat alone was not met");
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw " + t);
        }
        SimAutoRoutesTests.stopRoute(ctx);
        verdict(ONLY, failures);
    }

    private static void settings(ClientGameTestContext ctx) {
        SimAutoRoutesTests.setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);
            ModUnderTest.set(ar, "setBreakOneTick", true);
            Object cheat = ModUnderTest.config(CHEAT);
            for (String s : new String[]{"setAuraChests", "setAuraLevers", "setAuraEssence", "setAuraRedstoneKey",
                    "setAuraPauseWhileSneaking", "setAuraNoRotate"}) {
                ModUnderTest.set(cheat, s, true);
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setChain", true);
            Object close = ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig");
            ModUnderTest.set(close, "setEnabled", true);
            ModUnderTest.set(close, "setAuto", true);
        });
    }

    private static void aura(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "setSecretAuraEnabled", on));
    }

    private static int found(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimScore", "secretsFound"));
    }

    /** Every chest of the room a plain chest: the sim's mimic is a chance that moves nothing tested here. */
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
            });
        });
        ctx.waitTicks(5);
    }

    /** Hypixel's waits, not the sim's: a bat is there the first tick he is near it; with {@code all}, so is loot. */
    @SuppressWarnings("unchecked")
    private static void live(ClientGameTestContext ctx, boolean unkillable, boolean all) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                try {
                    Class<?> c = Class.forName("com.killer560.hub.roomsim.SimSecretItems");
                    var near = (java.util.Map<net.minecraft.core.BlockPos, Integer>) field(c, "BAT_IN_RANGE");
                    for (var at : (Set<net.minecraft.core.BlockPos>) field(c, "PENDING_BATS")) {
                        near.put(at, 4);
                    }
                    if (all) {
                        var chests = (java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>)
                                field(c, "PENDING_CHESTS");
                        chests.forEach(level::setBlockAndUpdate);
                        chests.clear();
                    }
                    if (unkillable) {
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                                "execute as @e[type=minecraft:bat] run data merge entity @s {Invulnerable:1b}");
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        });
    }

    private static Object field(Class<?> c, String name) throws ReflectiveOperationException {
        var f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }
}
