package dev.testkit.gametest;

import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code 1225-grim-boulder-click}: Auto Boulder's Secret Aura run on GrimAC (default or experimental, by the checkout's config)
 * with no wait of its own: the whole turn in one tick, the chest clicked on the first tick in reach at full speed, the turn round
 * and out on the tick after the click, and back again when the click opened nothing. Played in the four copies of the room's far
 * end that {@link GrimBoulderStep1223Tests} builds, at his 40 ms round trip.
 *
 * <p>Rounds: six speeds from four start yaws, Auto Close Chest off and on (its close leaves on one still tick of the way out);
 * his own use, inventory click, attack and slot swap in the click's tick and in the tick he turns out, and a teleport accept
 * around both; and a chest that opens only on the second click. GrimAC must say nothing.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class GrimBoulderClick1225Tests implements FabricClientGameTest {

    private static final String NAME = "1225-grim-boulder-click";
    private static final String CLOSE = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static final int PING_MS = 40;
    private static final int LATE_PING_MS = 300;
    private static final double REACH = 4.48;
    private static final int[] SPEEDS = {600, 500, 400, 350, 200, 100};

    private final List<String> rows = new ArrayList<>();
    private final List<String> bad = new ArrayList<>();

    /** Where his own action goes. */
    private enum At { CLICK, WAY_OUT, BOTH }

    private static void latency(ClientGameTestContext ctx, int ms) {
        ctx.runOnClient(mc -> {
            Latency.remove();
            Latency.install(ms);
        });
    }

    private static boolean chestClick(Packet<?> p) {
        return p instanceof ServerboundUseItemOnPacket;
    }

    private static boolean inReach(BlockPos chest) {
        return new AABB(chest).distanceToSqr(Minecraft.getInstance().player.getEyePosition()) <= REACH * REACH;
    }

    private static SameTick join(SameTick.Act act, At at, BlockPos chest, BoulderTape tape, long mark) {
        SameTick st = SameTick.start(act, 1, p -> at != At.WAY_OUT && chestClick(p) || at != At.CLICK && GrimBoulderStep1223Tests.runKeys(p), 0, 1);
        if (at == At.WAY_OUT && (act == SameTick.Act.ATTACK || act == SameTick.Act.SWAP)) {
            // Put in at the end of the click's own tick, so it leaves in the next: read from the log, the tape may sample after this.
            st.armedBy(() -> LogTap.since(mark).stream().anyMatch(l -> l.contains("[SecretAura] click sent: kind=chest"))).allow(2);
        } else if (at == At.WAY_OUT) {
            st.armedBy(() -> tape.click >= 0).allow(2);
        } else if (act == SameTick.Act.USE) {
            st.behindFeature().allow(1);
        } else if (act != SameTick.Act.TP) {
            st.armedBy(() -> inReach(chest)).allow(1);
        }
        return st;
    }

    /** One round from {@code z}; {@code act} his own action in it, {@code shut} a chest whose first click opens nothing. */
    private void round(ClientGameTestContext ctx, TestServer server, Scenario scenario, String what, int[] room, double z, float yawOff,
                       int speed, int cooldownMs, boolean talisman, boolean autoClose, SameTick.Act act, At at, boolean shut) {
        BlockPos log = GrimBoulderStep1223Tests.at(room, 15, GrimBoulderStep1223Tests.ROOF, 27);
        BlockPos dir = log.subtract(GrimBoulderStep1223Tests.at(room, 15, GrimBoulderStep1223Tests.ROOF, 26));
        BlockPos chest = GrimBoulderStep1223Tests.at(room, 15, 66, 29);
        String lid = "setblock " + chest.getX() + " " + (chest.getY() + 1) + " " + chest.getZ() + " minecraft:";
        double x0 = log.getX() + 0.5 + (z - 27.5) * dir.getX();
        double z0 = log.getZ() + 0.5 + (z - 27.5) * dir.getZ();
        server.command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.3f", speed / 1000.0));
        server.command("attribute @p minecraft:step_height base set " + (talisman ? "1.0" : "0.6"));
        server.command(lid + (shut ? "stone" : "air"));
        server.command(String.format(Locale.ROOT, "tp @p %.4f %d %.4f %.1f 20", x0, GrimBoulderStep1223Tests.ROOF, z0,
                Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())) + yawOff));
        ctx.waitFor(mc -> mc.player.onGround() && Math.abs(mc.player.getX() - x0) < 0.01 && Math.abs(mc.player.getZ() - z0) < 0.01
                && Math.abs(mc.player.maxUpStep() - (talisman ? 1.0 : 0.6)) < 1e-3, 200);
        ctx.waitTicks(22); // at rest, and the chest's lid down again
        int flags0 = scenario.flags().size();
        long mark = LogTap.mark();
        BoulderTape tape = ctx.computeOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            Object close = ModUnderTest.config(CLOSE);
            ModUnderTest.set(close, "setEnabled", autoClose);
            ModUnderTest.set(close, "setAuto", autoClose);
            return BoulderTape.start(chest, dir, REACH);
        });
        // His E in the click's tick needs the chest's answer after his inventory click: a server window replaces his inventory.
        boolean lateAnswer = act == SameTick.Act.KEY_OPEN_CLICK && at == At.CLICK;
        if (lateAnswer) {
            latency(ctx, LATE_PING_MS);
        }
        SameTick st = act == null ? null : ctx.computeOnClient(mc -> join(act, at, chest, tape, mark));
        int tps = 0;
        double top = -9;
        String gaveUp = null;
        StringBuilder keys = new StringBuilder();
        try {
            ctx.runOnClient(mc -> GrimBoulderStep1223Tests.auto(true, room, cooldownMs));
            for (int t = 1; t <= 300 && tape.end < 0 && gaveUp == null; t++) {
                ctx.waitTick();
                Object[] s = ctx.computeOnClient(mc -> {
                    double r = GrimBoulderStep1223Tests.relZ(room, mc);
                    if (r < 1 && tape.answered >= 0) {
                        try { // on the way out: the live map would file him under the next room here
                            Class.forName(GrimBoulderStep1223Tests.BOULDER).getField("testRoom").set(null, null);
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(e);
                        }
                    }
                    return new Object[]{r, mc.player.getY() - GrimBoulderStep1223Tests.ROOF, mc.options.keyDown.isDown() ? "S"
                            : !mc.options.keyUp.isDown() ? "." : mc.player.isSprinting() ? "W" : "w", tape.ticksSinceClick()};
                });
                keys.append(s[2]);
                top = Math.max(top, (Double) s[1]);
                if (act == SameTick.Act.TP && tape.back < 0 && (Double) s[0] > 18 && tps < 12) {
                    tps++;
                    server.command("execute as @p at @s run tp @s ~ ~ ~ ~ ~");
                }
                if (shut && (Integer) s[3] == 6) {
                    server.command(lid + "air");
                }
                for (String l : LogTap.since(mark)) {
                    if (l.contains("Boulder:") && (l.contains("stopped for this room") || l.contains("opening it by looking at it"))) {
                        gaveUp = l.substring(l.indexOf("Boulder:"));
                    }
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                if (st != null) {
                    st.close();
                }
                tape.stop();
                GrimBoulderStep1223Tests.auto(false, room, cooldownMs);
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
        List<String> problems = new ArrayList<>();
        if (gaveUp != null) {
            problems.add(gaveUp);
        } else if (tape.click < 0 || tape.answered < 0) {
            problems.add("Secret Aura did not take the chest");
        } else if (tape.end < 0) {
            problems.add("he never got out");
        } else if (act == null) {
            String own = tape.waits();
            if (own != null) {
                problems.add(own);
            }
            if (tape.closed < tape.click || tape.closed > tape.end) {
                problems.add("the chest's window was not closed on the way out");
            }
            if (tape.clicks != (shut ? 2 : 1) || shut != tape.back >= 0) {
                problems.add(tape.clicks + " chest click(s), went back for it " + (tape.back >= 0));
            }
        }
        // His inventory lets every key go mid-run, and a teleport moves him: those may slide him onto the log, which he comes back from.
        if (top > 0.01 && act != SameTick.Act.KEY_OPEN_CLICK && act != SameTick.Act.TP) {
            problems.add(String.format(Locale.ROOT, "lifted %.2f over the roof", top));
        }
        if (st != null) {
            // The aura waits out his queued attack (ActionGate); a slot moved between ticks leaves ahead of its use, vanilla's own order; on the way out nothing waits.
            String v = st.verdict(what, at == At.CLICK && act == SameTick.Act.ATTACK);
            if (v != null && !(act == SameTick.Act.KEY_OPEN_CLICK && st.both() > 0)) {
                problems.add(v);
            }
        }
        ctx.waitTicks(10);
        List<String> flags = scenario.flags();
        List<String> mine = flags.subList(Math.min(flags0, flags.size()), flags.size());
        String row = String.format(Locale.ROOT, "%-38s speed %3d step %s rot %3d yaw %4.0f click delay %3d auto close %s: %s, top %.2f, flags %d%s%s keys %s",
                what, speed, talisman ? "1.0" : "0.6", room[2], yawOff, cooldownMs, autoClose ? "on " : "off", tape, top, mine.size(),
                mine.isEmpty() ? "" : " " + mine.get(0).replaceAll("\\s+", " "), st == null ? "" : " [" + st.report() + "]", keys);
        rows.add(row);
        scenario.log("ROW " + row);
        for (String p : problems) {
            bad.add(what + " @" + speed + ": " + p);
            scenario.log("BAD " + what + " @" + speed + ": " + p);
        }
        if (!problems.isEmpty()) {
            for (String l : LogTap.since(mark)) {
                if (l.contains("Boulder:") || l.contains("[SecretAura]")) {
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
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Boulder is cheat-only");
            return;
        }
        Scenario.labelServerAs(GrimBoulderStep1223Tests.DUNGEON_LABEL);
        Scenario.run(ctx, NAME,
                (server, scenario) -> {
                    for (int[] r : GrimBoulderStep1223Tests.ROOMS) {
                        GrimBoulderStep1223Tests.room(ctx, server, r);
                    }
                    BlockPos s = GrimBoulderStep1223Tests.at(GrimBoulderStep1223Tests.ROOMS[0], 15, GrimBoulderStep1223Tests.ROOF, 2);
                    TestMap.on(server).surface(GrimBoulderStep1223Tests.ROOF).survival().clearInventory().give("stick", 1).give("stone", 1)
                            .skyblockSidebar("F7").spawn(s.getX() + 0.5, s.getZ() + 0.5, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(30);
                    rows.clear();
                    bad.clear();
                    PacketWatch.start();
                    ctx.runOnClient(mc -> Latency.install(PING_MS));
                    int[][] rooms = GrimBoulderStep1223Tests.ROOMS;
                    try {
                        float[] yaws = {0, 172, -60, 135};
                        for (int i = 0; i < SPEEDS.length; i++) {
                            for (int k = 0; k < 2; k++) {
                                round(ctx, server, scenario, "run in, click, out", rooms[(i + k) % 4], 0.5 + 0.13 * i, yaws[(i + 2 * k) % 4],
                                        SPEEDS[i], k == 0 ? 50 : 150, (i + k) % 2 == 0, k == 1, null, At.CLICK, false);
                            }
                        }
                        for (int i = 0; i < 3; i++) {
                            round(ctx, server, scenario, "the first click opens nothing", rooms[i], 4.5, 90f * i, SPEEDS[2 * i], 50, i != 1,
                                    i != 2, null, At.CLICK, true);
                        }
                        SameTick.Act[] acts = {SameTick.Act.USE, SameTick.Act.KEY_OPEN_CLICK, SameTick.Act.ATTACK, SameTick.Act.SWAP};
                        for (int speed : new int[]{600, 350}) {
                            for (SameTick.Act a : acts) {
                                for (int z = 21; a == SameTick.Act.ATTACK && z < 27; z++) {
                                    // Something to hit in front of him that never pushes him, living as GrimAC's sprint slowdown wants it.
                                    BlockPos b = GrimBoulderStep1223Tests.at(rooms[0], 15, GrimBoulderStep1223Tests.ROOF, z);
                                    server.command("summon minecraft:armor_stand " + (b.getX() + 0.5) + " " + GrimBoulderStep1223Tests.ROOF + " "
                                            + (b.getZ() + 0.5) + " {NoGravity:1b,Invulnerable:1b}");
                                }
                                for (At at : new At[]{At.CLICK, At.WAY_OUT}) {
                                    round(ctx, server, scenario, "his " + a + (at == At.CLICK ? " in the click's tick" : " in the turn out's tick"),
                                            rooms[0], 12.5, 0, speed, 50, speed == 350, false, a, at, false);
                                }
                                server.command("kill @e[type=minecraft:armor_stand]");
                            }
                            round(ctx, server, scenario, "a teleport every tick", rooms[1], 8.5, 0, speed, 50, speed == 350, false,
                                    SameTick.Act.TP, At.BOTH, false);
                        }
                    } finally {
                        ctx.runOnClient(mc -> {
                            Latency.remove();
                            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"), "setAuraCooldownMs", 150);
                            ModUnderTest.set(ModUnderTest.config(CLOSE), "setAuto", false);
                        });
                        PacketWatch.stop();
                    }
                    scenario.log("BOULDERCLICK GRIM\n" + String.join("\n", rows));
                    if (!bad.isEmpty()) {
                        throw new AssertionError(bad.size() + " bad:\n" + String.join("\n", bad));
                    }
                });
    }
}
