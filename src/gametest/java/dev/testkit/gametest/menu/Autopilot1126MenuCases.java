package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1126-menu-autopilot-order (mod autopilot-menu-1126, killer560 2026-11-26): the Dungeons Autopilot tab has no status
 * line; its Order rows read Clear Room Before Secreting, Allow Insta Clearing, Do Puzzles, Ice Fill First, Quiz First, Skip
 * Unnecessary Secrets, Face Door on Arrival, Predict Doors, Auto Crypt, Save Room Before Blood, Intentionally Insta Clear Bad
 * Rooms, Leave Rooms Early with its Tic Tac Toe, Water Board and Quiz toggles, in that order, and none of the rows they took
 * the place of; each toggle sets its own puzzle; One-Tap Warp shows only with the Spirit Sceptre and keeps its value while
 * hidden. An old file: Insta Clear First's value stays as Allow Insta Clearing, Room Before Blood reads as Save Room Before
 * Blood ON, Leave Puzzle Waits and Tic Tac Toe Gaps set the toggles they covered, the old keys go with the next save. A fresh
 * file: Allow Insta Clearing, Save Room Before Blood and Leave Rooms Early ON, of its three only the Quiz. Legit jar: the tab
 * builds nothing.
 */
final class Autopilot1126MenuCases {

    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String TAB = "com.killer560.hub.gui.tab.AutoClearTab";

