package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1129-sim-acboth (mod ac-weapon-both-1129, killer560 11-29: a Clear Weapon option for both, "it can choose whatever it
 * thinks is best for the scenario"). The fixed sim F7 of 1124-sim-ac-presneak with an AOTV, a Spirit Sceptre and a
 * Hyperion in the hotbar and Clear Weapon Both. Asserts the floor cleared (every room line cleared), Both chose per mob
 * ({@code AutoClearFeature.weaponNow} says so), it chose the bat at least {@link #MIN_BATS} times and kept the Hyperion
 * at least once ({@code bothBats} / {@code bothHyperion}), and uses of BOTH weapons went out (the RightClick log's
 * {@code with BAT_WAND} / {@code with HYPERION} lines). Prints the room ticks for the A/B against the single weapons
 * (1020-sim-ac-speed with -PacsWeapon=HYPERION|SPIRIT_SCEPTRE|BOTH on the six floors). An origin jar has no BOTH: FAIL.
 * Its own PASS row on a legit jar (Auto Clear refuses to start there).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcBoth1129Tests implements FabricClientGameTest {

    private static final String NAME = "1129-sim-acboth";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final int MIN_BATS = 3;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            boolean busy = ctx.computeOnClient(mc -> {
                ModUnderTest.staticCall(AUTO, "start");
                return (Boolean) ModUnderTest.staticCall(AUTO, "isBusy");
            });
            if (busy) {
                throw new AssertionError("legit jar: Auto Clear started");
            }
            println("legit jar: Auto Clear is cheat-only and did not start, nothing to judge");
            println("PASS");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        String[][] props = {{"testkit.acsHype", "true"}, {"testkit.acsWeapon", "BOTH"}, {"testkit.acsMobs", "3"},
                {"testkit.acsMinutes", "4"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        int bats0 = count(ctx, "bothBats");
        int kept0 = count(ctx, "bothHyperion");
        long m = LogTap.mark();
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        String now = "?";
        try {
            println("SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, SimAcPreSneakTests.CODE, rooms, problems));
            now = ctx.computeOnClient(mc -> {
                try {
                    return String.valueOf(ModUnderTest.staticCall(AUTO, "weaponNow"));
                } catch (RuntimeException | Error e) {
                    return "none (" + e + ")";
                }
            });
        } finally {
            SimAutoClearSpeedTests.leave(ctx);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        int bats = count(ctx, "bothBats") - bats0;
        int kept = count(ctx, "bothHyperion") - kept0;
        int sceptreUses = 0;
        int hypeUses = 0;
        int refused = 0;
        for (String l : LogTap.since(m)) {
            sceptreUses += l.contains("[RightClick] use seq") && l.contains("with BAT_WAND") ? 1 : 0;
            hypeUses += l.contains("[RightClick] use seq") && l.contains("with HYPERION") ? 1 : 0;
            refused += l.contains("[AutoClear] Both for") && l.contains("its hop was refused") ? 1 : 0;
        }
        int total = rooms.stream().mapToInt(SimAutoClearSpeedTests.RoomTime::ticks).sum();
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        println("RESULT room ticks " + total + " over " + rooms.size() + " rooms, not cleared " + notCleared + "; Both chose the"
                + " bat " + bats + " time(s) and kept the Hyperion " + kept + " (refused hops among them " + refused
                + "); uses on the wire: Spirit Sceptre " + sceptreUses + ", Hyperion " + hypeUses + "; weapon now " + now);
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (!now.contains("choosing")) {
            problems.add("Both was not choosing per mob with both weapons in the hotbar: " + now);
        }
        if (bats0 < 0 || bats < MIN_BATS) {
            problems.add("Both chose the bat " + bats + " time(s), want at least " + MIN_BATS + " (the choice never acted)");
        }
        if (kept < 1) {
            problems.add("Both never kept the Hyperion with a bat in reach (" + kept + ")");
        }
        if (sceptreUses < 1 || hypeUses < 1) {
            problems.add("uses on the wire: Spirit Sceptre " + sceptreUses + ", Hyperion " + hypeUses + " - want both weapons used");
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private static int count(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, method);
            } catch (RuntimeException | Error e) {
                return -1;
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
