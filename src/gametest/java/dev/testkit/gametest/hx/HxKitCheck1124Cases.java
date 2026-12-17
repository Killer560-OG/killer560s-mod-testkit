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
        s.test("1210-kitcheck-dupclass-only", HxKitCheck1124Cases::dupOnly);
        s.test("1213-kitshort-wrap", HxKitCheck1124Cases::wrap);
        s.test("1216-kitcheck-arrows-unknown", HxKitCheck1124Cases::arrows);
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

    /** A long "Kit short" subtitle stays within 60% of the screen at every GUI scale, as do other long mod titles. */
    private static void wrap(Session c) {
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        int[] oldWindow = c.onClient(mc -> new int[] {mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight()});
        c.ctx().getInput().resizeWindow(1920, 1080);
        c.ctx().waitTicks(5);
        List<String> bad = new java.util.ArrayList<>();
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Leaps", 16)
                .with(CFG, "Boom", 64).with(CFG, "Decoys", 64).with(CFG, "Arrows", 300).with(CFG, "GodPotion", true)
                .with(CFG, "Cookie", true)) {
            HxKit.dungeon(c);
            for (int gui = 1; gui <= 4; gui++) {
                final int g = gui;
                c.onClient(mc -> {
                    mc.options.guiScale().set(g);
                    mc.resizeGui();
                    return null;
                });
                kit(c, 2, 1, NO_GOD);
                countdown(c, 1, true, "the long short-kit check");
                c.ctx().waitTicks(10);
                if (gui == 2 || gui == 4) {
                    c.ctx().takeScreenshot("1213-kitshort-gui" + gui);
                }
                String r = report(c);
                c.check(r != null && r.contains("God Potion"), "report was '" + r + "'");
                wrapped(c, bad, g, true, "§e" + r);
                c.onClient(mc -> {
                    Mod.staticCall("util.Alerts", "showTitle", "§cA very long reminder title that the player typed to remember things",
                            "", 0, 40, 5);
                    return null;
                });
                c.ctx().waitTicks(10);
                wrapped(c, bad, g, false, "§cA very long reminder title that the player typed to remember things");
            }
            c.check(bad.isEmpty(), String.join("; ", bad));
        } finally {
            c.onClient(mc -> {
                mc.options.guiScale().set(oldGui);
                return null;
            });
            c.ctx().getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            c.ctx().waitTicks(5);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    private static void wrapped(Session c, List<String> bad, int gui, boolean subtitle, String full) {
        String why = c.onClient(mc -> {
            int w = mc.getWindow().getGuiScaledWidth();
            int h = mc.getWindow().getGuiScaledHeight();
            float limit = w * 0.6f;
            try {
                Class.forName("com.killer560.hub.util.TitleWrap");
            } catch (ClassNotFoundException e) {
                float one = mc.font.width(full) * (subtitle ? 2 : 4);
                return one <= limit ? null : "one line " + one + " px wide, limit " + limit;
            }
            int lines = (Integer) Mod.staticCall("util.TitleWrap", "lines", subtitle);
            float wide = (Float) Mod.staticCall("util.TitleWrap", "widestLine", mc.font, subtitle);
            float tall = (Float) Mod.staticCall("util.TitleWrap", "height", subtitle);
            System.out.println("[1213-kitshort-wrap] gui " + gui + " " + w + "x" + h + (subtitle ? " sub " : " title ")
                    + lines + " lines, widest " + wide + " of " + limit + ", tall " + tall);
            return lines >= 1 && wide <= limit && tall <= h / 2f ? null
                    : lines + " lines, widest " + wide + " of " + limit + ", tall " + tall + " of " + h / 2f;
        });
        if (why != null) {
            bad.add("gui " + gui + (subtitle ? " subtitle: " : " title: ") + why);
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

    /**
     * timerbugs-1216: Hypixel shows the quiver stack (slot 9) only while a bow is held, so at the countdown the count was
     * unknown and reported as "Arrows 0/300" every run (12-13..12-15, with a full quiver). Unknown is never reported, a
     * quiver seen once keeps its count after the bow is put away, and a low count is still reported.
     */
    private static void arrows(Session c) {
        String quiver = "minecraft:feather[minecraft:custom_name='Flint Arrow',minecraft:lore=['Arrows Remaining: %s']]";
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Leaps", 0).with(CFG, "Boom", 0)
                .with(CFG, "Decoys", 0).with(CFG, "Arrows", 300).with(CFG, "GodPotion", false).with(CFG, "Cookie", false)) {
            HxKit.dungeon(c);
            forgetQuiver(c);
            c.hx().give(8, "minecraft:nether_star[minecraft:custom_name='SkyBlock Menu (Click)']");
            kit(c, 0, 0, NO_GOD);
            countdown(c, 5, true, "the check with no quiver seen");
            c.check(report(c) == null, "no quiver stack seen, yet reported '" + report(c) + "'");
            c.hx().give(8, quiver.formatted("12"));
            c.ctx().waitTicks(5);
            countdown(c, 5, true, "the check with the bow out (12 arrows)");
            String low = report(c);
            c.check(low != null && low.contains("Arrows 12/300"), "a quiver showing 12 reported '" + low + "'");
            c.hx().give(8, "minecraft:nether_star[minecraft:custom_name='SkyBlock Menu (Click)']");
            c.ctx().waitTicks(5);
            countdown(c, 5, true, "the check after the bow was put away");
            String away = report(c);
            c.check(away != null && away.contains("Arrows 12/300"), "the count last seen was lost: '" + away + "'");
            c.hx().give(8, quiver.formatted("2,880"));
            c.ctx().waitTicks(5);
            countdown(c, 5, true, "the check with a full quiver");
            c.check(report(c) == null, "a quiver of 2,880 reported '" + report(c) + "'");
        } finally {
            c.hx().give(8, "minecraft:air");
            forgetQuiver(c);
        }
    }

    /** Forgets the quiver count last seen (a jar before timerbugs-1216 keeps none). */
    private static void forgetQuiver(Session c) {
        c.onClient(mc -> {
            try {
                Mod.staticCall("quiver.QuiverDisplayFeature", "resetForTest");
            } catch (AssertionError e) {
                c.note("no QuiverDisplayFeature.resetForTest on this jar");
            }
            return null;
        });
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

    private static int sounds(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "soundsPlayed"));
    }

    private static long partyLines(Session c) {
        return c.commands().stream().filter(s -> s.startsWith("pc Duplicate class - Mage: HxMateA and HxMateB")).count();
    }

    private static void forget(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(F, "resetPartyForTest");
            return null;
        });
    }

    /**
     * The one duplicate class warning: it runs with Kit Check off, warns once (a pling, a party line only when asked),
     * and a duplicate class switch saved ON by the old Dungeon Alerts copy comes across once.
     */
    private static void dupOnly(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", false).with(CFG, "ClassChange", true)
                .with(CFG, "DupeClass", true).with(CFG, "DupeSound", true).with(CFG, "DupeParty", false)) {
            forget(c);
            party(c, "Mage", "Mage");
            int p0 = sounds(c);
            countdown(c, 1, true, "the duplicate check with Kit Check off");
            String n = notes(c);
            c.check(n != null && n.equals("Mage is a duplicate: HxMateA and HxMateB"), "notes were '" + n + "'");
            c.check(report(c) == null, "kit items were checked with Kit Check off: '" + report(c) + "'");
            c.ctx().waitTicks(40);
            c.check(sounds(c) == p0 + 1, "expected one pling, got " + (sounds(c) - p0));
            c.check(partyLines(c) == 0, "the party line went with its switch OFF: " + c.commands());
            try (Settings loud = new Settings(c).with(CFG, "DupeSound", false).with(CFG, "DupeParty", true)) {
                forget(c);
                int p1 = sounds(c);
                countdown(c, 1, true, "the party-line check");
                c.ctx().waitTicks(40);
                c.check(partyLines(c) == 1, "expected one party line, sent " + c.commands());
                c.check(sounds(c) == p1, "a pling played with Duplicate Class Sound OFF");
            }
            try (Settings off = new Settings(c).with(CFG, "DupeClass", false)) {
                forget(c);
                countdown(c, 1, false, "both switches off");
            }
        }
        migration(c);
    }

    private static void migration(Session c) {
        c.onClient(mc -> {
            java.nio.file.Path kit = (java.nio.file.Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-kitcheck.json");
            java.nio.file.Path alerts = (java.nio.file.Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-dungeonalerts.json");
            try {
                byte[] kitWas = java.nio.file.Files.exists(kit) ? java.nio.file.Files.readAllBytes(kit) : null;
                byte[] alertsWas = java.nio.file.Files.exists(alerts) ? java.nio.file.Files.readAllBytes(alerts) : null;
                try {
                    java.nio.file.Files.createDirectories(kit.getParent());
                    java.nio.file.Files.createDirectories(alerts.getParent());
                    java.nio.file.Files.writeString(alerts,
                            "{\"duplicateClassAlert\":true,\"duplicateClassParty\":true,\"duplicateClassSound\":false}");
                    java.nio.file.Files.writeString(kit, "{\"enabled\":false,\"dupeClass\":false}");
                    expect(c, "old alert ON", true, false, true);
                    // Turned off afterwards, it stays off although the old key is still in the other file.
                    Object cfg = Mod.cfg(CFG);
                    Mod.call(cfg, "setDupeClass", false);
                    Mod.call(cfg, "save");
                    expect(c, "turned off after the move", false, false, true);
                    // ON in Kit Check only, the old alert off: stays ON, no party line appears.
                    java.nio.file.Files.writeString(alerts, "{\"duplicateClassAlert\":false,\"duplicateClassParty\":true}");
                    java.nio.file.Files.writeString(kit, "{\"dupeClass\":true}");
                    expect(c, "Kit Check switch ON only", true, true, false);
                } finally {
                    restore(kit, kitWas);
                    restore(alerts, alertsWas);
                    Mod.staticCall(CFG, "load");
                }
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            return null;
        });
    }

    private static void expect(Session c, String what, boolean on, boolean sound, boolean partyLine) {
        Mod.staticCall(CFG, "load");
        Object cfg = Mod.cfg(CFG);
        c.check(Boolean.valueOf(on).equals(Mod.call(cfg, "isDupeClass")), what + ": Warn On Duplicate Class is not " + on);
        c.check(Boolean.valueOf(sound).equals(Mod.call(cfg, "isDupeSound")), what + ": the sound is not " + sound);
        c.check(Boolean.valueOf(partyLine).equals(Mod.call(cfg, "isDupeParty")), what + ": the party message is not " + partyLine);
    }

    private static void restore(java.nio.file.Path p, byte[] was) throws java.io.IOException {
        if (was == null) {
            java.nio.file.Files.deleteIfExists(p);
        } else {
            java.nio.file.Files.write(p, was);
        }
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
