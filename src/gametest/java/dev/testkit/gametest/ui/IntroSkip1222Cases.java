package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1222-ui-intro-skip*: skipping the first-launch tour turns on what was not answered (killer560, 2026-11-04), and the tour
 * says so before it happens (mod tour-skip-text-1222).
 * <ul>
 *   <li>skiptext: every promise is held against a real skip. Each question page of the auto-opened tour says a skip turns its
 *       setting on and where to turn it off (that card exists), and the skip does it; a replay says and does the opposite.
 *       At every stop the note above Skip Guide, and the Escape question, name exactly the settings the skip then turns
 *       on, no more and no less, with their menu categories. The two settings' tooltips say it too.</li>
 *   <li>skipfit: with every question open, at 854x480 and 1080p GUI 4 with Auto Scale off (427x240 and 480x270 units), and
 *       with it on, the bubble, the note, the nav row, the dots and the Escape question are inside the window, clear of
 *       each other and hold their text; in every theme the note reads (4.5:1 on its own box).</li>
 * </ul>
 */
final class IntroSkip1222Cases {

    private IntroSkip1222Cases() {
    }

    /** What a skip can turn on: the name the tour uses, its menu category, its config class. */
    private static final String[][] SWITCHES = {
            {"Auto Report Bans", "Home", "banreport.BanReportConfig"},
            {"Auto Crash Reports", "Home", "crashreport.CrashReportConfig"},
            {"Share Extra Data", "Misc", IntroSuite.SHARE_EXTRA},
            {"Auto Update", "Home", "autoupdate.AutoUpdateConfig"}};

    /** The question pages whose setting is off until a yes or a skip: scene, setting, its category and card. */
    private static final String[][] PAGES = {
            {"BAN_LOGS", "Auto Report Bans", "Home", "Ban Reports"},
            {"CRASH_REPORTS", "Auto Crash Reports", "Home", "Crash Reports"},
            {"SHARE_EXTRA", "Share Extra Data", "Misc", "Share Extra Data"}};

    /** Every setting off but Auto Update, which a fresh install has on. */
    private static void fresh(UiCase c, boolean autoUpdate) {
        IntroSuite.setAll(c, false);
        IntroSuite.setAutoUpdate(c, autoUpdate);
    }

    private static Set<String> on(UiCase c) {
        return c.onClient(mc -> {
            Set<String> out = new TreeSet<>();
            for (String[] s : SWITCHES) {
                if ((Boolean) Mod.call(Mod.cfg(s[2]), "isEnabled")) {
                    out.add(s[0]);
                }
            }
            return out;
        });
    }

    private static boolean hasNote(UiCase c) {
        return c.onClient(mc -> {
            try {
                Class.forName(Mod.ROOT + IntroSuite.INTRO).getMethod("skipNoteText");
                return true;
            } catch (ReflectiveOperationException e) {
                return false;
            }
        });
    }

    /** What the note (or the open Escape question) says a skip turns on, on one line; "" when it says nothing. */
    private static String note(UiCase c) {
        return c.onClient(mc -> String.valueOf(Mod.call(McCompat.screen(mc), "skipNoteText")).replaceAll("\\s+", " "));
    }

