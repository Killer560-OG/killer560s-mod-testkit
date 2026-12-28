package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * 1201-viewback-lapse-tp / -tf-tp (viewback-1202-fix3): the server teleports him while a held body turn is handed back, and
 * some accept must go out in the hand-back's own server tick. The first version stopped teleporting on the tick its last hold
 * was renewed (lapse: the only hand-back came after the last teleport) and asked the aura again every tick, so each hand-back
 * was followed by a new turn in the same tick and the case stopped ticking the owner mid-turn and looked 3 ticks later, inside
 * the 8-tick lease (tf: "the camera is still held").
 * <p>
 * Here the owners run at START_CLIENT_TICK, where the mod's own run (after the teleport of that frame was answered, before
 * the movement packet), one whole turn and hand-back after another, with a teleport every tick, until a hand-back has shared
 * its server tick with an accept {@link #WANT} times. The hand-back is the first look-only movement packet on his view after a
 * packet off it: an accept's own echo (pos_rot) never counts, or every teleport after a hand-back would "share".
 */
final class ViewBackTp1202Run {

    private static final int WANT = 2;
    private static final int MAX_CYCLES = 20;
    /** A hold nobody renews is over after eight ticks and 400 ms; ticks that caught up after a stall get some room. */
    private static final int MAX_LEASE_TICKS = 20;
    private static final double MX = 10, MY = 6;

    private static boolean hooked;
    private static volatile ViewBackTp1202Run active;

    private final String kind;
    private final Object bodyAim;
    private final Object turnFirst;
    private final float startYaw;
    private final float[] cam;
    private final float[] exp;

    private int tick;
    /** Tick inside the current turn; -1 between two. */
    private int step = -1;
    private int free;
    private int cycles;
    private volatile boolean stop;
    /** Set after the cycles (tf): the aura turns once more and its owner is never ticked again. */
    private volatile boolean abandon;
    private int abandonTick = -1;
    private int abandonReleased = -1;
    private SameTick st;
    private int seenTp;
    private int lastTpTick = -1;
    private int holdFrom = -1;
    /** Length of each hold in ticks -> how many had it. */
    private final Map<Integer, Integer> holds = new TreeMap<>();
    /** Ticks a hold went on after the last teleport accept before its end. */
    private int afterTp = -1;
    private float worst;
    private int worstTick = -1;
    private Throwable error;

    private ViewBackTp1202Run(String kind, LocalPlayer p) throws Exception {
        this.kind = kind;
        bodyAim = ViewBack1201Cases.newOwner("util.BodyAim", (Runnable) () -> { });
        turnFirst = ViewBack1201Cases.newOwner("util.TurnFirst", (Runnable) () -> { }, (java.util.function.BooleanSupplier) () -> true);
        startYaw = p.getViewYRot(1f);
        cam = new float[]{startYaw, p.getViewXRot(1f)};
        exp = new float[]{cam[0] + 5 * (float) (MX * 0.15), cam[1] + 5 * (float) (MY * 0.15)};
    }

    private static boolean held() {
        return Boolean.TRUE.equals(Mod.staticCall("util.ViewFreeze", "isHeld"));
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            ViewBackTp1202Run r = active;
            if (r == null || mc.player == null || r.error != null) return;
            try {
                r.start(mc.player);
            } catch (Throwable t) {
                r.error = t;
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ViewBackTp1202Run r = active;
            if (r != null && mc.player != null) r.end(mc);
        });
    }

    private void readyBox(LocalPlayer p) {
        // A box to his left-behind, off both the BodyAim's aim and his view.
        Vec3 eye = p.getEyePosition();
        Vec3 at = eye.add(Vec3.directionFromRotation(0f, startYaw - 120f).scale(3.0));
        Mod.call(turnFirst, "readyBox", p, new AABB(at.subtract(0.3, 0.3, 0.3), at.add(0.3, 0.3, 0.3)), at, 6.0);
    }

    private void start(LocalPlayer p) {
        tick++;
        if (st.done() > seenTp) {
            seenTp = st.done();
            lastTpTick = tick;
        }
        if (abandon) {
            if (abandonTick < 0) {
                readyBox(p);
                abandonTick = tick;
            }
            return;
        }
        if (step < 0) {
            if (stop || held() || ++free < 3) return;
            free = 0;
            cycles++;
            step = 0;
            if (kind.equals("lapse")) {
                Mod.staticCall("autopuzzles.AutoPuzzleUtil", "rotateCamera", p, p.getYRot() + 150f, 30f);
            } else {
                Mod.call(bodyAim, "turn", p, p.getYRot() + 90f, 0f);
            }
            return;
        }
        step++;
        if (kind.equals("tf")) {
            Mod.call(bodyAim, "tick", p, step < 8);
            Mod.call(turnFirst, "tick", p);
            if (step == 6 || step == 7) readyBox(p);
        }
        if (cycles == 1 && step <= 5) {
            p.turn(MX, MY);
            cam[0] += (float) (MX * 0.15);
            cam[1] += (float) (MY * 0.15);
        }
        if (step > 8 && !held()) step = -1;
    }

    private void end(Minecraft mc) {
        LocalPlayer p = mc.player;
        boolean h = held();
        if (h && holdFrom < 0) holdFrom = tick;
        if (!h && holdFrom >= 0) {
            holds.merge(tick - holdFrom, 1, Integer::sum);
            afterTp = tick - lastTpTick;
            holdFrom = -1;
        }
        if (abandonTick >= 0 && !h && abandonReleased < 0) abandonReleased = tick - abandonTick;
        float d = Math.max(Math.abs(Mth.wrapDegrees(p.getViewYRot(1f) - cam[0])), Math.abs(p.getViewXRot(1f) - cam[1]));
        if (d > worst) {
            worst = d;
            worstTick = tick;
        }
    }

    /** The hand-back's movement packet: look only, on his final view, the first one after a packet off it. */
    private Predicate<net.minecraft.network.protocol.Packet<?>> handBack() {
        boolean[] off = {false};
        return p -> {
            if (!(p instanceof ServerboundMovePlayerPacket m) || !m.hasRotation()) return false;
            if (Math.abs(Mth.wrapDegrees(m.getYRot(0f) - exp[0])) >= 0.05f) {
                off[0] = true;
                return false;
            }
            if (!off[0] || !(p instanceof ServerboundMovePlayerPacket.Rot)) return false;
            off[0] = false;
            return true;
        };
    }

    /** Arena and player are set up by the caller, which also cleans up. */
    static void run(Session c, String kind) throws Exception {
        hook();
        int flags0 = c.scenario().flags().size();
        WireCapture.describe = ViewBack1201Cases::describe;
        WireCapture.start();
        ViewBackTp1202Run r = c.onClient(mc -> {
            try {
                ViewBackTp1202Run n = new ViewBackTp1202Run(kind, mc.player);
                n.st = SameTick.start(SameTick.Act.TP, 1, n.handBack(), 4, 5);
                active = n;
                return n;
            } catch (Exception e) {
                throw new AssertionError("setup", e);
            }
        });
        try {
            for (int t = 0; t < MAX_CYCLES * 16; t++) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                c.ctx().waitTick();
                boolean idle = c.onClient(mc -> {
                    if (r.st.both() >= WANT || r.cycles >= MAX_CYCLES) r.stop = true;
                    return r.error != null || r.stop && r.step < 0 && !held();
                });
                if (idle) break;
            }
            c.ctx().waitTicks(3);
            int[] abandoned = {-1};
            if (kind.equals("tf")) {
                // The owner is never ticked again after its turn, teleports going on for 4 ticks: the lease must end by itself.
                c.onClient(mc -> {
                    r.abandon = true;
                    return null;
                });
                for (int t = 0; t < 40; t++) {
                    if (t < 4) c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    c.ctx().waitTick();
                    abandoned[0] = c.onClient(mc -> r.abandonReleased);
                    if (abandoned[0] >= 0) break;
                }
                c.ctx().waitTicks(3);
            }
            WireCapture.stop();
            float[] end = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot(), held() ? 1f : 0f});
            List<String> wire = new ArrayList<>(WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(w -> w.startsWith("rot ")).toList());
            float turned = 0f;
            for (String w : wire) {
                turned = Math.max(turned, Math.abs(Mth.wrapDegrees(Float.parseFloat(w.split(" ")[1]) - r.startYaw)));
            }
            String last = wire.isEmpty() ? null : wire.get(wire.size() - 1);
            c.note(String.format(Locale.ROOT, "%s with his TP: %d turn(s); hold lengths in ticks (length=times) %s, last hold ended %d tick(s) after the last "
                            + "teleport accept; owner gone mid-turn: hold over after %s; camera off his mouse by at most %.3f deg (tick %d); end body "
                            + "%.2f/%.2f, expected %.2f/%.2f, held %s; turned at most %.1f, last %s", kind, r.cycles, r.holds, r.afterTp,
                    kind.equals("tf") ? abandoned[0] + " tick(s)" : "n/a (every lapse hold is that)", r.worst, r.worstTick, end[0], end[1], r.exp[0], r.exp[1], end[2] > 0, turned, last));
            c.note("same tick: his TP done " + r.st.done() + ", hand-back ticks " + r.st.featureWindows() + ", shared " + r.st.both() + " | " + r.st.report());
            if (r.error != null) throw new AssertionError("the driver failed: " + r.error, r.error);
            c.check(turned > 60f, "no look packet turned the body away from his view: the automation never acted");
            c.check(end[2] == 0f, "the camera is still held after the run");
            c.check(r.holds.keySet().stream().allMatch(n -> n <= MAX_LEASE_TICKS), "a hold lasted longer than its lease: " + r.holds);
            c.check(!kind.equals("tf") || abandoned[0] > 0, "the hold of an owner gone mid-turn never ended");
            c.check(r.worst < 0.01f, kind + ": the camera left the view his mouse steered by " + r.worst + " deg on tick " + r.worstTick);
            c.check(Math.abs(Mth.wrapDegrees(end[0] - r.exp[0])) < 0.01f && Math.abs(end[1] - r.exp[1]) < 0.01f,
                    kind + ": the body ended at " + end[0] + "/" + end[1] + ", not under his view " + r.exp[0] + "/" + r.exp[1]);
            c.check(last != null && Math.abs(Mth.wrapDegrees(Float.parseFloat(last.split(" ")[1]) - r.exp[0])) < 0.01f
                            && Math.abs(Float.parseFloat(last.split(" ")[2]) - r.exp[1]) < 0.01f,
                    kind + ": the last look on the wire (" + last + ") is not his view " + r.exp[0] + "/" + r.exp[1]);
            c.check(r.st.done() > 0, "his TP never went in (nothing tested)");
            c.check(r.st.featureWindows() > 0, "no hand-back look went out while his TP ran");
            c.check(r.st.both() > 0, "his TP never shared a server tick with the hand-back look");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged the hand-back (" + kind + ", act TP)");
        } finally {
            c.onClient(mc -> {
                active = null;
                r.st.close();
                // The abandoned turn is ended for the mod too: while one is out no other aura turns the body, in no later case.
                Mod.call(r.turnFirst, "drop");
                Mod.call(r.turnFirst, "tick", mc.player);
                return null;
            });
        }
    }
}
