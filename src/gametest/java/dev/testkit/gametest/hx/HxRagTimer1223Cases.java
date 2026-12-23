package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * ragaxe-timer-1223: Ragnarock's sound is the end of the 3 s channel, so the 10 s buff starts there, while the channel and the
 * cooldown (6 s here: the only Mage, level XL) run from the click.
 * <ul>
 *   <li>1223-ragtimer-buff-at-sound: the buff shows 10 s at the sound, no channel, and is over 10 s later.</li>
 *   <li>1223-ragtimer-channel-from-click: a real right click starts the 3 s channel; Hypixel's refusal of a second click inside
 *       it changes nothing; a cancel ends it and leaves the cooldown of that click, during which a click starts no channel.</li>
 *   <li>1223-ragtimer-swap: put away in the tick the channel is through, the sound still starts the buff with the axe's own
 *       strength; put away in the middle, there is none.</li>
 * </ul>
 */
final class HxRagTimer1223Cases {

    private static final String CFG = "ragaxe.RagAxeConfig";
    private static final String STATE = "ragaxe.RagAxeState";
    private static final String RAG = "minecraft:iron_axe[custom_data={id:\"RAGNAROCK_AXE\"},lore=[{text:\"Strength: +100\",italic:false}]]";
    private static final String SWORD = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},lore=[{text:\"Strength: +300\",italic:false}]]";
    private static final long COOLDOWN = 6_000;

    private HxRagTimer1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-ragtimer-buff-at-sound", c -> run(c, HxRagTimer1223Cases::buffAtSound));
        s.test("1223-ragtimer-channel-from-click", c -> run(c, HxRagTimer1223Cases::channelFromClick));
        s.test("1223-ragtimer-swap", c -> run(c, HxRagTimer1223Cases::swap));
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

    /** The click that starts a cast: the 3 s channel runs. Returns when it began. */
    private static long cast(Session c) {
        long[] t = click(c);
        c.note("after the click: " + say(t));
        c.check(t[0] > 2_300 && t[0] <= 3_000, "the click started no 3 s channel: " + say(t));
        c.check(t[1] == 0, "a buff is shown inside the channel: " + say(t));
        return t[3] + t[0] - 3_000;
    }

    /** {channel, buff, cooldown, now} in ms. */
    private static long[] left(Session c) {
        return c.onClient(mc -> new long[]{ms("channelRemainingMs"), ms("buffRemainingMs"), ms("cooldownRemainingMs"),
                System.currentTimeMillis()});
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
        long took = left(c)[3] - t[3];
        c.note("the buff ran out " + took + " ms after that");
        c.check(took > 9_000 && took < 10_500, "the buff ended " + took + " ms after its start, want about 10 s");
    }

    private static void channelFromClick(Session c) {
        fresh(c);
        long clicked = cast(c);
        c.ctx().waitTicks(10);
        click(c);
        c.hx().chat("\u00a7cThis ability is on cooldown for 6s.");
        c.ctx().waitTicks(5);
        long[] t = left(c);
        long want = clicked + 3_000 - t[3];
        c.note("after a second click inside the channel: " + say(t));
        c.check(Math.abs(t[0] - want) < 250, "the second click moved the channel: " + say(t) + ", want about " + want);
        c.hx().chat("\u00a7cRagnarock was cancelled due to taking damage!");
        c.waitUntil("the canceled channel to go", mc -> ms("channelRemainingMs") == 0, 40);
        t = left(c);
        want = clicked + COOLDOWN - t[3];
        c.note("after the cancel: " + say(t));
        c.check(Math.abs(t[2] - want) < 250, "the canceled cast's cooldown is not the click's: " + say(t) + ", want about " + want);
        c.check(t[1] == 0, "a canceled cast shows a buff: " + say(t));
        t = click(c);
        c.check(t[0] == 0 && t[2] > 1_000, "a click on cooldown started a channel: " + say(t));
    }

    private static void swap(Session c) {
        fresh(c);
        long mark = LogTap.mark();
        long clicked = cast(c);
        c.waitUntil("the channel to run out", mc -> ms("channelRemainingMs") == 0, 80);
        select(c, 1);
        c.ctx().waitTicks(2);
        sound(c);
        c.ctx().waitTicks(5);
        long[] t = left(c);
        long want = clicked + COOLDOWN - t[3];
        c.note("put away as the channel ended: " + say(t));
        c.check(t[1] > 9_000 && t[1] <= 10_000, "the buff is not shown after a swap at the end of the channel: " + say(t));
        c.check(Math.abs(t[2] - want) < 250, "the cooldown is not the click's: " + say(t) + ", want about " + want);
        c.check(!logLines(mark, "[CHAT]", "Gained strength: 150").isEmpty(), "the strength line is not the axe's own (150)");

        fresh(c);
        cast(c);
        c.ctx().waitTicks(15);
        select(c, 1);
        c.ctx().waitTicks(5);
        sound(c);
        c.ctx().waitTicks(5);
        t = left(c);
        c.note("put away in the middle of the channel: " + say(t));
        c.check(t[0] == 0 && t[1] == 0, "a cast put away in its channel still shows a timer: " + say(t));
    }
}
