package dev.testkit.gametest;

import dev.testkit.mixin.AccessorConnection;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 1225-smoothtp-chain: with Smooth Teleport on, the camera flies one steady line through a fast chain of warps.
 *
 * <p>Two stretches of a real Auto Clear run on Hypixel are played back packet for packet: every teleport use goes out
 * through the client's own send path with its recorded look (and is dropped behind it, so the test server never answers
 * by itself), and the server sends the recorded landings and use acks at the recorded times. In them landings come 0 to
 * 300 ms apart, uses are refused, and a Hyperion fired in place never gets a landing. Scripted chains add one landing a
 * tick, three warps in one tick, a correction in the middle of a chain, and a correction along the look of a refused use.
 *
 * <p>Every frame records the camera and the player. The judge walks the camera along the line start - landings and fails
 * on a spot off that line, a step back, a frame that stands still on the way, a jump (more than the way left allows in
 * that time) or a late arrival. On a correction the camera must be at the player on the first frame that shows it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SmoothChain1225Tests implements FabricClientGameTest {

    private static final String NAME = "1225-smoothtp-chain";
    private static final String CONFIG = "com.killer560.hub.smoothtp.SmoothTeleportConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final int GLIDE_MS = 120;
    private static final int FRAME_MS = 10;
    /** Blocks the camera may be off the line: he settles 0.05 onto the block after each landing. */
    private static final double OFF_LINE = 0.3;

    // u ms sequence item(a AOTV, h Hyperion) yaw pitch / a ms sequence / l ms x y z / c ms x y z (a correction)
    private static final Vec3 START_A = new Vec3(-129.5, 69, -68.5);
    private static final String RECORDED_A = "a 11 86, u 34 87 a 326.3099 4.1245, u 80 88 a 246.4910 7.0570, l 98 -119.50 69.05 -53.50, a 124 87, "
            + "l 138 -109.50 69.05 -57.50, u 141 89 a 352.0815 -39.5767, a 183 88, u 232 90 a 458.1301 60.2064, "
            + "l 256 -107.50 80.05 -46.50, a 256 89, l 300 -114.50 69.05 -47.50, a 301 90, "
            + "u 385 91 a 317.8624 13.4064, l 462 -110.50 69.05 -43.50, a 520 91, a 595 92, "
            + "u 634 93 a 495.0000 -59.7501, l 686 -114.50 80.05 -47.50, u 688 94 a 589.3987 42.1667, a 744 93, "
            + "l 756 -107.50 73.05 -53.50, u 787 95 a 496.0416 -23.1422, a 844 94, l 874 -118.50 81.05 -64.50, "
            + "a 889 95, a 1029 103, u 1032 105 a 540.0000 -61.6070, l 1097 -118.50 86.05 -66.50, a 1124 104, "
            + "u 1337 107 a 348.9975 67.2149, a 1375 106, l 1401 -117.50 69.05 -58.50, a 1425 107, "
            + "u 1441 108 a 460.0080 7.4260, u 1483 109 a 541.3019 1.7231, l 1499 -127.50 69.05 -60.50, a 1519 108, "
            + "u 1535 110 a 630.0000 7.6884, l 1600 -126.50 69.05 -104.50, l 1600 -116.50 69.05 -104.50, a 1662 110, "
            + "a 1759 111, u 1787 112 a 873.4349 -56.1984, u 1887 113 a 704.7449 1.7583, "
            + "l 1938 -121.50 87.05 -114.50, a 2004 112, l 2021 -118.50 88.05 -103.50, a 2046 113, "
            + "u 2082 115 h 704.7449 90.0000, a 2154 114, u 2293 117 h 704.7449 90.0000, a 2401 118, "
            + "u 2437 119 a 863.9727 24.8529, u 2487 120 a 735.9454 41.3004, l 2509 -126.50 83.05 -114.50, "
            + "u 2546 121 a 712.8750 -4.8035, a 2565 119, l 2574 -131.50 69.05 -97.50, "
            + "u 2597 122 a 760.7858 25.2377, a 2602 120, l 2641 -127.50 74.05 -65.50, "
            + "u 2646 123 a 823.2858 -30.7612, a 2685 121, l 2689 -136.50 69.05 -55.50, "
            + "u 2694 124 a 914.0362 1.6208, a 2706 122";
    private static final Vec3 START_B = new Vec3(-53.5, 69, -121.5);
    private static final String RECORDED_B = "u 23 172 a 1350.0000 -38.3408, u 61 173 a 1612.8750 22.5637, l 115 -42.50 79.05 -121.50, "
            + "u 118 174 a 1503.4349 31.1210, a 131 172, l 150 -43.50 77.05 -129.50, a 152 173, "
            + "l 201 -45.50 77.05 -128.50, a 201 174, a 498 175, u 513 176 h 1528.8989 90.0000, a 618 176, "
            + "a 758 177, u 771 179 a 1376.5651 30.1728, u 820 180 a 1428.1403 -9.3679, l 848 -43.50 77.05 -127.50, "
            + "a 855 178, l 869 -42.50 80.05 -120.50, u 872 181 a 1563.6901 64.9620, a 890 180, "
            + "u 915 182 a 1735.2126 5.8117, l 931 -47.50 69.05 -123.50, a 1009 181, l 1012 -35.50 69.05 -117.50, "
            + "a 1020 182";
    private static final Vec3 START_C = new Vec3(-120.5, 100, -90.5);

    /** {nanos, camera x, y less the eye height, z, player x, y, z}. */
    private static final List<double[]> FRAMES = Collections.synchronizedList(new ArrayList<>());
    private static volatile boolean recording;
    private static boolean hooked;

    private record Step(char type, int ms, String[] args) {
        Vec3 spot() {
            return new Vec3(Double.parseDouble(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]));
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        List<String> failures = new ArrayList<>();
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            try {
                body(ctx, sp, failures);
            } catch (Throwable t) {
                failures.add("scenario threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                recording = false;
                ctx.getInput().releaseKey(o -> o.keyShift);
                setFeature(ctx, false, 100);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave", new Class<?>[]{}, new Object[]{}));
            }
        }
        for (String f : failures) {
            println("FAIL " + f);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        println("PASS");
    }

    private static void body(ClientGameTestContext ctx, TestSingleplayerContext sp, List<String> failures) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            if (!hooked) {
                hooked = true;
                net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES
                        .register(c -> sample(Minecraft.getInstance()));
            }
            Channel channel = ((AccessorConnection) mc.getConnection().getConnection()).testkit$channel();
            channel.eventLoop().execute(() ->
                    channel.pipeline().addBefore("packet_handler", "testkit_drop_uses", new DropUses()));
        });
        sp.getServer().runOnServer(server -> {
            var inventory = server.getPlayerList().getPlayers().get(0).getInventory();
            inventory.setItem(0, skyblock(Items.DIAMOND_SHOVEL, "ASPECT_OF_THE_VOID"));
            inventory.setItem(1, skyblock(Items.IRON_SWORD, "HYPERION"));
        });
        ctx.getInput().holdKey(o -> o.keyShift);
        setFeature(ctx, true, GLIDE_MS);

        chain(ctx, sp, "recorded A", START_A, RECORDED_A, failures);
        chain(ctx, sp, "recorded B", START_B, RECORDED_B, failures);
        // Ten warps east, 8 blocks each, answered one a tick 20 ms after their use.
        StringBuilder ticks = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            int x = i < 5 ? 8 * (i + 1) : 8 * (9 - i);
            ticks.append(i == 0 ? "" : ", ").append(warp(50 * i, i + 1, i < 5 ? -90 : 90, x, i < 5 ? 0 : 6));
        }
        chain(ctx, sp, "one a tick", START_C, ticks.toString(), failures);
        chain(ctx, sp, "three in one tick", START_C, "u 0 1 a -90 9, u 0 2 a -90 9, u 0 3 a -90 9, " + land(20, 8, 0)
                + ", " + land(20, 16, 0) + ", " + land(20, 24, 0) + ", a 21 3, u 100 4 a -90 9, u 100 5 a -90 9, "
                + land(120, 32, 0) + ", " + land(120, 40, 0) + ", a 121 5", failures);

        // Corrections: no glide, no wait, and the next warp glides again from where he then is. At a pace of 300 ms, so
        // that a hitch cannot end the glide before the correction.
        setFeature(ctx, true, 300);
        List<double[]> f = play(ctx, sp, START_C, warp(0, 1, -90, 8, 0) + ", " + warp(150, 2, -90, 16, 0) + ", "
                + warp(300, 3, -90, 24, 0) + ", " + land(350, 12, 0).replace('l', 'c') + ", " + warp(700, 4, -90, 20, 0));
        judgeCorrection("correction mid-chain", f, START_C.add(12, 0, 0), true, failures);
        judgeGlides("warp after a correction", f, START_C.add(12, 0, 0), START_C.add(20, 0, 0), failures);
        f = play(ctx, sp, START_C, "u 0 1 a -90 9, a 40 1, " + land(400, 8, 0).replace('l', 'c'));
        judgeCorrection("correction along a refused use", f, START_C.add(8, 0, 0), false, failures);

        cost(ctx, sp, failures);
    }

    private static String warp(int ms, int sequence, int yaw, int x, int z) {
        return "u " + ms + " " + sequence + " a " + yaw + " 9, " + land(ms + 20, x, z) + ", a " + (ms + 21) + " " + sequence;
    }

    private static String land(int ms, int x, int z) {
        return String.format(Locale.ROOT, "l %d %.2f %.2f %.2f", ms, START_C.x + x, START_C.y + 0.05, START_C.z + z);
    }

    // ---- playing a script -------------------------------------------------------------------------------------

    private static List<Step> parse(String script) {
        List<Step> steps = new ArrayList<>();
        for (String s : script.split(", ")) {
            String[] a = s.split(" ");
            steps.add(new Step(a[0].charAt(0), Integer.parseInt(a[1]), a));
        }
        return steps;
    }

    private static List<double[]> play(ClientGameTestContext ctx, TestSingleplayerContext sp, Vec3 start, String script) {
        List<Step> steps = parse(script);
        List<BlockPos> floor = new ArrayList<>(List.of(BlockPos.containing(start.x, start.y - 0.5, start.z)));
        for (Step s : steps) {
            if (s.type == 'l' || s.type == 'c') {
                floor.add(BlockPos.containing(s.spot().x, s.spot().y - 0.5, s.spot().z));
            }
        }
        sp.getServer().runOnServer(server -> {
            for (BlockPos p : floor) {
                server.overworld().setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
            }
            teleport(server.getPlayerList().getPlayers().get(0), start);
        });
        boolean ready = false;
        for (int t = 0; t < 1200 && !ready; t++) {
            ctx.waitTicks(1);
            ready = ctx.computeOnClient(mc -> mc.player.position().distanceTo(start) < 0.05
                    && floor.stream().allMatch(p -> mc.level.getBlockState(p).is(Blocks.STONE)));
        }
        if (!ready) {
            throw new AssertionError("the landing blocks never reached the client");
        }
        // Past what an earlier script left waiting (2 s) and any glide.
        for (int t = 0; t < 22; t++) {
            ctx.waitTicks(1);
            sleep(100);
        }
        FRAMES.clear();
        recording = true;
        long t0 = System.nanoTime();
        int next = 0;
        int end = steps.get(steps.size() - 1).ms + 400;
        for (long ms = 0; ms < end; ms = (System.nanoTime() - t0) / 1_000_000) {
            while (next < steps.size() && steps.get(next).ms <= ms) {
                fire(ctx, sp, steps.get(next++));
            }
            ctx.waitTicks(1);
            sleep((int) Math.max(0, FRAME_MS - ((System.nanoTime() - t0) / 1_000_000 - ms)));
        }
        recording = false;
        synchronized (FRAMES) {
            return new ArrayList<>(FRAMES);
        }
    }

    private static void fire(ClientGameTestContext ctx, TestSingleplayerContext sp, Step s) {
        if (s.type == 'u') {
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(s.args[3].equals("h") ? 1 : 0);
                mc.getConnection().send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, Integer.parseInt(s.args[2]),
                        Float.parseFloat(s.args[4]), Float.parseFloat(s.args[5])));
            });
            return;
        }
        sp.getServer().runOnServer(server -> {
            var p = server.getPlayerList().getPlayers().get(0);
            if (s.type == 'a') {
                p.connection.send(new ClientboundBlockChangedAckPacket(Integer.parseInt(s.args[2])));
            } else {
                teleport(p, s.spot());
            }
        });
    }

    private static void teleport(net.minecraft.server.level.ServerPlayer p, Vec3 to) {
        p.teleportTo((net.minecraft.server.level.ServerLevel) p.level(), to.x, to.y, to.z,
                Set.of(Relative.Y_ROT, Relative.X_ROT), 0f, 0f, false);
    }

    // ---- judging ----------------------------------------------------------------------------------------------

    private static void chain(ClientGameTestContext ctx, TestSingleplayerContext sp, String name, Vec3 start, String script,
                              List<String> failures) {
        List<double[]> frames = play(ctx, sp, start, script);
        List<Vec3> line = new ArrayList<>(List.of(start));
        for (Step s : parse(script)) {
            if (s.type == 'l') {
                line.add(s.spot());
            }
        }
        double[] way = new double[line.size()];
        for (int i = 1; i < way.length; i++) {
            way[i] = way[i - 1] + line.get(i).distanceTo(line.get(i - 1));
        }
        int landed = 0;
        int seen = 0;
        int piece = 1;
        double at = 0;
        double off = 0;
        double back = 0;
        double jump = 0;
        int jumps = 0;
        int still = 0;
        int behind = 0;
        double longest = 0;
        double leg = 0;
        double[] seenAt = new double[way.length];
        double late = 0;
        Vec3 last = start;
        double slowest = 0;
        double frameSum = 0;
        long lastLanding = 0;
        double arrival = -1;
        double before = 0;
        for (int i = 1; i < frames.size(); i++) {
            double[] f = frames.get(i);
            double ms = (f[0] - frames.get(i - 1)[0]) / 1e6;
            frameSum += ms;
            slowest = Math.max(slowest, ms);
            Vec3 him = new Vec3(f[4], f[5], f[6]);
            int was = landed;
            for (int j = landed + 1; j < way.length; j++) {
                if (him.distanceTo(line.get(j)) < 0.3) {
                    landed = j;
                    seen++;
                    lastLanding = (long) f[0];
                    break;
                }
            }
            if (landed == 0) {
                continue;
            }
            // The spot of the line the camera is on, not before the last frame's. A later piece must fit clearly better: the line
            // crosses itself, and turns so sharply that the piece just left still fits a little.
            Vec3 camera = new Vec3(f[1], f[2], f[3]);
            double nearest = Double.MAX_VALUE;
            double now = at;
            int on = piece;
            for (int j = piece; j <= landed; j++) {
                Vec3 a = line.get(j - 1);
                Vec3 d = line.get(j).subtract(a);
                double len = d.length();
                double t = Math.max(0, Math.min(1, camera.subtract(a).dot(d) / (len * len)));
                double s = way[j - 1] + t * len;
                double miss = camera.distanceTo(a.add(d.scale(t)));
                if (s >= at - OFF_LINE && miss < nearest - 0.06) {
                    nearest = miss;
                    now = s;
                    on = j;
                }
            }
            off = Math.max(off, nearest);
            if (landed != was) {
                leg = way[landed] - at; // the glide sets its pace here and keeps it until the next landing
                Arrays.fill(seenAt, was + 1, landed + 1, f[0]);
            }
            double step = now - at;
            back = Math.min(back, step);
            double allowed = leg * (Math.max(ms, before) + 4) / 100.0 * 1.2 + 0.4;
            if (step > allowed) {
                jumps++;
                jump = Math.max(jump, step);
            }
            if (was > 0 && way[was] - at > 0.5 && camera.distanceTo(last) < 0.001) {
                still++;
            }
            last = camera;
            int ahead = 0;
            for (int j = on; j <= landed; j++) {
                if (way[j] > now + OFF_LINE) {
                    ahead++;
                    late = Math.max(late, (f[0] - seenAt[j]) / 1e6);
                }
            }
            behind = Math.max(behind, ahead);
            longest = Math.max(longest, way[landed] - now);
            if (landed == way.length - 1 && arrival < 0 && camera.distanceTo(him) < 0.1) {
                arrival = (f[0] - lastLanding) / 1e6;
            }
            at = now;
            piece = on;
            before = ms;
        }
        double frame = frameSum / Math.max(1, frames.size() - 1);
        println(String.format(Locale.ROOT, "%s: %d landings (%d seen), %.0f blocks, %d frames of %.1f ms (slowest %.0f); off the "
                + "line %.2f, back %.2f, jumps %d (largest %.1f blocks in a frame), frames standing still on the way %d, at most "
                + "%d landings / %.1f blocks behind, a landing passed within %.0f ms, there %.0f ms after the last landing", name,
                way.length - 1, seen, way[way.length - 1], frames.size(), frame, slowest, off, back, jumps, jump, still, behind,
                longest, late, arrival));
        if (landed < way.length - 1) {
            failures.add(name + ": only landing " + landed + " of " + (way.length - 1) + " reached him - nothing proven");
        }
        if (frame > 30) {
            failures.add(String.format(Locale.ROOT, "%s: frames of %.0f ms are too slow to judge a %d ms glide", name, frame, GLIDE_MS));
        }
        if (off > OFF_LINE) {
            failures.add(String.format(Locale.ROOT, "%s: the camera was %.1f blocks off the line of landings", name, off));
        }
        if (back < -0.1) {
            failures.add(String.format(Locale.ROOT, "%s: the camera went back %.2f blocks", name, -back));
        }
        if (jumps > 0) {
            failures.add(String.format(Locale.ROOT, "%s: %d jump(s), the largest %.1f blocks in one frame", name, jumps, jump));
        }
        if (still > 0) {
            failures.add(name + ": the camera stood still for " + still + " frame(s) in the middle of the way");
        }
        if (late > 2 * GLIDE_MS + slowest) {
            failures.add(String.format(Locale.ROOT, "%s: a landing was still ahead of the camera after %.0f ms", name, late));
        }
        if (arrival < 0 || arrival > GLIDE_MS + 2 * slowest + 10) {
            failures.add(String.format(Locale.ROOT, "%s: the camera arrived %.0f ms after the last landing", name, arrival));
        }
    }

    private static void judgeCorrection(String name, List<double[]> frames, Vec3 to, boolean gliding, List<String> failures) {
        for (int i = 1; i < frames.size(); i++) {
            double[] f = frames.get(i);
            Vec3 him = new Vec3(f[4], f[5], f[6]);
            if (him.distanceTo(to) > 0.3) {
                continue;
            }
            double[] p = frames.get(i - 1);
            double was = new Vec3(p[1], p[2], p[3]).distanceTo(new Vec3(p[4], p[5], p[6]));
            double gap = new Vec3(f[1], f[2], f[3]).distanceTo(him);
            println(String.format(Locale.ROOT, "%s: camera %.2f from him the frame before, %.3f on the corrected frame",
                    name, was, gap));
            if (gliding && was < 1) {
                failures.add(name + ": no glide was running - nothing proven");
            }
            if (gap > 0.1) {
                failures.add(String.format(Locale.ROOT, "%s: the camera was %.2f blocks from him on the corrected frame", name, gap));
            }
            return;
        }
        failures.add(name + ": the correction never reached him");
    }

    private static void judgeGlides(String name, List<double[]> frames, Vec3 from, Vec3 to, List<String> failures) {
        int between = 0;
        for (double[] f : frames) {
            Vec3 camera = new Vec3(f[1], f[2], f[3]);
            if (new Vec3(f[4], f[5], f[6]).distanceTo(to) < 0.3 && camera.distanceTo(to) > 0.5
                    && camera.distanceTo(from) < from.distanceTo(to)) {
                between++;
            }
        }
        println(name + ": " + between + " frames on the way");
        if (between < 3) {
            failures.add(name + ": only " + between + " frame(s) on the way - no glide");
        }
    }

    /** What the camera hook costs a frame, at rest and in the middle of a chain. */
    private static void cost(ClientGameTestContext ctx, TestSingleplayerContext sp, List<String> failures) {
        double rest = ctx.computeOnClient(SmoothChain1225Tests::nanosPerCall);
        play(ctx, sp, START_C, "a 0 0");
        setFeature(ctx, true, 500);
        for (Step s : parse("u 0 1 a -90 9, u 0 2 a -90 9, " + land(0, 8, 0) + ", " + land(0, 16, 0))) {
            fire(ctx, sp, s);
        }
        double gliding = -1;
        for (int t = 0; t < 20 && gliding < 0; t++) {
            ctx.waitTicks(1);
            gliding = ctx.computeOnClient(mc -> mc.player.getX() > START_C.x + 15
                    && ZpewCampaignTests.camera(mc).x < START_C.x + 14 ? nanosPerCall(mc) : -1.0);
        }
        println(String.format(Locale.ROOT, "cost: %.0f ns a frame at rest, %.0f ns gliding", rest, gliding));
        if (gliding < 0) {
            failures.add("cost: no glide to measure");
        }
        if (rest > 3000 || gliding > 3000) {
            failures.add(String.format(Locale.ROOT, "cost: %.0f / %.0f ns a frame", rest, gliding));
        }
    }

    private static double nanosPerCall(Minecraft mc) {
        try {
            MethodHandle hook = MethodHandles.publicLookup().unreflect(Class.forName("com.killer560.hub.smoothtp.SmoothTeleport")
                    .getMethod("cameraPosition", Entity.class, boolean.class, Vec3.class));
            Vec3 eye = mc.player.getEyePosition();
            int calls = 20_000;
            long t0 = System.nanoTime();
            for (int i = 0; i < calls; i++) {
                hook.invoke((Entity) mc.player, false, eye);
            }
            return (System.nanoTime() - t0) / (double) calls;
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    // ---- the client -------------------------------------------------------------------------------------------

    private static final class DropUses extends ChannelOutboundHandlerAdapter {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (msg instanceof ServerboundUseItemPacket) {
                promise.setSuccess();
                return;
            }
            super.write(ctx, msg, promise);
        }
    }

    private static ItemStack skyblock(Item item, String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putInt("ethermerge", 1);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static void setFeature(ClientGameTestContext ctx, boolean on, int durationMs) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setEnabled", on);
            ModUnderTest.set(cfg, "setDurationMs", durationMs);
        });
    }

    private static void sample(Minecraft mc) {
        if (!recording || mc.player == null) {
            return;
        }
        Vec3 c = ZpewCampaignTests.camera(mc);
        FRAMES.add(new double[]{System.nanoTime(), c.x, c.y - mc.player.getEyeHeight(), c.z,
                mc.player.getX(), mc.player.getY(), mc.player.getZ()});
    }

    private static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void println(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
