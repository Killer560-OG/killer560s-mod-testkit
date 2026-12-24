package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Lowball Ads and Seller Highlight (mod lowball-adhelper), against the testkit server that records what the client sends.
 * The Send Key is a real key press read by the mod's own poll; commands are typed into a real ChatScreen.
 * <ul>
 *   <li>1222-hx-lowball-ad-send: one press sends one chat line with {purse} filled from the scoreboard; a press and
 *       /lowballad inside the chat cooldown (the gap the server's own refusal line names) send nothing, say so, and are
 *       not sent later; after the gap the key sends the NEXT saved line (a blank row skipped); /lowballad N sends line N
 *       with the purse never rounded up; with no Purse line the {purse} line is not sent; with the switch off the key
 *       and the command send nothing; /lowballad never reaches the server.</li>
 *   <li>1222-hx-seller-highlight: the message of another player's public line that holds a saved word is drawn in the
 *       theme color while the sender keeps its colors and click; a competitor's ad, a party, guild or private line, an
 *       NPC line, the player's own line and a word inside another word stay as sent; so does everything with the switch
 *       off; an edited word list replaces the default one.</li>
 * </ul>
 */
final class HxLowball1222Cases {

    private static final String CFG = "lowball.LowballConfig";
    private static final String ADS = "lowball.LowballAds";
    private static final String HIGHLIGHT = "lowball.SellerHighlight";
    private static final String PURSE = "bazaarflip.BazaarFlipFeature";
    /** GLFW keypad 7 (pressed through McKeys.nat): bound to nothing in vanilla or the mod's defaults. */
    static final int KEY = 327;
    private static final String LINE1 = "lowballing, purse {purse}, visit me";
    private static final String SENT1 = "lowballing, purse 512m, visit me";
    private static final String SENT1B = "lowballing, purse 45.3m, visit me";
    private static final String LINE2 = "k560 second ad line";
    /** Parts of the lines only the player sees when nothing is sent. */
    private static final String COOLDOWN = "Chat cooldown: nothing sent";
    private static final String NO_PURSE = "{purse} has no value";
    private static final String OFF = "Lowball Ads is off";

    private HxLowball1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-lowball-ad-send", HxLowball1222Cases::adSend);
        s.test("1222-hx-seller-highlight", HxLowball1222Cases::sellerHighlight);
    }

    private static boolean has(Session c, String cls) {
        return c.onClient(mc -> {
            try {
                Class.forName("com.killer560.hub." + cls);
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        });
    }

    // ---- 1222-hx-lowball-ad-send ------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static List<String> lines(Object cfg) {
        return (List<String>) Mod.call(cfg, "adLines");
    }

    private static void scoreboard(Session c, String purse) {
        scoreboard(c, "m12AB", purse);
    }

    /** The hub's sidebar on server {@code id}, with no Purse line when {@code purse} is null. */
    static void scoreboard(Session c, String id, String purse) {
        if (purse == null) {
            c.hx().sidebar("§e§lSKYBLOCK", "§712/22/26 §8" + id, "", " §7⏣ §bVillage", "", "§ewww.hypixel.net");
        } else {
            c.hx().sidebar("§e§lSKYBLOCK", "§712/22/26 §8" + id, "", " §7⏣ §bVillage", "", "Purse: §6" + purse, "", "§ewww.hypixel.net");
        }
    }

    static void press(Session c) {
        c.ctx().getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(KEY), 3);
    }

    /** How many chat lines with exactly this text the server got from the client. */
    private static long sent(Session c, String text) {
        return c.events("chat").stream().filter(e -> e.get("text").getAsString().equals(text)).count();
    }

    private static long ads(Session c) {
        return sent(c, SENT1) + sent(c, SENT1B) + sent(c, LINE2) + sent(c, LINE1);
    }

    private static void awaitSent(Session c, String text, long times) {
        c.waitUntil("the server to get the chat line '" + text + "' " + times + " time(s)", mc -> sent(c, text) >= times, 60);
        c.ctx().waitTicks(10);
        c.check(sent(c, text) == times, "'" + text + "' reached the server " + sent(c, text) + " times, expected " + times);
    }

    /** How many lines in the client's chat window hold {@code part}. */
    @SuppressWarnings("unchecked")
    static long said(Session c, String part) {
        return c.onClient(mc -> ((List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")).stream()
                .filter(g -> g.content().getString().contains(part)).count());
    }

    private static void adSend(Session c) {
        c.check(has(c, ADS), "this jar has no Lowball Ads (lowball.LowballAds)");
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        // The chat window is not emptied between cases or attempts: count from here.
        long cool0 = said(c, COOLDOWN), purse0 = said(c, NO_PURSE), off0 = said(c, OFF);
        try {
            scoreboard(c, "512,345,678");
            run(c, () -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setAds", true);
                Mod.call(cfg, "setAdKey", KEY);
                lines(cfg).clear();
                lines(cfg).add(LINE1);
                lines(cfg).add("   ");
                lines(cfg).add(LINE2);
                Mod.staticCall(ADS, "resetForTest");
                McCompat.setScreen(Minecraft.getInstance(), null);
            });
            c.waitUntil("the purse on the scoreboard", mc -> Mod.staticCall(PURSE, "readPurse") != null, 100);
            c.ctx().waitTicks(3);

            // One press, one chat line, {purse} filled.
            press(c);
            awaitSent(c, SENT1, 1);
            c.check(ads(c) == 1, "one press sent " + ads(c) + " ad lines");

            // The server names its own gap; a typed line starts it; a press and the command inside it send nothing.
            c.hx().chat("§cYou can only chat once every 4 seconds! Ranked users bypass this restriction!");
            c.waitUntil("the mod to take the server's 4 s gap", mc -> ((Number) Mod.staticCall(ADS, "cooldownMsForTest")).longValue() == 4000L, 60);
            type(c, "k560 typed line");
            c.waitUntil("the typed chat line", mc -> sent(c, "k560 typed line") == 1, 60);
            press(c);
            c.ctx().waitTicks(8);
            c.check(said(c, COOLDOWN) - cool0 == 1, "a press inside the cooldown showed " + (said(c, COOLDOWN) - cool0)
                    + " cooldown lines, expected 1");
            type(c, "/lowballad");
            type(c, "/lowballad 3");
            c.ctx().waitTicks(8);
            c.check(said(c, COOLDOWN) - cool0 == 3, "/lowballad twice inside the cooldown: " + (said(c, COOLDOWN) - cool0)
                    + " cooldown lines in all, expected 3");
            c.check(ads(c) == 1, "a press or /lowballad inside the chat cooldown sent a line (" + ads(c) + " ads at the server)");

            // Nothing was kept for later; after the gap the key sends the next saved line.
            c.ctx().waitTicks(95);
            c.check(ads(c) == 1, "a refused press was sent later (" + ads(c) + " ads at the server)");
            press(c);
            awaitSent(c, LINE2, 1);
            c.check(ads(c) == 2, "after the gap one press sent " + (ads(c) - 1) + " lines");

            // /lowballad 1 sends line 1 with the purse as it is now, never rounded up.
            scoreboard(c, "45,399,999");
            c.waitUntil("the new purse", mc -> Double.valueOf(45_399_999).equals(Mod.staticCall(PURSE, "readPurse")), 100);
            run(c, () -> Mod.staticCall(ADS, "resetForTest"));
            type(c, "/lowballad 1");
            awaitSent(c, SENT1B, 1);
            c.check(ads(c) == 3, "/lowballad 1 sent " + (ads(c) - 2) + " lines");

            // No Purse line: the {purse} line is not sent and says why.
            scoreboard(c, null);
            c.waitUntil("a scoreboard with no purse", mc -> Mod.staticCall(PURSE, "readPurse") == null, 100);
            run(c, () -> Mod.staticCall(ADS, "resetForTest"));
            press(c);
            c.ctx().waitTicks(20);
            c.check(said(c, NO_PURSE) - purse0 == 1, (said(c, NO_PURSE) - purse0) + " lines about the unknown purse, expected 1");
            c.check(ads(c) == 3, "a {purse} line went out with no purse known (" + ads(c) + " ads at the server)");

            // Switch off: neither the key nor the command sends.
            scoreboard(c, "512,345,678");
            c.waitUntil("the purse back on the scoreboard", mc -> Mod.staticCall(PURSE, "readPurse") != null, 100);
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setAds", false);
                Mod.staticCall(ADS, "resetForTest");
            });
            press(c);
            type(c, "/lowballad");
            c.ctx().waitTicks(20);
            c.check(ads(c) == 3, "with the switch off a line was sent (" + ads(c) + " ads at the server)");
            c.check(said(c, OFF) - off0 == 1, "/lowballad with the switch off said so " + (said(c, OFF) - off0) + " times, expected 1");
            c.check(commandsStarting(c, "lowballad").isEmpty(), "/lowballad reached the server: " + c.commands());
            c.note("key -> '" + SENT1 + "' once; inside the 4 s gap key + /lowballad x2 -> 0 sent, 3 cooldown lines, nothing later; "
                    + "after it key -> '" + LINE2 + "' once; /lowballad 1 -> '" + SENT1B + "'; no purse -> 0; switch off -> 0");
        } finally {
            run(c, () -> {
                Object cfg = Mod.cfg(CFG);
                lines(cfg).clear();
                Mod.call(cfg, "setAds", false);
                Mod.call(cfg, "setAdKey", -1);
                Mod.call(cfg, "save");
                Mod.staticCall(ADS, "resetForTest");
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
            });
            hub(c);
        }
    }

    // ---- 1222-hx-seller-highlight -----------------------------------------------------------------------------------

    /** A chat-window line as drawn: its text, and per character the color (-1 for none) and whether it has a click. */
    private record Shown(String text, List<Integer> rgb, List<Boolean> click) {
    }

    /** The newest chat-window line holding {@code marker}, or null. Client thread. */
    @SuppressWarnings("unchecked")
    private static Shown find(Minecraft mc, String marker) {
        for (GuiMessage g : (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")) {
            StringBuilder text = new StringBuilder();
            List<Integer> rgb = new ArrayList<>();
            List<Boolean> click = new ArrayList<>();
            g.content().getVisualOrderText().accept((index, style, codePoint) -> {
                text.appendCodePoint(codePoint);
                for (int k = Character.charCount(codePoint); k > 0; k--) {
                    rgb.add(style.getColor() == null ? -1 : style.getColor().getValue());
                    click.add(style.getClickEvent() != null);
                }
                return true;
            });
            if (text.indexOf(marker) >= 0) {
                return new Shown(text.toString(), rgb, click);
            }
        }
        return null;
    }

    private static Shown await(Session c, String marker) {
        c.waitUntil("the chat line '" + marker + "'", mc -> find(mc, marker) != null, 60);
        return c.onClient(mc -> find(mc, marker));
    }

    /** Sends a server chat line and returns it as the chat window shows it. */
    private static Shown line(Session c, String legacy, String marker) {
        c.hx().chat(legacy);
        return await(c, marker);
    }

    /** The message from {@code body} on is all {@code rgb}, nothing before it is. */
    private static void painted(Session c, Shown s, String body, int rgb) {
        int from = s.text().indexOf(body);
        c.check(from > 0 && s.text().endsWith(body), "'" + s.text() + "' does not end with its message '" + body + "'");
        for (int i = 0; i < s.text().length(); i++) {
            c.check((s.rgb().get(i) == rgb) == (i >= from), "'" + s.text() + "': character " + i + " ('" + s.text().charAt(i)
                    + "') is #" + Integer.toHexString(s.rgb().get(i)) + ", the message starts at " + from + " and the highlight is #"
                    + Integer.toHexString(rgb));
        }
    }

    private static void untouched(Session c, Shown s, int rgb) {
        c.check(!s.rgb().contains(rgb), "'" + s.text() + "' was highlighted and must not be");
    }

    private static void sellerHighlight(Session c) {
        c.check(has(c, HIGHLIGHT), "this jar has no Seller Highlight (lowball.SellerHighlight)");
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String defaults = c.onClient(mc -> (String) Mod.field(CFG, "DEFAULT_SELLER_WORDS"));
        String me = self(c);
        try {
            run(c, () -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setSellerWords", defaults);
                Mod.call(cfg, "setSellerHighlight", true);
            });
            int rgb = c.onClient(mc -> (Integer) Mod.staticCall(HIGHLIGHT, "color"));
            c.check(rgb > 0 && rgb != 0xFFFFFF && rgb != 0x55FF55 && rgb != 0xAAAAAA, "the highlight color #" + Integer.toHexString(rgb)
                    + " is one the test lines already use");

            // Sellers: the whole message is colored, the level, emblem, rank and name are not.
            Shown one = line(c, "§8[§d253§8] §d\uA541 §a[VIP§6+§a] SellerOne§f: selling t1 snow minions 100k each /p me", "SellerOne: selling t1");
            painted(c, one, "selling t1 snow minions 100k each /p me", rgb);
            c.check(one.text().equals("[253] \uA541 [VIP+] SellerOne: selling t1 snow minions 100k each /p me"), "the line's text changed: '" + one.text() + "'");
            painted(c, line(c, "§b[MVP§3+§b] SellerThree§f: anyone LF lowballer for my term?", "SellerThree: anyone"), "anyone LF lowballer for my term?", rgb);
            painted(c, line(c, "§7SellerSix§7: quick   sell 5 hypes", "SellerSix: quick"), "quick   sell 5 hypes", rgb);

            // A click on the sender survives, and only the message takes the color.
            JsonObject root = new JsonObject();
            root.addProperty("text", "");
            JsonArray extra = new JsonArray();
            extra.add(clickable("§a[VIP] SellerFive", "/viewprofile SellerFive"));
            JsonObject tail = new JsonObject();
            tail.addProperty("text", "§f: selling juju 30m");
            extra.add(tail);
            root.add("extra", extra);
            c.hx().call("chat", "textJson", root, "overlay", false);
            Shown five = await(c, "SellerFive: selling juju");
            painted(c, five, "selling juju 30m", rgb);
            int name = five.text().indexOf("SellerFive");
            c.check(five.click().get(name) && !five.click().get(five.text().indexOf("selling")), "the sender's click moved or was lost: " + five.click());

            // Not sellers, or not public chat.
            untouched(c, line(c, "§7BuyerTwo§7: lowballing 800m visit me", "BuyerTwo: lowballing"), rgb);
            untouched(c, line(c, "§7ResellGuy§7: reselling necron handles", "ResellGuy: reselling"), rgb);
            untouched(c, line(c, "§9Party §8> §b[MVP§3+§b] SellerOne§f: selling my hype", "SellerOne: selling my hype"), rgb);
            untouched(c, line(c, "§2Guild > §a[VIP] SellerOne §e[Mem]§f: selling guild stuff", "selling guild stuff"), rgb);
            untouched(c, line(c, "§dFrom §b[MVP§3+§b] SellerOne§7: selling you this", "selling you this"), rgb);
            untouched(c, line(c, "§e[NPC] Trader§f: selling goods here", "selling goods here"), rgb);
            untouched(c, line(c, "§a[VIP] " + me + "§f: selling my own stuff", "selling my own stuff"), rgb);

            // Switch off: nothing is colored.
            run(c, () -> Mod.call(Mod.cfg(CFG), "setSellerHighlight", false));
            untouched(c, line(c, "§a[VIP] SellerOne§f: selling again later", "selling again later"), rgb);

            // The player's own list replaces the default one.
            run(c, () -> {
                Mod.call(Mod.cfg(CFG), "setSellerWords", " wts ,, ");
                Mod.call(Mod.cfg(CFG), "setSellerHighlight", true);
            });
            painted(c, line(c, "§7WtsGuy§7: WTS hyperion 900m", "WtsGuy: WTS"), "WTS hyperion 900m", rgb);
            untouched(c, line(c, "§7SellerFour§7: selling a thing", "SellerFour: selling"), rgb);
            run(c, () -> Mod.call(Mod.cfg(CFG), "setSellerWords", ""));
            untouched(c, line(c, "§7WtsGuy§7: WTS with no words saved", "WTS with no words saved"), rgb);
            c.note("4 seller lines colored #" + Integer.toHexString(rgb) + " from the message on (sender colors and click kept); competitor ad, "
                    + "'reselling', party, guild, private, NPC and own lines untouched; switch off untouched; own list 'wts' replaces the default");
        } finally {
            run(c, () -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setSellerWords", defaults);
                Mod.call(cfg, "setSellerHighlight", false);
                Mod.call(cfg, "save");
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
            });
        }
    }
}
