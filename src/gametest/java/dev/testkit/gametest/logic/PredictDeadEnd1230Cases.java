package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.TreeMap;

import javax.imageio.ImageIO;

/**
 * Mod branch predict-deadend-1230 (killer560, 2026-12-30: "sometimes with the map predictor it will show a predicted room
 * as a puzzle or trap or something with another puzzle or trap or something coming out of it even though that is
 * impossible"). Real logged floors are opened one room at a time on the map item, and every picture the guess painter and
 * the Special Room Guess make is read back from its fills: a puzzle, trap, miniboss, blood or entrance room (one color of
 * those, or split into them) has one door, no two of them are joined, every painted room hangs on doors back to a shown
 * one, and no special is painted more often than the floor has it. Where the jar can hold a guess back, the last step's
 * guess over the newly opened room is read too, as it is on screen while the next one is worked out.
 */
public final class PredictDeadEnd1230Cases {

    private static final String PL = "livemap.PredictedLayout";
    private static final String LMF = "livemap.LiveMapFeature";
    private static final String SRG = "livemap.SpecialRoomGuess";
    private static final String[] TYPES = {"NORMAL", "PUZZLE", "TRAP", "CHAMPION", "BLOOD", "FAIRY"};
    private static final String LETTERS = "NPTCBFRE";
    /** The state whose picture is written to pd1230.png: {floor, rooms opened}. */
    private static final int[] SHOWN = {2, 17};
    /** Held-out floors of tools/mapguess/layouts.txt. */
    private static final String[] FLOORS = {
            "F7|H|N0010;E20;P30;P40;P50;N01020304;N11;N213141;N51;N12131415;N22;N32334243;F52;P23;N53;C24;N3435;N445455;P05;T25;B45|12n21n23n32n41n43n54n61n81n45na1n94na3na5na7n67n38n89n1an5an",
            "F7|H|N00010203;N1020;P30;N405051;N111222;P21;T31;B41;N32;N42;F52;N13231424;N33;N434445;N53;C04;N34;N54;N051525;E35;P55|70n21n81b43n63na3w74n45n85na5w16n76w96w67wa7n18n58n49n69ea9n",
            "F7|H|N00100111;N20;N303141;E40;N505152;P21;N02122232;N42;T03;N13;N23;N33;N43;P53;N041405;F24;N344454;N1525;B35;C45;N55|30n50n81n92n43n63w94n45w85n16n36n76n96n47w67n38w29wa9n5ab9an",
            "F7|H|C00;N102030;E40;N50515253;N011102;T21;N3141;N12;P22;P32;P42;N03;N13;N23;N33;F43;N04140515;N24342535;N44;N5455;B45|01n21n41n61n81e92w34n25n65n85n16n36n56n76w96w07n67w78n98n7ab",
            "F7|H|P00;N1011;B20;N30;C40;P50;N01;N213122;N41;N51;F02;P12;T32;N42;N52535455;N030405;N13;N233343;N142415;N34443545;E25|30b70n01n61na1n12w92n03w83n34n54n05w45n85n16w36w47w58n98n49e",
            "F7|H|P00;T10;N20;B30;N404142;P50;N011121;P31;N51525354;N020313;F12;P22;N32;C23;N33;N4344;N040514;N24;N34;E15;N25354555|27n29n38n47n49n67n69n14n89n65n54n74n23n63n98n21n41n01n50n90n",
            "F7|H|P00;N10111213;N20;P30;N4050;N01;N213141;P51;E02;N22;N32423343;N52;N0304;N23;T53;N141525;N24344454;F05;N35;B45;C55|30n50n01n81n12n43na3n14e34n94n45n16w56n47na7n09wa9n1aw5aw7ab",
            "F7|H|N00010203;N1011;E20;N304031;N505152;N21;P41;N12223242;N13;N23;C33;N434445;P53;P04;N14;N243425;T54;P05;F15;B35;P55|90n41n12n52n43w83n25w85n16n36n56n96n27w18n98n29n69b1an3aw9an",
            "F7|H|B00;N102011;N304050;N010212;N21314151;F22;N3242;P52;C03;N13;N23;N334353;T04;P14;P24;N34;N44;N54;N05152535;E45;P55|01b41n61n43n34w54w05n85wa5n36n56n27n87w58n78n98n09n69n89ea9n",
            "F7|H|P00;N10;E20;N30403141;T50;N011121;N51;N020304;N12131415;N22324252;N2324;N3343;F53;N34;N44;N54;C05;P25;N35;N45;B55|10n21n41ea1n52w92n03n83w34n85na5w56na7w78n98w69n89w1an5an9ab",
            "F7|H|P00;E10;P20;N304031;P50;N01;N11211222;N4151;N02;N324243;T52;N03132333;C53;N04;F14;N243444;B54;N05;N15;P25;N354555|90n01n21e41n81n52n03n63n14n94n25w96n07w18w38w98b09n69n1an3an",
            "F7|H|B00;N10;P20;N304041;P50;N011112;N21;T31;N51;N02030405;F22;N32423343;N52535455;C13;N2324;N14;N3435;N44;P15;P25;E45|10b21w41na1n32w03n43w63n83na3n54w45n27n67w38n78w98n29n49n89e",
            "F7|H|N00010203;N101112;N20;C30;N40504151;N2122;P31;N32;N42;N5253;N13;N232434;F33;N43;E04;N14;T44;N54;P05;N15253545;B55|30n50n63n83n14n54n74n65n16n76w96w27n67wa7w18n29w49w89na9b1an",
            "F7|H|N00;N10201121;P30;E40;N505152;P01;N314142;N02122232;T03;N13;F23;N33;P43;N535455;N04;N14;N243435;C44;B05;N1525;N45|10n01n61n81e52n92n74w65w85na5n16n36w56w27w18w98n09b5an7an9an",
            "F7|H|N0001;E10;N20302131;N40;P50;N11;N4151;N02120313;N22324252;B23;N33;F43;N53;N040515;P14;N24;N34;T44;N54;C25;N354555|90n21e81n72n03n23w43n34w85w76w96n07n27n47b67w87na7n58wa9n3an",
            "M4|H|T00;E10;B20;N304031;P50;N011112;N2122;C41;P02;N32423343;P52;N03;N13;F23;N041424;N34;P44|90n01n21n41b52n63n83n94n05n25w45w16n36w27n67n78n",
            "F7|H|N00011011;N202131;P30;E40;N50515253;N41;B02;N121323;N2232;N42;N030405;F33;N434445;N14;N24;N34;N54;C15;N25;T35;P55|30n61n72n74n81n92n94n65n96n56n27n67n16n14n98n58na9n29n49n5an",
            "F7|H|B00;N10203040;P50;N0102;T11;N21;F31;N41424344;P51;N122213;P32;N52;N03;N233334;P53;N04140515;C24;N5455;N25;N35;E45|10b90n61w32n52n72w92n74n94n05na5n36n76n07n98n49n69n89e3an5an",
            "F7|H|C00;E10;N2030;N40504151;N011121;P31;T02;N122232;F42;N52;P03;N13231424;N333444;P43;N53;N04;N54;N05152535;P45;B55|70n01n21e41n72n23w14n74w94w25n85na5w16n56na7w18n09na9b7an",
            "F7|H|N00010203;B10;N203040;P50;C11;N21312232;F41;N51;N1213;N42434445;N52;N23;N33;N53;P04;N141525;N2434;E54;N05;N35;T55|30b81wa1n32n92wa3w74na5w16n36n56n96w67n78n98e09n1an5an7an9an",
            "F7|H|N001020;N304041;B50;N010212;P11;N2131;N515253;N22322333;N42;P03;T13;C43;P04;N14241525;N34;N44;F54;P05;E35;N45;N55|50na1b23n43n83n34n74n05n36n96n47n67na7w18n78w69e89wa9w1an9aw",
            "M4|H|P00;N10111213;C20;N30;T40;N0102;N21312232;N41;P51;B42;E03;F23;N3343;P04;N14;N243444;P54|50n01n61n81n72n92n14n45n85b16e56w27w47w18n38w98n",
            "F7|H|N00010203;B10;E20;N304050;C11;N21;N31413242;P51;F12;N22;N52535455;N132314;N33;P43;N0405;N24;T34;P44;P15;P25;N3545|10b41n61n52w92n23n14w34w54w94n45n56n76n07n38n58n98n29n49n9an",
            "F7|H|N00010203;P10;N20;N30;N40;T50;P11;N21222324;N314151;C12;N32;N4252;N13;F33;N434454;B53;N041405;P34;E15;N25;N354555|30n50n70n90n81n32n52n54w74n25n65w36n76w07na7b38w29e49n69n5an",
            "F7|H|N001001;T20;N30;P40;R50;N11213141;N51;N021213;N2223;C32;P42;N52535455;B03;N33433444;P04;F14;P24;P05;N15;N2535;E45|50n61n81na1n12n92n83na3n05b65n56n96n27w18n38n29w69w89e1an3aw",
            "F6|H|N00100111;N20212223;B30;N4041;N31;P51;N02;C12;N32;N42;N03;N131424;T33;F43;E04;N3444;P54;N051525;P35;N45|61b92n03n63w83n34n74w05n85w16n56n47n87w18n58w98n29n89n7an",
            "F7|H|N00010203;N10201121;P30;N405051;N31;N41424344;F12;N223233;N52;N131415;N2324;N53;N04;N34;N54;B05;T25;P35;E45;C55|61n52n63na3n34w25wa5n16n76w96n67n18w58n98n09b69n89ea9n3an",
            "F7|H|N000111;N10;T20;P30;N40;P50;N21314151;N02;N122213;N324252;N03;F23;N334353;N0414;N24342535;C44;B54;P05;E15;N45;P55|10n30n70n90n81n32n03n54n05n45w56w07n27w87na7b38n09n29e7an9an",
            "F7|H|T00;E10;P20;N30;N40504151;N01112131;N02;N12;P22;N324243;N5253;N030405;F13;N233334;N14;P24;B44;C54;N15;N25;N354555|70n01n21e41n61n23w63na3n14w34n05w16w36w27n38n78b29na9n3an5an",
            "F7|H|P00;N10201121;P30;N40;B50;N01020304;N3141;T51;N12221323;F32;P42;C52;N333435;N435344;N14;N24;E54;N0515;N25;N45;P55|50n90b01n81w52n92n63w65w85na5n16n27n47n98e29n49n89w5an7aw9an",
            "F7|H|N00;B10;N20304050;N01;N11;F21;N31413242;N51;P02;T12;P22;N52;N03130414;N233343;C53;N24;N3435;N445455;P05;N1525;E45|10b01wa1n12w32w52w03n23na3n54n94n85w47n87wa7n38n78n89e1an5an",
            "F7|H|N00010203;N1011;E20;N30;N404142;N50;N213132;N51;N121314;P22;T52;F23;N33;N435354;P04;N24;N34;P44;B05;N15253545;C55|10n70n90n41e61na1n32w23wa3n54n65n36w76n47w67n18n78n49wa9n1ab"};

