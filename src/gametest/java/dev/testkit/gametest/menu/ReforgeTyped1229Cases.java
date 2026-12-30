package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.menu.ReforgeHelperCases.*;

/** 1206-menu-reforge-typed-list: a typed Wanted Reforges list holds a press back. */
final class ReforgeTyped1229Cases {

    static void register(Session s) {
        MenuSuite.test(s, "1206-menu-reforge-typed-list", ReforgeTyped1229Cases::typedList);
    }

    /**
     * 1206-menu-reforge-typed-list: a Wanted Reforges list holding several names in any case ("fabled, sharp") holds a
     * Reforge press back like a clicked row does, with one chat line naming the reforge; with Reforge Helper off the
     * same press reaches the server and nothing is said.
     */
    static void typedList(Session c) throws Exception {
        dev.testkit.gametest.LogTap.install();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "Wanted", "fabled, sharp");
            open(c, screen("minecraft:diamond_sword[minecraft:custom_data={id:\"LIVID_DAGGER\",modifier:\"sharp\"}]",
                    "§6Sharp Livid Dagger", "§6§lLEGENDARY DUNGEON SWORD"));
            c.check(rows(c).stream().anyMatch(r -> r.startsWith("Sharp|")), "the panel has no Sharp row: " + rows(c));
            int b0 = blocked(c);
            long mark = dev.testkit.gametest.LogTap.mark();
            int held = press(c);
            List<String> line = said(mark);
            c.note("typed 'fabled, sharp': " + held + " press(es) reached the server, blocked " + (blocked(c) - b0)
                    + ", chat " + line);
            c.check(held == 0 && blocked(c) == b0 + 1, "the typed list did not block: " + held + " reached the server, blocked "
                    + (blocked(c) - b0));
            c.check(line.size() == 1 && line.get(0).contains("Sharp"), "want one chat line naming Sharp, got " + line);

            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setEnabled", false));
            c.ctx().waitTicks(4);
            long mark2 = dev.testkit.gametest.LogTap.mark();
            int through = press(c);
            c.note("Reforge Helper off, Sharp still wanted: " + through + " press(es) reached the server, chat " + said(mark2));
            c.check(through == 1, "Reforge Helper is off but the press reached the server " + through + " time(s), want 1");
            c.check(blocked(c) == b0 + 1 && said(mark2).isEmpty(), "it blocked or said so while off: " + said(mark2));
            MenuKit.reset(c);
        }
    }

    private static List<String> said(long mark) {
        return dev.testkit.gametest.LogTap.since(mark).stream()
                .filter(l -> l.contains("[CHAT]") && l.contains("a wanted reforge: click not sent")).toList();
    }
}