    static void skipText(UiCase c) {
        try {
            for (String[] p : PAGES) {
                String where = p[2] + " > " + p[3];
                fresh(c, true);
                IntroSuite.openAuto(c);
                IntroSuite.goTo(c, p[0]);
                IntroSuite.shot(c, "auto-" + p[0].toLowerCase(Locale.ROOT));
                String words = IntroSuite.flat(c);
                c.note(p[0] + " (opened by itself): " + words);
                IntroSuite.click(c, "Skip Guide");
                c.check(on(c).contains(p[1]), "skipping at " + p[0] + " did not turn " + p[1] + " on");
                if (words.contains("Nothing is sent unless you say yes")) {
                    c.problem(p[0] + " says \"Nothing is sent unless you say yes\", and skipping turned " + p[1] + " on");
                }
                if (!words.contains("Say no and nothing is sent. If you skip the tour without answering, it turns on.")) {
                    c.problem(p[0] + " does not say what a no and a skip do: " + words);
                }
                if (!words.contains("Turn it off anytime in " + where + ".")) {
                    c.problem(p[0] + " does not say it is turned off in " + where + ": " + words);
                }
                boolean real = c.onClient(mc -> MenuACases.leaves().stream().anyMatch(t -> MenuACases.name(t).equals(p[3])
                        && MenuACases.name(Mod.staticCall("gui.tab.MenuCategories", "category", t)).equals(p[2])));
                c.check(real, "the menu has no card " + where);

                fresh(c, true);
                IntroSuite.open(c);
                IntroSuite.goTo(c, p[0]);
                String replay = IntroSuite.flat(c);
                IntroSuite.click(c, "Skip Guide");
                c.check(!on(c).contains(p[1]), "a skipped replay turned " + p[1] + " on");
                if (replay.contains("it turns on") || !replay.contains("If you skip without answering, it stays as it is.")) {
                    c.problem(p[0] + " in a replay does not say a skip changes nothing: " + replay);
                }
            }
            for (String key : new String[]{"Ban Reports|Auto Report Bans", "Crash Reports|Auto Crash Reports"}) {
                String[] k = key.split("\\|");
                String tip = c.onClient(mc -> String.valueOf(Mod.staticCall("gui.SettingTooltips", "describeScoped", k[0],
                        "Home", k[1])));
                if (!tip.contains("skipping the first-launch tour without answering turns it on") || !tip.contains("staff")
                        || !tip.contains("Minecraft name")) {
                    c.problem("the " + k[1] + " tooltip leaves out the skip, the staff or the name it sends: " + tip);
                }
            }
            if (!hasNote(c)) {
                c.problem("nothing at Skip Guide says what a skip turns on");
                return;
            }
            int skips = 0;
            int named = 0;
            for (String stop : new String[]{"WELCOME", "THEME", "BAN_LOGS", "CRASH_REPORTS", "SHARE_EXTRA", "DISCORD_LINK",
                    "AUTO_UPDATE", "SHARE_WEBSITE", "COMMUNITY"}) {
                for (boolean escape : new boolean[]{false, true}) {
                    if (stop.equals("COMMUNITY") && !escape) {
                        continue; // the last scene has no Skip Guide
                    }
                    named += skipNames(c, stop, escape, true);
                    skips++;
                }
            }
            // An older config with Auto Update off: the skip turns that on as well, and says so.
            for (String stop : new String[]{"WELCOME", "AUTO_UPDATE"}) {
                named += skipNames(c, stop, false, false);
                named += skipNames(c, stop, true, false);
                skips += 2;
            }
            c.note(skips + " skips, " + named + " settings named and turned on");
            c.check(named >= 20, "only " + named + " settings were turned on by " + skips + " skips: nothing was tested");
            fresh(c, true);
            IntroSuite.open(c);
            c.check(note(c).isEmpty(), "a replay names something a skip turns on: " + note(c));
            IntroSuite.key(c, 256);
            c.check(note(c).isEmpty(), "a replay's Escape question names something a skip turns on: " + note(c));
            IntroSuite.click(c, "Skip Tour");
        } finally {
            fresh(c, true);
        }
    }

    /** Skips the auto-opened tour at {@code stop} and holds what was named against what turned on; returns how many. */
    private static int skipNames(UiCase c, String stop, boolean escape, boolean autoUpdate) {
        fresh(c, autoUpdate);
        IntroSuite.openAuto(c);
        IntroSuite.goTo(c, stop);
        if (escape) {
            IntroSuite.key(c, 256);
        }
        String button = escape ? "Skip Tour" : "Skip Guide";
        String at = stop + ", " + button + (autoUpdate ? "" : ", Auto Update off");
        String says = note(c);
        Set<String> before = on(c);
        IntroSuite.click(c, button);
        c.check(IntroSuite.intro(c) == null, at + ": the tour did not close");
        Set<String> turnedOn = on(c);
        turnedOn.removeAll(before);
        Set<String> names = new TreeSet<>();
        Set<String> places = new TreeSet<>();
        for (String[] s : SWITCHES) {
            if (says.contains(s[0])) {
                names.add(s[0]);
            }
            if (turnedOn.contains(s[0])) {
                places.add(s[1]);
            }
        }
        if (!names.equals(turnedOn)) {
            c.problem(at + ": named " + names + ", turned on " + turnedOn + " (\"" + says + "\")");
        }
        String want = turnedOn.isEmpty() ? "" : "Turn " + (turnedOn.size() == 1 ? "it" : "them") + " off anytime in "
                + String.join(" and ", places) + ".";
        if (!says.endsWith(want) || turnedOn.isEmpty() != says.isEmpty()
                || !says.isEmpty() && !says.startsWith(button + " turns on ")) {
            c.problem(at + ": says \"" + says + "\", expected it to end \"" + want + "\"");
        }
        c.note(at + ": \"" + says + "\"");
        return turnedOn.size();
    }

    // ---- fit --------------------------------------------------------------------------------------------------------

    private static void autoScale(UiCase c, boolean on) {
        c.onClient(mc -> Mod.call(Mod.cfg("hud.HudConfig"), "setAutoScale", on));
    }

