package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1213-hx-remind-* (mod remind-menu-1213, killer560: "instead of /remind being a command make it open a custom menu to
 * set them and see your current ones"; "also add an option for a hud to show your reminds that you selected or all of
 * them"). menu: /remind opens RemindersScreen, and its Add (In and At), Enter, Edit/Save, HUD, Delete and Clear All
 * change the saved list. hud: the Reminders HUD lists All, then only Selected, and hides with nothing to show.
 */
final class HxRemindMenu1213Cases {

    private static final String REM = "qol.RemindersConfig";
    private static final String REM_F = "qol.RemindersFeature";
    private static final String HUD = "qol.RemindersHud";

    private HxRemindMenu1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-hx-remind-menu", HxRemindMenu1213Cases::menu);
        s.test("1213-hx-remind-hud", HxRemindMenu1213Cases::hud);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Session c) {
        return c.onClient(mc -> new ArrayList<>((List<Object>) Mod.call(Mod.cfg(REM), "reminders")));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> past(Session c) {
        return c.onClient(mc -> new ArrayList<>((List<Object>) Mod.call(Mod.cfg(REM), "past")));
    }

    private static String text(Session c, int i) {
        return (String) Mod.call(list(c).get(i), "text");
    }

    private static long due(Session c, int i) {
        return (Long) Mod.call(list(c).get(i), "dueMs");
    }

    private static boolean hudFlag(Session c, int i) {
        return (Boolean) Mod.call(list(c).get(i), "hud");
    }

    private static List<AbstractWidget> widgets(Screen s) {
        List<AbstractWidget> out = new ArrayList<>();
        for (var ch : s.children()) {
            if (ch instanceof AbstractWidget w) {
                out.add(w);
            }
        }
        return out;
    }

    private static Screen menuScreen(Session c) {
        Screen s = c.onClient(mc -> McCompat.screen(mc));
        c.check(s != null && s.getClass().getSimpleName().equals("RemindersScreen"),
                "the Reminders menu is not open: " + (s == null ? "no screen" : s.getClass().getName()));
        return s;
    }

    /** The n-th (0-based) widget whose label (no colors) starts with {@code label}. */
    private static void click(Session c, String label, int nth) {
        String r = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            int seen = 0;
            for (AbstractWidget w : widgets(s)) {
                String t = net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString());
                if (t.startsWith(label) && seen++ == nth) {
                    double x = w.getX() + w.getWidth() / 2.0;
                    double y = w.getY() + w.getHeight() / 2.0;
                    MouseButtonEvent e = new MouseButtonEvent(x, y, new MouseButtonInfo(McKeys.mouse(0), 0));
                    s.mouseClicked(e, false);
                    s.mouseReleased(e);
                    return "ok";
                }
            }
            List<String> labels = new ArrayList<>();
            for (AbstractWidget w : widgets(s)) {
                labels.add(w.getMessage().getString());
            }
            return "no \"" + label + "\" #" + nth + " in " + labels;
        });
        c.check("ok".equals(r), r);
        c.ctx().waitTicks(2);
    }

    private static EditBox box(Session c, String narration) {
        return c.onClient(mc -> {
            for (AbstractWidget w : widgets(McCompat.screen(mc))) {
                if (w instanceof EditBox b && b.getMessage().getString().equals(narration)) {
                    return b;
                }
            }
            throw new AssertionError("no " + narration + " box");
        });
    }

    private static void fill(Session c, String note, String when) {
        EditBox n = box(c, "Note");
        EditBox t = box(c, "Time");
        c.ctx().runOnClient(mc -> {
            n.setValue(note);
            t.setValue(when);
        });
    }

    /** Types a chat line and, as vanilla's chat does, closes the chat only if the command left it open. */
    private static void chat(Session c, String line) {
        c.ctx().runOnClient(mc -> {
            net.minecraft.client.gui.screens.ChatScreen screen = new net.minecraft.client.gui.screens.ChatScreen("", false);
            McCompat.setScreen(mc, screen);
            screen.handleChatInput(line, true);
            if (McCompat.screen(mc) == screen) {
                McCompat.setScreen(mc, null);
            }
        });
    }

    private static void shot(Session c, String what) {
        c.ctx().waitTicks(3);
        String name = c.name() + "-" + what;
        Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
        Path kept = dev.testkit.harness.Report.screenshot(name, taken);
        c.note("picture " + name + " -> " + (kept != null ? kept : taken));
    }

    private static void menu(Session c) throws Exception {
        c.ctx().runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            Mod.staticCall(REM_F, "clear");
        });
        try (Settings off = new Settings(c).with(REM, "Enabled", false)) {
            chat(c, "/remind");
            awaitCommand(c, "remind", 60);
            c.check(list(c).isEmpty(), "Reminders OFF kept a reminder");
            c.check(c.onClient(mc -> McCompat.screen(mc) == null), "Reminders OFF opened a screen");
        }

        Path file = c.onClient(mc -> (Path) Mod.field(REM, "LIST_PATH"));
        // Pictures at the owner's window size and GUI scale.
        int[] window = c.onClient(mc -> new int[]{mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight(),
                mc.options.guiScale().get()});
        c.ctx().getInput().resizeWindow(2000, 1126);
        c.ctx().runOnClient(mc -> {
            mc.options.guiScale().set(3);
            mc.resizeGui();
        });
        try (Settings set = new Settings(c).with(REM, "Enabled", true).with(REM, "Title", false).with(REM, "Sound", false)) {
            // Words typed after /remind only fill the form.
            chat(c, "/remind 30m check the forge");
            c.waitUntil("the Reminders menu", mc -> McCompat.screen(mc) != null
                    && McCompat.screen(mc).getClass().getSimpleName().equals("RemindersScreen"), 60);
            Screen s = menuScreen(c);

            c.check(list(c).isEmpty() && "30m".equals(box(c, "Time").getValue())
                    && "check the forge".equals(box(c, "Note").getValue()), "the typed words did not fill the form");
            // Add, In mode.
            click(c, "Add", 0);
            c.check(list(c).size() == 1 && "check the forge".equals(text(c, 0)), "Add kept no reminder: " + list(c));
            long left = due(c, 0) - System.currentTimeMillis();
            c.check(left > 29 * 60_000L && left <= 30 * 60_000L, "30m was saved as " + left + " ms");
            c.check(Files.readString(file, StandardCharsets.UTF_8).contains("check the forge"), "the list file lacks it");

            // A bad time is refused with a line in the menu.
            fill(c, "nope", "abc");
            click(c, "Add", 0);
            String status = c.onClient(mc -> (String) Mod.call(s, "statusForTest"));
            c.check(list(c).size() == 1 && status != null && status.contains("is not a time"), "bad time: " + status);

            // Enter in the time box adds.
            fill(c, "via enter", "2h");
            EditBox timeBox = box(c, "Time");
            c.ctx().runOnClient(mc -> Mod.call(timeBox, "commit"));
            c.ctx().waitTicks(2);
            c.check(list(c).size() == 2, "Enter added nothing: " + list(c));

            // At mode with a 12-hour clock time.
            click(c, "At", 0);
            long target = System.currentTimeMillis() + 5 * 60_000L;
            String clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(Instant.ofEpochMilli(target).atZone(ZoneId.systemDefault()));
            fill(c, "clock one", clock);
            click(c, "Add", 0);
            c.check(list(c).size() == 3 && "clock one".equals(text(c, 0)), "At " + clock + " was not the soonest: " + list(c));
            long d = due(c, 0) - System.currentTimeMillis();
            c.check(d > 3 * 60_000L && d < 6 * 60_000L, "At " + clock + " is due in " + d + " ms");

            // Edit the second row (check the forge) and Save.
            click(c, "Edit", 1);
            c.check((Integer) c.onClient(mc -> Mod.call(s, "editingForTest")) == 1, "Edit did not load row 2");
            c.check("check the forge".equals(box(c, "Note").getValue()), "Edit did not fill the note");
            shot(c, "editing");
            fill(c, "forge edited", "45m");
            click(c, "Save", 0);
            List<String> texts = new ArrayList<>();
            for (int i = 0; i < list(c).size(); i++) {
                texts.add(text(c, i));
            }
            c.check(list(c).size() == 3 && texts.contains("forge edited") && !texts.contains("check the forge"),
                    "Save did not replace it: " + texts);

            // HUD on row 1, kept through a reload.
            click(c, "HUD", 0);
            c.check(hudFlag(c, 0), "HUD did not mark the reminder");
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(REM), "save"));
            c.ctx().runOnClient(mc -> Mod.staticCall(REM, "load"));
            c.check(list(c).size() == 3 && hudFlag(c, 0), "a reload lost the HUD mark or a reminder");
            c.ctx().waitTicks(3);
            shot(c, "list");

            // Delete, then Clear All.
            click(c, "Delete", 0);
            c.check(list(c).size() == 2 && !"clock one".equals(text(c, 0)), "Delete did not take row 1");
            click(c, "Clear All", 0);
            c.check(list(c).isEmpty(), "Clear All left " + list(c));

            // One added in the menu goes off, and an edit open meanwhile still saves onto the right reminder (review-b:
            // the index-based edit removed the row after it once the first fired).
            int f0 = c.onClient(mc -> (Integer) Mod.staticCall(REM_F, "fired"));
            fill(c, "fires first", "4s");
            click(c, "Add", 0);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(REM_F, "put", null, "20m", false, "edit me");
                Mod.staticCall(REM_F, "put", null, "40m", false, "keep me");
            });
            c.ctx().waitTicks(3);
            click(c, "Edit", 1);
            c.check("edit me".equals(box(c, "Note").getValue()), "Edit #2 did not load edit me");
            c.waitUntil("the reminder going off", mc -> (Integer) Mod.staticCall(REM_F, "fired") == f0 + 1, 200);
            c.check("fires first".equals(c.onClient(mc -> (String) Mod.staticCall(REM_F, "lastFired"))), "fired text");
            c.ctx().waitTicks(3);
            fill(c, "edited", "25m");
            click(c, "Save", 0);
            List<String> after = new ArrayList<>();
            for (int i = 0; i < list(c).size(); i++) {
                after.add(text(c, i));
            }
            c.check(after.equals(List.of("edited", "keep me")), "Save after a fire changed the wrong reminder: " + after);

            // The one that went off is under Past, and survives a reload.
            c.ctx().runOnClient(mc -> Mod.staticCall(REM, "load"));
            c.check(past(c).size() == 1 && "fires first".equals(Mod.call(past(c).get(0), "text"))
                    && "4s".equals(Mod.call(past(c).get(0), "when")), "Past lacks it after a reload: " + past(c));
            click(c, "Past", 0);
            shot(c, "past");
            // Restart: the same 4s from now, off the Past list, and it goes off again.
            click(c, "Restart", 0);
            c.check(past(c).isEmpty() && list(c).size() == 3 && "fires first".equals(text(c, 0)), "Restart: " + list(c));
            long again = due(c, 0) - System.currentTimeMillis();
            c.check(again > 0 && again <= 4000, "Restart is due in " + again + " ms");
            c.waitUntil("it going off again", mc -> (Integer) Mod.staticCall(REM_F, "fired") == f0 + 2, 200);
            c.ctx().waitTicks(3);
            // Edit, then start.
            click(c, "Edit", 0);
            c.check("4s".equals(box(c, "Time").getValue()), "Edit did not fill the old time");
            fill(c, "changed and restarted", "50m");
            click(c, "Start", 0);
            c.check(past(c).isEmpty() && list(c).size() == 3 && "changed and restarted".equals(text(c, 2)),
                    "edit and restart: " + list(c));
            // Clear Past.
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "put", null, "1s", false, "gone soon"));
            c.waitUntil("another going off", mc -> (Integer) Mod.staticCall(REM_F, "fired") == f0 + 3, 100);
            c.ctx().waitTicks(3);
            click(c, "Clear Past", 0);
            c.check(past(c).isEmpty(), "Clear Past left " + past(c));
            // No limit: far more than the old 20, and more than 7 days out.
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 150; i++) {
                    c.check(Mod.staticCall(REM_F, "put", null, "30d", false, "bulk " + i) == null, "refused number " + i);
                }
            });
            click(c, "Active", 0);
            c.check(list(c).size() == 153, "150 more reminders: " + list(c).size());
            shot(c, "many");
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall(REM_F, "clear");
                Mod.staticCall(REM_F, "clearPast");
                mc.options.guiScale().set(window[2]);
            });
            c.ctx().getInput().resizeWindow(window[0], window[1]);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> hudLines(Session c) {
        return c.onClient(mc -> new ArrayList<>((List<String>) Mod.staticCall(HUD, "lastLinesForTest")));
    }

    private static void hud(Session c) throws Exception {
        c.check(!(Boolean) c.onClient(mc -> Mod.call(Mod.cfg(REM), "isHud")), "a fresh config has the HUD ON");
        c.ctx().runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            Mod.staticCall(REM_F, "clear");
        });
        // The in-game HUD layer draws this element on SkyBlock only.
        sidebar(c, "template", "hub");
        c.hx().tab(List.of("Area: Hub", "Profile: Test", ""), null, null);
        c.waitUntil("on SkyBlock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 200);
        try (Settings set = new Settings(c).with(REM, "Enabled", true).with(REM, "Hud", true)) {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(REM_F, "put", null, "10m", false, "picked one");
                Mod.staticCall(REM_F, "put", null, "1h", false, "not picked");
            });
            // Only reminders whose own HUD button is on show.
            c.ctx().waitTicks(30);
            c.check(hudLines(c).isEmpty(), "unmarked reminders show: " + hudLines(c));
            Object picked = list(c).get(0);
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "toggleHud", picked));
            c.waitUntil("only the marked one", mc -> {
                List<String> l = hudLines(c);
                return l.size() == 2 && l.get(1).startsWith("picked one  ");
            }, 100);
            String first = hudLines(c).get(1);
            c.waitUntil("the time left ticking", mc -> !hudLines(c).get(1).equals(first), 60);
            shot(c, "marked");

            // Saved and reloaded: the mark stays.
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(REM), "save");
                Mod.staticCall(REM, "load");
            });
            c.check(hudFlag(c, 0), "the HUD mark was not kept");

            // Unmarked: hidden.
            Object top = list(c).get(0);
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "toggleHud", top));
            c.waitUntil("hidden with nothing to show", mc -> hudLines(c).isEmpty(), 60);
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "clear"));
        }
    }
}
