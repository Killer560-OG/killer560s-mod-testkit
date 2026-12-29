package dev.testkit.gametest;

import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code 1223-grim-boulder-step}: Auto Boulder's Secret Aura run on GrimAC (default or experimental, by the checkout's config)
 * with step height 1.0, the Autostep Talisman's. Four copies of the room's far end (roof, log, iron bars, chest), one per
 * rotation, stand at the real room's height, and {@code AutoBoulder.testRoom} makes the auto play the whole room there: the
 * run in, the stop in front of the log, the real Secret Aura's chest click and the run out, at his 40 ms round trip.
 *
 * <p>Rounds: six speeds from four spots (one a step from the log, out of a standstill); from on top of the log, as he was
 * lifted; step height 0.6 as before; and the braking tick shared with his own use, inventory click, attack, slot swap and a
 * teleport accept. A round passes when Secret Aura's own click went out on the chest, his feet never left the roof and he got
 * out again; GrimAC must say nothing.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class GrimBoulderStep1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-grim-boulder-step";
    static final String BOULDER = "com.killer560.hub.autopuzzles.AutoBoulder";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    private static final int PING_MS = 40;
    private static final int LATE_PING_MS = 300;
    static final int ROOF = 69;
    /** {clay x, clay z, degrees}: PuzzleCoords keeps y, so the rooms stand at Boulder's own height. */
    static final int[][] ROOMS = {{-900, -900, 0}, {-800, -900, 90}, {-900, -800, 180}, {-800, -800, 270}};
    private static final int[] SPEEDS = {600, 500, 400, 315, 200, 100};

    private final List<String> rows = new ArrayList<>();
    private final List<String> bad = new ArrayList<>();

    static BlockPos at(int[] room, int x, int y, int z) {
        return (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{x, y, z, room});
    }

    private static String box(int[] room, int x1, int y1, int z1, int x2, int y2, int z2) {
        BlockPos a = at(room, x1, y1, z1);
        BlockPos b = at(room, x2, y2, z2);
        return Math.min(a.getX(), b.getX()) + " " + y1 + " " + Math.min(a.getZ(), b.getZ()) + " " + Math.max(a.getX(), b.getX()) + " "
                + y2 + " " + Math.max(a.getZ(), b.getZ());
    }

    /** New chunks each: the client goes on ticking meanwhile, or experimental GrimAC flags NegativeTimer and sets him back for good. */
    static void room(ClientGameTestContext ctx, TestServer server, int[] r) {
        BlockPos chest = at(r, 15, 66, 29);
        server.command("testkit fill " + box(r, 8, 64, -8, 22, 76, 32) + " minecraft:air");
        server.command("testkit fill " + box(r, 9, 68, -8, 21, 68, 27) + " minecraft:barrier");
        server.command("testkit fill " + box(r, 9, 65, 28, 21, 65, 31) + " minecraft:stone");
        server.command("testkit fill " + box(r, 9, 69, 27, 21, 69, 27) + " minecraft:oak_log");
        server.command("fill " + box(r, 9, 70, 27, 21, 73, 27) + " minecraft:iron_bars");
        server.command("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
        server.sync(90, ctx::waitTick);
    }

    /** Relative z of his feet (27.0 is the log's near face), from the room's own axis. */
    static double relZ(int[] room, Minecraft mc) {
        BlockPos log = at(room, 15, ROOF, 27);
        BlockPos dir = log.subtract(at(room, 15, ROOF, 26));
        return 27.5 - (log.getX() + 0.5 - mc.player.getX()) * dir.getX() - (log.getZ() + 0.5 - mc.player.getZ()) * dir.getZ();
    }

    /** The run's own packets: its movement keys and sprint. */
    static boolean runKeys(Packet<?> p) {
        return p instanceof ServerboundPlayerInputPacket || p instanceof ServerboundPlayerCommandPacket;
    }

    static void auto(boolean on, int[] room, int cooldownMs) {
        try {
            Class.forName(BOULDER).getField("testRoom").set(null, on ? room : null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        Object cheat = ModUnderTest.config(CHEAT);
        ModUnderTest.set(cheat, "setAuraCooldownMs", cooldownMs);
        ModUnderTest.set(cheat, "setAuraChests", true);
        ModUnderTest.set(cheat, "setAuraRange", 4.5);
        ModUnderTest.set(cheat, "setSecretAuraEnabled", on);
        Object cfg = ModUnderTest.config(AUTO);
        ModUnderTest.set(cfg, "setAutoPuzzlesMasterEnabled", on);
        ModUnderTest.set(cfg, "setAutoBoulderEnabled", on);
        if (!on) {
            ModUnderTest.staticCall(BOULDER, "levelChanged", new Class<?>[0], new Object[0]);
            ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset", new Class<?>[]{String.class},
                    new Object[]{"testkit round"});
        }
    }

    private static void latency(ClientGameTestContext ctx, int ms) {
        ctx.runOnClient(mc -> {
            Latency.remove();
            Latency.install(ms);
        });
    }

    /** One round. {@code feet} is where he starts (the roof, or 1 up on the log); {@code act} his own action around the brake. */
    private void round(ClientGameTestContext ctx, TestServer server, Scenario scenario, String what, int[] room, double z, int up,
                       float yawOff, int speed, int cooldownMs, boolean talisman, SameTick.Act act) {
        BlockPos log = at(room, 15, ROOF, 27);
        BlockPos dir = log.subtract(at(room, 15, ROOF, 26));
        double x0 = log.getX() + 0.5 + (z - 27.5) * dir.getX();
        double z0 = log.getZ() + 0.5 + (z - 27.5) * dir.getZ();
        double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())) + yawOff;
        server.command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.3f", speed / 1000.0));
        server.command("attribute @p minecraft:step_height base set " + (talisman ? "1.0" : "0.6"));
        server.command(String.format(Locale.ROOT, "tp @p %.4f %d %.4f %.1f 20", x0, ROOF + up, z0, yaw));
        ctx.waitFor(mc -> mc.player.onGround() && Math.abs(mc.player.getX() - x0) < 0.01 && Math.abs(mc.player.getZ() - z0) < 0.01
                && Math.abs(mc.player.maxUpStep() - (talisman ? 1.0 : 0.6)) < 1e-3, 200);
        ctx.waitTicks(22); // at rest, and the chest's lid down again
        int flags0 = scenario.flags().size();
        int uses0 = PacketWatch.totalUses();
        long mark = LogTap.mark();
        // His E in the braking tick needs the chest's answer after his inventory click: a server window replaces his inventory.
        boolean lateAnswer = act == SameTick.Act.KEY_OPEN_CLICK;
        if (lateAnswer) {
            latency(ctx, LATE_PING_MS);
        }
        SameTick st = act == null ? null : SameTick.start(act, 1, GrimBoulderStep1223Tests::runKeys, 0, 1)
                .armedBy(act == SameTick.Act.KEY_OPEN_CLICK // the server has just heard the brake: his screen lets that key go
                        ? () -> Minecraft.getInstance().player.input.keyPresses.backward()
                        : () -> relZ(room, Minecraft.getInstance()) > 21);
        if (st != null) {
            st.allow(14);
        }
        int chest = -1;
        int end = -1;
        boolean[] taken = {false};
        int tps = 0;
        double top = -9;
        double nearest = 99;
        String gaveUp = null;
        String how = "";
        StringBuilder keys = new StringBuilder();
        try {
            ctx.runOnClient(mc -> auto(true, room, cooldownMs));
            for (int t = 1; t <= 260 && end < 0 && gaveUp == null; t++) {
                ctx.waitTick();
                Object[] s = ctx.computeOnClient(mc -> {
                    double r = relZ(room, mc);
                    if (r < 1 && taken[0]) {
                        try { // on the way out: the live map would file him under the next room here
                            Class.forName(BOULDER).getField("testRoom").set(null, null);
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(e);
                        }
                    }
                    String k = mc.options.keyDown.isDown() ? "S" : !mc.options.keyUp.isDown() ? "." : mc.player.isSprinting() ? "W" : "w";
                    return new Object[]{r, mc.player.getY() - ROOF, k};
                });
                keys.append(s[2]);
                top = Math.max(top, (Double) s[1]);
                nearest = Math.min(nearest, 26.7 - (Double) s[0]);
                if (act == SameTick.Act.TP && chest < 0 && (Double) s[0] > 18 && tps < 8) {
                    tps++;
                    server.command("execute as @p at @s run tp @s ~ ~ ~ ~ ~");
                }
                List<String> lines = LogTap.since(mark);
                for (String l : lines) {
                    int i = l.indexOf("Boulder:");
                    if (i < 0) {
                        continue;
                    }
                    if (chest < 0 && l.contains("Boulder: chest ") && l.contains(" taken ")) {
                        chest = t;
                        taken[0] = true;
                        how = l.substring(i);
                    }
                    if (l.contains("stopped for this room") || l.contains("opening it by looking at it")) {
                        gaveUp = l.substring(i);
                    }
                    if (l.contains("Boulder: finished")) {
                        end = t;
                    }
                }
            }
        } finally {
            if (st != null) {
                st.close();
            }
            ctx.runOnClient(mc -> {
                auto(false, room, cooldownMs);
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keySprint.setDown(false);
                if (dev.testkit.compat.McCompat.screen(mc) != null) {
                    mc.player.closeContainer();
                }
            });
            if (lateAnswer) {
                latency(ctx, PING_MS);
            }
        }
        int uses = PacketWatch.totalUses() - uses0;
        List<String> problems = new ArrayList<>();
        if (gaveUp != null) {
            problems.add(gaveUp);
        } else if (chest < 0 || !how.contains("Secret Aura took the chest") || uses < 1) {
            problems.add("Secret Aura did not take the chest (" + how + ", " + uses + " use(s) on the wire)");
        } else if (end < 0) {
            problems.add("he never got out");
        }
        // His inventory lets every key go mid-run, and a teleport moves him: those may slide him onto the log, which he comes back from.
        if (up == 0 && top > 0.01 && act != SameTick.Act.KEY_OPEN_CLICK && act != SameTick.Act.TP) {
            problems.add(String.format(Locale.ROOT, "lifted %.2f over the roof", top));
        }
        if (st != null) {
            String v = st.verdict(what, false);
            if (v != null && !(act == SameTick.Act.KEY_OPEN_CLICK && st.both() > 0)) {
                problems.add(v);
            }
        }
        ctx.waitTicks(10);
        List<String> flags = scenario.flags();
        List<String> mine = flags.subList(Math.min(flags0, flags.size()), flags.size());
        String row = String.format(Locale.ROOT, "%-34s speed %3d step %s rot %3d from z %.2f cooldown %3d: chest %3d, out %3d ticks, top %.2f, "
                        + "nearest the log %.3f, uses %d, flags %d%s%s keys %s", what, speed, talisman ? "1.0" : "0.6", room[2], z, cooldownMs, chest,
                end, top, nearest, uses, mine.size(), mine.isEmpty() ? "" : " " + mine.get(0).replaceAll("\\s+", " "),
                st == null ? "" : " [" + st.both() + " shared tick(s)]", keys);
        rows.add(row);
        scenario.log("ROW " + row);
        for (String p : problems) {
            bad.add(what + " @" + speed + ": " + p);
            scenario.log("BAD " + what + " @" + speed + ": " + p);
        }
        if (!problems.isEmpty()) {
            for (String l : LogTap.since(mark)) {
                if (l.contains("Boulder:")) {
                    scenario.log("  " + l);
                }
            }
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        try {
            Class.forName(BOULDER).getField("testRoom");
        } catch (ReflectiveOperationException e) {
            Scenario.skipped(NAME, "this jar has no AutoBoulder.testRoom (before boulder-stepup-1223)");
            return;
        }
        Scenario.labelServerAs(DUNGEON_LABEL);
        Scenario.run(ctx, NAME,
                (server, scenario) -> {
                    for (int[] r : ROOMS) {
                        room(ctx, server, r);
                    }
                    BlockPos s = at(ROOMS[0], 15, ROOF, 2);
                    TestMap.on(server).surface(ROOF).survival().clearInventory().give("stick", 1).give("stone", 1)
                            .skyblockSidebar("F7").spawn(s.getX() + 0.5, s.getZ() + 0.5, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(30);
                    rows.clear();
                    bad.clear();
                    PacketWatch.start();
                    ctx.runOnClient(mc -> Latency.install(PING_MS));
                    try {
                        double[] from = {0.5, 8.3, 19.4, 25.4};
                        float[] yaws = {0, 172, -60, 25};
                        for (int i = 0; i < SPEEDS.length; i++) {
                            for (int k = 0; k < from.length; k++) {
                                round(ctx, server, scenario, k == 3 ? "a step from the log, from rest" : "run in",
                                        ROOMS[(i + k) % 4], from[k] + 0.13 * i, 0, yaws[k], SPEEDS[i], k % 2 == 0 ? 50 : 150, true, null);
                            }
                        }
                        for (int i = 0; i < 3; i++) {
                            round(ctx, server, scenario, "from on top of the log", ROOMS[i], i == 1 ? 26.75 : 27.13, 1, i * 60f,
                                    SPEEDS[i * 2], 50, i != 2, null);
                        }
                        for (int i = 0; i < SPEEDS.length; i++) {
                            round(ctx, server, scenario, "no talisman", ROOMS[i % 4], 0.5, 0, 0, SPEEDS[i], 50, false, null);
                        }
                        SameTick.Act[] acts = {SameTick.Act.USE, SameTick.Act.KEY_OPEN_CLICK, SameTick.Act.ATTACK, SameTick.Act.SWAP,
                                SameTick.Act.TP};
                        for (SameTick.Act a : acts) {
                            for (int speed : new int[]{600, 315}) {
                                for (int z = 21; a == SameTick.Act.ATTACK && z < 27; z++) {
                                    // Something to hit all along the brake that never pushes him. Living: GrimAC wants a sprinting
                                    // hit on anything else to slow him, and the game's own client does not.
                                    BlockPos b = at(ROOMS[0], 15, ROOF, z);
                                    server.command("summon minecraft:armor_stand " + (b.getX() + 0.5) + " " + ROOF + " " + (b.getZ() + 0.5)
                                            + " {NoGravity:1b,Invulnerable:1b}");
                                }
                                round(ctx, server, scenario, "his " + a + " in the braking tick", ROOMS[0], 12.5, 0, 0, speed, 50, true, a);
                                server.command("kill @e[type=minecraft:armor_stand]");
                            }
                        }
                    } finally {
                        ctx.runOnClient(mc -> {
                            Latency.remove();
                            ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraCooldownMs", 150);
                        });
                        PacketWatch.stop();
                    }
                    scenario.log("BOULDERSTEP GRIM\n" + String.join("\n", rows));
                    if (!bad.isEmpty()) {
                        throw new AssertionError(bad.size() + " bad:\n" + String.join("\n", bad));
                    }
                });
    }
}
