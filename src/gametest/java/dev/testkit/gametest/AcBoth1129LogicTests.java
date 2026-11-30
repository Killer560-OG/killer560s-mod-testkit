package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1129-logic-acboth (mod ac-weapon-both-1129): Auto Clear's Clear Weapon "Both" chooser, {@code autoclear/WeaponChoice}.
 * Rows: a close group goes to the Hyperion; a far single mob a trusted bat one-taps goes to the Spirit Sceptre; a mob
 * whose hop the server refused goes to the Sceptre as soon as the bat beats the trip; with only one of the two in the
 * hotbar Both is that one; a bat that wins by less than the margin does not take the hand off the Hyperion (no thrash);
 * Clear Weapon Hyperion keeps its old strictly-cheaper rule; and the value BOTH survives a save and a load, with the
 * default still the Hyperion. Runs on a legit jar too (the class is in both).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class AcBoth1129LogicTests implements FabricClientGameTest {
    private static final String NAME = "1129-logic-acboth";
    private static final String CHOICE = "com.killer560.hub.autoclear.WeaponChoice";
    private static final String CFG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final int NONE = Integer.MAX_VALUE;

    private static Object weapon(String name) {
        return ModUnderTest.enumValue(CFG + "$Weapon", name);
    }

    private static String base(String setting, boolean hyperion, boolean sceptre) {
        Object w = weapon(setting);
        return String.valueOf(ModUnderTest.staticCall(CHOICE, "base", new Class<?>[]{w.getClass(), boolean.class,
                boolean.class}, new Object[]{w, hyperion, sceptre}));
    }

    private static boolean chooses(String setting, boolean hyperion, boolean sceptre) {
        Object w = weapon(setting);
        return (Boolean) ModUnderTest.staticCall(CHOICE, "chooses", new Class<?>[]{w.getClass(), boolean.class,
                boolean.class}, new Object[]{w, hyperion, sceptre});
    }

    private static int batCost(int flight, int launch, boolean inHand, boolean trusted, boolean othersLeft, int nextWork) {
        return (Integer) ModUnderTest.staticCall(CHOICE, "batCost", new Class<?>[]{int.class, int.class, boolean.class,
                boolean.class, boolean.class, int.class}, new Object[]{flight, launch, inHand, trusted, othersLeft, nextWork});
    }

    private static boolean batWins(boolean choosing, int bat, int tripKill, int hops, int group, boolean refused) {
        return (Boolean) ModUnderTest.staticCall(CHOICE, "batWins", new Class<?>[]{boolean.class, int.class, int.class,
                int.class, int.class, boolean.class}, new Object[]{choosing, bat, tripKill, hops, group, refused});
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                int margin;
                try {
                    margin = Class.forName(CHOICE).getField("SWAP_MARGIN_TICKS").getInt(null);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("no WeaponChoice.SWAP_MARGIN_TICKS: " + e);
                }
                if (margin < 1 || margin > 4) {
                    problems.add("the swap margin is " + margin + " ticks, want a small one (1 to 4)");
                }
                // close group: a trip of 6 ticks plus the cast reaches three mobs; a bat of 2 ticks still loses
                if (batWins(true, 2, 8, NONE, 3, false)) {
                    problems.add("close group: a bat was chosen for a mob whose Hyperion block reaches 3 mobs");
                }
                // far single one-tap mob: flight 12, trusted with others left, the next mob's work covers 8 of it
                int trusted = batCost(12, 2, false, true, true, 8);
                if (trusted != 5) {
                    problems.add("a trusted 12-tick bat with 8 ticks of next work should cost 4 + a swap = 5, got " + trusted);
                }
                if (!batWins(true, trusted, 8, NONE, 1, false)) {
                    problems.add("far single one-tap mob: the Hyperion's 8-tick trip was kept over a 5-tick bat");
                }
                // the same bat not trusted (or the last mob) costs its whole flight and loses
                int whole = batCost(12, 2, false, false, true, 8);
                int last = batCost(12, 2, false, true, false, 8);
                if (whole != 13 || last != 13 || batWins(true, whole, 8, NONE, 1, false)) {
                    problems.add("an untrusted or last-mob 12-tick bat should cost 13 and lose to an 8-tick trip, got "
                            + whole + " / " + last);
                }
                // a trusted bat never costs under its launch
                if (batCost(3, 2, true, true, true, 8) != 2) {
                    problems.add("a trusted bat in hand should never cost under its launch (2), got "
                            + batCost(3, 2, true, true, true, 8));
                }
                // refused hop: the hop is gone, the trip is 8; a 7-tick bat is inside the margin but goes anyway
                if (!batWins(true, 7, 8, NONE, 1, true)) {
                    problems.add("refused hop: a 7-tick bat lost to the 8-tick trip");
                }
                if (batWins(true, 8, 8, NONE, 1, true)) {
                    problems.add("refused hop: a bat no cheaper than the trip was chosen");
                }
                // margin, no thrash: one tick cheaper keeps the Hyperion, the margin itself switches
                if (batWins(true, 8 - margin + 1, 8, NONE, 1, false)) {
                    problems.add("margin: a bat only " + (margin - 1) + " tick(s) cheaper took the hand off the Hyperion");
                }
                if (!batWins(true, 8 - margin, 8, NONE, 1, false)) {
                    problems.add("margin: a bat " + margin + " ticks cheaper was not chosen");
                }
                // a cheap hop keeps the Hyperion even when the trip is dear
                if (batWins(true, 5, 14, 6, 1, false)) {
                    problems.add("a 5-tick bat was chosen over a 6-tick hop (inside the margin)");
                }
                // Clear Weapon Hyperion (not choosing): the old rule, strictly cheaper than both, group or not
                if (!batWins(false, 7, 8, NONE, 3, false) || batWins(false, 8, 8, NONE, 1, false)) {
                    problems.add("Clear Weapon Hyperion's old rule changed (strictly cheaper than the trip and the hops)");
                }
                // only one weapon present: Both is that one and does not choose
                if (!"HYPERION".equals(base("BOTH", true, false)) || chooses("BOTH", true, false)) {
                    problems.add("Both with only a Hyperion should be the Hyperion: " + base("BOTH", true, false));
                }
                if (!"SPIRIT_SCEPTRE".equals(base("BOTH", false, true)) || chooses("BOTH", false, true)) {
                    problems.add("Both with only a Spirit Sceptre should be the Sceptre: " + base("BOTH", false, true));
                }
                if (!"HYPERION".equals(base("BOTH", true, true)) || !chooses("BOTH", true, true)) {
                    problems.add("Both with both should plan for the Hyperion and choose per mob");
                }
                if (!"SPIRIT_SCEPTRE".equals(base("SPIRIT_SCEPTRE", true, true)) || chooses("SPIRIT_SCEPTRE", true, true)
                        || !"HYPERION".equals(base("HYPERION", false, true)) || chooses("HYPERION", true, true)) {
                    problems.add("a single-weapon setting must stay itself whatever is in the hotbar");
                }
                // the value is saved and loaded; the label reads Both
                Object cfg = ModUnderTest.config(CFG);
                Object before = ModUnderTest.call(cfg, "getWeapon", new Class<?>[]{}, new Object[]{});
                Object both = weapon("BOTH");
                try {
                    if (!"Both".equals(String.valueOf(ModUnderTest.call(both, "label", new Class<?>[]{}, new Object[]{})))) {
                        problems.add("the value's label is not \"Both\"");
                    }
                    ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{both.getClass()}, new Object[]{both});
                    ModUnderTest.call(cfg, "save", new Class<?>[]{}, new Object[]{});
                    ModUnderTest.staticCall(CFG, "load");
                    Object read = ModUnderTest.call(ModUnderTest.config(CFG), "getWeapon", new Class<?>[]{}, new Object[]{});
                    if (!"BOTH".equals(String.valueOf(read))) {
                        problems.add("BOTH was saved and read back as " + read);
                    }
                } finally {
                    Object now = ModUnderTest.config(CFG);
                    ModUnderTest.call(now, "setWeapon", new Class<?>[]{before.getClass()}, new Object[]{before});
                    ModUnderTest.call(now, "save", new Class<?>[]{}, new Object[]{});
                }
            } catch (RuntimeException | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
