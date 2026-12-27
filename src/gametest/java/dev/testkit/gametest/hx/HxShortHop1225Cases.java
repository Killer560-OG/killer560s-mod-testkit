package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * shorttp-1225: a trip's short hop goes as a plain teleport (no sneak, a quarter of the mana), cheat jar only. The map's own
 * executor runs {@code ClearNode.EtherNode}s from the floor to a single block A, down onto the floor block B and on to the
 * raised block C, with an untuned Aspect of the Void (plain 8 blocks). A to B is the short hop.
 * <ul>
 *   <li>1225-hx-shorthop: three uses in three ticks, sneaking / not / sneaking on the wire, 2 etherwarps and 1 transmission
 *       on the server, ending on C with no correction.</li>
 *   <li>1225-hx-shorthop-start: standing on A without sneak the first hop goes in the trip's first tick.</li>
 *   <li>1225-hx-shorthop-mana: 40 mana pays the plain hop (18) and not an etherwarp (72): it goes.</li>
 *   <li>1225-hx-shorthop-same-&lt;use|openclick|swap|tp|rerun&gt;: his action, the server's teleport accept or a second
 *       queue in the plain hop's tick.</li>
 *   <li>1225-hx-shorthop-same-attack: his left click asked for in the tick the plain hop is due goes out in that tick and
 *       the hop goes one tick later, against the same trip without the click.</li>
 * </ul>
 */
