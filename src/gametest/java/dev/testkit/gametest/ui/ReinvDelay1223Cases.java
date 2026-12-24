package dev.testkit.gametest.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Reinv Delay belongs to Party Commands' Reinvite switch (mod reinv-delay-move-1223; it was a Reparty row in Custom Commands).
 * <ul>
 *   <li>1223-ui-reinv-delay-row: the slider is the whole next line under Reinvite in a stacked and in a side-by-side
 *       drawer, a real press on Reinvite takes it away and brings it back, a press on its track changes and saves the
 *       delay, Custom Commands has no such row, and the menu search finds it with the switch on and off.</li>
 *   <li>1223-ui-reinv-delay-carry: the delay saved by an older version is read out of Reparty's file once, survives a
 *       Reparty save, loses to one chosen since, and a Reset of the card brings back 5 without touching Reparty.</li>
 * </ul>
 */
final class ReinvDelay1223Cases {

    private static final String PCC = "partycommands.PartyCommandsConfig";
    private static final String RPC = "reparty.RepartyConfig";
    private static final String ROW = "Reinv Delay";
    /** The mod's own drawer widths: 340 stacks side-by-side rows (his), 418 is the widest and keeps them beside each other. */
    private static final int[] WIDTHS = {340, 418};

    private ReinvDelay1223Cases() {
    }

    // ---- 1223-ui-reinv-delay-row ------------------------------------------------------------------------------------

    static void row(UiCase c) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            c.onClient(mc -> {
                Mod.call(Mod.cfg(PCC), "setEnabled", true);
                reinvite(true);
                for (String on : List.of("setEnabled", "setAutoRejoin", "setRejoinOnKick")) {
                    Mod.call(Mod.cfg(RPC), on, true);
                }
                return null;
            });
            for (int width : WIDTHS) {
                String wrong = c.onClient(mc -> underReinvite(drawer("PartyCommandsTab", width), 0, width));
                c.check(wrong == null, "Party Commands " + width + " wide: " + wrong);
                List<String> custom = c.onClient(mc -> labels(drawer("CustomCommandsTab", width)));
                for (String kept : List.of("Invite Delay", "Auto Rejoin", "Rejoin After Kick", "Rejoin Window")) {
                    c.check(custom.stream().anyMatch(l -> l.startsWith(kept + ":")), "Custom Commands lost " + kept + ": " + custom);
                }
                c.check(custom.stream().noneMatch(l -> l.startsWith(ROW)), "Custom Commands still has the row: " + custom);
            }

