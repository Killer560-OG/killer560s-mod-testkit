package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1206-module-alone: a jar assembled from core plus chosen feature modules (mod build {@code -Pmodules=core,<id>}) boots to
 * the title screen with no missing class or mixin failure, every installed module's entry class is in the jar and
 * registered, and the module's menu cards are built (a core plus legacy jar has none of the three). The core and legacy classes that name an optional module, and the
 * pause screen with its mixins, load in whatever jar this is; without legacy core's hover table, profile reload and bug
 * report file list still run. The jar then joins a singleplayer world, walks its input and packet mixins for two seconds
 * with a server teleport in it, and loads its window library when it has one. SKIP on a full jar and on a core-only jar.
 * 1210-modules-forced-cosmetics (mod ms1210-forcecosmetics): every jar built from a pick of modules, core alone included,
 * carries Player Cosmetics, registered and with its menu cards. SKIP on a full jar.
 */
final class ModuleAloneCases {

    static final String NAME = "1206-module-alone";
    static final String FORCED_NAME = "1210-modules-forced-cosmetics";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint", "unreadable");

    /** Classes outside a module that name it: each must load in a jar without that module. */
    private static final List<String> NAMES_A_MODULE = List.of("com.killer560.hub.mainmenu.MainMenuTitleLayout",
            "com.killer560.hub.kitcheck.KitCheckFeature", "com.killer560.hub.gui.tab.DisplayOptionsTab",
            "net.minecraft.client.gui.screens.PauseScreen");

    private ModuleAloneCases() {
    }

