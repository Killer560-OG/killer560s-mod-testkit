package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;

/** 1223-logic-import-path (mod reportpath-1223): an etherwarp waypoint import opens a file on this PC, never one named by a
 *  network path. The network path here is this PC's own drive share, so nothing leaves the PC.
 *  1223-logic-import-names: a sound, music or background name from a shared profile that is no file name, or leads out of the
 *  folder, is a missing file, never an exception. */
final class ImportPath1223Cases {
    private static final String ROOM = "Nope Room 1223";
    private static final String STORE = "etherwarp.EtherwarpWaypointsStore";

    private ImportPath1223Cases() {
    }

    static void importPath(LogicCase c) throws Exception {
        Path file = Files.createTempFile(Path.of("").toAbsolutePath(), "import-path-1223", ".json");
        try {
            Files.writeString(file, "{\"" + ROOM + "\":[{\"x\":1.0,\"y\":70.0,\"z\":2.0,\"color\":\"#00FF00FF\",\"filled\":true,\"depth\":true}]}");
            String local = file.toString();
            String share = "\\\\localhost\\" + local.charAt(0) + "$" + local.substring(2);
            if (local.charAt(1) == ':' && Files.isRegularFile(Path.of(share))) {
                for (String typed : new String[]{share, "\"" + share + "\"", share.replace('\\', '/')}) {
                    String said = run(typed);
                    c.check("not opened: " + typed, said.contains("not an Odin waypoint export"), said);
                }
            } else {
                c.skip("network path", "this PC's own drive share is not readable: " + share);
            }
            String said = run("\"" + local + "\"");
            c.check("a file on this PC still imports", said.contains("Imported 1 waypoints in 1 rooms"), said);
        } finally {
            Files.deleteIfExists(file);
            Mod.staticCall(STORE, "clearRoom", ROOM);
            Mod.staticCall(STORE, "save");
        }
    }

    static void importNames(LogicCase c) throws Exception {
        for (String name : new String[]{"a?b", "a\0b", "../up", "C:/up"}) {
            c.check("background " + name, ask("menuthemes.ThemeBackgrounds", "label", "gif:" + name + ".gif").contains("(missing)"),
                    ask("menuthemes.ThemeBackgrounds", "label", "gif:" + name + ".gif"));
            c.check("video " + name, ask("menuthemes.ThemeBackgrounds", "label", "video:" + name).contains("(missing)"),
                    ask("menuthemes.ThemeBackgrounds", "label", "video:" + name));
            c.check("music " + name, ask("menuthemes.ThemeMusicFiles", "label", "import:" + name + ".ogg").contains("(missing)"),
                    ask("menuthemes.ThemeMusicFiles", "label", "import:" + name + ".ogg"));
            c.eq("click sound " + name, "null", ask("clicksound.ClickSounds", "make", "import:" + name + ".ogg", 0.5f));
        }
        Path gif = ((Path) Mod.staticCall("menuthemes.ThemeBackgrounds", "folder")).resolve("probe 1223.gif");
        Path ogg = ((Path) Mod.staticCall("menuthemes.ThemeMusicFiles", "folder")).resolve("probe 1223.ogg");
        Path click = ((Path) Mod.staticCall("clicksound.ClickSounds", "importDir")).resolve("probe 1223.ogg");
        try {
            for (Path p : new Path[]{gif, ogg, click}) {
                Files.createDirectories(p.getParent());
                Files.write(p, new byte[]{1});
            }
            c.eq("a background in the folder", "probe 1223 (GIF)", ask("menuthemes.ThemeBackgrounds", "label", "gif:probe 1223.gif"));
            c.eq("a track in the folder", "probe 1223", ask("menuthemes.ThemeMusicFiles", "label", "import:probe 1223.ogg"));
            c.check("a click sound in the folder", ask("clicksound.ClickSounds", "make", "import:probe 1223.ogg", 0.5f).contains("SoundInstance"),
                    ask("clicksound.ClickSounds", "make", "import:probe 1223.ogg", 0.5f));
        } finally {
            for (Path p : new Path[]{gif, ogg, click}) Files.deleteIfExists(p);
        }
    }

    /** The answer as text, or what it threw. */
    private static String ask(String owner, String method, Object... args) {
        try {
            return String.valueOf(Mod.staticCall(owner, method, args));
        } catch (Throwable t) {
            Throwable r = t;
            while (r.getCause() != null) r = r.getCause();
            return "threw " + r;
        }
    }

    private static String run(String source) {
        return (String) Mod.staticCall("etherwarp.EtherwarpFeature", "importOdin", source);
    }
}