    private PredictDeadEnd1230Cases() {
    }

    private static final class Floor {
        int num;
        int cols;
        int rows;
        final List<Integer> types = new ArrayList<>();
        final int[] roomAt = new int[36];
        final boolean[] door = new boolean[72];
        final char[] kind = new char[72];
        int entrance;
    }

    private static final class Tally {
        int states;
        int painted;
        int split;
        int special;
        int bad;
        final TreeMap<String, Integer> why = new TreeMap<>();
        String first = "none";

        void add(String where, List<String> broken) {
            states++;
            bad += broken.isEmpty() ? 0 : 1;
            for (String b : broken) {
                why.merge(b, 1, Integer::sum);
            }
            if (!broken.isEmpty() && first.equals("none")) {
                first = where + " " + broken;
            }
        }

        @Override
        public String toString() {
            return bad + " of " + states + " pictures impossible " + why + ", first " + first;
        }
    }

    static void sweep(LogicCase c) throws Exception {
        try {
            Class.forName("com.killer560.hub.livemap.PredictedLayout");
        } catch (ClassNotFoundException e) {
            c.skip("Predict Unseen Rooms", "this jar has no livemap.PredictedLayout");
            return;
        }
        Object lm = Mod.staticCall("livemap.LiveMapConfig", "getInstance");
        Object pc = Mod.staticCall("livemap.predict.PredictiveRoomsConfig", "getInstance");
        Object funny = Mod.call(lm, "isFunnyMapRaw");
        Object byType = Mod.call(lm, "isColourByType");
        Object guess = Mod.call(pc, "isLayoutGuessRaw");
        Object special = Mod.call(pc, "isSpecialGuessRaw");
        Object enabled = Mod.call(pc, "isEnabledRaw");
        Object gate = Mod.staticCall("util.SkyblockGate", "isEnabled");
        Runnable puzzles = LayoutGuess1222Cases.puzzles(2);
        boolean hold = Arrays.stream(Mod.cls(PL).getDeclaredMethods()).anyMatch(m -> m.getName().equals("testHold"));
        Tally fresh = new Tally();
        Tally stale = new Tally();
        try {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.call(lm, "setFunnyMap", false);
            Mod.call(lm, "setColourByType", true);
            Mod.call(pc, "setLayoutGuess", true);
            Mod.call(pc, "setSpecialGuess", true);
            Mod.call(pc, "setEnabled", false);
            for (int i = 0; i < FLOORS.length; i++) {
                play(lm, i, hold, fresh, stale);
            }
        } finally {
            LayoutGuess1222Cases.reset();
            if (hold) {
                Mod.staticCall(PL, "testHold", false);
            }
            Mod.staticCall(PL, "testInline", (Object) null);
            Mod.staticCall(PL, "testPoll", false);
            Mod.call(lm, "setFunnyMap", funny);
            Mod.call(lm, "setColourByType", byType);
            Mod.call(pc, "setLayoutGuess", guess);
            Mod.call(pc, "setSpecialGuess", special);
            Mod.call(pc, "setEnabled", enabled);
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            puzzles.run();
        }
        c.note("new guess: " + fresh);
        c.note("last step's guess over the newly opened room: " + (hold ? stale.toString() : "this jar cannot hold one"));
        c.check("the predictor painted rooms, special ones and split ones among them", fresh.painted > 1000
                && fresh.special > 100 && fresh.split > 20, fresh.painted + " painted, " + fresh.special + " special, "
                + fresh.split + " split over " + fresh.states + " pictures");
        c.check("no picture of a new guess is a floor that cannot exist", fresh.bad == 0, fresh.toString());
        if (hold) {
            c.check("... nor the last guess over newer facts", stale.states > 100 && stale.bad == 0, stale.toString());
        }
    }

