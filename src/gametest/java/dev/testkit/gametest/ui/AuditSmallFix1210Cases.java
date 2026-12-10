package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** audit-smallfix-1210: Profit Tracker card, the removed Auto Pathing row, and profiles leaving the tested marks alone. */
final class AuditSmallFix1210Cases {

    private AuditSmallFix1210Cases() {
    }

    /** With Experimentation Table Profit off the card still has no "these settings do nothing" banner and dims no row. */
    static void profitCard(UiCase c) throws Exception {
        Object cfg = Mod.cfg("experiments.ExperimentsConfig");
        boolean was = (Boolean) Mod.call(cfg, "isProfitTrackerEnabled");
        try {
            c.onClient(mc -> {
                Mod.call(cfg, "setProfitTrackerEnabled", false);
                try {
                    Mod.call(MenuACases.open(mc), "openFeature", MenuACases.leaf("ProfitTrackerTab"));
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            c.ctx().waitTicks(3);
            String[] s = c.onClient(mc -> OffBannerCases.state(McCompat.screen(mc), null));
            c.note("Profit Tracker with the E-Table profit off: " + String.join(", ", s));
            c.check("0".equals(s[1]) && "0".equals(s[3]), "banners " + s[1] + ", dimmed rows " + s[3]);
            c.check("1".equals(s[5]), "the Experimentation Table Profit switch row should be in the card, switches " + s[5]);
        } finally {
            c.onClient(mc -> {
                Mod.call(cfg, "setProfitTrackerEnabled", was);
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    static void noPathingRow(UiCase c) throws Exception {
        List<String> rows = c.onClient(mc -> {
            Object tab = MenuACases.leaf("WitherDragonsTab");
            return ((List<AbstractWidget>) Mod.call(tab, "searchScanWidgets")).stream()
                    .map(w -> w.getMessage().getString().replaceAll("§.", "")).toList();
        });
        c.note("Wither Dragons rows: " + rows);
        c.check(!Mod.isCheat() || rows.stream().anyMatch(r -> r.startsWith("Auto Debuff")), "the Auto Debuff rows were not built");
        c.check(rows.stream().noneMatch(r -> r.startsWith("Auto Pathing")), "the Auto Pathing switch, which does nothing, is still there");
    }

    /** Applying a profile neither deletes the Mark tested / Mark bugged file nor puts an older copy back. */
    static void profileKeepsMarks(UiCase c) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            Path marks = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-tested-cheat.json"));
            Files.createDirectories(marks.getParent());
            Files.deleteIfExists(marks);
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "saveCurrentAsProfile", "k560-marks-none"));
            Files.writeString(marks, "{\"bugged\":[\"old\"]}");
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "saveCurrentAsProfile", "k560-marks-old"));
            Files.writeString(marks, "{\"bugged\":[\"new\"]}");
            for (String profile : new String[]{"k560-marks-old", "k560-marks-none"}) {
                c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "applyProfile", profile));
                c.ctx().waitTicks(5);
                String now = Files.exists(marks) ? Files.readString(marks) : "(deleted)";
                c.note("after applying " + profile + ": " + now);
                c.check(now.contains("new"), "applying " + profile + " changed the marks file to " + now);
            }
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
        }
    }
}
