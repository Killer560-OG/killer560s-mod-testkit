package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Mod outline-sweep-1214 (killer560 12-14: every box style in the mod offers Outline, Fill or Fill + Outline):
 * <ul>
 *   <li>1214-menu-boxstyle-keys: every util/BoxStyles key has a "Box Style" row and a "Fill Opacity" row on its card
 *       (search scan, switch off), a press steps that key and only that key, and the label shows the new style; then, for
 *       each style, the key drawn through StyledBoxes (EspDepthTestHook family styled:&lt;id&gt;) submits fill vertices
 *       exactly when the style fills and outline vertices exactly when it outlines.</li>
 *   <li>1214-menu-boxstyle-enums: the cards with their own style enum (Mob ESP, Teammates, Thorn ESP, the solver
 *       highlights, Auto Routes) step through Outline, Fill and Fill + Outline.</li>
 * </ul>
 */
final class BoxStyle1214Cases {

    private static final String KEYS = "util.BoxStyles";
    private static final String HOOK = "util.EspDepthTestHook";
    private static final String[] STYLES = {"OUTLINE", "FILL", "FILL_OUTLINE"};

    private BoxStyle1214Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1214-menu-boxstyle-keys", BoxStyle1214Cases::keys);
        MenuSuite.test(s, "1214-menu-boxstyle-enums", BoxStyle1214Cases::enums);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> scan(String tab) {
        try {
            Object t = Mod.cls("gui.tab." + tab).getDeclaredConstructor().newInstance();
            return (List<AbstractWidget>) Mod.call(t, "searchScanWidgets");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(tab + ": " + e, e);
        }
    }

    private static String text(AbstractWidget w) {
        return w.getMessage().getString().replaceAll("§.", "").trim();
    }

    private static List<?> allKeys() {
        return (List<?>) Mod.staticCall(KEYS, "all");
    }

    private static String styleOf(Object key) {
        return ((Enum<?>) Mod.call(key, "style")).name();
    }

    private static String labelOf(Object key) {
        return (String) Mod.field(Mod.call(key, "style"), "label");
    }

