package dev.testkit.gametest.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 1223-ui-gallery-amber and -light: one picture of every screen the mod opens, with sample data, on the 854x480 canvas a
 * 2560x1440 monitor gives. A tool to look at the mod's screens side by side, not a check: {@link UiSuite} runs it only when
 * the scenario filter names it. {@code TESTKIT_GALLERY=Reminders,Carry} limits it to screens whose name holds one of the
 * parts. Beside the pictures it writes {@code gallery-<theme>.tsv}: every screen's panel and every control's box.
 */
final class ScreenGallery1223Cases {

    static final String NAME = "1223-ui-gallery";
    /** Not drawn: a screen kept only for after 2.0. */
    private static final List<String> SKIP = List.of("mining.chmap.CrystalHollowsMapScreen", "gui.profit.MiningProfitScreen");

    /** A second look at a screen: its class, then a control's label to press, or "@x,y" from the panel's corner. */
    private static final String[][] STATES = {
            {"qol.RemindersScreen", "Edit"}, {"qol.RemindersScreen", "Past"}, {"carrytracker.CarryScreen", "@60,120"},
            {"social.BestFriendsScreen", "@60,90"}, {"social.FriendsListScreen", "@60,90"}, {"leapmenu.LeapOrderScreen", "Mage"},
            {"roomsim.SimMenuScreen", "Load a Room"}, {"lfg.LfgScreen", "Dungeons"}, {"scoreboard.ScoreboardEditorScreen", "Settings"}};

    private ScreenGallery1223Cases() {
    }

    static boolean wanted() {
        return System.getProperty("testkit.scenario", "").contains(NAME);
    }

