package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * mod automation-in-mod-screens-1126 (killer560, 2026-11-26: "make sure that everything related to automation keeps working
 * in our custom menus ... for every single feature"). Automation asks {@code util/ModScreens} whether the open screen holds
 * it back; the mod's own screens do not.
 * <ul>
 *   <li>1126-logic-modscreens-all: every Screen class in the jar (nested and anonymous ones too) is a mod screen to the
 *       helper unless it is a container screen, so a screen written tomorrow is covered; every in-game one overrides
 *       {@code isPauseScreen} (the default pauses the singleplayer sim under it); the helper's answers for no screen, the
 *       settings menu and chat.</li>
 *   <li>1126-logic-modscreens-gates: no automation source tests {@code McCompat.screen(..) != null / == null} itself any
 *       more, except the listed reads of the player's own keys and clicks (under any screen vanilla sends those to the
 *       screen, so they stay a raw screen test) and a few container-window waits. Reads the mod source
 *       (TESTKIT_MOD_SOURCE / Machine.modSource()).</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ModScreensLogicTests implements FabricClientGameTest {

    private static final String ALL = "1126-logic-modscreens-all";
    private static final String GATES = "1126-logic-modscreens-gates";
    private static final String HELPER = "com.killer560.hub.util.ModScreens";

    /** Screens only ever shown before a world exists (title screen, login, update notice): pausing does nothing there. */
    private static final List<String> NO_WORLD = List.of("com.killer560.hub.accounts.", "com.killer560.hub.proxy.",
            "com.killer560.hub.autoupdate.", "com.killer560.hub.mainmenu.", "com.killer560.hub.intro.",
            "com.killer560.hub.roomsim.SimMultiplayerScreen", "com.killer560.hub.roomsim.SimSessionEndedScreen");

    /** Automation packages / files whose screen tests must go through ModScreens. */
    private static final List<String> SCOPE = List.of("ap3/", "autoroutes/", "autoclear/", "autosecret/", "autopuzzles/",
            "autosuperboom/", "bloodcamp/", "boss/", "cheatutils/SecretAuraFeature.java", "dungeonextras/", "goldor/",
            "i4sensors/", "lightsdevice/", "terminalaura/", "terminaltrigger/", "thorn/", "witherdragons/", "powdermining/",
            "miningqol/PigeonDrillSwap.java", "leftclickew/", "pathfinding/", "livemap/autoclear/", "zpew/", "blink/",
            "terminatorclicker/", "f7spots/", "fastleap/", "maskinvincibility/", "autodebuff/");

    /** file -> the text of each allowed raw screen test, with why. */
    private static final Map<String, List<String>> ALLOWED = Map.ofEntries(
            Map.entry("ap3/Ap3Executor.java", List.of(
                    "pressed && busy && McCompat.screen(client) == null",            // his key press = takeover (test mode)
                    "if (McCompat.screen(client) != null || client.options == null)", // his leap-gate click
                    "down && !leftWasDown && McCompat.screen(client) == null")),      // his left click
            Map.entry("ap3/Ap3Keybinds.java", List.of("if (McCompat.screen(client) != null || client.player == null")), // his binds
            Map.entry("autoroutes/AutoRoutesKeybinds.java", List.of("if (McCompat.screen(client) != null || client.player == null")),
            Map.entry("autoroutes/MimicKiller.java", List.of("McCompat.screen(client) != null || keysAtStart == null")), // his keys
            Map.entry("autoroutes/RouteExecutor.java", List.of(
                    "McCompat.screen(client) == null ? \"none\"",                     // log text
                    "if (McCompat.screen(client) != null) {",                         // takeSkipClick: his click
                    "McCompat.screen(client) == null ? \"none\"")),
            Map.entry("autoroutes/RouteRecorder.java", List.of("McCompat.screen(client) == null && !AutoRoutesFeature.isEditMode()")), // records HIS actions
            Map.entry("autoclear/AutoClearFeature.java", List.of("boolean screen = McCompat.screen(client) != null;")), // his keys = takeover
            Map.entry("autosecret/AutoSecretFeature.java", List.of("if (McCompat.screen(client) != null) {")), // playerTookOver: his keys
            Map.entry("autosecret/HideWhenLow.java", List.of("if (com.killer560.hub.compat.McCompat.screen(client) != null) {")), // hisClick: his use/attack click
            Map.entry("autopuzzles/AutoTeleportMaze.java", List.of("McCompat.screen(client) != null, visited")), // log text
            Map.entry("dungeonextras/BreakerAuraFeature.java", List.of("McCompat.screen(client) != null || client.player == null")), // pick key
            Map.entry("terminalaura/TerminalAuraFeature.java", List.of("return McCompat.screen(client) == null")), // his movement keys
            Map.entry("pathfinding/PathfindingFeature.java", List.of(
                    "down && !resumeMouseWasDown && McCompat.screen(client) == null",
                    "cfg.getResumeKeyCode() == KeyUtil.NONE || McCompat.screen(client) != null")), // his resume key
            Map.entry("pathfinding/AutoWalker.java", List.of("McCompat.screen(Minecraft.getInstance()) != null")), // onPlayerInput: his key
            Map.entry("zpew/ZeroPingEtherwarp.java", List.of(
                    "client.player == null || com.killer560.hub.compat.McCompat.screen(client) != null", // his deferred clicks
                    "mc.level == null || com.killer560.hub.compat.McCompat.screen(mc) != null")),       // his use key
            Map.entry("blink/BlinkCharge.java", List.of(
                    "armed && movementKeyDown(client) && McCompat.screen(client) == null",
                    "if (movementKeyDown(client) && McCompat.screen(client) == null)",                  // his movement keys
                    "McCompat.screen(client) == null ? \"standing still\"",
                    "McCompat.screen(client) == null ? \"\"")),                                          // log text
            Map.entry("terminatorclicker/TerminatorClickerFeature.java", List.of("|| McCompat.screen(client) != null || player.isDeadOrDying()")), // his held use
            Map.entry("thorn/ThornTriggerbot.java", List.of(
                    "McCompat.screen(client) == null && Islands.physical(client, use)")), // his own use button
            Map.entry("f7spots/StormBowFeature.java", List.of("!player.isUsingItem() || McCompat.screen(client) != null")), // his held bow
            Map.entry("autodebuff/AutoDebuffFeature.java", List.of(
                    "if (McCompat.screen(client) != null) {",                          // the bow's release by hand under any screen
                    "return McCompat.screen(client) == null && Islands.physical(client, key)")), // how he holds his own key
            // vanilla's own bow release (handleKeybinds) runs under no screen at all, so any screen means releasing by hand
            Map.entry("i4sensors/GoldorStun.java", List.of("McCompat.screen(client) != null) {")),
            // Fast Leap / Queue Leap / Auto Mask (killer560 2026-11-26: "no they should close the menus"): the leap and the
            // swap run under the mod's screens; what stays raw is his own keys and clicks, and log text.
            Map.entry("fastleap/FastLeapFeature.java", List.of(
                    "I4LeapFeature.blocksInput() && McCompat.screen(client) == null", // I4 Prevent Inputs holds his keys up
                    "if (McCompat.screen(client) == null) {")),                       // re-sync his keys in the world only
            Map.entry("fastleap/FastLeapInput.java", List.of(
                    "return McCompat.screen(client) == null || LeapManager.leapMenuScreen", // his leap click
                    "if (McCompat.screen(client) != null) {",
                    "if (McCompat.screen(client) != null || !I4LeapFeature.blocksInput()",
                    "return McCompat.screen(client) == null && (LeapManager.blocksInput()")), // his blocked inputs
            Map.entry("fastleap/FastLeapStuckLog.java", List.of("McCompat.screen(client) == null ? \"none\"")), // log text
            Map.entry("fastleap/LeapManager.java", List.of("if (McCompat.screen(Minecraft.getInstance()) == null) {")), // key re-sync
            Map.entry("fastleap/QueueLeap.java", List.of(
                    "client.player == null || McCompat.screen(client) != null || !DungeonState.isInDungeon()", // his right click
                    "LeapManager.awaitingPick() && McCompat.screen(client) == null")),                       // his pick screen
            Map.entry("maskinvincibility/AutoMask.java", List.of(
                    "boolean down = McCompat.screen(client) != null || KeyUtil.isBindDown",
                    "down && !keyWasDown && McCompat.screen(client) == null"))); // his swap key

    private static final Pattern RAW = Pattern.compile("McCompat\\.screen\\([^()]*\\)\\s*[!=]=\\s*null");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        if (!Scenario.skip(ALL)) {
            row(ALL, all(ctx), failed);
        }
        if (!Scenario.skip(GATES)) {
            row(GATES, gates(), failed);
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void row(String name, List<String> problems, List<String> failed) {
        for (String p : problems) {
            System.out.println("[" + name + "] FAIL: " + p);
        }
        boolean pass = problems.isEmpty();
        dev.testkit.harness.Report.caseStarted(name);
        dev.testkit.harness.Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (logic)",
                pass ? "ok" : String.join("; ", problems), List.of(), List.of());
        dev.testkit.harness.SuiteVerdict.finished(name);
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL"));
        if (!pass) {
            failed.add(name);
        }
    }

    private static List<String> all(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        int mod = 0;
        int container = 0;
        for (String fq : allClasses()) {
            if (fq.contains(".mixin.")) {
                continue;
            }
            Class<?> c;
            try {
                c = Class.forName(fq, false, ModScreensLogicTests.class.getClassLoader());
            } catch (Throwable t) {
                continue; // a class that cannot load here (a 26.2-only shim) is no screen anyone opens
            }
            if (!Screen.class.isAssignableFrom(c)) {
                continue;
            }
            boolean said = (Boolean) ModUnderTest.staticCall(HELPER, "isModScreenClass", new Class<?>[]{Class.class},
                    new Object[]{c});
            boolean isContainer = AbstractContainerScreen.class.isAssignableFrom(c);
            if (isContainer) {
                container++;
                if (said) {
                    problems.add(fq + " is a container screen but counts as a mod screen");
                }
                continue;
            }
            mod++;
            if (!said) {
                problems.add(fq + " is not recognized as a mod screen");
            }
            if (!java.lang.reflect.Modifier.isAbstract(c.getModifiers()) && NO_WORLD.stream().noneMatch(fq::startsWith)) {
                try {
                    if (c.getMethod("isPauseScreen").getDeclaringClass() == Screen.class) {
                        problems.add(fq + " pauses the game (no isPauseScreen override): automation in the sim stops under it");
                    }
                } catch (NoSuchMethodException e) {
                    problems.add(fq + ": no isPauseScreen");
                }
            }
        }
        System.out.println("[" + ALL + "] " + mod + " mod screen class(es), " + container + " container screen class(es)");
        if (mod < 60) {
            problems.add("only " + mod + " mod screen classes found: the jar walk did not work");
        }
        // A logic case has no world (setScreen(null) shows the title screen, chat needs a player), so the live gate is
        // asked of classes here; the sim/argrim/ap3 1126 cases open the real screens in a world.
        if (!rule(Mod.cls("gui.ModScreen"))) problems.add("the settings menu holds automation back");
        if (!rule(Mod.cls("livemap.InteractiveMapScreen"))) problems.add("the Interactive Map holds automation back");
        if (rule(net.minecraft.client.gui.screens.ChatScreen.class)) problems.add("chat does not hold automation back");
        if (rule(net.minecraft.client.gui.screens.PauseScreen.class)) problems.add("the pause menu does not hold automation back");
        if (rule(net.minecraft.client.gui.screens.inventory.InventoryScreen.class)) problems.add("the inventory does not hold automation back");
        return problems;
    }

    private static boolean rule(Class<?> c) {
        return (Boolean) ModUnderTest.staticCall(HELPER, "isModScreenClass", new Class<?>[]{Class.class}, new Object[]{c});
    }

    /** Every class (nested and anonymous too) under com.killer560.hub in the loaded mod jar. */
    private static List<String> allClasses() {
        TreeSet<String> out = new TreeSet<>();
        var mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        for (Path root : mod.getRootPaths()) {
            Path base = root.resolve("com/killer560/hub");
            if (!Files.isDirectory(base)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(base)) {
                walk.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    out.add(rel.substring(0, rel.length() - ".class".length()).replace('/', '.'));
                });
            } catch (Exception e) {
                throw new AssertionError("could not list the mod jar: " + e, e);
            }
        }
        return new ArrayList<>(out);
    }

    private static List<String> gates() {
        List<String> problems = new ArrayList<>();
        Path src = Machine.modSource();
        if (src == null || !Files.isDirectory(src.resolve("src/main/java/com/killer560/hub"))) {
            problems.add("no mod source (set TESTKIT_MOD_SOURCE): " + src);
            return problems;
        }
        Path hub = src.resolve("src/main/java/com/killer560/hub");
        Path helper = hub.resolve("util/ModScreens.java");
        if (!Files.isRegularFile(helper)) {
            problems.add("the mod has no util/ModScreens.java");
            return problems;
        }
        int scanned = 0;
        int helperUses = 0;
        try (Stream<Path> walk = Files.walk(hub)) {
            for (Path p : (Iterable<Path>) walk.filter(x -> x.toString().endsWith(".java"))::iterator) {
                String rel = hub.relativize(p).toString().replace('\\', '/');
                if (rel.contains("/mixin/") || SCOPE.stream().noneMatch(rel::startsWith)) {
                    continue;
                }
                scanned++;
                List<String> allowed = new ArrayList<>(ALLOWED.getOrDefault(rel, List.of()));
                List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    helperUses += line.contains("ModScreens.") ? 1 : 0;
                    Matcher m = RAW.matcher(line);
                    while (m.find()) {
                        String hit = allowed.stream().filter(line::contains).findFirst().orElse(null);
                        if (hit == null) {
                            problems.add(rel + ":" + (i + 1) + " tests the screen itself: " + line.trim());
                        }
                    }
                }
            }
        } catch (java.io.IOException e) {
            problems.add("reading the source threw " + e);
        }
        System.out.println("[" + GATES + "] " + scanned + " automation source file(s), " + helperUses + " ModScreens use(s)");
        if (scanned < 50 || helperUses < 40) {
            problems.add("the scan read too little (" + scanned + " files, " + helperUses + " helper uses)");
        }
        return problems;
    }
}
