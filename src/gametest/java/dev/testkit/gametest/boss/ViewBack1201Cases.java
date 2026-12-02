package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * viewback-1201 (killer560, 2026-12-01: "sometimes i come out of things like ap3 or auto routes and my head woint face the
 * way my mouse is looking"). An automation turns the BODY while util/ViewFreeze holds the camera, he moves the mouse
 * during the hold (the held view follows it), and the hold ends. On every tick the camera must show exactly where his
 * mouse put it, and when the hold is over the body (and the last look on the wire) must be that view too.
 * <ul>
 *   <li>{@code lapse}: an owner that never hands back (AutoPuzzleUtil.rotateCamera; any owner that stops mid-turn): the
 *       lease lapsed and the camera fell onto the turned body.</li>
 *   <li>{@code tf}: Auto Routes' / Auto Clear's BodyAim holds and turns, an aura's TurnFirst turns inside that hold, the
 *       BodyAim gives back first and the TurnFirst then put the body on the BodyAim's stale aim, the hold already gone.</li>
 *   <li>{@code ap3}: AP3's own view freeze starting (an aim) while an aura's ViewFreeze hold has the body turned: AP3
 *       took the turned body as the view and the camera jumped to the aim.</li>
 * </ul>
 * The act variants put his own action into every tick, the hand-back's tick included (SameTick asserts it on the wire).
 */
final class ViewBack1201Cases {

    private static final int TICKS = 18;
    /** Mouse per tick on ticks 1..5 (raw turn units; vanilla scales by 0.15). */
    private static final double MX = 10, MY = 6;

    private ViewBack1201Cases() {
    }

    static void register(Session s) {
        for (String kind : new String[]{"lapse", "tf", "ap3"}) {
            s.test("1201-viewback-" + kind, c -> run(c, kind, null));
        }
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.CLICK,
                SameTick.Act.TP}) {
            for (String kind : new String[]{"lapse", "tf"}) {
                s.test("1201-viewback-" + kind + "-" + a.name().toLowerCase(Locale.ROOT), c -> run(c, kind, a));
            }
        }
    }

    private static String describe(Object p) {
        if (p instanceof ServerboundMovePlayerPacket m && m.hasRotation()) {
            return String.format(Locale.ROOT, "rot %.3f %.3f", m.getYRot(0f), m.getXRot(0f));
        }
        return p instanceof ServerboundMovePlayerPacket ? "pos" : p.getClass().getSimpleName();
    }

    private static Object newOwner(String cls, Object... args) throws Exception {
        Class<?> c = Mod.cls(cls);
        for (java.lang.reflect.Constructor<?> k : c.getConstructors()) {
            if (k.getParameterCount() == args.length) return k.newInstance(args);
        }
        throw new AssertionError("no constructor of " + cls + " with " + args.length + " arguments");
    }

    private static void run(Session c, String kind, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        try {
            LeverBest1112Cases.arena(c);
            LeverBest1112Cases.quiet(c, undo);
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            LeverBest1112Cases.standAt(c, 24.5, 124, 127.5, 90f, 0f); // facing west, open floor to the east and west
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            if (act == SameTick.Act.ATTACK) {
                c.server().command("summon husk 22.5 124 127.5 {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"viewback\"]}");
                c.waitUntil("the husk under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 100);
            }
            float[] cam0 = c.onClient(mc -> new float[]{mc.player.getViewYRot(1f), mc.player.getViewXRot(1f)});
            float[] exp = {cam0[0] + 5 * (float) (MX * 0.15), Mth.clamp(cam0[1] + 5 * (float) (MY * 0.15), -90f, 90f)};
            float[] worst = {0f, -1f};
            Runnable[] cleanupAp3 = {null};
            Object bodyAim = newOwner("util.BodyAim", (Runnable) () -> { });
            Object turnFirst = newOwner("util.TurnFirst", (Runnable) () -> { }, (java.util.function.BooleanSupplier) () -> true);
            int flags0 = c.scenario().flags().size();
            // His attack from the BodyAim's turned body (ticks 1-7) is the BodyAim owner's own Hitboxes flag, not the hand-back's: it starts at tick 8, once the BodyAim has given back.
            boolean tfAttack = act == SameTick.Act.ATTACK && kind.equals("tf");
            WireCapture.describe = ViewBack1201Cases::describe;
            WireCapture.start();
            if (act != null && !tfAttack) {
                // The feature's packet: the hand-back look (the body coming onto his final view).
                int every = act == SameTick.Act.ATTACK && kind.equals("tf") ? 3 : 1; // an attack every tick would hold the aura's turn
                st = c.onClient(mc -> SameTick.start(act, every,
                        p -> p instanceof ServerboundMovePlayerPacket m && m.hasRotation()
                                && Math.abs(Mth.wrapDegrees(m.getYRot(0f) - exp[0])) < 0.05f, 4, 5));
            }
            if (act == SameTick.Act.CLICK) {
                c.onClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    return null;
                });
            }
            float[] cam = {cam0[0], cam0[1]};
            for (int t = 0; t < TICKS; t++) {
                final int tick = t;
                if (tfAttack && t == 8) {
                    st = c.onClient(mc -> SameTick.start(act, 2, p -> p instanceof ServerboundMovePlayerPacket m && m.hasRotation()
                            && Math.abs(Mth.wrapDegrees(m.getYRot(0f) - exp[0])) < 0.05f, 4, 5));
                }
                if (act == SameTick.Act.TP && t >= 3) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.onClient(mc -> {
                    var p = mc.player;
                    switch (kind) {
                        case "lapse" -> {
                            // A TP case repeats the lapse every 6 ticks: whether his teleport accept lands in the hand-back's client tick depends on
                            // where the server's teleport falls against it, so several hand-backs give it several offsets.
                            if (tick == 0 || (act == SameTick.Act.TP && tick % 6 == 0 && tick < 18)) {
                                Mod.staticCall("autopuzzles.AutoPuzzleUtil", "rotateCamera", p, p.getYRot() + 150f, 30f);
                            }
                        }
                        case "tf" -> {
                            if (tick == 0) Mod.call(bodyAim, "turn", p, p.getYRot() + 90f, 0f);
                            if (tick >= 1) Mod.call(bodyAim, "tick", p, tick < 8);
                            if (tick >= 1) Mod.call(turnFirst, "tick", p);
                            // His attack queued at the end of the turn's tick is what puts the hand-back in the attack's tick (TurnFirst: hisAttack ends the wait),
                            // and a queued attack blocks a turn, so the aura asks every tick from 8 on: it turns on a tick with no click queued.
                            if (tfAttack ? tick >= 8 : act == SameTick.Act.TP ? tick >= 6 : (tick == 6 || tick == 7)) {
                                // A box to his left-behind, off both the BodyAim's aim and his view: the aura turns to it, then clicks.
                                Vec3 eye = p.getEyePosition();
                                Vec3 at = eye.add(Vec3.directionFromRotation(0f, cam0[0] - 120f).scale(3.0));
                                Mod.call(turnFirst, "readyBox", p, new AABB(at.subtract(0.3, 0.3, 0.3), at.add(0.3, 0.3, 0.3)), at, 6.0);
                            }
                        }
                        case "ap3" -> {
                            if (tick == 0) Mod.call(bodyAim, "turn", p, p.getYRot() + 90f, 0f);
                            if (tick >= 1) Mod.call(bodyAim, "tick", p, tick < 10);
                            if (tick == 7) {
                                try {
                                    java.lang.reflect.Method m = Mod.cls("ap3.Ap3Executor").getDeclaredMethod("beginAim", net.minecraft.client.player.LocalPlayer.class, boolean.class);
                                    m.setAccessible(true);
                                    m.invoke(null, p, true);
                                    java.lang.reflect.Method end = Mod.cls("ap3.Ap3Executor").getDeclaredMethod("endAim", net.minecraft.client.player.LocalPlayer.class);
                                    end.setAccessible(true);
                                    cleanupAp3[0] = () -> {
                                        try {
                                            end.invoke(null, mc.player);
                                        } catch (ReflectiveOperationException e) {
                                            throw new AssertionError(e);
                                        }
                                    };
                                } catch (ReflectiveOperationException e) {
                                    throw new AssertionError("AP3 beginAim/endAim", e);
                                }
                            }
                            if (tick == 9 && cleanupAp3[0] != null) {
                                cleanupAp3[0].run(); // the aim ends: AP3 gives its view back first, the BodyAim next tick
                                cleanupAp3[0] = null;
                            }
                        }
                        default -> throw new AssertionError(kind);
                    }
                    if (tick >= 1 && tick <= 5) {
                        p.turn(MX, MY);
                        cam[0] += (float) (MX * 0.15);
                        cam[1] = Mth.clamp(cam[1] + (float) (MY * 0.15), -90f, 90f);
                    }
                    return null;
                });
                c.ctx().waitTick();
                c.onClient(mc -> {
                    float d = Math.max(Math.abs(Mth.wrapDegrees(mc.player.getViewYRot(1f) - cam[0])),
                            Math.abs(mc.player.getViewXRot(1f) - cam[1]));
                    if (d > worst[0]) {
                        worst[0] = d;
                        worst[1] = tick;
                    }
                    return null;
                });
            }
            if (cleanupAp3[0] != null) {
                c.onClient(mc -> {
                    cleanupAp3[0].run();
                    return null;
                });
            }
            if (act == SameTick.Act.CLICK) {
                c.onClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                    return null;
                });
            }
            c.ctx().waitTicks(3);
            WireCapture.stop();
            float[] end = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot(), mc.player.getViewYRot(1f),
                    mc.player.getViewXRot(1f), Boolean.TRUE.equals(Mod.staticCall("util.ViewFreeze", "isHeld")) ? 1f : 0f});
            List<String> wire = WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(w -> w.startsWith("rot ")).toList();
            float turnedMax = 0f;
            for (String w : wire) {
                turnedMax = Math.max(turnedMax, Math.abs(Mth.wrapDegrees(Float.parseFloat(w.split(" ")[1]) - cam0[0])));
            }
            String last = wire.isEmpty() ? null : wire.get(wire.size() - 1);
            c.note(String.format(Locale.ROOT, "%s%s: camera off his mouse by at most %.3f deg (tick %d); end body %.2f/%.2f, camera %.2f/%.2f, "
                            + "expected %.2f/%.2f, held %s; %d look packets, turned at most %.1f from his start view, last %s", kind,
                    act == null ? "" : " with his " + act, worst[0], (int) worst[1], end[0], end[1], end[2], end[3], exp[0], exp[1],
                    end[4] > 0, wire.size(), turnedMax, last));
            c.check(turnedMax > 60f, "no look packet turned the body away from his view: the automation never acted");
            c.check(end[4] == 0f, "the camera is still held after the run");
            c.check(worst[0] < 0.01f, kind + ": the camera left the view his mouse steered by " + worst[0] + " deg on tick " + (int) worst[1]);
            c.check(Math.abs(Mth.wrapDegrees(end[0] - exp[0])) < 0.01f && Math.abs(end[1] - exp[1]) < 0.01f,
                    kind + ": the body ended at " + end[0] + "/" + end[1] + ", not under his view " + exp[0] + "/" + exp[1]);
            c.check(last != null && Math.abs(Mth.wrapDegrees(Float.parseFloat(last.split(" ")[1]) - exp[0])) < 0.01f
                            && Math.abs(Float.parseFloat(last.split(" ")[2]) - exp[1]) < 0.01f,
                    kind + ": the last look on the wire (" + last + ") is not his view " + exp[0] + "/" + exp[1]);
            if (act != null) {
                SameTick s2 = st;
                st = null;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
                c.note("same tick: his " + act + " done " + s2.done() + ", hand-back ticks " + s2.featureWindows() + ", shared " + s2.both() + " | " + s2.report());
                c.check(s2.done() > 0, "his " + act + " never went in (nothing tested)");
                c.check(s2.featureWindows() > 0, "no hand-back look went out while his " + act + " ran");
                c.check(s2.both() > 0,
                        "his " + act + " never shared a server tick with the hand-back look");
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged the hand-back (" + kind + ", act " + act + ")");
        } finally {
            WireCapture.describe = null;
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.server().command("kill @e[type=husk,tag=viewback]");
            LeverBest1112Cases.cleanup(c, undo);
        }
    }
}
