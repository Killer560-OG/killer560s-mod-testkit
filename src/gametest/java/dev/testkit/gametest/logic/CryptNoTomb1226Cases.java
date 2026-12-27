package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Map;

/**
 * 1226-logic-autocrypt-notomb (mod crypt-trip-noop-1225; his 11:42 AM run of 2026-12-25 picked Withermancer's tomb three times in three
 * ticks): a crypt trip that got to its room and opened no tomb is not offered again; one that failed on the way is, once.
 */
final class CryptNoTomb1226Cases {
    private static final String CRYPT = "autosecret.AutoCrypt";
    private static final String PILOT = "autosecret.Autopilot";
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String ROOM = "Withermancer";

    private CryptNoTomb1226Cases() {
    }

    @SuppressWarnings("unchecked")
    static void noTomb(LogicCase c) throws Exception {
        Mod.staticCall(CRYPT, "reset");
        Map<BlockPos, Object> known = (Map<BlockPos, Object>) Mod.field(CRYPT, "KNOWN");
        try {
            BlockPos at = new BlockPos(1, 70, 1);
            var site = Mod.cls(CRYPT + "$Site").getDeclaredConstructors()[0];
            site.setAccessible(true);
            known.put(at, site.newInstance(tomb(at), ROOM));
            c.check("a known tomb is offered", offered(), "not offered");
            trip(true);
            c.check("a trip that failed on the way leaves a second try", offered(), "not offered");
            Mod.staticCall(CRYPT, "tried", ROOM, -1);
            trip(false);
            c.check("one that got there and opened nothing is not picked again", !offered(), "still offered");
            BlockPos later = new BlockPos(5, 70, 5);
            var add = Mod.cls(CRYPT).getDeclaredMethod("add", List.class, String.class);
            add.setAccessible(true);
            add.invoke(null, List.of(tomb(at)), ROOM);
            c.check("the same tomb seen again changes nothing", !offered(), "offered");
            add.invoke(null, List.of(tomb(later)), ROOM);
            c.check("a tomb not known before is worth a trip", offered(), "not offered");
        } finally {
            known.clear();
            Mod.staticCall(CRYPT, "reset");
            Mod.setField(PILOT, "current", null);
            Mod.setField(PILOT, "currentFailed", false);
        }
    }

    private static Object tomb(BlockPos at) throws Exception {
        return Mod.cls("secretwaypoints.CryptScanner$Found").getDeclaredConstructors()[0].newInstance(
                Mod.enumValue("secretwaypoints.CryptScanner$Type", "CRYPT"), at, List.of(at), at.getX(), 70, at.getZ(), at.getX(), 70, at.getZ());
    }

    /** What the Autopilot does as a trip begins (the mark is new: a jar without it repeats the trip) and as it is over. */
    private static void trip(boolean failed) throws Exception {
        Mod.staticCall(CRYPT, "tried", ROOM, 1);
        for (var m : Mod.cls(CRYPT).getDeclaredMethods()) {
            if (m.getName().equals("nothingOpened")) {
                m.setAccessible(true);
                m.invoke(null, ROOM, true);
            }
        }
        Mod.setField(PILOT, "current", Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "CRYPT"), ROOM, 1.0, 2.0, false, -1));
        Mod.setField(PILOT, "currentStartMs", System.currentTimeMillis());
        Mod.setField(PILOT, "currentFailed", failed);
        Mod.staticCall(PILOT, "closeCurrent");
    }

    private static boolean offered() {
        return ((Map<?, ?>) Mod.staticCall(CRYPT, "rooms")).containsKey(ROOM);
    }
}
