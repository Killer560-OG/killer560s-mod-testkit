package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Mod branch map-predictor-1222 (killer560, 2026-12-22, on his map with Cathedral and Grand Library open: "that gray room
 * should be split into something else that will look more like what the actual rooms are going to be. It is complete
 * prediction on the legit side, though no scanning ... it needs to figure out that there's probably something in that
 * bottom right area, probably a puzzle or a trap, and so it would show that prediction"; then: the scan that names what
 * you see stays, "the actual predictor portion is stuff that you cannot see, and it is just taking an educated guess").
 * Drives the Dungeon Map's Predict Unseen Rooms ({@code livemap.PredictedLayout}) through its test hooks, no world needed.
 *
 * <p>A floor is one string per grid row. Room cells: an opened room by type (E entrance, N normal, P puzzle), '?' a
 * gray room the map shows, '.' not shown. Gaps: '=' a join, 'D' a door, 'W' a wither door, 'E' the entrance door, '#' a
 * wall. An answer lists "c,r TYPE type% shape room%" per guessed tile, then the Blood Room pick and the draw count.
 *
 * <ul>
 *   <li>1222-logic-layout-guess-shot: his picture. With "Puzzles: (2)" and one puzzle room open, the corner behind the
 *       Library (a one-door dead end) is guessed a special room, the puzzle; with 1 puzzle none is left and it is the
 *       trap; with 3 the puzzle is surer; once the map shows the corner it is no guess.</li>
 *   <li>1222-logic-layout-guess-live: the same floor as map item colors, read by the real map reader, gives the same
 *       guess; with the block scan knowing the corner is the trap room the guess does not change (no block of a guessed
 *       tile is used). The tab's puzzle rows are in map order (column by column): with the hidden puzzle listed after the
 *       open one the corner is it for certain, listed before it the corner cannot be; rows whose names do not match the
 *       opened puzzle rooms count only.</li>
 *   <li>1222-logic-layout-guess-idle: one guess is worked out when the map changes and none over 40000 more ticks, which
 *       allocate nothing, nor when the map item is read again unchanged; the shared layout answers type, confidence (1
 *       for a known room) and the Blood Room pick; the corner turns into the real room when the map shows it.</li>
 *   <li>1222-logic-layout-guess-draw: with 2 puzzles on the tab list the guessed corner is split into the special rooms
 *       it can be, the likeliest the widest, each darker than a real one, inside a thin outline in the menu theme's color;
 *       with no count there it is the puzzle alone (the others are less than half as likely); no shown room is painted
 *       over; nothing once the map shows the room or with the switch off.</li>
 *   <li>1222-logic-layout-guess-scan (cheat): the scanned trap room replaces the wrong puzzle guess, in the view and,
 *       with Funny Map on, through the shared layout and the painter; the unscanned rest stays guessed.</li>
 *   <li>1222-logic-layout-guess-plan (cheat): what a deciding feature asks. Before the start (no map item) the maps have
 *       no guess, the planning layout has one from the scan, with the chance of Blood within so many rooms; after it the
 *       planning layout knows the scanned trap room while the maps still guess it, and asking for both in every tick
 *       works out neither again.</li>
 * </ul>
 */
public final class LayoutGuess1222Cases {

    private static final String PL = "livemap.PredictedLayout";
    private static final String LMF = "livemap.LiveMapFeature";
    private static final String SRG = "livemap.SpecialRoomGuess";
    private static final List<String> SPECIAL = List.of("PUZZLE", "TRAP", "CHAMPION");
    /** Grid cells: the corner tile 5,5, a Cathedral tile and the Entrance. */
    private static final int CORNER = 120;
    private static final int CATHEDRAL = 70;
    private static final int ENTRANCE = 118;
    /** The corner tile on a map drawn at scale 1. */
    private static final int[] CORNER_RECT = {100, 100, 116, 116};

