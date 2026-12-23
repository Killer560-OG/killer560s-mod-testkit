package dev.testkit.gametest.logic;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1222-logic-blessings-rows: the Blessings HUD keeps its rows between frames (it built every row's text again on every
 * read, several times a frame) and still shows each change at once: a level, a color, a blessing shown or hidden, Roman
 * Numerals, Boss Only, leaving the dungeon, the HUD switch, and the HUD editor's preview rows, which must not stay.
 */
final class BlessingsRows1222Cases {

    private static final String CFG = "blessings.BlessingsConfig";
    private static final String TRACKER = "blessings.BlessingTracker";
    private static final String[] NAMES = {"POWER", "TIME", "WISDOM", "STONE", "LIFE"};
    private static final String[] LABELS = {"Power", "Time", "Wisdom", "Stone", "Life"};

    private BlessingsRows1222Cases() {
    }

    static void run(LogicCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean hud = (Boolean) Mod.call(cfg, "getHudRaw");
        boolean gate = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
        boolean roman = (Boolean) Mod.call(cfg, "isRomanNumerals");
        boolean bossOnly = (Boolean) Mod.call(cfg, "isBossOnly");
        boolean sim = (Boolean) Mod.staticCall("secrets.DungeonState", "isRoomSim");
        boolean[] shown = new boolean[5];
        int[] colors = new int[5];
        for (int i = 0; i < 5; i++) {
            shown[i] = (Boolean) Mod.call(cfg, "isShown", blessing(i));
            colors[i] = (Integer) Mod.call(cfg, "getColor", blessing(i));
        }
        Screen before = McCompat.screen(Minecraft.getInstance());
        try {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            body(c, cfg);
        } finally {
            McCompat.setScreen(Minecraft.getInstance(), before);
            Mod.staticCall(TRACKER, "reset");
            Mod.staticCall("secrets.DungeonState", "setRoomSim", sim);
            Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            Mod.call(cfg, "setHud", hud);
            Mod.call(cfg, "setRomanNumerals", roman);
            Mod.call(cfg, "setBossOnly", bossOnly);
            for (int i = 0; i < 5; i++) {
                Mod.call(cfg, "setShown", blessing(i), shown[i]);
                Mod.call(cfg, "setColor", blessing(i), colors[i]);
            }
        }
    }

    private static void body(LogicCase c, Object cfg) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Mod.call(cfg, "setHud", true);
        Mod.call(cfg, "setRomanNumerals", false);
        Mod.call(cfg, "setBossOnly", false);
        Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
        Mod.staticCall(TRACKER, "reset");
        for (int i = 0; i < 5; i++) {
            Mod.call(cfg, "setShown", blessing(i), true);
            Mod.call(cfg, "setColor", blessing(i), 0xFF101010 + i);
        }
        c.eq("five rows at level 0", "Power: 0/ff101010, Time: 0/ff101011, Wisdom: 0/ff101012, Stone: 0/ff101013, Life: 0/ff101014", rows());
        c.check("nothing changed: the same rows are read again, not built again", lines() == lines(), "a new list on each read");

        for (int i = 0; i < 5; i++) {
            level(i, 10 + i);
            c.check(LABELS[i] + " goes up: its row changes at once", rows().contains(LABELS[i] + ": " + (10 + i) + "/"), rows());
        }
        Mod.call(cfg, "setColor", blessing(1), 0xFF00FF00);
        c.check("a new color is drawn at once", rows().contains("Time: 11/ff00ff00"), rows());
        // One level up and a color down by the same step: a mixed-up number for "what changed" would miss it.
        level(0, 11);
        Mod.call(cfg, "setColor", blessing(0), 0xFF101010 - 31);
        c.check("a level and a color changed together", rows().startsWith("Power: 11/ff100ff1"), rows());
        Mod.call(cfg, "setShown", blessing(4), false);
        c.check("a hidden blessing's row goes", !rows().contains("Life") && lines().size() == 4, rows());
        int plain = width();
        c.eq("the box is as wide as the widest row", widest(mc), plain);
        Mod.call(cfg, "setRomanNumerals", true);
        c.check("Roman Numerals", rows().startsWith("Power XI/") && rows().contains("Stone XIII/"), rows());
        c.eq("the box follows the new text", widest(mc), width());
        c.eq("the box is as tall as its rows", 3 * 9 + 9, height());

