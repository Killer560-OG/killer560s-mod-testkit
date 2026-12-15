package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1213-menu-cmd-off-suggest (mod cmdoff-1213; killer560 12-13: "i did not have the command on yet it still auto filled"):
 * every switch-gated command is absent from auto-fill and unknown to the client dispatcher while off, listed while on, and
 * follows the switch without a rejoin. /calc typed while off is not answered by the mod.
 */
final class CommandOffSuggest1213Cases {

    private CommandOffSuggest1213Cases() {
    }

    /** One switch: the config holding it, its property (getter is/setter set + name) and the roots it gates. */
    private record Row(String config, String property, boolean cheatOnly, String... roots) {
    }

    private static final List<Row> ROWS = List.of(
            new Row("qol.CalculatorConfig", "Enabled", false, "calc"),
            new Row("qol.CalculatorConfig", "Command", false),
            new Row("qol.RemindersConfig", "Enabled", false, "remind"),
            new Row("auction.AuctionConfig", "AhEnabled", false, "ah"),
            new Row("auction.AuctionConfig", "BazaarEnabled", false, "bz"),
            new Row("cringe.CringeConfig", "Enabled", false, "cringe"),
            new Row("denicker.DenickerConfig", "Enabled", false, "denick"),
            new Row("reparty.RepartyConfig", "Enabled", false, "rp", "reparty"),
            new Row("modchat.ModChatConfig", "Enabled", false, "kc"),
            new Row("storagesearch.StorageSearchConfig", "Enabled", false, "search"),
            new Row("lfg.LfgConfig", "Enabled", false, "pf", "partyfinder"),
            new Row("secretwaypoints.SecretWaypointsConfig", "CommunityRoutes", false, "route"),
            new Row("social.FriendsListConfig", "Enabled", false, "fl"),
            new Row("profileviewer.ProfileViewerConfig", "Enabled", false, "pv"),
            new Row("termism.TermismConfig", "Enabled", false, "termism"),
            new Row("screenshotcopy.ScreenshotCopyConfig", "EditorEnabled", false, "k560screenshot"),
            new Row("gfs.LegitGfs", "Enabled", false, "k"),
            new Row("commandshortcuts.CommandShortcutsConfig", "Enabled", false, "f7", "kuudra"),
            new Row("ap3.Ap3Config", "Enabled", true, "ap3"),
            new Row("autoroutes.AutoRoutesConfig", "Enabled", true, "ar", "autoroutes"));

    static void register(Session s) {
        MenuSuite.test(s, "1213-menu-cmd-off-suggest", CommandOffSuggest1213Cases::run);
    }

    private static void run(Session c) throws Exception {
        List<Row> rows = ROWS.stream().filter(r -> !r.cheatOnly() || Mod.isCheat()).toList();
        List<Object> old = new ArrayList<>();
        for (Row r : rows) {
            old.add(c.onClient(mc -> get(r)));
        }
        try {
            all(c, rows, false);
            check(c, rows, false, "switches off from the start");
            all(c, rows, true);
            check(c, rows, true, "switched on in this session");
            // A root the mod shadows still takes Hypixel's arguments while it is the mod's.
            for (String line : List.of("bz Recombobulator 3000", "ah Technoblade")) {
                c.check(c.onClient(mc -> takes(mc, line)), "/" + line + " does not parse while its switch is on");
            }
            all(c, rows, false);
            check(c, rows, false, "switched off again");
        } finally {
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                Object was = old.get(i);
                c.onClient(mc -> set(r, was));
            }
        }
    }

    /** Configs with static accessors and no instance. */
    private static boolean statics(Row r) {
        return r.config().equals("gfs.LegitGfs") || r.config().equals("termism.TermismConfig");
    }

    private static Object get(Row r) {
        String getter = "is" + r.property();
        if (statics(r)) {
            return Mod.staticCall(r.config(), getter);
        }
        // The raw flag where the config has one: isEnabled() also folds in the build and Skyblock gates.
        Object cfg = Mod.cfg(r.config());
        try {
            return Mod.call(cfg, getter + "Raw");
        } catch (AssertionError | RuntimeException e) {
            return Mod.call(cfg, getter);
        }
    }

    private static Object set(Row r, Object value) {
        if (statics(r)) {
            return Mod.staticCall(r.config(), "set" + r.property(), value);
        }
        Mod.set(r.config(), "set" + r.property(), value);
        return null;
    }

    private static void all(Session c, List<Row> rows, boolean on) throws Exception {
        for (Row r : rows) {
            c.onClient(mc -> set(r, on));
        }
        c.ctx().waitTicks(3);
    }

    /** Whether Fabric's client dispatcher reads the whole line. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean takes(net.minecraft.client.Minecraft mc, String line) {
        try {
            Class<?> ccm = Class.forName("net.fabricmc.fabric.impl.command.client.ClientCommandInternals");
            com.mojang.brigadier.CommandDispatcher d =
                    (com.mojang.brigadier.CommandDispatcher) ccm.getMethod("getActiveDispatcher").invoke(null);
            return !d.parse(line, mc.getConnection().getSuggestionsProvider()).getReader().canRead();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void check(Session c, List<Row> rows, boolean on, String when) {
        List<String> suggested = c.onClient(mc -> {
            com.mojang.brigadier.CommandDispatcher d = mc.getConnection().getCommands();
            var parse = d.parse("", mc.getConnection().getSuggestionsProvider());
            List<String> out = new ArrayList<>();
            try {
                ((com.mojang.brigadier.suggestion.Suggestions) d.getCompletionSuggestions(parse)
                        .get(5, java.util.concurrent.TimeUnit.SECONDS)).getList().forEach(x -> out.add(x.getText()));
            } catch (Exception e) {
                out.add("<error " + e + ">");
            }
            return out;
        });
        List<String> wrong = new ArrayList<>();
        for (Row r : rows) {
            for (String root : r.roots()) {
                if (suggested.contains(root) != on) {
                    wrong.add(root);
                }
            }
        }
        c.check(wrong.isEmpty(), when + ": auto-fill " + (on ? "does not list " : "still lists ") + wrong);
        boolean parsed = c.onClient(mc -> takes(mc, "calc 2+2"));
        c.check(parsed == on, when + ": the client dispatcher " + (parsed ? "still takes" : "does not take") + " /calc 2+2");
    }
}
