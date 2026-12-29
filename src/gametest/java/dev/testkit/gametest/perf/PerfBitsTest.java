package dev.testkit.gametest.perf;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 95-perf-bits: the mod's {@code util/FeatureBits} follow every gated switch (fps-idle-2-1016, 2026-10-16). ~1 min, only
 * when named. Fails on main (no FeatureBits) and on any branch that gates a listener without a row here.
 *
 * <p>For every bit: the switch off -> bit off, on -> bit on, both through the config's own setter; a {@code load()}
 * (what a profile apply does) -> bit equals the loaded switch; the switch restored. Then the safety net: a switch set
 * BEHIND the setter's back (reflection on the field) must be found by the skip re-check within a few seconds of frames,
 * with the ERROR line that names it, and the bit turned on - so a forgotten {@code changed()} is loud, not silent.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PerfBitsTest implements FabricClientGameTest {

    private static final String NAME = "95-perf-bits";
    /** The longest the safety net may take to ask a skipped gate again. */
    private static final int MAX_RECHECK_TICKS = 600;
    private static final String BITS = "util.FeatureBits";

    /** bit name -> config class (under com.killer560.hub.), setter, raw getter. Add a row with every gated listener. */
    static final Map<String, String[]> GATED = new LinkedHashMap<>();

    static {
        for (String s : new String[]{"Beams", "Blaze", "Boulder", "IceFill", "IcePath", "Quiz", "TeleportMaze", "TicTacToe",
                "Water", "Weirdos"}) {
            GATED.put(s + " Solver render", new String[]{"puzzlesolvers." + s + "SolverConfig", "setEnabled", "isEnabledRaw"});
            GATED.put(s + " Solver tick", new String[]{"puzzlesolvers." + s + "SolverConfig", "setEnabled", "isEnabledRaw"});
        }
        GATED.put("Livid Solver tick", new String[]{"boss.LividSolverConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Livid Solver render", new String[]{"boss.LividSolverConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("P4 Platform render", new String[]{"p4platform.P4PlatformHighlightConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Waypoint Routes render", new String[]{"routes.WaypointRoutesConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Pathfinding render", new String[]{"pathfinding.PathfindingConfig", "setEnabled", "isEnabledRaw"});
        // fps-idle-2 batch 3
        GATED.put("Ability Keybinds tick", new String[]{"abilitykeybinds.AbilityKeybindsConfig", "setEnabled", "isEnabledRaw"});
        // "Class Selection Overlay tick" removed with the overlay (mod doc-small-1101).
        GATED.put("Experiments Profit Tracker tick", new String[]{"experiments.ExperimentsConfig", "setProfitTrackerEnabled",
                "isProfitTrackerEnabledRaw"});
        GATED.put("Leap Counter tick", new String[]{"leapcounter.LeapCounterConfig", "setEnabled", "getEnabledRaw"});
        GATED.put("Pet Wheel tick", new String[]{"petwheel.PetWheelConfig", "setEnabled", "isEnabled"});
        GATED.put("Quiver Display tick", new String[]{"quiver.QuiverDisplayConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Storage Search tick", new String[]{"storagesearch.StorageSearchConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Arrow Align render", new String[]{"arrowalign.ArrowAlignConfig", "setSolverEnabled", "isSolverEnabledRaw"});
        // several switches: "a|b|c" setters and getters; OR unless the row ends with "and"
        GATED.put("P3 Nav render", new String[]{"p3nav.P3NavConfig", "setGateHighlight|setTerminalEsp|setDeviceEsp",
                "getGateHighlightRaw|getTerminalEspRaw|getDeviceEspRaw"});
        GATED.put("Simon Says tick", new String[]{"simonsays.SimonSaysConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Simon Says render", new String[]{"simonsays.SimonSaysConfig", "setEnabled|setSolverEnabled",
                "isEnabledRaw|isSolverEnabledRaw", "and"});
        GATED.put("Mage Beam render", new String[]{"dungeonextras.DungeonExtrasConfig", "setMageBeamEnabled",
                "isMageBeamEnabledRaw"});
        // fps-idle-3-1016 batch A
        GATED.put("AP3 render", new String[]{"ap3.Ap3Config", "setEnabled", "isEnabledRaw"});
        GATED.put("AP3 tickStart", new String[]{"ap3.Ap3Config", "setEnabled", "isEnabledRaw"});
        GATED.put("Door Keys render", new String[]{"doorkeys.DoorKeysConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Door Keys tick", new String[]{"doorkeys.DoorKeysConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Etherwarp Waypoints render", new String[]{"etherwarp.EtherwarpWaypointsConfig", "setHighlightBlocks",
                "isHighlightBlocksRaw"});
        GATED.put("King Relics render", new String[]{"witherdragons.WitherDragonsConfig", "setRelicsEnabled|setRelicHighlight",
                "isRelicsEnabledRaw|isRelicHighlightRaw", "and"});
        GATED.put("Wither Dragons render", new String[]{"witherdragons.WitherDragonsConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Teammates render", new String[]{"teammates.TeammatesConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Teammates tick", new String[]{"teammates.TeammatesConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Blood Camp overlay render", new String[]{"bloodcamp.BloodCampConfig", "setEnabled|setShowOverlay",
                "isEnabledRaw|isShowOverlayRaw", "and"});
        GATED.put("Last Breath Helper render", new String[]{"f7spots.LastBreathHelperConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Wither Aim Spots render", new String[]{"f7spots.WitherAimSpotsConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Standing Spots render", new String[]{"f7spots.StandingSpotsConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Maxor Crystals render", new String[]{"maxor.MaxorConfig", "setHighlight", "getHighlightRaw"});
        GATED.put("Auto Routes keybinds tick", new String[]{"autoroutes.AutoRoutesConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Auto Routes render", new String[]{"autoroutes.AutoRoutesConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Inventory HUD tick", new String[]{"inventoryhud.InventoryHudConfig", "setEnabled", "isEnabledRaw"});
        // batch 4
        GATED.put("Posmsg render",new String[]{"posmsg.PosmsgConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Trail render", new String[]{"trail.RibbonTrailConfig", "setEnabled|trail.TrailConfig#setEnabled",
                "isEnabledRaw|trail.TrailConfig#isEnabledRaw"});
        GATED.put("Fingerprint Scramble", new String[]{"privacy.Fingerprint@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Arrow Poison", new String[]{"arrowpoison.ArrowPoison@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Storm Bow tick", new String[]{"f7spots.WitherAimSpotsConfig", "setStormBow", "getStormBowRaw"});
        GATED.put("Maxor Aggro Sphere render", new String[]{"maxor.MaxorConfig", "setAggroSphere", "getAggroSphereRaw"});
        GATED.put("Boss Health tick", new String[]{"bosshealth.BossHealthConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Relic Look frame", new String[]{"witherdragons.RelicHelpersConfig", "setLookEnabled", "isLookEnabledRaw"});
        GATED.put("Reminders tick", new String[]{"qol.RemindersConfig", "setEnabled", "isEnabled"});
        GATED.put("Lag Cost", new String[]{"lagcost.LagCost@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Item Pickup Log tick", new String[]{"qol.PickupLogConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Gyro Overlay render", new String[]{"gyrooverlay.GyroOverlayConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Auto Livid tick", new String[]{"boss.LividSolverConfig", "setAutoM5", "getAutoM5Raw"});
        GATED.put("Ender Nodes", new String[]{"endernodes.EnderNodes@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Rune Disabler", new String[]{"runedisabler.RuneDisabler@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Auto Superboom", new String[]{"autosuperboom.AutoSuperboomConfig", "setEnabled", "isEnabledRaw"});
        GATED.put("Auto Melody's Harp", new String[]{"islands.AutoHarpFeature@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Harp Repeat", new String[]{"islands.AutoHarpFeature@CFG", "setEnabled", "isEnabledRaw"});
        GATED.put("Melody's Harp Helper", new String[]{"islands.HarpHelperFeature@CFG", "setEnabled", "isEnabledRaw"});
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        List<String> failures = new ArrayList<>();
        List<String> report = new ArrayList<>();
        ctx.waitTicks(20);
        try {
            failures.addAll(ctx.computeOnClient(mc -> followSetters(report)));
            try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
                ctx.waitTicks(60);
                failures.addAll(safetyNet(ctx, report));
            }
        } catch (AssertionError | RuntimeException e) {
            failures.add("threw: " + e);
        }
        for (String line : report) {
            System.out.println("[" + NAME + "] " + line);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError("[" + NAME + "] " + failures.size() + " failure(s):\n  " + String.join("\n  ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** Bits of cheat-only features: a legit jar never registers them. */
    static final java.util.Set<String> CHEAT_ONLY = java.util.Set.of("Auto Routes keybinds tick", "Auto Melody's Harp", "Harp Repeat");

    private static boolean cheatBuild() {
        try {
            return Class.forName("com.killer560.hub.BuildVariant").getField("CHEAT_FEATURES_ENABLED").getBoolean(null);
        } catch (ReflectiveOperationException e) {
            return true;
        }
    }

    /** "other.Config#method" names a method of another config; a bare method is the row's own config's. */
    private static String cls(String rowClass, String token) {
        int h = token.indexOf('#');
        return h < 0 ? rowClass : token.substring(0, h);
    }

    /** "Class@FIELD" is a config object held in a static field, a bare class one with getInstance(). */
    private static Object cfg(String name) {
        int at = name.indexOf('@');
        return at < 0 ? Mod.cfg(name) : Mod.field(name.substring(0, at), name.substring(at + 1));
    }

    private static String meth(String token) {
        int h = token.indexOf('#');
        return h < 0 ? token : token.substring(h + 1);
    }

    private static Map<String, Boolean> snapshot() {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (String line : ((String) Mod.staticCall(BITS, "snapshot")).split("\n")) {
            int eq = line.lastIndexOf('=');
            if (eq > 0) {
                m.put(line.substring(0, eq), Boolean.parseBoolean(line.substring(eq + 1)));
            }
        }
        return m;
    }

    /** Client thread. */
    private static List<String> followSetters(List<String> report) {
        List<String> failures = new ArrayList<>();
        Map<String, Boolean> bits = snapshot();
        report.add(bits.size() + " bit(s): " + bits.keySet());
        if (bits.isEmpty()) {
            failures.add("no FeatureBits registered - nothing is gated");
            return failures;
        }
        for (String name : bits.keySet()) {
            if (!GATED.containsKey(name)) {
                failures.add("bit '" + name + "' has no row in 95-perf-bits (add its config, setter and raw getter)");
            }
        }
        for (Map.Entry<String, String[]> e : GATED.entrySet()) {
            String name = e.getKey();
            if (!bits.containsKey(name)) {
                if (CHEAT_ONLY.contains(name) && !cheatBuild()) {
                    report.add("bit '" + name + "' belongs to a cheat-only feature: not registered in this legit jar, as it should");
                    continue;
                }
                if (name.equals("Waypoint Routes render") && dev.testkit.gametest.mod.Mod.removedFor20()) {
                    report.add("bit '" + name + "' is on the Remove-for-2.0 list: not registered");
                    continue;
                }
                failures.add("bit '" + name + "' is not registered");
                continue;
            }
            String[] c = e.getValue();
            String[] setters = c[1].split("\\|");
            String[] getters = c[2].split("\\|");
            boolean and = c.length > 3 && c[3].equals("and");
            boolean[] was = new boolean[setters.length];
            for (int i = 0; i < setters.length; i++) {
                was[i] = (Boolean) Mod.call(cfg(cls(c[0], getters[i])), meth(getters[i]));
            }
            try {
                for (int i = 0; i < setters.length; i++) {
                    // every switch off but this one (OR) / every switch on but this one (AND)
                    for (int j = 0; j < setters.length; j++) {
                        Mod.call(cfg(cls(c[0], setters[j])), meth(setters[j]), and);
                    }
                    Mod.call(cfg(cls(c[0], setters[i])), meth(setters[i]), !and);
                    boolean one = snapshot().get(name);
                    Mod.call(cfg(cls(c[0], setters[i])), meth(setters[i]), and);
                    boolean other = snapshot().get(name);
                    // OR: only i on -> true, all off -> false.  AND: all on but i -> false, all on -> true.
                    boolean wantOne = !and;
                    boolean wantOther = and;
                    if (one != wantOne || other != wantOther) {
                        failures.add(name + ": " + setters[i] + " -> bit " + one + " / " + other + " (want " + wantOne
                                + " / " + wantOther + ")");
                    }
                }
                // A profile apply reloads the config from disk: the bit must follow whatever was loaded.
                java.util.Set<String> classes = new java.util.LinkedHashSet<>();
                for (String g : getters) {
                    classes.add(cls(c[0], g));
                }
                for (String k : classes) {
                    if (k.contains("@")) {
                        Mod.call(cfg(k), "load");
                    } else {
                        Mod.staticCall(k, "load");
                    }
                }
                boolean fileValue = and;
                for (String g : getters) {
                    boolean v = (Boolean) Mod.call(cfg(cls(c[0], g)), meth(g));
                    fileValue = and ? fileValue && v : fileValue || v;
                }
                boolean afterLoad = snapshot().get(name);
                if (afterLoad != fileValue) {
                    failures.add(name + ": after load() the switches give " + fileValue + " but the bit is " + afterLoad);
                }
            } finally {
                for (int i = 0; i < setters.length; i++) {
                    Mod.call(cfg(cls(c[0], setters[i])), meth(setters[i]), was[i]);
                }
            }
        }
        report.add("setters and load() checked for " + GATED.size() + " bit(s)");
        return failures;
    }

    /** A switch flipped on behind the setter must be caught by the skip re-check (ERROR + bit on). */
    private static List<String> safetyNet(ClientGameTestContext ctx, List<String> report) {
        List<String> failures = new ArrayList<>();
        String name = "Beams Solver render";
        String cls = "puzzlesolvers.BeamsSolverConfig";
        long mark = LogTap.mark();
        boolean was = ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.cfg(cls), "isEnabledRaw"));
        ctx.runOnClient(mc -> {
            Mod.call(Mod.cfg(cls), "setEnabled", false);
            snapshot(); // refreshed: off
            setField(Mod.cfg(cls), "enabled", true); // behind the setter's back
        });
        // The gate is asked again on every 64th skipped frame, and a loaded client may draw far less than a frame a tick.
        int ticks = 0;
        boolean bit = false;
        while (!bit && ticks < MAX_RECHECK_TICKS) {
            ctx.waitTicks(5);
            ticks += 5;
            // the live bit WITHOUT a refresh: FeatureBits.ON[id]
            bit = ctx.computeOnClient(mc -> Boolean.parseBoolean(currentWithoutRefresh(name)));
        }
        List<String> errors = LogTap.modErrorsSince(mark);
        boolean named = errors.stream().anyMatch(l -> l.contains("FeatureBits") && l.contains(name));
        report.add("safety net: field set behind the setter -> bit " + bit + " after " + ticks + " ticks, ERROR naming it: " + named);
        if (!bit || !named) {
            failures.add("a switch set without FeatureBits.changed() was not caught by the re-check (bit " + bit
                    + ", ERROR line " + named + ")");
        }
        ctx.runOnClient(mc -> Mod.call(Mod.cfg(cls), "setEnabled", was));
        return failures;
    }

    private static String currentWithoutRefresh(String name) {
        try {
            Class<?> c = Mod.cls(BITS);
            Field on = c.getDeclaredField("ON");
            Field names = c.getDeclaredField("names");
            on.setAccessible(true);
            names.setAccessible(true);
            boolean[] bits = (boolean[]) on.get(null);
            String[] ns = (String[]) names.get(null);
            for (int i = 0; i < ns.length; i++) {
                if (name.equals(ns[i])) {
                    return Boolean.toString(bits[i]);
                }
            }
            return "missing";
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void setField(Object target, String field, boolean v) {
        try {
            Class<?> k = target.getClass();
            while (k.getSuperclass() != null && java.util.Arrays.stream(k.getDeclaredFields()).noneMatch(x -> x.getName().equals(field))) {
                k = k.getSuperclass();
            }
            Field f = k.getDeclaredField(field);
            f.setAccessible(true);
            f.setBoolean(target, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
