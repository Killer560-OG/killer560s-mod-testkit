package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Mod job stab-boot-1222: one broken part of the mod never takes the rest down, and the log names it.
 *
 * <pre>
 * 1222-logic-stabboot-parts      ModBoot's bytecode calls no class of the mod outside a guarded part except the few whose
 *                                throw must stop the game, every part started, and a part that throws an Error is logged,
 *                                listed as not started and skipped
 * 1222-logic-stabboot-hud        a HUD element that always throws (an exception, an Error) is named in the log and tried
 *                                only now and then; one that recovers is drawn every frame again; the others miss nothing
 * 1222-logic-stabboot-chat       a chat reader or rewriter that throws on 20 lines in a row is dropped and named; one that
 *                                throws now and then stays; the others get every line
 * </pre>
 *
 * The first three break something on purpose, so they run through {@link LogicCase#runBreaking} and put the mod back.
 */
final class StabBoot1222Cases {

    private static final String HUB = "com/killer560/hub/";
    private static final String GUARD = "util.FeatureGuard";
    private static final String HUD = "hud.HudElementRegistry";
    private static final String CHAT = "util.ChatObserver";

    private StabBoot1222Cases() {
    }

    // ---- ModBoot -----------------------------------------------------------------------------------------------

    /** What ModBoot may call directly: the guards, the clock, and what automation must never run without. */
    private static final Set<String> DIRECT = Set.of("ModBoot", "FeatureHooks", "modules/Modules", "util/FeatureGuard",
            "util/BootTimer", "util/ActionGate", "util/ViewFreeze", "util/HotbarSelect", "util/BeforeMove", "privacy/FirmamentGuard");
    /** Calls that must stay outside a part: a throw there has to reach the game (the Firmament check refuses to start). */
    private static final List<String> BARE = List.of("privacy/FirmamentGuard.check", "util/HotbarSelect.register",
            "util/BeforeMove.register", "FeatureHooks.install");

    static void parts(LogicCase c) throws Exception {
        MethodNode init = null;
        for (MethodNode m : read(mod().findPath(HUB + "ModBoot.class").orElseThrow()).methods) {
            if (m.name.equals("onInitializeClient")) {
                init = m;
            }
        }
        List<String> direct = new ArrayList<>();
        List<String> bare = new ArrayList<>(BARE);
        int guarded = 0;
        for (AbstractInsnNode n : init.instructions) {
            if (n instanceof MethodInsnNode call) {
                note(direct, call.owner, call.name);
                bare.remove(call.owner.replace(HUB, "") + "." + call.name);
                guarded += call.owner.equals(HUB + "ModBoot") && call.name.equals("part") ? 1 : 0;
            } else if (n instanceof FieldInsnNode f) {
                note(direct, f.owner, f.name);
            } else if (n instanceof TypeInsnNode t) {
                note(direct, t.desc, "<type>");
            } else if (n instanceof InvokeDynamicInsnNode d) {
                for (Object arg : d.bsmArgs) {
                    if (arg instanceof Handle h) {
                        note(direct, h.getOwner(), h.getName()); // a method reference loads its class right here
                    }
                }
            }
        }
        c.eq("ModBoot calls outside a guarded part", List.of(), direct);
        c.eq("calls whose throw must reach the game but are inside a part", List.of(), bare);
        c.check("ModBoot has its core steps in guarded parts", guarded >= 40, guarded + " parts");

        Object notStarted = c.noThrow("the parts that did not start", () -> Mod.field(GUARD, "NOT_STARTED"));
        c.eq("parts that did not start in this game", "[]", String.valueOf(notStarted));
        if (notStarted == null) {
            return;
        }
        String name = "stabboot planted part";
        long mark = LogTap.mark();
        Mod.staticCall("ModBoot", "part", name, (Runnable) () -> {
            throw new NoClassDefFoundError("planted");
        });
        c.check("a part that throws an Error is listed as not started", Mod.guardDisabled().contains(name), String.valueOf(Mod.guardDisabled()));
        c.eq("... with one ERROR line that names it", 1, errors(mark, name).size());
        Mod.staticCall("ModBoot", "part", name, (Runnable) () -> {
        });
        c.check("a clean start takes it off the list", !Mod.guardDisabled().contains(name), String.valueOf(Mod.guardDisabled()));
        c.note(guarded + " guarded parts");
    }

    private static void note(List<String> direct, String owner, String what) {
        if (owner.startsWith(HUB) && !DIRECT.contains(owner.substring(HUB.length()))) {
            direct.add(owner.substring(HUB.length()) + "." + what);
        }
    }

    // ---- HUD elements ------------------------------------------------------------------------------------------

    /** One made-up HUD element: {@code draw} is its render, {@code calls} how often it was asked to draw. */
    private static final class Fake {
        final String id;
        final Consumer<Fake> draw;
        final Object element;
        int calls;
        /** Whether the last draw ended without a throw. */
        boolean clean;

        Fake(String id, Consumer<Fake> draw) {
            this.id = id;
            this.draw = draw;
            Class<?> type = Mod.cls("hud.HudElement");
            element = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, m, args) -> switch (m.getName()) {
                case "id", "displayName", "toString" -> id;
                case "defaultX", "defaultY", "width", "height" -> 20;
                case "isEnabledInSettings" -> true;
                case "render" -> {
                    calls++;
                    clean = false;
                    this.draw.accept(this);
                    clean = true;
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                default -> InvocationHandler.invokeDefault(self, m, args);
            });
        }
    }

    static void hud(LogicCase c) throws Exception {
        Fake broken = new Fake("stabboot_broken", f -> {
            throw new IllegalStateException("planted");
        });
        Fake error = new Fake("stabboot_error", f -> {
            throw new NoClassDefFoundError("planted");
        });
        Fake recovers = new Fake("stabboot_recovers", f -> {
            if (f.calls <= 3) {
                throw new IllegalStateException("planted");
            }
        });
        Fake healthy = new Fake("stabboot_healthy", f -> {
        });
        List<Fake> all = List.of(broken, error, recovers, healthy);
        GuiGraphicsExtractor g = new GuiGraphicsExtractor(Minecraft.getInstance(), new GuiRenderState(), -1, -1);
        long mark = LogTap.mark();
        int frames = 0;
        int escaped = 0;
        int recoveredInRow = 0;
        try {
            long start = System.nanoTime();
            long ms = 0;
            // About a second of frames; longer only when a stalled PC made the recovering one rest longer.
            while (ms < 1_000 || (ms < 8_000 && (frames < 60 || recoveredInRow < 20))) {
                frames++;
                int before = recovers.calls;
                for (Fake f : all) {
                    try {
                        Mod.staticCall(HUD, "drawAt", g, f.element);
                    } catch (AssertionError e) {
                        escaped++;
                    }
                }
                recoveredInRow = recovers.calls > before && recovers.clean ? recoveredInRow + 1 : 0;
                Thread.sleep(4);
                ms = (System.nanoTime() - start) / 1_000_000;
            }
        } finally {
            for (Fake f : all) {
                Mod.staticCall(HUD, "unregister", f.id);
            }
        }
        c.check("enough frames were drawn to tell", frames >= 60, frames + " frames");
        c.eq("throws that left the HUD's draw", 0, escaped);
        // Each rest is as long as it has been failing, so the tries double apart: about 12 in a second, 15 in eight.
        c.check("an element that always throws is tried only now and then", broken.calls <= 20, broken.calls + " tries in " + frames + " frames");
        c.check("the same for one that throws an Error", error.calls <= 20, error.calls + " tries in " + frames + " frames");
        c.check("one that recovers is drawn every frame again", recoveredInRow >= 20, recoveredInRow + " frames in a row at the end");
        c.eq("frames the healthy element was drawn in", frames, healthy.calls);
        for (Fake f : List.of(broken, error, recovers)) {
            int lines = errors(mark, f.id).size();
            c.check("the log names " + f.id + ", and not once per try", lines >= 1 && lines <= 5, lines + " ERROR lines");
        }
        c.eq("ERROR lines about the healthy element", 0, errors(mark, healthy.id).size());
        c.note(frames + " frames: broken tried " + broken.calls + ", error " + error.calls + ", recovering " + recovers.calls
                + ", healthy " + healthy.calls);
    }

    // ---- chat readers ------------------------------------------------------------------------------------------

    private static final int LINES = 40;

    static void chat(LogicCase c) {
        AtomicBoolean live = new AtomicBoolean(true); // there is no unsubscribe: what stays goes quiet at the end
        int[] calls = new int[5];
        Consumer<Component> always = m -> {
            if (live.get()) {
                calls[0]++;
                throw new IllegalStateException("planted");
            }
        };
        Consumer<Component> error = m -> {
            if (live.get()) {
                calls[1]++;
                throw new NoClassDefFoundError("planted");
            }
        };
        Consumer<Component> sometimes = m -> {
            if (live.get() && ++calls[2] % 10 != 0) {
                throw new UnsupportedOperationException("planted");
            }
        };
        Consumer<Component> healthy = m -> calls[3] += live.get() ? 1 : 0;
        Class<?> rewriterType = Mod.cls(CHAT + "$Rewriter");
        Object rewriter = Proxy.newProxyInstance(rewriterType.getClassLoader(), new Class<?>[]{rewriterType}, (self, m, args) -> {
            switch (m.getName()) {
                case "hashCode":
                    return System.identityHashCode(self);
                case "equals":
                    return self == args[0];
                case "toString":
                    return "stabboot rewriter";
                default:
                    if (live.get()) {
                        calls[4]++;
                        throw new IllegalStateException("planted");
                    }
                    return null;
            }
        });
        Set<String> disabledBefore = Mod.guardDisabled();
        long failuresBefore = Mod.chatFailures();
        long mark = LogTap.mark();
        int escaped = 0;
        try {
            for (Consumer<Component> reader : List.of(always, error, sometimes, healthy)) {
                Mod.staticCall(CHAT, "subscribe", reader);
            }
            Mod.staticCall(CHAT, "addRewriter", rewriter);
            for (int i = 1; i <= LINES; i++) {
                try {
                    // The number first: a line that starts another one counts as its duplicate.
                    Mod.staticCall(CHAT, "onChatComponentAdd", Component.literal(i + " stabboot planted line\nand its second half"));
                } catch (AssertionError e) {
                    escaped++;
                }
            }
        } finally {
            live.set(false);
        }
        Set<String> dropped = new TreeSet<>(Mod.guardDisabled());
        dropped.removeAll(disabledBefore);
        for (String name : dropped) {
            Mod.staticCall(GUARD, "reset", name);
        }
        c.eq("throws that left the chat path", 0, escaped);
        c.eq("lines the healthy reader got", LINES, calls[3]);
        c.eq("lines before a reader that always throws was dropped", 20, calls[0]);
        c.eq("the same for one that throws an Error", 20, calls[1]);
        c.eq("the same for a rewriter", 20, calls[4]);
        c.eq("lines the reader that throws nine times in ten got", LINES, calls[2]);
        c.check("the dropped reader is listed as switched off", dropped.contains("Chat reader " + StabBoot1222Cases.class.getSimpleName()),
                String.valueOf(dropped));
        c.eq("throws counted", (long) (calls[0] + calls[1] + calls[4] + LINES - LINES / 10), Mod.chatFailures() - failuresBefore);
        List<String> lines = errors(mark, "");
        c.check("the log names the reader, and not once per line", lines.size() >= 4 && lines.size() <= 24
                && lines.stream().anyMatch(l -> l.contains(StabBoot1222Cases.class.getSimpleName() + " threw on")), lines.size() + " ERROR lines");
        // The game log goes into a bug report: what these lines quote has to be on one line, in words the report's filter knows.
        Pattern filter = (Pattern) Mod.field("bugreport.BugReportFeature", "QUOTED_CHAT");
        List<String> left = lines.stream().filter(l -> l.contains(" threw on ")).map(l -> filter.matcher(l).replaceFirst("$1")).toList();
        c.check("a bug report leaves the quoted chat out", !left.isEmpty()
                && left.stream().noneMatch(l -> l.contains("planted") || l.contains("second half")), left.size() + " lines, first: "
                + left.stream().findFirst().orElse("none"));
        c.note(lines.size() + " ERROR lines for " + (Mod.chatFailures() - failuresBefore) + " throws; dropped " + dropped);
    }

    // ---- shared ------------------------------------------------------------------------------------------------

    /** The mod's ERROR lines after {@code mark} that contain {@code part}. */
    private static List<String> errors(long mark, String part) {
        return LogTap.modErrorsSince(mark).stream().filter(l -> l.contains(part)).toList();
    }

    private static ModContainer mod() {
        return FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
    }

    private static ClassNode read(Path p) throws IOException {
        ClassNode n = new ClassNode();
        new ClassReader(Files.readAllBytes(p)).accept(n, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return n;
    }
}
