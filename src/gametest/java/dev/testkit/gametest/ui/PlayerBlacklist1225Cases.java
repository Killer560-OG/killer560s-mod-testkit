package dev.testkit.gametest.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.HxBlacklist1225Cases;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 1225-ui-blacklist-tab (mod sweepfeat-blacklist-1225): the Player Blacklist card, with real clicks and keys. OFF shows only
 * its switch; ON, a name typed with Enter or + Add Player goes on the list (a text that is no name does not), a reason saves
 * by itself, and Remove takes off the player of its own row.
 */
final class PlayerBlacklist1225Cases {

    private PlayerBlacklist1225Cases() {
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> pane(Screen s) {
        AbstractWidget pane = (AbstractWidget) R.get(s, "contentPane");
        return pane == null ? List.of() : new ArrayList<>((Collection<AbstractWidget>) R.get(pane, "children"));
    }

    /** Scrolls the first {@code label} (a text box when {@code box}) into view and clicks its middle. */
    private static void click(UiCase c, Screen s, String label, boolean box) {
        double[] at = c.onClient(mc -> {
            try {
                for (int attempt = 0; attempt < 3; attempt++) {
                    AbstractWidget pane = (AbstractWidget) R.get(s, "contentPane");
                    for (AbstractWidget w : pane(s)) {
                        if (w instanceof EditBox == box && ModScreenDriver.label(w).equals(label)) {
                            if (w.getY() >= pane.getY() + 4 && w.getY() + w.getHeight() <= pane.getY() + pane.getHeight() - 4) {
                                return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
                            }
                            int offset = (Integer) R.getStatic(s.getClass(), "scrollOffset");
                            R.setStatic(s.getClass(), "scrollOffset", Math.max(0, offset + (w.getY() - pane.getY()) - 40));
                            R.call0(s, "rebuild");
                            break;
                        }
                    }
                }
                return null;
            } catch (Throwable t) {
                throw new AssertionError(UiCase.describe(t), t);
            }
        });
        if (at == null) {
            throw new AssertionError("no \"" + label + "\" in view: " + DungeonB2Cases.labels(c, s));
        }
        DungeonB2Cases.realClick(c, s, at[0], at[1], 0);
    }

    private static List<String> list(UiCase c) {
        return c.onClient(mc -> HxBlacklist1225Cases.entries());
    }

    static void tab(UiCase c) {
        byte[][] was = new byte[1][];
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try {
            c.onClient(mc -> {
                was[0] = HxBlacklist1225Cases.take(false, false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return null;
            });
            Screen s = DungeonB2Cases.openTab(c, "Player Blacklist");
            List<String> off = DungeonB2Cases.labels(c, s);
            c.check(off.stream().noneMatch(l -> l.equals("Your List") || l.equals("Player Name") || l.startsWith("Kick On Join")),
                    "the card shows more than its switch while OFF: " + off);
            c.onClient(mc -> {
                Mod.call(HxBlacklist1225Cases.cfg(), "setEnabled", true);
                return null;
            });
            List<String> on = DungeonB2Cases.labels(c, s);
            for (String want : new String[]{"Warning Sound", "Kick On Join", "Your List", "Player Name", "+ Add Player"}) {
                c.check(on.stream().anyMatch(l -> l.startsWith(want)), "no \"" + want + "\" row while ON: " + on);
            }

            click(c, s, "Player Name", true);
            c.ctx().getInput().typeChars("HxTabOne");
            c.ticks(2);
            c.ctx().getInput().pressKey(InputConstants.KEY_RETURN);
            c.ticks(3);
            c.check(list(c).equals(List.of("HxTabOne")), "a name and Enter left the list as " + list(c));
            click(c, s, "Player Name", true);
            c.ctx().getInput().typeChars("HxTabTwo");
            c.ticks(2);
            click(c, s, "+ Add Player", false);
            c.check(list(c).equals(List.of("HxTabOne", "HxTabTwo")), "a name and + Add Player left the list as " + list(c));
            click(c, s, "Player Name", true);
            c.ctx().getInput().typeChars("no name!");
            c.ticks(2);
            c.ctx().getInput().pressKey(InputConstants.KEY_RETURN);
            c.ticks(3);
            c.check(list(c).size() == 2, "\"no name!\" went on the list: " + list(c));
            List<String> rows = DungeonB2Cases.labels(c, s);
            c.check(rows.indexOf("HxTabTwo") >= 0 && rows.indexOf("HxTabTwo") < rows.indexOf("HxTabOne"), "the newest player is not first: " + rows);

            // The first row is HxTabTwo's: its reason saves on a pause, with the cursor still in the box.
            click(c, s, "Reason", true);
            c.ctx().getInput().typeChars("left early");
            c.ticks(40);
            c.check(list(c).equals(List.of("HxTabOne", "HxTabTwo left early")), "after typing a reason the list is " + list(c));
            String file = c.onClient(mc -> new String(HxBlacklist1225Cases.bytes(HxBlacklist1225Cases.file())));
            c.check(file.contains("left early") && file.contains("HxTabOne"), "the file holds " + file);
            click(c, s, "Remove", false);
            c.check(list(c).equals(List.of("HxTabOne")), "Remove on HxTabTwo's row left " + list(c));
            c.note("OFF " + off.size() + " rows, ON " + on);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                HxBlacklist1225Cases.giveBack(was[0]);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                return null;
            });
        }
    }
}
