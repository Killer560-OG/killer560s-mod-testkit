package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 1213-ui-screenshot-editor-cover (killer560 12-13: nothing that was not in the screenshot draws on the editor): with the
 * Creation Cooldown HUD, a title, an action bar line and a toast active, the editor looks the same as with nothing active,
 * and they draw again once it is closed. 1213-ui-screenshot-delete: Copy and Delete removes the file only after the copy
 * worked, Delete needs two clicks; both move the file into a sandbox trash folder.
 */
final class ScreenshotCover1213Cases {

    private static final String CD_CFG = "creationcooldown.CreationCooldownConfig";
    private static final String SHOT_CFG = "screenshotcopy.ScreenshotCopyConfig";
    private static final String CLIP = "killer560smod.test.clipboardfile";
    private static final String TRASH = "killer560smod.test.trashdir";

    private ScreenshotCover1213Cases() {
    }

    private static Path picture(UiCase c, String name) throws Exception {
        Path dir = c.onClient(mc -> mc.gameDirectory.toPath().resolve("screenshots"));
        Files.createDirectories(dir);
        BufferedImage img = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 200; y++) {
            for (int x = 0; x < 320; x++) {
                img.setRGB(x, y, (x / 20 + y / 20) % 2 == 0 ? 0x335577 : 0x223344);
            }
        }
        Path file = dir.resolve(name);
        ImageIO.write(img, "png", file.toFile());
        return file;
    }

    private static Screen open(UiCase c, Path file) {
        c.onClient(mc -> {
            mc.player.connection.sendCommand("k560screenshot edit " + file.getFileName());
            return null;
        });
        for (int i = 0; i < 150; i++) {
            c.ticks(2);
            Screen s = c.onClient(McCompat::screen);
            if (s != null && s.getClass().getSimpleName().equals("ScreenshotEditorScreen")
                    && c.onClient(mc -> (Boolean) Mod.call(s, "isLoaded") && !(Boolean) Mod.call(s, "isBusy"))) {
                return s;
            }
        }
        throw new AssertionError("the editor did not open " + file.getFileName());
    }

    private static void close(UiCase c) {
        c.onClient(mc -> {
            if (McCompat.screen(mc) != null) {
                McCompat.screen(mc).onClose();
            }
            return null;
        });
        c.ticks(4);
    }

    private static ToastManager toasts(Minecraft mc) {
        try {
            try {
                return (ToastManager) Minecraft.class.getMethod("getToastManager").invoke(mc);
            } catch (NoSuchMethodException e) {
                Object gui = Minecraft.class.getField("gui").get(mc);
                return (ToastManager) gui.getClass().getMethod("toastManager").invoke(gui);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void noise(UiCase c) {
        c.onClient(mc -> {
            Mod.staticCall("creationcooldown.CreationCooldownFeature", "start", System.currentTimeMillis());
            var net = mc.player.connection;
            net.setTitlesAnimation(new ClientboundSetTitlesAnimationPacket(0, 4000, 0));
            net.setTitleText(new ClientboundSetTitleTextPacket(Component.literal("KM COVER TITLE")));
            net.setActionBarText(new ClientboundSetActionBarTextPacket(Component.literal("KM COVER ACTION BAR")));
            SystemToast.add(toasts(mc), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                    Component.literal("KM COVER TOAST"), Component.literal("should not be on the editor"));
            return null;
        });
        c.ticks(30);
    }

    private static void quiet(UiCase c) {
        c.onClient(mc -> {
            Mod.setField("creationcooldown.CreationCooldownFeature", "endsAtMs", 0L);
            var net = mc.player.connection;
            net.setTitlesAnimation(new ClientboundSetTitlesAnimationPacket(0, 0, 0));
            net.setTitleText(new ClientboundSetTitleTextPacket(Component.literal("")));
            net.setActionBarText(new ClientboundSetActionBarTextPacket(Component.literal("")));
            toasts(mc).clear();
            return null;
        });
        c.ticks(80);
    }

    private static Path shot(UiCase c, String name) throws Exception {
        Path taken = c.ctx().takeScreenshot(name);
        Path dir = dev.testkit.gametest.Machine.logs("shotedit-1213");
        Files.createDirectories(dir);
        Files.copy(taken, dir.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
        return taken;
    }

    /** Pixels that differ strongly (the faint world behind the editor's 90% backdrop stays under this). */
    private static int differing(Path a, Path b) throws Exception {
        BufferedImage x = ImageIO.read(a.toFile());
        BufferedImage y = ImageIO.read(b.toFile());
        int n = 0;
        for (int j = 0; j < x.getHeight(); j++) {
            for (int i = 0; i < x.getWidth(); i++) {
                int p = x.getRGB(i, j);
                int q = y.getRGB(i, j);
                if (Math.abs((p >> 16 & 255) - (q >> 16 & 255)) > 60 || Math.abs((p >> 8 & 255) - (q >> 8 & 255)) > 60
                        || Math.abs((p & 255) - (q & 255)) > 60) {
                    n++;
                }
            }
        }
        return n;
    }

    static void cover(UiCase c) throws Exception {
        Object cd = Mod.cfg(CD_CFG);
        Object shotCfg = Mod.cfg(SHOT_CFG);
        boolean cdOn = (Boolean) Mod.call(cd, "isEnabledRaw");
        boolean cdAll = (Boolean) Mod.call(cd, "isShowOnAllIslands");
        boolean editor = (Boolean) Mod.call(shotCfg, "isEditorEnabled");
        int scale = c.onClient(mc -> mc.options.guiScale().get());
        Path file = null;
        try {
            Mod.call(cd, "setEnabled", true);
            Mod.call(cd, "setShowOnAllIslands", true);
            Mod.call(shotCfg, "setEditorEnabled", true);
            file = picture(c, "k560-cover-1213.png");
            quiet(c);
            Path bare = shot(c, "world-quiet");
            noise(c);
            Path loud = shot(c, "world-noise");
            int inWorld = differing(bare, loud);
            c.check(inWorld > 500, "with no screen open the cooldown, title and toast did not draw (" + inWorld + " pixels)");

            quiet(c);
            Screen ed = open(c, file);
            c.ticks(10);
            Path edQuiet = shot(c, "editor-quiet");
            noise(c);
            c.check(c.onClient(mc -> McCompat.screen(mc) == ed), "the editor closed under the noise");
            Path edLoud = shot(c, "editor-noise");
            int onEditor = differing(edQuiet, edLoud);
            c.note("strongly differing pixels: in the world " + inWorld + ", on the editor " + onEditor);
            close(c);
            noise(c);
            Path again = shot(c, "world-again");
            quiet(c);
            int back = differing(shot(c, "world-again-quiet"), again);
            c.check(back > 500, "the HUDs did not draw again after the editor closed (" + back + " pixels)");
            c.check(onEditor < 40, "something drew over the editor: " + onEditor + " pixels changed (editor-noise.png)");

            // the other GUI scales, for a look: the toolbar must stay on screen
            for (int s : new int[]{2, 4}) {
                c.onClient(mc -> {
                    mc.options.guiScale().set(s);
                    mc.resizeGui();
                    return null;
                });
                Screen e = open(c, file);
                c.ticks(10);
                shot(c, "editor-scale" + s);
                for (Object child : e.children()) {
                    if (child instanceof AbstractWidget w) {
                        c.check(w.getX() >= 0 && w.getX() + w.getWidth() <= e.width && w.getY() >= 0 && w.getY() + w.getHeight() <= e.height,
                                "a control is off the screen at GUI scale " + s + ": " + w.getX() + "," + w.getY());
                    }
                }
                close(c);
            }
        } finally {
            quiet(c);
            c.onClient(mc -> {
                mc.options.guiScale().set(scale);
                mc.resizeGui();
                return null;
            });
            Mod.call(cd, "setEnabled", cdOn);
            Mod.call(cd, "setShowOnAllIslands", cdAll);
            Mod.call(shotCfg, "setEditorEnabled", editor);
            if (file != null) {
                Files.deleteIfExists(file);
            }
        }
    }

    private static void press(UiCase c, Screen s, String tip) {
        AbstractWidget hit = null;
        for (var e : ((java.util.Map<?, ?>) Mod.field(s, "tips")).entrySet()) {
            if (((String) e.getValue()).startsWith(tip)) {
                hit = (AbstractWidget) e.getKey();
            }
        }
        c.check(hit != null, "no control with the hover \"" + tip + "...\"");
        AbstractWidget w = hit;
        c.onClient(mc -> ModScreenDriver.press(w));
    }

    private static void waitFor(UiCase c, java.util.function.BooleanSupplier done, String what) {
        for (int i = 0; i < 300; i++) {
            if (c.onClient(mc -> done.getAsBoolean())) {
                return;
            }
            c.ticks(2);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    static void delete(UiCase c) throws Exception {
        Object shotCfg = Mod.cfg(SHOT_CFG);
        boolean editor = (Boolean) Mod.call(shotCfg, "isEditorEnabled");
        Path sandbox = Files.createTempDirectory("k560-shot-1213-");
        Path trash = sandbox.resolve("trash");
        Path clip = sandbox.resolve("clip.png");
        Path a = null;
        Path b = null;
        try {
            Mod.call(shotCfg, "setEditorEnabled", true);
            System.setProperty(TRASH, trash.toString());
            a = picture(c, "k560-copydelete-1213.png");
            Path first = a;

            // a copy that fails (no such folder) keeps the file
            System.setProperty(CLIP, sandbox.resolve("missing/clip.png").toString());
            Screen ed = open(c, a);
            press(c, ed, "Copies the edited picture to the clipboard, then");
            waitFor(c, () -> !(Boolean) Mod.call(ed, "isBusy") && ((String) Mod.call(ed, "statusText")).contains("kept"), "the failed copy");
            c.check(Files.isRegularFile(a) && c.onClient(mc -> McCompat.screen(mc) == ed), "a failed copy removed the file or closed the editor");

            System.setProperty(CLIP, clip.toString());
            press(c, ed, "Copies the edited picture to the clipboard, then");
            waitFor(c, () -> McCompat.screen(Minecraft.getInstance()) != ed, "Copy & Delete to close the editor");
            c.check(!Files.exists(first) && Files.isRegularFile(trash.resolve(first.getFileName())), "Copy & Delete did not move the file to the trash folder");
            c.check(Files.isRegularFile(clip) && Files.size(clip) > 0, "Copy & Delete deleted without writing the clipboard");

            b = picture(c, "k560-delete-1213.png");
            Path second = b;
            Screen ed2 = open(c, b);
            press(c, ed2, "Moves this screenshot");
            c.ticks(10);
            c.check(Files.isRegularFile(second), "one click on Delete already deleted the file");
            c.check(((java.util.Map<?, ?>) Mod.field(ed2, "tips")).keySet().stream()
                    .anyMatch(w -> ModScreenDriver.label((AbstractWidget) w).equals("Click again")), "Delete does not ask for a second click");
            press(c, ed2, "Moves this screenshot");
            waitFor(c, () -> McCompat.screen(Minecraft.getInstance()) != ed2, "Delete to close the editor");
            c.check(!Files.exists(second) && Files.isRegularFile(trash.resolve(second.getFileName())), "Delete did not move the file to the trash folder");
        } finally {
            System.clearProperty(CLIP);
            System.clearProperty(TRASH);
            close(c);
            Mod.call(shotCfg, "setEditorEnabled", editor);
            for (Path p : new Path[]{a, b}) {
                if (p != null) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }
}