    private static void play(Object lm, int i, boolean hold, Tally fresh, Tally stale) throws Exception {
        Floor f = parse(FLOORS[i]);
        SplittableRandom rnd = new SplittableRandom(FLOORS[i].hashCode());
        boolean[] open = new boolean[f.types.size()];
        open[f.entrance] = true;
        LayoutGuess1222Cases.reset();
        Mod.staticCall(PL, "testInline", f.num == 0 ? "E" : "F" + f.num);
        for (int n = 1; ; n++) {
            boolean shot = i == SHOWN[0] && n == SHOWN[1];
            if (hold && n > 1) {
                Mod.staticCall(PL, "testHold", true);
                show(f, open);
                stale.add("floor " + i + " step " + n, read(lm, f, open, stale, null));
                Mod.staticCall(PL, "testHold", false);
            }
            show(f, open);
            fresh.add("floor " + i + " step " + n, read(lm, f, open, fresh, shot ? "pd1230.png" : null));
            List<Integer> next = new ArrayList<>();
            for (int e = 0; e < 72; e++) {
                if (f.door[e]) {
                    int a = f.roomAt[e / 2];
                    int b = f.roomAt[other(e)];
                    if (open[a] != open[b]) {
                        next.add(open[a] ? b : a);
                    }
                }
            }
            if (next.isEmpty()) {
                return;
            }
            open[next.get(rnd.nextInt(next.size()))] = true;
        }
    }

