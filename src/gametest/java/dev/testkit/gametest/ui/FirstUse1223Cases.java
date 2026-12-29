package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1223-ui-firstuse-warm (firstuse-1223), at the title screen before any world: in every session of killer560's logs the
 * first world tick, the first dungeon tick, the first map and the first HUD frame each hung on classes and JDK date text
 * loaded in the middle of the frame. All of that is loaded by now. The clock's first text is judged by what the client
 * thread allocates for it, which a busy PC does not change: 350 KB to 1 MB with the JDK's date text cold, 1.5 KB warm.
 *
 * <p>1223-ui-firstuse-packages (firstuse-rest-1223), at the same place: what was left, the menu's own classes, those of the
 * features that hung the first Skyblock and first dungeon tick, the two tables the dungeon parsed in a tick and in a frame,
 * and the menu's cards, which its first opening made.
 *
 * <p>1223-ui-menu-first-look (menu-firstdraw-1223), at the same place: in every session the frame that opened the menu took
 * 20 to 40 ms to draw and the first look at another page 57 to 130 ms, loading and linking what each card on it runs. Judged
 * by what the client thread allocates to open and draw all pages once, the first time against the second: 44 MB more when
 * nothing is ready, 1 MB when the title screen has read the cards.
 */
final class FirstUse1223Cases {

    private static final long CLOCK_BYTES = 100_000;
    private static final double FIRST_LOOK_MB = 10;

    private FirstUse1223Cases() {
    }

