package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.io.FileInputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Settings and content lost to profile operations (mod auditdata-1216, report killer560s-mod-logs/audit-data-1216.md).
 * <ul>
 *   <li>1216-ui-audit-autotrap-shared: an Auto Trap capture made after a profile was saved survives applying that profile
 *       (in memory and on disk); captures in the old per-profile file and in every profile's copy fold into the shared
 *       routes file once, newest per room and mode, and not before the old file can be read.</li>
 *   <li>1216-ui-audit-blank-locked: New Blank Profile with two live files held open by another program, one of them the
 *       Leap Menu's, which the blank values are saved over: every live file comes back unchanged, the held ones while they
 *       are still held, and the active profile is not overwritten with the all-OFF state.</li>
 *   <li>1216-ui-audit-other-retired: a stale, newer copy of a setting in config/killer560/other/ is retired when a profile
 *       is applied, so the next start cannot adopt it over the applied file.</li>
 * </ul>
 */
final class AuditData1216Cases {

    static final String[] CASES = {"1216-ui-audit-autotrap-shared", "1216-ui-audit-blank-locked", "1216-ui-audit-other-retired",
            "1216-ui-audit-content-shared"};

    private static final String AT = "autotrap.AutoTrap";
    private static final String PM = "profiles.ProfileManager";
    /** Above any real savedMs, so a capture in the client's own profiles never wins the fold. */
    private static final long T = 4_000_000_000_000_000_000L;

    private AuditData1216Cases() {
    }

    private static Object mode(String m) {
        return Mod.enumValue(AT + "$Mode", m);
    }

