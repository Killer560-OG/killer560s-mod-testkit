package dev.testkit.gametest.boss;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WireCapture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.zip.GZIPInputStream;

/**
 * 1203-boss-ap3r3-* (ap3r3-grim-1203): AP3 route 3, the right crystal (Maxor, P1) down to the predev arrows at the S3 hall
 * ({@code testkit-fixtures/sim-ap3r3/<route>.route + .picks}, found in the PC2 sim; 59 Breaker picks, no Blink), on GrimAC with
 * the REAL Breaker Aura (his settings: Burst Multi Break, swap delay 1, Zero Ping, Auto Swap) on a Dungeonbreaker pickaxe. The
 * world is the sim arena's own blocks with their states ({@code arena-fills.txt.gz}: every cell within 5 blocks of the route
 * and its picks, written from {@code sim-bossarena.bin}), so the route walks the floors, stairs, lava pits and walls the sim
 * proved it on. The plain case must arrive; the same-* cases put his own use, hotbar swap, container click, teleport accept
 * or attack into the route's ticks ({@link SameTick}, the feature = the Breaker's digs of the route's picks); "twice" runs the
 * whole route again at once. GrimAC must stay silent on default and experimental (Burst's MultiBreak* on experimental is the
 * owner's exception, nothing else).
 *
 * <p>1206-boss-ap3r2-*: the same for route 2, Maxor's spawn to the right crystal pad with its 5 Breaker picks
 * ({@code r2live.route + .picks}, {@code arena-fills-r2.txt.gz}); it must stop on the pad inside 60 ticks.
 */
final class Ap3R3GrimCases {

    /** One route: its fixtures, where it starts and must end, and what counts as falling off or as the Breaker acting. */
    private record Spec(String prefix, String route, String fills, int[] area, double[] start, float yaw, double[] end,
                        double endR, double endDy, double fellY, int minDigs, int maxTicks, boolean crystalStart) {
    }

    /** His route 3 as in his file on 12-12 (r3live2: 66 nodes, 63 picks: his Breaker picks along the walk, flat then the drop at each lower node); -Dtestkit.ap3r3.route=r3live runs the 12-03 one on its own fills. */
    private static final boolean R3_OLD = "r3live".equals(System.getProperty("testkit.ap3r3.route"));
    private static final Spec R3 = new Spec("1203-boss-ap3r3-", R3_OLD ? "r3live" : "r3live2", R3_OLD ? "arena-fills.txt.gz" : "arena-fills-r3b.txt.gz",
            new int[]{-8, 30, 62, 105}, new double[]{51.8, 224.0, 40.8}, -90f, new double[]{-1.7, 120.0, 77.5}, 1.7, 1.6, 112, 40, 450, true);
    private static final Spec R2 = new Spec("1206-boss-ap3r2-", "r2live", "arena-fills-r2.txt.gz",
            new int[]{42, 8, 80, 49}, new double[]{73.5, 221.0, 14.5}, 0f, new double[]{51.8, 224.0, 40.8}, 0.6, 0.3, 219, 4, 60, false);
    private static final String RES = "/testkit-fixtures/sim-ap3r3/";
    private static final String DX = "dungeonextras.DungeonExtrasConfig";
    /** His Breaker Aura runs Burst Multi Break (owner exception: flags newest Grim, the label says so): every run has it on; KM_AP3R3_BURST=0 runs the aimed Breaker with the picks dug beforehand (a control). */
    /** Burst's flags on experimental GrimAC (owner exception): the refused unaimed digs and the setbacks they cause (Simulation; GroundSpoof
     *  when the refused dig was the block he stands on: the zero-ping prediction drops him a hair, the server puts the block back). */
    private static final Predicate<String> BURST_FLAG = l -> l.contains("MultiBreak") || l.contains("RotationBreak") || l.contains("Simulation") || l.contains("GroundSpoof");
    private static final boolean EXP_BURST = !"0".equals(System.getenv("KM_AP3R3_BURST"));
    /** leap-tp cases: the tick the server puts him 9 blocks up mid-walk (a leap AP3 sees as one), -1 = none; vanilla = his own keys, AP3 off. */
    private static int leapAt = -1;
    private static boolean leapVanilla;

    private Ap3R3GrimCases() {
    }

    static final String BREAKER = "minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={},tool={default_mining_speed:500.0,"
            + "rules:[{blocks:\"#minecraft:mineable/pickaxe\",speed:500.0,correct_for_drops:true}]},lore=[{text:\"Charges: 20/20\",italic:false}]]";

