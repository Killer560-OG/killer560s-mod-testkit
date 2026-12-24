package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/** ragaxe-auto-cooldown-1214: the Mage cooldown reduction comes from the class level and the team, with no setting. The cooldown
 *  runs from the click, three seconds before the sound these cases play. */
final class HxRagCooldown1214Cases {

    private static final String CFG = "ragaxe.RagAxeConfig";
    private static final String ABILITY = "abilitycooldown.AbilityCooldownConfig";
    private static final String RAG = "minecraft:iron_axe[custom_data={id:\"RAGNAROCK_AXE\"},lore=[{text:\"Strength: +100\",italic:false}]]";

    private HxRagCooldown1214Cases() {
    }

    static void register(Session s) {
        s.test("1214-ragcd-solo-mage", c -> run(c, "Mage", "Berserk", null, 3_000));
        s.test("1214-ragcd-two-mages", c -> run(c, "Mage", "Mage", null, 8_000));
        s.test("1214-ragcd-hypixel-line", c -> run(c, "Mage", "Berserk", "\u00a7a[Mage] \u00a77Cooldown Reduction \u00a7c41% \u00a77-> \u00a7a66%", 3_800));
        s.test("1214-ragcd-non-mage", HxRagCooldown1214Cases::nonMage);
    }

    /** A dungeon where he is {@code cls} XL and the one mate is {@code mate}. */
    private static void team(Session c, String cls, String mate) {
        hub(c);
        c.ctx().waitTicks(30);
        sidebar(c, "template", "dungeon", "floor", "F7");
        Map<String, Object> me = player(self(c), cls, null);
        me.put("level", "XL");
        tab(c, "template", "dungeon", "players", List.of(player("HxMateA", mate, null), me));
        c.waitUntil("in F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        c.ctx().waitTicks(40);
    }

    private static void cast(Session c) {
        c.hx().give(0, RAG);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            return null;
        });
        c.ctx().waitTicks(5);
        // An earlier cast's timer must not pass for this one.
        c.onClient(mc -> Mod.staticCall("ragaxe.RagAxeState", "reset"));
        c.hx().sound("minecraft:entity.wolf.death", 1.0, 1.4920635);
        c.waitUntil("the Rag cooldown started", mc -> left() > 0, 40);
    }

    private static long left() {
        return ((Number) Mod.staticCall("ragaxe.RagAxeState", "cooldownRemainingMs")).longValue();
    }

    private static void expect(Session c, String what, long ms) {
        long got = c.onClient(mc -> left());
        c.note(what + ": " + got + " ms left");
        c.check(got <= ms && got > ms - 700, what + " cooldown is " + got + " ms, expected about " + ms);
    }

    private static void run(Session c, String cls, String mate, String line, long ms) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            team(c, cls, mate);
            if (line != null) {
                c.hx().chat(line);
                c.ctx().waitTicks(5);
            }
            cast(c);
            expect(c, cls + " with " + mate, ms);
        } finally {
            hub(c);
        }
    }

    /** No reduction off Mage, Hypixel's "on cooldown" line corrects the timer, and Ability Cooldowns follows the class. */
    private static void nonMage(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(ABILITY, "Enabled", true)
                .with(ABILITY, "ActionBarDetection", true)) {
            team(c, "Archer", "Berserk");
            cast(c);
            expect(c, "Archer", 17_000);
            c.ctx().getInput().pressKey(o -> o.keyUse); // the line answers a click with the axe
            c.ctx().waitTicks(2);
            c.hx().chat("\u00a7cThis ability is on cooldown for 9s.");
            c.ctx().waitTicks(5);
            expect(c, "after Hypixel said 9s", 9_000);
            ability(c, "Archer", 5_000);
            team(c, "Mage", "Berserk");
            ability(c, "solo Mage XL", 1_500);
        } finally {
            hub(c);
        }
    }

    private static void ability(Session c, String who, long ms) {
        c.onClient(mc -> Mod.staticCall("abilitycooldown.AbilityCooldownState", "reset"));
        c.hx().overlay("\u00a7b-1 Mana (\u00a76x\u00a7b)");
        c.ctx().waitTicks(3);
        c.hx().overlay("\u00a7b-50 Mana (\u00a76Ender Warp\u00a7b)");
        Object bow = c.onClient(mc -> Mod.enumValue("abilitycooldown.ItemAbility", "ENDER_BOW"));
        c.waitUntil("the Ender Bow timer", mc -> (Boolean) Mod.staticCall("abilitycooldown.AbilityCooldownState",
                "isOnCooldown", bow), 40);
        long got = c.onClient(mc -> ((Number) Mod.staticCall("abilitycooldown.AbilityCooldownState",
                "remainingMs", bow)).longValue());
        c.check(got <= ms && got > ms - 700, who + " Ender Bow cooldown is " + got + " ms, expected about " + ms);
    }
}
