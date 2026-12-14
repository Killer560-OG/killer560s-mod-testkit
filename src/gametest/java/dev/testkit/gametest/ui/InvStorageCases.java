package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntPredicate;

/**
 * 451-454: the Inventory Theme on the hotbar and its new settings, and the Storage Overlay's centering and themes
 * (killer560, 2026-10-07). Every judgment is made on screenshots (GUI scale 2 unless a size says otherwise) and on the
 * mod's own frame counters, so a pass means the thing was drawn - not that a setter returned.
 *
 * <ul>
 *   <li>451-ui-hotbar-theme: vanilla vs themed hotbar (exact accent pixels, one separator line between slots), vanilla's own
 *       overlays still drawn through the theme (stack count, durability bar, offhand item, cooldown, hotbar attack
 *       indicator - each measured as a pixel change), Line Width 0/1/3 as the border's thickness in screen pixels, a custom accent
 *       and slot color, and Hotbar Scale 50/100/200% as the bar's drawn top and right edge.</li>
 *   <li>452-ui-inventory-theme-settings: every new setting saved, reloaded from disk and read back; the setters' clamps
 *       equal the sliders' MIN/MAX; the Storage Overlay's old {@code darkMode} migrates (true to Amber, false to Light);
 *       and Line Width / Slot Color change the drawn slot squares of a real chest screen.</li>
 *   <li>453-ui-storage-overlay-centre: with killer560's own saved position ({@code storage_overlay x 0, y 20}) the grid
 *       and the Inventory panel are measured against the screen center at six window sizes / GUI scales, and on the GUI 2
 *       screenshot from the drawn border pixels.</li>
 *   <li>454-ui-storage-overlay-themes: Amber / Dark / Light rendered for the overlay and the hotbar; Amber draws the old
 *       dark colors exactly, Dark and Light draw (almost) no orange pixels.</li>
 * </ul>
 */
final class InvStorageCases {

    private static final String ICFG = "inventorytheme.InventoryThemeConfig";
    private static final String HOTBAR = "inventorytheme.HotbarTheme";
    private static final String SCFG = "storageoverlay.StorageOverlayConfig";
    private static final String SFEAT = "storageoverlay.StorageOverlayFeature";
    private static final String THEME = "gui.PanelTheme";
    private static final int AMBER_ACCENT = 0xCC6600;

    private InvStorageCases() {
    }

    // ==== shared ======================================================================================================

    /**
     * Waits out a resource reload's loading overlay (the Pack Disabler cases before these reload resources; the first
     * suite run took every 451 picture through the red Mojang fade and read none of the accent). 26.1.2 has
     * {@code Minecraft.getOverlay()}; 26.2 has no such method (javap), so there only the settle applies.
     */
    static void awaitNoLoadingOverlay(UiCase c) {
        java.lang.reflect.Method m;
        try {
            m = Minecraft.class.getMethod("getOverlay");
        } catch (NoSuchMethodException e) {
            m = null;
        }
        if (m != null) {
            java.lang.reflect.Method getter = m;
            c.ctx().waitFor(mc -> {
                try {
                    return getter.invoke(mc) == null;
                } catch (ReflectiveOperationException e) {
                    return true;
                }
            }, 1200);
        }
        c.ticks(20);
    }

    private static boolean modHasThemes(UiCase c) {
        awaitNoLoadingOverlay(c);
        if (!Mod.has(THEME) || !Mod.has(HOTBAR)) {
            c.problem("this jar has no gui.PanelTheme / inventorytheme.HotbarTheme (a jar from before inv-storage)");
            return false;
        }
        return true;
    }

    /** Takes a screenshot (after {@code settle} ticks), keeps a copy in the report, returns the pixels. */
    static BufferedImage shot(UiCase c, String label, int settle) {
        c.ticks(settle);
        String name = c.name() + "-" + label;
        Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
        Path kept = dev.testkit.harness.Report.screenshot(name, taken);
        c.note("picture " + label + " -> " + (kept != null ? kept : taken));
        try {
            return javax.imageio.ImageIO.read(taken.toFile());
        } catch (java.io.IOException e) {
            throw new AssertionError("could not read screenshot " + taken, e);
        }
    }

