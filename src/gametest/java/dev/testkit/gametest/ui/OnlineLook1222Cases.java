package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.TextRuns;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 1222-ui-online-look and 1222-ui-themed-frames (mod online-screen-look-1222): the Online Now screen had Refresh and Done
 * on the frame's bottom border, flat boxes instead of the theme's buttons, a frame far taller than its rows and no symbol
 * beside a place. Three sim screens (the F7 Boss chooser, Multiplayer, Session ended) drew the same flat buttons.
 *
 * <p>The frame is MEASURED IN THE PICTURE (the ring {@code ScreenChrome.frame} draws around every panel), not read from
 * the screen, so the same checks run on a jar whose screen reports no panel: the buttons must lie inside that frame,
 * nothing may lie over anything else, and the page may not be much taller than what it shows. What the screen draws
 * inside (texts, symbols) is read from an off-screen frame of the same screen.
 */
final class OnlineLook1222Cases {

    private static final String SCREEN = "onlinecount.OnlineScreen";
    private static final String ICONS = "onlinecount.OnlineIcons";

    /** The relay's place list (presence.ts LOCATIONS), which the mod's own list follows. */
    private static final String[] LOCATIONS = {"Private Island", "Garden", "Hub", "The Barn", "The Farming Islands", "The Park",
            "Gold Mine", "Deep Caverns", "Dwarven Mines", "Glacite Tunnels", "Crystal Hollows", "Mineshaft", "Spider's Den",
            "The End", "Crimson Isle", "Kuudra", "Dungeon Hub", "Catacombs", "Jerry's Workshop", "The Rift", "Dark Auction",
            "Galatea", "Backwater Bayou", "Fishing Outpost", "Instanced", "Skyblock", "Hypixel (not Skyblock)", "Main Menu",
            "Singleplayer", "Other Server"};
    private static final String[] GAMES = {"Bed Wars", "SkyWars", "Duels", "Murder Mystery", "Build Battle", "TNT Games",
            "Arcade Games", "Mega Walls", "Smash Heroes", "Blitz SG", "UHC Champions", "Speed UHC", "Cops and Crims",
            "Warlords", "VampireZ", "Arena Brawl", "The Walls", "Paintball", "Quakecraft", "Turbo Kart Racers", "Wool Wars",
            "Wool Games", "Housing", "The Pit", "Prototype"};
    private static final String UNKNOWN = "Some Place Nobody Listed";
    private static final String LONG_NAME = "An Island With A Name Far Longer Than Any Place The Relay Really Sends";

    /** Window width, height and GUI scale: scales 1 to 4, and the smallest screen Minecraft lays out (320 by 240). */
    private static final int[][] SIZES = {{854, 480, 1}, {854, 480, 2}, {640, 480, 2}, {1920, 1080, 2}, {1920, 1080, 3},
            {1920, 1080, 4}};

    /** A sim screen and the plain buttons whose look is sampled. */
    private static final String[][] FRAMED = {
            {"bosssim.BossStartScreen", "Section 1", "Simon Says"},
            {"roomsim.SimMultiplayerScreen", "Join", "Create Room"},
            {"roomsim.SimSessionEndedScreen", "Back to Sim Menu"}};

    private OnlineLook1222Cases() {
    }

    // ---- what is measured -------------------------------------------------------------------------------------------

    /** A box in the screen's own units; the ends are exclusive. */
    private record Box(double x0, double y0, double x1, double y1) {
        static Box of(ScreenRectangle r) {
            return new Box(r.left(), r.top(), r.right(), r.bottom());
        }

        boolean hits(Box o) {
            return x0 < o.x1 && o.x0 < x1 && y0 < o.y1 && o.y0 < y1;
        }

        /** Inside {@code o} with {@code pad} units to spare on every side. */
        boolean within(Box o, double pad) {
            return x0 >= o.x0 + pad && y0 >= o.y0 + pad && x1 <= o.x1 - pad && y1 <= o.y1 - pad;
        }

        boolean same(Box o, double slack) {
            return Math.abs(x0 - o.x0) <= slack && Math.abs(y0 - o.y0) <= slack && Math.abs(x1 - o.x1) <= slack
                    && Math.abs(y1 - o.y1) <= slack;
        }

        double midY() {
            return (y0 + y1) / 2;
        }

        @Override
        public String toString() {
            return num(x0) + "," + num(y0) + " to " + num(x1) + "," + num(y1);
        }
    }

    private record Text(String s, Box box) {
    }

    /** A drawn item and what its model resolved to. */
    private record Icon(Box box, Object model) {
    }

    private record Button(String label, Box box, boolean primary, boolean chip) {
    }

