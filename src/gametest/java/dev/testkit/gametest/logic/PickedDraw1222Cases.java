package dev.testkit.gametest.logic;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.TextRuns;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 1222-logic-picked-no-mainmenu: a jar picked without Main Menu still draws the mod's buttons.
 *
 * <p>The cases that boot a picked jar skip on the full jar every ordinary run uses, so a core class naming a class of an
 * optional module went through unseen: it only fails in a player's picked jar. Here the running jar cuts its own picks,
 * and each pick's classes are loaded a second time, from the pick alone, beside the game's. That copy draws its "Updated
 * to" popup and Change Features (settings buttons on a themed screen) and wraps the Item Browser's recipe text. A class
 * the pick lacks is a NoClassDefFoundError there, exactly as for the player.
 */
final class PickedDraw1222Cases {

    static final String NAME = "1222-logic-picked-no-mainmenu";
    private static final String CLASSES = "com/killer560/hub/";

    private PickedDraw1222Cases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack") || !(Boolean) Mod.staticCall("modules.Modules", "full")) {
            Scenario.skipped(NAME, "needs a full jar with the module assembler");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> draw(ctx, c));
    }

    private static void draw(ClientGameTestContext ctx, LogicCase c) throws Exception {
        Path dir = AutoUpdateCases.tempDir("pickdraw");
        try {
            PickedLoader core = pick(c, dir, "core");
            if (core != null) {
                List<String> popup = drawn(ctx, c, "the Updated popup", () -> (Screen) core.cls("autoupdate.UpdatedScreen")
                        .getConstructor(Screen.class, String.class, String.class, String.class)
                        .newInstance(null, "1a2b3c4", "test", "A line of notes"));
                c.check("the Updated popup draws its OK button", popup.contains("OK"), String.valueOf(popup));
                Object[] features = new Object[1];
                List<String> change = drawn(ctx, c, "Change Features", () -> {
                    features[0] = core.cls("autoupdate.ChangeFeaturesScreen").getMethod("open", Screen.class).invoke(null, (Object) null);
                    return (Screen) features[0];
                });
                c.check("Change Features draws its buttons", change.contains("Apply") && change.contains("Cancel"), String.valueOf(change));
                List<String> rows = features[0] == null ? List.of() : List.of(((String) Mod.call(features[0], "rowsForTest")).split(","));
                c.check("and lists Main Menu as not picked", rows.contains("mainmenu"), String.valueOf(rows));
            }
            PickedLoader items = pick(c, dir, "itembrowser");
            if (items != null) {
                String text = "Eight Enchanted Iron around one Enchanted Diamond in any crafting table";
                // A jar from before the popup kept its wrapped lines wraps them in the feature itself.
                String owner = Arrays.stream(Mod.cls("itembrowser.ItemCraftView").getDeclaredMethods()).anyMatch(m -> m.getName().equals("wrap"))
                        ? "itembrowser.ItemCraftView" : "itembrowser.ItemBrowserFeature";
                Object full = ctx.computeOnClient(mc -> Mod.staticCall(owner, "wrap", mc.font, text, 90));
                Object picked = ctx.computeOnClient(mc -> c.noThrow("the recipe popup wraps its text without Main Menu", () -> {
                    try {
                        Method wrap = items.cls(owner).getDeclaredMethod("wrap", Font.class, String.class, int.class);
                        wrap.setAccessible(true);
                        return wrap.invoke(null, mc.font, text, 90);
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                }));
                c.eq("and into the full jar's lines", full, picked);
                c.check("more than one of them", full instanceof List<?> l && l.size() > 1, String.valueOf(full));
            }
        } finally {
            AutoUpdateCases.deleteTree(dir);
        }
    }

    /** The running jar cut down to {@code id}, loaded beside the game's copy; null when the pick itself is wrong. */
    private static PickedLoader pick(LogicCase c, Path dir, String id) throws IOException {
        Path jar = dir.resolve(id + ".jar");
        Mod.staticCall("modules.pack.ModulePack", "pick", PickedJarCases.ownJar(), List.of(id), jar);
        PickedLoader loader = new PickedLoader(jar);
        boolean buttons = loader.holds(CLASSES + "gui/SettingsButtonWidget.class");
        boolean mainMenu = loader.holds(CLASSES + "mainmenu/") || loader.holds(CLASSES + "fonts/");
        return c.check("the " + id + " pick holds the settings button and no Main Menu or fonts class", buttons && !mainMenu,
                "button " + buttons + ", main menu or fonts " + mainMenu) ? loader : null;
    }

    private interface Opener {
        Screen open() throws ReflectiveOperationException;
    }

    /** The texts one frame of the screen draws; empty, with the reason recorded, when opening or drawing it threw. */
    private static List<String> drawn(ClientGameTestContext ctx, LogicCase c, String what, Opener opener) {
        return ctx.computeOnClient(mc -> {
            List<String> texts = new ArrayList<>();
            Screen before = McCompat.screen(mc);
            try {
                Screen screen = opener.open();
                McCompat.setScreen(mc, screen);
                GuiRenderState state = new GuiRenderState();
                screen.extractRenderStateWithTooltipAndSubtitles(new GuiGraphicsExtractor(mc, state, 0, 0), 0, 0, 0.5f);
                state.forEachText(t -> texts.add(TextRuns.string(t)));
                c.check(what + " opens and draws without Main Menu", true);
            } catch (Throwable t) {
                texts.clear();
                c.check(what + " opens and draws without Main Menu", false, "threw " + LogicCase.rootCause(t));
            } finally {
                McCompat.setScreen(mc, before);
            }
            return texts;
        });
    }

    /** A second copy of the mod, from a picked jar's own files; everything else comes from the game. */
    private static final class PickedLoader extends ClassLoader {

        private final Map<String, byte[]> files = new HashMap<>();

        PickedLoader(Path jar) throws IOException {
            super(Minecraft.class.getClassLoader());
            try (ZipFile z = new ZipFile(jar.toFile())) {
                for (ZipEntry e : Collections.list(z.entries())) {
                    if (e.getName().endsWith(".class") || e.getName().startsWith("killer560smod")) {
                        files.put(e.getName(), z.getInputStream(e).readAllBytes());
                    }
                }
            }
        }

        boolean holds(String prefix) {
            return files.keySet().stream().anyMatch(n -> n.startsWith(prefix));
        }

        /** The copy's {@code com.killer560.hub.<name>}. */
        Class<?> cls(String name) throws ClassNotFoundException {
            return loadClass(Mod.ROOT + name);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            // The game's classes implement the game's own accessors, so a mixin interface can only be that one.
            if (!name.startsWith(Mod.ROOT) || name.contains(".mixin.")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    byte[] b = files.get(name.replace('.', '/') + ".class");
                    if (b == null) {
                        throw new ClassNotFoundException(name);
                    }
                    c = defineClass(name, b, 0, b.length);
                }
                if (resolve) {
                    resolveClass(c);
                }
                return c;
            }
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            byte[] b = files.get(name);
            return b == null ? super.getResourceAsStream(name) : new ByteArrayInputStream(b);
        }
    }
}