    private static boolean ownFull(UiCase c, String room) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(AT, "hasOwnFull", room));
    }

    private static byte[] read(Path p) throws Exception {
        return Files.exists(p) ? Files.readAllBytes(p) : null;
    }

    private static void put(Path p, byte[] b) throws Exception {
        if (b == null) {
            Files.deleteIfExists(p);
        } else {
            Files.createDirectories(p.getParent());
            Files.write(p, b);
        }
    }

    static void autotrapShared(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.note("SKIP: Auto Trap is cheat build only");
            return;
        }
        String a = "tk-1216-at-a";
        String b = "tk-1216-at-b";
        Path settings = ProfileDataCases.modPath(c, "killer560smod-autotrap.json");
        Path routes = ProfileDataCases.modPath(c, "killer560smod-autotrap-routes.json");
        byte[] wasSettings = read(settings);
        byte[] wasRoutes = read(routes);
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1216-at-orig");
        try {
            Files.deleteIfExists(settings);
            Files.createDirectories(routes.getParent());
            Files.writeString(routes, "{\"routes\": {}}"); // empty: the client's own profiles are not folded in here
            c.onClient(mc -> Mod.staticCall(AT, "load"));
            c.check(!ownFull(c, "New Trap"), "a New Trap Full Trap capture is there before the case made one");
            // ---- a profile saved before the capture ----
            String saveA = ProfileDataCases.save(c, a);
            c.check(saveA.startsWith("true"), "saving profile A failed: " + saveA);
            // ---- capture: his Auto Routes route for New Trap (a copy of the bundled one, memory only) ----
            String captured = c.onClient(mc -> {
                Object bundled = Mod.call(Mod.staticCall(AT, "entry", "New Trap", mode("CLEARED")), "route");
                Object copy = Mod.staticCall("autoroutes.RouteStore", "routeFromJson", "New Trap",
                        Mod.staticCall("autoroutes.RouteStore", "routeToJson", bundled));
                Object store = Mod.staticCall("autoroutes.RouteStore", "getInstance");
                Object own = Mod.call(store, "ownRoute", "New Trap");
                Mod.call(store, "put", copy);
                String r = String.valueOf(Mod.staticCall(AT, "capture", "New Trap", mode("FULL")));
                if (own == null) {
                    Mod.call(store, "remove", "New Trap");
                } else {
                    Mod.call(store, "put", own);
                }
                return r;
            });
            c.note("capture: " + captured);
            c.check(captured.startsWith("Captured"), "the capture did not act: " + captured);
            c.check(ownFull(c, "New Trap"), "the capture is not loaded right after capturing");
            // ---- apply the profile saved before it ----
            String applyA = ProfileDataCases.apply(c, a);
            c.note("apply A: " + applyA);
            c.check(applyA.startsWith("true"), "applying A failed: " + applyA);
            c.ticks(5);
            c.check(ownFull(c, "New Trap"), "applying a profile saved before the capture removed the capture (in memory)");
            c.onClient(mc -> Mod.staticCall(AT, "load"));
            c.check(ownFull(c, "New Trap"), "applying a profile saved before the capture removed the capture (on disk)");

            // ---- the one-time move: old per-profile file + every profile's copy, newest per room and mode ----
            String routeJson = c.onClient(mc -> String.valueOf(Mod.staticCall("autoroutes.RouteStore", "routeToJson",
                    Mod.call(Mod.staticCall(AT, "entry", "New Trap", mode("CLEARED")), "route"))));
            String saveB = ProfileDataCases.save(c, b);
            c.check(saveB.startsWith("true"), "saving profile B failed: " + saveB);
            Path dirB = ProfileDataCases.profilesDir().resolve(b);
            Files.writeString(dirB.resolve("killer560smod-autotrap.json"), "{\"enabled\": false, \"modes\": {},"
                    + " \"routes\": {\"Old Trap\": {\"FULL\": {\"savedMs\": " + (T + 5) + ", \"route\": " + routeJson.replace("New Trap", "Old Trap")
                    + "}}, \"New Trap\": {\"CLEARED\": {\"savedMs\": " + (T + 9) + ", \"route\": " + routeJson + "}}}}");
            Files.writeString(settings, "{\"enabled\": false, \"modes\": {}, \"routes\": {\"New Trap\": {\"FULL\": "
                    + "{\"savedMs\": " + (T + 7) + ", \"route\": " + routeJson + "}, \"CLEARED\": {\"savedMs\": " + (T + 3) + ", \"route\": " + routeJson + "}}}}");
            Files.deleteIfExists(routes);
            c.onClient(mc -> Mod.staticCall(AT, "load"));
            String want = "New Trap FULL=captured@" + (T + 7) + ", New Trap CLEARED=captured@" + (T + 9) + ", Old Trap FULL=captured@" + (T + 5);
            String srcs = sources(c);
            c.note("after the move: " + srcs);
            c.check(srcs.equals(want), "the captures were not folded newest-first from the live file and every profile: " + srcs);
            c.check(Files.isRegularFile(routes) && Files.readString(routes).contains("Old Trap"),
                    "the folded captures were not written to " + routes.getFileName());

            // ---- the old file is held by another program at that first load: nothing moves without it, the next load does it ----
            Files.deleteIfExists(routes);
            try (FileChannel ch = FileChannel.open(settings, StandardOpenOption.READ, StandardOpenOption.WRITE); FileLock lock = ch.lock()) {
                c.check(lock.isValid(), "the old file could not be locked");
                c.onClient(mc -> Mod.staticCall(AT, "load"));
            }
            c.check(!Files.exists(routes), "the shared routes were written without the captures of the file that could not be read");
            c.onClient(mc -> Mod.staticCall(AT, "setEnabled", true)); // his click on the switch, once the file is free again
            c.check(Files.readString(settings).contains("\"New Trap\""), "the switch was saved over the captures that were never read");
            c.onClient(mc -> Mod.staticCall(AT, "load"));
            srcs = sources(c);
            c.check(srcs.equals(want), "the captures were not moved by the first load that could read the old file: " + srcs);
        } finally {
            restore.end(c, a, b);
            put(settings, wasSettings);
            put(routes, wasRoutes);
            c.onClient(mc -> Mod.staticCall(AT, "load"));
        }
    }

    /** Where three of his captures come from and when they were saved. */
    private static String sources(UiCase c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (String[] k : new String[][]{{"New Trap", "FULL"}, {"New Trap", "CLEARED"}, {"Old Trap", "FULL"}}) {
                Object e = Mod.staticCall(AT, "entry", k[0], mode(k[1]));
                out.add(k[0] + " " + k[1] + "=" + (e == null ? "none" : Mod.call(e, "source") + "@" + Mod.call(e, "savedMs")));
            }
            return String.join(", ", out);
        });
    }

    /** Every live setting file -> its bytes. */
    private static Map<Path, byte[]> snapshot(UiCase c) throws Exception {
        @SuppressWarnings("unchecked")
        List<Path> live = c.onClient(mc -> (List<Path>) Mod.staticCall(PM, "liveConfigFiles"));
        Map<Path, byte[]> out = new LinkedHashMap<>();
        for (Path p : live) {
            out.put(p, Files.readAllBytes(p));
        }
        return out;
    }

    static void blankLocked(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.note("SKIP: holds Auto Trap's file, which is cheat build only");
            return;
        }
        String blank = "tk-1216-blank";
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1216-bl-orig");
        // The live files must be the active profile, so its auto-save is what would carry the all-OFF state.
        String applied = ProfileDataCases.apply(c, "tk-1216-bl-orig");
        c.check(applied.startsWith("true"), "applying the snapshot failed: " + applied);
        Path held = ProfileDataCases.modPath(c, "killer560smod-autotrap.json");
        Path leap = ProfileDataCases.modPath(c, "killer560smod-leapmenu.json");
        byte[] leapWas = read(leap);
        c.onClient(mc -> {
            Mod.staticCall(AT, "setEnabled", false);
            Mod.call(Mod.cfg("leapmenu.LeapMenuConfig"), "setShowResetNotice", true);
            return Mod.call(Mod.cfg("leapmenu.LeapMenuConfig"), "save");
        });
        c.check(Files.isRegularFile(held), "Auto Trap's settings file was not written");
        // The saves above belong to the active profile now; left pending, the blank profile's own first sync stamps profile.json.
        c.onClient(mc -> Mod.staticCall(PM, "syncActiveProfile"));
        byte[] leapOn = Files.readAllBytes(leap);
        Map<Path, byte[]> before = snapshot(c);
        Path profileDir = ProfileDataCases.profilesDir().resolve("tk-1216-bl-orig");
        Map<String, byte[]> profileBefore = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(profileDir)) {
            for (Path p : s.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                profileBefore.put(p.getFileName().toString(), Files.readAllBytes(p));
            }
        }
        c.note(before.size() + " live setting file(s), " + profileBefore.size() + " in the active profile");
        String made;
        // A FileInputStream is opened without delete sharing on Windows: neither file can be replaced, only written in place.
        try (FileInputStream lock = new FileInputStream(held.toFile()); FileInputStream lock2 = new FileInputStream(leap.toFile())) {
            made = c.onClient(mc -> HudMenuProfilesCases.resultText(Mod.staticCall(PM, "createBlankProfile", blank)));
            c.note("blank profile with the files held: " + made);
            c.check(Files.isRegularFile(ProfileDataCases.profilesDir().resolve(blank).resolve("killer560smod-teammelody.json")),
                    "the blank profile has no Team Melody file: its config could not be switched off");
            c.check(java.util.Arrays.equals(Files.readAllBytes(leap), leapOn), "the Leap Menu's file, held open, kept the blank values");
            c.ticks(80); // two auto-save polls while the file is still held
            List<String> profileChanged = new ArrayList<>();
            for (Map.Entry<String, byte[]> e : profileBefore.entrySet()) {
                Path p = profileDir.resolve(e.getKey());
                if (!Files.exists(p) || !java.util.Arrays.equals(Files.readAllBytes(p), e.getValue())) {
                    profileChanged.add(e.getKey());
                }
            }
            c.check(profileChanged.isEmpty(), profileChanged.size() + " file(s) of the active profile were overwritten while "
                    + "the restore was incomplete: " + profileChanged.subList(0, Math.min(8, profileChanged.size())));
        }
        Map<Path, byte[]> after = snapshot(c);
        put(leap, leapWas);
        c.onClient(mc -> Mod.staticCall("leapmenu.LeapMenuConfig", "load"));
        List<String> lost = new ArrayList<>();
        for (Map.Entry<Path, byte[]> e : before.entrySet()) {
            byte[] now = after.get(e.getKey());
            if (now == null || !java.util.Arrays.equals(now, e.getValue())) {
                lost.add(e.getKey().getFileName().toString());
            }
        }
        c.check(lost.isEmpty(), lost.size() + " live setting file(s) did not come back after the blank profile: "
                + lost.subList(0, Math.min(8, lost.size())));
        restore.end(c, blank);
    }

    static void otherRetired(UiCase c) throws Exception {
        String p = "tk-1216-other";
        String name = "killer560smod-teammelody.json";
        Path live = ProfileDataCases.modPath(c, name);
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Path other = root.resolve("other").resolve(name);
        byte[] wasLive = read(live);
        byte[] wasOther = read(other);
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1216-ot-orig");
        try {
            c.onClient(mc -> {
                Object cfg = Mod.staticCall("melody.MelodyHudConfig", "ensureLoaded");
                Mod.call(cfg, "save");
                return null;
            });
            c.check(Files.isRegularFile(live), name + " was not written");
            String save = ProfileDataCases.save(c, p);
            c.check(save.startsWith("true"), "saving the profile failed: " + save);
            Files.createDirectories(other.getParent());
            Files.writeString(other, "{\"hudEnabled\": true, \"shareProgress\": true, \"tk\": \"stale\"}");
            Files.setLastModifiedTime(other, FileTime.fromMillis(System.currentTimeMillis() + 3_600_000L));
            String applied = ProfileDataCases.apply(c, p);
            c.check(applied.startsWith("true"), "applying the profile failed: " + applied);
            c.check(!Files.exists(other), "a newer stale copy in other/ is still there after a profile apply; the next start "
                    + "adopts it over the applied " + name);
        } finally {
            restore.end(c, p);
            put(other, wasOther);
            put(live, wasLive);
        }
    }

    /** Position Messages, Class Overrides and Cringe lines are shared by every profile; what only a profile had joins once. */
    static void contentShared(UiCase c) throws Exception {
        String s = "tk-1216-cs";
        String x = "tk-1216-cs-x";
        Path settings = ProfileDataCases.modPath(c, "killer560smod-posmsg.json");
        Path entries = ProfileDataCases.modPath(c, "killer560smod-posmsg-entries.json");
        Path cringe = c.onClient(mc -> (Path) Mod.staticCall("cringe.CringeLines", "file"));
        Path marker2 = ProfileDataCases.profilesDir().resolve("shared-content-merged-v2.txt");
        byte[] wasSettings = read(settings);
        byte[] wasEntries = read(entries);
        byte[] wasCringe = read(cringe);
        byte[] wasMarker = read(marker2);
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1216-cs-orig");
        try {
            // ---- Position Messages: live list + a profile's copy fold once, the live entry wins ----
            String live = "{\"id\": \"tk-live\", \"name\": \"TK Live\", \"message\": \"live wins\", \"x\": 1, \"y\": 2, \"z\": 3}";
            Files.writeString(settings, "{\"enabled\": false, \"entries\": [" + live + "]}");
            Files.deleteIfExists(entries);
            Path dirX = ProfileDataCases.profilesDir().resolve(x);
            Files.createDirectories(dirX.resolve("data/killer560smod-cringe"));
            Files.writeString(dirX.resolve("killer560smod-posmsg.json"), "{\"enabled\": true, \"entries\": ["
                    + "{\"id\": \"tk-live\", \"name\": \"TK Live\", \"message\": \"profile copy\", \"x\": 1, \"y\": 2, \"z\": 3},"
                    + "{\"id\": \"tk-prof\", \"name\": \"TK Profile Only\", \"message\": \"only in a profile\", \"x\": 4, \"y\": 5, \"z\": 6}]}");
            c.onClient(mc -> Mod.staticCall("posmsg.PosmsgConfig", "load"));
            String list = posmsg(c);
            c.note("Position Messages after the fold: " + list);
            c.check(list.contains("TK Live=live wins") && !list.contains("profile copy"), "the live entry did not win: " + list);
            c.check(list.contains("TK Profile Only=only in a profile"), "an entry only a profile had was lost: " + list);
            // ---- a profile saved now, then applied: the list is not replaced ----
            String save = ProfileDataCases.save(c, s);
            c.check(save.startsWith("true"), "saving the profile failed: " + save);
            c.check(!Files.exists(ProfileDataCases.profilesDir().resolve(s).resolve("killer560smod-posmsg-entries.json")),
                    "the profile saved its own copy of the shared Position Messages list");
            c.check(Files.isRegularFile(cringe), "there is no cringe lines file, so its saving was not tested");
            c.check(!Files.exists(ProfileDataCases.profilesDir().resolve(s).resolve("data/killer560smod-cringe")),
                    "the profile saved its own copy of the shared cringe lines");
            c.onClient(mc -> {
                Object cfg = Mod.staticCall("posmsg.PosmsgConfig", "getInstance");
                ((List<?>) Mod.call(cfg, "entries")).removeIf(e -> "TK Live".equals(String.valueOf(R.get(e, "name"))));
                Mod.call(cfg, "save");
                return null;
            });
            String applied = ProfileDataCases.apply(c, s);
            c.check(applied.startsWith("true"), "applying the profile failed: " + applied);
            c.ticks(5);
            list = posmsg(c);
            c.check(!list.contains("TK Live") && list.contains("TK Profile Only"),
                    "applying a profile replaced the shared Position Messages list: " + list);

            // ---- Cringe lines and Class Overrides only a profile had join the shared ones once ----
            Files.writeString(dirX.resolve("data/killer560smod-cringe/cringe-lines.txt"), "# a comment\ntk cringe only in a profile\n");
            String his = Files.readString(cringe).stripTrailing(); // edited by hand: no line break at the end
            String hisLast = his.substring(his.lastIndexOf('\n') + 1).strip();
            Files.writeString(cringe, his);
            Files.writeString(dirX.resolve("killer560smod-classoverrides.json"), "{\"overrides\": {\"TkPickOnly\": \"Mage\"}}");
            Files.deleteIfExists(marker2);
            int added = c.onClient(mc -> (Integer) Mod.staticCall("profiles.SharedContent", "mergeV2", ProfileDataCases.profilesDir()));
            c.note("second fold added " + added);
            @SuppressWarnings("unchecked")
            List<String> lines = c.onClient(mc -> (List<String>) Mod.staticCall("cringe.CringeLines", "all"));
            c.check(lines.contains("tk cringe only in a profile") && lines.contains(hisLast),
                    "a cringe line only a profile had, or his own last line (" + hisLast + "), was lost");
            boolean pick = c.onClient(mc -> (Boolean) Mod.staticCall("dungeonclass.ClassOverrides", "has", "TkPickOnly"));
            c.check(pick, "a class pick only a profile's old Class Overrides file had was lost");
            // ---- applying a profile whose cringe copy differs leaves the shared lines alone ----
            byte[] cringeNow = Files.readAllBytes(cringe);
            Path sData = ProfileDataCases.profilesDir().resolve(s).resolve("data/killer560smod-cringe");
            Files.createDirectories(sData);
            Files.writeString(sData.resolve("cringe-lines.txt"), "tk other profile line\n");
            applied = ProfileDataCases.apply(c, s);
            c.check(applied.startsWith("true"), "applying the profile again failed: " + applied);
            c.check(java.util.Arrays.equals(Files.readAllBytes(cringe), cringeNow), "applying a profile replaced the shared cringe lines");
        } finally {
            c.onClient(mc -> Mod.staticCall("dungeonclass.ClassOverrides", "clear", "TkPickOnly"));
            restore.end(c, s, x);
            put(settings, wasSettings);
            put(entries, wasEntries);
            put(cringe, wasCringe);
            put(marker2, wasMarker);
            c.onClient(mc -> {
                Mod.staticCall("posmsg.PosmsgConfig", "load");
                Mod.staticCall("cringe.CringeLines", "load");
                return null;
            });
        }
    }

    /** name=message of every Position Messages entry. */
    private static String posmsg(UiCase c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object e : (List<?>) Mod.call(Mod.staticCall("posmsg.PosmsgConfig", "getInstance"), "entries")) {
                out.add(R.get(e, "name") + "=" + R.get(e, "message"));
            }
            return String.join(", ", out);
        });
    }
}
