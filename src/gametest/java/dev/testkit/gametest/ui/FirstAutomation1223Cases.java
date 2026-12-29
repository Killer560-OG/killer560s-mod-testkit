package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 1223-ui-firstuse-automations (automation-start-hitches-1223), cheat jar only, at the title screen before any world: in
 * killer560's logs Dungeons Autopilot's first start loaded its classes and read the 387 KB routes file in its first ticks
 * (four frames of 52 to 80 ms), and Auto Livid's loaded the walk classes and planned with them in one tick of 96 ms.
 * Classes and routes file are there by now.
 */
final class FirstAutomation1223Cases {

    private static final List<String> PACKAGES = List.of("autoclear", "autosecret", "livemap.autoclear", "autoroutes", "pathfinding");

    private FirstAutomation1223Cases() {
    }

    static void automations(UiCase c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the automations are cheat-only");
            return;
        }
        List<String> all = new ArrayList<>();
        for (String p : PACKAGES) {
            var dir = FabricLoader.getInstance().getModContainer("killer560smod")
                    .flatMap(m -> m.findPath("com/killer560/hub/" + p.replace('.', '/'))).orElseThrow();
            try (var files = Files.newDirectoryStream(dir, "*.class")) {
                files.forEach(f -> all.add("com.killer560.hub." + p + "." + f.getFileName().toString().replace(".class", "")));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        List<String> late = notLoaded(all);
        Object routes = Mod.staticField("autoroutes.RouteStore", "instance");
        for (int i = 0; i < 40 && (!late.isEmpty() || routes == null); i++) {
            c.ticks(5);
            late = notLoaded(all);
            routes = Mod.staticField("autoroutes.RouteStore", "instance");
        }
        c.note(all.size() + " classes, " + late.size() + " not loaded before the first automation starts: "
                + late.stream().limit(40).toList() + "; routes file " + (routes == null ? "not read" : "read"));
        c.check(all.size() > 200, "control: only " + all.size() + " classes found in the jar");
        c.check(late.isEmpty(), late.size() + " classes are loaded in an automation's first ticks: " + late.stream().limit(12).toList());
        c.check(routes != null, "the routes file is read in the tick that first asks for a route");
        c.check(routes == c.onClient(mc -> Mod.staticCall("autoroutes.RouteStore", "getInstance")),
                "the tick that asks for a route reads the file again");
    }

    private static List<String> notLoaded(List<String> names) {
        return names.stream().filter(n -> !FabricLauncherBase.getLauncher().isClassLoaded(n)).toList();
    }
}
