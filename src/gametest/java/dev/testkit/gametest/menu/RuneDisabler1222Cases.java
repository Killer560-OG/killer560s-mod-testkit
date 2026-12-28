package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1222-menu-rune-disabler (rune-disabler-1222): the Rune Disabler card's switch is its first row and OFF with no settings
 * file; then Your Runes and Other Players' Runes (ON), a search box, Disable All, Enable All and one row per rune, sorted by
 * name, all ON (shown). A press turns a rune OFF, writes the file and is still there after a re-read of it (a restart) and a
 * profile reload; the two buttons change every rune that can be switched and leave the rest; typing leaves the matching rows
 * only, right under the buttons; every row has its own hover text.
 */
final class RuneDisabler1222Cases {

    private static final String TAB = "gui.tab.RuneDisablerTab";

    private RuneDisabler1222Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-menu-rune-disabler", RuneDisabler1222Cases::card);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> widgets() {
        try {
            Object tab = Mod.cls(TAB).getDeclaredConstructor().newInstance();
            return (List<AbstractWidget>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                    Runnable.class).invoke(tab, 10, 10, 330, (Runnable) () -> { });
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static List<AbstractWidget> rows(List<AbstractWidget> ws, boolean visibleOnly) {
        List<AbstractWidget> out = new ArrayList<>();
        for (AbstractWidget w : ws) {
            if (w.getMessage().getString().contains(" Rune: ") && (w.visible || !visibleOnly)) {
                out.add(w);
            }
        }
        return out;
    }

    private static String text(AbstractWidget w) {
        return w.getMessage().getString().replaceAll("§.", "");
    }

    private static AbstractWidget row(List<AbstractWidget> ws, String start) {
        return ws.stream().filter(w -> text(w).startsWith(start)).findFirst().orElseThrow(() -> new AssertionError("no row " + start));
    }

    private static void ok(boolean good, String why) {
        if (!good) {
            throw new AssertionError(why);
        }
    }

    private static long reading(String state) {
        return rows(widgets(), false).stream().filter(w -> text(w).contains(" Rune: " + state)).count();
    }

    private static void card(Session c) {
        String note = c.onClient(mc -> {
            Object cfg = Mod.field("runedisabler.RuneDisabler", "CFG");
            Path file = Path.of(String.valueOf(Mod.call(cfg, "path")));
            byte[] saved = null;
            try {
                saved = Files.exists(file) ? Files.readAllBytes(file) : null;
                Files.deleteIfExists(file);
                Mod.call(cfg, "load");
                List<AbstractWidget> ws = widgets();
                ok(ws.size() == 1 && text(ws.get(0)).equals("Rune Disabler: OFF"), "with no file the card is not one switch reading OFF: "
                        + ws.stream().map(RuneDisabler1222Cases::text).toList());
                Mod.call(ws.get(0), "press");
                Mod.call(cfg, "load");
                ok((Boolean) Mod.call(cfg, "isEnabledRaw"), "the switch was not saved");

                ws = widgets();
                ok(text(ws.get(0)).equals("Rune Disabler: ON") && text(ws.get(1)).equals("Your Runes: ON")
                        && text(ws.get(2)).equals("Other Players' Runes: ON"), "the first rows are "
                        + ws.subList(0, 3).stream().map(RuneDisabler1222Cases::text).toList());
                Object[] all = (Object[]) Mod.field("runedisabler.Rune", "ALL");
                List<AbstractWidget> rows = rows(ws, true);
                List<String> names = rows.stream().map(w -> text(w).substring(0, text(w).indexOf(" Rune:"))).toList();
                ok(all.length >= 70 && rows.size() == all.length, rows.size() + " rows for " + all.length + " runes");
                ok(names.equals(names.stream().sorted().toList()), "the runes are not sorted by name: " + names);
                long locked = rows.stream().filter(w -> !w.active).count();
                ok(reading("ON") == all.length - locked && reading("Not Recorded Yet") == locked && locked < 10,
                        reading("ON") + " runes read ON and " + locked + " cannot be switched, of " + all.length);
                int step = rows.get(1).getY() - rows.get(0).getY();
                for (int i = 1; i < rows.size(); i++) {
                    ok(rows.get(i).getY() - rows.get(i - 1).getY() == step && step >= rows.get(0).getHeight(), "row " + i + " is out of line");
                }
                for (AbstractWidget w : rows) {
                    String label = text(w).substring(0, text(w).indexOf(':'));
                    Object tip = Mod.staticCall("gui.SettingTooltips", "describeScoped", "Rune Disabler", "Cosmetics", label);
                    ok(tip != null && String.valueOf(tip).length() > 40, label + " has no hover text of its own: " + tip);
                }

                Mod.call(row(ws, "Hot Rune:"), "press");
                ok(text(row(ws, "Hot Rune:")).equals("Hot Rune: OFF"), "after a press: " + text(row(ws, "Hot Rune:")));
                Mod.call(cfg, "set", "off_HOT", false);
                Mod.call(cfg, "load");
                ok(text(row(widgets(), "Hot Rune:")).equals("Hot Rune: OFF") && reading("OFF") == 1, "Hot was not OFF after a re-read of the file");
                Mod.call(cfg, "set", "off_HOT", false);
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                ok(reading("OFF") == 1, "Hot was not OFF after a profile reload");

                Mod.call(row(ws, "Disable All"), "press");
                Mod.call(cfg, "load");
                ok(reading("OFF") == all.length - locked && reading("ON") == 0, "Disable All left " + reading("ON") + " ON");
                Mod.call(row(ws, "Enable All"), "press");
                Mod.call(cfg, "load");
                ok(reading("ON") == all.length - locked && reading("OFF") == 0, "Enable All left " + reading("OFF") + " OFF");

                ws = widgets();
                EditBox box = (EditBox) ws.stream().filter(w -> w instanceof EditBox).findFirst().orElseThrow(() -> new AssertionError("no search box"));
                int top = rows(ws, true).get(0).getY();
                box.setValue("SNAKE");
                rows = rows(ws, true);
                ok(rows.size() == 2 && text(rows.get(0)).startsWith("Endersnake Rune") && text(rows.get(1)).startsWith("Snake Rune")
                        && rows.get(0).getY() == top && rows.get(1).getY() == top + step, "searching SNAKE shows "
                        + rows.stream().map(w -> text(w) + "@" + w.getY()).toList());
                box.setValue("");
                ok(rows(ws, true).size() == all.length, "clearing the search did not bring every rune back");
                return all.length + " runes, " + locked + " of them not switchable";
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            } finally {
                try {
                    if (saved == null) {
                        Files.deleteIfExists(file);
                    } else {
                        Files.write(file, saved);
                    }
                } catch (java.io.IOException e) {
                    c.note("could not put the settings back: " + e);
                }
                Mod.call(cfg, "load");
            }
        });
        c.note(note);
    }
}
