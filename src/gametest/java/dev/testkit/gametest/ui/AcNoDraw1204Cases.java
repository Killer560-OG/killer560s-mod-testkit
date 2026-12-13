package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Method;

/**
 * 1204-ac-nodraw (killer560 2026-12-04, asked several times): ClearExecutor draws nothing in the world, for any caller
 * (Auto Clear, Dungeons Autopilot, Interactive Map, Auto Fairy Souls). The green waypoint boxes and orange lines came from
 * a world render hook that drew every ClearNode; with it gone no node has a render method and the executor has no
 * drawn-nodes counter or quiet-path switch. Fails on a jar that still has the hook.
 */
final class AcNoDraw1204Cases {

    private AcNoDraw1204Cases() {
    }

    static void noDraw(UiCase c) {
        Class<?> node = Mod.cls("livemap.autoclear.ClearNode");
        Class<?> exec = Mod.cls("livemap.autoclear.ClearExecutor");
        int checked = 0;
        for (Class<?> k : new Class<?>[]{node, exec}) {
            for (Method m : k.getDeclaredMethods()) {
                checked++;
                c.check(!m.getName().equals("render") && !m.getName().equals("nodesDrawn") && !m.getName().equals("quietNextPath"),
                        k.getSimpleName() + "." + m.getName() + " is still there: Auto Clear would draw waypoint boxes and lines");
                for (Class<?> p : m.getParameterTypes()) {
                    c.check(!p.getSimpleName().equals("LevelRenderContext"),
                            k.getSimpleName() + "." + m.getName() + " takes a LevelRenderContext (world drawing)");
                }
            }
        }
        c.check(checked > 20, "only " + checked + " methods inspected: the classes did not load as expected");
    }
}
