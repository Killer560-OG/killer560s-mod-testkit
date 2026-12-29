package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 1112-boss-ap3trace (ap3finder-1112): the ground truth the offline AP3 route finder's model is checked against. Reads
 * {@code killer560s-mod-logs/ap3finder-1112/<KM_TRACE_DIR, default tr>/jobs.txt}; each line is one job, run from a fresh
 * S2 boss start at speed 600:
 * <ul>
 *   <li>{@code dump NAME [dig] [box x1,y1,z1,x2,y2,z2] [sec S1]}: every non-air block's collision boxes in the region (default EE3's) to NAME.world (after the dig).</li>
 *   <li>{@code route NAME [dig] [strafe 0|1]}: runs NAME.json with AP3 (Lever Aura on at 4.5, Breaker modeled from
 *   NAME.picks as in 1110-boss-ap3brute) and records every tick to NAME.trace.</li>
 *   <li>{@code inputs NAME [dig]}: AP3 off, replays NAME.in (line 1 "start x y z yaw pitch", then one "keys yaw pitch" a tick,
 *   keys from wasdjcr: j jump, c sneak, r sprint, - none) and records every tick to NAME.trace.</li>
 * </ul>
 * dig names a file of x,y,z lines set to air right after the start (blocks he dug by hand). A trace line is
 * "T t x y z vx vy vz G|A yRotO xRotO xxa zza keys sprinting hcol low high" with the state AFTER tick t and the inputs the
 * tick moved with; "S" is the state before tick 0; "BREAK t x,y,z..." and "BOOM t" are events.
 */
final class SimAp3Trace1112 {
    static final String NAME = "1112-boss-ap3trace";
    /**
     * s4-outcore-pauses-1203: his live S4 alone (Blink pairs, real Breaker Aura) from a tp to the start, and from where the
     * sim's own S4 start puts him once he stands there. The second replaces "-y116", which turned AP3 on at y 116 in the air:
     * no jar ever ran the route from there (a charge froze him mid-fall and the release had no AP3 walk to steer: "AP3 has
     * nothing more to drive"), and it is no start he has. killer560 12-02 8 PM: the S4 sim start stands on the ground, not in
     * the air (s4start-ground-1202); S3-BRIEF S4: "start 54.5,115.0625,50.5 on the ground".
     */
    static final String S4BLINK = "1203-sim-s4-blink", S4BLINKSPOT = "1203-sim-s4-blink-spot", S4ALIGNIN = "1204-sim-s4-alignin", S4PHASE = "1204-sim-s4-phasewait", S4NODESONLY = "1205-sim-s4-nodesonly", S4TERMWALK = "1205-sim-s4-termwalk", S4BEGUN = "1205-sim-s4-phase-begun", S4NOWAIT = "1206-sim-s4-nowait", S4LEVERS = "1206-sim-s4-nowait-levers", S4NOROT = "1206-sim-s4-nowait-norotate", S4WAIT197 = "1208-sim-s4-197-wait";
    static boolean noRotate;
    private static final java.util.regex.Pattern PAUSED = java.util.regex.Pattern.compile("charge SHOT paused ([0-9]+) ms");

    private static volatile int phaseTicks, phaseAfter = 50;
    private static boolean phaseInstalled;
    private static volatile long phaseMark;
    private static volatile int sneakPhase;
    private static boolean sneakInstalled;
    private static volatile long sneakMark;

    /**
     * 1204-sim-maxor-crystalalign (ap3-maxor-align-1204): his Maxor route from the P1 start to the right crystal (Fast Align
     * #32 here, #248 in his file), then the crystal-wait Run #34 (#288) and the old second Fast Align #35 (#289) 1.5 blocks
     * east. His 12-04 12:08 PM run: the look-ahead read #32's first keys as a walk into #35's box, queued #35 ahead of #34,
     * and the moment #32 stopped him #35 walked him over and dropped #34 ("Run #34 dropped: crossed on the way into align
     * #35"), so the crystal wait never held. Fixed: no look-ahead while an align drives.
     */
    static final String MAXORALIGN = "1204-sim-maxor-crystalalign";

    static void runMaxorAlign(ClientGameTestContext ctx, List<String> f) throws Exception {
        Files.createDirectories(DIR);
        for (String e : new String[]{"json", "picks"}) {
            try (java.io.InputStream in = SimAp3Trace1112.class.getResourceAsStream("/testkit-fixtures/sim-maxor/maxoralign." + (e.equals("json") ? "route.txt" : e))) {
                if (in == null) {
                    f.add("fixture maxoralign." + e + " is missing from the testkit jar");
                    return;
                }
                Files.copy(in, DIR.resolve("maxoralign1204." + e), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        long mark = LogTap.mark();
        realBreaker = realBurst = true;
        try {
            route(ctx, f, "route maxoralign1204 sec P1 start 73.5,221,14.5,0,0 maxt 120 miny 200 strafe 1".split(" "));
        } finally {
            breakerOff(ctx);
            realBreaker = realBurst = false;
        }
        List<String> log = LogTap.since(mark);
        boolean landed = log.stream().anyMatch(l -> l.contains("Fast Align #32: on its point"));
        boolean dropped = log.stream().anyMatch(l -> l.contains("#34 dropped: crossed on the way into align #35"));
        boolean held = log.stream().anyMatch(l -> l.contains("crystal gate: Run #34 holds"));
        boolean early = false; // #35 began while #34 had not yet reached its crystal gate
        for (String l : log) {
            if (l.contains("crystal gate: Run #34 holds")) {
                break;
            }
            early |= l.contains("[AP3] Fast Align #35:");
        }
        System.out.println("[" + MAXORALIGN + "] landed " + landed + ", Run #34 dropped " + dropped + ", gate held " + held + ", #35 before the gate " + early);
        SimBossTests.expect(f, "route 2 reached the crystal spot (Fast Align #32 on its point)", landed, true);
        SimBossTests.expect(f, "the crystal-wait Run #34 is not dropped by Fast Align #35", dropped, false);
        SimBossTests.expect(f, "the crystal wait holds him on the crystal spot (no crystals in the sim)", held, true);
        SimBossTests.expect(f, "Fast Align #35 does not walk him off before the crystal wait", early, false);
    }

    /** The three numbers after {@code key} in a log line ("(x, y, z)"). */
    private static double[] xyz(String l, String key) {
        int a = l.indexOf(key), z = a < 0 ? -1 : l.indexOf(')', a);
        if (z < 0) {
            return null;
        }
        String[] p = l.substring(a + key.length(), z).split(",");
        return new double[]{Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim())};
    }

    private static void section(int s) {
        ModUnderTest.staticCall("com.killer560.hub.leveraura.P3SectionTracker", "setSection", new Class<?>[]{int.class}, new Object[]{s});
    }

    /** The auras {@link #begin} switched on: left on, Secret Aura aims through every later case's walk. */
    static void aurasOff(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object cu = ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig");
            Object la = ModUnderTest.config("com.killer560.hub.leveraura.LeverAuraConfig");
            for (String s : new String[]{"setSecretAuraEnabled", "setAuraLevers", "setAuraBossLevers", "setAuraNoRotate"}) {
                ModUnderTest.set(cu, s, false);
            }
            ModUnderTest.set(la, "setSectionLevers", false);
            ModUnderTest.set(la, "setSectionLeversEarly", false);
        });
    }

