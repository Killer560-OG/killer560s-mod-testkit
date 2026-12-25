package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 1222-ui-shader-*: a broken menu shader must never stop the game (mod amber-vsh-crash-1222; a member's game would not
 * start, "its crashing my game because it needs this amber_aurora.vsh"). Every pipeline drawn with one of the mod's own
 * shaders used to be registered with {@code RenderPipelines}, where vanilla treats it as required: one that is missing or
 * does not compile or link fails the whole resource reload. Each is now a {@code util.SafePipeline}, compiled on first
 * use; while its shader is broken the feature draws its plain version and one line is logged.
 * <ul>
 *   <li>1222-ui-shader-control: nothing broken. Amber's aurora, Ocean's falls and the Simple scene each draw through
 *       their shader (the frame counters rise, never the plain path), all eight pipelines compile on first use (the
 *       scoreboard blur's too), and nothing is reported off.</li>
 *   <li>1222-ui-shader-fault-amber: a resource pack replaces {@code amber_aurora.vsh} with text that does not compile.</li>
 *   <li>1222-ui-shader-fault-ocean: a pack hides {@code ocean_falls.vsh} ({@code filter.block}): the source is missing.</li>
 *   <li>1222-ui-shader-fault-simple: a pack makes {@code scene_simple_bg.vsh} call a function that is defined nowhere
 *       (it compiles, the program does not link) and breaks {@code scoreboard_blur.fsh}.</li>
 * </ul>
 * Each fault case: the reload with the pack succeeds and the pack stays selected, the title screen is still up, the scene
 * draws its plain version (still picture or rectangles) and not its shader, exactly one line names the shader and the
 * Minecraft version (none more after a second reload), a pipeline that is not broken keeps working, and with the pack off
 * again the shader draws again without a restart.
 * <p>
 * Fails on main: the reload with the pack fails and vanilla drops every resource pack (with the fault in the jar itself
 * the game does not start at all).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ShaderFailSafeSuite implements FabricClientGameTest {

    static final String[] CASES = {"1222-ui-shader-control", "1222-ui-shader-fault-amber", "1222-ui-shader-fault-ocean",
            "1222-ui-shader-fault-simple"};

    static final String SCENES = "mainmenu.MainMenuScenes";
    static final String MM = FontsMainMenuSuite.MM;
    static final String SAFE = "util.SafePipeline";
    static final String BLUR = "scoreboard.ScoreboardBlur";
    static final String PREVIEW = "killer560smod.previewScenes";
    static final String[] PIPELINES = {"amber_aurora", "ocean_falls", "scene_soft_light", "scene_soft_disc", "scene_cone_glow",
            "scene_simple_bg", "scene_simple_mote", "scoreboard_blur"};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (dev.testkit.harness.ScenarioList.active() || dev.testkit.harness.ModGate.missing() != null) {
            for (String n : CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            return;
        }
        boolean any = false;
        for (String n : CASES) {
            any |= UiCase.selected(n);
        }
        if (!any) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.computeOnClient(mc -> {
            if (Quiet.enabled()) {
                Quiet.apply();
            }
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            return null;
        });
        UiCase.run(ctx, "1222-ui-shader-control", ShaderFailSafeSuite::control);
        UiCase.run(ctx, "1222-ui-shader-fault-amber", c -> fault(c, AURORA, "amber_aurora", "ocean_falls", null, dir ->
                shader(dir, "amber_aurora.vsh", "#version 330\nthis vertex shader is broken on purpose (testkit 1222)\n")));
        UiCase.run(ctx, "1222-ui-shader-fault-ocean", c -> fault(c, FALLS, "ocean_falls", "amber_aurora",
                "{\"block\":[{\"namespace\":\"killer560smod\",\"path\":\"shaders/core/ocean_falls\\\\.vsh\"}]}", dir -> {
                }));
        UiCase.run(ctx, "1222-ui-shader-fault-simple", ShaderFailSafeSuite::simple);
    }

    // ---- shared ---------------------------------------------------------------------------------------------------------

    private interface Body {
        void run() throws Exception;
    }

    private interface PackFiles {
        void write(Path dir) throws Exception;
    }

    /** One main menu scene with its own shader: how to show it, and its frame counters (through the shader, plain). */
    private record Scene(String label, String theme, String mode, boolean preview, String hook, String value, String cls,
                         String plain) {

        void show(UiCase c) {
            if (preview) {
                System.setProperty(PREVIEW, "true");
            } else {
                System.clearProperty(PREVIEW);
            }
            c.onClient(mc -> {
                FontsMainMenuSuite.setMm(mc, "SEPARATE", theme, "AUTO", 100, true);
                Mod.call(Mod.cfg(MM), "setSceneMode", Mod.enumValue(MM + "$SceneMode", mode));
                if (hook != null) {
                    Mod.staticCall(SCENES, hook, value);
                }
                McCompat.setScreen(mc, new TitleScreen());
                return null;
            });
            c.ticks(40);
        }

        long[] counters(UiCase c) {
            return c.onClient(mc -> new long[]{((Number) Mod.field(Mod.ROOT + cls, "shaderFrames")).longValue(),
                    ((Number) Mod.field(Mod.ROOT + cls, plain)).longValue()});
        }

        /** Frames drawn over {@code ticks}: through the shader, plain. */
        long[] frames(UiCase c, int ticks) {
            long[] a = counters(c);
            c.ticks(ticks);
            long[] b = counters(c);
            return new long[]{b[0] - a[0], b[1] - a[1]};
        }

        /** Waits for the first frame either way (a painted scene draws nothing until its picture is decoded). */
        boolean drawing(UiCase c) {
            long[] a = counters(c);
            for (int i = 0; i < 240; i++) {
                c.ticks(10);
                long[] b = counters(c);
                if (b[0] + b[1] > a[0] + a[1]) {
                    return true;
                }
            }
            return false;
        }
    }

    static final Scene AURORA = new Scene("Amber's aurora", "AMBER", "FANCY", false, "setAmberSceneForTest", "AURORA",
            "mainmenu.AmberAuroraScene", "stillFrames");
    static final Scene FALLS = new Scene("Ocean's falls", "OCEAN", "FANCY", true, "setOceanSceneForTest", "CAVERN_FALLS",
            "mainmenu.OceanFallsScene", "stillFrames");
    static final Scene SIMPLE = new Scene("Amber's Simple scene", "AMBER", "SIMPLE", false, null, null,
            "mainmenu.SimpleScenes", "rectFrames");

    /** With the main menu settings, the scene mode, the scene hooks and the preview property saved and restored. */
    private static void around(UiCase c, Body body) throws Exception {
        PaintedScenesSuite.warmWebp(c);
        FontsMainMenuSuite.MmState saved = FontsMainMenuSuite.saveMm(c);
        Object mode0 = c.onClient(mc -> Mod.call(Mod.cfg(MM), "getSceneMode"));
        String before = System.getProperty(PREVIEW);
        try {
            c.onClient(mc -> {
                Mod.staticCall("mainmenu.TitleScreenLooks", "setEnabledForTest", false);
                return null;
            });
            c.ctx().getInput().setCursorPos(4, 4);
            body.run();
        } finally {
            if (before == null) {
                System.clearProperty(PREVIEW);
            } else {
                System.setProperty(PREVIEW, before);
            }
            c.onClient(mc -> {
                Mod.staticCall(SCENES, "setAmberSceneForTest", "");
                Mod.staticCall(SCENES, "setOceanSceneForTest", "");
                Mod.call(Mod.cfg(MM), "setSceneMode", mode0);
                return null;
            });
            FontsMainMenuSuite.restoreMm(c, saved);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> pipelines() {
        return new ArrayList<>((List<Object>) Mod.field(SAFE, "ALL"));
    }

    /**
     * Asks every SafePipeline for its pipeline on the render thread (which compiles one not yet checked since the last
     * reload). Name to {state before, usable, milliseconds the call took, state after}.
     */
    private static Map<String, String[]> probe(UiCase c) {
        return c.onClient(mc -> {
            Map<String, String[]> out = new LinkedHashMap<>();
            for (Object p : pipelines()) {
                String before = String.valueOf(Mod.field(p, "state"));
                long t0 = System.nanoTime();
                boolean usable = Mod.call(p, "get") != null;
                double ms = (System.nanoTime() - t0) / 1e6;
                out.put(String.valueOf(Mod.field(p, "name")), new String[]{before, String.valueOf(usable),
                        String.format(Locale.ROOT, "%.1f", ms), String.valueOf(Mod.field(p, "state"))});
            }
            return out;
        });
    }

    /**
     * Turns the scoreboard blur on for the session, as a launch with the setting on does. It stays on for the rest of the
     * client's run (a second pipeline object would report the same fault a second time); nothing draws it while the
     * blur setting is off.
     */
    private static void armBlur(UiCase c) {
        c.onClient(mc -> Mod.staticCall(BLUR, "register"));
    }

    /** The mod's "[Shaders] ..." lines since {@code mark}: all of them, or the one reporting {@code shader} off. */
    private static List<String> shaderLines(long mark, String shader) {
        List<String> out = new ArrayList<>();
        for (String line : LogTap.since(mark)) {
            if (line.contains(shader == null ? "[Shaders] " : "[Shaders] " + shader + " is off")) {
                out.add(line);
            }
        }
        return out;
    }

    private static Path gameLog(Minecraft mc) {
        return mc.gameDirectory.toPath().resolve("logs").resolve("latest.log");
    }

    private static long gameLogSize(UiCase c) {
        return c.onClient(mc -> {
            try {
                return Files.size(gameLog(mc));
            } catch (Exception e) {
                return 0L;
            }
        });
    }

    /** Notes what the game itself logged about {@code shader} after {@code from} (its first lines): vanilla's own errors. */
    private static void noteGameLog(UiCase c, long from, String shader) {
        List<String> lines = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try (RandomAccessFile f = new RandomAccessFile(gameLog(mc).toFile(), "r")) {
                byte[] b = new byte[(int) Math.min(400_000, Math.max(0, f.length() - from))];
                f.seek(from);
                f.readFully(b);
                for (String line : new String(b, StandardCharsets.UTF_8).split("\\R")) {
                    if (line.contains(shader) && out.size() < 8) {
                        out.add(line.length() > 260 ? line.substring(0, 260) + "..." : line);
                    }
                }
            } catch (Exception e) {
                out.add("(game log not read: " + e + ")");
            }
            return out;
        });
        for (String line : lines) {
            c.note("game log: " + line);
        }
    }

    private static void pack(Path dir, String filter) throws Exception {
        int format = PackDisablerCases.resourceMajor();
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("pack.mcmeta"), "{\"pack\":{\"description\":\"testkit 1222\",\"pack_format\":" + format
                + ",\"min_format\":" + format + ",\"max_format\":" + format + "}" + (filter == null ? "" : ",\"filter\":" + filter)
                + "}", StandardCharsets.UTF_8);
    }

    private static void shader(Path dir, String file, String text) throws Exception {
        Path p = dir.resolve("assets/killer560smod/shaders/core/" + file);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text, StandardCharsets.UTF_8);
    }

    /** One of the mod's shader files as the game reads it now. */
    private static String source(UiCase c, String file) {
        return c.onClient(mc -> {
            try (InputStream in = mc.getResourceManager().open(Identifier.fromNamespaceAndPath("killer560smod",
                    "shaders/core/" + file))) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        });
    }

    /**
     * Reloads the resources with {@code packId} selected or not. "ok", or what went wrong: a failed reload makes vanilla
     * drop every resource pack and reload once more, and the first reload's future then never completes.
     */
    private static String reload(UiCase c, String packId, boolean on) {
        CompletableFuture<Void> f = c.onClient(mc -> {
            var repo = mc.getResourcePackRepository();
            repo.reload();
            List<String> sel = new ArrayList<>(repo.getSelectedIds());
            sel.remove(packId);
            if (on) {
                sel.add(packId);
            }
            repo.setSelected(sel);
            return mc.reloadResourcePacks();
        });
        String waiting = "did not finish in 120 s";
        String result = waiting;
        for (int i = 0; i < 480 && result.equals(waiting); i++) {
            c.ticks(5);
            result = c.onClient(mc -> {
                if (f.isDone()) {
                    return f.isCompletedExceptionally() ? "failed" : "ok";
                }
                return on && !mc.getResourcePackRepository().getSelectedIds().contains(packId)
                        ? "failed and vanilla dropped the resource packs" : waiting;
            });
        }
        // Let the loading screen go, vanilla's second reload after a failure included.
        for (int i = 0; i < 480 && c.onClient(mc -> mc.gui.overlay() != null); i++) {
            c.ticks(5);
        }
        c.ticks(10);
        return result;
    }

    private static void restorePacks(UiCase c, Collection<String> selected, Path dir) {
        try {
            boolean changed = c.onClient(mc -> {
                var repo = mc.getResourcePackRepository();
                if (List.copyOf(repo.getSelectedIds()).equals(List.copyOf(selected))) {
                    return false;
                }
                repo.setSelected(selected);
                return true;
            });
            if (changed) {
                reload(c, "", false);
            }
        } finally {
            PackDisablerCases.deleteTree(dir);
        }
    }

    // ---- 1222-ui-shader-control -------------------------------------------------------------------------------------------

    static void control(UiCase c) throws Exception {
        around(c, () -> {
            long mark = LogTap.mark();
            for (Scene s : new Scene[]{AURORA, FALLS, SIMPLE}) {
                s.show(c);
                c.check(s.drawing(c), s.label() + " never drew a frame");
                long[] d = s.frames(c, 20);
                c.note(s.label() + ": " + d[0] + " frames through its shader, " + d[1] + " plain, over 20 ticks");
                c.check(d[0] >= 3 && d[1] == 0, s.label() + " with its shader intact drew " + d[0]
                        + " frames through the shader and " + d[1] + " plain ones");
            }
            if (!Mod.has(SAFE)) {
                c.note("this jar has no util.SafePipeline (before the fix): only the frame counters were checked");
                return;
            }
            armBlur(c);
            Map<String, String[]> got = probe(c);
            for (String name : PIPELINES) {
                String[] r = got.get(name);
                c.check(r != null, "no SafePipeline named " + name + " (found " + got.keySet() + ")");
                c.note(name + ": " + r[0] + " -> " + r[3] + ", asked in " + r[2] + " ms");
                c.check("true".equals(r[1]) && "compiled".equals(r[3]), name + " did not compile with nothing broken: " + r[3]);
            }
            List<String> said = shaderLines(mark, null);
            c.check(said.isEmpty(), "with nothing broken the mod logged " + said);
        });
    }

    // ---- 1222-ui-shader-fault-* -------------------------------------------------------------------------------------------

    /**
     * {@code scene}'s {@code shader} broken by a resource pack ({@code filter}: the pack's filter section or null,
     * {@code files}: what it holds); {@code healthy} is another of the mod's pipelines the pack leaves alone.
     */
    private static void fault(UiCase c, Scene scene, String shader, String healthy, String filter, PackFiles files)
            throws Exception {
        around(c, () -> {
            String packName = "testkit-1222-" + shader;
            Path dir = c.onClient(mc -> mc.getResourcePackDirectory().resolve(packName));
            String packId = "file/" + packName;
            Collection<String> selected0 = c.onClient(mc -> List.copyOf(mc.getResourcePackRepository().getSelectedIds()));
            LogTap.EXPECTED_ERRORS.add("[Shaders] " + shader + " is off");
            long mark = LogTap.mark();
            try {
                scene.show(c);
                c.check(scene.drawing(c), scene.label() + " never drew a frame");
                long[] before = scene.frames(c, 20);
                c.check(before[0] >= 3 && before[1] == 0, "before the fault " + scene.label() + " drew " + before[0]
                        + " frames through its shader and " + before[1] + " plain ones");

                pack(dir, filter);
                files.write(dir);
                long log0 = gameLogSize(c);
                long t0 = System.nanoTime();
                String how = reload(c, packId, true);
                c.note(String.format(Locale.ROOT, "reload with %s broken: %s (%.1f s)", shader, how,
                        (System.nanoTime() - t0) / 1e9));
                if (!"ok".equals(how)) {
                    noteGameLog(c, log0, shader);
                }
                c.check("ok".equals(how), "the reload with a broken " + shader + " " + how
                        + ": one broken menu shader stops the resources from loading");
                c.check(c.onClient(mc -> mc.getResourcePackRepository().getSelectedIds().contains(packId)),
                        "the pack is no longer selected after the reload");
                c.check(c.onClient(mc -> McCompat.screen(mc) instanceof TitleScreen), "the title screen is gone after the reload");

                long[] broken = scene.frames(c, 20);
                noteGameLog(c, log0, shader);
                c.note("with " + shader + " broken: " + broken[0] + " frames through the shader, " + broken[1] + " plain");
                c.check(broken[1] >= 3 && broken[0] == 0, "with " + shader + " broken " + scene.label() + " drew " + broken[0]
                        + " frames through its shader and " + broken[1] + " plain ones");
                // Reading a counter loads each scene's class, so the pipeline the pack leaves alone exists to be asked.
                AURORA.counters(c);
                FALLS.counters(c);
                Map<String, String[]> got = probe(c);
                c.check(got.get(shader) != null && got.get(healthy) != null, "no SafePipeline named " + shader + " or " + healthy
                        + " (found " + got.keySet() + ")");
                c.check("false".equals(got.get(shader)[1]), shader + " is still handed out: " + got.get(shader)[3]);
                c.check("true".equals(got.get(healthy)[1]), healthy + ", which the pack does not touch, is off too: "
                        + got.get(healthy)[3]);
                List<String> said = shaderLines(mark, shader);
                c.check(said.size() == 1, "expected one line reporting " + shader + " off, got " + said.size() + ": " + said);
                c.note("logged: " + said.get(0));
                c.check(said.get(0).contains(" ERROR ") && said.get(0).contains(shader + " is off on Minecraft 26."),
                        "the line does not carry the level, the shader and the Minecraft version: " + said.get(0));

                // A second reload with the pack still on: still the plain version, and nothing more is logged.
                how = reload(c, packId, true);
                c.check("ok".equals(how), "the second reload with a broken " + shader + " " + how);
                long[] again = scene.frames(c, 20);
                c.check(again[1] >= 3 && again[0] == 0, "after a second reload " + scene.label() + " drew " + again[0]
                        + " frames through its shader and " + again[1] + " plain ones");
                said = shaderLines(mark, shader);
                c.check(said.size() == 1, shader + " was reported " + said.size() + " times after a second reload");

                // The pack off again: the shader is back without a restart.
                how = reload(c, packId, false);
                c.check("ok".equals(how), "the reload without the pack " + how);
                long[] back = scene.frames(c, 20);
                c.note("with the pack off again: " + back[0] + " frames through the shader, " + back[1] + " plain");
                c.check(back[0] >= 3 && back[1] == 0, "with the pack off again " + scene.label() + " drew " + back[0]
                        + " frames through its shader and " + back[1] + " plain ones");
            } finally {
                restorePacks(c, selected0, dir);
            }
        });
    }

    /**
     * The Simple scene's backdrop shader made to fail at link, and the scoreboard blur's fragment shader at compile: the
     * scene draws its rectangles while its particle pipeline stays usable, and the blur pipeline is not handed out.
     */
    static void simple(UiCase c) throws Exception {
        String real = source(c, "scene_simple_bg.vsh");
        String unlinked = real.replace("void main() {", "float testkitMissing(float x);\n\nvoid main() {")
                .replace("pix = UV0;", "pix = UV0 * testkitMissing(1.0);");
        c.check(unlinked.contains("testkitMissing(float x);") && unlinked.contains("UV0 * testkitMissing(1.0);"),
                "scene_simple_bg.vsh no longer has the two lines this case rewrites");
        long mark = LogTap.mark();
        fault(c, SIMPLE, "scene_simple_bg", "scene_simple_mote", null, dir -> {
            shader(dir, "scene_simple_bg.vsh", unlinked);
            shader(dir, "scoreboard_blur.fsh", "#version 330\nthis fragment shader is broken on purpose (testkit 1222)\n");
            // Before the first reload with the pack. A jar from before the fix has no blur to turn on this way, and its
            // reload fails on the scene's shader alone.
            if (Mod.has(SAFE)) {
                LogTap.EXPECTED_ERRORS.add("[Shaders] scoreboard_blur is off");
                armBlur(c);
            }
        });
        // fault() asked every pipeline while the pack was on, and ended with the pack off again.
        List<String> said = shaderLines(mark, "scoreboard_blur");
        c.check(said.size() == 1, "expected one line reporting scoreboard_blur off, got " + said.size() + ": " + said);
        c.note("logged: " + said.get(0));
        String[] now = probe(c).get("scoreboard_blur");
        c.check("true".equals(now[1]), "with the pack off again the scoreboard blur is still off: " + now[3]);
    }
}
