package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static dev.testkit.gametest.hx.HxKit.*;
import static dev.testkit.gametest.hx.HxLowball1222Cases.*;

/**
 * Lowball Ads' Auto In New Hub (mod lowball-autosend-1223, cheat build): one saved line by itself on each new SkyBlock Hub
 * server. A hop here is a real world change, after which the sidebar names another server and the tab another island. Every
 * step compares the whole list of lines the server got so far, so a line too many or a late one fails the next step.
 * <ul>
 *   <li>1223-hx-lowball-auto-newhub: a new hub gets one /ac line 2 to 4 s after the world is up; the same server again,
 *       the Dungeon Hub and a hub that got a line in the last 10 minutes get none; 10 minutes later it gets the next one.</li>
 *   <li>1223-hx-lowball-auto-keybind: On Keybind sends none by itself and the key still sends; switched to Auto in a hub
 *       he already stands in, that hub gets none and the next one his next line, also after a restart; a hub that got his
 *       ad from the key gets none by itself.</li>
 *   <li>1223-hx-lowball-auto-drops: no purse for 15 s, a chat screen, the chat cooldown and a hub left at once each drop
 *       that hub's line for good; two quick hub changes send one line, on the second.</li>
 *   <li>1223-hx-lowball-auto-waits: an open menu or a held movement key holds the line until it is closed or let go.</li>
 *   <li>1223-hx-lowball-auto-refused: a same-message refusal does not count that hub and stops nothing; a mute, or no
 *       answer for 10 s, stops the auto send with one line in his own chat until the card is switched off and on.</li>
 * </ul>
 */
final class HxLowballAuto1223Cases {

    private static final String CFG = "lowball.LowballConfig";
    private static final String ADS = "lowball.LowballAds";
    private static final String AUTO = "lowball.AutoLowballAds";
    private static final String COINS = "512,345,678";
    private static final String TEXT1 = "lowballing, purse 512m, visit me";
    private static final String TEXT2 = "k560 second ad line";
    private static final String AD1 = "ac " + TEXT1;
    private static final String AD2 = "ac " + TEXT2;
    private static final String STOPPED = "Auto send stopped";

