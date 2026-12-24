package dev.testkit.gametest.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * 1223-ui-search-no-freeze (menusearch-freeze-1223). The first letter typed into the menu search built every tab in that
 * one key press: 0.4 to 0.8 s frozen in killer560's sessions of 12-22, again after every menu open. Three times: a fresh
 * menu, Ctrl F, a word typed through the real key path with a drawn frame after each letter. The slowest key and frame is
 * held against reading every tab in one go (measured in the same round, so a loaded PC slows both), the list the frames
 * end up with has to be the one that full read gives, and the search must not start the Spotify helper.
 */
final class SearchFreeze1223Cases {

    private static final String SEARCH = "gui.MenuSearch";
    private static final String[] WORDS = {"auto", "terminal", "dungeon"};

    private SearchFreeze1223Cases() {
    }

    private static List<String> rows(List<?> hits) {
        List<String> out = new ArrayList<>();
        for (Object r : hits) {
            out.add(Mod.call(r, "label") + " @ " + MenuACases.tabId(r) + ((Boolean) Mod.call(r, "feature") ? " (feature)" : ""));
        }
        return out;
    }

    /** A field only the fixed jar has: its value, or {@code none}. */
    private static Object optional(Object on, String field, Object none) {
        try {
            return on instanceof String cls ? Mod.field(cls, field) : Mod.field(on, field);
        } catch (AssertionError e) {
            return none;
        }
    }

    /** One drawn frame of the open menu, in nanoseconds. */
    private static long frame(net.minecraft.client.Minecraft mc, Screen s) {
        long t0 = System.nanoTime();
        Frames.extract(mc, s, -1, -1);
        return System.nanoTime() - t0;
    }

    static void noFreeze(UiCase c) {
        double best = Double.MAX_VALUE;
        try {
            for (String word : WORDS) {
                double[] r = round(c, word);
                best = Math.min(best, r[0] / r[1]);
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
        }
        c.check(best < 0.5, String.format(Locale.ROOT, "the slowest key and frame of a search took %.0f%% of reading every "
                + "tab at once in the best of %d rounds (bound 50%%)", best * 100, WORDS.length));
    }

    /** The slowest key with its frame, and one read of every tab, in milliseconds. */
    private static double[] round(UiCase c, String word) {
        Screen s = c.onClient(mc -> {
            try {
                return MenuACases.open(mc);
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
        c.ticks(5);
        c.onClient(mc -> {
            Mod.call(s, "selectCategory", "Dungeons");
            for (int i = 0; i < 100; i++) {
                frame(mc, s); // the page's own cards are read
            }
            MenuACases.key(s, InputConstants.KEY_F, InputConstants.MOD_CONTROL);
            return null;
        });
        long spotify = ((Number) Mod.field("spotify.SpotifyControls", "lastUseMs")).longValue();
        List<String> times = new ArrayList<>();
        double worst = 0;
        for (char ch : word.toCharArray()) {
            double[] ms = c.onClient(mc -> {
                long t0 = System.nanoTime();
                MenuACases.type(s, String.valueOf(ch));
                double key = (System.nanoTime() - t0) / 1e6;
                double first = frame(mc, s) / 1e6;
                double later = 0;
                for (int i = 0; i < 8; i++) {
                    later = Math.max(later, frame(mc, s) / 1e6);
                }
                return new double[]{key, first, later};
            });
            times.add(String.format(Locale.ROOT, "'%s' key %.1f, frame %.1f, later frames %.1f", ch, ms[0], ms[1], ms[2]));
            worst = Math.max(worst, Math.max(ms[0] + ms[1], ms[2]));
        }
        // the hits as drawn, once the frames have read every tab
        double[] rest = c.onClient(mc -> {
            int n = 0;
            double slowest = 0;
            while ((Boolean) optional(s, "searchReading", false) && n < 5000) {
                slowest = Math.max(slowest, frame(mc, s) / 1e6);
                n++;
            }
            return new double[]{n, slowest};
        });
        worst = Math.max(worst, rest[1]);
        List<String> shown = c.onClient(mc -> rows((List<?>) Mod.field(s, "results")));
        double steps = ((Number) optional(SEARCH, "worstStepNanos", -1_000_000L)).longValue() / 1e6;
        double[] full = {0};
        List<String> all = c.onClient(mc -> {
            Predicate<Object> none = t -> false;
            Mod.staticCall(SEARCH, "invalidate");
            long t0 = System.nanoTime();
            List<?> hits = (List<?>) Mod.staticCall(SEARCH, "search", word, MenuACases.leaves(), none);
            full[0] = (System.nanoTime() - t0) / 1e6;
            return rows(hits);
        });
        c.note(String.format(Locale.ROOT, "'%s' (ms): %s; %.0f more frames until every tab was read, slowest %.1f; longest read in "
                + "one frame %.1f; every tab at once %.1f", word, String.join("; ", times), rest[0], rest[1], steps, full[0]));
        c.check(rest[0] < 5000, "the search never finished reading the tabs");
        c.check(shown.size() > 10, "'" + word + "' lists only " + shown);
        c.check(shown.equals(all), "'" + word + "': the drawn list differs from a full read: " + diff(shown, all));
        c.check(((Number) Mod.field("spotify.SpotifyControls", "lastUseMs")).longValue() == spotify,
                "searching the menu asked the Spotify helper for the volume");
        return new double[]{worst, full[0]};
    }

    private static String diff(List<String> a, List<String> b) {
        List<String> gone = new ArrayList<>(b);
        gone.removeAll(a);
        List<String> extra = new ArrayList<>(a);
        extra.removeAll(b);
        return a.size() + " drawn, " + b.size() + " in all, missing " + gone + ", extra " + extra;
    }
}
