package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * Chat In Menus (chatingui-1211): with the inventory screen open and the switch ON the chat key opens a box over it (the screen
 * stays the same screen), typed text stays in the box, E and Escape do not close the screen (Escape closes the box only), Enter
 * puts exactly one chat packet with the typed text on the wire and nothing else (no container click or close), and the box is
 * closed afterwards. With the switch OFF the same key opens nothing.
 */
final class ChatInGui1211Cases {

    private static final String CFG = "chatingui.ChatInGuiConfig";
    private static final String FEATURE = "chatingui.ChatInGuiFeature";
    private static final int KEY_T = 84;
    private static final int KEY_E = 69;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;

    private ChatInGui1211Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1211-chatingui-logic", ChatInGui1211Cases::logic);
    }

    private static boolean open(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(FEATURE, "isOpen"));
    }

    private static String text(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(FEATURE, "text"));
    }

    private static void press(Session c, int key) {
        c.ctx().getInput().pressKey(McKeys.nat(key));
        c.ctx().waitTicks(3);
    }

    static void logic(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "KeyCode", KEY_T);
            cfg.set(CFG, "Enabled", false);
            dev.testkit.harness.WireCapture.describe = p -> p instanceof ServerboundChatPacket cp ? "chat:" + cp.message()
                    : p.getClass().getSimpleName().contains("Container") ? "container:" + p.getClass().getSimpleName() : "-";
            Screen[] inv = new Screen[1];
            c.ctx().runOnClient(mc -> {
                inv[0] = new InventoryScreen(mc.player);
                McCompat.setScreen(mc, inv[0]);
            });
            c.ctx().waitTicks(3);
            dev.testkit.harness.WireCapture.start();

            press(c, KEY_T);
            c.check(!open(c), "the chat key opened the box with the switch OFF");
            c.check(c.onClient(mc -> McCompat.screen(mc) == inv[0]), "the screen changed with the switch OFF");

            c.ctx().runOnClient(mc -> Mod.with(CFG, "Enabled", true));
            press(c, KEY_T);
            c.check(open(c), "the chat key did not open the box with the switch ON");
            c.check(c.onClient(mc -> McCompat.screen(mc) == inv[0]), "opening the box replaced the inventory screen");
            c.check(text(c).isEmpty(), "the opening key was typed into the box: '" + text(c) + "'");

            // E is the inventory key: with the box open it must not close the screen.
            press(c, KEY_E);
            c.check(open(c) && c.onClient(mc -> McCompat.screen(mc) == inv[0]), "E closed the screen or the box while typing");

            // Escape closes only the box.
            press(c, KEY_ESCAPE);
            c.check(!open(c), "Escape did not close the box");
            c.check(c.onClient(mc -> McCompat.screen(mc) == inv[0]), "Escape closed the inventory screen");

            String tok = "ciga" + Long.toString(System.nanoTime() % 1_000_000L, 36);
            press(c, KEY_T);
            c.check(open(c), "the box did not reopen");
            c.ctx().getInput().typeChars(tok);
            c.ctx().waitTicks(2);
            c.check(text(c).equals(tok), "the box holds '" + text(c) + "' after typing '" + tok + "'");
            int before = (Integer) c.onClient(mc -> Mod.staticCall(FEATURE, "sentCount"));
            press(c, KEY_ENTER);
            int after = (Integer) c.onClient(mc -> Mod.staticCall(FEATURE, "sentCount"));
            c.check(after == before + 1, "Enter sent " + (after - before) + " lines");
            c.check(!open(c), "the box stayed open after Enter");
            c.check(c.onClient(mc -> McCompat.screen(mc) == inv[0]), "sending closed the inventory screen");
            c.waitUntil("the chat packet", mc -> dev.testkit.harness.WireCapture.snapshot().stream()
                    .anyMatch(w -> w.text().equals("chat:" + tok)), 60);
            dev.testkit.harness.WireCapture.stop();
            List<String> wire = new ArrayList<>();
            for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                if (!w.text().equals("-")) {
                    wire.add(w.text());
                }
            }
            c.check(wire.equals(List.of("chat:" + tok)), "the wire held more than the one chat line: " + wire);
            c.note("chatingui: OFF opened nothing; ON opened over the same screen; E and Escape kept the screen; Enter sent exactly "
                    + wire);
        } finally {
            dev.testkit.harness.WireCapture.stop();
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        }
    }
}
