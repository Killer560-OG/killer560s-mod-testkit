package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit.Settings;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.AURA_CFG;
import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.CFG;
import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.EXEC;
import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.ROOMS;
import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.center;
import static dev.testkit.gametest.hx.HxAcSpawnTrip1202Cases.here;

/**
 * A warp trip starts, and is planned again, while he is still in the air (aclt-airstart-1223), on the two written rooms of
 * {@link HxAcSpawnTrip1202Cases}: A and B, their centers 32 blocks apart on one flat floor. Cheat jar only.
 * <ul>
 *   <li>1223-hx-airstart-trip: Auto Clear is given room B while he falls over room A. The first warp must go from the air, in
 *       the first 6 ticks (before: once he stood).</li>
 *   <li>1223-hx-airstart-fell: the search hands its plan back 60 ms late, when he is under the plan's first spot. Its first
 *       warp must go from where he is by then (before: no plan is searched from the air).</li>
 *   <li>1223-hx-airstart-nothing: a search from the air inside a shut box finds nothing, which is no failed trip yet. The wall
 *       opened before he lands: the trip goes once he stands. Left shut: it fails, once, when he stands.</li>
 *   <li>1223-hx-airstart-offplan: four warps of 8 blocks. The server casts the first one standing, two blocks past its aim, and
 *       a click of his held it a tick, so the next one is still held when that landing comes. No warp may go with a look
 *       planned from the landing he never had, and the new plan's first warp goes in the tick the landing is read. With
 *       100 ms more round trip: one correction a round, and the new plan's warp only behind the landings still due.</li>
 *   <li>1223-hx-airstart-same-&lt;idle|use|attack|swap|click|tp|rerun&gt;: the spawn spot trips of
 *       {@link HxAcSpawnTrip1202Cases#same}, each begun in the air, with his own action in their ticks. Names:
 *       1223-hx-airstart-same-idle, 1223-hx-airstart-same-use, 1223-hx-airstart-same-attack, 1223-hx-airstart-same-swap,
 *       1223-hx-airstart-same-click, 1223-hx-airstart-same-tp, 1223-hx-airstart-same-rerun.</li>
 *   <li>1223-hx-airstart-offplan-same-&lt;the same seven&gt;: the wrong landings with his own action in their ticks. Names:
 *       1223-hx-airstart-offplan-same-idle, 1223-hx-airstart-offplan-same-use, 1223-hx-airstart-offplan-same-attack,
 *       1223-hx-airstart-offplan-same-swap, 1223-hx-airstart-offplan-same-click, 1223-hx-airstart-offplan-same-tp,
 *       1223-hx-airstart-offplan-same-rerun. His click and attack hold the path out of their tick (ActionGate), and the path
 *       lets its sneak up for his menu click: those three go right beside the path's packets, the others in their tick.</li>
 * </ul>
 * GrimAC (default and experimental checkouts) must stay silent in every one.
 */
final class HxAirStart1223Cases {

    private static final Identifier EARLY = Identifier.parse("testkit:airstart_early");
    private static boolean hooked;
    private static volatile boolean watching;
    private static int tick;
    private static boolean inAir;
    private static int packets0;
    private static int corrections0;
    /** The first tick since {@link #begin} that began with a landing come, -1 none yet. */
    private static int landed;
    /** Every tick a warp of the path went in since {@link #begin}: the tick, begun in the air (1/0), landings come and corrections counted by then. */
    private static final List<int[]> WARPS = new ArrayList<>();
    private static long newest;
    private static Consumer<Packet<?>> under;