    private Autopilot1126MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1126-menu-autopilot-order", Autopilot1126MenuCases::order);
        MenuSuite.test(s, "1228-menu-ap-stcpuzzles", Autopilot1126MenuCases::stcPuzzles);
        MenuSuite.test(s, "1126-menu-autopilot-autoenable", Autopilot1126MenuCases::autoEnable);
    }

    private static List<String> labels(Session c, boolean scan) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                List<?> w;
                if (scan) {
                    w = (List<?>) tab.getClass().getMethod("searchScanWidgets").invoke(tab);
                } else {
                    w = (List<?>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                            Runnable.class).invoke(tab, 0, 0, 360, (Runnable) () -> { });
                }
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

    private static int at(List<String> labels, String prefix) {
        for (int i = 0; i < labels.size(); i++) {
            if (labels.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    /** One built row: its text without color codes, the title it stands under ("" above the first) and its place. */
    private record Row(String text, String title, int x, int y, int width) {
    }

    private static List<Row> rows(Session c, int width) {
        return c.onClient(mc -> {
            List<Row> out = new ArrayList<>();
            String title = "";
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                for (Object o : (List<?>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                        .invoke(tab, 0, 0, width, (Runnable) () -> { })) {
                    AbstractWidget w = (AbstractWidget) o;
                    String text = w.getMessage().getString().replaceAll("§.", "").trim();
                    if (w instanceof StringWidget) {
                        title = text;
                    }
                    out.add(new Row(text, title, w.getX(), w.getY(), w.getWidth()));
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the Dungeons Autopilot tab does not build: " + e, e);
            }
            return out;
        });
    }

    private static Row row(Session c, List<Row> rows, String name) {
        for (Row r : rows) {
            if (r.text.startsWith(name + ":")) {
                return r;
            }
        }
        c.check(false, "no " + name + " row: " + rows);
        return new Row("", "", -1, -1, 0);
    }

    /**
     * The card's titles (autopilot-enablerow-1225, autopilot-menurows-1225): only the card's switch stands above the first
     * one; Auto Enable On Dungeon Entry and Warp to Door Before Start share a row under Mode, both names whole at every width
     * that puts two rows side by side; Hide When Low is under Clearing with no title of its own. Pictures of the card in the
     * narrow and the wide drawer, top and bottom.
     */
    private static void titles(Session c) throws Exception {
        int stack = (Integer) Mod.field("gui.ModScreen", "STACK_BELOW");
        int ends = 14 + (Integer) Mod.field("gui.MenuStyle", "SWITCH_W");
        List<Row> l = rows(c, stack);
        List<Row> above = l.stream().filter(r -> r.title.isEmpty()).toList();
        c.check(above.size() == 1 && above.get(0).text.startsWith("Dungeons Autopilot"),
                "only the card's own switch should stand above the first title: " + above);
        Row enable = row(c, l, "Auto Enable On Dungeon Entry");
        Row warp = row(c, l, "Warp to Door Before Start");
        c.check(enable.title.equals("Mode") && warp.title.equals("Mode"),
                "Auto Enable On Dungeon Entry and Warp to Door Before Start should be under Mode, are under \"" + enable.title
                        + "\" and \"" + warp.title + "\"");
        c.check(enable.y == warp.y && enable.x < warp.x, "they should share a row: " + enable + " " + warp);
        Row hide = row(c, l, "Hide When Low");
        c.check(hide.title.equals("Clearing") && l.stream().noneMatch(r -> r.text.equals("Hide When Low")),
                "Hide When Low should be under Clearing with no title of its own, is under \"" + hide.title + "\"");
        for (int width = stack; width <= stack + 60; width += 5) {
            List<Row> at = rows(c, width);
            for (String name : new String[]{"Auto Enable On Dungeon Entry", "Warp to Door Before Start"}) {
                int need = c.onClient(mc -> mc.font.width(name));
                int have = row(c, at, name).width - ends;
                c.check(need <= have, name + " is cut off with rows " + width + " px wide: " + need + " px in " + have);
            }
        }
        Object hud = Mod.cfg("hud.HudConfig");
        boolean scale = (Boolean) Mod.call(hud, "isAutoScale");
        int[] window = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(),
                mc.options.guiScale().get()});
        try {
            for (boolean wide : new boolean[]{false, true}) {
                c.ctx().runOnClient(mc -> Mod.call(hud, "setAutoScale", !wide));
                if (wide) {
                    AuctionHouseCases.setWindow(c, 1920, 1080, 2);
                }
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, (Screen) Mod.staticCall("gui.ModScreen", "atTab", null,
                        "Dungeons Autopilot")));
                c.ctx().waitTicks(20);
                Screen menu = c.onClient(McCompat::screen);
                int content = c.onClient(mc -> (Integer) Mod.field(menu, "contentW"));
                c.note((wide ? "wide" : "narrow") + " drawer: rows " + content + " px wide, "
                        + (content < stack ? "one under the other" : "two side by side"));
                for (String end : new String[]{"top", "bottom"}) {
                    c.ctx().runOnClient(mc -> {
                        Mod.setField("gui.ModScreen", "scrollOffset",
                                end.equals("top") ? 0 : (Integer) Mod.field(menu, "maxScroll"));
                        Mod.call(menu, "rebuild");
                    });
                    c.ctx().waitTicks(5);
                    String name = c.name() + (wide ? "-wide-" : "-narrow-") + end;
                    Report.screenshot(name, c.ctx().takeScreenshot(Report.fileName(name)));
                }
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", scale);
            });
            AuctionHouseCases.setWindow(c, window[0], window[1], window[2]);
        }
    }

    /**
     * Auto Enable On Dungeon Entry (autopilot-auto-enable-1126): its place under the Mode title, OFF on a fresh config, and
     * a saved ON reads back after a load (the sim cases prove what it does).
     */
    static void autoEnable(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.check(labels(c, false).isEmpty(), "the legit jar's Dungeons Autopilot tab should build nothing");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-autosecret.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            titles(c);
            Files.deleteIfExists(file);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            c.check(Boolean.FALSE.equals(c.onClient(mc -> Mod.get(AS, "isAutoEnable"))),
                    "a fresh config should have Auto Enable On Dungeon Entry OFF");
            List<String> lf = labels(c, false);
            c.check(lf.get(Math.max(0, at(lf, "Auto Enable On Dungeon Entry"))).contains("OFF"),
                    "the row should read OFF on a fresh config: " + lf);
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setAutoEnable", true);
                Mod.call(Mod.cfg(AS), "save");
                Mod.set(AS, "setAutoEnable", false);
                Mod.staticCall(AS, "load");
            });
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            c.check(saved.contains("\"autoEnable\": true"), "the saved file should carry autoEnable true: " + saved);
            c.check(Boolean.TRUE.equals(c.onClient(mc -> Mod.get(AS, "isAutoEnable"))),
                    "a saved Auto Enable On Dungeon Entry ON should load back ON");
            c.check(!Boolean.TRUE.equals(c.onClient(mc -> Mod.staticCall("autosecret.DungeonsAutopilot", "isOn"))),
                    "switching it on in the menu outside a dungeon must not start Dungeons Autopilot");
        } finally {
            if (was != null) {
                Files.write(file, was);
            } else {
                Files.deleteIfExists(file);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
        }
    }

    private static final String[] ROOMS = {"SaveRoomBeforeBlood", "LeaveRoomsEarly", "LeaveTicTacToe", "LeaveWaterBoard", "LeaveQuiz"};

    /** {@link #ROOMS} as loaded now, 1 for on. */
    private static String rooms(Session c) {
        return c.onClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (String r : ROOMS) {
                out.append(Boolean.TRUE.equals(Mod.get(AS, "is" + r)) ? 1 : 0);
            }
            return out.toString();
        });
    }

    private static void press(Session c, String row) {
        c.ctx().runOnClient(mc -> {
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 360, (Runnable) () -> { })) {
                    if (((AbstractWidget) w).getMessage().getString().replaceAll("§.", "").trim().startsWith(row + ":")) {
                        Mod.call(w, "press");
                        return;
                    }
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the Dungeons Autopilot tab does not build: " + e, e);
            }
            throw new AssertionError("no " + row + " row");
        });
    }

    /** Leave Rooms Early and Save Room Before Blood: every row sets its own switch, the three puzzles go with their parent. */
    private static void leaveRows(Session c) {
        String[] rows = {"Save Room Before Blood", "Leave Rooms Early", "Tic Tac Toe", "Water Board", "Quiz"};
        String was = rooms(c);
        for (int i = 0; i < rows.length; i++) {
            StringBuilder want = new StringBuilder(rooms(c));
            want.setCharAt(i, want.charAt(i) == '1' ? '0' : '1');
            if (i > 1 && rooms(c).charAt(1) == '0') {
                press(c, rows[1]);
                want.setCharAt(1, '1');
            }
            press(c, rows[i]);
            c.check(want.toString().equals(rooms(c)), rows[i] + " pressed once: want " + want + ", have " + rooms(c));
        }
        c.ctx().runOnClient(mc -> Mod.set(AS, "setLeaveRoomsEarly", false));
        List<String> off = labels(c, false);
        c.check(at(off, "Tic Tac Toe") < 0 && at(off, "Water Board") < 0 && at(off, "Quiz:") < 0 && at(off, "Quiz First") >= 0,
                "the three puzzles go with Leave Rooms Early off: " + off);
        c.check(at(labels(c, true), "Quiz:") >= 0, "the menu search should still find them");
        c.ctx().runOnClient(mc -> {
            for (int i = 0; i < ROOMS.length; i++) {
                Mod.set(AS, "set" + ROOMS[i], was.charAt(i) == '1');
            }
        });
    }

    /** The row shows only in Secret Then Clear with Do Puzzles on. */
    static void stcPuzzles(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.check(labels(c, false).isEmpty(), "the legit jar's Dungeons Autopilot tab should build nothing");
            return;
        }
        Object mode = c.onClient(mc -> Mod.get(AS, "getMode"));
        Object puzzles = c.onClient(mc -> Mod.get(AS, "isDoPuzzles"));
        try {
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setMode", Mod.enumValue(AS + "$Mode", "SECRET_THEN_CLEAR"));
                Mod.set(AS, "setDoPuzzles", true);
            });
            List<String> on = labels(c, false);
            c.check(at(on, "Puzzles With Secrets") > at(on, "Do Puzzles"), "the row should be under Do Puzzles: " + on);
            c.ctx().runOnClient(mc -> Mod.set(AS, "setDoPuzzles", false));
            c.check(at(labels(c, false), "Puzzles With Secrets") < 0, "hidden with Do Puzzles off");
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setDoPuzzles", true);
                Mod.set(AS, "setMode", Mod.enumValue(AS + "$Mode", "SOLO_300"));
            });
            c.check(at(labels(c, false), "Puzzles With Secrets") < 0, "hidden in Solo 300");
            c.check(at(labels(c, true), "Puzzles With Secrets") >= 0, "the menu search scan should still find it");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setMode", mode);
                Mod.set(AS, "setDoPuzzles", puzzles);
            });
        }
    }

    static void order(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            List<String> l = labels(c, false);
            c.check(l.isEmpty(), "the legit jar's Dungeons Autopilot tab should build nothing, builds " + l);
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-autosecret.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        Object weaponWas = c.onClient(mc -> Mod.get(AC, "getWeapon"));
        Object oneTapWas = c.onClient(mc -> Mod.get(AC, "getOneTap"));
        try {
            // ---- rows and labels -------------------------------------------------------------------------------------
            c.ctx().runOnClient(mc -> Mod.set(AC, "setWeapon", Mod.enumValue(AC + "$Weapon", "HYPERION")));
            List<String> l = labels(c, false);
            c.note("tab: " + l);
            String[] order = {"Clear Room Before Secreting", "Allow Insta Clearing", "Do Puzzles",
                    "Ice Fill First", "Quiz First", "Skip Unnecessary Secrets", "Face Door on Arrival", "Predict Doors", "Auto Crypt",
                    "Save Room Before Blood", "Intentionally Insta Clear Bad Rooms",
                    "Grab Blessing Chests In M7", "Leave Rooms Early", "Tic Tac Toe:", "Water Board:",
                    "Quiz:"};
            int last = -1;
            for (String o : order) {
                int i = at(l, o);
                c.check(i > last, o + " should come after the row before it (at " + i + ", previous " + last + "): " + l);
                last = Math.max(last, i);
            }
            for (String gone : new String[]{"Blood First", "Clear First", "Insta Clear First", "Key Range", "Room Before Blood",
                    "Puzzle Wait", "Route Stall:", "Stopped", "Idle", "Room Order", "Secret Room Before Blood", "Tic Tac Toe Gaps",
                    "Leave Puzzle Waits", "Party Inner Loop"}) {
                c.check(at(l, gone) < 0, "\"" + gone + "\" should be gone from the tab: " + l);
            }
            String status = c.onClient(mc -> String.valueOf(Mod.staticCall("autosecret.AutoSecretFeature", "statusText")));
            c.check(!l.contains(status), "the status line \"" + status + "\" should be gone from the tab");
            for (String now : new String[]{"Puzzle Stall Timeout:", "Route Stall Timeout:"}) {
                c.check(at(l, now) >= 0, "\"" + now + "\" should be on the tab: " + l);
            }

            leaveRows(c);

            // ---- One-Tap Warp only with the Spirit Sceptre; value kept while hidden ------------------------------------
            c.ctx().runOnClient(mc -> Mod.set(AC, "setOneTap", Mod.enumValue(AC + "$OneTap", "AFTER_IMPACT")));
            c.check(at(l, "One-Tap Warp") < 0, "One-Tap Warp should be hidden with the Hyperion: " + l);
            c.check(at(labels(c, true), "One-Tap Warp") >= 0, "the menu search scan should still find One-Tap Warp");
            c.ctx().runOnClient(mc -> Mod.set(AC, "setWeapon", Mod.enumValue(AC + "$Weapon", "SPIRIT_SCEPTRE")));
            List<String> ls = labels(c, false);
            c.check(at(ls, "One-Tap Warp") >= 0, "One-Tap Warp should show with the Spirit Sceptre: " + ls);
            c.check(ls.get(Math.max(0, at(ls, "One-Tap Warp"))).contains("After Impact"),
                    "One-Tap Warp should keep its value while hidden: " + ls);
            // ---- Clear Weapon Both (ac-weapon-both-1129): its own value, One-Tap Warp shown (its bats fly) ----------------
            c.ctx().runOnClient(mc -> Mod.set(AC, "setWeapon", Mod.enumValue(AC + "$Weapon", "BOTH")));
            List<String> lb = labels(c, false);
            c.check(at(lb, "Clear Weapon") >= 0 && lb.get(Math.max(0, at(lb, "Clear Weapon"))).contains("Both"),
                    "Clear Weapon should read Both: " + lb);
            c.check(at(lb, "One-Tap Warp") >= 0, "One-Tap Warp should show with Both: " + lb);
            int weapons = c.onClient(mc -> Mod.cls(AC + "$Weapon").getEnumConstants().length);
            c.check(weapons == 3, "Clear Weapon should have exactly three options, has " + weapons);
            c.ctx().runOnClient(mc -> Mod.set(AC, "setWeapon", Mod.enumValue(AC + "$Weapon", "SPIRIT_SCEPTRE")));

            // ---- old file migration / fresh defaults ------------------------------------------------------------------
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"instaClear\": false, \"clearFirst\": true, \"keyBaseRange\": 3.0,"
                    + " \"secretOrder\": \"LARGEST_TO_SMALLEST\", \"roomBeforeBlood\": \"SKIP\", \"partyInnerLoop\": false,"
                    + " \"ticTacToeGaps\": true, \"leavePuzzleWaits\": false}", StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            c.check(Boolean.FALSE.equals(c.onClient(mc -> Mod.get(AS, "isInstaClear"))),
                    "an old Insta Clear First OFF should read Allow Insta Clearing OFF");
            double range = c.onClient(mc -> (Double) Mod.get(AS, "keyPickupRange"));
            c.check(Math.abs(range - 6.0) < 1e-9, "a saved Key Range should be ignored (the game's 1 + 5), reads " + range);
            c.check("11101".equals(rooms(c)), "Room Before Blood Skip and Tic Tac Toe Gaps ON should read Save Room Before Blood, Leave"
                    + " Rooms Early, Tic Tac Toe and Quiz ON, Water Board OFF: " + rooms(c));
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(AS), "save"));
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            c.check(!saved.contains("clearFirst") && !saved.contains("keyBaseRange") && saved.contains("\"instaClear\": false"),
                    "the saved file should drop clearFirst and keyBaseRange and keep instaClear false: " + saved);
            for (String old : new String[]{"secretOrder", "roomBeforeBlood", "partyInnerLoop", "ticTacToeGaps", "leavePuzzleWaits"}) {
                c.check(!saved.contains("\"" + old + "\""), "the saved file should drop " + old + ": " + saved);
            }
            Files.writeString(file, "{\"leavePuzzleWaits\": true}", StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            c.check("11111".equals(rooms(c)), "Leave Puzzle Waits ON covered Tic Tac Toe and Water Board: " + rooms(c));
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < ROOMS.length; i++) {
                    Mod.set(AS, "set" + ROOMS[i], i == 2 || i == 3);
                }
                Mod.call(Mod.cfg(AS), "save");
                Mod.staticCall(AS, "load");
            });
            c.check("00110".equals(rooms(c)), "the new switches should survive a save and a load: " + rooms(c));
            Files.deleteIfExists(file);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            c.check(Boolean.TRUE.equals(c.onClient(mc -> Mod.get(AS, "isInstaClear"))),
                    "a fresh config keeps the old default: Allow Insta Clearing ON");
            c.check("11001".equals(rooms(c)), "a fresh config has Save Room Before Blood, Leave Rooms Early and its Quiz ON only: "
                    + rooms(c));
            c.check(Boolean.FALSE.equals(c.onClient(mc -> Mod.call(Mod.cfg(AS), "clearsFirst"))),
                    "a fresh config (Solo 300) clears room by room, never every room before any secrets");
        } finally {
            if (was != null) {
                Files.write(file, was);
            } else {
                Files.deleteIfExists(file);
            }
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(AS, "load");
                Mod.set(AC, "setWeapon", weaponWas);
                Mod.set(AC, "setOneTap", oneTapWas);
            });
        }
    }
}
