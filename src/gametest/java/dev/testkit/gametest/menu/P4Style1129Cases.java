package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Mod p4style-1129 (killer560 11-29: "the p4 platform highlight needs the same waypoint options as the rest of the waypoint styles"):
 * <ul>
 *   <li>1129-menu-p4style-rows: the P4 Platform Highlight tab carries the shared solver rows (switch, through walls, style,
 *       color, line width) and no longer the old Filled Box / Color rows; the style row shows the P4 entry's style, and
 *       the renderer's color channel for slot 0 is the pick, else the cyan the feature passes.</li>
 *   <li>1129-menu-p4style-migrate: an old P4 file ("filled", "color") is folded into the shared solver settings once and
 *       the P4 file no longer holds them.</li>
 * </ul>
 */
final class P4Style1129Cases {

    private static final String ESP = "puzzlesolvers.SolverEspConfig";
    private static final String P4 = "p4platform.P4PlatformHighlightConfig";

    private P4Style1129Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1129-menu-p4style-rows", P4Style1129Cases::rows);
        MenuSuite.test(s, "1129-menu-p4style-migrate", P4Style1129Cases::migrate);
    }

    private static List<String> labels(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object t = Class.forName("com.killer560.hub.gui.tab.P4PlatformHighlightTab").getConstructor().newInstance();
                List<?> w = (List<?>) t.getClass().getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                        .invoke(t, 0, 0, 360, (Runnable) () -> { });
                for (Object o : w) {
                    Object msg = o.getClass().getMethod("getMessage").invoke(o);
                    out.add(String.valueOf(msg.getClass().getMethod("getString").invoke(msg)).replaceAll("§.", "").trim());
                }
            } catch (ReflectiveOperationException e) {
                out.add("ERROR " + e);
            }
            return out;
        });
    }

    private static boolean has(List<String> l, String prefix) {
        return l.stream().anyMatch(x -> x.startsWith(prefix));
    }

    private static Object p4() {
        return Mod.enumValue(ESP + "$Solver", "P4_PLATFORM");
    }

    private static Object style(String name) {
        return Mod.enumValue(ESP + "$WaypointStyle", name);
    }

    static void rows(Session c) throws Exception {
        Object esp = c.onClient(mc -> Mod.cfg(ESP));
        Object sv = p4();
        c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(P4), "setEnabled", true));
        c.ctx().runOnClient(mc -> Mod.call(esp, "setWaypointStyle", sv, style("OUTLINE")));
        List<String> l = labels(c);
        c.note("P4 tab: " + l);
        for (String r : new String[]{"Solver Highlight:", "Solver Highlight Through Walls", "Solver Highlight Style: Outline",
                "Solver Highlight Color:", "Solver Highlight Line Width"}) {
            c.check(has(l, r), "the P4 Platform Highlight tab has no '" + r + "' row: " + l);
        }
        c.check(!has(l, "Filled Box") && !has(l, "Color:"), "the old Filled Box / Color rows are still there: " + l);
        c.ctx().runOnClient(mc -> Mod.call(esp, "setWaypointStyle", sv, style("FULL")));
        c.check(has(labels(c), "Solver Highlight Style: Fill"), "the style row does not show Fill after the P4 style is Fill");
        // The renderer's color for the P4 box: the picked slot 0, else the cyan 33FFFF the feature passes.
        c.ctx().runOnClient(mc -> Mod.call(esp, "setColor", sv, 0, 0xFF102030));
        float red = (Float) c.onClient(mc -> Mod.staticCall("puzzlesolvers.SolverEspRender", "ch", Mod.call(esp, "getColor", sv, 0), 16, 0.2f));
        c.check(Math.abs(red - 0x10 / 255f) < 0.001f, "the renderer's red channel for a picked P4 color is " + red);
        c.ctx().runOnClient(mc -> Mod.call(esp, "setColor", sv, 0, 0));
        float dflt = (Float) c.onClient(mc -> Mod.staticCall("puzzlesolvers.SolverEspRender", "ch", Mod.call(esp, "getColor", sv, 0), 16, 0.2f));
        c.check(dflt == 0.2f, "an unset P4 color must draw the feature's cyan, red channel " + dflt);
        c.ctx().runOnClient(mc -> Mod.call(esp, "setWaypointStyle", sv, style("OUTLINE")));
        c.ctx().runOnClient(mc -> Mod.call(esp, "save"));
    }

    static void migrate(Session c) throws Exception {
        Path p4File = (Path) Mod.field(P4, "CONFIG_PATH");
        Path espFile = (Path) Mod.field(ESP, "CONFIG_PATH");
        byte[] p4Was = Files.exists(p4File) ? Files.readAllBytes(p4File) : null;
        byte[] espWas = Files.exists(espFile) ? Files.readAllBytes(espFile) : null;
        try {
            for (boolean filled : new boolean[]{true, false}) {
                Files.createDirectories(p4File.getParent());
                Files.writeString(p4File, "{\"enabled\":true,\"filled\":" + filled + ",\"color\":" + 0x44AA66 + "}", StandardCharsets.UTF_8);
                c.ctx().runOnClient(mc -> Mod.staticCall(P4, "load"));
                Object esp = c.onClient(mc -> Mod.cfg(ESP));
                Object got = c.onClient(mc -> Mod.call(esp, "getWaypointStyle", p4()));
                c.check(String.valueOf(got).equals(filled ? "FULL" : "OUTLINE"), "old filled=" + filled + " migrated to style " + got);
                int col = (Integer) c.onClient(mc -> Mod.call(esp, "getColor", p4(), 0));
                c.check((col & 0xFFFFFF) == 0x44AA66, "old color migrated to " + Integer.toHexString(col));
                String now = Files.readString(p4File, StandardCharsets.UTF_8);
                c.check(!now.contains("filled") && !now.contains("color") && now.contains("\"enabled\""),
                        "the P4 file still holds the moved settings or lost its switch: " + now);
                c.check((Boolean) c.onClient(mc -> Mod.call(Mod.cfg(P4), "isEnabledRaw")), "the P4 switch was lost in the migration");
            }
        } finally {
            if (p4Was != null) Files.write(p4File, p4Was); else Files.deleteIfExists(p4File);
            if (espWas != null) Files.write(espFile, espWas); else Files.deleteIfExists(espFile);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(ESP, "load");
                Mod.staticCall(P4, "load");
                return null;
            });
        }
    }
}
