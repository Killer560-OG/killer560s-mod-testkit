package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.ZpewCampaignTests.Station;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.ZpewCampaignTests.*;

/**
 * 1222-zpew-chestclick-*: a sneaking etherwarp right click with the crosshair on a block within reach, so the client
 * sends a block click and its use in one tick. The test server runs Hypixel's rule ({@code dungeon.blockClicks}): a
 * click on a chest goes to the chest and makes no warp.
 * <ul>
 *   <li><b>taken</b>: on a chest. Zero Ping Etherwarp must predict nothing: no pending landing, the camera never leaves
 *       the player, no timeout. (Before the fix it predicted, and the camera sat on the landing until Give Up After.)</li>
 *   <li><b>control</b>: the same click on stone still warps, and is predicted in the tick its use left, with the camera on
 *       the landing by the next frame: no tick added.</li>
 *   <li><b>sametick</b>: a hotbar swap and the chest click in one client tick, on the wire; GrimAC judges (default and
 *       experimental).</li>
 *   <li><b>airuse</b>: only the click's own second half is left alone. Nothing is sent: the mod's two send taps are fed a
 *       lone block click on the chest (an aura's) and a use, in both tap orders. With the heard look in the air the use is
 *       a right click in the air and stays predicted; with it on the chest the use is left alone.</li>
 *   <li><b>1222-zpew-flick</b>: he turns and right clicks before a movement packet reports the new look. The server warps
 *       a click on a block along the look it heard ({@code dungeon.blockCasts}) and one in the air along the use's own;
 *       the prediction must be the server's landing both times.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewChestClick1222Tests implements FabricClientGameTest {

    private static final String RC = "util.RightClick";
    /** The clicked block: three east of his start, on the floor, 3.1 from the sneaking eye. */
    private static final int BX = X0 + 3;
    private static final Vec3 AIM = new Vec3(BX + 0.5, Y + 0.3, Z0 + 0.5);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Mod.has("BuildVariant") && !Mod.isCheat()) {
            Scenario.skipped("1222-zpew-chestclick", "Zero Ping Etherwarp is cheat-only");
            return;
        }
        AssertionError first = null;
        for (Runnable r : new Runnable[]{() -> taken(ctx), () -> control(ctx), () -> sameTick(ctx), () -> airUse(ctx),
                () -> flick(ctx)}) {
            try {
                r.run();
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static List<Station> lane(String... setup) {
        return List.of(new Station("zpcc", 4, List.of(setup), null, 0, 0, true, ""));
    }

    /** The mod's count of uses it left alone because a block took the click; -1 on a jar without it. */
    private static long takenByBlock(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) Mod.staticCall(ZP, "takenByBlock")).longValue();
            } catch (Throwable t) {
                return -1L;
            }
        });
    }

    private static long zpTick() {
        return ((Number) Mod.field(ZP, "clientTick")).longValue();
    }

    private static long sentTick(Object prediction) {
        try {
            Method m = prediction.getClass().getDeclaredMethod("sentTick");
            m.setAccessible(true);
            return ((Number) m.invoke(prediction)).longValue();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** {pending, camera to the player's eye, camera to the newest landing's eye (-1 none), its sentTick, ZPEW's tick}. */
    private static double[] sample(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            List<Object> pend = pendingRecords();
            Vec3 cam = camera(mc);
            double toLanding = -1;
            double sent = -1;
            if (!pend.isEmpty()) {
                Object last = pend.get(pend.size() - 1);
                Vec3 l = landingOf(last);
                toLanding = cam.distanceTo(new Vec3(l.x, l.y + mc.player.getEyeHeight(), l.z));
                sent = sentTick(last);
            }
            return new double[]{pend.size(), cam.distanceTo(playerEye(mc)), toLanding, sent, zpTick()};
        });
    }

    /**
     * The captured play packets by client tick (client_tick_end closes a tick), as "on/use/swap" counts per tick. A
     * right click on a block leaves as the main hand's block click, its use, then the off hand's block click.
     */
    private static List<int[]> wireTicks(StringBuilder text) {
        List<int[]> ticks = new ArrayList<>();
        int[] cur = new int[3];
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            String t = s.type();
            if (t.equals("minecraft:use_item_on")) {
                cur[0]++;
                text.append(" ON");
            } else if (t.equals("minecraft:use_item")) {
                cur[1]++;
                text.append(" USE");
            } else if (t.equals("minecraft:set_carried_item")) {
                cur[2]++;
                text.append(" SWAP");
            } else if (t.equals("minecraft:client_tick_end")) {
                if (cur[0] + cur[1] + cur[2] > 0) {
                    ticks.add(cur);
                    text.append(" |");
                }
                cur = new int[3];
            }
        }
        if (cur[0] + cur[1] + cur[2] > 0) {
            ticks.add(cur);
        }
        return ticks;
    }

    /** Hypixel's block clicks on, and him sneaking at the start of the lane, looking east and level. */
    private static void arm(ClientGameTestContext ctx, TestServer server, Hx hx, int latencyMs) {
        hx.call("dungeon.blockClicks", "on", true);
        latency(ctx, latencyMs);
        ctx.getInput().holdKey(o -> o.keyShift);
        tpTo(ctx, server, name(ctx), X0 + 0.5, Y, Z0 + 0.5, true);
        ctx.waitTicks(10);
    }

    /** Turns to the block and lets the server hear the look: the click that follows is no flick. */
    private static void aimAtBlock(ClientGameTestContext ctx) {
        float[] a = ctx.computeOnClient(mc -> aim(mc.player.position().add(0, 1.27, 0), AIM));
        look(ctx, a[0], a[1]);
        ctx.waitTicks(3);
    }

    private static void flick(ClientGameTestContext ctx) {
        // A stone 12 east (out of reach) and one 3 east, a block south, within reach: nothing stands in either ray.
        Vec3 far = new Vec3(X0 + 12.5, Y + 0.5, Z0 + 0.5);
        Vec3 near = new Vec3(BX + 0.5, Y + 0.3, Z0 + 1.5);
        Scenario.run(ctx, "1222-zpew-flick", (server, scenario) -> buildStations(server,
                lane(sb(X0 + 12, Y, Z0, "stone"), sb(BX, Y, Z0 + 1, "stone"))), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                hx.call("dungeon.blockCasts", "on", true);
                for (boolean onBlock : new boolean[]{true, false}) {
                    String what = onBlock ? "onto a block in reach" : "into the air";
                    arm(ctx, server, hx, 0);
                    Vec3 heardAt = onBlock ? far : near;
                    Vec3 clickAt = onBlock ? near : far;
                    float[] h = ctx.computeOnClient(mc -> aim(mc.player.position().add(0, 1.27, 0), heardAt));
                    look(ctx, h[0], h[1]);
                    ctx.waitTicks(3);
                    long p0 = num(ctx, "predictions");
                    long h0 = num(ctx, "hits");
                    long m0 = num(ctx, "misses");
                    JsonObject s0 = stats(hx);
                    // One client task and no tick between: the click leaves before a movement packet tells this look.
                    boolean heardFirst = ctx.computeOnClient(mc -> {
                        float[] was = (float[]) Mod.staticCall(RC, "heardLook");
                        WireCapture.start();
                        float[] a = aim(mc.player.position().add(0, 1.27, 0), clickAt);
                        mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(a[0] - mc.player.getYRot()));
                        mc.player.setXRot(a[1]);
                        return was != null && Math.abs(net.minecraft.util.Mth.wrapDegrees(was[0] - h[0])) < 0.01f
                                && Math.abs(was[1] - h[1]) < 0.01f;
                    });
                    ctx.getInput().pressKey(o -> o.keyUse);
                    ctx.waitTicks(20);
                    ctx.runOnClient(mc -> WireCapture.stop());
                    StringBuilder wire = new StringBuilder();
                    List<int[]> ticks = wireTicks(wire);
                    JsonObject s1 = stats(hx);
                    long preds = num(ctx, "predictions") - p0;
                    long hits = num(ctx, "hits") - h0;
                    long misses = num(ctx, "misses") - m0;
                    int warps = s1.get("etherwarps").getAsInt() - s0.get("etherwarps").getAsInt();
                    int fromBlock = s1.get("warpsFromBlock").getAsInt() - s0.get("warpsFromBlock").getAsInt();
                    Vec3 landed = ctx.computeOnClient(mc -> mc.player.position());
                    boolean atFar = Math.hypot(landed.x - far.x, landed.z - far.z) < 0.6;
                    scenario.log("flick " + what + ": wire" + wire + "; server warps " + warps + " (" + fromBlock
                            + " from the block half), he stands at " + fmt(landed) + "; zpew predictions " + preds + " hits " + hits
                            + " misses " + misses);
                    check(heardFirst, "nothing tested: the server had not heard the first look before the flick");
                    check(ticks.size() == 1 && ticks.get(0)[1] == 1 && ticks.get(0)[0] >= 1 == onBlock,
                            "nothing tested: the right click " + what + " was not that on the wire:" + wire);
                    // Both flicks end on the far stone: the look heard before the block click, the look of the use in the air.
                    check(warps == 1 && fromBlock == (onBlock ? 1 : 0) && atFar, "nothing tested: the server made " + warps
                            + " warp(s), " + fromBlock + " from the block half, and he stands at " + fmt(landed));
                    if (preds != 1 || hits != 1 || misses != 0) {
                        problems.add("flick " + what + ": predictions " + preds + " hits " + hits + " misses " + misses
                                + ", expected one prediction and one hit");
                    }
                }
            } finally {
                stop(ctx, hx);
            }
            check(problems.isEmpty(), problems.toString());
        });
    }

    /** The teardown ends the ability emulation, and the block clicks with it. */
    private static void stop(ClientGameTestContext ctx, Hx hx) {
        ctx.runOnClient(mc -> WireCapture.stop());
        tearDown(ctx, hx);
    }

    private static void taken(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1222-zpew-chestclick-taken", (server, scenario) -> buildStations(server, lane(sb(BX, Y, Z0, "chest"))),
                (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                arm(ctx, server, hx, 0);
                aimAtBlock(ctx);
                long p0 = num(ctx, "predictions");
                long t0 = num(ctx, "timeouts");
                long f0 = num(ctx, "cameraFrames");
                long k0 = takenByBlock(ctx);
                int pos0 = POSITIONS.get();
                JsonObject s0 = stats(hx);
                ctx.runOnClient(mc -> WireCapture.start());
                ctx.getInput().pressKey(o -> o.keyUse);
                int pendingTicks = 0;
                double camMax = 0;
                StringBuilder trace = new StringBuilder();
                for (int t = 0; t < 30; t++) {
                    ctx.waitTicks(1);
                    double[] s = sample(ctx);
                    if (s[0] > 0) {
                        pendingTicks++;
                    }
                    camMax = Math.max(camMax, s[1]);
                    trace.append(String.format(Locale.ROOT, " %d:%.0f/%.2f", t, s[0], s[1]));
                }
                ctx.runOnClient(mc -> WireCapture.stop());
                StringBuilder wire = new StringBuilder();
                List<int[]> ticks = wireTicks(wire);
                JsonObject s1 = stats(hx);
                long preds = num(ctx, "predictions") - p0;
                long timeouts = num(ctx, "timeouts") - t0;
                long frames = num(ctx, "cameraFrames") - f0;
                long k1 = takenByBlock(ctx);
                int clicksTaken = s1.get("clicksTaken").getAsInt() - s0.get("clicksTaken").getAsInt();
                int usesTaken = s1.get("usesTaken").getAsInt() - s0.get("usesTaken").getAsInt();
                int warps = s1.get("etherwarps").getAsInt() - s0.get("etherwarps").getAsInt();
                scenario.log(String.format(Locale.ROOT, "chest click: wire%s; server took %d click(s) and %d use(s), %d warp(s), "
                                + "%d position packet(s); zpew predictions %+d timeouts %+d camera frames %+d takenByBlock %d -> %d; "
                                + "pending %d tick(s), camera up to %.2f from his eye; tick:pending/camera%s", wire, clicksTaken,
                        usesTaken, warps, POSITIONS.get() - pos0, preds, timeouts, frames, k0, k1, pendingTicks, camMax, trace));
                // the click reached the server as a block click and its use, and the chest took it: else nothing was tested
                check(ticks.size() == 1 && ticks.get(0)[0] >= 1 && ticks.get(0)[1] == 1,
                        "nothing tested: the right click was not a block click and its use in one tick:" + wire);
                check(clicksTaken == 1 && usesTaken == 1 && warps == 0 && POSITIONS.get() == pos0,
                        "nothing tested: the server did not give the click to the chest (took " + clicksTaken + " click(s), "
                                + usesTaken + " use(s), " + warps + " warp(s))");
                if (preds != 0) {
                    problems.add(preds + " warp(s) predicted for a right click the chest took");
                }
                if (pendingTicks != 0 || camMax > 0.5) {
                    problems.add(String.format(Locale.ROOT, "the camera left the player: a landing was pending for %d tick(s), "
                            + "camera up to %.2f blocks from his eye", pendingTicks, camMax));
                }
                if (timeouts != 0 || frames != 0) {
                    problems.add("a prediction timed out (" + timeouts + ") or the camera was drawn from one (" + frames + " frame(s))");
                }
                if (k1 - k0 != 1) {
                    problems.add("takenByBlock went " + k0 + " -> " + k1 + ", expected one use left alone for the chest");
                }
            } finally {
                stop(ctx, hx);
            }
            check(problems.isEmpty(), "chest click: " + problems);
        });
    }

    private static void control(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1222-zpew-chestclick-control", (server, scenario) -> buildStations(server, lane(sb(BX, Y, Z0, "stone"))),
                (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                arm(ctx, server, hx, 300);
                aimAtBlock(ctx);
                long p0 = num(ctx, "predictions");
                long h0 = num(ctx, "hits");
                long m0 = num(ctx, "misses");
                long t0 = num(ctx, "timeouts");
                long k0 = takenByBlock(ctx);
                JsonObject s0 = stats(hx);
                long[] useTick = {-1};
                ctx.runOnClient(mc -> {
                    PacketTrace.tap = p -> {
                        if (p.type().id().getPath().equals("use_item")) {
                            useTick[0] = zpTick();
                        }
                    };
                    WireCapture.start();
                });
                ctx.getInput().holdKey(o -> o.keyUse); // one tick: let go once the frame after that tick is sampled
                long predictedAt = -1;
                int camOffset = -1;
                double camAtUse = -1;
                StringBuilder trace = new StringBuilder();
                for (int t = 0; t < 40; t++) {
                    ctx.waitTicks(1);
                    double[] s = sample(ctx);
                    if (t == 0) {
                        ctx.getInput().releaseKey(o -> o.keyUse);
                    }
                    trace.append(String.format(Locale.ROOT, " %d:%.0f/%.2f", t, s[0], s[2]));
                    if (s[0] > 0 && predictedAt < 0) {
                        predictedAt = (long) s[3];
                    }
                    // ticks from the use's own tick to the first frame drawn on the landing (0 = the frame after that tick)
                    if (useTick[0] >= 0 && camOffset < 0 && s[2] >= 0 && s[2] < 0.5) {
                        camOffset = (int) (s[4] - 1 - useTick[0]);
                        camAtUse = s[2];
                    }
                }
                ctx.runOnClient(mc -> {
                    WireCapture.stop();
                    PacketTrace.tap = null;
                });
                StringBuilder wire = new StringBuilder();
                List<int[]> ticks = wireTicks(wire);
                JsonObject s1 = stats(hx);
                long preds = num(ctx, "predictions") - p0;
                long hits = num(ctx, "hits") - h0;
                long misses = num(ctx, "misses") - m0;
                long timeouts = num(ctx, "timeouts") - t0;
                long k1 = takenByBlock(ctx);
                int warps = s1.get("etherwarps").getAsInt() - s0.get("etherwarps").getAsInt();
                int clicksTaken = s1.get("clicksTaken").getAsInt() - s0.get("clicksTaken").getAsInt();
                double endCam = ctx.computeOnClient(mc -> camera(mc).distanceTo(playerEye(mc)));
                scenario.log(String.format(Locale.ROOT, "stone click: wire%s; use left in zpew tick %d, predicted in tick %d, "
                                + "camera on the landing %d tick(s) after the use's own (%.2f off); zpew predictions %+d hits %+d "
                                + "misses %+d timeouts %+d takenByBlock %d -> %d; server warps %+d, clicks taken %+d; end camera "
                                + "%.2f from his eye; tick:pending/cameraToLanding%s", wire, useTick[0], predictedAt, camOffset,
                        camAtUse, preds, hits, misses, timeouts, k0, k1, warps, clicksTaken, endCam, trace));
                check(ticks.size() == 1 && ticks.get(0)[0] >= 1 && ticks.get(0)[1] == 1,
                        "nothing tested: the right click was not a block click and its use in one tick:" + wire);
                check(warps == 1 && clicksTaken == 0, "nothing tested: the server did not warp from the click on stone (" + warps
                        + " warp(s), " + clicksTaken + " click(s) taken)");
                if (preds != 1 || hits != 1 || misses != 0 || timeouts != 0) {
                    problems.add("predictions " + preds + " hits " + hits + " misses " + misses + " timeouts " + timeouts
                            + ", expected one prediction and one hit");
                }
                if (predictedAt != useTick[0]) {
                    problems.add("predicted in zpew tick " + predictedAt + ", the use left in tick " + useTick[0]);
                }
                if (camOffset != 0) {
                    problems.add("the camera reached the landing " + camOffset + " tick(s) after the use's own tick, expected 0");
                }
                if (endCam > 0.5) {
                    problems.add(String.format(Locale.ROOT, "the camera ended %.2f blocks from his eye", endCam));
                }
                if (k1 > k0) {
                    problems.add("takenByBlock counted the click on stone (" + k0 + " -> " + k1 + ")");
                }
            } finally {
                stop(ctx, hx);
            }
            check(problems.isEmpty(), "stone click: " + problems);
        });
    }

    private static void sameTick(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1222-zpew-chestclick-sametick", (server, scenario) -> buildStations(server, lane(sb(BX, Y, Z0, "chest"))),
                (server, scenario) -> {
            Hx hx = null;
            try {
                hx = setUp(ctx, 4);
                arm(ctx, server, hx, 0);
                hx.give(1, aotv(4));
                aimAtBlock(ctx);
                ctx.waitTicks(5);
                long p0 = num(ctx, "predictions");
                long k0 = takenByBlock(ctx);
                int pos0 = POSITIONS.get();
                JsonObject s0 = stats(hx);
                ctx.runOnClient(mc -> {
                    WireCapture.start();
                    mc.player.getInventory().setSelectedSlot(1);
                });
                ctx.getInput().pressKey(o -> o.keyUse);
                ctx.waitTicks(25);
                ctx.runOnClient(mc -> WireCapture.stop());
                StringBuilder wire = new StringBuilder();
                List<int[]> ticks = wireTicks(wire);
                JsonObject s1 = stats(hx);
                long preds = num(ctx, "predictions") - p0;
                long k1 = takenByBlock(ctx);
                int clicksTaken = s1.get("clicksTaken").getAsInt() - s0.get("clicksTaken").getAsInt();
                int warps = s1.get("etherwarps").getAsInt() - s0.get("etherwarps").getAsInt();
                scenario.log("chest click + swap in one tick: wire" + wire + "; server took " + clicksTaken + " click(s), " + warps
                        + " warp(s), " + (POSITIONS.get() - pos0) + " position packet(s); zpew predictions " + preds
                        + ", takenByBlock " + k0 + " -> " + k1);
                boolean together = false;
                for (int[] t : ticks) {
                    together |= t[0] >= 1 && t[1] == 1 && t[2] == 1;
                }
                check(together, "the hotbar swap, the block click and its use never went out in one tick:" + wire);
                check(clicksTaken == 1 && warps == 0, "nothing tested: the server did not give the click to the chest (took "
                        + clicksTaken + " click(s), " + warps + " warp(s))");
                check(preds == 0, preds + " warp(s) predicted for a right click the chest took");
                check(k1 - k0 == 1, "takenByBlock went " + k0 + " -> " + k1 + ", expected one use left alone for the chest");
            } finally {
                stop(ctx, hx);
            }
        });
    }

    /**
     * Feeds the mod's two send taps a lone block click on the chest and then a use at his look, twice: the right click
     * model's tap first, then Zero Ping Etherwarp's first. Nothing is sent. {predictions, takenByBlock} gained per order.
     */
    private static long[] feedTaps(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            long[] out = new long[4];
            for (int order = 0; order < 2; order++) {
                long p0 = ((Number) Mod.staticCall(ZP, "predictions")).longValue();
                long k0 = ((Number) Mod.staticCall(ZP, "takenByBlock")).longValue();
                Mod.staticCall(RC, "onUseOn", mc.player, new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
                        new BlockHitResult(new Vec3(BX + 0.5, Y + 0.875, Z0 + 0.5), Direction.UP, new BlockPos(BX, Y, Z0), false), 0));
                ServerboundUseItemPacket use = new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, mc.player.getYRot(),
                        mc.player.getXRot());
                if (order == 0) {
                    Mod.staticCall(RC, "onUse", mc.player, use);
                }
                Mod.staticCall(ZP, "onPacketSent", use);
                if (order == 1) {
                    Mod.staticCall(RC, "onUse", mc.player, use);
                }
                out[2 * order] = ((Number) Mod.staticCall(ZP, "predictions")).longValue() - p0;
                out[2 * order + 1] = ((Number) Mod.staticCall(ZP, "takenByBlock")).longValue() - k0;
            }
            return out;
        });
    }

    private static void airUse(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1222-zpew-chestclick-airuse", (server, scenario) -> buildStations(server,
                lane(sb(BX, Y, Z0, "chest"), sb(X0 + 12, Y + 1, Z0, "stone"))), (server, scenario) -> {
            Hx hx = null;
            try {
                hx = setUp(ctx, 4);
                arm(ctx, server, hx, 0);
                ctx.runOnClient(mc -> Mod.set(ZP_CFG, "setChain", false)); // each fed use is cast from where he stands
                // East and level: the ray passes over the chest, nothing within 4.5 of the eye; the stone 12 east is the landing.
                long[] air = feedTaps(ctx);
                ctx.waitTicks(30); // nothing was sent: the two predictions end at Give Up After
                aimAtBlock(ctx);
                long[] chest = feedTaps(ctx);
                scenario.log(String.format(Locale.ROOT, "lone click on the chest, then a use (model's tap first / zpew's first), "
                                + "predictions/takenByBlock gained: heard look in the air %d/%d and %d/%d, heard look on the chest "
                                + "%d/%d and %d/%d", air[0], air[1], air[2], air[3], chest[0], chest[1], chest[2], chest[3]));
                check(air[0] == 1 && air[1] == 0 && air[2] == 1 && air[3] == 0, "a right click in the air in the tick of another "
                        + "click on a chest was not predicted (predictions/takenByBlock " + air[0] + "/" + air[1] + " and " + air[2]
                        + "/" + air[3] + ", expected 1/0 in both tap orders)");
                check(chest[0] == 0 && chest[1] == 1 && chest[2] == 0 && chest[3] == 1, "the use paired with the click on the "
                        + "chest was predicted (predictions/takenByBlock " + chest[0] + "/" + chest[1] + " and " + chest[2] + "/"
                        + chest[3] + ", expected 0/1 in both tap orders)");
            } finally {
                ctx.runOnClient(mc -> Mod.staticCall(RC, "reset"));
                stop(ctx, hx);
            }
        });
    }
}
