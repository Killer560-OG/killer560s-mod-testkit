package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * killer560 (2026-10-08): "Chat keybinds and command shortcuts should be combined into just chat keybinds." (mod branch
 * chat-keybinds-merge). The rows themselves are 541-545 ({@link CmdShortcutsCases}, now driving the merged tab) and the
 * sending is 623-625 in the Hx session.
 * Since mod splitcmds-1213 (killer560, 2026-12-13) the key binds and the typed commands are two cards with their own
 * switches, and Reparty is a section of Custom Commands; 621 checks that.
 * <ul>
 *   <li>621: the menu has ONE Chat Keybinds tab and no Command Shortcuts tab anywhere; it shows its master switch and four
 *       section headers in order (Catacombs / Master Mode, Kuudra, Reparty, Custom Shortcuts at the bottom); a bind row and a custom
 *       row each have ON/OFF, a key button (same column), their boxes and Delete, nothing overlaps or leaves the column;
 *       the master switch is the shortcuts' switch too (off hides every section); every row has a tooltip under the
 *       merged tab's scope and no {@code "command shortcuts/..."} key is left orphaned.</li>
 *   <li>622: migration. Old-format fixtures of BOTH files ({@code testkit-ui/chat-keybinds-merge/}) are written to the
 *       live config paths and the config reloaded: every bind, key, text, group toggle and custom shortcut survives, a
 *       half that was switched off keeps its rows off, the merged file holds everything, the old shortcuts file is
 *       renamed to {@code .migrated}, a second load changes nothing, an old shortcuts file reappearing (an old profile)
 *       is taken, legacy formats of each file still migrate, and a migrated custom shortcut registers live.</li>
 * </ul>
 */
final class ChatKeybindsMergeCases {

    private static final String KB = CmdShortcutsCases.KB;
    private static final String CFG = CmdShortcutsCases.CFG;
    private static final String GROUP = CmdShortcutsCases.GROUP;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<String> ORDER = List.of("Catacombs / Master Mode", "Kuudra", "Reparty", "Custom Shortcuts");

    private ChatKeybindsMergeCases() {
    }

    // ---- 621 ------------------------------------------------------------------------------------------------------