    /** A row as drawn: which row of the reply it is, its name, its count and its symbol (null: none on its line). */
    private record Row(int index, Text name, Text count, Icon icon) {
    }

    /**
     * One frame of a screen, drawn off screen: its widgets, texts and items, the panel it reports (null: not a themed
     * screen), the palette it drew with, and for each place of the reply its expected item and that item's model.
     */
    private record Look(int width, int height, List<Button> buttons, List<Text> texts, List<Icon> icons, Box panel, int ring,
                        int buttonTop, int buttonBottom, int primaryTop, int primaryBottom, int panelTop, int panelBottom,
                        Map<String, String> items,
                        Map<String, Object> models) {
    }

    /** A picture of the open screen and how many of its pixels one screen unit is. */
    private record Picture(BufferedImage img, double scale) {
        int at(double x, double y) {
            return img.getRGB((int) (x * scale), (int) (y * scale)) | 0xFF000000;
        }
    }

    /** A relay reply: the name its pictures are kept under and its rows (place, players) in relay order. */
    private record Reply(String label, Object[][] rows) {
        String json() {
            int total = 0;
            StringBuilder list = new StringBuilder();
            for (Object[] r : rows) {
                total += (Integer) r[1];
                list.append(list.isEmpty() ? "" : ",").append("[\"").append(r[0]).append("\",").append(r[1]).append(']');
            }
            return "{\"total\":" + total + ",\"byLocation\":[" + list + "]}";
        }
    }

    private static final Reply EMPTY = new Reply("empty", new Object[0][]);
    /** The five rows of the owner's picture. */
    private static final Reply FIVE = new Reply("five", new Object[][]{{"Dungeon Hub", 2}, {"Catacombs M7", 1},
            {"Crystal Hollows", 1}, {"Limbo", 1}, {"Main Menu", 1}});
    private static final Reply LONG = new Reply("long", new Object[][]{{"Turbo Kart Racers (Teams Insane)", 128},
            {LONG_NAME, 37}, {"Hypixel (not Skyblock)", 5}, {UNKNOWN, 1}});
    private static final Reply MANY = many();