    private static int other(int e) {
        return (e & 1) == 0 ? e / 2 + 1 : e / 2 + 6;
    }

    private static boolean shown(Floor f, boolean[] open, int t) {
        for (int e = 0; e < 72; e++) {
            if (f.door[e] && (e / 2 == t && open[f.roomAt[other(e)]] || other(e) == t && open[f.roomAt[e / 2]])) {
                return true;
            }
        }
        return false;
    }

    /** Puts the floor with these rooms opened on the map item and its puzzle rows on the tab list. */
    private static void show(Floor f, boolean[] open) {
        String[] rows = new String[2 * f.rows - 1];
        for (int gz = 0; gz < rows.length; gz++) {
            StringBuilder sb = new StringBuilder();
            for (int gx = 0; gx < 2 * f.cols - 1; gx++) {
                int t = gx / 2 + gz / 2 * 6;
                int a = f.roomAt[t];
                char ch;
                if (gx % 2 == 0 && gz % 2 == 0) {
                    ch = a >= 0 && open[a] ? LETTERS.charAt(f.types.get(a)) : shown(f, open, t) ? '?' : '.';
                } else if (gx % 2 == 1 && gz % 2 == 1) {
                    ch = a >= 0 && open[a] && f.roomAt[t + 1] == a && f.roomAt[t + 6] == a && f.roomAt[t + 7] == a ? '=' : ' ';
                } else {
                    int e = 2 * t + (gx % 2 == 1 ? 0 : 1);
                    int b = f.roomAt[other(e)];
                    boolean seen = a >= 0 && open[a] || b >= 0 && open[b];
                    ch = !seen ? ' ' : a == b ? '=' : f.door[e] ? f.kind[e] : '#';
                }
                sb.append(ch);
            }
            rows[gz] = sb.toString();
        }
        StringBuilder tab = new StringBuilder();
        for (int t = 0; t < 36; t++) {
            int a = f.roomAt[t % 6 * 6 + t / 6];
            if (a >= 0 && f.types.get(a) == 1) {
                tab.append(open[a] ? 'N' : '?');
            }
        }
        Mod.setField(SRG, "puzzleCount", tab.length());
        Mod.setField(SRG, "puzzleRows", tab.toString());
        Mod.staticCall(LMF, "testLoadMapColors", (Object) rows);
        Mod.staticCall(PL, "testPoll", false);
    }

