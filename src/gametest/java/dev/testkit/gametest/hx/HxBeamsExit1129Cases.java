package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for the Creeper Beams exit (mod beams-exit-1129, cheat jar): in the tick Auto Creeper Beams' melee
 * sends its last hit ({@code AutoBeams.meleeClick}, START, before the map's executor), the next trip is handed to
 * {@code ClearExecutor.clearPath} (one etherwarp, 10 blocks along a flat floor), as Dungeon Autopilot now does from the
 * puzzle's end. Survival, so the tap does not break the lantern. Five legs, each from a server teleport back to the start.
 * The wire (client tick numbers): the warp's use_item (AOTV in hand) goes 1 or 2 ticks after the hit's dig, never in the
 * dig's own tick (GrimAC experimental PacketOrderI), and GrimAC (default and experimental checkouts) says nothing.
 * <ul>
 *   <li>1129-hx-beamsexit-same-&lt;idle|use|dig|swap|tp&gt;: his right click, his left click on the lantern, a hotbar
 *       scroll or the server's teleport accept in the hit's and the warp's ticks; both on the wire.</li>
 *   <li>1129-hx-beamsexit-same-twice: the path handed over twice in the hit tick (a second run of the feature): one warp
 *       per leg.</li>
 * </ul>
 * Names: 1129-hx-beamsexit-same-idle, 1129-hx-beamsexit-same-use, 1129-hx-beamsexit-same-dig,
 * 1129-hx-beamsexit-same-swap, 1129-hx-beamsexit-same-tp, 1129-hx-beamsexit-same-twice.
 */
final class HxBeamsExit1129Cases {

    private static final String CE = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String BEAMS = "com.killer560.hub.autopuzzles.AutoBeams";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final int AOTV_SLOT = 2;
    private static final Identifier PHASE = Identifier.fromNamespaceAndPath("testkit", "beamsexit_hit");

    private static boolean hooked;
    private static volatile int tickNo;
    /** The leg's path, handed over in the tick the hit goes; null once handed (or between legs). */
    private static volatile List<Object> pending;
    private static volatile BlockPos lantern;
    private static volatile boolean twice;
    private static volatile int hitTick;
    /** Inside the hook's meleeClick call: a dig on the wire now is the hit's. */
    private static volatile boolean hitting;
    private static volatile int digTick;
    private static volatile int useTick;
    private static volatile int usesAfterDig;

    private HxBeamsExit1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "tp", "twice", "usebare"}) {
            s.test("1129-hx-beamsexit-same-" + a, c -> same(c, a));
        }
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        // After the mod's tick counter, before its default-phase handlers (ClearExecutor's START): where Auto Puzzles runs.
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(
                Identifier.fromNamespaceAndPath("killer560smod", "client_tick_count"), PHASE);
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(PHASE, mc -> {
            int t = ++tickNo;
            List<Object> path = pending;
            if (path == null || mc.player == null) {
                return;
            }
            hitting = true;
            boolean sent = (Boolean) ModUnderTest.staticCall(BEAMS, "meleeClick",
                    new Class<?>[]{net.minecraft.client.Minecraft.class, net.minecraft.client.player.LocalPlayer.class,
                            BlockPos.class}, new Object[]{mc, mc.player, lantern});
            hitting = false;
            if (!sent) {
                return;
            }
            pending = null;
            hitTick = t;
            // Dungeon Autopilot owns the executor while it travels (the Interactive Map itself is off here).
            ModUnderTest.staticCall(CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{true});
            ModUnderTest.staticCall(CE, "clearPath", new Class<?>[]{List.class, Runnable.class}, new Object[]{path, null});
            if (twice) {
                ModUnderTest.staticCall(CE, "clearPath", new Class<?>[]{List.class, Runnable.class},
                        new Object[]{new ArrayList<>(path), null});
            }
        });
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
    }

    private static List<Object> path(net.minecraft.client.Minecraft mc, Vec3 at, BlockPos block) {
        try {
            Class<?> ether = Class.forName("com.killer560.hub.livemap.autoclear.ClearNode$EtherNode");
            Class<?> tu = Class.forName("com.killer560.hub.livemap.autoclear.TeleportUtils");
            double eyeH = (Double) tu.getMethod("eyeHeight", boolean.class).invoke(null, true);
            Object rot = tu.getMethod("getEtherwarpDirection", Vec3.class, BlockPos.class, double.class)
                    .invoke(null, new Vec3(at.x, at.y + eyeH, at.z), block, 62.0);
            if (rot == null) {
                throw new AssertionError("no etherwarp look from " + at + " onto " + block);
            }
            float yaw = (Float) rot.getClass().getMethod("yaw").invoke(rot);
            float pitch = (Float) rot.getClass().getMethod("pitch").invoke(rot);
            List<Object> out = new ArrayList<>();
            out.add(ether.getConstructor(Vec3.class, float.class, float.class, int.class, List.class)
                    .newInstance(at, yaw, pitch, 0xFFA500, List.of()));
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Auto Creeper Beams and Dungeon Autopilot are cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use", "usebare" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        SameTick st = null;
        java.util.function.Consumer<Packet<?>> prevTap = null;
        boolean tapped = false;
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        BlockPos lamp = new BlockPos(x - 2, 70, z - 5);
        BlockPos goal = new BlockPos(x, 68, z + 5);
        Vec3 start = new Vec3(x + 0.5, 69.0, z - 4.5);
        try {
            c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
            c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
            c.server().command(String.format("setblock %d %d %d minecraft:sea_lantern", lamp.getX(), lamp.getY(),
                    lamp.getZ()));
            c.server().command("gamemode survival @p"); // creative breaks the lantern on the tap
            c.hx().give(AOTV_SLOT, AOTV);
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().call("dungeon.abilities", "enabled", true);
            c.ctx().waitTicks(5);
            c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", 90f, "pitch", 0f);
            c.waitUntil("the lantern on the client", mc -> !mc.level.getBlockState(lamp).isAir(), 200);
            int warps0 = warps(c);
            int legs = 0;
            int good = 0;
            List<String> gaps = new ArrayList<>();
            List<String> bad = new ArrayList<>();
            for (int leg = 0; leg < 5; leg++) {
                twice = "twice".equals(a);
                c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", 90f, "pitch", 0f);
                c.waitUntil("standing at the start", mc -> mc.player.onGround()
                        && mc.player.position().distanceTo(start) < 0.05
                        && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    Vec3 eye = mc.player.getEyePosition();
                    Vec3 d = Vec3.atCenterOf(lamp).subtract(eye);
                    mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
                    mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
                    return null;
                });
                c.ctx().waitTicks(3);
                if (a.equals("usebare")) { // DIAG: is the mod holding the view, and did the aim stay?
                    int legNo = leg;
                    c.note(c.onClient(mc -> "DIAG leg " + (legNo + 1) + " t" + mc.level.getGameTime() + ": ViewFreeze held "
                            + Mod.staticCall("util.ViewFreeze", "isHeld") + ", look " + mc.player.getYRot() + "/"
                            + mc.player.getXRot()));
                }
                if (leg == 0) {
                    st = act == null ? null : c.onClient(mc -> SameTick.start(act,
                            act == SameTick.Act.USE_CLICK || act == SameTick.Act.DIG ? 2 : 1, HxBeamsExit1129Cases::feature,
                            4, 5));
                    prevTap = dev.testkit.harness.PacketTrace.tap;
                    java.util.function.Consumer<Packet<?>> chain = prevTap;
                    dev.testkit.harness.PacketTrace.tap = p -> {
                        if (chain != null) chain.accept(p);
                        if (p instanceof ServerboundPlayerActionPacket ap
                                && ap.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                                && ap.getPos().equals(lantern) && hitting && digTick < 0) {
                            digTick = tickNo;
                        } else if (p instanceof ServerboundUseItemPacket && digTick >= 0) {
                            var pl = net.minecraft.client.Minecraft.getInstance().player;
                            if (pl != null && pl.getInventory().getSelectedSlot() == AOTV_SLOT) {
                                usesAfterDig++;
                                if (useTick < 0) {
                                    useTick = tickNo;
                                }
                            }
                        }
                    };
                    tapped = true;
                    c.onClient(mc -> {
                        HxWireDump.start();
                        return null;
                    });
                }
                List<Object> nodes = c.onClient(mc -> path(mc, start, goal));
                digTick = -1;
                useTick = -1;
                hitTick = -1;
                usesAfterDig = 0;
                lantern = lamp;
                pending = a.equals("usebare") ? null : nodes; // DIAG usebare: no hit, no warp
                legs++;
                boolean landed = false;
                for (int t = 0; t < 60 && !landed; t++) {
                    c.ctx().waitTick();
                    landed = useTick >= 0 && c.onClient(mc -> mc.player.position().distanceTo(Vec3.atBottomCenterOf(
                            goal.above())) < 1.5);
                }
                pending = null;
                c.onClient(mc -> {
                    Mod.staticCall("livemap.autoclear.ClearExecutor", "cancel");
                    return null;
                });
                // His own use every other tick takes the tick the warp wanted (one use a tick, ActionGate), and the
                // warp then waits out his use's cooldown: up to 4 ticks there, 1-2 otherwise.
                int maxGap = act == SameTick.Act.USE_CLICK ? 4 : 2;
                int gap = digTick < 0 || useTick < 0 ? -1 : useTick - digTick;
                gaps.add(String.format(Locale.ROOT, "leg %d: hit t%d dig t%d use t%d (+%d) uses %d landed %s", leg + 1,
                        hitTick, digTick, useTick, gap, usesAfterDig, landed));
                if (digTick < 0) {
                    bad.add("leg " + (leg + 1) + ": the hit's dig never went out");
                } else if (useTick < 0) {
                    bad.add("leg " + (leg + 1) + ": no warp use after the hit");
                } else if (gap < 1 || gap > maxGap) {
                    bad.add("leg " + (leg + 1) + ": the warp went " + gap + " tick(s) after the hit (want 1-" + maxGap + ")");
                } else if (usesAfterDig != 1) {
                    bad.add("leg " + (leg + 1) + ": " + usesAfterDig + " warp uses for one path");
                } else {
                    good++;
                }
                c.ctx().waitTicks(4);
            }
            int landedWarps = warps(c) - warps0;
            if (a.equals("usebare")) {
                c.note("DIAG usebare: his clicks, the legs' teleports and aims, no hit and no warp");
                for (String w : c.onClient(mc -> HxWireDump.lines(0, 400))) {
                    c.note("  wire " + w);
                }
                return;
            }
            for (String g : gaps) {
                c.note(g);
            }
            c.note("beams exit " + a + ": " + good + " of " + legs + " legs good, " + landedWarps
                    + " warp(s) landed on the server");
            List<String> mism = new ArrayList<>();
            int lookBad = c.onClient(mc -> HxWireDump.lookMismatches(mism));
            c.note("wire: " + lookBad + " tick(s) whose movement look was not the look of its use_item");
            for (String m : mism) {
                c.note("  mismatch " + m);
            }
            if (lookBad >= 0) { // DIAG: always
                for (String w : c.onClient(mc -> HxWireDump.lines(60, 200))) {
                    c.note("  wire " + w);
                }
            }
            if (tapped) {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                tapped = false;
            }
            c.check(bad.isEmpty(), String.join("; ", bad));
            c.check(landedWarps >= 3 || good >= 4, "only " + landedWarps + " warp(s) landed (nothing tested)");
            if (st != null) {
                // His action and the hit / warp: both on the wire; GrimAC judges the tick.
                SameTick.judge(c, st, "beams exit", SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            pending = null;
            twice = false;
            if (tapped) {
                dev.testkit.harness.PacketTrace.tap = prevTap;
            }
            c.onClient(mc -> {
                HxWireDump.stop();
                return null;
            });
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                Mod.staticCall("livemap.autoclear.ClearExecutor", "cancel");
                ModUnderTest.staticCall(CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{false});
                return null;
            });
            c.server().command(String.format("setblock %d %d %d air", lamp.getX(), lamp.getY(), lamp.getZ()));
            c.server().command("gamemode creative @p");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s : new int[]{AOTV_SLOT, 4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }
}
