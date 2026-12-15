package dev.testkit.gametest.hx;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;

import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Spotify Controls, the lyric clock re-sync, My Lyrics In F5, Smooth Lyric Scroll and Share My Song for supporters only
 * (mod branch spotify-controls-1026, killer560 2026-10-26). Nothing here reaches the real Spotify on the machine: every
 * command goes to {@code SpotifyControls.testSink}, and the lyric state is a made-up {@code LyricsEngine} or snapshot.
 * <ul>
 *   <li>2840 drift: a LyricsEngine fed a simulated Spotify through {@code pollAt} - started 700 ms before the title was
 *       seen, its audio clock 0.2 % slow then 0.2 % fast, readings refreshed every 4.5 s and read every 500 ms, a seek back
 *       in Spotify, a pause and a resume, and a Skip Ahead from the mod ({@code nudge}). The HUD's clock stays within
 *       100 ms of Spotify's true position everywhere outside the detection window after each event.</li>
 *   <li>2841 controls: every button in the tab and every key sends the right command; a key does nothing with chat
 *       open; key capture binds and Esc unbinds; a control that cannot work is grayed out with its reason as hover.</li>
 *   <li>2842 volume: the volume, the step settings and the keys are saved, loaded back, and survive a profile reload.</li>
 *   <li>2843 F5: with My Lyrics In F5 on, your own render state carries the lyric being sung, it is submitted in third
 *       person (and your name is shown under it with My Name in F5 off), not in first person, and not with it off; the
 *       screenshot shows new text above the player.</li>
 *   <li>2844 scroll: when the line changes in the Spotify HUD the drawn offset eases from a row down to 0 over several
 *       frames (strictly decreasing, within 400 ms); with Smooth Lyric Scroll off it never moves.</li>
 *   <li>2846 F5 word (spotify-f5word-1026): with the clock frozen at six moments through a line, the word the F5 lyric
 *       line lights is the word the Spotify HUD lights at that moment, in the HUD's accent color and underlined; with
 *       Highlight Word In F5 off, or paused, none is lit; with the time held the line is not rebuilt each frame.</li>
 *   <li>2847 version: {@code LyricsEngine.chooseFrom} on made-up lrclib listings - his log's "High Forever - Marlon
 *       Hoffstadt Remix" against lrclib's real "High Forever (Marlon Hoffstadt Remix)" listings (229-230 s), one song in
 *       four lengths and versions, remaster and feat. suffixes, a sped-up listing ahead of the plain one, and no listing
 *       of Spotify's length (closest used, note kept); and (spotreal-1106) among same-length listings the one whose line
 *       times agree with the others wins over a hand sync of the exact length.</li>
 *   <li>2848 HUD in chat: with chat open, a click on each control under the Spotify HUD calls that control, the chat
 *       input is unchanged, and a click on the panel is consumed; with chat closed no row is shown.</li>
 *   <li>2849 word sweep (spotify-wordfix-1027): a LyricsEngine fed a simulated Spotify through {@code pollAt} (200 ppm
 *       clock drift, readings refreshed every 4.5 s and read every 500 ms, a seek back in Spotify, a pause, a resume and
 *       a Skip Ahead from the mod) over two lyric sets - the real line-only lrclib lyrics of "High Forever (Marlon
 *       Hoffstadt Remix)" and word-timed (enhanced LRC) lines. At every 20 ms frame the lit word (SpotifyHud.sungWord on
 *       the engine's clock) is the word whose span holds Spotify's true position, within 50 ms, outside the detection
 *       window after an event Spotify makes itself. With +-120 ms noise on every reading the lit word never steps back
 *       inside a line. In game, the HUD and the F5 line light that same word at sampled frames.</li>
 *   <li>2850 Kugou words (spotify-words-1027): KRC made here (no real lyrics stored), compressed, XORed and base64'd as
 *       Kugou sends it, decodes to the same text; credits are dropped and joined syllables make one word; the search pick
 *       takes the same song within 2 s over a sped-up, another artist's and a 3 s-off listing. Through the engine (a fake
 *       Kugou answering the two requests), the track gets word-timed lines, and the HUD and F5 light the word whose start
 *       has passed at each sampled moment; with Kugou down, or Word-Timed Lyrics off, it stays on line times, quietly.</li>
 *   <li>2845 share: with Share My Song forced on in the config, a non-supporter hands nothing to the relay and has no own
 *       tag, and the row is grayed out ("Supporters only") when off; in the supporter list the play packet goes out.</li>
 * </ul>
 */
final class HxSpotifyControlsCases {

    private static final String E = "spotify.LyricsEngine";
    private static final String CTL = "spotify.SpotifyControls";
    private static final String CC = "spotify.SpotifyControlsConfig";
    private static final String SLF = "spotify.SpotifyLyricsFeature";
    private static final String HUD = "spotify.SpotifyHud";
    private static final String HC = "spotify.SpotifyHudConfig";
    private static final String TAGC = "spotify.SongShareConfig";
    private static final String SH = "spotify.SongShare";
    private static final String STD = "spotify.SongTagDraw";
    private static final String SF = "supporters.SupportersFeature";
    private static final String SC = "supporters.SupportersConfig";
    private static final String MUC = "modusers.ModUserConfig";

    private HxSpotifyControlsCases() {
    }

    static void register(Session s) {
        s.test("2840-hx-spotify-drift", HxSpotifyControlsCases::drift);
        s.test("2841-hx-spotify-controls", HxSpotifyControlsCases::controls);
        s.test("2842-hx-spotify-volume", HxSpotifyControlsCases::volume);
        s.test("2843-hx-spotify-f5", HxSpotifyControlsCases::f5);
        s.test("2844-hx-spotify-scroll", HxSpotifyControlsCases::scroll);
        s.test("2845-hx-spotify-share-supporter", HxSpotifyControlsCases::share);
        s.test("2846-hx-spotify-f5-word", HxSpotifyControlsCases::f5Word);
        s.test("2847-hx-spotify-version", HxSpotifyControlsCases::version);
        s.test("2848-hx-spotify-hud-chat-controls", HxSpotifyControlsCases::hudChat);
        s.test("2849-hx-spotify-word-sweep", HxSpotifyControlsCases::wordSweep);
        s.test("2850-hx-spotify-kugou-words", HxSpotifyControlsCases::kugouWords);
        s.test("2851-hx-spotify-f5-lyrics-default", HxSpotifyControlsCases::f5LyricsDefault);
        s.test("2852-hx-spotify-f5-hypixel", HxSpotifyControlsCases::f5Hypixel);
        s.test("2853-hx-spotify-event-timing", HxSpotifyControlsCases::eventTiming);
        s.test("2854-hx-spotify-starred-words-1214", HxSpotifyControlsCases::starredWords);
        if ("1".equals(System.getenv("TESTKIT_REAL_SPOTIFY"))) {
            s.test("2871-hx-spotify-real-clock-1106", HxSpotifyControlsCases::realClock);
        } else {
            s.shelved("2871-hx-spotify-real-clock-1106", "needs the Spotify desktop app open with a song (it is played, paused,"
                    + " seeked and skipped): set TESTKIT_REAL_SPOTIFY=1", HxSpotifyControlsCases::realClock);
        }
    }

    // ---- 2871: the lyric clock against the REAL Spotify app (spotreal-1106) -----------------------------------------