    /** His picture: Cathedral (2x2) at columns 2-3, Grand Library (2x2) beside it behind a wither door, the Entrance
     *  under the Library, a puzzle room open above it, a wither door up out of Cathedral, and gray rooms behind three
     *  doors: above Cathedral, below it, and the bottom right corner (its other side is the Entrance's wall). */
    public static final String[] SHOT = {
            ". . . . . .",
            "           ",
            ". . . . . .",
            "          #",
            ". . ? . .#P",
            "    W # # D",
            ". .#N=N#N=N",
            "    === ===",
            ". .#N=NWN=N",
            "    D # E D",
            ". . ? .#E#?"};
    public static final String[] OPENED = MapInfer1105Cases.with(SHOT, 10, ". . ? .#E#P");
    /** The block scan's floor: only the corner, the trap room. */
    private static final String[] CORNER_SCAN = {"", "", "", "", "", "", "", "", "", "", "          a"};
    private static final String[] TRAP_ROOM = {"New Trap|1x1|TRAP"};
    /** The block scan's floor before the start: his picture's open rooms, their doors and walls. */
    private static final String[] PRE_START = {"", "", "", "",
            "         #d",
            "    W # # D",
            "   #a=a#b=b",
            "    === ===",
            "   #a=aWb=b",
            "    D # E D",
            "       #c# "};
    private static final String[] ROOMS = {"Cathedral|2x2|NORMAL", "Grand Library|2x2|NORMAL", "Entrance|1x1|ENTRANCE",
            "Quiz|1x1|PUZZLE", "New Trap|1x1|TRAP"};

    static void shot(LogicCase c) {
        if (missing(c)) {
            return;
        }
        String two = guess(SHOT, 2);
        c.check("whole floors fit his picture (the guess acted)", draws(two) > 0, two);
        c.eq("2 puzzles, one open: the corner behind the Library is a special room, shown as the puzzle", "PUZZLE",
                typeAt(two, "5,5"));
        String one = guess(SHOT, 1);
        c.eq("1 puzzle and it is open: no puzzle is left for the corner, it is the trap", "TRAP", typeAt(one, "5,5"));
        String three = guess(SHOT, 3);
        c.eq("3 puzzles: the corner is the puzzle", "PUZZLE", typeAt(three, "5,5"));
        c.check("... and surer than with one puzzle missing", percentAt(three, "5,5") > percentAt(two, "5,5"),
                percentAt(three, "5,5") + "% against " + percentAt(two, "5,5") + "%");
        c.check("the Blood Room is picked among the tiles not opened", two.contains(" | blood ") && !two.contains(" | blood none"),
                two);
        String opened = guess(OPENED, 2);
        c.check("the map shows the corner: it is no guess any more", draws(opened) > 0 && typeAt(opened, "5,5") == null,
                opened);
    }

    static void live(LogicCase c) {
        if (missing(c)) {
            return;
        }
        try {
            reset();
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            String plain = live(false, 2, "");
            c.check("the live map item gives a guess (the predictor acted)", draws(plain) > 0, plain);
            c.eq("the map item's colors read as his picture: the same guess as the floor written as text", guess(SHOT, 2),
                    plain);
            Mod.staticCall(LMF, "testLoadFloor", CORNER_SCAN, TRAP_ROOM);
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            c.eq("the block scan has the corner as the trap room: the guess is the same, no block of that tile is used",
                    plain, live(false, 2, ""));

            String after = live(false, 2, "N?");
            c.eq("tab rows: the hidden puzzle is listed after the open one, and only the corner comes after it on the map:"
                    + " the corner is the puzzle for certain", "PUZZLE 100", typeAt(after, "5,5") + " " + percentAt(after, "5,5"));
            c.check("... which the count alone does not say", percentAt(plain, "5,5") < 100, percentAt(plain, "5,5") + "%");
            String before = live(false, 2, "?N");
            c.check("tab rows: the hidden puzzle is listed before the open one: the corner is a special room, not a puzzle",
                    List.of("TRAP", "CHAMPION").contains(String.valueOf(typeAt(before, "5,5"))), before);
            c.eq("no row has its name yet, though a puzzle room is open: only the count is used", plain, live(false, 2, "??"));
        } finally {
            reset();
        }
    }

