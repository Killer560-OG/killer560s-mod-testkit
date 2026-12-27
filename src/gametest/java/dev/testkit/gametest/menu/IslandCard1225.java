package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * One check for the 2026-12-25 cards whose settings are an {@code IslandConfig} held in {@code CFG}: with no settings file the
 * card is its switch alone, OFF; switched ON it has exactly the rows named; every ON/OFF row is still changed after its file is
 * read again (a restart) and after a profile reload; and every row has its own hover text.
 */
final class IslandCard1225 {

    private IslandCard1225() {
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> widgets(String tab) {
        try {
            Object t = Mod.cls(tab).getDeclaredConstructor().newInstance();
            return (List<AbstractWidget>) t.getClass().getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                    .invoke(t, 10, 10, 330, (Runnable) () -> { });
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(AbstractWidget w) {
        return w.getMessage().getString().replaceAll("§.", "");
    }

    /** The rows that hold a value ("Label: value"); headers and notes are left out. */
    private static List<AbstractWidget> rows(String tab) {
        return new ArrayList<>(widgets(tab).stream().filter(w -> text(w).contains(": ")).toList());
    }

    private static String row(String tab, String label) {
        return rows(tab).stream().map(IslandCard1225::text).filter(t -> t.startsWith(label + ": ")).findFirst().orElse("no row " + label);
    }

    private static void ok(boolean good, String why) {
        if (!good) {
            throw new AssertionError(why);
        }
    }

    static void check(Session c, String tab, String card, String category, String holder, String... expected) {
        c.note(c.onClient(mc -> {
            Object cfg = Mod.field(holder, "CFG");
            Path file = Path.of(String.valueOf(Mod.call(cfg, "path")));
            byte[] saved = null;
            try {
                saved = Files.exists(file) ? Files.readAllBytes(file) : null;
                Files.deleteIfExists(file);
                Mod.call(cfg, "load");
                List<String> seen = rows(tab).stream().map(IslandCard1225::text).toList();
                ok(seen.equals(List.of(card + ": OFF")), "with no file the card is not one switch reading OFF: " + seen);
                Mod.call(rows(tab).get(0), "press");
                Mod.call(cfg, "load");
                ok((Boolean) Mod.call(cfg, "isEnabledRaw"), "the switch was not saved");

                List<String> want = new ArrayList<>(List.of(card + ": ON"));
                want.addAll(List.of(expected));
                seen = rows(tab).stream().map(IslandCard1225::text).toList();
                ok(seen.equals(want), "the rows are " + seen + ", not " + want);
                int switches = 0;
                for (String was : want) {
                    String label = was.substring(0, was.indexOf(": "));
                    Object tip = label.equals(card) ? Mod.staticCall("gui.SettingTooltips", "describe", card, card)
                            : Mod.staticCall("gui.SettingTooltips", "describeScoped", card, category, label);
                    ok(tip != null && String.valueOf(tip).length() > 25, label + " has no hover text of its own: " + tip);
                    if (label.equals(card) || !was.endsWith(": ON") && !was.endsWith(": OFF")) {
                        continue;
                    }
                    switches++;
                    String now = label + (was.endsWith(": ON") ? ": OFF" : ": ON");
                    Mod.call(rows(tab).stream().filter(w -> text(w).equals(was)).findFirst().orElseThrow(), "press");
                    Mod.call(cfg, "load");
                    ok(row(tab, label).equals(now), "after a press and a re-read of the file: " + row(tab, label));
                    Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                    ok(row(tab, label).equals(now), "after a profile reload: " + row(tab, label));
                    Mod.call(rows(tab).stream().filter(w -> text(w).equals(now)).findFirst().orElseThrow(), "press");
                    ok(row(tab, label).equals(was), "pressed back: " + row(tab, label));
                }
                return card + ": " + (want.size() - 1) + " rows, " + switches + " switches saved, " + file.getParent().getFileName() + "/" + file.getFileName();
            } catch (IOException e) {
                throw new AssertionError(e);
            } finally {
                try {
                    if (saved == null) {
                        Files.deleteIfExists(file);
                    } else {
                        Files.write(file, saved);
                    }
                } catch (IOException e) {
                    c.note("could not put the settings back: " + e);
                }
                Mod.call(cfg, "load");
            }
        }));
    }
}