            Screen s = c.onClient(mc -> {
                try {
                    Screen menu = MenuACases.open(mc);
                    Object tab = MenuACases.leaf("PartyCommandsTab");
                    Mod.call(menu, "selectCategory", MenuACases.name(MenuACases.category(tab)));
                    Mod.call(menu, "openFeature", tab);
                    return menu;
                } catch (Exception e) {
                    throw new AssertionError(UiCase.describe(e), e);
                }
            });
            c.ticks(3);
            liveRow(c, s, true);
            pressReinvite(c, s);
            liveRow(c, s, false);
            c.check(!c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(PCC), "isOn", command())), "the press did not turn Reinvite off");
            pressReinvite(c, s);
            liveRow(c, s, true);

            // The track's ends are the setting's ends, and a release saves.
            for (int[] end : new int[][]{{4, 1}, {5, 15}}) {
                double[] b = ChatBatchUiCases.box(c, s, ROW);
                c.onClient(mc -> {
                    MenuACases.press(s, b[end[0]], b[1] + b[3] / 2);
                    return null;
                });
                c.ticks(2);
                String label = c.onClient(mc -> labels(MenuACases.paneRows(s)).stream().filter(l -> l.startsWith(ROW)).findFirst().orElse("no row"));
                c.check(delay(c) == end[1] && label.equals(ROW + ": " + end[1] + " s"),
                        "pressed at the track's end for " + end[1] + " s: the setting is " + delay(c) + ", the row reads " + label);
                int saved = json(path(c, "partycommands")).get("reinvDelay").getAsInt();
                c.check(saved == end[1], "the file holds " + saved + " after the release, want " + end[1]);
            }

            for (boolean on : new boolean[]{true, false}) {
                c.onClient(mc -> {
                    reinvite(on);
                    return null;
                });
                for (String query : List.of("reinv delay", "reinvite delay")) {
                    List<String> hits = c.onClient(mc -> {
                        EditBox box = (EditBox) Mod.field(s, "searchField");
                        box.setValue("");   // drops the index, so the rows are read again with the switch as it is now
                        box.setValue(query);
                        List<String> out = new ArrayList<>();
                        for (Object r : MenuACases.results(s)) {
                            out.add(MenuACases.tabId(r) + "/" + Mod.call(r, "label"));
                        }
                        return out;
                    });
                    List<String> found = hits.stream().filter(h -> h.endsWith("/" + ROW)).toList();
                    c.check(found.equals(List.of("PartyCommandsTab/" + ROW)) && hits.indexOf(found.get(0)) < 3,
                            "search '" + query + "' with Reinvite " + (on ? "on" : "off") + " lists " + hits.stream().limit(6).toList());
                }
            }
            c.note("under Reinvite at " + WIDTHS[0] + " and " + WIDTHS[1] + " and in the live drawer, gone from Custom Commands, 1 to 15 s saved");
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    private static Object command() {
        return Mod.enumValue(PCC + "$Command", "REINVITE");
    }

    private static void reinvite(boolean on) {
        Mod.call(Mod.cfg(PCC), "setOn", command(), on);
    }

    /** A tab's rows laid out as the menu's drawer lays them out at this content width, top to bottom. */
    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> drawer(String tab, int width) {
        List<AbstractWidget> rows = (List<AbstractWidget>) Mod.staticCall("gui.RowLayout", "build", MenuACases.leaf(tab), 0, 0, width,
                (Runnable) () -> { });
        boolean stacks = width < (Integer) Mod.field("gui.ModScreen", "STACK_BELOW");
        Mod.staticCall("gui.ModScreen", stacks ? "stackRows" : "widenLoneRows", rows, 0, width);
        Mod.staticCall("gui.RowLayout", "normalize", rows);
        return rows;
    }

    private static List<String> labels(List<AbstractWidget> rows) {
        return rows.stream().map(ModScreenDriver::label).toList();
    }

    /** What is wrong with where the slider sits, null when it is the whole next line under Reinvite. */
    private static String underReinvite(List<AbstractWidget> built, int x, int width) {
        List<AbstractWidget> rows = new ArrayList<>(built);
        rows.sort(Comparator.comparingInt(AbstractWidget::getY).thenComparingInt(AbstractWidget::getX));
        List<String> labels = labels(rows);
        int at = labels.indexOf("Reinvite: ON");
        if (at < 0) {
            return "no Reinvite switch reading ON: " + labels;
        }
        if (at + 1 >= rows.size() || !labels.get(at + 1).startsWith(ROW + ": ")) {
            return "the row after Reinvite is not " + ROW + ": " + labels;
        }
        AbstractWidget parent = rows.get(at);
        AbstractWidget slider = rows.get(at + 1);
        if (slider.getY() != parent.getY() + parent.getHeight() + 4) {
            return ROW + " is at " + slider.getY() + ", Reinvite ends at " + (parent.getY() + parent.getHeight());
        }
        if (slider.getX() != x || slider.getWidth() != width) {
            return ROW + " is " + slider.getWidth() + " wide at " + slider.getX() + ", the drawer " + width + " at " + x;
        }
        for (AbstractWidget w : rows) {
            if (w != slider && w != parent && w.getY() < slider.getY() + slider.getHeight() && w.getY() + w.getHeight() > parent.getY()) {
                return "'" + ModScreenDriver.label(w) + "' sits beside Reinvite or " + ROW;
            }
        }
        return null;
    }

    /** The open drawer has the slider right under Reinvite, or not at all. */
    private static void liveRow(UiCase c, Screen s, boolean shown) {
        String wrong = c.onClient(mc -> {
            List<AbstractWidget> rows = MenuACases.paneRows(s);
            if (!shown) {
                return labels(rows).stream().anyMatch(l -> l.startsWith(ROW)) ? "the row shows with Reinvite off" : null;
            }
            AbstractWidget first = rows.stream().filter(w -> ModScreenDriver.label(w).equals("Reinvite: ON")).findFirst().orElse(null);
            return first == null ? "no Reinvite: ON in " + labels(rows) : underReinvite(rows, first.getX(), first.getWidth());
        });
        c.check(wrong == null, "the open drawer: " + wrong);
    }

    private static void pressReinvite(UiCase c, Screen s) {
        double[] b = ChatBatchUiCases.box(c, s, "Reinvite: ");
        c.onClient(mc -> {
            MenuACases.press(s, b[0] + b[2] / 2, b[1] + b[3] / 2);
            return null;
        });
        c.ticks(3);
    }

    // ---- 1223-ui-reinv-delay-carry ----------------------------------------------------------------------------------

    static void carry(UiCase c) throws Exception {
        Path party = path(c, "partycommands");
        Path reparty = path(c, "reparty");
        Path chat = path(c, "chatcommands");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            // Both files as an older version left them.
            Files.deleteIfExists(chat);
            write(party, "{\"version\":3,\"enabled\":true,\"cmd.kick\":false}");
            write(reparty, old(9));
            load(c);
            c.check(delay(c) == 9, "9 s saved by an older version reads " + delay(c));
            JsonObject own = json(party);
            c.check(own.get("reinvDelay").getAsInt() == 9 && own.get("enabled").getAsBoolean() && !own.get("cmd.kick").getAsBoolean(),
                    "Party Commands' file after the carry: " + own);
            repartyKept(c, reparty);

            // Reparty saves its own file and the game starts again.
            c.onClient(mc -> Mod.call(Mod.cfg(RPC), "save"));
            load(c);
            c.check(delay(c) == 9, "after a Reparty save and a restart it reads " + delay(c));
            repartyKept(c, reparty);

            // An old Reparty file comes back (a profile saved before the move): the delay chosen since stays.
            c.onClient(mc -> {
                Mod.call(Mod.cfg(PCC), "setReinvDelay", 3);
                return Mod.call(Mod.cfg(PCC), "save");
            });
            write(reparty, old(9));
            load(c);
            c.check(delay(c) == 3, "the delay chosen since (3) was replaced: " + delay(c));
            repartyKept(c, reparty);

            // Reset brings the default back and leaves the other card's file alone; the old value is gone for good.
            c.check(CardResetCases.ready(c), "the card reset scan never finished");
            boolean reset = c.onClient(mc -> (Boolean) Mod.staticCall("gui.CardReset", "reset", MenuACases.leaf("PartyCommandsTab")));
            c.check(reset && delay(c) == 5, "a Reset (" + reset + ") reads " + delay(c));
            repartyKept(c, reparty);
            load(c);
            c.check(delay(c) == 5, "after the Reset and a restart it reads " + delay(c));

            // Party Commands never saved a file, and values outside the slider.
            for (int[] v : new int[][]{{12, 12}, {99, 15}, {0, 1}}) {
                Files.deleteIfExists(party);
                write(reparty, old(v[0]));
                load(c);
                c.check(delay(c) == v[1] && !c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(PCC), "isEnabledRaw")),
                        v[0] + " s with no Party Commands file reads " + delay(c) + ", want " + v[1] + " and the feature still off");
                c.check(json(party).get("reinvDelay").getAsInt() == v[1], "not saved: " + json(party));
            }
            // Nothing saved anywhere: the default, and no file written.
            Files.deleteIfExists(party);
            Files.deleteIfExists(reparty);
            load(c);
            c.check(delay(c) == 5 && !Files.exists(party) && !Files.exists(reparty), "a fresh install reads " + delay(c) + " or wrote a file");
            c.note("9 s carried once, kept through a Reparty save, a newer 3 s wins, Reset gives 5, 99 and 0 end at 15 and 1");
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
        }
    }

    private static String old(int delay) {
        return "{\"enabled\":true,\"autoRejoin\":true,\"rejoinOnKick\":true,\"inviteDelay\":2.5,\"rejoinWindow\":45,\"reinvDelay\":" + delay + "}";
    }

    /** Reparty's file without the delay, its own settings as they were. */
    private static void repartyKept(UiCase c, Path file) throws Exception {
        JsonObject o = Files.exists(file) ? json(file) : new JsonObject();
        c.check(!o.has("reinvDelay") && o.has("rejoinWindow") && o.get("rejoinWindow").getAsInt() == 45 && o.get("inviteDelay").getAsDouble() == 2.5
                && o.get("enabled").getAsBoolean() && o.get("autoRejoin").getAsBoolean() && o.get("rejoinOnKick").getAsBoolean(),
                "Reparty's file: " + o);
    }

    private static void load(UiCase c) {
        c.onClient(mc -> {
            Mod.staticCall(RPC, "load");
            return Mod.staticCall(PCC, "load");
        });
    }

    private static int delay(UiCase c) {
        return c.onClient(mc -> (Integer) Mod.call(Mod.cfg(PCC), "getReinvDelay"));
    }

    private static Path path(UiCase c, String feature) {
        return c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-" + feature + ".json"));
    }

    private static void write(Path file, String json) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }

    private static JsonObject json(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
}
