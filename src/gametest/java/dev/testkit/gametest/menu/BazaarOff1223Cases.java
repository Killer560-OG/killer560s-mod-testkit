package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.multiplayer.chat.GuiMessage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * tkcover2-smalls-1223.
 * <ul>
 *   <li>1223-menu-bzscan-off: /bzscan and /bazaarflip go with the Bazaar Flipper's switch. On, /bzscan scans; off, every
 *       form is answered with "turned off", does nothing and never reaches the server.</li>
 *   <li>1223-menu-bazaar-no-open-key: the Bazaar tab's Open Key row was taken out on 2026-10-18; a bind an older file
 *       still holds opens nothing and leaves the file on the next save.</li>
 * </ul>
 */
final class BazaarOff1223Cases {

    private static final String FLIP = "bazaarflip.BazaarFlipConfig";
    private static final String AUCTION = "auction.AuctionConfig";
    private static final int KEY_K = 75;

    private BazaarOff1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-bzscan-off", BazaarOff1223Cases::scanOff);
        MenuSuite.test(s, "1223-menu-bazaar-no-open-key", BazaarOff1223Cases::noOpenKey);
    }

    static void scanOff(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("/bzscan is not registered on legit");
            return;
        }
        try (AutoCloseable w = FlipCroesusCases.flipWorld(c, true, false, 50.0)) {
            // On first, so the silence below is the switch and not a command that never worked.
            typed(c, "bzscan", "Scanning with purse 1,000,000");
            // The scan prints its result later: wait for it, or it would land among the lines checked below.
            c.waitUntil("the scan's result", mc -> chat(mc).stream().anyMatch(l -> l.contains("profitable") || l.contains("Scan failed")
                    || l.contains("Scan produced nothing")), 200);
            c.ctx().runOnClient(mc -> Mod.set(FLIP, "setEnabled", false));
            c.ctx().waitTicks(5);
            for (String command : new String[]{"bzscan", "bzscan 3", "bazaarflip", "bazaarflip start"}) {
                List<String> said = typed(c, command, "is turned off");
                c.check(said.stream().noneMatch(l -> l.contains("Scanning") || l.contains("Can't start") || l.contains("price the market")),
                        "/" + command + " ran with the flipper off: " + said);
            }
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning")), "the flipper started while off");
            c.check(c.commands().stream().noneMatch(s -> s.startsWith("bzscan") || s.startsWith("bazaarflip")),
                    "sent to the server: " + c.commands());
            c.note("on: scanned; off: four commands answered here, server got " + c.commands());
        }
    }

    static void noOpenKey(Session c) throws Exception {
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-auction.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        // Browser on and a Cookie Buff in the tab list: everything the key needed to open the screen.
        try (AutoCloseable w = FlipCroesusCases.flipWorld(c, true, true, 50.0)) {
            try {
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(AUCTION), "save"));
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                o.addProperty("openBazaarKeyCode", KEY_K);
                Files.writeString(file, o.toString(), StandardCharsets.UTF_8);
                c.check(c.onClient(mc -> {
                    Mod.staticCall(AUCTION, "load");
                    return (Boolean) Mod.call(Mod.cfg(AUCTION), "isBazaarEnabled");
                }), "the Bazaar Browser is off after the reload - the key would do nothing anyway");
                c.ctx().runOnClient(McCompat::clearChatAndToasts);
                c.ctx().getInput().holdKeyFor(McKeys.nat(KEY_K), 3);
                c.ctx().waitTicks(20);
                String open = c.onClient(mc -> McCompat.screen(mc) == null ? null : McCompat.screen(mc).getClass().getSimpleName());
                c.check(open == null, "the old bind opened " + open);
                List<String> said = c.onClient(BazaarOff1223Cases::chat);
                c.check(said.stream().noneMatch(l -> l.contains("Booster Cookie") || l.contains("Cookie Buff")), "the old bind answered: " + said);
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(AUCTION), "save"));
                String saved = Files.readString(file, StandardCharsets.UTF_8);
                c.check(!saved.contains("openBazaarKeyCode"), "the dead bind is saved again: " + saved);
                // The button that stays still opens the screen, so the press above had everything but the key.
                c.ctx().runOnClient(mc -> Mod.staticCall("bazaar.BazaarFeature", "openOrExplain"));
                c.waitUntil("Open Bazaar to open the screen", mc -> McCompat.screen(mc) != null
                        && McCompat.screen(mc).getClass().getSimpleName().equals("BazaarScreen"), 40);
                c.note("an old bind on K opened nothing and left the file; Open Bazaar still opens the screen");
            } finally {
                if (was == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.write(file, was);
                }
                c.ctx().runOnClient(mc -> {
                    McCompat.setScreen(mc, null);
                    Mod.staticCall(AUCTION, "load");
                });
            }
        }
    }

    /** Types {@code /command} in the chat box and returns the chat once {@code answer} is in it. */
    private static List<String> typed(Session c, String command, String answer) {
        c.ctx().runOnClient(McCompat::clearChatAndToasts);
        HxKit.type(c, "/" + command);
        c.waitUntil("\"" + answer + "\" after /" + command, mc -> chat(mc).stream().anyMatch(l -> l.contains(answer)), 100);
        return c.onClient(BazaarOff1223Cases::chat);
    }

    @SuppressWarnings("unchecked")
    private static List<String> chat(net.minecraft.client.Minecraft mc) {
        List<String> out = new ArrayList<>();
        for (GuiMessage g : (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")) {
            out.add(g.content().getString().replaceAll("§.", ""));
        }
        return out;
    }
}
