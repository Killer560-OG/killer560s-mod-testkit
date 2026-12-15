package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Mod solverpattern-1209 (killer560 12-09: Blaze's Fill Box and Show Order Lines belong in the Solver Highlight section, and
 * every solver follows the same pattern):
 * <ul>
 *   <li>1209-menu-solverpat-rows: on each solver card the highlight-type rows sit after the "Solver Highlight" switch, and the
 *       private Fill Box / Highlight Style rows are gone (Blaze, Tic Tac Toe) in favor of "Solver Highlight Style".</li>
 *   <li>1209-menu-solverpat-migrate: an old blazesolver fillBox / tictactoe fill value becomes the shared style once and the
 *       old key is gone from the file.</li>
 * </ul>
 */
final class SolverPattern1209Cases {

    private static final String ESP = "puzzlesolvers.SolverEspConfig";
    /** tab class, solver enum, rows that must sit after the Solver Highlight switch, rows that must not exist. */
    private static final String[][] TABS = {
            {"BlazeSolverTab", "BLAZE", "Show Order Lines|Solver Highlight Style", "Fill Box"},
            {"TicTacToeSolverTab", "TIC_TAC_TOE", "Show Prediction|Solver Highlight Style", "Highlight Style:"},
            {"BeamsSolverTab", "BEAMS", "Show Tracer", ""},
            {"WaterSolverTab", "WATER", "Show Tracer", ""},
            {"TeleportMazeSolverTab", "TELEPORT_MAZE", "Tracer To Best Pad|Current Cell Only|Best Pad Only", "Tracer Color"},
            {"LividSolverTab", "LIVID", "Draw Line To Livid", "Tracer Color"},
    };

    private SolverPattern1209Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1209-menu-solverpat-rows", SolverPattern1209Cases::rows);
        MenuSuite.test(s, "1209-menu-solverpat-migrate", SolverPattern1209Cases::migrate);
    }

    private static List<String> labels(Session c, String tab) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object t = Class.forName("com.killer560.hub.gui.tab." + tab).getConstructor().newInstance();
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

    private static int idx(List<String> l, String prefix) {
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).startsWith(prefix)) return i;
        }
        return -1;
    }

    static void rows(Session c) throws Exception {
        for (String[] t : TABS) {
            // A closed master switch builds no rows: open every card first, then restore.
            String cfgName = t[0].replace("Tab", "Config");
            Object cfg = c.onClient(mc -> Mod.cfg((cfgName.startsWith("Livid") ? "boss." : "puzzlesolvers.") + cfgName));
            c.ctx().runOnClient(mc -> Mod.call(cfg, "setEnabled", true));
            List<String> l = labels(c, t[0]);
            c.note(t[0] + ": " + l);
            c.check(l.stream().noneMatch(x -> x.startsWith("ERROR")), t[0] + " did not build: " + l);
            int sw = idx(l, "Solver Highlight:");
            c.check(sw >= 0, t[0] + " has no Solver Highlight switch: " + l);
            for (String r : t[2].split("[|]")) {
                int i = idx(l, r);
                c.check(i > sw && sw >= 0, t[0] + ": '" + r + "' is not after the Solver Highlight switch (row " + i + ", switch " + sw + "): " + l);
            }
            if (!t[3].isEmpty()) {
                c.check(idx(l, t[3]) < 0, t[0] + " still has a private '" + t[3] + "' row: " + l);
            }
        }
    }

    private static void oneMigrate(Session c, String cfgClass, String key, String solver, Path file) throws Exception {
        Path espFile = (Path) Mod.field(ESP, "CONFIG_PATH");
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        byte[] espWas = Files.exists(espFile) ? Files.readAllBytes(espFile) : null;
        try {
            for (boolean fill : new boolean[]{true, false}) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, "{\"enabled\":true,\"" + key + "\":" + fill + "}", StandardCharsets.UTF_8);
                c.ctx().runOnClient(mc -> Mod.staticCall(cfgClass, "load"));
                Object esp = c.onClient(mc -> Mod.cfg(ESP));
                Object got = c.onClient(mc -> Mod.call(esp, "getWaypointStyle", Mod.enumValue(ESP + "$Solver", solver)));
                c.check(String.valueOf(got).equals(fill ? "FULL" : "OUTLINE"), cfgClass + " old " + key + "=" + fill + " migrated to " + got);
                String now = Files.readString(file, StandardCharsets.UTF_8);
                c.check(!now.contains("\"" + key + "\"") && now.contains("\"enabled\""), cfgClass + " file still holds " + key + " or lost its switch: " + now);
            }
        } finally {
            if (was != null) Files.write(file, was); else Files.deleteIfExists(file);
            if (espWas != null) Files.write(espFile, espWas); else Files.deleteIfExists(espFile);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(ESP, "load");
                Mod.staticCall(cfgClass, "load");
            });
        }
    }

    static void migrate(Session c) throws Exception {
        oneMigrate(c, "puzzlesolvers.BlazeSolverConfig", "fillBox", "BLAZE", (Path) Mod.field("puzzlesolvers.BlazeSolverConfig", "CONFIG_PATH"));
        oneMigrate(c, "puzzlesolvers.TicTacToeSolverConfig", "fill", "TIC_TAC_TOE", (Path) Mod.field("puzzlesolvers.TicTacToeSolverConfig", "CONFIG_PATH"));
    }
}