    static void gallery(UiCase c, Deny deny, String theme) throws Exception {
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        Object hud = c.onClient(mc -> Mod.cfg("hud.HudConfig"));
        boolean auto = c.onClient(mc -> (Boolean) Mod.call(hud, "isAutoScale"));
        String themeBefore = c.onClient(mc -> MenuACases.themeName());
        StringBuilder boxes = new StringBuilder("screen\tkind\tlabel\tx\ty\tw\th\n");
        try {
            HudEditorCases.setWindow(c, 1708, 960, 2);
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", false);
                mc.resizeGui();
                return null;
            });
            OnlineLook1222Cases.theme(c, theme);
            sampleData(c);
            for (JsonElement e : deny.screens.getAsJsonArray("screens")) {
                JsonObject spec = e.getAsJsonObject();
                String rel = spec.get("class").getAsString();
                if (SKIP.contains(rel) || !chosen(rel) || !Mod.has(rel)) {
                    continue;
                }
                for (ScreenSweep.Built b : c.onClient(mc -> ScreenSweep.construct(c, mc, rel, spec))) {
                    shoot(c, theme, b.label(), b.screen(), boxes);
                    for (String[] state : STATES) {
                        if (state[0].equals(rel)) {
                            press(c, b.screen(), state[1]);
                            shoot(c, theme, b.label() + "+" + state[1], c.onClient(McCompat::screen), boxes);
                        }
                    }
                }
            }
            for (Map.Entry<String, Function<Minecraft, Object>> e : specials(c).entrySet()) {
                if (!chosen(e.getKey())) {
                    continue;
                }
                Screen s = null;
                try {
                    s = (Screen) c.onClient(e.getValue());
                } catch (Throwable t) {
                    c.note(e.getKey() + ": not built, " + UiCase.describe(t));
                }
                if (s != null) {
                    shoot(c, theme, e.getKey(), s, boxes);
                }
            }
        } finally {
            Path out = Report.dir().resolve("screens").resolve("gallery-" + theme.toLowerCase(java.util.Locale.ROOT) + ".tsv");
            Files.createDirectories(out.getParent());
            Files.writeString(out, boxes);
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", auto);
                return null;
            });
            OnlineLook1222Cases.theme(c, themeBefore);
            HudEditorCases.restoreWindow(c, window, gui);
        }
    }

    private static boolean chosen(String rel) {
        String only = System.getenv("TESTKIT_GALLERY");
        if (only == null || only.isBlank()) {
            return true;
        }
        for (String part : only.split(",")) {
            if (rel.toLowerCase(java.util.Locale.ROOT).contains(part.trim().toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static void shoot(UiCase c, String theme, String name, Screen s, StringBuilder boxes) {
        try {
            c.onClient(mc -> {
                if (McCompat.screen(mc) != s) {
                    McCompat.setScreen(mc, s);
                }
                return null;
            });
            c.ctx().getInput().setCursorPos(2, 2);
            c.ticks(8);
            String shot = "gallery-" + theme.toLowerCase(java.util.Locale.ROOT) + "-" + name;
            Report.screenshot(shot, c.ctx().takeScreenshot(Report.fileName(shot)));
            boxes.append(c.onClient(mc -> describe(name, McCompat.screen(mc))));
        } catch (Throwable t) {
            c.note(name + ": no picture, " + UiCase.describe(t));
        }
    }

    /** The panel and every visible control of the screen that is up. */
    private static String describe(String name, Screen s) {
        StringBuilder out = new StringBuilder();
        if (s == null) {
            return name + "\tclosed\t\t0\t0\t0\t0\n";
        }
        row(out, name, "canvas", s.getClass().getSimpleName(), 0, 0, s.width, s.height);
        try {
            int[] b = (int[]) Mod.call(s, "themedPanelBounds");
            if (b != null) {
                row(out, name, "panel", "", b[0], b[1], b[2], b[3]);
            }
        } catch (Throwable notThemed) {
            // a screen with its own look has no panel to report
        }
        for (GuiEventListener l : s.children()) {
            if (l instanceof AbstractWidget w && w.visible) {
                row(out, name, w.getClass().getSimpleName(), label(w), w.getX(), w.getY(), w.getWidth(), w.getHeight());
            }
        }
        return out.toString();
    }

    private static void row(StringBuilder out, String name, String kind, String label, int x, int y, int w, int h) {
        out.append(name).append('\t').append(kind).append('\t').append(label.replaceAll("\\s+", " ")).append('\t').append(x)
                .append('\t').append(y).append('\t').append(w).append('\t').append(h).append('\n');
    }

    private static String label(AbstractWidget w) {
        String plain = ChatFormatting.stripFormatting(w.getMessage().getString());
        return plain == null ? "" : plain.trim();
    }

    /** Presses the control with this label, or the point "@x,y" from the panel's top left corner. */
    private static void press(UiCase c, Screen s, String what) {
        c.onClient(mc -> {
            if (what.startsWith("@")) {
                String[] at = what.substring(1).split(",");
                int[] b = (int[]) Mod.call(s, "themedPanelBounds");
                MenuACases.press(s, b[0] + Integer.parseInt(at[0]), b[1] + Integer.parseInt(at[1]));
                return null;
            }
            for (GuiEventListener l : new ArrayList<>(s.children())) {
                if (l instanceof AbstractWidget w && w.visible && label(w).equals(what)) {
                    MenuACases.press(s, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                    return null;
                }
            }
            c.note(s.getClass().getSimpleName() + ": no control \"" + what + "\" to press");
            return null;
        });
        c.ticks(4);
    }

    /** Screens allow-screens.json cannot build: each needs more than plain arguments. */
    private static Map<String, Function<Minecraft, Object>> specials(UiCase c) {
        Map<String, Function<Minecraft, Object>> out = new java.util.LinkedHashMap<>();
        out.put("bosssim.BossStartScreen", mc -> make("bosssim.BossStartScreen", (Object) null));
        out.put("roomsim.SimSessionEndedScreen", mc -> make("roomsim.SimSessionEndedScreen", "the owner left"));
        out.put("luck.LuckScreen", mc -> make("luck.LuckScreen", (Object) null));
        out.put("fastleap.QueueLeapScreen", mc -> make("fastleap.QueueLeapScreen", List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M")));
        out.put("accounts.gui.AccountProxyConfigScreen", mc -> make("accounts.gui.AccountProxyConfigScreen", null,
                make("accounts.core.PrismAccount", "069a79f444e94726a5befca90e38aaf5", "Alice_L", "", "",
                        Mod.enumValue("accounts.core.PrismAccount$Source", "PRISM"), "", 0L)));
        out.put("invsort.InvSortLoadoutPick", mc -> make("invsort.InvSortLoadoutPick",
                make("invsort.InventorySorterScreen", (Object) null), 0));
        out.put("invsort.SortingInventoryScreen", mc -> make("invsort.SortingInventoryScreen", mc.player));
        out.put("autoroutes.AutoRoutesEditScreen", mc -> make("autoroutes.AutoRoutesEditScreen", null, null));
        out.put("intro.IntroScreen", mc -> make("intro.IntroScreen", (Object) null));
        out.put("screenshotcopy.ScreenshotEditorScreen", mc -> {
            try (var files = Files.list(Report.dir().resolve("screens"))) {
                return make("screenshotcopy.ScreenshotEditorScreen",
                        files.filter(p -> p.toString().endsWith(".png")).findFirst().orElseThrow());
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        return out;
    }

    /** The first declared constructor that takes these arguments. */
    private static Object make(String rel, Object... args) {
        next:
        for (Constructor<?> k : Mod.cls(rel).getDeclaredConstructors()) {
            Class<?>[] types = k.getParameterTypes();
            if (types.length != args.length) {
                continue;
            }
            for (int i = 0; i < args.length; i++) {
                if (args[i] != null && !java.lang.invoke.MethodType.methodType(types[i]).wrap().returnType().isInstance(args[i])) {
                    continue next;
                }
            }
            try {
                k.setAccessible(true);
                return k.newInstance(args);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot build " + rel + ": " + UiCase.describe(e), e);
            }
        }
        throw new AssertionError("no constructor of " + rel + " takes " + args.length + " such argument(s)");
    }

    @FunctionalInterface
    private interface Fill {
        void run() throws Exception;
    }

    private static void fill(UiCase c, String what, Fill f) {
        c.onClient(mc -> {
            try {
                f.run();
            } catch (Throwable t) {
                c.note("sample data for " + what + ": " + UiCase.describe(t));
            }
            return null;
        });
    }

    /** Invented entries for the screens that are empty without them. */
    @SuppressWarnings("unchecked")
    private static void sampleData(UiCase c) {
        long now = System.currentTimeMillis();
        fill(c, "reminders", () -> {
            Object cfg = Mod.cfg("qol.RemindersConfig");
            Mod.call(cfg, "setEnabled", true);
            List<Object> live = (List<Object>) Mod.call(cfg, "reminders");
            List<Object> past = (List<Object>) Mod.call(cfg, "past");
            live.clear();
            past.clear();
            String[] text = {"Check the forge", "Booster cookie runs out", "Collect minion coins", "Farming contest starts soon",
                    "Buy the auction before it ends"};
            for (int i = 0; i < text.length; i++) {
                live.add(make("qol.RemindersConfig$Reminder", now + (i * i + 1) * 1500_000L, text[i], i % 2 == 0,
                        i == 3 ? "8:15 PM" : (i + 1) * 25 + "m", i == 3));
                past.add(make("qol.RemindersConfig$Reminder", now - (i + 1) * 3_600_000L, text[i], i % 2 == 0, "30m", false));
            }
        });
        fill(c, "stun spots", () -> {
            Object cfg = Mod.cfg("thorn.ThornConfig");
            for (int i = 0; ((List<?>) Mod.call(cfg, "getStunSpots")).size() < 4; i++) {
                Mod.call(cfg, "addStunSpot", make("thorn.ThornConfig$StunSpot", 5.5 + i * 9, 69.0, 3.5 - i * 6, "Stun " + (i + 1),
                        i == 2 ? "M4" : "ANY"));
            }
        });
        fill(c, "auto sell", () -> Mod.call(Mod.cfg("autosell.AutoSellConfig"), "addDefaults"));
        fill(c, "online", () -> Mod.staticCall("onlinecount.OnlineScreen", "setFixtureForTest", "{\"total\":31,\"byLocation\":"
                + "[[\"Dungeon Hub\",9],[\"Catacombs\",8],[\"Hub\",5],[\"Private Island\",4],[\"Garden\",3],[\"Not in SkyBlock\",2]]}"));
        fill(c, "best friends", () -> {
            for (int i = 0; i < 6; i++) {
                Object r = Mod.staticCall("social.BestFriendsStore", "getOrCreate", new UUID(7L, i + 1L),
                        List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P", "Faye_R").get(i));
                Mod.setField(r, "totalPartyMs", (6 - i) * 7_900_000L);
                Mod.setField(r, "firstPartiedAtMs", now - 40L * 86_400_000L);
                Mod.setField(r, "lastPartiedAtMs", now - i * 86_400_000L);
                ((Map<String, Integer>) Mod.field(r, "dungeonRunsByFloor")).putAll(Map.of("F7", 14 - i, "M4", 3 + i));
            }
        });
        fill(c, "friends", () -> {
            List<Object> friends = new ArrayList<>();
            for (int i = 0; i < 9; i++) {
                friends.add(make("social.FriendsListSync$ParsedFriend", List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P",
                        "Faye_R", "Gus_T", "Hana_K", "Ivan_O").get(i), i < 5, i < 5 ? "SkyBlock - Dungeon Hub" : "Offline"));
            }
            Mod.staticCall("social.FriendsListSync", "applySync", friends, false);
        });
        fill(c, "parties", () -> {
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                list.append(i == 0 ? "" : ",").append("{\"id\":\"dddddddd000").append(i).append("\",\"leader\":\"")
                        .append(List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P", "Faye_R").get(i))
                        .append("\",\"leaderUuid\":\"00000000-0000-0000-0000-00000000000").append(i + 1)
                        .append("\",\"verified\":true,\"category\":\"dungeons\",\"activity\":\"").append(i % 2 == 0 ? "F7" : "M4")
                        .append("\",\"note\":\"").append(i % 2 == 0 ? "s+ only" : "chill runs, any class")
                        .append("\",\"reqs\":{\"cata\":").append(30 + i).append("},\"size\":").append(1 + i % 4)
                        .append(",\"max\":5,\"source\":\"mod\",\"ageMs\":").append(40_000 * (i + 1)).append("}");
            }
            Mod.call(Mod.cfg("lfg.LfgConfig"), "setEnabled", true);
            Mod.staticCall("lfg.LfgFeature", "onListingsForTest", "dungeons", "{\"listings\":[" + list + "]}");
        });
        fill(c, "carries", () -> Mod.staticCall("carrytracker.CarryTracker", "warm", (Object) null));
        c.ticks(10);
        fill(c, "carries", () -> {
            Mod.call(Mod.cfg("carrytracker.CarryTrackerConfig"), "setEnabled", true);
            Runnable nothing = () -> { };
            String[] who = {"Alice_L", "Bob_J", "Carl_Z", "Dora_M"};
            for (int i = 0; i < who.length; i++) {
                String why = (String) Mod.staticCall("carrytracker.CarryTracker", "add", who[i], 5 * (i + 1), i == 1 ? "F7" : "M4",
                        i == 1 ? 300 : 270, i == 3 ? 0 : 5, i == 3 ? 0L : 2_500_000L * (i + 1), nothing);
                if (why != null && !why.contains("already")) {
                    c.note("carry " + who[i] + ": " + why);
                }
            }
        });
        c.ticks(10);
        fill(c, "carries", () -> {
            for (int i = 0; i < 3; i++) {
                Mod.staticCall("carrytracker.CarryTracker", "adjust", "Alice_L", 1, (Runnable) () -> { });
                Mod.staticCall("carrytracker.CarryTracker", "adjust", "Bob_J", 1, (Runnable) () -> { });
            }
        });
        c.ticks(10);
    }
}
