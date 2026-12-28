package dev.testkit.gametest.hx;

import dev.testkit.gametest.hx.HxKit.Settings;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.chat.Component;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1225-hx-arrow-poison (mod arrowpoison-1225): stacks the server puts in his inventory are counted by their SkyBlock id (a plain
 * dye is not), the HUD line is drawn, and taking out a bow with few or none left raises one title and one sound for each of the
 * two states, again after a refill and in a new run. Quiet: the card OFF, the warning OFF, enough left, the bow already in hand
 * when they run out, and outside a dungeon with Only In Dungeons ON. Kit Check names the poison when fewer than its setting are
 * there, and says nothing about it while that setting is 0.
 */
final class HxArrowPoison1225Cases {

    private static final String F = "arrowpoison.ArrowPoison";
    private static final String HUD = "arrow_poison";
    private static final String TWILIGHT = "minecraft:purple_dye[minecraft:custom_data={id:\"TWILIGHT_ARROW_POISON\"}]";
    private static final String TOXIC = "minecraft:lime_dye[minecraft:custom_data={id:\"TOXIC_ARROW_POISON\"}]";
    private static final String BOW = "minecraft:bow[minecraft:custom_data={id:\"TERMINATOR\"}]";
    private static final String NONE = "No Arrow Poison! / ";
    private static final String LOW = "Low Arrow Poison! / ";

