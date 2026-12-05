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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Clear's wither door click faces the door on BOTH looks (mod doorface-1202, cheat build; killer560 2026-12-02: "it does
 * not face the door whenever it goes to it. Or maybe it does that server side but not client side, it should do both").
 * One generated sim F7 with the plan of 1996-sim-key-door: he stands in room A in front of a shut wither door D, looking
 * AWAY from it, Door Only on, a key given. At the click the BODY (what every packet reports) and the CAMERA (the view the
 * screen draws) both point at the clicked lock block within 12 degrees, and 6 ticks later the camera still does (it is not
 * snapped back to where he looked before). On the base the camera never turns, so the view reads about 180 degrees off.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcDoorFace1202Tests implements FabricClientGameTest {
    private static final String NAME = "1202-ac-doorface";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final Pattern CLICK = Pattern.compile("clicked wither door \\d+ at (-?\\d+), (-?\\d+), (-?\\d+) with");
    private static final double MAX_DEGREES = 12.0;

    private final List<String> all = new ArrayList<>();
    private int renderBefore;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        try {
            body(ctx);
        } catch (Throwable t) {
            all.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> {
                try {
                    Object c = ModUnderTest.config(AUTO_CONFIG);
                    ModUnderTest.set(c, "setEnabled", false);
                    ModUnderTest.set(c, "setDoorOnly", false);
                } catch (Throwable ignored) {
                    // cleanup never replaces a verdict
                }
            });
            SimKeyDoorTests.leave(ctx);
        }
        if (!all.isEmpty()) {
            throw new AssertionError(String.join(" | ", all));
        }
        System.out.println("[" + NAME + "] PASS - the door click faced the door on both looks");
    }

    private void body(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 2400);
        ctx.waitTicks(40);
        SimKeyDoorTests.Plan p = ctx.computeOnClient(SimKeyDoorTests::plan);
        System.out.println("[" + NAME + "] plan: " + p);
        if (p.problem != null) {
            row(NAME, false, "premise: " + p.problem);
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "resetSimVisits"));
        double[] at = ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.openDoor));
        SimKeyDoorTests.place(ctx, at);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class},
                new Object[]{mc, p.openDoor}));
        BlockPos dBlock = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.openDoor));
        ctx.waitFor(mc -> !mc.level.getBlockState(dBlock).isAir(), 400);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setDoorOnly", true);
        });
        giveItem(ctx, 0, "ASPECT_OF_THE_VOID");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));

        // No key yet: it walks to the door and waits there. Turn him AWAY from the door, then give the key.
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        boolean waiting = false;
        for (int t = 0; t < 900 && !waiting; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                waiting |= l.contains("with no key - waiting");
            }
        }
        ctx.waitTicks(40);
        Vec3 doorAt = Vec3.atCenterOf(dBlock.above());
        double awayYaw = ctx.computeOnClient(mc -> {
            Vec3 d = doorAt.subtract(mc.player.getEyePosition());
            return Math.toDegrees(Math.atan2(-d.x, d.z)) + 180.0;
        });
        ctx.runOnClient(mc -> {
            mc.player.setYRot((float) awayYaw);
            mc.player.setYHeadRot((float) awayYaw);
            mc.player.setXRot(0f);
        });
        ctx.waitTicks(5);
        double startOff = ctx.computeOnClient(mc -> viewAngle(mc, doorAt));
        long keyMark = LogTap.mark();
        giveKey(ctx);
        BlockPos clicked = null;
        for (int t = 0; t < 120 && clicked == null; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(keyMark)) {
                Matcher m = CLICK.matcher(l);
                if (m.find()) {
                    clicked = new BlockPos(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                }
            }
        }
        if (clicked == null) {
            row(NAME, false, "the door was never clicked after the key (waiting at the door " + waiting + ")");
            return;
        }
        Vec3 lockAt = Vec3.atCenterOf(clicked);
        double bodyOff = ctx.computeOnClient(mc -> bodyAngle(mc, lockAt));
        double viewOff = ctx.computeOnClient(mc -> viewAngle(mc, lockAt));
        ctx.waitTicks(6);
        double viewLater = ctx.computeOnClient(mc -> viewAngle(mc, lockAt));
        row(NAME, startOff > 90 && bodyOff <= MAX_DEGREES && viewOff <= MAX_DEGREES && viewLater <= MAX_DEGREES,
                String.format(java.util.Locale.US, "before the key he looked %.0f deg away from the door; at the click (%s) the body is %.1f deg and the camera %.1f deg "
                        + "off the lock, 6 ticks later the camera %.1f deg (limit %.0f)", startOff, clicked.toShortString(), bodyOff,
                        viewOff, viewLater, MAX_DEGREES));
    }

    private static double angle(Vec3 eye, float yaw, float pitch, Vec3 target) {
        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        Vec3 look = new Vec3(-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr));
        Vec3 to = target.subtract(eye).normalize();
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, look.dot(to)))));
    }

    /** Degrees between the BODY's look (what the movement packets report) and the target. */
    private static double bodyAngle(Minecraft mc, Vec3 target) {
        return angle(mc.player.getEyePosition(), mc.player.getYRot(), mc.player.getXRot(), target);
    }

    /** Degrees between the CAMERA's look (what the screen draws: the held view while the mod turns the body) and the target. */
    private static double viewAngle(Minecraft mc, Vec3 target) {
        return angle(mc.player.getEyePosition(), mc.player.getViewYRot(1f), mc.player.getViewXRot(1f), target);
    }

    private static void giveItem(ClientGameTestContext ctx, int slot, String id) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(slot, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{id}));
                }
                done.set(sp != null);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
    }

    private static void giveKey(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(3, (ItemStack) ModUnderTest.staticCall(SIM_DOORS, "createWitherKey"));
                }
                given.set(sp != null);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 100);
    }

    private void row(String name, boolean pass, String detail) {
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
