package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 1121-logic-mapcycler-history (mod mapcycler-history-1121, Map Cycler): replays killer560's 454 real F7 floors, rebuilt
 * from his game logs (testkit-logic/mapcycler-f7-history.txt: each floor's true rooms before Blood and its map as it was
 * before the run started).
 * <ul>
 *   <li>The real-floor proof ({@code RushBounds.bounds} with puzzles and the trap off the path, the Entrance's one door):
 *       for limits 2-8 not one PROVEN keep is longer and not one PROVEN re-roll is within the limit, on every floor.</li>
 *   <li>It proves more maps within the limit than the plain proof the shipped cycler used (the 10-argument
 *       {@code bounds}).</li>
 *   <li>Keep Chance at its default (cheat, mod map-predictor-1222): each map is put in the live scan grid with no map
 *       item, as it is before the start, and the cycler's own calls read it: {@code RushBounds.of} and
 *       {@code PredictedLayout.planning().roomsBeforeBlood}. Every map gets a chance, and of the unproven maps kept for
 *       limits 4-6 few turn out longer. A Master Mode floor gets the same chance.</li>
 * </ul>
 * These floors are part of the runs the guess's rules were counted from, so its numbers are a little better here than on
 * new maps.
 */
public final class MapCyclerHistoryCases {

    private static final Set<String> OFF_PATH = Set.of("Boulder", "Creeper Beams", "Higher Blaze", "Ice Fill", "Ice Path",
            "Lower Blaze", "New Trap", "Old Trap", "Quiz", "Teleport Maze", "Three Weirdos", "Tic Tac Toe", "Water Board");
    private static final Set<String> CHAMPION = Set.of("Default", "Dragon", "King Midas", "Shadow Assassin");
    private static final Set<String> RARE = Set.of("Lava Pit", "Rail Track", "Rare Carpets", "Rare Overgrown", "Rare Pillars",
            "Stone Window", "Three Floors", "Tombstone", "Trinity", "Vinny 8 Ball");

    private MapCyclerHistoryCases() {
    }

    private record Map(int truth, int across, int down, int entrance, int blood, int fairy, int[] slots, byte[] gaps,
                       String[] names, String[] shapes, boolean[] complete, boolean[] offPath) {
    }

    /** On the test thread: the live part hops to the client in batches, so the window never freezes. */
    static void history(ClientGameTestContext ctx, LogicCase c) throws Exception {
        List<Map> maps = load();
        c.check("454 floors in the fixture", maps.size() == 454, "got " + maps.size());
        Class<?> rb = Mod.cls("mapcycler.RushBounds");
        Method real = rb.getMethod("bounds", int.class, int.class, int[].class, byte[].class, String[].class, String[].class,
                boolean[].class, boolean[].class, int.class, int.class, int.class);
        Method plain = rb.getMethod("bounds", int.class, int.class, int[].class, byte[].class, String[].class, String[].class,
                boolean[].class, int.class, int.class, int.class);
        int[][] now = new int[maps.size()][];
        int[][] old = new int[maps.size()][];
        for (int i = 0; i < maps.size(); i++) {
            Map m = maps.get(i);
            now[i] = (int[]) real.invoke(null, m.across, m.down, m.slots, m.gaps, m.names, m.shapes, m.offPath, m.complete,
                    m.entrance, m.blood, m.fairy);
            old[i] = (int[]) plain.invoke(null, m.across, m.down, m.slots, m.gaps, m.names, m.shapes, m.complete,
                    m.entrance, m.blood, m.fairy);
        }
        int wrongProven = 0;
        int contains = 0;
        for (int i = 0; i < maps.size(); i++) {
            int t = maps.get(i).truth;
            contains += now[i][0] <= t && t <= now[i][1] ? 1 : 0;
            for (int n = 2; n <= 8; n++) {
                wrongProven += now[i][1] <= n && t > n || now[i][0] > n && t <= n ? 1 : 0;
            }
        }
        c.check("least <= truth <= most on every floor", contains == maps.size(), contains + " of " + maps.size());
        c.check("no wrong PROVEN keep or re-roll, limits 2-8", wrongProven == 0, wrongProven + " wrong");
        for (int n = 4; n <= 6; n++) {
            int provenNow = 0;
            int provenOld = 0;
            for (int i = 0; i < maps.size(); i++) {
                provenNow += now[i][1] <= n ? 1 : 0;
                provenOld += old[i][1] <= n ? 1 : 0;
            }
            c.check("limit " + n + ": the real-floor proof proves at least as many keeps", provenNow >= provenOld,
                    provenNow + " vs " + provenOld);
            if (n == 5) {
                c.check("limit 5: proves more keeps than the shipped proof", provenNow > provenOld, provenNow + " vs " + provenOld);
            }
        }
        if (Mod.isCheat()) {
            keepChance(ctx, c, maps, now);
        } else {
            c.skip("Keep Chance on the live grid", "Map Cycler is cheat only");
        }
    }

    private static void keepChance(ClientGameTestContext ctx, LogicCase c, List<Map> maps, int[][] proof) throws Exception {
        int def = Mod.cls("mapcycler.MapCyclerConfig").getField("DEFAULT_KEEP_CHANCE").getInt(null);
        int none = 0;
        int outside = 0;
        int same = 0;
        int sure = 0;
        int sureOk = 0;
        int[][] tally = new int[7][4]; // per limit: unsure, really within, kept, kept but longer
        ctx.runOnClient(mc -> Mod.staticCall("livemap.PredictedLayout", "testInline", "F7"));
        long start = System.nanoTime();
        try {
            List<int[]> read = new ArrayList<>();
            for (int from = 0; from < maps.size(); from += 25) { // one hop and one tick per 25 maps
                List<Map> part = maps.subList(from, Math.min(from + 25, maps.size()));
                read.addAll(ctx.computeOnClient(mc -> part.stream().map(m -> live(m, "F7")).toList()));
                ctx.waitTick();
            }
            for (int i = 0; i < maps.size(); i++) {
                Map m = maps.get(i);
                int[] r = read.get(i);
                same += r[0] == proof[i][0] && r[1] == proof[i][1] ? 1 : 0;
                outside += r[0] <= m.truth && m.truth <= r[1] ? 0 : 1;
                none += r[2] < 0 ? 1 : 0;
                for (int n = 4; n <= 6; n++) {
                    if (r[1] <= n || r[0] > n) {
                        continue;
                    }
                    boolean within = m.truth <= n;
                    int[] t = tally[n];
                    t[0]++;
                    t[1] += within ? 1 : 0;
                    if (r[n - 2] >= def) {
                        t[2]++;
                        t[3] += within ? 0 : 1;
                        sure++;
                        sureOk += within ? 1 : 0;
                    }
                }
            }
            c.note(maps.size() + " real maps through the live grid in " + (System.nanoTime() - start) / 1_000_000 + " ms, the"
                    + " same bounds as the fixture's own on " + same);
            Map first = maps.get(0);
            int[] normal = ctx.computeOnClient(mc -> live(first, "F7"));
            ctx.runOnClient(mc -> Mod.staticCall("livemap.PredictedLayout", "testInline", "M7"));
            int[] master = ctx.computeOnClient(mc -> live(first, "M7"));
            c.eq("Master Mode Floor 7 gets the same chance", Arrays.toString(normal), Arrays.toString(master));
        } finally {
            ctx.runOnClient(mc -> {
                LayoutGuess1222Cases.reset();
                Mod.staticCall("livemap.PredictedLayout", "testInline", (Object) null);
                Mod.staticCall("livemap.PredictedLayout", "testPoll", true);
            });
        }
        c.eq("live: least <= truth <= most on every map", 0, outside);
        c.eq("live: every map gets a chance (some whole floor fits what it shows)", 0, none);
        for (int n = 4; n <= 6; n++) {
            int[] t = tally[n];
            c.note("limit " + n + ": " + t[0] + " unproven maps (" + t[1] + " really within), Keep Chance " + def + "% keeps "
                    + t[2] + " of them, " + t[3] + " longer");
            c.check("limit " + n + ": Keep Chance keeps at least a quarter of the unproven maps", t[2] * 4 >= t[0] && t[2] > 0,
                    t[2] + " of " + t[0]);
            c.check("limit " + n + ": at most 1 in 15 of those kept is longer", t[3] * 15 <= t[2], t[3] + " of " + t[2]);
        }
        c.check("a chance of " + def + "% or more is right at least 94% of the time", sureOk * 100 >= sure * 94,
                sureOk + " of " + sure);
    }

    /** The map in the live scan grid as the block scan left it before the start (no map item), and what the cycler's own
     *  calls say of it: {least, most, chance in percent for at most 4, 5, 6 rooms; -1 none}. */
    private static int[] live(Map m, String floor) {
        char[][] g = new char[11][11];
        for (char[] row : g) {
            Arrays.fill(row, ' ');
        }
        List<String> rooms = new ArrayList<>();
        char[] letter = new char[m.names.length];
        for (int i = 0; i < letter.length; i++) {
            letter[i] = '='; // a room the scan has not named
            if (m.names[i] != null) {
                letter[i] = (char) ('a' + rooms.size());
                rooms.add(m.names[i] + "|" + m.shapes[i] + "|" + type(m, i));
            }
        }
        for (int s = 0; s < 36; s++) {
            int x = 2 * (s % 6);
            int z = 2 * (s / 6);
            int id = m.slots[s];
            g[z][x] = id >= 0 ? letter[id] : id == -2 ? 'x' : ' ';
            if (x < 10) {
                g[z][x + 1] = gap(m, id, m.slots[s + 1], m.gaps[2 * s]);
            }
            if (z < 10) {
                g[z + 1][x] = gap(m, id, m.slots[s + 6], m.gaps[2 * s + 1]);
            }
        }
        String[] rows = new String[11];
        for (int z = 0; z < 11; z++) {
            rows[z] = new String(g[z]);
        }
        Mod.staticCall("livemap.LiveMapFeature", "testLoadFloor", rows, rooms.toArray(new String[0]));
        int[] b = (int[]) Mod.staticCall("mapcycler.RushBounds", "of", Mod.staticCall("livemap.DungeonLayout", "current"), floor);
        Object plan = Mod.staticCall("livemap.PredictedLayout", "testPoll", true);
        int[] out = {b[0], b[1], 0, 0, 0};
        for (int n = 4; n <= 6; n++) {
            out[n - 2] = (Integer) Mod.call(plan, "roomsBeforeBlood", b[0], b[1], n);
        }
        return out;
    }

    private static char gap(Map m, int a, int b, byte gap) {
        boolean blood = m.blood >= 0 && (a == m.blood || b == m.blood);
        return switch (gap) {
            case 0 -> ' ';
            case 1 -> '=';
            case 3 -> '#';
            default -> m.entrance >= 0 && (a == m.entrance || b == m.entrance) ? 'E' : gap == 2 ? 'D' : blood ? 'B' : 'W';
        };
    }

    private static String type(Map m, int i) {
        String name = m.names[i];
        return i == m.entrance ? "ENTRANCE" : i == m.blood ? "BLOOD" : i == m.fairy ? "FAIRY"
                : name.endsWith(" Trap") && m.offPath[i] ? "TRAP" : m.offPath[i] ? "PUZZLE"
                : CHAMPION.contains(name) ? "CHAMPION" : RARE.contains(name) ? "RARE" : "NORMAL";
    }

    private static List<Map> load() throws Exception {
        List<Map> out = new ArrayList<>();
        try (InputStream in = MapCyclerHistoryCases.class.getResourceAsStream("/testkit-logic/mapcycler-f7-history.txt");
             BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith("#") || line.isBlank()) {
                    continue;
                }
                String[] tp = line.split("#", 2);
                String[] p = tp[1].split("\\|", -1);
                String[] h = p[0].trim().split(" ");
                int[] slots = java.util.Arrays.stream(p[1].split(",")).mapToInt(Integer::parseInt).toArray();
                String[] gs = p[2].split(",");
                byte[] gaps = new byte[gs.length];
                for (int i = 0; i < gs.length; i++) {
                    gaps[i] = Byte.parseByte(gs[i]);
                }
                String[] names = p[3].split(";", -1);
                String[] shapes = p[4].split(";", -1);
                String[] cs = p[5].split(";", -1);
                boolean[] complete = new boolean[names.length];
                boolean[] offPath = new boolean[names.length];
                for (int i = 0; i < names.length; i++) {
                    names[i] = names[i].equals("null") ? null : names[i];
                    shapes[i] = shapes[i].equals("null") ? null : shapes[i];
                    complete[i] = cs[i].equals("1");
                    offPath[i] = names[i] != null && OFF_PATH.contains(names[i]);
                }
                out.add(new Map(Integer.parseInt(tp[0]), Integer.parseInt(h[0]), Integer.parseInt(h[1]), Integer.parseInt(h[2]),
                        Integer.parseInt(h[3]), Integer.parseInt(h[4]), slots, gaps, names, shapes, complete, offPath));
            }
        }
        return out;
    }
}
