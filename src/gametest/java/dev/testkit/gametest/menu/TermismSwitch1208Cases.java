package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1208-menu-termism-switch (mod termism-1208; killer560 12-08: "termism needs an on off switch. if it is off the command
 * doesnt auto fill and it doesnt do anything"): switch OFF, then "/term" auto-fill lists no termism and running it opens no
 * screen; switch ON, it is listed and opens the practice menu.
 */
final class TermismSwitch1208Cases {

    private static final String CFG = "termism.TermismConfig";

    private TermismSwitch1208Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1208-menu-termism-switch", TermismSwitch1208Cases::run);
    }

    /** Auto-fill as chat shows it: the connection's dispatcher, which holds the client commands too. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<String> suggest(Session c) {
        return c.onClient(mc -> {
            com.mojang.brigadier.CommandDispatcher d = mc.getConnection().getCommands();
            var parse = d.parse("term", mc.getConnection().getSuggestionsProvider());
            List<String> out = new ArrayList<>();
            try {
                ((com.mojang.brigadier.suggestion.Suggestions) d.getCompletionSuggestions(parse).get(5, java.util.concurrent.TimeUnit.SECONDS))
                        .getList().forEach(x -> out.add(x.getText()));
            } catch (Exception e) {
                out.add("<error " + e + ">");
            }
            return out;
        });
    }

    /** Whether the client dispatcher can run "/termism" for the player. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean runs(Session c) {
        return c.onClient(mc -> {
            try {
                Class<?> ccm = Class.forName("net.fabricmc.fabric.impl.command.client.ClientCommandInternals");
                com.mojang.brigadier.CommandDispatcher d = (com.mojang.brigadier.CommandDispatcher) ccm.getMethod("getActiveDispatcher").invoke(null);
                var parse = d.parse("termism", mc.getConnection().getSuggestionsProvider());
                if (parse.getReader().canRead() || parse.getContext().getCommand() == null || !parse.getExceptions().isEmpty()) {
                    return false;
                }
                d.execute(parse);
                return true;
            } catch (Exception e) {
                return false;
            }
        });
    }

    private static void run(Session c) throws Exception {
        boolean old = (Boolean) c.onClient(mc -> Mod.staticCall(CFG, "isEnabled"));
        try {
            // An earlier Termism case may have left its screen open; only a screen opened after the flip counts.
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return Mod.staticCall(CFG, "setEnabled", false);
            });
            c.ctx().waitTicks(2);
            List<String> off = suggest(c);
            c.check(off.stream().noneMatch(x -> x.equals("termism")), "switch OFF but auto-fill still lists termism: " + off);
            c.check(!runs(c), "switch OFF but /termism still ran");
            c.ctx().waitTicks(3);
            c.check(c.onClient(mc -> McCompat.screen(mc) == null || !McCompat.screen(mc).getClass().getName().contains("Termism")),
                    "switch OFF but a Termism screen opened");

            c.onClient(mc -> Mod.staticCall(CFG, "setEnabled", true));
            c.ctx().waitTicks(2); // completion is rebuilt on the next client tick
            List<String> on = suggest(c);
            c.check(on.contains("termism"), "switch ON but auto-fill does not list termism: " + on);
            c.check(runs(c), "switch ON but /termism did not run");
            c.ctx().waitTicks(5);
            c.check(c.onClient(mc -> McCompat.screen(mc) != null && McCompat.screen(mc).getClass().getName().contains("TermismMenuScreen")),
                    "switch ON but /termism did not open the Termism menu");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return Mod.staticCall(CFG, "setEnabled", old);
            });
        }
    }
}
