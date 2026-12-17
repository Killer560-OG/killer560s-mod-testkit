package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * audit-puz3-numbersgui (puzsim-1216c): the Custom GUI on Numbers highlights the next three numbers. A click on a later
 * number goes out only while every number before it was clicked there and its answer is still due (clicking ahead of
 * the ping); a later number clicked first is swallowed, as it would go out of order.
 * <ul>
 *   <li>1216-menu-term-numbers-gui-order: the third number clicked first sends nothing; then the first and second
 *       clicked in one frame both go out, both right.</li>
 * </ul>
 */
final class TermNumbersGui1216Cases {

    private static final String CONFIG = TerminalCases.CONFIG;

    private TermNumbersGui1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-menu-term-numbers-gui-order", TermNumbersGui1216Cases::order);
    }

    /** The red panes of the open terminal's grid, lowest number first. */
    private static List<Integer> order(Minecraft mc) {
        var menu = ((AbstractContainerScreen<?>) dev.testkit.compat.McCompat.screen(mc)).getMenu();
        int grid = menu.slots.size() - 36;
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < grid; i++) {
            if (menu.slots.get(i).getItem().is(Items.RED_STAINED_GLASS_PANE)) out.add(i);
        }
        out.sort(Comparator.comparingInt(i -> menu.slots.get(i).getItem().getCount()));
        return out;
    }

    /** One Custom GUI click on {@code slot}, through the solver's own click handler. */
    private static void click(Minecraft mc, int slot) {
        double[] at = TermHoldCases.slotPx(mc, slot, true);
        double gui = mc.getWindow().getGuiScale();
        try {
            Class.forName("com.killer560.hub.terminals.TerminalSolverFeature")
                    .getMethod("handleCustomGuiClick", AbstractContainerScreen.class, double.class, double.class, int.class)
                    .invoke(null, dev.testkit.compat.McCompat.screen(mc), at[0] / gui, at[1] / gui, 0);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("handleCustomGuiClick: " + e, e);
        }
    }

    static void order(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", false).set(CONFIG, "CustomGuiEnabled", true)
                    .set(CONFIG, "HoverTerminalsEnabled", false).set(CONFIG, "HoldToClickEnabled", false);
            JsonObject t = TerminalCases.open(c, TerminalCases.NUMBERS_10);
            MenuKit.awaitScreen(c, t.get("title").getAsString(), 100);
            c.waitUntil("the solver to track NUMBERS", mc -> "NUMBERS".equals(TerminalCases.currentType()), 100);
            c.waitUntil("the Custom GUI laid out", mc -> TermHoldCases.slotPx(mc, 0, true) != null
                    && TerminalCases.highlights().size() >= 3, 100);
            c.ctx().waitTicks(10); // past the open grace period, where every click is swallowed
            List<Integer> nums = c.onClient(TermNumbersGui1216Cases::order);
            c.check(nums.size() >= 3, "fewer than 3 numbers on the board: " + nums);
            if (nums.size() < 3) return;
            int before = c.events("terminal.click").size();
            c.onClient(mc -> {
                click(mc, nums.get(2));
                return null;
            });
            c.ctx().waitTicks(8);
            int ahead = c.events("terminal.click").size() - before;
            c.onClient(mc -> {
                click(mc, nums.get(0));
                click(mc, nums.get(1));
                return null;
            });
            c.ctx().waitTicks(10);
            List<JsonObject> pair = c.events("terminal.click").subList(before + ahead, c.events("terminal.click").size());
            int right = 0;
            for (JsonObject e : pair) {
                right += e.has("correct") && e.get("correct").getAsBoolean() ? 1 : 0;
            }
            c.note("third number first: " + ahead + " click(s) reached the server; then first and second in one frame: "
                    + pair.size() + " click(s), " + right + " right (slots " + nums.subList(0, 3) + ")");
            c.check(ahead == 0, "the third number clicked first went to the server (" + ahead + " click(s)): out of order");
            c.check(pair.size() == 2 && right == 2, "first then second in one frame: " + pair.size() + " click(s), "
                    + right + " right (want 2 and 2): clicking ahead of the ping must still go out");
        } finally {
            MenuKit.reset(c);
        }
    }
}