    static void runS4Blink(ClientGameTestContext ctx, List<String> f, String name, String start) throws Exception {
        boolean alignIn = name.equals(S4ALIGNIN); // s4lava-1204: he warps in at his live landing; its Fast Align crosses the jump node's box
        // zeeks's sim (ping 0): his wall Run holds for the phase, so the first shot lands him on the terminal and a slow Melody opens there.
        // begun: S4 has begun when he starts (as the sim does it), so the phase Run on his live 12-05 route must not hold at all.
        boolean termWalk = name.equals(S4TERMWALK), begun = name.equals(S4BEGUN), nodesOnly = name.equals(S4NODESONLY), wall = name.equals(S4PHASE) || nodesOnly, nowait = name.equals(S4NOWAIT), wait197 = name.equals(S4WAIT197), phase = wall || termWalk || nowait || wait197;
        // His no-wait S4 nodes with S3 already done (his own arrival): both levers go before the leap, with the aura turning and with No Rotate.
        boolean done = name.equals(S4LEVERS) || name.equals(S4NOROT);
        Files.createDirectories(DIR);
        for (String e : new String[]{"json", "picks"}) {
            try (java.io.InputStream in = SimAp3Trace1112.class.getResourceAsStream("/testkit-fixtures/sim-s4/" + (done && e.equals("json") ? "s4live." : nowait && e.equals("json") ? "s4nowait." : (begun || wait197) && e.equals("json") ? "s4now." : phase || begun || done ? "s4phase." : "s4blink.") + (e.equals("json") ? "route.txt" : e))) {
                if (in == null) {
                    f.add("fixture s4blink." + e + " is missing from the testkit jar");
                    return;
                }
                Files.copy(in, DIR.resolve("s4blink1203." + e), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (nodesOnly) {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.blink.BlinkConfig"), "setChargeNodesOnly", true);
            });
        }
        long mark = LogTap.mark();
        if (phase) {
            // The sim starts with S4 begun, where the phase Run does not wait: the tracker is held at S3 until the gate has
            // held its time, then S3 is finished for him.
            phaseMark = mark;
            phaseTicks = 0;
            phaseAfter = termWalk ? 20 : wait197 ? 60 : 100; // his gate held about a second; the wall wait is a long one
            ctx.runOnClient(mc -> {
                if (!phaseInstalled) {
                    phaseInstalled = true;
                    net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(m -> {
                        if (phaseTicks < 0) {
                            return;
                        }
                        if (phaseTicks == 0 && Integer.valueOf(4).equals(ModUnderTest.staticCall("com.killer560.hub.leveraura.P3SectionTracker", "section"))) {
                            section(3);
                        }
                        if (phaseTicks > 0 || LogTap.since(phaseMark).stream().anyMatch(l -> l.contains("phase gate:") && l.contains("holds for"))) {
                            if (++phaseTicks > phaseAfter) {
                                phaseTicks = -1;
                                section(4);
                            }
                        }
                    });
                }
            });
        }
        realBreaker = realBurst = verify = s4Alone = true;
        noRotate = done; // AP3 routes assume Secret Aura No Rotate: a turning aura waits out a held walk and misses the lever
        verifyTrace = "s4blink1203";
        s4Ping = !termWalk; // his 40 ms ping, put on in route() once begin() has the connection
        if (alignIn) {
            // His sneak, held from the etherwarp onto the node until the tick after the charge began (his logger 12-04 02:13:33:
            // keys [sneak] through tick 6146, the charge's first tick; released at 6147). The tick before a frozen charge was
            // crouched, so the shot's first tick went at sneak speed (0.25 a tick against 0.78).
            ctx.runOnClient(mc -> {
                if (!sneakInstalled) {
                    sneakInstalled = true;
                    net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(m -> {
                        if (sneakPhase == 1) {
                            m.options.keyShift.setDown(true);
                            // The charge on his landing node (on the ground), not one the warp-in may start in the air first.
                            if (LogTap.since(sneakMark).stream().anyMatch(l -> l.contains("charge started - banking") && l.contains("on the ground"))) {
                                sneakPhase = 2; // the charge began this tick with the sneak held: let go now, as he did
                                m.options.keyShift.setDown(false);
                            }
                        }
                    });
                }
            });
            sneakMark = LogTap.mark();
            sneakPhase = 1;
        }
        try {
            route(ctx, f, ("route s4blink1203 sec S4 start " + start + (alignIn ? " enter 1" : "") + " levers 84,121,34/86,128,46 term " + (termWalk ? "MELODY" : "PANES") + " miny 90 maxt " + (phase ? "450" : "330")).split(" "));
        } finally {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
            breakerOff(ctx);
            phaseTicks = -1;
            if (nodesOnly) {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.blink.BlinkConfig"), "setChargeNodesOnly", false)); // also after the standing check: its last pass is OFF
            }
            verifyTrace = null;
            realBreaker = realBurst = verify = s4Alone = s4Ping = false;
            aurasOff(ctx);
            if (noRotate) {
                noRotate = false;
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.cheatutils.CheatUtilsConfig", "getInstance"),
                        "setAuraNoRotate", new Class<?>[]{boolean.class}, new Object[]{false}));
            }
            boolean held = sneakPhase == 2;
            sneakPhase = 0;
            ctx.runOnClient(mc -> mc.options.keyShift.setDown(false));
            if (alignIn) {
                SimBossTests.expect(f, "his sneak was held into the charge's first tick (the case acted)", held, true);
            }
        }
        List<String> log = LogTap.since(mark);
        long released = log.stream().filter(l -> l.contains("[AP3] blinkrelease #") && l.contains(": fired ")).count();
        int worst = 0;
        for (String l : log) {
            java.util.regex.Matcher m = PAUSED.matcher(l);
            if (m.find()) {
                worst = Math.max(worst, Integer.parseInt(m.group(1)));
            }
        }
        System.out.println("[" + name + "] releases fired " + released + ", longest shot pause " + worst + " ms");
        SimBossTests.expect(f, "both S4 Blink releases fired", released >= (wall ? 1 : 2), true);
        if (done) {
            // s4termbank-1206: the charge begun under the terminal must run its node the tick the terminal is done, standing;
            // a tick later the Run had carried him 0.4 blocks, at times out of the charge's box, and the bank was dropped.
            boolean under = false, kept = true;
            double carried = -1;
            for (String l : log) {
                under |= l.contains("[AP3] blinkcharge #") && l.contains("charge started under terminal");
                kept &= !l.contains("it charged under");
                int v = l.indexOf("velocity (");
                if (under && carried < 0 && v >= 0 && l.contains(": charge started - banking")) {
                    String[] xyz = l.substring(v + 10, l.indexOf(')', v)).split(", ");
                    carried = Math.hypot(Double.parseDouble(xyz[0]), Double.parseDouble(xyz[2]));
                }
            }
            System.out.println("[" + name + "] terminal charge: begun under the terminal " + under + ", bank kept " + kept + ", speed when its node ran " + carried);
            SimBossTests.expect(f, "a charge was begun under the terminal (the case acted)", under, true);
            SimBossTests.expect(f, "the bank charged under the terminal was not thrown away", kept, true);
            SimBossTests.expect(f, "the terminal charge's node ran standing, the tick the terminal was done (speed " + carried + ")", carried >= 0 && carried < 0.05, true);
        }
        if (termWalk) {
            // s4termwalk-1205 (zeeks): after the Melody and the charge behind it he stood at the terminal for good.
            boolean solved = log.stream().anyMatch(l -> l.contains("terminal S4 T4 solved (MELODY"));
            boolean after = false, walked = false;
            for (String l : log) {
                after |= l.contains("terminal S4 T4 solved");
                walked |= after && l.contains("blinkrelease #22: fired");
            }
            System.out.println("[" + name + "] melody solved " + solved + ", second release after it " + walked
                    + ", walk-on line " + log.stream().anyMatch(l -> l.contains("walks on after terminal")));
            SimBossTests.expect(f, "the S4 T4 Melody was solved (the case acted)", solved, true);
            SimBossTests.expect(f, "after the terminal he walked on and the second release fired", walked, true);
            SimBossTests.expect(f, "his leap landed (the S4 stopwatch stopped)", log.stream().anyMatch(l -> l.contains("Stopwatch s4:")), true);
            return;
        }
        if (done) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("blinkrelease #[0-9]+: fired ([0-9]+) tick.s., moved [0-9.]+ blocks from .([0-9.]+), 11[0-9.]+, [0-9.]+. to .([0-9.]+),").matcher(String.join(" | ", log));
            boolean wallShot = false;
            while (m.find()) {
                wallShot |= Double.parseDouble(m.group(2)) > 58.5 && Double.parseDouble(m.group(2)) < 62.0 && Double.parseDouble(m.group(3)) > 62.0;
            }
            // Client lines only for the order: the sim's own lever line comes a ping later.
            int high = -1, low = -1, leap = -1;
            for (int i = 0; i < log.size(); i++) {
                String l = log.get(i);
                if (high < 0 && (l.contains("[SecretAura] click sent: kind=bossLever pos=86,128,46") || l.contains("[LeverAura] flick sent: lever 86, 128, 46 "))) high = i;
                if (low < 0 && (l.contains("[SecretAura] click sent: kind=bossLever pos=84,121,34") || l.contains("[LeverAura] flick sent: lever 84, 121, 34 "))) low = i;
                if (leap < 0 && l.contains("[FastLeap] Leap started")) leap = i;
            }
            boolean turned = log.stream().anyMatch(l -> l.contains("[SecretAura] click held: body turning first") && l.contains("bossLever@84,121,34")
                    || l.contains("[LeverAura] flick held: lever 84, 121, 34 waits for a one-packet look"));
            System.out.println("[" + name + "] wall shot " + wallShot + ", high lever click at log line " + high + ", low " + low + ", leap " + leap + ", low lever waited on a turn " + turned);
            SimBossTests.expect(f, "no phase gate held in S4", log.stream().noneMatch(l -> l.contains("phase gate:") && l.contains("holds for")), true);
            SimBossTests.expect(f, "the wall charge was released from the wall and crossed it", wallShot, true);
            SimBossTests.expect(f, "the high lever was clicked", high >= 0, true);
            SimBossTests.expect(f, "his leap began (log line " + leap + ")", leap >= 0, true);
            // AP3 routes assume Secret Aura No Rotate: with the aura turning, the leap can take the tick the held low lever click needed.
            if (name.equals(S4NOROT)) {
                SimBossTests.expect(f, "the low lever was clicked after the high one (high " + high + ", low " + low + ")", low > high, true);
                SimBossTests.expect(f, "the sim flipped both levers before he was gone", log.stream().anyMatch(l -> l.contains("S4 LEVER high lever")) && log.stream().anyMatch(l -> l.contains("S4 LEVER low lever")), true);
                SimBossTests.expect(f, "No Rotate was on: the low lever never waited on a turn (the case acted)", turned, false);
            }
            SimBossTests.expect(f, "his leap landed (the S4 stopwatch stopped)", log.stream().anyMatch(l -> l.contains("Stopwatch s4:")), true);
            return;
        }
        if (nowait) {
            // His 12-06 rule: nothing in S4 waits. S3 is not finished for him yet, and the wall charge still goes at once.
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("blinkrelease #[0-9]+: fired ([0-9]+) tick.s., moved [0-9.]+ blocks from .([0-9.]+), 11[0-9.]+, [0-9.]+. to .([0-9.]+),").matcher(String.join(" | ", log));
            boolean wallShot = false;
            while (m.find()) {
                wallShot |= Double.parseDouble(m.group(2)) > 58.5 && Double.parseDouble(m.group(2)) < 62.0 && Double.parseDouble(m.group(3)) > 62.0;
            }
            long held = log.stream().filter(l -> l.contains("phase gate:") && l.contains("holds for")).count();
            System.out.println("[" + name + "] wall shot " + wallShot + ", phase holds " + held);
            SimBossTests.expect(f, "the tracker still had S3 open through S4 (the case acted)", ModUnderTest.staticCall("com.killer560.hub.leveraura.P3SectionTracker", "section"), 3);
            SimBossTests.expect(f, "no phase gate held in S4", held, 0L);
            SimBossTests.expect(f, "the wall charge was released from the wall and crossed it", wallShot, true);
            SimBossTests.expect(f, "no long charge: nothing rolled at the wall", ((Number) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "rolledTicks")).longValue(), 0L);
            // He reaches the terminal at once and the leap waits there for S3 to end.
            SimBossTests.expect(f, "the S4 terminal was done", log.stream().anyMatch(l -> l.contains("terminal S4 T4 solved")), true);
            SimBossTests.expect(f, "no leap while S3 is still open", log.stream().anyMatch(l -> l.contains("Stopwatch s4:") || l.contains("Leap started")), false);
            return;
        }
        if (wait197) {
            // ap3-s4-197-1208 (killer560: "it should wait at the terminal if the section prior hasnt finished then the tick it finishes ... continue"):
            // S3 is open when the out-core release crosses phase Run #197. The gate holds him there, the shot is cut by it, and
            // the tick the phase ends the rest of the bank fires (not lost after 7 ticks), then the terminal and the leap go on.
            int hold = -1, rel = -1, cut = -1, resumed = -1, last = -1;
            double endX = 0;
            long fired = 0;
            java.util.regex.Pattern shot = java.util.regex.Pattern.compile("blinkrelease #20: fired ([0-9]+) tick.s., moved [0-9.]+ blocks from .[^)]*. to .([0-9.]+),");
            for (int i = 0; i < log.size(); i++) {
                String l = log.get(i);
                if (hold < 0 && l.contains("phase gate:") && l.contains("holds for")) hold = i;
                if (hold >= 0 && rel < 0 && l.contains("phase gate: released")) rel = i;
                if (cut < 0 && l.contains("blinkrelease #20:") && l.contains("the shot ended early: #") && l.contains("waits for")) cut = i;
                if (resumed < 0 && l.contains("blinkrelease #20: resumed")) resumed = i;
                java.util.regex.Matcher m = shot.matcher(l);
                if (m.find()) {
                    fired += Long.parseLong(m.group(1));
                    endX = Double.parseDouble(m.group(2));
                    last = i;
                }
            }
            System.out.println("[" + name + "] gate held at " + hold + ", shot cut " + cut + ", released " + rel + ", resumed " + resumed + ", last shot " + last + " fired " + fired + " in total, to x " + endX);
            SimBossTests.expect(f, "the phase gate held on Run #197 (the case acted)", hold >= 0, true);
            SimBossTests.expect(f, "the gate cut the first shot (the case acted)", cut >= 0 && cut < rel, true);
            SimBossTests.expect(f, "the gate released on the finished phase", rel > hold, true);
            SimBossTests.expect(f, "the cut release resumed after the gate let go", resumed > rel, true);
            SimBossTests.expect(f, "the rest of the bank fired after the gate (not dropped)", last > rel, true);
            SimBossTests.expect(f, "the whole bank of the first release fired (" + fired + " ticks)", fired >= 20, true);
            SimBossTests.expect(f, "the first release crossed Run #197's box (to x " + endX + ")", endX > 62.0, true);
            SimBossTests.expect(f, "no release was dropped unresumed", log.stream().noneMatch(l -> l.contains("blinkrelease #20: not resumed")), true);
            SimBossTests.expect(f, "the S4 terminal was solved after the wait", log.stream().anyMatch(l -> l.contains("terminal S4 T4 solved")), true);
            SimBossTests.expect(f, "his leap landed (the S4 stopwatch stopped)", log.stream().anyMatch(l -> l.contains("Stopwatch s4:")), true);
            return;
        }
        if (begun) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("blinkrelease #20: fired ([0-9]+) tick.s., moved [0-9.]+ blocks from .[^)]*. to .([0-9.]+),").matcher(String.join(" | ", log));
            boolean shot = m.find();
            System.out.println("[" + name + "] first release " + (shot ? m.group(1) + " tick(s) to x " + m.group(2) : "never fired"));
            SimBossTests.expect(f, "no phase gate held (S4 had begun)", log.stream().noneMatch(l -> l.contains("phase gate:") && l.contains("holds for")), true);
            SimBossTests.expect(f, "the first shot crossed the phase Run's box (the case acted)", shot && Double.parseDouble(m.group(2)) > 62.0, true);
            SimBossTests.expect(f, "the shot was not ended by a wait", log.stream().noneMatch(l -> l.contains("the shot ended early: #") && l.contains("waits for")), true);
            SimBossTests.expect(f, "his leap landed (the S4 stopwatch stopped)", log.stream().anyMatch(l -> l.contains("Stopwatch s4:")), true);
            return;
        }
        if (wall) {
            // s4broken-1205 (killer560: "it should keep me frozen at that node till the phase ends"; "it charges then i move forward
            // a bit then it waits"): charge, release and the phase Run share the wall spot. He stops, the bank fills while the wait
            // holds, he does not move between the charge and the release, and the full shot goes only once the phase ends.
            if (nodesOnly) {
                // Charge Only On Charge Nodes (the route above ran with it ON): his own charge banks nothing while he stands still with it ON,
                // and banks with it OFF.
                int[] b = new int[2];
                for (int i = 0; i < 2; i++) {
                    boolean on = i == 0;
                    ctx.runOnClient(mc -> {
                        Object cfg = ModUnderTest.config("com.killer560.hub.blink.BlinkConfig");
                        if (mc.getConnection() == null) {
                            return;
                        }
                        ModUnderTest.set(cfg, "setEnabled", true);
                        ModUnderTest.set(cfg, "setChargeNodesOnly", on);
                        ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "reset", new Class<?>[]{String.class}, new Object[]{"test"});
                        ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "turnOn", new Class<?>[]{net.minecraft.network.Connection.class},
                                new Object[]{mc.getConnection().getConnection()});
                    });
                    ctx.waitTicks(60);
                    int at = i;
                    ctx.runOnClient(mc -> {
                        b[at] = mc.getConnection() == null ? -1 : ((Number) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "banked")).intValue();
                        ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "reset", new Class<?>[]{String.class}, new Object[]{"test"});
                    });
                }
                System.out.println("[" + name + "] standing still 60 ticks with his own charge on: banked " + b[0] + " with the setting ON, " + b[1] + " with it OFF");
                SimBossTests.expect(f, "setting ON: his own charge banked nothing off a charge node (banked " + b[0] + ")", b[0] == 0, true);
                SimBossTests.expect(f, "setting OFF: his own charge banked while he stood still (the case acted, banked " + b[1] + ")", b[1] > 0, true);
            }
            int hold = -1, rel = -1, charge = -1, asked = -1, fired = -1;
            double[] at = null, from = null;
            for (int i = 0; i < log.size(); i++) {
                String l = log.get(i);
                if (hold < 0 && l.contains("phase gate:") && l.contains("holds for the next phase")) hold = i;
                if (hold >= 0 && rel < 0 && l.contains("phase gate: released")) rel = i;
                if (charge < 0 && (l.contains("charge started - banking") || l.contains("charge started under the wait"))) charge = i;
                if (at == null && l.contains("blinkcharge #") && l.contains(": charged - ")) at = xyz(l, " at (");
                if (asked < 0 && l.contains("blinkrelease #") && l.contains("release asked")) {
                    asked = i;
                    from = xyz(l, " from (");
                    SimBossTests.expect(f, "the bank was still his 12 after the long wait: " + l.substring(l.indexOf("release asked")), l.contains(" 12 banked, 12 fire"), true);
                }
                if (fired < 0 && l.contains("blinkrelease #") && l.contains(": fired 12 tick(s)")) fired = i;
            }
            double step = at == null || from == null ? 99 : Math.hypot(at[0] - from[0], at[2] - from[2]);
            System.out.println("[" + name + "] phase gate held at log line " + hold + ", released " + rel + ", first charge " + charge + ", release asked "
                    + asked + ", fired " + fired + "; charged at " + java.util.Arrays.toString(at) + ", shot from " + java.util.Arrays.toString(from) + ", step " + step);
            SimBossTests.expect(f, "the phase gate held on the wall Run (the case acted)", hold >= 0, true);
            SimBossTests.expect(f, "the phase gate released on a finished phase", rel > hold, true);
            SimBossTests.expect(f, "the charge began before the wait ended (it banks while he waits)", charge >= 0 && charge < rel, true);
            SimBossTests.expect(f, "the release was asked only after the wait ended", asked > rel, true);
            SimBossTests.expect(f, "the whole bank fired in one shot (12 ticks, not cut at the wait)", fired > rel, true);
            SimBossTests.expect(f, "no step between the charge and the wait (moved " + step + ")", step < 0.05, true);
            SimBossTests.expect(f, "no banked tick with his physics skipped went out", log.stream().noneMatch(l -> l.contains("physics skipped could not be banked")), true);
            SimBossTests.expect(f, "the shot is not called set back", log.stream().noneMatch(l -> l.contains("SHOT SET BACK")), true);
            return; // his live route's later S4 checks (leap landing, the terminal charge's wait) are the other S4 cases' job
        }
        if (alignIn) {
            // killer560 12-04 2:13 AM: the Fast Align passed through the jump node's box, that node was dropped, and the first
            // release ran into the wall and out the side into the lava (end z 44.6 at y 112.7; right: 71.5, 113.0, 47.7).
            java.util.regex.Pattern end = java.util.regex.Pattern.compile("blinkrelease #[0-9]+: fired [0-9]+ tick\\(s\\), moved [0-9.]+ blocks from \\([^)]*\\) to \\(([0-9.]+), ([0-9.]+), ([0-9.]+)\\)");
            double[] e1 = null;
            for (String l : log) {
                java.util.regex.Matcher m = end.matcher(l);
                if (e1 == null && m.find()) {
                    e1 = new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3))};
                }
            }
            System.out.println("[" + name + "] first release ended at " + (e1 == null ? "none" : e1[0] + ", " + e1[1] + ", " + e1[2]));
            SimBossTests.expect(f, "the first S4 release ends on the platform, not in the lava", e1 != null && e1[0] > 62 && e1[2] > 46.5, true);
        }
        SimBossTests.expect(f, "his leap landed (the S4 stopwatch stopped)", log.stream().anyMatch(l -> l.contains("Stopwatch s4:")), true);
        SimBossTests.expect(f, "the leap's teleport is not called a shot set back", log.stream().noneMatch(l -> l.contains("SHOT SET BACK")), true);
        SimBossTests.expect(f, "no shot pause for the Breaker's walls runs 200 ms (longest " + worst + ")", worst < 200, true);
        // s4charge-1203 (killer560 12-03: "it should be charging Blink as it does the terminal in S4"): the charge behind the
        // terminal banks while the terminal is done, so its node waits no tick of its own after it (origin: about 20).
        int chargeWait = -1;
        for (String l : log) {
            java.util.regex.Matcher m = TERM_CHARGE.matcher(l);
            if (m.find()) {
                chargeWait = Integer.parseInt(m.group(1));
            }
        }
        System.out.println("[" + name + "] the charge after the terminal waited " + chargeWait + " tick(s) on its node");
        // s4charge-1203 cut (12-03): a shot paused at a wall goes on as soon as the break is back, with no extra split tick.
        // At the testkit's 40 ms both ways the two pings land inside the pause anyway; with less latency (his sim: pause
        // 47 ms, rest after 97) the old split wait added a server tick after it. Measured as the gap after the pause ends.
        int worstGo = 0;
        int pausedMs = -1;
        for (String l : log) {
            java.util.regex.Matcher m = PAUSED.matcher(l);
            if (m.find()) {
                pausedMs = Integer.parseInt(m.group(1));
            }
            m = GO_ON.matcher(l);
            if (m.find() && pausedMs >= 0) {
                worstGo = Math.max(worstGo, Integer.parseInt(m.group(1)) - pausedMs);
                pausedMs = -1;
            }
        }
        System.out.println("[" + name + "] longest wait after a wall pause ended before the rest of the shot " + worstGo + " ms");
        SimBossTests.expect(f, "the rest of a shot goes on as a wall pause ends (" + worstGo + " ms after it)", worstGo <= 10, true);
        SimBossTests.expect(f, "the Blink Charge after the terminal banked during it (waited " + chargeWait + " tick(s) on its node)",
                chargeWait >= 0 && chargeWait <= 1, true);
    }

    private static final java.util.regex.Pattern GO_ON =
            java.util.regex.Pattern.compile("charge SHOT split: continuing after ([0-9]+) ms");
    private static final java.util.regex.Pattern TERM_CHARGE =
            java.util.regex.Pattern.compile("\\[AP3\\] blinkcharge #21: charged - [0-9]+ tick\\(s\\) banked after ([0-9]+) tick");

    /** s3-video-1130: the same trace run as footage, only when named; needs -PvideoOut=dir (frames go to dir/s3-run). */
    static final String VIDEO = "1130-video-s3";
    private static boolean video;
    /** 1201-sim-s3-verify (s3-verify-1201): the route and picks come from these files, the player is a Healer with a Mage teammate, and {@link SimS3Verify1201} samples every tick. */
    static boolean verify;
    static int lastArch = -1;
    static Path routeOverride;
    static Path picksOverride;
    private static int frames;
    private static java.nio.file.Path frameDir;
    private static final Path DIR = Path.of(System.getProperty("user.home"), "killer560s-mod-logs", "ap3finder-1112",
            System.getenv().getOrDefault("KM_TRACE_DIR", "tr"));
    private static BlockPos LOW = new BlockPos(27, 124, 127);
    private static BlockPos HIGH = new BlockPos(23, 132, 138);
    private static final double REACH = 4.5;

    private SimAp3Trace1112() {
    }

    static void runVideo(ClientGameTestContext ctx, List<String> f) throws Exception {
        String out = System.getProperty("testkit.videoOut", "");
        if (out.isBlank()) {
            f.add("1130-video-s3 needs -PvideoOut=<dir>");
            return;
        }
        video = true;
        frameDir = Path.of(out, "s3-run");
        Files.createDirectories(frameDir);
        try (var old = Files.list(frameDir)) {
            for (Path q : old.toList()) {
                Files.deleteIfExists(q);
            }
        }
        String[] wh = System.getenv().getOrDefault("KM_VIDEO_SIZE", "1920x1080").split("x");
        ctx.runOnClient(mc -> {
            mc.options.gamma().set(1.0);
            mc.options.guiScale().set(Integer.parseInt(System.getenv().getOrDefault("KM_VIDEO_GUI", "3")));
        });
        ctx.getInput().resizeWindow(Integer.parseInt(wh[0]), Integer.parseInt(wh[1]));
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> mc.resizeGui());
        try {
            run(ctx, f);
        } finally {
            video = false;
        }
        Files.writeString(frameDir.resolve("ticks.txt"), frameTicks.toString());
        say("video: " + frames + " frames in " + frameDir + ", client ticks per frame 0/1/2/3+: " + java.util.Arrays.toString(ticksPerFrame));
    }

    private static final int[] ticksPerFrame = new int[4];
    private static final StringBuilder frameTicks = new StringBuilder();

    /**
     * One game tick. As footage one screenshot is the tick (a screenshot advances the client by a tick, measured 11-30: three
     * of them per waitTick ran the route 4-5 ticks per trace row), so the clip is 20 frames of game time per second; the
     * video build interpolates it to 60.
     */
    private static void tick(ClientGameTestContext ctx) {
        if (!video || "1".equals(System.getenv("KM_NOSHOT"))) { // s4-use-vs-sim-1201: KM_NOSHOT=1 keeps the video setup, one trace row per game tick
            ctx.waitTick();
            termTicks(ctx);
            if (verify) {
                SimS3Verify1201.sample(ctx);
            }
            return;
        }
        int before = ctx.computeOnClient(mc -> mc.player == null ? 0 : mc.player.tickCount);
        ctx.takeScreenshot(net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions
                .of(String.format(Locale.ROOT, "frame_%05d", frames++)).disableCounterPrefix().withDestinationDir(frameDir));
        int d = ctx.computeOnClient(mc -> mc.player == null ? 0 : mc.player.tickCount) - before;
        ticksPerFrame[Math.max(0, Math.min(3, d))]++;
        frameTicks.append(d).append("\n"); // ticks.txt: the client ticks that passed before each frame, for the video's frame durations
    }

    private static int wireSeen, firedSeen;

    /** s4-use-vs-sim-1201: logs each use_item the client sent (yaw/pitch as encoded) and each Bonzo/Jerry shot the sim fired with the server player's rotation then. */
    private static void wireLog(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (!dev.testkit.harness.WireCapture.armed()) {
                dev.testkit.harness.WireCapture.describe = pk -> {
                    String c = pk.getClass().getSimpleName();
                    if (!c.contains("UseItem")) {
                        return c;
                    }
                    try {
                        return c + " yaw " + pk.getClass().getMethod("getYRot").invoke(pk) + " pitch " + pk.getClass().getMethod("getXRot").invoke(pk);
                    } catch (Exception e) {
                        return c + " " + pk;
                    }
                };
                dev.testkit.harness.WireCapture.start();
            }
            var sent = dev.testkit.harness.WireCapture.snapshot();
            for (; wireSeen < sent.size(); wireSeen++) {
                if (sent.get(wireSeen).className().contains("UseItem")) {
                    say("WIRE tick " + mc.player.tickCount + " " + sent.get(wireSeen).text());
                }
            }
            var srv = mc.getSingleplayerServer();
            if (srv != null) {
                java.util.UUID me = mc.player.getUUID();
                srv.execute(() -> {
                    try {
                        Class<?> li = Class.forName("com.killer560.hub.roomsim.SimLaunchItems");
                        int fired = (int) li.getMethod("bonzoFired").invoke(null) + (int) li.getMethod("jerryFired").invoke(null);
                        if (fired != firedSeen) {
                            firedSeen = fired;
                            var sp = srv.getPlayerList().getPlayer(me);
                            say("FIRED " + fired + " server tick " + srv.getTickCount() + " sp yaw " + sp.getYRot() + " pitch " + sp.getXRot() + " pos " + sp.position());
                        }
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        });
    }

    private static int termOpenTick = -1;

    /** s4-use-vs-sim-1201: KM_TERM_TICKS=N completes the open boss terminal N client ticks after it opened (the finder's owner terminal rest), testkit only. */
    private static void termTicks(ClientGameTestContext ctx) {
        String n = System.getenv("KM_TERM_TICKS") != null ? System.getenv("KM_TERM_TICKS") : System.getProperty("km.term.ticks");
        if (n == null) {
            return;
        }
        int want = Integer.parseInt(n);
        if (System.getenv("KM_WIRE") != null) {
            wireLog(ctx);
        }
        ctx.runOnClient(mc -> {
            var srv = mc.getSingleplayerServer();
            if (srv == null || mc.player == null) {
                return;
            }
            if (!(mc.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu)) {
                termOpenTick = -1;
                return;
            }
            if (termOpenTick < 0) {
                termOpenTick = mc.player.tickCount;
            }
            if (mc.player.tickCount - termOpenTick < want) {
                return;
            }
            termOpenTick = -1;
            java.util.UUID me = mc.player.getUUID();
            srv.execute(() -> {
                try {
                    var sp = srv.getPlayerList().getPlayer(me);
                    Object menu = sp.containerMenu;
                    if (!menu.getClass().getName().endsWith("BossTerminals$Menu")) {
                        return;
                    }
                    java.lang.reflect.Field tf = menu.getClass().getDeclaredField("term");
                    tf.setAccessible(true);
                    Object term = tf.get(menu);
                    java.lang.reflect.Field sf = term.getClass().getDeclaredField("station");
                    sf.setAccessible(true);
                    Object station = sf.get(term);
                    sp.closeContainer();
                    Class<?> st = Class.forName("com.killer560.hub.bosssim.BossStations");
                    java.lang.reflect.Method m = null;
                    for (java.lang.reflect.Method c : st.getDeclaredMethods()) {
                        if (c.getName().equals("complete") && c.getParameterCount() == 3) {
                            m = c;
                        }
                    }
                    m.setAccessible(true);
                    m.invoke(null, sp.level(), station, sp);
                    say("terminal completed by KM_TERM_TICKS at client tick " + sp.tickCount);
                    for (var e : sp.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new net.minecraft.world.phys.AABB(70, 100, 30, 100, 140, 62))) {
                        say("S4 entity " + e.getType() + " " + e.getName().getString() + " at " + e.position() + (e instanceof net.minecraft.world.entity.decoration.ArmorStand ? " (stand)" : ""));
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        });
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        Path jobs = DIR.resolve("jobs.txt");
        if (!Files.isRegularFile(jobs)) {
            say("SKIPPED: no " + jobs);
            return;
        }
        List<String[]> plan = new ArrayList<>();
        for (String l : Files.readAllLines(jobs)) {
            l = l.strip();
            if (!l.isEmpty() && !l.startsWith("#")) {
                plan.add(l.split("\\s+"));
            }
        }
        boolean strafeWas = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(Ap3RuntimeTests.CONFIG),
                "isStrafe45", new Class<?>[]{}, new Object[]{}));
        try {
            SimBossTests.withCapture(f, () -> {
                // consecutive "inputs" jobs with the same dig share one boss start (each start costs ~15 s)
                String shared = null;
                for (int i = 0; i < plan.size(); i++) {
                    String[] p = plan.get(i);
                    boolean keep = false;
                    try {
                        switch (p[0]) {
                            case "dump" -> dump(ctx, p);
                            // phaseblinks-1202: "real NAME ..." is a route job dug by the REAL Breaker Aura (his settings) instead of the model
                            case "real" -> {
                                realBreaker = realBurst = true;
                                noBlink = List.of(p).contains("off");
                                try {
                                    route(ctx, f, p);
                                } finally {
                                    breakerOff(ctx);
                                    realBreaker = realBurst = noBlink = false;
                                }
                            }
                            // phaseblinks-1202: "s3 NAME": his S3 as 1202-sim-s3-hisnow runs it (Healer, Secret Aura, real Breaker Aura), from NAME.json / NAME.picks
                            case "s3" -> {
                                realBreaker = realBurst = true;
                                noBlink = List.of(p).contains("off");
                                verifyTrace = p[1];
                                try {
                                    verifyRoute(ctx, f, DIR.resolve(p[1] + ".json"), DIR.resolve(p[1] + ".picks"));
                                } finally {
                                    verifyTrace = null;
                                    noBlink = false;
                                    SimS3Verify1201.disarm();
                                }
                            }
                            // phaseblinks-1202: "s4 NAME": his S4 alone from the Change Phase spot, as a Healer with Secret Aura and the real Breaker Aura
                            case "s4" -> {
                                realBreaker = realBurst = verify = s4Alone = true;
                                noBlink = List.of(p).contains("off");
                                s4Ping = "1".equals(opt(p, "ping", "0")); // talismanB-s4-1212: "ping 1" puts his 40 ms on, as 1203-sim-s4-blink does
                                verifyTrace = p[1];
                                try {
                                    route(ctx, f, ("route " + p[1] + " sec S4 start 54.5," + (List.of(p).contains("y116") ? "116.0" : "115.0625") + ",50.5,-90,0 levers 84,121,34/86,128,46 term PANES miny 90 maxt 330 autostep " + opt(p, "autostep", "0") + " gravity " + opt(p, "gravity", "0")).split(" "));
                                } finally {
                                    breakerOff(ctx);
                                    ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                                    verifyTrace = null;
                                    realBreaker = realBurst = verify = s4Alone = s4Ping = noBlink = false;
                                }
                            }
                            case "route" -> {
                                route(ctx, f, p);
                                // hold N: leave the player where the route ended for N seconds (someone is watching)
                                int hold = Integer.parseInt(opt(p, "hold", "0"));
                                if (hold > 0) {
                                    say("holding at the route end for " + hold + " s");
                                    for (int h = 0; h < hold * 20; h++) {
                                        tick(ctx);
                                    }
                                }
                            }
                            case "inputs" -> {
                                String dig = opt(p, "dig", "-");
                                inputs(ctx, f, p, !dig.equals(shared));
                                shared = dig;
                                keep = i + 1 < plan.size() && plan.get(i + 1)[0].equals("inputs")
                                        && dig.equals(opt(plan.get(i + 1), "dig", "-"));
                            }
                            default -> f.add("unknown job " + String.join(" ", p));
                        }
                    } catch (Exception e) {
                        f.add(String.join(" ", p) + " threw: " + e);
                        e.printStackTrace(System.out);
                    } finally {
                        if (!keep) {
                            shared = null;
                            SimBossTests.cleanup(ctx);
                        }
                    }
                }
            });
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setStrafe45", strafeWas));
        }
    }

    /** ap3-s2s3-1201: the REAL Breaker Aura digs the picks (Zero Ping, Auto Swap, one a tick, as his 26.3) instead of the
     *  test's own setAir breaker; with {@link #autoCharge} Blink Charge is on (his Charge key, test hook) and he stands still first. */
    static boolean realBreaker, autoCharge;
    /** With {@link #realBreaker}: his live Breaker Aura settings (Burst Multi Break, swap delay 1) instead of the aimed one. */
    static boolean realBurst;
    /** A job with the word "off" runs its route with Blink off: the Blink nodes are skipped (phaseblinks-1202). */
    private static boolean noBlink;
    /** An "s4" job: no S3 samples (phaseblinks-1202). */
    private static boolean s4Alone;
    /** 1203-sim-s4-blink*: route() puts on 40 ms after begin() (Latency needs the live connection). */
    private static boolean s4Ping;
    /** Whether Blink Charge was charging when AP3 went on (the Auto Charge cases read it). */
    static boolean chargingAtStart;

    /** 1201-sim-s3-verify: the given route and picks from S3's start, as a Healer, sampled every tick by {@link SimS3Verify1201}. */
    /** Secret Aura's click delay in ms for the S3 verify routes (his own is 100; 1202-sim-s3-lowlever). */
    static int auraCd = 50;

    static void verifyRoute(ClientGameTestContext ctx, List<String> f, Path route, Path picks) throws Exception {
        try {
            verifyRoute0(ctx, f, route, picks);
        } finally {
            if (autoCharge) {
                ctx.runOnClient(mc -> {
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.blink.BlinkConfig"), "setEnabled", false);
                    ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"});
                });
            }
            if (realBreaker) {
                breakerOff(ctx);
            }
            realBreaker = autoCharge = realBurst = false;
        }
    }

    private static void breakerOff(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object dx = ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig");
            ModUnderTest.set(dx, "setBreakerAuraEnabled", false);
            ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", false);
            ModUnderTest.call(dx, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{4});
        });
    }

    private static void verifyRoute0(ClientGameTestContext ctx, List<String> f, Path route, Path picks) throws Exception {
        boolean strafeWas = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(Ap3RuntimeTests.CONFIG),
                "isStrafe45", new Class<?>[]{}, new Object[]{}));
        verify = true;
        routeOverride = route;
        picksOverride = picks;
        try {
            route(ctx, f, "route s3v sec S3 start 2.5,109,105.5,-180,0 levers 2,122,55/14,122,55 gate 3 term PANES arrow 20 miny 100 maxt 330".split(" "));
        } finally {
            verify = false;
            model = null;
            routeOverride = picksOverride = null;
            SimBossTests.cleanup(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setStrafe45", strafeWas));
        }
    }

    private static String opt(String[] p, String key, String def) {
        for (int i = 2; i + 1 < p.length; i++) {
            if (p[i].equals(key)) {
                return p[i + 1];
            }
        }
        return def;
    }

    private static List<BlockPos> blocks(Path file) throws Exception {
        List<BlockPos> out = new ArrayList<>();
        if (file == null || !Files.isRegularFile(file)) {
            return out;
        }
        for (String l : Files.readAllLines(file)) {
            l = l.strip();
            if (!l.isEmpty() && !l.startsWith("#")) {
                String[] c = l.split("[,\\s]+");
                out.add(new BlockPos(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])));
            }
        }
        return out;
    }

    /** Fresh S2 start at speed 600, with the dig file's blocks set to air on both sides. */
    private static void begin(ClientGameTestContext ctx, String[] p) throws Exception {
        String dig = opt(p, "dig", null);
        List<BlockPos> air = blocks(dig == null ? null : DIR.resolve(dig));
        boolean healer = video && "HEALER".equals(System.getenv("KM_VIDEO_CLASS")); // s4-video-1201: a Healer with the four other classes as teammates
        if (video && !healer) {
            SimLeapSpots1117.pick(ctx, "TANK"); // the LEAP node's default class is Mage: as a Mage himself there is none to leap to
        }
        if (verify || healer) {
            SimLeapSpots1117.pick(ctx, "HEALER");
            SimLeap1116.setTeammates(ctx, 4); // the other four classes, so the Mage the leap goes to is there
        }
        SimBossTests.start(ctx, opt(p, "sec", "S2"), true);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            try {
                java.lang.reflect.Method set = Class.forName("com.killer560.hub.roomsim.SimSpeed")
                        .getDeclaredMethod("set", Minecraft.class, int.class);
                set.setAccessible(true);
                set.invoke(null, mc, 600);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        if (!air.isEmpty()) {
            setAir(ctx, air);
        }
        // s3-route-1114: levers x,y,z/x,y,z (LOW then HIGH columns of a trace row), term TYPE (Auto Terminals solve the
        // terminal a Term Aura node opens, of that forced type), arrow N (the Arrows device one click off on frame N)
        String lv = opt(p, "levers", null);
        if (lv != null) {
            String[] a = lv.split("/");
            String[] l0 = a[0].split(","), l1 = a[1].split(",");
            LOW = new BlockPos(Integer.parseInt(l0[0]), Integer.parseInt(l0[1]), Integer.parseInt(l0[2]));
            HIGH = new BlockPos(Integer.parseInt(l1[0]), Integer.parseInt(l1[1]), Integer.parseInt(l1[2]));
        }
        String term = opt(p, "term", null);
        if (term != null) {
            System.setProperty("killer560.bosssim.terminal", term);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config("com.killer560.hub.terminals.TerminalSolverConfig");
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setAutoTerminalsEnabled", true);
                for (String s : new String[]{"Panes", "Rubix", "Numbers", "StartsWith", "Select", "Melody"}) {
                    ModUnderTest.set(cfg, "setAuto" + s + "Enabled", true);
                    ModUnderTest.set(cfg, "set" + s + "Enabled", true);
                }
                if (System.getenv("KM_TERM_FAST") != null) { // s4-use-vs-sim-1201: the fastest Auto Terminals pacing, to match the finder's instant-term rest
                    ModUnderTest.call(cfg, "setFirstClickDelayMs", new Class<?>[]{int.class}, new Object[]{0});
                    ModUnderTest.call(cfg, "setAutoClickMinDelayMs", new Class<?>[]{int.class}, new Object[]{80});
                    ModUnderTest.call(cfg, "setAutoClickMaxDelayMs", new Class<?>[]{int.class}, new Object[]{80});
                }
                Object ta = ModUnderTest.staticCall("com.killer560.hub.terminalaura.TerminalAuraConfig", "getInstance");
                ModUnderTest.call(ta, "setRange", new Class<?>[]{double.class}, new Object[]{Double.parseDouble(opt(p, "termRange", "3.0"))});
                ModUnderTest.call(ta, "setTurnToTerminal", new Class<?>[]{boolean.class}, new Object[]{true});
            });
        }
        String arrow = opt(p, "arrow", null);
        if (arrow != null) {
            int idx = Integer.parseInt(arrow);
            ctx.runOnClient(mc -> {
                Object aa = ModUnderTest.staticCall("com.killer560.hub.arrowalign.ArrowAlignConfig", "getInstance");
                ModUnderTest.call(aa, "setSolverEnabled", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.call(aa, "setAuraEnabled", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.call(aa, "setAuraRange", new Class<?>[]{double.class}, new Object[]{3.0});
                var srv = mc.getSingleplayerServer();
                srv.execute(() -> {
                    try {
                        var lvl = srv.getPlayerList().getPlayers().get(0).level();
                        Class<?> dev = Class.forName("com.killer560.hub.bosssim.BossDevices");
                        java.lang.reflect.Method hangAll = dev.getDeclaredMethod("arrows", net.minecraft.server.level.ServerLevel.class, boolean.class);
                        hangAll.setAccessible(true);
                        java.lang.reflect.Field sol = dev.getDeclaredField("solution"), fr = dev.getDeclaredField("frames"),
                                done = dev.getDeclaredField("arrowsDone");
                        sol.setAccessible(true);
                        fr.setAccessible(true);
                        done.setAccessible(true);
                        for (int k = 0; k < 500; k++) {
                            hangAll.invoke(null, lvl, true);
                            if (((int[]) sol.get(null))[idx] >= 0) {
                                break;
                            }
                        }
                        int[] so = (int[]) sol.get(null);
                        var f = ((net.minecraft.world.entity.decoration.ItemFrame[]) fr.get(null))[idx];
                        f.setRotation((so[idx] + 7) & 7);
                        done.set(null, false);
                        say("arrows: frame " + idx + " one click off (solution " + so[idx] + ")");
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            });
        }
        ctx.waitTicks(5);
    }

    /** s3-route-1114: the sim's lava bounce count (server side) and whether the Arrows device is done. */
    private static int lavaBounces() {
        try {
            java.lang.reflect.Method m = Class.forName("com.killer560.hub.bosssim.BossLava").getDeclaredMethod("bounces");
            m.setAccessible(true);
            return (Integer) m.invoke(null);
        } catch (Exception e) {
            return -1;
        }
    }

    private static boolean arrowsDone() {
        try {
            java.lang.reflect.Field d = Class.forName("com.killer560.hub.bosssim.BossDevices").getDeclaredField("arrowsDone");
            d.setAccessible(true);
            return d.getBoolean(null);
        } catch (Exception e) {
            return false;
        }
    }

    /** Events since the last call: LAVA (a bounce), TERM (a screen opened / closed), DEV (Arrows done). */
    private static final int[] evState = {0, 0, 0};

    private static void events(Minecraft mc, int t, List<String> out) {
        int b = lavaBounces();
        if (t < 0) {
            evState[0] = b;
            evState[1] = 0;
            evState[2] = arrowsDone() ? 1 : 0;
            return;
        }
        if (b > evState[0]) {
            out.add("LAVA " + t + " " + (b - evState[0]));
            evState[0] = b;
        }
        int scr = dev.testkit.compat.McCompat.screen(mc) != null ? 1 : 0;
        if (scr != evState[1]) {
            out.add((scr == 1 ? "TERMOPEN " : "TERMCLOSE ") + t);
            evState[1] = scr;
        }
        int d = arrowsDone() ? 1 : 0;
        if (d != evState[2]) {
            out.add("DEV " + t);
            evState[2] = d;
        }
    }

    private static void setAir(ClientGameTestContext ctx, List<BlockPos> now) {
        ctx.runOnClient(mc -> setAir(mc, now));
    }

    private static void setAir(Minecraft mc, List<BlockPos> now) {
        for (BlockPos q : now) {
            mc.level.setBlock(q, Blocks.AIR.defaultBlockState(), 11);
        }
        var srv = mc.getSingleplayerServer();
        Runnable apply = () -> {
            var lvl = srv.getPlayerList().getPlayers().get(0).level();
            for (BlockPos q : now) {
                lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
            }
        };
        // blink-release-path-1201: 26.3 runs his move packets from the server's PacketProcessor queue at the head of its tick,
        // before its task queue, so a break sent with srv.execute inside a Blink shot (20 moves in 4 ms) landed after the
        // moves that needed it and the server set him back for walking into a block the client had already broken. The break
        // goes into that same queue instead, in order with his moves (a client gametest server waits for the client, so a
        // blocking submit never runs). A server without the queue (26.2) keeps srv.execute.
        if (!inPacketOrder(srv, apply)) {
            srv.execute(apply);
        }
    }

    private static boolean inPacketOrder(net.minecraft.server.MinecraftServer srv, Runnable apply) {
        try {
            Object proc = srv.getClass().getMethod("packetProcessor").invoke(srv);
            Object listener = srv.getPlayerList().getPlayers().get(0).connection;
            Class<?> packet = Class.forName("net.minecraft.network.protocol.Packet");
            Object fake = java.lang.reflect.Proxy.newProxyInstance(packet.getClassLoader(), new Class<?>[]{packet}, (o, m, a) -> switch (m.getName()) {
                case "handle" -> {
                    apply.run();
                    yield null;
                }
                case "isSkippable", "isTerminal", "equals" -> m.getName().equals("equals") ? o == a[0] : false;
                case "hashCode" -> System.identityHashCode(o);
                case "toString" -> "testkit break";
                default -> null;
            });
            for (java.lang.reflect.Method m : proc.getClass().getMethods()) {
                if (m.getName().equals("scheduleIfPossible") && m.getParameterCount() == 2) {
                    m.invoke(proc, listener, fake);
                    return true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            say("no packet queue for the break (" + e + "): srv.execute");
        }
        return false;
    }

    /**
     * The Breaker model of a route run: 20 charges, one back every 10 ticks, nearest pick in 4.5 first. It steps once after every
     * client tick AND (blink-release-path-1201) after every banked tick a Blink shot runs, as the mod's Breaker Aura does (a shot
     * tick hook): a model that stepped only between client ticks left the walls of a release standing, so the release met blocks
     * the same route without Blink had broken. Each shot tick is also recorded as a "B t.i" row.
     */
    private static final class Model {
        final List<BlockPos> live;
        final Set<BlockPos> broken = new LinkedHashSet<>();
        final List<String> shotRows = new ArrayList<>();
        int charges = 20, rc, shotTick;

        Model(List<BlockPos> live) {
            this.live = live;
        }

        String step(Minecraft mc, String t) {
            if (charges < 20 && ++rc >= 10) {
                rc = 0;
                charges++;
            }
            Vec3 eye = mc.player.position().add(0, 1.62, 0);
            List<BlockPos> now = new ArrayList<>();
            if (realBreaker) {
                live.clear(); // the mod's Breaker Aura digs them
            }
            live.sort(java.util.Comparator.comparingDouble(q -> boxDistSq(eye, q)));
            for (BlockPos q : live) {
                if (!broken.contains(q) && boxDistSq(eye, q) <= REACH * REACH && charges > 0) {
                    charges--;
                    broken.add(q);
                    now.add(q);
                }
            }
            if (now.isEmpty()) {
                return null;
            }
            setAir(mc, now);
            StringBuilder b = new StringBuilder("BREAK " + t);
            for (BlockPos q : now) {
                b.append(' ').append(q.getX()).append(',').append(q.getY()).append(',').append(q.getZ());
            }
            return b.toString();
        }

        /** After one banked tick of a Blink shot (BlinkCharge.addShotTickEndHook, render thread). */
        void shotTick(Minecraft mc) {
            String id = "s" + (shotTick++);
            shotRows.add(row(mc, "B " + id));
            String br = step(mc, id);
            if (br != null) {
                shotRows.add(br);
            }
        }
    }

    private static volatile Model model;
    private static boolean shotHook;
    /** verify mode: the trace file name (without .trace) under DIR, or null for none. */
    static String verifyTrace;

    private static void hookShots() {
        if (shotHook) {
            return;
        }
        shotHook = true;
        java.util.function.Consumer<Minecraft> hook = mc -> {
            Model m = model;
            if (m != null && mc.player != null && mc.level != null) {
                m.shotTick(mc);
            }
        };
        ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "addShotTickEndHook",
                new Class<?>[]{java.util.function.Consumer.class}, new Object[]{hook});
    }

    private static void dump(ClientGameTestContext ctx, String[] p) throws Exception {
        begin(ctx, p);
        int[] bx = {-6, 100, 94, 67, 146, 152};
        String box = opt(p, "box", null);
        if (box != null) {
            String[] c = box.split(",");
            for (int i = 0; i < 6; i++) {
                bx[i] = Integer.parseInt(c[i]);
            }
        }
        int x1 = bx[0], y1 = bx[1], z1 = bx[2], x2 = bx[3], y2 = bx[4], z2 = bx[5];
        List<String> out = ctx.computeOnClient(mc -> {
            List<String> l = new ArrayList<>();
            var lvl = mc.level;
            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
            for (int x = x1; x <= x2; x++) {
                for (int y = y1; y <= y2; y++) {
                    for (int z = z1; z <= z2; z++) {
                        q.set(x, y, z);
                        BlockState st = lvl.getBlockState(q);
                        boolean lava = lvl.getFluidState(q).is(FluidTags.LAVA);
                        if (st.isAir() && !lava) {
                            continue;
                        }
                        StringBuilder b = new StringBuilder();
                        b.append(x).append(' ').append(y).append(' ').append(z).append(' ')
                                .append(lava ? 'L' : '-').append(st.getDestroySpeed(lvl, q) < 0 ? 'U' : 'B').append(' ')
                                .append(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath());
                        for (AABB a : st.getCollisionShape(lvl, q).toAabbs()) {
                            b.append(String.format(Locale.ROOT, " %s,%s,%s,%s,%s,%s", a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ));
                        }
                        // friction and speed factor of the block (what the model needs to stand on it)
                        b.append(String.format(Locale.ROOT, " f=%s sf=%s jf=%s", st.getBlock().getFriction(),
                                st.getBlock().getSpeedFactor(), st.getBlock().getJumpFactor()));
                        if (st.getCollisionShape(lvl, q).isEmpty() && !st.getShape(lvl, q).isEmpty()) {
                            for (AABB a : st.getShape(lvl, q).toAabbs()) {
                                b.append(String.format(Locale.ROOT, " o=%s,%s,%s,%s,%s,%s", a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ));
                            }
                        }
                        l.add(b.toString());
                    }
                }
            }
            // s3-route-1114: armor stands and item frames in the box, "E kind x y z box name"
            for (var e : mc.level.entitiesForRendering()) {
                if (!(e instanceof net.minecraft.world.entity.decoration.ArmorStand) && !(e instanceof net.minecraft.world.entity.decoration.ItemFrame)) {
                    continue;
                }
                AABB a = e.getBoundingBox();
                if (a.maxX < x1 || a.minX > x2 + 1 || a.maxY < y1 || a.minY > y2 + 1 || a.maxZ < z1 || a.minZ > z2 + 1) {
                    continue;
                }
                l.add(String.format(Locale.ROOT, "E %s %s %s %s %s,%s,%s,%s,%s,%s %s", e.getClass().getSimpleName(), e.getX(), e.getY(), e.getZ(),
                        a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, e.getName().getString().replace(' ', '_')));
            }
            return l;
        });
        Path o = DIR.resolve(p[1] + ".world");
        Files.write(o, out);
        say("dumped " + out.size() + " cells to " + o);
    }

    private static boolean powered(Minecraft mc, BlockPos p) {
        BlockState st = mc.level.getBlockState(p);
        return st.getBlock() instanceof LeverBlock && st.getValue(LeverBlock.POWERED);
    }

    private static double boxDistSq(Vec3 e, BlockPos p) {
        double cx = Math.max(p.getX(), Math.min(e.x, p.getX() + 1));
        double cy = Math.max(p.getY(), Math.min(e.y, p.getY() + 1));
        double cz = Math.max(p.getZ(), Math.min(e.z, p.getZ() + 1));
        return (e.x - cx) * (e.x - cx) + (e.y - cy) * (e.y - cy) + (e.z - cz) * (e.z - cz);
    }

    /** LocalPlayer.sprintTriggerTime (private): above 0 a forward press that follows a tick with no forward impulse starts a sprint with no key. */
    private static int triggerTime(LocalPlayer pl) {
        try {
            java.lang.reflect.Field fl = LocalPlayer.class.getDeclaredField("sprintTriggerTime");
            fl.setAccessible(true);
            return fl.getInt(pl);
        } catch (ReflectiveOperationException e) {
            return -99;
        }
    }

    private static String keys(Input in) {
        StringBuilder b = new StringBuilder();
        if (in.forward()) b.append('w');
        if (in.left()) b.append('a');
        if (in.backward()) b.append('s');
        if (in.right()) b.append('d');
        if (in.jump()) b.append('j');
        if (in.shift()) b.append('c');
        if (in.sprint()) b.append('r');
        return b.isEmpty() ? "-" : b.toString();
    }

    /** One trace row: the state after the tick and the inputs it moved with (yRotO = the yaw the tick moved along). */
    private static String row(Minecraft mc, String head) {
        LocalPlayer pl = mc.player;
        Vec3 p = pl.position();
        Vec3 v = pl.getDeltaMovement();
        return String.format(Locale.ROOT, "%s %.17g %.17g %.17g %.17g %.17g %.17g %s %.9g %.9g %.9g %.9g %s %s %s %d%d spd=%.9g yr=%.9g hfi=%s stt=%d mh=%s",
                head, p.x, p.y, p.z, v.x, v.y, v.z, pl.onGround() ? "G" : "A", pl.yRotO, pl.xRotO, pl.xxa, pl.zza,
                keys(pl.input.keyPresses), pl.isSprinting() ? "S" : "-", pl.horizontalCollision ? "H" : "-",
                powered(mc, LOW) ? 1 : 0, powered(mc, HIGH) ? 1 : 0, pl.getAttributeValue(Attributes.MOVEMENT_SPEED), pl.getYRot(),
                pl.input.hasForwardImpulse() ? "1" : "0", triggerTime(pl), pl.minorHorizontalCollision ? "M" : "-");
    }

    /** {@link #routeRaw} sets 45 Strafe: left on, later cases' AP3 walks send a look 45 degrees off the walk. */
    private static void route(ClientGameTestContext ctx, List<String> f, String[] p) throws Exception {
        boolean strafeWas = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(Ap3RuntimeTests.CONFIG),
                "isStrafe45", new Class<?>[]{}, new Object[]{}));
        try {
            routeRaw(ctx, f, p);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setStrafe45", strafeWas));
        }
    }

    private static void routeRaw(ClientGameTestContext ctx, List<String> f, String[] p) throws Exception {
        String name = p[1];
        Path route = routeOverride != null ? routeOverride : DIR.resolve(name + ".json");
        boolean strafe = !"0".equals(opt(p, "strafe", "1"));
        double[] at = {60.5, 132, 139, 117, 46.3};
        String st = opt(p, "start", null);
        boolean spot = "spot".equals(st); // no tp: he starts where the sim's section start put him
        if (st != null && !spot) {
            String[] c = st.split(",");
            for (int i = 0; i < c.length; i++) {
                at[i] = Double.parseDouble(c[i]);
            }
        }
        boolean hasBoom = Files.readString(route).contains("\"BOOM\"");
        boolean blink = !noBlink && Files.readString(route).contains("\"BLINK_CHARGE\""); // ap3-blink-ee-1201: Blink on for a route carrying Blink nodes
        String tpCharged = opt(p, "tpcharged", null); // x,y,z,yaw,pitch: the tick the first charge reports "charged" the player is teleported there (a leap from SS to EE2)
        boolean tpDone = false;
        List<BlockPos> pickList = blocks(picksOverride != null ? picksOverride : DIR.resolve(name + ".picks"));
        begin(ctx, p);
        if (s4Ping) {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(40)); // his ping; AP3 times are judged there
        }
        boolean blinkGate = blink && Ap3ShotSteer1027Cases.blinkOn(ctx);
        if (blink) {
            ctx.runOnClient(mc -> hookShots());
        }
        String file = "trace-" + name + ".json";
        ctx.runOnClient(mc -> {
            try {
                Object cfg = ModUnderTest.config(Ap3RuntimeTests.CONFIG);
                ModUnderTest.set(cfg, "setStrafe45", strafe);
                ModUnderTest.set(cfg, "setEnabled", false); // on only after the tp: the boss start sits on the start node
                // talismanB-1211: route job options "autostep 1" / "gravity 1" wear the sim talismans (set every job, so none leaks)
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimLoadout", "setAutostep", new Class<?>[]{boolean.class}, new Object[]{"1".equals(opt(p, "autostep", "0"))});
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimLoadout", "setGravity", new Class<?>[]{boolean.class}, new Object[]{"1".equals(opt(p, "gravity", "0"))});
                ModUnderTest.staticCall(Ap3RuntimeTests.FEATURE, "setForceDungeon", new Class<?>[]{boolean.class}, new Object[]{false});
                Object cu = ModUnderTest.staticCall("com.killer560.hub.cheatutils.CheatUtilsConfig", "getInstance");
                ModUnderTest.call(cu, "setAuraBossLevers", new Class<?>[]{boolean.class}, new Object[]{true});
                Object la = ModUnderTest.staticCall("com.killer560.hub.leveraura.LeverAuraConfig", "getInstance");
                ModUnderTest.call(la, "setSectionLevers", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.call(la, "setSectionLeversEarly", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.call(la, "setRange", new Class<?>[]{double.class}, new Object[]{REACH});
                if (video || verify) {
                    // the S3 levers (2,122,55 / 14,122,55) are Secret Aura's boss levers, not Lever Aura's
                    ModUnderTest.call(cu, "setSecretAuraEnabled", new Class<?>[]{boolean.class}, new Object[]{!"0".equals(System.getenv("KM_SECRET_AURA"))}); // s4-use-vs-sim-1201: KM_SECRET_AURA=0 leaves the levers to Lever Aura
                    ModUnderTest.call(cu, "setAuraLevers", new Class<?>[]{boolean.class}, new Object[]{true});
                    if (noRotate || "1".equals(System.getenv("KM_NO_ROTATE"))) { // s4-use-vs-sim-1201: Secret Aura No Rotate (aura-rotate-modes-1130 jar only)
                        ModUnderTest.call(cu, "setAuraNoRotate", new Class<?>[]{boolean.class}, new Object[]{true});
                    }
                    ModUnderTest.call(cu, "setAuraChests", new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.call(cu, "setAuraRange", new Class<?>[]{double.class}, new Object[]{REACH});
                    ModUnderTest.call(cu, "setAuraCooldownMs", new Class<?>[]{int.class}, new Object[]{auraCd});
                }
                ModUnderTest.call(la, "setCooldownMs", new Class<?>[]{int.class}, new Object[]{Integer.parseInt(System.getenv().getOrDefault("KM_LEVER_CD", "50"))}); // owner 11-17: 50 ms, the lowest
                Path dir = (Path) ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "directory");
                Files.createDirectories(dir);
                Files.copy(route, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
                ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "select", new Class<?>[]{String.class}, new Object[]{file});
                ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "reload");
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "give",
                        new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "SUPERBOOM_TNT"});
                if (realBreaker) {
                    ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "give",
                            new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "DUNGEONBREAKER"});
                    // A hotbar the earlier cases filled leaves the given Breaker out of it, and the aura never digs.
                    var host = mc.getSingleplayerServer();
                    java.util.UUID self = mc.player.getUUID();
                    net.minecraft.world.item.ItemStack dug = (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{"DUNGEONBREAKER"});
                    host.execute(() -> {
                        var inv = host.getPlayerList().getPlayer(self).getInventory();
                        for (int k = 0; k < 9; k++) {
                            if (inv.getItem(k).getHoverName().getString().equals(dug.getHoverName().getString())) {
                                return;
                            }
                        }
                        inv.setItem(5, dug);
                    });
                    Object dx = ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig");
                    ModUnderTest.set(dx, "setBreakerAuraEnabled", true);
                    ModUnderTest.set(dx, "setBreakerAuraMultiBreak", false);
                    ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", realBurst);
                    ModUnderTest.call(dx, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{realBurst ? 1 : 4});
                    ModUnderTest.set(dx, "setBreakerAuraZeroPing", true);
                    ModUnderTest.set(dx, "setBreakerAuraAutoSwap", true);
                    ModUnderTest.call(dx, "setBreakerAuraReach", new Class<?>[]{double.class}, new Object[]{REACH});
                    Object store = ModUnderTest.staticCall("com.killer560.hub.dungeonextras.BreakerAuraStore", "getInstance");
                    ModUnderTest.call(store, "clear", new Class<?>[0], new Object[0]);
                    for (BlockPos q : pickList) {
                        ModUnderTest.call(store, "addPick", new Class<?>[]{String.class},
                                new Object[]{q.getX() + "," + q.getY() + "," + q.getZ()});
                    }
                }
                if (video || verify) { // the LEAP node needs a Spirit Leap in the hotbar
                    net.minecraft.world.item.ItemStack leap = (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{"INFINITE_SPIRIT_LEAP"});
                    mc.player.getInventory().setSelectedSlot(0); // each case starts on slot 1, not on the Spirit Leap the case before ended on
                    var srv = mc.getSingleplayerServer();
                    java.util.UUID me = mc.player.getUUID();
                    srv.execute(() -> srv.getPlayerList().getPlayer(me).getInventory().setItem(8, leap));
                    String[] staffs = {"BONZO_STAFF", "JERRY_STAFF"}; // s4-video-1201: the S4 routes USE both, in hotbar slots 6 and 7
                    for (int k = 0; k < staffs.length; k++) {
                        int slot = 6 + k;
                        net.minecraft.world.item.ItemStack it = (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                                "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{staffs[k]});
                        srv.execute(() -> srv.getPlayerList().getPlayer(me).getInventory().setItem(slot, it));
                    }
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(10);
        List<BlockPos> live = ctx.computeOnClient(mc -> {
            List<BlockPos> l = new ArrayList<>();
            for (BlockPos q : pickList) {
                if (!mc.level.getBlockState(q).isAir()) {
                    l.add(q);
                }
            }
            return l;
        });
        List<String> out = new ArrayList<>();
        out.add("# route " + name + " strafe " + strafe + " picks " + pickList.size() + " solid " + live.size()
            + String.format(Locale.ROOT, " step %.4f gravity %.4f", ctx.computeOnClient(mc -> (double) mc.player.maxUpStep()), ctx.computeOnClient(mc -> mc.player.getGravity())));
        long mark = LogTap.mark();
        if (spot) {
            boolean stands = ctx.computeOnClient(mc -> mc.player.onGround()
                    && mc.player.position().distanceTo(new Vec3(54.5, 115.0625, 50.5)) < 0.5);
            SimBossTests.expect(f, "the sim's S4 start stands him on the ground at the out core spot ("
                    + ctx.computeOnClient(mc -> mc.player.position()) + ")", stands, true);
        } else {
            SimBossTests.command(ctx, String.format(Locale.ROOT, "tp @p %s %s %s %s %s", at[0], at[1], at[2], at[3], at[4]));
        }
        for (int k = 0; k < 3; k++) {
            tick(ctx);
        }
        if (autoCharge) {
            // Charge on through his Charge key (the test hook; Auto Charge is forbidden in the boss): standing still banks a charge before AP3 goes
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.blink.BlinkConfig"), "setEnabled", true);
                dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE);
            });
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
            ctx.waitTicks(40);
            SimBossTests.expect(f, "Blink Charge is charging on his Charge key before AP3 goes", Boolean.TRUE.equals(
                    ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "isActive"))), true);
        }
        chargingAtStart = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "isActive")));
        boolean enterWarp = "1".equals(opt(p, "enter", "0")); // the boxes he starts in count as entered: he steps out and back in, as his warp chain does
        if (enterWarp) {
            // 1204: out BEFORE AP3 goes, back in right after: with AP3 already running its first Fast Align raced the +4 teleport (the
            // align ended before the step-out landed on a loaded PC, the charge started in the air 4 blocks off and no release fired).
            // his run B had these four walls dug already by the attempt before (zero-ping predicted air), so the first wall the shot meets is at x 60
            SimBossTests.command(ctx, "fill 58 116 51 59 117 51 air");
            SimBossTests.command(ctx, String.format(Locale.ROOT, "tp @p %s %s %s %s %s", at[0], at[1], at[2] + 4, at[3], at[4]));
            ctx.waitTicks(5);
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setEnabled", true));
        if (enterWarp) {
            SimBossTests.command(ctx, String.format(Locale.ROOT, "tp @p %s %s %s %s %s", at[0], at[1], at[2], at[3], at[4]));
        }
        if (verify && !s4Alone) {
            SimS3Verify1201.arm(ctx, mark);
        }
        out.add(ctx.computeOnClient(mc -> row(mc, "S -1")));
        ctx.runOnClient(mc -> events(mc, -1, out));
        model = new Model(live);
        boolean boomed = false;
        int still = 0;
        long logAt = mark;
        for (int t = 0; t < Integer.parseInt(opt(p, "maxt", "300")); t++) {
            tick(ctx);
            final int tt = t;
            Object[] s = ctx.computeOnClient(mc -> new Object[]{row(mc, "T " + tt), mc.player.position(),
                    (Boolean) ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "isRunning")});
            out.add((String) s[0]);
            ctx.runOnClient(mc -> events(mc, tt, out));
            Vec3 pos = (Vec3) s[1];
            Vec3 eye = pos.add(0, 1.62, 0);
            if (tpCharged != null && !tpDone) {
                for (String l : LogTap.since(mark)) {
                    if (l.contains("blinkcharge #") && l.contains("charged -")) {
                        tpDone = true;
                        String[] c = tpCharged.split(",");
                        SimBossTests.command(ctx, String.format(Locale.ROOT, "tp @p %s %s %s %s %s", c[0], c[1], c[2], c[3], c[4]));
                        out.add("TP " + t);
                        break;
                    }
                }
            }
            if (!boomed && hasBoom) {
                for (String l : LogTap.since(mark)) {
                    if (l.contains("[CHAT]") && l.contains("The gate has been destroyed!")) {
                        boomed = true;
                        out.add("BOOM " + t);
                        break;
                    }
                }
            }
            model.shotRows.forEach(out::add);
            model.shotRows.clear();
            // phaseblinks-1202: what AP3, Blink, the Breaker and the corrections logged in this tick ("L t line")
            long logNow = LogTap.mark();
            for (String l : LogTap.since(logAt)) {
                if (l.contains("[AP3]") || l.contains("(blink") || l.contains("START_DESTROY_BLOCK sent") || l.contains("topwatch") || l.contains("orrection")) {
                    out.add("L " + t + " " + l.replace('\n', ' '));
                }
            }
            logAt = logNow;
            String br = ctx.computeOnClient(mc -> model.step(mc, String.valueOf(tt)));
            if (br != null) {
                out.add(br);
            }
            if (pos.y < Double.parseDouble(opt(p, "miny", "107")) || !(Boolean) s[2] && ++still > 30) {
                break;
            }
        }
        model = null;
        ctx.runOnClient(mc -> ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class},
                new Object[]{"test over"}));
        ctx.waitTicks(5);
        if (blink) {
            for (String l : LogTap.since(mark)) {
                if (l.contains("[AP3] blinkrelease #") || l.contains("[AP3] blinkcharge #") && l.contains("charged -")) {
                    out.add("LOG " + l.substring(l.indexOf("[AP3]")));
                }
            }
            Ap3ShotSteer1027Cases.blinkOff(ctx, blinkGate);
        }
        int arch = hasBoom ? SimBossTests.gateCells(ctx, Integer.parseInt(opt(p, "gate", "2")))[0] : -1;
        lastArch = arch;
        out.add("END arch " + arch + " " + ctx.computeOnClient(mc -> row(mc, "F")));
        if (!verify) {
            Files.write(DIR.resolve(name + ".trace"), out);
        } else if (verifyTrace != null) {
            Files.createDirectories(DIR);
            Files.write(DIR.resolve(verifyTrace + ".trace"), out);
        }
        say("route " + name + ": " + out.size() + " lines");
    }

    private static void inputs(ClientGameTestContext ctx, List<String> f, String[] p, boolean fresh) throws Exception {
        String name = p[1];
        List<String> in = Files.readAllLines(DIR.resolve(name + ".in"));
        String[] s0 = in.get(0).strip().split("\\s+");
        if (fresh) {
            begin(ctx, p);
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setEnabled", false);
            Object cu = ModUnderTest.staticCall("com.killer560.hub.cheatutils.CheatUtilsConfig", "getInstance");
            ModUnderTest.call(cu, "setAuraBossLevers", new Class<?>[]{boolean.class}, new Object[]{false});
        });
        SimBossTests.command(ctx, String.format(Locale.ROOT, "tp @p %s %s %s %s %s", s0[1], s0[2], s0[3], s0[4], s0[5]));
        ctx.waitTicks(10);
        List<String> out = new ArrayList<>();
        out.add("# inputs " + name);
        out.add(ctx.computeOnClient(mc -> row(mc, "S -1")));
        ctx.runOnClient(mc -> events(mc, -1, out));
        try {
            for (int t = 0; t + 1 < in.size(); t++) {
                String[] w = in.get(t + 1).strip().split("\\s+");
                String k = w[0];
                float yaw = Float.parseFloat(w[1]);
                float pitch = Float.parseFloat(w[2]);
                ctx.runOnClient(mc -> {
                    var o = mc.options;
                    o.keyUp.setDown(k.indexOf('w') >= 0);
                    o.keyLeft.setDown(k.indexOf('a') >= 0);
                    o.keyDown.setDown(k.indexOf('s') >= 0);
                    o.keyRight.setDown(k.indexOf('d') >= 0);
                    o.keyJump.setDown(k.indexOf('j') >= 0);
                    o.keyShift.setDown(k.indexOf('c') >= 0);
                    o.keySprint.setDown(k.indexOf('r') >= 0);
                    mc.player.setYRot(yaw);
                    mc.player.setXRot(pitch);
                });
                ctx.waitTick();
                final int tt = t;
                String r = ctx.computeOnClient(mc -> row(mc, "T " + tt));
                out.add(r);
                ctx.runOnClient(mc -> events(mc, tt, out));
                if (ctx.computeOnClient(mc -> mc.player.getY() < Double.parseDouble(opt(p, "miny", "107.5")))) {
                    break;
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                var o = mc.options;
                for (var km : new net.minecraft.client.KeyMapping[]{o.keyUp, o.keyLeft, o.keyDown, o.keyRight, o.keyJump, o.keyShift, o.keySprint}) {
                    km.setDown(false);
                }
            });
        }
        Files.write(DIR.resolve(name + ".trace"), out);
        say("inputs " + name + ": " + out.size() + " lines");
    }

    private static void say(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
