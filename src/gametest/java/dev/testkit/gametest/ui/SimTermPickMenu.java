package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.List;

/** The Sim Settings tab's Terminals rows, pressed and hovered in the open mod menu for {@code 1301-sim-termpick}. */
public final class SimTermPickMenu {

    private SimTermPickMenu() {
    }

    /** Client thread: opens the menu on Sim Settings, scrolled so the Terminals section shows. */
    public static void open(Minecraft mc) {
        try {
            ModScreenDriver d = new ModScreenDriver(mc);
            for (Object leaf : d.leaves()) {
                if ("Sim Settings".equals(R.get(leaf, "name"))) {
                    d.open(leaf);
                    McCompat.setScreen(mc, d.screen);
                    R.call0(d.screen, "rebuild");
                    AbstractWidget melody = row(mc, "Melody Terminal");
                    AbstractWidget pane = (AbstractWidget) R.get(d.screen, "contentPane");
                    int scroll = (Integer) R.getStatic(d.screen.getClass(), "scrollOffset");
                    R.setStatic(d.screen.getClass(), "scrollOffset",
                            Math.max(0, scroll + melody.getY() - (pane.getY() + pane.getHeight() - 60)));
                    R.call0(d.screen, "rebuild");
                    return;
                }
            }
            throw new AssertionError("no Sim Settings tab in the mod menu");
        } catch (Exception e) {
            throw new AssertionError("could not open Sim Settings: " + UiCase.describe(e), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static AbstractWidget row(Minecraft mc, String name) {
        Object pane = R.get(McCompat.screen(mc), "contentPane");
        List<AbstractWidget> rows = new ArrayList<>((java.util.Collection<AbstractWidget>) R.get(pane, "children"));
        for (AbstractWidget w : rows) {
            if (ModScreenDriver.label(w).startsWith(name + ":")) {
                return w;
            }
        }
        throw new AssertionError("no row '" + name + "' in " + rows.stream().map(ModScreenDriver::label).toList());
    }

    /** Client thread: a real left click on the row; the menu must be on Sim Settings. */
    public static String press(Minecraft mc, String name) {
        ModScreenDriver.press(row(mc, name));
        return ModScreenDriver.label(row(mc, name));
    }

    /** Client thread: the hover the menu would show on the row now. */
    public static String hover(Minecraft mc, String name) {
        AbstractWidget w = row(mc, name);
        return String.valueOf(dev.testkit.gametest.ModUnderTest.staticCall("com.killer560.hub.gui.SettingTooltips",
                "describe", new Class<?>[]{String.class, AbstractWidget.class, String.class},
                new Object[]{"Sim Settings", w, w.getMessage().getString()}));
    }
}
