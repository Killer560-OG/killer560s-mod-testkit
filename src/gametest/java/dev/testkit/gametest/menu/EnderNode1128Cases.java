package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 1128-menu-endernode-switches (endernode-1128, killer560 11-28: "make it all toggleable"): the Ender Nodes card's switch is
 * its first row; with no settings file the feature and every part are OFF; every part has its own ON/OFF row that the menu
 * search finds while the card is off, that turns its setting on when pressed, writes it to the file and keeps it after a
 * re-read of the file (a restart) and a profile reload. Tracer Lines, Tracer Count, Path Line and Path Color are in both jars;
 * Through Walls is in the cheat jar only: a legit jar has neither the row nor the red Cheat header.
 */
final class EnderNode1128Cases {

    private static final String TAB = "gui.tab.EnderNodesTab";
    private static final String[][] LEGIT = {{"Highlight Boxes", "boxes"}, {"Tracer Lines", "tracers"},
            {"Path Line", "path"}, {"Hide Node Particles", "hideParticles"}, {"Debug Messages", "debug"}};
    private static final String[][] CHEAT = {{"Through Walls", "throughWalls"}};
    private static final String[] KEYS = {"enabled", "boxes", "debug", "throughWalls", "tracers", "path", "hideParticles"};

    private EnderNode1128Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1128-menu-endernode-switches", EnderNode1128Cases::switches);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> widgets(boolean scan) {
        try {
            Object tab = Mod.cls(TAB).getDeclaredConstructor().newInstance();
            if (scan) {
                return (List<AbstractWidget>) Mod.call(tab, "searchScanWidgets");
            }
            return (List<AbstractWidget>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                    Runnable.class).invoke(tab, 10, 10, 330, (Runnable) () -> { });
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static AbstractWidget row(List<AbstractWidget> ws, String label) {
        for (AbstractWidget w : ws) {
            String s = w.getMessage().getString();
            if (s.startsWith(label + ":") || s.equals(label)) {
                return w;
            }
        }
        return null;
    }

    private static String toggle(Object cfg, String label, String key) throws Exception {
        Mod.call(cfg, "set", "enabled", false);
        if (row(widgets(true), label) == null) {
            return "the search scan of the card (switch OFF) has no " + label + " row";
        }
        if (row(widgets(false), label) != null) {
            return "the card shows " + label + " while its switch is OFF";
        }
        Mod.call(cfg, "set", "enabled", true);
        AbstractWidget w = row(widgets(false), label);
        if (w == null) {
            return "the card has no " + label + " row";
        }
        String before = w.getMessage().getString();
        if (!before.endsWith("OFF")) {
            return label + " does not read OFF before the press: '" + before + "'";
        }
        Mod.call(w, "press");
        String after = w.getMessage().getString();
        if (!(Boolean) Mod.call(cfg, "on", key) || !after.endsWith("ON")) {
            return "pressing '" + before + "' did not turn " + key + " on (label now '" + after + "')";
        }
        String disk = Files.readString(Path.of(String.valueOf(Mod.call(cfg, "path"))));
        if (!disk.replace(" ", "").contains("\"" + key + "\":true")) {
            return "the file does not hold " + key + " true after the press: " + disk;
        }
        Mod.call(cfg, "set", key, false);
        Mod.call(cfg, "load");
        if (!(Boolean) Mod.call(cfg, "on", key)) {
            return label + " was OFF after a re-read of its file (a restart)";
        }
        Mod.call(cfg, "set", key, false);
        Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
        if (!(Boolean) Mod.call(cfg, "on", key)) {
            return label + " was OFF after a profile reload";
        }
        // and back off through the row
        w = row(widgets(false), label);
        Mod.call(w, "press");
        Mod.call(cfg, "load");
        if ((Boolean) Mod.call(cfg, "on", key)) {
            return "a second press did not turn " + label + " off and save it";
        }
        return null;
    }

    private static void switches(Session c) {
        boolean cheat = Mod.isCheat();
        String result = c.onClient(mc -> {
            Object cfg = Mod.field("endernodes.EnderNodes", "CFG");
            Path file = Path.of(String.valueOf(Mod.call(cfg, "path")));
            byte[] saved = null;
            try {
                saved = Files.exists(file) ? Files.readAllBytes(file) : null;
                // no file: everything off
                Files.deleteIfExists(file);
                Mod.call(cfg, "load");
                for (String key : KEYS) {
                    if ((Boolean) Mod.call(cfg, "on", key)) {
                        return key + " is ON with no settings file (every switch defaults OFF)";
                    }
                }
                // the feature's switch is the first row
                List<AbstractWidget> ws = widgets(false);
                String first = ws.isEmpty() ? "" : ws.get(0).getMessage().getString();
                if (!first.startsWith("Ender Nodes:") || !first.endsWith("OFF")) {
                    return "the first row is not the feature's switch reading OFF: '" + first + "'";
                }
                Mod.call(ws.get(0), "press");
                Mod.call(cfg, "set", "boxes", true); // a marker the reload must drop: only the file counts
                Mod.call(cfg, "load");
                if (!(Boolean) Mod.call(cfg, "isEnabledRaw") || (Boolean) Mod.call(cfg, "on", "boxes")) {
                    return "pressing the feature's switch did not save it ON (enabled " + Mod.call(cfg, "isEnabledRaw") + ")";
                }
                for (String[] r : LEGIT) {
                    String bad = toggle(cfg, r[0], r[1]);
                    if (bad != null) {
                        return bad;
                    }
                }
                Mod.call(cfg, "set", "enabled", true);
                // style, count and color rows show only under their own switch
                for (String label : new String[]{"Box Style", "Fill Opacity", "Box Color", "Path Color", "Tracer Count"}) {
                    if (row(widgets(false), label) != null) {
                        return "the card shows " + label + " with its part switched off";
                    }
                }
                for (String key : new String[]{"boxes", "tracers", "path"}) {
                    Mod.call(cfg, "set", key, true);
                }
                for (String label : new String[]{"Box Style", "Fill Opacity", "Box Color", "Path Color", "Tracer Count"}) {
                    if (row(widgets(false), label) == null) {
                        return "the card has no " + label + " row";
                    }
                }
                if (!row(widgets(false), "Box Style").getMessage().getString().replaceAll("§.", "").equals("Box Style: Outline")) {
                    return "Box Style does not start as Outline: " + row(widgets(false), "Box Style").getMessage().getString();
                }
                boolean header = false;
                for (AbstractWidget w : widgets(false)) {
                    header |= w.getMessage().getString().replaceAll("§.", "").trim().equals("Cheat");
                }
                if (cheat) {
                    for (String[] r : CHEAT) {
                        String bad = toggle(cfg, r[0], r[1]);
                        if (bad != null) {
                            return bad;
                        }
                    }
                    if (!header) {
                        return "the cheat jar's card has no Cheat header";
                    }
                } else {
                    for (String label : new String[]{"Through Walls"}) {
                        if (row(widgets(false), label) != null || row(widgets(true), label) != null) {
                            return "a legit jar's card has the cheat row " + label;
                        }
                    }
                    if (header) {
                        return "a legit jar's card has a Cheat header";
                    }
                }
                if (row(widgets(true), "Reset Colors to Default") == null) {
                    return "the card has no Reset Colors to Default button";
                }
                for (AbstractWidget w : widgets(true)) {
                    if (w.getMessage().getString().endsWith(" Auto")) {
                        return "a row still says Auto: " + w.getMessage().getString();
                    }
                }
                Mod.call(cfg, "set", "enabled", true);
                if (row(widgets(false), "Tracer Color") != null) {
                    return "the card still has a Tracer Color row";
                }
                Mod.call(cfg, "set", "tracerCount", 5);
                Mod.call(cfg, "save");
                Mod.call(cfg, "set", "tracerCount", 1);
                Mod.call(cfg, "load");
                if (((Number) Mod.call(cfg, "num", "tracerCount")).intValue() != 5) {
                    return "Tracer Count 5 was " + Mod.call(cfg, "num", "tracerCount") + " after a re-read of its file";
                }
                Mod.call(cfg, "set", "tracerCount", 99);
                if (((Number) Mod.call(cfg, "num", "tracerCount")).intValue() != 8) {
                    return "Tracer Count is not capped at 8: " + Mod.call(cfg, "num", "tracerCount");
                }
                return "ok " + (cheat ? "cheat: 6 part switches" : "legit: 5 part switches, no cheat rows");
            } catch (Exception e) {
                return "threw " + e;
            } finally {
                try {
                    if (saved != null) {
                        Files.write(file, saved);
                    } else {
                        Files.deleteIfExists(file);
                    }
                } catch (java.io.IOException e) {
                    // the next load reads defaults
                }
                Mod.call(cfg, "load");
                Mod.staticCall("util.FeatureBits", "changed");
            }
        });
        c.note(result);
        c.check(result.startsWith("ok"), result);
    }
}