    private HxAirStart1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-airstart-trip", HxAirStart1223Cases::trip);
        s.test("1223-hx-airstart-fell", HxAirStart1223Cases::fell);
        s.test("1223-hx-airstart-nothing", HxAirStart1223Cases::nothing);
        s.test("1223-hx-airstart-offplan", c -> offplan(c, null));
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp", "rerun"}) {
            s.test("1223-hx-airstart-same-" + a, c -> {
                HxAcSpawnTrip1202Cases.air = true;
                try {
                    HxAcSpawnTrip1202Cases.same(c, a, false);
                } finally {
                    HxAcSpawnTrip1202Cases.air = false;
                }
            });
            s.test("1223-hx-airstart-offplan-same-" + a, c -> offplan(c, a));
        }
    }

    private static int number(String getter) {
        return ((Number) Mod.staticCall(EXEC, getter)).intValue();
    }

    private static long newestWarp() {
        List<?> sent = (List<?>) Mod.staticCall(EXEC, "hopSendTicks");
        return sent.isEmpty() ? -1 : (Long) sent.get(sent.size() - 1);
    }

    /** Client thread. The path's warps are written down from here on. */
    static void begin() {
        packets0 = number("positionPackets");
        corrections0 = number("serverCorrections");
        landed = -1;
        newest = newestWarp();
        WARPS.clear();
    }

    /** Client thread. The first warp since {@link #begin} went in a tick he began in the air. */
    static boolean firstInAir() {
        return !WARPS.isEmpty() && WARPS.get(0)[1] == 1;
    }

    static void watch(Session c) {
        // The rooms were just built: a search before their floor graph is warm takes 600 ms of the fall.
        c.waitUntil("the planner's graph of these rooms", mc -> (Boolean) Mod.staticCall("livemap.autoclear.EtherwarpPathfinder",
                "graphWarm"), 2400);
        c.onClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(EARLY, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
                ClientTickEvents.START_CLIENT_TICK.register(EARLY, m -> {
                    tick++;
                    if (watching && m.player != null) {
                        inAir = !m.player.onGround();
                        if (landed < 0 && number("positionPackets") > packets0) {
                            landed = tick;
                        }
                    }
                });
            }
            Consumer<Packet<?>> before = PacketTrace.tap;
            under = before;
            PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                if (p instanceof ServerboundUseItemPacket && newestWarp() != newest) {   // the path's use, not his
                    newest = newestWarp();
                    WARPS.add(new int[]{tick, inAir ? 1 : 0, number("positionPackets") - packets0,
                            number("serverCorrections") - corrections0});
                }
            };
            begin();
            watching = true;
            return null;
        });
    }

    static void unwatch(Session c) {
        c.onClient(mc -> {
            if (watching) {
                watching = false;
                PacketTrace.tap = under;
            }
            return null;
        });
    }

    /** Falling at {@code speed} blocks a tick or more, from {@code up} blocks over the middle of a room. */
    static void lift(Session c, int room, double up, double speed) {
        BlockPos at = center(room);
        c.hx().call("dungeon.tp", "x", at.getX() + 0.5, "y", at.getY() + up, "z", at.getZ() + 0.5, "yaw", -90f, "pitch", 0f);
        c.waitUntil("falling over " + ROOMS[room], mc -> !mc.player.onGround() && mc.player.getY() > at.getY() + 2
                && mc.player.getY() <= at.getY() + up && mc.player.getDeltaMovement().y < -speed, 80);
    }

    private static Settings settings(Session c) {
        return new Settings(c).with(CFG, "Enabled", true).with(CFG, "DoorOnly", false)
                .with(CFG, "Weapon", Mod.enumValue(CFG + "$Weapon", "HYPERION")).with(AURA_CFG, "SecretAuraEnabled", false);
    }

    /** Client thread. The map's own trip onto room B's middle, kept alive with Interactive Map off. */
    private static void go() {
        Mod.staticCall(EXEC, "setExternalOwner", true);
        Mod.staticCall(EXEC, "etherPath", center(1).below(), null);
    }

    private static int[] firstWarp(Session c, int ticks) {
        for (int i = 0; i < ticks && c.onClient(mc -> WARPS.isEmpty()); i++) {
            c.ctx().waitTick();
        }
        return c.onClient(mc -> WARPS.isEmpty() ? null : WARPS.get(0));
    }

    private static boolean onGoal(Session c, int ticks) {
        BlockPos b = center(1);
        for (int i = 0; ; i++) {
            if (c.onClient(mc -> mc.player.position().distanceTo(new Vec3(b.getX() + 0.5, b.getY(), b.getZ() + 0.5)) < 1.2)) {
                return true;
            }
            if (i >= ticks) {
                return false;
            }
            c.ctx().waitTick();
        }
    }

    private static boolean legit(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only");
        }
        return !Mod.isCheat();
    }

    private static void trip(Session c) {
        if (legit(c)) {
            return;
        }
        try (Settings set = settings(c)) {
            HxAcSpawnTrip1202Cases.stage(c, false);
            watch(c);
            int air = 0;
            int arrived = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < 6; n++) {
                lift(c, 0, 14, 0.3);
                int from = c.onClient(mc -> {
                    begin();
                    HxAcSpawnTrip1202Cases.clear(ROOMS[1]);
                    return tick;
                });
                int[] first = firstWarp(c, 60);
                for (int i = 0; i < 40 && !ROOMS[1].equals(c.onClient(mc -> here())); i++) {
                    c.ctx().waitTick();
                }
                boolean there = ROOMS[1].equals(c.onClient(mc -> here()));
                arrived += there ? 1 : 0;
                air += first != null && first[1] == 1 && first[0] - from <= 6 ? 1 : 0;
                per.append(first == null ? " [no warp" : " [tick " + (first[0] - from) + (first[1] == 1 ? " in the air" : " standing"))
                        .append(there ? "]" : ", never in room B]");
                c.onClient(mc -> {
                    Mod.staticCall(HxAcSpawnTrip1202Cases.AC, "cancel");
                    Mod.staticCall(EXEC, "cancel");
                    return null;
                });
                c.ctx().waitTicks(8);
            }
            c.note("first warp of a trip given in a fall:" + per);
            c.check(arrived >= 5, "only " + arrived + " of 6 trips came to room B (nothing tested):" + per);
            c.check(air >= 5, "the first warp went from the air within 6 ticks in only " + air + " of 6 trips:" + per);
        } finally {
            unwatch(c);
            HxAcSpawnTrip1202Cases.clean(c);
        }
    }

    private static void fell(Session c) {
        if (legit(c)) {
            return;
        }
        try (Settings set = settings(c)) {
            HxAcSpawnTrip1202Cases.stage(c, false);
            watch(c);
            int replans = c.onClient(mc -> {
                Mod.staticCall(EXEC, "testLateSearch", true);
                Mod.staticCall(EXEC, "testSearchEveryTrip", true);
                return number("fellReplans");
            });
            int air = 0;
            int fell = 0;
            int arrived = 0;
            int corrections = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < 5; n++) {
                lift(c, 0, 30, 0.8);
                long mark = LogTap.mark();
                int from = c.onClient(mc -> {
                    begin();
                    go();
                    return tick;
                });
                int[] first = firstWarp(c, 60);
                boolean there = onGoal(c, 40);
                boolean under = LogTap.since(mark).stream().anyMatch(l -> l.contains("while the plan was searched - its first warp goes from there"));
                arrived += there ? 1 : 0;
                fell += under ? 1 : 0;
                air += first != null && first[1] == 1 && first[0] - from <= 6 ? 1 : 0;
                corrections += c.onClient(mc -> number("serverCorrections") - corrections0);
                per.append(first == null ? " [no warp" : " [tick " + (first[0] - from) + (first[1] == 1 ? " in the air" : " standing"))
                        .append(under ? ", from under the plan" : "").append(there ? "]" : ", never on the goal]");
                c.onClient(mc -> {
                    Mod.staticCall(EXEC, "cancel");
                    return null;
                });
                c.ctx().waitTicks(8);
            }
            int again = c.onClient(mc -> number("fellReplans")) - replans;
            c.note("plans searched 60 ms in a fall:" + per + "; planned again for the fall " + again + ", corrections " + corrections);
            c.check(fell >= 4, "only " + fell + " of 5 plans came back with him under their first spot (nothing tested):" + per);
            c.check(air >= 4 && arrived >= 4, "the first warp went from the air within 6 ticks in " + air + " and landed on the goal in "
                    + arrived + " of 5 rounds:" + per);
            c.check(corrections == 0, corrections + " correction(s): a warp aimed from the wrong height:" + per);
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(EXEC, "testLateSearch", false);
                Mod.staticCall(EXEC, "testSearchEveryTrip", false);
                return null;
            });
            unwatch(c);
            HxAcSpawnTrip1202Cases.clean(c);
        }
    }

    private static void nothing(Session c) {
        if (legit(c)) {
            return;
        }
        try (Settings set = settings(c)) {
            HxAcSpawnTrip1202Cases.stage(c, false);
            watch(c);
            BlockPos a = center(0);
            for (boolean opens : new boolean[]{true, false}) {
                c.server().command(String.format("fill %d 68 %d %d 128 %d stone outline", a.getX() - 6, a.getZ() - 6, a.getX() + 6,
                        a.getZ() + 6));
                c.waitUntil("the box on the client", mc -> !mc.level.getBlockState(a.offset(6, 0, 0)).isAir(), 100);
                lift(c, 0, 57, 0.3);
                long mark = LogTap.mark();
                int fails = c.onClient(mc -> {
                    begin();
                    go();
                    return number("failSeq");
                });
                boolean said = false;
                for (int i = 0; i < 28 && !said; i++) {   // nothing found: only once the search gives up
                    c.ctx().waitTick();
                    said = LogTap.since(mark).stream().anyMatch(l -> l.contains("in the air - planning again once he stands"));
                }
                boolean early = c.onClient(mc -> !mc.player.onGround() && mc.player.getY() > a.getY() + 6 && number("failSeq") == fails);
                if (opens) {
                    c.server().command(String.format("fill %d 69 %d %d 127 %d air", a.getX() + 6, a.getZ() - 5, a.getX() + 6, a.getZ() + 5));
                }
                c.waitUntil("he lands", mc -> mc.player.onGround(), 100);
                int stood = c.onClient(mc -> tick);
                int failed = -1;
                for (int i = 0; i < 60 && failed < 0 && c.onClient(mc -> WARPS.isEmpty()); i++) {
                    c.ctx().waitTick();
                    failed = c.onClient(mc -> number("failSeq") > fails) ? c.onClient(mc -> tick) - stood : -1;
                }
                int[] first = c.onClient(mc -> WARPS.isEmpty() ? null : WARPS.get(0));
                boolean there = opens && onGoal(c, 40);
                int searched = searchTicks(mark);
                c.ctx().waitTicks(20);
                int failures = c.onClient(mc -> number("failSeq")) - fails;
                c.note((opens ? "wall opened in the fall: " : "wall left shut: ") + (said ? "nothing found in the air" : "no word of a search")
                        + (early ? ", trip kept" : ", not kept in the air") + "; first warp " + (first == null ? "none" : (first[0] - stood)
                        + " tick(s) after he stood, " + searched + " of them its search") + ", failed " + (failed < 0 ? "never" : failed + " tick(s) after he stood") + ", "
                        + failures + " failure(s)" + (there ? ", on the goal" : ""));
                c.check(said && early, "no search from the air came back empty with the trip kept (nothing tested)");
                if (opens) {
                    c.check(first != null && first[0] - stood - searched <= 5 && there && failures == 0, "the trip did not go once he stood");
                } else {
                    c.check(first == null && failed >= 0 && failures == 1, "want one failed trip, once he stood: " + failures);
                }
                c.onClient(mc -> {
                    Mod.staticCall(EXEC, "cancel");
                    return null;
                });
                c.server().command(String.format("fill %d 69 %d %d 128 %d air", a.getX() - 6, a.getZ() - 6, a.getX() + 6, a.getZ() + 6));
                c.ctx().waitTicks(8);
            }
        } finally {
            unwatch(c);
            HxAcSpawnTrip1202Cases.clean(c);
        }
    }

    /** Ticks the last trip's search waited for the planner thread and ran, from the mod's own line: right after the wall opened the floor graph is cold. */
    private static int searchTicks(long mark) {
        double ms = 0;
        for (String l : LogTap.since(mark)) {
            var m = java.util.regex.Pattern.compile("first warp's turn \\(queued ([0-9.]+) ms, searched ([0-9.]+) ms\\)").matcher(l);
            if (m.find()) {
                ms = Double.parseDouble(m.group(1)) + Double.parseDouble(m.group(2));
            }
        }
        return (int) Math.ceil(ms / 50);
    }

    /** Client thread. The trip onto room B's middle as four warps of 8 blocks, as a plan searched ahead: a wrong landing plans it again. */
    private static void four(net.minecraft.client.Minecraft mc) {
        BlockPos a = center(0).below();
        List<Object> path = new ArrayList<>();
        try {
            var node = Mod.cls("livemap.autoclear.EtherwarpPathfinder$Node").getDeclaredConstructor(double.class, double.class,
                    double.class, BlockPos.class, float.class, float.class);
            node.setAccessible(true);
            for (Object n : HxStray1125Cases.nodes(mc.player.position(), a.east(8), a.east(16), a.east(24), center(1).below())) {
                Vec3 at = (Vec3) Mod.field(n, "pos");
                path.add(node.newInstance(at.x, at.y, at.z, BlockPos.containing(at), Mod.field(n, "yaw"), Mod.field(n, "pitch")));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("EtherwarpPathfinder.Node: " + e, e);
        }
        Mod.staticCall(EXEC, "setExternalOwner", true);
        Mod.staticCall(EXEC, "offerPreplan", mc.player.position(), center(1).below(), -1, false, path);
        Mod.staticCall(EXEC, "etherPath", center(1).below(), null);
        Mod.staticCall(EXEC, "stopImproving");   // else the one straight warp takes over behind the first
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    /** Back on room A's middle, his own actions paused meanwhile. */
    private static void home(Session c, SameTick st, int slot) {
        c.onClient(mc -> {
            if (st != null) {
                st.allow(0);
            }
            Mod.staticCall(EXEC, "cancel");
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.ctx().waitTicks(6);
        BlockPos a = center(0);
        c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", 69.0, "z", a.getZ() + 0.5, "yaw", -90f, "pitch", 0f);
        c.waitUntil("standing in room A", mc -> mc.player.onGround() && ROOMS[0].equals(here()), 100);
        c.ctx().waitTicks(45);   // the landings of a dropped path are its own for 2 s: only then is a wrong one a correction again
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            if (st != null) {
                st.allow(-1);
            }
            return null;
        });
        c.ctx().waitTicks(2);
    }

    private static void offplan(Session c, String act) {
        if (legit(c)) {
            return;
        }
        SameTick.Act his = act == null ? null : switch (act) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try (Settings set = settings(c)) {
            HxAcSpawnTrip1202Cases.stage(c, his == SameTick.Act.ATTACK);
            watch(c);
            boolean menu = his == SameTick.Act.OPEN_CLICK;
            // An old sneak: one that is still fresh is aimed for the standing eye too, and no landing is wrong. Under his menu
            // click it is the path's own (rounds): a key he held would sneak again right behind the click.
            if (!menu) {
                c.ctx().getInput().holdKey(o -> o.keyShift);
            }
            if (his != null) {
                st = c.onClient(mc -> SameTick.start(his, menu ? Integer.MAX_VALUE : 2, HxAirStart1223Cases::feature, 4, 5)
                        .forceWhen(menu ? () -> !WARPS.isEmpty() && tick == WARPS.get(0)[0] + clickAt : null));
            }
            for (int ms : act == null ? new int[]{0, 100} : new int[]{0}) {
                if (ms > 0) {
                    c.onClient(mc -> {
                        Latency.install(ms);
                        return null;
                    });
                }
                rounds(c, st, act, ms);
            }
            if (st != null) {
                boolean beside = menu || his == SameTick.Act.USE_CLICK || his == SameTick.Act.ATTACK;
                int near = st.playerWithinTwoAfterFeature() + st.both();
                SameTick.judge(c, st, "wrong landing", beside ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                st = null;
                c.note("ticks of his in or right behind one of the path's: " + near);
                c.check(near >= 3, "only " + near + " tick(s) of his came in or right behind one of the path's (nothing tested)");
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                Latency.remove();
                if (open != null) {
                    open.close();
                }
                return null;
            });
            c.ctx().getInput().releaseKey(o -> o.keyShift);
            c.hx().call("dungeon.standingEye", "warps", 0);
            unwatch(c);
            HxAcSpawnTrip1202Cases.clean(c);
        }
    }

    /** offplan-same-click: how many ticks after the first warp's his menu click goes. */
    private static volatile int clickAt;

    private static void rounds(Session c, SameTick st, String act, int ms) {
        boolean plain = act == null && ms == 0;   // up to 14 rounds: in some a second warp is out before the landing is read
        int most = act != null ? 8 : ms > 0 ? 4 : 14;
        int rounds = 0;
        int wrong = 0;
        int one = 0;
        int arrived = 0;
        int stale = 0;
        int atOnce = 0;
        int behind = 0;
        while (rounds < most && !(plain && rounds >= 4 && atOnce >= 3)) {
            clickAt = rounds++ % 3;
            home(c, st, act == null ? 2 : 4);
            for (int i = 0; "click".equals(act) && i < 8; i++) {
                c.onClient(mc -> {
                    Mod.staticCall(EXEC, "primeNextWarp");
                    return null;
                });
                c.ctx().waitTick();
            }
            c.hx().call("dungeon.standingEye", "warps", 1);
            c.onClient(mc -> {
                begin();
                four(mc);
                if ("rerun".equals(act)) {
                    Mod.staticCall(EXEC, "cancel");
                    four(mc);
                }
                return null;
            });
            // His left click in every tick until the first warp is held for it.
            for (int i = 0; i < 10 && c.onClient(mc -> Mod.field(EXEC, "pendingInteract") == null); i++) {
                c.onClient(mc -> {
                    KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                    return null;
                });
                c.ctx().waitTick();
            }
            boolean there = false;
            for (int i = 0; i < 50 && !there; i++) {
                if ("tp".equals(act) && i % 4 == 1) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                if ("rerun".equals(act) && i == 3) {
                    c.onClient(mc -> {
                        Mod.staticCall(EXEC, "cancel");
                        go();
                        return null;
                    });
                }
                there = onGoal(c, 1);
            }
            c.ctx().waitTicks(6);
            List<int[]> sent = c.onClient(mc -> new ArrayList<>(WARPS));
            int read = c.onClient(mc -> landed);
            int corrections = c.onClient(mc -> number("serverCorrections") - corrections0);
            StringBuilder line = new StringBuilder();
            int before = 0;
            int[] first = null;
            int old = 0;
            for (int[] w : sent) {
                line.append(' ').append(w[0] - sent.get(0)[0]).append(':').append(w[2]).append('/').append(w[3]);
                before += w[3] == 0 ? 1 : 0;
                old += w[3] == 0 && w[2] > 0 ? 1 : 0;
                first = first == null && w[3] > 0 ? w : first;
            }
            wrong += corrections > 0 ? 1 : 0;
            one += corrections == 1 ? 1 : 0;
            arrived += there ? 1 : 0;
            stale += old;
            atOnce += first != null && first[0] == read ? 1 : 0;
            behind += first != null && first[2] >= before ? 1 : 0;
            c.note(String.format(Locale.ROOT, "%s, %d ms: warps (tick:landings come/corrections)%s; %d correction(s), wrong landing read in"
                    + " tick %s, new plan's first warp %s, %s", act == null ? "wrong landing" : act, ms, line, corrections,
                    sent.isEmpty() || read < 0 ? "-" : String.valueOf(read - sent.get(0)[0]), first == null ? "none" : "in tick "
                    + (first[0] - sent.get(0)[0]), there ? "on the goal" : "never on the goal"));
        }
        c.note((act == null ? "wrong landing" : act) + ", " + ms + " ms: " + wrong + " of " + rounds + " rounds with a wrong landing, "
                + arrived + " on the goal, " + stale + " warp(s) from a landing he never had, new plan's first warp in the tick it was read "
                + atOnce + ", behind every landing due " + behind);
        c.check(wrong >= (act == null ? rounds - 1 : 3), "only " + wrong + " of " + rounds + " rounds had a wrong landing (nothing tested)");
        if (act != null) {
            c.check(arrived >= 3, "only " + arrived + " of " + rounds + " rounds came to the goal");
            return;
        }
        c.check(arrived >= rounds - 1, "only " + arrived + " of " + rounds + " rounds came to the goal");
        c.check(one >= rounds - 1, "one correction in only " + one + " of " + rounds + " rounds");
        if (ms == 0) {
            c.check(stale == 0, stale + " warp(s) went with a look planned from a landing he never had");
            c.check(atOnce >= 2, "the new plan's first warp went in the tick the landing was read in only " + atOnce + " of " + rounds);
        } else {
            c.check(behind >= rounds - 1, "the new plan went ahead of a landing still due in " + (rounds - behind) + " of " + rounds);
        }
    }
}
