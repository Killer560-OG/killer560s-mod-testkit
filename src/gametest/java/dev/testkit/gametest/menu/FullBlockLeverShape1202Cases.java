package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * fullblock-levers-1202 (menu session, `200-menu-session:,1202-menu-fullblock-lever-shape`): Full Block's Lever Shape cycles
 * Full / 1.8.9 / Custom (left click forward, right click back, wrapping), is saved and read back by a fresh load, and has a
 * tooltip; Buttons keep Flat / Full / Custom and Chests Full / Custom; the plain "Restrict when these apply:" text is now a
 * real "Where It Applies" section header above Dungeons Only and Boss Only.
 */
final class FullBlockLeverShape1202Cases {

    private static final String CFG = "secrets.SecretsConfig";
    private static final String SHAPE = CFG + "$Shape";

    private FullBlockLeverShape1202Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1202-menu-fullblock-lever-shape", FullBlockLeverShape1202Cases::run);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static List<AbstractWidget> widgets() {
        try {
            Object tab = Mod.cls("gui.tab.FullBlockTab").getConstructor().newInstance();
            @SuppressWarnings("unchecked")
            List<AbstractWidget> all = (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> {
            });
            return all;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("FullBlockTab: " + e, e);
        }
    }

    private static AbstractWidget button(String prefix) {
        for (AbstractWidget w : widgets()) {
            if (w.getMessage().getString().startsWith(prefix)) {
                return w;
            }
        }
        throw new AssertionError("no widget starting '" + prefix + "' in the Full Block tab");
    }

    private static String text(String prefix) {
        return button(prefix).getMessage().getString();
    }

    private static void right(AbstractWidget w) {
        try {
            java.lang.reflect.Field f = w.getClass().getDeclaredField("onSecondaryPress");
            f.setAccessible(true);
            Object secondary = f.get(w);
            for (java.lang.reflect.Method m : f.getType().getMethods()) {
                if (m.getName().equals("onPress") && m.getParameterCount() == 1) {
                    m.invoke(secondary, w);
                    return;
                }
            }
            throw new AssertionError(f.getType() + " has no onPress");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("right click: " + e, e);
        }
    }

    private static void run(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Full Block levers are cheat-only");
            return;
        }
        MenuKit.reset(c);
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-secrets.json"));
        byte[] original = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            String report = c.onClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setMasterEnabled", true);
                Mod.call(cfg, "setLeversEnabled", true);
                Mod.call(cfg, "setButtonsEnabled", true);
                Mod.call(cfg, "setChestsEnabled", true);
                Object full = Mod.enumValue(SHAPE, "FULL");
                Object old = Mod.enumValue(SHAPE, "V1_8_9");
                Object custom = Mod.enumValue(SHAPE, "CUSTOM");
                Mod.call(cfg, "setLeverShape", full);
                check(text("Lever Shape").equals("Lever Shape: §bFull"), "reads '" + text("Lever Shape") + "'");
                check((Boolean) Mod.call(button("Lever Shape"), "isCycling"), "Lever Shape is not a cycling button");
                String[] want = {"1.8.9", "Custom", "Full"};
                Object[] wantShape = {old, custom, full};
                StringBuilder walk = new StringBuilder("Full");
                for (int i = 0; i < 3; i++) {
                    Mod.call(button("Lever Shape"), "press");
                    check(text("Lever Shape").equals("Lever Shape: §b" + want[i]), "left click " + (i + 1) + " reads '" + text("Lever Shape") + "'");
                    check(Mod.call(cfg, "getLeverShape") == wantShape[i], "left click " + (i + 1) + " set " + Mod.call(cfg, "getLeverShape"));
                    walk.append(" > ").append(want[i]);
                }
                for (int i = 0; i < 3; i++) {
                    right(button("Lever Shape"));
                    String back = new String[]{"Custom", "1.8.9", "Full"}[i];
                    check(text("Lever Shape").equals("Lever Shape: §b" + back), "right click " + (i + 1) + " reads '" + text("Lever Shape") + "'");
                    walk.append(" < ").append(back);
                }
                // Saved on the click and read back by a fresh load (a restart).
                Mod.call(button("Lever Shape"), "press");
                String saved;
                try {
                    saved = Files.readString(file, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new AssertionError("config file unreadable: " + e, e);
                }
                check(saved.contains("\"leverShape\": \"V1_8_9\"") || saved.contains("\"leverShape\":\"V1_8_9\""), "1.8.9 was not saved: " + saved);
                Mod.call(cfg, "setLeverShape", full);
                Mod.staticCall(CFG, "load");
                check(Mod.call(Mod.cfg(CFG), "getLeverShape") == old, "a fresh load reads " + Mod.call(Mod.cfg(CFG), "getLeverShape"));
                check(text("Lever Shape").equals("Lever Shape: §b1.8.9"), "the rebuilt tab reads '" + text("Lever Shape") + "'");
                // The other types keep their own rings.
                check(text("Button Shape").equals("Button Shape: §bFlat"), "Button Shape default reads '" + text("Button Shape") + "'");
                Mod.call(button("Button Shape"), "press");
                check(text("Button Shape").equals("Button Shape: §bFull"), "Button Shape step reads '" + text("Button Shape") + "'");
                Mod.call(button("Chest Shape"), "press");
                check(text("Chest Shape").equals("Chest Shape: §bCustom"), "Chest Shape step reads '" + text("Chest Shape") + "'");
                Mod.call(button("Chest Shape"), "press");
                check(text("Chest Shape").equals("Chest Shape: §bFull"), "Chest Shape wraps to '" + text("Chest Shape") + "'");
                // The section header.
                List<String> names = new ArrayList<>();
                for (AbstractWidget w : widgets()) {
                    names.add(w.getMessage().getString());
                }
                int header = -1, dungeons = -1, boss = -1;
                for (int i = 0; i < names.size(); i++) {
                    String n = names.get(i);
                    check(!n.contains("Restrict when"), "the old plain text is still there: " + n);
                    if (n.endsWith("Where It Applies")) header = i;
                    if (n.startsWith("Dungeons Only")) dungeons = i;
                    if (n.startsWith("Boss Only")) boss = i;
                }
                check(header >= 0 && dungeons == header + 1 && boss == dungeons + 1, "Where It Applies / Dungeons Only / Boss Only order: " + header + "," + dungeons + "," + boss);
                check(names.get(header).startsWith("§c§l"), "the header is not the cheat section style: " + names.get(header));
                String tip = (String) Mod.staticCall("gui.SettingTooltips", "describe", "Full Block", "Lever Shape: 1.8.9");
                String tip2 = (String) Mod.staticCall("gui.SettingTooltips", "describe", "Full Block", "Where It Applies");
                check(tip != null && tip.contains("1.8.9"), "no lever tooltip: " + tip);
                check(tip2 != null && tip2.contains("boss"), "no section tooltip: " + tip2);
                return walk + "; saved 1.8.9, fresh load kept it; header at " + header + " above Dungeons Only and Boss Only; tooltips: " + tip + " / " + tip2;
            });
            c.note(report);
        } finally {
            if (original != null) {
                Files.write(file, original);
            } else {
                Files.deleteIfExists(file);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(CFG, "load"));
        }
    }
}
