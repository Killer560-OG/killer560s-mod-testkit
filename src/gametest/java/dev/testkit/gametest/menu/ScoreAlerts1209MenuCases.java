package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1209-menu-scorealerts-sections (scorealerts-1209; killer560: "split them up a bit better between 270 and 300. Remove
 * the preview buttons as well"): with the calculator off and on, the Score Calculator card has a "270 Score Alert"
 * header with its Title, Party Message and boxes, then a "300 Score Alert" header with its own, and no Preview row.
 */
final class ScoreAlerts1209MenuCases {

    private static final String CFG = "scorecalc.ScoreCalculatorConfig";
    private static final String TAB = "com.killer560.hub.gui.tab.ScoreCalculatorTab";

    private ScoreAlerts1209MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1209-menu-scorealerts-sections", ScoreAlerts1209MenuCases::sections);
    }

    private static List<String> labels(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                List<?> w = (List<?>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                        Runnable.class).invoke(tab, 0, 0, 360, (Runnable) () -> { });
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

    private static int at(List<String> l, String prefix) {
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    static void sections(Session c) throws Exception {
        Object cfg = c.onClient(mc -> Mod.staticCall(CFG, "getInstance"));
        boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isEnabled"));
        boolean t270 = c.onClient(mc -> (Boolean) Mod.call(cfg, "isTitle270"));
        boolean t300 = c.onClient(mc -> (Boolean) Mod.call(cfg, "isTitle300"));
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setTitle270", false);
                Mod.call(cfg, "setTitle300", false);
            });
            List<String> off = labels(c);
            c.check(at(off, "270 Title Text") < 0 && at(off, "300 Title Text") < 0,
                    "a title text box shows with its title off: " + off);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setTitle270", true);
                Mod.call(cfg, "setTitle300", true);
            });
            for (boolean on : new boolean[]{false, true}) {
                c.ctx().runOnClient(mc -> Mod.call(cfg, "setEnabled", on));
                List<String> l = labels(c);
                String where = "calculator " + (on ? "on" : "off") + ": " + l;
                c.check(at(l, "Preview") < 0, "a Preview row is still there, " + where);
                c.check(at(l, "Score Alerts") < 0, "the single Score Alerts header is still there, " + where);
                int[] i = {at(l, "270 Score Alert"), at(l, "270 Title"), at(l, "270 Party Message"),
                        at(l, "300 Score Alert"), at(l, "300 Title"), at(l, "300 Party Message")};
                boolean ordered = i[0] >= 0;
                for (int k = 1; k < i.length; k++) {
                    ordered &= i[k] > i[k - 1];
                }
                c.check(ordered, "270 and 300 rows are not in two separate sections " + java.util.Arrays.toString(i) + ", " + where);
                c.check(at(l, "270 Title Text") > i[1] && at(l, "270 Title Text") < i[2] && at(l, "300 Title Text") > i[3],
                        "a title text box label is missing from its section, " + where);
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setEnabled", was);
                Mod.call(cfg, "setTitle270", t270);
                Mod.call(cfg, "setTitle300", t300);
            });
        }
    }
}
