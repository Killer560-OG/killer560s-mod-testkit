package dev.testkit.gametest;

import com.google.gson.JsonElement;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the pair cases share ({@code 1222-pairs-*}: two automations of the mod at once, in the room session and the boss one).
 * A pair is judged on the wire ({@link WireTicks}) and by GrimAC, once with its own checks and once, in the row ending in -x,
 * with its experimental ones switched on for this player ({@link #grim}); a pair that had a case already only gets its -x row.
 * Pairs that cannot meet have none: AP3, Auto Terminals and Breaker Aura act in a boss fight only, Auto Clear, Auto Routes
 * and Auto Draft in a clear only.
 */
public final class Pairs1222 {

    private static final String CHARGE = "blink.BlinkCharge";
    private static final String BLINK = "blink.BlinkConfig";
    private static final String HOLD = "util.MoveHold";
    /** The draft's hotbar slot (the seventh). */
    public static final int DRAFT = 6;
    private static final int DRAFT_REST = 10;

    private static Boolean experimental;
    private static boolean hooked;
    private static volatile Predicate<Minecraft> drafting;
    private static int rest;

    private Pairs1222() {
    }

    /** What the running pair row set GrimAC's experimental checks to; null outside one (the server's config decides). */
    public static Boolean experimental() {
        return experimental;
    }

    /** {@code body} with GrimAC's experimental checks {@code on} or off for this player, put back after it. */
    public static Session.Case grim(boolean on, Session.Case body) {
        return c -> {
            boolean was = switchTo(c, on);
            experimental = on;
            try {
                body.run(c);
                c.ctx().waitTicks(10);
            } finally {
                experimental = null;
                switchTo(c, was);
            }
        };
    }

    private static boolean switchTo(Session c, boolean on) {
        JsonElement was = c.hx().call("boss.grim.experimental", "on", on);
        c.check(was.getAsJsonPrimitive().isBoolean(), "GrimAC does not know the player: " + was + " (nothing tested)");
        return was.getAsBoolean();
    }

    /** {@code name} under GrimAC's own checks and {@code name}-x under the experimental ones. */
    public static void both(Session s, String name, Session.Case body) {
        s.test(name, grim(false, body));
        s.test(name + "-x", grim(true, body));
    }

    // ---- Auto Draft --------------------------------------------------------------------------------------------------

    /**
     * Auto Draft while {@code when} holds (null: off): a room that fails again and again. As in the mod's own use stage, his
     * input is held until the server has him still, then the draft is taken in hand and right clicked a tick later; the next
     * restart begins {@link #DRAFT_REST} ticks after the click. The draft is a paper with its id, so it is never used up.
     */
    public static void draft(Session c, Predicate<Minecraft> when) {
        if (when != null) {
            c.hx().give(DRAFT, "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]");
            c.waitUntil("the draft in the hotbar", mc -> !mc.player.getInventory().getItem(DRAFT).isEmpty(), 100);
        }
        c.onClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.START_CLIENT_TICK.register(Pairs1222::draftTick);
            }
            rest = 0;
            drafting = when;
            return null;
        });
    }

    private static void draftTick(Minecraft mc) {
        Predicate<Minecraft> when = drafting;
        if (when == null || mc.player == null || rest-- > 0 || !when.test(mc)) {
            return;
        }
        Mod.staticCall(HOLD, "hold");
        if (Boolean.TRUE.equals(Mod.staticCall(HOLD, "stopped", mc.player))
                && ((Number) Mod.staticCall("autopuzzles.PuzzleRestart", "useStepForTest", mc)).intValue() == 2) {
            rest = DRAFT_REST;
        }
    }

    /** A draft's right click on the wire. */
    public static boolean isDraft(WireTicks.Sent p) {
        return p.is("use_item " + DRAFT);
    }

    // ---- Blink Charge ------------------------------------------------------------------------------------------------

    public static long charge(Session c, String counter) {
        return c.onClient(mc -> ((Number) Mod.staticCall(CHARGE, counter)).longValue());
    }

    /** Blink Charge on (his toggle key, a bank of 20 ticks filled standing still) or off with everything it held let go. */
    public static void charging(Session c, boolean on) {
        c.onClient(mc -> {
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", on ? Boolean.FALSE : null);
            Mod.setField(CHARGE, "keyHeldForTest", on ? Boolean.FALSE : null);
            if (on) {
                Mod.set(BLINK, "setChargeMode", Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                Mod.set(BLINK, "setChargeTicks", 20);
                Mod.set(BLINK, "setChatMessages", false);
            } else {
                Mod.staticCall(CHARGE, "reset", "test teardown");
            }
            Mod.set(BLINK, "setEnabled", on);
            return null;
        });
        if (on) {
            key(c, 1);
            for (int i = 0; i < 120 && charge(c, "banked") < 20; i++) {
                c.ctx().waitTick();
            }
            c.check(charge(c, "banked") >= 20, "Blink Charge banked only " + charge(c, "banked") + " tick(s) (nothing tested)");
        }
    }

    private static void key(Session c, int ticks) {
        c.onClient(mc -> {
            Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE);
            return null;
        });
        c.ctx().waitTicks(ticks);
        c.onClient(mc -> {
            Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE);
            return null;
        });
    }

    /** The bank goes out as he walks backwards, his key pressed again: at least one shot must leave. */
    public static void shoot(Session c) {
        long before = charge(c, "shots");
        c.ctx().getInput().holdKey(o -> o.keyDown);
        key(c, 2);
        for (int i = 0; i < 60 && charge(c, "shots") == before; i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(5);
        c.ctx().getInput().releaseKey(o -> o.keyDown);
        c.ctx().waitTicks(20);
        c.check(charge(c, "shots") > before, "the banked ticks never went out (nothing tested)");
    }

    /**
     * Blink Charge beside {@code other}: some of its packets must have left in client ticks Charge was banking (no tick end
     * reached the server in them).
     */
    public static void sharedWithBank(Session c, List<WireTicks.Sent> wire, String what, Predicate<WireTicks.Sent> other) {
        Set<Integer> acted = WireTicks.clientTicks(wire, other);
        Set<Integer> bank = WireTicks.banked(wire);
        Set<Integer> both = new java.util.TreeSet<>(acted);
        both.retainAll(bank);
        c.note(what + " in " + acted.size() + " client tick(s), Charge banked " + bank.size() + ", both in " + both.size() + " " + both);
        c.check(!both.isEmpty(), "no " + what + " left in a tick Blink Charge was banking");
    }
}