final class HxShortHop1225Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String STATS = "playerstats.PlayerStatsFeature";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1},"
            + "unbreakable={},lore=[\"Ability: Instant Transmission  RIGHT CLICK\",\"Mana Cost: 18\","
            + "\"Ability: Ether Transmission  SNEAK RIGHT CLICK\",\"Mana Cost: 72\"]]";
    private static final double Y = HxStray1125Cases.Y;
    private static final double Z = HxStray1125Cases.ZA;
    private static final Vec3 S = new Vec3(HxStray1125Cases.XA, Y, Z);
    private static final BlockPos A = new BlockPos(-446, 156, -421);
    private static final BlockPos B = new BlockPos(-442, 150, -421);
    private static final BlockPos C = new BlockPos(-432, 151, -421);

    /** Every use: {client tick of the round, 1 sent sneaking / 0 not}. */
    private static final List<int[]> USES = new ArrayList<>();
    private static volatile int tick;
    private static volatile boolean shift;
    /** The tick of every teleport accept (each landing has one too). */
    private static final List<Integer> ACCEPTS = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Run once, at the end of the tick of the first plain use. */
    private static volatile Runnable atPlain;
    /** Run once, at the end of the tick of the round's first use. */
    private static volatile Runnable atFirst;
    /** The tick of every attack he sent. */
    private static final List<Integer> ATTACKS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean plainNow;
    private static boolean hooked;

    private HxShortHop1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-shorthop", c -> run(c, "trip"));
        s.test("1225-hx-shorthop-start", c -> run(c, "start"));
        s.test("1225-hx-shorthop-mana", c -> run(c, "mana"));
        for (String a : new String[]{"use", "openclick", "swap", "tp", "rerun"}) {
            s.test("1225-hx-shorthop-same-" + a, c -> same(c, a));
        }
        s.test("1225-hx-shorthop-same-attack", HxShortHop1225Cases::attack);
    }

    private static void onSent(Packet<?> p) {
        if (p instanceof ServerboundClientTickEndPacket) {
            tick++;
        } else if (p instanceof ServerboundPlayerInputPacket in) {
            shift = in.input().shift();
        } else if (p instanceof ServerboundUseItemPacket) {
            synchronized (USES) {
                USES.add(new int[]{tick, shift ? 1 : 0});
            }
            plainNow |= !shift;
        } else if (p instanceof ServerboundAcceptTeleportationPacket) {
            ACCEPTS.add(tick);
        } else if (p.type().id().getPath().equals("swing")) {
            SWINGS.add(tick);
        } else if (p.type().id().getPath().equals("attack")) {
            ATTACKS.add(tick);
        }
    }

    private static final List<Integer> SWINGS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile String crosshair = "";

    private static int count(Session c, String getter) {
        return c.onClient(mc -> {
            try {
                return ((Number) Mod.staticCall(CE, getter)).intValue();
            } catch (RuntimeException | AssertionError e) {
                return 0;   // a jar from before the counter
            }
        });
    }

    private static int stat(Session c, String key) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get(key).getAsInt();
    }

    /** Etherwarp nodes from {@code from} onto each block, each with its eye and its block as the planner gives them. */
    private static List<Object> nodes(Vec3 from, BlockPos... blocks) {
        try {
            Class<?> ether = Mod.cls("livemap.autoclear.ClearNode$EtherNode");
            Class<?> tu = Mod.cls("livemap.autoclear.TeleportUtils");
            double eyeH = (Double) tu.getMethod("eyeHeight", boolean.class).invoke(null, true);
            java.lang.reflect.Method dir = tu.getMethod("getEtherwarpDirection", Vec3.class, BlockPos.class, double.class);
            List<Object> out = new ArrayList<>();
            Vec3 at = from;
            for (BlockPos b : blocks) {
                Vec3 eye = new Vec3(at.x, at.y + eyeH, at.z);
                Object rot = dir.invoke(null, eye, b, 58.0);
                if (rot == null) {
                    throw new AssertionError("no etherwarp look from " + at + " onto " + b);
                }
                float yaw = (Float) rot.getClass().getMethod("yaw").invoke(rot);
                float pitch = (Float) rot.getClass().getMethod("pitch").invoke(rot);
                out.add(ether.getConstructor(Vec3.class, float.class, float.class, int.class, List.class)
                        .newInstance(at, yaw, pitch, 0xFFA500, List.of(eye, Vec3.atCenterOf(b))));
                at = new Vec3(b.getX() + 0.5, b.getY() + 1.05, b.getZ() + 0.5);
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("EtherNode: " + e, e);
        }
    }

    private static void stage(Session c) {
        HxStray1125Cases.area(c);
        c.server().command("setblock " + A.getX() + " " + A.getY() + " " + A.getZ() + " smooth_stone");
        c.server().command("setblock " + C.getX() + " " + C.getY() + " " + C.getZ() + " smooth_stone");
        for (int s : new int[]{2, 4, 5}) {
            c.hx().give(s, AOTV);
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                if (plainNow && atPlain != null) {
                    Runnable r = atPlain;
                    atPlain = null;
                    r.run();
                }
                plainNow = false;
                if (atFirst != null && !uses().isEmpty()) {
                    Runnable r = atFirst;
                    atFirst = null;
                    r.run();
                }
            });
        }
    }

    /** Stands him, not sneaking, at {@code at}. */
    private static void stand(Session c, Vec3 at) {
        c.server().command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f -90 0", at.x, at.y, at.z));
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(2);
            return null;
        });
        for (int i = 0; i < 80 && c.onClient(mc -> mc.player.position().distanceTo(at) > 0.5); i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(8);
    }

    private static Vec3 top(BlockPos b) {
        return new Vec3(b.getX() + 0.5, b.getY() + 1.0, b.getZ() + 0.5);
    }

    private static void reset() {
        synchronized (USES) {
            USES.clear();
        }
        tick = 0;
        ACCEPTS.clear();
        ATTACKS.clear();
        plainNow = false;
    }

    private static List<int[]> uses() {
        synchronized (USES) {
            return new ArrayList<>(USES);
        }
    }

    private static String show(List<int[]> uses) {
        StringBuilder b = new StringBuilder();
        for (int[] u : uses) {
            b.append(" tick ").append(u[0]).append(u[1] == 1 ? " sneaking" : " plain");
        }
        return b.toString();
    }

    private static boolean onBlock(Vec3 at, BlockPos b) {
        return Math.abs(at.x - (b.getX() + 0.5)) < 0.1 && Math.abs(at.z - (b.getZ() + 0.5)) < 0.1
                && Math.abs(at.y - (b.getY() + 1.0)) < 0.08;
    }

    private static void run(Session c, String mode) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        try {
            stage(c);
            boolean trip = mode.equals("trip");
            boolean mana = mode.equals("mana");
            stand(c, trip ? S : top(A));
            BlockPos[] path = trip ? new BlockPos[]{A, B, C} : mana ? new BlockPos[]{B} : new BlockPos[]{B, C};
            BlockPos last = path[path.length - 1];
            int ether0 = stat(c, "etherwarps");
            int plain0 = stat(c, "transmissions");
            int corr0 = count(c, "serverCorrections");
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                onSent(p);
            };
            c.onClient(mc -> {
                if (mana) {
                    Mod.setField(STATS, "manaSeen", 40L);
                }
                shift = mc.player.getLastSentInput().shift();
                reset();
                HxStray1125Cases.run(mc, nodes(mc.player.position(), path));
                return null;
            });
            c.ctx().waitTicks(30);
            List<int[]> uses = uses();
            int ether = stat(c, "etherwarps") - ether0;
            int plain = stat(c, "transmissions") - plain0;
            int corr = count(c, "serverCorrections") - corr0;
            Vec3 end = c.onClient(mc -> mc.player.position());
            c.note(String.format(Locale.ROOT, "%s: uses%s; server %d etherwarp(s), %d transmission(s), %d correction(s); ended "
                    + "%.2f,%.2f,%.2f", mode, show(uses), ether, plain, corr, end.x, end.y, end.z));
            c.check(plain == 1, "want the short hop as 1 transmission, got " + plain + " (etherwarps " + ether + ")");
            c.check(ether == path.length - 1, "want " + (path.length - 1) + " etherwarp(s), got " + ether);
            c.check(uses.size() == path.length, "want " + path.length + " uses, got" + show(uses));
            c.check(corr == 0, "a correction: " + corr);
            c.check(onBlock(end, last), "did not end on " + last.toShortString() + ": " + end);
            for (int i = 0; i < uses.size(); i++) {
                boolean want = i != (trip ? 1 : 0);
                c.check(uses.get(i)[1] == (want ? 1 : 0), "use " + i + " sneaking or not the wrong way:" + show(uses));
                c.check(uses.get(i)[0] == uses.get(0)[0] + i, "the uses are not on consecutive ticks:" + show(uses));
            }
            if (!trip) {
                // An etherwarp from here waits one tick more, for the server to hear the sneak.
                c.check(uses.get(0)[0] <= 1, "the plain hop did not go in the trip's first tick:" + show(uses));
            }
        } finally {
            dev.testkit.harness.PacketTrace.tap = before;
            c.onClient(mc -> {
                if (mode.equals("mana")) {
                    Mod.setField(STATS, "manaSeen", -1L);
                }
                return null;
            });
            HxStray1125Cases.cleanup(c);
        }
    }

    private static void same(Session c, String act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        SameTick.Act a = switch (act) {
            case "use" -> SameTick.Act.USE;
            case "openclick" -> SameTick.Act.OPEN_CLICK;
            case "swap" -> SameTick.Act.SWAP;
            default -> null;
        };
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        SameTick st = null;
        try {
            stage(c);
            c.ctx().waitTicks(10);
            int plain0 = stat(c, "transmissions");
            int hops0 = count(c, "plainHops");
            // With his action: a whole trip, so the plain hop is a middle one. The others start on A, with the plain one.
            boolean trip = a != null;
            if (a != null) {
                // The feature's packet here is its plain use: the hop this change adds.
                boolean[] sneaking = {false};
                st = c.onClient(mc -> {
                    SameTick s = SameTick.start(a, 1, p -> {
                        if (p instanceof ServerboundPlayerInputPacket in) {
                            sneaking[0] = in.input().shift();
                        }
                        return p instanceof ServerboundUseItemPacket && !sneaking[0];
                    }, 2, 4);
                    return a == SameTick.Act.USE || a == SameTick.Act.OPEN_CLICK ? s.behindFeature() : s;
                });
            }
            java.util.function.Consumer<Packet<?>> under = dev.testkit.harness.PacketTrace.tap;
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (under != null) {
                    under.accept(p);
                }
                onSent(p);
            };
            try {
                int shared = 0;
                for (int i = 0; i < (act.equals("tp") ? 8 : 4) && !(act.equals("tp") && shared > 0); i++) {
                    Vec3 from = trip ? S : top(A);
                    BlockPos[] path = trip ? new BlockPos[]{A, B, C} : new BlockPos[]{B, C};
                    stand(c, from);
                    int corr0 = count(c, "serverCorrections");
                    reset();
                    if (act.equals("tp")) {
                        // A teleport to where he is, the trip queued i % 4 ticks later: one of the cycles has the accept in
                        // the plain use's tick.
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        if (i % 4 > 0) {
                            c.ctx().waitTicks(i % 4);
                        }
                        c.onClient(mc -> {
                            shift = mc.player.getLastSentInput().shift();
                            HxStray1125Cases.run(mc, nodes(mc.player.position(), path));
                            return null;
                        });
                    } else {
                        int[] second = {-1};
                        if (act.equals("rerun")) {
                            atPlain = () -> {
                                second[0] = tick;
                                Minecraft mc = Minecraft.getInstance();
                                Mod.staticCall(CE, "cancel");   // as a new trip does: the flying hop's landing is its own
                                HxStray1125Cases.run(mc, nodes(top(B), C));
                            };
                        }
                        c.onClient(mc -> {
                            shift = mc.player.getLastSentInput().shift();
                            HxStray1125Cases.run(mc, nodes(mc.player.position(), path));
                            return null;
                        });
                    }
                    c.ctx().waitTicks(30);
                    List<int[]> uses = uses();
                    Vec3 end = c.onClient(mc -> mc.player.position());
                    int corr = count(c, "serverCorrections") - corr0;
                    c.note(String.format(Locale.ROOT, "%s cycle %d: uses%s; %d correction(s), ended %.2f,%.2f,%.2f%s", act, i,
                            show(uses), corr, end.x, end.y, end.z, act.equals("tp") ? ", accepts in ticks " + ACCEPTS : ""));
                    if (act.equals("tp")) {
                        shared += uses.stream().anyMatch(u -> u[1] == 0 && ACCEPTS.contains(u[0])) ? 1 : 0;
                    } else if (act.equals("rerun")) {
                        shared += atPlain == null ? 1 : 0;
                    }
                    if (act.equals("tp") || act.equals("rerun")) {
                        c.check(corr == 0 && onBlock(end, C), "did not end on C without a correction: " + corr + ", " + end);
                    }
                    atPlain = null;
                }
                int hops = count(c, "plainHops") - hops0;
                int plain = stat(c, "transmissions") - plain0;
                c.note("plain hops " + hops + ", server transmissions " + plain + ", shared cycles " + shared);
                c.check(hops > 0 && plain > 0, "no plain hop went out (nothing tested)");
                if (a == null) {
                    c.check(shared > 0, act + ": never in the plain hop's tick (nothing tested)");
                }
            } finally {
                dev.testkit.harness.PacketTrace.tap = under;
            }
            if (st != null) {
                SameTick.judge(c, st, "Short hop", SameTick.Expect.SHARE);
                st = null;
            }
        } finally {
            atPlain = null;
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            dev.testkit.harness.PacketTrace.tap = before;
            HxStray1125Cases.cleanup(c);
        }
    }

    private static void attack(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        try {
            stage(c);
            // Round him on S, A, B and C: entities are only picked from nearby sections.
            c.server().command("summon minecraft:interaction -439.0 148 -420.5 {width:20f,height:16f,response:true,"
                    + "Tags:[\"sametick\"]}");
            // And one on S: the click may be handled before or after the first warp's answer moves him to A.
            c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.1f 148 %.1f {width:6f,height:8f,"
                    + "response:true,Tags:[\"sametick\"]}", S.x, S.z));
            c.ctx().waitTicks(10);
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                onSent(p);
            };
            for (boolean click : new boolean[]{false, true, false, true}) {
                stand(c, S);
                int corr0 = count(c, "serverCorrections");
                int plain0 = stat(c, "transmissions");
                c.onClient(mc -> {
                    shift = mc.player.getLastSentInput().shift();
                    reset();
                    SWINGS.clear();
                    crosshair = "";
                    // Between ticks, as a mouse press: asked for in the next tick, the one the plain hop is due in.
                    atFirst = click ? () -> {
                        Minecraft m = Minecraft.getInstance();
                        long seen = java.util.stream.StreamSupport.stream(m.level.entitiesForRendering().spliterator(), false)
                                .filter(e -> e instanceof net.minecraft.world.entity.Interaction).count();
                        crosshair = m.hitResult.getType() + " " + m.hitResult.getLocation() + ", " + seen + " interaction(s), eye "
                                + m.player.getEyePosition() + " look " + m.player.getYRot() + "," + m.player.getXRot()
                                + ", screen " + m.gui.screen();
                        net.minecraft.client.KeyMapping.click(m.options.keyAttack.getDefaultKey());
                    } : null;
                    HxStray1125Cases.run(mc, nodes(mc.player.position(), A, B, C));
                    return null;
                });
                c.ctx().waitTicks(30);
                List<int[]> uses = uses();
                Vec3 end = c.onClient(mc -> mc.player.position());
                int corr = count(c, "serverCorrections") - corr0;
                c.note("attack" + (click ? " clicked" : " control") + ": uses" + show(uses) + "; attacks in ticks " + ATTACKS
                        + "; swings " + SWINGS + "; at the click [" + crosshair + "]; " + corr + " correction(s)");
                c.check(uses.size() == 3 && uses.get(0)[1] == 1 && uses.get(1)[1] == 0,
                        "want sneaking, plain, sneaking:" + show(uses));
                int due = uses.get(0)[0] + 1;
                if (click) {
                    c.check(ATTACKS.equals(List.of(due)), "his attack did not go in the due tick " + due + ": " + ATTACKS);
                    c.check(uses.get(1)[0] == due + 1, "the plain hop did not wait one tick for it (due " + due + "):" + show(uses));
                } else {
                    c.check(ATTACKS.isEmpty() && uses.get(1)[0] == due, "without the click the plain hop is not in tick " + due
                            + ":" + show(uses));
                }
                c.check(corr == 0 && onBlock(end, C), "did not end on C without a correction: " + corr + ", " + end);
                c.check(stat(c, "transmissions") - plain0 == 1, "no plain teleport on the server");
            }
        } finally {
            atFirst = null;
            dev.testkit.harness.PacketTrace.tap = before;
            c.server().command("kill @e[tag=sametick]");
            HxStray1125Cases.cleanup(c);
        }
    }
}