        Mod.call(cfg, "setBossOnly", true);
        c.eq("Boss Only in the clear: no rows", 0, lines().size());
        Mod.setField("livemap.LiveMapFeature", "bossLatched", true);
        c.eq("Boss Only in the boss: the rows are back", 4, lines().size());
        Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
        Mod.call(cfg, "setBossOnly", false);
        Mod.staticCall(TRACKER, "reset");
        c.check("a new run starts at 0", rows().startsWith("Power 0/"), rows());
        Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
        if (Mod.staticCall("secrets.DungeonState", "getFloor") == null) {
            c.eq("outside a dungeon: no rows", 0, lines().size());
            c.eq("and the smallest box", "1x9", width() + "x" + height());
        }

        // The HUD editor previews sample rows even with the HUD off; none of them stays behind.
        Mod.call(cfg, "setHud", false);
        McCompat.setScreen(mc, (Screen) Mod.cls("hud.HudEditorScreen").getConstructor(Screen.class).newInstance((Object) null));
        c.check("the editor shows the sample rows", rows().startsWith("Power XXIX/") && lines().size() == 4, rows());
        McCompat.setScreen(mc, null);
        c.eq("HUD off: no rows", 0, lines().size());
        Mod.call(cfg, "setHud", true);
        Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
        c.check("back in the run: the run's own levels, not the samples", rows().startsWith("Power 0/"), rows());

        // What a frame costs: the box and the rows read while nothing changes.
        MethodHandle w = reader("width");
        MethodHandle h = reader("height");
        com.sun.management.ThreadMXBean tmx =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        int sum = 0;
        for (int i = 0; i < 2000; i++) {
            sum += read(w, h);
        }
        int n = 20000;
        long a0 = tmx.getThreadAllocatedBytes(id);
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            sum += read(w, h);
        }
        long t1 = System.nanoTime();
        long bytes = tmx.getThreadAllocatedBytes(id) - a0;
        c.note(String.format("reading the box: %.2f us and %.1f bytes a time (%d)", (t1 - t0) / 1000.0 / n, bytes / (double) n, sum));
        c.check("reading the box builds nothing", bytes < n, bytes + " bytes for " + n + " reads");
    }

    private static Object blessing(int i) {
        return Mod.enumValue("blessings.Blessing", NAMES[i]);
    }

    @SuppressWarnings("unchecked")
    private static void level(int i, int level) {
        ((Map<Object, Integer>) Mod.field(TRACKER, "LEVELS")).put(blessing(i), level);
    }

    private static List<?> lines() {
        return (List<?>) Mod.staticCall("blessings.BlessingsFeature$BlessingsHud", "lines");
    }

    /** "Power: 12/ffaa0000, ..." as the HUD draws them. */
    private static String rows() {
        List<String> out = new ArrayList<>();
        for (Object row : lines()) {
            out.add(Mod.call(row, "text") + "/" + Integer.toHexString((Integer) Mod.call(row, "color")));
        }
        return String.join(", ", out);
    }

    private static int widest(Minecraft mc) {
        int w = 1;
        for (Object row : lines()) {
            w = Math.max(w, mc.font.width((String) Mod.call(row, "text")));
        }
        return w;
    }

    private static Object hud() {
        return Mod.field("blessings.BlessingsFeature", "HUD");
    }

    private static int width() {
        return (Integer) Mod.call(hud(), "width");
    }

    private static int height() {
        return (Integer) Mod.call(hud(), "height");
    }

    private static int read(MethodHandle w, MethodHandle h) {
        try {
            return (int) w.invokeExact() + (int) h.invokeExact();
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    private static MethodHandle reader(String name) throws ReflectiveOperationException {
        return MethodHandles.lookup().findVirtual(Mod.cls("hud.HudElement"), name, MethodType.methodType(int.class)).bindTo(hud());
    }
}
