package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 1208-map-mimic-default-off: Funny Map's Show Mimic Room is OFF by default, and a file saved by the old default-ON
 * build (key showMimicRoom=true) does not turn the advance mimic scan on. Asserts the load acted by reading the setting
 * back after loading a file that has Funny Map on. Cheat: turning it on switches the scan on; legit: never.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class MapMimicDefaultTests implements FabricClientGameTest {

    static final String CASE = "1208-map-mimic-default-off";
    private static final String CONFIG = "com.killer560.hub.livemap.LiveMapConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.runOnClient(mc -> {
            Path file = (Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "config",
                    new Class<?>[]{String.class}, new Object[]{"killer560smod-livemap.json"});
            byte[] old = null;
            try {
                if (Files.exists(file)) {
                    old = Files.readAllBytes(file);
                }
                Files.createDirectories(file.getParent());
                Files.writeString(file, "{\"funnyMap\":true,\"showMimicRoom\":true}", StandardCharsets.UTF_8);
                ModUnderTest.staticCall(CONFIG, "load");
                Object cfg = ModUnderTest.config(CONFIG);
                if ((Boolean) dev.testkit.gametest.mod.Mod.call(cfg, "isShowMimicRoomRaw")
                        || (Boolean) dev.testkit.gametest.mod.Mod.call(cfg, "isMimicScan")) {
                    throw new AssertionError("an old showMimicRoom=true file turned the mimic scan on");
                }
                ModUnderTest.set(cfg, "setShowMimicRoom", true);
                boolean scan = (Boolean) dev.testkit.gametest.mod.Mod.call(cfg, "isMimicScan");
                boolean cheat = dev.testkit.gametest.mod.Mod.isCheat();
                if (scan != cheat) {
                    throw new AssertionError("with the setting ON the scan reads " + scan + " on a "
                            + (cheat ? "cheat" : "legit") + " jar");
                }
                System.out.println("[" + CASE + "] PASS - default OFF after an old ON file; ON -> scan " + scan);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            } finally {
                try {
                    if (old != null) {
                        Files.write(file, old);
                    } else {
                        Files.deleteIfExists(file);
                    }
                } catch (java.io.IOException ignored) {
                }
                ModUnderTest.staticCall(CONFIG, "load");
            }
        });
    }
}
