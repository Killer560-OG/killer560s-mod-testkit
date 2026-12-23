package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;

/** 1223-logic-import-path (mod reportpath-1223): an etherwarp waypoint import opens a file on this PC, never one named by a
 *  network path. The network path here is this PC's own drive share, so nothing leaves the PC. */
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

    private static String run(String source) {
        return (String) Mod.staticCall("etherwarp.EtherwarpFeature", "importOdin", source);
    }
}
