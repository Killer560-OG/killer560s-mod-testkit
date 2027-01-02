package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** One of his own actions put into the exact ticks a feature acts in ({@link SameTick} counts the server ticks), and its verdict. */
public final class SameTickActs {

    /** Case name ending to his action, for a feature that acts in the world. */
    public static final Map<String, SameTick.Act> WORLD;

    static {
        Map<String, SameTick.Act> acts = new LinkedHashMap<>();
        acts.put("use", SameTick.Act.USE_CLICK);
        acts.put("attack", SameTick.Act.ATTACK);
        acts.put("swap", SameTick.Act.SWAP);
        acts.put("click", SameTick.Act.OPEN_CLICK);
        acts.put("tp", SameTick.Act.TP);
        WORLD = Collections.unmodifiableMap(acts);
    }

    /** The server puts him back where he stands: a position packet, and only his accept and its echo in return. */
    public static final String TP_HERE = "execute as @a at @s run tp @s ~ ~ ~";

    private SameTickActs() {
    }

    /** {@link #tries(Session, int, Runnable)}, three tries. */
    public static void tries(Session c, Runnable row) {
        tries(c, 3, row);
    }

    /**
     * A same-tick row run again from its own setup when his action missed the feature's tick ({@link SameTick.PremiseError}),
     * aimed by where the feature really sent. Any other failure ends it, and so does a flag on a try that missed; a try that
     * met returns and its flags are the case's. Out of tries it fails as PREMISE with each try's ticks.
     */
    public static void tries(Session c, int max, Runnable row) {
        StringBuilder log = new StringBuilder();
        try {
            for (int i = 1; ; i++) {
                try {
                    row.run();
                    return;
                } catch (SameTick.PremiseError e) {
                    c.ctx().waitTicks(10);
                    if (!c.scenario().flags().isEmpty()) {
                        throw new AssertionError("[" + c.name() + "] anticheat flagged " + c.scenario().flags().size()
                                + " time(s) on a try that missed: " + c.scenario().flags() + " | " + e.getMessage(), e);
                    }
                    log.append(" try ").append(i).append(": ").append(e.offsets).append(';');
                    SameTick.premise(i < max, c.name() + ": never met in " + max + " tries;" + log + " last: " + e.getMessage());
                    c.note("try " + i + " missed, setting up again: " + e.offsets + " | " + e.getMessage());
                    System.out.println("[" + c.name() + "] try " + i + " missed, setting up again: " + e.offsets);
                    SameTick.aimRetry(i);
                }
            }
        } finally {
            SameTick.aimRetry(0);
        }
    }

    /**
     * True on the first {@code n} client ticks of a stretch: {@code stretch} names the one running now, null outside. Six
     * stretches at most, so a feature that gives way each time still gets its turn.
     */
    public static BooleanSupplier firstTicks(Supplier<String> stretch, int n) {
        String[] last = {null};
        int[] seen = {0, 0};
        return () -> {
            String now = stretch.get();
            if (now != null && !now.equals(last[0])) {
                seen[0] = 0;
                seen[1]++;
            }
            last[0] = now;
            return now != null && seen[1] <= 6 && seen[0]++ < n;
        };
    }

    /** True on every {@code n}-th client tick. */
    public static BooleanSupplier every(int n) {
        int[] tick = {0};
        return () -> tick[0]++ % n == 0;
    }

    /**
     * {@link SameTick} acting only on the ticks {@code when} holds (client thread, asked once a tick; the action lands in the
     * NEXT server tick). His world actions wait for a closed screen as vanilla's do, and his left click may find only air.
     */
    public static SameTick start(SameTick.Act act, BooleanSupplier when, Predicate<Packet<?>> feature, int slotA, int slotB) {
        if (act == SameTick.Act.ATTACK) {
            // Vanilla swallows a click for ten ticks after a miss; the case wants one in this very tick.
            return SameTick.start(act, Integer.MAX_VALUE, feature, slotA, slotB).forceWhen(() -> {
                boolean now = when.getAsBoolean();
                if (now) {
                    Minecraft.getInstance().missTime = 0;
                }
                return now;
            }).digAnywhereWhen(() -> true).armedBy(() -> true).noScreen();
        }
        SameTick st = SameTick.start(act, Integer.MAX_VALUE, feature, slotA, slotB).forceWhen(when);
        return WORLD.containsValue(act) ? st.noScreen() : st;
    }

    /** Server ticks from an action of his to the feature's packet, the fewest seen: 0 they shared one, -1 the feature never came after his. */
    public static int gap(SameTick st) {
        int best = -1;
        for (String f : st.featureTickList().trim().split(" +")) {
            for (String h : st.playerTickList().trim().split(" +")) {
                if (f.isEmpty() || h.isEmpty()) {
                    continue;
                }
                int d = Integer.parseInt(f.replace("+P", "")) - Integer.parseInt(h);
                best = d >= 0 && (best < 0 || d < best) ? d : best;
            }
        }
        return best;
    }