    static void run(ClientGameTestContext ctx) {
        forcedCosmetics(ctx);
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack")) {
            Scenario.skipped(NAME, "needs a jar with the module assembler");
            return;
        }
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        JsonObject installed;
        try {
            installed = json(mod, "killer560smod/installed-modules.json");
        } catch (Exception e) {
            Scenario.skipped(NAME, "no installed-modules.json");
            return;
        }
        List<String> ids = new ArrayList<>(installed.getAsJsonObject("modules").keySet());
        ids.removeAll(List.of("core", "legacy"));
        // Libraries have no entry class, except lib-auto from ms1210-final on.
        boolean libAutoEntry = mod.findPath("com/killer560/hub/autodebuff/LibAutoModule.class").isPresent();
        ids.removeIf(id -> id.startsWith("lib-") && !(libAutoEntry && id.equals("lib-auto")));
        var mods = installed.getAsJsonObject("modules");
        if (installed.get("full").getAsBoolean() || mods.size() < 2 || ids.isEmpty() && !mods.has("legacy")) {
            Scenario.skipped(NAME, "needs a jar built with -Pmodules=<ids> that is more than core");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> boot(ctx, c, mod, ids));
    }

    private static void forcedCosmetics(ClientGameTestContext ctx) {
        if (Scenario.skip(FORCED_NAME)) {
            return;
        }
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        JsonObject installed;
        try {
            installed = json(mod, "killer560smod/installed-modules.json");
        } catch (Exception | AssertionError e) {
            Scenario.skipped(FORCED_NAME, "no installed-modules.json");
            return;
        }
        if (installed.get("full").getAsBoolean()) {
            Scenario.skipped(FORCED_NAME, "needs a jar built with -Pmodules=<ids>");
            return;
        }
        LogicCase.runOffClient(ctx, FORCED_NAME, c -> {
            ctx.waitTicks(60);
            c.check("the title screen is up", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen));
            JsonObject mods = installed.getAsJsonObject("modules");
            c.check("installed-modules.json lists cosmetics", mods.has("cosmetics"), String.valueOf(mods.keySet()));
            c.check("the jar has Player Cosmetics' entry class",
                    mod.findPath("com/killer560/hub/supporters/CosmeticsModule.class").isPresent());
            c.eq("Modules.present(cosmetics)", true, Mod.staticCall("modules.Modules", "present", "cosmetics"));
            int cards = ctx.computeOnClient(mc -> ((List<?>) Mod.staticCall("modules.Modules", "cards", "Cosmetics")).size());
            c.check("the Cosmetics category has cards", cards > 0, cards + " cards");
            List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
            List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
            c.check("no missing class or mixin failure in the log", bad.isEmpty(),
                    bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        });
    }

    private static void boot(ClientGameTestContext ctx, LogicCase c, ModContainer mod, List<String> ids) throws Exception {
        ctx.waitTicks(60);
        c.check("the title screen is up", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen));
        JsonArray entries = json(mod, "fabric.mod.json").getAsJsonObject("entrypoints").getAsJsonArray("killer560smod:module");
        if (entries == null) {
            entries = new JsonArray();
        }
        c.check("one module entrypoint per installed feature module", entries.size() == ids.size(),
                ids + " vs " + entries);
        int cards = 0;
        for (JsonElement e : entries) {
            String cls = e.getAsString().replace('.', '/') + ".class";
            c.check("entry class in the jar: " + e.getAsString(), mod.findPath(cls).isPresent());
        }
        for (String id : ids) {
            c.eq("Modules.present(" + id + ")", true, Mod.staticCall("modules.Modules", "present", id));
        }
        for (String cat : List.of("Dungeons", "Mining", "Foraging", "HUD", "Chat", "Items", "Social", "Cosmetics", "Misc")) {
            String category = cat;
            cards += ctx.computeOnClient(mc -> ((List<?>) Mod.staticCall("modules.Modules", "cards", category)).size());
        }
        c.check("the modules contributed menu cards", ids.isEmpty() || cards > 0, cards + " cards");
        int loaded = 0;
        for (String name : NAMES_A_MODULE) {
            if (name.startsWith("net.") || mod.findPath(name.replace('.', '/') + ".class").isPresent()) {
                loaded++;
                String why = ctx.computeOnClient(mc -> threw(() -> Class.forName(name)));
                c.check(name + " loads in this jar", why == null, why);
            }
        }
        c.check("at least the pause screen was loaded", loaded > 0);
        if (!(Boolean) Mod.staticCall("modules.Modules", "present", "legacy")) {
            String hover = ctx.computeOnClient(mc -> threw(() -> Mod.staticCall("gui.SettingTooltips", "key", "Zoom Key")));
            c.check("core's hover table loads without legacy", hover == null, hover);
            String reload = ctx.computeOnClient(mc -> threw(() -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs")));
            c.check("a profile's config reload runs without legacy", reload == null, reload);
            String report = ctx.computeOnClient(mc -> threw(() -> Mod.staticCall("bugreport.BugReportFeature", "addContent",
                    new java.util.LinkedHashMap<String, String>())));
            c.check("the bug report's content list runs without legacy", report == null, report);
        }
        world(ctx, c);
        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class, mixin failure or unreadable menu.json in the log", bad.isEmpty(),
                bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note("modules " + ids + ": " + cards + " cards, " + log.size() + " log lines");
    }

    private static void world(ClientGameTestContext ctx, LogicCase c) {
        if (Mod.has("util.Win32")) {
            Object why = ctx.computeOnClient(mc -> Mod.staticCall("util.Win32", "ensureLoaded"));
            c.check("the window library loads", why == null, String.valueOf(why));
        }
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            double from = ctx.computeOnClient(mc -> mc.player.getY());
            world.getServer().runCommand("execute as @a at @s run tp @s ~ ~40 ~");
            ctx.waitTicks(5);
            double to = ctx.computeOnClient(mc -> mc.player.getY());
            c.check("the server's teleport arrived", to > from + 20, "y " + from + " -> " + to);
            ctx.waitTicks(20);
            int ticks = ctx.computeOnClient(mc -> mc.player.tickCount);
            c.check("the player ticked in the world", ticks > 20, ticks + " ticks");
        }
    }

    private interface Step {
        void run() throws Throwable;
    }

    /** Null when the step ran, else what it threw (with its first cause). */
    private static String threw(Step step) {
        try {
            step.run();
            return null;
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return t.getClass().getSimpleName() + " <- " + root;
        }
    }

    private static JsonObject json(ModContainer mod, String path) throws Exception {
        Path p = mod.findPath(path).orElseThrow(() -> new AssertionError("the jar has no " + path));
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