    private HxArrowPoison1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-arrow-poison", HxArrowPoison1225Cases::poison);
    }

    private static int sounds(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("util.Alerts", "soundsPlayed"));
    }

    private static void put(Session c, int slot, String stack, int count) {
        c.hx().call("give", "slot", slot, "stack", count == 0 ? "minecraft:air" : stack, "count", Math.max(1, count));
    }

    /** Twilight in the hotbar, Toxic in the main inventory; both are counted every half second. */
    private static void have(Session c, int twilight, int toxic) {
        put(c, 2, TWILIGHT, twilight);
        put(c, 20, TOXIC, toxic);
        c.ctx().waitTicks(15);
    }

    private static String shown(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(F, "shown"));
    }

    private static void line(Session c, String expected) {
        String got = shown(c);
        c.check(got.equals(expected), "the line is '" + got + "', not '" + expected + "'");
    }

    private static void hold(Session c, int slot) {
        run(c, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(slot));
        c.ctx().waitTicks(4);
    }

    /** Puts the bow away and takes it out: exactly {@code expected} ("title / subtitle", "" for none), with its sound. */
    private static void takeOut(Session c, String what, String expected, boolean sound) {
        hold(c, 1);
        clearTitle(c);
        int before = sounds(c);
        hold(c, 0);
        raised(c, what, expected, before, sound);
    }

    private static void clearTitle(Session c) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("compat.McCompat", "setTitle", mc, Component.literal("-"));
            Mod.staticCall("compat.McCompat", "setSubtitle", mc, Component.literal("-"));
        });
    }

    private static void raised(Session c, String what, String expected, int before, boolean sound) {
        String title = c.onClient(HxAlerts1025Cases::guiTitle);
        String got = title == null || title.equals("-") ? "" : title + " / " + c.onClient(HxDocDhud1101Cases::guiSubtitle);
        int played = sounds(c) - before;
        c.check(got.equals(expected), what + " showed '" + got + "', not '" + expected + "'");
        c.check(played == (expected.isEmpty() || !sound ? 0 : 1), what + " played " + played + " sounds");
    }

    private static void newRun(Session c) {
        run(c, () -> Mod.setField("secrets.DungeonRun", "generation", (Integer) Mod.staticCall("secrets.DungeonRun", "generation") + 1));
    }

    private static boolean drawn(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall("hud.HudSeen", "drawnRecently", HUD));
    }

    private static void poison(Session c) {
        Object cfg = Mod.field(F, "CFG");
        try {
            dungeon(c);
            put(c, 0, BOW, 1);
            put(c, 1, "minecraft:stone", 1);
            put(c, 3, "minecraft:purple_dye", 17);
            hold(c, 1);
            run(c, () -> {
                Mod.call(cfg, "setEnabled", false);
                Mod.staticCall("hud.HudSeen", "forget", HUD);
            });
            have(c, 0, 0);
            takeOut(c, "the card OFF, no poison", "", true);
            c.check(!drawn(c), "the HUD line was drawn with the card OFF");

            run(c, () -> Mod.call(cfg, "setEnabled", true));
            hold(c, 1);
            newRun(c);
            have(c, 40, 30);
            line(c, "Twilight 40  Toxic 30");
            c.waitUntil("the Arrow Poison line is drawn", mc -> (Boolean) Mod.staticCall("hud.HudSeen", "drawnRecently", HUD), 60);
            takeOut(c, "70 left", "", true);
            have(c, 20, 5);
            line(c, "Twilight 20  Toxic 5");
            takeOut(c, "25 left", LOW + "Twilight 20  Toxic 5", true);
            takeOut(c, "25 left, said before", "", true);
            clearTitle(c);
            int before = sounds(c);
            have(c, 0, 0);
            line(c, "Twilight 0  Toxic 0");
            raised(c, "running out with the bow in hand", "", before, true);
            takeOut(c, "none left", NONE + "Twilight 0  Toxic 0", true);
            takeOut(c, "none left, said before", "", true);
            have(c, 64, 0);
            takeOut(c, "refilled to 64", "", true);
            have(c, 10, 0);
            takeOut(c, "10 left after a refill", LOW + "Twilight 10  Toxic 0", true);
            newRun(c);
            takeOut(c, "10 left in a new run", LOW + "Twilight 10  Toxic 0", true);

            run(c, () -> Mod.call(cfg, "set", "kind", 2));
            c.ctx().waitTicks(12);
            line(c, "Toxic 0");
            takeOut(c, "Toxic alone, none left", NONE + "Toxic 0", true);
            run(c, () -> Mod.call(cfg, "set", "kind", 1));
            c.ctx().waitTicks(12);
            line(c, "Twilight 10");
            run(c, () -> {
                Mod.call(cfg, "set", "kind", 0);
                Mod.call(cfg, "set", "sound", false);
            });
            newRun(c);
            c.ctx().waitTicks(12);
            takeOut(c, "with the sound OFF", LOW + "Twilight 10  Toxic 0", false);
            run(c, () -> {
                Mod.call(cfg, "set", "sound", true);
                Mod.call(cfg, "set", "warn", false);
            });
            newRun(c);
            takeOut(c, "with the warning OFF", "", true);
            line(c, "Twilight 10  Toxic 0");

            run(c, () -> Mod.call(cfg, "set", "warn", true));
            hub(c);
            c.ctx().waitTicks(12);
            line(c, "");
            takeOut(c, "in the hub with Only In Dungeons ON", "", true);
            hold(c, 1); // a bow already in hand is warned about as soon as the line comes back
            run(c, () -> Mod.call(cfg, "set", "dungeonsOnly", false));
            newRun(c);
            c.ctx().waitTicks(12);
            line(c, "Twilight 10  Toxic 0");
            takeOut(c, "in the hub with Only In Dungeons OFF", LOW + "Twilight 10  Toxic 0", true);
            kitCheck(c);
            c.note("counted 40+30, warned at 25 and 0 once each, again after a refill and in a new run; 6 quiet cases; Kit Check 20/64");
        } finally {
            run(c, () -> Mod.call(cfg, "load"));
            newRun(c);
            for (int slot : new int[]{0, 1, 2, 3, 20}) {
                put(c, slot, "minecraft:air", 0);
            }
            dungeon(c);
        }
    }

    private static void kitCheck(Session c) {
        String kit = "kitcheck.KitCheckConfig";
        try (Settings set = new Settings(c).with(kit, "Enabled", true).with(kit, "Leaps", 0).with(kit, "Boom", 0).with(kit, "Decoys", 0)
                .with(kit, "Arrows", 0).with(kit, "GodPotion", false).with(kit, "Cookie", false).with(kit, "Poison", 64)) {
            dungeon(c);
            have(c, 15, 5);
            HxKitCheck1124Cases.countdown(c, 5, true, "the check with 20 poisons");
            String report = HxKitCheck1124Cases.report(c);
            c.check("Arrow Poison 20/64".equals(report), "Kit Check reported '" + report + "' with 20 of 64");
            have(c, 60, 4);
            HxKitCheck1124Cases.countdown(c, 5, true, "the check with 64 poisons");
            c.check(HxKitCheck1124Cases.report(c) == null, "Kit Check reported '" + HxKitCheck1124Cases.report(c) + "' with 64 of 64");
            try (Settings off = new Settings(c).with(kit, "Poison", 0)) {
                have(c, 0, 0);
                HxKitCheck1124Cases.countdown(c, 5, true, "the check with the poison setting at 0");
                c.check(HxKitCheck1124Cases.report(c) == null, "Kit Check reported '" + HxKitCheck1124Cases.report(c) + "' with the setting at 0");
            }
        }
    }
}
