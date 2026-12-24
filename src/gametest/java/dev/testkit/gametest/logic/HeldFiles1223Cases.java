package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings that were not read must not be saved over (mod auditdata-1223).
 * <ul>
 *   <li>1223-logic-config-held: a setting file another program holds while it is read is not saved over; once it can be read
 *       again its content is back and saving works.</li>
 *   <li>1223-logic-posmsg-held: the same for the Position Messages list, whichever file the build keeps it in.</li>
 *   <li>1223-logic-melody-standin: a switch pressed before the Melody settings were read changes only that switch.</li>
 * </ul>
 * All three run on origin too (nothing here is new API) and fail there on the lost setting.
 */
final class HeldFiles1223Cases {

    private static final String CJ = "util.ConfigJson";
    private static final String PC = "posmsg.PosmsgConfig";
    private static final String MC = "melody.MelodyHudConfig";

    private HeldFiles1223Cases() {
    }

    interface Work {
        void run() throws Exception;
    }

    /** Runs {@code work} while the whole file is locked, as by another program: a read of it fails with an IOException. */
    private static void held(LogicCase c, Path file, Work work) throws Exception {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE); FileLock lock = ch.lock()) {
            boolean stopped = false;
            try {
                Files.readString(file);
            } catch (IOException e) {
                stopped = true;
            }
            c.check("the lock stops a read of " + file.getFileName(), stopped && lock.isValid());
            work.run();
        }
    }

    static void config(LogicCase c) throws Exception {
        Path file = Files.createTempDirectory("tk-held").resolve("killer560smod-tk-held.json");
        String his = "{\"kept\": 7}";
        JsonObject defaults = new JsonObject();
        defaults.addProperty("kept", 0);
        try {
            Files.writeString(file, his);
            held(c, file, () -> c.check("a held file gives no settings", Mod.staticCall(CJ, "read", file) == null));
            Mod.staticCall(CJ, "write", file, defaults);
            c.eq("the file after a save that never read it", his, Files.readString(file));
            JsonObject back = (JsonObject) Mod.staticCall(CJ, "read", file);
            c.check("its settings are back with the next read", back != null && back.get("kept").getAsInt() == 7, String.valueOf(back));
            Mod.staticCall(CJ, "write", file, defaults);
            c.check("and a save after that read is written", !Files.readString(file).contains("7"), Files.readString(file));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.getParent());
        }
    }

    static void posmsg(LogicCase c) throws Exception {
        Path settings = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-posmsg.json");
        Path entries = settings.resolveSibling("killer560smod-posmsg-entries.json");
        byte[] wasSettings = bytes(settings);
        byte[] wasEntries = bytes(entries);
        try {
            Files.createDirectories(settings.getParent());
            Files.writeString(settings, "{\"enabled\": false, \"entries\": [{\"id\": \"tk-held\", \"name\": \"TK Held\", \"message\": \"his own\","
                    + " \"x\": 1, \"y\": 2, \"z\": 3}]}");
            Files.deleteIfExists(entries);
            Mod.staticCall(PC, "load");
            Path list = Files.exists(entries) ? entries : settings;
            c.check("his message is saved in " + list.getFileName(), Files.readString(list).contains("TK Held"));
            held(c, list, () -> Mod.staticCall(PC, "load"));
            c.check("nothing was read", !names().contains("TK Held"), String.valueOf(names()));
            Mod.call(Mod.staticCall(PC, "getInstance"), "save"); // what any change in the tab does
            c.check("his message is still in the file after a save", Files.readString(list).contains("TK Held"));
            Mod.staticCall(PC, "load");
            c.check("and back in the list with the next read", names().contains("TK Held"), String.valueOf(names()));
        } finally {
            put(settings, wasSettings);
            put(entries, wasEntries);
            Mod.staticCall(PC, "load");
        }
    }

    /** On the client thread, as the menu and the HUD call it. */
    static void melody(LogicCase c) throws Exception {
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-teammelody.json");
        byte[] was = bytes(file);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"hudEnabled\": true, \"shareProgress\": false}");
            Mod.setField(MC, "instance", null);
            Object early = Mod.staticCall(MC, "getInstance");
            c.eq("before the read the render thread gets defaults", false, Mod.call(early, "isHudEnabledRaw"));
            Mod.call(early, "setShareProgress", true);
            Mod.call(early, "save");
            Object now = Mod.staticCall(MC, "ensureLoaded");
            c.eq("Share Progress, pressed before the read", true, Mod.call(now, "isShareProgress"));
            c.eq("the HUD switch he never touched", true, Mod.call(now, "isHudEnabledRaw"));
            Mod.staticCall(MC, "load");
            now = Mod.staticCall(MC, "getInstance");
            c.eq("both on disk", "true true", Mod.call(now, "isHudEnabledRaw") + " " + Mod.call(now, "isShareProgress"));
        } finally {
            put(file, was);
            Mod.staticCall(MC, "load");
        }
    }

    private static List<String> names() {
        List<String> out = new ArrayList<>();
        for (Object e : (List<?>) Mod.call(Mod.staticCall(PC, "getInstance"), "entries")) {
            out.add(String.valueOf(Mod.field(e, "name")));
        }
        return out;
    }

    private static byte[] bytes(Path p) throws IOException {
        return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
    }

    private static void put(Path p, byte[] before) throws IOException {
        if (before == null) {
            Files.deleteIfExists(p);
        } else {
            Files.write(p, before);
        }
    }
}