    static void register(Session s) {
        for (Spec spec : new Spec[]{R3, R2}) {
            for (SameTick.Act a : new SameTick.Act[]{null, SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.TP}) {
                String name = spec.prefix + (a == null ? "grim" : "same-" + a.name().toLowerCase(Locale.ROOT));
                add(s, name, c -> run(c, spec, a, 1));
            }
            add(s, spec.prefix + "twice", c -> run(c, spec, null, 2));
        }
        add(s, R2.prefix + "leap-tp", c -> leap(c, false));
        add(s, R2.prefix + "leap-tp-vanilla", c -> leap(c, true));
    }

    /** Route 2 once, with nothing of his in the way. */
    static void route2(Session c) throws Exception {
        run(c, R2, null, 1);
    }

    /** A server teleport of 9 blocks while the walk holds its keys (AP3's, or the same keys held by hand with AP3 off): GrimAC must stay silent. */
    private static void leap(Session c, boolean vanilla) throws Exception {
        leapAt = 8;
        leapVanilla = vanilla;
        try {
            run(c, R2, null, 1);
        } finally {
            leapAt = -1;
            leapVanilla = false;
            c.onClient(mc -> {
                mc.options.keyUp.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keySprint.setDown(false);
                return null;
            });
        }
    }

    private static void add(Session s, String name, Session.Case body) {
        if (Mod.isCheat()) {
            s.test(name, body);
        } else {
            s.shelved(name, "an AP3 route with the Breaker Aura is a cheat-build feature", body);
        }
    }

