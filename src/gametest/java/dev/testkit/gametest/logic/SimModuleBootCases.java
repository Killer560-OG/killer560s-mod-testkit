package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

/**
 * 1206-nosim-boot (mod sim-1206): a jar without the Dungeon Sim module (mod build {@code -Pmodules=legacy}: core, the
 * libraries and legacy) boots to the title screen with no missing class, has no sim class, shows no "Dungeon Sim" title
 * button and no Sim Settings card, the sim hooks answer "no sim", and every menu tab builds (a menu search reads them all).
 * SKIP on any jar that carries the sim or lacks legacy.
 */
final class SimModuleBootCases {

    static final String NAME = "1206-nosim-boot";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint");

    private SimModuleBootCases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        java.util.Set<String> ids;
        try {
            ids = json(mod, "killer560smod/installed-modules.json").getAsJsonObject("modules").keySet();
        } catch (Exception | AssertionError e) {
            Scenario.skipped(NAME, "needs a jar assembled without the sim (mod build -Pmodules=legacy)");
            return;
        }
        if (!Mod.has("dungeon.SimHooks") || ids.contains("sim") || !ids.contains("autoclear") && !ids.contains("legacy")) {
            Scenario.skipped(NAME, "needs a jar assembled without the sim (mod build -Pmodules=autoclear)");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> {
            ctx.waitTicks(60);
            c.check("the title screen is up after 60 ticks", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen));
            for (String cls : List.of("roomsim/SimState", "roomsim/SimModule", "bosssim/BossSim", "gui/tab/SimSettingsTab")) {
                c.check("the jar has no " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isEmpty());
            }
            for (String cls : List.of("roomsim/RoomLibrary", "dungeon/SimHooks", "dungeon/DashModel", "dungeon/P3Gates")) {
                c.check("the jar has " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isPresent());
            }
            c.eq("Modules.present(sim)", false, Mod.staticCall("modules.Modules", "present", "sim"));
            String hooks = ctx.computeOnClient(mc -> Mod.staticCall("dungeon.SimHooks", "installed") + " "
                    + Mod.staticCall("dungeon.SimHooks", "isActive") + " " + Mod.staticCall("dungeon.SimHooks", "canAct", mc)
                    + " " + Mod.staticCall("secrets.DungeonState", "simActive") + " " + Mod.staticCall("dungeon.SimHooks", "roomState", "Zz Room")
                    + " " + Mod.staticCall("dungeon.SimHooks", "dispatchCommand", "next") + " " + Mod.staticCall("dungeon.SimHooks", "openMenu", (Object) null));
            c.eq("the sim hooks answer no sim (installed, active, can act, DungeonState, room state, a sim command, its menu)",
                    "false false false false -1 false null", hooks);
            String buttons = ctx.computeOnClient(mc -> {
                StringBuilder sb = new StringBuilder();
                for (var w : McCompat.screen(mc).children()) {
                    if (w instanceof AbstractWidget a && a.visible) {
                        sb.append(a.getMessage().getString()).append('|');
                    }
                }
                return sb.toString();
            });
            c.check("the title screen has no Dungeon Sim button", !buttons.contains("Dungeon Sim"), buttons);
            c.check("the title screen still has the mod's settings row", buttons.contains("Mod Settings") || buttons.contains("Multiplayer"), buttons);
            String menu = ctx.computeOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Object> leaves = (List<Object>) Mod.staticCall("gui.ModScreen", "allLeaves");
                int sim = 0;
                for (Object t : leaves) {
                    if (t.getClass().getSimpleName().equals("SimSettingsTab")) sim++;
                }
                Predicate<Object> none = t -> false;
                List<?> hits = (List<?>) Mod.staticCall("gui.MenuSearch", "search", "sim", leaves, none);
                List<?> hits2 = (List<?>) Mod.staticCall("gui.MenuSearch", "search", "dungeon breaker", leaves, none);
                return leaves.size() + " leaves, sim tabs " + sim + ", hits " + hits.size() + "/" + hits2.size();
            });
            c.check("every menu tab builds, none is Sim Settings, and a search over all of them answers",
                    menu.contains("sim tabs 0") && !menu.startsWith("0 "), menu);
            List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
            List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
            c.check("no missing class and no mixin failure in the log", bad.isEmpty(),
                    bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
            c.note("no-sim jar " + new java.util.TreeSet<>(ids) + ": " + menu);
        });
    }

    private static JsonObject json(ModContainer mod, String path) throws Exception {
        Path p = mod.findPath(path).orElseThrow(() -> new AssertionError("the jar has no " + path));
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
