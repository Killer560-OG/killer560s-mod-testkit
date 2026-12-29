package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.HxAutoKickReqs1225Cases;
import dev.testkit.gametest.hx.HxBlacklist1225Cases;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 1225-ui-autokick-needs-tab (mod sweepfeat-reqs-1225): Auto Kick's Other Requirements, with real clicks and keys. Fresh, each
 * reads Any; Judge Floor Time OFF takes the times and their rows away but not the floor switches; a slider and the item box
 * save by themselves, a text that is no item is red; everything survives a save and load, inside its limits.
 */
final class AutoKickTab1225Cases {

    private static final String CFG = "autokick.AutoKickConfig";
    private static final int RED = 0xFFFF5555;

    private AutoKickTab1225Cases() {
    }

    private static int color(UiCase c, Screen s) {
        return c.onClient(mc -> {
            for (AbstractWidget w : PlayerBlacklist1225Cases.pane(s)) {
                if (w instanceof EditBox) {
                    return (Integer) R.get(w, "textColor");
                }
            }
            throw new AssertionError("no text box on the tab");
        });
    }

    static void tab(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, CFG);
        Path file = saved.keySet().iterator().next();
        Object items = c.onClient(mc -> HxAutoKickReqs1225Cases.items(null, "Hyperion", "Aspect of the End"));
        try {
            Files.writeString(file, "{\"enabled\":true}");
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            Screen s = DungeonB2Cases.openTab(c, "Auto Kick");
            List<String> fresh = DungeonB2Cases.labels(c, s);
            for (String want : new String[]{"Judge Floor Time: ON", "Judge By: S+", "Let Friends Through: OFF", "Tell Them Why: OFF",
                    "Other Requirements", "Catacombs Level: Any", "Class Level: Any", "Secrets Per Run: Any", "Runs On The Floor: Any",
                    "Needed Item", "Slowest Time Allowed", "Populate My Times From API"}) {
                c.check(fresh.contains(want), "no \"" + want + "\" row: " + fresh);
            }

            PlayerBlacklist1225Cases.click(c, s, "Judge Floor Time: ON", false);
            c.ticks(3);
            List<String> off = DungeonB2Cases.labels(c, s);
            c.check(off.contains("Judge Floor Time: OFF") && off.contains("F1: ON") && off.contains("M7: ON"),
                    "Judge Floor Time OFF took more than the times: " + off);
            c.check(off.stream().noneMatch(l -> l.startsWith("Judge By") || l.equals("Slowest Time Allowed") || l.startsWith("Populate")
                    || l.startsWith("Floor 1:") || l.startsWith("Master 7:")), "rows about times show while they are not judged: " + off);

            PlayerBlacklist1225Cases.click(c, s, "Catacombs Level: Any", false); // scrolls it into view
            c.ticks(3);
            // A menu slider's track is only part of its row (label left, value right): click the middle of the track.
            double[] mid = c.onClient(mc -> {
                try {
                    for (net.minecraft.client.gui.components.AbstractWidget w : PlayerBlacklist1225Cases.pane(s)) {
                        if (ModScreenDriver.label(w).startsWith("Catacombs Level")) {
                            int[] t = (int[]) R.call0(w, "trackRange");
                            return new double[]{(t[0] + t[1]) / 2.0, w.getY() + w.getHeight() / 2.0};
                        }
                    }
                } catch (Throwable t) {
                    throw new AssertionError(UiCase.describe(t), t);
                }
                throw new AssertionError("no Catacombs Level slider in view");
            });
            DungeonB2Cases.realClick(c, s, mid[0], mid[1], 0);
            c.ticks(3);
            int cata = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CFG), "getNeed", Mod.enumValue(CFG + "$Need", "CATACOMBS")));
            c.check(cata >= 28 && cata <= 32, "a click on the middle of a 0 to 60 slider asks for " + cata);
            c.check(DungeonB2Cases.labels(c, s).contains("Catacombs Level: " + cata + "+"), "the slider reads " + DungeonB2Cases.labels(c, s));

            PlayerBlacklist1225Cases.click(c, s, "Needed Item", true);
            c.ctx().getInput().typeChars("hyperion");
            c.ticks(40);
            int good = color(c, s);
            String item = c.onClient(mc -> (String) Mod.call(Mod.cfg(CFG), "getNeededItem"));
            String text = c.onClient(mc -> new String(HxBlacklist1225Cases.bytes(file), StandardCharsets.UTF_8));
            c.check("hyperion".equals(item) && text.contains("\"neededItem\": \"hyperion\"") && text.contains("\"need.CATACOMBS\": " + cata)
                    && text.contains("\"judgeTime\": false"), "typed and clicked, the file holds " + text);
            c.ctx().getInput().typeChars("zz");
            c.ticks(20);
            int bad = color(c, s);
            c.check(good != RED && bad == RED, "\"hyperion\" is " + Integer.toHexString(good) + ", \"hyperionzz\" " + Integer.toHexString(bad));

            String back = c.onClient(mc -> {
                Object k = Mod.cfg(CFG);
                Mod.call(k, "setNeed", Mod.enumValue(CFG + "$Need", "CATACOMBS"), 999);
                Mod.call(k, "setNeed", Mod.enumValue(CFG + "$Need", "CLASS"), -5);
                Mod.call(k, "setNeed", Mod.enumValue(CFG + "$Need", "SECRETS"), 7);
                Mod.call(k, "setNeed", Mod.enumValue(CFG + "$Need", "RUNS"), 120);
                Mod.call(k, "setNeededItem", "  " + "x".repeat(60));
                Mod.call(k, "setFriendsPass", true);
                Mod.call(k, "setTellWhy", true);
                Mod.call(k, "save");
                Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
                Mod.staticCall(CFG, "load");
                k = Mod.cfg(CFG);
                StringBuilder out = new StringBuilder();
                for (Object n : Mod.cls(CFG + "$Need").getEnumConstants()) {
                    out.append(Mod.call(k, "getNeed", n)).append(' ');
                }
                return out.toString() + ((String) Mod.call(k, "getNeededItem")).length() + " " + Mod.call(k, "isJudgeTime") + " "
                        + Mod.call(k, "isFriendsPass") + " " + Mod.call(k, "isTellWhy");
            });
            c.check(back.equals("60 0 7 120 40 false true true"), "after a save and load: " + back);
            c.note("fresh " + fresh + "; times off " + off + "; read back " + back);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return HxAutoKickReqs1225Cases.items(items);
            });
            DungeonB2Cases.restoreConfig(c, saved, CFG);
        }
    }
}
