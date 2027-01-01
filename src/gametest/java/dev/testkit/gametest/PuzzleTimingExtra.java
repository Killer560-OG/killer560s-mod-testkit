package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * The tick gaps an auto puzzle leaves between its own packets (mod branch puzzles-nowait-1015). killer560's standing
 * rule: automation acts the very next tick, no fixed safety waits; match a human's packets instead. Auto Water's
 * branch (water-late-1015) found two kinds of wait in the shared code, and this measures both in any puzzle room:
 * <ul>
 *   <li><b>fixed waits</b>: the gap from a block click to the next item use (a warp), from the sneak going down to the
 *   warp's use, and from a landing to the next action (click, warp or shot) - each must be 1 tick: the tick of the
 *   click, the sneak or the landing prepares (turn, sneak), the next one acts;</li>
 *   <li><b>the camera wait</b>: {@code util/TurnFirst} holding a turn up to 10 ticks because an auto's OWN free camera
 *   reads as "somebody else is turning him" - read straight off the puzzle autos' {@code TurnFirst} (its
 *   {@code foreignWait} counter) every tick, so a waited tick is counted whatever its cause; and the gap from the moment
 *   a click became possible (a landing, a sneak let go, the auto's own "ready" signal) to the click.</li>
 * </ul>
 * Recorded on the client thread: every serverbound packet is stamped with the client tick in progress (END_CLIENT_TICK
 * counts them, the auto acts at START), a landing is a jump of more than 0.9 blocks between two ticks (an etherwarp, or
 * an Ice Fill hop), and an optional per-room probe whose value changing is a "ready" moment (Tic Tac Toe's next move
 * appearing, Ice Path's silverfish stopping). A shot is skipped from the landing gap while the Shoot cooldown since the
 * last shot still ran (his setting, not a wait). The verdict refuses to pass unless the room solved (the base) and the
 * case measured the pairs it names ({@link #need}).
 */
final class PuzzleTimingExtra extends SolveExtra {

    enum Kind { CLICK, WARP, SHOT, MAP_WARP, SHIFT_DOWN, SHIFT_UP, LAND, READY, CAMERA_WAIT, VOLLEY_START, VOLLEY_END, GATE, BROKE, MENDED }

    record Ev(long tick, Kind kind, String info) {
    }

    /** Which gaps a case must have measured at least once (and which it judges). */
    enum Pair { CLICK_USE, SNEAK_USE, LAND_ACT, READY_CLICK, VOLLEY_NEXT, SHOT_GAP }

    private static final String UTIL = "com.killer560.hub.autopuzzles.AutoPuzzleUtil";

    // ---- recorded on the client thread ----
    private static volatile boolean recording;
    private static boolean hooked;
    private static long ended;
    private static Vec3 lastPos;
    private static Boolean lastShift;
    private static String lastProbe;
    private static int lastWait;
    private static long logMark;
    private static int noArrowLines;
    private static Function<Minecraft, String> probe;
    private static Function<Minecraft, Boolean> gateProbe;
    private static Boolean lastGate;
    private Function<Minecraft, Boolean> gate;
    private static final List<Ev> EVENTS = new ArrayList<>();

    private final List<Pair> need;
    private final Function<Minecraft, String> roomProbe;
    private final SolveExtra inner;
    /** Which actions the landing and ready gaps are judged for (all are printed). */
    private java.util.function.Predicate<Ev> judged = e -> true;
    private final java.util.function.BiConsumer<Object, Object> settings;
    private java.util.function.Consumer<Packet<?>> oldTap;
    private boolean installed;
    private int configures;
    private String summary = "not evaluated";
    /** The shortbow shot cooldown at the cap, no stat widget in the test world (shotcd-auto-1130): 5 ticks. */
    private int cooldownTicks = 5;
    /** The longest the auto may wait between shots: the cooldown plus the 4 ticks AttackCooldown learns from shots that made no arrow (the sim's arrows are not entities there). */
    private static final int BACKOFF_MAX = 4;

    /**
     * @param need      the gaps that must have been measured (every measured gap is judged)
     * @param roomProbe client-thread reading whose change is a "ready" moment, or null
     * @param inner     another case's extra run alongside (a reward-chest claim), or null
     * @param settings  extra settings (auto-puzzles config, cheat-utils config), or null
     */
    PuzzleTimingExtra(List<Pair> need, Function<Minecraft, String> roomProbe, SolveExtra inner,
                      java.util.function.BiConsumer<Object, Object> settings) {
        this.need = need;
        this.roomProbe = roomProbe;
        this.inner = inner;
        this.settings = settings;
    }

    /**
     * A block reading that keeps a chest shut until it reads TRUE (Water Board: the walkway layers down,
     * waterboard-chest-timed-click-1126). Its flip to TRUE is a GATE moment; a chest click is timed from the later of its
     * ready moment and the last gate before it. Read at END of tick t: a block packet is handled before START of t, where
     * the auto runs, so the auto could act on it in t itself.
     */
    PuzzleTimingExtra gate(Function<Minecraft, Boolean> g) {
        this.gate = g;
        return this;
    }

    /**
     * One extra tick between a sneak and the warp use (and so click -> use when the sneak rides the click's tick) is
     * allowed: AutoReposition waits one tick for the sneak to age when no look lands on the spot from both the standing
     * and the crouched eye (mod fd183aef1, Hypixel casts a use the tick after the sneak from the standing eye).
     */
    PuzzleTimingExtra sneakAgeWait() {
        this.sneakBound = 2;
        return this;
    }

    /**
     * Three ticks from a click to the warp use after it, and as many from the sneak that rides the click's tick: Hypixel
     * ignores many of the warps used sooner after a click with the same item (mod water-refusedwarps-1223). That no warp
     * goes sooner is what the -warpgap1223 cases ask.
     */
    PuzzleTimingExtra clickWarpWait() {
        this.sneakBound = 3;
        return this;
    }

    private int sneakBound = 1;

    /** The reward chest click after the room's puzzle is Auto Clear's map walk, not the auto's own wait: not judged (blazemiss-lower-timing, acstall-1204). */
    PuzzleTimingExtra skipReadyClick() {
        this.readyClickJudged = false;
        return this;
    }

    private boolean readyClickJudged = true;

    /** Ice Path: what follows its landings is a hit on the silverfish, which is no {@link Kind} here (1223-icepath-speed times it). */
    PuzzleTimingExtra skipLandAct() {
        this.landActJudged = false;
        return this;
    }

    private boolean landActJudged = true;

    /** Judge the landing and ready gaps only for actions {@code p} accepts (Water Board: the reward chest's click). */
    PuzzleTimingExtra judgeOnly(java.util.function.Predicate<Ev> p) {
        this.judged = p;
        return this;
    }

    /** Whether an ice section was broken (from the auto noticing it until its ice was back) anywhere in {@code from..to}. */
    private static boolean brokenBetween(List<Ev> ev, long from, long to) {
        long broke = Long.MAX_VALUE;
        for (Ev b : ev) {
            if (b.kind() == Kind.BROKE) {
                broke = b.tick();
            } else if (b.kind() == Kind.MENDED) {
                if (broke <= to && b.tick() >= from) {
                    return true;
                }
                broke = Long.MAX_VALUE;
            }
        }
        return broke <= to;
    }

    @Override
    void begin(String name, long mark) {
        super.begin(name, mark);
        if (inner != null) {
            inner.begin(name, mark);
        }
    }

    private static void add(long tick, Kind kind, String info) {
        synchronized (EVENTS) {
            EVENTS.add(new Ev(tick, kind, info));
        }
    }

    private static void onEnd(Minecraft mc) {
        if (!recording || mc.player == null) {
            return;
        }
        long t = ++ended;
        Vec3 pos = mc.player.position();
        if (lastPos != null && pos.distanceToSqr(lastPos) > 0.81) {
            add(t, Kind.LAND, String.format(Locale.US, "%.1f block(s)", Math.sqrt(pos.distanceToSqr(lastPos))));
        }
        lastPos = pos;
        if (watchVolleys) {
            watchVolleys(mc, t);
        }
        if (probe != null) {
            String v;
            try {
                v = probe.apply(mc);
            } catch (Throwable e) {
                v = "probe failed: " + e;
            }
            if (v != null && !v.equals(lastProbe)) {
                // Read at END of tick t, after the auto's START tick ran: the auto can first act on it at t + 1.
                add(t + 1, Kind.READY, v);
            }
            lastProbe = v;
        }
        if (gateProbe != null) {
            Boolean g;
            try {
                g = gateProbe.apply(mc);
            } catch (Throwable e) {
                g = null;
            }
            if (Boolean.TRUE.equals(g) && Boolean.FALSE.equals(lastGate)) {
                add(t, Kind.GATE, "walkway clear");
            }
            lastGate = g;
        }
        // The mod's own "a reward chest is there to click" line (RewardChest picks it the tick it appears).
        long m = LogTap.mark();
        if (m != logMark) {
            for (String l : LogTap.since(logMark)) {
                if (l.contains("[AutoPuzzles]") && l.contains(": reward chest at ")) {   // not the sim's own line
                    add(t, Kind.READY, "reward chest picked"); // logged by the auto at START of this tick
                }
                // At delay 1 with Adaptive off two hops may share a server tick and break an ice section, as on Hypixel.
                if (l.contains("[AutoIceFill] recovery: section") && l.contains(" broke (")) {
                    add(t, Kind.BROKE, "ice section broke");
                }
                if (l.contains("[AutoIceFill] recovery: section") && l.contains(" regenerated after ")) {
                    add(t, Kind.MENDED, "ice section back");
                }
                if (l.contains("shot made no arrow")) {
                    noArrowLines++;
                }
            }
            logMark = m;
        }
        int w = foreignWait();
        if (w > 0 && w != lastWait) {
            add(t, Kind.CAMERA_WAIT, "TurnFirst foreignWait " + w);
        }
        lastWait = w;
    }

    // ---- the volleys' own arrows (Blaze rooms), watched by the test, never read from the mod ----
    private static volatile boolean watchVolleys;
    /** arrow id -> {volley number, x, y, z}; an arrow leaves this map when it has ENDED. */
    private static final java.util.Map<Integer, double[]> ARROWS = new java.util.HashMap<>();
    private static final java.util.Set<Integer> ARROWS_SEEN = new java.util.HashSet<>();
    private static final java.util.Map<Integer, Integer> VOLLEY_LEFT = new java.util.HashMap<>();
    private static int volleyCount;
    private static long lastShotTick = Long.MIN_VALUE / 4;
    private static int lastShotVolley = -1;

    /**
     * Every arrow that appears within 4 blocks of his eye in its first 4 ticks is one of his, and belongs to the volley of
     * the last SHOT before it. An arrow has ENDED when the client no longer has it (the server removed it: a hit, or
     * BlazeMiss refusing one), when it did not move over a tick (stuck in a block), or 40 blocks out. A volley ends with
     * its last arrow. This is the latest moment its result can be known; the mod is free to know it earlier (an arrow
     * flying away from the target), which reads as a gap of 0 or less.
     */
    private static void watchVolleys(Minecraft mc, long t) {
        Vec3 eye = mc.player.getEyePosition();
        java.util.Set<Integer> added = new java.util.HashSet<>();
        for (var a : mc.level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class,
                new net.minecraft.world.phys.AABB(eye, eye).inflate(4.0), a -> a.tickCount <= 4)) {
            if (ARROWS_SEEN.add(a.getId())) {
                if (lastShotVolley < 0) {
                    lastShotVolley = ++volleyCount; // the first arrow after a shot opens its volley
                    add(t, Kind.VOLLEY_START, "#" + lastShotVolley);
                }
                int v = lastShotVolley;
                VOLLEY_LEFT.merge(v, 1, Integer::sum);
                ARROWS.put(a.getId(), new double[]{v, a.getX(), a.getY(), a.getZ()});
                added.add(a.getId());
            }
        }
        var it = ARROWS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (added.contains(e.getKey())) {
                continue;
            }
            double[] d = e.getValue();
            net.minecraft.world.entity.Entity a = mc.level.getEntity(e.getKey());
            boolean ended = a == null || a.isRemoved() || a.position().distanceTo(eye) > 40.0
                    || a.position().distanceToSqr(d[1], d[2], d[3]) < 1.0e-4;
            if (!ended) {
                d[1] = a.getX();
                d[2] = a.getY();
                d[3] = a.getZ();
                continue;
            }
            it.remove();
            int v = (int) d[0];
            if (VOLLEY_LEFT.merge(v, -1, Integer::sum) <= 0) {
                VOLLEY_LEFT.remove(v);
                add(t, Kind.VOLLEY_END, "#" + v); // seen at END of t: first actionable at START of t + 1, read as t
            }
        }
    }

    /** The puzzle autos' TurnFirst wait counter: it counts up while a turn waits on a camera somebody else holds. */
    private static int foreignWait() {
        try {
            Class<?> util = Class.forName(UTIL);
            var f = util.getDeclaredField("TURN");
            f.setAccessible(true);
            Object turn = f.get(null);
            var w = turn.getClass().getDeclaredField("foreignWait");
            w.setAccessible(true);
            return w.getInt(turn);
        } catch (Throwable e) {
            waitUnreadable = String.valueOf(e);
            return 0;
        }
    }

    /** Set when the TurnFirst counter could not be read, so a "0 waited ticks" is never quoted off a broken probe. */
    private static volatile String waitUnreadable;

    private static void onPacket(Packet<?> p) {
        if (!recording) {
            return;
        }
        long t = ended + 1; // the tick in progress: END_CLIENT_TICK has not counted it yet
        if (p instanceof ServerboundUseItemOnPacket u) {
            net.minecraft.core.BlockPos pos = dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos();
            Minecraft mc = Minecraft.getInstance();
            boolean chest = mc.level != null
                    && mc.level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.ChestBlock;
            // Who sent it: the block half RightClick.beforeUse sends ahead of a use is part of that use, not a click; a
            // Secret Aura click is another feature's (the auto's next step may wait on it, so it is a ready moment).
            String from = "";
            for (StackTraceElement f : Thread.currentThread().getStackTrace()) {
                String c = f.getClassName();
                if (c.endsWith("util.RightClick") && f.getMethodName().equals("beforeUse")) {
                    from = "paired";
                    break;
                }
                if (c.contains("SecretAura")) {
                    from = "aura";
                    break;
                }
            }
            if (from.equals("paired")) {
                return;
            }
            if (from.equals("aura")) {
                add(t + 1, Kind.READY, "Secret Aura clicked " + pos.toShortString());
                return;
            }
            add(t, Kind.CLICK, pos.toShortString() + (chest ? " chest" : ""));
        } else if (p instanceof ServerboundUseItemPacket) {
            for (StackTraceElement f : Thread.currentThread().getStackTrace()) {
                if (f.getClassName().contains(".livemap.autoclear.")) {
                    // The Interactive Map's own warp (Water Board's start area, Blaze's secret walk): not the auto's.
                    add(t, Kind.MAP_WARP, f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1));
                    return;
                }
            }
            Minecraft mc = Minecraft.getInstance();
            ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
            boolean aotv;
            try {
                aotv = (Boolean) ModUnderTest.staticCall(UTIL, "isAotv", new Class<?>[]{ItemStack.class},
                        new Object[]{held});
            } catch (Throwable e) {
                aotv = false;
            }
            add(t, aotv ? Kind.WARP : Kind.SHOT, held.getHoverName().getString());
            if (!aotv) {
                lastShotTick = t;
                lastShotVolley = -1; // the next arrows seen are a new volley
            }
        } else if (p instanceof ServerboundPlayerInputPacket in) {
            boolean shift = in.input().shift();
            if (lastShift == null || shift != lastShift) {
                add(t, shift ? Kind.SHIFT_DOWN : Kind.SHIFT_UP, "");
            }
            lastShift = shift;
        } else if (p instanceof ServerboundMovePlayerPacket) {
            // nothing: the rotation side is GrimAC's to judge (the 1015-grim-* cases)
        }
    }

    @Override
    void configure(Object auto, Object cheat) {
        if (inner != null) {
            inner.configure(auto, cheat);
        }
        if (settings != null) {
            settings.accept(auto, cheat);
        }
        // The base calls configure for the solver alone, again with the auto on, and once more after the verdict. What
        // happened before the auto was on (the room's own spawn landing) is not the auto's: start over on the second.
        configures++;
        if (configures == 2) {
            synchronized (EVENTS) {
                EVENTS.clear();
            }
        }
        if (installed) {
            return;
        }
        installed = true;
        if (!hooked) {
            hooked = true;
            ClientTickEvents.END_CLIENT_TICK.register(PuzzleTimingExtra::onEnd);
        }
        synchronized (EVENTS) {
            EVENTS.clear();
        }
        ended = 0;
        lastPos = null;
        lastShift = null;
        lastProbe = null;
        lastGate = null;
        lastWait = 0;
        waitUnreadable = null;
        logMark = LogTap.mark();
        noArrowLines = 0;
        probe = roomProbe;
        gateProbe = gate;
        watchVolleys = need.contains(Pair.VOLLEY_NEXT);
        ARROWS.clear();
        ARROWS_SEEN.clear();
        VOLLEY_LEFT.clear();
        volleyCount = 0;
        lastShotVolley = -1;
        oldTap = PacketTrace.tap;
        java.util.function.Consumer<Packet<?>> chained = oldTap;
        PacketTrace.tap = p -> {
            onPacket(p);
            if (chained != null) {
                chained.accept(p);
            }
        };
        recording = true;
    }

    @Override
    void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
        if (inner != null) {
            inner.tick(ctx, t, solvedAt, container);
        }
    }

    @Override
    boolean satisfied() {
        return inner == null || inner.satisfied();
    }

    private static boolean act(Kind k) {
        return k == Kind.CLICK || k == Kind.WARP || k == Kind.SHOT;
    }

    @Override
    String verdict(ClientGameTestContext ctx, int solvedAt) {
        recording = false;
        PacketTrace.tap = oldTap;
        probe = null;
        gateProbe = null;
        List<Ev> ev;
        synchronized (EVENTS) {
            ev = new ArrayList<>(EVENTS);
        }
        List<String> bad = new ArrayList<>();
        if (inner != null) {
            String v = inner.verdict(ctx, solvedAt);
            if (v != null) {
                bad.add(v);
            }
        }
        // The timeline itself, compact, so a reader can check every number below by eye.
        StringBuilder line = new StringBuilder();
        for (Ev e : ev) {
            if (line.length() > 150) {
                SimPuzzleRoundTests.say(name, "timeline " + line);
                line.setLength(0);
            }
            line.append(e.tick()).append(':').append(e.kind().name().toLowerCase(Locale.ROOT))
                    .append(e.kind() == Kind.CLICK || e.kind() == Kind.READY ? "(" + e.info() + ")" : "").append(' ');
        }
        if (line.length() > 0) {
            SimPuzzleRoundTests.say(name, "timeline " + line);
        }
        if (gate != null) {
            StringBuilder gl = new StringBuilder();
            for (Ev e : ev) {
                if (e.kind() == Kind.GATE) {
                    gl.append(e.tick()).append(' ');
                }
            }
            SimPuzzleRoundTests.say(name, "gate (walkway clear) at tick(s): " + (gl.length() == 0 ? "none" : gl.toString().trim()));
        }
        Stats clickUse = new Stats("click -> use");
        Stats sneakUse = new Stats("sneak -> warp use");
        Stats landAct = new Stats("landing -> next action");
        Stats readyClick = new Stats("ready -> click");
        Stats volleyNext = new Stats("volley ended -> next shot/click");
        // Each volley: from the moment its last arrow ended (or his Shoot cooldown ran out, whichever is later) to the
        // auto's next shot or chest click after it left. 0 or less = the auto knew the result before the arrows ended.
        // A warp or a landing in between hands the gap to "landing -> next action"; a map warp is the secret trip.
        for (int i = 0; i < ev.size(); i++) {
            Ev start = ev.get(i);
            if (start.kind() != Kind.VOLLEY_START) {
                continue;
            }
            long end = -1;
            for (int j = i + 1; j < ev.size(); j++) {
                if (ev.get(j).kind() == Kind.VOLLEY_END && ev.get(j).info().equals(start.info())) {
                    end = ev.get(j).tick();
                    break;
                }
            }
            if (end < 0) {
                continue;
            }
            long shot = lastShotBefore(ev, i);
            for (int j = i + 1; j < ev.size(); j++) {
                Ev n = ev.get(j);
                if (n.kind() == Kind.MAP_WARP || n.kind() == Kind.WARP || n.kind() == Kind.LAND) {
                    break;
                }
                if (n.kind() == Kind.SHOT || n.kind() == Kind.CLICK) {
                    long ready = Math.max(end, shot + cooldownTicks + BACKOFF_MAX + 1);
                    volleyNext.add(n.tick() - ready, "volley " + start.info() + " shot at " + shot + ", ended at " + end
                            + " -> " + n.kind().name().toLowerCase(Locale.ROOT) + " at " + n.tick());
                    break;
                }
            }
        }
        int waits = 0;
        landsUnderCooldown = 0;
        for (int i = 0; i < ev.size(); i++) {
            Ev e = ev.get(i);
            switch (e.kind()) {
                case CAMERA_WAIT -> waits++;
                case CLICK -> {
                    // the next use before the next click / landing / ready moment
                    for (int j = i + 1; j < ev.size(); j++) {
                        Ev n = ev.get(j);
                        if (n.kind() == Kind.CLICK || n.kind() == Kind.LAND) {
                            break;
                        }
                        if (n.kind() == Kind.WARP || n.kind() == Kind.SHOT) {
                            clickUse.add(n.tick() - e.tick(), "click at " + e.tick() + " on " + e.info()
                                    + " -> " + n.kind().name().toLowerCase(Locale.ROOT) + " at " + n.tick());
                            break;
                        }
                    }
                    // what made the click possible: the latest landing, sneak let go or ready moment before it
                    long ready = Long.MIN_VALUE;
                    String why = null;
                    for (int j = i - 1; j >= 0; j--) {
                        Ev p = ev.get(j);
                        if (act(p.kind())) {
                            break; // the auto's own previous action: the gap after it is click -> use's business
                        }
                        if (p.kind() == Kind.LAND || p.kind() == Kind.SHIFT_UP || p.kind() == Kind.READY) {
                            ready = p.tick();
                            why = p.kind().name().toLowerCase(Locale.ROOT) + (p.kind() == Kind.READY ? " " + p.info() : "");
                            break;
                        }
                    }
                    // The "chest picked" line is read at the tick's end: picked and clicked in one tick, it stands after the click.
                    if (why != null && i + 1 < ev.size() && ev.get(i + 1).kind() == Kind.READY && ev.get(i + 1).tick() == e.tick()) {
                        ready = e.tick();
                        why = "ready " + ev.get(i + 1).info();
                    }
                    // A chest that waits on a volley still flying (Blaze: never opened while a volley that may finish the
                    // room is in the air): the volley's end is the ready moment, even when it comes after the click (the
                    // auto knew the result before the last arrow ended) - a gap of 0 or less.
                    if (why != null && e.info().endsWith(" chest")) {
                        for (int j = i - 1; j >= 0; j--) {
                            if (ev.get(j).kind() == Kind.VOLLEY_START) {
                                String id = ev.get(j).info();
                                for (int k = j + 1; k < ev.size(); k++) {
                                    if (ev.get(k).kind() == Kind.VOLLEY_END && ev.get(k).info().equals(id)) {
                                        if (ev.get(k).tick() > ready) {
                                            ready = ev.get(k).tick();
                                            why = "volley " + id + " ended";
                                        }
                                        break;
                                    }
                                }
                                break;
                            }
                        }
                    }
                    if (why != null && e.info().endsWith(" chest")) {
                        long g = lastGate(ev, e.tick());
                        if (g > ready) {
                            ready = g;
                            why = "walkway clear";
                        }
                    }
                    if (why != null && judged.test(e)) {
                        readyClick.add(e.tick() - ready, why + " at " + ready + " -> click at " + e.tick() + " on " + e.info());
                    }
                }
                case WARP -> {
                    long down = Long.MIN_VALUE;
                    for (int j = i - 1; j >= 0; j--) {
                        Ev p = ev.get(j);
                        if (p.kind() == Kind.WARP || p.kind() == Kind.MAP_WARP || p.kind() == Kind.SHIFT_UP) {
                            break; // sneak held over from the previous warp, or not held at all
                        }
                        if (p.kind() == Kind.SHIFT_DOWN) {
                            down = p.tick();
                            break;
                        }
                    }
                    if (down != Long.MIN_VALUE) {
                        sneakUse.add(e.tick() - down, "sneak at " + down + " -> warp at " + e.tick());
                    }
                }
                case LAND -> {
                    if (mapLanding(ev, i)) {
                        // The end of an Interactive Map trip: when it lets go of him is ClearExecutor's arrival settle
                        // (docs/LESSONS-AUTOMATION.md), not the auto's - not judged here.
                        break;
                    }
                    long ready = e.tick();
                    String why = "landing at " + e.tick();
                    for (int j = i + 1; j < ev.size(); j++) {
                        Ev n = ev.get(j);
                        if (n.kind() == Kind.LAND) {
                            break;
                        }
                        if (n.kind() == Kind.READY) {
                            ready = n.tick();
                            why = "landing at " + e.tick() + ", ready (" + n.info() + ") at " + n.tick();
                            continue;
                        }
                        if (act(n.kind())) {
                            if (n.kind() == Kind.SHOT && lastShotBefore(ev, j) + cooldownTicks + BACKOFF_MAX + 1 >= ready) {
                                landsUnderCooldown++;
                                break; // his Shoot cooldown was still running: not the auto's wait
                            }
                            if (!judged.test(n)) {
                                break;
                            }
                            if (n.kind() == Kind.CLICK && n.info().endsWith(" chest")) {
                                long v = lastVolleyEnd(ev, j);
                                if (v > ready) {
                                    ready = v;
                                    why += ", the volley before it ended at " + v;
                                }
                                long g = lastGate(ev, n.tick());
                                if (g > ready) {
                                    ready = g;
                                    why += ", the walkway cleared at " + g;
                                }
                            }
                            if (brokenBetween(ev, e.tick(), n.tick())) {
                                break; // a broken section's wait for its ice is the room's, not the auto's
                            }
                            landAct.add(n.tick() - ready, why + " -> " + n.kind().name().toLowerCase(Locale.ROOT)
                                    + " at " + n.tick());
                            break;
                        }
                    }
                }
                default -> {
                }
            }
        }
        for (Stats s : List.of(clickUse, sneakUse, landAct, readyClick, volleyNext)) {
            SimPuzzleRoundTests.say(name, s.describe());
        }
        SimPuzzleRoundTests.say(name, "TurnFirst camera-wait ticks: " + waits
                + (waitUnreadable == null ? " (counter read every tick)" : " - COUNTER UNREADABLE: " + waitUnreadable));
        if (waitUnreadable != null) {
            bad.add("the TurnFirst wait counter could not be read (" + waitUnreadable + ")");
        }
        if (waits > 0) {
            bad.add(waits + " tick(s) of TurnFirst waiting on the auto's own free camera");
        }
        judge(bad, Pair.CLICK_USE, clickUse, sneakBound);
        judge(bad, Pair.SNEAK_USE, sneakUse, sneakBound);
        if (landAct.n == 0 && landsUnderCooldown > 0) {
            // Every landing came while the volley before it was still in the air or his Shoot cooldown ran (Auto Blaze's
            // move while the volley flies, mod puzzles-speed-1016): the shot after it waited on those, not on the landing.
            SimPuzzleRoundTests.say(name, "landing -> next action: all " + landsUnderCooldown + " landing(s) came under a "
                    + "volley or the Shoot cooldown - the next shot waited on those, nothing to judge as the auto's wait");
        } else if (landActJudged) {
            judge(bad, Pair.LAND_ACT, landAct);
        }
        if (readyClickJudged) {
            judge(bad, Pair.READY_CLICK, readyClick);
        }
        judge(bad, Pair.VOLLEY_NEXT, volleyNext);
        if (need.contains(Pair.SHOT_GAP)) {
            // The shot interval is automatic (shotcd-auto-1130): no two shots closer than the shortbow cooldown at his Attack
            // Speed (5 ticks here), and at least one pair of shots nearer than the old fixed 500 ms (10 ticks).
            List<Long> gaps = new ArrayList<>();
            long prev = Long.MIN_VALUE;
            for (Ev e : ev) {
                if (e.kind() == Kind.SHOT) {
                    if (prev != Long.MIN_VALUE) {
                        gaps.add(e.tick() - prev);
                    }
                    prev = e.tick();
                }
            }
            if (noArrowLines > 0) {
                bad.add(noArrowLines + " shot(s) judged as making no arrow: every shot made one, so the interval was lengthened for nothing");
            }
            long min = gaps.stream().mapToLong(Long::longValue).min().orElse(-1);
            SimPuzzleRoundTests.say(name, "shot gaps (ticks) " + gaps + ", interval " + cooldownTicks);
            if (gaps.isEmpty()) {
                bad.add("fewer than two shots - nothing to judge");
            } else if (min < cooldownTicks) {
                bad.add("two shots " + min + " tick(s) apart, closer than the shot interval " + cooldownTicks);
            } else if (min >= 10) {
                bad.add("no two shots closer than the old fixed 10 ticks (closest " + min + "): the auto may still wait 500 ms");
            }
        }
        summary = String.format(Locale.US, "TIMING %s | %s | %s | %s | %s | camera-wait %d", clickUse.brief(), sneakUse.brief(),
                landAct.brief(), readyClick.brief(), volleyNext.brief(), waits);
        SimPuzzleRoundTests.say(name, summary);
        return bad.isEmpty() ? null : String.join("; ", bad);
    }

    /** The end tick of the last volley started before event {@code j} (possibly after it), or Long.MIN_VALUE. */
    /** The tick of the last GATE moment at or before {@code tick}, or Long.MIN_VALUE. */
    private static long lastGate(List<Ev> ev, long tick) {
        long g = Long.MIN_VALUE;
        for (Ev x : ev) {
            if (x.kind() == Kind.GATE && x.tick() <= tick && x.tick() > g) {
                g = x.tick();
            }
        }
        return g;
    }

    private static long lastVolleyEnd(List<Ev> ev, int j) {
        for (int k = j - 1; k >= 0; k--) {
            if (ev.get(k).kind() == Kind.VOLLEY_START) {
                String id = ev.get(k).info();
                for (int m = k + 1; m < ev.size(); m++) {
                    if (ev.get(m).kind() == Kind.VOLLEY_END && ev.get(m).info().equals(id)) {
                        return ev.get(m).tick();
                    }
                }
                return Long.MIN_VALUE;
            }
        }
        return Long.MIN_VALUE;
    }

    /** Whether the warp that brought this landing was the Interactive Map's (the last warp-kind use before it). */
    private static boolean mapLanding(List<Ev> ev, int i) {
        for (int k = i - 1; k >= 0; k--) {
            Kind kd = ev.get(k).kind();
            if (kd == Kind.MAP_WARP) {
                return true;
            }
            if (kd == Kind.WARP) {
                return false;
            }
        }
        return false;
    }

    private static long lastShotBefore(List<Ev> ev, int j) {
        for (int k = j - 1; k >= 0; k--) {
            if (ev.get(k).kind() == Kind.SHOT) {
                return ev.get(k).tick();
            }
        }
        return Long.MIN_VALUE / 4;
    }

    private int landsUnderCooldown;

    /** Every measured gap is judged; {@link #need} only says which must have been measured at all. */
    private void judge(List<String> bad, Pair pair, Stats s) {
        judge(bad, pair, s, 1);
    }

    private void judge(List<String> bad, Pair pair, Stats s, int bound) {
        if (s.n == 0 && !need.contains(pair)) {
            return;
        }
        if (s.n == 0) {
            bad.add("no " + s.label + " pair measured - nothing to judge");
        } else if (s.max > bound) {
            bad.add(s.label + " worst " + s.max + " tick(s) (" + s.worst + ")");
        }
    }

    @Override
    String summary() {
        String in = inner == null ? "" : inner.summary();
        return in.isEmpty() ? summary : in + "; " + summary;
    }

    private static final class Stats {
        final String label;
        int n;
        long max = Long.MIN_VALUE;
        long sum;
        String worst = "";
        final List<Long> all = new ArrayList<>();

        Stats(String label) {
            this.label = label;
        }

        void add(long gap, String what) {
            n++;
            sum += gap;
            all.add(gap);
            if (gap > max) {
                max = gap;
                worst = what;
            }
        }

        String brief() {
            return n == 0 ? label + " n/a" : String.format(Locale.US, "%s n=%d max %d mean %.1f", label, n, max,
                    sum / (double) n);
        }

        String describe() {
            return brief() + (n == 0 ? "" : " " + all + " (worst: " + worst + ")");
        }
    }
}
