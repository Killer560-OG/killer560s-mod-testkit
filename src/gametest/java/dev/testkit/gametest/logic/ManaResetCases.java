package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.network.chat.Component;

/**
 * 2776-logic-mana-world-reset (mod sweep-fix-1021, item 1): Auto Routes and Auto Clear hold an etherwarp while
 * {@code PlayerStatsFeature.manaTooLowForAotv()} is true (the action bar read NOT ENOUGH MANA, or its last mana figure
 * was under 50). Nothing reset that reading, so leaving Hypixel low on mana held every etherwarp in the next world.
 * The mod now clears it whenever {@code client.level} changes. This feeds real action-bar lines through the mod's own
 * reader and goes through two real world changes (title screen to a singleplayer world, and back), each of which must
 * clear the hold. Positive control: the same lines hold the etherwarp in the world they were read in.
 */
final class ManaResetCases {

    static ClientGameTestContext ctx;

    private static final String FEATURE = "playerstats.PlayerStatsFeature";
    private static final String NOT_ENOUGH = "§c§lNOT ENOUGH MANA";
    /** A mana figure under the 50 an Aspect of the Void costs, with the classic quill icon the reader accepts. */
    private static final String LOW_FIGURE = "§c900/900❤     §b20/500✎ Mana";

    private ManaResetCases() {
    }

