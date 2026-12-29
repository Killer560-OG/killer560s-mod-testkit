package dev.testkit.gametest;

import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1201-sim-s3-verify (s3-verify-1201, killer560 12-01: "make sure that the S3 portion is actually working properly ... flicks the
 * levers and blows the gate and leaps properly"): his installed AP3 route S3 LEVER JUMP (fixture sim-s3/, copied from his 26.3
 * AP3 and Breaker Aura files) run end to end in the F7 boss sim from S3's start as a HEALER with the four other classes placed
 * as Sim Teammates. Every tick is sampled ({@link #sample}): the lever blocks, the gate chat line, P3SectionTracker's section,
 * the class the mod sees for the player, and the serverbound packets (WireCapture). Asserts that the gate was blown, both S3
 * levers flicked (the block state changed AND a use-on-block for each went out), the leap went out and landed on the Mage's
 * S3 spot, the section advanced, the mod saw Healer on every tick, and the boom, each lever and the leap each fall on their
 * own tick. The tick of every event is printed.
 */
final class SimS3Verify1201 {

    /** Everything the route must do, both levers included (red until the route can flick the second lever: see {@link #run}). */
    static final String NAME = "1201-sim-s3-verify";
    /** The same run judged on what works with his route today: the section tracker, Healer, the Mage, the boom, the first lever and the leap. */
    static final String CORE = "1201-sim-s3-core";
    /**
     * 1202-sim-s3-lowlever (s3lowlever-1202, his 12-01 runs): the same route with Secret Aura's click delay long (250 ms: his 100 ms
     * lost two of the three ticks the low lever 2,122,55 is in reach, and the delay is real time, so 250 makes that
     * deterministic). Asserts only that the low lever went out on the wire and flipped.
     */
    static final String LOW_CASE = "1202-sim-s3-lowlever";
    private static boolean lowOnly;
    /** ap3-blink-ee-1201: the same run with Blink on and his S3 route carrying Blink Charge / Release pairs (fixture s3-blink); the event ticks are compared with {@link #CORE}. */
    static final String BLINK = "1201-sim-s3-blink";
    /** The same with only the EE3-spot pair (blink3) or only the terminal pair (blink4). */
    static final String BLINK3 = "1201-sim-s3-blink3", BLINK4 = "1201-sim-s3-blink4", BLINK5 = "1201-sim-s3-blink5", BLINK6 = "1201-sim-s3-blink6";
    private static final BlockPos LOW = new BlockPos(2, 122, 55);
    private static final BlockPos HIGH = new BlockPos(14, 122, 55);
    /** The Mage's S4 leap spot (BossLeapSpots, Goldor row 4): the leap goes out on the tick S3 ends, so it is the S3-to-S4 leap. */
    private static final double[] MAGE_SPOT = {54.367, 115.0, 58.454};
    private static final String SECTIONS = "com.killer560.hub.leveraura.P3SectionTracker";
    private static final String PARTY = "com.killer560.hub.leapmenu.PartyTracker";
    private static final java.lang.reflect.Method HIT = hitMethod();

    private record Snap(int tick, double x, double y, double z, boolean low, boolean high, int section, boolean done3, int gates,
                        String cls, List<String> wire) {
    }

    private static final List<Snap> SNAPS = new ArrayList<>();
    private static boolean armed;
    private static int wireSeen;
    private static long mark;
    private static List<String> mates = List.of();

    private SimS3Verify1201() {
    }

    private static java.lang.reflect.Method hitMethod() {
        for (String n : new String[]{"hitResult", "getHitResult"}) {
            try {
                return ServerboundUseItemOnPacket.class.getMethod(n);
            } catch (NoSuchMethodException e) {
                // the other name
            }
        }
        throw new AssertionError("no hit result accessor on ServerboundUseItemOnPacket");
    }

    /** Called by the route right after AP3 goes on: starts the wire capture and the per-tick samples. */
    @SuppressWarnings("unchecked")
    static void arm(ClientGameTestContext ctx, long logMark) {
        mark = logMark;
        SNAPS.clear();
        wireSeen = 0;
        mates = ctx.computeOnClient(mc -> new ArrayList<>((List<String>) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimTeammates", "names")));
        WireCapture.describe = p -> {
            if (p instanceof ServerboundUseItemOnPacket u) {
                try {
                    BlockPos b = ((net.minecraft.world.phys.BlockHitResult) HIT.invoke(u)).getBlockPos();
                    return "UseItemOn@" + b.getX() + "," + b.getY() + "," + b.getZ();
                } catch (ReflectiveOperationException e) {
                    return "UseItemOn@?";
                }
            }
            return p.getClass().getSimpleName();
        };
        // The four Sim Teammates stand in for the party: they finish the S3 terminals the route does not (T1, T3, T4), so the section
        // can end the way a real S3 does - on the player's last objective - and P3 reaches section 4.
        for (String label : new String[]{"T1", "T3", "T4"}) {
            SimBossTests.serverRun(ctx, sv -> ModUnderTest.staticCall("com.killer560.hub.bosssim.BossStations", "testComplete",
                    new Class<?>[]{net.minecraft.server.MinecraftServer.class, int.class, String.class}, new Object[]{sv, 3, label}));
        }
        ctx.runOnClient(mc -> WireCapture.start());
        armed = true;
    }

    static void disarm() {
        armed = false;
        WireCapture.stop();
        WireCapture.describe = null;
    }

    /** One sample after every route tick (SimAp3Trace1112.tick). */
    static void sample(ClientGameTestContext ctx) {
        if (!armed) {
            return;
        }
        Object[] s = ctx.computeOnClient(mc -> {
            BlockState lo = mc.level.getBlockState(LOW), hi = mc.level.getBlockState(HIGH);
            int sec = (Integer) ModUnderTest.staticCall(SECTIONS, "section");
            boolean d3 = (Boolean) ModUnderTest.staticCall(SECTIONS, "sectionDone", new Class<?>[]{int.class}, new Object[]{3});
            return new Object[]{mc.player.tickCount, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    lo.getBlock() instanceof LeverBlock && lo.getValue(LeverBlock.POWERED),
                    hi.getBlock() instanceof LeverBlock && hi.getValue(LeverBlock.POWERED), sec, d3,
                    String.valueOf(ModUnderTest.staticCall(PARTY, "selfClass"))};
        });
        int gates = 0;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[CHAT]") && l.contains("The gate has been destroyed!")) {
                gates++;
            }
        }
        List<String> wire = new ArrayList<>();
        List<WireCapture.Sent> all = WireCapture.snapshot();
        for (int i = wireSeen; i < all.size(); i++) {
            String t = all.get(i).text();
            String c = all.get(i).className();
            if (t != null && t.startsWith("UseItemOn@")) {
                wire.add(t);
            } else if (c.endsWith("ServerboundUseItemPacket")) {
                wire.add("UseItem");
            } else if (c.endsWith("ServerboundContainerClickPacket") || c.endsWith("ServerboundSetCarriedItemPacket")
                    || c.endsWith("ServerboundPlayerActionPacket")) {
                wire.add(c.substring(c.lastIndexOf('.') + 1).replace("Serverbound", "").replace("Packet", ""));
            }
        }
        wireSeen = all.size();
        SNAPS.add(new Snap(SNAPS.size(), (Double) s[1], (Double) s[2], (Double) s[3], (Boolean) s[4], (Boolean) s[5],
                (Integer) s[6], (Boolean) s[7], gates, (String) s[8], wire));
    }

    private static int first(java.util.function.Predicate<Snap> p) {
        for (Snap s : SNAPS) {
            if (p.test(s)) {
                return s.tick();
            }
        }
        return -1;
    }

    /** ap3-s2s3-1201: the core checks on his merged Breaker Aura picks (49, Brute Combined) with the S3 LEVER JUMP route. */
    static final String MERGED = "1201-sim-s3-mergedpicks";
    /** brp2-1202: his 12-02 S3 without / with the terminal Blink pair (route from his Brute Combined.json copy). */
    /** s3blink-slower-1203: his S3 with Blink on and the terminal done after 8 ticks (before the charge is full): the charge ends with what it holds and the release goes behind the terminal at once, and no shot pause holds him long. */
    static final String TERMREL = "1203-sim-s3-terminal-release";

    static void runTerminalRelease(ClientGameTestContext ctx, List<String> f) throws Exception {
        long held0 = (Long) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "pauseHeldTicks");
        System.setProperty("km.term.ticks", "8");
        try {
            runPair(ctx, f, "s3-hispair.route.txt");
        } finally {
            System.clearProperty("km.term.ticks");
        }
        long held = (Long) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "pauseHeldTicks") - held0;
        java.util.regex.Pattern charged = java.util.regex.Pattern.compile("blinkcharge #\\d+: charged - (\\d+) tick");
        List<Integer> banks = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher m = charged.matcher(l);
            if (m.find()) {
                banks.add(Integer.parseInt(m.group(1)));
            }
        }
        System.out.println("[" + NAME + "] terminal-release: banks at charge end " + banks + ", ticks held by shot pauses " + held);
        SimBossTests.expect(f, "two charges ended (start pair, terminal pair) " + banks, banks.size() >= 2, true);
        SimBossTests.expect(f, "the terminal pair's charge ended before a full bank (terminal done first) " + banks, banks.size() >= 2 && banks.get(banks.size() - 1) < 20, true);
        SimBossTests.expect(f, "ticks held by shot pauses over the whole run (a 1 s pause is 20) " + held, held <= 16, true);
        // The bank under 20 must come from the terminal, not from a cap: the node asked for the Charge Ticks setting (20), the
        // first pair banked all of it, and the terminal pair's charge ended on the terminal's own tick with the release firing that bank.
        List<String> log = LogTap.since(mark);
        int start = -1, done = -1, end = -1, want = -1, banksAfterDone = 0, asked = -1, fired = -1;
        java.util.regex.Pattern started = java.util.regex.Pattern.compile("blinkcharge #\\d+: charge started - banking (\\d+) tick\\(s\\) \\(the Charge Ticks setting\\)");
        for (int i = 0; i < log.size(); i++) {
            java.util.regex.Matcher m = started.matcher(log.get(i));
            if (m.find()) {
                start = i;
                want = Integer.parseInt(m.group(1));
            }
        }
        java.util.regex.Pattern ask = java.util.regex.Pattern.compile("blinkrelease #\\d+: release asked for everything - (\\d+) banked");
        java.util.regex.Pattern shot = java.util.regex.Pattern.compile("blinkrelease #\\d+: fired (\\d+) tick");
        for (int i = Math.max(start, 0); i < log.size(); i++) {
            String l = log.get(i);
            java.util.regex.Matcher a = ask.matcher(l), s = shot.matcher(l);
            if (done < 0 && l.contains("[CHAT]") && l.contains("activated a terminal!")) {
                done = i;
            } else if (end < 0 && charged.matcher(l).find()) {
                end = i;
            } else if (done >= 0 && end < 0 && l.contains("blinkcharge #") && l.contains(": bank ")) {
                banksAfterDone++;
            } else if (end >= 0 && asked < 0 && a.find()) {
                asked = Integer.parseInt(a.group(1));
            } else if (end >= 0 && fired < 0 && s.find()) {
                fired = Integer.parseInt(s.group(1));
            }
        }
        int cfgTicks = (Integer) ctx.computeOnClient(mc -> dev.testkit.gametest.mod.Mod.get("blink.BlinkConfig", "getChargeTicks"));
        int last = banks.isEmpty() ? -1 : banks.get(banks.size() - 1);
        System.out.println("[" + NAME + "] terminal-release: Charge Ticks " + cfgTicks + ", node asked " + want + ", log lines start " + start
                + " terminal done " + done + " charged " + end + ", bank lines after the terminal " + banksAfterDone + ", release asked " + asked + " fired " + fired);
        SimBossTests.expect(f, "Charge Ticks is 20 and the terminal charge asked for it (asked " + want + ", setting " + cfgTicks + ")", want == 20 && cfgTicks == 20, true);
        SimBossTests.expect(f, "a charge with no terminal done banks the whole Charge Ticks (no lower cap) " + banks, banks.contains(20), true);
        SimBossTests.expect(f, "the terminal was done while the charge ran, before it ended (lines " + start + " < " + done + " < " + end + ")",
                start >= 0 && start < done && done < end, true);
        SimBossTests.expect(f, "the charge ended within a tick of the terminal (bank lines after it: " + banksAfterDone + ")", banksAfterDone <= 1, true);
        SimBossTests.expect(f, "the release behind the terminal fired that bank (bank " + last + ", asked " + asked + ", fired " + fired + ")",
                last > 0 && asked == last && fired == last, true);
    }

    static final String HISNOW = "1202-sim-s3-hisnow", HISPAIR = "1202-sim-s3-hispair", HISOFF = "1202-sim-s3-hisnow-off", WALLPAUSE = "1204-sim-s3-wallpause"; // -off: the same route with Blink off (control)

    /**
     * s4lava-1204 (killer560 12-04 2:19 AM: "it freezes for a long time"): the S3 entry shot's wall break came back between ticks
     * after a packet sent there had marked the tick open; it was refused and waited a whole answer delay (~1050 ms). A wall
     * pause is about one ping: no pause over 150 ms, and a pause did happen.
     */
    private static volatile boolean between;
    private static boolean betweenInstalled;
    private static volatile int betweenSent;

    static void runWallPause(ClientGameTestContext ctx, List<String> f) throws Exception {
        // What his game sends BETWEEN ticks while the shot is paused (his logger, 12-04 02:19:31): the chunk batch ack after the
        // shot crossed into new chunks, and the mod's ping request each second. Each marks Blink's tick open until the next
        // tick end, and the break that came back then was refused and waited for its ping (1029 ms).
        ctx.runOnClient(mc -> {
            if (!betweenInstalled) {
                betweenInstalled = true;
                net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(m -> {
                    if (between && m.getConnection() != null && Boolean.TRUE.equals(dev.testkit.gametest.mod.Mod.staticCall(
                            "com.killer560.hub.blink.BlinkCharge", "shotPaused"))) {
                        m.getConnection().send(new net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket(9.0f));
                        betweenSent++;
                    }
                });
            }
        });
        betweenSent = 0;
        between = true;
        try {
            runPair(ctx, f, "s3-hisnow.route.txt", true);
        } finally {
            between = false;
        }
        System.out.println("[" + WALLPAUSE + "] " + betweenSent + " packet(s) sent between paused ticks");
        SimBossTests.expect(f, "a packet went between ticks while a shot was paused (the case acted)", betweenSent >= 1, true);
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile("charge SHOT paused ([0-9]+) ms");
        int worst = -1;
        int n = 0;
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher m = pat.matcher(l);
            if (m.find()) {
                n++;
                worst = Math.max(worst, Integer.parseInt(m.group(1)));
            }
        }
        System.out.println("[" + WALLPAUSE + "] " + n + " wall pause(s), longest " + worst + " ms");
        SimBossTests.expect(f, "a shot paused at a wall at least once (the case acted)", n >= 1, true);
        SimBossTests.expect(f, "no wall pause over 150 ms (longest " + worst + ")", worst <= 150, true);
    }

    static void runPair(ClientGameTestContext ctx, List<String> f, String route) throws Exception {
        runPair(ctx, f, route, true);
    }

    /** His S3 route with the REAL Breaker Aura on his live settings (the test breaker removes -2,111,93 and he slides into the lava), Blink on or off. */
    static void runPair(ClientGameTestContext ctx, List<String> f, String route, boolean blink) throws Exception {
        SimAp3Trace1112.realBreaker = true;
        SimAp3Trace1112.realBurst = true;
        boolean gate = blink && Ap3ShotSteer1027Cases.blinkOn(ctx);
        try {
            run(ctx, f, false, route, "s3-merged-1201.picks.txt");
        } finally {
            if (blink) {
                Ap3ShotSteer1027Cases.blinkOff(ctx, gate);
            }
        }
    }


    /** ap3-s2s3-1201: his S3 with the REAL Breaker Aura on the merged picks, without and with Blink Charge on (his Charge key; Auto Charge is forbidden in the boss)
     *  (his 12-01 setup): he must come up out of the lava shaft onto the terminal ledge (y 118+) with AP3 still running. */
    static final String REAL = "1201-sim-s3-realbreaker";

    static void runReal(ClientGameTestContext ctx, List<String> f, boolean charge) throws Exception {
        SimAp3Trace1112.realBreaker = true;
        SimAp3Trace1112.autoCharge = charge;
        SimAp3Trace1112.realBurst = !charge; // his live settings: Burst Multi Break, swap delay 1 (the Auto Charge case: aimed)
        run(ctx, f, false, "s3-lever-jump.route.txt", "s3-merged-1201.picks.txt");
        // The fault (12-01): the merged picks' -2,111,93 is the wall post the route's walk stops on at x -0.95; broken, he slid
        // to x -1.70, missed the lava bounce's hole and bounced under the ceiling. The Breaker must break -2,111,91 (the route
        // goes into it) and leave -2,111,93 standing.
        List<String> all = LogTap.since(mark);
        int end = 0;
        while (end < all.size() && !all.get(end).contains("[AP3] Stopped")) {
            end++;
        }
        List<String> log = all.subList(0, end); // while AP3 ran (the test stops it at the end)
        boolean dug91 = log.stream().anyMatch(l -> l.contains("START_DESTROY_BLOCK sent: pos=-2, 111, 91 "));
        boolean dug93 = log.stream().anyMatch(l -> l.contains("START_DESTROY_BLOCK sent: pos=-2, 111, 93 "));
        double westmost = SNAPS.stream().filter(s -> s.z() > 90.5 && s.z() < 94 && s.y() < 112).mapToDouble(Snap::x).min().orElse(0);
        System.out.println("[" + NAME + "] shaft walls: dug -2,111,91 " + dug91 + ", dug -2,111,93 " + dug93
                + String.format(Locale.ROOT, ", westmost x in the shaft %.2f", westmost));
        SimBossTests.expect(f, "Breaker Aura broke -2,111,91 (the route goes into it)", dug91, true);
        SimBossTests.expect(f, "Breaker Aura left -2,111,93 standing (the route's walk stops on its post)", dug93, false);
        SimBossTests.expect(f, "he stayed east of x -1.45 in the shaft (westmost " + String.format(Locale.ROOT, "%.2f", westmost) + ")",
                westmost > -1.45, true);
        String c = "Blink Charge charging when AP3 went on: " + SimAp3Trace1112.chargingAtStart;
        System.out.println("[" + NAME + "] " + c);
        if (charge && !SimAp3Trace1112.chargingAtStart) {
            System.out.println("[" + NAME + "] NOTE Auto Charge did not charge in the boss (accharge-noboss behavior)");
        }
        double top = SNAPS.stream().filter(s -> s.x() < 0.5 && s.z() > 86 && s.z() < 93).mapToDouble(Snap::y).max().orElse(0);
        SimBossTests.expect(f, "highest point in the lava shaft >= 118 (he came up onto the terminal ledge)", top >= 118, true);
    }

    /** 1202-sim-s3-lowlever: only the low lever is judged, with a long Secret Aura click delay. */
    static void runLow(ClientGameTestContext ctx, List<String> f) throws Exception {
        lowOnly = true;
        SimAp3Trace1112.auraCd = 250;
        try {
            run(ctx, f, false);
        } finally {
            lowOnly = false;
            SimAp3Trace1112.auraCd = 50;
        }
    }

    static void run(ClientGameTestContext ctx, List<String> f, boolean strict) throws Exception {
        run(ctx, f, strict, "s3-lever-jump");
    }

    static void run(ClientGameTestContext ctx, List<String> f, boolean strict, String fixture) throws Exception {
        boolean blink = !fixture.equals("s3-lever-jump");
        boolean gate = blink && Ap3ShotSteer1027Cases.blinkOn(ctx);
        try {
            run(ctx, f, strict, fixture + ".route.txt", "s3-lever-jump.picks.txt");
        } finally {
            if (blink) {
                if (blink) {
                Ap3ShotSteer1027Cases.blinkOff(ctx, gate);
            }
            }
        }
    }

    static void run(ClientGameTestContext ctx, List<String> f, boolean strict, String routeRes, String picksRes) throws Exception {
        String fixture = routeRes;
        Path tmp = Files.createTempDirectory("s3verify1201");
        Path route = tmp.resolve("route.json"), picks = tmp.resolve("picks.txt");
        for (String[] r : new String[][]{{routeRes, "route.json"}, {picksRes, "picks.txt"}}) {
            try (InputStream in = SimS3Verify1201.class.getResourceAsStream("/testkit-fixtures/sim-s3/" + r[0])) {
                if (in == null) {
                    f.add("fixture " + r[0] + " is missing from the testkit jar");
                    return;
                }
                Files.copy(in, tmp.resolve(r[1]), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        try {
            SimAp3Trace1112.verifyTrace = "s3v-" + fixture; // every tick (and Blink shot tick) to killer560s-mod-logs/ap3finder-1112/<KM_TRACE_DIR>/
            SimAp3Trace1112.noRotate = true; // AP3 routes assume Secret Aura No Rotate: a turning aura waits out a held walk and misses the low lever
            SimAp3Trace1112.verifyRoute(ctx, f, route, picks);
        } finally {
            SimAp3Trace1112.verifyTrace = null;
            SimAp3Trace1112.noRotate = false;
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.cheatutils.CheatUtilsConfig", "getInstance"),
                    "setAuraNoRotate", new Class<?>[]{boolean.class}, new Object[]{false}));
            armed = false;
            WireCapture.stop();
            WireCapture.describe = null;
        }
        if (SNAPS.isEmpty()) {
            f.add("no tick was sampled: the route never ran");
            return;
        }
        // ---- the class the mod sees, and the Mage to leap to
        long notHealer = SNAPS.stream().filter(s -> !s.cls().toUpperCase(Locale.ROOT).contains("HEALER")).count();
        SimBossTests.expect(f, "ticks where the mod's own class (PartyTracker.selfClass) was not Healer, of " + SNAPS.size(), notHealer, 0L);
        SimBossTests.expect(f, "a Mage among the Sim Teammates " + mates, mates.stream().anyMatch(m -> m.equalsIgnoreCase("Mage")), true);

        // ---- events (a tick is the Nth sample after AP3 went on)
        int lowClick = first(s -> s.wire().contains("UseItemOn@2,122,55"));
        int highClick = first(s -> s.wire().contains("UseItemOn@14,122,55"));
        int lowState = first(Snap::low), highState = first(Snap::high);
        int gateChat = first(s -> s.gates() > 0);
        int section4 = first(s -> s.section() >= 4);
        List<Integer> useItems = new ArrayList<>();
        for (Snap s : SNAPS) {
            for (String w : s.wire()) {
                if (w.equals("UseItem")) {
                    useItems.add(s.tick());
                }
            }
        }
        int menuClick = first(s -> s.wire().contains("ContainerClick"));
        int landed = first(s -> Math.abs(s.x() - MAGE_SPOT[0]) < 2.5 && Math.abs(s.y() - MAGE_SPOT[1]) < 2.5 && Math.abs(s.z() - MAGE_SPOT[2]) < 2.5);
        // The boom is a Superboom TNT dig of the gate (START and ABORT_DESTROY_BLOCK in one tick), the leap's use_item is the last use
        final int afterLow = Math.max(lowClick, 0);
        int boom = first(s -> s.tick() >= afterLow && s.wire().contains("PlayerAction"));
        int leap = useItems.isEmpty() ? -1 : useItems.get(useItems.size() - 1);
        System.out.println("[" + NAME + "] " + fixture + " ticks sampled " + SNAPS.size() + ", EVENT TICKS: low lever click " + lowClick + " (block flipped " + lowState + "), high lever click "
                + highClick + " (block flipped " + highState + "), boom use " + boom + " (gate chat " + gateChat + "), leap use " + leap
                + " (menu click " + menuClick + ", on the Mage's spot " + landed + "), section 4 from " + section4 + ", use_item ticks " + useItems);
        StringBuilder shaft = new StringBuilder();
        for (Snap s : SNAPS) {
            if (s.x() < 1.5 && s.z() < 96 && s.z() > 86) {
                shaft.append(String.format(Locale.ROOT, " t%d:%.2f,%.2f,%.2f", s.tick(), s.x(), s.y(), s.z()));
            }
        }
        System.out.println("[" + NAME + "] SHAFT" + shaft);
        for (Snap s : SNAPS) {
            if (s.tick() % 10 == 0 || s.tick() == SNAPS.size() - 1 || s.tick() >= 80 && s.tick() <= 125) {
                System.out.println("[" + NAME + "] pos t" + s.tick() + " " + String.format(Locale.ROOT, "%.2f,%.2f,%.2f", s.x(), s.y(), s.z()));
            }
        }
        for (Snap s : SNAPS) {
            if (!s.wire().isEmpty()) {
                System.out.println("[" + NAME + "] t" + s.tick() + " " + String.format(Locale.ROOT, "%.2f,%.2f,%.2f", s.x(), s.y(), s.z()) + " sec" + s.section() + " " + s.wire());
            }
        }
        // The section tracker follows the sim to S3 (it sat on section 1 until s3-verify-1201, so no S3 lever was ever clicked).
        SimBossTests.expect(f, "P3SectionTracker section on the first sampled tick", SNAPS.get(0).section(), 3);
        SimBossTests.expect(f, "low S3 lever flicked on the wire", lowClick >= 0, true);
        SimBossTests.expect(f, "low S3 lever block changed state", lowState >= 0, true);
        if (lowOnly) {
            return;
        }
        if (strict) {
            // Secret Aura's first lever click goes with no look (the route faces away from both), which arms GrimAC RotationPlace's
            // buffer (util/GrimHitBuffer, javap'd from 2.3.74): the second one is held until ten aimed block clicks, so the route
            // as installed flicks one lever only. The route needs a yaw at the second lever's click that a pitch-only look reaches, or a tick with no keys.
            SimBossTests.expect(f, "high S3 lever flicked on the wire", highClick >= 0, true);
            SimBossTests.expect(f, "high S3 lever block changed state", highState >= 0, true);
        }
        SimBossTests.expect(f, "the gate-destroyed line came", gateChat >= 0, true);
        SimBossTests.expect(f, "gate 3's arch cells left on the server", SimAp3Trace1112.lastArch, 0);
        SimBossTests.expect(f, "the boom (a dig of the gate) went out", boom >= 0, true);
        SimBossTests.expect(f, "the leap's use_item went out", leap >= 0, true);
        SimBossTests.expect(f, "gate chat line within 2 ticks of the boom", gateChat >= boom && gateChat <= boom + 2, true);
        SimBossTests.expect(f, "the leap landed on the Mage's S4 spot (the leap goes out once S3 is done)", landed >= 0, true);
        if (strict) {
            SimBossTests.expect(f, "P3 reached section 4 (S3 done)", section4 >= 0, true);
            SimBossTests.expect(f, "boom, low lever, high lever and leap on four different ticks",
                    new java.util.HashSet<>(List.of(boom, lowClick, highClick, leap)).size(), 4);
        } else if (lowClick >= 0 && boom >= 0 && leap >= 0) {
            SimBossTests.expect(f, "boom, low lever and leap on three different ticks",
                    new java.util.HashSet<>(List.of(boom, lowClick, leap)).size(), 3);
        }
    }
}
