package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.hx.HxKit.Settings;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Mod idea-kitcheck-1124 (killer560, 2026-11-23: "sure that sounds good"). 1124-kitcheck drives the real chat path
 * (a "Starting in 5 seconds." line) in an F7 sidebar and asserts: a short kit (2 of 4 leaps, 1 of 2 Superboom TNT, no God
 * Potion in the footer) is reported by name and count, a full kit is checked and reported clean, the same countdown is
 * checked once, an empty footer never reports a God Potion, a Booster Cookie that is not active is reported, nothing
 * outside a dungeon runs, and the inventory and selected slot are untouched (it never clicks, swaps or equips).
 */
final class HxKitCheck1124Cases {

    private static final String CFG = "kitcheck.KitCheckConfig";
    private static final String F = "kitcheck.KitCheckFeature";
    private static final String LEAP = "minecraft:ender_pearl[minecraft:custom_data={id:\"SPIRIT_LEAP\"}]";
    private static final String BOOM = "minecraft:tnt[minecraft:custom_data={id:\"SUPERBOOM_TNT\"}]";
    private static final String GOD = "§aActive Effects\n§dYou have a §cGod Potion §dactive! §f22:00:00";
    private static final String NO_GOD = "§aActive Effects\n§7Strength";

    private HxKitCheck1124Cases() {
    }

    static void register(Session s) {
        s.test("1124-kitcheck", HxKitCheck1124Cases::kitCheck);
        s.test("1208-kitcheck-late-data", HxKitCheck1124Cases::lateData);
        s.test("1208-kitcheck-class-warn", HxKitCheck1124Cases::classWarn);
    }

