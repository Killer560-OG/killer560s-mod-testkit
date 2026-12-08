package dev.testkit.gametest.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;

/**
 * Slot Binds are per Inventory Sorter layout (invsort-slotbinds-1206, killer560 12-06: "for invsort slot binds are per layout
 * not just in general"). 1206-ui-slotbinds-per-layout: an old file's global binds move into the first layout picked (backup
 * kept), each layout holds its own binds in its own file, a new layout has none, switching shows the other layout's binds,
 * they survive a reload, follow a rename and go with a delete, and saving over a layout keeps them.
 */
final class SlotBindsLayout1206Cases {

    private static final String SBC = "slotbinds.SlotBindsConfig";
    private static final String STORE = "invsort.InventoryLayoutStore";
    private static final String A = "SBA-1206";
    private static final String B = "SBB-1206";
    private static final String A2 = "SBA2-1206";

    private SlotBindsLayout1206Cases() {
    }

    private static void saveLayout(UiCase c, String name) {
        c.onClient(mc -> {
            try {
                Object l = Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class)
                        .newInstance(name, Map.of(0, "ASPECT_OF_THE_END"));
                Mod.call(Mod.staticCall(STORE, "getInstance"), "save", l);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return null;
        });
    }

    private static void deleteLayout(UiCase c, String name) {
        c.onClient(mc -> Mod.call(Mod.staticCall(STORE, "getInstance"), "delete", name));
    }

    private static Path layoutFile(UiCase c, String name) {
        return c.onClient(mc -> ((Path) Mod.staticCall(STORE, "directory")).resolve(name + ".json"));
    }

    /** The binds saved in a layout's own file, "low-high" sorted; "GONE" when the file does not exist. */
    private static TreeSet<String> fileBinds(UiCase c, String name) throws Exception {
        Path f = layoutFile(c, name);
        TreeSet<String> out = new TreeSet<>();
        if (!Files.exists(f)) {
            out.add("GONE");
            return out;
        }
        JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
        if (o.has("binds")) {
            for (var e : o.getAsJsonArray("binds")) {
                int x = e.getAsJsonArray().get(0).getAsInt();
                int y = e.getAsJsonArray().get(1).getAsInt();
                out.add(Math.min(x, y) + "-" + Math.max(x, y));
            }
        }
        return out;
    }