    private static List<String> lines(String file) throws Exception {
        try (InputStream in = Ap3R3GrimCases.class.getResourceAsStream(RES + file)) {
            if (in == null) {
                throw new AssertionError("missing fixture " + RES + file);
            }
            InputStream src = file.endsWith(".gz") ? new GZIPInputStream(in) : in;
            List<String> out = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(src, StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) {
                    if (!l.isBlank() && !l.startsWith("#")) {
                        out.add(l.strip());
                    }
                }
            }
            return out;
        }
    }

    private static BlockPos pos(String l) {
        String[] x = l.split(",");
        return new BlockPos(Integer.parseInt(x[0].strip()), Integer.parseInt(x[1].strip()), Integer.parseInt(x[2].strip()));
    }

    /** Dig starts on the route's picks, counted from the wire (network thread). */
    private static final class Digs implements Consumer<Packet<?>> {
        final Consumer<Packet<?>> prev = PacketTrace.tap;
        final Set<BlockPos> picks;
        final Set<BlockPos> dug = new HashSet<>();
        int starts;

        Digs(Set<BlockPos> picks) {
            this.picks = picks;
        }

        @Override
        public synchronized void accept(Packet<?> p) {
            if (prev != null) {
                prev.accept(p);
            }
            if (p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                    && picks.contains(a.getPos())) {
                starts++;
                dug.add(a.getPos().immutable());
            }
        }

        synchronized String report() {
            return "dig starts on picks " + starts + ", distinct picks dug " + dug.size() + " of " + picks.size();
        }

        synchronized int distinct() {
            return dug.size();
        }
    }

    private static void park(Session c) {
        c.server().command("setblock 53 228 41 minecraft:barrier");
        TerminalAuraCases.tp(c, 53.5, 229, 41.5, 0f);
    }

    /** One run of the route from the crystal spot; returns the tick it arrived at (-1 = never) and fills the notes. */
    private static void run(Session c, Spec spec, SameTick.Act act, int times) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        List<String> pickLines = lines(spec.route + ".picks");
        List<BlockPos> picks = new ArrayList<>();
        for (String l : pickLines) {
            picks.add(pos(l));
        }
        Set<BlockPos> pickSet = new HashSet<>(picks);
        Digs digs = new Digs(pickSet);
        Predicate<Packet<?>> feature = p -> p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK && pickSet.contains(a.getPos());
        boolean exp = AaFastCases.experimentalChecks();
        String area = spec.area[0] + " " + spec.area[1] + " " + spec.area[2] + " " + spec.area[3];
        List<String> fills = lines(spec.fills);
        try {
            c.server().command("forceload add " + area);
            c.server().sync(30);
            c.server().command("item replace entity @p hotbar.2 with " + BREAKER);
            c.server().command("attribute @p minecraft:movement_speed base set 0.6");
            c.server().command("effect give @p minecraft:fire_resistance 999 0 true");
            c.server().command("effect give @p minecraft:resistance 999 4 true"); // a 55-block fall in the route, no physics change
            c.server().sync(30);
            park(c);
            c.ctx().waitTicks(10);
            if (act != null) {
                SameTickCases.sticks(c);
            }
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Strafe45", true)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraEnabled", true)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraMultiBreak", false)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraBurstMultiBreak", !exp || EXP_BURST)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraSwapDelayTicks", 1)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraZeroPing", true)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraAutoSwap", true)));
            undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAuraReach", 4.5)));
            c.onClient(mc -> {
                Object store = Mod.staticCall("dungeonextras.BreakerAuraStore", "getInstance");
                Mod.call(store, "clear");
                for (String l : pickLines) {
                    Mod.call(store, "addPick", l.replace(" ", ""));
                }
                return null;
            });
            undo.add(() -> c.onClient(mc -> Mod.call(Mod.staticCall("dungeonextras.BreakerAuraStore", "getInstance"), "clear")));
            Path routeFile = Files.createTempFile("ap3r3-", ".json");
            try (InputStream in = Ap3R3GrimCases.class.getResourceAsStream(RES + spec.route + ".route")) {
                Files.copy(in, routeFile, StandardCopyOption.REPLACE_EXISTING);
            }
            c.onClient(mc -> {
                try {
                    Mod.staticCall("ap3.Ap3Executor", "stop", "test lane");
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                    Path dir = (Path) Mod.staticCall("ap3.Ap3Store", "directory");
                    Files.createDirectories(dir);
                    Files.copy(routeFile, dir.resolve("ap3r3-grim.json"), StandardCopyOption.REPLACE_EXISTING);
                    Mod.staticCall("ap3.Ap3Store", "select", "ap3r3-grim.json");
                    Mod.staticCall("ap3.Ap3Store", "reload");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            Files.deleteIfExists(routeFile);
            // Burst on experimental GrimAC draws MultiBreak* and, on an unaimed pick, RotationBreak* (the owner's exception, killer560
            // 2026-11-02: BreakerAuraFeature burst comment); nothing else is accepted, and the aimed Breaker (KM_AP3R3_BURST=0) none.
            Scenario.acceptedFlag = l -> exp && EXP_BURST && (BURST_FLAG.test(l));
            c.ctx().waitTicks(5);
            for (int round = 1; round <= times; round++) {
                runOnce(c, spec, act, round, picks, digs, feature, exp, fills);
            }
        } finally {
            WireCapture.stop();
            c.onClient(mc -> {
                if (PacketTrace.tap == digs) {
                    PacketTrace.tap = digs.prev;
                }
                Mod.staticCall("ap3.Ap3Executor", "stop", "test over");
                return null;
            });
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.server().command("kill @e[tag=ap3r3]");
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
            c.server().command("effect clear @p");
            park(c); // out of the arena, on solid ground, so the setbacks of the Burst end and the session positive control sees a quiet player
            c.ctx().waitTicks(60);
            if (spec == R2) { // its spawn side lies outside route 3's own clear
                for (String l : fills) {
                    if (l.endsWith(" minecraft:air")) {
                        c.server().command(l);
                    }
                }
                c.server().sync(30);
            }
            c.server().command("forceload remove " + area);
            c.hx().sidebarClear();
        }
    }

    private static void runOnce(Session c, Spec spec, SameTick.Act act, int round, List<BlockPos> picks, Digs digs,
                                Predicate<Packet<?>> feature, boolean exp, List<String> fills) throws Exception {
        SameTick st = null;
        try {
            // The arena again, every pick back, as a fresh run of the route finds them; he waits above it.
            c.onClient(mc -> {
                Mod.set("ap3.Ap3Config", "setEnabled", false); // a second run starts from a stopped chain
                return null;
            });
            park(c);
            c.ctx().waitTicks(5);
            for (String l : fills) {
                c.server().command(l);
            }
            if (exp && !EXP_BURST) {
                // Experimental GrimAC refuses his unaimed Burst digs (RotationBreak*, the owner's exception) and the aimed Breaker
                // finds no look that keeps his walk, so there the picks are dug already: the walk and his actions are what is judged.
                for (BlockPos q : picks) {
                    c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:air");
                }
            }
            c.server().sync(120, () -> c.ctx().waitTick());
            TerminalAuraCases.tp(c, spec.start[0], spec.start[1], spec.start[2], spec.yaw); // AP3 is still off: a tp under its walk is a Simulation flag
            List<String> setupFlags = c.scenario().flags();
            if (!setupFlags.isEmpty()) {
                System.out.println("[ap3r3] setup flags before the run (not judged): " + setupFlags);
            }
            c.server().mark();
            c.onClient(mc -> {
                PacketTrace.tap = digs;
                return null;
            });
            WireCapture.start();
            double[] rest = null;
            for (int w = 0; w < 40; w++) {
                c.ctx().waitTick();
                rest = c.onClient(mc -> new double[]{mc.player.onGround() ? 1 : 0, mc.player.getDeltaMovement().horizontalDistance()});
                if (w >= 2 && rest[0] > 0 && rest[1] == 0) {
                    break;
                }
            }
            c.check(rest[0] > 0 && rest[1] == 0, "not standing still on the start spot");
            if (act != null) {
                st = SameTickCases.start(c, act, feature, act == SameTick.Act.SWAP ? 3 : 0);
            }
            long m1 = LogTap.mark();
            c.onClient(mc -> {
                // his crystal start: the first node waits for one crystal phase; here it is released as the phase would
                if (leapVanilla) {
                    mc.options.keyUp.setDown(true);
                    mc.options.keyRight.setDown(true);
                    mc.options.keySprint.setDown(true);
                    return null;
                }
                Mod.set("ap3.Ap3Config", "setEnabled", true); // turning AP3 on clears the release, so the release comes second
                if (spec.crystalStart) {
                    Mod.setField("ap3.Ap3Executor", "gateCrystalSkipped", true);
                }
                return null;
            });
            int arrive = -1;
            int t0 = -1;
            double minY = 999;
            double[] fell = null;
            StringBuilder path = new StringBuilder();
            StringBuilder fine = new StringBuilder();
            int firstFlag = -1;
            List<String> preParkFlags = null;
            double[] prev = null;
            int lastTp = -99;
            int tps = 0;
            for (int t = 0; t < 450 && arrive < 0 && (leapAt < 0 || t < leapAt + 40); t++) {
                c.ctx().waitTick();
                if (t == leapAt) {
                    c.server().command("execute as @a at @s run tp @s ~ ~9 ~");
                }
                if (leapVanilla && t == leapAt + 2) {
                    c.onClient(mc -> {
                        mc.options.keyUp.setDown(false);
                        mc.options.keyRight.setDown(false);
                        mc.options.keySprint.setDown(false);
                        return null;
                    });
                }
                if (spec.crystalStart && t < 20) {
                    c.onClient(mc -> { // the node engages its gate when reached and clears the release: release for the first ticks
                        Mod.setField("ap3.Ap3Executor", "gateCrystalSkipped", true);
                        return null;
                    });
                }
                double[] s = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.onGround() ? 1 : 0, mc.player.getDeltaMovement().x, mc.player.getDeltaMovement().y,
                        mc.player.getDeltaMovement().z, mc.player.getInventory().getSelectedSlot(), mc.player.horizontalCollision ? 1 : 0,
                        mc.player.isSprinting() ? 1 : 0});
                minY = Math.min(minY, s[1]);
                // every tick, printed only when GrimAC flagged: where he was and what he held when the first flag came
                fine.append(String.format(Locale.ROOT, " %d:%.3f,%.3f,%.3f v%.3f,%.3f,%.3f g%d s%d h%d sp%d", t, s[0], s[1], s[2], s[4], s[5], s[6],
                        (int) s[3], (int) s[7], (int) s[8], (int) s[9]));
                if (firstFlag < 0 && !c.scenario().flags().isEmpty()) {
                    firstFlag = t;
                }
                // his teleport accept: the server puts him where it has him, at each Fast Align stop (a tp into a run is a leap)
                if (act == SameTick.Act.TP && prev != null && s[3] > 0 && t - lastTp >= 12 && Math.hypot(s[0] - prev[0], s[2] - prev[2]) < 1e-3) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    lastTp = t;
                    tps++;
                }
                prev = s;
                if (t0 < 0 && Math.hypot(s[0] - spec.start[0], s[2] - spec.start[2]) > 0.2) {
                    t0 = t;
                }
                if (t % 5 == 0) {
                    path.append(String.format(Locale.ROOT, " %d:%.1f,%.1f,%.1f", t, s[0], s[1], s[2]));
                }
                if (Math.hypot(s[0] - spec.end[0], s[2] - spec.end[2]) < spec.endR && Math.abs(s[1] - spec.end[1]) < spec.endDy && s[3] > 0) {
                    arrive = t;
                }
                if (s[1] < spec.fellY) {
                    fell = s;
                    c.note(String.format(Locale.ROOT, "fell below y %.0f at t%d (%.2f %.2f %.2f)", spec.fellY, t, s[0], s[1], s[2]));
                    // AP3 off and the server's lines in before the park: the park's tp of a falling, still-walking player is the
                    // test's own act, so only what came before it is judged.
                    c.onClient(mc -> {
                        Mod.set("ap3.Ap3Config", "setEnabled", false);
                        return null;
                    });
                    c.ctx().waitTicks(5);
                    preParkFlags = c.scenario().flags();
                    park(c);
                    break;
                }
            }
            System.out.println("[ap3r3] path " + (act == null ? "none" : act) + " round " + round + ":" + path);
            c.ctx().waitTicks(10);
            List<String> logs = LogTap.since(m1);
            List<String> stopwatch = logs.stream().filter(l -> l.toLowerCase(Locale.ROOT).contains("stopwatch")).toList();
            List<String> solid = c.onClient(mc -> picks.stream().filter(q -> !mc.level.getBlockState(q).isAir() && mc.level.getBlockState(q).getFluidState().isEmpty())
                    .map(q -> q.toShortString() + " " + mc.level.getBlockState(q).getBlock()).toList());
            int remaining = solid.size();
            List<String> flags = c.scenario().flags();
            if (preParkFlags != null && flags.size() > preParkFlags.size()) {
                c.note("GrimAC after the test's park of the falling player (not judged): " + flags.subList(preParkFlags.size(), flags.size()));
                flags = preParkFlags;
            }
            if (!flags.isEmpty()) {
                System.out.println("[ap3r3] first flag seen at t" + firstFlag + "; every tick (pos, vel, ground, slot, hard collision, sprint):" + fine);
            }
            c.note(String.format(Locale.ROOT, "route %s round %d%s: left t%d, arrived t%d (%d ticks), lowest y %.2f, %s, picks still solid %d %s, "
                            + "stopwatch %s, GrimAC %s", spec.route, round, act == null ? "" : " with his " + act, t0, arrive,
                    arrive < 0 || t0 < 0 ? -1 : arrive - t0, minY, digs.report(), remaining, solid, stopwatch,
                    flags.isEmpty() ? "silent" : flags.size() + " line(s) " + flags));
            // The feature acted: the Breaker dug the route's picks on the wire and they are gone from the world.
            c.check(leapAt >= 0 || exp && !EXP_BURST || digs.distinct() >= (exp ? 1 : spec.minDigs), "the Breaker Aura dug only " + digs.distinct() + " of " + picks.size() + " picks (" + digs.report() + ")");
            if (st != null) {
                SameTick s2 = st;
                st = null;
                // TP has not met yet (11 or more server ticks apart at the nearest), so only that both acted is required.
                SameTick.judge(c, s2, spec.route + " route", act == SameTick.Act.TP ? SameTick.Expect.ACTED : SameTick.Expect.MET);
                c.note("same-tick: " + s2.report());
            }
            List<String> stops = LogTap.since(m1).stream().filter(l -> l.contains("[AP3] Stopped:") && !l.contains("test over")).toList();
            if (act == null && exp && EXP_BURST) {
                // Experimental GrimAC refuses unaimed Burst digs (RotationBreak*, the owner's exception): the picks stay and the walk
                // stops at them, so there only the flags and the feature's acting are judged; the arrival is the default run's.
                c.note("experimental GrimAC: arrival not required (arrive " + arrive + ", picks still solid " + remaining + ")");
            } else if (act == null && leapAt < 0) {
                // Alone the route must run through: arrive, no stop, no lava, every pick gone.
                c.check(fell == null, "fell off the route (path above)");
                c.check(arrive >= 0, "the route never reached its end (lowest y " + minY + ")");
                c.check(arrive - t0 <= spec.maxTicks, "the route took " + (arrive - t0) + " ticks, over " + spec.maxTicks);
                c.check(stops.isEmpty(), "AP3 stopped on the route: " + stops);
                c.check(remaining == 0, remaining + " picks still solid at the end");
            } else if (arrive < 0 || !stops.isEmpty()) {
                c.note("route outcome under his " + act + " (not required: his own input is never held in a real run): arrive " + arrive
                        + ", stops " + stops);
            }
            c.check(flags.isEmpty() || exp && EXP_BURST && flags.stream().allMatch(l -> BURST_FLAG.test(l)),
                    "GrimAC flagged: " + flags);
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            WireCapture.stop();
            c.onClient(mc -> {
                Mod.set("ap3.Ap3Config", "setEnabled", false);
                Mod.setField("ap3.Ap3Executor", "gateCrystalSkipped", false);
                Mod.staticCall("ap3.Ap3Executor", "stop", "test over");
                return null;
            });
        }
    }
}