    /** Pixels in [x0,x1) x [y0,y1) (screen pixels, clipped to the image) that satisfy {@code p} (on 0xRRGGBB). */
    static int count(BufferedImage img, int x0, int y0, int x1, int y1, IntPredicate p) {
        int n = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                if (p.test(img.getRGB(x, y) & 0xFFFFFF)) {
                    n++;
                }
            }
        }
        return n;
    }

    static IntPredicate exact(int rgb) {
        return v -> v == (rgb & 0xFFFFFF);
    }

    /** Orange: hue 15-45 degrees, saturation at least 0.5, value at least 0.35. */
    static boolean orange(int rgb) {
        float[] hsb = java.awt.Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, null);
        float hue = hsb[0] * 360f;
        return hue >= 15f && hue <= 45f && hsb[1] >= 0.5f && hsb[2] >= 0.35f;
    }

    /** Pixels whose summed RGB differs by more than {@code threshold} between two frames. */
    static int changed(BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1, int threshold) {
        int n = 0;
        for (int y = Math.max(0, y0); y < Math.min(a.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(a.getWidth(), x1); x++) {
                int p = a.getRGB(x, y);
                int q = b.getRGB(x, y);
                int d = Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) + Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF))
                        + Math.abs((p & 0xFF) - (q & 0xFF));
                if (d > threshold) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Length of the run of {@code rgb} pixels going down column {@code x} from {@code y}. */
    static int runDown(BufferedImage img, int x, int y, int rgb) {
        int n = 0;
        while (y + n < img.getHeight() && (img.getRGB(x, y + n) & 0xFFFFFF) == (rgb & 0xFFFFFF)) {
            n++;
        }
        return n;
    }

    /** Getter/setter pairs to put back at the end of a case. */
    private static final class Restore {
        private final List<Runnable> undo = new ArrayList<>();

        void save(Object target, String property) {
            String getter = "get" + property;
            Object old;
            try {
                old = Mod.call(target, "is" + property);
            } catch (AssertionError e) {
                old = Mod.call(target, getter);
            }
            Object value = old;
            undo.add(() -> Mod.call(target, "set" + property, value));
        }

        void run(UiCase c) {
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).run();
                    } catch (Throwable t) {
                        System.out.println("[inv-storage] restore failed: " + t);
                    }
                }
                return null;
            });
        }
    }

    private static Restore saveTheme(Object cfg) {
        Restore r = new Restore();
        for (String p : new String[]{"Enabled", "HypixelOnly", "ThemeHotbar", "HotbarScale", "LineWidth", "Theme",
                "UseCustomAccent", "CustomAccentColor", "UseCustomSlotColor", "CustomSlotColor", "BackgroundOpacity"}) {
            r.save(cfg, p);
        }
        if (hasChoice()) {
            r.save(cfg, "Choice"); // getChoice / setChoice (ScreenThemes, saved by the setter)
        }
        return r;
    }

    /**
     * The theme on, every container, hotbar themed, Amber, line 1, scale 1, no custom colors, opacity 0.85.
     * <p>
     * The look is Custom on a jar since mod 4a7ffc31 (it was the Mod Theme preset before): Custom on the Amber base is
     * the old Mod Theme look - near-black panel, #CC6600 accent (PanelTheme.AMBER.invAccent) - and the only choice the
     * Theme base, Accent Color and Slot Color still apply to ({@code InventoryThemeConfig.computePalette}: "The Slot and
     * Accent overrides apply to Custom only"). The Mod Theme preset itself became the menu's AMBER theme (accent #FF8A1F),
     * whose colors ignore every one of those settings, so the #CC6600 and custom-color checks below need Custom.
     */
    private static void themeDefaults(UiCase c, Object cfg) {
        c.onClient(mc -> {
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setHypixelOnly", false);
            Mod.call(cfg, "setThemeHotbar", true);
            Mod.call(cfg, "setHotbarScale", 1.0f);
            Mod.call(cfg, "setLineWidth", 1);
            Mod.call(cfg, "setTheme", Mod.enumValue(THEME, "AMBER"));
            Mod.call(cfg, "setUseCustomAccent", false);
            Mod.call(cfg, "setUseCustomSlotColor", false);
            Mod.call(cfg, "setBackgroundOpacity", 0.85f);
            if (hasChoice()) {
                look(cfg, "CUSTOM");
            } else if (Mod.has(ICFG + "$Preset")) {
                look(cfg, "MOD_THEME");
            }
            return null;
        });
    }

    /** True for a jar with the vanilla-shaped reskin (mod inv-theme-reskin): presets, bevels, no grid lines. */
    static boolean reskin(UiCase c) {
        return c.onClient(mc -> Mod.has(ICFG + "$Preset"));
    }

    /** True for a jar where the look is ONE Theme choice ({@code setChoice}) instead of {@code setPreset}: mod 4a7ffc31
     *  (killer560, 2026-10-18, "first row Theme (Default follows the mod menu, then the menu's themes, Vanilla, Custom)").
     *  The {@code Preset} enum is still there, but only for {@code load()} to carry an old file's preset over. */
    static boolean hasChoice() {
        for (java.lang.reflect.Method m : R.cls(ICFG).getMethods()) {
            if (m.getName().equals("setChoice")) {
                return true;
            }
        }
        return false;
    }

    /** RGB of a slot's top line in palette {@code p}: the dark bevel ({@code slotDark}) when it bevels slots (vanilla),
     *  otherwise the one-color outline ({@code slotLight}) every other look draws on all four sides (mod 6c9442d6,
     *  2026-10-13: "make a full outline for the left side of my inventory slots and the top side";
     *  InventoryThemeFeature.slotSquare). */
    static int topLine(Object p) {
        boolean bevel;
        try {
            bevel = (Boolean) Mod.call(p, "bevelSlots");
        } catch (Throwable t) {
            bevel = true; // a jar from before 6c9442d6: every preset bevelled
        }
        return ((Number) Mod.call(p, bevel ? "slotDark" : "slotLight")).intValue() & 0xFFFFFF;
    }

    /** The Theme choice an old preset name became, exactly as the mod's own {@code InventoryThemeConfig.load()} carries a
     *  saved preset over: Default (vanilla colors then) to VANILLA, Dark to the menu's DARK, Mod Theme to the menu's
     *  AMBER, Custom to INVENTORY_CUSTOM. */
    static String choiceFor(String preset) {
        return switch (preset) {
            case "DEFAULT" -> "VANILLA";
            case "MOD_THEME" -> "AMBER";
            case "CUSTOM" -> "INVENTORY_CUSTOM";
            default -> preset;
        };
    }

    /** Sets the Inventory Theme's look by its old preset name: {@code setChoice(choiceFor(preset))} on a jar since mod
     *  4a7ffc31, {@code setPreset} before it. Call on the client thread. */
    static void look(Object cfg, String preset) {
        if (hasChoice()) {
            Mod.call(cfg, "setChoice", choiceFor(preset));
        } else {
            Mod.call(cfg, "setPreset", Mod.enumValue(ICFG + "$Preset", preset));
        }
    }

    /** The current look as an old preset name's choice ({@code getChoice}), or the preset on an older jar. */
    static String lookNow(Object cfg) {
        return String.valueOf(Mod.call(cfg, hasChoice() ? "getChoice" : "getPreset"));
    }

    /** Puts the Theme choice back (it lives in ScreenThemes' file since mod 4a7ffc31, not in the Inventory Theme's own
     *  file, so restoring that file does not restore it). Returns the undo; a no-op on an older jar. */
    static Runnable keepChoice(UiCase c) {
        if (!c.onClient(mc -> hasChoice())) {
            return () -> {
            };
        }
        String old = c.onClient(mc -> String.valueOf(Mod.call(Mod.cfg(ICFG), "getChoice")));
        return () -> c.onClient(mc -> {
            Mod.call(Mod.cfg(ICFG), "setChoice", old);
            return null;
        });
    }

    private static void set(UiCase c, Object cfg, String setter, Object value) {
        c.onClient(mc -> Mod.call(cfg, setter, value));
    }

    /** Saves hotbar slots 0-8, the offhand and the selected slot; returns the undo. */
    private static Runnable saveInventory(UiCase c) {
        ItemStack[] old = c.onClient(mc -> {
            ItemStack[] o = new ItemStack[11];
            for (int i = 0; i < 9; i++) {
                o[i] = mc.player.getInventory().getItem(i).copy();
            }
            o[9] = mc.player.getInventory().getItem(40).copy();
            o[10] = new ItemStack(Items.STICK, mc.player.getInventory().getSelectedSlot() + 1);
            return o;
        });
        return () -> c.onClient(mc -> {
            for (int i = 0; i < 9; i++) {
                mc.player.getInventory().setItem(i, old[i]);
            }
            mc.player.getInventory().setItem(40, old[9]);
            mc.player.getInventory().setSelectedSlot(old[10].getCount() - 1);
            return null;
        });
    }

    private static void clearHotbar(UiCase c) {
        c.onClient(mc -> {
            for (int i = 0; i < 9; i++) {
                mc.player.getInventory().setItem(i, ItemStack.EMPTY);
            }
            mc.player.getInventory().setItem(40, ItemStack.EMPTY);
            mc.player.getInventory().setSelectedSlot(0);
            McCompat.clearChatAndToasts(mc);
            McCompat.setScreen(mc, null);
            return null;
        });
    }

    /** Hotbar geometry in screen pixels for a GUI-scaled size {@code gw x gh} at scale {@code s}. */
    private record Bar(int s, int gw, int gh) {
        int cx() {
            return gw / 2;
        }

        int px(double gui) {
            return (int) Math.round(gui * s);
        }

        /** The 182x22 bar at hotbar scale 1. */
        int[] rect() {
            return new int[]{px(cx() - 91), px(gh - 22), px(cx() + 91), px(gh)};
        }

        /** Item i's 16x16 rect (i = 9: the left offhand). */
        int[] item(int i) {
            double x = i == 9 ? cx() - 91 - 26 : cx() - 90 + i * 20 + 2;
            double y = gh - 19;
            return new int[]{px(x), px(y), px(x + 16), px(y + 16)};
        }
    }

    private static Bar bar(UiCase c) {
        return c.onClient(mc -> new Bar(mc.getWindow().getGuiScale(), mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight()));
    }

    // ==== 451 =========================================================================================================

    static void hotbar(UiCase c) {
        if (!modHasThemes(c)) {
            return;
        }
        Object cfg = Mod.cfg(ICFG);
        Restore restore = saveTheme(cfg);
        Runnable inv = saveInventory(c);
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        AttackIndicatorStatus oldAttack = c.onClient(mc -> mc.options.attackIndicator().get());
        try {
            HudEditorCases.setWindow(c, 1280, 720, 2);
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                McCompat.clearChatAndToasts(mc);
                mc.options.attackIndicator().set(AttackIndicatorStatus.HOTBAR);
                var in = mc.player.getInventory();
                for (int i = 0; i < 9; i++) {
                    in.setItem(i, ItemStack.EMPTY);
                }
                in.setItem(0, new ItemStack(Items.DIAMOND, 5));
                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                sword.setDamageValue(sword.getMaxDamage() / 2);
                in.setItem(1, sword);
                in.setItem(2, new ItemStack(Items.ENDER_PEARL, 16));
                in.setItem(3, new ItemStack(Items.NETHERITE_AXE));
                in.setItem(40, new ItemStack(Items.APPLE, 3));
                in.setSelectedSlot(3);
                return null;
            });
            Bar b = bar(c);
            c.note("window " + window[0] + "x" + window[1] + " -> 1280x720, GUI " + b.s() + ", " + b.gw() + "x" + b.gh()
                    + " GUI units");
            c.check(b.s() == 2, "GUI scale is " + b.s() + ", not 2");
            int[] r = b.rect();
            // The offhand square sits left of the bar; the attack indicator right of it.
            int rx0 = b.px(b.cx() - 91 - 30);
            int rx1 = b.px(b.cx() + 91 + 30);

            // -- vanilla --
            set(c, cfg, "setEnabled", false);
            long van0 = ((Number) Mod.field(HOTBAR, "vanillaFrames")).longValue();
            BufferedImage van = shot(c, "vanilla-gui2", 6);
            long van1 = ((Number) Mod.field(HOTBAR, "vanillaFrames")).longValue();
            c.check(van1 > van0, "the hotbar layer was never called with the theme off (vanillaFrames " + van0 + " -> "
                    + van1 + ") - the layer wrap is not installed");

            // -- Amber --
            themeDefaults(c, cfg);
            long th0 = ((Number) Mod.field(HOTBAR, "themedFrames")).longValue();
            BufferedImage amb = shot(c, "amber-gui2", 6);
            long th1 = ((Number) Mod.field(HOTBAR, "themedFrames")).longValue();
            c.check(th1 > th0, "the themed hotbar never ran (themedFrames " + th0 + " -> " + th1 + ")");
            int accVan = count(van, rx0, r[1] - 4, rx1, r[3], exact(AMBER_ACCENT));
            int accAmb = count(amb, rx0, r[1] - 4, rx1, r[3], exact(AMBER_ACCENT));
            c.note("Amber accent #CC6600 pixels in the hotbar area: vanilla " + accVan + ", themed " + accAmb);
            if (accAmb < 600 || accVan > 10) {
                c.problem("the themed hotbar does not draw the theme's accent: " + accAmb + " px themed, " + accVan
                        + " vanilla");
            }
            // Between slot 0 and 1 (GUI x cx-70, vanilla's cell boundary), mid height: vanilla's gray sprite, or - since
            // the polish branch (2026-10-07: touching slots share ONE line) - the theme's separator line in the accent,
            // with the dark slot cell one unit to its right.
            int gx = b.px(b.cx() - 70);
            int gy = b.px(b.gh() - 11);
            int gapVan = van.getRGB(gx, gy) & 0xFFFFFF;
            int gapAmb = amb.getRGB(gx, gy) & 0xFFFFFF;
            int cellAmb = amb.getRGB(gx + b.px(1), gy) & 0xFFFFFF;
            boolean reskin = reskin(c);
            if (reskin) {
                // The vanilla-shaped reskin has no separator line: slot 0's sunken square ends in its light (orange in Mod
                // Theme) edge at x0 + 19 = cx - 72, then two units of panel, then slot 1's dark edge.
                gapAmb = amb.getRGB(b.px(b.cx() - 72), gy) & 0xFFFFFF;
                // Since mod 6c9442d6 slot 1's square is outlined on all four sides, so one unit right of the gap is its
                // accent edge, not a dark cell: the panel BETWEEN the two edges (cx - 70) is what must be dark.
                cellAmb = amb.getRGB(gx, gy) & 0xFFFFFF;
            }
            c.note(String.format(Locale.ROOT, "between slots 0 and 1: vanilla #%06X, themed #%06X (cell beside it #%06X)",
                    gapVan, gapAmb, cellAmb));
            if (((cellAmb >> 16) & 0xFF) > 50 || ((cellAmb >> 8) & 0xFF) > 50 || (cellAmb & 0xFF) > 50) {
                c.problem(String.format(Locale.ROOT, "the themed hotbar is not dark beside the separator (#%06X) - the "
                        + "vanilla hotbar sprite is still drawn", cellAmb));
            }
            if (gapAmb != AMBER_ACCENT) {
                c.problem(String.format(Locale.ROOT, reskin ? "slot 0's light bevel is not the accent (#%06X)"
                        : "no separator line between slots 0 and 1 (#%06X)", gapAmb));
            }
            if (gapVan == gapAmb) {
                c.problem("the pixel between slots is identical with the theme on and off");
            }

            // -- vanilla's overlays through the theme --
            int[] s0 = b.item(0);
            IntPredicate white = v -> ((v >> 16) & 0xFF) >= 235 && ((v >> 8) & 0xFF) >= 235 && (v & 0xFF) >= 235;
            int countVan = count(van, s0[0] + b.px(6), s0[1] + b.px(8), s0[2] + b.px(2), s0[3] + b.px(1), white);
            int countAmb = count(amb, s0[0] + b.px(6), s0[1] + b.px(8), s0[2] + b.px(2), s0[3] + b.px(1), white);
            c.note("stack count '5' white pixels: vanilla " + countVan + ", themed " + countAmb);
            if (countAmb < 6 || countVan < 6) {
                c.problem("the stack count is not drawn (white px vanilla " + countVan + ", themed " + countAmb + ")");
            }
            int[] s1 = b.item(1);
            IntPredicate barColour = v -> (v & 0xFF) < 70 && Math.max((v >> 16) & 0xFF, (v >> 8) & 0xFF) >= 150;
            int durVan = count(van, s1[0], s1[1] + b.px(13), s1[2], s1[1] + b.px(15), barColour);
            int durAmb = count(amb, s1[0], s1[1] + b.px(13), s1[2], s1[1] + b.px(15), barColour);
            c.note("durability bar pixels under the half-used sword: vanilla " + durVan + ", themed " + durAmb);
            if (durAmb < 6 || durVan < 6) {
                c.problem("the durability bar is not drawn (vanilla " + durVan + ", themed " + durAmb + ")");
            }
            int[] off = b.item(9);
            IntPredicate red = v -> ((v >> 16) & 0xFF) >= 150 && ((v >> 8) & 0xFF) <= 90 && (v & 0xFF) <= 90;
            int appleVan = count(van, off[0], off[1], off[2], off[3], red);
            int appleAmb = count(amb, off[0], off[1], off[2], off[3], red);
            int offAcc = count(amb, b.px(b.cx() - 91 - 30), r[1], b.px(b.cx() - 91 - 2), r[3], exact(AMBER_ACCENT));
            c.note("offhand apple red pixels: vanilla " + appleVan + ", themed " + appleAmb + "; themed offhand square "
                    + offAcc + " accent px");
            if (appleAmb < 10 || appleVan < 10) {
                c.problem("the offhand item is not drawn (vanilla " + appleVan + ", themed " + appleAmb + ")");
            }
            if (offAcc < 60) {
                c.problem("the offhand slot is not themed (" + offAcc + " accent px)");
            }

            // Cooldown and the hotbar attack indicator: a frame right after each starts against one after both ended.
            c.onClient(mc -> {
                mc.player.getCooldowns().addCooldown(mc.player.getInventory().getItem(2), 80);
                mc.player.resetAttackStrengthTicker();
                return null;
            });
            BufferedImage busy = shot(c, "amber-cooldown-attack", 2);
            c.ticks(90);
            BufferedImage idle = shot(c, "amber-idle", 2);
            int[] s2 = b.item(2);
            int cool = changed(busy, idle, s2[0], s2[1], s2[2], s2[3], 60);
            int ax = b.px(b.cx() + 91 + 6);
            int ay = b.px(b.gh() - 20);
            int attack = changed(busy, idle, ax, ay, ax + b.px(18), ay + b.px(18), 60);
            c.note("cooldown: " + cool + " px of the pearl's slot changed while it ran; attack indicator: " + attack
                    + " px changed right of the bar while recharging");
            if (cool < 40) {
                c.problem("the item cooldown overlay is not drawn through the theme (" + cool + " px changed)");
            }
            if (attack < 20) {
                c.problem("the hotbar attack indicator is not drawn through the theme (" + attack + " px changed)");
            }

            if (reskin) {
                // -- Preset: the panel between slots 0 and 1 in each preset's panel shade --
                StringBuilder seen = new StringBuilder();
                // Default draws vanilla's own hotbar (inv-theme-hotbar): x0 + 21 is its light #7E7E7E frame column.
                // Since mod 4a7ffc31 (2026-10-18) Dark and Mod Theme are the menu's DARK and AMBER themes
                // (InventoryPalette.fromMenu; their old fixed #2E2E30 / #161616 palettes were deleted in 967bf9f6), so
                // their panel is the menu theme's derived panel shade, read from the mod's palette ("" below); Custom on
                // the Amber base is PanelTheme.AMBER.invPanelBg #0D0D0D.
                String[][] presets = hasChoice()
                        ? new String[][]{{"DEFAULT", "7E7E7E"}, {"DARK", ""}, {"MOD_THEME", ""}, {"CUSTOM", "0D0D0D"}}
                        : new String[][]{{"DEFAULT", "7E7E7E"}, {"DARK", "2E2E30"}, {"MOD_THEME", "161616"}};
                set(c, cfg, "setBackgroundOpacity", 1.0f);
                java.util.Set<Integer> panels = new java.util.HashSet<>();
                for (String[] pr : presets) {
                    c.onClient(mc -> {
                        look(cfg, pr[0]);
                        return null;
                    });
                    int want = pr[1].isEmpty()
                            ? c.onClient(mc -> ((Number) Mod.call(Mod.call(cfg, "getPalette"), "panel")).intValue()) & 0xFFFFFF
                            : Integer.parseInt(pr[1], 16);
                    BufferedImage pi = shot(c, "preset-" + pr[0].toLowerCase(Locale.ROOT), 4);
                    int px = pi.getRGB(gx, gy) & 0xFFFFFF;
                    panels.add(px);
                    seen.append(pr[0]).append(String.format(Locale.ROOT, " #%06X (want #%06X) ", px, want));
                    if (px != want) {
                        c.problem(String.format(Locale.ROOT, "preset %s draws the hotbar panel #%06X, want #%06X", pr[0], px, want));
                    }
                }
                c.note("hotbar panel between slots 0 and 1 per preset: " + seen.toString().trim());
                // Not vacuous: every look draws its own panel shade.
                if (panels.size() != presets.length) {
                    c.problem("two looks draw the same hotbar panel: " + seen.toString().trim());
                }
                set(c, cfg, "setBackgroundOpacity", 0.85f);
                c.onClient(mc -> {
                    look(cfg, "CUSTOM");
                    return null;
                });
            } else {
                // -- Line Width: the panel's top border down the middle of slot 0's cell (not a separator). Since the polish
                // branch Line Width is in screen PIXELS: 1/3/0 draws 1/3/0 pixels at any GUI scale. --
                int top = r[1];
                int lx = b.px(b.cx() - 80);
                int run1 = runDown(amb, lx, top, AMBER_ACCENT);
                set(c, cfg, "setLineWidth", 3);
                BufferedImage l3 = shot(c, "amber-line3", 4);
                int run3 = runDown(l3, lx, top, AMBER_ACCENT);
                set(c, cfg, "setLineWidth", 0);
                BufferedImage l0 = shot(c, "amber-line0", 4);
                int run0 = runDown(l0, lx, top, AMBER_ACCENT);
                c.note("top border thickness at line width 1/3/0: " + run1 + "/" + run3 + "/" + run0 + " px (want 1/3/0)");
                if (run1 != 1 || run3 != 3 || run0 != 0) {
                    c.problem("Line Width does not set the border thickness: " + run1 + "/" + run3 + "/" + run0 + " px");
                }
                set(c, cfg, "setLineWidth", 1);
            }

            // -- custom colors --
            c.onClient(mc -> {
                Mod.call(cfg, "setUseCustomAccent", true);
                Mod.call(cfg, "setCustomAccentColor", 0xFF00FF00);
                Mod.call(cfg, "setUseCustomSlotColor", true);
                Mod.call(cfg, "setCustomSlotColor", 0xFF0000FF);
                return null;
            });
            BufferedImage col = shot(c, "custom-colours", 4);
            int green = count(col, rx0, r[1] - 4, rx1, r[3], exact(0x00FF00));
            int blue = count(col, rx0, r[1] - 4, rx1, r[3], exact(0x0000FF));
            int amber = count(col, rx0, r[1] - 4, rx1, r[3], exact(AMBER_ACCENT));
            c.note("custom accent green " + green + " px, custom slot blue " + blue + " px, Amber left " + amber + " px");
            if (green < 600 || blue < 2000 || amber > 0) {
                c.problem("custom colors not drawn: green " + green + ", blue " + blue + ", amber " + amber);
            }
            c.onClient(mc -> {
                Mod.call(cfg, "setUseCustomAccent", false);
                Mod.call(cfg, "setUseCustomSlotColor", false);
                if (hasChoice()) {
                    look(cfg, "CUSTOM"); // the #CC6600 look the Hotbar Scale checks below measure (see themeDefaults)
                } else if (Mod.has(ICFG + "$Preset")) {
                    look(cfg, "MOD_THEME");
                }
                return null;
            });

            // -- Hotbar Scale: the drawn top edge and right edge of the bar --
            for (float scale : new float[]{0.5f, 1.0f, 2.0f}) {
                set(c, cfg, "setHotbarScale", scale);
                BufferedImage img = shot(c, "scale" + Math.round(scale * 100), 4);
                int topY = -1;
                int rightX = -1;
                for (int y = 0; y < img.getHeight() && topY < 0; y++) {
                    for (int x = b.px(b.cx()); x < img.getWidth(); x++) {
                        if ((img.getRGB(x, y) & 0xFFFFFF) == AMBER_ACCENT) {
                            topY = y;
                            break;
                        }
                    }
                }
                // Reskin: the rightmost accent is slot 8's light right edge, which stops 3 units above the bottom.
                int ry0 = reskin ? b.px(b.gh() - 10 * scale) : b.px(b.gh() - 2);
                int ry1 = reskin ? ry0 + 1 : img.getHeight();
                for (int x = img.getWidth() - 1; x >= 0 && rightX < 0; x--) {
                    for (int y = ry0; y < ry1; y++) {
                        if ((img.getRGB(x, y) & 0xFFFFFF) == AMBER_ACCENT) {
                            rightX = x;
                            break;
                        }
                    }
                }
                // Reskin: the topmost accent right of center is a slot's light right edge (from 19 units up) and the
                // rightmost is slot 8's (its last pixel 89 units right of center).
                // Since mod 6c9442d6 the reskin outlines each slot on all four sides, so its topmost accent is the slot's
                // top edge, 20 units up (it was the light right edge, from 19 up).
                int wantTop = reskin ? b.px(b.gh() - 20 * scale) : b.px(b.gh() - 22 * scale);
                int wantRight = reskin ? b.px(b.cx() + 89 * scale) - 1 : b.px(b.cx() + 91 * scale) - 1;
                // Since mod inv-theme-fix2 the bar's end lines sit on the cell boundary x0 + 181 (centered end slots), so its
                // last pixel is lineWidth/2 past that boundary: accept that edge too.
                int lw = ((Number) c.onClient(mc -> Mod.call(cfg, "getLineWidth"))).intValue();
                int wantRight2 = b.px(b.cx() + 90 * scale) + lw / 2 - 1;
                c.note(String.format(Locale.ROOT, "scale %.0f%%: bar top %d (want %d), right edge %d (want %d or %d)",
                        scale * 100, topY, wantTop, rightX, wantRight, wantRight2));
                if (Math.abs(topY - wantTop) > 2 || (Math.abs(rightX - wantRight) > 2 && Math.abs(rightX - wantRight2) > 2)) {
                    c.problem(String.format(Locale.ROOT, "Hotbar Scale %.0f%% draws the bar top %d / right %d, want %d / %d",
                            scale * 100, topY, rightX, wantTop, wantRight));
                }
            }
        } finally {
            restore.run(c);
            inv.run();
            c.onClient(mc -> {
                mc.options.attackIndicator().set(oldAttack);
                return null;
            });
            HudEditorCases.restoreWindow(c, window, oldGui);
        }
    }

    // ==== 452 =========================================================================================================

    static void settings(UiCase c) throws Exception {
        if (!modHasThemes(c)) {
            return;
        }
        Object cfg0 = Mod.cfg(ICFG);
        Restore restore = saveTheme(cfg0);
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        Path storageFile = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config",
                "killer560smod-storageoverlay.json"));
        byte[] storageWas = Files.exists(storageFile) ? Files.readAllBytes(storageFile) : null;
        // This case replaces the config instance (load) and ends on a test file, so the Restore (which holds cfg0) is
        // not enough: the file itself goes back at the end.
        Path themeFile = InvBatchCases.configPath(c, ICFG);
        byte[] themeWas = InvBatchCases.read(themeFile);
        try {
            // -- round trip through the file --
            c.onClient(mc -> {
                Mod.call(cfg0, "setTheme", Mod.enumValue(THEME, "LIGHT"));
                Mod.call(cfg0, "setThemeHotbar", false);
                Mod.call(cfg0, "setHotbarScale", 1.37f);
                Mod.call(cfg0, "setLineWidth", 3);
                Mod.call(cfg0, "setUseCustomSlotColor", true);
                Mod.call(cfg0, "setCustomSlotColor", 0xFF123456);
                if (Mod.has(ICFG + "$Preset")) {
                    look(cfg0, "DARK");
                }
                Mod.call(cfg0, "save");
                Mod.staticCall(ICFG, "load");
                if (hasChoice()) {
                    // The choice is ScreenThemes' since mod 4a7ffc31: re-read its file too, or the check reads memory.
                    Mod.staticCall("gui.ScreenThemes", "load");
                }
                return null;
            });
            Object cfg = c.onClient(mc -> Mod.cfg(ICFG));
            String back = c.onClient(mc -> Mod.call(cfg, "getTheme") + " hotbar=" + Mod.call(cfg, "isThemeHotbar")
                    + " scale=" + Mod.call(cfg, "getHotbarScale") + " line=" + Mod.call(cfg, "getLineWidth")
                    + " slotCustom=" + Mod.call(cfg, "isUseCustomSlotColor") + " slot="
                    + Integer.toHexString((Integer) Mod.call(cfg, "getCustomSlotColor")));
            c.note("after save + load from disk: " + back);
            if (reskin(c)) {
                String preset = c.onClient(mc -> lookNow(cfg));
                c.note("preset (Theme choice since mod 4a7ffc31) after save + load: " + preset);
                c.check(preset.equals("DARK"), "Preset did not survive a reload: " + preset);
            }
            c.check(back.equals("LIGHT hotbar=false scale=1.37 line=3 slotCustom=true slot=ff123456"),
                    "settings did not survive a reload: " + back);
            c.check(cfg != cfg0, "load() did not replace the instance - the reload proved nothing");

            // -- clamps equal the sliders' bounds --
            int minLine = ((Number) Mod.field(ICFG, "MIN_LINE_WIDTH")).intValue();
            int maxLine = ((Number) Mod.field(ICFG, "MAX_LINE_WIDTH")).intValue();
            float minScale = ((Number) Mod.field(ICFG, "MIN_HOTBAR_SCALE")).floatValue();
            float maxScale = ((Number) Mod.field(ICFG, "MAX_HOTBAR_SCALE")).floatValue();
            String clamps = c.onClient(mc -> {
                Mod.call(cfg, "setLineWidth", maxLine + 5);
                Object hi = Mod.call(cfg, "getLineWidth");
                Mod.call(cfg, "setLineWidth", minLine - 5);
                Object lo = Mod.call(cfg, "getLineWidth");
                Mod.call(cfg, "setHotbarScale", maxScale + 3f);
                Object shi = Mod.call(cfg, "getHotbarScale");
                Mod.call(cfg, "setHotbarScale", minScale - 3f);
                Object slo = Mod.call(cfg, "getHotbarScale");
                Mod.call(cfg, "setHotbarScale", Float.NaN);
                Object nan = Mod.call(cfg, "getHotbarScale");
                return hi + "," + lo + "," + shi + "," + slo + "," + nan;
            });
            String want = maxLine + "," + minLine + "," + maxScale + "," + minScale + ",1.0";
            c.note("clamps (line hi, lo, scale hi, lo, NaN): " + clamps + " - slider bounds " + minLine + ".." + maxLine
                    + ", " + minScale + ".." + maxScale);
            c.check(clamps.equals(want), "setter clamps " + clamps + " differ from the slider bounds " + want);
            c.check(minLine == 0 && maxLine >= 3, "line width range " + minLine + ".." + maxLine);

            // -- Storage Overlay: old darkMode migrates, theme round-trips --
            String[][] files = {
                    {"{\"enabled\":true,\"darkMode\":true,\"scale\":1.0,\"columns\":3}", "AMBER"},
                    {"{\"enabled\":true,\"darkMode\":false,\"scale\":1.0,\"columns\":3}", "LIGHT"},
                    {"{\"enabled\":true,\"scale\":1.0,\"columns\":3}", "AMBER"},
                    {"{\"enabled\":true,\"darkMode\":true,\"theme\":\"DARK\"}", "DARK"},
                    {"{\"enabled\":true,\"darkMode\":false,\"theme\":\"nonsense\"}", "LIGHT"},
                    // An older jar flipped darkMode after this one wrote AMBER: its choice wins.
                    {"{\"enabled\":true,\"darkMode\":false,\"theme\":\"AMBER\"}", "LIGHT"}};
            Files.createDirectories(storageFile.getParent()); // mod layout-fixes-1026: ModPaths.config no longer makes the folder
            for (String[] f : files) {
                Files.writeString(storageFile, f[0], StandardCharsets.UTF_8);
                String got = c.onClient(mc -> {
                    Mod.staticCall(SCFG, "load");
                    return String.valueOf(Mod.call(Mod.cfg(SCFG), "getTheme"));
                });
                c.note("storage overlay " + f[0] + " -> " + got);
                if (!got.equals(f[1])) {
                    c.problem("storage overlay file " + f[0] + " loads as " + got + ", expected " + f[1]);
                }
            }
            c.onClient(mc -> {
                Object s = Mod.cfg(SCFG);
                Mod.call(s, "setTheme", Mod.enumValue(THEME, "DARK"));
                Mod.call(s, "save");
                return null;
            });
            String saved = Files.readString(storageFile, StandardCharsets.UTF_8);
            c.note("storage overlay saved as: " + saved.replaceAll("\\s+", " "));
            c.check(saved.contains("\"theme\": \"DARK\"") && saved.contains("\"darkMode\": true"),
                    "the storage overlay file does not hold theme DARK (and darkMode true for older jars): " + saved);

            // -- Line Width and Slot Color on a real chest screen --
            HudEditorCases.setWindow(c, 1280, 720, 2);
            themeDefaults(c, cfg);
            Bar b = bar(c);
            int left = (b.gw() - 176) / 2;
            int topPos = (b.gh() - 222) / 2;
            int colX = b.px(left + 7 + 9);
            int rowY = b.px(topPos + 17);
            int[] runs = new int[3];
            int[] bevels = new int[3];
            int[] slotPx = new int[3];
            int[] widths = {1, 3, 0};
            for (int i = 0; i < widths.length; i++) {
                int w = widths[i];
                c.onClient(mc -> {
                    Mod.call(cfg, "setLineWidth", w);
                    Mod.call(cfg, "setUseCustomSlotColor", true);
                    Mod.call(cfg, "setCustomSlotColor", 0xFF0000FF);
                    return null;
                });
                Screen s = c.onClient(mc -> {
                    ContainerScreen screen = new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(),
                            new SimpleContainer(54)), mc.player.getInventory(), Component.literal("Theme Test"));
                    McCompat.setScreen(mc, screen);
                    return screen;
                });
                BufferedImage img = shot(c, "chest-line" + w, 8);
                // Since mod inv-theme-fix a line sits lineShift(w) px above the unit edge (897); older jars: no method, 0.
                int d = c.onClient(mc -> {
                    for (java.lang.reflect.Method m : R.cls("inventorytheme.InventoryThemeFeature").getDeclaredMethods()) {
                        if (m.getName().equals("lineShift")) {
                            return ((Number) Mod.staticCall("inventorytheme.InventoryThemeFeature", "lineShift", w)).intValue();
                        }
                    }
                    return 0;
                });
                runs[i] = runDown(img, colX, rowY - d, AMBER_ACCENT);
                int darkPx = c.onClient(mc -> Mod.has(ICFG + "$Preset") ? topLine(Mod.call(Mod.cfg(ICFG), "getPalette")) : -1);
                bevels[i] = darkPx < 0 ? 0 : runDown(img, colX, rowY, darkPx);
                slotPx[i] = img.getRGB(colX, b.px(topPos + 17 + 9)) & 0xFFFFFF;
                c.onClient(mc -> {
                    McCompat.setScreen(mc, null);
                    return null;
                });
            }
            c.note(String.format(Locale.ROOT, "chest slot 0 top line at width 1/3/0: %d/%d/%d px; slot center #%06X",
                    runs[0], runs[1], runs[2], slotPx[0]));
            // Screen pixels since the polish branch (Line Width 1 was one GUI unit, 2 px at GUI 2, before it). The
            // vanilla-shaped reskin has no lines: slot 0's top edge is its one-unit dark bevel at every Line Width.
            if (reskin(c)) {
                int dark = c.onClient(mc -> topLine(Mod.call(Mod.cfg(ICFG), "getPalette")));
                boolean allBevel = true;
                for (int i = 0; i < 3; i++) {
                    allBevel &= bevels[i] == b.px(1);
                }
                c.note("reskin: slot 0's top line (dark bevel, or the one-color outline) at Line Width 1/3/0: " + bevels[0]
                        + "/" + bevels[1] + "/" + bevels[2] + String.format(Locale.ROOT, " px of #%06X", dark));
                if (!allBevel) {
                    c.problem("slot 0 has no one-unit top line: " + bevels[0] + "/" + bevels[1] + "/" + bevels[2]);
                }
            } else if (runs[0] != 1 || runs[1] != 3 || runs[2] != 0) {
                c.problem("Line Width does not set the chest's slot lines: " + runs[0] + "/" + runs[1] + "/" + runs[2]);
            }
            if (slotPx[0] != 0x0000FF) {
                c.problem(String.format(Locale.ROOT, "Slot Color blue is not drawn in the chest (#%06X)", slotPx[0]));
            }
            if (reskin(c)) {
                // Last, as it replaces the config instance the checks above hold.
                // A file from before presets loads as Default (killer560: everyone starts on Default). Since mod 4a7ffc31
                // load() carries the saved preset over to the Theme choice once, while the choice is still Theme Default:
                // no preset (Default, vanilla colors then) becomes VANILLA, and a saved Mod Theme becomes the menu's AMBER.
                Path f = InvBatchCases.configPath(c, ICFG);
                String[][] olds = hasChoice()
                        ? new String[][]{{"{\"enabled\":true,\"theme\":\"AMBER\",\"lineWidthPx\":2}", "VANILLA"},
                                {"{\"enabled\":true,\"preset\":\"MOD_THEME\",\"lineWidthPx\":2}", "AMBER"},
                                // Already carried over: the choice is left alone.
                                {"{\"enabled\":true,\"preset\":\"MOD_THEME\",\"themeChoiceMigrated\":true}", "DEFAULT"}}
                        : new String[][]{{"{\"enabled\":true,\"theme\":\"AMBER\",\"lineWidthPx\":2}", "DEFAULT"}};
                Files.createDirectories(f.getParent()); // mod layout-fixes-1026: ModPaths.config no longer makes the folder
                for (String[] o : olds) {
                    Files.writeString(f, o[0], StandardCharsets.UTF_8);
                    String old = c.onClient(mc -> {
                        if (hasChoice()) {
                            Mod.call(Mod.cfg(ICFG), "setChoice", "DEFAULT");
                        }
                        Mod.staticCall(ICFG, "load");
                        return lookNow(Mod.cfg(ICFG));
                    });
                    c.note("inventory theme file " + o[0] + " loads as " + old);
                    c.check(old.equals(o[1]), "the file " + o[0] + " loads as " + old + ", want " + o[1]);
                }
            }
        } finally {
            if (storageWas != null) {
                Files.write(storageFile, storageWas);
            } else {
                Files.deleteIfExists(storageFile);
            }
            c.onClient(mc -> {
                Mod.staticCall(SCFG, "load");
                return null;
            });
            restore.run(c);
            InvBatchCases.restoreConfig(c, ICFG, themeFile, themeWas);
            HudEditorCases.restoreWindow(c, window, oldGui);
        }
    }

    // ==== 453 / 454: the Storage Overlay ===============================================================================

    /** Fills the overlay's cache with three Ender Chest pages and three placeholder backpacks, so the grid has three
     *  columns and two rows; page 1 is the one the test screen opens (the active page). */
    private static void seedStorages(UiCase c) {
        c.onClient(mc -> {
            String prefix = (String) Mod.staticCall(Mod.storagePages(), "accountProfilePrefix");
            Object cache = Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance");
            for (int page = 2; page <= 3; page++) {
                List<ItemStack> items = new ArrayList<>();
                for (int i = 0; i < 45; i++) {
                    items.add(i % 7 == 0 ? new ItemStack(page == 2 ? Items.DIAMOND : Items.EMERALD, 1 + i % 5)
                            : ItemStack.EMPTY);
                }
                Mod.call(cache, "put", prefix + "|enderchest_" + page, items);
            }
            for (int n = 1; n <= 3; n++) {
                Mod.call(cache, "markKnown", prefix + "|backpack_" + n);
            }
            return null;
        });
    }

    /** Opens a client-side "Ender Chest (1/9)" (Hypixel's title; the chrome row holds a barrier so it is captured). */
    private static void openEnderChest(UiCase c) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(54);
            box.setItem(0, new ItemStack(Items.BARRIER));
            box.setItem(9, new ItemStack(Items.DIAMOND, 5));
            box.setItem(10, new ItemStack(Items.EMERALD));
            ContainerScreen screen = new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), box),
                    mc.player.getInventory(), Component.literal("Ender Chest (1/9)"));
            // An earlier case in this client (the dump cases) can leave one page focused: show the whole grid.
            Mod.staticCall(SFEAT, "setFocus", (Object) null);
            Mod.setField(SFEAT, "lastPos", null);
            McCompat.setScreen(mc, screen);
            return null;
        });
        c.ctx().waitFor(mc -> Mod.field(SFEAT, "lastPos") != null, 60);
        c.ticks(4);
    }

    /** {grid x, grid width, inventory x, inventory width} in GUI units, from the overlay's last frame. */
    private static float[] overlayBox(UiCase c) {
        return c.onClient(mc -> {
            int[] pos = (int[]) Mod.field(SFEAT, "lastPos");
            int vw = ((Number) Mod.field(SFEAT, "lastViewportWidthPx")).intValue();
            int[] inv = (int[]) Mod.field(SFEAT, "lastInventoryOrigin");
            float invScale = ((Number) Mod.field(SFEAT, "lastInventoryScale")).floatValue();
            int panelW = ((Number) Mod.field(SFEAT, "PANEL_WIDTH")).intValue();
            return new float[]{pos[0], vw, inv == null ? -1 : inv[0], panelW * invScale, pos[1]};
        });
    }

    // ==== 589-ui-rarity-storage (mod invsortfit-1102) ===================================================================

    /**
     * Both of the Storage Overlay's own grids draw the Item Rarity box: a LEGENDARY stick cached in Ender Chest page 2
     * (the pages grid) and one in his inventory (the overlay's inventory panel) bring gold into each region with Item
     * Rarity on and none with it off. A stick, not a block: a 16-unit box sits right under a 16-unit icon, and a full
     * block would hide it.
     */
    static void storageRarity(UiCase c) throws Exception {
        awaitNoLoadingOverlay(c);
        Object scfg = Mod.cfg(SCFG);
        boolean oldEnabled = c.onClient(mc -> (Boolean) Mod.call(scfg, "isEnabled"));
        float oldScale = c.onClient(mc -> ((Number) Mod.call(scfg, "getScale")).floatValue());
        Path rp = InvSortFitCases.rarityPath(c);
        byte[] oldRarity = InvBatchCases.read(rp);
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        try {
            c.onClient(mc -> {
                String prefix = (String) Mod.staticCall(Mod.storagePages(), "accountProfilePrefix");
                Object cache = Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance");
                List<ItemStack> items = new ArrayList<>();
                for (int i = 0; i < 45; i++) {
                    items.add(i == 0 ? InvSortFitCases.legendary(Items.STICK, "IU_SO_STICK") : ItemStack.EMPTY);
                }
                Mod.call(cache, "put", prefix + "|enderchest_2", items);
                Mod.call(scfg, "setEnabled", true);
                Mod.call(scfg, "setScale", 1.0f);
                return null;
            });
            InvBatchCases.survival(c);
            InvBatchCases.inventory(c, java.util.Map.of(9, InvSortFitCases.legendary(Items.STICK, "IU_SO_STICK")));
            HudEditorCases.setWindow(c, 1280, 720, 2);
            int[][] g = new int[2][2]; // [on/off][grid, inventory panel]
            int gs = 2;
            for (int i = 0; i < 2; i++) {
                boolean on = i == 0;
                InvSortFitCases.rarity(c, on);
                openEnderChest(c);
                c.ctx().getInput().setCursorPos(1, 1);
                c.ticks(4);
                BufferedImage img = InvBatchCases.shot(c, "storage-" + (on ? "rarity" : "norarity"));
                int[] inv = c.onClient(mc -> {
                    int[] o = (int[]) Mod.field(SFEAT, "lastInventoryOrigin");
                    return o == null ? null : o.clone();
                });
                gs = c.onClient(mc -> mc.getWindow().getGuiScale());
                c.check(inv != null, "the overlay drew no inventory panel");
                if (inv == null) {
                    return;
                }
                int split = inv[1] * gs;
                g[i][0] = InvSortFitCases.gold(img, 0, 0, img.getWidth(), split);
                g[i][1] = InvSortFitCases.gold(img, 0, split, img.getWidth(), img.getHeight());
                c.onClient(mc -> {
                    McCompat.setScreen(mc, null);
                    return null;
                });
                c.ticks(2);
            }
            // Both grids draw at their own scale (the overlay's slider/fit scale, the inventory panel's fit scale).
            float gridScale = c.onClient(mc -> ((Number) Mod.field(SFEAT, "lastScale")).floatValue());
            float invScale = c.onClient(mc -> ((Number) Mod.field(SFEAT, "lastInventoryScale")).floatValue());
            int gridBox = (int) Math.pow(16 * gridScale * gs, 2);
            int invBox = (int) Math.pow(16 * invScale * gs, 2);
            c.note("gold px, rarity on / off: pages grid " + g[0][0] + " / " + g[1][0] + " (16-unit box at scale "
                    + gridScale + " = " + gridBox + " px), inventory panel " + g[0][1] + " / " + g[1][1] + " (scale "
                    + invScale + " = " + invBox + " px); the stick covers part of each box. The open page's title is the"
                    + " same orange, so the pages grid has gold with rarity off too.");
            c.check(g[0][0] - g[1][0] >= gridBox * 0.4, "the pages grid drew no rarity box: " + g[0][0] + " vs " + g[1][0]);
            c.check(g[0][1] - g[1][1] >= invBox * 0.4, "the inventory panel drew no rarity box: " + g[0][1] + " vs " + g[1][1]);
            c.check(g[1][1] == 0, "gold in the inventory panel with Item Rarity off: " + g[1][1]);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(scfg, "setEnabled", oldEnabled);
                Mod.call(scfg, "setScale", oldScale);
                return null;
            });
            HudEditorCases.restoreWindow(c, window, oldGui);
            InvSortFitCases.restoreRarity(c, rp, oldRarity);
            InvBatchCases.inventory(c, java.util.Map.of());
        }
    }

    static void storageCentre(UiCase c) throws Exception {
        awaitNoLoadingOverlay(c);
        Object scfg = Mod.cfg(SCFG);
        Object hud = Mod.staticCall("hud.HudConfig", "getInstance");
        boolean oldEnabled = c.onClient(mc -> (Boolean) Mod.call(scfg, "isEnabled"));
        float oldScale = c.onClient(mc -> ((Number) Mod.call(scfg, "getScale")).floatValue());
        int oldColumns = c.onClient(mc -> ((Number) Mod.call(scfg, "getColumns")).intValue());
        boolean hadPos = c.onClient(mc -> (Boolean) Mod.call(hud, "hasPosition", "storage_overlay"));
        int[] oldPos = c.onClient(mc -> (int[]) Mod.call(hud, "getPosition", "storage_overlay", 0, 0));
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        int[][] sizes = {{1280, 720, 2}, {854, 480, 2}, {1920, 1080, 3}, {2560, 1440, 3}, {1600, 900, 4},
                {1920, 1080, 2}};
        boolean oldFollow = c.onClient(mc -> (Boolean) Mod.call(scfg, "isFollowMenu"));
        try {
            seedStorages(c);
            c.onClient(mc -> {
                Mod.call(scfg, "setFollowMenu", false); // judge the overlay's own theme colors, not the menu theme's
                return null;
            });
            c.onClient(mc -> {
                Mod.call(scfg, "setEnabled", true);
                Mod.call(scfg, "setScale", 1.0f);
                Mod.call(scfg, "setColumns", 3);
                // His own HUD config, 2026-10-07 20:26: the editor had saved the overlay at x 0.
                Mod.call(hud, "setPosition", "storage_overlay", 0, 20);
                return null;
            });
            for (int pass = 0; pass < 2; pass++) {
                float sliderScale = pass == 0 ? 1.0f : 1.25f;
                c.onClient(mc -> Mod.call(scfg, "setScale", sliderScale));
                for (int[] sz : sizes) {
                    HudEditorCases.setWindow(c, sz[0], sz[1], sz[2]);
                    openEnderChest(c);
                    Bar b = bar(c);
                    float[] box = overlayBox(c);
                    float gridCentre = box[0] + box[1] / 2f;
                    float invCentre = box[2] + box[3] / 2f;
                    float screenCentre = b.gw() / 2f;
                    String line = String.format(Locale.ROOT, "%dx%d GUI %d (%dx%d units), Scale %.0f%%: grid x %.0f w %.0f"
                                    + " center %.1f, inventory center %.1f, screen center %.1f",
                            sz[0], sz[1], b.s(), b.gw(), b.gh(), sliderScale * 100, box[0], box[1], gridCentre, invCentre,
                            screenCentre);
                    c.note(line);
                    if (Math.abs(gridCentre - screenCentre) > 1.0f) {
                        c.problem("grid not centered: " + line);
                    }
                    if (box[2] < 0 || Math.abs(invCentre - screenCentre) > 1.0f) {
                        c.problem("inventory panel not centered: " + line);
                    }
                    if (pass == 0 && sz[0] == 1280 && sz[2] == 2) {
                        // On the picture: the outer border pixels of the panels' top row.
                        BufferedImage img = shot(c, "overlay-gui2", 4);
                        // 44 units into the grid: below the Search (0..16) and Scan All (20..36) buttons beside it,
                        // whose outlines are the panels' border color, through the left and right borders of the first
                        // row of panels (each at least 70 tall).
                        int y = b.px(box[4] + 44);
                        // A jar from before the themes (the "before" run) draws the old dark colors.
                        int border = Mod.has(THEME)
                                ? c.onClient(mc -> (Integer) themeField(Mod.call(scfg, "getTheme"), "border")) : 0xFF553311;
                        int active = Mod.has(THEME)
                                ? c.onClient(mc -> (Integer) themeField(Mod.call(scfg, "getTheme"), "activeBorder"))
                                : 0xFFCC6600;
                        int lx = -1;
                        int rx = -1;
                        for (int x = 0; x < img.getWidth(); x++) {
                            int v = img.getRGB(x, y) & 0xFFFFFF;
                            if (v == (border & 0xFFFFFF) || v == (active & 0xFFFFFF)) {
                                if (lx < 0) {
                                    lx = x;
                                }
                                rx = x;
                            }
                        }
                        double centrePx = (lx + rx + 1) / 2.0;
                        c.note(String.format(Locale.ROOT, "screenshot: panel borders on row %d span x %d..%d, center %.1f px "
                                + "of a %d px wide frame", y, lx, rx, centrePx, img.getWidth()));
                        if (lx < 0 || Math.abs(centrePx - img.getWidth() / 2.0) > 2.5) {
                            c.problem("on the screenshot the panels span " + lx + ".." + rx + " of " + img.getWidth()
                                    + " px - not centered");
                        }
                    }
                    c.onClient(mc -> {
                        McCompat.setScreen(mc, null);
                        return null;
                    });
                }
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(scfg, "setEnabled", oldEnabled);
                Mod.call(scfg, "setScale", oldScale);
                Mod.call(scfg, "setColumns", oldColumns);
                Mod.call(scfg, "setFollowMenu", oldFollow);
                if (hadPos) {
                    Mod.call(hud, "setPosition", "storage_overlay", oldPos[0], oldPos[1]);
                }
                return null;
            });
            HudEditorCases.restoreWindow(c, window, oldGui);
        }
    }

    private static Object themeField(Object theme, String field) {
        return Mod.field(theme, field);
    }

    static void storageThemes(UiCase c) throws Exception {
        if (!modHasThemes(c)) {
            return;
        }
        Object scfg = Mod.cfg(SCFG);
        Object icfg = Mod.cfg(ICFG);
        Restore restore = saveTheme(icfg);
        Object oldTheme = c.onClient(mc -> Mod.call(scfg, "getTheme"));
        boolean oldEnabled = c.onClient(mc -> (Boolean) Mod.call(scfg, "isEnabled"));
        Runnable inv = saveInventory(c);
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        boolean oldFollow = c.onClient(mc -> (Boolean) Mod.call(scfg, "isFollowMenu"));
        try {
            seedStorages(c);
            clearHotbar(c);
            HudEditorCases.setWindow(c, 1280, 720, 2);
            themeDefaults(c, icfg);
            c.onClient(mc -> {
                Mod.call(scfg, "setEnabled", true);
                Mod.call(scfg, "setFollowMenu", false); // the Amber / Dark / Light picks below are its own theme
                Mod.call(scfg, "setScale", 1.0f);
                Mod.call(scfg, "setColumns", 3);
                return null;
            });
            Bar b = bar(c);
            int[] r = b.rect();
            for (String name : new String[]{"AMBER", "DARK", "LIGHT"}) {
                Object theme = Mod.enumValue(THEME, name);
                String lower = name.toLowerCase(Locale.ROOT);
                c.onClient(mc -> {
                    Mod.call(scfg, "setTheme", theme);
                    Mod.call(icfg, "setTheme", theme);
                    return null;
                });
                // The overlay.
                openEnderChest(c);
                float[] box = overlayBox(c);
                BufferedImage img = shot(c, "overlay-" + lower + "-gui2", 4);
                int x0 = b.px(box[0]);
                int y0 = b.px(box[4]);
                int x1 = b.px(box[0] + box[1]);
                int y1 = Math.min(img.getHeight(), y0 + b.px(150));
                int orange = count(img, x0, y0, x1, y1, InvStorageCases::orange);
                int border = (Integer) themeField(theme, "border");
                int cellLine = (Integer) themeField(theme, "cellLine");
                int borders = count(img, x0, y0, x1, y1, exact(border));
                int lines = count(img, x0, y0, x1, y1, exact(cellLine));
                int oldDark = count(img, x0, y0, x1, y1, exact(0x553311));
                c.note(String.format(Locale.ROOT, "%s overlay: %d orange px, %d border #%06X px, %d cell line #%06X px, "
                        + "%d old-dark-border #553311 px", name, orange, borders, border & 0xFFFFFF, lines,
                        cellLine & 0xFFFFFF, oldDark));
                if (borders < 200 || lines < 200) {
                    c.problem(name + ": the overlay's border/cell-line colors are not on screen (" + borders + "/" + lines
                            + " px) - nothing to judge");
                }
                if (name.equals("AMBER")) {
                    // Exactly the old dark mode's colors: border #553311, cell line #37373C, active #CC6600.
                    if (border != 0xFF553311 || cellLine != 0xFF37373C
                            || (Integer) themeField(theme, "activeBorder") != 0xFFCC6600
                            || (Integer) themeField(theme, "panelBg") != 0xCC101010
                            || (Integer) themeField(theme, "cellBg") != 0xFF1E1E22
                            || (Integer) themeField(theme, "viewportBg") != 0xD0000000) {
                        c.problem("Amber's colors are not the old dark mode's");
                    }
                    if (orange < 300) {
                        c.problem("Amber shows only " + orange + " orange px - the active page's orange border is missing");
                    }
                } else {
                    if (orange > 12) {
                        c.problem(name + " still draws " + orange + " orange px in the overlay");
                    }
                    if (oldDark > 0) {
                        c.problem(name + " still draws the Amber border color (" + oldDark + " px)");
                    }
                }
                c.onClient(mc -> {
                    McCompat.setScreen(mc, null);
                    return null;
                });
                // The hotbar in the same theme.
                BufferedImage hb = shot(c, "hotbar-" + lower + "-gui2", 6);
                int hbOrange = count(hb, r[0], r[1], r[2], r[3], InvStorageCases::orange);
                int accent = (Integer) themeField(theme, "invAccent");
                int hbAccent = count(hb, r[0], r[1], r[2], r[3], exact(accent));
                c.note(String.format(Locale.ROOT, "%s hotbar: %d orange px, %d accent #%06X px", name, hbOrange, hbAccent,
                        accent & 0xFFFFFF));
                if (hbAccent < 600) {
                    c.problem(name + ": the hotbar's accent is not drawn (" + hbAccent + " px)");
                }
                if (name.equals("AMBER") ? hbOrange < 600 : hbOrange > 12) {
                    c.problem(name + ": hotbar orange pixels " + hbOrange);
                }
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(scfg, "setTheme", oldTheme);
                Mod.call(scfg, "setEnabled", oldEnabled);
                Mod.call(scfg, "setFollowMenu", oldFollow);
                return null;
            });
            restore.run(c);
            inv.run();
            HudEditorCases.restoreWindow(c, window, oldGui);
        }
    }
}