    static void skipFit(UiCase c) throws Exception {
        int[] win0 = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(),
                mc.options.guiScale().get()});
        boolean scale0 = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg("hud.HudConfig"), "isAutoScale"));
        int[][] sizes = {{854, 480, 2, 0}, {1920, 1080, 4, 0}, {854, 480, 2, 1}, {1280, 720, 2, 1}, {1920, 1080, 2, 1}};
        try {
            // The smallest page of all first: on a jar without the note this is the picture to compare with.
            autoScale(c, false);
            FontsMainMenuSuite.setWindow(c, 854, 480, 2);
            fresh(c, true);
            IntroSuite.openAuto(c);
            IntroSuite.goTo(c, "CRASH_REPORTS");
            IntroSuite.shot(c, "smallest");
            c.check(hasNote(c), "nothing at Skip Guide says what a skip turns on");
            for (int[] z : sizes) {
                autoScale(c, z[3] == 1);
                FontsMainMenuSuite.setWindow(c, z[0], z[1], z[2]);
                fresh(c, false); // Auto Update off too: the longest note there is
                IntroSuite.openAuto(c);
                String at = z[0] + "x" + z[1] + " GUI " + z[2] + (z[3] == 1 ? " Auto Scale" : "");
                int count = c.onClient(mc -> (Integer) Mod.call(McCompat.screen(mc), "sceneCount"));
                for (int i = 0; i < count; i++) {
                    IntroSuite.settle(c);
                    String sc = IntroSuite.scene(c);
                    // Escape asks over the scene, then the scene comes back as it was.
                    IntroSuite.key(c, 256);
                    layout(c, at + " " + sc + " Escape");
                    if (i == 0) {
                        IntroSuite.shot(c, z[0] + "-gui" + z[2] + "-as" + z[3] + "-escape");
                    }
                    IntroSuite.key(c, 256);
                    IntroSuite.settle(c);
                    layout(c, at + " " + sc);
                    if (z[3] == 0 || i == 0 || i == 5) {
                        IntroSuite.shot(c, String.format(Locale.ROOT, "%d-gui%d-as%d-%02d-%s", z[0], z[2], z[3], i,
                                sc.toLowerCase(Locale.ROOT)));
                    }
                    IntroSuite.advance(c, i == count - 1);
                }
            }
            autoScale(c, false);
            FontsMainMenuSuite.setWindow(c, 854, 480, 2);
            for (String theme : c.onClient(mc -> {
                List<String> all = new ArrayList<>();
                for (Object t : (Object[]) Mod.staticCall("gui.MenuTheme", "presets")) {
                    all.add(((Enum<?>) t).name());
                }
                return all;
            })) {
                IntroSuite.setTheme(c, theme);
                fresh(c, true);
                IntroSuite.openAuto(c);
                IntroSuite.goTo(c, "BAN_LOGS");
                Path png = IntroSuite.shot(c, "theme-" + theme.toLowerCase(Locale.ROOT));
                int[] n = c.onClient(mc -> (int[]) Mod.call(McCompat.screen(mc), "skipNoteBox"));
                readable(c, theme + " note", png, n[0] + 8, n[1] + 3, n[0] + n[2] - 8, n[1] + n[3] - 3);
                IntroSuite.key(c, 256);
                png = IntroSuite.shot(c, "theme-" + theme.toLowerCase(Locale.ROOT) + "-escape");
                int[] b = c.onClient(mc -> (int[]) Mod.call(McCompat.screen(mc), "confirmBox"));
                readable(c, theme + " Escape question", png, b[0] + 10, b[1] + 22, b[0] + b[2] - 10, b[1] + b[3] - 44);
                IntroSuite.click(c, "Skip Tour");
            }
        } finally {
            IntroSuite.setTheme(c, "AMBER");
            fresh(c, true);
            autoScale(c, scale0);
            FontsMainMenuSuite.setWindow(c, win0[0], win0[1], win0[2]);
        }
    }

    /** Every box of the open tour is inside the window, holds its text and touches no other. */
    @SuppressWarnings("unchecked")
    private static void layout(UiCase c, String at) {
        String bad = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            List<String> out = new ArrayList<>();
            Map<String, AbstractWidget> btn = (Map<String, AbstractWidget>) Mod.call(s, "buttons");
            String says = (String) Mod.call(s, "skipNoteText");
            Map<String, float[]> boxes = new HashMap<>();
            float textRoom;
            if ((Boolean) Mod.call(s, "confirmingSkip")) {
                int[] b = (int[]) Mod.call(s, "confirmBox");
                int lines = says.isEmpty() ? 0 : says.split("\n").length;
                if (lines > 0 && 23 + lines * 11 - 2 > b[3] - 42) {
                    out.add("the note's " + lines + " lines run into the line under it");
                }
                boxes.put("question", new float[]{b[0], b[1], b[2], b[3]});
                for (var e : btn.entrySet()) {
                    AbstractWidget w = e.getValue();
                    if (w.getX() < b[0] + 6 || w.getX() + w.getWidth() > b[0] + b[2] - 6 || w.getY() < b[1] + b[3] - 32
                            || w.getY() + w.getHeight() > b[1] + b[3] - 4) {
                        out.add("'" + e.getKey() + "' is not in the question's button row");
                    }
                }
                textRoom = b[2] - 16;
            } else {
                boxes.put("bubble", (float[]) Mod.call(s, "bubbleRect"));
                int[] n = (int[]) Mod.call(s, "skipNoteBox");
                if ((n == null) != says.isEmpty()) {
                    out.add("the note's box and its words do not go together: " + says);
                }
                if (n != null) {
                    boxes.put("note", new float[]{n[0], n[1], n[2], n[3]});
                    if (says.split("\n").length * 11 - 2 > n[3] - 8) {
                        out.add("the note's words are taller than its box");
                    }
                }
                textRoom = n == null ? 0 : n[2] - 16;
                int[] mid = (int[]) Mod.call(s, String.valueOf(Mod.call(s, "currentScene")).equals("WELCOME") ? "timeBox"
                        : "dotsBox");
                boxes.put("dots", new float[]{mid[0], mid[1], mid[2], mid[3]});
                int[] g = (int[]) Mod.call(s, "guideBox");
                boxes.put("guide", new float[]{g[0] + 6, g[1] + 30, g[2] - 12, g[3] - 30});
                for (String nav : new String[]{"Skip Guide", "Previous", "Next", "Finish"}) {
                    AbstractWidget w = btn.get(nav);
                    if (w != null && w.getY() >= mid[1]) {
                        boxes.put(nav, new float[]{w.getX(), w.getY(), w.getWidth(), w.getHeight()});
                    }
                }
                for (String line : ((String) Mod.call(s, "bubbleText")).split("\n")) {
                    if (mc.font.width(line) > boxes.get("bubble")[2] - 26) {
                        out.add("the bubble's line is too wide: " + line);
                    }
                }
            }
            for (String line : says.split("\n")) {
                if (mc.font.width(line) > textRoom && !line.isEmpty()) {
                    out.add("the note's line is too wide: " + line);
                }
                if (line.matches("[.,!?].*")) {
                    out.add("a line of the note starts with punctuation: " + line);
                }
            }
            List<String> names = new ArrayList<>(boxes.keySet());
            for (int i = 0; i < names.size(); i++) {
                float[] a = boxes.get(names.get(i));
                if (!names.get(i).equals("guide") && (a[0] < 0 || a[1] < 0 || a[0] + a[2] > s.width || a[1] + a[3] > s.height)) {
                    out.add(String.format(Locale.ROOT, "%s %.0f,%.0f %.0fx%.0f is outside %dx%d", names.get(i), a[0], a[1],
                            a[2], a[3], s.width, s.height));
                }
                for (int j = i + 1; j < names.size(); j++) {
                    float[] b = boxes.get(names.get(j));
                    if (a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3]) {
                        out.add(names.get(i) + " and " + names.get(j) + " overlap");
                    }
                }
            }
            return out.isEmpty() ? null : String.join("; ", out);
        });
        if (bad != null) {
            c.problem(at + ": " + bad);
        }
    }

    /** The text in this part of the tour stands out: at least 3% of the pixels at 4.5:1 or more against the box's fill. */
    private static void readable(UiCase c, String what, Path png, float x0, float y0, float x1, float y1) throws Exception {
        BufferedImage img = javax.imageio.ImageIO.read(png.toFile());
        float[] a = IntroSuite.toShot(c, png, x0, y0);
        float[] b = IntroSuite.toShot(c, png, x1, y1);
        Map<Integer, Integer> seen = new HashMap<>();
        for (int y = Math.round(a[1]); y < Math.round(b[1]); y++) {
            for (int x = Math.round(a[0]); x < Math.round(b[0]); x++) {
                seen.merge(img.getRGB(x, y) & 0xFFFFFF, 1, Integer::sum);
            }
        }
        int fill = seen.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        int all = 0;
        int clear = 0;
        for (var e : seen.entrySet()) {
            all += e.getValue();
            double p = lum(e.getKey());
            double f = lum(fill);
            if ((Math.max(p, f) + 0.05) / (Math.min(p, f) + 0.05) >= 4.5) {
                clear += e.getValue();
            }
        }
        double share = 100.0 * clear / all;
        c.note(String.format(Locale.ROOT, "%s: fill #%06X, %.1f%% of %d pixels at 4.5:1 or more", what, fill, share, all));
        if (share < 3) {
            c.problem(String.format(Locale.ROOT, "%s cannot be read: %.1f%% of its pixels stand out from #%06X", what, share, fill));
        }
    }

    /** WCAG relative luminance. */
    private static double lum(int rgb) {
        double[] v = {(rgb >> 16 & 255) / 255.0, (rgb >> 8 & 255) / 255.0, (rgb & 255) / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }
}
