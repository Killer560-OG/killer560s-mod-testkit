package dev.testkit.gametest.logic;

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
import java.util.ArrayList;
import java.util.List;

/**
 * 1206-module-alone (mod modsplit-leaves-b-1206): a jar of core plus feature modules and no legacy (mod build
 * {@code -Pmodules=core,<ids>}) boots to the title screen, every installed feature module answers
 * {@code Modules.present}, the cards the modules add build their widgets without an error, and the log has no missing
 * class or mixin failure. SKIP on a full jar and on a core-only one.
 */
final class ModuleAloneCases {

    static final String NAME = "1206-module-alone";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint");
    private static final List<String> CATEGORIES = List.of("Dungeons", "Mining", "Foraging", "HUD", "Chat", "Items",
            "Social", "Cosmetics", "Misc");

    private ModuleAloneCases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack") || (Boolean) Mod.staticCall("modules.Modules", "installed", "legacy")) {
            Scenario.skipped(NAME, "needs a jar assembled without legacy (mod build -Pmodules=core,<ids>)");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> boot(ctx, c));
    }

    private static void boot(ClientGameTestContext ctx, LogicCase c) throws Exception {
        ctx.waitTicks(60);
        c.check("the title screen is up after 60 ticks", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen));
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        JsonObject installed = JsonParser.parseString(Files.readString(mod.findPath("killer560smod/installed-modules.json")
                .orElseThrow(() -> new AssertionError("no installed-modules.json")), StandardCharsets.UTF_8)).getAsJsonObject();
        List<String> ids = new ArrayList<>(installed.getAsJsonObject("modules").keySet());
        ids.remove("core");
        c.check("the jar is not full and carries feature modules besides core", !installed.get("full").getAsBoolean() && !ids.isEmpty(),
                String.valueOf(ids));
        for (String id : ids) {
            c.eq("Modules.present(" + id + ")", true, Mod.staticCall("modules.Modules", "present", id));
        }

        // The cards are built on the client thread, as the menu does.
        int[] built = {0};
        List<String> broken = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String cat : CATEGORIES) {
                for (Object tab : (List<?>) Mod.staticCall("modules.Modules", "cards", cat)) {
                    try {
                        List<?> widgets = (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 400, (Runnable) () -> { });
                        built[0] += widgets.isEmpty() ? 0 : 1;
                    } catch (Throwable t) {
                        broken.add(tab.getClass().getSimpleName() + ": " + t);
                    }
                }
            }
        });
        c.check("every card the modules add builds its widgets", broken.isEmpty() && built[0] > 0,
                built[0] + " built, broken " + broken);

        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class and no mixin failure in the log", bad.isEmpty(),
                bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note("module-alone jar: " + ids + ", " + built[0] + " cards built");
    }
}