    static void idle(LogicCase c) throws Exception {
        if (missing(c)) {
            return;
        }
        Object[] saved = begin();
        try {
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            int base = computes();
            Object first = poll(false);
            c.eq("the map changed: one guess is worked out", base + 1, computes());
            c.check("... and the shared layout holds it", (Boolean) Mod.call(first, "any"), about(first, CORNER));
            Class<?> layout = Mod.cls(PL);
            MethodHandle tick = MethodHandles.lookup().findStatic(layout, "testPoll", MethodType.methodType(layout, boolean.class))
                    .asType(MethodType.methodType(Object.class, boolean.class));
            var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long id = Thread.currentThread().threadId();
            Object last = first;
            long bytes = 0;
            long nanos = 0;
            for (int round = 0; round < 2; round++) { // the first warms it up
                long bytes0 = threads.getThreadAllocatedBytes(id);
                long nanos0 = System.nanoTime();
                for (int i = 0; i < 20000; i++) {
                    last = exact(tick);
                }
                nanos = System.nanoTime() - nanos0;
                bytes = threads.getThreadAllocatedBytes(id) - bytes0;
            }
            c.eq("40000 more ticks with the map unchanged: no guess is worked out again", base + 1, computes());
            c.check("... and the same layout is answered", last == first, "another object");
            c.check("... with nothing allocated", bytes <= 4096, bytes + " bytes in 20000 ticks");
            c.check("... in at most 5 us a tick", nanos / 20000 < 5000, nanos / 20000 + " ns a tick");
            c.note("an unchanged tick costs " + nanos / 20000 + " ns and " + bytes / 20000.0 + " bytes");
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            Object again = poll(false);
            c.check("the map item read again with nothing new on it: still no new guess",
                    computes() == base + 1 && again == first, (computes() - base) + " guess(es)");

            c.check("the corner behind the Library is a guess", (Boolean) Mod.call(first, "guessed", CORNER),
                    about(first, CORNER));
            String type = String.valueOf(Mod.call(first, "type", CORNER));
            c.check("... of a special room, never a plain one", SPECIAL.contains(type), type);
            float sure = (Float) Mod.call(first, "confidence", CORNER);
            c.check("... with its chance for a feature to weigh, below 1", sure > 0f && sure < 1f, String.valueOf(sure));
            c.eq("an opened room is known: Cathedral's type, confidence 1, no guess", "NORMAL 1.0 false",
                    about(first, CATHEDRAL));
            c.eq("... and the Entrance", "ENTRANCE 1.0 false", about(first, ENTRANCE));
            int blood = (Integer) Mod.call(first, "bloodTile");
            float bloodSure = (Float) Mod.call(first, "bloodConfidence");
            c.check("the Blood Room pick is a tile the map has not opened, with its chance",
                    blood >= 0 && (Boolean) Mod.call(first, "guessed", blood) && bloodSure > 0f && bloodSure < 1f,
                    "cell " + blood + " " + bloodSure);
            c.note("door chance of the corner's door " + Mod.call(first, "doorChance", 109) + ", wither chance of the door"
                    + " above Cathedral " + Mod.call(first, "witherChance", 59));

            Mod.staticCall(LMF, "testLoadMapColors", (Object) OPENED);
            Object second = poll(false);
            c.eq("the map showed the corner room: one new guess is worked out", base + 2, computes());
            c.eq("... and the corner is the real room at once", "PUZZLE 1.0 false", about(second, CORNER));
            c.check("... under a new version for the map's draw cache",
                    (Integer) Mod.call(second, "version") > (Integer) Mod.call(first, "version"),
                    Mod.call(first, "version") + " then " + Mod.call(second, "version"));
            Mod.call(saved[1], "setLayoutGuess", false);
            Object off = poll(false);
            c.check("the switch off: no layout and nothing worked out", !(Boolean) Mod.call(off, "any")
                    && computes() == base + 2, (computes() - base) + " guess(es)");
        } finally {
            end(saved);
        }
    }

