package dev.testkit.gametest.logic;

import com.mojang.blaze3d.systems.RenderSystem;
import com.sun.management.ThreadMXBean;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.impl.client.rendering.hud.HudElementRegistryImpl;
import net.fabricmc.fabric.impl.client.rendering.hud.HudLayer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.resources.Identifier;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Mod job stab-boot2-1223: a HUD layer that throws costs its own drawing, never the game.
 *
 * <pre>
 * 1223-logic-hud-layers       every HUD layer of the mod is guarded: one that throws is named and tried only now and then,
 *                             the others miss nothing, and Minecraft draws its own while a replacement fails
 * </pre>
 */
final class StabBoot1223Cases {

    private StabBoot1223Cases() {
    }

    static boolean await(BooleanSupplier done, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!done.getAsBoolean() && System.currentTimeMillis() < end) {
            if (RenderSystem.isOnRenderThread()) { // Minecraft.getInstance() throws on the test thread
                LogicCase.waitUntil(System.currentTimeMillis() + 20); // keeps the window answering
            } else {
                Thread.sleep(20);
            }
        }
        return done.getAsBoolean();
    }

    // ---- HUD layers --------------------------------------------------------------------------------------------

    private static final String WRAPPED = Mod.ROOT + "hud.HudLayers$";

    /** A HUD layer of the mod's own (its class is the mod's), registered with Fabric the way every feature does it. */
    private static final class Planted {
        final Identifier id;
        final HudLayer layer;
        int calls;
        /** Whether the last draw ended without a throw. */
        boolean clean;

        Planted(String path, Consumer<GuiGraphicsExtractor> draw) {
            id = Identifier.fromNamespaceAndPath("killer560smod", path);
            Mod.staticCall("hud.GuiOverlays", "overlay", path, (Consumer<GuiGraphicsExtractor>) g -> {
                calls++;
                clean = false;
                draw.accept(g);
                clean = true;
            });
            layer = HudElementRegistryImpl.ROOT_ELEMENTS.values().stream().flatMap(r -> r.layers().stream()).filter(l -> l.id().equals(id))
                    .findFirst().orElseThrow(() -> new AssertionError("Fabric has no layer " + id));
        }
    }

    static void hudLayers(LogicCase c) throws Exception {
        HudElement vanilla = (g, d) -> {
        };
        List<String> bare = new ArrayList<>();
        int added = 0;
        int replaced = 0;
        for (HudElementRegistryImpl.RootLayer root : HudElementRegistryImpl.ROOT_ELEMENTS.values()) {
            for (HudLayer layer : root.layers()) {
                HudElement drawn = layer.isRemoved() ? vanilla : layer.element(vanilla);
                String cls = drawn.getClass().getName();
                if (cls.equals(WRAPPED + "Replacement")) {
                    replaced++;
                } else if (cls.startsWith(WRAPPED)) {
                    added++;
                } else if (drawn != vanilla) {
                    bare.add(layer.id() + " (" + cls + ")");
                }
            }
        }
        c.eq("HUD layers without a guard", List.of(), bare);
        c.check("the mod's layers are guarded as they are registered", added >= 5 && replaced >= 3, added + " added, " + replaced + " replaced");

        int[] tries = new int[1];
        Planted broken = new Planted("stabboot2_broken", g -> {
            g.pose().translate(50, 50);
            throw new IllegalStateException("planted");
        });
        Planted error = new Planted("stabboot2_error", g -> {
            throw new NoClassDefFoundError("planted");
        });
        Planted recovers = new Planted("stabboot2_recovers", g -> {
            if (++tries[0] <= 3) {
                throw new IllegalStateException("planted");
            }
        });
        Planted healthy = new Planted("stabboot2_healthy", g -> {
        });
        List<Planted> all = List.of(broken, error, recovers, healthy);
        GuiGraphicsExtractor g = new GuiGraphicsExtractor(Minecraft.getInstance(), new GuiRenderState(), -1, -1);
        long mark = LogTap.mark();
        int frames = 0;
        int escaped = 0;
        int moved = 0;
        int recoveredInRow = 0;
        try {
            long start = System.nanoTime();
            long ms = 0;
            // About a second of frames; longer only when a stalled PC made the recovering one rest longer.
            while (ms < 1_000 || (ms < 8_000 && (frames < 60 || recoveredInRow < 20))) {
                frames++;
                int before = recovers.calls;
                for (Planted p : all) {
                    try {
                        draw(g, p.id, p.layer, vanilla);
                    } catch (Throwable t) {
                        escaped++;
                    }
                }
                if (g.pose().m20() != 0) {
                    moved++;
                    g.pose().identity();
                }
                recoveredInRow = recovers.calls > before && recovers.clean ? recoveredInRow + 1 : 0;
                Thread.sleep(4);
                ms = (System.nanoTime() - start) / 1_000_000;
            }
        } finally {
            for (Planted p : all) {
                HudElementRegistry.removeElement(p.id);
            }
        }
        c.check("enough frames were drawn to tell", frames >= 60, frames + " frames");
        c.eq("throws that reached the game", 0, escaped);
        c.eq("frames whose later layers a broken one moved", 0, moved);
        c.check("a layer that always throws is tried only now and then", broken.calls <= 20, broken.calls + " tries in " + frames + " frames");
        c.check("the same for one that throws an Error", error.calls <= 20, error.calls + " tries in " + frames + " frames");
        c.check("one that recovers is drawn every frame again", recoveredInRow >= 20, recoveredInRow + " frames in a row at the end");
        c.eq("frames the healthy layer was drawn in", frames, healthy.calls);
        for (Planted p : List.of(broken, error, recovers)) {
            int lines = errors(mark, p.id.getPath());
            c.check("the log names " + p.id.getPath() + ", and not once per try", lines >= 1 && lines <= 5, lines + " ERROR lines");
        }
        c.eq("ERROR lines about the healthy layer", 0, errors(mark, healthy.id.getPath()));
        c.note(added + " added and " + replaced + " replaced layers guarded; " + frames + " frames: broken tried " + broken.calls + ", error "
                + error.calls + ", recovering " + recovers.calls + ", healthy " + healthy.calls);
        HudElement empty = healthy.layer.element(vanilla);
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long bytes = Long.MAX_VALUE;
        long nanos = Long.MAX_VALUE;
        // with the perf probe on (any run holding a 95-perf case) its reflective timer allocates per call
        for (int round = 0; round < 3; round++) { // the first also loads what it needs
            long from = System.nanoTime();
            long before = mx.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 20_000; i++) {
                empty.extractRenderState(g, DeltaTracker.ZERO);
            }
            bytes = Math.min(bytes, mx.getCurrentThreadAllocatedBytes() - before);
            nanos = Math.min(nanos, System.nanoTime() - from);
        }
        c.check("a guarded layer that draws nothing allocates nothing per frame", bytes < 20_000 || Boolean.getBoolean("killer560.perf.probe"),
                bytes + " bytes and " + nanos / 20_000 + " ns each in 20000 draws");
        if (Mod.has("hud.HudLayers$Replacement")) {
            replacement(c, g);
        }
    }

    /** One draw of {@code layer} alone, through Fabric. */
    private static void draw(GuiGraphicsExtractor g, Identifier id, HudLayer layer, HudElement vanilla) {
        new HudElementRegistryImpl.RootLayer(id, List.of(layer)).extractRenderState(g, DeltaTracker.ZERO, vanilla);
    }

    @SuppressWarnings("unchecked")
    private static void replacement(LogicCase c, GuiGraphicsExtractor g) throws Exception {
        Identifier id = Identifier.fromNamespaceAndPath("killer560smod", "stabboot2_replacement");
        int[] drew = new int[2]; // Minecraft's own, ours
        boolean[] broken = {true, false}; // ours, Minecraft's own
        HudElement own = (gr, d) -> {
            drew[0]++;
            if (broken[1]) {
                throw new IllegalStateException("not ours");
            }
        };
        Function<HudElement, HudElement> with = vanilla -> (gr, d) -> {
            if (broken[0]) {
                throw new IllegalStateException("planted");
            }
            drew[1]++;
        };
        Constructor<?> make = Mod.cls("hud.HudLayers$Replacement").getDeclaredConstructors()[0];
        make.setAccessible(true);
        HudLayer layer = HudLayer.of(id, (Function<HudElement, HudElement>) make.newInstance(id.getPath(), with), false);
        long mark = LogTap.mark();
        int frames = 0;
        for (; frames < 40; frames++) {
            draw(g, id, layer, own);
            Thread.sleep(4);
        }
        c.eq("frames Minecraft drew its own in while our replacement throws, and ours", List.of(frames, 0), List.of(drew[0], drew[1]));
        int lines = errors(mark, id.getPath());
        c.check("the log names the replacement, and not once per try", lines >= 1 && lines <= 5, lines + " ERROR lines");
        broken[1] = true;
        String thrown = "nothing";
        try {
            draw(g, id, layer, own);
        } catch (IllegalStateException e) {
            thrown = e.getMessage();
        }
        c.eq("a throw of Minecraft's own still reaches the game", "not ours", thrown);
        broken[0] = false;
        broken[1] = false;
        await(() -> {
            draw(g, id, layer, own);
            return drew[1] > 0;
        }, 5_000);
        int vanillaBefore = drew[0];
        int oursBefore = drew[1];
        for (int i = 0; i < 20; i++) {
            draw(g, id, layer, own);
        }
        c.eq("once ours works, 20 frames are drawn by: Minecraft, ours", List.of(0, 20), List.of(drew[0] - vanillaBefore, drew[1] - oursBefore));
    }

    /** The mod's ERROR lines after {@code mark} that contain {@code part}. */
    private static int errors(long mark, String part) {
        return (int) LogTap.modErrorsSince(mark).stream().filter(l -> l.contains(part)).count();
    }
}