    static void warm(UiCase c) {
        List<String> want = new ArrayList<>(List.of("livemap.MapPainter", "livemap.MapDrawCache", "livemap.PredictedRoomsPainter"));
        if (Mod.isCheat()) {
            want.addAll(List.of("autopuzzles.AutoBlaze", "autopuzzles.AutoTeleportMaze", "autopuzzles.AutoWeirdos",
                    "autopuzzles.AutoIceFill", "autopuzzles.AutoTicTacToe", "autopuzzles.AutoWater",
                    "livemap.autoclear.EtherwarpPathfinder", "livemap.autoclear.WarpGraph", "livemap.autoclear.ExactWarpSearch"));
        }
        List<String> missing = missing(want);
        for (int i = 0; i < 40 && !missing.isEmpty(); i++) {
            c.ticks(5);
            missing = missing(want);
        }
        c.ticks(20); // the clock's own warm-up, started in the same tick
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] cost = c.onClient(mc -> {
            Object cfg = Mod.cfg("realtime.RealTimeConfig");
            boolean zone = (Boolean) Mod.call(cfg, "isShowZoneAbbreviation");
            Mod.staticCall("realtime.RealTimeFeature", "currentZone", cfg); // the reflection and the class, not the text
            Mod.call(cfg, "setShowZoneAbbreviation", true);
            try {
                long b0 = bean.getCurrentThreadAllocatedBytes(), t0 = System.nanoTime();
                Mod.staticCall("realtime.RealTimeFeature", "buildText", cfg);
                return new long[]{bean.getCurrentThreadAllocatedBytes() - b0, System.nanoTime() - t0};
            } finally {
                Mod.call(cfg, "setShowZoneAbbreviation", zone);
            }
        });
        c.note(String.format(Locale.ROOT, "first clock text %d bytes, %.1f ms; not loaded before the first world: %s",
                cost[0], cost[1] / 1e6, missing));
        c.check(missing.isEmpty(), "loaded only in the first world or dungeon, in the middle of a frame: " + missing);
        c.check(cost[0] < CLOCK_BYTES, "the clock's first text loads the JDK's date text in the frame: " + cost[0] + " bytes");
    }

    static void packages(UiCase c) {
        List<String> want = new ArrayList<>();
        for (String p : List.of("gui", "scoreboard", "secretwaypoints", "bloodrush", "doorhelpers", "livemap.predict")) {
            var dir = FabricLoader.getInstance().getModContainer("killer560smod")
                    .flatMap(m -> m.findPath("com/killer560/hub/" + p.replace('.', '/'))).orElseThrow();
            try (var files = Files.newDirectoryStream(dir, "*.class")) {
                files.forEach(f -> want.add(p + "." + f.getFileName().toString().replace(".class", "")));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        List<String> tables = List.of("bloodrush.BloodRushData#data"); // the door table is read on its own thread
        List<String> missing = List.of(), unread = List.of();
        for (int i = 0; i < 40; i++) {
            missing = missing(want);
            unread = tables.stream().filter(t -> Mod.staticField(t.split("#")[0], t.split("#")[1]) == null).toList();
            if (missing.isEmpty() && unread.isEmpty()) {
                break;
            }
            c.ticks(5);
        }
        c.note(want.size() + " classes, " + missing.size() + " not loaded before the first world and the first menu: "
                + missing.stream().limit(40).toList() + "; tables not read: " + unread);
        double cards = c.onClient(mc -> {
            if (Mod.staticField("gui.ModScreen", "tabs") != null) {
                return 0.0;
            }
            long t0 = System.nanoTime();
            Mod.staticCall("gui.ModScreen", "ensureTabs");
            return (System.nanoTime() - t0) / 1e6;
        });
        c.note("the first opening of the menu makes its cards for " + String.format(Locale.ROOT, "%.1f", cards) + " ms");
        c.check(want.size() > 150, "control: only " + want.size() + " classes found in the jar");
        c.check(missing.isEmpty(), missing.size() + " classes are loaded in the middle of a frame: " + missing.stream().limit(12).toList());
        c.check(unread.isEmpty(), "tables parsed in the middle of a tick or a frame: " + unread);
        c.check(cards == 0, "the menu's cards are first made when it is opened");
    }

    static void firstLook(UiCase c) {
        int cards = c.onClient(mc -> ((List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")).size());
        int read = 0;
        for (int i = 0; i < 60 && read < cards; i++) {
            c.ticks(5);
            read = c.onClient(mc -> ((Map<?, ?>) Mod.staticField("gui.FeatureCards", "DESCRIPTIONS")).size());
        }
        c.note(read + " of " + cards + " cards read before the menu is first opened");
        double first = openEveryPage(c, "first"), second = openEveryPage(c, "second");
        c.check(cards > 150, "control: only " + cards + " cards in the menu");
        c.check(second > 0.5, "control: opening every page allocated only " + second + " MB, so nothing was drawn");
        c.check(first - second < FIRST_LOOK_MB, String.format(Locale.ROOT,
                "the first look at the menu's pages loads their code in the frame: %.1f MB, the second look %.1f MB", first, second));
    }

    /** Opens each page of the menu and draws it once, on the client thread: the MB that allocates, all pages added up. */
    private static double openEveryPage(UiCase c, String look) {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        var classes = ManagementFactory.getClassLoadingMXBean();
        int pages = c.onClient(mc -> ((List<?>) Mod.staticField("gui.ModScreen", "tabs")).size());
        double mb = 0;
        StringBuilder each = new StringBuilder();
        for (int p = 0; p <= pages; p++) {
            int page = p % pages; // the first page again at the end: the menu keeps the page it was left on
            double[] cost = c.onClient(mc -> {
                long b0 = threads.getCurrentThreadAllocatedBytes(), k0 = classes.getTotalLoadedClassCount(), t0 = System.nanoTime();
                try {
                    Screen menu = (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class, int.class).newInstance(null, page);
                    menu.init(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                    menu.extractRenderState(new GuiGraphicsExtractor(mc, new GuiRenderState(), -1, -1), -1, -1, 0f);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                double ms = (System.nanoTime() - t0) / 1e6;
                return new double[]{(threads.getCurrentThreadAllocatedBytes() - b0) / 1e6, ms, classes.getTotalLoadedClassCount() - k0};
            });
            mb += cost[0];
            each.append(String.format(Locale.ROOT, " %.0f/%.1f/%.0f", cost[1], cost[0], cost[2]));
        }
        c.note(look + " look, each page's ms / MB / classes loaded:" + each);
        return mb;
    }

    private static List<String> missing(List<String> want) {
        return want.stream().filter(n -> !FabricLauncherBase.getLauncher().isClassLoaded("com.killer560.hub." + n)).toList();
    }
}
