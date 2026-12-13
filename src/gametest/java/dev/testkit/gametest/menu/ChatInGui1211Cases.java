package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.net.URI;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Chat In Menus: with the inventory open and the switch ON the chat key shows vanilla's own chat over it (same input box,
 * line height and line positions as pressing T); it scrolls, hovers, follows clicked links, completes and recalls, Enter
 * sends one chat line, and the inventory screen stays the screen with no container close on the wire. OFF opens nothing.
 */
final class ChatInGui1211Cases {

    private static final String CFG = "chatingui.ChatInGuiConfig";
    private static final String FEATURE = "chatingui.ChatInGuiFeature";
    private static final int KEY_T = 84;
    private static final int KEY_E = 69;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_TAB = 258;
    private static final int KEY_UP = 265;
    private static final int KEY_PAGE_UP = 266;
    private static final int KEY_PAGE_DOWN = 267;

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

    private record Spot(double x, double y) {
    }

    /** Where vanilla's open chat has a line whose click event is {@code kind}. */
    private static Spot spot(Session c, Class<?> kind) {
        return c.onClient(mc -> {
            for (int y = mc.getWindow().getGuiScaledHeight() - 40; y > 0; y -= 2) {
                ActiveTextCollector.ClickableStyleFinder f = new ActiveTextCollector.ClickableStyleFinder(mc.font, 8, y);
                McCompat.chat(mc).captureClickableText(f, mc.getWindow().getGuiScaledHeight(), 0,
                        ChatComponent.DisplayMode.FOREGROUND);
                if (f.result() != null && kind.isInstance(f.result().getClickEvent())) {
                    return new Spot(8, y - 2);
                }
            }
            return null;
        });
    }

    private static void moveTo(Session c, double x, double y) {
        double[] w = c.onClient(mc -> new double[]{
                x * mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
                y * mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()});
        c.ctx().getInput().setCursorPos(w[0], w[1]);
        c.ctx().waitTicks(2);
    }

    private static void click(Session c, double x, double y) {
        moveTo(c, x, y);
        c.ctx().getInput().pressMouse(McKeys.mouse(0));
        c.ctx().waitTicks(4);
    }

    /** "x,y,w,h,linesPerPage" of the chat screen's input and the chat window. */
    private static String layout(Minecraft mc, Object chatScreen) {
        AbstractWidget in = (AbstractWidget) ((Screen) chatScreen).getFocused();
        return in.getX() + "," + in.getY() + "," + in.getWidth() + "," + in.getHeight() + ","
                + McCompat.chat(mc).getLinesPerPage();
    }

    private static int scroll(Session c) {
        return c.onClient(mc -> (Integer) Mod.field(McCompat.chat(mc), "chatScrollbarPos"));
    }

