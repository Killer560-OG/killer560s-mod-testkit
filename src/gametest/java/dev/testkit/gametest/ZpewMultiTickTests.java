package dev.testkit.gametest;

import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.KeyMapping;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 1027-zpewmt-* - several etherwarps in ONE client tick (killer560, 2026-10-27: "did you find a way to get multiple ether
 * warps done in a single tick?"). Zero Ping Etherwarp's cheat-only Warps Per Tick turns one right click into N use packets
 * in the same tick at the same look; the testkit's server (hx/dungeon/HxAbilities, a MODEL of Hypixel's etherwarp, not
 * Hypixel) casts each from where the one before put him, so a flat lane with the look on the floor 8 ahead moves him 8 N.
 *
 * <p>Every shot proves the feature acted before anything is quoted: the use packets are recorded as they leave with the
 * client tick they left in (all N must be in one tick, the same yaw/pitch, rising sequence numbers), the server's own
 * etherwarp counter must go up by N, the client must receive N position packets at 8, 16, ... 8N, and he must end 8N
 * ahead. GrimAC must say nothing (Scenario.run). Controls: two vanilla clicks queued in one tick with Warps Per Tick 1 (a
 * vanilla client's own way of sending two uses in a tick: {@code while (keyUse.consumeClick()) startUseItem()}), a burst
 * that runs off the end of its floor (the warp that would land nowhere is not sent), and the legit jar (nothing extra).
 * Coordinates of their own (X -7600), so no other scenario shares the lanes.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewMultiTickTests implements FabricClientGameTest {

    static final String ZP = ZpewCampaignTests.ZP;
    static final String ZP_CFG = ZpewCampaignTests.ZP_CFG;
    static final int Y = 151;
    static final int X0 = -7600;
    static final int Z0 = -7600;
    static final int STEP = 8;
    static final int[] LATENCIES = {0, 50, 150, 300};
    static final int[] COUNTS = {2, 3, 5, 10};
    /** The lane whose floor ends 16 blocks in. */
    static final int SHORT_LANE = 3;

    /** Client ticks, counted at START_CLIENT_TICK (a use sent in a tick carries that tick's number). */
    static final AtomicLong TICK = new AtomicLong();
    static boolean tickHooked;
    /** use_item packets as they leave: tick, sequence, yaw, pitch. */
    record Use(long tick, int seq, float yaw, float pitch) {
    }
    static final List<Use> USES = Collections.synchronizedList(new ArrayList<>());
    /** Movement packets carrying a rotation, as they leave: tick, yaw, pitch. */
    static final List<float[]> ROTS = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!cheatJar(ctx)) {
            Scenario.skipped("1225-zpew-own-one", "Zero Ping Etherwarp is cheat-only (mod menufix-1102)");
            return;
        }
        AssertionError first = null;
        List<Runnable> cases = new ArrayList<>();
        cases.add(() -> own(ctx, "1225-zpew-own-one", null));
        for (dev.testkit.gametest.SameTick.Act act : List.of(dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.CLICK, dev.testkit.gametest.SameTick.Act.ATTACK,
                dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.TP)) {
            cases.add(() -> own(ctx, "1225-zpew-own-same-" + act.name().toLowerCase(Locale.ROOT), act));
        }
        for (Runnable r : cases) {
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

    /**
     * His own etherwarp is one use a click, also with a saved config that still asks for the removed Warps Per Tick 20,
     * Aimed Warps and Manual source and with no Blink bank: by right click and by Left Click Etherwarp, counted on the wire.
     * {@code act}: his other action in the same tick as the right click (the same-tick rule).
     */
    static void own(ClientGameTestContext ctx, String name, dev.testkit.gametest.SameTick.Act act) {
        Scenario.run(ctx, name, (server, scenario) -> build(server), (server, scenario) -> {
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            boolean use = act == dev.testkit.gametest.SameTick.Act.USE;
            boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
            try {
                hx = ZpewCampaignTests.setUp(ctx, 4);
                hx.give(0, ZpewCampaignTests.aotv(4));
                hx.give(1, ZpewCampaignTests.aotv(4));
                hookTicks(ctx);
                String who = ZpewCampaignTests.name(ctx);
                oldManualConfig(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                oneTick = use;
                ownTpOk = tp;
                int shared = 0;
                // a teleport case presses 0, 1 or 2 ticks behind the /tp, so some accept shares the use's tick
                for (int rep = 0; rep < (tp ? 6 : 3); rep++) {
                    int behind = rep % 3;
                    Runnable fire = act == null ? () -> ctx.getInput().pressKey(o -> o.keyUse)
                            : tp ? () -> {
                                server.command("execute as " + who + " at @s run tp @s ~ ~ ~");
                                ctx.waitTicks(behind);
                                ctx.getInput().pressKey(o -> o.keyUse);
                            } : () -> ZpewCampaignTests.atTickStart = () -> withClick(act);
                    ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
                    problems.addAll(shot(ctx, server, hx, scenario, who, 0, name + " right click " + rep, 1, fire,
                            use ? 2 : 1, use ? 2 : 1));
                    ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
                    if (act != null && sharedTick(dev.testkit.harness.WireCapture.snapshot(), act)) {
                        shared++;
                    }
                }
                if (act != null) {
                    scenario.log(name + ": " + shared + " client tick(s) carried the use and his " + act);
                    if (shared < (tp ? 1 : 3)) {
                        problems.add("only " + shared + " tick(s) carried the use and his " + act + " (nothing tested)");
                    }
                } else {
                    ctx.runOnClient(mc -> Mod.set("leftclickew.LeftClickEtherwarpConfig", "setEnabled", true));
                    for (int rep = 0; rep < 2; rep++) {
                        problems.addAll(shot(ctx, server, hx, scenario, who, 0, name + " left click " + rep, 2,
                                () -> ctx.getInput().pressKey(o -> o.keyAttack), 1, 1));
                    }
                }
            } finally {
                oneTick = false;
                ownTpOk = false;
                ctx.runOnClient(mc -> {
                    Mod.set("leftclickew.LeftClickEtherwarpConfig", "setEnabled", false);
                    multiWarps(false);
                });
                ZpewCampaignTests.tearDown(ctx, hx);
            }
            if (!problems.isEmpty()) {
                throw new AssertionError(name + ": " + problems);
            }
        });
    }

    /**
     * At START of a tick: his other action, then the use click, both handled by this tick's handleKeybinds. A container click
     * is on his inventory, opened and closed again in place (the use key does nothing under a screen).
     */
    private static void withClick(dev.testkit.gametest.SameTick.Act act) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var use = mc.options.keyUse.getDefaultKey();
        switch (act) {
            case USE -> KeyMapping.click(use);
            case ATTACK -> KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            case SWAP -> mc.player.getInventory().setSelectedSlot(mc.player.getInventory().getSelectedSlot() == 0 ? 1 : 0);
            case CLICK -> {
                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                var menu = mc.player.containerMenu;
                mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                        net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                dev.testkit.compat.McCompat.setScreen(mc, null);
                mc.options.keyShift.setDown(true); // opening the screen released it
            }
            default -> throw new IllegalArgumentException(act.name());
        }
        KeyMapping.click(use);
    }

    /** Whether one client tick on the wire holds the use and his other action. */
    private static boolean sharedTick(List<dev.testkit.harness.WireCapture.Sent> wire, dev.testkit.gametest.SameTick.Act act) {
        int uses = 0;
        boolean other = false;
        for (dev.testkit.harness.WireCapture.Sent x : wire) {
            String t = x.type();
            if (t.equals("minecraft:client_tick_end")) {
                uses = 0;
                other = false;
                continue;
            }
            uses += t.equals("minecraft:use_item") ? 1 : 0;
            other |= switch (act) {
                case ATTACK -> t.contains("swing") || t.contains("punch") || t.contains("attack");
                case SWAP -> t.equals("minecraft:set_carried_item");
                case CLICK -> t.equals("minecraft:container_click");
                case TP -> t.equals("minecraft:accept_teleportation");
                default -> false;
            };
            if (act == dev.testkit.gametest.SameTick.Act.USE ? uses > 1 : uses > 0 && other) {
                return true;
            }
        }
        return false;
    }

    /** {@link #shot}: every use belongs to one tick (two clicks of his own). */
    static boolean oneTick;

    /** Loads a saved config that still holds the removed keys; the next save must drop them. */
    private static void oldManualConfig(ClientGameTestContext ctx) {
        String bad = ctx.computeOnClient(mc -> {
            multiWarps(true);
            Mod.call(Mod.cfg(ZP_CFG), "save");
            try {
                java.nio.file.Path file = (java.nio.file.Path) dev.testkit.gametest.ModUnderTest.staticCall(
                        "com.killer560.hub.util.ModPaths", "config", new Class<?>[]{String.class},
                        new Object[]{"killer560smod-zpew.json"});
                com.google.gson.JsonObject o = com.google.gson.JsonParser
                        .parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
                o.addProperty("warpsPerTick", 20);
                o.addProperty("aimedWarps", true);
                o.getAsJsonObject("multiWarpsFor").addProperty("MANUAL", true);
                java.nio.file.Files.writeString(file, o.toString());
                Mod.staticCall(ZP_CFG, "load");
                boolean multi = (Boolean) Mod.call(Mod.cfg(ZP_CFG), "isMultiWarps");
                Mod.call(Mod.cfg(ZP_CFG), "save");
                String saved = java.nio.file.Files.readString(file);
                return multi && !saved.contains("warpsPerTick") && !saved.contains("aimedWarps") ? ""
                        : "old config: Multi Warps " + multi + ", saved as " + saved;
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        if (!bad.isEmpty()) {
            throw new AssertionError(bad);
        }
    }


    /** Waits (max 6 s) for Blink Charge's bank to refill to 20 and be covered; returns the bank. */
    static long fillBank(ClientGameTestContext ctx) {
        for (int i = 0; i < 240; i++) {
            boolean ok = ctx.computeOnClient(mc -> ((Number) Mod.staticCall("blink.BlinkCharge", "banked")).longValue() >= 20
                    && Boolean.TRUE.equals(Mod.staticCall("blink.BlinkCharge", "shotCovered")));
            if (ok) {
                break;
            }
            ctx.waitTicks(1);
        }
        // A bank GrimAC has not covered yet is not spent (BlinkCharge.splitTick): count it as none.
        return ctx.computeOnClient(mc -> Boolean.TRUE.equals(Mod.staticCall("blink.BlinkCharge", "shotCovered"))
                ? ((Number) Mod.staticCall("blink.BlinkCharge", "banked")).longValue() : 0L);
    }

    /** Moves on the wire that carry a look (rot / pos_rot). */
    static int countLooks(List<dev.testkit.harness.WireCapture.Sent> wire) {
        int n = 0;
        for (dev.testkit.harness.WireCapture.Sent x : wire) {
            n += x.type().startsWith("minecraft:move_player") && x.type().contains("rot") ? 1 : 0;
        }
        return n;
    }

    /** Chat lines the mod said for a Tick Split that fell back (ZeroPingEtherwarp.fallbackLines). */
    /** Whether the jar under test says the Tick Split fallback chat line at all (ticksplit-nowork-1121). */
    static boolean hasFallbackLine() {
        return java.util.Arrays.stream(Mod.cls("zpew.ZeroPingEtherwarp").getDeclaredFields())
                .anyMatch(f -> f.getName().equals("fallbackLines"));
    }

    /** Fallback chat lines said so far; 0 on a jar without the line (it then fails "expected exactly 1"). */
    static long fallbackLines(ClientGameTestContext ctx) {
        return !hasFallbackLine() ? 0 : ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.Ap3RuntimeTests.staticField(
                "com.killer560.hub.zpew.ZeroPingEtherwarp", "fallbackLines")).longValue());
    }

    static long splitShort(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.Ap3RuntimeTests.staticField(
                "com.killer560.hub.zpew.ZeroPingEtherwarp", "splitShort")).longValue());
    }

    /**
     * Tick Split on the wire: each use must be closed by a {@code client_tick_end} before the next use (its own GrimAC
     * tick). Adds a problem when {@code want} uses were not each in a tick of their own.
     * @return a short form, "U r T | U r T | ..." (U use, r move with a look, p move without, T tick end, A accept)
     */
    static String splitWire(List<dev.testkit.harness.WireCapture.Sent> wire, int want, int wantAlone, List<String> problems,
                            String label) {
        StringBuilder b = new StringBuilder();
        int uses = 0;
        int alone = 0;
        boolean open = false;
        for (dev.testkit.harness.WireCapture.Sent x : wire) {
            String t = x.type();
            if (t.equals("minecraft:use_item")) {
                uses++;
                open = true;
                b.append(uses == 1 ? "U" : " | U");
            } else if (t.equals("minecraft:client_tick_end")) {
                if (open) {
                    alone++;
                }
                open = false;
                b.append(" T");
            } else if (t.startsWith("minecraft:move_player")) {
                b.append(t.contains("rot") ? " r" : " p");
            } else if (t.equals("minecraft:accept_teleportation")) {
                b.append(" A");
            } else if (t.equals("minecraft:set_carried_item")) {
                b.append(" S");
            }
        }
        if (uses != want || wantAlone >= 0 && alone != wantAlone) {
            problems.add(label + ": " + uses + " use(s) on the wire, " + alone + " closed by a tick end before the next use, "
                    + "expected " + want + " and " + wantAlone + " | " + b);
        }
        String s = b.toString();
        return s.length() > 400 ? s.substring(0, 400) + " ..." : s;
    }

    /** Tick Split must never flag: logs GrimAC's lines by check and returns a problem per line. */
    static List<String> noFlags(Scenario scenario, String name, long gapMs) {
        // gapMs >= 0 (the Blink Charge variant): the owner accepts a TimerLimit ONLY from a lag spike of 900 ms or more in the
        // middle of a Blink Hold (killer560 2026-11-04, "Keep holding"). The case measured the longest stretch the server or
        // the client stood still (GapMeter); a TimerLimit counts as that exception only if that gap was >= 900 ms, and the
        // measured gap is logged. Every other line, and a TimerLimit without the proof, fails the case.
        boolean proven = gapMs >= 900;
        List<String> other = new ArrayList<>();
        java.util.Map<String, Integer> byCheck = new java.util.TreeMap<>();
        for (String f : scenario.flags()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("failed ([A-Za-z]+)").matcher(f);
            String check = m.find() ? m.group(1) : "?";
            byCheck.merge(check, 1, Integer::sum);
            if (proven && check.equals("TimerLimit")) {
                scenario.log(name + ": TimerLimit accepted, measured stall " + gapMs + " ms (>= 900, the owner's lag-spike exception)");
                continue;
            }
            other.add(name + ": GrimAC " + f);
        }
        System.out.println("[mwtick] " + name + ": GrimAC lines by check " + byCheck);
        scenario.log(name + ": GrimAC lines by check " + byCheck + " (Tick Split may not flag)"
                + (gapMs >= 0 ? "; longest server/client stall " + gapMs + " ms" : ""));
        return other;
    }

    /**
     * Longest gap between two server ping packets reaching the client while a bank case ran: the proof of a lag spike (a
     * GrimAC server pings every tick, so a gap of 900 ms or more is a stall the Blink Hold sat through).
     */
    public static final class GapMeter {
        private volatile long last = System.currentTimeMillis();
        private volatile long max;
        private final java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = PacketTrace.inTap;

        public GapMeter() {
            PacketTrace.inTap = p -> {
                if (p instanceof net.minecraft.network.protocol.common.ClientboundPingPacket) {
                    long now = System.currentTimeMillis();
                    max = Math.max(max, now - last);
                    last = now;
                }
                if (prev != null) {
                    prev.accept(p);
                }
            };
        }

        public long stop() {
            PacketTrace.inTap = prev;
            return Math.max(max, System.currentTimeMillis() - last);
        }
    }


    static void build(TestServer server) {
        TestMap.on(server).platform(X0, Y - 1, Z0, 4).catchFloor(120).survival().clearInventory()
                .spawn(X0 + 0.5, Z0 + 0.5, -90f).build();
        server.command(String.format(Locale.ROOT, "forceload add %d %d %d %d", X0 - 4, Z0 - 3, X0 + 100, Z0 + 74));
        for (int lane = 0; lane <= SHORT_LANE; lane++) {
            int z = Z0 + 10 * lane;
            int end = lane == SHORT_LANE ? X0 + 16 : X0 + 96;
            server.command(String.format(Locale.ROOT, "testkit fill %d %d %d %d %d %d minecraft:air", X0 - 3, Y, z - 3,
                    X0 + 100, Y + 6, z + 3));
            server.command(String.format(Locale.ROOT, "testkit fill %d %d %d %d %d %d minecraft:stone", X0 - 3, Y - 1,
                    z - 2, end, Y - 1, z + 2));
            if (lane == SHORT_LANE) {
                // The world is random (no level seed): natural terrain past the floor's end can sit in the 9-degree ray of
                // the extra warps, and a warp that lands on it is a real warp (zpewmt50-1202: a hill 65 in made 5 uses).
                server.command(String.format(Locale.ROOT, "testkit fill %d %d %d %d %d %d minecraft:air", end + 1, Y - 16,
                        z - 3, X0 + 100, Y - 1, z + 3));
            }
        }
        // The floor for different-look bursts (ZpewLooksTests): 16 x 24 at Z0 + 50.
        server.command(String.format(Locale.ROOT, "testkit fill %d %d %d %d %d %d minecraft:air", X0 - 4, Y, SQ_Z - 4,
                X0 + 14, Y + 6, SQ_Z + 22));
        server.command(String.format(Locale.ROOT, "testkit fill %d %d %d %d %d %d minecraft:stone", X0 - 3, Y - 1,
                SQ_Z - 3, X0 + 12, Y - 1, SQ_Z + 20));
        server.command("effect give @a minecraft:resistance infinite 255 true");
        server.command("effect give @a minecraft:fire_resistance infinite 0 true");
        server.sync(120);
    }

    /** The different-look square's start row (feet at X0 + 0.5, SQ_Z + 0.5). */
    static final int SQ_Z = Z0 + 50;

    static void hookTicks(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (!tickHooked) {
                tickHooked = true;
                // counted at the tick END: the mod replays a held-back click at the next tick START, ahead of a START hook
                ClientTickEvents.END_CLIENT_TICK.register(client -> TICK.incrementAndGet());
            }
            PacketTrace.tap = p -> {
                if (p instanceof ServerboundUseItemPacket u) {
                    USES.add(new Use(TICK.get(), dev.testkit.compat.McPackets.useItemSequence(u), dev.testkit.compat.McPackets.useItemYRot(u),
                            dev.testkit.compat.McPackets.useItemXRot(u)));
                } else if (p instanceof ServerboundMovePlayerPacket m && m.hasRotation()) {
                    ROTS.add(new float[]{TICK.get(), m.getYRot(0), m.getXRot(0)});
                }
            };
        });
    }


    /** The Multi Warps switch over Warps Per Tick and Aimed Warps (mod doc-menu-1101); a jar from before it has none. */
    static void multiWarps(boolean on) {
        Object c = Mod.cfg(ZP_CFG);
        boolean has = false;
        for (java.lang.reflect.Method m : c.getClass().getMethods()) {
            has |= m.getName().equals("setMultiWarps");
        }
        if (has) {
            Mod.call(c, "setMultiWarps", on);
        }
    }

    /** At START of the next tick, {@code n} vanilla clicks of the use key: handleKeybinds turns each into a use, this tick. */
    static Runnable clicks(int n) {
        return () -> ZpewCampaignTests.atTickStart = () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            for (int i = 0; i < n; i++) {
                KeyMapping.click(mc.options.keyUse.getDefaultKey()); // fresh test options: the bound key is the default
            }
        };
    }

    static boolean cheatJar(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return Mod.cls("BuildVariant").getField("CHEAT_FEATURES_ENABLED").getBoolean(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("BuildVariant not readable: " + e);
            }
        });
    }

    /** Landing x offsets a shot expects when they are not one step apart ("ground in the ray"); null = even steps. */
    static double[] landings;

    /** Set by 1111-mwtick-wpt-tp: the server's own teleport before each burst is not a warp. */
    static boolean ownTpOk;

    static List<String> shot(ClientGameTestContext ctx, TestServer server, Hx hx, Scenario scenario, String who, int lat,
                             String label, int lane, Runnable fire, int expectUses, int expectWarps) {
        final int step = STEP;
        final int expectTicks = oneTick ? 1 : expectUses;
        List<String> problems = new ArrayList<>();
        int z = Z0 + 10 * lane;
        ZpewCampaignTests.tpTo(ctx, server, who, X0 + 0.5, Y, z + 0.5, true);
        float[] a = ZpewCampaignTests.aim(new Vec3(X0 + 0.5, Y + 1.27, z + 0.5), new Vec3(X0 + step + 0.5, Y, z + 0.5));
        ZpewCampaignTests.look(ctx, a[0], a[1]);
        ctx.waitTicks(3);
        ZpewCampaignTests.Counters c0 = ZpewCampaignTests.counters(ctx, hx);
        ctx.runOnClient(mc -> {
            USES.clear();
            ROTS.clear();
        });
        ZpewCampaignTests.captureStart(ctx);
        fire.run();
        ctx.waitTicks(30 + lat / 25 + 2 * expectWarps);
        ZpewCampaignTests.captureStop(ctx);
        ZpewCampaignTests.Counters c1 = ZpewCampaignTests.counters(ctx, hx);
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        double endCam = ctx.computeOnClient(mc -> ZpewCampaignTests.camera(mc).distanceTo(ZpewCampaignTests.playerEye(mc)));
        List<Use> uses;
        synchronized (USES) {
            uses = new ArrayList<>(USES);
        }
        List<float[]> rots;
        synchronized (ROTS) {
            rots = new ArrayList<>(ROTS);
        }
        List<Vec3> tps;
        synchronized (ZpewCampaignTests.TELEPORTS) {
            tps = new ArrayList<>(ZpewCampaignTests.TELEPORTS);
        }
        // The tp variant's own teleport (in place, or off the lane) is not a warp: drop it and allow a ZPEW miss for it.
        int setbacks = 0;
        if (ownTpOk) {
            for (int k = tps.size() - 1; k >= 0; k--) {
                double prevX = k == 0 ? X0 + 0.5 : tps.get(k - 1).x;
                double dx = tps.get(k).x - X0;
                if (Math.abs(tps.get(k).x - prevX) < 0.01 || dx < 0 || dx > step * expectWarps + 0.51) {
                    tps.remove(k);
                    setbacks++;
                }
            }
        }
        // 26.2 only: after a burst the client settles 0.05 onto the floor (y 151.05 -> 151.00) and the server answers with
        // ONE in-place teleport (same x/z, |dy| <= 0.1) AFTER the last landing. It is the server's re-sync, not a warp (the
        // mod sent every use, every warp hit, GrimAC silent): dropped only when it is exactly the one extra last packet.
        int np = tps.size();
        if (np == expectWarps + 1 && np > 1) {
            Vec3 a1 = tps.get(np - 2);
            Vec3 b1 = tps.get(np - 1);
            if (Math.abs(a1.x - b1.x) < 0.01 && Math.abs(a1.z - b1.z) < 0.01 && Math.abs(a1.y - b1.y) <= 0.1) {
                tps.remove(np - 1);
                scenario.log(label + ": dropped one in-place re-sync teleport after the last landing (dy "
                        + String.format(Locale.ROOT, "%.2f", b1.y - a1.y) + ")");
            }
        }
        TreeSet<Long> ticks = new TreeSet<>();
        boolean sameLook = true;
        boolean seqRising = true;
        for (int i = 0; i < uses.size(); i++) {
            ticks.add(uses.get(i).tick());
            if (i > 0) {
                sameLook &= uses.get(i).yaw() == uses.get(0).yaw() && uses.get(i).pitch() == uses.get(0).pitch();
                seqRising &= uses.get(i).seq() > uses.get(i - 1).seq();
            }
        }
        // The movement packet of the uses' tick (if it carried a rotation) must report the uses' look: BadPacketsJ's rule.
        String rotLine = "no rotation packet in the uses' tick";
        if (!uses.isEmpty()) {
            for (float[] r : rots) {
                if ((long) r[0] == uses.get(0).tick()) {
                    rotLine = String.format(Locale.ROOT, "rotation in that tick %.4f/%.4f (%s)", r[1], r[2],
                            r[1] == uses.get(0).yaw() && r[2] == uses.get(0).pitch() ? "same" : "DIFFERENT");
                    if (!(r[1] == uses.get(0).yaw() && r[2] == uses.get(0).pitch())) {
                        problems.add(label + ": the tick's rotation differs from the uses'");
                    }
                }
            }
        }
        StringBuilder landed = new StringBuilder();
        for (Vec3 t : tps) {
            landed.append(String.format(Locale.ROOT, " %.1f", t.x - X0));
        }
        int warps = c1.warps() - c0.warps();
        String line = String.format(Locale.ROOT, "%s: %d use(s) in %d tick(s) %s, same look %s, seq rising %s, %s;"
                        + " server warps %d (emu misses %d); position packets at x+[%s ]; zpew p%d h%d m%d t%d nl%d;"
                        + " end x+%.2f, end cam-vs-eye %.3f; max uses in one tick ever %d", label, uses.size(), ticks.size(),
                ticks, sameLook, seqRising, rotLine, warps, c1.emuMisses() - c0.emuMisses(), landed,
                c1.preds() - c0.preds(), c1.hits() - c0.hits(), c1.misses() - c0.misses(), c1.timeouts() - c0.timeouts(),
                c1.noLanding() - c0.noLanding(), end.x - X0, endCam, ZpewCampaignTests.num(ctx, "maxUsesInOneTick"));
        scenario.log(line);
        // Asserted in this order: it acted (uses, server warps, distance) before anything about cleanliness.
        if (uses.size() != expectUses) {
            problems.add(label + ": expected " + expectUses + " use(s), sent " + uses.size() + " | " + line);
        }
        if (ticks.size() != expectTicks) {
            problems.add(label + ": the uses went in " + ticks.size() + " tick(s), expected " + expectTicks + " | " + line);
        }
        if (!sameLook || !seqRising) {
            problems.add(label + ": look changed or sequence not rising | " + line);
        }
        if (warps != expectWarps || (setbacks == 0 && c1.hits() - c0.hits() != expectWarps) || c1.misses() - c0.misses() > setbacks
                || c1.timeouts() != c0.timeouts()) {
            problems.add(label + ": expected " + expectWarps + " server warp(s) all predicted | " + line);
        }
        if (tps.size() != expectWarps) {
            problems.add(label + ": " + tps.size() + " position packet(s), expected " + expectWarps + " | " + line);
        } else {
            for (int k = 0; k < tps.size(); k++) {
                double want = landings != null ? landings[k] : step * (k + 1) + 0.5;
                if (Math.abs(tps.get(k).x - (X0 + want)) > 0.01) {
                    problems.add(label + ": warp " + (k + 1) + " landed at x+" + (tps.get(k).x - X0) + ", expected x+"
                            + want + " (not cast from the previous landing) | " + line);
                }
            }
        }
        double wantEnd = landings != null ? landings[landings.length - 1] : step * expectWarps + 0.5;
        if (Math.abs(end.x - (X0 + wantEnd)) > 0.01 || endCam > 0.05) {
            problems.add(label + ": ended at x+" + (end.x - X0) + " cam-vs-eye " + endCam + " | " + line);
        }
        return problems;
    }



    static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
