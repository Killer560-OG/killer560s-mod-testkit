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
    private static volatile Predicate<Minecraft> chargeAt;
    private static boolean pressed;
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
        hook(c);
        c.onClient(mc -> {
            rest = 0;
            drafting = when;
            return null;
        });
        if (when == null) {
            c.server().command("item replace entity @p hotbar." + DRAFT + " with minecraft:air");
        }
    }

    private static void hook(Session c) {
        c.onClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.START_CLIENT_TICK.register(Pairs1222::tick);
            }
            return null;
        });
    }

    private static void tick(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        Predicate<Minecraft> at = chargeAt;
        if (pressed) {
            pressed = false;
            Mod.setField(CHARGE, "keyHeldForTest", Boolean.FALSE);
        } else if (at != null && at.test(mc)) {
            chargeAt = null;
            pressed = true;
            Mod.setField(CHARGE, "keyHeldForTest", Boolean.TRUE);
        }
        Predicate<Minecraft> when = drafting;
        if (when == null || rest-- > 0 || !when.test(mc)) {
            return;
        }
        Mod.staticCall(HOLD, "hold");
        boolean stopped = Boolean.TRUE.equals(Mod.staticCall(HOLD, "stopped", mc.player));
        int step = stopped ? ((Number) Mod.staticCall("autopuzzles.PuzzleRestart", "useStepForTest", mc)).intValue() : -1;
        System.out.println("[pairs1222-draft] step " + step + " keys " + mc.player.input.keyPresses + " at " + mc.player.position());
        if (step == 2) {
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

    /**
     * Blink Charge, its key pressed for a tick the first time {@code at} holds (null: off, everything it held let go). A full bank
     * withholds nothing more, so the key has to go down as the other automation starts.
     */
    public static void charging(Session c, Predicate<Minecraft> at) {
        boolean on = at != null;
        hook(c);
        c.onClient(mc -> {
            chargeAt = at;
            Mod.setField("blink.BlinkFeature", "keyHeldForTest", on ? Boolean.FALSE : null);
            Mod.setField(CHARGE, "keyHeldForTest", on ? Boolean.FALSE : null);
            if (on) {
                Mod.set(BLINK, "setChargeMode", Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                Mod.set(BLINK, "setChargeTicks", 20);
                Mod.set(BLINK, "setChatMessages", false);
                Mod.set(BLINK, "setDebugLog", true);
            } else {
                Mod.staticCall(CHARGE, "reset", "test teardown");
            }
            Mod.set(BLINK, "setEnabled", on);
            return null;
        });
    }

    /** The bank goes out as he walks backwards, his key pressed again: at least one shot must leave. */
    public static void shoot(Session c) {
        c.ctx().waitTicks(25); // the answers reach their steady delay, so the bank is covered
        long before = charge(c, "shots");
        c.ctx().getInput().holdKey(o -> o.keyDown);
        chargeAt = mc -> true;
        for (int i = 0; i < 60 && charge(c, "shots") == before; i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(5);
        c.ctx().getInput().releaseKey(o -> o.keyDown);
        c.ctx().waitTicks(20);
        c.check(charge(c, "shots") > before, "the banked ticks never went out (nothing tested)");
    }

    /**
     * Client ticks between the tick end before GrimAC's tick {@code tick} and its action. Not from the tick's first packet:
     * a chunk or teleport answer can open the tick before Charge starts withholding.
     */
    private static int withheld(List<WireTicks.Sent> wire, int tick, Predicate<WireTicks.Sent> action) {
        int before = -1;
        for (WireTicks.Sent p : wire) {
            if (p.tick() < tick) {
                before = p.client();
            } else if (p.tick() == tick && action.test(p)) {
                return before < 0 ? 0 : Math.max(0, p.client() - before - 1);
            }
        }
        return 0;
    }

    /**
     * Blink Charge beside {@code other}: Charge sends the tick an action goes in, so on the wire the two share one of GrimAC's
     * ticks when ticks it had withheld lie between the tick end before and that action. At least one must.
     */
    public static void sharedWithBank(Session c, List<WireTicks.Sent> wire, String what, Predicate<WireTicks.Sent> other) {
        Set<Integer> acted = WireTicks.ticks(wire, other);
        List<String> both = acted.stream().filter(t -> withheld(wire, t, other) > 0)
                .map(t -> withheld(wire, t, other) + " withheld before " + WireTicks.show(wire, t)).toList();
        c.note(what + " in " + acted.size() + " tick(s), " + both.size() + " of them behind ticks Charge withheld: " + both);
        c.check(!both.isEmpty(), "none of " + what + " left in a tick Blink Charge had withheld client ticks of (nothing tested)");
    }
}
