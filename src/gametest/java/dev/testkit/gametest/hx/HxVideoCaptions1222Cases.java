package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * lyrics-video-subs-1222 (killer560 12-22: "why can it not find lyrics for this video? it cannot find subtitles or
 * anything?"). Video Captions: when the lyric databases have nothing, the video is found by its title and channel and its
 * captions become the lyric lines. A server in this JVM stands in for the site ({@code killer560.net.youtube}), lrclib is
 * the engine's own stub and Kugou is off, so nothing real is contacted; only the -live case, registered with
 * TESTKIT_REAL_NET=1 alone, asks the real site.
 */
final class HxVideoCaptions1222Cases {

    private static final String E = "spotify.LyricsEngine";
    private static final String V = "spotify.VideoCaptions";
    private static final String HC = "spotify.SpotifyHudConfig";
    private static final String HUD = "spotify.SpotifyHud";
    private static final String PROP = "killer560.net.youtube";

    private static final String ARTIST = "Skeppy";
    private static final String TITLE = "Meet My Girlfriend";
    /** What Windows reports for his video (the site lists 8:08 and says 487). */
    private static final double SECONDS = 487.4;

    private HxVideoCaptions1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-video-captions-show", HxVideoCaptions1222Cases::show);
        s.test("1222-hx-video-captions-strict", HxVideoCaptions1222Cases::strict);
        s.test("1222-hx-video-captions-fail", HxVideoCaptions1222Cases::fail);
        s.test("1222-hx-video-captions-off", HxVideoCaptions1222Cases::off);
        if ("1".equals(System.getenv("TESTKIT_REAL_NET"))) {
            s.test("1222-hx-video-captions-live", HxVideoCaptions1222Cases::live);
        }
    }

    // ---- show: captions only when the lyric lookup came back empty, what is sent, and the clock -------------------

    private static void show(Session c) throws Exception {
        if (!ready(c)) return;
        AtomicInteger lrclib = new AtomicInteger();
        String listing = "[{\"trackName\":\"Never Gonna Give You Up\",\"artistName\":\"Rick Astley\",\"duration\":213,"
                + "\"syncedLyrics\":\"[00:01.00] We're no strangers to love\\n[00:05.00] You know the rules\"}]";
        try (Site site = new Site(); HxKit.Settings st = new HxKit.Settings(c).with(HC, "HudEnabled", true)
                .with(HC, "VideoCaptions", true).with(HC, "WordTimedLyrics", false)) {
            reset(c, u -> {
                lrclib.incrementAndGet();
                return u.contains("Never") ? listing : "[]";
            });
            // His screenshot: two uploads share the title and channel, only the length tells them apart.
            site.rows = new String[][] {{"AAAAAAAAAAA", TITLE, ARTIST, "13:39"}, {"zzzzzzzzzzz", "Something Else", "Other", "8:08"},
                    {"BBBBBBBBBBB", TITLE, ARTIST, "8:08"}};
            site.videos.put("BBBBBBBBBBB", new Video("OK", TITLE, ARTIST, "487", tracks("BBBBBBBBBBB", "de:asr", "en:asr", "en:")));
            site.captionFile = events("500,2500,So this is\\nmy girlfriend", "3000,2000,my girlfriend\\nsay hello",
                    "5000,2000,>> Hello &amp; welcome", "60000,3000,One minute in", "63000,2000,One minute in");

            long t0 = System.currentTimeMillis();
            Object eng = play(c, ARTIST, TITLE, SECONDS, 1000, t0);
            c.check(settled(c, eng), "the lookups never answered");
            List<String> lines = lines(c, eng);
            c.note("(a) lrclib asked " + lrclib.get() + " time(s), answered with no lyrics; lines " + lines);
            c.check(lrclib.get() > 0, "lrclib was never asked (nothing acted)");
            // Rows joined, the rolled-up row dropped, the speaker mark gone, an empty line over the 53 s of silence,
            // the same words said again kept, and an empty line when the last caption leaves.
            c.check(lines.equals(List.of("0.50|So this is my girlfriend", "3.00|say hello", "5.00|Hello & welcome", "7.00|",
                    "60.00|One minute in", "63.00|One minute in", "65.00|")), "the captions did not become these lines: " + lines);
            Object snap = c.onClient(mc -> Mod.call(eng, "snapshot"));
            c.check(!(Boolean) Mod.call(snap, "versionMismatch"), "captions were shown as another version's lyrics");

            // (b) what left the client: the title and channel as search words, the found id, the written English track
            c.note("(b) requests: " + site.requests);
            c.check(site.requests.size() == 3, "expected search, caption list, caption file; got " + site.requests);
            if (site.requests.size() == 3) {
                JsonObject search = site.body(0);
                JsonObject list = site.body(1);
                c.check(site.requests.get(0).startsWith("POST /youtubei/v1/search?") && "Meet My Girlfriend Skeppy"
                        .equals(search.get("query").getAsString()), "the search did not ask for the title and channel");
                c.check(new TreeSet<>(search.keySet()).equals(new TreeSet<>(List.of("context", "params", "query")))
                        && new TreeSet<>(search.getAsJsonObject("context").getAsJsonObject("client").keySet())
                        .equals(new TreeSet<>(List.of("clientName", "clientVersion"))), "the search sent more than its words: " + search);
                c.check(!site.requests.get(0).contains("487") && !site.requests.get(1).contains("487"),
                        "the length left the client");
                c.check(site.requests.get(1).startsWith("POST /youtubei/v1/player?") && "BBBBBBBBBBB".equals(
                        list.get("videoId").getAsString()) && new TreeSet<>(list.keySet()).equals(new TreeSet<>(List.of("context", "videoId"))),
                        "the caption list was not asked for the 8:08 upload alone: " + list);
                String file = site.requests.get(2);
                c.check(file.startsWith("GET /api/timedtext?") && file.contains("lang=en") && !file.contains("kind=asr")
                        && file.contains("fmt=json3") && !file.contains("srv3"), "not the written English captions as json3: " + file);
            }
            String sent = String.join(",", new TreeSet<>(site.headers));
            c.note("(b) header names sent: " + sent);
            c.check(!sent.contains("cookie") && !sent.contains("authorization"), "a cookie or a login was sent: " + sent);

            // (c) the lines follow the position clock: playing on, a seek, a pause, a resume
            String at1 = lineAt(c, eng, t0);
            String at35 = lineAt(c, eng, t0 + 2500);
            poll(c, eng, ARTIST, TITLE, SECONDS, 4, 60_500, t0 + 3000);
            String seek = lineAt(c, eng, t0 + 3000);
            poll(c, eng, ARTIST, TITLE, SECONDS, 5, 61_000, t0 + 3500);
            String paused = lineAt(c, eng, t0 + 30_000);
            Object pausedSnap = c.onClient(mc -> Mod.call(eng, "snapshot"));
            poll(c, eng, ARTIST, TITLE, SECONDS, 4, 61_000, t0 + 40_000);
            String resumed = lineAt(c, eng, t0 + 42_500);
            c.note("(c) 1.0 s '" + at1 + "', 3.5 s '" + at35 + "', seek to 60.5 s '" + seek + "', paused 26.5 s at 61 s '" + paused
                    + "', resumed +2.5 s '" + resumed + "'");
            c.check(at1.equals("0|So this is my girlfriend") && at35.equals("1|say hello"), "the line did not advance with the clock");
            c.check(seek.equals("4|One minute in"), "a seek to 60.5 s did not move the line: " + seek);
            c.check(paused.equals("4|One minute in") && (Long) Mod.call(pausedSnap, "playingSinceMs") == 0L,
                    "the line ran on through a pause: " + paused);
            c.check(resumed.equals("5|One minute in"), "the line did not go on after the resume: " + resumed);
            String chat = c.onClient(mc -> (String) Mod.call(eng, "getCurrentLyric"));
            c.check(chat.isEmpty(), "a caption line was handed to chat: '" + chat + "'");

            // (d) a track lrclib has lyrics for: its lyrics show and the site is not asked at all
            int before = site.requests.size();
            long t1 = System.currentTimeMillis();
            Object song = play(c, "Rick Astley", "Never Gonna Give You Up", 213.0, 2000, t1);
            c.check(settled(c, song), "the song's lookup never answered");
            c.ctx().waitTicks(40);
            poll(c, song, "Rick Astley", "Never Gonna Give You Up", 213.0, 4, 2500, t1 + 500);
            List<String> lyric = lines(c, song);
            String songChat = c.onClient(mc -> (String) Mod.call(song, "getCurrentLyric"));
            c.note("(d) with lyrics: lines " + lyric + ", site requests " + (site.requests.size() - before) + ", chat line '" + songChat + "'");
            c.check(lyric.equals(List.of("1.00|We're no strangers to love", "5.00|You know the rules")), "the song's lyrics were not used: " + lyric);
            c.check(site.requests.size() == before, "the site was asked although lyrics were found: " + site.requests);
            c.check(songChat.equals("We're no strangers to love"), "lyric lines no longer reach chat: '" + songChat + "'");
        } finally {
            reset(c, null);
        }
    }

    // ---- strict: another video's captions are never used ------------------------------------------------------------

    private static void strict(Session c) throws Exception {
        if (!ready(c)) return;
        try (Site site = new Site(); HxKit.Settings st = new HxKit.Settings(c).with(HC, "HudEnabled", true)
                .with(HC, "VideoCaptions", true).with(HC, "WordTimedLyrics", false)) {
            reset(c, u -> "[]");
            site.captionFile = events("1000,2000,Wrong video");

            // (a) the same title and channel at another length (his screenshot's 13:39 upload): not even opened
            site.rows = new String[][] {{"AAAAAAAAAAA", TITLE, ARTIST, "13:39"}};
            site.videos.put("AAAAAAAAAAA", new Video("OK", TITLE, ARTIST, "819", tracks("AAAAAAAAAAA", "en:")));
            String a = outcome(c, site, ARTIST, TITLE, SECONDS);
            c.note("(a) 13:39 upload for an 8:07 video: " + a);
            c.check(a.equals("lines 0, requests [search], hud 'No lyrics or captions found'"), "a longer upload's captions were not refused: " + a);

            // (b) the search row rounds to the right length, the video's own details say 8 s more: refused there
            site.rows = new String[][] {{"BBBBBBBBBBB", "Second Video", ARTIST, "8:08"}};
            site.videos.put("BBBBBBBBBBB", new Video("OK", "Second Video", ARTIST, "495", tracks("BBBBBBBBBBB", "en:")));
            String b = outcome(c, site, ARTIST, "Second Video", SECONDS);
            c.note("(b) details 8 s longer: " + b);
            c.check(b.equals("lines 0, requests [search, player], hud 'No lyrics or captions found'"), "the video's own length was not checked: " + b);

            // (c) another channel, and another title, at the right length
            site.rows = new String[][] {{"CCCCCCCCCCC", "Third Video", "Skeppy Clips", "8:07"}, {"DDDDDDDDDDD", "Third Video 2", ARTIST, "8:07"}};
            site.videos.put("CCCCCCCCCCC", new Video("OK", "Third Video", "Skeppy Clips", "487", tracks("CCCCCCCCCCC", "en:")));
            site.videos.put("DDDDDDDDDDD", new Video("OK", "Third Video 2", ARTIST, "487", tracks("DDDDDDDDDDD", "en:")));
            String ch = outcome(c, site, ARTIST, "Third Video", SECONDS);
            c.note("(c) another channel and another title: " + ch);
            c.check(ch.equals("lines 0, requests [search], hud 'No lyrics or captions found'"), "another channel's or title's captions were not refused: " + ch);

            // (d) a refused video is remembered: playing it again asks nothing
            site.rows = new String[][] {{"AAAAAAAAAAA", TITLE, ARTIST, "13:39"}};
            String again = outcome(c, site, ARTIST, TITLE, SECONDS);
            c.note("(d) the 8:07 video again: " + again);
            c.check(again.startsWith("lines 0, requests [],"), "a miss was asked again: " + again);

            // (e) control: the same video apart from capitals and punctuation is accepted, with the automatic
            // captions' word times
            site.rows = new String[][] {{"EEEEEEEEEEE", "Fifth: Video!", "SKEPPY", "8:08"}};
            site.videos.put("EEEEEEEEEEE", new Video("OK", "Fifth: Video!", "SKEPPY", "487", tracks("EEEEEEEEEEE", "en:asr")));
            site.captionFile = "{\"wireMagic\":\"pb3\",\"events\":[{\"tStartMs\":0,\"dDurationMs\":900000,\"id\":1,\"wpWinPosId\":1},"
                    + "{\"tStartMs\":180,\"dDurationMs\":4839,\"wWinId\":1,\"segs\":[{\"utf8\":\"Hello.\"},{\"utf8\":\" Okay,\",\"tOffsetMs\":639},"
                    + "{\"utf8\":\" this\",\"tOffsetMs\":1200}]},{\"tStartMs\":2400,\"dDurationMs\":2619,\"wWinId\":1,\"aAppend\":1,"
                    + "\"segs\":[{\"utf8\":\"\\n\"}]},{\"tStartMs\":2410,\"dDurationMs\":5000,\"wWinId\":1,\"segs\":[{\"utf8\":\"is\"},"
                    + "{\"utf8\":\" my\",\"tOffsetMs\":300},{\"utf8\":\" girlfriend\",\"tOffsetMs\":700}]}]}";
            int before = site.requests.size();
            Object eng = play(c, ARTIST, "Fifth Video", SECONDS, 1000, System.currentTimeMillis());
            c.check(settled(c, eng), "the control's lookups never answered");
            List<String> lines = lines(c, eng);
            String words = c.onClient(mc -> {
                StringBuilder out = new StringBuilder();
                for (Object l : (List<?>) Mod.call(Mod.call(eng, "snapshot"), "lines")) {
                    double[] starts = (double[]) Mod.call(Mod.call(l, "parsed"), "wordStarts");
                    if (starts != null) {
                        for (double s : starts) out.append(String.format(Locale.ROOT, "%.3f ", s));
                    }
                    out.append("| ");
                }
                return out.toString().trim();
            });
            c.note("(e) control: lines " + lines + ", word starts " + words + ", requests " + site.kinds(before));
            c.check(lines.equals(List.of("0.18|Hello. Okay, this", "2.41|is my girlfriend", "7.41|")), "the matching video's captions were not used: " + lines);
            c.check(words.equals("0.180 0.819 1.380 | 2.410 2.710 3.110 | |"), "the automatic captions' word times were lost: " + words);
            c.check(site.kinds(before).equals("[search, player, file]"), "unexpected requests for the control: " + site.kinds(before));
        } finally {
            reset(c, null);
        }
    }

    // ---- fail: a lookup that fails leaves the plain line and is not asked again ----------------------------------------

    private static void fail(Session c) throws Exception {
        if (!ready(c)) return;
        try (Site site = new Site(); HxKit.Settings st = new HxKit.Settings(c).with(HC, "HudEnabled", true)
                .with(HC, "VideoCaptions", true).with(HC, "WordTimedLyrics", false)) {
            reset(c, u -> "[]");
            site.captionFile = events("1000,2000,Fine");

            // (a) the search answers HTTP 500
            site.searchStatus = 500;
            int before = site.requests.size();
            long t0 = System.currentTimeMillis();
            Object eng = play(c, ARTIST, "Broken One", 300.0, 1000, t0);
            c.check(settled(c, eng), "a failed lookup left the HUD looking forever");
            String a = describe(c, site, eng, before);
            c.note("(a) search HTTP 500: " + a);
            c.check(a.equals("lines 0, requests [search], hud 'No lyrics or captions found'"), "a failed search did not leave the plain line: " + a);

            // (b) not again on later polls, (c) nor when the video is played again
            for (int i = 1; i <= 40; i++) {
                poll(c, eng, ARTIST, "Broken One", 300.0, 4, 1000 + i * 250L, t0 + i * 250L);
                if (i % 10 == 0) c.ctx().waitTicks(5);
            }
            c.ctx().waitTicks(20);
            c.note("(b) after 40 more polls: requests " + site.kinds(before));
            c.check(site.requests.size() == before + 1, "a failed lookup was asked again on later polls: " + site.kinds(before));
            String replay = outcome(c, site, ARTIST, "Broken One", 300.0);
            c.note("(c) played again: " + replay);
            c.check(replay.startsWith("lines 0, requests [],"), "a failed lookup was asked again on a replay: " + replay);

            // (d) the caption list is refused by both app clients: each asked once, in order
            site.searchStatus = 200;
            site.rows = new String[][] {{"FFFFFFFFFFF", "Broken Two", ARTIST, "5:00"}};
            site.videos.put("FFFFFFFFFFF", new Video("LOGIN_REQUIRED", "Broken Two", ARTIST, "300", tracks("FFFFFFFFFFF", "en:")));
            before = site.requests.size();
            String d = outcome(c, site, ARTIST, "Broken Two", 300.0);
            String clients = site.requests.size() < before + 3 ? "?" : site.body(before + 1).getAsJsonObject("context")
                    .getAsJsonObject("client").get("clientName").getAsString() + "," + site.body(before + 2).getAsJsonObject("context")
                    .getAsJsonObject("client").get("clientName").getAsString();
            c.note("(d) caption list refused: " + d + ", clients " + clients);
            c.check(d.equals("lines 0, requests [search, player, player], hud 'No lyrics or captions found'") && clients.equals("ANDROID,IOS"),
                    "a refused caption list was not tried once per client: " + d + " " + clients);

            // (e) caption addresses that need a token are not opened
            site.rows = new String[][] {{"GGGGGGGGGGG", "Broken Three", ARTIST, "5:00"}};
            site.videos.put("GGGGGGGGGGG", new Video("OK", "Broken Three", ARTIST, "300", tracks("GGGGGGGGGGG", "en:xpe")));
            String e = outcome(c, site, ARTIST, "Broken Three", 300.0);
            c.note("(e) token-only caption address: " + e);
            c.check(e.equals("lines 0, requests [search, player, player], hud 'No lyrics or captions found'"), "a token-only caption file was asked for: " + e);

            // (f) three failures in a row: the next video is not looked up at all, though the site is fine again
            site.rows = new String[][] {{"HHHHHHHHHHH", "Fine Four", ARTIST, "5:00"}};
            site.videos.put("HHHHHHHHHHH", new Video("OK", "Fine Four", ARTIST, "300", tracks("HHHHHHHHHHH", "en:")));
            String f = outcome(c, site, ARTIST, "Fine Four", 300.0);
            long rest = c.onClient(mc -> (Long) Mod.field(V, "restUntilMs")) - System.currentTimeMillis();
            c.note("(f) after three failures: " + f + ", resting another " + rest / 60_000 + " min");
            c.check(f.startsWith("lines 0, requests [],") && rest > 25 * 60_000L, "the lookups did not rest after three failures: " + f + " rest " + rest);

            // (g) control: once the rest is over the same video's captions are found
            c.onClient(mc -> {
                Map<?, ?> cache = (Map<?, ?>) Mod.field(V, "CACHE");
                synchronized (cache) {
                    cache.clear();
                    Mod.setField(V, "restUntilMs", 0L);
                }
                return null;
            });
            String g = outcome(c, site, ARTIST, "Fine Four", 300.0);
            c.note("(g) control after the rest: " + g);
            c.check(g.startsWith("lines 2, requests [search, player, file]"), "the healthy site's captions were not found: " + g);
        } finally {
            reset(c, null);
        }
    }

    // ---- off: the switch, its parent, the saved value, the menu row -----------------------------------------------------

    private static void off(Session c) throws Exception {
        if (!ready(c)) return;
        boolean byDefault = c.onClient(mc -> {
            try {
                Constructor<?> k = Mod.cls(HC).getDeclaredConstructor();
                k.setAccessible(true);
                return (Boolean) Mod.call(k.newInstance(), "isVideoCaptions");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.check(!byDefault, "Video Captions is on by default");
        Path file = c.onClient(mc -> (Path) Mod.field(HC, "CONFIG_PATH"));
        byte[] saved = Files.exists(file) ? Files.readAllBytes(file) : null;
        try (Site site = new Site(); HxKit.Settings st = new HxKit.Settings(c).with(HC, "HudEnabled", true)
                .with(HC, "VideoCaptions", false).with(HC, "WordTimedLyrics", false)) {
            reset(c, u -> "[]");
            site.rows = new String[][] {{"BBBBBBBBBBB", TITLE, ARTIST, "8:08"}};
            site.videos.put("BBBBBBBBBBB", new Video("OK", TITLE, ARTIST, "487", tracks("BBBBBBBBBBB", "en:")));
            site.captionFile = events("1000,2000,Hello");

            // (a) OFF: nothing is asked, by the site's count and by the mod's own list of every address it tried
            c.onClient(mc -> Mod.staticCall("util.ModNet", "clearAttemptsForTest"));
            String a = outcome(c, site, ARTIST, TITLE, SECONDS);
            c.ctx().waitTicks(40);
            String attempts = asked(c).toString();
            c.note("(a) switch off: " + a + ", site requests " + site.requests.size() + ", attempts " + attempts);
            c.check(a.equals("lines 0, requests [], hud 'No synced lyrics found'") && site.requests.isEmpty() && attempts.equals("[]"),
                    "a request went out with the switch off: " + a + " " + site.requests + " " + attempts);

            // (b) ON under a Spotify HUD that is off: the row is not shown then, so it must not run
            String b;
            try (HxKit.Settings on = new HxKit.Settings(c).with(HC, "VideoCaptions", true).with(HC, "HudEnabled", false)) {
                reset(c, u -> "[]");
                b = outcome(c, site, ARTIST, TITLE, SECONDS);
                c.ctx().waitTicks(40);
            }
            c.note("(b) switch on, Spotify HUD off: " + b + ", site requests " + site.requests.size());
            c.check(b.startsWith("lines 0, requests [],") && site.requests.isEmpty(), "it ran without its parent switch: " + b);

            // (c) control: ON with the HUD on asks
            String on;
            try (HxKit.Settings s2 = new HxKit.Settings(c).with(HC, "VideoCaptions", true)) {
                reset(c, u -> "[]");
                on = outcome(c, site, ARTIST, TITLE, SECONDS);
            }
            c.note("(c) control, switch on: " + on);
            c.check(on.startsWith("lines 2, requests [search, player, file]"), "the same setup did not ask with the switch on: " + on);

            // (d) saved and loaded, both values
            String kept = c.onClient(mc -> {
                StringBuilder out = new StringBuilder();
                for (boolean v : new boolean[] {true, false}) {
                    Mod.call(Mod.cfg(HC), "setVideoCaptions", v);
                    Mod.call(Mod.cfg(HC), "save");
                    Mod.staticCall(HC, "load");
                    out.append(Mod.call(Mod.cfg(HC), "isVideoCaptions")).append(' ');
                }
                return out.toString().trim();
            });
            c.check(kept.equals("true false"), "the switch did not survive a save and load: " + kept);

            // (e) the row: under Spotify HUD only, with a hover that says what it does, found by "subtitles"
            String row = c.onClient(mc -> {
                try {
                    Runnable none = () -> { };
                    StringBuilder out = new StringBuilder();
                    for (boolean hud : new boolean[] {true, false}) {
                        Mod.call(Mod.cfg(HC), "setHudEnabled", hud);
                        Object tab = Mod.cls("gui.tab.SpotifyTab").getDeclaredConstructor().newInstance();
                        boolean shown = false;
                        for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 320, none)) {
                            shown |= ((AbstractWidget) w).getMessage().getString().startsWith("Video Captions:");
                        }
                        out.append(shown).append(' ');
                    }
                    Mod.call(Mod.cfg(HC), "setHudEnabled", true);
                    return out.toString().trim();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            String tip = c.onClient(mc -> (String) Mod.staticCall("gui.SettingTooltips", "describe", "Spotify Lyrics", "Video Captions: §cOFF"));
            String found = c.onClient(mc -> {
                List<?> leaves = (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves");
                Predicate<Object> none = t -> false;
                List<String> hits = new ArrayList<>();
                for (String q : new String[] {"subtitles", "captions"}) {
                    boolean hit = false;
                    for (Object h : (List<?>) Mod.staticCall("gui.MenuSearch", "search", q, leaves, none)) {
                        hit |= String.valueOf(Mod.call(h, "label")).startsWith("Video Captions")
                                && Mod.call(h, "tab").getClass().getSimpleName().equals("SpotifyTab");
                    }
                    hits.add(q + "=" + hit);
                }
                return hits.toString();
            });
            c.note("(e) row with HUD on/off: " + row + "; hover: " + tip + "; search: " + found);
            c.check(row.equals("true false"), "the row is not shown under Spotify HUD only: " + row);
            c.check(tip != null && tip.length() > 60 && tip.contains("YouTube") && tip.contains("title and channel")
                    && tip.contains("Off by default"), "the hover does not say what is looked up and sent: " + tip);
            c.check(found.equals("[subtitles=true, captions=true]"), "a search does not find the row: " + found);
        } finally {
            if (saved == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, saved);
            }
            c.onClient(mc -> Mod.staticCall(HC, "load"));
            reset(c, null);
        }
    }

    // ---- live: the real site, only when asked for (TESTKIT_REAL_NET=1) ---------------------------------------------------

    /** His screenshot's video (automatic captions) and one with written captions: channel, title, Windows' length. */
    private static final Object[][] LIVE = {{"Skeppy", "Meet My Girlfriend", 487.4}, {"jawed", "Me at the zoo", 19.0}};

    private static void live(Session c) throws Exception {
        if (!ready(c)) return;
        // the testkit client runs with killer560.net.offline; this case asks the real site (ModNet reads it per call)
        String offline = System.getProperty("killer560.net.offline");
        String override = System.getProperty(PROP);
        System.setProperty("killer560.net.offline", "false");
        System.clearProperty(PROP);
        try (HxKit.Settings st = new HxKit.Settings(c).with(HC, "HudEnabled", true).with(HC, "VideoCaptions", true)
                .with(HC, "WordTimedLyrics", false)) {
            reset(c, u -> "[]");
            for (Object[] v : LIVE) {
                c.onClient(mc -> Mod.staticCall("util.ModNet", "clearAttemptsForTest"));
                long t0 = System.currentTimeMillis();
                Object eng = play(c, (String) v[0], (String) v[1], (Double) v[2], 1000, t0);
                c.check(settled(c, eng, 1200), "the real lookup for '" + v[1] + "' never answered");
                List<String> lines = lines(c, eng);
                int timed = c.onClient(mc -> {
                    int n = 0;
                    for (Object l : (List<?>) Mod.call(Mod.call(eng, "snapshot"), "lines")) {
                        if ((Boolean) Mod.call(Mod.call(l, "parsed"), "timed")) n++;
                    }
                    return n;
                });
                c.note("'" + v[1] + "' by " + v[0] + " (" + v[2] + " s): " + lines.size() + " lines, " + timed + " with word times, in "
                        + (System.currentTimeMillis() - t0) + " ms, asked " + asked(c) + "; first " + lines.subList(0, Math.min(5, lines.size())));
                c.check(lines.size() >= 3, "no captions from the real site for '" + v[1] + "': " + lines);
                c.check(asked(c).size() == 3, "not one search, one caption list and one caption file: " + asked(c));
            }
        } finally {
            if (offline == null) System.clearProperty("killer560.net.offline");
            else System.setProperty("killer560.net.offline", offline);
            if (override != null) System.setProperty(PROP, override);
            reset(c, null);
        }
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    /** Every address of the site's three that the mod tried since its attempt list was last emptied. */
    private static List<String> asked(Session c) {
        return c.onClient(mc -> {
            List<String> mine = new ArrayList<>();
            for (Object o : (List<?>) Mod.staticCall("util.ModNet", "attemptsForTest")) {
                if (String.valueOf(o).contains("youtubei") || String.valueOf(o).contains("timedtext")) mine.add(String.valueOf(o));
            }
            return mine;
        });
    }

    private static boolean ready(Session c) {
        boolean has = c.onClient(mc -> Mod.has(V));
        c.check(has, "this jar has no Video Captions (spotify.VideoCaptions)");
        return has;
    }

    /** lrclib's stub (null = the real one again), and every kept answer, failure and rest forgotten. */
    private static void reset(Session c, Function<String, String> lrclib) {
        c.onClient(mc -> {
            Mod.setField(E, "testLrclib", lrclib);
            for (String[] at : new String[][] {{E, "WORD_CACHE"}, {E, "FETCH_CACHE"}, {V, "CACHE"}}) {
                if (!Mod.has(at[0])) continue;
                Map<?, ?> m = (Map<?, ?>) Mod.field(at[0], at[1]);
                synchronized (m) {
                    m.clear();
                    if (at[0].equals(V)) {
                        Mod.setField(V, "failures", 0);
                        Mod.setField(V, "restUntilMs", 0L);
                    }
                }
            }
            return null;
        });
    }

    /** A fresh engine with the track playing and Windows' length and position known at wall time {@code now}. */
    private static Object play(Session c, String artist, String title, double seconds, long positionMs, long now) {
        Object eng = c.onClient(mc -> {
            try {
                Object e = Mod.cls(E).getDeclaredConstructor().newInstance();
                Mod.call(e, "setFetchLyrics", true);
                return e;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        poll(c, eng, artist, title, seconds, 4, positionMs, now);
        return eng;
    }

    private static void poll(Session c, Object eng, String artist, String title, double seconds, int status, long positionMs, long now) {
        c.onClient(mc -> {
            Object timeline = newRecord("spotify.SpotifyMediaSession$Timeline", artist, title, status, positionMs,
                    Math.round(seconds * 1000), now, now, 0);
            return Mod.call(eng, "pollAt", Mod.staticCall("spotify.NowPlaying", "track", artist, title), timeline, now, false);
        });
    }

    /** Waits until the engine says every lookup for the track has answered. */
    private static boolean settled(Session c, Object eng) {
        return settled(c, eng, 400);
    }

    private static boolean settled(Session c, Object eng, int ticks) {
        for (int i = 0; i < ticks; i += 2) {
            if (c.onClient(mc -> (Boolean) Mod.call(Mod.call(eng, "snapshot"), "lyricsAnswered"))) {
                c.ctx().waitTicks(4);
                return true;
            }
            c.ctx().waitTicks(2);
        }
        return false;
    }

    /** Plays the video on a fresh engine and says what came of it: line count, the site's requests, the HUD's line. */
    private static String outcome(Session c, Site site, String artist, String title, double seconds) {
        int before = site.requests.size();
        Object eng = play(c, artist, title, seconds, 1000, System.currentTimeMillis());
        c.check(settled(c, eng), "the lookups for '" + title + "' never answered");
        return describe(c, site, eng, before);
    }

    private static String describe(Session c, Site site, Object eng, int before) {
        return c.onClient(mc -> {
            Object snap = Mod.call(eng, "snapshot");
            int lines = ((List<?>) Mod.call(snap, "lines")).size();
            return "lines " + lines + ", requests " + site.kinds(before)
                    + (lines > 0 ? "" : ", hud '" + Mod.staticCall(HUD, "noLinesText", Mod.call(snap, "lyricsAnswered")) + "'");
        });
    }

    private static List<String> lines(Session c, Object eng) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object l : (List<?>) Mod.call(Mod.call(eng, "snapshot"), "lines")) {
                out.add(String.format(Locale.ROOT, "%.2f|%s", (Double) Mod.call(l, "timeSeconds"), Mod.call(l, "text")));
            }
            return out;
        });
    }

    /** "index|text" of the line the snapshot's own clock is on at wall time {@code now}. */
    private static String lineAt(Session c, Object eng, long now) {
        return c.onClient(mc -> {
            Object snap = Mod.call(eng, "snapshot");
            int i = (Integer) Mod.call(snap, "lineAt", (Double) Mod.call(snap, "elapsedSeconds", now));
            return i + "|" + (i < 0 ? "" : Mod.call(((List<?>) Mod.call(snap, "lines")).get(i), "text"));
        });
    }

    private static Object newRecord(String cls, Object... args) {
        Constructor<?> k = Mod.cls(cls).getDeclaredConstructors()[0];
        k.setAccessible(true);
        try {
            return k.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** A written caption file: "startMs,durationMs,text" each, the text as it goes inside a JSON string. */
    private static String events(String... cues) {
        StringBuilder b = new StringBuilder("{\"wireMagic\":\"pb3\",\"events\":[");
        for (int i = 0; i < cues.length; i++) {
            String[] p = cues[i].split(",", 3);
            b.append(i == 0 ? "" : ",").append("{\"tStartMs\":").append(p[0]).append(",\"dDurationMs\":").append(p[1])
                    .append(",\"segs\":[{\"utf8\":\"").append(p[2]).append("\"}]}");
        }
        return b.append("]}").toString();
    }

    /** A caption list: "language:kind" each, kind "asr" (automatic), "" (written) or "xpe" (written, token-only address). */
    private static JsonArray tracks(String id, String... specs) {
        JsonArray out = new JsonArray();
        for (String spec : specs) {
            String[] p = spec.split(":", -1);
            JsonObject t = new JsonObject();
            t.addProperty("baseUrl", "https://www.youtube.com/api/timedtext?v=" + id + "&expire=1&signature=AB.CD&lang=" + p[0]
                    + (p[1].equals("asr") ? "&kind=asr" : "") + (p[1].equals("xpe") ? "&exp=xpe" : "") + "&fmt=srv3");
            t.addProperty("languageCode", p[0]);
            if (p[1].equals("asr")) t.addProperty("kind", "asr");
            out.add(t);
        }
        return out;
    }

    private record Video(String status, String title, String author, String lengthSeconds, JsonArray tracks) {
    }

    /** The stand-in site: the three addresses the mod uses, answering from what a case set; every request is kept. */
    private static final class Site implements AutoCloseable {
        final HttpServer server;
        final List<String> requests = new CopyOnWriteArrayList<>();
        final List<String> headers = new CopyOnWriteArrayList<>();
        final Map<String, Video> videos = new ConcurrentHashMap<>();
        /** id, title, channel, the length as the search shows it. */
        volatile String[][] rows = {};
        volatile int searchStatus = 200;
        volatile String captionFile = "";
        private final String oldOverride = System.getProperty(PROP);

        Site() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String path = ex.getRequestURI().getPath();
                String query = ex.getRequestURI().getRawQuery();
                for (String h : ex.getRequestHeaders().keySet()) headers.add(h.toLowerCase(Locale.ROOT));
                requests.add(ex.getRequestMethod() + " " + path + (query == null ? "" : "?" + query) + " " + body);
                int status = 200;
                String answer;
                if (path.equals("/youtubei/v1/search")) {
                    status = searchStatus;
                    answer = search();
                } else if (path.equals("/youtubei/v1/player")) {
                    answer = player(JsonParser.parseString(body).getAsJsonObject().get("videoId").getAsString());
                } else if (path.equals("/api/timedtext")) {
                    answer = captionFile;
                } else {
                    status = 404;
                    answer = "{}";
                }
                byte[] out = answer.getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
                if (out.length > 0) {
                    try (OutputStream o = ex.getResponseBody()) {
                        o.write(out);
                    }
                }
                ex.close();
            });
            server.start();
            System.setProperty(PROP, "http://127.0.0.1:" + server.getAddress().getPort());
        }

        /** The site's nesting: sections of rows, each row a videoRenderer with runs and simpleText. */
        private String search() {
            JsonArray items = new JsonArray();
            for (String[] r : rows) {
                JsonObject v = new JsonObject();
                v.addProperty("videoId", r[0]);
                v.add("title", runs(r[1]));
                v.add("ownerText", runs(r[2]));
                JsonObject length = new JsonObject();
                length.addProperty("simpleText", r[3]);
                v.add("lengthText", length);
                JsonObject row = new JsonObject();
                row.add("videoRenderer", v);
                items.add(row);
            }
            JsonObject at = new JsonObject();
            at.add("contents", items);
            for (String wrap : new String[] {"itemSectionRenderer", "contents[]", "sectionListRenderer", "primaryContents",
                    "twoColumnSearchResultsRenderer", "contents"}) {
                JsonObject outer = new JsonObject();
                if (wrap.equals("contents[]")) {
                    JsonArray one = new JsonArray();
                    one.add(at);
                    outer.add("contents", one);
                } else {
                    outer.add(wrap, at);
                }
                at = outer;
            }
            return at.toString();
        }

        private static JsonObject runs(String text) {
            JsonObject run = new JsonObject();
            run.addProperty("text", text);
            JsonArray runs = new JsonArray();
            runs.add(run);
            JsonObject out = new JsonObject();
            out.add("runs", runs);
            return out;
        }

        private String player(String id) {
            Video v = videos.get(id);
            JsonObject status = new JsonObject();
            status.addProperty("status", v == null ? "ERROR" : v.status());
            JsonObject out = new JsonObject();
            out.add("playabilityStatus", status);
            if (v != null && v.status().equals("OK")) {
                JsonObject details = new JsonObject();
                details.addProperty("videoId", id);
                details.addProperty("title", v.title());
                details.addProperty("author", v.author());
                details.addProperty("lengthSeconds", v.lengthSeconds());
                out.add("videoDetails", details);
                JsonObject list = new JsonObject();
                list.add("captionTracks", v.tracks());
                JsonObject captions = new JsonObject();
                captions.add("playerCaptionsTracklistRenderer", list);
                out.add("captions", captions);
            }
            return out.toString();
        }

        JsonObject body(int i) {
            String r = requests.get(i);
            return JsonParser.parseString(r.substring(r.indexOf(' ', r.indexOf(' ') + 1) + 1)).getAsJsonObject();
        }

        /** The requests since {@code from} by kind: search, player, file. */
        String kinds(int from) {
            List<String> out = new ArrayList<>();
            for (String r : requests.subList(Math.min(from, requests.size()), requests.size())) {
                out.add(r.contains("/search") ? "search" : r.contains("/player") ? "player" : r.contains("/api/timedtext") ? "file" : r);
            }
            return out.toString();
        }

        @Override
        public void close() {
            if (oldOverride == null) {
                System.clearProperty(PROP);
            } else {
                System.setProperty(PROP, oldOverride);
            }
            server.stop(0);
        }
    }
}