    private HxLowballAuto1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-lowball-auto-newhub", c -> with(c, at -> newHub(c, at)));
        s.test("1223-hx-lowball-auto-keybind", c -> with(c, at -> onKeybind(c, at)));
        s.test("1223-hx-lowball-auto-drops", c -> with(c, at -> drops(c, at)));
        s.test("1223-hx-lowball-auto-waits", c -> with(c, at -> waits(c, at)));
        s.test("1223-hx-lowball-auto-refused", c -> with(c, at -> refused(c, at)));
    }

    /** The card on with two lines, everything else as a fresh install has it. */
    private static void with(Session c, Consumer<double[]> body) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit build: Lowball Ads never sends by itself there");
            return;
        }
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        try {
            run(c, () -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setAds", true);
                lines(cfg).clear();
                lines(cfg).add("lowballing, purse {purse}, visit me");
                lines(cfg).add(TEXT2);
                Mod.staticCall(ADS, "resetForTest");
                McCompat.setScreen(Minecraft.getInstance(), null);
            });
            body.accept(at);
        } finally {
            run(c, () -> {
                Object cfg = Mod.cfg(CFG);
                lines(cfg).clear();
                Mod.call(cfg, "setAds", false);
                Mod.staticCall(ADS, "resetForTest");
                Mod.call(cfg, "save");
            });
            hub(c);
        }
    }

    /** Another server: a new world, then its sidebar and its tab list. */
    private static void hop(Session c, double[] at, String id, String island, String purse) {
        HxRejoin1111Cases.awayAndBack(c, at[0], at[1], at[2]);
        scoreboard(c, id, purse);
        c.hx().tab(List.of("Area: " + island, "Profile: Test"), null, null);
        // A key pressed under the loading screen does nothing, and a held one is let go when it closes.
        c.waitUntil("the loading screen to close", mc -> McCompat.screen(mc) == null, 100);
    }

    /** Every line the server got this case: by itself (/ac), then by the key or typed (plain chat). */
    private static List<String> got(Session c) {
        List<String> all = new ArrayList<>(commandsStarting(c, "ac "));
        c.events("chat").forEach(e -> all.add(e.get("text").getAsString()));
        return all;
    }

    private static void expect(Session c, String when, String... want) {
        List<String> got = got(c);
        c.check(got.equals(List.of(want)), when + ": the server got " + got + ", expected " + List.of(want));
    }

    /** Waits for line number {@code n}, then 1.5 s more for one too many. */
    private static void arrives(Session c, String when, String... want) {
        c.waitUntil(when + ": the server to get line " + want.length, mc -> got(c).size() >= want.length, 140);
        c.ctx().waitTicks(30);
        expect(c, when, want);
    }

    /** Waits until this world's line is out or dropped: at most the 15 s it may take. */
    private static void decided(Session c) {
        c.waitUntil("this world's ad to be decided", mc -> !(Boolean) Mod.field(AUTO, "waiting"), 400);
        c.ctx().waitTicks(20);
    }

    /** What he sees when Hypixel took the line. */
    private static void taken(Session c, String text) {
        c.hx().chat("§8[§d253§8] §b[MVP§3+§b] " + self(c) + "§f: " + text);
        c.waitUntil("the mod to read the line back", mc -> Mod.field(AUTO, "unanswered") == null, 60);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> hubs() {
        return (Map<String, Long>) Mod.field(AUTO, "SENT");
    }

    /** Made on the client thread: a screen may not be built on the test's. */
    private static void screen(Session c, Supplier<Screen> screen) {
        run(c, () -> McCompat.setScreen(Minecraft.getInstance(), screen.get()));
    }

    private static void newHub(Session c, double[] at) {
        hop(c, at, "m12AB", "Hub", COINS);
        arrives(c, "a new hub", AD1);
        long after = c.onClient(mc -> (Long) Mod.field(AUTO, "sentMs") - (Long) Mod.field("util.JoinDefer", "freeSince"));
        c.check(after >= 2000 && after < 4500, "the ad went out " + after + " ms after the world was up, expected 2 to 4 s");
        taken(c, TEXT1);

        hop(c, at, "m12AB", "Hub", COINS);
        decided(c);
        expect(c, "the server he was on just before", AD1);

        hop(c, at, "m34CD", "Dungeon Hub", COINS);
        decided(c);
        expect(c, "the Dungeon Hub", AD1);

        hop(c, at, "m12AB", "Hub", COINS);
        decided(c);
        expect(c, "back on a hub that got his ad minutes ago", AD1);

        run(c, () -> hubs().replaceAll((id, ms) -> ms - 600_000L));
        hop(c, at, "m34CD", "Dungeon Hub", COINS);
        decided(c);
        hop(c, at, "m12AB", "Hub", COINS);
        arrives(c, "the same hub 10 minutes later", AD1, AD2);
        hop(c, at, "m56EF", "Hub", COINS);
        arrives(c, "another new hub", AD1, AD2, AD1);
        int kept = c.onClient(mc -> hubs().size());
        c.check(kept == 2, "the list of hubs holds " + kept + ", expected the 2 of the last 10 minutes");
        c.note("new hub -> '" + AD1 + "' " + after + " ms after the world was up; same server, Dungeon Hub and a hub done minutes ago -> 0; "
                + "10 minutes later and on another hub -> the next line, one each");
    }

    private static void onKeybind(Session c, double[] at) {
        try {
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setAutoSend", false);
                Mod.call(Mod.cfg(CFG), "setAdKey", KEY);
            });
            hop(c, at, "m12AB", "Hub", COINS);
            c.ctx().waitTicks(120);
            expect(c, "On Keybind on a new hub");
            press(c);
            arrives(c, "On Keybind, one press", TEXT1);
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setAutoSend", true);
                Mod.call(Mod.cfg(CFG), "save");
                Mod.staticCall(CFG, "load"); // as a restart: the turn comes from the file
            });
            c.ctx().waitTicks(120);
            expect(c, "switched to Auto in a hub he already stood in", TEXT1);
            hop(c, at, "m34CD", "Dungeon Hub", COINS);
            decided(c);
            hop(c, at, "m12AB", "Hub", COINS);
            decided(c);
            expect(c, "back on the hub that got his ad from the key", TEXT1);
            hop(c, at, "m56EF", "Hub", COINS);
            arrives(c, "the next hub", AD2, TEXT1);
            press(c);
            c.ctx().waitTicks(80);
            expect(c, "a press inside the ad's own chat cooldown", AD2, TEXT1);
            hop(c, at, "m78GH", "Hub", COINS);
            press(c);
            arrives(c, "the key in Auto mode, right on arrival", AD2, TEXT1, TEXT1);
            decided(c);
            c.ctx().waitTicks(60);
            expect(c, "a hub he already sent to with the key", AD2, TEXT1, TEXT1);
            c.note("On Keybind: 0 by itself, 1 on the key; switched to Auto in that hub -> 0 there and none on coming back to it, the next line "
                    + "on the next hub (turn read back from the file); a hub he sends to with the key on arrival gets no second line");
        } finally {
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setAutoSend", true);
                Mod.call(Mod.cfg(CFG), "setAdKey", -1);
            });
        }
    }

    private static void drops(Session c, double[] at) {
        long stopped0 = said(c, STOPPED);
        hop(c, at, "m1A", "Hub", null);
        decided(c);
        expect(c, "no purse for 15 s");
        scoreboard(c, "m1A", COINS);
        c.ctx().waitTicks(100);
        expect(c, "the purse showing up after that");

        hop(c, at, "m2B", "Hub", COINS);
        hop(c, at, "m3C", "Hub", COINS);
        arrives(c, "two quick hub changes", AD1);
        taken(c, TEXT1);
        c.ctx().waitTicks(100);
        expect(c, "5 s after two quick hub changes", AD1);
        c.check(c.onClient(mc -> hubs().size() == 1 && hubs().containsKey((String) Mod.staticCall("relay.HypixelLocation", "lobbyKey"))),
                "the line is not counted for the second hub");

        hop(c, at, "m4D", "Hub", COINS);
        hop(c, at, "m5E", "Dungeon Hub", COINS);
        decided(c);
        c.ctx().waitTicks(100);
        expect(c, "a hub left at once for the Dungeon Hub", AD1);

        hop(c, at, "m6F", "Hub", COINS);
        screen(c, () -> new ChatScreen("", false));
        decided(c);
        screen(c, () -> null);
        c.ctx().waitTicks(100);
        expect(c, "a chat screen open when it was due", AD1);

        c.hx().chat("§cYou can only chat once every 9 seconds! Ranked users bypass this restriction!");
        hop(c, at, "m7G", "Hub", COINS);
        type(c, "k560 typed line");
        decided(c);
        c.ctx().waitTicks(180);
        expect(c, "inside the chat cooldown when it was due", AD1, "k560 typed line");
        c.check(said(c, STOPPED) == stopped0, "a dropped hub said that auto send stopped");
        c.note("no purse, a hub left at once, a chat screen and the cooldown: 0 lines, none later; two quick hub changes: 1 line, counted for the second");
    }

    private static void waits(Session c, double[] at) {
        hop(c, at, "m1A", "Hub", COINS);
        screen(c, () -> new InventoryScreen(Minecraft.getInstance().player));
        c.ctx().waitTicks(120);
        expect(c, "a menu open");
        c.check(c.onClient(mc -> McCompat.screen(mc) instanceof InventoryScreen), "the menu was closed by something");
        screen(c, () -> null);
        arrives(c, "the menu closed", AD1);
        taken(c, TEXT1);

        hop(c, at, "m2B", "Hub", COINS);
        // Forward and back together: both keys go to the server and he stays where he is.
        keys(c, true);
        try {
            c.ctx().waitTicks(120);
            c.check(c.onClient(mc -> mc.player.input.keyPresses.forward()), "the movement keys were not held");
            expect(c, "movement keys held", AD1);
        } finally {
            keys(c, false);
        }
        arrives(c, "the keys let go", AD1, AD2);
        taken(c, TEXT2);
        c.note("0 lines in 6 s with a menu open, then 1 once closed; 0 in 6 s with movement keys held, then 1 once let go");
    }

    private static void keys(Session c, boolean down) {
        var input = c.ctx().getInput();
        if (down) {
            input.holdKey(o -> o.keyUp);
            input.holdKey(o -> o.keyDown);
        } else {
            input.releaseKey(o -> o.keyUp);
            input.releaseKey(o -> o.keyDown);
        }
    }

    private static void refused(Session c, double[] at) {
        long stopped0 = said(c, STOPPED);
        hop(c, at, "m1A", "Hub", COINS);
        arrives(c, "a new hub", AD1);
        c.hx().chat("§cYou cannot say the same message twice!");
        c.ctx().waitTicks(220);
        c.check(said(c, STOPPED) == stopped0, "a same-message refusal stopped the auto send");
        hop(c, at, "m2B", "Dungeon Hub", COINS);
        decided(c);
        hop(c, at, "m1A", "Hub", COINS);
        arrives(c, "the hub whose line was refused as the same message", AD1, AD2);

        c.hx().chat("§cYou are currently muted for Spamming, creating multiple messages in a short time period.");
        c.waitUntil("the stop line", mc -> said(c, STOPPED) == stopped0 + 1, 60);
        hop(c, at, "m3C", "Hub", COINS);
        c.ctx().waitTicks(120);
        expect(c, "a new hub while muted", AD1, AD2);
        c.check(said(c, STOPPED) == stopped0 + 1, "the stop was said again");

        run(c, () -> Mod.call(Mod.cfg(CFG), "setAds", false));
        c.ctx().waitTicks(3);
        run(c, () -> Mod.call(Mod.cfg(CFG), "setAds", true));
        hop(c, at, "m4D", "Hub", COINS);
        arrives(c, "switched off and on", AD1, AD2, AD1);
        c.waitUntil("the stop line after 10 s without an answer", mc -> said(c, STOPPED) == stopped0 + 2, 260);
        c.note("same message refused -> that hub not counted, no stop; muted -> 1 stop line, next hub 0; off and on -> sends again; no answer "
                + "for 10 s -> 1 stop line");
    }
}