    static void draw(LogicCase c) {
        if (missing(c)) {
            return;
        }
        Object[] saved = begin();
        try {
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            Object layout = poll(false);
            String type = String.valueOf(Mod.call(layout, "type", CORNER));
            List<String> kinds = kinds(layout);
            int outline = (Integer) Mod.staticCall("gui.ThemeAccent", "accent", 0xFFCC6600) & 0x00FFFFFF | 0xC0000000;
            List<int[]> all = fills(saved[0]);
            List<int[]> corner = on(all, CORNER_RECT);
            List<int[]> strips = strips(corner, outline);
            c.check("2 puzzles, one open: his corner can be more than one special room, " + type + " the likeliest",
                    kinds.size() > 1 && kinds.contains(type), kinds.toString());
            boolean joined = strips.size() == kinds.size();
            boolean dark = joined;
            int left = CORNER_RECT[0];
            int widest = 0;
            for (int i = 0; joined && i < strips.size(); i++) {
                int[] f = strips.get(i);
                joined = f[0] == left && f[1] == CORNER_RECT[1] && f[3] == CORNER_RECT[3];
                dark &= darker(f[4], (Integer) Mod.staticCall("livemap.MapPainter", "typeColor", kinds.get(i), saved[0]));
                left = f[2];
                widest = Math.max(widest, f[2] - f[0]);
            }
            joined &= left == CORNER_RECT[2];
            c.check("the corner is split into them side by side over its whole tile (the painter acted)", joined,
                    kinds + ": " + show(corner));
            c.check("... each in its own color, darker than a real room of that kind", joined && dark, show(strips));
            int[] own = joined ? strips.get(kinds.indexOf(type)) : CORNER_RECT;
            c.check("... the likeliest the widest", joined && own[2] - own[0] == widest, kinds + ": " + show(strips));
            c.check("... inside a thin outline in the menu theme's color on its four sides, and nothing else",
                    corner.size() - strips.size() == 4, show(corner));
            List<int[]> over = new ArrayList<>();
            over.addAll(on(all, 40, 60, 76, 96)); // Cathedral
            over.addAll(on(all, 80, 60, 116, 96)); // Grand Library
            over.addAll(on(all, 80, 100, 96, 116)); // the Entrance
            over.addAll(on(all, 100, 40, 116, 56)); // the open puzzle room
            c.check("no room the map already shows is painted over", over.isEmpty(), show(over));
            c.check("the other hidden tiles are drawn as guesses too", all.size() > corner.size(), all.size() + " fill(s)");

            Mod.staticCall(LMF, "testLoadMapColors", (Object) OPENED);
            poll(false);
            List<int[]> shown = on(fills(saved[0]), CORNER_RECT);
            c.check("the map shows the corner room: its guess is gone at once", shown.isEmpty(), show(shown));

            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            puzzles(-1);
            List<String> alone = kinds(poll(false));
            List<int[]> one = strips(on(fills(saved[0]), CORNER_RECT), outline);
            c.check("no puzzle count on the tab list: the trap and the miniboss are less than half as likely, the whole corner"
                    + " is one strip in the puzzle's color", alone.equals(List.of("PUZZLE")) && one.size() == 1
                    && one.get(0)[0] == CORNER_RECT[0] && one.get(0)[2] == CORNER_RECT[2] && darker(one.get(0)[4],
                    (Integer) Mod.staticCall("livemap.MapPainter", "typeColor", "PUZZLE", saved[0])), alone + ": " + show(one));

            Mod.call(saved[1], "setLayoutGuess", false);
            List<int[]> off = fills(saved[0]);
            c.check("the switch off: nothing is drawn", off.isEmpty(), off.size() + " fill(s)");
        } finally {
            end(saved);
        }
    }

