package dev.testkit.gametest.ui;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Set;

/**
 * 1223-ui-stale-copy-once (modpaths-stalecopy-warn-1223): four settings files left in other/ beside the copies in use (same
 * text, same date) were warned about at every start of killer560's 26.3. The first start puts such a leftover into retired/
 * as it was and says so once; the next start says nothing. One newer than the copy in use stays, and is still warned about
 * once a start; so does a second leftover of a name retired/ already holds.
 */
final class StaleCopy1223Cases {

    private static final String SAME = "killer560smod-chattabs-tk1223-same.json";
    private static final String NEWER = "killer560smod-chattabs-tk1223-newer.json";

    private StaleCopy1223Cases() {
    }

    static void once(UiCase c) throws Exception {
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Path home = root.resolve((String) Mod.staticCall("util.ModPaths", "folderFor", SAME));
        Path other = root.resolve("other");
        Path routes = root.resolve("dungeons/autoroutes");
        Path retired = root.resolve("retired");
        c.check(!home.equals(other), "Chat Tabs has no folder of its own: " + home);
        long now = System.currentTimeMillis();
        try {
            plant(home.resolve(SAME), "{\"from\":\"home\"}", now - 600_000);
            plant(other.resolve(SAME), "{\"from\":\"leftover\"}", now - 600_000);
            plant(home.resolve(NEWER), "{\"from\":\"home\"}", now - 600_000);
            plant(routes.resolve(NEWER), "{\"from\":\"newer\"}", now);
            for (int start = 1; start <= 3; start++) {
                if (start == 3) {
                    plant(other.resolve(SAME), "{\"from\":\"second\"}", now - 600_000);
                }
                List<String> said = start();
                long same = said.stream().filter(l -> l.contains(SAME)).count();
                long sameWarn = said.stream().filter(l -> l.contains(SAME) && l.contains("stale copy left at")).count();
                long newer = said.stream().filter(l -> l.contains(NEWER) && l.contains("stale copy left at")).count();
                c.note("start " + start + ": " + same + " line(s) about the leftover, " + sameWarn + " of them a warning; "
                        + newer + " warning(s) about the newer one");
                c.check(same == (start == 2 ? 0 : 1) && sameWarn == (start == 3 ? 1 : 0),
                        "start " + start + " wrote " + same + " line(s) about the leftover, " + sameWarn + " a warning");
                c.check(newer == 1, "start " + start + " warned " + newer + " times about a newer copy it leaves alone");
            }
            c.check(text(home.resolve(SAME)).contains("home") && text(home.resolve(NEWER)).contains("home"),
                    "a copy in use was changed");
            c.check(text(retired.resolve(SAME)).contains("leftover"), "the leftover is not in retired/ as it was: "
                    + text(retired.resolve(SAME)));
            c.check(text(other.resolve(SAME)).contains("second"), "a second leftover of a retired name was moved or deleted");
            c.check(text(routes.resolve(NEWER)).contains("newer"), "a leftover newer than the copy in use was moved or deleted");
        } finally {
            for (Path p : new Path[]{home.resolve(SAME), other.resolve(SAME), retired.resolve(SAME), home.resolve(NEWER),
                    routes.resolve(NEWER)}) {
                Files.deleteIfExists(p);
            }
        }
    }

    /** What a new start of the game does with the two names (it remembers nothing of the last one), and the lines it writes. */
    @SuppressWarnings("unchecked")
    private static List<String> start() {
        for (String field : new String[]{"STALE_CHECKED", "SEEN_STALE", "WARNED_STALE"}) {
            try {
                ((Set<String>) R.getStatic(R.cls("util.ModPaths"), field)).removeIf(k -> k.contains("tk1223"));
            } catch (AssertionError | RuntimeException absent) {
                // the seen set has one of two names, by jar
            }
        }
        long mark = LogTap.mark();
        Mod.staticCall("util.ModPaths", "config", SAME);
        Mod.staticCall("util.ModPaths", "config", NEWER);
        return LogTap.since(mark).stream().filter(l -> l.contains("[ModPaths]")).toList();
    }

    private static void plant(Path p, String text, long at) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
        Files.setLastModifiedTime(p, FileTime.fromMillis(at));
    }

    private static String text(Path p) throws Exception {
        return Files.exists(p) ? Files.readString(p) : "(none)";
    }
}
