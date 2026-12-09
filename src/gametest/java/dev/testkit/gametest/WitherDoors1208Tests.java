package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 1208-witherdoors-setting: the Render Distance slider is gone (no getter or setter, an old saved "renderDistance" is
 * ignored and not written back) and Show Through Walls exists in both builds, defaults OFF, saves, loads, and is what
 * turns the no-depth drawing on while Show All Doors is off. The door box is a pure function of the door (fixed growth,
 * nothing from the player's spot), so every frame draws the same vertices at any distance.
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
                    Object b1 = Mod.staticCall("witherdoors.WitherDoorsFeature", "doorBox", 100, 200, 69.0, true);
                    Object b2 = Mod.staticCall("witherdoors.WitherDoorsFeature", "doorBox", 100, 200, 69.0, true);
                    net.minecraft.world.phys.AABB bb = (net.minecraft.world.phys.AABB) b1;
                    if (!b1.equals(b2)) {
                        return "the same door gave two different boxes: " + b1 + " vs " + b2;
                    }
                    if (Math.abs(bb.getZsize() - 3.12) > 1e-6 || Math.abs(bb.getXsize() - 3.22) > 1e-6) {
                        return "door box is not the fixed 0.06 growth over the door's 3.0 x 3.1 wall: " + bb;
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
                    Files.writeString(file, saved.replace("\"showThroughWalls\": true", "\"showThroughWalls\": false").replace("\"showThroughWalls\":true", "\"showThroughWalls\":false").replace("\"enabled\"", "\"renderDistance\": 40,\n  \"enabled\""));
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