    static void scan(LogicCase c) {
        if (missing(c)) {
            return;
        }
        Object[] saved = begin();
        try {
            Mod.staticCall(LMF, "testLoadFloor", CORNER_SCAN, TRAP_ROOM);
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            String guess = live(false, 2, "");
            String scanned = live(true, 2, "");
            c.eq("from the map alone the corner is guessed, and wrongly: the puzzle", "PUZZLE", typeAt(guess, "5,5"));
            c.check("with the scan as a fact the corner is known as the trap room", scanned.contains(" | known 5,5 TRAP"),
                    scanned);
            c.check("... and no guess any more, while the rest of the floor still is",
                    typeAt(scanned, "5,5") == null && typeAt(scanned, "0,0") != null && draws(scanned) > 0, scanned);

            Object item = poll(false);
            c.check("the map item map: the shared layout answers the corner as a guess",
                    (Boolean) Mod.call(item, "guessed", CORNER), about(item, CORNER));
            Mod.call(saved[0], "setFunnyMap", true);
            Object funny = poll(false);
            c.eq("Funny Map on: the shared layout answers the scanned room, confidence 1, no guess", "TRAP 1.0 false",
                    about(funny, CORNER));
            List<int[]> all = fills(saved[0]);
            List<int[]> corner = on(all, CORNER_RECT);
            c.check("... the guess painter leaves the scanned tile to the map", corner.isEmpty(), show(corner));
            c.check("... and still draws the tiles the scan has not reached", !all.isEmpty(), all.size() + " fill(s)");
            Mod.call(saved[0], "setFunnyMap", false);
            Object back = poll(false);
            c.check("Funny Map off again: the corner is a guess again",
                    (Boolean) Mod.call(back, "guessed", CORNER) && !on(fills(saved[0]), CORNER_RECT).isEmpty(),
                    about(back, CORNER));
        } finally {
            end(saved);
        }
    }

    static void plan(LogicCase c) {
        if (missing(c)) {
            return;
        }
        Object[] saved = begin();
        try {
            Mod.staticCall(LMF, "testLoadFloor", PRE_START, ROOMS);
            c.check("before the start there is no map item: the maps have no guess", !(Boolean) Mod.call(poll(false), "any"),
                    "a guess without a map");
            Object plan = poll(true);
            c.check("... the planning layout has one, from the scan", (Boolean) Mod.call(plan, "any"), "no guess");
            c.eq("... with the scanned rooms as facts", "NORMAL 1.0 false, ENTRANCE 1.0 false",
                    about(plan, CATHEDRAL) + ", " + about(plan, ENTRANCE));
            c.check("... and the corner behind the Library guessed a special room", (Boolean) Mod.call(plan, "guessed", CORNER)
                    && SPECIAL.contains(String.valueOf(Mod.call(plan, "type", CORNER))), about(plan, CORNER));
            c.check("... and nothing still being worked out", !(Boolean) Mod.staticCall(PL, "planningPending"), "pending");
            int[] within = new int[11];
            boolean rising = true;
            for (int n = 0; n < within.length; n++) {
                within[n] = (Integer) Mod.call(plan, "roomsBeforeBlood", 0, Integer.MAX_VALUE, n);
                rising &= n == 0 || within[n] >= within[n - 1];
            }
            c.check("the chance of Blood within N rooms rises with N: none for the two known rooms on the way, nearly sure"
                    + " within 10, never a full 100", rising && within[1] == 0 && within[10] == 99, Arrays.toString(within));
            c.eq("... kept to what the cycler has proven: 100 only ever comes from the proof", 99,
                    Mod.call(plan, "roomsBeforeBlood", 3, 6, 6));
            c.eq("... and no estimate where the guess knows no such floor", -1, Mod.call(plan, "roomsBeforeBlood", 30, 35, 32));

            String[] scan = MapInfer1105Cases.with(PRE_START, 10, "       #c#e");
            Mod.staticCall(LMF, "testLoadFloor", scan, ROOMS);
            Mod.staticCall(LMF, "testLoadMapColors", (Object) SHOT);
            Object maps = poll(false);
            plan = poll(true);
            c.check("the run started: the maps guess the corner the map item hides", (Boolean) Mod.call(maps, "guessed", CORNER),
                    about(maps, CORNER));
            c.eq("... and the planning layout knows the scanned trap room there", "TRAP 1.0 false", about(plan, CORNER));
            int base = computes();
            boolean kept = true;
            for (int i = 0; i < 1000; i++) {
                kept &= poll(false) == maps && poll(true) == plan;
            }
            c.check("both asked for in each of 1000 ticks: each keeps its own answer", kept, "another object");
            c.eq("... and nothing is worked out again", base, computes());
        } finally {
            end(saved);
        }
    }

