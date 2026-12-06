package dev.testkit.gametest.logic;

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
 * 1205-core-only-boot (mod modsplit-build-1205): a jar the mod's assembler built from the core module alone
 * (mod build {@code -Pmodules=core}) boots to the title screen: the jar really has no feature class, its
 * fabric.mod.json lists only mixin configs it carries, and the log shows the mod's start with no missing class and no
 * mixin failure. SKIP on every jar that carries the legacy module, so a normal run shows a SKIP row.
 */
final class CoreOnlyBootCases {

    static final String NAME = "1205-core-only-boot";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint");

    private CoreOnlyBootCases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack") || (Boolean) Mod.staticCall("modules.Modules", "installed", "legacy")) {
            Scenario.skipped(NAME, "needs a jar assembled from the core module alone (mod build -Pmodules=core)");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> boot(ctx, c));
    }

    private static void boot(ClientGameTestContext ctx, LogicCase c) throws Exception {
        ctx.waitTicks(60);
        String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
        c.check("the title screen is up after 60 ticks", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen), screen);

        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        c.check("the jar has core's classes", mod.findPath("com/killer560/hub/util/ActionGate.class").isPresent());
        c.check("the jar has no feature class", mod.findPath("com/killer560/hub/roomsim/RoomLibrary.class").isEmpty()
                && mod.findPath("com/killer560/hub/livemap/LiveMapFeature.class").isEmpty());
        JsonObject installed = json(mod, "killer560smod/installed-modules.json");
        c.eq("installed-modules.json lists core alone", "[core]", String.valueOf(installed.getAsJsonObject("modules").keySet()));
        c.check("installed-modules.json says the jar is not full", !installed.get("full").getAsBoolean());
        c.eq("Modules.present(\"legacy\")", false, Mod.staticCall("modules.Modules", "present", "legacy"));

        List<String> missing = new ArrayList<>();
        int configs = 0;
        for (JsonElement e : json(mod, "fabric.mod.json").getAsJsonArray("mixins")) {
            configs++;
            if (mod.findPath(e.getAsString()).isEmpty()) {
                missing.add(e.getAsString());
            }
        }
        c.check("fabric.mod.json lists mixin configs, all of them in the jar", configs > 0 && missing.isEmpty(),
                configs + " listed, missing " + missing);

        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        c.check("the mod logged its start", log.stream().anyMatch(l -> l.contains("Killer560's Mod starting")));
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class and no mixin failure in the log", bad.isEmpty(),
                bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note("core-only jar: " + configs + " mixin configs, " + log.size() + " log lines");
    }

    private static JsonObject json(ModContainer mod, String path) throws Exception {
        Path p = mod.findPath(path).orElseThrow(() -> new AssertionError("the jar has no " + path));
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
