package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.HeldFile;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import com.sun.nio.file.ExtendedOpenOption;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

/**
 * A changed setting is written without the game waiting for the disk. In killer560's December dungeons seven clicks on a switch froze
 * the game for 3.7 s together because the disk was busy with something else.
 * <ul>
 *   <li>1223-ui-settings-off-thread: saving every config of the mod makes no file call on the game's thread.</li>
 *   <li>1223-ui-settings-slow-disk: while the disk holds a settings file, real clicks on two switches of its tab return at once and
 *       the game goes on; the newest values are in the file when the disk answers. A click right before Load on another profile
 *       lands in the profile it was made in, not in the loaded one, however long the disk takes.</li>
 * </ul>
 * What a crash or a quit right after the click does is {@code logic/SettingsExit1223Cases}.
 */
final class SettingsWrite1223Cases {

    static final String[] CASES = {"1223-ui-settings-off-thread", "1223-ui-settings-slow-disk"};

    private static final String HEALTH = "bosshealth.BossHealthConfig";
    private static final String PM = "profiles.ProfileManager";
    /** How long the game waits for its own write; the runs set 10 s, so a case that reads a file right after a save finds it. */
    private static final String WAIT = "killer560.test.settingsWaitMs";

    private SettingsWrite1223Cases() {
    }

    static void offThread(UiCase c) throws Exception {
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Map<Path, byte[]> before = MasterSweepCases.snapshotTree(root);
        List<FileCalls.Call> calls;
        try {
            FileCalls files = FileCalls.start();
            try {
                c.onClient(mc -> {
                    for (Object name : (List<?>) Mod.staticCall("profiles.BlankProfile", "configClassNames")) {
                        Mod.call(Mod.cfg(name.toString().substring(Mod.ROOT.length())), "save");
                    }
                    return null;
                });
                Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
            } finally {
                calls = files.stop();
            }
        } finally {
            MasterSweepCases.restoreTree(root, before);
        }
        // a class loaded for the first time looks at its jar
        List<FileCalls.Call> game = calls.stream()
                .filter(f -> f.onRenderThread() && f.in("Config.save") && !f.in(".loadClass")).toList();
        long written = calls.stream().filter(f -> f.thread().equals("killer560smod-settings-writer") && f.in("Files.move")).count();
        c.note(written + " settings files written by the settings thread, " + game.size() + " file calls of a save on the game's thread, "
                + calls.size() + " file calls in all");
        c.check(game.isEmpty(), game.size() + " file calls of a settings save on the game's thread, the most frequent: "
                + String.join(" | ", FileCalls.byPlace(game).stream().limit(8).toList()));
        c.check(written >= 140, "only " + written + " settings files were written by the settings thread");
    }