    /** Every place of the relay's list and one of each derived shape: 36 rows with three, two and one digit counts. */
    private static Reply many() {
        List<String> names = new ArrayList<>(List.of(LOCATIONS));
        names.addAll(List.of("Limbo", "Main Lobby", "Skyblock (other)", "Catacombs F7", "Bed Wars (Doubles)", "SkyWars Lobby"));
        Object[][] rows = new Object[names.size()][];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new Object[]{names.get(i), Math.max(1, 300 / (i + 1))};
        }
        return new Reply("many", rows);
    }

    // ---- 1222-ui-online-look ----------------------------------------------------------------------------------------

    static void online(UiCase c) throws Exception {
        if (!Mod.has(SCREEN)) {
            c.skipCase("this jar has no Online Now screen");
            return;
        }
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = c.onClient(mc -> (Boolean) Mod.call(hud, "isAutoScale"));
        String oldTheme = MenuACases.themeName();
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        try {
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", false);
                return null;
            });
            theme(c, "AMBER");
            table(c);
            for (int[] size : SIZES) {
                HudEditorCases.setWindow(c, size[0], size[1], size[2]);
                String at = size[0] + "x" + size[1] + " GUI " + size[2];
                boolean keep = size[0] == 1920 && size[2] == 2;
                for (Reply reply : new Reply[]{EMPTY, FIVE, LONG, MANY}) {
                    page(c, reply, at, keep ? reply.label : null, 0);
                }
            }

            // The buttons and the panel are the theme's: another theme, another color, and each the palette's own.
            HudEditorCases.setWindow(c, 1920, 1080, 2);
            int amber = themed(c, "Amber", null);
            theme(c, "LIGHT");
            int light = themed(c, "Light", "five-light");
            theme(c, "AMBER");
            if (near(amber, light, 24)) {
                c.problem("the buttons do not follow the theme: Refresh is " + hex(amber) + " in Amber and " + hex(light)
                        + " in Light");
            }

            // Auto Scale lays the screen out in units that are not whole pixels: the buttons stay on the page there too.
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", true);
                return null;
            });
            HudEditorCases.setWindow(c, 1600, 900, 2);
            page(c, FIVE, "1600x900 GUI 2 with Auto Scale", "five-autoscale", 1);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(SCREEN, "setFixtureForTest", (Object) null);
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", oldAuto);
                Object cfg = Mod.cfg("gui.MenuConfig");
                Mod.call(cfg, "setTheme", Mod.enumValue("gui.MenuTheme", oldTheme));
                Mod.call(cfg, "save");
                return null;
            });
            HudEditorCases.restoreWindow(c, window, gui);
        }
    }

    /**
     * Opens the screen on {@code reply}, takes its picture and checks the page. {@code slack} is 0 where a screen unit is
     * a whole number of pixels; above 0 an edge measured in the picture may be that many units off and only the frame and
     * the buttons are checked.
     */
    private static void page(UiCase c, Reply reply, String at, String keepAs, double slack) throws Exception {
        String tag = at + ", " + reply.label + ": ";
        Screen s = open(c, reply);
        Picture pic = picture(c, s, keepAs);
        Look look = look(c, s, reply);
        Box frame = frame(pic, look.ring);
        if (frame == null) {
            c.problem(tag + "no frame in the picture (ring " + hex(look.ring) + ")");
            return;
        }
        Button refresh = button(look, "Refresh");
        Button back = button(look, "Back");
        if (refresh == null || back == null) {
            c.problem(tag + "no Refresh and Back on the screen: " + look.buttons);
            return;
        }
        c.note(tag + "frame " + frame + "; Refresh " + refresh.box + "; Back " + back.box + "; panel "
                + (look.panel == null ? "not reported" : look.panel.toString()));

        for (Button b : List.of(refresh, back)) {
            if (!b.box.within(frame, 4 - slack)) {
                c.problem(tag + b.label + " is not inside the page: button " + b.box + ", frame " + frame);
            }
        }
        if (refresh.box.hits(back.box)) {
            c.problem(tag + "Refresh and Back overlap: " + refresh.box + " and " + back.box);
        }
        // Back is the left end of the header bar, which is 22 high and 4 inside the frame.
        if (Math.abs(back.box.x0 - frame.x0 - 4) > slack || Math.abs(back.box.y0 - frame.y0 - 4) > slack
                || Math.abs(back.box.y1 - frame.y0 - 26) > slack) {
            c.problem(tag + "Back is not the header bar's left end: " + back.box + ", frame " + frame);
        }
        if (!frame.within(new Box(0, 0, look.width, look.height), 2 - slack)) {
            c.problem(tag + "the frame leaves the " + look.width + "x" + look.height + " screen: " + frame);
        }
        if (look.panel == null) {
            c.problem(tag + "the screen is not a themed screen, so its buttons draw as flat boxes");
        } else if (!look.panel.same(frame, slack)) {
            c.problem(tag + "the frame in the picture " + frame + " is not the panel the screen reports " + look.panel);
        }
        if (slack > 0) {
            return;
        }

        List<Row> rows = content(c, tag, reply, look, frame, refresh, back);
        int n = reply.rows.length;
        if (n > 0 && (rows.isEmpty() || rows.get(0).index != 0)) {
            c.problem(tag + "the first row is not drawn");
        }
        if (rows.size() < Math.min(n, 3)) {
            c.problem(tag + "only " + rows.size() + " of " + n + " rows are drawn");
        }

        // The page is as tall as what it shows: no long empty stretch between the last thing drawn and the buttons.
        double above = frame.y0;
        for (Text t : look.texts) {
            if (t.box.y1 <= refresh.box.y0) {
                above = Math.max(above, t.box.y1);
            }
        }
        for (Icon i : look.icons) {
            if (i.box.y1 <= refresh.box.y0) {
                above = Math.max(above, i.box.y1);
            }
        }
        if (refresh.box.y0 - above > 60) {
            c.problem(tag + "the page is taller than what it shows: " + num(refresh.box.y0 - above)
                    + " empty units above the buttons");
        }

        // More rows than the page holds: the wheel reaches the last one, and it is still on the page.
        if (!rows.isEmpty() && rows.size() < n) {
            Look end = wheel(c, s, reply, -1, n);
            List<Row> last = content(c, tag + "scrolled to the end, ", reply, end, frame, refresh, back);
            if (last.isEmpty() || last.get(last.size() - 1).index != n - 1 || last.get(0).index == 0) {
                c.problem(tag + "the wheel does not reach the last of " + n + " rows: it shows "
                        + (last.isEmpty() ? "none" : "rows " + (last.get(0).index + 1) + " to "
                        + (last.get(last.size() - 1).index + 1)));
            }
            List<Row> up = rows(reply, wheel(c, s, reply, 1, n));
            if (up.isEmpty() || up.get(0).index != 0) {
                c.problem(tag + "the wheel does not come back to the first row");
            }
            c.note(tag + rows.size() + " of " + n + " rows on the page, the rest by the wheel");
        }
    }

    /**
     * The checks on what one frame drew inside {@code frame}: every text and symbol on the page, none over another or
     * over a button, the rows in their columns and each with its own symbol. Returns the rows it found.
     */
    private static List<Row> content(UiCase c, String tag, Reply reply, Look look, Box frame, Button refresh, Button back) {
        List<Button> buttons = List.of(refresh, back);
        List<Text> body = new ArrayList<>();
        for (Text t : look.texts) {
            if (!t.box.within(frame, 2)) {
                c.problem(tag + "\"" + t.s + "\" is not inside the page: text " + t.box + ", frame " + frame);
            }
            // The header bar is 22 high, 4 under the frame's top: what ends in it is the title (drawn in several runs).
            if (t.box.y1 > frame.y0 + 27) {
                if (t.box.y0 < frame.y0 + 26) {
                    c.problem(tag + "\"" + t.s + "\" lies over the title bar: " + t.box);
                }
                body.add(t);
            }
        }
        for (int i = 0; i < body.size(); i++) {
            Text a = body.get(i);
            for (int j = i + 1; j < body.size(); j++) {
                if (a.box.hits(body.get(j).box)) {
                    c.problem(tag + "\"" + a.s + "\" lies over \"" + body.get(j).s + "\"");
                }
            }
            for (Button b : buttons) {
                if (a.box.hits(b.box) && !(a.s.equals(b.label) && a.box.within(b.box, 0))) {
                    c.problem(tag + "\"" + a.s + "\" lies over the " + b.label + " button");
                }
            }
            for (Icon icon : look.icons) {
                if (a.box.hits(icon.box)) {
                    c.problem(tag + "a symbol lies over \"" + a.s + "\": " + icon.box + " and " + a.box);
                }
            }
        }
        for (int i = 0; i < look.icons.size(); i++) {
            Icon a = look.icons.get(i);
            if (!a.box.within(frame, 4)) {
                c.problem(tag + "a symbol is not inside the page: " + a.box);
            }
            for (Button b : buttons) {
                if (a.box.hits(b.box)) {
                    c.problem(tag + "a symbol lies over the " + b.label + " button: " + a.box);
                }
            }
            for (int j = i + 1; j < look.icons.size(); j++) {
                if (a.box.hits(look.icons.get(j).box)) {
                    c.problem(tag + "two symbols overlap: " + a.box + " and " + look.icons.get(j).box);
                }
            }
        }

        List<Row> rows = rows(reply, look);
        if (rows.isEmpty()) {
            return rows;
        }
        Row first = rows.get(0);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            String name = (String) reply.rows[r.index][0];
            if (i > 0 && (r.index != rows.get(i - 1).index + 1 || r.name.box.y0 < rows.get(i - 1).name.box.y1)) {
                c.problem(tag + "\"" + name + "\" is not the next row under the one before it");
            }
            if (r.name.box.x0 != first.name.box.x0) {
                c.problem(tag + "\"" + name + "\" does not start in the name column: " + r.name.box);
            }
            if (r.count == null) {
                c.problem(tag + "\"" + name + "\" has no count on its line");
            } else {
                if (r.name.box.x1 + 4 > r.count.box.x0) {
                    c.problem(tag + "\"" + r.name.s + "\" runs into its count: name " + r.name.box + ", count " + r.count.box);
                }
                if (first.count != null && r.count.box.x1 != first.count.box.x1) {
                    c.problem(tag + "the count of \"" + name + "\" does not end in the count column: " + r.count.box);
                }
            }
        }
        if (!Mod.has(ICONS)) {
            c.problem(tag + "its rows have no symbol (this jar has none for any place)");
            return rows;
        }
        if (look.icons.size() != rows.size()) {
            c.problem(tag + look.icons.size() + " symbols drawn for " + rows.size() + " rows");
        }
        for (Row r : rows) {
            String name = (String) reply.rows[r.index][0];
            if (r.icon == null) {
                c.problem(tag + "\"" + name + "\" has no symbol on its line");
                continue;
            }
            if (r.icon.box.x1 + 2 > r.name.box.x0) {
                c.problem(tag + "the symbol of \"" + name + "\" touches its name: symbol " + r.icon.box + ", name " + r.name.box);
            }
            if (first.icon != null && r.icon.box.x0 != first.icon.box.x0) {
                c.problem(tag + "the symbol of \"" + name + "\" is not in the symbol column: " + r.icon.box);
            }
            // A compass needle and a clock hand move, so their model is whatever the tick made it; the rest must match.
            String item = look.items.get(name);
            boolean moves = item.contains("compass") || item.equals("clock");
            if (!moves && !Objects.equals(r.icon.model, look.models.get(name))) {
                c.problem(tag + "\"" + name + "\" does not draw its own symbol (" + item + ")");
            }
        }
        return rows;
    }

    /** The reply's rows that are drawn, top to bottom: a name (whole, or cut with "..."), the count and the item on its line. */
    private static List<Row> rows(Reply reply, Look look) {
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < reply.rows.length; i++) {
            String name = (String) reply.rows[i][0];
            String players = String.valueOf(reply.rows[i][1]);
            Text drawn = null;
            for (Text t : look.texts) {
                if (t.s.equals(name) || t.s.endsWith("...") && t.s.length() > 8
                        && name.startsWith(t.s.substring(0, t.s.length() - 3))) {
                    drawn = t;
                    break;
                }
            }
            if (drawn == null) {
                continue;
            }
            Text count = null;
            for (Text t : look.texts) {
                if (t != drawn && t.s.equals(players) && Math.abs(t.box.y0 - drawn.box.y0) < 1 && t.box.x0 > drawn.box.x0) {
                    count = t;
                }
            }
            Icon icon = null;
            for (Icon k : look.icons) {
                if (k.box.y0 <= drawn.box.midY() && drawn.box.midY() < k.box.y1) {
                    icon = k;
                }
            }
            out.add(new Row(i, drawn, count, icon));
        }
        return out;
    }

    /** {@code turns} wheel steps over the list ({@code dir} -1 is down), then the screen's next frame. */
    private static Look wheel(UiCase c, Screen s, Reply reply, int dir, int turns) {
        c.onClient(mc -> {
            for (int i = 0; i < turns; i++) {
                s.mouseScrolled(s.width / 2.0, s.height / 2.0, 0, dir);
            }
            return null;
        });
        c.ticks(2);
        return look(c, s, reply);
    }

    /**
     * The table of symbols: every place the relay can send has its own, a Catacombs floor, a game's lobby and a game's
     * mode take their parent's, and a name nobody listed gets the default (the map).
     */
    private static void table(UiCase c) {
        if (!Mod.has(ICONS)) {
            c.problem("this jar has no symbol for any place (no " + ICONS + ")");
            return;
        }
        List<String> places = new ArrayList<>(List.of(LOCATIONS));
        places.addAll(List.of("Limbo", "Main Lobby", "Skyblock (other)", "Catacombs E"));
        for (int floor = 1; floor <= 7; floor++) {
            places.add("Catacombs F" + floor);
            places.add("Catacombs M" + floor);
        }
        for (String game : GAMES) {
            places.addAll(List.of(game, game + " Lobby", game + " (Solo)", game + " (Teams Insane)", game + " (4v4v4v4)"));
        }
        List<String> bad = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            String fallback = item(UNKNOWN);
            if (!fallback.equals("map")) {
                out.add("an unknown place gets " + fallback + ", not the map");
            }
            for (String place : places) {
                String id = item(place);
                if (id.equals(fallback) || id.equals("air")) {
                    out.add(place + " has no symbol of its own (" + id + ")");
                }
            }
            String[][] alike = {{"Catacombs M7", "Catacombs"}, {"Catacombs E", "Catacombs"}, {"Skyblock (other)", "Skyblock"},
                    {"Bed Wars Lobby", "Bed Wars"}, {"Bed Wars (Doubles)", "Bed Wars"}, {"The Pit (Solo)", "The Pit"}};
            for (String[] pair : alike) {
                if (!item(pair[0]).equals(item(pair[1]))) {
                    out.add(pair[0] + " draws " + item(pair[0]) + ", not the " + item(pair[1]) + " of " + pair[1]);
                }
            }
            return out;
        });
        for (String b : bad) {
            c.problem("symbols: " + b);
        }
        c.note("symbols: " + places.size() + " places checked, the default is the map");
    }

    /** The registry path of the item the mod draws for {@code place}. */
    private static String item(String place) {
        return BuiltInRegistries.ITEM.getKey((Item) Mod.staticCall(ICONS, "of", place)).getPath();
    }

    /**
     * The five-row screen in the theme that is on now: its panel and Refresh must be the palette's own colors. Returns
     * the color sampled on Refresh.
     */
    private static int themed(UiCase c, String theme, String keepAs) throws Exception {
        Screen s = open(c, FIVE);
        Picture pic = picture(c, s, keepAs);
        Look look = look(c, s, FIVE);
        Button refresh = button(look, "Refresh");
        c.check(refresh != null, theme + ": no Refresh on the screen: " + look.buttons);
        int[] face = face(pic, look, refresh);
        if (!near(face[0], face[1], 14)) {
            c.problem(theme + ": Refresh is not drawn as the theme's button: " + hex(face[0]) + " where the palette has "
                    + hex(face[1]));
        }
        if (look.panel != null) {
            int[] panel = panel(pic, look);
            if (!near(panel[0], panel[1], 6)) {
                c.problem(theme + ": the frame is not the theme's panel: " + hex(panel[0]) + " where the palette has "
                        + hex(panel[1]));
            }
        }
        c.note(theme + ": Refresh " + hex(face[0]) + " (palette " + hex(face[1]) + ")");
        return face[0];
    }

    // ---- 1222-ui-themed-frames --------------------------------------------------------------------------------------

    static void frames(UiCase c) throws Exception {
        List<String[]> present = new ArrayList<>();
        for (String[] f : FRAMED) {
            if (Mod.has(f[0])) {
                present.add(f);
            }
        }
        if (present.isEmpty()) {
            c.skipCase("this jar has none of the sim's framed screens");
            return;
        }
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = c.onClient(mc -> (Boolean) Mod.call(hud, "isAutoScale"));
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        try {
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", false);
                return null;
            });
            // 1920x1080 at GUI 4 is 480 by 270: the F7 Boss chooser had Back over Spawn Withers there.
            for (int[] size : new int[][]{{854, 480, 1}, {854, 480, 2}, {1920, 1080, 2}, {1920, 1080, 4}}) {
                HudEditorCases.setWindow(c, size[0], size[1], size[2]);
                for (String[] f : present) {
                    framed(c, f, size[0] + "x" + size[1] + " GUI " + size[2], size[0] == 1920 && size[2] == 2, size[2] == 4);
                }
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", oldAuto);
                return null;
            });
            HudEditorCases.restoreWindow(c, window, gui);
        }
    }

    /** One sim screen at one size: a themed screen whose reported panel is the frame in the picture, every widget inside it,
     *  none over another, its plain buttons drawn as the theme's raised button, and ({@code press}) its way out still works. */
    private static void framed(UiCase c, String[] spec, String at, boolean keep, boolean press) throws Exception {
        String shortName = spec[0].substring(spec[0].indexOf('.') + 1);
        String tag = at + ", " + shortName + ": ";
        Screen s = c.onClient(mc -> {
            Screen n = build(spec[0]);
            McCompat.setScreen(mc, n);
            return n;
        });
        settle(c);
        Picture pic = picture(c, s, keep ? shortName : null);
        Look look = look(c, s, null);
        if (look.panel == null) {
            c.problem(tag + "not a themed screen, so its buttons draw as flat boxes");
        }
        Box frame = frame(pic, look.ring);
        if (frame == null) {
            c.problem(tag + "no frame in the picture (ring " + hex(look.ring) + ")");
            return;
        }
        if (look.panel != null && !look.panel.same(frame, 0)) {
            c.problem(tag + "the frame in the picture " + frame + " is not the panel the screen reports " + look.panel);
        }
        if (!frame.within(new Box(0, 0, look.width, look.height), 2)) {
            c.problem(tag + "the frame leaves the " + look.width + "x" + look.height + " screen: " + frame);
        }
        c.check(!look.buttons.isEmpty(), tag + "the screen has no widget");
        // Multiplayer's text boxes and dropdowns hold their own parts, which lie inside them by design.
        boolean apart = !spec[0].endsWith("SimMultiplayerScreen");
        for (int i = 0; i < look.buttons.size(); i++) {
            Button a = look.buttons.get(i);
            if (!a.box.within(frame, 0)) {
                c.problem(tag + "\"" + a.label + "\" is not inside the frame: widget " + a.box + ", frame " + frame);
            }
            for (int j = i + 1; apart && j < look.buttons.size(); j++) {
                if (a.box.hits(look.buttons.get(j).box)) {
                    c.problem(tag + "\"" + a.label + "\" lies over \"" + look.buttons.get(j).label + "\": " + a.box + " and "
                            + look.buttons.get(j).box);
                }
            }
        }
        for (int i = 1; i < spec.length; i++) {
            Button b = button(look, spec[i]);
            if (b == null) {
                c.problem(tag + "no \"" + spec[i] + "\" button: " + look.buttons);
                continue;
            }
            int[] face = face(pic, look, b);
            if (!near(face[0], face[1], 14)) {
                c.problem(tag + "\"" + spec[i] + "\" is not drawn as the theme's button: " + hex(face[0])
                        + " where the palette has " + hex(face[1]));
            }
        }
        c.note(tag + "frame " + frame + ", " + look.buttons.size() + " widgets");
        if (!apart) {
            return;
        }
        // The sim's own cases press these with the mouse: a click on a widget's middle must land on that widget.
        List<String> taken = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (var child : s.children()) {
                if (child instanceof AbstractWidget w && w.visible && w.active) {
                    Object hit = s.getChildAt(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0).orElse(null);
                    if (hit != w) {
                        out.add("\"" + w.getMessage().getString() + "\" (the click goes to " + (hit instanceof AbstractWidget o
                                ? "\"" + o.getMessage().getString() + "\"" : String.valueOf(hit)) + ")");
                    }
                }
            }
            return out;
        });
        if (!taken.isEmpty()) {
            c.problem(tag + "a click on its middle does not reach " + taken);
        }
        if (press) {
            AbstractWidget exit = c.onClient(mc -> {
                for (var child : s.children()) {
                    if (child instanceof AbstractWidget w && w.getMessage().getString().equals(spec[1])) {
                        return w;
                    }
                }
                return null;
            });
            c.clickWidget(s, exit);
            String now = c.onClient(mc -> McCompat.screen(mc) == null ? "no screen" : McCompat.screen(mc).getClass().getSimpleName());
            if (now.equals(shortName)) {
                c.problem(tag + "pressing " + spec[1] + " left the screen up");
            }
            c.note(tag + spec[1] + " pressed, now up: " + now);
        }
    }

    // ---- the screen, its picture and its frame ----------------------------------------------------------------------

    private static Screen build(String cls) {
        try {
            Class<?> k = Mod.cls(cls);
            if (cls.endsWith("SimSessionEndedScreen")) {
                var ctor = k.getDeclaredConstructor(String.class);
                ctor.setAccessible(true);
                return (Screen) ctor.newInstance("the owner left");
            }
            return (Screen) k.getConstructor(Screen.class).newInstance((Screen) null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot open " + cls, e);
        }
    }

    /** A new Online Now screen on {@code reply} (a screen asks once, so each reply gets its own). */
    private static Screen open(UiCase c, Reply reply) {
        Screen s = c.onClient(mc -> {
            Mod.staticCall(SCREEN, "setFixtureForTest", reply.json());
            Screen n = build(SCREEN);
            McCompat.setScreen(mc, n);
            return n;
        });
        settle(c);
        return s;
    }

    /** The pointer off every button (a hovered one is brighter), and frames enough for the screen to be drawn. */
    private static void settle(UiCase c) {
        c.ctx().getInput().setCursorPos(1, 1);
        c.ticks(6);
    }

    static void theme(UiCase c, String theme) {
        c.onClient(mc -> {
            Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
            return null;
        });
        c.ticks(2);
    }

    private static Picture picture(UiCase c, Screen s, String keepAs) throws Exception {
        boolean up = c.onClient(mc -> McCompat.screen(mc) == s);
        c.check(up, "the screen is not up: " + c.onClient(mc -> String.valueOf(McCompat.screen(mc))));
        String name = c.name() + "-" + (keepAs == null ? "probe" : keepAs);
        Path taken = c.ctx().takeScreenshot(Report.fileName(name));
        if (keepAs != null) {
            Report.screenshot(name, taken);
        }
        BufferedImage img = javax.imageio.ImageIO.read(taken.toFile());
        c.check(img != null, "no picture at " + taken);
        int width = c.onClient(mc -> s.width);
        return new Picture(img, img.getWidth() / (double) width);
    }

    private static Look look(UiCase c, Screen s, Reply reply) {
        return c.onClient(mc -> {
            GuiRenderState state = new GuiRenderState();
            s.extractRenderStateWithTooltipAndSubtitles(new GuiGraphicsExtractor(mc, state, -1, -1), -1, -1, 0.5f);
            List<Text> texts = new ArrayList<>();
            state.forEachText(t -> {
                String str = TextRuns.string(t);
                if (!str.isBlank()) {
                    texts.add(new Text(str, Box.of(TextRuns.box(t))));
                }
            });
            List<Icon> icons = new ArrayList<>();
            state.forEachItem(i -> {
                ScreenRectangle b = i.bounds();
                if (b != null) {
                    icons.add(new Icon(Box.of(b), i.itemStackRenderState().getModelIdentity()));
                }
            });
            List<Button> buttons = new ArrayList<>();
            for (AbstractWidget w : Frames.widgets(s)) {
                if (w.visible) {
                    buttons.add(new Button(net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString()),
                            new Box(w.getX(), w.getY(), w.getX() + w.getWidth(), w.getY() + w.getHeight()),
                            Mod.cls("gui.SettingsButtonWidget").isInstance(w) && (Boolean) Mod.field(w, "primary"),
                            Mod.cls("gui.SettingsButtonWidget").isInstance(w)
                                    && Boolean.FALSE.equals(Mod.call(w, "toggleState"))));
                }
            }
            Box panel = null;
            if (Mod.cls("gui.MenuThemedScreen").isInstance(s)) {
                int[] b = (int[]) Mod.call(s, "themedPanelBounds");
                if (b != null && b[2] > 0 && b[3] > 0) {
                    panel = new Box(b[0], b[1], b[0] + b[2], b[1] + b[3]);
                }
            }
            Map<String, String> items = new HashMap<>();
            Map<String, Object> models = new HashMap<>();
            if (reply != null && Mod.has(ICONS)) {
                for (Object[] r : reply.rows) {
                    Item item = (Item) Mod.staticCall(ICONS, "of", r[0]);
                    items.put((String) r[0], BuiltInRegistries.ITEM.getKey(item).getPath());
                    GuiRenderState one = new GuiRenderState();
                    new GuiGraphicsExtractor(mc, one, -1, -1).item(new ItemStack(item), 0, 0);
                    one.forEachItem(i -> models.put((String) r[0], i.itemStackRenderState().getModelIdentity()));
                }
            }
            // The palette of the screen that is up, as its own draw left it.
            Mod.staticCall("gui.MenuStyle", "use");
            return new Look(s.width, s.height, buttons, texts, icons, panel, color("FRAME_RING"), color("BTN_TOP"),
                    color("BTN_BOTTOM"), color("BTN_PRESSED_TOP"), color("BTN_PRESSED_BOTTOM"), color("PANEL_TOP"),
                    color("PANEL_BOTTOM"), items, models);
        });
    }

    private static int color(String field) {
        return (Integer) Mod.field("gui.MenuStyle", field) | 0xFF000000;
    }

    private static Button button(Look look, String label) {
        for (Button b : look.buttons) {
            if (b.label.equals(label)) {
                return b;
            }
        }
        return null;
    }

    /**
     * The frame in the picture, in screen units: {@code ScreenChrome.frame} draws a one-unit ring of the palette's ring
     * color around its panel, so the outermost columns holding a long run of that color are the ring's sides, and the
     * panel is the ring less one unit. Null when no column has such a run.
     */
    private static Box frame(Picture p, int ring) {
        int w = p.img.getWidth();
        int h = p.img.getHeight();
        int[] px = p.img.getRGB(0, 0, w, h, null, 0, w);
        int need = (int) (60 * p.scale);
        int x0 = -1;
        int x1 = -1;
        int y0 = 0;
        int y1 = 0;
        for (int x = 0; x < w; x++) {
            int run = 0;
            int best = 0;
            int end = 0;
            for (int y = 0; y < h; y++) {
                if (!near(px[y * w + x], ring, 6)) {
                    run = 0;
                } else if (++run > best) {
                    best = run;
                    end = y + 1;
                }
            }
            if (best >= need) {
                if (x0 < 0) {
                    x0 = x;
                    y0 = end - best;
                    y1 = end;
                }
                x1 = x + 1;
            }
        }
        return x0 < 0 ? null : new Box(x0 / p.scale + 1, y0 / p.scale + 1, x1 / p.scale - 1, y1 / p.scale - 1);
    }

    /**
     * {sampled, expected} on a raised themed button: 4 units in from its left end (clear of a centered label) at half its
     * height, against the palette's button gradient there (it runs from 2 under the top to 2 above the bottom; a screen's
     * main button has the pressed look's).
     */
    private static int[] face(Picture pic, Look look, Button button) {
        Box b = button.box;
        double y = (b.y0 + b.y1) / 2 + 0.5;
        double row = ((int) (y * pic.scale) + 0.5) / pic.scale;
        double t = (row - (b.y0 + 2)) / Math.max(1, b.y1 - b.y0 - 4);
        // A tab that is not chosen is a recessed chip, not a raised button.
        return new int[]{pic.at(b.x0 + 4.5, y), button.chip ? color("PILL_BG") : button.primary ? mix(look.primaryTop, look.primaryBottom, t)
                : mix(look.buttonTop, look.buttonBottom, t)};
    }

    /** {sampled, expected} just inside the panel's bottom-left bevel, where every screen leaves the panel bare. */
    private static int[] panel(Picture pic, Look look) {
        Box b = look.panel;
        double y = b.y1 - 4 + 0.5;
        double row = ((int) (y * pic.scale) + 0.5) / pic.scale;
        double t = (row - (b.y0 + 1)) / Math.max(1, b.y1 - b.y0 - 2);
        return new int[]{pic.at(b.x0 + 3.5, y), mix(look.panelTop, look.panelBottom, t)};
    }

    private static int mix(int a, int b, double t) {
        int r = 0xFF000000;
        for (int sh = 0; sh < 24; sh += 8) {
            int ca = (a >>> sh) & 0xFF;
            int cb = (b >>> sh) & 0xFF;
            r |= ((int) Math.round(ca + (cb - ca) * t) & 0xFF) << sh;
        }
        return r;
    }

    private static boolean near(int a, int b, int by) {
        for (int sh = 0; sh < 24; sh += 8) {
            if (Math.abs(((a >> sh) & 0xFF) - ((b >> sh) & 0xFF)) > by) {
                return false;
            }
        }
        return true;
    }

    private static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }
}