    /**
     * killer560, 2026-11-06: "the timing is still off ... you can play the spotify to test this stuff". tools/spotify-real/
     * truth.ps1 plays, pauses, seeks (forward and back) and skips the real Spotify app and records every reading Windows
     * gives; Spotify's position at a wall time is the latest reading before it run forward (within ~70 ms of the sound,
     * measured on the loopback). At every client tick the HUD's clock ({@code snapshot().elapsedSeconds(now)}) must be
     * within 100 ms of that, except in the 600 ms after each action (the reading still on its way; 1 s after a skip, whose
     * sound starts ~130 ms after its first reading) and until the new track's title is known; each settle time is reported.
     */
    private static void realClock(Session c) throws Exception {
        Path script = null;
        for (Path d = Path.of(System.getProperty("user.dir")).toAbsolutePath(); d != null && script == null; d = d.getParent()) {
            Path f = d.resolve("tools/spotify-real/truth.ps1");
            if (Files.exists(f)) script = f;
        }
        c.check(script != null, "tools/spotify-real/truth.ps1 not found above " + System.getProperty("user.dir"));
        Path out = Files.createTempFile("spotify-truth", ".tsv");
        List<long[]> frames = new java.util.ArrayList<>();   // wall, HUD ms (-1 = no track)
        List<String> titles = new java.util.ArrayList<>();
        try (Settings s = new Settings(c).with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true)) {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                Mod.setField(SLF, "testNowMs", 0L);
                return null;
            });
            Process p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.toString(),
                    "-Out", out.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            long deadline = System.currentTimeMillis() + 120_000;
            while (p.isAlive() && System.currentTimeMillis() < deadline) {
                c.ctx().waitTicks(1);
                Object[] f = c.onClient(mc -> {
                    Object snap = Mod.staticCall(SLF, "snapshot");
                    long now = System.currentTimeMillis();
                    boolean has = (Boolean) Mod.call(snap, "hasTrack");
                    return new Object[]{now, has ? Math.round((Double) Mod.call(snap, "elapsedSeconds", now) * 1000) : -1L,
                            has ? (String) Mod.call(snap, "title") : ""};
                });
                frames.add(new long[]{(Long) f[0], (Long) f[1]});
                titles.add((String) f[2]);
            }
            c.check(!p.isAlive(), "truth.ps1 did not finish in 120 s");
        }
        List<String> rows = Files.readAllLines(out);
        c.check(!rows.isEmpty() && !rows.get(0).startsWith("E"), "truth.ps1: " + (rows.isEmpty() ? "no output" : rows.get(0)));
        List<long[]> readings = new java.util.ArrayList<>();   // updated, status, pos
        List<String> readingTitle = new java.util.ArrayList<>();
        List<long[]> actions = new java.util.ArrayList<>();
        List<String> actionName = new java.util.ArrayList<>();
        for (String r : rows) {
            String[] f = r.split("\t", -1);
            if (f[0].equals("A")) {
                actions.add(new long[]{Long.parseLong(f[1])});
                actionName.add(f[2]);
            } else if (f[0].equals("R") && (readings.isEmpty() || readings.get(readings.size() - 1)[0] != Long.parseLong(f[4])
                    || !readingTitle.get(readingTitle.size() - 1).equals(f[5]))) {
                readings.add(new long[]{Long.parseLong(f[4]), Long.parseLong(f[2]), Long.parseLong(f[3])});
                readingTitle.add(f[5]);
            }
        }
        readings.sort(java.util.Comparator.comparingLong(x -> x[0]));
        int judged = 0;
        int bad = 0;
        long worst = 0;
        StringBuilder worstAt = new StringBuilder();
        StringBuilder badList = new StringBuilder();
        long[] settle = new long[actions.size()];
        java.util.Arrays.fill(settle, -1);
        for (int i = 0; i < frames.size(); i++) {
            long w = frames.get(i)[0];
            long[] r = null;
            String rt = "";
            for (int k = 0; k < readings.size() && readings.get(k)[0] <= w; k++) {
                r = readings.get(k);
                rt = readingTitle.get(k);
            }
            int last = -1;
            for (int a = 0; a < actions.size(); a++) {
                if (actions.get(a)[0] <= w) last = a;
            }
            if (r == null || last < 1 || frames.get(i)[1] < 0) continue;
            long truth = r[2] + (r[1] == 4 ? w - r[0] : 0);
            long err = frames.get(i)[1] - truth;
            boolean titleKnown = !rt.isEmpty() && rt.equals(titles.get(i));
            if (Math.abs(err) <= 100 && titleKnown && settle[last] < 0) settle[last] = w - actions.get(last)[0];
            // after a skip Spotify sends a second reading when the new track's sound starts (~130 ms after its first)
            if (w - actions.get(last)[0] < (actionName.get(last).equals("next") ? 1000 : 600) || !titleKnown) continue;
            judged++;
            if (Math.abs(err) > 100 && bad++ < 60) {
                badList.append(' ').append(actionName.get(last)).append('+').append(w - actions.get(last)[0]).append(':').append(err);
            }
            if (Math.abs(err) > Math.abs(worst)) {
                worst = err;
                worstAt.setLength(0);
                worstAt.append(w - actions.get(last)[0]).append(" ms after ").append(actionName.get(last));
            }
        }
        StringBuilder settles = new StringBuilder();
        for (int a = 1; a < actions.size(); a++) {
            settles.append(a == 1 ? "" : ", ").append(actionName.get(a)).append(' ').append(settle[a]).append(" ms");
        }
        c.note(frames.size() + " frames, " + readings.size() + " readings; judged " + judged + ", over 100 ms off: " + bad
                + "; worst " + worst + " ms (" + worstAt + "); settled within 100 ms after: " + settles);
        c.note("over 100 ms (action+ms:error):" + badList);
        c.check(judged > 200, "too few frames judged (" + judged + "): did Spotify play?");
        c.check(bad == 0, bad + " of " + judged + " frames were over 100 ms off Spotify's position; worst " + worst + " ms (" + worstAt + ")");
        Files.deleteIfExists(out);
    }

    // ---- 2853: pause, resume and seek reach the lit line within one frame of Spotify's reading ----------------

    /**
     * lyrictime-1106 (killer560 2026-11-06: "the spotify lyrics are off again"). His log showed every pause and resume
     * corrected 0.35-0.83 s late. Here the window title and Spotify's media reading each show an event with their own lag,
     * in both orders (title first, reading first), and the engine polls on its 250 ms beat plus at once on a changed
     * reading (the mod's {@code pollSoon}). From one 16 ms frame after the reading of an event reaches the engine, the
     * HUD's clock must be within 20 ms of Spotify's true position and the lit line must be the true line, until the next
     * event; a playing reading Spotify took BEFORE a pause the title already shows must not restart the clock.
     */
    private static void eventTiming(Session c) throws Exception {
        c.check(c.onClient(mc -> Mod.has(E) && Mod.has(CTL)), "this jar has no Spotify Controls (mod before spotify-controls-1026)");
        String result = c.onClient(mc -> {
            try {
                Object eng = Mod.cls(E).getDeclaredConstructor().newInstance();
                Mod.call(eng, "setFetchLyrics", false);
                Object track = Mod.staticCall("spotify.NowPlaying", "track", "Artist", "Song");
                Object paused = Mod.staticCall("spotify.NowPlaying", "paused");
                List<Object> lines = new ArrayList<>();
                for (int i = 0; i < 100; i++) {
                    lines.add(line(i * 2.0, "line number " + i));
                }
                long t0 = 1_000_000_000_000L;
                // {time, kind (0 play, 1 pause, 2 seek), title lag, reading lag, seek target}
                long[][] events = {
                        {0, 0, 0, 300, 0},
                        {10_000, 1, 100, 1200, 0},      // pause, the title first: the reading still says playing
                        {14_000, 0, 150, 1600, 0},      // resume, the title first, the reading 1.6 s behind
                        {24_000, 1, 800, 100, 0},       // pause, the reading first
                        {28_000, 0, 900, 100, 0},       // resume, the reading first
                        {38_000, 2, 0, 120, 5_000},     // seek back in Spotify
                        {46_000, 2, 0, 400, 40_000}};   // seek ahead
                Spot spot = new Spot();
                List<long[]> readings = new ArrayList<>();   // {wall taken, delivered at, status, position}
                int next = 0;
                long nextRefresh = Long.MAX_VALUE;
                boolean titlePlaying = false;
                long titleFlipAt = Long.MAX_VALUE;
                boolean titleWill = false;
                Object timeline = null;
                long delivered = -1;
                long checkFrom = Long.MAX_VALUE;
                long holdFrom = Long.MAX_VALUE;
                long holdTo = 0;
                double heldAt = Double.NaN;
                double maxErr = 0;
                long maxAt = 0;
                int samples = 0;
                int lineChanges = 0;
                int lastTrueLine = -2;
                String bad = "";
                for (long t = 0; t <= 56_000; t += 16) {
                    long w = t0 + t;
                    while (next < events.length && events[next][0] <= t) {
                        long[] ev = events[next++];
                        long ew = t0 + ev[0];
                        if (ev[1] == 0) {
                            spot.play(ew);
                        } else if (ev[1] == 1) {
                            spot.pause(ew);
                        } else {
                            spot.seek(ew, ev[4]);
                        }
                        readings.add(new long[]{ew, ew + ev[3], spot.playing ? 4 : 5, spot.refreshPos});
                        nextRefresh = ew + 4500;
                        if (ev[1] != 2) {
                            titleFlipAt = ew + ev[2];
                            titleWill = spot.playing;
                        }
                        checkFrom = ew + ev[3] + 16;
                        if (ev[1] == 1 && ev[2] < ev[3]) {
                            holdFrom = ew + ev[2] + 300;
                            holdTo = ew + ev[3];
                            heldAt = Double.NaN;
                        }
                    }
                    if (w >= nextRefresh) {
                        spot.refresh(w);
                        readings.add(new long[]{w, w + 300, spot.playing ? 4 : 5, spot.refreshPos});
                        nextRefresh = w + 4500;
                    }
                    if (w >= titleFlipAt) {
                        titlePlaying = titleWill;
                        titleFlipAt = Long.MAX_VALUE;
                    }
                    boolean changed = false;
                    for (long[] r : readings) {
                        if (r[1] <= w && r[0] > delivered) {
                            delivered = r[0];
                            timeline = newRecord("spotify.SpotifyMediaSession$Timeline", "Artist", "Song",
                                    (int) r[2], r[3], 200_000L, r[0], r[1], 0);
                            changed = true;
                        }
                    }
                    if (t % 256 == 0 || changed) {
                        Mod.call(eng, "pollAt", titlePlaying ? track : paused, timeline, w, false);
                        // The engine clears its lines on the track change and again on learning Spotify's length.
                        if (((List<?>) Mod.call(Mod.call(eng, "snapshot"), "lines")).isEmpty()) {
                            setInstanceField(eng, "syncedLyrics", List.copyOf(lines));
                            Mod.call(eng, "pollAt", titlePlaying ? track : paused, timeline, w, false);
                        }
                    }
                    Object snap = Mod.call(eng, "snapshot");
                    double shown = (Double) Mod.call(snap, "elapsedSeconds", w) * 1000.0;
                    if (w >= holdFrom && w < holdTo) {
                        if (Double.isNaN(heldAt)) {
                            heldAt = shown;
                        } else if (shown > heldAt + 1 && bad.isEmpty()) {
                            bad = "a reading from before the pause restarted the clock at t=" + t + " (" + Math.round(heldAt)
                                    + " -> " + Math.round(shown) + " ms)";
                        }
                    }
                    if (w < checkFrom) {
                        continue;
                    }
                    double truth = spot.pos(w);
                    double err = Math.abs(shown - truth);
                    samples++;
                    if (err > maxErr) {
                        maxErr = err;
                        maxAt = t;
                    }
                    int trueLine = (int) Math.floor(truth / 2000.0);
                    if (trueLine != lastTrueLine) {
                        lineChanges++;
                        lastTrueLine = trueLine;
                    }
                    double intoLine = truth - trueLine * 2000.0;
                    int lit = (Integer) Mod.call(snap, "lineAt", shown / 1000.0);
                    if (lit != trueLine && intoLine > 20 && intoLine < 1980 && bad.isEmpty()) {
                        bad = "line " + lit + " lit at t=" + t + " ms while Spotify was " + Math.round(intoLine)
                                + " ms into line " + trueLine;
                    }
                }
                return maxErr + "|" + maxAt + "|" + samples + "|" + lineChanges + "|" + bad;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        String[] f = result.split("\\|", -1);
        double maxErr = Double.parseDouble(f[0]);
        c.note("event timing: max error " + Math.round(maxErr) + " ms at t=" + f[1] + " ms over " + f[2] + " frames, "
                + f[3] + " line changes checked");
        c.check(Integer.parseInt(f[2]) > 2500, "too few frames were checked: " + f[2]);
        c.check(Integer.parseInt(f[3]) >= 20, "too few line changes were checked: " + f[3]);
        c.check(f[4].isEmpty(), f[4]);
        c.check(maxErr <= 20, "the lyric clock was " + Math.round(maxErr) + " ms off Spotify at t=" + f[1]
                + " ms, after Spotify's reading of the event had reached the engine");
    }

    // ---- reflection helpers -----------------------------------------------------------------------------------

    private static Object newRecord(String cls, Object... args) {
        try {
            Constructor<?> k = Mod.cls(cls).getDeclaredConstructors()[0];
            k.setAccessible(true);
            return k.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static Object line(double t, String text) {
        return newRecord("spotify.LyricsEngine$LyricLine", t, text, Mod.staticCall("spotify.LyricTiming", "parse", text, t));
    }

    static Object snapshot(long playedMs, long sinceMs, List<Object> lines) {
        return newRecord("spotify.LyricsEngine$Snapshot", Mod.enumValue("spotify.NowPlaying$Kind", "TRACK"), "Artist",
                "Song", playedMs, sinceMs, 200.0, lines, true, false, 0.0, true);
    }

    private static boolean has(Session c) {
        return c.onClient(mc -> Mod.has(CTL) && Mod.has(CC));
    }

    // ---- 2840: drift, seek, pause, resume, nudge --------------------------------------------------------------

    /** Spotify's real playback, as the simulation's truth. */
    private static final class Spot {
        boolean playing;
        long basePos;
        long baseWall;
        double rate = 1.0;
        long refreshWall;
        long refreshPos;

        long pos(long w) {
            return playing ? basePos + Math.round((w - baseWall) * rate) : basePos;
        }

        void refresh(long w) {
            refreshPos = pos(w);
            refreshWall = w;
        }

        void play(long w) {
            basePos = pos(w);
            baseWall = w;
            playing = true;
            refresh(w);
        }

        void pause(long w) {
            basePos = pos(w);
            baseWall = w;
            playing = false;
            refresh(w);
        }

        void seek(long w, long p) {
            basePos = p;
            baseWall = w;
            refresh(w);
        }

        void rate(long w, double r) {
            basePos = pos(w);
            baseWall = w;
            rate = r;
        }
    }

    private static void drift(Session c) throws Exception {
        c.check(c.onClient(mc -> Mod.has(E) && Mod.has(CTL)), "this jar has no Spotify Controls (mod before spotify-controls-1026)");
        String result = c.onClient(mc -> {
            try {
                Object eng = Mod.cls(E).getDeclaredConstructor().newInstance();
                Mod.call(eng, "setFetchLyrics", false);
                Object track = Mod.staticCall("spotify.NowPlaying", "track", "Artist", "Song");
                Object paused = Mod.staticCall("spotify.NowPlaying", "paused");
                List<Object> lines = new ArrayList<>();
                for (int i = 0; i < 150; i++) {
                    lines.add(line(i * 2.0, "line number " + i));
                }
                long t0 = 1_000_000_000_000L;
                Spot spot = new Spot();
                // 0.2 % slow then fast: twenty times a real sound card's clock error (about 100 ppm). Until 2026-10-27 this
                // was 0.5 % / 1 %, which the median-filtered, eased correction (spotify-wordfix-1027) follows to 111 ms.
                spot.rate = 0.998;
                spot.play(t0 - 700);   // Spotify started the song 700 ms before the title change was seen
                Object timeline = null;
                long nextRefresh = t0 - 700 + 4500;
                double maxErr = 0;
                long maxAt = 0;
                int samples = 0;
                long[][] windows = {{0, 1000}, {30_000, 31_000}, {50_000, 51_000}, {60_000, 61_000}, {80_000, 80_150}};
                boolean installed = false;
                for (long t = 0; t <= 120_000; t += 50) {
                    long w = t0 + t;
                    // events in Spotify
                    if (t == 30_000) {
                        spot.seek(w, spot.pos(w) - 20_000);   // rewound in Spotify itself
                    } else if (t == 50_000) {
                        spot.pause(w);
                    } else if (t == 60_000) {
                        spot.play(w);
                    } else if (t == 80_000) {
                        Mod.call(eng, "nudge", 10_000L, w);   // Skip Ahead from the mod...
                    } else if (t == 80_100) {
                        spot.seek(w, spot.pos(w) + 10_000);  // ...which Spotify carries out 100 ms later
                    } else if (t == 100_000) {
                        spot.rate(w, 1.002);
                    }
                    if (w >= nextRefresh) {
                        spot.refresh(w);
                        nextRefresh = w + 4500;
                    }
                    if (spot.refreshWall == w) {
                        nextRefresh = w + 4500;
                    }
                    // the reader samples every 500 ms
                    if (t % 500 == 0) {
                        timeline = newRecord("spotify.SpotifyMediaSession$Timeline", "Artist", "Song",
                                spot.playing ? 4 : 5, spot.refreshPos, 200_000L, spot.refreshWall, w, 0);
                    }
                    // the engine polls every 250 ms
                    if (t % 250 == 0) {
                        Mod.call(eng, "pollAt", spot.playing ? track : paused, timeline, w, false);
                        if (!installed) {
                            setInstanceField(eng, "syncedLyrics", List.copyOf(lines));
                            installed = true;
                        }
                    }
                    boolean inWindow = false;
                    for (long[] win : windows) {
                        if (t >= win[0] && t < win[1]) {
                            inWindow = true;
                        }
                    }
                    if (inWindow) {
                        continue;
                    }
                    Object snap = Mod.call(eng, "snapshot");
                    double shown = (Double) Mod.call(snap, "elapsedSeconds", w) * 1000.0;
                    double err = Math.abs(shown - spot.pos(w));
                    samples++;
                    if (err > maxErr) {
                        maxErr = err;
                        maxAt = t;
                    }
                }
                long corrections = (Long) Mod.field(eng, "corrections");
                return maxErr + "|" + maxAt + "|" + samples + "|" + corrections;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        String[] f = result.split("\\|");
        double maxErr = Double.parseDouble(f[0]);
        c.note("drift sim: max error " + Math.round(maxErr) + " ms at t=" + f[1] + " ms over " + f[2]
                + " samples, " + f[3] + " corrections");
        c.check(Integer.parseInt(f[2]) > 2000, "too few samples were checked: " + f[2]);
        c.check(Long.parseLong(f[3]) >= 5, "the clock was corrected only " + f[3] + " times");
        c.check(maxErr <= 100, "the lyric clock was " + Math.round(maxErr) + " ms off Spotify at t=" + f[1] + " ms");
    }

    // ---- 2841: buttons and keys -------------------------------------------------------------------------------

    private static List<AbstractWidget> buildTab(Session c) {
        return c.onClient(mc -> {
            try {
                Object tab = Mod.cls("gui.tab.SpotifyTab").getDeclaredConstructor().newInstance();
                Runnable none = () -> { };
                @SuppressWarnings("unchecked")
                List<AbstractWidget> w = (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 320, none);
                lastTab = tab;
                return w;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static Object lastTab;

    private static AbstractWidget find(List<AbstractWidget> widgets, String startsWith) {
        for (AbstractWidget w : widgets) {
            if (w.getMessage().getString().startsWith(startsWith)) {
                return w;
            }
        }
        throw new AssertionError("no row starting '" + startsWith + "' in the Spotify tab");
    }

    private static String hover(Session c, AbstractWidget w) {
        return c.onClient(mc -> (String) Mod.staticCall("gui.SettingTooltips", "describe", "Spotify Lyrics", w,
                w.getMessage().getString()));
    }

    private static void controls(Session c) throws Exception {
        c.check(has(c), "this jar has no Spotify Controls (mod before spotify-controls-1026)");
        List<String> sent = new CopyOnWriteArrayList<>();
        Consumer<String> sink = sent::add;
        int[] saved = c.onClient(mc -> {
            Object cfg = Mod.cfg(CC);
            int[] k = new int[8];
            for (int i = 0; i < 7; i++) {
                k[i] = (Integer) Mod.call(cfg, "getKey", Mod.cls(CTL + "$Action").getEnumConstants()[i]);
            }
            k[7] = (Integer) Mod.call(cfg, "getVolume");
            return k;
        });
        try {
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", sink);
                Mod.setField(CTL, "testReason", "");
                Mod.call(Mod.cfg(CC), "setSeekSeconds", 10);
                return null;
            });
            List<AbstractWidget> w = buildTab(c);
            // The tab's transport buttons were removed on 2026-11-01 (killer560: "remove the controls buttons in the mod
            // settings"); the HUD's row (2848, 2861) and the keys below send the same commands.
            String[][] buttons = {{"Previous", "prev"}, {"Play/Pause", "toggle"}, {"Next", "next"},
                    {"Rewind 10s", "rel -10000"}, {"Skip Ahead 10s", "rel 10000"}};
            for (String[] b : buttons) {
                for (AbstractWidget x : w) {
                    c.check(!x.getMessage().getString().equals(b[0]), "the tab still has the '" + b[0] + "' button");
                }
            }

            // Keys: KP 1..7, one per action, through the held-key hook the tick reads.
            Object[] actions = c.onClient(mc -> Mod.cls(CTL + "$Action").getEnumConstants());
            String[] expect = {"toggle", "prev", "rel -10000", "rel 10000", "next", "vol 55", "vol 50"};
            c.onClient(mc -> {
                Object cfg = Mod.cfg(CC);
                for (int i = 0; i < actions.length; i++) {
                    Mod.call(cfg, "setKey", actions[i], 321 + i);
                }
                Mod.call(cfg, "setVolume", 50);
                return null;
            });
            for (int i = 0; i < actions.length; i++) {
                int code = 321 + i;
                sent.clear();
                c.onClient(mc -> {
                    Mod.setField(CTL, "testHeldKey", code);
                    return null;
                });
                c.ctx().waitTicks(2);
                c.onClient(mc -> {
                    Mod.setField(CTL, "testHeldKey", -1);
                    return null;
                });
                c.ctx().waitTicks(2);
                c.note("key for " + actions[i] + " sent " + sent);
                c.check(sent.equals(List.of(expect[i])), "the key for " + actions[i] + " sent " + sent
                        + ", not [" + expect[i] + "]");
            }
            // Not while typing: chat open, the Play/Pause key does nothing.
            sent.clear();
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
            c.ctx().waitTicks(2);
            c.onClient(mc -> {
                Mod.setField(CTL, "testHeldKey", 321);
                return null;
            });
            c.ctx().waitTicks(3);
            c.onClient(mc -> {
                Mod.setField(CTL, "testHeldKey", -1);
                return null;
            });
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.ctx().waitTicks(3);
            c.note("with chat open the key sent " + sent);
            c.check(sent.isEmpty(), "a control key fired while chat was open: " + sent);

            // Key capture: the Play/Pause Key row listens, a key binds, Esc unbinds.
            w = buildTab(c);
            AbstractWidget keyRow = find(w, "Play/Pause Key");
            c.onClient(mc -> Mod.call(keyRow, "press"));
            c.check(c.onClient(mc -> (Boolean) Mod.call(lastTab, "isListeningForKey")), "the key row did not start listening");
            c.onClient(mc -> Mod.call(lastTab, "onKeyCaptured", 329));
            int bound = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CC), "getKey", actions[0]));
            c.check(bound == 329, "key capture did not bind KP 9: " + bound);
            c.onClient(mc -> Mod.call(keyRow, "press"));
            c.onClient(mc -> Mod.call(lastTab, "onKeyCaptured", 256));
            int unbound = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CC), "getKey", actions[0]));
            c.check(unbound == -1, "Esc did not unbind: " + unbound);

            // Grayed out with the reason when it cannot work.
            String why = "Spotify is not open on this PC.";
            c.onClient(mc -> {
                Mod.setField(CTL, "testReason", why);
                return null;
            });
            w = buildTab(c);
            AbstractWidget slider = find(w, "Spotify Volume");
            c.check(why.equals(hover(c, slider)), "the volume slider's hover is not the reason: " + hover(c, slider));
        } finally {
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", null);
                Mod.setField(CTL, "testReason", null);
                Mod.setField(CTL, "testHeldKey", -1);
                Object cfg = Mod.cfg(CC);
                Object[] acts = Mod.cls(CTL + "$Action").getEnumConstants();
                for (int i = 0; i < 7; i++) {
                    Mod.call(cfg, "setKey", acts[i], saved[i]);
                }
                Mod.call(cfg, "setVolume", saved[7]);
                Mod.call(cfg, "save");
                return null;
            });
        }
    }

    // ---- 2842: settings persist -------------------------------------------------------------------------------

    private static void volume(Session c) throws Exception {
        c.check(has(c), "this jar has no Spotify Controls (mod before spotify-controls-1026)");
        List<String> sent = new CopyOnWriteArrayList<>();
        Consumer<String> sink = sent::add;
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-spotify-controls.json"));
        byte[] before = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", sink);
                Mod.setField(CTL, "testReason", "");
                return null;
            });
            List<AbstractWidget> w = buildTab(c);
            AbstractWidget slider = find(w, "Spotify Volume");
            c.onClient(mc -> {
                Mod.call(slider, "setValue", 0.37);
                Mod.call(Mod.cfg(CC), "setSeekSeconds", 15);
                Mod.call(Mod.cfg(CC), "setVolumeStep", 10);
                Mod.call(Mod.cfg(CC), "setKey", Mod.enumValue(CTL + "$Action", "NEXT"), 333);
                Mod.call(Mod.cfg(CC), "save");
                return null;
            });
            c.note("slider sent " + sent + ", label now '" + slider.getMessage().getString() + "'");
            c.check(sent.contains("vol 37"), "the slider at 37% did not send 'vol 37': " + sent);
            String json = Files.readString(file);
            c.note("saved: " + json.replaceAll("\\s+", " "));
            c.check(json.contains("\"volume\": 37"), "the volume was not saved: " + json);
            int[] loaded = c.onClient(mc -> {
                Mod.staticCall(CC, "load");
                Object cfg = Mod.cfg(CC);
                return new int[]{(Integer) Mod.call(cfg, "getVolume"), (Integer) Mod.call(cfg, "getSeekSeconds"),
                        (Integer) Mod.call(cfg, "getVolumeStep"),
                        (Integer) Mod.call(cfg, "getKey", Mod.enumValue(CTL + "$Action", "NEXT"))};
            });
            c.check(loaded[0] == 37 && loaded[1] == 15 && loaded[2] == 10 && loaded[3] == 333,
                    "after a reload: volume " + loaded[0] + ", step " + loaded[1] + ", volume step " + loaded[2]
                            + ", Next key " + loaded[3]);
            // A profile apply reloads every config: this one must be in ProfileManager.reloadAllConfigs.
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CC), "setVolume", 80);   // in memory only
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
            int afterProfile = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CC), "getVolume"));
            c.check(afterProfile == 37, "ProfileManager.reloadAllConfigs did not reload the controls file: " + afterProfile);
            // Defaults: every key unbound, 10 s, 5 %.
            boolean defaults = c.onClient(mc -> {
                try {
                    Constructor<?> k = Mod.cls(CC).getDeclaredConstructor();
                    k.setAccessible(true);
                    Object fresh = k.newInstance();
                    for (Object a : Mod.cls(CTL + "$Action").getEnumConstants()) {
                        if ((Integer) Mod.call(fresh, "getKey", a) != -1) {
                            return false;
                        }
                    }
                    return (Integer) Mod.call(fresh, "getSeekSeconds") == 10 && (Integer) Mod.call(fresh, "getVolumeStep") == 5;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(defaults, "the defaults are not: every key unbound, 10 s, 5 %");
        } finally {
            if (before != null) {
                Files.write(file, before);
            } else {
                Files.deleteIfExists(file);
            }
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", null);
                Mod.setField(CTL, "testReason", null);
                Mod.staticCall(CC, "load");
                return null;
            });
        }
    }

    // ---- 2843: your lyric over your head in F5 ----------------------------------------------------------------

    private static String ownState(Session c, String accessor) {
        return c.onClient(mc -> {
            EntityRenderState state = mc.getEntityRenderDispatcher().extractEntity(mc.player, 1f);
            Object t = Mod.call(state, accessor);
            return t == null ? null : ((Component) t).getString();
        });
    }

    private static boolean ownNameShown(Session c) {
        return c.onClient(mc -> mc.getEntityRenderDispatcher().extractEntity(mc.player, 1f).nameTag != null);
    }

    private static long counter(Session c, String field) {
        return c.onClient(mc -> (Long) Mod.field(STD, field));
    }

    /** My Lyrics In F5 is ON by default (2026-11-03): a saved file from before the V2 marker that said false loads ON once,
     *  a file with the marker keeps the player's choice, and a missing file is ON. */
    private static void f5LyricsDefault(Session c) throws Exception {
        c.check(has(c), "this jar has no My Lyrics In F5");
        Path file = (Path) c.onClient(mc -> Mod.field(TAGC, "CONFIG_PATH"));
        byte[] orig = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            Files.createDirectories(file.getParent());
            // OFF by default since defoff-1104 (killer560 2026-11-04); a saved choice loads as saved, either way.
            Files.writeString(file, "{\"lyricsOverHead\":false,\"shareSong\":false}");
            boolean off = c.onClient(mc -> { Mod.staticCall(TAGC, "load"); return (Boolean) Mod.get(TAGC, "isLyricsOverHead"); });
            c.check(!off, "a file with lyricsOverHead=false loaded ON");
            Files.writeString(file, "{\"lyricsOverHead\":true}");
            boolean on = c.onClient(mc -> { Mod.staticCall(TAGC, "load"); return (Boolean) Mod.get(TAGC, "isLyricsOverHead"); });
            c.check(on, "a file with lyricsOverHead=true lost the player's choice");
            Files.delete(file);
            boolean none = c.onClient(mc -> { Mod.staticCall(TAGC, "load"); return (Boolean) Mod.get(TAGC, "isLyricsOverHead"); });
            c.check(!none, "a missing config file did not default to lyrics OFF");
        } finally {
            if (orig != null) {
                Files.write(file, orig);
            } else {
                Files.deleteIfExists(file);
            }
            c.onClient(mc -> { Mod.staticCall(TAGC, "load"); return null; });
        }
    }

    /** Hypixel's F5: a supporter with Share My Song on (the song line comes from SongShare.ownTag), a scoreboard team that
     *  hides the player's name tag, a below-name score, the real clock (no testSnapshot of the lyric line: lines at 0 s, 4 s). */
    private static void f5Hypixel(Session c) throws Exception {
        c.check(has(c), "this jar has no My Lyrics In F5");
        long now = System.currentTimeMillis();
        List<Object> lines = c.onClient(mc -> List.of(line(0.0, "the first line"), line(4.0, "<0:04.00>Hello <0:04.60>from <0:05.20>the <0:05.80>lyric"),
                line(600.0, "much later")));
        Object snap = c.onClient(mc -> snapshot(5000, now, lines));
        UUID self = c.onClient(mc -> mc.player.getUUID());
        Object savedMap = c.onClient(mc -> Mod.field(SF, "byUuid"));
        String list = "[{\"uuid\":\"" + self + "\",\"name\":\"\",\"scale\":1}]";
        try (Settings s = new Settings(c).with(TAGC, "LyricsOverHead", true).with(TAGC, "ShareSong", true)
                .with(TAGC, "SongInF5", true).with(TAGC, "ShareWhat", Mod.enumValue("spotify.SongShareConfig$ShareWhat", "BOTH")).with(TAGC, "ShareWord", true).with(TAGC, "HighlightWordInF5", true).with(SC, "OwnNameInF5", false)) {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", snap);
                Mod.setField(SH, "testNowPlaying", Mod.staticCall("spotify.NowPlaying", "track", "Artist", "Song"));
                Mod.setField(CTL, "testSink", (Consumer<String>) x -> { });
                Mod.staticCall(SF, "apply", 10,
                        Mod.staticCall("supporters.SupportersFetcher", "parseSupporters", JsonParser.parseString(list)), false);
                var sb = mc.level.getScoreboard();
                var team = sb.addPlayerTeam("k560f5hyp");
                team.setNameTagVisibility(net.minecraft.world.scores.Team.Visibility.NEVER);
                sb.addPlayerToTeam(mc.player.getScoreboardName(), team);
                var obj = sb.addObjective("k560f5hyp", net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,
                        Component.literal("hp"), net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER,
                        false, null);
                sb.setDisplayObjective(net.minecraft.world.scores.DisplaySlot.BELOW_NAME, obj);
                sb.getOrCreatePlayerScore(net.minecraft.world.scores.ScoreHolder.forNameOnly(mc.player.getScoreboardName()),
                        obj).set(20);
                return null;
            });
            HxCosmeticNameCases.look(c, 0f, 0f);
            HxCosmeticNameCases.camera(c, CameraType.THIRD_PERSON_BACK);
            c.ctx().waitTicks(10);
            long b = counter(c, "ownLyricSubmitted");
            long sb0 = counter(c, "ownSongSubmitted");
            c.ctx().waitTicks(10);
            long lyric = counter(c, "ownLyricSubmitted") - b;
            long song = counter(c, "ownSongSubmitted") - sb0;
            String tag = ownState(c, "killer560smod$lyricTag");
            c.note("hypixel F5: song submits " + song + ", lyric submits " + lyric + ", state lyric '" + tag + "'");
            c.check(song > 0, "the song line was not drawn in the Hypixel-style setup (" + song + ")");
            c.check(lyric > 0, "the lyric line was not drawn in the Hypixel-style setup (" + lyric + ")");
        } finally {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                Mod.setField(SH, "testNowPlaying", null);
                Mod.setField(SF, "byUuid", savedMap);
                var sb = mc.level.getScoreboard();
                var team = sb.getPlayerTeam("k560f5hyp");
                if (team != null) {
                    sb.removePlayerTeam(team);
                }
                var obj = sb.getObjective("k560f5hyp");
                if (obj != null) {
                    sb.removeObjective(obj);
                }
                return null;
            });
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        }
    }

    private static void f5(Session c) throws Exception {
        c.check(has(c), "this jar has no My Lyrics In F5 (mod before spotify-controls-1026)");
        long now = System.currentTimeMillis();
        List<Object> lines = c.onClient(mc -> List.of(line(0.0, "the first line"), line(4.0, "Hello from the lyric"),
                line(600.0, "much later")));
        Object snap = c.onClient(mc -> snapshot(5000, now, lines));
        try (Settings s = new Settings(c).with(TAGC, "LyricsOverHead", true).with(TAGC, "ShareSong", false)
                .with(SC, "OwnNameInF5", false)) {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", snap);
                return null;
            });
            HxCosmeticNameCases.look(c, 0f, 0f);
            HxCosmeticNameCases.clearChat(c);

            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
            c.ctx().waitTicks(5);
            long a = counter(c, "ownLyricSubmitted");
            c.ctx().waitTicks(10);
            long firstPerson = counter(c, "ownLyricSubmitted") - a;
            c.check(firstPerson == 0, "your lyric was drawn in first person (" + firstPerson + " submits)");

            HxCosmeticNameCases.camera(c, CameraType.THIRD_PERSON_BACK);
            c.ctx().waitTicks(5);
            long b = counter(c, "ownLyricSubmitted");
            BufferedImage on = HxCosmeticNameCases.shot(c, "lyric-on");
            c.ctx().waitTicks(5);
            long thirdPerson = counter(c, "ownLyricSubmitted") - b;
            String tag = ownState(c, "killer560smod$lyricTag");
            boolean named = ownNameShown(c);
            c.note("F5: " + thirdPerson + " lyric submits, state carries '" + tag + "', own name shown " + named);
            c.check(thirdPerson > 0, "your lyric was not submitted in third person");
            c.check("♫ Hello from the lyric".equals(tag), "your render state carries '" + tag + "'");
            c.check(named, "your name (which the lyric hangs over) is not shown in F5 with My Name in F5 off");

            c.onClient(mc -> {
                Mod.set(TAGC, "setLyricsOverHead", false);
                return null;
            });
            c.ctx().waitTicks(3);
            long d = counter(c, "ownLyricSubmitted");
            BufferedImage off = HxCosmeticNameCases.shot(c, "lyric-off");
            c.ctx().waitTicks(5);
            long offSubmits = counter(c, "ownLyricSubmitted") - d;
            c.check(offSubmits == 0, "your lyric was still drawn with My Lyrics In F5 off");
            c.check(!ownNameShown(c), "your name is still forced on in F5 with nothing over it");
            int rows = changedRows(on, off);
            c.note("screenshot: " + rows + " rows differ in the upper middle between on and off");
            c.check(rows >= 4, "the screenshot shows no text over the player with the lyric on (" + rows + " rows)");
        } finally {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                return null;
            });
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        }
    }

    private static int changedRows(BufferedImage a, BufferedImage b) {
        int w = a.getWidth();
        int rows = 0;
        for (int y = 0; y < a.getHeight() / 2; y++) {
            int n = 0;
            for (int x = w / 2 - w / 8; x < w / 2 + w / 8; x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                int d = Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)) + Math.abs(((p >> 8) & 255) - ((q >> 8) & 255))
                        + Math.abs((p & 255) - (q & 255));
                if (d > 60) {
                    n++;
                }
            }
            if (n >= 3) {
                rows++;
            }
        }
        return rows;
    }

    // ---- 2844: Smooth Lyric Scroll ----------------------------------------------------------------------------

    private static void scroll(Session c) throws Exception {
        c.check(has(c), "this jar has no Smooth Lyric Scroll (mod before spotify-controls-1026)");
        try (Settings s = new Settings(c).with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true)
                .with(HC, "SmoothScroll", true)) {
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
            List<Float> seen = scrollRun(c);
            c.note("offsets after the line change, one per tick: " + seen);
            int between = 0;
            for (float f : seen) {
                if (f > 0.05f && f < 10.95f) {
                    between++;
                }
            }
            c.check(between >= 2, "the offset did not pass through in-between values: " + seen);
            boolean down = true;
            for (int i = 1; i < seen.size(); i++) {
                if (seen.get(i) > seen.get(i - 1) + 0.001f) {
                    down = false;
                }
            }
            c.check(down, "the offset did not only go down: " + seen);
            c.check(seen.get(seen.size() - 1) == 0f, "the rows did not settle at 0: " + seen);

            c.onClient(mc -> {
                Mod.set(HC, "setSmoothScroll", false);
                return null;
            });
            List<Float> off = scrollRun(c);
            c.note("with Smooth Lyric Scroll off: " + off);
            for (float f : off) {
                c.check(f == 0f, "the rows moved with Smooth Lyric Scroll off: " + off);
            }
        } finally {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                return null;
            });
        }
    }

    /** Puts up a snapshot whose line changes 600 ms from now, waits for the change, then samples the offset each tick. */
    private static List<Float> scrollRun(Session c) {
        long now = System.currentTimeMillis();
        List<Object> lines = c.onClient(mc -> List.of(line(0.0, "the first line of the song"),
                line(4.0, "and the second line of it"), line(600.0, "much later")));
        Object snap = c.onClient(mc -> snapshot(0, now - 3400, lines));
        long before = c.onClient(mc -> {
            Mod.setField(SLF, "testSnapshot", snap);
            return (Long) Mod.field(HUD, "scrollAnimations");
        });
        // wait until 4.0 s of song time (600 ms), plus a little
        List<Float> seen = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 3000;
        boolean started = false;
        while (System.currentTimeMillis() < deadline) {
            c.ctx().waitTicks(1);
            long n = c.onClient(mc -> (Long) Mod.field(HUD, "scrollAnimations"));
            if (System.currentTimeMillis() - now > 700 || n > before) {
                started = true;
                break;
            }
        }
        if (!started) {
            return seen;
        }
        for (int i = 0; i < 8; i++) {
            seen.add(c.onClient(mc -> (Float) Mod.field(HUD, "lastScrollOffset")));
            c.ctx().waitTicks(1);
        }
        return seen;
    }

    // ---- 2846: the F5 line lights the HUD's word ---------------------------------------------------------------

    private static int[] words(Session c) {
        return c.onClient(mc -> new int[]{(Integer) Mod.field(HUD, "lastSungWord"), (Integer) Mod.field(STD, "lastF5Word")});
    }

    private static void freeze(Session c, long at) {
        c.onClient(mc -> {
            Mod.setField(SLF, "testNowMs", at);
            return null;
        });
        c.ctx().waitTicks(3);
    }

    private static void f5Word(Session c) throws Exception {
        c.check(c.onClient(mc -> Mod.has(STD) && Mod.has(TAGC)) && c.onClient(mc -> {
            try {
                Mod.cls(TAGC).getMethod("isHighlightWordInF5");
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }), "this jar has no Highlight Word In F5 (mod before spotify-f5word-1026)");
        long base = System.currentTimeMillis();
        String text = "one two three four five six seven";
        List<Object> lines = c.onClient(mc -> List.of(line(0.0, "the first line"), line(4.0, text), line(10.0, "next line")));
        Object snap = c.onClient(mc -> snapshot(0, base, lines));
        try (Settings s = new Settings(c).with(TAGC, "LyricsOverHead", true).with(TAGC, "HighlightWordInF5", true)
                .with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true).with(HC, "WordHighlight", true)) {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", snap);
                return null;
            });
            HxCosmeticNameCases.look(c, 0f, 0f);
            HxCosmeticNameCases.camera(c, CameraType.THIRD_PERSON_BACK);
            java.util.Set<Integer> distinct = new java.util.TreeSet<>();
            int accent = c.onClient(mc -> (Integer) Mod.call(Mod.staticCall("gui.OverlayThemes", "menu"), "accentHover")) & 0xFFFFFF;
            for (double t : new double[]{4.05, 4.5, 5.0, 5.6, 6.3, 7.4}) {
                freeze(c, base + Math.round(t * 1000));
                int[] w = words(c);
                String styled = c.onClient(mc -> {
                    EntityRenderState state = mc.getEntityRenderDispatcher().extractEntity(mc.player, 1f);
                    Object tag = Mod.call(state, "killer560smod$lyricTag");
                    if (tag == null) {
                        return "null";
                    }
                    StringBuilder b = new StringBuilder();
                    for (Component part : ((Component) tag).getSiblings()) {
                        net.minecraft.network.chat.TextColor col = part.getStyle().getColor();
                        if (part.getStyle().isUnderlined()) {
                            b.append(part.getString().trim()).append('#').append(col == null ? -1 : col.getValue());
                        }
                    }
                    return b.toString();
                });
                c.note("t=" + t + " s: HUD lit word " + w[0] + ", F5 lit word " + w[1] + ", underlined in F5: " + styled);
                c.check(w[0] >= 0, "the HUD lit no word at " + t + " s");
                c.check(w[0] == w[1], "at " + t + " s the HUD lit word " + w[0] + " but the F5 line word " + w[1]);
                String want = text.split(" ")[w[0]] + "#" + accent;
                c.check(want.equals(styled), "at " + t + " s the F5 line's lit word is '" + styled + "', not '" + want + "'");
                distinct.add(w[1]);
            }
            c.check(distinct.size() >= 3, "the lit word hardly moved through the line: " + distinct);

            // Held time: the line is built once, not every frame.
            long builds0 = c.onClient(mc -> (Long) Mod.field(STD, "lyricBuilds"));
            c.ctx().waitTicks(20);
            long builds = c.onClient(mc -> (Long) Mod.field(STD, "lyricBuilds")) - builds0;
            c.note("rebuilds over 20 ticks with the time held: " + builds);
            c.check(builds == 0, "the F5 line was rebuilt " + builds + " times with nothing changing");

            // Off: no word lit in F5 (the HUD keeps its own).
            c.onClient(mc -> {
                Mod.set(TAGC, "setHighlightWordInF5", false);
                return null;
            });
            freeze(c, base + 5000);
            int[] off = words(c);
            c.note("Highlight Word In F5 off: HUD " + off[0] + ", F5 " + off[1]);
            c.check(off[1] == -1 && off[0] >= 0, "with Highlight Word In F5 off: HUD " + off[0] + ", F5 " + off[1]);

            // Paused: held, nothing lit in either.
            c.onClient(mc -> {
                Mod.set(TAGC, "setHighlightWordInF5", true);
                Object paused = newRecord("spotify.LyricsEngine$Snapshot", Mod.enumValue("spotify.NowPlaying$Kind", "PAUSED"),
                        "Artist", "Song", 5000L, 0L, 200.0, lines, true, false, 0.0, true);
                Mod.setField(SLF, "testSnapshot", paused);
                return null;
            });
            freeze(c, base + 5100);
            int[] paused = words(c);
            c.note("paused: HUD " + paused[0] + ", F5 " + paused[1]);
            c.check(paused[0] == -1 && paused[1] == -1, "a word is lit while paused: HUD " + paused[0] + ", F5 " + paused[1]);
        } finally {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                Mod.setField(SLF, "testNowMs", 0L);
                return null;
            });
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        }
    }

    // ---- 2847: the right lyrics version -----------------------------------------------------------------------

    private static Object cand(String artist, String title, double seconds) {
        return newRecord("spotify.LyricsEngine$Candidate", artist, title, seconds, List.of(line(1.0, "a line")));
    }

    /** A listing with twelve lines 4-6 s apart, every line moved by {@code shift} s (alternating sign past 0.5 s). */
    private static Object timed(String artist, String title, double seconds, double shift) {
        List<Object> lines = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            lines.add(line(2.0 + i * 4.0 + (i % 3) + (shift > 0.5 && i % 2 == 1 ? -shift : shift), "line " + i));
        }
        return newRecord("spotify.LyricsEngine$Candidate", artist, title, seconds, List.copyOf(lines));
    }

    /** "title|seconds|mismatch|nearest|why" of the choice. */
    private static String choose(Session c, String artist, String title, double spotify, Object... cands) {
        return c.onClient(mc -> {
            Object choice = Mod.staticCall(E, "chooseFrom", List.of(cands), artist, title, spotify);
            Object pick = Mod.call(choice, "pick");
            return (pick == null ? "none|0" : Mod.call(pick, "title") + "|" + Mod.call(pick, "durationSeconds"))
                    + "|" + Mod.call(choice, "mismatch") + "|" + Mod.call(choice, "nearestSeconds") + "|" + Mod.call(choice, "why");
        });
    }

    private static void expect(Session c, String label, String got, String title, double seconds, boolean mismatch) {
        String[] f = got.split("\\|", 5);
        c.note(label + ": " + f[0] + " " + f[1] + " s, other version " + f[2] + " | " + f[4]);
        c.check(f[0].equals(title) && Math.abs(Double.parseDouble(f[1]) - seconds) < 0.01
                        && Boolean.parseBoolean(f[2]) == mismatch,
                label + ": picked '" + f[0] + "' " + f[1] + " s (other version " + f[2] + "), wanted '" + title + "' "
                        + seconds + " s (other version " + mismatch + ")");
    }

    private static void version(Session c) throws Exception {
        c.check(c.onClient(mc -> {
            try {
                Mod.cls(E).getDeclaredMethod("chooseFrom", List.class, String.class, String.class, double.class);
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }), "this jar has no scored lyrics version choice (mod before spotify-f5word-1026)");
        String remix = "High Forever (Marlon Hoffstadt Remix)";
        expect(c, "his log's song", choose(c, "Petite Meller", "High Forever - Marlon Hoffstadt Remix", 229.6,
                        cand("Petite Meller", "High Forever", 214.0),
                        cand("PETITE MELLER", remix, 229.0), cand("Petite Meller", remix, 230.0),
                        cand("Petite Meller", "High Forever (Sped Up)", 190.0),
                        cand("Petite Meller y Marlon Hoffstadt", remix, 229.0)),
                remix, 230.0, false);   // the closest length to Spotify's 229.6 s
        expect(c, "four versions of one song", choose(c, "Artist", "Song", 214.8,
                        cand("Artist", "Song (Sped Up)", 180.0), cand("Artist", "Song - Live", 214.0),
                        cand("Artist", "Song", 200.0), cand("Artist", "Song", 214.0),
                        cand("Artist", "Song (Extended Mix)", 230.0)),
                "Song", 214.0, false);
        expect(c, "remaster suffix", choose(c, "Artist", "Song - Remastered 2011", 201.0,
                        cand("Artist", "Song (Live)", 260.0), cand("Artist", "Song", 200.5)),
                "Song", 200.5, false);
        expect(c, "feat. suffix", choose(c, "Artist", "Song (feat. Guest)", 180.0,
                        cand("Artist, Guest", "Song", 181.0)),
                "Song", 181.0, false);
        expect(c, "sped-up listed first", choose(c, "Artist", "Song", 200.0,
                        cand("Artist", "Song (Sped Up)", 200.0), cand("Artist", "Song", 200.0)),
                "Song", 200.0, false);
        expect(c, "no listing of Spotify's length", choose(c, "Artist", "Song", 300.0,
                        cand("Artist", "Song", 250.0), cand("Artist", "Song", 280.0), cand("Artist", "Other Song", 300.0)),
                "Song", 280.0, true);
        expect(c, "another artist's song only", choose(c, "Artist", "Song", 200.0,
                        cand("Someone Else", "Song", 200.0)),
                "none", 0.0, true);
        // spotreal-1106, measured with the real Spotify app: of "I Really Want to Stay at Your House"'s 19 lrclib listings
        // within 2 s of Spotify's 246.653 s, the one of exactly that length was a hand sync off by -0.8..+1.0 s from
        // Spotify's own lyric view, and the 17 others agreed within 50 ms. Here: three agreeing listings (+-30 ms) and
        // one of the exact length with its lines 0.8-1.0 s off; the agreeing one closest in length must win.
        String irw = "I Really Want to Stay at Your House";
        expect(c, "a hand sync of the exact length", choose(c, "Rosa Walton", irw, 246.653,
                        timed("Rosa Walton", irw, 246.653, 0.9), timed("Rosa Walton", irw, 246.0, 0.03),
                        timed("Rosa Walton", irw, 246.7, 0.0), timed("Rosa Walton", irw, 247.0, -0.02)),
                irw, 246.7, false);
        String clean = c.onClient(mc -> (String) Mod.staticCall(E, "titleKey", "Clean"));
        String dashed = c.onClient(mc -> (String) Mod.staticCall(E, "titleKey", "Song - X Remix"));
        String paren = c.onClient(mc -> (String) Mod.staticCall(E, "titleKey", "Song (X Remix) [feat. Y]"));
        c.note("titleKey: Clean -> '" + clean + "', 'Song - X Remix' -> '" + dashed + "', 'Song (X Remix) [feat. Y]' -> '" + paren + "'");
        c.check("clean".equals(clean), "a song called Clean lost its name: '" + clean + "'");
        c.check(dashed.equals(paren), "the dash and bracket spellings differ: '" + dashed + "' / '" + paren + "'");
    }

    // ---- 2848: the HUD's control row in chat ------------------------------------------------------------------

    private static String chatInput(Session c) {
        return c.onClient(mc -> {
            Object screen = McCompat.screen(mc);
            if (!(screen instanceof ChatScreen)) {
                return null;
            }
            for (Class<?> k = screen.getClass(); k != null; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (net.minecraft.client.gui.components.EditBox.class.isAssignableFrom(f.getType())) {
                        try {
                            f.setAccessible(true);
                            net.minecraft.client.gui.components.EditBox box = (net.minecraft.client.gui.components.EditBox) f.get(screen);
                            return box.getValue() + "@" + box.getCursorPosition() + (box.isFocused() ? "F" : "");
                        } catch (IllegalAccessException e) {
                            throw new AssertionError(e);
                        }
                    }
                }
            }
            return "(no input)";
        });
    }

    /** Moves the real cursor to HUD-local (lx, ly) and left-clicks there through the game's own input. */
    private static void clickHud(Session c, double lx, double ly) {
        double[] at = c.onClient(mc -> {
            Object hud = Mod.field(HUD, "INSTANCE");
            int[] pos = (int[]) Mod.staticCall("hud.HudElementRegistry", "resolvePosition", hud);
            float scale = (Float) Mod.staticCall("hud.HudElementRegistry", "resolveScale", hud);
            double gs = (double) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
            return new double[]{(pos[0] + lx * scale) * gs, (pos[1] + ly * scale) * gs};
        });
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ctx().waitTicks(2);
        c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ctx().waitTicks(2);
    }

    private static void hudChat(Session c) throws Exception {
        c.check(c.onClient(mc -> Mod.has("spotify.SpotifyHudControls")), "this jar has no Spotify HUD controls in chat");
        List<String> sent = new CopyOnWriteArrayList<>();
        Consumer<String> sink = sent::add;
        long now = System.currentTimeMillis();
        List<Object> lines = c.onClient(mc -> List.of(line(0.0, "a line"), line(600.0, "later")));
        Object snap = c.onClient(mc -> snapshot(5000, now, lines));
        // The panel height is read with Show Lyrics on: it is OFF by default since defoff-1104, and the panel is shorter.
        try (Settings s = new Settings(c).with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true)) {
            int panelH = c.onClient(mc -> (Integer) Mod.call(Mod.field(HUD, "INSTANCE"), "height"));
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", sink);
                Mod.setField(CTL, "testReason", "");
                Mod.setField(SLF, "testSnapshot", snap);
                Mod.call(Mod.cfg(CC), "setVolume", 50);
                Mod.call(Mod.cfg(CC), "setSeekSeconds", 10);
                return null;
            });
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
            // Chat closed: no row, whatever the cursor does.
            clickless(c, 100, panelH + 8);
            boolean closedRow = c.onClient(mc -> (Boolean) Mod.field("spotify.SpotifyHudControls", "rowShown"));
            c.check(!closedRow, "the control row is shown with chat closed");

            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("hello", false)));
            c.ctx().waitTicks(3);
            String before = chatInput(c);
            double rowY = panelH + 2 + 7;
            double[] cellX = {11, 35, 59, 83, 107, 136, 192};
            String[] expect = {"prev", "rel -10000", "toggle", "rel 10000", "next", "vol 45", "vol 50"};
            for (int i = 0; i < cellX.length; i++) {
                sent.clear();
                clickHud(c, cellX[i], rowY);
                boolean shown = c.onClient(mc -> (Boolean) Mod.field("spotify.SpotifyHudControls", "rowShown"));
                c.note("cell " + i + " (" + expect[i] + "): sent " + sent + ", row shown " + shown);
                c.check(shown, "the control row is not shown with chat open and the mouse on it");
                c.check(sent.equals(List.of(expect[i])), "the HUD cell for '" + expect[i] + "' sent " + sent);
            }
            // A click on the panel itself does nothing but is still taken from chat.
            long taken = c.onClient(mc -> (Long) Mod.field("spotify.SpotifyHudControls", "clicksTaken"));
            sent.clear();
            clickHud(c, 100, 20);
            long taken2 = c.onClient(mc -> (Long) Mod.field("spotify.SpotifyHudControls", "clicksTaken"));
            c.check(sent.isEmpty() && taken2 == taken + 1, "a click on the panel: sent " + sent + ", taken " + (taken2 - taken));
            String after = chatInput(c);
            c.note("chat input before '" + before + "', after '" + after + "'");
            c.check(before != null && before.equals(after), "the chat input changed: '" + before + "' -> '" + after + "'");
            // Grayed out: no command.
            c.onClient(mc -> {
                Mod.setField(CTL, "testReason", "Spotify is not open on this PC.");
                return null;
            });
            sent.clear();
            clickHud(c, 59, rowY);
            c.check(sent.isEmpty(), "a grayed-out HUD control still sent " + sent);
        } finally {
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", null);
                Mod.setField(CTL, "testReason", null);
                Mod.setField(SLF, "testSnapshot", null);
                Mod.staticCall(CC, "load");
                return null;
            });
        }
    }

    /** Puts the cursor over HUD-local (lx, ly) without clicking, and lets a few frames draw. */
    private static void clickless(Session c, double lx, double ly) {
        double[] at = c.onClient(mc -> {
            Object hud = Mod.field(HUD, "INSTANCE");
            int[] pos = (int[]) Mod.staticCall("hud.HudElementRegistry", "resolvePosition", hud);
            float scale = (Float) Mod.staticCall("hud.HudElementRegistry", "resolveScale", hud);
            double gs = (double) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
            return new double[]{(pos[0] + lx * scale) * gs, (pos[1] + ly * scale) * gs};
        });
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ctx().waitTicks(3);
    }

    // ---- 2849: the lit word across whole lines, through drift, seek, pause and resume -----------------------------

    /** Real line-only lyrics (lrclib 39157113, the first minute) and word-timed lines, as "seconds|raw text". */
    private static final String[] HIGH_FOREVER = {
            "11.54|I just wanna call you", "14.60|I just wanna say", "17.56|I just wanna love you", "20.62|You are far away",
            "23.89|Only when I see you", "26.87|Things are making sense", "30.19|I just wanna buy you",
            "32.84|In the middle of the day", "36.23|I just wanna call you", "39.34|I just wanna say",
            "42.48|I just wanna love you", "45.38|You are far away", "48.50|Only when i see you",
            "51.69|Things are making sense", "54.75|I just wanna buy you", "57.60|In the middle of the day",
            "61.75|Spend this time with me", "65.55|Cause life is short", "68.59|But we are high forever", "74.15|"};

    private static String[] wordTimed() {
        List<String> out = new ArrayList<>();
        String[] words = {"Spend", "this", "time", "with", "me", "cause", "life", "is", "short"};
        double t = 4.0;
        for (int line = 0; line < 30; line++) {
            StringBuilder b = new StringBuilder();
            double start = t;
            for (int w = 0; w < 5; w++) {
                b.append(String.format(java.util.Locale.ROOT, "<%02d:%05.2f>", (int) (t / 60), t % 60))
                        .append(words[(line + w) % words.length]).append(' ');
                t += 0.31 + 0.17 * ((line * 7 + w * 3) % 5);   // uneven, like singing
            }
            out.add(String.format(java.util.Locale.ROOT, "%.2f|%s", start, b.toString().trim()));
            t += 0.6 + 0.4 * (line % 3);   // a breath between lines
        }
        return out.toArray(new String[0]);
    }

    private static List<Object> lyricLines(String[] spec) {
        List<Object> lines = new ArrayList<>();
        for (String l : spec) {
            int bar = l.indexOf('|');
            double t = Double.parseDouble(l.substring(0, bar));
            String raw = l.substring(bar + 1);
            Object parsed = Mod.staticCall("spotify.LyricTiming", "parse", raw, t);
            lines.add(newRecord("spotify.LyricsEngine$LyricLine", t, (String) Mod.call(parsed, "text"), parsed));
        }
        return lines;
    }

    /** The word lit at {@code seconds} by the HUD's own function on {@code snap}'s lines, as line*100+word, or -1. */
    private static int litAt(Object snap, double seconds) {
        int line = (Integer) Mod.call(snap, "lineAt", seconds);
        if (line < 0) {
            return -1;
        }
        int word = (Integer) Mod.staticCall(HUD, "sungWord", snap, line, seconds);
        return line * 100 + word;
    }

    /** Runs the simulation; returns "frames|misses|worstMs|worstAt|backSteps|samples" and fills {@code samples}. */
    private static String sweep(List<Object> lines, double noiseMs, long seed, List<long[]> samples) {
        try {
            Object eng = Mod.cls(E).getDeclaredConstructor().newInstance();
            Mod.call(eng, "setFetchLyrics", false);
            Object track = Mod.staticCall("spotify.NowPlaying", "track", "Artist", "Song");
            Object paused = Mod.staticCall("spotify.NowPlaying", "paused");
            java.util.Random rnd = new java.util.Random(seed);
            long t0 = 2_000_000_000_000L;
            Spot spot = new Spot();
            spot.rate = 1.0002;
            spot.play(t0 - 300);
            long nextRefresh = t0 - 300 + 4500;
            long reportedPos = spot.refreshPos + Math.round((rnd.nextDouble() * 2 - 1) * noiseMs);
            Object timeline = null;
            int frames = 0, misses = 0, back = 0;
            double worst = 0;
            long worstAt = 0;
            int lastLit = -1;
            boolean installed = false;
            long[][] windows = {{0, 800}, {25_000, 25_800}, {40_000, 40_800}, {46_000, 46_800}, {52_000, 52_150}};
            for (long t = 0; t <= 60_000; t += 20) {
                long w = t0 + t;
                if (t == 25_000) {
                    spot.seek(w, spot.pos(w) - 8_000);
                } else if (t == 40_000) {
                    spot.pause(w);
                } else if (t == 46_000) {
                    spot.play(w);
                } else if (t == 52_000) {
                    Mod.call(eng, "nudge", 5_000L, w);
                } else if (t == 52_100) {
                    spot.seek(w, spot.pos(w) + 5_000);
                }
                if (w >= nextRefresh) {
                    spot.refresh(w);
                }
                if (spot.refreshWall == w) {
                    nextRefresh = w + 4500;
                    reportedPos = spot.refreshPos + Math.round((rnd.nextDouble() * 2 - 1) * noiseMs);
                }
                if (t % 500 == 0) {
                    timeline = newRecord("spotify.SpotifyMediaSession$Timeline", "Artist", "Song", spot.playing ? 4 : 5,
                            reportedPos, 200_000L, spot.refreshWall, w, 0);
                }
                if (t % 250 == 0) {
                    Mod.call(eng, "pollAt", spot.playing ? track : paused, timeline, w, false);
                    if (!installed) {
                        setInstanceField(eng, "syncedLyrics", List.copyOf(lines));
                        installed = true;
                    }
                }
                Object snap = Mod.call(eng, "snapshot");
                double shown = (Double) Mod.call(snap, "elapsedSeconds", w);
                double truth = spot.pos(w) / 1000.0;
                boolean inWindow = false;
                for (long[] win : windows) {
                    if (t >= win[0] && t < win[1]) {
                        inWindow = true;
                    }
                }
                int lit = litAt(snap, shown);
                if (!inWindow) {
                    frames++;
                    double err = Math.abs(shown - truth) * 1000;
                    if (err > worst) {
                        worst = err;
                        worstAt = t;
                    }
                    boolean ok = lit == litAt(snap, truth) || lit == litAt(snap, truth - 0.05) || lit == litAt(snap, truth + 0.05);
                    if (!ok) {
                        misses++;
                    }
                    if (lit >= 0 && lastLit >= 0 && lit / 100 == lastLit / 100 && lit < lastLit) {
                        back++;
                    }
                    if (samples != null && t % 1500 == 0 && lit >= 0) {
                        samples.add(new long[]{w, lit});
                    }
                }
                lastLit = lit;
            }
            if (samples != null) {
                samples.add(0, new long[]{-1, 0});
                lastEngine = eng;
            }
            return frames + "|" + misses + "|" + Math.round(worst) + "|" + worstAt + "|" + back;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object lastEngine;

    private static void wordSweep(Session c) throws Exception {
        c.check(c.onClient(mc -> Mod.has(E) && Mod.has(HUD)), "this jar has no Spotify HUD");
        c.check(c.onClient(mc -> {
            try {
                Mod.cls(HUD).getDeclaredMethod("sungWord", Mod.cls(E + "$Snapshot"), int.class, double.class);
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }), "this jar has no shared sungWord (mod before spotify-f5word-1026)");
        String[][] sets = {HIGH_FOREVER, wordTimed()};
        String[] names = {"line-only (High Forever)", "word-timed"};
        for (int k = 0; k < sets.length; k++) {
            String[] spec = sets[k];
            String clean = c.onClient(mc -> sweep(lyricLines(spec), 0, 1, null));
            String noisy = c.onClient(mc -> sweep(lyricLines(spec), 120, 7, null));
            String[] f = clean.split("\\|");
            String[] g = noisy.split("\\|");
            c.note(names[k] + ", exact readings: " + f[0] + " frames, " + f[1] + " wrong words, clock at most " + f[2]
                    + " ms off (t=" + f[3] + " ms), " + f[4] + " backward steps");
            c.note(names[k] + ", readings +-120 ms noisy: " + g[0] + " frames, " + g[1] + " wrong words, clock at most "
                    + g[2] + " ms off (t=" + g[3] + " ms), " + g[4] + " backward steps");
            c.check(Integer.parseInt(f[1]) == 0, names[k] + ": " + f[1] + " frames lit a word more than 50 ms away from the song");
            c.check(Integer.parseInt(f[2]) <= 50, names[k] + ": the clock was " + f[2] + " ms off");
            c.check(Integer.parseInt(f[4]) == 0, names[k] + ": the lit word stepped back " + f[4] + " times");
            c.check(Integer.parseInt(g[4]) == 0, names[k] + " with noisy readings: the lit word stepped back " + g[4] + " times");
        }

        // In game: the HUD and the F5 line light that word at sampled frames of the word-timed run.
        List<long[]> samples = new ArrayList<>();
        String[] spec = wordTimed();
        c.onClient(mc -> sweep(lyricLines(spec), 0, 1, samples));
        Object snap = c.onClient(mc -> Mod.call(lastEngine, "snapshot"));
        try (Settings st = new Settings(c).with(TAGC, "LyricsOverHead", true).with(TAGC, "HighlightWordInF5", true)
                .with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true).with(HC, "WordHighlight", true)) {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", snap);
                return null;
            });
            HxCosmeticNameCases.look(c, 0f, 0f);
            HxCosmeticNameCases.camera(c, CameraType.THIRD_PERSON_BACK);
            int checked = 0;
            // The end state of the engine is playing after the nudge: sample its last 8 s, where its snapshot holds.
            long endWall = samples.get(samples.size() - 1)[0];
            for (long[] sm : samples) {
                if (sm[0] < endWall - 7_000) {
                    continue;
                }
                long at = sm[0];
                int want = c.onClient(mc -> {
                    double secs = (Double) Mod.call(snap, "elapsedSeconds", at);
                    return litAt(snap, secs) % 100;
                });
                c.onClient(mc -> {
                    Mod.setField(SLF, "testNowMs", at);
                    return null;
                });
                c.ctx().waitTicks(3);
                int[] w = words(c);
                c.note("frame at +" + (at - endWall) + " ms: expected word " + want + ", HUD " + w[0] + ", F5 " + w[1]);
                c.check(w[0] == want && w[1] == want, "frame at +" + (at - endWall) + " ms: expected word " + want
                        + ", HUD lit " + w[0] + ", F5 lit " + w[1]);
                checked++;
            }
            c.check(checked >= 3, "too few in-game frames checked: " + checked);
        } finally {
            c.onClient(mc -> {
                Mod.setField(SLF, "testSnapshot", null);
                Mod.setField(SLF, "testNowMs", 0L);
                return null;
            });
            HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        }
    }

    // ---- 2850: Kugou word-timed lyrics ----------------------------------------------------------------------------

    private static final String KRC = String.join("\n",
            "[ti:Testsong]", "[ar:Testartist]", "[offset:0]",
            "[0,1500]<0,500,0>Testsong <500,500,0>- <1000,500,0>Testartist",
            "[1600,2000]<0,400,0>Lyrics <400,400,0>by: <800,400,0>Some <1200,400,0>One",
            "[5000,3000]<0,300,0>Hold <300,250,0>on <550,200,0>to<750,250,0>night <1000,400,0>we <1400,500,0>dance",
            "[9000,2500]<0,350,0>Under <350,300,0>the <650,450,0>moon <1100,600,0>again",
            "[12500,3000]<0,200,0>Every <200,300,0>single <500,250,0>time <750,700,0>forever");

    /** As Kugou's download sends it: base64 of "krc1" + the zlib-compressed text XORed with the KRC key. */
    private static String encodeKrc(String text) {
        byte[] key = {64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, (byte) 206, (byte) 210, 110, 105};
        java.util.zip.Deflater d = new java.util.zip.Deflater();
        d.setInput(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        d.finish();
        byte[] buf = new byte[65536];
        int n = d.deflate(buf);
        d.end();
        byte[] out = new byte[4 + n];
        out[0] = 'k';
        out[1] = 'r';
        out[2] = 'c';
        out[3] = '1';
        for (int i = 0; i < n; i++) {
            out[4 + i] = (byte) (buf[i] ^ key[i % key.length]);
        }
        return java.util.Base64.getEncoder().encodeToString(out);
    }

    private static final String SEARCH = "{\"status\":200,\"candidates\":["
            + "{\"id\":\"1\",\"accesskey\":\"A1\",\"singer\":\"Testartist\",\"song\":\"Testsong (Sped Up)\",\"duration\":180000},"
            + "{\"id\":\"2\",\"accesskey\":\"A2\",\"singer\":\"Someone Else\",\"song\":\"Testsong\",\"duration\":200500},"
            + "{\"id\":\"3\",\"accesskey\":\"A3\",\"singer\":\"Testartist\",\"song\":\"Testsong\",\"duration\":203500},"
            + "{\"id\":\"4\",\"accesskey\":\"A4\",\"singer\":\"Testartist, Guest\",\"song\":\"Testsong - Remastered 2011\",\"duration\":201000}]}";

    private static void kugouWords(Session c) throws Exception {
        String K = "spotify.KugouLyrics";
        c.check(c.onClient(mc -> Mod.has(K)), "this jar has no Kugou word-timed lyrics (mod before spotify-words-1027)");
        // decode
        String decoded = c.onClient(mc -> (String) Mod.staticCall(K, "decode", encodeKrc(KRC)));
        c.check(KRC.equals(decoded), "the KRC did not decode back to its text: " + decoded);
        // parse
        String parsed = c.onClient(mc -> {
            List<?> lines = (List<?>) Mod.staticCall(K, "parse", KRC);
            StringBuilder b = new StringBuilder();
            for (Object l : lines) {
                Object p = Mod.call(l, "parsed");
                double[] st = (double[]) Mod.call(p, "wordStarts");
                b.append(Mod.call(l, "timeSeconds")).append(':').append(Mod.call(l, "text")).append('@');
                for (double v : st) {
                    b.append(String.format(java.util.Locale.ROOT, "%.2f,", v));
                }
                b.append(" | ");
            }
            return b.toString();
        });
        c.note("parsed: " + parsed);
        c.check(parsed.startsWith("5.0:Hold on tonight we dance@5.00,5.30,5.55,6.00,6.40,"),
                "credits not dropped, or the syllables 'to'+'night' not joined at 5.55: " + parsed);
        c.check(parsed.contains("12.5:Every single time forever@12.50,12.70,13.00,13.25,"), "the last line is wrong: " + parsed);
        // search pick
        String pick = c.onClient(mc -> {
            Object h = Mod.staticCall(K, "pick", SEARCH, "Testartist", "Testsong", 200.4);
            return h == null ? "none" : (String) Mod.call(h, "id");
        });
        c.note("search pick for 200.4 s: id " + pick);
        c.check("4".equals(pick), "the search pick was id " + pick + ", not 4 (same song, 0.6 s off)");
        String none = c.onClient(mc -> {
            Object h = Mod.staticCall(K, "pick", SEARCH, "Testartist", "Testsong", 195.0);
            return h == null ? "none" : (String) Mod.call(h, "id");
        });
        c.check("none".equals(none), "a listing more than 2 s off was picked: " + none);

        // through the engine, with a fake Kugou
        List<String> asked = new CopyOnWriteArrayList<>();
        String body = "{\"status\":200,\"content\":\"" + encodeKrc(KRC) + "\"}";
        java.util.function.Function<String, String> fake = url -> {
            asked.add(url.replaceAll("\\?.*", ""));
            return url.contains("/search") ? SEARCH : url.contains("/download") ? body : null;
        };
        try (Settings st = new Settings(c).with(HC, "WordTimedLyrics", true)) {
            Object eng = engineWithKugou(c, fake, 201.0);
            c.waitUntil("word-timed lines installed", mc -> timedLines(eng) > 0, 100);
            c.note("Kugou asked: " + asked + "; timed lines " + c.onClient(mc -> timedLines(eng)));
            c.check(asked.size() == 2, "Kugou was not asked exactly search + download: " + asked);
            Object snap = c.onClient(mc -> Mod.call(eng, "snapshot"));
            // HUD and F5 against the true word: 30 ms after each word start
            double[] truth = {5.03, 5.33, 5.58, 6.03, 6.43, 9.03, 9.38, 9.68, 10.13};
            int[] want = {0, 1, 2, 3, 4, 0, 1, 2, 3};
            try (Settings f5 = new Settings(c).with(TAGC, "LyricsOverHead", true).with(TAGC, "HighlightWordInF5", true)
                    .with(HC, "HudEnabled", true).with(HC, "ShowLyrics", true).with(HC, "WordHighlight", true)) {
                long base = System.currentTimeMillis();
                Object frozen = c.onClient(mc -> newRecord("spotify.LyricsEngine$Snapshot",
                        Mod.enumValue("spotify.NowPlaying$Kind", "TRACK"), "Testartist", "Testsong", 0L, base, 201.0,
                        Mod.call(snap, "lines"), true, false, 0.0, true));
                c.onClient(mc -> {
                    Mod.setField(SLF, "testSnapshot", frozen);
                    return null;
                });
                HxCosmeticNameCases.look(c, 0f, 0f);
                HxCosmeticNameCases.camera(c, CameraType.THIRD_PERSON_BACK);
                for (int i = 0; i < truth.length; i++) {
                    freeze(c, base + Math.round(truth[i] * 1000));
                    int[] w = words(c);
                    c.note(truth[i] + " s: true word " + want[i] + ", HUD " + w[0] + ", F5 " + w[1]);
                    c.check(w[0] == want[i] && w[1] == want[i], "at " + truth[i] + " s the true word is " + want[i]
                            + ", HUD lit " + w[0] + ", F5 lit " + w[1]);
                }
            } finally {
                c.onClient(mc -> {
                    Mod.setField(SLF, "testSnapshot", null);
                    Mod.setField(SLF, "testNowMs", 0L);
                    return null;
                });
                HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
            }

            // Kugou down: quietly stays on line times.
            asked.clear();
            Object down = engineWithKugou(c, url -> {
                asked.add(url);
                return null;
            }, 201.0);
            c.ctx().waitTicks(40);
            c.check(timedLines(down) == 0 && !asked.isEmpty(), "with Kugou down: timed lines " + timedLines(down) + ", asked " + asked.size());
            // Off: Kugou is never asked.
            c.onClient(mc -> {
                Mod.set(HC, "setWordTimedLyrics", false);
                return null;
            });
            asked.clear();
            Object off = engineWithKugou(c, url -> {
                asked.add(url);
                return SEARCH;
            }, 201.0);
            c.ctx().waitTicks(40);
            c.check(asked.isEmpty() && timedLines(off) == 0, "with Word-Timed Lyrics off Kugou was asked: " + asked);
        } finally {
            c.onClient(mc -> {
                Mod.setField(K, "testResponder", null);
                return null;
            });
        }
    }

    /** A fresh engine playing "Testsong" with Spotify's length known; the per-track cache is cleared so it asks. */
    private static Object engineWithKugou(Session c, java.util.function.Function<String, String> responder, double seconds) {
        return c.onClient(mc -> {
            try {
                Mod.setField("spotify.KugouLyrics", "testResponder", responder);
                Object eng = Mod.cls(E).getDeclaredConstructor().newInstance();
                Mod.call(eng, "setFetchLyrics", true);
                String artist = "Testartist";
                Object track = Mod.staticCall("spotify.NowPlaying", "track", artist, "Testsong");
                long now = System.currentTimeMillis();
                Object tl = newRecord("spotify.SpotifyMediaSession$Timeline", artist, "Testsong", 4, 1000L,
                        Math.round(seconds * 1000), now, now, 0);
                // clear the per-track cache so every engine here asks
                java.util.Map<?, ?> cache = (java.util.Map<?, ?>) Mod.field(E, "WORD_CACHE");
                synchronized (cache) {
                    cache.clear();
                }
                Mod.call(eng, "pollAt", track, tl, now, false);
                return eng;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static int timedLines(Object eng) {
        Object snap = Mod.call(eng, "snapshot");
        int n = 0;
        for (Object l : (List<?>) Mod.call(snap, "lines")) {
            if ((Boolean) Mod.call(Mod.call(l, "parsed"), "timed")) {
                n++;
            }
        }
        return n;
    }

    // ---- 2854: a source's pre-starred words never replace real ones (spot-censor-1214) ----------------------------

    private static final String STARRED_KRC = String.join("\n",
            "[5000,3000]<0,300,0>Hold <300,250,0>that <550,200,0>sh*t <750,250,0>tonight",
            "[9000,3000]<0,300,0>Under <300,300,0>the <600,300,0>d**n <900,300,0>moon <1500,300,0>my <1800,300,0>b**ch <2100,300,0>again",
            "[12500,3000]<0,300,0>Every <300,300,0>a** <600,300,0>time <900,300,0>f**king <1200,300,0>forever",
            "[16000,3000]<0,300,0>Some <300,300,0>z**q <600,300,0>word <900,300,0>here");

    private static final String CLEAN_LRC = String.join("\n", "[00:05.00]Hold that shit tonight", "[00:09.00]Under the damn moon",
            "[00:10.50]my bitch again", "[00:12.50]Every ass time fuckin' forever", "[00:16.00]completely different text now");

    private static final String STARRED_LRC = String.join("\n", "[00:05.00]Hold that sh*t tonight", "[00:09.00]Under the d**n moon",
            "[00:10.50]my b**ch again", "[00:12.50]Every a** time f**king forever", "[00:16.00]Some z**q word here");

    private static String listings(String... lrc) {
        com.google.gson.JsonArray all = new com.google.gson.JsonArray();
        for (String l : lrc) {
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("artistName", "Testartist");
            o.addProperty("trackName", "Testsong");
            o.addProperty("duration", 201.0);
            o.addProperty("syncedLyrics", l);
            all.add(o);
        }
        return all.toString();
    }

    private static List<String> lineTexts(Object eng) {
        List<String> out = new java.util.ArrayList<>();
        for (Object l : (List<?>) Mod.call(Mod.call(eng, "snapshot"), "lines")) {
            out.add((String) Mod.call(l, "text"));
        }
        return out;
    }

    private static void starred(Session c, boolean wordTimed, String lrclib, List<String> want, int timed, String what)
            throws Exception {
        java.util.function.Function<String, String> lrc = url -> lrclib;
        c.onClient(mc -> {
            Mod.set(HC, "setWordTimedLyrics", wordTimed);
            Mod.setField(E, "testLrclib", lrc);
            java.util.Map<?, ?> cache = (java.util.Map<?, ?>) Mod.field(E, "FETCH_CACHE");
            synchronized (cache) {
                cache.clear();
            }
            return null;
        });
        String body = "{\"status\":200,\"content\":\"" + encodeKrc(STARRED_KRC) + "\"}";
        Object eng = engineWithKugou(c, url -> url.contains("/search") ? SEARCH : url.contains("/download") ? body : null, 201.0);
        c.ctx().waitTicks(60);
        List<String> got = c.onClient(mc -> lineTexts(eng));
        int n = c.onClient(mc -> timedLines(eng));
        c.note(what + ": " + got + " (" + n + " word-timed)");
        c.check(want.equals(got), what + ": lines were " + got + ", not " + want);
        c.check(n == timed, what + ": " + n + " word-timed lines, not " + timed);
    }

    private static void starredWords(Session c) throws Exception {
        try (Settings st = new Settings(c).with(HC, "WordTimedLyrics", true)) {
            starred(c, true, listings(CLEAN_LRC), List.of("Hold that shit tonight", "Under the damn moon my bitch again",
                    "Every ass time fucking forever", "completely different text now"), 3, "starred word times, clean lines");
            starred(c, true, listings(STARRED_LRC), List.of("Hold that sh*t tonight", "Under the d**n moon my b**ch again",
                    "Every a** time f**king forever", "Some z**q word here"), 4, "every source starred");
            starred(c, false, listings(STARRED_LRC, CLEAN_LRC), List.of("Hold that shit tonight", "Under the damn moon",
                    "my bitch again", "Every ass time fucking forever",
                    "completely different text now"), 0, "a starred listing beside a clean one");
        } finally {
            c.onClient(mc -> {
                Mod.setField("spotify.KugouLyrics", "testResponder", null);
                Mod.setField(E, "testLrclib", null);
                return null;
            });
        }
    }

    // ---- 2845: Share My Song is supporters only -------------------------------------------------------------

    private static void share(Session c) throws Exception {
        c.check(has(c), "this jar has no supporter-only Share My Song (mod before spotify-controls-1026)");
        List<String> handed = new CopyOnWriteArrayList<>();
        BiPredicate<String, JsonElement> sink = (key, value) -> handed.add(key + " " + value);
        UUID self = c.onClient(mc -> mc.player.getUUID());
        Object savedMap = c.onClient(mc -> Mod.field(SF, "byUuid"));
        try (Settings s = new Settings(c).with(TAGC, "ShareSong", true).with(MUC, "Share", true)) {
            c.onClient(mc -> {
                Mod.setField(CTL, "testSink", (Consumer<String>) x -> { });   // the tab never starts the real reader
                Mod.setField(SF, "byUuid", java.util.Map.of());
                Mod.setField(SH, "testNowPlaying", Mod.staticCall("spotify.NowPlaying", "track", "Artist", "Title"));
                Mod.setField(SH, "testSender", sink);
                return null;
            });
            c.ctx().waitTicks(30);
            Object own = c.onClient(mc -> Mod.staticCall(SH, "ownTag"));
            String block = c.onClient(mc -> (String) Mod.field(SH, "lastBlock"));
            c.note("non-supporter with Share My Song forced on: handed " + handed + ", blocked by '" + block
                    + "', own tag " + own);
            c.check(handed.isEmpty(), "a non-supporter's song was handed to the relay: " + handed);
            c.check(own == null, "a non-supporter has an own song line");
            List<AbstractWidget> w = buildTab(c);
            AbstractWidget row = find(w, "Share My Song");
            String h = hover(c, row);
            c.check(h != null && h.startsWith("Supporters only"), "the Share My Song hover does not say Supporters only: " + h);
            c.onClient(mc -> {
                Mod.set(TAGC, "setShareSong", false);
                return null;
            });
            w = buildTab(c);
            AbstractWidget off = find(w, "Share My Song");
            c.check(!off.active, "a non-supporter's Share My Song row is not grayed out");
            c.onClient(mc -> Mod.call(off, "press"));
            boolean turnedOn = c.onClient(mc -> (Boolean) Mod.get(TAGC, "isShareSong"));
            c.check(!turnedOn, "a non-supporter turned Share My Song on");

            // In the supporter list: the row is live and the song goes out.
            String list = "[{\"uuid\":\"" + self + "\",\"name\":\"\",\"scale\":1}]";
            c.onClient(mc -> {
                Mod.staticCall(SF, "apply", 10,
                        Mod.staticCall("supporters.SupportersFetcher", "parseSupporters", JsonParser.parseString(list)), false);
                Mod.set(TAGC, "setShareSong", true);
                return null;
            });
            c.waitUntil("a play packet handed over", mc -> !handed.isEmpty(), 60);
            c.note("supporter: " + handed);
            c.check(handed.get(0).startsWith("np.v1 {\"state\":\"play\""), "the supporter's packet is not a play packet: " + handed);
            w = buildTab(c);
            c.check(find(w, "Share My Song").active, "a supporter's Share My Song row is grayed out");
        } finally {
            c.onClient(mc -> {
                Mod.setField(SF, "byUuid", savedMap);
                Mod.setField(CTL, "testSink", null);
                Mod.setField(SH, "testSender", null);
                Mod.setField(SH, "testNowPlaying", null);
                return null;
            });
        }
    }
}