    static void slowDisk(UiCase c) throws Exception {
        if (!HeldFile.works()) {
            c.skipCase("holds a file with a Windows lock");
        }
        String own = "tk-1223-own";
        String other = "tk-1223-other";
        Path marker = (Path) R.getStatic(R.cls(PM), "ACTIVE_MARKER");
        String activeBefore = MenuProfilesCases.marker();
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-bosshealth.json");
        Map<Path, byte[]> before = MasterSweepCases.snapshotTree(root);
        String wait = System.getProperty(WAIT);
        System.setProperty(WAIT, "50");
        Screen[] s = new Screen[1];
        try {
            c.onClient(mc -> {
                // other: Boss Health on, no Minions. own (active): off, with Minions. Percent off in both.
                set(true, false);
                Mod.staticCall(PM, "saveCurrentAsProfile", other);
                set(false, true);
                Mod.staticCall(PM, "saveCurrentAsProfile", own);
                Mod.staticCall(PM, "applyProfile", own);
                try {
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                Mod.call(s[0], "openFeature", MenuACases.leaf("BossHealthTab"));
                return null;
            });
            c.ticks(3);
            c.check(own.equals(MenuProfilesCases.marker()), "control: " + own + " is not the active profile");
            c.check(is(Files.readString(file), "enabled", false), "control: the file is not " + own + "'s");

            try (HeldFile held = HeldFile.hold(file, 5000)) {
                for (String label : new String[]{"Boss Health", "Show Percent"}) {
                    long start = System.nanoTime();
                    press(c, s[0], label);
                    long ms = (System.nanoTime() - start) / 1_000_000L;
                    c.check(held.held(), "the click on " + label + " kept the game standing until the disk answered, " + ms + " ms");
                    c.note("the click on " + label + " returned after " + ms + " ms with the disk holding the file");
                    c.ticks(1);
                }
                c.check(writing(), "control: nothing was writing the held file");
                c.ticks(10);
                c.check(held.held(), "the game did not go on while the disk held the file");
                c.check((Boolean) Mod.get(HEALTH, "isEnabledRaw") && (Boolean) Mod.get(HEALTH, "isShowPercent"),
                        "control: the clicks did not change the settings");
            }
            String text = "";
            for (int i = 0; i < 500 && !(is(text, "enabled", true) && is(text, "showPercent", true)); i++) {
                Thread.sleep(20);
                text = Files.readString(file);
            }
            c.check(is(text, "enabled", true) && is(text, "showPercent", true), "the newest values never reached the file: " + text);

            // Open elsewhere and shared with nobody that writes, as a scanner does, or the profile's own copy for a moment.
            try (FileChannel reader = FileChannel.open(file, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_WRITE,
                    ExtendedOpenOption.NOSHARE_DELETE)) {
                press(c, s[0], "Show Max Health");
                c.ticks(4);
                c.check(is(Files.readString(file), "showMax", true), "control: the file was replaced while it was open elsewhere");
            }
            for (int i = 0; i < 500 && !is(text, "showMax", false); i++) {
                Thread.sleep(20);
                text = Files.readString(file);
            }
            c.check(is(text, "showMax", false), "a change made while the file was open elsewhere never reached it: " + text);

            // Longer than the 5 s an auto-save waits for a write.
            try (HeldFile held = HeldFile.hold(file, 6500)) {
                press(c, s[0], "Boss Health");
                c.onClient(mc -> {
                    MenuProfilesCases.showProfiles(s[0]);
                    return null;
                });
                c.ticks(2);
                String why = c.onClient(mc -> MenuProfilesCases.clickLoad(s[0], other));
                c.check(why == null, why);
                c.check(held.held(), "the click on Load kept the game standing until the disk answered");
                int ticks = 0;
                while (held.held()) {
                    c.ticks(1);
                    ticks++;
                }
                c.note(ticks + " ticks while the disk held the file and the switch waited");
            }
            MenuProfilesCases.waitPage(c);
            MenuProfilesCases.waitLoaded(c, s[0], other);
            Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
            String kept = Files.readString(MenuProfilesCases.dir(own).resolve(file.getFileName()));
            c.check(is(kept, "enabled", false) && is(kept, "showPercent", true) && is(kept, "showMax", false),
                    "the click right before Load is not in the profile it was made in: " + kept);
            text = Files.readString(file);
            c.check(is(text, "enabled", true) && is(text, "showMinions", false) && is(text, "showPercent", false),
                    "the loaded profile's file is not its own: " + text);
            c.check((Boolean) Mod.get(HEALTH, "isEnabledRaw") && !(Boolean) Mod.get(HEALTH, "isShowMinions"),
                    "the values in memory are not the loaded profile's");
        } finally {
            if (wait == null) {
                System.clearProperty(WAIT);
            } else {
                System.setProperty(WAIT, wait);
            }
            Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall(PM, "deleteProfile", own);
                Mod.staticCall(PM, "deleteProfile", other);
                return null;
            });
            if (activeBefore == null) {
                Files.deleteIfExists(marker);
            }
            MasterSweepCases.restoreTree(root, before);
            c.onClient(mc -> {
                Mod.staticCall(PM, "reloadAllConfigs");
                if (Quiet.enabled()) {
                    Quiet.apply();
                }
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return null;
            });
        }
    }

    private static void set(boolean on, boolean minions) {
        Object health = Mod.cfg(HEALTH);
        Mod.call(health, "setEnabled", on);
        Mod.call(health, "setShowMinions", minions);
        Mod.call(health, "setShowPercent", false);
        Mod.call(health, "save");
    }

    private static boolean is(String json, String key, boolean value) {
        return json.contains("\"" + key + "\": " + value);
    }

    /** A real click on the switch whose label starts with {@code label}, on the open tab: a row, or the card's own in the drawer's title. */
    private static void press(UiCase c, Screen s, String label) {
        String why = c.onClient(mc -> {
            for (AbstractWidget w : MenuACases.paneRows(s)) {
                if (ModScreenDriver.label(w).startsWith(label + ":")) {
                    MenuProfilesCases.click(s, w);
                    return null;
                }
            }
            Object master = Mod.field(s, "drawerMaster");
            if (master != null && ((List<?>) Mod.call(master, "parts")).stream().anyMatch(p -> ModScreenDriver.label((AbstractWidget) p).startsWith(label + ":"))) {
                int[] at = (int[]) Mod.call(s, "drawerSwitchBounds");
                MenuACases.press(s, at[0] + at[2] / 2.0, at[1] + at[3] / 2.0);
                return null;
            }
            return "no switch " + label + " on the page";
        });
        c.check(why == null, why);
    }

    /** Whether a thread is in the middle of replacing a file. */
    private static boolean writing() throws InterruptedException {
        for (int i = 0; i < 300; i++) {
            for (StackTraceElement[] stack : Thread.getAllStackTraces().values()) {
                for (StackTraceElement e : stack) {
                    if (e.getClassName().endsWith(".SharedFile")
                            && (e.getMethodName().equals("writeAtomically") || e.getMethodName().equals("replace"))) {
                        return true;
                    }
                }
            }
            Thread.sleep(10);
        }
        return false;
    }
}
