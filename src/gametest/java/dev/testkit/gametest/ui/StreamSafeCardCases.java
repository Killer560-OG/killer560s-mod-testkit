package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 1214-ui-streamsafe-onlycertain (mod streamsafe-onlycertain-1214): All Features, Only Certain Features, group ticks. */
final class StreamSafeCardCases {

    private static final String TAB = "gui.tab.StreamSafeTab";
    private static final String MODE = "streamer.StreamerMode";
    private static final String ALL = "All Features";
    private static final String ONLY = "Only Certain Features";
    private static final List<String> GROUPS = List.of("HUD Elements", "Blocks and Waypoints", "Mobs");

    private StreamSafeCardCases() {
    }

    static void card(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            return;
        }
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            Path cfg = c.onClient(mc -> (Path) Mod.staticField(MODE, "CONFIG_PATH"));
            load(c, cfg, "{}");
            untickAll(c);
            Map<String, Boolean> rows = rows(c);
            c.check(rows.keySet().equals(java.util.Set.of(ALL, ONLY)), "Only Certain off shows " + rows.keySet());
            shot(c, "off");

            press(c, ONLY);
            rows = rows(c);
            c.check(rows.get(ONLY), "Only Certain did not turn on");
            c.check(rows.keySet().containsAll(GROUPS) && rows.size() > 20, "Only Certain on shows " + rows.keySet());
            c.check(!rows.containsValue(Boolean.TRUE) || rows.values().stream().filter(v -> v).count() == 1,
                    "something is ticked at first: " + rows);
            int features = rows.size() - 5;

            // A config load makes a new instance; the card's rows must follow it.
            c.onClient(mc -> {
                Mod.staticCall("livemap.LiveMapConfig", "load");
                Mod.call(Mod.cfg("livemap.LiveMapConfig"), "setFunnyMap", true);
                Mod.staticCall("mobesp.MobEspConfig", "load");
                return null;
            });
            press(c, "HUD Elements");
            rows = rows(c);
            long ticked = rows.entrySet().stream().filter(e -> e.getValue() && !GROUPS.contains(e.getKey())
                    && !e.getKey().equals(ONLY)).count();
            c.check(rows.get("HUD Elements") && rows.get("Funny Map") && rows.get("AP3 HUD") && rows.get("Blink HUD")
                    && rows.get("Auto Routes HUD") && Boolean.TRUE.equals(rows.get("Auto Clear Status HUD"))
                    && Boolean.TRUE.equals(rows.get("Map Cycler HUD")) && ticked == 6, "HUD Elements ticked " + ticked + " rows: " + rows);
            // streamsafe-more-1215: the two block swaps have rows too, in Blocks and Waypoints.
            c.check(rows.containsKey("Clear Wither Doors") && rows.containsKey("I Hate Diorite") && !rows.get("I Hate Diorite"),
                    "no Clear Wither Doors / I Hate Diorite rows: " + rows.keySet());
            press(c, "Blocks and Waypoints");
            c.check(rows(c).get("Clear Wither Doors") && rows(c).get("I Hate Diorite") && rows(c).get("AP3"),
                    "Blocks and Waypoints did not tick the block swaps: " + rows(c));
            press(c, "Blocks and Waypoints");
            c.check(!rows(c).get("Clear Wither Doors") && !rows(c).get("AP3"), "unticking Blocks and Waypoints left ticks");
            c.check(!rows.get("Mobs") && !rows.get("Mob ESP") && !rows.get("AP3"), "HUD Elements ticked others: " + rows);
            press(c, "Mobs");
            c.check(rows(c).get("Mob ESP") && rows(c).get("Teammates"), "Mobs did not tick its features");
            shot(c, "on");
            press(c, "AP3 HUD");
            rows = rows(c);
            c.check(!rows.get("AP3 HUD") && !rows.get("HUD Elements") && rows.get("Funny Map") && rows.get("Mobs"),
                    "one unticked feature: " + rows);
            press(c, "AP3 HUD");
            c.check(rows(c).get("HUD Elements"), "the group does not read ON with all its features ticked");
            press(c, "Mobs");
            c.check(!rows(c).get("Mob ESP") && !rows(c).get("Teammates"), "unticking Mobs left features ticked");
            c.check(drawsMap(c), "a ticked Funny Map is not Stream Safe under Only Certain");