    static void mergedTab(UiCase c) throws Exception {
        c.check(CmdShortcutsCases.hasMerge(), "this jar has no merged Chat Keybinds (CommandShortcutsConfig.setCustomKey)");
        // (a) the menu: one Chat Keybinds, one Custom Commands, no Command Shortcuts and no Reparty card.
        List<String> paths = c.onClient(mc -> {
            try {
                R.setStatic(R.cls(ModScreenDriver.MOD_SCREEN), "tabs", null);
                ModScreenDriver d = new ModScreenDriver(mc);
                List<ModScreenDriver.Node> flat = new ArrayList<>();
                ModScreenDriver.flatten(d.tree(), flat);
                List<String> out = new ArrayList<>();
                for (ModScreenDriver.Node n : flat) {
                    out.add(n.path());
                }
                return out;
            } catch (Throwable t) {
                throw new AssertionError("could not open gui.ModScreen: " + UiCase.describe(t), t);
            }
        });
        c.check(paths.size() > 100, "only " + paths.size() + " menu nodes - the walk is broken");
        Map<String, Integer> count = new LinkedHashMap<>();
        for (String p : paths) {
            count.merge(p.substring(p.lastIndexOf('>') + 1).trim(), 1, Integer::sum);
        }
        c.check(count.getOrDefault("Chat Keybinds", 0) == 1, "Chat Keybinds tabs: " + count.get("Chat Keybinds"));
        c.check(count.getOrDefault("Custom Commands", 0) == 1, "Custom Commands tabs: " + count.get("Custom Commands"));
        c.check(!count.containsKey("Reparty") && !count.containsKey("Command Shortcuts"), "a Reparty or Command Shortcuts card is still there");

        CmdShortcutsCases.reset(c);
        c.onClient(mc -> {
            Object kb = Mod.cfg(KB);
            Mod.call(kb, "setEnabled", true);
            Mod.call(kb, "addBind");
            @SuppressWarnings("unchecked")
            List<Object> binds = (List<Object>) Mod.call(kb, "binds");
            CmdShortcutsCases.setBind(binds.get(0), 80, "/pets");
            Object cfg = Mod.cfg(CFG);
            Object row = Mod.call(cfg, "addCustom");
            Mod.call(cfg, "setCustomName", row, "k5merge");
            Mod.call(cfg, "setCustomCommand", row, "/warp dh");
            Mod.call(cfg, "setCustomKey", row, 327);
            Mod.call(Mod.cfg("reparty.RepartyConfig"), "setEnabled", false);
            Mod.call(kb, "save");
            return null;
        });
        // (b) the Custom Commands card: its switch first, four headers in order (Custom Shortcuts last), the custom row;
        // switching it off keeps Reparty.
        ModScreenDriver d = CmdShortcutsCases.open(c);
        try {
            List<AbstractWidget> ws = CmdShortcutsCases.content(c, d);
            Map<String, Integer> headerY = new LinkedHashMap<>();
            AbstractWidget master = null;
            AbstractWidget reparty = null;
            EditBox name = null;
            for (AbstractWidget w : ws) {
                String l = ModScreenDriver.label(w);
                if (w instanceof StringWidget && ORDER.contains(l)) {
                    headerY.put(l, w.getY());
                } else if (l.equals("Custom Commands: ON")) {
                    master = w;
                } else if (l.equals("Reparty: OFF")) {
                    reparty = w;
                } else if (w instanceof EditBox e && w.getMessage().getString().equals("Shortcut Name")) {
                    name = e;
                }
                c.check(!w.getMessage().getString().equals("Command or message"), "a key bind row is on Custom Commands");
            }
            c.check(master != null && reparty != null && master.getY() < reparty.getY(), "switch rows: "
                    + CmdShortcutsCases.labels(ws));
            c.check(headerY.keySet().containsAll(ORDER), "section headers " + headerY.keySet() + ", want " + ORDER);
            for (int i = 1; i < ORDER.size(); i++) {
                Integer a = headerY.get(ORDER.get(i - 1));
                Integer b = headerY.get(ORDER.get(i));
                c.check(a != null && b != null && a < b, ORDER.get(i - 1) + " is not above " + ORDER.get(i));
            }
            c.check(String.valueOf(CmdShortcutsCases.labels(ws)).contains("Reparty Toggle Keybind"),
                    "no Reparty toggle key row while Reparty is off: " + CmdShortcutsCases.labels(ws));
            c.check(name != null && "k5merge".equals(name.getValue()), "custom row missing");
            CmdShortcutsCases.overlaps(c, ws);
            tooltips(c, ws, headerY.getOrDefault("Reparty", Integer.MAX_VALUE), headerY.getOrDefault("Custom Shortcuts", Integer.MAX_VALUE));

            CmdShortcutsCases.press(c, d, "Custom Commands: ON");
            c.check(!on(c, CFG, "isEnabledRaw"), "Custom Commands did not switch off");
            c.check(on(c, KB, "isEnabledRaw"), "switching Custom Commands off switched the key binds off");
            String off = String.valueOf(CmdShortcutsCases.labels(CmdShortcutsCases.content(c, d)));
            c.check(off.contains("Custom Commands: OFF") && !off.contains("+ Add Shortcut")
                    && off.contains("Reparty: OFF"), "switched off the card shows " + off);
            CmdShortcutsCases.press(c, d, "Reparty: OFF");
            c.check(on(c, "reparty.RepartyConfig", "getEnabledRaw"), "Reparty did not switch on with Custom Commands off");
            c.check(!on(c, CFG, "isEnabledRaw"), "Reparty switched Custom Commands on");
            // Reparty's old card id is its toggle key now.
            boolean toggled = c.onClient(mc -> Boolean.FALSE.equals(Mod.staticCall("gui.ModuleKeybinds", "press", "RepartyTab")));
            c.check(toggled && !on(c, "reparty.RepartyConfig", "getEnabledRaw"), "the RepartyTab toggle key did not switch Reparty off");
            CmdShortcutsCases.press(c, d, "Custom Commands: OFF");
            c.check(on(c, CFG, "isEnabledRaw"), "Custom Commands did not switch back on");
            c.note("Chat Keybinds and Custom Commands are separate cards with separate switches; Reparty is a section with its "
                    + "own switch and toggle key; headers " + headerY);
        } finally {
            CmdShortcutsCases.close(c);
            c.onClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Object> binds = (List<Object>) Mod.call(Mod.cfg(KB), "binds");
                binds.clear();
                Mod.call(Mod.cfg(KB), "setEnabled", false);
                Mod.call(Mod.cfg(KB), "save");
                return null;
            });
            CmdShortcutsCases.reset(c);
        }
    }

    private static boolean on(UiCase c, String cfg, String getter) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(cfg), getter));
    }

    /** Every Custom Commands row outside Reparty's section has a hover, and none is left on the removed tab's scope. */
    private static void tooltips(UiCase c, List<AbstractWidget> ws, int repartyY, int shortcutsY) {
        List<String> missing = new ArrayList<>();
        for (AbstractWidget w : ws) {
            if (w instanceof StringWidget || w.getY() >= repartyY && w.getY() < shortcutsY) {
                continue;
            }
            String label = w instanceof EditBox ? w.getMessage().getString() : ModScreenDriver.label(w);
            String tip = c.onClient(mc -> {
                try {
                    return (String) R.cls("gui.SettingTooltips").getMethod("describe", String.class,
                            AbstractWidget.class, String.class).invoke(null, null, w, label);
                } catch (ReflectiveOperationException e) {
                    return "threw " + e;
                }
            });
            if (tip == null || tip.isEmpty()) {
                missing.add(label);
            }
        }
        c.check(missing.isEmpty(), "rows with no tooltip: " + missing);
        @SuppressWarnings("unchecked")
        Map<String, String> all = c.onClient(mc ->
                new LinkedHashMap<>((Map<String, String>) R.getStatic(R.cls("gui.SettingTooltips"), "DESCRIPTIONS")));
        c.check(all.keySet().stream().noneMatch(k -> k.startsWith("command shortcuts/")), "tooltips still keyed to the removed tab");
    }

    // ---- 622 ------------------------------------------------------------------------------------------------------

    static void migration(UiCase c) throws Exception {
        c.check(CmdShortcutsCases.hasMerge(), "this jar has no merged Chat Keybinds (CommandShortcutsConfig.setCustomKey)");
        Path kbFile = c.onClient(mc -> (Path) R.getStatic(R.cls(KB), "CONFIG_PATH"));
        Path scFile = c.onClient(mc -> (Path) R.getStatic(R.cls(KB), "OLD_SHORTCUTS_PATH"));
        Path migrated = scFile.resolveSibling(scFile.getFileName() + ".migrated");
        c.check(kbFile.getFileName().toString().equals("killer560smod-commandkeybinds.json")
                && scFile.getFileName().toString().equals("killer560smod-commandshortcuts.json"),
                "unexpected config paths " + kbFile + " / " + scFile);
        String kbBackup = Files.exists(kbFile) ? Files.readString(kbFile, StandardCharsets.UTF_8) : null;
        List<String> done = new ArrayList<>();
        try {
            // A: both halves on.
            State a = migrate(c, kbFile, scFile, migrated, "old-commandkeybinds-on.json", "old-commandshortcuts-on.json");
            c.check(a.master, "A: switch off");
            c.check(a.binds.equals(List.of("80|/pets|on", "-102|gg|on", "-1|/warp dh|on")), "A: binds " + a.binds);
            c.check(a.groupsOff.equals(List.of("CATA_F3", "KUUDRA_HOT")), "A: groups off " + a.groupsOff);
            c.check(a.customs.equals(List.of("k5mig|/warp dh|on|-1", "k5off|is hub|off|-1")), "A: customs " + a.customs);
            c.check(!Files.exists(scFile), "A: the old shortcuts file is still there");
            c.check(Files.exists(migrated) && Files.readString(migrated, StandardCharsets.UTF_8)
                    .contains("k5mig"), "A: no .migrated copy of the old file");
            JsonObject merged = JsonParser.parseString(Files.readString(kbFile, StandardCharsets.UTF_8)).getAsJsonObject();
            c.check(merged.has("shortcuts") && merged.getAsJsonObject("shortcuts").has("group.cata_f3")
                    && !merged.getAsJsonObject("shortcuts").get("group.cata_f3").getAsBoolean()
                    && merged.getAsJsonObject("shortcuts").getAsJsonArray("custom").size() == 2
                    && merged.getAsJsonArray("binds").size() == 3, "A: merged file " + merged);
            // ...and it registers live, like any edit.
            CmdShortcutsCases.awaitRoot(c, "k5mig", true);
            c.check(!CmdShortcutsCases.canUse(c, "k5off"), "A: the switched-off k5off parses");
            done.add("A both on: " + a);

            // A again: a second load of the merged file changes nothing and rewrites no .migrated.
            String mergedText = Files.readString(kbFile, StandardCharsets.UTF_8);
            long migratedTime = Files.getLastModifiedTime(migrated).toMillis();
            c.onClient(mc -> Mod.staticCall(KB, "load"));
            State a2 = state(c);
            c.check(a2.toString().equals(a.toString()), "A reload: " + a2 + " vs " + a);
            c.check(Files.readString(kbFile, StandardCharsets.UTF_8).equals(mergedText), "A reload rewrote the file");
            c.check(Files.getLastModifiedTime(migrated).toMillis() == migratedTime, "A reload touched .migrated");
            done.add("A reload unchanged");

            // An old profile applied over a merged file: its shortcuts file is taken, the binds kept.
            write(scFile, "old-commandshortcuts-profile.json");
            c.onClient(mc -> Mod.staticCall(KB, "load"));
            State p = state(c);
            c.check(p.master && p.binds.equals(a.binds), "profile: switch/binds " + p);
            c.check(p.groupsOff.equals(List.of("CATA_F7")) && p.customs.equals(List.of("k5prof|/warp dh|on|-1")),
                    "profile: " + p);
            c.check(!Files.exists(scFile), "profile: the old shortcuts file is still there");
            done.add("old profile over merged: " + p);

            // B-D: each old switch carries over to its own card and no row is touched.
            for (boolean[] half : new boolean[][]{{false, true}, {true, false}, {false, false}}) {
                State h = migrate(c, kbFile, scFile, migrated,
                        "old-commandkeybinds-" + (half[0] ? "on" : "off") + ".json",
                        "old-commandshortcuts-" + (half[1] ? "on" : "off") + ".json");
                c.check(h.master == half[0] && on(c, CFG, "isEnabledRaw") == half[1], "switches for " + java.util.Arrays.toString(half)
                        + ": keys " + h.master + ", commands " + on(c, CFG, "isEnabledRaw"));
                c.check(h.binds.equals(a.binds) && h.groupsOff.equals(a.groupsOff) && h.customs.equals(a.customs),
                        "rows changed: " + h);
                CmdShortcutsCases.awaitRoot(c, "k5mig", half[1]);
                done.add("keys " + half[0] + " commands " + half[1]);
            }

            // A file merged before the split (one "enabled", no shortcuts "enabled"): both switches take it, and a saved
            // split file keeps the two apart over a reload.
            migrate(c, kbFile, scFile, migrated, "old-commandkeybinds-on.json", "old-commandshortcuts-on.json");
            JsonObject one = JsonParser.parseString(Files.readString(kbFile, StandardCharsets.UTF_8)).getAsJsonObject();
            one.getAsJsonObject("shortcuts").remove("enabled");
            Files.writeString(kbFile, one.toString(), StandardCharsets.UTF_8);
            c.onClient(mc -> Mod.staticCall(KB, "load"));
            c.check(on(c, KB, "isEnabledRaw") && on(c, CFG, "isEnabledRaw"), "one-switch file: a switch did not carry over");
            c.onClient(mc -> {
                Mod.call(Mod.cfg(KB), "setEnabled", false);
                Mod.call(Mod.cfg(KB), "save");
                return Mod.staticCall(KB, "load");
            });
            c.check(!on(c, KB, "isEnabledRaw") && on(c, CFG, "isEnabledRaw"), "the two switches did not survive a reload apart");
            done.add("one-switch file and split file");

            // E: the legacy formats of both files (8 fixed binds; one toggle per shortcut).
            State e = migrate(c, kbFile, scFile, migrated, "old-commandkeybinds-legacy.json",
                    "old-commandshortcuts-legacy.json");
            c.check(e.master && e.binds.equals(List.of("80|/pets|on", "82|/warp dungeon_hub|on")), "E: binds " + e);
            c.check(e.groupsOff.equals(List.of("CATA_F3", "KUUDRA_FIERY")) && e.customs.isEmpty(), "E: " + e);
            done.add("E legacy: " + e);

            // F: only the shortcuts file (Chat Keybinds never touched).
            State f = migrate(c, kbFile, scFile, migrated, null, "old-commandshortcuts-on.json");
            c.check(!f.master && on(c, CFG, "isEnabledRaw") && f.binds.isEmpty() && f.groupsOff.equals(a.groupsOff) && f.customs.equals(a.customs),
                    "F: " + f);
            done.add("F shortcuts only: " + f);

            // G: neither file -> defaults, and nothing written.
            State g = migrate(c, kbFile, scFile, migrated, null, null);
            c.check(!g.master && g.binds.isEmpty() && g.groupsOff.isEmpty() && g.customs.isEmpty(), "G: " + g);
            c.check(!Files.exists(kbFile), "G: a fresh load wrote a file");
            done.add("G fresh: " + g);
            c.note(String.join("; ", done));
        } finally {
            Files.deleteIfExists(scFile);
            Files.deleteIfExists(migrated);
            if (kbBackup != null) {
                Files.writeString(kbFile, kbBackup, StandardCharsets.UTF_8);
            } else {
                Files.deleteIfExists(kbFile);
            }
            c.onClient(mc -> Mod.staticCall(KB, "load"));
            CmdShortcutsCases.reset(c);
        }
    }

    /** Clears both live files, writes the named fixtures (null for none) and reloads. */
    private static State migrate(UiCase c, Path kbFile, Path scFile, Path migrated, String kbFixture, String scFixture)
            throws Exception {
        Files.deleteIfExists(kbFile);
        Files.deleteIfExists(scFile);
        Files.deleteIfExists(migrated);
        if (kbFixture != null) {
            write(kbFile, kbFixture);
        }
        if (scFixture != null) {
            write(scFile, scFixture);
        }
        c.onClient(mc -> Mod.staticCall(KB, "load"));
        State s = state(c);
        if (scFixture != null) {
            c.check(!Files.exists(scFile) && Files.exists(migrated), scFixture + ": old file " + Files.exists(scFile)
                    + ", .migrated " + Files.exists(migrated));
        }
        if (kbFixture != null || scFixture != null) {
            String text = Files.readString(kbFile, StandardCharsets.UTF_8);
            c.check(text.contains("\"shortcuts\""), "merged file has no shortcuts section: " + text);
        }
        return s;
    }

    private static void write(Path file, String fixture) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(Deny.read("chat-keybinds-merge/" + fixture)), StandardCharsets.UTF_8);
    }

    /** The live config, flattened to strings: binds "key|text|on", groups that are off, customs "name|cmd|on|key". */
    record State(boolean master, List<String> binds, List<String> groupsOff, List<String> customs) {
    }

    @SuppressWarnings("unchecked")
    private static State state(UiCase c) {
        return c.onClient(mc -> {
            try {
                Object kb = Mod.cfg(KB);
                boolean master = (Boolean) Mod.call(kb, "isEnabledRaw");
                List<String> binds = new ArrayList<>();
                for (Object b : (List<Object>) Mod.call(kb, "binds")) {
                    binds.add(b.getClass().getField("key").getInt(b) + "|" + b.getClass().getField("text").get(b) + "|"
                            + (b.getClass().getField("enabled").getBoolean(b) ? "on" : "off"));
                }
                Object sc = Mod.cfg(CFG);
                List<String> off = new ArrayList<>();
                for (Object g : Mod.cls(GROUP).getEnumConstants()) {
                    if (!(Boolean) Mod.call(sc, "isGroupOn", g)) {
                        off.add(((Enum<?>) g).name());
                    }
                }
                List<String> customs = new ArrayList<>();
                for (Object r : (List<Object>) Mod.call(sc, "customs")) {
                    customs.add(Mod.call(r, "name") + "|" + Mod.call(r, "command") + "|"
                            + ((Boolean) Mod.call(r, "isEnabled") ? "on" : "off") + "|" + Mod.call(r, "key"));
                }
                return new State(master, binds, off, customs);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("reading the config: " + e, e);
            }
        });
    }
}
