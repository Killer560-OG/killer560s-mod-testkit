package dev.testkit.gametest.perf;

import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.perf.PerfBench.Switch;
import dev.testkit.harness.BenchCamera;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1223-perf-file-calls: which files the mod touches on the render thread while a dungeon run draws, ~3 min, only when named. In
 * {@link PerfBench}'s scene with its ALL ON set, the player's own checkmark pictures and his own scoreboard background on,
 * {@link FileCalls} records {@link #TICKS} ticks after everything has loaded once.
 * <ul>
 *   <li>Neither picture is looked at on the render thread. The disk of killer560's PC held one such look for over a second, and a
 *       look every 2 s meets every stall there is. Before small-render-thread-io-1223 both were.</li>
 *   <li>Both are still looked at (off the render thread), and a picture that is swapped or deleted meanwhile still changes what is drawn.</li>
 *   <li>Every other place in the mod that touched a file on the render thread is listed in the report, not judged.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class FileCallsTest implements FabricClientGameTest {

    private static final String NAME = "1223-perf-file-calls";
    private static final String MARKS = "livemap.MapMarks";
    private static final String BOARD = "scoreboard.ScoreboardBackgroundImage";
    private static final int TICKS = 240;
    /** The unopened room's mark: {@code unopened.png}. */
    private static final int UNOPENED = 4;
    private static final int RED = 0xFFE02020;
    private static final int BLUE = 0xFF2040E0;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank() || Scenario.skip(NAME)) {
            return;
        }
        List<String> report = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        if (!PerfBench.open(ctx, NAME, report)) {
            return;
        }
        Map<Switch, Boolean> defaults = new LinkedHashMap<>();
        Path mark = ctx.computeOnClient(mc -> ((Path) Mod.staticCall(MARKS, "spriteFolder")).resolve("unopened.png"));
        Path board = ctx.computeOnClient(mc -> (Path) Mod.field(BOARD, "FILE"));
        Object[] was = ctx.computeOnClient(mc -> new Object[]{Mod.get("livemap.LiveMapConfig", "isCustomCheckmarks"),
                Mod.get("livemap.LiveMapConfig", "getCheckmarkSource"), Mod.get("scoreboard.CustomScoreboardConfig", "isImageBackground")});
        try {
            List<Switch> all = ctx.computeOnClient(mc -> PerfBench.switches());
            defaults.putAll(ctx.computeOnClient(mc -> PerfBench.states(all)));
            Map<Switch, Boolean> on = PerfBench.allOn(defaults);
            picture(mark, RED);
            picture(board, RED);
            ctx.runOnClient(mc -> {
                PerfBench.apply(on);
                Mod.set("livemap.LiveMapConfig", "setEnabled", true);
                Mod.set("livemap.LiveMapConfig", "setCustomCheckmarks", true);
                Mod.set("livemap.LiveMapConfig", "setCheckmarkSource", 1);
                Mod.set("scoreboard.CustomScoreboardConfig", "setEnabled", true);
                Mod.set("scoreboard.CustomScoreboardConfig", "setImageBackground", true);
                Mod.staticCall(MARKS, "reloadUserSprites");
                Mod.staticCall(BOARD, "reload");
                BenchCamera.start(0f, 10f, PerfBench.PERIOD);
            });
            ctx.waitTicks(200);

            FileCalls recording = FileCalls.start();
            ctx.waitTicks(TICKS);
            List<FileCalls.Call> calls = recording.stop();
            List<FileCalls.Call> render = calls.stream().filter(c -> c.onRenderThread() && !c.mod().isEmpty()).toList();
            report.add(calls.size() + " file calls in " + TICKS + " ticks, " + render.size() + " of them the mod's on the render thread:");
            FileCalls.byPlace(render).forEach(p -> report.add("  " + p));
            for (String place : List.of(MARKS + ".", BOARD + ".")) {
                long here = render.stream().filter(c -> c.in(place)).count();
                long looks = calls.stream().filter(c -> c.in(place)).count();
                report.add(place + " looked at its file with " + looks + " calls, " + here + " on the render thread");
                if (here > 0) {
                    failures.add(place + " made " + here + " file calls on the render thread in " + TICKS + " ticks");
                }
                if (looks < 3) {
                    failures.add(place + " looked at its file with only " + looks + " calls in " + TICKS + " ticks: it does not follow a changed picture");
                }
            }

            // A swapped picture shows, a deleted one goes.
            Object[] red = ctx.computeOnClient(FileCallsTest::shown);
            if (red[0] == null || red[1] == null || (Integer) red[2] != RED) {
                failures.add("his red pictures are not in use: " + java.util.Arrays.toString(red));
            }
            picture(mark, BLUE);
            picture(board, BLUE);
            changes(ctx, "the swapped pictures", failures, s -> s[0] != null && s[1] != null && s[1] != red[1] && (Integer) s[2] == BLUE);
            Files.delete(mark);
            Files.delete(board);
            changes(ctx, "the deleted pictures", failures, s -> s[0] == null && s[1] == null);
        } catch (IOException e) {
            throw new AssertionError("[" + NAME + "] " + e, e);
        } finally {
            try {
                Files.deleteIfExists(mark);
                Files.deleteIfExists(board);
            } catch (IOException e) {
                report.add("could not delete the pictures: " + e);
            }
            ctx.runOnClient(mc -> {
                BenchCamera.stop();
                PerfBench.apply(defaults);
                Mod.set("livemap.LiveMapConfig", "setCustomCheckmarks", was[0]);
                Mod.set("livemap.LiveMapConfig", "setCheckmarkSource", was[1]);
                Mod.set("scoreboard.CustomScoreboardConfig", "setImageBackground", was[2]);
            });
            for (String line : report) {
                System.out.println("[" + NAME + "] " + line);
            }
            PerfBench.close(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError("[" + NAME + "] " + failures.size() + " failure(s):\n  " + String.join("\n  ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** {his mark, the board's texture, the mark's first pixel (0 without one)} as the next frame would draw them. */
    private static Object[] shown(Minecraft mc) {
        Object sprite = Mod.staticCall(MARKS, "userSprite", UNOPENED);
        Identifier id = (Identifier) Mod.staticCall(BOARD, "texture");
        return new Object[]{sprite, id == null ? null : mc.getTextureManager().getTexture(id),
                sprite == null ? 0 : ((int[][]) Mod.call(sprite, "argb"))[0][0]};
    }

    private static void changes(ClientGameTestContext ctx, String what, List<String> failures, java.util.function.Predicate<Object[]> done) {
        for (int t = 0; t < 120; t += 2) {
            if (done.test(ctx.computeOnClient(FileCallsTest::shown))) {
                return;
            }
            ctx.waitTicks(2);
        }
        failures.add(what + " did not reach the map and the scoreboard within 6 s: " + java.util.Arrays.toString(ctx.computeOnClient(FileCallsTest::shown)));
    }

    private static void picture(Path file, int color) throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 256; i++) {
            img.setRGB(i % 16, i / 16, color);
        }
        Files.createDirectories(file.getParent());
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", bytes);
        Files.write(file, bytes.toByteArray());
    }
}
