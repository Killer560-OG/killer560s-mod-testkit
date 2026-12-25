package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.chat.Component;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1225-hx-class-reminders (mod classremind-1225): Hypixel's own lines, sent by the server, raise the title and the sound of
 * Class Reminders for the class the tab list gives him. Wish: the boss line reminds until he used it, stays quiet while it is on
 * cooldown, and the ready title comes once for the two lines of one cooldown (Hypixel repeats the first every 30 s). The same
 * for a Tank's Castle of Stone, where Livid is no moment. Quiet: the card OFF, a row OFF, a player's copy of a line, a mate's
 * Wish, an Archer, a "now available" line about the use before this one, while dead and outside a dungeon.
 */
final class HxClassReminders1225Cases {

    private static final String F = "classreminders.ClassReminders";
    private static final String MAXOR = "⚠ Maxor is enraged! ⚠";
    private static final String GOLDOR = "[BOSS] Goldor: You have done it, you destroyed the factory...";
    private static final String LIVID = "[BOSS] Livid: I respect you for making it to here, but I'll be your undoing.";
    private static final String GIANTS = "[BOSS] Sadan: My giants! Unleashed!";
    private static final String WISH_USED = "Your Wish healed you for 8,214 health and granted you an absorption shield with 3,105 health!";
    private static final String WISH_READY = "Wish is ready to use! Press DROP to activate it!";
    private static final String WISH_BACK = "Your Healer ULTIMATE Wish is now available!";
    private static final String CASTLE_READY = "Castle of Stone is ready to use! Press DROP to activate it!";
    private static final String CASTLE_BACK = "Your Tank ULTIMATE Castle of Stone is now available!";

    private HxClassReminders1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-class-reminders", HxClassReminders1225Cases::reminders);
    }

    private static int sounds(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("util.Alerts", "soundsPlayed"));
    }

    /** Sends {@code line} and reads "title / subtitle", "" when none came up; the sound must go with the title. */
    private static String said(Session c, String line, boolean sound) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("compat.McCompat", "setTitle", mc, Component.literal("-"));
            Mod.staticCall("compat.McCompat", "setSubtitle", mc, Component.literal("-"));
        });
        int before = sounds(c);
        c.hx().chat(line);
        c.ctx().waitTicks(4);
        String title = c.onClient(HxAlerts1025Cases::guiTitle);
        String sub = c.onClient(HxDocDhud1101Cases::guiSubtitle);
        boolean shown = title != null && !title.equals("-");
        int played = sounds(c) - before;
        c.check(played == (shown && sound ? 1 : 0), "\"" + line + "\" played " + played + " sounds with title '" + title + "'");
        return shown ? title + " / " + sub : "";
    }

    private static void expect(Session c, String line, String title) {
        String got = said(c, line, true);
        c.check(got.equals(title), "\"" + line + "\" showed '" + got + "', not '" + title + "'");
    }

    private static void ago(Session c, String field, long ms) {
        run(c, () -> Mod.setField(F, field, System.currentTimeMillis() - ms));
    }

    private static void newRun(Session c) {
        run(c, () -> Mod.setField("secrets.DungeonRun", "generation", (Integer) Mod.staticCall("secrets.DungeonRun", "generation") + 1));
    }

    private static void reminders(Session c) {
        Object cfg = Mod.field(F, "CFG");
        try {
            dungeon(c);
            selfClass(c, "Healer");
            run(c, () -> Mod.call(cfg, "setEnabled", false));
            expect(c, MAXOR, "");
            run(c, () -> Mod.call(cfg, "setEnabled", true));
            newRun(c);

            // Ready from the start of a run: Hypixel's 30 s line is no news, the boss lines are the moment.
            expect(c, WISH_READY, "");
            expect(c, "[MVP+] HxMateA: " + MAXOR, "");
            expect(c, MAXOR, "Use Wish! / Maxor is enraged");
            expect(c, GOLDOR, "Use Wish! / Goldor's fight begins");
            expect(c, LIVID, "Use Wish! / Livid's fight begins");
            expect(c, GIANTS, "Use Wish! / Sadan's giants are out");
            expect(c, "HxMateA's Wish healed you for 8,214 health and granted you an absorption shield with 3,105 health!", "");
            expect(c, MAXOR, "Use Wish! / Maxor is enraged");

            // Used: quiet until it is back, then once for the two lines of this cooldown.
            expect(c, WISH_USED, "");
            expect(c, MAXOR, "");
            expect(c, WISH_BACK, "");
            expect(c, MAXOR, "");
            ago(c, "usedAtMs", 120_000L);
            expect(c, WISH_READY, "Wish Ready / ");
            expect(c, WISH_BACK, "");
            expect(c, WISH_READY, "");
            expect(c, MAXOR, "Use Wish! / Maxor is enraged");
            // Used without a heal line: "now available" alone says it came back.
            ago(c, "readyShownAtMs", 150_000L);
            expect(c, WISH_BACK, "Wish Ready / ");

            // Dead: nothing, and the ready title waits for the next line after the revive.
            expect(c, WISH_USED, "");
            run(c, () -> Mod.setField("leapmenu.PartyTracker", "lastHaunt", true));
            expect(c, WISH_READY, "");
            expect(c, GOLDOR, "");
            run(c, () -> Mod.setField("leapmenu.PartyTracker", "lastHaunt", false));
            expect(c, WISH_READY, "Wish Ready / ");

            // A row OFF, and the sound OFF.
            run(c, () -> {
                Mod.call(cfg, "set", "wish_goldor", false);
                Mod.call(cfg, "set", "sound", false);
            });
            expect(c, GOLDOR, "");
            String quiet = said(c, MAXOR, false);
            c.check(quiet.equals("Use Wish! / Maxor is enraged"), "with the sound OFF Maxor showed '" + quiet + "'");
            run(c, () -> {
                Mod.call(cfg, "set", "wish_goldor", true);
                Mod.call(cfg, "set", "sound", true);
            });

            selfClass(c, "Tank");
            newRun(c);
            expect(c, MAXOR, "Use Castle of Stone! / Maxor is enraged");
            expect(c, LIVID, "");
            expect(c, "Used Castle of Stone!", "");
            expect(c, GIANTS, "");
            ago(c, "usedAtMs", 151_000L);
            expect(c, CASTLE_BACK, "Castle of Stone Ready / ");
            expect(c, CASTLE_READY, "");
            expect(c, GIANTS, "Use Castle of Stone! / Sadan's giants are out");

            selfClass(c, "Archer");
            expect(c, MAXOR, "");
            selfClass(c, "Healer");
            expect(c, MAXOR, "Use Wish! / Maxor is enraged");
            hub(c);
            expect(c, MAXOR, "");
            c.note("Healer: 4 boss lines, quiet on cooldown, ready once per cooldown; Tank: Maxor and the giants; Archer, dead, hub, forged: none");
        } finally {
            run(c, () -> {
                Mod.setField("leapmenu.PartyTracker", "lastHaunt", false);
                Mod.call(cfg, "load");
            });
            newRun(c);
            dungeon(c);
        }
    }
}