    static void perLayout(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Inventory Sorter, so no layouts to hold binds");
            return;
        }
        Path p = InvBatchCases.configPath(c, SBC);
        byte[] old = InvBatchCases.read(p);
        Path bak = p.resolveSibling(p.getFileName() + ".bak");
        try {
            InvBatchCases.survival(c);
            deleteLayout(c, A);
            deleteLayout(c, B);
            deleteLayout(c, A2);
            saveLayout(c, A);
            saveLayout(c, B);
            Files.deleteIfExists(bak);
            // A file from before this change: global binds, no active layout.
            Files.createDirectories(p.getParent());
            Files.writeString(p, "{\n  \"enabled\": true,\n  \"bindKey\": 66,\n  \"pairs\": [[9, 36], [12, 40]]\n}",
                    StandardCharsets.UTF_8);
            c.onClient(mc -> Mod.staticCall(SBC, "load"));
            c.check(SlotBindsMulti1128Cases.pairs(c).equals(SlotBindsMulti1128Cases.set("9-36", "12-40")),
                    "no layout active: the global binds read " + SlotBindsMulti1128Cases.pairs(c));

            c.onClient(mc -> {
                mc.player.connection.sendCommand("invsort binds");
                return null;
            });
            InvBatchCases.awaitScreen(c, "InventorySorterScreen");
            Screen s = InvBatchCases.screen(c);
            c.onClient(mc -> Mod.call(s, "select", A));
            TreeSet<String> afterPick = SlotBindsMulti1128Cases.pairs(c);
            c.note("picked " + A + ": binds " + afterPick + ", file " + fileBinds(c, A) + ", backup " + Files.exists(bak));
            c.check(afterPick.equals(SlotBindsMulti1128Cases.set("9-36", "12-40")), "the first layout did not take the old binds: " + afterPick);
            c.check(fileBinds(c, A).equals(afterPick), "the layout file holds " + fileBinds(c, A));
            c.check(Files.exists(bak), "no backup of the old file");
            c.check(SlotBindsMulti1128Cases.diskPairs(p).isEmpty(), "the global list still holds " + SlotBindsMulti1128Cases.diskPairs(p));

            // A bind made in A belongs to A only.
            c.onClient(mc -> {
                Mod.call(s, "bindClick", 10, 0);
                Mod.call(s, "bindClick", 0, 0);
                return null;
            });
            TreeSet<String> aBinds = SlotBindsMulti1128Cases.pairs(c);
            c.check(aBinds.equals(SlotBindsMulti1128Cases.set("9-36", "10-36", "12-40")), A + " binds after a click pair: " + aBinds);

            c.onClient(mc -> Mod.call(s, "select", B));
            TreeSet<String> bStart = SlotBindsMulti1128Cases.pairs(c);
            c.check(bStart.isEmpty(), "a layout with no binds shows " + bStart);
            c.onClient(mc -> {
                Mod.call(s, "bindClick", 11, 0);
                Mod.call(s, "bindClick", 3, 0);
                return null;
            });
            TreeSet<String> bBinds = SlotBindsMulti1128Cases.pairs(c);
            c.check(bBinds.equals(SlotBindsMulti1128Cases.set("11-39")), B + " binds " + bBinds);
            c.check(fileBinds(c, A).equals(aBinds) && fileBinds(c, B).equals(bBinds),
                    "files hold " + fileBinds(c, A) + " and " + fileBinds(c, B));
            c.onClient(mc -> Mod.call(s, "select", A));
            c.check(SlotBindsMulti1128Cases.pairs(c).equals(aBinds), "back on " + A + " the binds are " + SlotBindsMulti1128Cases.pairs(c));

            // Reload from disk.
            c.onClient(mc -> {
                Mod.staticCall(STORE, "load");
                Mod.staticCall(SBC, "load");
                return null;
            });
            c.check(SlotBindsMulti1128Cases.pairs(c).equals(aBinds), "after a reload " + A + " reads " + SlotBindsMulti1128Cases.pairs(c));

            // Saving over a layout keeps its binds.
            c.onClient(mc -> {
                Mod.call(s, "select", B);
                Mod.call(s, "saveTyped");
                return null;
            });
            String status = c.onClient(mc -> (String) Mod.call(s, "status"));
            c.note("save over " + B + ": '" + status + "', file " + fileBinds(c, B));
            if (status.startsWith("Saved")) {
                c.check(fileBinds(c, B).equals(bBinds), "saving over " + B + " left " + fileBinds(c, B));
            }

            // Rename: the binds go with the layout and it stays the active one.
            c.onClient(mc -> {
                Mod.call(s, "select", A);
                Mod.call(Mod.field(s, "nameBox"), "setValue", A2);
                Mod.call(s, "renameSelected");
                return null;
            });
            c.check(SlotBindsMulti1128Cases.pairs(c).equals(aBinds), "after the rename the binds read " + SlotBindsMulti1128Cases.pairs(c));
            c.check(fileBinds(c, A2).equals(aBinds) && fileBinds(c, A).contains("GONE"),
                    "files after the rename: " + fileBinds(c, A2) + " / " + fileBinds(c, A));

            // Delete: its binds go, the other layout keeps its own, no layout means the (empty) global list.
            c.onClient(mc -> Mod.call(s, "deleteSelected"));
            c.check(fileBinds(c, A2).contains("GONE"), "the deleted layout's file is still there");
            c.check(SlotBindsMulti1128Cases.pairs(c).isEmpty(), "after the delete the binds read " + SlotBindsMulti1128Cases.pairs(c));
            c.onClient(mc -> Mod.call(s, "select", B));
            c.check(SlotBindsMulti1128Cases.pairs(c).equals(bBinds), B + " lost its binds: " + SlotBindsMulti1128Cases.pairs(c));
        } finally {
            ItemUiCases.closeScreen(c);
            deleteLayout(c, A);
            deleteLayout(c, B);
            deleteLayout(c, A2);
            Files.deleteIfExists(bak);
            InvBatchCases.restoreConfig(c, SBC, p, old);
        }
    }
}