    static void keys(Session c) throws Exception {
        List<String> notes = new ArrayList<>();
        List<String> saved = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object k : allKeys()) {
                out.add(styleOf(k));
            }
            return out;
        });
        try {
            // Menu: each card's Box Style rows step exactly one key each, and every key is stepped by one row.
            String menu = c.onClient(mc -> {
                StringBuilder bad = new StringBuilder();
                List<?> ks = allKeys();
                Set<String> rowed = new LinkedHashSet<>();
                Set<String> tabs = new LinkedHashSet<>();
                for (Object k : ks) {
                    tabs.add((String) Mod.field(k, "card"));
                }
                for (String tab : tabs) {
                    List<AbstractWidget> ws = scan(tab);
                    int fills = 0;
                    for (AbstractWidget w : ws) {
                        if (text(w).startsWith("Fill Opacity:")) {
                            fills++;
                        }
                    }
                    int rows = 0;
                    for (AbstractWidget w : ws) {
                        if (!text(w).startsWith("Box Style:")) {
                            continue;
                        }
                        rows++;
                        for (int press = 0; press < 3; press++) {
                            List<String> before = new ArrayList<>();
                            for (Object k : ks) {
                                before.add(styleOf(k));
                            }
                            Mod.call(w, "press");
                            List<Object> moved = new ArrayList<>();
                            for (int i = 0; i < ks.size(); i++) {
                                if (!styleOf(ks.get(i)).equals(before.get(i))) {
                                    moved.add(ks.get(i));
                                }
                            }
                            if (moved.size() != 1) {
                                bad.append(tab).append(": a Box Style press moved ").append(moved.size()).append(" keys; ");
                                break;
                            }
                            Object k = moved.get(0);
                            if (!tab.equals(Mod.field(k, "card"))) {
                                bad.append(tab).append(": its row stepped ").append(Mod.field(k, "id")).append("; ");
                            }
                            rowed.add((String) Mod.field(k, "id"));
                            List<AbstractWidget> again = scan(tab);
                            boolean shown = again.stream().anyMatch(x -> text(x).equals("Box Style: " + labelOf(k)));
                            if (!shown) {
                                bad.append(tab).append(": no row reads 'Box Style: ").append(labelOf(k)).append("'; ");
                            }
                        }
                    }
                    if (rows == 0 || fills < rows) {
                        bad.append(tab).append(": ").append(rows).append(" Box Style rows, ").append(fills)
                                .append(" Fill Opacity rows; ");
                    }
                }
                for (Object k : ks) {
                    if (!rowed.contains((String) Mod.field(k, "id"))) {
                        bad.append("no row steps key ").append(Mod.field(k, "id")).append("; ");
                    }
                }
                return bad.toString();
            });
            c.check(menu.isEmpty(), "Box Style rows: " + menu);

            // Draw: each key through StyledBoxes, in front of the player, submits what its style asks for.
            List<String> ids = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object k : allKeys()) {
                    out.add((String) Mod.field(k, "id"));
                }
                return out;
            });
            StringBuilder bad = new StringBuilder();
            for (String id : ids) {
                for (String st : STYLES) {
                    c.onClient(mc -> {
                        Object k = Mod.staticCall(KEYS, "byId", id);
                        Mod.call(k, "setStyle", Mod.enumValue("util.BoxStyle", st));
                        int[] sub = (int[]) Mod.field(k, "submitted");
                        sub[0] = 0;
                        sub[1] = 0;
                        Vec3 eye = mc.player.getEyePosition();
                        Vec3 at = eye.add(mc.player.getLookAngle().scale(3));
                        Mod.staticCall(HOOK, "setForced", "styled:" + id, new AABB(at.x - 0.5, at.y - 0.5, at.z - 0.5,
                                at.x + 0.5, at.y + 0.5, at.z + 0.5));
                        return null;
                    });
                    c.ctx().waitTicks(4);
                    int[] got = c.onClient(mc -> {
                        int[] sub = (int[]) Mod.field(Mod.staticCall(KEYS, "byId", id), "submitted");
                        return new int[]{sub[0], sub[1]};
                    });
                    boolean wantFill = !st.equals("OUTLINE");
                    boolean wantLine = !st.equals("FILL");
                    if ((got[0] > 0) != wantFill || (got[1] > 0) != wantLine) {
                        bad.append(id).append(' ').append(st).append(": fill ").append(got[0]).append(", outline ")
                                .append(got[1]).append("; ");
                    }
                    if (id.equals("iced-mobs")) {
                        notes.add(st + " fill " + got[0] + " outline " + got[1]);
                    }
                }
            }
            c.note("iced-mobs submits: " + notes);
            c.check(bad.isEmpty(), "styled draws do not match their style: " + bad);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(HOOK, "setForced", (Object) null, (Object) null);
                List<?> ks = allKeys();
                for (int i = 0; i < ks.size(); i++) {
                    Mod.call(ks.get(i), "setStyle", Mod.enumValue("util.BoxStyle", saved.get(i)));
                }
                Mod.staticCall(KEYS, "save");
                return null;
            });
        }
    }

    /** {tab, row label prefix}: the cards whose own style enum gained Fill. */
    private static final String[][] ENUMS = {
            {"MobEspTab", "Style:"}, {"TeammatesTab", "Style:"}, {"ThornTab", "Thorn ESP Style:"},
            {"P4PlatformHighlightTab", "Solver Highlight Style:"}, {"AutoRoutesTab", "Style:"}};

    static void enums(Session c) throws Exception {
        StringBuilder bad = new StringBuilder();
        for (String[] e : ENUMS) {
            String r = c.onClient(mc -> {
                if (!Mod.has("gui.tab." + e[0])) {
                    return "SKIP";
                }
                AbstractWidget row = find(scan(e[0]), e[1]);
                if (row == null) {
                    return "no '" + e[1] + "' row";
                }
                String first = text(row).substring(e[1].length()).trim();
                Set<String> seen = new LinkedHashSet<>();
                seen.add(first);
                for (int i = 0; i < 8; i++) {
                    Mod.call(row, "press");
                    row = find(scan(e[0]), e[1]);
                    String v = text(row).substring(e[1].length()).trim();
                    if (v.equals(first)) {
                        break;
                    }
                    seen.add(v);
                }
                String now = text(row).substring(e[1].length()).trim();
                if (!now.equals(first)) {
                    return "did not come back to '" + first + "' (" + seen + ")";
                }
                for (String want : new String[]{"Outline", "Fill", "Fill + Outline"}) {
                    if (!seen.contains(want)) {
                        return "values " + seen + " lack '" + want + "'";
                    }
                }
                return "ok " + seen;
            });
            c.note(e[0] + ": " + r);
            if (!r.startsWith("ok") && !r.equals("SKIP")) {
                bad.append(e[0]).append(": ").append(r).append("; ");
            }
        }
        c.check(bad.isEmpty(), "style enums: " + bad);
    }

    private static AbstractWidget find(List<AbstractWidget> ws, String prefix) {
        for (AbstractWidget w : ws) {
            if (text(w).startsWith(prefix)) {
                return w;
            }
        }
        return null;
    }
}