    private static boolean held() {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "manaTooLowForAotv", (Object) net.minecraft.world.item.ItemStack.EMPTY));
    }

    private static long manaNow() {
        return ctx.computeOnClient(mc -> (Long) Mod.staticCall(FEATURE, "manaNow"));
    }

    private static void actionBar(String text) {
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onActionBar", (Object) Component.literal(text)));
    }

    static void worldReset(LogicCase c) {
        // At the title screen (no world): the reading is taken as it would be on the way out of Hypixel.
        actionBar(NOT_ENOUGH);
        c.check("control: NOT ENOUGH MANA holds an etherwarp", held(), "manaNow " + manaNow());
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(3);
            c.check("a new world clears the hold", !held(), "manaNow " + manaNow());
            c.eq("a new world starts with no mana figure", -1L, manaNow());
            actionBar(LOW_FIGURE);
            c.check("control: a figure under 50 holds an etherwarp in this world", held(), "manaNow " + manaNow());
            c.eq("control: the figure was read", 20L, manaNow());
            ctx.waitTicks(3);
            c.check("control: the hold stays while the world does", held(), "manaNow " + manaNow());
            actionBar(NOT_ENOUGH);
        }
        ctx.waitTicks(3);
        c.check("leaving the world clears the hold", !held(), "manaNow " + manaNow());
        c.eq("leaving the world forgets the figure", -1L, manaNow());
        c.note("NOT ENOUGH MANA and a 20/500 figure each held the etherwarp in their own world; both world changes cleared it");
    }

    private static net.minecraft.world.item.ItemStack aotv(int sneakCost) {
        return item("Ability: Instant Transmission  RIGHT CLICK", "Mana Cost: 23\uE003",
                "Ability: Ether Transmission  SNEAK RIGHT CLICK", "Mana Cost: " + sneakCost + "\uE003");
    }

    /** Lore as his recorder has it: Hypixel's mana icon U+E003 stands right behind the number. */
    private static net.minecraft.world.item.ItemStack item(String... lore) {
        net.minecraft.world.item.ItemStack st = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
        st.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(
                java.util.Arrays.stream(lore).map(l -> (Component) Component.literal(l)).toList()));
        return st;
    }

    private static long cost(net.minecraft.world.item.ItemStack st, boolean sneak) {
        return (Long) Mod.staticCall(FEATURE, "abilityCost", st, sneak);
    }

    private static boolean unpaid(net.minecraft.world.item.ItemStack st) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "warpUnpaid", (Object) st));
    }

    private static boolean heldWith(net.minecraft.world.item.ItemStack st) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(FEATURE, "manaTooLowForAotv", (Object) st));
    }

    /** Real time, not ticks: the mod times uses in flight and regeneration by the clock. */
    private static void settle(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            ctx.waitTick();
        }
    }

    /**
     * 1223-logic-mana-count (his 12-23 runs, 146 refused uses): a figure the server sent before it heard the last warp wiped
     * that warp from the count, and NOT ENOUGH MANA held every warp for the 2 s it hides the figure though the mana for the
     * next ones was back after one.
     */
    static void count(LogicCase c) {
        net.minecraft.world.item.ItemStack st = aotv(72);
        String figure = "\u00a7c900/900\u2764     \u00a7b150/10,000\u270e Mana";
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "resetManaReading"));
        actionBar(figure);
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onUseSent", st, true));
        actionBar(figure);
        c.check("150 with one warp in flight covers one more", !heldWith(st));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onUseSent", st, true));
        actionBar(figure);
        c.check("150 with two warps in flight: the third is held", heldWith(st));
        settle(300);
        actionBar(figure);
        c.check("a figure from well after them holds them already", !heldWith(st));
        actionBar(NOT_ENOUGH);
        long refused = System.currentTimeMillis();
        c.check("NOT ENOUGH MANA holds a warp", heldWith(st));
        settle(700);
        boolean stillHeld = heldWith(st);
        if (System.currentTimeMillis() - refused < 950) {   // a hitch of the PC can last past the pulse
            c.check("nothing is sure to be back after 0.7 s", stillHeld);
        }
        settle(400);
        c.check("one second on, 2% of the maximum is back while the bar still hides the figure", !heldWith(st));
        c.eq("which is", 200L, manaNow());
        ctx.runOnClient(mc -> {
            Mod.staticCall(FEATURE, "onUseSent", st, true);
            Mod.staticCall(FEATURE, "onUseSent", st, true);
        });
        c.check("two warps of it sent: the third is held", heldWith(st));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "resetManaReading"));
        c.note("uses in flight stay counted under a new figure; NOT ENOUGH MANA holds for one pulse, not for its two seconds");
    }

    /** 2026-12-01 Auto Clear: the real Ether Transmission cost was 90 (not 50) and the bar lagged, so three warps went on one
     *  stale 204 and the third was refused. The gate reads the cost from the lore and counts the uses sent since the bar. */
    static void loreCost(LogicCase c) {
        net.minecraft.world.item.ItemStack st = aotv(90);
        c.eq("the sneak ability's cost is read from the lore", 90L, (Long) Mod.staticCall(FEATURE, "abilityCost", st, true));
        c.eq("the plain ability's cost is read from the lore", 23L, (Long) Mod.staticCall(FEATURE, "abilityCost", st, false));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "resetManaReading"));
        actionBar("§c900/900❤     §b80/500✎ Mana");
        c.check("80 mana is short of a 90 warp (the old fixed 50 let it go)", heldWith(st));
        actionBar("§c900/900❤     §b204/500✎ Mana");
        c.check("204 mana covers one 90 warp", !heldWith(st));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onUseSent", st, true));
        c.check("one warp sent, 114 left: the next goes", !heldWith(st));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "onUseSent", st, true));
        c.check("two warps sent before the bar moved, 24 left: the third is held", heldWith(st));
        settle(300);
        actionBar("§c900/900❤     §b150/500✎ Mana");
        c.check("a new bar figure replaces the estimate", !heldWith(st));
        c.eq("a mark before the ability (his Hyperion)", 300L, cost(item("\u29BE Ability: Wither Impact RIGHT CLICK", "Mana Cost: 300\uE003"), false));
        net.minecraft.world.item.ItemStack wand = item("Ability: Gravity Storm LEFT CLICK", "Mana Cost: 1,200\uE003 (10\u16C3)",
                "Ability: Cells Alignment RIGHT CLICK", "Mana Cost: 220\uE003 (10\u16C3)");
        c.eq("the wand's right click, not its left", 220L, cost(wand, false));
        c.eq("no sneak ability on the wand", 0L, cost(wand, true));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "resetManaReading"));
        c.check("nothing known: a lost warp is not put down to mana", !unpaid(st));
        actionBar("\u00a7c900/900\u2764     \u00a7b9,000/9,494\uE003");
        c.check("mana to spare: a lost warp is not put down to mana", !unpaid(st));
        actionBar(NOT_ENOUGH);
        actionBar("\u00a7c900/900\u2764     \u00a7b9,000/9,494\uE003");
        c.check("NOT ENOUGH MANA a moment ago: a lost warp is", unpaid(st) && !heldWith(st));
        ctx.runOnClient(mc -> Mod.staticCall(FEATURE, "resetManaReading"));
        c.note("90 read from the lore; the third warp on a stale 204 is held");
    }
}
