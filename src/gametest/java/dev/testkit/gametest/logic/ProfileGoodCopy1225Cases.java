package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * 1225-logic-profile-goodcopy: a settings file that a crash or a power loss left damaged costs nothing while a profile is active. The
 * damaged file never replaces the profile's copy, the copy is put back at the next start, a damaged copy is made again from the good
 * file, and the packed auction history is no damaged settings file.
 */
final class ProfileGoodCopy1225Cases {

    private static final String PM = "profiles.ProfileManager";
    private static final String PROFILE = "tk1225-goodcopy";
    private static final String GOOD = "{\"kept\":1}";

    private ProfileGoodCopy1225Cases() {
    }

    static void run(LogicCase c) throws Exception {
        Path marker = (Path) Mod.field(PM, "ACTIVE_MARKER");
        byte[] active = Files.exists(marker) ? Files.readAllBytes(marker) : null;
        Path dir = ((Path) Mod.field(PM, "PROFILES_DIR")).resolve(PROFILE);
        Path live = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-tkgoodcopy.json");
        Path stored = dir.resolve(live.getFileName().toString());
        Path history = (Path) Mod.field("auction.ah.AhMarket", "HISTORY_PATH");
        byte[] packed = Files.exists(history) ? Files.readAllBytes(history) : null;
        // A power loss leaves a file of the right size that is all zeros.
        byte[] zeros = new byte[GOOD.length()];
        // The auto-save looks every two seconds under this same lock.
        synchronized (Mod.cls(PM)) {
            try {
                Files.createDirectories(dir);
                Files.createDirectories(live.getParent());
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, PROFILE);
                Files.writeString(live, GOOD);
                nextStart();
                Mod.staticCall(PM, "syncActiveProfile");
                c.eq("control: the auto-save copies the setting into the profile", GOOD, Files.readString(stored));

                Files.write(live, zeros);
                Files.setLastModifiedTime(live, FileTime.fromMillis(System.currentTimeMillis() + 10_000));
                nextStart();
                Mod.staticCall(PM, "syncActiveProfile");
                c.eq("the damaged file did not replace the profile's copy", GOOD, text(stored));

                Files.writeString(stored, GOOD);
                Mod.staticCall("util.ConfigJson", "backupUnreadableSettings");
                c.eq("at the next start the profile's copy is back", GOOD, text(live));
                List<Path> kept = kept(live);
                c.check("the damaged file is still kept aside: " + kept,
                        kept.size() == 1 && Arrays.equals(Files.readAllBytes(kept.get(0)), zeros));

                Files.writeString(live, GOOD);
                Files.write(stored, zeros);
                Files.setLastModifiedTime(stored, Files.getLastModifiedTime(live));
                nextStart();
                Mod.staticCall(PM, "syncActiveProfile");
                c.eq("a damaged copy in the profile is made again", GOOD, text(stored));

                ByteArrayOutputStream gz = new ByteArrayOutputStream();
                try (GZIPOutputStream out = new GZIPOutputStream(gz)) {
                    out.write(("{\"bin\":{\"TK" + System.nanoTime() + "\":[1,2]},\"sales\":{}}").getBytes(StandardCharsets.UTF_8));
                }
                Files.createDirectories(history.getParent());
                Files.write(history, gz.toByteArray());
                List<Path> before = kept(history);
                Mod.staticCall("util.ConfigJson", "backupUnreadableSettings");
                c.eq("the packed auction history is not kept aside as damaged", before, kept(history));
            } finally {
                put(marker, active);
                put(history, packed);
                for (Path p : kept(live)) {
                    Files.deleteIfExists(p);
                }
                Files.deleteIfExists(live);
                if (Files.isDirectory(dir)) {
                    Mod.staticCall("profiles.ProfileData", "deleteRecursive", dir);
                }
                nextStart();
            }
        }
    }

    /** What the auto-save knows right after a start: nothing. */
    private static void nextStart() {
        Mod.setField(PM, "lastSyncedProfile", null);
        Mod.setField(PM, "lastLiveNames", null);
    }

    private static List<Path> kept(Path file) throws Exception {
        String name = file.getFileName().toString();
        Path dir = ((Path) Mod.staticCall("util.ModPaths", "root")).resolve((String) Mod.field("util.ModPaths", "RETIRED"))
                .resolve(file.toAbsolutePath().getParent().getFileName().toString());
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().startsWith(name.substring(0, name.length() - 5) + ".broken")).sorted().toList();
        }
    }

    private static String text(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\0", "0");
    }

    private static void put(Path file, byte[] was) throws Exception {
        if (was == null) {
            Files.deleteIfExists(file);
        } else {
            Files.write(file, was);
        }
    }
}