    /** {@code testPoll(false)} without the reflection's own garbage. */
    private static Object exact(MethodHandle poll) {
        try {
            return (Object) poll.invokeExact(false);
        } catch (Throwable t) {
            throw new AssertionError("testPoll threw", t);
        }
    }

    /** The layout as the next client tick gets it: the drawn one, or the planning one. */
    private static Object poll(boolean planning) {
        return Mod.staticCall(PL, "testPoll", planning);
    }

    private static boolean missing(LogicCase c) {
        try {
            Class.forName("com.killer560.hub.livemap.PredictedLayout");
            return false;
        } catch (ClassNotFoundException e) {
            c.skip("Predict Unseen Rooms", "this jar has no livemap.PredictedLayout");
            return true;
        }
    }

    private static String guess(String[] rows, int puzzles) {
        return (String) Mod.staticCall(PL, "testGuess", 7, rows, puzzles);
    }

    private static String live(boolean scan, int puzzles, String rows) {
        return (String) Mod.staticCall(PL, "testLive", "F7", scan, puzzles, rows);
    }

    private static int computes() {
        return (Integer) Mod.staticCall(PL, "testComputes");
    }

    /** A layout's answer for a room cell: "TYPE confidence guessed". */
    private static String about(Object layout, int idx) {
        return Mod.call(layout, "type", idx) + " " + Mod.call(layout, "confidence", idx) + " "
                + Mod.call(layout, "guessed", idx);
    }

    /** The special rooms the corner is split into, left to right: each at least half as likely as the likeliest. */
    public static List<String> kinds(Object layout) {
        List<String> out = new ArrayList<>(List.of("CHAMPION", "TRAP", "PUZZLE"));
        float least = (Float) Mod.call(layout, "confidence", CORNER) / 2;
        out.removeIf(kind -> (Float) Mod.call(layout, "chance", CORNER, kind) < least);
        return out;
    }

    /** Funny Map off, the switch on, the Skyblock gate out of the way, 2 puzzles on the tab list, guesses worked out at
     *  once on F7 and none remembered from an earlier case. Answers {LiveMapConfig, PredictiveRoomsConfig, the three values
     *  to put back, what puts the puzzle count back}. */
    private static Object[] begin() {
        Object lm = Mod.staticCall("livemap.LiveMapConfig", "getInstance");
        Object pc = Mod.staticCall("livemap.predict.PredictiveRoomsConfig", "getInstance");
        Object[] saved = {lm, pc, Mod.call(lm, "isFunnyMapRaw"), Mod.call(pc, "isLayoutGuessRaw"),
                Mod.staticCall("util.SkyblockGate", "isEnabled"), puzzles(2)};
        Mod.staticCall("util.SkyblockGate", "setEnabled", false);
        Mod.call(lm, "setFunnyMap", false);
        reset();
        Mod.staticCall(PL, "testInline", "F7");
        Mod.call(pc, "setLayoutGuess", true);
        poll(false);
        return saved;
    }

    private static void end(Object[] saved) {
        reset();
        Mod.staticCall(PL, "testInline", (Object) null);
        poll(false);
        poll(true);
        Mod.call(saved[0], "setFunnyMap", saved[2]);
        Mod.call(saved[1], "setLayoutGuess", saved[3]);
        Mod.staticCall("util.SkyblockGate", "setEnabled", saved[4]);
        ((Runnable) saved[5]).run();
    }

