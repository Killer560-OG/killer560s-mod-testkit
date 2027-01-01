package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.SimAutoCryptPrince1225Tests.Line;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * tttgap-1231: a puzzle's wait opens the wither door the plan goes through next. A drawn floor: Entrance, K and X in one row, Tic Tac
 * Toe below K, K|X the only wither door, one starred mob in X and nothing else left. The key comes only once he stands at the board.
 * <ul>
 *   <li>1231-sim-gapdoor-ttt: the door is on its way out before the game is over. On the base he stands through every reply and opens it
 *       after the game. Its detail has the tick X is reached, for the two jars to be compared.</li>
 *   <li>1231-sim-gapdoor-ttt-played: the same with Skip Unnecessary Secrets on, where the run played on decides the wait, and more mob
 *       rooms behind X: with X alone the computer's last reply outlasts what is left, and opening early would end nothing sooner.</li>
 *   <li>1231-sim-gapdoor-nokey: the key never comes before the game is over: no trip to the door in a wait.</li>
 *   <li>1231-sim-planahead-clear: K has a mob and a route, and another mob stands two rooms below it: the path to that mob is planned while the
 *       route runs, so it is the one taken. On the base the path planned was to the room's tile and the trip searched again.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimGapDoor1231Tests implements FabricClientGameTest {
    private static final String TTT = "1231-sim-gapdoor-ttt";
    private static final String PLAYED = "1231-sim-gapdoor-ttt-played";
    private static final String NOKEY = "1231-sim-gapdoor-nokey";
    private static final String AHEAD = "1231-sim-planahead-clear";
    private static final int DOOR = 3;
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : List.of(TTT, PLAYED, NOKEY, AHEAD)) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            Integer render = SimTrapRoutes1121Tests.setUp(ctx, name);
            if (render == null) {
                continue;
            }
            Report.caseStarted(name);
            List<String> bad = new ArrayList<>();
            String detail = "";
            List<AutoCloseable> back = new ArrayList<>();
            try {
                ctx.runOnClient(mc -> {
                    back.add(dev.testkit.gametest.mod.Mod.with("autosecret.AutoSecretConfig", "SkipUnneededSecrets", name.equals(PLAYED)));
                    back.add(dev.testkit.gametest.mod.Mod.with("autosecret.AutoSecretConfig", "ClearBeforeSecret", false));
                });
                detail = body(ctx, name, bad);
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                bad.add("threw: " + t);
            } finally {
                ctx.runOnClient(mc -> {
                    for (AutoCloseable b : back) {
                        try {
                            b.close();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }
                    SimAutoCryptPrince1225Tests.stop();
                    SimAutoCryptPrince1225Tests.configure(false, false, "SOLO_300");
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setDoPuzzles", true);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                });
                SimApDoorLeave1225Tests.clearOnEntry(ctx, true);
                SimTrapRoutes1121Tests.tearDown(ctx, render);
            }
            String said = bad.isEmpty() ? detail : String.join("; ", bad) + " | " + detail;
            System.out.println("[" + name + "] " + (bad.isEmpty() ? "PASS " : "FAIL ") + said);
            Report.caseFinished(name, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", said, List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static String body(ClientGameTestContext ctx, String name, List<String> bad) {
        List<String> ones = ctx.computeOnClient(mc -> SimApDoorLeave1225Tests.LIKED.stream()
                .filter(SimApDoorLeave1225Tests::oneCell).toList());
        if (ones.size() < 4) {
            bad.add("the premise failed: one-cell rooms " + ones);
            return "";
        }
        Map<Integer, String> drawn = new LinkedHashMap<>();
        drawn.put(0, "Entrance");
        drawn.put(1, ones.get(0));
        drawn.put(2, ones.get(1));
        boolean ahead = name.equals(AHEAD);
        drawn.put(7, ahead ? ones.get(3) : "Tic Tac Toe");
        if (ahead) {
            drawn.put(13, ones.get(2));
        }
        List<String> more = name.equals(PLAYED) ? ones.subList(2, Math.min(ones.size(), 6)) : List.of();
        for (int i = 0; i < more.size(); i++) {
            drawn.put(new int[]{3, 4, 5, 11}[i], more.get(i));
        }
        String behind = ones.get(1);
        String mobs = ahead ? ones.get(2) : behind;
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        SimApDoorLeave1225Tests.clearOnEntry(ctx, false);
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> SimAcDoorFace1202Tests.buildPinned(mc,
                ahead ? new SimAcDoorFace1202Tests.Pin(name, drawn, behind, 0, null)
                        : new SimAcDoorFace1202Tests.Pin(name, drawn, "Tic Tac Toe", northward("Tic Tac Toe"), null))));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        SimApDoorLeave1225Tests.loadout(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimKeys", "clear");
            ModUnderTest.staticCall(SIM + "SimRun", "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall(SIM + "SimBuilder", "entranceDoor")});
        });
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM + "SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        SimAutoClearTests.Room x = null;
        SimAutoClearTests.Room first = null;
        List<SimAutoClearTests.Room> beyond = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.name().equals(mobs)) {
                x = r;
            } else if (ahead && r.name().equals(ones.get(0))) {
                first = r;   // its own clear comes first, so its route runs before the other room's clear
            } else if (more.contains(r.name())) {
                beyond.add(r);
            } else if (r.mob()) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        int doors = ctx.computeOnClient(mc -> {
            if (more.isEmpty()) {
                return (Integer) ModUnderTest.staticCall(SIM + "SimDoors", "witherDoorsAround",
                        new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, behind});
            }
            ModUnderTest.staticCall(SIM + "SimDoors", "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, DOOR});
            return 1;   // the doors further on stay open
        });
        ctx.waitTicks(40);
        int placed = x == null ? 0 : SimAutoClearTests.spawnIn(ctx, x, 1, false).size();
        if (ahead) {
            placed = Math.min(placed, first == null ? 0 : SimAutoClearTests.spawnIn(ctx, first, 1, false).size());
        }
        for (SimAutoClearTests.Room r : beyond) {
            placed = Math.min(placed, SimAutoClearTests.spawnIn(ctx, r, 1, false).size());
        }
        if (doors != 1 || placed != 1 || beyond.size() != more.size() || name.equals(PLAYED) && more.size() < 2) {
            bad.add("the premise failed: " + doors + " wither door(s) round " + behind + ", " + placed + " mob(s), rooms beyond " + more);
            return "";
        }
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        if (ahead) {
            return ahead(ctx, name, ones.get(0), mobs, bad);
        }
        SimAutopilotTests.writeRoutes(ctx, Map.of());
        ctx.runOnClient(mc -> SimAutoCryptPrince1225Tests.configure(false, true, "SOLO_300"));
        boolean[] dropped = {false};
        BlockPos block = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout",
                "doorBlock", new Class<?>[]{int.class}, new Object[]{DOOR}));
        int[] at = {-1, -1, 0};   // the door's first tick on its way out, his first in X, ticks run
        List<Line> log = SimAutoCryptPrince1225Tests.run(ctx, name, "", 2400, false, bad, l -> {
            at[2]++;
            String phase = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(AS, "phaseName")));
            boolean over = over(l) >= 0;
            if (!dropped[0] && (name.equals(NOKEY) ? over : "PUZZLE_WAIT".equals(phase))) {
                dropped[0] = true;
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimKeys", "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                        boolean.class}, new Object[]{mc, mc.player.position(), false}));
            }
            int now = ctx.computeOnClient(mc -> {
                var s = mc.level.getBlockState(block);
                return (s.isAir() || s.is(net.minecraft.world.level.block.Blocks.BARRIER) ? 1 : 0)
                        + (behind.equals(SimApDoorLeave1225Tests.roomAt(mc)) ? 2 : 0);
            });
            at[0] = at[0] < 0 && (now & 1) != 0 ? at[2] : at[0];
            at[1] = at[1] < 0 && (now & 2) != 0 ? at[2] : at[1];
            return over && SimAutoCryptPrince1225Tests.at(l, 0, "[Sim] room cleared: " + behind + " (") >= 0;
        });
        int over = over(log);
        int overTick = over < 0 ? -1 : log.get(over).tick();
        int clear = SimAutoCryptPrince1225Tests.at(log, 0, "[Sim] room cleared: " + behind + " (");
        int wait = SimAutoCryptPrince1225Tests.at(log, 0, "opening it meanwhile");
        int clicks = (int) log.stream().filter(l -> l.text().contains("opening the wither door at cell " + DOOR + " (click")).count();
        String said = "door opening at tick " + at[0] + ", in " + behind + " at " + at[1] + ", game over at " + overTick + ", " + behind
                + " cleared at " + (clear < 0 ? -1 : log.get(clear).tick()) + ", " + clicks + " click(s)";
        if (at[0] < 0 || over < 0 || clear < 0 || clicks != 1) {
            bad.add("the floor was not run through with one click");
        } else if (!name.equals(NOKEY) && at[0] >= overTick) {
            bad.add("he stood through the replies with the key in hand and the door shut");
        } else if (name.equals(NOKEY) && (wait >= 0 || at[0] < overTick)) {
            bad.add("he went to the door without a key");
        }
        return said;
    }

    /** The turn that puts the room's own doorway on its north side: a drawn room is built unturned, and no warp leads through a carved wall here. */
    private static int northward(String room) {
        Object mask = ModUnderTest.staticCall(SIM + "RoomDoors", "of", new Class<?>[]{String.class}, new Object[]{room});
        for (int turn = 0; turn < 360; turn += 90) {
            Object turned = ModUnderTest.staticCall(SIM + "RoomDoors", "rotate", new Class<?>[]{mask.getClass(), int.class},
                    new Object[]{mask, turn});
            if ((Boolean) ModUnderTest.call(turned, "has", new Class<?>[]{int.class, int.class}, new Object[]{0, 0})) {
                return turn;
            }
        }
        throw new IllegalStateException("no doorway of " + room);
    }

    private static String ahead(ClientGameTestContext ctx, String name, String routed, String mobs, List<String> bad) {
        SimAutoSecretTests.Room k = ctx.computeOnClient(SimAutoSecretTests::readRooms).stream().filter(r -> r.name().equals(routed))
                .findFirst().orElse(null);
        JsonObject route = k == null ? null : SimAutoSecretTests.routeFor(ctx, k);
        if (route == null) {
            bad.add("the premise failed: no route for " + routed);
            return "";
        }
        JsonObject node = route.getAsJsonArray("nodes").get(0).getAsJsonObject();
        node.addProperty("awaitEnabled", true);   // a route of one tick is over before anything can be planned during it
        node.addProperty("await", "DELAY");
        node.addProperty("amount", 500);
        SimAutopilotTests.writeRoutes(ctx, Map.of(routed, route));
        ctx.runOnClient(mc -> SimAutoCryptPrince1225Tests.configure(false, false, "SOLO_300"));
        List<Line> log = SimAutoCryptPrince1225Tests.run(ctx, name, "", 1200, false, bad,
                l -> {
                    try {
                        Thread.sleep(50);   // a real tick's length: the clear's plan is worked out on its own thread while the route runs
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return SimAutoCryptPrince1225Tests.at(l, 0, "[Sim] room cleared: " + mobs + " (") >= 0;
                });
        int done = SimAutoCryptPrince1225Tests.at(log, 0, "[AutoSecret] route " + routed + " finished");
        int clear = SimAutoCryptPrince1225Tests.at(log, 0, "[Sim] room cleared: " + mobs + " (");
        // The route leaves its secrets behind, so it is run a second time: the trip to the mob is the one after its last end.
        for (int next = done; next >= 0 && next < clear; next = SimAutoCryptPrince1225Tests.at(log, next + 1,
                "[AutoSecret] route " + routed + " finished")) {
            done = next;
        }
        for (Line l : log) {
            if (l.text().contains("[Path]") || l.text().contains("planning its clear") || l.text().contains("planning ahead")) {
                System.out.println("[" + name + "] " + l.tick() + " " + l.text().replaceAll("^.*?(?=\\[(Path|AutoClear|AutoSecret)\\])", ""));
            }
        }
        if (done < 0 || clear < done) {
            bad.add("the premise failed: the route ended at line " + done + ", " + mobs + " cleared at " + clear);
            return "";
        }
        int ran = SimAutoCryptPrince1225Tests.at(log, done, "[Path] running ");
        int missed = SimAutoCryptPrince1225Tests.at(log, done, "the path planned ahead was for ");
        String said = "route over at tick " + log.get(done).tick() + ", first trip after it at " + (ran < 0 ? -1 : log.get(ran).tick())
                + ": " + (ran < 0 ? "" : log.get(ran).text().replaceAll("^.*?\\[Path\\] ", ""));
        if (ran < 0 || missed >= 0 && missed < ran || !log.get(ran).text().contains("planned ahead")) {
            bad.add("the trip to the mob was searched again, not the one planned ahead");
        }
        return said;
    }

    private static int over(List<Line> log) {
        int a = SimAutoCryptPrince1225Tests.at(log, 0, "TicTacToeSolver] game over");
        return a >= 0 ? a : SimAutoCryptPrince1225Tests.at(log, 0, "TicTacToe: game over");
    }
}
