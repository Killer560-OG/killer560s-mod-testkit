package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Clear Wither Doors (mod clear-wither-doors-1201, cheat build). One generated sim F7 with two shut wither doors D and X near
 * room A (the plan of 1996-sim-key-door) and the green room's gate. With the switch on:
 * <ul>
 *   <li>1201-sim-clearwitherdoors-wither: all 36 blocks (three layers) of D and of X read GLASS on the client while the server still
 *       holds COAL, and the mod's own count of swapped blocks is at least 72;</li>
 *   <li>1201-sim-clearwitherdoors-collision: every glass door block has a full-cube collision shape, as the coal had;</li>
 *   <li>1201-sim-clearwitherdoors-open: D opens on the server (barrier, then air) and its 12 client blocks end as AIR, never
 *       glass over air, while X stays glass;</li>
 *   <li>1201-sim-clearwitherdoors-click (doorclick-1205): a left click (dig start and continue) and a right click on a glassed
 *       door block leave it GLASS on the client for 2 s after, the server block unchanged, and the mod still holds its real state;</li>
 *   <li>1201-sim-clearwitherdoors-off: with the switch off X's 12 blocks read COAL again on the client and the count is 0;</li>
 *   <li>1201-sim-clearwitherdoors-entrance: back on, the green room gate's 12 blocks read GLASS on the client (infested bricks
 *       on the server), and when the gate drops they end as AIR.</li>
 *   <li>1201-sim-clearwitherdoors-fall-packet (doorfall-1213): Hypixel's opening animation, a falling block of COAL spawned in X's
 *       column by its spawn packet, reads GLASS;</li>
 *   <li>1201-sim-clearwitherdoors-fall: D opening in the sim drops its blocks as falling blocks riding bats, sinking, every one
 *       GLASS on every tick of the fall.</li>
 *   <li>1201-sim-clearwitherdoors-fall-connected (ctm-falling-door-1214): with Connected Textures on, the falling glass of D
 *       draws no face between two falling blocks and its inner faces lose the frame; off, each block draws its six faces;</li>
 *   <li>1201-sim-clearwitherdoors-ghost (cleardoors-ghost-while-mining): two door blocks dug one after the other with the air
 *       predicted, then the server refuses the first (coal back, then the ack) and only acks a third: every one reads GLASS at once;
 *       and a resent chunk reads GLASS as it loads;</li>
 *   <li>1201-sim-clearwitherdoors-glass-particles: with the glass on, the burst and dig specks of a door block are glass ones, and
 *       none with Hide Door Break Particles on; with the glass off they are coal;</li>
 *   <li>1201-sim-clearwitherdoors-particles: with Hide Door Break Particles on (glass off, then on) no terrain particle comes
 *       from a door block's destroy effect or dig effect while another block's still do; off, the door's come back.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimClearWitherDoors1201Tests implements FabricClientGameTest {
    private static final String NAME = "1201-sim-clearwitherdoors";
    private static final String R_WITHER = NAME + "-wither";
    private static final String R_COLLISION = NAME + "-collision";
    private static final String R_OPEN = NAME + "-open";
    private static final String R_OFF = NAME + "-off";
    private static final String R_ENTRANCE = NAME + "-entrance";
    private static final String R_ROOFED = NAME + "-entrance-roofed";
    private static final String R_CLICK = NAME + "-click";
    private static final String R_RESEND = NAME + "-click-resend";
    private static final String R_FALL = NAME + "-fall";
    private static final String R_FALL_PACKET = NAME + "-fall-packet";
    private static final String R_PARTICLES = NAME + "-particles";
    private static final String R_FALL_CTM = NAME + "-fall-connected";
    private static final String R_GHOST = NAME + "-ghost";
    private static final String R_GLASS_PARTICLES = NAME + "-glass-particles";
    private static final String R_STREAMSAFE = NAME + "-streamsafe";
    private static final String STREAMER = "com.killer560.hub.streamer.StreamerMode";
    private static final String CT = "connectedtextures.ConnectedTexturesConfig";
    private static final String CWD = "com.killer560.hub.doorhelpers.ClearWitherDoors";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";

    private final List<String> all = new ArrayList<>();
    private int renderBefore;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> rows = List.of(R_WITHER, R_COLLISION, R_STREAMSAFE, R_OPEN, R_OFF, R_ENTRANCE, R_ROOFED, R_CLICK, R_RESEND, R_FALL, R_FALL_PACKET, R_FALL_CTM, R_GHOST, R_GLASS_PARTICLES, R_PARTICLES);
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            rows.forEach(Scenario::skip); // a legit jar: one SKIP row for each selected row
            return;
        }
        if (Scenario.skip(NAME) && rows.stream().noneMatch(Scenario::named)) {
            return;
        }
        ModUnderTest.require("killer560smod");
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
            setSwitch(ctx, false);
            SimKeyDoorTests.leave(ctx);
        }
        if (!all.isEmpty()) {
            throw new AssertionError(String.join(" | ", all));
        }
        System.out.println("[" + NAME + "] PASS - Clear Wither Doors cases passed");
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
            row(R_WITHER, false, "premise: " + p.problem);
            return;
        }
        double[] at = ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.openDoor));
        SimKeyDoorTests.place(ctx, at);
        ctx.waitTicks(40);
        // Shut wither doors first: the scanner types a door cell once, so they must be coal before the switch goes on.
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, p.openDoor});
            ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, p.decoyDoor});
        });
        BlockPos dBase = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.openDoor));
        BlockPos xBase = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.decoyDoor));
        List<BlockPos> d = volume(ctx, p.openDoor, dBase, Blocks.COAL_BLOCK);
        List<BlockPos> x = volume(ctx, p.decoyDoor, xBase, Blocks.COAL_BLOCK);
        ctx.waitFor(mc -> all(mc, d, Blocks.COAL_BLOCK) && all(mc, x, Blocks.COAL_BLOCK), 600);
        ctx.waitTicks(20);
        int swappedBefore = swapped(ctx);
        setSwitch(ctx, true);
        boolean glassed = true;
        try {
            ctx.waitFor(mc -> all(mc, d, Blocks.GLASS) && all(mc, x, Blocks.GLASS), 400);
        } catch (Throwable t) {
            glassed = false;
        }
        boolean glassNow = glassed;
        int dGlass = ctx.computeOnClient(mc -> count(mc, d, Blocks.GLASS));
        int xGlass = ctx.computeOnClient(mc -> count(mc, x, Blocks.GLASS));
        boolean serverCoal = serverAll(ctx, d, Blocks.COAL_BLOCK) && serverAll(ctx, x, Blocks.COAL_BLOCK);
        int swapped = swapped(ctx);
        row(R_WITHER, glassNow && dGlass == 36 && xGlass == 36 && serverCoal && swappedBefore == 0 && swapped >= 72,
                "D glass " + dGlass + "/36 (3 layers), X glass " + xGlass + "/36, server still coal " + serverCoal + ", swapped before " + swappedBefore + " after " + swapped);
        int fullCube = ctx.computeOnClient(mc -> {
            int n = 0;
            for (List<BlockPos> list : List.of(d, x)) {
                for (BlockPos pos : list) {
                    var shape = mc.level.getBlockState(pos).getCollisionShape(mc.level, pos);
                    if (!shape.isEmpty() && shape.bounds().equals(new AABB(0, 0, 0, 1, 1, 1))) {
                        n++;
                    }
                }
            }
            return n;
        });
        row(R_COLLISION, fullCube == 72, "full-cube collision shapes on glass door blocks " + fullCube + "/72");

        streamSafe(ctx, d, x);

        // A left and a right click on a glassed block of X must not bring the real block back on screen.
        BlockPos click = x.get(5);
        net.minecraft.world.level.block.state.BlockState serverBefore = serverState(ctx, click);
        int[] seenReal = {0};
        ctx.runOnClient(mc -> {
            mc.gameMode.startDestroyBlock(click, net.minecraft.core.Direction.UP);
            net.minecraft.world.phys.Vec3 c = net.minecraft.world.phys.Vec3.atCenterOf(click);
            mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(c, net.minecraft.core.Direction.UP, click, false));
        });
        for (int i = 0; i < 40; i++) {
            ctx.runOnClient(mc -> {
                mc.gameMode.continueDestroyBlock(click, net.minecraft.core.Direction.UP);
                if (!mc.level.getBlockState(click).is(Blocks.GLASS)) {
                    seenReal[0]++;
                }
            });
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> mc.gameMode.stopDestroyBlock());
        ctx.waitTicks(10);
        boolean stillGlass = ctx.computeOnClient(mc -> mc.level.getBlockState(click).is(Blocks.GLASS));
        boolean serverSame = serverState(ctx, click) == serverBefore && serverBefore.is(Blocks.COAL_BLOCK);
        int swappedClick = swapped(ctx);
        row(R_CLICK, stillGlass && serverSame && seenReal[0] == 0 && swappedClick >= 72,
                "after left+right click and 40 dig ticks: glass " + stillGlass + ", ticks not glass " + seenReal[0]
                        + ", server unchanged coal " + serverSame + ", swapped " + swappedClick);

        // The server resends the real block (block update, then the dig's ack) after a left and a right click on every layer:
        // the client must read glass right after each packet, never coal.
        int[] bad = {0, 0};
        for (BlockPos pos : x) {
            ctx.runOnClient(mc -> {
                net.minecraft.client.multiplayer.ClientPacketListener conn = mc.getConnection();
                for (int b = 0; b < 2; b++) {
                    if (b == 0) {
                        mc.gameMode.startDestroyBlock(pos, net.minecraft.core.Direction.UP);
                    } else {
                        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false));
                    }
                    conn.handleBlockUpdate(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(pos, Blocks.COAL_BLOCK.defaultBlockState()));
                    if (!mc.level.getBlockState(pos).is(Blocks.GLASS)) {
                        bad[0]++;
                    }
                    conn.handleBlockChangedAck(new net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket(ackSequence(mc)));
                    if (!mc.level.getBlockState(pos).is(Blocks.GLASS)) {
                        bad[1]++;
                    }
                }
            });
        }
        ctx.runOnClient(mc -> mc.gameMode.stopDestroyBlock());
        ctx.waitTicks(10);
        int glassAfterResend = ctx.computeOnClient(mc -> count(mc, x, Blocks.GLASS));
        row(R_RESEND, bad[0] == 0 && bad[1] == 0 && glassAfterResend == 36,
                "36 blocks x left+right: coal seen after a block update " + bad[0] + ", after the ack " + bad[1] + ", glass left " + glassAfterResend + "/36");

        ghost(ctx, x);
        glassParticles(ctx, x);

        // Hypixel's animation as it arrives: a falling block of the door's coal spawned in X's column by its packet.
        BlockPos fx = x.get(0);
        String fallPacket = ctx.computeOnClient(mc -> {
            int id = 2_000_000_001;
            mc.getConnection().handleAddEntity(new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(id, java.util.UUID.randomUUID(),
                    fx.getX() + 0.5, fx.getY() - 0.66, fx.getZ() + 0.5, 0f, 0f, net.minecraft.world.entity.EntityTypes.FALLING_BLOCK,
                    net.minecraft.world.level.block.Block.getId(Blocks.COAL_BLOCK.defaultBlockState()), net.minecraft.world.phys.Vec3.ZERO, 0d));
            String st = mc.level.getEntity(id) instanceof net.minecraft.world.entity.item.FallingBlockEntity f ? f.getBlockState().toString() : "no entity";
            mc.level.removeEntity(id, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            return st;
        });
        row(R_FALL_PACKET, fallPacket.contains("glass"), "falling coal spawned in X's column reads " + fallPacket);

        connected(ctx, true);
        serverSet(ctx, d.subList(12, d.size()), Blocks.AIR); // only the falling sheet in front of the camera
        BlockPos mid = dBase.above(2);
        ctx.runOnClient(mc -> {
            net.minecraft.world.phys.Vec3 v = net.minecraft.world.phys.Vec3.atCenterOf(mid).subtract(0, 1, 0).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-v.x, v.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(v.y, Math.hypot(v.x, v.z))));
        });
        ctx.waitTicks(20);
        String[] sheet = {null};

        // D opens on the server: barrier, then air. The client must end on air, with X left alone.
        boolean opened = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_DOORS, "openForTest",
                new Class<?>[]{Minecraft.class, BlockPos.class}, new Object[]{mc, d.get(0)}));
        // The fall: every falling block in D's column reads glass on every tick, rides a bat and sinks.
        int[] fall = {0, 0, 0, 0}; // most seen at once, ticks a non-glass one was seen, riding a bat, ticks seen
        double[] topY = {Double.NaN, Double.NaN};
        for (int i = 0; i < 30; i++) {
            ctx.runOnClient(mc -> {
                int n = 0;
                double minY = Double.MAX_VALUE;
                boolean notGlass = false;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.item.FallingBlockEntity f
                            && Math.abs(f.getX() - (dBase.getX() + 0.5)) < 2.6 && Math.abs(f.getZ() - (dBase.getZ() + 0.5)) < 2.6) {
                        n++;
                        minY = Math.min(minY, f.getY());
                        notGlass |= !f.getBlockState().is(Blocks.GLASS);
                        notGlass |= f.getVehicle() != null && !f.getVehicle().isInvisible(); // nor a visible bat
                        if (f.getVehicle() instanceof net.minecraft.world.entity.ambient.Bat) {
                            fall[2]++;
                        }
                    }
                }
                if (n > 0) {
                    fall[3]++;
                    if (Double.isNaN(topY[0])) {
                        topY[0] = minY;
                    }
                    topY[1] = minY;
                }
                fall[0] = Math.max(fall[0], n);
                fall[1] += notGlass ? 1 : 0;
            });
            ctx.waitTicks(1);
            if (i >= 2 && sheet[0] == null) {
                sheet[0] = ctx.computeOnClient(mc -> sheet(mc, dBase));
                if (sheet[0] != null) {
                    java.nio.file.Path shot = ctx.takeScreenshot(Report.fileName("ctm-falling-1214"));
                    Report.screenshot("ctm-falling-1214", shot);
                    System.out.println("[" + NAME + "] screenshot " + shot);
                }
            }
        }
        connected(ctx, false);
        row(R_FALL_CTM, sheet[0] != null && sheet[0].startsWith("ok"), sheet[0] == null ? "never saw 12 falling blocks" : sheet[0]);
        double sank = Double.isNaN(topY[0]) ? 0 : topY[0] - topY[1];
        row(R_FALL, fall[0] >= 12 && fall[1] == 0 && fall[2] > 0 && sank >= 2.5,
                "falling blocks at once " + fall[0] + " (want >= 12), ticks a non-glass one or a visible bat showed " + fall[1] + ", bat rides seen " + fall[2]
                        + ", ticks seen " + fall[3] + ", sank " + String.format("%.2f", sank));
        openSides(ctx, d);
        boolean dAir = true;
        try {
            ctx.waitFor(mc -> all(mc, d, Blocks.AIR), 400);
        } catch (Throwable t) {
            dAir = false;
        }
        ctx.waitTicks(20);
        int dAirNow = ctx.computeOnClient(mc -> count(mc, d, Blocks.AIR));
        int dGlassAfter = ctx.computeOnClient(mc -> count(mc, d, Blocks.GLASS));
        int xAfter = ctx.computeOnClient(mc -> count(mc, x, Blocks.GLASS));
        int swappedOpen = swapped(ctx);
        row(R_OPEN, opened && dAir && dAirNow == 36 && dGlassAfter == 0 && xAfter == 36,
                "open started " + opened + ", D air " + dAirNow + "/36, D glass left " + dGlassAfter + ", X glass " + xAfter
                        + "/36, swapped " + swapped + " -> " + swappedOpen);

        // Switch off: X's real coal comes back and nothing is left swapped.
        setSwitch(ctx, false);
        boolean back = true;
        try {
            ctx.waitFor(mc -> all(mc, x, Blocks.COAL_BLOCK), 200);
        } catch (Throwable t) {
            back = false;
        }
        int xCoal = ctx.computeOnClient(mc -> count(mc, x, Blocks.COAL_BLOCK));
        int dAirOff = ctx.computeOnClient(mc -> count(mc, d, Blocks.AIR));
        int swappedOff = swapped(ctx);
        row(R_OFF, back && xCoal == 36 && dAirOff == 36 && swappedOff == 0,
                "X coal " + xCoal + "/36, D still air " + dAirOff + "/36, swapped " + swappedOff);

        particles(ctx, x);

        // The green room gate.
        BlockPos gate = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM_BUILDER, "entranceDoor"));
        if (gate == null) {
            row(R_ENTRANCE, false, "the sim built no entrance door");
            return;
        }
        int gIdx = (gate.getZ() + 185) / 16 * 11 + (gate.getX() + 185) / 16;
        BlockPos gBase = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(gIdx));
        List<BlockPos> g = new ArrayList<>(slab(gIdx, gBase));
        boolean thinX = (gIdx % 11) % 2 == 1;
        SimKeyDoorTests.place(ctx, new double[]{gBase.getX() + 0.5 + (thinX ? 3 : 0), gBase.getY() + 1, gBase.getZ() + 0.5 + (thinX ? 0 : 3)});
        // The sim drops its gate at GO, before this case can look: stand a fresh one up in the same cell, the way the build makes it.
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            BlockPos centre = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "cellCenter",
                    new Class<?>[]{int.class}, new Object[]{gIdx});
            server.execute(() -> ModUnderTest.staticCall(SIM_DOORS, "carveDoorway",
                    new Class<?>[]{net.minecraft.server.level.ServerLevel.class, BlockPos.class, boolean.class, int.class},
                    new Object[]{server.overworld(), centre, thinX, 4}));
        });
        ctx.waitFor(mc -> all(mc, g, Blocks.INFESTED_CHISELED_STONE_BRICKS), 600);
        g.addAll(layer(gIdx, gBase, -1));
        g.addAll(layer(gIdx, gBase, 1));
        serverSet(ctx, g.subList(12, g.size()), Blocks.INFESTED_CHISELED_STONE_BRICKS);
        ctx.waitTicks(20);
        setSwitch(ctx, true);
        boolean gGlass = true;
        try {
            ctx.waitFor(mc -> all(mc, g, Blocks.GLASS), 400);
        } catch (Throwable t) {
            gGlass = false;
        }
        int gGlassN = ctx.computeOnClient(mc -> count(mc, g, Blocks.GLASS));
        boolean gServer = serverAll(ctx, g, Blocks.INFESTED_CHISELED_STONE_BRICKS);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "openEntranceGate", new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, null}));
        boolean gAir = true;
        openSides(ctx, g);
        try {
            ctx.waitFor(mc -> all(mc, g, Blocks.AIR), 400);
        } catch (Throwable t) {
            gAir = false;
        }
        ctx.waitTicks(20);
        int gAirN = ctx.computeOnClient(mc -> count(mc, g, Blocks.AIR));
        int gGlassLeft = ctx.computeOnClient(mc -> count(mc, g, Blocks.GLASS));
        row(R_ENTRANCE, gGlass && gGlassN == 36 && gServer && gAir && gAirN == 36 && gGlassLeft == 0,
                "gate cell " + gIdx + ": glass " + gGlassN + "/36, server still infested bricks " + gServer + ", after the drop air "
                        + gAirN + "/36, glass left " + gGlassLeft);

        // A green room that roofs over its gate (the gap's top block at 98, not a doorway's 73): the gate is still glass.
        setSwitch(ctx, false);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            BlockPos centre = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "cellCenter",
                    new Class<?>[]{int.class}, new Object[]{gIdx});
            server.execute(() -> ModUnderTest.staticCall(SIM_DOORS, "carveDoorway",
                    new Class<?>[]{net.minecraft.server.level.ServerLevel.class, BlockPos.class, boolean.class, int.class},
                    new Object[]{server.overworld(), centre, thinX, 4}));
        });
        ctx.waitFor(mc -> all(mc, g.subList(0, 12), Blocks.INFESTED_CHISELED_STONE_BRICKS), 600);
        serverSet(ctx, g.subList(12, g.size()), Blocks.INFESTED_CHISELED_STONE_BRICKS);
        BlockPos roof = gBase.above(29);
        serverSet(ctx, List.of(roof), Blocks.STONE_BRICKS);
        ctx.waitFor(mc -> all(mc, g, Blocks.INFESTED_CHISELED_STONE_BRICKS) && mc.level.getBlockState(roof).is(Blocks.STONE_BRICKS), 600);
        int top = ctx.computeOnClient(mc -> {
            for (int y = mc.level.getMaxY(); y > gBase.getY(); y--) {
                if (!mc.level.getBlockState(new BlockPos(gBase.getX(), y, gBase.getZ())).isAir()) {
                    return y - gBase.getY() + 69;
                }
            }
            return -1;
        });
        // The scanner types a cell once: forget the gate it already knew, so this one is read fresh under its roof.
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.doorhelpers.DoorScanner", "reset"));
        setSwitch(ctx, true);
        boolean rGlass = true;
        try {
            ctx.waitFor(mc -> all(mc, g, Blocks.GLASS), 400);
        } catch (Throwable t) {
            rGlass = false;
        }
        int rGlassN = ctx.computeOnClient(mc -> count(mc, g, Blocks.GLASS));
        boolean rServer = serverAll(ctx, g, Blocks.INFESTED_CHISELED_STONE_BRICKS);
        row(R_ROOFED, top == 98 && rGlass && rGlassN == 36 && rServer,
                "gate cell " + gIdx + " roofed, top block at " + top + " (premise 98): glass " + rGlassN
                        + "/36, server still infested bricks " + rServer);
        setSwitch(ctx, false);
        List<BlockPos> clear = new ArrayList<>(g);
        clear.add(roof);
        serverSet(ctx, clear, Blocks.AIR);
        ctx.waitTicks(10);
    }

    /** His 12-14 report: instant digs on a locked door, the server refusing them after the next dig has started. */
    private void ghost(ClientGameTestContext ctx, List<BlockPos> x) {
        BlockPos a = x.get(1), b = x.get(2), c = x.get(6);
        String[] seen = ctx.computeOnClient(mc -> {
            var conn = mc.getConnection();
            var coal = Blocks.COAL_BLOCK.defaultBlockState();
            predictBreak(mc, a);
            predictBreak(mc, b);
            conn.handleBlockUpdate(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(a, coal));
            conn.handleBlockChangedAck(new net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket(ackSequence(mc)));
            String updated = mc.level.getBlockState(a).getBlock() + " / acked only " + mc.level.getBlockState(b).getBlock();
            boolean ok = mc.level.getBlockState(a).is(Blocks.GLASS) && mc.level.getBlockState(b).is(Blocks.GLASS);
            predictBreak(mc, c);
            predictBreak(mc, a);
            conn.handleBlockChangedAck(new net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket(ackSequence(mc)));
            ok &= mc.level.getBlockState(c).is(Blocks.GLASS) && mc.level.getBlockState(a).is(Blocks.GLASS);
            return new String[]{ok ? "ok" : "bad", "refused " + updated + ", rolled back without an update "
                    + mc.level.getBlockState(c).getBlock()};
        });
        // The server sends the door's chunk again (real coal in it): read as it loads, before any tick.
        String[] loaded = {null};
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (loaded[0] == null && chunk.getPos().x() == a.getX() >> 4 && chunk.getPos().z() == a.getZ() >> 4) {
                loaded[0] = chunk.getBlockState(a).getBlock().toString();
            }
        });
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).connection.send(
                    new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                            server.overworld().getChunkAt(a), server.overworld().getLightEngine(), null, null)));
        });
        ctx.waitFor(mc -> loaded[0] != null, 200);
        row(R_GHOST, seen[0].equals("ok") && loaded[0].contains("glass"), seen[1] + ", resent chunk loaded as " + loaded[0]);
        ctx.waitTicks(10);
    }

    /** What an instant break does on the client: the mod's dig hooks around vanilla's predicted air. */
    private static void predictBreak(Minecraft mc, BlockPos pos) {
        try {
            java.lang.reflect.Method g = mc.level.getClass().getDeclaredMethod("getBlockStatePredictionHandler");
            g.setAccessible(true);
            Object handler = g.invoke(mc.level);
            java.lang.reflect.Method start = handler.getClass().getDeclaredMethod("startPredicting");
            start.setAccessible(true);
            Class<?>[] at = {BlockPos.class};
            ModUnderTest.staticCall(CWD, "beforeDig", at, new Object[]{pos});
            try (AutoCloseable prediction = (AutoCloseable) start.invoke(handler)) {
                mc.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 11);
            }
            ModUnderTest.staticCall(CWD, "afterDig", at, new Object[]{pos});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Glass particles while the glass is on, none with hide on, coal with the glass off. */
    private void glassParticles(ClientGameTestContext ctx, List<BlockPos> x) {
        BlockPos door = x.get(5);
        String on = ctx.computeOnClient(mc -> sprites(mc, door));
        setParticles(ctx, true);
        ctx.waitTicks(10);
        String hidden = ctx.computeOnClient(mc -> sprites(mc, door));
        setParticles(ctx, false);
        setSwitch(ctx, false);
        ctx.waitFor(mc -> mc.level.getBlockState(door).is(Blocks.COAL_BLOCK), 200);
        String off = ctx.computeOnClient(mc -> sprites(mc, door));
        setSwitch(ctx, true);
        ctx.waitFor(mc -> all(mc, x, Blocks.GLASS), 200);
        row(R_GLASS_PARTICLES, on.equals("[minecraft:block/glass] [minecraft:block/glass]") && hidden.equals("[] []")
                        && off.equals("[minecraft:block/coal_block] [minecraft:block/coal_block]"),
                "[burst] [specks] glass on " + on + ", hide on " + hidden + ", glass off " + off);
    }

    /** The sprite names of one burst and of one tick's dig specks, both as a dig of the real block asks for them. */
    private static String sprites(Minecraft mc, BlockPos pos) {
        return made(mc, () -> mc.level.addDestroyBlockEffect(pos, Blocks.COAL_BLOCK.defaultBlockState()))
                + " " + made(mc, () -> specks(mc, pos));
    }

    private static java.util.Set<String> made(Minecraft mc, Runnable spawn) {
        try {
            java.lang.reflect.Field q = net.minecraft.client.particle.ParticleEngine.class.getDeclaredField("particlesToAdd");
            q.setAccessible(true);
            java.util.Collection<?> queue = (java.util.Collection<?>) q.get(mc.particleEngine);
            queue.clear();
            spawn.run();
            java.util.Set<String> names = new java.util.TreeSet<>();
            for (Object particle : queue) {
                for (Class<?> k = particle.getClass(); k != null; k = k.getSuperclass()) {
                    for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                        if (f.getType() == net.minecraft.client.renderer.texture.TextureAtlasSprite.class) {
                            f.setAccessible(true);
                            names.add(((net.minecraft.client.renderer.texture.TextureAtlasSprite) f.get(particle)).contents().name().toString());
                        }
                    }
                }
            }
            return names;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void connected(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                dev.testkit.gametest.mod.Mod.set(CT, "setEnabled", on);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        });
    }

    /**
     * The falling sheet of D as the renderer draws it (render state extracted by the real renderer, meshed by the block's
     * model): "ok ..." or "bad ...", null until all 12 blocks exist.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String sheet(Minecraft mc, BlockPos base) {
        java.util.Map<BlockPos, net.minecraft.world.entity.item.FallingBlockEntity> blocks = new java.util.HashMap<>();
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.item.FallingBlockEntity f
                    && Math.abs(f.getX() - (base.getX() + 0.5)) < 2.6 && Math.abs(f.getZ() - (base.getZ() + 0.5)) < 2.6) {
                blocks.put(f.getStartPos(), f);
            }
        }
        if (blocks.size() < 12) {
            return null;
        }
        int hidden = 0, inner = 0, outer = 0, connectedFaces = 0;
        for (var entry : blocks.entrySet()) {
            net.minecraft.client.renderer.entity.EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(entry.getValue());
            var state = ((net.minecraft.client.renderer.entity.state.FallingBlockRenderState)
                    renderer.createRenderState(entry.getValue(), 1f)).movingBlockRenderState;
            int[] perFace = new int[6];
            var emitter = net.fabricmc.fabric.api.client.renderer.v1.Renderer.get().quadEmitter(q -> perFace[q.lightFace().ordinal()]++);
            ((net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel) mc.getModelManager().getBlockStateModelSet()
                    .get(state.blockState)).emitQuads(emitter, state, state.blockPos, state.blockState,
                    net.minecraft.util.RandomSource.create(42L), dir -> false);
            for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                int n = perFace[dir.ordinal()];
                if (blocks.containsKey(entry.getKey().relative(dir))) {
                    hidden++;
                    inner += n;
                } else {
                    outer += n > 0 ? 1 : 0;
                    connectedFaces += n > 1 ? 1 : 0;
                }
            }
        }
        boolean ok = hidden == 34 && inner == 0 && outer == 12 * 6 - 34 && connectedFaces >= 24;
        return (ok ? "ok" : "bad") + ": " + blocks.size() + " falling blocks, shared faces " + hidden + " (want 34) drawing " + inner
                + " quads (want 0), outer faces drawn " + outer + "/38, of them joined " + connectedFaces;
    }

    /** Hide Door Break Particles. Starts and ends with both switches off and X's coal standing. */
    private void particles(ClientGameTestContext ctx, List<BlockPos> x) {
        BlockPos door = x.get(5);
        // A stone block of our own, off the door column (the scanner reads the column top as the door roof).
        BlockPos other = door.offset(3, 8, 3);
        serverSet(ctx, List.of(other), Blocks.STONE);
        ctx.waitFor(mc -> mc.level.getBlockState(other).is(Blocks.STONE), 200);
        ctx.waitTicks(20);
        int[] off = made(ctx, door, other);
        setParticles(ctx, true); // glass off: the particle switch alone must find the doors
        ctx.waitTicks(30);
        int[] alone = made(ctx, door, other);
        setSwitch(ctx, true);
        ctx.waitTicks(30);
        int glass = ctx.computeOnClient(mc -> count(mc, x, Blocks.GLASS));
        int[] both = made(ctx, door, other);
        setSwitch(ctx, false); // the particle switch keeps the scan running: the coal must still come back
        ctx.waitTicks(30);
        int coal = ctx.computeOnClient(mc -> count(mc, x, Blocks.COAL_BLOCK));
        setParticles(ctx, false);
        ctx.waitTicks(20);
        int[] again = made(ctx, door, other);
        boolean ok = off[0] > 0 && off[1] > 0 && off[2] > 0 && off[3] > 0
                && alone[0] == 0 && alone[1] == 0 && alone[2] > 0 && alone[3] > 0
                && glass == 36 && both[0] == 0 && both[1] == 0 && both[2] > 0 && both[3] > 0
                && coal == 36 && again[0] > 0 && again[1] > 0;
        row(R_PARTICLES, ok, "particles [door burst, door specks, other burst, other specks] off " + java.util.Arrays.toString(off)
                + ", on with glass off " + java.util.Arrays.toString(alone) + ", on with glass " + java.util.Arrays.toString(both)
                + " (glass " + glass + "/36, coal back " + coal + "/36), off again " + java.util.Arrays.toString(again));
    }

    private static int[] made(ClientGameTestContext ctx, BlockPos door, BlockPos other) {
        return ctx.computeOnClient(mc -> new int[]{burst(mc, door), specks(mc, door), burst(mc, other), specks(mc, other)});
    }

    private static int burst(Minecraft mc, BlockPos pos) {
        int before = queued(mc);
        mc.level.addDestroyBlockEffect(pos, mc.level.getBlockState(pos));
        return queued(mc) - before;
    }

    /** One tick's dig specks: 26.3 addBreakingBlockEffects(pos, face, sound), 26.2 addBreakingBlockEffect(pos, face). */
    private static int specks(Minecraft mc, BlockPos pos) {
        int before = queued(mc);
        for (java.lang.reflect.Method m : mc.level.getClass().getMethods()) {
            if (m.getName().equals("addBreakingBlockEffects") || m.getName().equals("addBreakingBlockEffect")) {
                try {
                    Object[] args = m.getParameterCount() == 3 ? new Object[]{pos, net.minecraft.core.Direction.UP, false}
                            : new Object[]{pos, net.minecraft.core.Direction.UP};
                    m.invoke(mc.level, args);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                return queued(mc) - before;
            }
        }
        throw new IllegalStateException("no dig particle method on the client level");
    }

    /** Particles waiting to join the engine (read inside one client task, so nothing ticks in between). */
    private static int queued(Minecraft mc) {
        try {
            java.lang.reflect.Field f = net.minecraft.client.particle.ParticleEngine.class.getDeclaredField("particlesToAdd");
            f.setAccessible(true);
            return ((java.util.Collection<?>) f.get(mc.particleEngine)).size();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setParticles(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Object cfg = dev.testkit.gametest.mod.Mod.field(CWD, "CFG");
                cfg.getClass().getMethod("set", String.class, Object.class).invoke(cfg, "hidebreakparticles", on);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        });
    }

    /** The 12 blocks a door of 11x11 cell {@code idx} fills (SimDoors.carveDoorway: 3 wide, 4 tall, 1 thick), from its base block. */
    private static List<BlockPos> slab(int idx, BlockPos base) {
        return layer(idx, base, 0);
    }

    /** One layer of the door (t = 0 the middle, which the sim carves; -1 and 1 the sides nearest each room, as on Hypixel). */
    private static List<BlockPos> layer(int idx, BlockPos base, int t) {
        boolean thinX = (idx % 11) % 2 == 1;
        List<BlockPos> out = new ArrayList<>();
        for (int w = -1; w <= 1; w++) {
            for (int y = 0; y < 4; y++) {
                out.add(new BlockPos(base.getX() + (thinX ? t : w), base.getY() + y, base.getZ() + (thinX ? w : t)));
            }
        }
        return out;
    }

    /**
     * The whole 3x4x3 door, middle layer first. Hypixel's door is three layers deep (killer560, 2026-12-02: "there are 3 layers");
     * the sim carves only the middle, so the two side layers are built on the server here, of the door's own block.
     */
    private static List<BlockPos> volume(ClientGameTestContext ctx, int idx, BlockPos base, net.minecraft.world.level.block.Block own) {
        List<BlockPos> out = new ArrayList<>(layer(idx, base, 0));
        List<BlockPos> sides = new ArrayList<>(layer(idx, base, -1));
        sides.addAll(layer(idx, base, 1));
        serverSet(ctx, sides, own);
        out.addAll(sides);
        return out;
    }

    private static void serverSet(ClientGameTestContext ctx, List<BlockPos> list, net.minecraft.world.level.block.Block b) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> list.forEach(pos -> server.overworld().setBlockAndUpdate(pos, b.defaultBlockState())));
        });
    }

    /** What the server does to the two side layers when a door opens: barrier, then air a few ticks later. */
    private static void openSides(ClientGameTestContext ctx, List<BlockPos> volume) {
        List<BlockPos> sides = volume.subList(12, volume.size());
        serverSet(ctx, sides, Blocks.BARRIER);
        ctx.waitTicks(14);
        serverSet(ctx, sides, Blocks.AIR);
    }

    private static boolean all(Minecraft mc, List<BlockPos> list, net.minecraft.world.level.block.Block b) {
        return count(mc, list, b) == list.size();
    }

    private static int count(Minecraft mc, List<BlockPos> list, net.minecraft.world.level.block.Block b) {
        int n = 0;
        for (BlockPos pos : list) {
            if (mc.level.getBlockState(pos).is(b)) {
                n++;
            }
        }
        return n;
    }

    /** Whether the SERVER holds {@code b} at every position, read on the server's own thread (never from the client thread: it blocks). */
    private static boolean serverAll(ClientGameTestContext ctx, List<BlockPos> list, net.minecraft.world.level.block.Block b) {
        java.util.concurrent.atomic.AtomicReference<Boolean> result = new java.util.concurrent.atomic.AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                boolean ok = true;
                for (BlockPos pos : list) {
                    ok &= level.getBlockState(pos).is(b);
                }
                result.set(ok);
            });
        });
        ctx.waitFor(mc -> result.get() != null, 200);
        return result.get();
    }

    private static net.minecraft.world.level.block.state.BlockState serverState(ClientGameTestContext ctx, BlockPos pos) {
        java.util.concurrent.atomic.AtomicReference<net.minecraft.world.level.block.state.BlockState> r = new java.util.concurrent.atomic.AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> r.set(server.overworld().getBlockState(pos)));
        });
        ctx.waitFor(mc -> r.get() != null, 200);
        return r.get();
    }

    /** streamsafe-more-1215: while Stream Safe covers Clear Wither Doors the doors read coal, and glass again after. */
    private void streamSafe(ClientGameTestContext ctx, List<BlockPos> d, List<BlockPos> x) {
        String name = "Clear Wither Doors";
        boolean glassBefore = ctx.computeOnClient(mc -> all(mc, d, Blocks.GLASS) && all(mc, x, Blocks.GLASS));
        List<String> said = new ArrayList<>();
        // {All Features, Only Certain Features, its tick} -> coal?
        boolean[][] steps = {{true, false, false, true}, {false, false, false, false}, {false, true, false, false},
                {false, true, true, true}, {false, false, true, false}};
        boolean ok = glassBefore;
        try {
            for (boolean[] s : steps) {
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(STREAMER, "setStreamSafeOnly", new Class<?>[]{boolean.class}, new Object[]{s[1]});
                    ModUnderTest.staticCall(STREAMER, "setStreamSafeAll", new Class<?>[]{boolean.class}, new Object[]{s[0]});
                    ModUnderTest.staticCall(STREAMER, "setStreamSafeFeature", new Class<?>[]{String.class, boolean.class}, new Object[]{name, s[2]});
                });
                net.minecraft.world.level.block.Block want = s[3] ? Blocks.COAL_BLOCK : Blocks.GLASS;
                boolean reached = true;
                try {
                    ctx.waitFor(mc -> all(mc, d, want) && all(mc, x, want), 40);
                } catch (Throwable t) {
                    reached = false;
                }
                ctx.waitTicks(12); // past the next glass pass
                int n = ctx.computeOnClient(mc -> count(mc, d, want) + count(mc, x, want));
                int held = swapped(ctx);
                boolean stepOk = reached && n == 72 && (s[3] ? held == 0 : held >= 72);
                ok &= stepOk;
                said.add("all " + s[0] + " only " + s[1] + " tick " + s[2] + ": " + (s[3] ? "coal " : "glass ") + n + "/72, swapped " + held);
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(STREAMER, "setStreamSafeOnly", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(STREAMER, "setStreamSafeAll", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(STREAMER, "setStreamSafeFeature", new Class<?>[]{String.class, boolean.class}, new Object[]{name, false});
            });
        }
        try {
            ctx.waitFor(mc -> all(mc, d, Blocks.GLASS) && all(mc, x, Blocks.GLASS), 100);
        } catch (Throwable t) {
            ok = false;
            said.add("glass did not return at the end");
        }
        row(R_STREAMSAFE, ok, "glass before " + glassBefore + "; " + String.join("; ", said));
    }

    private static int swapped(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CWD, "swapped"));
    }

    private static void setSwitch(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.set(dev.testkit.gametest.mod.Mod.field(CWD, "CFG"), "setEnabled", on);
            } catch (Throwable ignored) {
                // cleanup never replaces a verdict
            }
        });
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
    /** The client's current block-prediction sequence (the handler getter is package-private). */
    private static int ackSequence(Minecraft mc) {
        try {
            java.lang.reflect.Method g = mc.level.getClass().getDeclaredMethod("getBlockStatePredictionHandler");
            g.setAccessible(true);
            Object h = g.invoke(mc.level);
            java.lang.reflect.Method c = h.getClass().getDeclaredMethod("currentSequence");
            c.setAccessible(true);
            return (Integer) c.invoke(h);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
