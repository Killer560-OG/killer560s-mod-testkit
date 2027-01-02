package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * SAME-TICK GRIM CASES (grimsame-1105; killer560 2026-11-05: an idle-after test is not a Grim test). While a feature runs,
 * the player's own action is put into every client tick, where vanilla puts it, and the wire is split into GrimAC's
 * ticks (a movement packet, or {@code client_tick_end} when no movement packet went before it; a teleport's echo is not
 * one), so a case can prove that the feature's packet and his own went out inside ONE of the server's ticks before a
 * clean GrimAC verdict counts.
 * <ul>
 *   <li>{@link Act#USE}: a right click into the air, {@code gameMode.useItem}, at START after every mod's START
 *       handler (where {@code handleKeybinds} would send it: after the START actors, before the movement packet). Its
 *       {@code use_item} carries his body look.</li>
 *   <li>{@link Act#ATTACK} / {@link Act#DIG}: a left click queued at END ({@code KeyMapping.click} on the attack key, a
 *       mouse press between ticks) while his crosshair is on an entity / a block, so vanilla's {@code handleKeybinds}
 *       attacks or digs next tick after the START actors - and the mod can see the queued click at START, as it can in
 *       real play. His packets are the {@code attack} / the {@code player_action} digs the feature's predicate does not
 *       claim.</li>
 *   <li>{@link Act#SWAP}: the selected slot moves between two slots at END (a scroll or a hotbar key between ticks);
 *       vanilla's {@code gameMode.tick} (or the next action through the game mode) sends it next tick.</li>
 *   <li>{@link Act#DIG_HELD} (grimgapB-1105): his left click HELD on a block (the attack key down every tick, no new
 *       press), so vanilla's {@code continueAttack} digs block after block from {@code handleKeybinds}; released on
 *       {@link #close}.</li>
 *   <li>{@link Act#CLICK}: a container click on an empty player slot of the open menu at END (a mouse click between
 *       ticks), so it lands in the next server tick ahead of the START actors.</li>
 *   <li>{@link Act#TP}: nothing is put in; the case has the server teleport him, and his teleport accept (with its echo)
 *       is the action (grimgapA-1105: a feature acting in the tick he answers a teleport). The answer to a warp the feature
 *       cast itself is not his: see {@link #onReceived}.</li>
 *   <li>{@link Act#USE_KEY}: a click of the use key at END, so the next tick's {@code handleKeybinds} sends the right
 *       click as vanilla does (on a block use_item_on then use_item), after {@code gameMode.tick} has sent a pending hotbar
 *       change, and a feature sees it queued at START as it sees his real clicks. His packets are the uses and interacts
 *       sent while slotA or slotB is held (grimgapA/B-1105; one act since ship8, was KEYUSE and USE_KEY).</li>
 *   <li>{@link Act#HOTBAR_USE}: slotA's hotbar key and a right click, both pressed at END, so the next
 *       {@code handleKeybinds} changes the slot and uses it: the held-item change goes out with the use. For a feature that
 *       picks a slot itself at START, where a scroll ({@link Act#SWAP}) is overwritten before vanilla sends it. slotB = slotA.</li>
 *   <li>{@link Act#USE_CLICK} (argrim-planuse-exp-1125): his right click pressed at END (START actors see it queued), sent
 *       at the next START LATE as vanilla's {@code startUseItem} on that tick's own pick, so its packets are his. Use it,
 *       not USE, where his crosshair may be on a block: USE's bare use_item before a block click is PacketOrderN.</li>
 *   <li>{@link Act#USE_FIRST}: USE's right click, sent only by {@link #injectNow}: the case puts it ahead of the
 *       feature's packets in the tick (a hotbar swap behind it is PacketOrderE).</li>
 * </ul>
 * Packets sent while the player's action runs (or, for SWAP / ATTACK / DIG, the packet vanilla sends for it next tick)
 * are his, except the {@link #NEVER_HIS} types; a teleport accept is marked (T) and is neither. Everything else matching the case's predicate is the feature's.
 *
 * <p>A row whose two never met is its setup's fault, not the mod's: it fails as {@link PremiseError}. Register such a row as
 * {@code c -> SameTickActs.tries(c, () -> row(c))}: the row sets itself up again, and from the second try on his action also
 * goes in the tick before the one the feature really sent in (then behind it, or a tick earlier). The row must start from
 * its own setup each time and judge with {@link #judge}, {@link #check} or {@link #premise}.
 */
public final class SameTick implements AutoCloseable {

    public enum Act { USE, ATTACK, DIG, SWAP, CLICK, SCREEN_CLICK, TP, DIG_HELD, USE_KEY, OPEN_CLICK, CLOSE, USE_CLICK, KEY_OPEN_CLICK, MOVE, USE_FIRST, HOTBAR_USE,
        /** His drop key, a class ability in a dungeon. */
        DROP,
        /** His bow (slotA) drawn on one go and let go on the next; the release is his action. */
        BOW;

        /** DROP / BOW: vanilla's handleKeybinds sends it, behind every packet a feature sent at the tick's START. */
        public boolean lateKey() {
            return this == DROP || this == BOW;
        }
    }

    /**
     * Types no click, swap or screen action of his sends: vanilla sends them from the tick loop or in answer to the server.
     * The mod can flush ones it held (Blink's pongs) inside his action, which proves nothing about where his click went.
     */
    private static final java.util.Set<String> NEVER_HIS = java.util.Set.of("pong", "keep_alive", "ping_request",
            "chunk_batch_received", "client_tick_end", "move_player_pos", "move_player_pos_rot", "move_player_rot",
            "move_player_status_only", "player_input", "player_loaded");
    /** {@link #NEVER_HIS} packets that went out while his action ran, by type, for the report. */
    private final java.util.Map<String, Integer> flushed = new java.util.TreeMap<>();

    private static final Identifier EARLY = Identifier.parse("testkit:sametick_early");
    private static final Identifier LATE = Identifier.parse("testkit:sametick_late");
    private static boolean hooked;
    private static volatile SameTick active;
    /** The one started last, closed or not, for {@link PremiseError}'s report. */
    private static SameTick latest;
    /** Client ticks (from a start) the last try's feature sent in, and which retry this is; null outside a retry. */
    private static int[] aim;
    private static int retry;

    private int clientTick;
    private int armedAt;
    private final List<Integer> featureAt = new ArrayList<>();
    private final List<Integer> hisAt = new ArrayList<>();
    private final int[] aimAt = aim;
    private final int aimRetry = retry;
    private boolean aimed;
    private int aimShots;

    /** His action never met the feature's: nothing was tested, which is the row's setup and not the mod. */
    public static final class PremiseError extends AssertionError {
        final String offsets;

        PremiseError(String message) {
            super("PREMISE: " + message);
            SameTick s = latest;
            offsets = s == null ? "no SameTick" : s.offsets();
        }
    }

    /** {@code ok} is the row's own proof that the two met; else the row is set up again ({@link SameTickActs#tries}). */
    public static void premise(boolean ok, String message) {
        if (!ok) throw new PremiseError(message);
    }

    /** {@link #verdict(String, boolean)} judged: never met is a {@link PremiseError}, anything else it says is a failure. */
    public void check(String what, boolean apart) {
        String why = verdict(what, apart);
        if (why == null) return;
        premise(apart || act.lateKey() || act == Act.KEY_OPEN_CLICK ? done > 0 && playerWindows() > 0 : both() > 0, why);
        throw new AssertionError(why);
    }

    /** Aims the next try's SameTick at the ticks the feature sent in this time; {@code n} 0 clears. */
    static void aimRetry(int n) {
        SameTick s = latest;
        retry = n;
        if (n == 0 || s == null) {
            aim = null;
            return;
        }
        // The send either side of the tick his action was armed in (an arming signal read a tick late is the usual miss).
        int before = -1;
        int after = -1;
        synchronized (s.window) {
            for (int t : s.featureAt) {
                if (t <= s.armedAt) before = t;
                else if (after < 0) after = t;
            }
        }
        if (before >= 0 || after >= 0) aim = new int[]{before, after};
    }

    private String offsets() {
        synchronized (window) {
            return "nearest " + nearest + " server tick(s), feature sent in client tick(s) " + featureAt + ", his input in "
                    + hisAt + " (armed at " + armedAt + ")";
        }
    }

    /** On a retry: whether this phase of this client tick is one of the aimed ones. */
    private boolean aimedNow(boolean atEnd) {
        if (aimAt == null || aimShots >= 4 || act == Act.USE_FIRST || met()) return false;
        // Behind the feature's packet is where a scroll or a menu click can be; a key is only ever pressed between ticks.
        // A bare use ahead of a block click is an order no client sends (see USE_CLICK), so USE only ever goes behind.
        boolean behind = act == Act.USE || aimRetry >= 2 && (act == Act.OPEN_CLICK || act == Act.CLICK || act == Act.SCREEN_CLICK);
        for (int f : aimAt) {
            if (f < 0) continue;
            if (behind) {
                synchronized (window) {
                    if (!atEnd && winFeature && Math.abs(clientTick - f) <= 1) return true;
                }
            } else if (atEnd && clientTick == f - aimRetry) {
                return true;
            }
        }
        return false;
    }

    private final Act act;
    private final int every;
    private final Predicate<Packet<?>> feature;
    private final int slotA;
    private final int slotB;
    private final java.util.function.Consumer<Packet<?>> prevTap;

    private boolean injecting;
    /** USE / USE_CLICK: the crosshair's hit type when his use went in. */
    private String injectHit;
    /** USE_CLICK: his press queued at END, sent at the next START LATE. */
    private boolean clickQueued;
    private volatile boolean ghostGuard = true;
    private volatile int ghostSkips;
    private int tick;
    /** The {@link #done} count the phase was last walked at. */
    private int walkedAt;
    private boolean phaseWalk;

    /**
     * For {@code every > 1} against a feature with its own period, which can lock in phase and never meet it: while unmet,
     * one of his actions in four comes a tick later (never sooner, so the free ticks between stay).
     */
    public SameTick phaseWalk() {
        phaseWalk = true;
        return this;
    }
    /** Injections still allowed; -1 (the default) is no limit. See {@link #allow}. */
    private volatile int left = -1;
    private int done;
    private boolean movedSinceEnd;
    private boolean echoNext;
    /** The current GrimAC tick: packet names, F = feature, P = his. */
    private final List<String> window = new ArrayList<>();
    private boolean winFeature;
    private boolean winPlayer;
    private boolean winPlayerAfter;
    private final List<String> both = new ArrayList<>();
    /** Every server tick that carried a feature packet, as "n:his?" with the tick's index among all (a diagnostic, capped). */
    private final StringBuilder featureTicks = new StringBuilder();
    private int tickNo;
    private final StringBuilder playerTicks = new StringBuilder();
    /** The first three server ticks that carried his action without a feature packet, for the report when none was shared. */
    private final List<String> hisOnly = new ArrayList<>();
    private int featureWindows;
    private volatile int featurePackets;
    private int playerWindows;
    /** Server ticks in which a packet of his went out AFTER the feature's (a swap after a use is PacketOrderE). */
    private int playerAfterFeature;
    /** Entity packets (interacts) of his own actions: his right click on the mob his crosshair is on is his, not the feature's. */
    private int hisInteracts;

    private SameTick(Act act, int every, Predicate<Packet<?>> feature, int slotA, int slotB) {
        this.act = act;
        this.every = Math.max(1, every);
        this.feature = feature;
        this.slotA = slotA;
        this.slotB = slotB;
        this.prevTap = PacketTrace.tap;
        this.prevInTap = PacketTrace.inTap;
    }

    private final java.util.function.Consumer<Packet<?>> prevInTap;
    private java.util.function.Consumer<Packet<?>> inTap;
    /** Item uses sent and not yet answered by a warp. */
    private final java.util.concurrent.atomic.AtomicInteger usesOut = new java.util.concurrent.atomic.AtomicInteger();
    /** For each position packet not yet answered, in order: whether a warp cast here made it. */
    private final java.util.Queue<Boolean> answers = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private int ownWarps;

    /** The spot the case's own server teleport goes to, until that position packet is here. */
    private volatile net.minecraft.world.phys.Vec3 hisTo;

    /**
     * A case's own server teleport ({@code Hx.call("dungeon.tp")}): the position packet that puts him there is his. A warp
     * the server never answered leaves a use open, and by that count alone his teleport read as that warp's landing.
     */
    public static void announceTeleport(double x, double y, double z) {
        SameTick s = active;
        if (s != null && s.act == Act.TP) s.hisTo = new net.minecraft.world.phys.Vec3(x, y, z);
    }

    /**
     * TP: one teleport can fall between two of the feature's acts, so {@code teleport} goes again until a server tick
     * carried both: only in a tick {@code firing} saw the feature act, {@code max} times at most. {@code teleport} must
     * leave him where he is (a relative one), or each repeat breaks what the feature is doing. The case still judges.
     */
    public void teleportUntilShared(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx,
            java.util.function.IntSupplier firing, Runnable teleport, int max) {
        int acts = firing.getAsInt();
        for (int t = 0, sent = 0; t < 100 && sent < max && both() == 0; t++) {
            ctx.waitTicks(1);
            int now = firing.getAsInt();
            if (now != acts && both() == 0) {
                teleport.run();
                sent++;
            }
            acts = now;
        }
    }

    /**
     * TP (network thread): a position packet that puts him more than a block off while an item use is unanswered is the
     * landing of a warp the feature cast. Every route has those, so counted as his they would pass any case by themselves.
     */
    private void onReceived(Packet<?> p) {
        if (prevInTap != null) prevInTap.accept(p);
        if (!(p instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket pos)) return;
        net.minecraft.world.phys.Vec3 to = hisTo;
        if (to != null && !pos.relatives().contains(net.minecraft.world.entity.Relative.X)
                && pos.change().position().distanceToSqr(to) < 1.0e-6) {
            hisTo = null;
            answers.add(false);
            return;
        }
        net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
        boolean far = me != null && !pos.relatives().contains(net.minecraft.world.entity.Relative.X)
                && me.position().distanceTo(pos.change().position()) > 1.0;
        answers.add(far && usesOut.getAndUpdate(n -> Math.max(0, n - 1)) > 0);
    }

    /**
     * Starts putting {@code act} into every {@code every}-th client tick. Client thread. SWAP moves between {@code slotA} and {@code slotB}.
     */
    public static SameTick start(Act act, int every, Predicate<Packet<?>> feature, int slotA, int slotB) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(EARLY, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(EARLY, mc -> {
                SameTick s = active;
                if (s != null && s.act == Act.KEY_OPEN_CLICK && s.pressFirst) s.pressInventory(mc);
            });
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
            ClientTickEvents.START_CLIENT_TICK.register(LATE, mc -> {
                SameTick s = active;
                if (s != null && s.aimedNow(false)) s.injectAimed(mc);
                else if (s != null && (s.act == Act.USE || s.behindFeature)) s.inject(mc);
                if (s != null && s.act == Act.USE_CLICK && s.gapMs == 0) s.sendClick(mc);
                if (s != null && s.act == Act.KEY_OPEN_CLICK && !s.pressFirst) s.pressInventory(mc);
            });
            // With a gap his click goes at handleKeybinds, as vanilla's does: sent at START, gameMode.tick's own channel flush
            // (Connection.tick) puts it on the wire a gap before its movement packet, which no real click does (hopclick-flags-1203).
            dev.testkit.harness.KeybindHook.at = mc -> {
                SameTick s = active;
                if (s != null && s.act == Act.USE_CLICK && s.gapMs > 0) s.sendClick(mc);
            };
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                SameTick s = active;
                if (s != null && s.act == Act.SWAP) s.checkTakenBack(mc);
                if (s == null) return;
                if (s.aimedNow(true)) s.injectAimed(mc);
                else if (s.act != Act.USE && s.act != Act.USE_FIRST && !s.behindFeature) s.inject(mc);
                s.clientTick++;
            });
        }
        SameTick s = new SameTick(act, every, feature, slotA, slotB);
        PacketTrace.tap = s::onSent;
        if (act == Act.TP) PacketTrace.inTap = s.inTap = s::onReceived;
        dev.testkit.harness.HeldProbe.sink = s::onHeld;
        active = s;
        latest = s;
        return s;
    }

    private void injectAimed(Minecraft mc) {
        aimShots++;
        aimed = true;
        try {
            inject(mc);
        } finally {
            aimed = false;
        }
    }

    private volatile boolean pressFirst;

    /**
     * KEY_OPEN_CLICK's press goes in ahead of the mod's START handlers. A real one is polled between two ticks, so a feature that
     * acts at START has it in its queue already; {@code armedBy} then has to name the tick the feature is about to act in.
     */
    public SameTick pressFirst() {
        pressFirst = true;
        return this;
    }

    /** Server ticks in which the mod held an act of its own back for his action, and who did first ({@link dev.testkit.harness.HeldProbe}). */
    private int held;
    private String heldBy = "";
    private int heldWindow = -1;

    public int held() {
        synchronized (window) {
            return held;
        }
    }

    private void onHeld(String what, String who) {
        if (!heldForHim(what)) return;
        synchronized (window) {
            if (heldWindow == windowNo) return;
            heldWindow = windowNo;
            if (held++ == 0) heldBy = "#" + (windowNo + 1) + " " + who + ": " + what;
        }
    }

    /** Whether the mod's reason is about this act: his queued press, the menu his click went into, or the teleport he answers. */
    private boolean heldForHim(String what) {
        return switch (act) {
            case ATTACK, DIG, DIG_HELD -> what.equals("attack") || what.equals("deny his own attack click goes this tick");
            case USE_KEY, USE_CLICK -> what.equals("use");
            case HOTBAR_USE -> what.equals("use") || what.equals("hotbar");
            case TP -> what.equals("deny a server position packet this tick") || what.equals("deny settling after a teleport");
            case CLICK, SCREEN_CLICK, OPEN_CLICK, KEY_OPEN_CLICK, CLOSE -> (what.equals("deny a container screen is open")
                    || what.equals("deny a headless container is open") || what.equals("deny settling after a screen transition"))
                    && inputWindow == windowNo + 1;
            case DROP, BOW -> what.equals("key") || what.equals("deny his own key goes this tick");
            default -> false;
        };
    }

    /**
     * His action met the feature's: one server tick carried both, his went in for a tick of the feature's (vanilla or the
     * mod kept it off the wire), or the mod held an act of its own back for it. A teleport he answers also counts when the
     * feature's packet came in the very next server tick: a landing holds a route by its own checks, not the gate's.
     */
    public boolean met() {
        synchronized (window) {
            return !both.isEmpty() || inputMet > 0 || held > 0 || act == Act.TP && featureRightAfterHis > 0
                    || tookBackMet > 0 || act == Act.TP && landedSoon > 0;
        }
    }

    /**
     * SWAP: the mod put its own slot back over his scroll before vanilla could send it, so the two never share a wire tick.
     * Counted as met when a packet of the feature's followed within two server ticks.
     */
    private int tookBackMet;
    /** The slot his last scroll chose, -1 once looked at; and the server tick the mod took it back in. */
    private int swappedTo = -1;
    private int tookBackTick = -10;

    /**
     * TP: the feature's packet went 2 to {@link #SETTLE} server ticks after his accept - the landing was in its way and the
     * mod waited it out (ActionGate.TELEPORT_SETTLE_TICKS), so the two cannot share a tick.
     */
    private int landedSoon;
    private static final int SETTLE = 6;

    private void checkTakenBack(Minecraft mc) {
        if (swappedTo < 0 || mc.player == null) return;
        boolean back = mc.player.getInventory().getSelectedSlot() != swappedTo;
        swappedTo = -1;
        synchronized (window) {
            if (!back) return;
            if (winFeature || prevFeature) tookBackMet++;
            else tookBackTick = tickNo;
        }
    }

    private volatile boolean untilMet;

    /**
     * His action goes in until it has {@link #met} the feature's, {@code max} times at most, then the feature is left alone.
     * For a feature that waits for his click: one in every tick would hold it up for good, one armed on the line the feature
     * prints as it acts goes in a tick late.
     */
    public SameTick untilMet(int max) {
        left = max;
        untilMet = true;
        return this;
    }

    /** The one started last. */
    public static SameTick current() { return active; }

    /** See {@link #behindFeature()}. */
    private volatile boolean behindFeature;

    /**
     * His action goes in at START LATE, and only in a tick whose feature packet is already on the wire: it lands right
     * behind that packet, in the same server tick (arwarp20-1202). Not for ATTACK: a running route holds his queued click.
     */
    public SameTick behindFeature() {
        behindFeature = true;
        return this;
    }

    /** One injection now (client thread), for a case that puts his action before the feature's packet in the tick (a window the feature closes at START). */
    public void injectNow(Minecraft mc) {
        inject(mc);
    }

    private void inject(Minecraft mc) {
        if (act == Act.TP || act == Act.MOVE || mc.player == null || mc.gameMode == null) return;
        if (act == Act.KEY_OPEN_CLICK) { // armed and counted by pressInventory, not by every / left
            if (inventoryKeyDown) { injecting = true; try { keyOpenClick(mc); } finally { injecting = false; } }
            return;
        }
        if (behindFeature && !aimed) {
            synchronized (window) {
                if (!winFeature) return;
            }
        }
        if (!armed && armedBy != null && !aimed) {
            boolean go = armedBy.getAsBoolean();
            armedAtOnce |= go && !armAsked;
            armAsked = true;
            if (!go) return;
            armed = true;
            armedAt = clientTick;
        }
        if (phaseWalk && every > 1 && every != Integer.MAX_VALUE && done > 0 && done % 4 == 0 && done != walkedAt && !met()) {
            walkedAt = done;
            return;
        }
        int k = tick++;
        java.util.function.BooleanSupplier fw = forceWhen;
        boolean byForce = fw != null && fw.getAsBoolean();   // read every tick: the supplier may count
        if (!byForce && !aimed && (every == Integer.MAX_VALUE || k % every != 0 || freeEvery > 0 && (k / every) % freeEvery == freeEvery - 1 && !(keepWhen != null && keepWhen.getAsBoolean()))) return;
        if (left == 0 && !aimed || untilMet && met() || (heldOnly && heldSlot() != slotA && heldSlot() != slotB) || behindScreen(mc)) return;
        if (left > 0) left--;
        int before = done;
        injecting = true;
        try {
            switch (act) {
                case USE, USE_FIRST -> {
                    // A stick's use passes, so vanilla sends the use_item and no swing. Its crosshair is the one from before
                    // this tick's pick, and a block under it gets no use_item_on: see USE_CLICK.
                    injectHit = hitType(mc);
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    done++;
                }
                case USE_CLICK -> {
                    // His right click (argrim-planuse-exp-1125): pressed between ticks, so every START actor sees it queued
                    // (ActionGate.hisClickQueued) as it sees his real clicks; sendClick sends it at START LATE.
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    clickQueued = true;
                }
                case ATTACK, DIG -> {
                    // What his crosshair is on decides what vanilla's startAttack does with the click.
                    boolean on = act == Act.ATTACK ? mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult
                            : mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh
                            && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK;
                    boolean force = !on && digAnywhere != null && digAnywhere.getAsBoolean();
                    if (on || force) {
                        net.minecraft.client.KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                        done++;
                        forced += force ? 1 : 0;
                    }
                }
                case USE_KEY -> {
                    // His right click as he makes it: a press queued for the next tick's handleKeybinds (vanilla
                    // startUseItem: on a block use_item_on then use_item, into the air use_item), so a feature can see it
                    // coming at START_CLIENT_TICK the way it sees his real clicks.
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    done++;
                }
                case DROP -> {
                    net.minecraft.client.KeyMapping.click(mc.options.keyDrop.getDefaultKey());
                    done++;
                }
                case BOW -> {
                    boolean drawn = mc.player.isUsingItem();
                    mc.options.keyUse.setDown(!drawn);
                    if (drawn) {
                        done++;
                    } else {
                        net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    }
                }
                case HOTBAR_USE -> {
                    net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[slotA].getDefaultKey());
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    done++;
                }
                case DIG_HELD -> {
                    mc.options.keyAttack.setDown(true);
                    if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh
                            && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                        done++;
                    }
                }
                case SWAP -> {
                    var inv = mc.player.getInventory();
                    inv.setSelectedSlot(inv.getSelectedSlot() == slotA ? slotB : slotA);
                    swappedTo = inv.getSelectedSlot();
                    done++;
                }
                case CLICK -> {
                    if (dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> scr) {
                        var menu = scr.getMenu();
                        // The last slot of the menu is the player's hotbar slot 9; the case leaves it empty.
                        int slot = menu.slots.size() - 1;
                        mc.gameMode.handleContainerInput(menu.containerId, slot, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                        done++;
                    }
                }
                case OPEN_CLICK -> {
                    // His inventory opened, one click on its last slot (hotbar 9, left empty) and closed again inside this tick's
                    // end: the click and the close go out right behind whatever the feature sent at the tick's start.
                    dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    var menu = mc.player.containerMenu;
                    mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                            net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                    done++;
                }
                case CLOSE -> {
                    // His close of the open menu (Escape between ticks): the close packet goes right behind whatever the feature sent this tick.
                    if (dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                        mc.player.closeContainer();
                        done++;
                    }
                }
                case SCREEN_CLICK -> {
                    // His mouse on the open menu's last slot (his hotbar slot 9, left empty), through the screen as a real
                    // press and release: a screen that holds his clicks (the sorter's) sends nothing.
                    if (dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> scr) {
                        var slot = scr.getMenu().slots.get(scr.getMenu().slots.size() - 1);
                        double x = intField(scr, "leftPos") + slot.x + 8;
                        double y = intField(scr, "topPos") + slot.y + 8;
                        var ev = new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(
                                com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0));
                        scr.mouseClicked(ev, false);
                        scr.mouseReleased(ev);
                        done++;
                    }
                }
            }
        } finally {
            injecting = false;
        }
        if (done > before) noteInput();
    }

    /** His action went in for the server tick open now: next tick's when put in at END (client_tick_end is out), this one's at START. */
    private void noteInput() {
        synchronized (window) {
            if (hisAt.size() < 24) hisAt.add(clientTick);
            inputWindow = windowNo + 1;
        }
    }

    private int inputWindow;
    private int inputMet;
    private String inputMetWindow = "";

    /** Feature server ticks his action went in for, on the wire or not (vanilla drops a click made while he draws a bow). */
    public int inputMet() {
        synchronized (window) {
            return inputMet;
        }
    }

    /**
     * USE_CLICK's send: the press queued at END, taken off the key and sent as handleKeybinds sends it, on THIS tick's pick
     * (Minecraft.pick runs after START_CLIENT_TICK, with every mod's pick hook): vanilla's own startUseItem (on a block
     * use_item_on, use_item, the off hand's use_item_on; into the air use_item). Its packets are his. Act.USE's bare
     * use_item from before the pick, followed by the feature's block click in one tick, is GrimAC PacketOrderN, an order no
     * vanilla client sends (argrim-planuse-exp-1125).
     */
    private void sendClick(Minecraft mc) {
        if (!clickQueued || mc.player == null) return;
        clickQueued = false;
        if (!mc.options.keyUse.consumeClick() || behindScreen(mc)) return;
        injecting = true;
        try {
            java.lang.reflect.Method pick = Minecraft.class.getDeclaredMethod("pick", float.class);
            pick.setAccessible(true);
            pick.invoke(mc, 1.0f);
            if (ghostGuard && onUnconfirmedBlock(mc)) {
                ghostSkips++;
                return;
            }
            injectHit = hitType(mc);
            java.lang.reflect.Method use = Minecraft.class.getDeclaredMethod("startUseItem");
            use.setAccessible(true);
            use.invoke(mc);
            if (gapMs > 0) { // a slow tick: his movement packet follows later than GrimAC's 15 ms lend
                Thread.sleep(gapMs / 2);
                // The network thread answers a keep-alive on its own, mid-tick: that send must not flush a held click early.
                Thread other = new Thread(() -> mc.getConnection().send(new net.minecraft.network.protocol.ping.ServerboundPingRequestPacket(0L)), "testkit-offthread");
                other.start();
                other.join();
                offThread++;
                Thread.sleep(gapMs - gapMs / 2);
            }
            done++;
            noteInput();
        } catch (ReflectiveOperationException | InterruptedException e) {
            throw new AssertionError("USE_CLICK: " + e, e);
        } finally {
            injecting = false;
        }
    }

    private void keyOpenClick(Minecraft mc) {
        // The click of pressInventory's E, one full tick after the screen opened (a hand cannot click within the tick it opened
        // in; the tick the screen opened in still carried AP3's own driven input, the next one carries none): his click on the
        // last slot, then Escape.
        if (!screenTickSeen) {
            screenTickSeen = true;
            return;
        }
        inventoryKeyDown = false;
        screenTickSeen = false;
        if (dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) {
            var menu = mc.player.containerMenu;
            mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                    net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
            mc.player.closeContainer();
            done++;
        }
    }

    private boolean screenTickSeen;

    /** KEY_OPEN_CLICK: the inventory key was pressed at this tick's START. */
    private boolean inventoryKeyDown;

    /**
     * KEY_OPEN_CLICK's press: his E at the START of a tick the feature acts in (the armedBy tick), as a real player's key press
     * reaches handleKeybinds. The inventory opens before the tick's movement packet, vanilla releases every key and the server
     * hears the stopped input, so his click at END (the next window, with the feature's next packets) is one a real client sends.
     * The old OPEN_CLICK opened the screen at END, after the input packet, so the server's last input was still moving.
     */
    private void pressInventory(Minecraft mc) {
        if (mc.player == null || inventoryKeyDown || done > 0 || armedBy != null && !armedBy.getAsBoolean()) return;
        net.minecraft.client.KeyMapping.click(mc.options.keyInventory.getDefaultKey());
        inventoryKeyDown = true;
    }

    private static String hitType(Minecraft mc) {
        return mc.hitResult == null ? "NONE" : mc.hitResult.getType().name();
    }

    private static int intField(Object o, String name) {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            try {
                java.lang.reflect.Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(o);
            } catch (NoSuchFieldException e) {
                // the next superclass
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("no field " + name + " on " + o.getClass());
    }

    /** The previous packet was the feature's use_item (see useSwing). */
    private boolean afterFeatUse;

    private void onSent(Packet<?> p) {
        java.util.function.Consumer<Packet<?>> prev = prevTap;
        if (prev != null) prev.accept(p);
        synchronized (window) {
            String name = p.type().id().getPath();
            boolean echo = echoNext && p instanceof ServerboundMovePlayerPacket;
            if (!echo) echoNext = false;
            if (p instanceof ServerboundAcceptTeleportationPacket) echoNext = true;
            // A SWAP's slot change goes out later, from vanilla's gameMode.tick: it is his by its slot.
            // A teleport accept is marked (T) and never counts as his action: every warp has one, so it would make any
            // route case "share" a tick without his action in it.
            boolean accept = p instanceof ServerboundAcceptTeleportationPacket;
            if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket) usesOut.incrementAndGet();
            boolean ownWarp = accept && act == Act.TP && Boolean.TRUE.equals(answers.poll());
            if (ownWarp) ownWarps++;
            boolean hisTp = accept && act == Act.TP && !ownWarp;
            // A held-item change inside his use / click is a slot someone set earlier (vanilla sends it first): his only
            // in SWAP, by its slot.
            boolean carried = p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
            if (hisTp) done++;
            // 26.2: a use the feature sends is followed at once by its own swing (vanilla's startUseItem), the same packet class as his
            // bare swing; 26.3 sends none, and its attack is a Punch. That swing is the feature's, never his.
            boolean useSwing = afterFeatUse && p.getClass().getSimpleName().contains("Swing");
            // MOVE: his own walking, a position packet that is not the echo of a teleport.
            boolean walk = act == Act.MOVE && p instanceof ServerboundMovePlayerPacket && !echo;
            if (walk) done++;
            boolean never = injecting && NEVER_HIS.contains(name);
            if (never) flushed.merge(name, 1, Integer::sum);
            boolean mine = walk || (injecting && !never && !accept && !carried) || hisTp
                    || ((act == Act.SWAP || act == Act.HOTBAR_USE) && p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket h
                    && (h.getSlot() == slotA || h.getSlot() == slotB))
                    || (act == Act.ATTACK && "attack".equals(name) && !feature.test(p))
                    // a click in the air (digAnywhereWhen) is a bare swing: punch on 26.3, swing on 26.2
                    || (act == Act.ATTACK && digAnywhere != null && armed && !feature.test(p)
                    && (p.getClass().getSimpleName().contains("Punch") || p.getClass().getSimpleName().contains("Swing") && !useSwing))
                    // His click can leave late: a route's held answers queue it, and the queue flushes it outside the inject.
                    || ((act == Act.OPEN_CLICK || act == Act.KEY_OPEN_CLICK) && p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket)
                    || ((act == Act.USE_KEY || act == Act.HOTBAR_USE) && (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                    || p instanceof net.minecraft.network.protocol.game.ServerboundInteractPacket)
                    && (heldSlot() == slotA || heldSlot() == slotB))
                    // DIG with digAnywhere: his click may find only air (a held cast's pick is a miss), then his dig is its swing.
                    || (act == Act.DIG && digAnywhere != null && dev.testkit.compat.McPackets.isSwing(p))
                    || ((act == Act.DIG || act == Act.DIG_HELD) && p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
                    && !feature.test(p))
                    // his container click can be held until he stands still (Inventory Walk) and leave outside the inject
                    || (act == Act.CLICK && p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket && !feature.test(p))
                    || lateKeyPacket(p);
            // BOW: the use that starts his draw is neither the feature's nor the action under test.
            boolean draw = act == Act.BOW && p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket && heldSlot() == slotA;
            boolean feat = !mine && !accept && !draw && feature.test(p);
            afterFeatUse = feat && p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket;
            if (mine && winFeature && featureSinceEnd && !winPlayerAfter) {
                winPlayerAfter = true;
                playerAfterFeature++;
            }
            if (mine) winPlayer = true;
            if (mine && p instanceof net.minecraft.network.protocol.game.ServerboundInteractPacket) hisInteracts++;
            if (feat) {
                if (featureAt.size() < 32 && (featureAt.isEmpty() || featureAt.get(featureAt.size() - 1) != clientTick)) {
                    featureAt.add(clientTick);
                }
                winFeature = featureSinceEnd = true;
                winFeaturePackets++;
                featurePackets++;
            }
            // USE / USE_CLICK: his packets carry what his crosshair was on ({MISS} / {BLOCK} / {ENTITY}).
            window.add(name + (mine ? "(P)" + (injecting && injectHit != null ? "{" + injectHit + "}" : "") : feat ? "(F)" : accept ? "(T)" : ""));
            boolean tickPacket = (p instanceof ServerboundMovePlayerPacket && !echo)
                    || (p instanceof ServerboundClientTickEndPacket && !movedSinceEnd);
            if (p instanceof ServerboundMovePlayerPacket && !echo) movedSinceEnd = true;
            if (p instanceof ServerboundClientTickEndPacket) movedSinceEnd = featureSinceEnd = false;
            if (tickPacket) closeWindow();
        }
    }

    private boolean lateKeyPacket(Packet<?> p) {
        if (!act.lateKey() || !(p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a)) return false;
        return switch (a.getAction()) {
            case DROP_ITEM, DROP_ALL_ITEMS -> act == Act.DROP;
            case RELEASE_USE_ITEM -> act == Act.BOW;
            default -> false;
        };
    }

    /** The feature's packet went out since the last client tick end: what he sends behind one belongs to his next tick. */
    private boolean featureSinceEnd;
    /** The server tick before this one carried his action. */
    private boolean prevPlayer;
    private boolean prevFeature;
    private int playerRightAfterFeature;
    /** Server ticks carrying the feature's packet straight after a tick of his. */
    private int featureRightAfterHis;
    private boolean prevFeature2;
    private int playerWithinTwoAfterFeature;

    /** His packet (none of the feature's) one or two server ticks after the feature's: a click can go out no sooner than the end of the tick after the screen opened. */
    public int playerWithinTwoAfterFeature() {
        synchronized (window) {
            return playerWithinTwoAfterFeature;
        }
    }

    /** Server ticks carrying his packet (and none of the feature's) straight after a tick with the feature's. */
    public int playerRightAfterFeature() {
        synchronized (window) {
            return playerRightAfterFeature;
        }
    }
    /** The first server tick with a feature packet: 0 none yet, 1 his action in it too, 2 right after a tick of his, 3 apart. */
    private int firstFeature;
    private String firstFeatureWindow = "";
    private String firstPlayerWindow = "";

    /** The feature's first packet shared a server tick with his action, or went in the tick right after one of his. */
    public boolean firstFeatureMet() {
        synchronized (window) {
            return firstFeature == 1 || firstFeature == 2;
        }
    }

    /** The feature's first server tick and how his action met it, for a case's note. */
    public String firstFeature() {
        synchronized (window) {
            return (firstFeature == 0 ? "none" : firstFeature == 1 ? "SHARED his tick" : firstFeature == 2
                    ? "the tick right after his" : "apart from his") + " [" + firstFeatureWindow + "]";
        }
    }

    private int windowNo;
    private int lastHisTick = -1;
    private int lastFeatureTick = -1;
    private int nearest = -1;

    /** Fewest server ticks between one that carried his action and one that carried the feature's packet: 0 they shared one, -1 either is missing. */
    public int nearest() {
        synchronized (window) {
            return nearest;
        }
    }

    private void closeWindow() {
        windowNo++;
        if (winFeature && inputWindow == windowNo && inputMet++ == 0) inputMetWindow = "#" + windowNo + " " + String.join(" ", window);
        if (winFeature && firstFeature == 0) {
            firstFeature = winPlayer ? 1 : prevPlayer ? 2 : 3;
            firstFeatureWindow = "#" + windowNo + " " + String.join(" ", window);
        }
        if (winPlayer && firstPlayerWindow.isEmpty()) firstPlayerWindow = "#" + windowNo + " " + String.join(" ", window);
        if (winPlayer && !winFeature && prevFeature) playerRightAfterFeature++;
        if (winFeature && !winPlayer && prevPlayer) featureRightAfterHis++;
        if (winPlayer && !winFeature && (prevFeature || prevFeature2)) playerWithinTwoAfterFeature++;
        prevFeature2 = prevFeature;
        prevFeature = winFeature;
        prevPlayer = winPlayer;
        tickNo++;
        if (winFeature && tickNo - tookBackTick <= 2) {
            tookBackMet++;
            tookBackTick = -10;
        }
        if (winFeature && !winPlayer && lastHisTick >= 0 && tickNo - lastHisTick <= SETTLE) landedSoon++;
        if (winPlayer) lastHisTick = tickNo;
        if (winFeature) lastFeatureTick = tickNo;
        if ((winPlayer || winFeature) && lastHisTick >= 0 && lastFeatureTick >= 0) {
            int apart = Math.abs(lastHisTick - lastFeatureTick);
            nearest = nearest < 0 ? apart : Math.min(nearest, apart);
        }
        if (winFeature) {
            featureWindows++;
            if (featureTicks.length() < 400) featureTicks.append(' ').append(tickNo).append(winPlayer ? "+P" : "");
        }
        if (winPlayer && !winFeature && hisOnly.size() < 3) hisOnly.add(String.join(" ", window));
        if (winPlayer) {
            playerWindows++;
            if (playerTicks.length() < 500) playerTicks.append(' ').append(tickNo);
        }
        if (winFeature && winPlayer && both.size() < 400) both.add(String.join(" ", window));
        if (winFeaturePackets > burst) {
            burst = winFeaturePackets;
            burstMet = winPlayer || inputWindow == windowNo;
        }
        winFeaturePackets = 0;
        window.clear();
        winFeature = false;
        winPlayer = false;
        winPlayerAfter = false;
    }

    private int winFeaturePackets;
    private int burst;
    private boolean burstMet;

    /** His action was in, or went in for, the server tick with the most feature packets, {@code min} at least (a release of held answers). */
    public boolean burstMet(int min) {
        synchronized (window) {
            return burst >= min && burstMet;
        }
    }

    /** The feature's server ticks (numbered from the start; "+P" = his action was in it too), for a note. */
    public String featureTickList() {
        synchronized (window) {
            return featureTicks.toString();
        }
    }

    /** His action's server ticks (same numbering as {@link #featureTickList}), for a note. */
    public String playerTickList() {
        synchronized (window) {
            return playerTicks.toString();
        }
    }

    /** Server ticks that carried both the feature's packet and his. */
    public int both() {
        synchronized (window) {
            return both.size();
        }
    }

    /** Server ticks in which his packet followed the feature's. */
    public int playerAfterFeature() {
        synchronized (window) {
            return playerAfterFeature;
        }
    }

    /** Server ticks that carried his action. */
    public int playerWindows() {
        synchronized (window) {
            return playerWindows;
        }
    }

    public int featureWindows() {
        synchronized (window) {
            return featureWindows;
        }
    }

    /** Feature packets sent, counted as they go out (a window may close after the client tick's end). */
    public int featurePackets() {
        return featurePackets;
    }

    public Act act() {
        return act;
    }

    /** Entity packets his own actions sent (a right click on a mob under his crosshair sends one per hand). */
    public int hisEntityPackets() {
        synchronized (window) {
            return hisInteracts;
        }
    }

    /** How many times his action was put in. */
    public int done() {
        return done;
    }

    /**
     * Null when the case really tested something, else why not. A queued click (ATTACK / DIG / USE_KEY) holds a world actor for the
     * tick it is queued in (ActionGate), so both must have gone out but never in one server tick; any other act must share one.
     */
    public String verdict(String what) {
        return verdict(what, act == Act.ATTACK || act == Act.DIG || act == Act.USE_KEY);
    }

    /** As {@link #verdict(String)}; {@code apart}: the feature must wait out his action (both out, never one tick). */
    public String verdict(String what, boolean apart) {
        if (done == 0) return what + ": his action never went in (nothing tested)";
        if (act.lateKey()) {
            // Vanilla sends neither behind a use, block click or attack in one tick (GrimAC PacketOrderG / PacketOrderI).
            return !met() ? what + ": his key never met the feature's packet - nothing tested (" + report() + ")"
                    : playerAfterFeature() > 0 ? what + ": his key went out behind the feature's packet in one server tick (" + report() + ")"
                    : featureWindows() == 0 ? what + ": the feature sent nothing (" + report() + ")" : null;
        }
        if (act == Act.KEY_OPEN_CLICK) { // see keyOpenClick: his click goes at the end of the tick after the one the screen opened in (AP3 stopped on his screen, the server heard zero input first)
            return featureWindows() > 0 && playerWithinTwoAfterFeature() > 0 ? null
                    : what + ": the feature's packets and his click did not go out within two server ticks (" + report() + ")";
        }
        if (apart) {
            if (playerWindows() == 0 || featureWindows() == 0) return what + ": his click or the feature never went out (" + report() + ")";
            return both() == 0 ? null : what + ": his click and the feature shared a server tick (" + report() + ")";
        }
        return both() > 0 ? null : what + ": no server tick carried both the feature's packet and his - nothing tested (" + report() + ")";
    }

    private static int heldSlot() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? -1 : mc.player.getInventory().getSelectedSlot();
    }

    /** Only the next {@code n} injections go in (0: none until the next allow): his action around one moment. */
    public void allow(int n) {
        left = n;
    }

    /**
     * USE_CLICK, on by default: his click is left out while his crosshair is on a block only his client has (one his own
     * earlier click placed and the server has not answered yet, as the Superboom's TNT that the server refuses). GrimAC
     * learns a placed block from the movement packet after the click, so a standing player's next click on it is judged
     * against air (AirLiquidPlace) with or without the mod. {@code false} sends those clicks too.
     */
    public SameTick ghostGuard(boolean on) {
        ghostGuard = on;
        return this;
    }

    /** His clicks {@link #ghostGuard} left out. */
    public int ghostSkips() {
        return ghostSkips;
    }

    /** The block under his crosshair is a client prediction the server has not acknowledged yet. */
    private static boolean onUnconfirmedBlock(Minecraft mc) throws ReflectiveOperationException {
        if (mc.level == null || !(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return false;
        }
        java.lang.reflect.Field handler = net.minecraft.client.multiplayer.ClientLevel.class
                .getDeclaredField("blockStatePredictionHandler");
        handler.setAccessible(true);
        Object predictions = handler.get(mc.level);
        java.lang.reflect.Field pending = predictions.getClass().getDeclaredField("serverVerifiedStates");
        pending.setAccessible(true);
        return ((java.util.Map<?, ?>) pending.get(predictions)).containsKey(hit.getBlockPos().asLong());
    }

    private volatile int freeEvery;
    private volatile java.util.function.BooleanSupplier keepWhen;

    /** With {@link #freeEvery}: no free tick while {@code c} holds (client thread), so his action still lands in the feature's tick. */
    public SameTick keepWhen(java.util.function.BooleanSupplier c) {
        keepWhen = c;
        return this;
    }

    private volatile java.util.function.BooleanSupplier forceWhen;

    /** His action also goes in on every tick {@code c} holds (client thread, asked once a tick), whatever {@code every} says; null = never. */
    public SameTick forceWhen(java.util.function.BooleanSupplier c) {
        forceWhen = c;
        return this;
    }

    private volatile int gapMs;
    /** Packets sent from another thread inside the {@link #gapMs} stall (only goes up). */
    private volatile int offThread;

    public int offThread() {
        return offThread;
    }

    /** USE_CLICK: the client thread stalls this long right after his click, so the tick's movement packet leaves that much later. */
    public SameTick gapMs(int ms) {
        gapMs = ms;
        return this;
    }

    private volatile java.util.function.BooleanSupplier digAnywhere;
    private volatile int forced;

    /** DIG / ATTACK: while {@code c} holds (client thread) his left click goes even with no block under the crosshair (a click in the air). */
    public SameTick digAnywhereWhen(java.util.function.BooleanSupplier c) {
        digAnywhere = c;
        return this;
    }

    /** DIG clicks that went only because {@link #digAnywhereWhen} held. */
    public int forced() {
        return forced;
    }

    /** Every {@code n}-th of his injections is skipped, leaving a free tick as a real player's scrolling does (0: none). */
    public SameTick freeEvery(int n) {
        freeEvery = n;
        return this;
    }

    private volatile boolean heldOnly;
    private volatile java.util.function.BooleanSupplier armedBy;
    private boolean armed;
    private boolean armAsked;
    /** {@link #armedBy}'s condition held the first time it was asked: a signal left by the case before, unless it is meant to. */
    private boolean armedAtOnce;
    private boolean closed;

    /**
     * His action starts on the first client tick (at its usual phase) where {@code c} holds, read on the client thread, so a
     * case can put it in the exact tick a feature acts (the tick Secret Aura turns the body, its click goes the next).
     */
    public SameTick armedBy(java.util.function.BooleanSupplier c) {
        armedBy = c;
        return this;
    }

    /** His action goes in only while slotA or slotB is held (a stick's use or swap that stops once a feature takes the hand). */
    public SameTick heldOnly() {
        heldOnly = true;
        return this;
    }

    private volatile boolean noScreen;

    /** His action goes in only with no screen open, and a press a screen opens over is dropped, as vanilla's handleKeybinds does. */
    public SameTick noScreen() {
        noScreen = true;
        return this;
    }

    private boolean behindScreen(Minecraft mc) {
        return noScreen && dev.testkit.compat.McCompat.screen(mc) != null;
    }

    /** One line for the case's note: counts and the first few shared ticks. */
    public String report() {
        synchronized (window) {
            return act + ": his action x" + done + (armedAtOnce ? " (its start signal held from the first tick)" : "")
                    + (act == Act.TP ? " (" + ownWarps + " landing(s) of its own warps not counted)" : "")
                    + ", feature ticks " + featureWindows + " (at most " + burst + " packets in one" + (burstMet ? ", with his" : "") + ")"
                    + ", his ticks " + playerWindows + ", his input in a feature tick x" + inputMet
                    + (inputMet > 0 ? " [" + inputMetWindow + "]" : "")
                    + ", the feature sent within " + SETTLE + " ticks after his x" + landedSoon + ", the mod took its slot back over his x" + tookBackMet + ", the mod held its act for his x" + held + (held > 0 ? " [" + heldBy + "]" : "") + ", the feature's right after his x" + featureRightAfterHis + ", his after the feature's " + playerAfterFeature + (flushed.isEmpty() ? "" : ", not counted as his (flushed during it) " + flushed) + ", nearest " + nearest + ", SHARED " + both.size() + (both.isEmpty() ? " (the feature's first tick: " + firstFeature() + ", his first tick [" + firstPlayerWindow + "]; his ticks e.g. " + hisOnly + ")" : " e.g. [" + String.join("] [",
                    both.subList(0, Math.min(3, both.size()))) + "]");
        }
    }

    /** What a case wants of the shared ticks. */
    public enum Expect {
        /** Some server tick carried both. */
        SHARE,
        /** Both acted, never in one server tick (the feature waits for his action, or the two cannot meet). */
        APART,
        /** Both went out on the wire, in one server tick or apart: no same-tick claim. See {@link #MET}. */
        ACTED,
        /** The two met in one of the server's ticks, on the wire or because the mod gave way ({@link SameTick#met}); GrimAC's flags decide the rest. */
        MET,
        /** The feature acted and none of his action reached the wire (the feature holds it). */
        HELD,
        /** His action went in for one of the feature's own server ticks, where vanilla may drop it; GrimAC's flags decide the rest. */
        INPUT,
        /** His action went out in the server tick right after one of the feature's: a scroll behind a use has no earlier tick. */
        NEXT,
        /** The feature rightly gives way: it acted, his went out, never in one tick, and the mod held its own act for his. */
        GAVE_WAY
    }

    private static volatile int lastBoth;

    /** Server ticks that carried both, in the last case {@link #judge} closed. */
    public static int lastBoth() {
        return lastBoth;
    }

    /** Stops his action, notes the counts, and fails a case that tested nothing or broke {@code want}. */
    public static void judge(dev.testkit.gametest.hx.Session c, SameTick st, String what, Expect want) {
        c.onClient(mc -> {
            st.close();
            return null;
        });
        String r = st.report();
        lastBoth = st.both();
        c.note(what + " " + r + ", want " + want);
        premise(st.done() > 0, what + ": his action never went in (nothing tested; " + r + ")");
        c.check(st.featureWindows() > 0, what + ": the feature sent nothing (nothing tested; " + r + ")");
        if (st.act.lateKey()) {
            String why = st.verdict(what);
            premise(st.met(), why);
            c.check(why == null, why);
        }
        switch (want) {
            case SHARE -> premise(st.both() > 0, what + ": no server tick carried both the feature's packet and his ("
                    + r + ")");
            case ACTED -> premise(st.playerWindows() > 0, what + ": his action never reached the wire (" + r + ")");
            case MET -> premise(st.met(), what + ": his action never met the feature's in a server tick - nothing tested (" + r + ")");
            case APART -> {
                premise(st.playerWindows() > 0, what + ": his action never reached the wire (" + r + ")");
                c.check(st.both() == 0, what + ": want both apart (" + r + ")");
            }
            case GAVE_WAY -> {
                premise(st.playerWindows() > 0, what + ": his action never reached the wire (" + r + ")");
                c.check(st.both() == 0, what + ": the feature did not give way to his action (" + r + ")");
                premise(st.held() > 0 || st.tookBack() > 0, what + ": the mod never held an act of its own for his (" + r + ")");
            }
            case INPUT -> premise(st.inputMet() > 0, what + ": his action never went in for a server tick of the feature's (" + r + ")");
            case NEXT -> premise(st.playerRightAfterFeature() > 0, what + ": his action never followed the feature's tick (" + r + ")");
            case HELD -> c.check(st.playerWindows() == 0, what + ": his action reached the wire (" + r + ")");
        }
    }

    private int tookBack() {
        synchronized (window) {
            return tookBackMet;
        }
    }

    @Override
    public void close() {
        // Once only: a second close after an outer tap was stopped would put back a dead tap that chains to itself.
        if (closed) return;
        closed = true;
        active = null;
        dev.testkit.harness.HeldProbe.sink = null;
        if (act == Act.DIG_HELD) Minecraft.getInstance().options.keyAttack.setDown(false);
        if (act == Act.BOW) Minecraft.getInstance().options.keyUse.setDown(false);
        PacketTrace.tap = prevTap;
        if (inTap != null && PacketTrace.inTap == inTap) PacketTrace.inTap = prevInTap;
    }
}