    /** Null when his action and the feature's packet both went out and met, else why not. See {@link Round#judgeWorld}. */
    public static String worldVerdict(SameTick st, String what, boolean holdsForUse) {
        boolean tp = st.act() == SameTick.Act.TP;
        boolean apart = tp || st.act() == SameTick.Act.ATTACK || holdsForUse && st.act() == SameTick.Act.USE_CLICK;
        if (st.done() == 0 || st.playerWindows() == 0) {
            return what + ": his action never reached the wire (nothing tested; " + st.report() + ")";
        }
        if (st.featureWindows() == 0) {
            return what + ": the feature sent nothing (nothing tested; " + st.report() + ")";
        }
        if (apart && st.both() > 0) {
            return what + ": the feature did not wait out his action's tick (" + st.report() + ")";
        }
        // Held for his tick, a turned body may be given back to his hit first: a turn and a tick later the feature acts.
        // Teleports come every few ticks, so the last one before it may be a little older.
        // Anything that does not hold the feature back proves nothing unless one server tick carried both.
        int gap = gap(st);
        return gap >= 0 && (apart ? gap <= (tp ? 5 : 3) : st.both() > 0) ? null
                : what + ": his action and the feature's packet never met (nothing tested; gap " + gap + ", " + st.report() + ")";
    }

    /** Only watches the feature's packets. */
    public static SameTick watch(Predicate<Packet<?>> feature) {
        return SameTick.start(SameTick.Act.TP, Integer.MAX_VALUE, feature, -1, -1);
    }

    /**
     * One action around one run of a feature. A null {@code act} only watches; a null {@code when} is every tick until the
     * feature's first packet has gone out.
     */
    public static Round round(Session c, SameTick.Act act, BooleanSupplier when, Predicate<Packet<?>> feature, int slotA, int slotB) {
        SameTick[] st = {null};
        BooleanSupplier on = when != null ? when : () -> act != null && st[0] != null && st[0].featurePackets() == 0;
        st[0] = c.onClient(mc -> act == null ? watch(feature) : start(act, on, feature, slotA, slotB));
        return new Round(c, act, on, st[0]);
    }

    /**
     * One action around one automated menu run (the case's {@code how}): "click" is his click in the open menu against the
     * run's clicks, "tp" a teleport every three ticks; "swap", "use" and "attack" need a closed screen, so they go against the
     * command that opens the first menu, on every tick until it is out.
     */
    public static Round menuRound(Session c, String how) {
        if (WORLD.containsKey(how) && !"click".equals(how) && !"tp".equals(how)) {
            c.ctx().waitTicks(10); // a console "clear" sent just before runs after an Hx give and takes the sticks
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.waitUntil("two sticks in his hotbar", mc -> !mc.player.getInventory().getItem(4).isEmpty()
                    && !mc.player.getInventory().getItem(5).isEmpty(), 60);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            Round r = round(c, WORLD.get(how), null, p -> p instanceof ServerboundChatCommandPacket, 4, 5);
            c.ctx().waitTicks(3); // his action is going in every tick before the run starts
            return r;
        }
        return round(c, "tp".equals(how) ? SameTick.Act.TP : SameTick.Act.SCREEN_CLICK, "tp".equals(how) ? every(3) : () -> true,
                p -> p instanceof ServerboundContainerClickPacket, -1, -1);
    }

    public static final class Round implements AutoCloseable {

        private final Session c;
        private final SameTick.Act act;
        private final BooleanSupplier when;
        public final SameTick tick;

        private Round(Session c, SameTick.Act act, BooleanSupplier when, SameTick tick) {
            this.c = c;
            this.act = act;
            this.when = when;
            this.tick = tick;
        }

        /** Waits as {@link Session#waitUntil}; a teleport act sends its teleports from here. */
        public void until(String what, Predicate<Minecraft> done, int ticks) {
            for (int t = 0; act == SameTick.Act.TP && t < ticks && !c.onClient(done::test); t++) {
                if (c.onClient(mc -> when.getAsBoolean())) {
                    c.server().command(TP_HERE);
                }
                c.ctx().waitTick();
            }
            c.waitUntil(what, done, act == SameTick.Act.TP ? 1 : ticks);
        }

        public void judge(String what, SameTick.Expect want) {
            SameTick.judge(c, tick, what, want);
        }

        /** A {@link #menuRound}'s verdict: a teleport holds the run for a tick, anything else shares one with it. */
        public void judgeMenu(String what) {
            judge(what, act == SameTick.Act.TP ? SameTick.Expect.APART : SameTick.Expect.SHARE);
        }

        /**
         * The verdict for a feature that acts in the world. An attack and a teleport hold it for their tick
         * ({@code holdsForUse}: his right click too), so the two never share one and the feature follows within three; anything
         * else shares a server tick with it.
         */
        public void judgeWorld(String what, boolean holdsForUse) {
            close();
            c.note(what + " " + tick.report());
            String bad = worldVerdict(tick, what, holdsForUse);
            if (bad != null) {
                SameTick.premise(!bad.contains("nothing tested") || bad.contains("the feature sent nothing"), bad);
                c.check(false, bad);
            }
        }

        /** A second run asked for in the feature's own ticks: at least {@code min} packets went, never two in one server tick. */
        public void judgeSecond(String what, int min) {
            c.ctx().waitTicks(2);
            close();
            int sent = tick.featurePackets();
            c.note(what + ": " + sent + " packet(s) in " + tick.featureWindows() + " server tick(s):" + tick.featureTickList());
            c.check(sent >= min, what + ": " + sent + " packet(s) went out, want at least " + min);
            c.check(sent == tick.featureWindows(), what + ": two packets in one server tick (" + sent + " in "
                    + tick.featureWindows() + ")");
        }

        @Override
        public void close() {
            c.onClient(mc -> {
                tick.close();
                return null;
            });
        }
    }
}