    private static int checks(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(F, "checks"));
    }

    private static String report(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(F, "lastReport"));
    }

    private static void kit(Session c, int leaps, int boom, String footer) {
        for (int i = 0; i < 8; i++) {
            c.hx().give(i, i < leaps ? LEAP : i >= 4 && i < 4 + boom ? BOOM : "minecraft:air");
        }
        c.hx().tab(List.of("§r§b§lArea: §r§7Catacombs"), null, footer);
        c.ctx().waitTicks(15);
    }

    /** One countdown line through the real chat path; waits for the check (or, when {@code expect} is false, for nothing). */
    private static void countdown(Session c, int secs, boolean expect, String what) {
        // ChatObserver drops an identical line seen within 250 ms, so two runs back to back need a gap.
        c.ctx().waitTicks(8);
        int base = checks(c);
        c.onClient(mc -> {
            Mod.staticCall(F, "resetForTest");
            mc.player.sendSystemMessage(Component.literal("Starting in " + secs + " seconds."));
            return null;
        });
        if (expect) {
            c.waitUntil(what, mc -> (Integer) Mod.staticCall(F, "checks") == base + 1, 20);
        } else {
            c.ctx().waitTicks(15);
            c.check(checks(c) == base, what + ": a check ran (" + checks(c) + " vs " + base + ")");
        }
    }

    private static void kitCheck(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Leaps", 4)
                .with(CFG, "Boom", 2).with(CFG, "Decoys", 0).with(CFG, "Arrows", 0).with(CFG, "GodPotion", true)
                .with(CFG, "Cookie", false)) {
            HxKit.dungeon(c);
            int slot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
            // Short kit: named with counts.
            kit(c, 2, 1, NO_GOD);
            countdown(c, 5, true, "the short-kit check");
            String r = report(c);
            c.check(r != null && r.contains("Spirit Leap 2/4") && r.contains("Superboom TNT 1/2") && r.contains("God Potion"),
                    "short-kit report was '" + r + "'");
            // Full kit: checked, nothing short.
            kit(c, 4, 2, GOD);
            countdown(c, 5, true, "the full-kit check");
            c.check(report(c) == null, "a full kit reported '" + report(c) + "'");
            // Once per countdown: the next line of the same countdown does not check again.
            int base = checks(c);
            c.onClient(mc -> {
                mc.player.sendSystemMessage(Component.literal("Starting in 4 seconds."));
                return null;
            });
            c.ctx().waitTicks(15);
            c.check(checks(c) == base, "the same countdown checked twice (" + checks(c) + " vs " + base + ")");
            // A footer that has not loaded never reports a God Potion.
            kit(c, 4, 2, "");
            countdown(c, 5, false, "the empty-footer first line (waits for the footer)");
            countdown(c, 1, true, "the empty-footer last line");
            c.check(report(c) == null, "an empty footer reported '" + report(c) + "'");
            // A Booster Cookie that is not active.
            try (Settings cookie = new Settings(c).with(CFG, "Cookie", true)) {
                kit(c, 4, 2, GOD + "\n§6Cookie Buff\n§7Not active! Obtain booster cookies from the community shop");
                countdown(c, 5, true, "the cookie check");
                String cr = report(c);
                c.check(cr != null && cr.contains("Booster Cookie") && !cr.contains("Spirit"), "cookie report was '" + cr + "'");
            }
            // Never clicks, swaps or equips: the selected slot and the counts are as they were.
            c.check(c.onClient(mc -> mc.player.getInventory().getSelectedSlot()) == slot, "the selected slot moved");
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(3).getCount()) == 1, "the leap stack changed");
            // Outside a dungeon nothing runs.
            HxKit.hub(c);
            countdown(c, 5, false, "the hub countdown");
        }
    }

    /** The switch is on at the first run and the floor is unknown at the first lines: no silent skip, one warning once it is known. */
    private static void lateData(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Leaps", 4).with(CFG, "Boom", 0)
                .with(CFG, "Decoys", 0).with(CFG, "Arrows", 0).with(CFG, "GodPotion", false).with(CFG, "Cookie", false)) {
            HxKit.hub(c);
            countdown(c, 5, false, "a countdown line with no floor yet");
            HxKit.dungeon(c);
            kit(c, 2, 0, NO_GOD);
            int base = checks(c);
            c.onClient(mc -> {
                mc.player.sendSystemMessage(Component.literal("Starting in 4 seconds."));
                return null;
            });
            c.waitUntil("the check once the floor is known", mc -> (Integer) Mod.staticCall(F, "checks") == base + 1, 20);
            String r = report(c);
            c.check(r != null && r.contains("Spirit Leap 2/4"), "late-floor report was '" + r + "'");
            c.onClient(mc -> {
                mc.player.sendSystemMessage(Component.literal("Starting in 3 seconds."));
                mc.player.sendSystemMessage(Component.literal("Starting in 1 second."));
                return null;
            });
            c.ctx().waitTicks(15);
            c.check(checks(c) == base + 1, "the same countdown checked twice (" + checks(c) + " vs " + (base + 1) + ")");
            // Floor still unknown through the whole countdown: the last line checks anyway.
            HxKit.hub(c);
            int base2 = checks(c);
            c.onClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                mc.player.sendSystemMessage(Component.literal("Starting in 1 second."));
                return null;
            });
            c.waitUntil("the last-line check with no floor", mc -> (Integer) Mod.staticCall(F, "checks") == base2 + 1, 20);
        }
    }

    private static void party(Session c, String a, String b) {
        HxKit.sidebar(c, "template", "dungeon", "floor", "F7");
        HxKit.tab(c, "template", "dungeon", "players", List.of(HxKit.player("HxMateA", a, "[MVP+]"),
                HxKit.player("HxMateB", b, null), HxKit.player(HxKit.self(c), "Archer", null)));
        c.waitUntil("in F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        c.waitUntil("the tab classes " + a + "/" + b, mc -> {
            String ca = String.valueOf(Mod.staticCall("leapmenu.PartyTracker", "classOf", "HxMateA"));
            String cb = String.valueOf(Mod.staticCall("leapmenu.PartyTracker", "classOf", "HxMateB"));
            return ca.equalsIgnoreCase(a.startsWith("Bers") ? "BERSERKER" : a) && cb.equalsIgnoreCase(b.startsWith("Bers") ? "BERSERKER" : b);
        }, 100);
        c.ctx().waitTicks(5);
    }

    private static String notes(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(F, "lastNotes"));
    }

    /** A two-run sequence: a duplicate warns once and not again for the same players, a class change is named, a new duplicate warns, a custom Leap Order says nothing. */
    private static void classWarn(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Leaps", 0).with(CFG, "Boom", 0)
                .with(CFG, "Decoys", 0).with(CFG, "Arrows", 0).with(CFG, "GodPotion", false).with(CFG, "Cookie", false)
                .with(CFG, "ClassChange", true).with(CFG, "DupeClass", true)) {
            c.onClient(mc -> {
                Mod.staticCall(F, "resetPartyForTest");
                return null;
            });
            party(c, "Mage", "Mage");
            countdown(c, 1, true, "run 1");
            String n = notes(c);
            c.check(n != null && n.contains("Mage is a duplicate: HxMateA and HxMateB") && !n.contains("changed"), "run 1 notes were '" + n + "'");
            party(c, "Mage", "Mage");
            countdown(c, 1, true, "run 2 (same duplicate)");
            c.check(notes(c) == null, "the same duplicate warned again: '" + notes(c) + "'");
            party(c, "Healer", "Mage");
            countdown(c, 1, true, "run 3 (class change)");
            n = notes(c);
            c.check(n != null && n.contains("HxMateA changed class: Mage -> Healer") && !n.contains("duplicate"), "run 3 notes were '" + n + "'");
            party(c, "Mage", "Mage");
            countdown(c, 1, true, "run 4 (a new duplicate)");
            n = notes(c);
            c.check(n != null && n.contains("HxMateA changed class: Healer -> Mage") && n.contains("Mage is a duplicate"), "run 4 notes were '" + n + "'");
            // A custom Leap Order: duplicates are expected, nothing is said; a class change still is.
            c.onClient(mc -> {
                Mod.call(Mod.staticCall("leapmenu.LeapMenuConfig", "getInstance"), "setDefaultOrder", Mod.enumValue("leapmenu.LeapOrderMode", "CLASS_AZ"));
                Mod.staticCall(F, "resetPartyForTest");
                return null;
            });
            try {
                party(c, "Berserk", "Berserk");
                countdown(c, 1, true, "run 5 (custom order, duplicate)");
                c.check(notes(c) == null, "a duplicate was reported under a custom Leap Order: '" + notes(c) + "'");
                party(c, "Healer", "Berserk");
                countdown(c, 1, true, "run 6 (custom order, class change)");
                n = notes(c);
                c.check(n != null && n.contains("HxMateA changed class: Berserker -> Healer"), "run 6 notes were '" + n + "'");
            } finally {
                c.onClient(mc -> {
                    Mod.call(Mod.staticCall("leapmenu.LeapMenuConfig", "getInstance"), "setDefaultOrder", Mod.enumValue("leapmenu.LeapOrderMode", "ODIN"));
                    return null;
                });
            }
        }
    }
}
