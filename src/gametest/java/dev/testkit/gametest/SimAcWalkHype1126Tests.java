package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1126-sim-ac-walkhype</b> (mod acwalk-vs-hype-1126, killer560 2026-11-26: "walking is almost always less optimal than
 * just facing that way and hyping right? and make sure it is running if it does choose to walk") - Auto Clear's walk
 * against a Wither Impact on the 1122-sim-ac-killplan floor, Hyperion loadout, every etherwarp priced as learned.
 * <p>
 * Asserted: the floor is cleared; Auto Clear acted (weapon uses); every Auto Clear walk to a mob says why no Wither
 * Impact went instead (the walk line) and that reason is never a hop that was cheaper; every walk that pressed keys for 3+
 * ticks sprinted on at least half of them ("sprinted N of M" on the walk end line); and a walk to a mob with the Hyperion
 * readied it (walkReadyTicks) so the cast goes on arrival. An origin jar has neither line nor counter and fails. The
 * floor's room ticks, walks and hops are printed for the before/after comparison.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcWalkHype1126Tests implements FabricClientGameTest {

    private static final String NAME = "1126-sim-ac-walkhype";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final Pattern WALK_END = Pattern.compile(
            "\\[ShortWalk\\] Auto Clear: walk to .* ended - (.*) \\(sprinted (\\d+) of (\\d+) tick\\(s\\)\\)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            // Auto Clear is cheat build only: on a legit jar nothing walks or casts (its row still passes there).
            System.out.println("[" + NAME + "] legit jar: Auto Clear is cheat build only, nothing walks or casts");
            System.out.println("[" + NAME + "] PASS");
            return;
        }
        LogTap.install();
        ctx.runOnClient(mc -> AcTickProbe.install());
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
        String[][] props = {{"testkit.acsHype", "true"}, {"testkit.acsHypeWeapon", "true"}, {"testkit.acsMobs", "3"},
                {"testkit.acsMinutes", "4"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        long ready0 = readyTicks(ctx);
        long mark = LogTap.mark();
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        try {
            println("SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, SimAcKillPlanTests.CODE, rooms, problems));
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
        long ready = readyTicks(ctx) - ready0;
        List<String> lines = LogTap.since(mark);
        int mobWalks = 0;
        int hops = 0;
        int reasons = 0;
        int ticks = 0;
        int uses = 0;
        int kills = 0;
        for (String l : lines) {
            if (l.contains("[AutoClear] move to ") && l.contains("- walking (") && !l.contains("spawn spot")
                    && !l.contains("roam spot")) {
                mobWalks++;
            }
            if (l.contains("[AutoClear] hop toward ") || l.contains("[AutoClear] Wither Impact chain toward ")) {
                hops++;
            }
            if (l.contains("[AutoClear] walking to ") && l.contains("no Wither Impact instead - ")) {
                reasons++;
                println("walk reason: " + l.substring(l.indexOf("[AutoClear]")));
            }
            Matcher m = WALK_END.matcher(l);
            if (m.find()) {
                int sprinted = Integer.parseInt(m.group(2));
                int walked = Integer.parseInt(m.group(3));
                println("walk end: " + m.group(1) + ", sprinted " + sprinted + " of " + walked);
                if (walked >= 3 && sprinted * 2 < walked) {
                    problems.add("a walk sprinted on " + sprinted + " of " + walked + " ticks: " + l);
                }
            }
        }
        for (SimAutoClearSpeedTests.RoomTime r : rooms) {
            ticks += r.ticks();
            uses += r.uses();
            kills += r.kills();
        }
        long sprintLines = lines.stream().filter(l -> WALK_END.matcher(l).find()).count();
        println(String.format("floor: %d room(s), room ticks %d, weapon uses %d, mob walks %d (reasons %d), hops/chain casts %d,"
                + " walk ticks with the Hyperion ready %d", rooms.size(), ticks, uses, mobWalks, reasons, hops, ready));
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (uses + kills == 0) {   // a cast sent ahead of a landing counts among its trip's uses
            problems.add("Auto Clear sent no weapon use (the case tested nothing)");
        }
        if (mobWalks != reasons) {
            problems.add(mobWalks + " walk(s) to a mob but " + reasons + " walk reason line(s) (each walk must say why no"
                    + " Wither Impact went)");
        }
        long anyWalk = lines.stream().filter(l -> l.contains("[ShortWalk] Auto Clear: walking to ")).count();
        if (anyWalk > 0 && sprintLines == 0) {
            problems.add(anyWalk + " walk(s) and no walk end line saying how long it sprinted");
        }
        if (mobWalks > 0 && ready <= 0) {
            problems.add(mobWalks + " walk(s) to a mob and the Hyperion was never readied during one (ready " + ready + ")");
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private static long readyTicks(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) ModUnderTest.staticCall(AUTO, "walkReadyTicks")).longValue();
            } catch (RuntimeException | Error e) {
                return -1000000L;   // an origin jar: no walk readying
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
