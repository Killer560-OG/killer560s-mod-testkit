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

    /** -PbeamsExitRepeat=N or N@G: N runs of each case, and with @G his click's tick is stalled G ms (a slow tick). */
    private static final String[] RG = System.getProperty("testkit.beamsExitRepeat", "1").split("@");
    private static final int REPEAT = Integer.parseInt(RG[0]);
    private static final int GAP_MS = RG.length > 1 ? Integer.parseInt(RG[1]) : 0;
    /** N@G@H: the hop's own block half is followed by its movement packet H ms later (a slow tick under the warp itself). */
    private static final int HOP_GAP_MS = RG.length > 2 ? Integer.parseInt(RG[2]) : 0;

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
    /** Every use on the wire since the leg's dig, with the slot it went from (a hop sent with the wrong item shows here). */
    private static final StringBuffer USES = new StringBuffer();

    private HxBeamsExit1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "tp", "twice"}) {
            for (int k = 1; k <= REPEAT; k++) {
                s.test("1129-hx-beamsexit-same-" + a + (k == 1 ? "" : "#" + k), c -> same(c, a));
            }
        }
        for (int k = 1; k <= REPEAT; k++) {
            s.test("1205-hx-beamsexit-resync" + (k == 1 ? "" : "#" + k), c -> same(c, "resync"));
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

    /** The client thread stalls right after the hop's block half, with a flush from another thread, as SameTick's gap does. */
    private static void hopStall() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        try {
            Thread.sleep(HOP_GAP_MS / 2);
            Thread other = new Thread(() -> mc.getConnection().send(
                    new net.minecraft.network.protocol.ping.ServerboundPingRequestPacket(0L)), "testkit-offthread");
            other.start();
            other.join();
            Thread.sleep(HOP_GAP_MS - HOP_GAP_MS / 2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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

    /** The look from his standing eye at {@code start} onto the lantern's center. */
    private static float[] aimFromStart(Session c, Vec3 start, BlockPos lamp) {
        return c.onClient(mc -> {
            Vec3 d = Vec3.atCenterOf(lamp).subtract(start.add(0, mc.player.getEyeHeight(), 0));
            return new float[]{(float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                    (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)))};
        });
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Creeper Beams and Dungeon Autopilot are cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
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
            // An earlier case's item-in-hand block click (a puzzle chest) stays unpaired by design (util/RightClick): the first
            // warp turned a tick first, +3 on every leg of a run that follows the 1202 puzzle-close cases.
            c.onClient(mc -> Mod.staticCall("util.RightClick", "reset"));
            c.ctx().waitTicks(3);
            int warps0 = warps(c);
            int legs = 0;
            int good = 0;
            List<String> gaps = new ArrayList<>();
            List<String> bad = new ArrayList<>();
            for (int leg = 0; leg < 5; leg++) {
                twice = "twice".equals(a);
                // The look onto the lantern goes in the teleport itself (etherpath-click-1129). Set on the client after an
                // absolute-look teleport, the same float every leg, it was never sent: 26.3's teleport accept reports the
                // look without moving the client's last-sent look (yRotLast/xRotLast), so turning back to exactly that
                // float sends no rotation, GrimAC keeps the teleport's look, and every right click of his carried a look
                // it never heard: BadPacketsJ x28-32 with no hit and no warp at all (wire, 1129-hx-beamsexit-same-use on
                // fe2b96797, and a no-feature control).
                float[] aim = aimFromStart(c, start, lamp);
                c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", aim[0], "pitch", aim[1]);
                c.waitUntil("standing at the start", mc -> mc.player.onGround()
                        && mc.player.position().distanceTo(start) < 0.05
                        && Math.abs(mc.player.getXRot() - aim[1]) < 0.001f
                        && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
                // GrimAC's resync of a refused block click of his (the hop's look is the one the server heard) can write the item
                // the server thread still held, the AOTV, into his stick's slot (1 of 70 runs, 2 legs lost): not the mod's hop,
                // so the slot is given again and counted.
                if (!"resync".equals(a) && c.onClient(mc -> !mc.player.getInventory().getItem(4).is(net.minecraft.world.item.Items.STICK))) {
                    c.note("leg " + (leg + 1) + ": a server resync put the AOTV into his stick's slot; given again");
                    c.hx().give(AOTV_SLOT, AOTV);
                    c.hx().give(4, "minecraft:stick");
                    c.ctx().waitTicks(3);
                }
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                c.ctx().waitTicks(3);
                if ("resync".equals(a)) {
                    // The server's resync of a refused click of his, as GrimAC sends it: the AOTV (the server thread's last held
                    // item) written into the stick's slot on the client only. The hop must still go from the real item.
                    boolean wrote = c.onClient(mc -> {
                        var aotv = mc.player.getInventory().getItem(AOTV_SLOT).copy();
                        mc.getConnection().handleContainerSetSlot(new net.minecraft.network.protocol.game
                                .ClientboundContainerSetSlotPacket(0, mc.player.inventoryMenu.getStateId(), 36 + 4, aotv));
                        return mc.player.getInventory().getItem(4).is(aotv.getItem());
                    });
                    c.check(wrote, "leg " + (leg + 1) + ": the resync did not put the AOTV into his stick's slot (nothing tested)");
                    c.ctx().waitTicks(2);
                }
                if (leg == 0) {
                    st = act == null ? null : c.onClient(mc -> SameTick.start(act,
                            act == SameTick.Act.USE_CLICK || act == SameTick.Act.DIG ? 2 : 1, HxBeamsExit1129Cases::feature,
                            4, 5).gapMs(GAP_MS));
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
                            USES.append(" t").append(tickNo).append("/slot").append(pl == null ? -1 : pl.getInventory().getSelectedSlot());
                            if (pl != null && pl.getInventory().getSelectedSlot() == AOTV_SLOT) {
                                usesAfterDig++;
                                if (useTick < 0) {
                                    useTick = tickNo;
                                    if (HOP_GAP_MS > 0 && net.minecraft.client.Minecraft.getInstance().isSameThread()) {
                                        hopStall();
                                    }
                                }
                            }
                        }
                    };
                    tapped = true;
                }
                List<Object> nodes = c.onClient(mc -> path(mc, start, goal));
                digTick = -1;
                useTick = -1;
                hitTick = -1;
                usesAfterDig = 0;
                USES.setLength(0);
                lantern = lamp;
                pending = nodes;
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
                gaps.add(String.format(Locale.ROOT, "leg %d: hit t%d dig t%d use t%d (+%d) uses %d landed %s, uses after the dig:%s", leg + 1,
                        hitTick, digTick, useTick, gap, usesAfterDig, landed, USES));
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
            for (String g : gaps) {
                c.note(g);
            }
            c.note("beams exit " + a + ": " + good + " of " + legs + " legs good, " + landedWarps
                    + " warp(s) landed on the server");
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
