package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 1202-logic-interopcheck (mod interopcheck-1202): two Party Interop pieces that went stale against the mods they read.
 * (1) Devonian's party hash is the lowercase hex SHA-256 of the sorted member UUIDs joined by "," (Party.kt since
 * 2026-09-01), not the int sum of hashCode(); the vectors are computed outside Java with Java's signed UUID order.
 * (2) LocalModBridge reads NoammAddons' {@code ScoreTracker} (it was {@code ScoreCalculation} before 1.3.x): a stand-in
 * object of that name (this source set) must reach PartyInteropState as mimic, bat (getBatCount above 0), not prince,
 * and the secrets, crypts and deaths counters.
 * (3) The same for Odin's {@code DungeonUtils}, whose bat getter is a count on 26.2 and a boolean on 26.3: the stand-in
 * returns the count, and it must still set the bat flag. Both stand-ins stay out of a run with -PextraMods.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class InteropCheck1202LogicTests implements FabricClientGameTest {
    private static final String NAME = "1202-logic-interopcheck";
    private static final String CODEC = "com.killer560.hub.bridge.DevonianCodec";
    private static final String LMB = "com.killer560.hub.interop.LocalModBridge";
    private static final String STATE = "com.killer560.hub.interop.PartyInteropState";

    private static final String A = "f47ac10b-58cc-4372-a567-0e02b2c3d479";
    private static final String B = "123e4567-e89b-42d3-a456-426614174000";
    private static final String C = "9b2e5c1a-3d4f-4a6b-8c7d-1e2f3a4b5c6d";
    private static final String D = "0a1b2c3d-4e5f-4a7b-8c9d-0e1f2a3b4c5d";

    private static String hash(String... ids) {
        List<UUID> members = new ArrayList<>();
        for (String id : ids) {
            members.add(UUID.fromString(id));
        }
        Object got = ModUnderTest.staticCall(CODEC, "partyHash", new Class<?>[]{java.util.Collection.class}, new Object[]{members});
        return String.valueOf(got);
    }

    private static void eq(List<String> problems, String what, Object want, Object got) {
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            problems.add(what + ": wanted " + want + " got " + got);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        eq(problems, "3 members", "c87ae532e0d90d73b4e6558502dea6030b09a5aa6df13b1319a25398f6334c1e", hash(A, B, C));
        eq(problems, "3 members, other order", "c87ae532e0d90d73b4e6558502dea6030b09a5aa6df13b1319a25398f6334c1e", hash(C, A, B));
        eq(problems, "2 members", "b3cb6ef3f560892388b33d2c1dc019996d0c84a503e6ed73939872345f8305cd", hash(A, B));
        eq(problems, "4 members", "daca7df6b53fbb784ba34321f9caaad468c269ba12e48fafc9a490a921bd6952", hash(D, B, A, C));
        eq(problems, "party frame", "Party[b3cb6ef3f560892388b33d2c1dc019996d0c84a503e6ed73939872345f8305cd]",
                ModUnderTest.staticCall(CODEC, "party", new Class<?>[]{String.class},
                        new Object[]{"b3cb6ef3f560892388b33d2c1dc019996d0c84a503e6ed73939872345f8305cd"}));

        Class<?> flagType;
        try {
            flagType = Class.forName(STATE + "$Flag");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
        ModUnderTest.staticCall(STATE, "reset");
        ModUnderTest.staticCall(LMB, "pollOdin", new Class<?>[0], new Object[0]);
        for (String[] w : new String[][]{{"MIMIC_KILLED", "false"}, {"BAT_KILLED", "true"}, {"PRINCE_KILLED", "true"}, {"BLOOD_DONE", "false"}}) {
            eq(problems, "Odin flag " + w[0], w[1], ModUnderTest.staticCall(STATE, "flag", new Class<?>[]{flagType},
                    new Object[]{ModUnderTest.enumValue(STATE + "$Flag", w[0])}));
        }
        ModUnderTest.staticCall(STATE, "reset");
        ModUnderTest.staticCall(LMB, "pollNoammAddons", new Class<?>[]{boolean.class}, new Object[]{false});
        for (String[] w : new String[][]{{"MIMIC_KILLED", "true"}, {"BAT_KILLED", "true"}, {"PRINCE_KILLED", "false"}}) {
            eq(problems, "flag " + w[0], w[1], ModUnderTest.staticCall(STATE, "flag", new Class<?>[]{flagType},
                    new Object[]{ModUnderTest.enumValue(STATE + "$Flag", w[0])}));
        }
        Class<?> counterType;
        try {
            counterType = Class.forName(STATE + "$Counter");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
        for (Object[] w : new Object[][]{{"SECRETS_FOUND", 17}, {"CRYPTS", 5}, {"DEATHS", 1}}) {
            Object fact = ModUnderTest.staticCall(STATE, "counterFact", new Class<?>[]{counterType},
                    new Object[]{ModUnderTest.enumValue(STATE + "$Counter", (String) w[0])});
            Object value = null;
            if (fact != null) {
                try {
                    value = fact.getClass().getMethod("value").invoke(fact);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
            eq(problems, "counter " + w[0], w[1], value);
        }
        ModUnderTest.staticCall(STATE, "reset");
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