            // All Features and Only Certain turn each other off, and the ticks are kept.
            press(c, ALL);
            rows = rows(c);
            c.check(rows.get(ALL) && !rows.get(ONLY) && rows.size() == 2, "All Features on: " + rows);
            // All Features only overrides Only Certain, which comes back when All goes off.
            press(c, ALL);
            rows = rows(c);
            c.check(!rows.get(ALL) && rows.get(ONLY) && rows.get("Funny Map") && rows.get("HUD Elements"),
                    "All Features off: " + rows);
            c.check(drawsMap(c), "Only Certain is back on but a ticked Funny Map is not Stream Safe");
            press(c, ONLY);
            c.check(!drawsMap(c), "a tick acts with both switches off");
            press(c, ONLY);
            rows = rows(c);
            c.check(!rows.get(ALL) && rows.get("Funny Map") && rows.get("HUD Elements"), "the ticks were lost: " + rows);

            // Survives a restart (reread from disk).
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
            rows = rows(c);
            c.check(rows.get(ONLY) && rows.get("Funny Map"), "not kept across a reread: " + rows);

            // An older file: a group switch becomes ticked features.
            untickAll(c);
            load(c, cfg, "{\"streamSafeHud\":true}");
            rows = rows(c);
            c.check(rows.get(ONLY) && !rows.get(ALL) && rows.get("HUD Elements") && rows.get("AP3 HUD") && !rows.get("AP3"),
                    "old HUD Elements switch migrated to " + rows);
            untickAll(c);
            load(c, cfg, "{\"streamSafe\":true,\"streamSafeFeatures\":[\"AP3\"]}");
            rows = rows(c);
            c.check(rows.get(ALL) && !rows.get(ONLY), "old All Features file: " + rows);
            press(c, ALL);
            c.check(!rows(c).get(ONLY), "turning All Features off turned Only Certain on");
            c.note(features + " feature rows");
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    private static void load(UiCase c, Path cfg, String json) throws IOException {
        Files.createDirectories(cfg.getParent());
        Files.writeString(cfg, json, StandardCharsets.UTF_8);
        c.onClient(mc -> Mod.staticCall(MODE, "reload"));
    }

    private static void untickAll(UiCase c) {
        c.onClient(mc -> {
            for (Object f : (List<?>) Mod.staticCall("util.StreamSafeOverlay", "features")) {
                @SuppressWarnings("unchecked")
                java.util.function.Consumer<Boolean> set = (java.util.function.Consumer<Boolean>) Mod.call(f, "setAndSave");
                set.accept(false);
            }
            return null;
        });
    }

    private static boolean drawsMap(UiCase c) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.cfg("livemap.LiveMapConfig"), "isStreamSafe"));
    }

    private static List<Object> switches(Object tab) {
        List<Object> out = new ArrayList<>();
        for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 200, (Runnable) () -> { })) {
            if (w.getClass().getSimpleName().equals("SettingsButtonWidget")) {
                out.add(w);
            }
        }
        return out;
    }

    private static String label(Object w) {
        return (String) Mod.call(Mod.call(w, "parts"), "label");
    }

    private static Object tab() {
        try {
            return Mod.cls(TAB).getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Map<String, Boolean> rows(UiCase c) {
        return c.onClient(mc -> {
            Map<String, Boolean> out = new LinkedHashMap<>();
            for (Object w : switches(tab())) {
                out.put(label(w), (Boolean) Mod.call(w, "isOn"));
            }
            return out;
        });
    }

    private static void press(UiCase c, String row) {
        c.onClient(mc -> {
            Object w = switches(tab()).stream().filter(s -> label(s).equals(row)).findFirst()
                    .orElseThrow(() -> new AssertionError("no row " + row));
            Mod.call(w, "press");
            return null;
        });
    }

    private static void shot(UiCase c, String name) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, (net.minecraft.client.gui.screens.Screen) Mod.staticCall("gui.ModScreen", "atTab", null,
                    "Stream Safe"));
            return null;
        });
        c.ticks(5);
        c.note("card with Only Certain " + name + ": " + c.ctx().takeScreenshot("1214-streamsafe-card-" + name));
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
    }
}
