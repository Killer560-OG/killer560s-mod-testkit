package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * ragaxe-timer-1223: Ragnarock's sound is the end of the 3 s channel, so the 10 s buff starts there, while the channel and the
 * cooldown (6 s here: the only Mage, level XL) run from the click. Channel and buff count server ticks, the cooldown real time.
 * <ul>
 *   <li>1223-ragtimer-buff-at-sound: the buff shows 10 s at the sound, no channel, and is over 200 ticks later.</li>
 *   <li>1223-ragtimer-channel-from-click: a real right click starts the channel; Hypixel's refusal of a second click inside it changes
 *       nothing; a cancel ends it and leaves the cooldown of that click, during which a click shows no channel; the last item's refusal,
 *       just behind a swap to the axe, is not the axe's.</li>
 *   <li>1223-ragtimer-swap: put away in the tick the channel is through, the sound still starts the buff with the axe's own
 *       strength; put away in the middle, there is none.</li>
 *   <li>1223-ragtimer-server-lag: the server stands still for 2 s in the channel and in the buff; both wait, the cooldown does not.</li>
 * </ul>
 */
final class HxRagTimer1223Cases {

    private static final String CFG = "ragaxe.RagAxeConfig";
    private static final String STATE = "ragaxe.RagAxeState";
    private static final String CLOCK = "util.PerTickServerClock";
    private static final String RAG = "minecraft:iron_axe[custom_data={id:\"RAGNAROCK_AXE\"},lore=[{text:\"Strength: +100\",italic:false}]]";
    private static final String SWORD = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},lore=[{text:\"Strength: +300\",italic:false}]]";
    private static final long COOLDOWN = 6_000;

    private HxRagTimer1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-ragtimer-buff-at-sound", c -> run(c, HxRagTimer1223Cases::buffAtSound));
        s.test("1223-ragtimer-channel-from-click", c -> run(c, HxRagTimer1223Cases::channelFromClick));
        s.test("1223-ragtimer-swap", c -> run(c, HxRagTimer1223Cases::swap));
        s.test("1223-ragtimer-server-lag", c -> run(c, HxRagTimer1223Cases::serverLag));
    }

    private static void run(Session c, Consumer<Session> part) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "StrengthMessage", true)) {
            hub(c);
            c.ctx().waitTicks(30);
            sidebar(c, "template", "dungeon", "floor", "F7");
            Map<String, Object> me = player(self(c), "Mage", null);
            me.put("level", "XL");
            tab(c, "template", "dungeon", "players", List.of(player("HxMateA", "Berserk", null), me));
            c.waitUntil("in F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.waitUntil("the only Mage's cooldown", mc -> Math.abs(((Number) Mod.staticCall("leapmenu.PartyTracker",
                    "mageCooldownMultiplier")).doubleValue() - COOLDOWN / 20_000.0) < 0.001, 100);
            part.accept(c);
        } finally {
            c.onClient(mc -> Mod.staticCall(CLOCK, "holdForTest", 0));
            for (int s : new int[]{0, 1}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }

    /** The axe in hand (a sword beside it), no timer from an earlier cast. */
    private static void fresh(Session c) {
        c.hx().give(0, RAG);
        c.hx().give(1, SWORD);
        select(c, 0);
        c.ctx().waitTicks(10);
        c.onClient(mc -> Mod.staticCall(STATE, "reset"));
    }

    private static void select(Session c, int slot) {
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            return null;
        });
    }

    private static void sound(Session c) {
        c.hx().sound("minecraft:entity.wolf.death", 1.0, 1.4920635);
    }

    /** A real press of his use key; the timers right after it. */
    private static long[] click(Session c) {
        c.ctx().getInput().pressKey(o -> o.keyUse);
        c.ctx().waitTick();
        return left(c);
    }

    /** The most a channel shows in the next {@code ticks}. */
    private static long channelShown(Session c, int ticks) {
        long most = 0;
        for (int i = 0; i < ticks; i++) {
            c.ctx().waitTick();
            most = Math.max(most, left(c)[0]);
        }
        return most;
    }

    /** The click that starts a cast; ends when its channel shows. Returns the timers right after the click. */
    private static long[] cast(Session c) {
        long[] at = click(c);
        long[] t = at;
        for (int i = 0; i < 12 && t[0] == 0; i++) {
            c.ctx().waitTick();
            t = left(c);
        }
        c.note("after the click: " + say(t));
        c.check(t[0] > 2_000 && Math.abs(t[0] - channel(at, t)) <= 100, "the click started no 3 s channel: " + say(t));
        c.check(t[1] == 0, "a buff is shown inside the channel: " + say(t));
        return at;
    }

    /** What the channel of the click {@code at} has left at {@code t}, by the server tick clock. */
    private static long channel(long[] at, long[] t) {
        return 3_000 - (t[4] - at[4]) * 50;
    }

    /** What the cooldown of the click {@code at} has left at {@code t}, in real time. */
    private static long cooldown(long[] at, long[] t) {
        return Math.max(0, at[3] + COOLDOWN - t[3]);
    }

    /** {channel, buff, cooldown left in ms, now in ms, the server tick clock}. */
    private static long[] left(Session c) {
        return c.onClient(mc -> new long[]{ms("channelRemainingMs"), ms("buffRemainingMs"), ms("cooldownRemainingMs"),
                System.currentTimeMillis(), ((Number) Mod.staticCall(CLOCK, "now")).longValue()});
    }

    private static long ms(String query) {
        return ((Number) Mod.staticCall(STATE, query)).longValue();
    }

    private static String say(long[] t) {
        return "channel " + t[0] + ", buff " + t[1] + ", cooldown " + t[2] + " ms left";
    }

    private static void buffAtSound(Session c) {
        fresh(c);
        sound(c);
        c.waitUntil("a Ragnarock timer", mc -> ms("cooldownRemainingMs") > 0, 40);
        long[] t = left(c);
        c.note("at the sound: " + say(t));
        c.check(t[1] > 9_300 && t[1] <= 10_000, "the buff does not start at the sound: " + say(t));
        c.check(t[0] == 0, "a channel is shown after the sound that ends it: " + say(t));
        c.check(t[2] > COOLDOWN - 3_000 - 700 && t[2] <= COOLDOWN - 3_000, "the cooldown did not start 3 s before the sound: " + say(t));
        c.waitUntil("the buff to run out", mc -> ms("buffRemainingMs") == 0, 260);
        long took = left(c)[4] - t[4];
        c.note("the buff ran out " + took + " ticks after that");
        c.check(took > 185 && took <= 202, "the buff ended " + took + " ticks after its start, want about 200");
    }

    private static void channelFromClick(Session c) {
        fresh(c);
        long[] at = cast(c);
        c.ctx().waitTicks(5);
        click(c);
        c.hx().chat("\u00a7cThis ability is on cooldown for 6s.");
        c.ctx().waitTicks(5);
        long[] t = left(c);
        c.note("after a second click inside the channel: " + say(t));
        c.check(Math.abs(t[0] - channel(at, t)) <= 100, "the second click moved the channel: " + say(t) + ", want about " + channel(at, t));
        c.hx().chat("\u00a7cRagnarock was cancelled due to taking damage!");
        c.waitUntil("the canceled channel to go", mc -> ms("channelRemainingMs") == 0, 40);
        t = left(c);
        c.note("after the cancel: " + say(t));
        c.check(Math.abs(t[2] - cooldown(at, t)) < 250, "the canceled cast's cooldown is not the click's: " + say(t) + ", want about " + cooldown(at, t));
        c.check(t[1] == 0, "a canceled cast shows a buff: " + say(t));
        click(c);
        c.check(channelShown(c, 10) == 0, "a click on cooldown started a channel");
        c.waitUntil("the cooldown's last second", mc -> ms("cooldownRemainingMs") < 800, 160);
        click(c);
        c.hx().chat("\u00a7cThis ability is on cooldown for 1s.");
        c.check(channelShown(c, 10) == 0, "a click refused in the cooldown's last second showed a channel");
        c.waitUntil("the cooldown to end", mc -> ms("cooldownRemainingMs") == 0, 60);
        select(c, 1);
        c.ctx().waitTicks(25);
        select(c, 0);
        c.ctx().waitTicks(2);
        c.hx().chat("\u00a7cThis ability is on cooldown for 9s.");
        c.ctx().waitTicks(5);
        c.check(left(c)[2] == 0, "the last item's refusal set the axe's cooldown: " + say(left(c)));
    }

    private static void swap(Session c) {
        fresh(c);
        long mark = LogTap.mark();
        long[] at = cast(c);
        c.waitUntil("the channel to run out", mc -> ms("channelRemainingMs") == 0, 80);
        select(c, 1);
        c.ctx().waitTicks(2);
        sound(c);
        c.ctx().waitTicks(5);
        long[] t = left(c);
        c.note("put away as the channel ended: " + say(t));
        c.check(t[1] > 9_000 && t[1] <= 10_000, "the buff is not shown after a swap at the end of the channel: " + say(t));
        c.check(Math.abs(t[2] - cooldown(at, t)) < 250, "the cooldown is not the click's: " + say(t) + ", want about " + cooldown(at, t));
        c.check(!logLines(mark, "[CHAT]", "Gained strength: 150").isEmpty(), "the strength line is not the axe's own (150)");

        fresh(c);
        cast(c);
        c.ctx().waitTicks(10);
        select(c, 1);
        c.ctx().waitTicks(5);
        sound(c);
        c.ctx().waitTicks(5);
        t = left(c);
        c.note("put away in the middle of the channel: " + say(t));
        c.check(t[0] == 0 && t[1] == 0, "a cast put away in its channel still shows a timer: " + say(t));
    }

    private static void serverLag(Session c) {
        fresh(c);
        long[] at = cast(c);
        c.onClient(mc -> Mod.staticCall(CLOCK, "holdForTest", 40));
        c.ctx().waitTicks(60);
        long[] t = left(c);
        c.note("3 s on, 2 s of them a stall: " + say(t));
        c.check(t[0] > 1_000 && t[0] < 2_400, "the channel did not wait for the server: " + say(t));
        c.waitUntil("the channel to run out", mc -> ms("channelRemainingMs") == 0, 80);
        select(c, 1);
        c.ctx().waitTicks(2);
        sound(c);
        c.ctx().waitTicks(5);
        t = left(c);
        c.note("at the late sound: " + say(t));
        c.check(t[1] > 9_000 && t[1] <= 10_000, "the late sound started no buff: " + say(t));
        c.check(Math.abs(t[2] - cooldown(at, t)) < 250, "the stall moved the cooldown: " + say(t) + ", want about " + cooldown(at, t));
        c.onClient(mc -> Mod.staticCall(CLOCK, "holdForTest", 40));
        long before = left(c)[1];
        c.ctx().waitTicks(30);
        long after = left(c)[1];
        c.note("the buff over 30 ticks of a stall: " + before + " to " + after + " ms");
        c.check(after > 0 && before - after <= 100, "the buff ran on while the server stood still: " + before + " to " + after + " ms");
    }
}
