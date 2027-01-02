package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * 1208-freecam-* (killer560, 2026-12-08: "add in freecam as well please"). Freecam detaches the camera: the keys and the
 * mouse fly it, the player stands still and his look is untouched, and the wire carries what a vanilla client sends.
 * All three fail on a jar without the feature: {@code freecam.FreecamConfig} does not exist there.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class Freecam1208Tests implements FabricClientGameTest {

    private static final String CFG = "freecam.FreecamConfig";
    private static final String FEATURE = "freecam.FreecamFeature";
    private static final int SURFACE_Y = 151;
    private static final int BASE_X = -2800;
    private static final int BASE_Z = -2600;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (Consumer<ClientGameTestContext> c : List.<Consumer<ClientGameTestContext>>of(
                Freecam1208Tests::legitAbsent, Freecam1208Tests::setting, Freecam1208Tests::fly,
                Freecam1208Tests::wire, Freecam1208Tests::scroll, Freecam1208Tests::speeds,
                Freecam1208Tests::scale, Freecam1208Tests::smooth, Freecam1208Tests::farWorld)) {
            try {
                c.accept(ctx);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void arena(TestServer server, int x, int z, boolean wall) {
        TestMap m = TestMap.on(server)
                .platform(x, SURFACE_Y - 1, z, 8)
                .catchFloor(120)
                .survival()
                .clearInventory();
        if (wall) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = 0; dy <= 3; dy++) {
                    m.command("setblock " + (x + dx) + " " + (SURFACE_Y + dy) + " " + (z + 7) + " minecraft:stone");
                }
            }
        }
        m.spawn(x + 0.5, z + 0.5, 0f).build();
    }

    /**
     * 1213-freecam-legit-absent (killer560, 2026-12-13: "freecam is a cheat only"): a legit jar holds no Freecam class,
     * tab or mixin config; a cheat jar holds all three.
     */
    private static void legitAbsent(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1213-freecam-legit-absent", (server, scenario) -> arena(server, BASE_X + 60, BASE_Z, false), (server, scenario) -> {
            boolean cheat = ctx.computeOnClient(mc -> (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED"));
            var jar = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
            for (String path : new String[]{"com/killer560/hub/freecam", "com/killer560/hub/gui/tab/FreecamTab.class",
                    "killer560smod-freecam.mixins.json"}) {
                boolean there = jar.findPath(path).isPresent();
                scenario.log((cheat ? "cheat" : "legit") + " jar, " + path + ": " + (there ? "present" : "absent"));
                check(there == cheat, path + (there ? " is in the legit jar" : " is missing from the cheat jar"));
            }
        });
    }

    /** 1208-freecam-setting: default OFF; saved and loaded from disk. */
    private static void setting(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-freecam-setting", (server, scenario) -> arena(server, BASE_X, BASE_Z, false), (server, scenario) -> {
            String[] got = ctx.computeOnClient(mc -> {
                boolean defaultOn = (Boolean) Mod.call(Mod.cfg(CFG), "isEnabled");
                Mod.set(CFG, "setEnabled", true);
                Mod.set(CFG, "setSpeed", 37);
                Mod.set(CFG, "setPassThroughBlocks", true);
                Mod.set(CFG, "setStartAtPlayer", false);
                Mod.call(Mod.cfg(CFG), "save");
                Mod.set(CFG, "setEnabled", false);
                Mod.set(CFG, "setSpeed", 25);
                Mod.set(CFG, "setPassThroughBlocks", false);
                Mod.set(CFG, "setStartAtPlayer", true);
                Mod.staticCall(CFG, "load");
                Object l = Mod.cfg(CFG);
                String r = Mod.call(l, "isEnabled") + " " + Mod.call(l, "getSpeed") + " " + Mod.call(l, "isPassThroughBlocks")
                        + " " + Mod.call(l, "isStartAtPlayer");
                Mod.set(CFG, "setEnabled", false);
                Mod.set(CFG, "setSpeed", 25);
                Mod.set(CFG, "setPassThroughBlocks", false);
                Mod.set(CFG, "setStartAtPlayer", true);
                Mod.call(Mod.cfg(CFG), "save");
                return new String[]{String.valueOf(defaultOn), r};
            });
            scenario.log("setting: default enabled " + got[0] + "; after save, change and load: " + got[1]);
            check(got[0].equals("false"), "Freecam was not OFF by default");
            check(got[1].equals("true 37 true false"), "the saved settings did not come back from disk: " + got[1]);
        });
    }

    /**
     * 1208-freecam-fly: keys fly the camera (it starts at his eyes and moves up to speed/20 a tick), the player's position,
     * yaw and pitch do not change, the mouse turns the camera and not him, a wall stops the camera until Pass Through Blocks
     * is on, and OFF puts the view back on the player.
     */
    private static void fly(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-freecam-fly", (server, scenario) -> arena(server, BASE_X - 60, BASE_Z, true), (server, scenario) -> {
            try {
                ctx.waitTicks(10);
                ctx.getInput().moveCursor(1, 0); // the first move after joining is dropped by MouseHandler
                ctx.waitTicks(2);
                double[] p0 = player(ctx);
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setSpeed", 25);
                    Mod.set(CFG, "setPassThroughBlocks", false);
                    Mod.set(CFG, "setSmooth", true);
                    Mod.set(CFG, "setEnabled", true);
                });
                ctx.waitTicks(3);
                boolean active = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "isActive"));
                double[] c0 = freecam(ctx);
                double[] r0 = rendered(ctx);
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", new Input(true, false, false, false, false, false, false)));
                ctx.waitTicks(20);
                double[] c1 = freecam(ctx);
                // Up with jump, then stop.
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", new Input(false, false, false, false, true, false, false)));
                ctx.waitTicks(20);
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", null));
                ctx.waitTicks(80); // the glide has to stop before the rendered camera equals pos(1)
                double[] c2 = freecam(ctx);
                double[] r2 = rendered(ctx);
                double[] pMid = player(ctx);
                float yawBefore = freecamYaw(ctx);
                ctx.getInput().moveCursor(120, 0);
                ctx.waitTicks(4);
                float yawAfter = freecamYaw(ctx);
                double[] pAfterMouse = player(ctx);
                // Back down to the floor so the wall is in the way.
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", new Input(false, false, false, false, false, true, false)));
                ctx.waitTicks(60);
                // Wall: fly forward 25 ticks (about 12 blocks) with Pass Through off, stopped by the wall at z+7.
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", new Input(true, false, false, false, false, false, false)));
                ctx.getInput().moveCursor(-120, 0);
                ctx.waitTicks(45);
                double[] cw = freecam(ctx);
                // The turn went to the camera, so aim it back at +z before the wall test would have started.
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", null));
                scenario.log(String.format(Locale.ROOT, "fly: active %s; start camera %.2f,%.2f,%.2f (eye %.2f,%.2f,%.2f, rendered %.2f,%.2f,%.2f); "
                                + "after forward %.2f,%.2f,%.2f; after up %.2f,%.2f,%.2f (rendered %.2f,%.2f,%.2f); player %.3f,%.3f,%.3f -> %.3f,%.3f,%.3f; "
                                + "camera yaw %.1f -> %.1f; after wall run %.2f,%.2f,%.2f",
                        active, c0[0], c0[1], c0[2], p0[3], p0[4], p0[5], r0[0], r0[1], r0[2], c1[0], c1[1], c1[2],
                        c2[0], c2[1], c2[2], r2[0], r2[1], r2[2], p0[0], p0[1], p0[2], pAfterMouse[0], pAfterMouse[1], pAfterMouse[2],
                        yawBefore, yawAfter, cw[0], cw[1], cw[2]));
                check(active, "Freecam did not become active");
                check(Math.abs(c0[0] - p0[3]) < 0.01 && Math.abs(c0[1] - p0[4]) < 0.01 && Math.abs(c0[2] - p0[5]) < 0.01,
                        "the camera did not start at the player's eyes");
                check(Math.abs(r0[0] - c0[0]) < 0.05 && Math.abs(r0[1] - c0[1]) < 0.05 && Math.abs(r0[2] - c0[2]) < 0.05,
                        "the rendered camera was not at the Freecam position");
                double dz = c1[2] - c0[2];
                check(dz > 4.0 && dz < 6.5, "forward for 20 ticks from rest at 10.9 blocks/s did not move the camera about 5.8 blocks: " + dz);
                check(Math.abs(c1[0] - c0[0]) < 0.05, "forward moved the camera sideways");
                check(c2[1] - c1[1] > 3.5, "jump did not fly the camera up: " + (c2[1] - c1[1]));
                check(Math.abs(r2[0] - c2[0]) < 0.05 && Math.abs(r2[1] - c2[1]) < 0.05 && Math.abs(r2[2] - c2[2]) < 0.05,
                        "the rendered camera did not follow Freecam");
                check(same(p0, pMid) && same(p0, pAfterMouse), "the player moved or turned while Freecam flew the camera");
                check(Math.abs(yawAfter - yawBefore) > 5f, "the mouse did not turn the camera");
                // The wall test: by now the camera has been turned by -120 and +120 mouse units, so it faces +z again.
                check(cw[2] < BASE_Z + 7 && cw[2] > BASE_Z + 5, "the wall did not stop the camera (z " + cw[2] + ", wall at " + (BASE_Z + 7) + ")");
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setPassThroughBlocks", true);
                    Mod.setField(FEATURE, "inputForTest", new Input(true, false, false, false, false, false, false));
                });
                ctx.waitTicks(30);
                double[] cp = freecam(ctx);
                ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", null));
                scenario.log(String.format(Locale.ROOT, "pass through: camera z %.2f (wall z %d)", cp[2], BASE_Z + 7));
                check(cp[2] > BASE_Z + 8.5, "Pass Through Blocks did not let the camera through the wall: " + cp[2]);
                ctx.runOnClient(mc -> Mod.set(CFG, "setEnabled", false));
                ctx.waitTicks(4);
                boolean off = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "isActive"));
                double[] rOff = rendered(ctx);
                double[] pOff = player(ctx);
                check(!off, "Freecam stayed active after OFF");
                check(Math.abs(rOff[0] - pOff[3]) < 0.1 && Math.abs(rOff[2] - pOff[5]) < 0.1,
                        "the view did not return to the player after OFF");
            } finally {
                reset(ctx);
            }
        });
    }

    /**
     * 1208-freecam-wire: Freecam switched ON in the same tick as a hotbar swap and an item use sends exactly the packets a
     * vanilla client sends for the same two actions (same classes, same counts), and no position that is not his own.
     * Grim (default or experimental, whichever the server runs) must stay silent, which Scenario.run asserts.
     */
    private static void wire(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-freecam-wire", (server, scenario) -> arena(server, BASE_X - 120, BASE_Z, false), (server, scenario) -> {
            dev.testkit.harness.WireCapture.describe = p -> p.getClass().getSimpleName();
            try {
                ctx.waitTicks(10);
                TreeMap<String, Integer> off = phase(ctx, 3, false);
                ctx.waitTicks(10);
                TreeMap<String, Integer> on = phase(ctx, 5, true);
                boolean active = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "isActive"));
                scenario.log("wire: Freecam off " + off + "; Freecam switched on in the same tick " + on + "; active " + active);
                check(active, "Freecam was not active after being switched on");
                check(count(off, "UseItem") >= 1 && count(on, "UseItem") >= 1, "the use never went out: " + off + " / " + on);
                check(count(off, "CarriedItem") >= 1 && count(on, "CarriedItem") >= 1, "the hotbar swap never went out: " + off + " / " + on);
                check(count(off, "UseItem") == count(on, "UseItem") && count(off, "CarriedItem") == count(on, "CarriedItem")
                        && count(off, "Swing") == count(on, "Swing") && count(off, "Attack") == count(on, "Attack"),
                        "the packets differ with Freecam on: " + off + " vs " + on);
            } finally {
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.WireCapture.describe = null;
                reset(ctx);
            }
        });
    }

    /**
     * 1213-freecam-scroll (killer560: "scroll to speed up/slow down"): switch OFF the wheel changes the hotbar slot as
     * ever; switch ON and flying it changes the speed, the slot stays and no slot packet goes out; a screen keeps it.
     */
    private static void scroll(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1213-freecam-scroll", (server, scenario) -> arena(server, BASE_X - 180, BASE_Z, false), (server, scenario) -> {
            dev.testkit.harness.WireCapture.describe = p -> p.getClass().getSimpleName();
            try {
                ctx.waitTicks(10);
                check(!(Boolean) ctx.computeOnClient(mc -> Mod.call(Mod.cfg(CFG), "isScrollSpeed")),
                        "Scroll Changes Speed was not OFF by default");
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setSpeed", 25);
                    Mod.set(CFG, "setEnabled", true);
                    mc.player.getInventory().setSelectedSlot(4);
                });
                ctx.waitTicks(5);
                ctx.getInput().scroll(1.0);
                ctx.waitTicks(3);
                int slotOff = slot(ctx);
                int speedOff = speedLevel(ctx);
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setScrollSpeed", true);
                    mc.player.getInventory().setSelectedSlot(4);
                });
                ctx.waitTicks(5);
                dev.testkit.harness.WireCapture.start();
                ctx.getInput().scroll(1.0);
                ctx.waitTicks(3);
                int up = speedLevel(ctx);
                String shown = ctx.computeOnClient(mc -> String.valueOf(Mod.staticCall("notify.ModOverlayMessage", "current")));
                ctx.getInput().scroll(-1.0);
                ctx.waitTicks(3);
                ctx.getInput().scroll(-1.0);
                ctx.waitTicks(3);
                int down = speedLevel(ctx);
                int slotOn = slot(ctx);
                long carried = dev.testkit.harness.WireCapture.snapshot().stream()
                        .filter(s -> s.text() != null && s.text().contains("CarriedItem")).count();
                dev.testkit.harness.WireCapture.stop();
                ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.ChatScreen("", false)));
                ctx.waitTicks(3);
                ctx.getInput().scroll(1.0);
                ctx.waitTicks(3);
                int inScreen = speedLevel(ctx);
                ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
                ctx.waitTicks(25);
                int saved = ctx.computeOnClient(mc -> {
                    Mod.staticCall(CFG, "load");
                    return (Integer) Mod.call(Mod.cfg(CFG), "getSpeed");
                });
                scenario.log("scroll: switch off slot 4 -> " + slotOff + ", speed " + speedOff + "; on: speed 25 -> " + up + " -> "
                        + down + ", slot " + slotOn + ", slot packets " + carried + ", readout '" + shown + "', in chat " + inScreen
                        + ", saved " + saved);
                check(slotOff != 4 && speedOff == 25, "with the switch off the wheel did not just change the hotbar slot");
                check(up == 26 && down == 24, "the wheel did not raise and lower the speed: " + up + " then " + down);
                check(slotOn == 4 && carried == 0, "the hotbar moved or a slot packet went out: slot " + slotOn + ", " + carried);
                check(!shown.contains("Freecam"), "the wheel still shows a speed message: " + shown);
                check(inScreen == down && saved == down, "a screen's wheel changed the speed, or it was not saved");
            } finally {
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.WireCapture.describe = null;
                ctx.runOnClient(mc -> {
                    if (Mod.has(FEATURE)) {
                        Mod.set(CFG, "setSpeed", 25);
                        try {
                            Mod.set(CFG, "setScrollSpeed", false);
                        } catch (Throwable ignored) {
                            // origin jar
                        }
                    }
                });
                reset(ctx);
            }
        });
    }

    /**
     * 1214-freecam-scale (killer560: "1-100 each scroll is an incement of 1"): a wheel notch is exactly 1, stops at 1 and
     * 100, and a speed saved in blocks/s loads as the step with the same flying speed.
     */
    private static void scale(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1214-freecam-scale", (server, scenario) -> arena(server, BASE_X - 300, BASE_Z, false), (server, scenario) -> {
            try {
                ctx.waitTicks(10);
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setScrollSpeed", true);
                    Mod.set(CFG, "setEnabled", true);
                });
                ctx.waitTicks(5);
                StringBuilder got = new StringBuilder();
                for (int[] step : new int[][]{{50, 1}, {100, 1}, {1, -1}}) {
                    ctx.runOnClient(mc -> Mod.set(CFG, "setSpeed", step[0]));
                    ctx.getInput().scroll(step[1]);
                    ctx.waitTicks(3);
                    got.append(speedLevel(ctx)).append(' ');
                }
                ctx.runOnClient(mc -> Mod.set(CFG, "setEnabled", false));
                ctx.waitTicks(25);
                String loaded = ctx.computeOnClient(mc -> {
                    try {
                        Path file = (Path) Mod.field(CFG, "CONFIG_PATH");
                        StringBuilder r = new StringBuilder();
                        for (String json : new String[]{"{\"flySpeed\":43.6}", "{\"flySpeed\":10.9}", "{\"flySpeed\":1.0}",
                                "{\"flySpeed\":21.8}", "{\"flySpeed\":10.9,\"speedLevel\":70}", "{}"}) {
                            Files.writeString(file, json);
                            Mod.staticCall(CFG, "load");
                            r.append(Mod.call(Mod.cfg(CFG), "getSpeed")).append(' ');
                        }
                        return r.toString();
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
                scenario.log("scale: 50 up, 100 up, 1 down -> " + got + "; loaded " + loaded);
                check(got.toString().equals("51 100 1 "), "a notch was not 1 or did not stop at 1 and 100: " + got);
                check(loaded.equals("100 25 2 50 70 25 "), "saved speeds did not carry over: " + loaded);
            } finally {
                ctx.runOnClient(mc -> {
                    if (Mod.has(FEATURE)) {
                        Mod.set(CFG, "setSpeed", 25);
                        Mod.set(CFG, "setScrollSpeed", false);
                        Mod.call(Mod.cfg(CFG), "save");
                    }
                });
                reset(ctx);
            }
        });
    }

    /**
     * 1214-freecam-smooth (killer560: "once you stop holding movement keys you stop in your tracks"): Smooth Freecam is off
     * by default and the camera does not move after the keys are let go, level or vertical; on, it glides.
     */
    private static void smooth(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1214-freecam-smooth", (server, scenario) -> arena(server, BASE_X - 360, BASE_Z, false), (server, scenario) -> {
            try {
                ctx.waitTicks(10);
                check(!(Boolean) ctx.computeOnClient(mc -> Mod.call(Mod.cfg(CFG), "isSmooth")), "Smooth Freecam was not OFF by default");
                Input[] keys = {new Input(true, false, false, false, false, false, false),
                        new Input(false, false, false, false, true, false, false)};
                for (boolean on : new boolean[]{false, true}) {
                    for (Input held : keys) {
                        ctx.runOnClient(mc -> {
                            Mod.set(CFG, "setSmooth", on);
                            Mod.set(CFG, "setSpeed", 25);
                            Mod.set(CFG, "setPassThroughBlocks", true);
                            Mod.set(CFG, "setEnabled", true);
                        });
                        ctx.waitTicks(3);
                        ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", held));
                        ctx.waitTicks(20);
                        double[] start = freecam(ctx);
                        ctx.waitTicks(10);
                        double[] released = ctx.computeOnClient(mc -> {
                            Mod.setField(FEATURE, "inputForTest", new Input(false, false, false, false, false, false, false));
                            return new double[]{(double) Mod.staticCall(FEATURE, "pos", 0, 1f), (double) Mod.staticCall(FEATURE, "pos", 1, 1f),
                                    (double) Mod.staticCall(FEATURE, "pos", 2, 1f)};
                        });
                        ctx.waitTicks(20);
                        double moved = dist(new double[][]{start, released});
                        double drift = dist(new double[][]{released, freecam(ctx)});
                        ctx.runOnClient(mc -> {
                            Mod.setField(FEATURE, "inputForTest", null);
                            Mod.set(CFG, "setEnabled", false);
                        });
                        ctx.waitTicks(3);
                        String what = "smooth " + on + (held.jump() ? " up" : " forward");
                        scenario.log(String.format(Locale.ROOT, "%s: moved %.3f while held, drift %.3f after release", what, moved, drift));
                        check(moved > 3, what + ": the camera did not fly");
                        check(on ? drift > 1 : drift < 1e-6, what + ": drift after release " + drift);
                    }
                }
            } finally {
                ctx.runOnClient(mc -> {
                    if (Mod.has(FEATURE)) {
                        Mod.setField(FEATURE, "inputForTest", null);
                        Mod.set(CFG, "setSpeed", 25);
                        Mod.set(CFG, "setPassThroughBlocks", false);
                        try {
                            Mod.set(CFG, "setSmooth", false);
                        } catch (Throwable ignored) {
                            // origin jar
                        }
                    }
                });
                reset(ctx);
            }
        });
    }

    private static int speedLevel(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) Mod.call(Mod.cfg(CFG), "getSpeed")).intValue());
    }

    /**
     * 1213-freecam-speed (killer560, 2026-12-13: "the speeds for freecam do not feel right"): default is vanilla spectator
     * flight (10.9 blocks/s, sprint doubles, up matches forward, forward stays level when looking down) and the distance
     * flown in a fixed number of ticks is the same at two frame rate limits.
     */
    private static void speeds(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1213-freecam-speed", (server, scenario) -> arena(server, BASE_X - 240, BASE_Z, false), (server, scenario) -> {
            int limit = ctx.computeOnClient(mc -> mc.options.framerateLimit().get());
            try {
                ctx.waitTicks(10);
                int def = ctx.computeOnClient(mc -> (Integer) Mod.field(CFG, "DEFAULT_SPEED"));
                check(def == 25, "default speed is not vanilla spectator's: " + def);
                Input forward = new Input(true, false, false, false, false, false, false);
                double[][] slow = flight(ctx, 30, forward);
                double[][] fast = flight(ctx, 260, forward);
                double[][] sprint = flight(ctx, 260, new Input(true, false, false, false, false, false, true));
                double[][] up = flight(ctx, 260, new Input(false, false, false, false, true, false, false));
                double a = dist(slow), b = dist(fast), s = dist(sprint), v = dist(up);
                scenario.log(String.format(Locale.ROOT, "speed: 40 ticks from steady: at 30 fps limit %.3f, at 260 %.3f, sprint %.3f, up %.3f; "
                        + "forward rise looking down %.3f", a, b, s, v, fast[1][1] - fast[0][1]));
                check(Math.abs(a - b) < 0.01, "distance depends on the frame rate: " + a + " vs " + b);
                check(Math.abs(b / 2 - 10.9) < 0.2, "not 10.9 blocks/s: " + b / 2);
                check(Math.abs(s / 2 - 21.8) < 0.4, "sprint did not double it: " + s / 2);
                check(Math.abs(v / 2 - 10.9) < 0.2, "up is not the same speed as forward: " + v / 2);
                check(Math.abs(fast[1][1] - fast[0][1]) < 0.01, "forward while looking down changed height");
            } finally {
                ctx.runOnClient(mc -> {
                    mc.options.framerateLimit().set(limit);
                    Mod.set(CFG, "setStartAtPlayer", true);
                });
                reset(ctx);
            }
        });
    }

    /**
     * 1215-freecam-far-world: the camera flies backward (still facing the player) in steps until it is two chunks past
     * the last chunk the server sent. At every step at least one section with geometry must be in the drawn set (the
     * platform, then the pillars). Fails on a jar where the visible-section search stops at the camera's own unloaded chunk.
     */
    private static void farWorld(ClientGameTestContext ctx) {
        int ax = BASE_X - 420;
        Scenario.run(ctx, "1215-freecam-far-world", (server, scenario) -> arena(server, ax, BASE_Z, false), (server, scenario) -> {
            int oldDistance = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
            try {
                ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
                // Blocks 2, 4 and 6 chunks back, inside the chunks the server sends (view distance 8): the far camera is
                // more than a render distance from the platform, so these are what it can still draw.
                for (int back = 32; back <= 96; back += 32) {
                    server.command("fill " + (ax - 1) + " " + (SURFACE_Y - 1) + " " + (BASE_Z - back) + " " + (ax + 1) + " " + (SURFACE_Y + 3)
                            + " " + (BASE_Z - back) + " minecraft:stone");
                }
                server.sync(10);
                long platform = net.minecraft.core.SectionPos.asLong(new net.minecraft.core.BlockPos(ax, SURFACE_Y - 1, BASE_Z));
                int[] base = null;
                for (int i = 0; i < 40 && (base == null || base[1] == 0); i++) {
                    ctx.waitTicks(10);
                    base = drawn(ctx, platform);
                }
                scenario.log("far world: before Freecam " + base[0] + " drawn sections with geometry, platform section drawn " + (base[1] == 1));
                check(base[1] == 1, "the platform section was never drawn with Freecam off, so the measure proves nothing");
                boolean pillars = false;
                for (int i = 0; i < 40 && !pillars; i++) { // the far chunks can arrive after the platform is drawn
                    ctx.waitTicks(10);
                    pillars = ctx.computeOnClient(mc -> !mc.level.getBlockState(new net.minecraft.core.BlockPos(ax, SURFACE_Y, BASE_Z - 96)).isAir());
                }
                check(pillars, "the far pillar never reached the client, so the far camera would have nothing to draw");
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setSpeed", 100);
                    Mod.set(CFG, "setPassThroughBlocks", true);
                    Mod.set(CFG, "setSmooth", false);
                    Mod.set(CFG, "setStartAtPlayer", true);
                    Mod.set(CFG, "setEnabled", true);
                });
                ctx.waitTicks(3);
                int steps = 0;
                int lost = 0;
                boolean past = false;
                StringBuilder trace = new StringBuilder();
                while (!past && steps < 40) {
                    ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", new Input(false, true, false, false, false, false, true)));
                    ctx.waitTicks(5);
                    ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", null));
                    ctx.waitTicks(30); // the visible set is rebuilt off thread
                    double[] c = freecam(ctx);
                    boolean[] loaded = ctx.computeOnClient(mc -> {
                        int cx = net.minecraft.core.SectionPos.blockToSectionCoord(c[0]);
                        int cz = net.minecraft.core.SectionPos.blockToSectionCoord(c[2]);
                        return new boolean[]{mc.level.getChunkSource().hasChunk(cx, cz), mc.level.getChunkSource().hasChunk(cx, cz - 1)};
                    });
                    int[] d = drawn(ctx, platform);
                    steps++;
                    past = !loaded[0] && !loaded[1];
                    lost += d[0] > 0 ? 0 : 1;
                    trace.append(String.format(Locale.ROOT, " [%.0f blocks back, camera chunk %s, %d drawn%s]", BASE_Z + 0.5 - c[2],
                            loaded[0] ? "loaded" : "NOT loaded", d[0], d[0] > 0 ? "" : " = NOTHING"));
                }
                double[] end = freecam(ctx);
                double[] p = player(ctx);
                scenario.log("far world: " + steps + " steps:" + trace);
                check(past, "the camera never got two chunks past the loaded chunks (" + (BASE_Z - end[2]) + " blocks back)");
                check(BASE_Z - end[2] < 96 + 16 * 7, "the camera went a render distance past the last pillar, the case measures nothing");
                check(Math.abs(p[0] - (ax + 0.5)) < 0.01 && Math.abs(p[2] - (BASE_Z + 0.5)) < 0.01, "the player moved");
                check(lost == 0, "the world stopped being drawn while the camera flew away: no section with geometry was drawn at "
                        + lost + " of " + steps + " steps");
            } finally {
                reset(ctx);
                ctx.runOnClient(mc -> {
                    if (Mod.has(FEATURE)) {
                        Mod.set(CFG, "setSpeed", 25);
                    }
                    mc.options.renderDistance().set(oldDistance);
                });
                ctx.waitTicks(5);
            }
        });
    }

    /** {drawn sections that have geometry, 1 when the section {@code node} is one of them}. */
    private static int[] drawn(ClientGameTestContext ctx, long node) {
        return ctx.computeOnClient(mc -> {
            int n = 0;
            int has = 0;
            for (var s : mc.levelRenderer.visibleSections()) {
                if (s.getSectionMesh().hasRenderableLayers()) {
                    n++;
                    has |= s.getSectionNode() == node ? 1 : 0;
                }
            }
            return new int[]{n, has};
        });
    }

    /** Looking down 45 degrees, holds {@code keys} 60 ticks, then returns the camera before and after 40 more. */
    private static double[][] flight(ClientGameTestContext ctx, int fps, Input keys) {
        ctx.runOnClient(mc -> {
            mc.options.framerateLimit().set(fps);
            mc.player.setXRot(45f);
            Mod.set(CFG, "setSpeed", 25);
            Mod.set(CFG, "setPassThroughBlocks", true);
            Mod.set(CFG, "setStartAtPlayer", true);
            Mod.set(CFG, "setEnabled", true);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> Mod.setField(FEATURE, "inputForTest", keys));
        ctx.waitTicks(60);
        double[] from = freecam(ctx);
        ctx.waitTicks(40);
        double[] to = freecam(ctx);
        ctx.runOnClient(mc -> {
            Mod.setField(FEATURE, "inputForTest", null);
            Mod.set(CFG, "setEnabled", false);
        });
        ctx.waitTicks(3);
        return new double[][]{from, to};
    }

    private static double dist(double[][] p) {
        double dx = p[1][0] - p[0][0], dy = p[1][1] - p[0][1], dz = p[1][2] - p[0][2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static int slot(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
    }

    /** One swap + use in a single client tick, optionally with Freecam switched on in that same tick; the class counts that went out. */
    private static TreeMap<String, Integer> phase(ClientGameTestContext ctx, int slot, boolean freecam) {
        dev.testkit.harness.WireCapture.start();
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            if (freecam) {
                Mod.set(CFG, "setEnabled", true);
            }
        });
        ctx.waitTicks(12);
        TreeMap<String, Integer> out = new TreeMap<>();
        for (dev.testkit.harness.WireCapture.Sent s : dev.testkit.harness.WireCapture.snapshot()) {
            String n = s.text();
            if (n != null && !n.contains("MovePlayer") && !n.contains("KeepAlive") && !n.contains("Pong")) {
                out.merge(n, 1, Integer::sum);
            }
        }
        dev.testkit.harness.WireCapture.stop();
        return out;
    }

    private static int count(TreeMap<String, Integer> m, String part) {
        int n = 0;
        for (var e : m.entrySet()) {
            if (e.getKey().contains(part)) {
                n += e.getValue();
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ helpers

    /** {x, y, z, eyeX, eyeY, eyeZ, yaw, pitch}. */
    private static double[] player(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Vec3 e = mc.player.getEyePosition();
            return new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(), e.x, e.y, e.z, mc.player.getYRot(), mc.player.getXRot()};
        });
    }

    private static boolean same(double[] a, double[] b) {
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[6] == b[6] && a[7] == b[7];
    }

    /** The Freecam camera position this frame ({@code pos(i, 1f)}). */
    private static double[] freecam(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new double[]{(Double) Mod.staticCall(FEATURE, "pos", 0, 1f),
                (Double) Mod.staticCall(FEATURE, "pos", 1, 1f), (Double) Mod.staticCall(FEATURE, "pos", 2, 1f)});
    }

    private static float freecamYaw(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Float) Mod.staticCall(FEATURE, "yaw"));
    }

    /** The position of the rendered {@code Camera}. */
    private static double[] rendered(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object cam = camera(mc);
            for (String name : new String[]{"position", "getPosition"}) {
                try {
                    Vec3 v = (Vec3) cam.getClass().getMethod(name).invoke(cam);
                    return new double[]{v.x, v.y, v.z};
                } catch (NoSuchMethodException ignored) {
                    // the other version's name
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
            throw new AssertionError("Camera has no position accessor");
        });
    }

    private static Object camera(Minecraft mc) {
        for (String name : new String[]{"getMainCamera", "mainCamera"}) {
            try {
                return mc.gameRenderer.getClass().getMethod(name).invoke(mc.gameRenderer);
            } catch (NoSuchMethodException ignored) {
                // try the other name
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("GameRenderer has no camera accessor");
    }

    private static void reset(ClientGameTestContext ctx) {
        try {
            ctx.runOnClient(mc -> {
                if (Mod.has(FEATURE)) {
                    Mod.setField(FEATURE, "inputForTest", null);
                    Mod.set(CFG, "setEnabled", false);
                    Mod.set(CFG, "setPassThroughBlocks", false);
                }
            });
            ctx.waitTicks(2);
        } catch (Throwable ignored) {
            // cleanup must not become the failure
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
