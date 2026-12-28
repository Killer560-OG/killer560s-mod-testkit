package dev.testkit.gametest.hx;

import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * His own right click pressed between ticks beside a feature's click (holduse-others-1225). A block click
 * (use_item_on) and an entity click (interact) inside one of GrimAC's ticks is experimental MultiActionsF, so a case
 * runs one of the two as the feature's and the other as his: {@link #press} queues his use key at END, vanilla's
 * handleKeybinds sends it next tick behind every START actor. {@link #judge} reads the wire.
 */
public final class HisUse {

    private static final Identifier LAST = Identifier.parse("testkit:hisuse_last");
    private static boolean hooked;
    private static HisUse active;

    private final Consumer<HisUse> each;
    private final Session c;
    private final int flags0;
    /** END ticks seen so far. */
    public int tick;
    public int presses;

    private HisUse(Session c, Consumer<HisUse> each) {
        this.c = c;
        this.each = each;
        this.flags0 = c.scenario().flags().size();
    }

    /** {@code each} runs on the client at the end of every tick from now until {@link #stop}. */
    public static HisUse start(Session c, Consumer<HisUse> each) {
        HisUse h = new HisUse(c, each);
        c.onClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
                ClientTickEvents.END_CLIENT_TICK.register(LAST, m -> {
                    HisUse a = active;
                    if (a != null && m.player != null) {
                        if (a.onto != null) {
                            aim(m, a.flickStep == 0 ? a.onto : a.away);
                            if (a.flickStep++ == 1) {
                                a.press();
                                a.onto = null;
                            }
                        }
                        a.each.accept(a);
                        a.tick++;
                    }
                });
            }
            WireCapture.describe = p -> p instanceof Packet<?> q ? q.type().id().getPath() : "-";
            WireCapture.start();
            active = h;
            return null;
        });
        return h;
    }

    private Vec3 onto;
    private Vec3 away;
    private int flickStep;

    /**
     * For a feature that clicks what his crosshair was on: his view goes onto {@code onto} at the next tick's end and off
     * it to {@code away}, with his press, at the end of the tick after. The feature clicks at the following START from the
     * old pick while his click goes on the new one, as when he flicks and right clicks inside one tick.
     */
    public void flick(Vec3 onto, Vec3 away) {
        c.onClient(mc -> {
            this.onto = onto;
            this.away = away;
            flickStep = 0;
            return null;
        });
    }

    public static void aim(Minecraft mc, Vec3 p) {
        Vec3 d = p.subtract(mc.player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
    }

    /** A press on every tick the pattern has an 'A' on. */
    public static HisUse pattern(Session c, String ticks) {
        return start(c, h -> {
            if (ticks.charAt(h.tick % ticks.length()) == 'A') {
                h.press();
            }
        });
    }

    public void press() {
        KeyMapping.click(Minecraft.getInstance().options.keyUse.getDefaultKey());
        presses++;
    }

    /** Stops the presses and the capture; safe to call twice. */
    public void stop() {
        c.onClient(mc -> {
            if (active == this) {
                active = null;
            }
            return null;
        });
    }

    /**
     * {@code feature} is the feature's packet ("use_item_on" or "interact"), his is the other one. Passes when the
     * feature clicked at least {@code min} times, his presses went out, the two met (same tick, or his right behind it),
     * never shared a tick, and GrimAC stayed silent.
     */
    public void judge(String what, String feature, int min) {
        c.ctx().waitTicks(5);
        stop();
        String his = feature.equals("interact") ? "use_item_on" : "interact";
        List<List<String>> wire = ticks(WireCapture.snapshot());
        c.onClient(mc -> {
            WireCapture.stop();
            WireCapture.describe = null;
            return null;
        });
        int theirs = 0;
        int mine = 0;
        int both = 0;
        int behind = 0;
        String shared = "-";
        for (int i = 0; i < wire.size(); i++) {
            List<String> w = wire.get(i);
            theirs += java.util.Collections.frequency(w, feature);
            mine += java.util.Collections.frequency(w, his);
            if (w.contains(feature) && w.contains(his)) {
                both++;
                shared = w.toString();
            } else if (i > 0 && w.contains(his) && wire.get(i - 1).contains(feature)) {
                behind++;
            }
        }
        List<String> flags = c.scenario().flags();
        c.note(String.format(Locale.ROOT, "%s: %d %s of the feature, %d %s of his (%d presses), shared ticks %d %s,"
                        + " his right behind %d, GrimAC %d", what, theirs, feature, mine, his, presses, both, shared, behind,
                flags.size() - flags0));
        c.check(theirs >= min, what + ": the feature clicked " + theirs + " time(s), want " + min + " (nothing tested)");
        c.check(presses > 0 && mine >= presses - 2, what + ": only " + mine + " of his " + presses + " right clicks went out");
        c.check(both + behind > 0, what + ": his click never met the feature's (nothing tested)");
        c.check(both == 0, what + ": a block and an entity click in one server tick x" + both + ", GrimAC "
                + flags.stream().skip(flags0).distinct().limit(4).toList());
        c.check(flags.size() == flags0, what + ": GrimAC flagged: " + flags.stream().skip(flags0).distinct().limit(4).toList());
    }

    /** GrimAC's ticks: each up to its movement packet (a teleport's echo aside), or to the tick end when there was none. */
    public static List<List<String>> ticks(List<WireCapture.Sent> sent) {
        List<List<String>> out = new ArrayList<>();
        List<String> w = new ArrayList<>();
        boolean echo = false;
        boolean moved = false;
        for (WireCapture.Sent x : sent) {
            String t = x.text();
            w.add(t);
            boolean move = t.startsWith("move") && !echo;
            echo = ECHO && t.equals("accept_teleportation") || echo && !t.startsWith("move");
            boolean end = t.equals("client_tick_end");
            if (move || end && !moved) {
                out.add(w);
                w = new ArrayList<>();
            }
            moved = move || moved && !end;
        }
        return out;
    }

    /** Whether a movement packet follows each teleport accept (26.2); 26.3's accept carries the position and look itself. */
    private static final boolean ECHO = java.util.Arrays.stream(
            net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket.class.getDeclaredFields())
            .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers())).count() == 1;
}