    /** What is painted, read from the fills, and what of it no floor can have. */
    private static List<String> read(Object lm, Floor f, boolean[] open, Tally tally, String png) throws Exception {
        GuiRenderState state = new GuiRenderState();
        GuiGraphicsExtractor g = new GuiGraphicsExtractor(Minecraft.getInstance(), state, -1, -1);
        Mod.staticCall(PL, "draw", g, lm, 0f, 0f, 1f);
        Object rects = Mod.staticCall("hud.GuiRects", "begin", g);
        Mod.staticCall(PL, "drawDoors", rects, lm, 0f, 0f, 1f);
        Mod.call(rects, "submit");
        Mod.staticCall("livemap.PredictedRoomsPainter", "draw", g, Minecraft.getInstance().font, lm, 0f, 0f, 1f);
        List<int[]> fills = new ArrayList<>();
        for (String fill : MapInfer1105Cases.fills(state)) {
            String[] p = fill.split("[,#-]");
            fills.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                    Integer.parseInt(p[3]), (int) Long.parseLong(p[4], 16)});
        }
        // one node a room: opened ones from the floor, painted and shown ones by the joins painted between tiles
        int[] node = new int[36];
        boolean[] room = new boolean[36];
        boolean[] guessed = new boolean[36];
        List<List<String>> kinds = new ArrayList<>();
        for (int t = 0; t < 36; t++) {
            int a = f.roomAt[t];
            node[t] = t;
            kinds.add(new ArrayList<>());
            if (a >= 0 && open[a]) {
                room[t] = true;
                node[t] = Arrays.stream(f.roomAt).boxed().toList().indexOf(a);
                continue;
            }
            int x = t % 6 * 20;
            int y = t / 6 * 20;
            for (int[] fl : fills) {
                if (fl[0] >= x && fl[1] >= y && fl[2] <= x + 16 && fl[3] <= y + 16 && fl[2] - fl[0] > 1 && fl[3] - fl[1] >= 16) {
                    guessed[t] = true;
                    String kind = kind(lm, fl[4]);
                    if (!kinds.get(t).contains(kind)) {
                        kinds.get(t).add(kind);
                    }
                }
            }
            room[t] = guessed[t] || shown(f, open, t);
        }
        for (int[] fl : fills) {
            for (int t = 0; t < 36; t++) {
                for (int d = 0; d < 2; d++) {
                    int o = d == 0 ? (t % 6 < 5 ? t + 1 : -1) : (t < 30 ? t + 6 : -1);
                    int x = t % 6 * 20 + (d == 0 ? 18 : 8);
                    int y = t / 6 * 20 + (d == 0 ? 8 : 18);
                    boolean whole = d == 0 ? fl[3] - fl[1] >= 16 : fl[2] - fl[0] >= 16;
                    if (o >= 0 && whole && guessed[t] && guessed[o] && fl[0] < x && fl[2] > x && fl[1] < y && fl[3] > y
                            && node[t] != node[o]) {
                        int from = node[o];
                        int to = node[t];
                        for (int u = 0; u < 36; u++) {
                            node[u] = node[u] == from ? to : node[u];
                        }
                    }
                }
            }
        }
        boolean[] claim = new boolean[36];
        int[] solid = new int[TYPES.length];
        for (int t = 0; t < 36; t++) {
            int a = f.roomAt[t];
            if (a >= 0 && open[a]) {
                int type = f.types.get(a);
                claim[node[t]] = type != 0 && type != 5;
                solid[type < 6 ? type : 0] += node[t] == t ? 1 : 0;
            } else if (guessed[t]) {
                boolean one = kinds.get(t).stream().anyMatch(k -> !k.equals("NORMAL") && !k.equals("FAIRY"));
                claim[node[t]] |= one;
                tally.painted++;
                tally.special += one ? 1 : 0;
                tally.split += kinds.get(t).size() > 1 ? 1 : 0;
                if (kinds.get(t).size() == 1 && node[t] == t) {
                    solid[Arrays.asList(TYPES).indexOf(kinds.get(t).get(0))]++;
                }
            }
        }
        int[] deg = new int[36];
        List<int[]> links = new ArrayList<>();
        List<String> broken = new ArrayList<>();
        for (int e = 0; e < 72; e++) {
            boolean across = (e & 1) == 0;
            int a = e / 2;
            int b = other(e);
            if (a % 6 >= f.cols || a / 6 >= f.rows || b >= 36 || (e & 1) == 0 && a % 6 == 5) {
                continue;
            }
            boolean fact = f.door[e] && (open[f.roomAt[a]] || open[f.roomAt[b]]);
            int x = a % 6 * 20 + ((e & 1) == 0 ? 16 : 0);
            int y = a / 6 * 20 + ((e & 1) == 0 ? 0 : 16);
            int w = (e & 1) == 0 ? 4 : 16;
            int h = (e & 1) == 0 ? 16 : 4;
            boolean painted = fills.stream().anyMatch(fl -> fl[0] >= x && fl[1] >= y && fl[2] <= x + w && fl[3] <= y + h
                    && (across ? fl[3] - fl[1] < 16 && fl[3] - fl[1] > 1 : fl[2] - fl[0] < 16 && fl[2] - fl[0] > 1));
            if (!fact && !painted || node[a] == node[b]) {
                continue;
            }
            deg[node[a]]++;
            deg[node[b]]++;
            links.add(new int[]{node[a], node[b]});
            if (claim[node[a]] && claim[node[b]]) {
                add(broken, "two one-door rooms joined");
            }
        }
        for (int t = 0; t < 36; t++) {
            if (room[t] && node[t] == t) {
                if (claim[t] && deg[t] > 1) {
                    add(broken, "a one-door room with more doors");
                }
                if (guessed[t] && deg[t] == 0) {
                    add(broken, "a painted room with no door");
                }
            }
        }
        boolean[] reached = new boolean[36];
        reached[node[Arrays.stream(f.roomAt).boxed().toList().indexOf(f.entrance)]] = true;
        for (boolean again = true; again; ) {
            again = false;
            for (int[] l : links) {
                if (reached[l[0]] != reached[l[1]]) {
                    reached[l[0]] = true;
                    reached[l[1]] = true;
                    again = true;
                }
            }
        }
        for (int t = 0; t < 36; t++) {
            if (guessed[t] && !reached[node[t]]) {
                add(broken, "a painted room not joined to the entrance");
            }
        }
        long puzzles = f.types.stream().filter(k -> k == 1).count();
        if (solid[1] > puzzles || solid[2] > 1 || solid[3] > 1 || solid[4] > 1) {
            add(broken, "a special painted more often than the floor has it");
        }
        if (png != null) {
            picture(lm, f, open, fills, png);
        }
        return broken;
    }

    private static void add(List<String> list, String s) {
        if (!list.contains(s)) {
            list.add(s);
        }
    }

    /** The room type whose color, dimmed however much, the fill is closest to. */
    private static String kind(Object lm, int fill) {
        String best = "NORMAL";
        double least = Double.MAX_VALUE;
        for (String type : TYPES) {
            int real = (Integer) Mod.staticCall("livemap.MapPainter", "typeColor", type, lm);
            if (type.equals("BLOOD")) {
                real = (Integer) Mod.call(lm, "getColorBlood");
            }
            double dot = 0;
            double len = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                dot += (fill >> shift & 0xFF) * (real >> shift & 0xFF);
                len += (real >> shift & 0xFF) * (real >> shift & 0xFF);
            }
            double k = Math.max(0.4, Math.min(1, dot / Math.max(1, len)));
            double off = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                off += Math.pow((fill >> shift & 0xFF) - k * (real >> shift & 0xFF), 2);
            }
            if (off < least) {
                least = off;
                best = type;
            }
        }
        return best;
    }

    /** The map as painted, the opened rooms and their doors drawn in under it from the floor. */
    private static void picture(Object lm, Floor f, boolean[] open, List<int[]> fills, String file) throws Exception {
        int s = 5;
        BufferedImage img = new BufferedImage((f.cols * 20 + 4) * s, (f.rows * 20 + 4) * s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x202020));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.translate(4 * s, 4 * s);
        g.scale(s, s);
        for (int t = 0; t < 36; t++) {
            int a = f.roomAt[t];
            int x = t % 6 * 20;
            int y = t / 6 * 20;
            if (a >= 0 && open[a]) {
                int type = f.types.get(a);
                g.setColor(new Color((Integer) Mod.staticCall("livemap.MapPainter", "typeColor",
                        type == 6 ? "NORMAL" : type == 7 ? "ENTRANCE" : TYPES[type], lm)));
                g.fillRect(x, y, t % 6 < 5 && f.roomAt[t + 1] == a ? 20 : 16, 16);
                if (t < 30 && f.roomAt[t + 6] == a) {
                    g.fillRect(x, y, 16, 20);
                }
            } else if (shown(f, open, t)) {
                g.setColor(Color.GRAY);
                g.fillRect(x, y, 16, 16);
            }
        }
        for (int[] fl : fills) {
            g.setColor(new Color(fl[4], true));
            g.fillRect(fl[0], fl[1], fl[2] - fl[0], fl[3] - fl[1]);
        }
        for (int e = 0; e < 72; e++) {
            if (f.door[e] && (open[f.roomAt[e / 2]] || open[f.roomAt[other(e)]])) {
                g.setColor(f.kind[e] == 'W' ? Color.BLACK : Color.WHITE);
                g.fillRect(e / 2 % 6 * 20 + ((e & 1) == 0 ? 16 : 5), e / 2 / 6 * 20 + ((e & 1) == 0 ? 5 : 16),
                        (e & 1) == 0 ? 4 : 6, (e & 1) == 0 ? 6 : 4);
            }
        }
        g.dispose();
        Path out = Path.of(file).toAbsolutePath();
        ImageIO.write(img, "png", out.toFile());
        System.out.println("[1230-logic-predict-deadend-sweep] picture " + out);
    }

    private static int digit(char c) {
        return c <= '9' ? c - '0' : c - 'a' + 10;
    }

    /** One line of layouts.txt; the walk from the entrance to blood carries the entrance, wither and blood doors. */
    private static Floor parse(String line) {
        String[] p = line.split("\\|");
        Floor f = new Floor();
        f.num = p[0].equals("E") ? 0 : p[0].charAt(1) - '0';
        int[][] size = {{4, 4}, {4, 5}, {5, 5}, {5, 5}, {6, 5}, {6, 6}, {6, 6}, {6, 6}};
        f.cols = size[f.num][0];
        f.rows = size[f.num][1];
        Arrays.fill(f.roomAt, -1);
        int blood = -1;
        for (String r : p[2].split(";")) {
            int id = f.types.size();
            f.types.add(LETTERS.indexOf(r.charAt(0)));
            for (int i = 1; i < r.length(); i += 2) {
                f.roomAt[digit(r.charAt(i)) + digit(r.charAt(i + 1)) * 6] = id;
            }
            f.entrance = r.charAt(0) == 'E' ? id : f.entrance;
            blood = r.charAt(0) == 'B' ? id : blood;
        }
        for (int i = 0; i + 2 < p[3].length(); i += 3) {
            int gx = digit(p[3].charAt(i));
            int gz = digit(p[3].charAt(i + 1));
            f.door[2 * (gx / 2 + gz / 2 * 6) + (gx % 2 == 1 ? 0 : 1)] = true;
        }
        Arrays.fill(f.kind, 'D');
        int[] via = new int[f.types.size()];
        int[] from = new int[f.types.size()];
        Arrays.fill(from, -2);
        from[f.entrance] = -1;
        List<Integer> queue = new ArrayList<>(List.of(f.entrance));
        for (int q = 0; q < queue.size(); q++) {
            int a = queue.get(q);
            for (int e = 0; e < 72; e++) {
                if (!f.door[e]) {
                    continue;
                }
                int x = f.roomAt[e / 2];
                int y = f.roomAt[other(e)];
                int b = x == a ? y : y == a ? x : -1;
                if (b >= 0 && from[b] == -2) {
                    from[b] = a;
                    via[b] = e;
                    queue.add(b);
                }
            }
        }
        for (int a = blood; a != f.entrance; a = from[a]) {
            f.kind[via[a]] = a == blood ? 'B' : from[a] == f.entrance ? 'E' : 'W';
        }
        return f;
    }
}
