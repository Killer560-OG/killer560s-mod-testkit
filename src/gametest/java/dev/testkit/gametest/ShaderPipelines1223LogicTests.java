package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.renderer.RenderPipelines;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1223-logic-shader-pipelines: with a shader pack on, the shader mod skips every world draw whose render pipeline no one
 * named to it, so each world pipeline of the mod must be handed to its API at start (the stand-in
 * {@code net.irisshaders.iris.api.v0.IrisApi} records them): fills as BASIC, lines as LINES. A pipeline of the mod that is
 * neither named nor known to draw on menus only fails here, so a new one is not forgotten.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ShaderPipelines1223LogicTests implements FabricClientGameTest {
    private static final String NAME = "1223-logic-shader-pipelines";
    /** Drawn on menus, which the shader mod leaves alone. */
    private static final Set<String> MENU_ONLY = Set.of("amber_aurora", "ocean_falls", "scoreboard_blur");

    @Override
    @SuppressWarnings("unchecked")
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Map<String, String> named;
        try {
            named = (Map<String, String>) Class.forName("net.irisshaders.iris.api.v0.IrisApi").getField("ASSIGNED").get(null);
        } catch (ReflectiveOperationException e) {
            Scenario.skipped(NAME, "other mods are in this run: no stand-in");
            return;
        }
        List<String> problems = new ArrayList<>();
        Set<String> ours = new TreeSet<>();
        for (Field f : RenderPipelines.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && Map.class.isAssignableFrom(f.getType())) {
                try {
                    f.setAccessible(true);
                    ((Map<?, ?>) f.get(null)).keySet().stream().map(String::valueOf)
                            .filter(id -> id.startsWith("killer560smod:")).forEach(ours::add);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
        }
        int world = 0;
        for (String id : ours) {
            String name = id.substring(id.indexOf('/') + 1);
            if (id.contains("oit") || MENU_ONLY.contains(name) || name.startsWith("scene_")) {
                continue;
            }
            world++;
            String want = name.contains("lines") ? "LINES" : "BASIC";
            if (!want.equals(named.get(id))) {
                problems.add(id + ": named as " + named.get(id) + ", wanted " + want);
            }
        }
        System.out.println("[" + NAME + "] pipelines of the mod: " + ours + "; named: " + named);
        if (world < 8) {
            problems.add("only " + world + " world pipelines found: " + ours);
        }
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
