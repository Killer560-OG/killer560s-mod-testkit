package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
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
 * registered, and the module's menu cards are built. SKIP on a full jar and on a core-only jar.
 */
final class ModuleAloneCases {

    static final String NAME = "1206-module-alone";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint", "unreadable");

    private ModuleAloneCases() {
    }

    static void run(ClientGameTestContext ctx) {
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
        ids.removeIf(id -> id.startsWith("lib-")); // libraries have no entry class
        if (installed.get("full").getAsBoolean() || ids.isEmpty()) {
            Scenario.skipped(NAME, "needs a jar built with -Pmodules=core,<feature module ids>");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> boot(ctx, c, mod, ids));
    }

    private static void boot(ClientGameTestContext ctx, LogicCase c, ModContainer mod, List<String> ids) throws Exception {
        ctx.waitTicks(60);
        c.check("the title screen is up", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen));
        JsonArray entries = json(mod, "fabric.mod.json").getAsJsonObject("entrypoints").getAsJsonArray("killer560smod:module");
        c.check("one module entrypoint per installed feature module", entries != null && entries.size() == ids.size(),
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
        c.check("the modules contributed menu cards", cards > 0, cards + " cards");
        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class, mixin failure or unreadable menu.json in the log", bad.isEmpty(),
                bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note("modules " + ids + ": " + cards + " cards, " + log.size() + " log lines");
    }

    private static JsonObject json(ModContainer mod, String path) throws Exception {
        Path p = mod.findPath(path).orElseThrow(() -> new AssertionError("the jar has no " + path));
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