    static void logic(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "KeyCode", KEY_T);
            cfg.set(CFG, "Enabled", false);
            c.ctx().runOnClient(mc -> {
                McCompat.chat(mc).clearMessages(true);
                for (int i = 0; i < 40; i++) {
                    McCompat.chat(mc).addClientSystemMessage(Component.literal("filler line " + i));
                }
                McCompat.chat(mc).addClientSystemMessage(Component.literal("SUGGEST ME").withStyle(st -> st
                        .withClickEvent(new ClickEvent.SuggestCommand("/suggested"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("hover text")))));
                McCompat.chat(mc).addClientSystemMessage(Component.literal("OPEN LINK").withStyle(st -> st
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create("https://example.invalid/x")))));
                McCompat.setScreen(mc, new ChatScreen("", false));
            });
            c.ctx().waitTicks(5);
            String vanilla = c.onClient(mc -> layout(mc, McCompat.screen(mc)));
            Spot suggest = spot(c, ClickEvent.SuggestCommand.class);
            Spot link = spot(c, ClickEvent.OpenUrl.class);
            c.check(suggest != null && link != null, "premise: the click lines are not in vanilla's chat");

            Screen[] inv = new Screen[1];
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                inv[0] = new InventoryScreen(mc.player);
                McCompat.setScreen(mc, inv[0]);
            });
            c.ctx().waitTicks(3);
            dev.testkit.harness.WireCapture.describe = p -> p instanceof ServerboundChatPacket cp ? "chat:" + cp.message()
                    : p.getClass().getSimpleName().contains("ContainerClose")
                    || p.getClass().getSimpleName().contains("OpenScreen") ? p.getClass().getSimpleName() : "-";
            dev.testkit.harness.WireCapture.start();

            press(c, KEY_T);
            c.check(!open(c), "the chat key opened the chat with the switch OFF");
            c.ctx().runOnClient(mc -> Mod.with(CFG, "Enabled", true));
            press(c, KEY_T);
            c.check(open(c), "the chat key did not open the chat with the switch ON");
            c.check(onInventory(c, inv), "opening the chat replaced the inventory screen");
            c.check(text(c).isEmpty(), "the opening key was typed: '" + text(c) + "'");
            String menu = c.onClient(mc -> layout(mc, Mod.staticCall(FEATURE, "hosted")));
            c.check(menu.equals(vanilla), "chat in the menu is at " + menu + ", vanilla's is at " + vanilla);

            AtomicBoolean hovered = new AtomicBoolean();
            AtomicInteger menuScrolls = new AtomicInteger();
            c.ctx().runOnClient(mc -> {
                ScreenEvents.afterExtract((Screen) Mod.staticCall(FEATURE, "hosted")).register((s, g, mx, my, d) -> {
                    Style st = (Style) Mod.field(g, "hoveredTextStyle");
                    if (st != null && st.getHoverEvent() != null) {
                        hovered.set(true);
                    }
                });
                ScreenMouseEvents.afterMouseScroll(inv[0]).register((s, mx, my, sx, sy, consumed) -> {
                    menuScrolls.incrementAndGet();
                    return consumed;
                });
            });
            moveTo(c, suggest.x(), suggest.y());
            c.ctx().waitTicks(5);
            c.check(hovered.get(), "hovering the line showed no hover text");
            c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName("chatingui-over-inventory"));

            c.ctx().getInput().scroll(1);
            c.ctx().waitTicks(3);
            int up = scroll(c);
            c.check(up > 0 && menuScrolls.get() == 0, "the wheel on the chat scrolled " + up + " and reached the menu "
                    + menuScrolls.get() + " times");
            c.ctx().getInput().scroll(-1);
            c.ctx().waitTicks(3);
            press(c, KEY_PAGE_UP);
            c.check(scroll(c) > 0, "Page Up did not scroll the chat");
            press(c, KEY_PAGE_DOWN);
            c.check(scroll(c) == 0, "Page Down did not scroll back: " + scroll(c));
            int width = c.onClient(mc -> mc.getWindow().getGuiScaledWidth());
            moveTo(c, width - 10, 10);
            c.ctx().getInput().scroll(1);
            c.ctx().waitTicks(3);
            c.check(menuScrolls.get() == 1 && scroll(c) == 0, "the wheel off the chat did not go to the menu");

            click(c, suggest.x(), suggest.y());
            c.check(text(c).equals("/suggested"), "clicking the line put '" + text(c) + "' in the input");
            click(c, link.x(), link.y());
            c.check(c.onClient(mc -> McCompat.screen(mc) instanceof ConfirmLinkScreen), "the link opened no prompt");
            double[] no = c.onClient(mc -> {
                for (var child : McCompat.screen(mc).children()) {
                    if (child instanceof AbstractWidget w && (w.getMessage().equals(CommonComponents.GUI_NO)
                            || w.getMessage().equals(CommonComponents.GUI_CANCEL))) {
                        return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
                    }
                }
                return null;
            });
            c.check(no != null, "premise: no No button on the link prompt");
            c.ctx().waitTicks(30);
            click(c, no[0], no[1]);
            c.check(onInventory(c, inv) && open(c), "leaving the link prompt did not return to the menu with the chat");

            press(c, KEY_ESCAPE);
            c.check(!open(c) && onInventory(c, inv), "Escape did not close just the chat");
            press(c, KEY_T);
            c.ctx().runOnClient(mc -> ((EditBox) ((Screen) Mod.staticCall(FEATURE, "hosted")).getFocused()).setValue(""));
            c.ctx().getInput().typeChars("/tea");
            c.ctx().waitTicks(10);
            press(c, KEY_TAB);
            c.check(text(c).startsWith("/tea") && text(c).length() > 4, "Tab did not complete: '" + text(c) + "'");
            press(c, KEY_ESCAPE);
            if (open(c)) {
                press(c, KEY_ESCAPE);
            }
            c.check(!open(c) && onInventory(c, inv), "Escape with suggestions did not end on the plain menu");

            String tok = "ciga" + Long.toString(System.nanoTime() % 1_000_000L, 36);
            press(c, KEY_T);
            c.ctx().runOnClient(mc -> ((EditBox) ((Screen) Mod.staticCall(FEATURE, "hosted")).getFocused()).setValue(""));
            press(c, KEY_E);
            c.check(open(c) && onInventory(c, inv), "E closed the screen or the chat while typing");
            c.ctx().runOnClient(mc -> ((EditBox) ((Screen) Mod.staticCall(FEATURE, "hosted")).getFocused()).setValue(""));
            c.ctx().getInput().typeChars(tok);
            c.ctx().waitTicks(2);
            c.check(text(c).equals(tok), "the input holds '" + text(c) + "' after typing '" + tok + "'");
            press(c, KEY_ENTER);
            c.check(!open(c) && onInventory(c, inv), "Enter did not close just the chat");
            c.waitUntil("the chat packet", mc -> dev.testkit.harness.WireCapture.snapshot().stream()
                    .anyMatch(w -> w.text().equals("chat:" + tok)), 60);
            press(c, KEY_T);
            press(c, KEY_UP);
            c.check(text(c).equals(tok), "Up did not recall the sent line: '" + text(c) + "'");

            // Off the chat the menu is clickable as ever.
            AtomicInteger menuClicks = new AtomicInteger();
            c.ctx().runOnClient(mc -> ScreenMouseEvents.afterMouseClick(inv[0]).register((s, e, consumed) -> {
                menuClicks.incrementAndGet();
                return consumed;
            }));
            click(c, width / 2.0 + 60, c.onClient(mc -> mc.getWindow().getGuiScaledHeight()) / 2.0 - 75);
            c.check(menuClicks.get() == 1 && open(c), "a click off the chat did not reach the menu");

            List<String> wire = new ArrayList<>();
            for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                if (!w.text().equals("-")) {
                    wire.add(w.text());
                }
            }
            c.check(wire.equals(List.of("chat:" + tok)), "the wire held more than the one chat line: " + wire);
            c.note("chatingui: layout " + menu + " as vanilla; scroll, hover, suggest, link prompt, Tab, Up, send; wire " + wire);
        } finally {
            dev.testkit.harness.WireCapture.stop();
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        }
    }

    private static boolean onInventory(Session c, Screen[] inv) {
        return c.onClient(mc -> McCompat.screen(mc) == inv[0]);
    }
}
