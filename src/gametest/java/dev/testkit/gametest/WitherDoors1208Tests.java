package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 1208-witherdoors-setting: the Render Distance slider is gone (no getter or setter, an old saved "renderDistance" is
 * ignored and not written back) and Show Through Walls exists in both builds, defaults OFF, saves, loads, and is what
 * turns the no-depth drawing on while Show All Doors is off.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class WitherDoors1208Tests implements FabricClientGameTest {

    private static final String CFG = "witherdoors.WitherDoorsConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Scenario.run(ctx, "1208-witherdoors-setting", (server, scenario) -> { }, (server, scenario) -> {
            String why = ctx.computeOnClient(mc -> {
                try {
                    Object cfg = Mod.cfg(CFG);
                    Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-witherdoors.json");
                    for (String gone : new String[]{"getRenderDistance", "setRenderDistance"}) {
                        for (var m : Mod.cls(CFG).getMethods()) {
                            if (m.getName().equals(gone)) {
                                return gone + " still exists";
                            }
                        }
                    }
                    Mod.set(CFG, "setShowAllDoors", false);
                    Mod.set(CFG, "setShowThroughWalls", false);
                    if ((Boolean) Mod.call(cfg, "isThroughWalls")) {
                        return "through walls with both switches off";
                    }
                    Mod.set(CFG, "setShowThroughWalls", true);
                    if (!(Boolean) Mod.call(cfg, "isThroughWalls")) {
                        return "Show Through Walls on did not draw through walls (cheat=" + Mod.isCheat() + ")";
                    }
                    Mod.call(cfg, "save");
                    String saved = Files.readString(file);
                    if (!saved.contains("\"showThroughWalls\": true") && !saved.contains("\"showThroughWalls\":true")) {
                        return "showThroughWalls not saved: " + saved;
                    }
                    if (saved.contains("renderDistance")) {
                        return "renderDistance still written";
                    }
                    Files.writeString(file, saved.replace("\"enabled\"", "\"renderDistance\": 40,\n  \"showThroughWalls\": false,\n  \"enabled\""));
                    Mod.staticCall(CFG, "load");
                    if ((Boolean) Mod.call(Mod.cfg(CFG), "isShowThroughWalls")) {
                        return "load did not read showThroughWalls false";
                    }
                    Mod.call(Mod.cfg(CFG), "save");
                    if (Files.readString(file).contains("renderDistance")) {
                        return "old renderDistance came back on save";
                    }
                    return null;
                } catch (Throwable t) {
                    return "threw " + t;
                } finally {
                    try {
                        Mod.set(CFG, "setShowThroughWalls", false);
                        Mod.call(Mod.cfg(CFG), "save");
                    } catch (Throwable ignored) {
                        // best effort restore
                    }
                }
            });
            if (why != null) {
                throw new AssertionError("witherdoors setting: " + why);
            }
        });
    }
}