    /** "Puzzles: (count)" on the tab list, as if read this second; -1: no such line. The mod keeps the last count it read, so
     *  a case that does not set it guesses with the one an earlier case left. The answer puts the old count back. */
    public static Runnable puzzles(int count) {
        Object oldCount = Mod.field(SRG, "puzzleCount");
        Object oldRows = Mod.field(SRG, "puzzleRows");
        Object oldRead = Mod.field(SRG, "puzzleReadMs");
        Mod.setField(SRG, "puzzleCount", count);
        Mod.setField(SRG, "puzzleRows", "");
        Mod.setField(SRG, "puzzleReadMs", Long.MAX_VALUE / 2);
        return () -> {
            Mod.setField(SRG, "puzzleCount", oldCount);
            Mod.setField(SRG, "puzzleRows", oldRows);
            Mod.setField(SRG, "puzzleReadMs", oldRead);
        };
    }

    /** No scanned floor and no map item. */
    static void reset() {
        Mod.staticCall(LMF, "testLoadFloor", new String[0], new String[0]);
        Mod.staticCall(LMF, "testLoadMapColors", (Object) new String[0]);
    }

    /** The guessed type of tile "c,r" in an answer, null when the tile is not guessed. */
    private static String typeAt(String answer, String tile) {
        String[] entry = entry(answer, tile);
        return entry == null ? null : entry[1];
    }

    private static int percentAt(String answer, String tile) {
        String[] entry = entry(answer, tile);
        return entry == null ? -1 : Integer.parseInt(entry[2].replace("%", ""));
    }

    /** One tile's {"c,r", TYPE, type%, shape, room%} in an answer. */
    private static String[] entry(String answer, String tile) {
        int end = answer.indexOf(" | blood");
        String[] words = (end < 0 ? "" : answer.substring(0, end)).trim().split(" ");
        for (int i = 0; i + 4 < words.length; i += 5) {
            if (words[i].equals(tile)) {
                return Arrays.copyOfRange(words, i, i + 5);
            }
        }
        return null;
    }

    /** How many whole floors fit, -1 when the answer is no guess at all. */
    private static int draws(String answer) {
        int at = answer.indexOf(" | draws ");
        return at < 0 ? -1 : Integer.parseInt(answer.substring(at + 9).split(" ")[0]);
    }

    /** The guess painter's fills on a map drawn at scale 1: {left, top, right, bottom, color}. */
    private static List<int[]> fills(Object lm) {
        GuiRenderState state = new GuiRenderState();
        GuiGraphicsExtractor g = new GuiGraphicsExtractor(Minecraft.getInstance(), state, -1, -1);
        Mod.staticCall(PL, "draw", g, lm, 0f, 0f, 1f);
        List<int[]> out = new ArrayList<>();
        for (String fill : MapInfer1105Cases.fills(state)) {
            String[] p = fill.split("[,#-]");
            out.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                    Integer.parseInt(p[3]), (int) Long.parseLong(p[4], 16)});
        }
        return out;
    }

    /** The fills over the corner tile without its thin outline. */
    private static List<int[]> strips(List<int[]> corner, int outline) {
        List<int[]> out = new ArrayList<>(corner);
        out.removeIf(f -> f[4] == outline && (f[2] - f[0] == 1 || f[3] - f[1] == 1));
        return out;
    }

    /** The fills that touch the rectangle {left, top, right, bottom}. */
    private static List<int[]> on(List<int[]> fills, int... r) {
        List<int[]> out = new ArrayList<>();
        for (int[] f : fills) {
            if (f[0] < r[2] && f[2] > r[0] && f[1] < r[3] && f[3] > r[1]) {
                out.add(f);
            }
        }
        return out;
    }

    private static String show(List<int[]> fills) {
        StringBuilder sb = new StringBuilder();
        for (int[] f : fills) {
            sb.append(String.format(Locale.ROOT, "%d,%d-%d,%d#%08X ", f[0], f[1], f[2], f[3], f[4]));
        }
        return fills.isEmpty() ? "no fill" : sb.toString().trim();
    }

    /** No color channel brighter than the real color's and at least one darker. */
    private static boolean darker(int fill, int real) {
        boolean lower = false;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = fill >> shift & 0xFF;
            int b = real >> shift & 0xFF;
            if (a > b) {
                return false;
            }
            lower |= a < b;
        }
        return lower;
    }
}
