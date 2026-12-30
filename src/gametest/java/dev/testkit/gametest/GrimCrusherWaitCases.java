package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;
import static dev.testkit.gametest.SimKit.waitFor;

/**
 * 62-argrim-1230-wayround*: a saved pair (6,20) -> (24,10) with a mover held across its line, so the route flies the
 * two-warp way round, with his own use, attack, hotbar swap, container click or a teleport accept in a tick of one of
 * its warps. His attack and his screen click never share one (the route waits them out). GrimAC (default and experimental): nothing.
 */
final class GrimCrusherWaitCases {

    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String FIELD = "com.killer560.hub.crushers.CrusherField";

    private GrimCrusherWaitCases() {
    }

    static void wayRound(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR), "setStartFromStartNodeOnly", false));
        SameTick st = null;
        try {
            GrimAutoRoutesTests.tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(4);
            long m = LogTap.mark();
            GrimAutoRoutesTests.cmd(ctx, "/ar add path");
            ctx.waitTicks(5);
            GrimAutoRoutesTests.tpRel(ctx, 24.5, 10.5, 0f, 0f);
            ctx.waitTicks(4);
            GrimAutoRoutesTests.cmd(ctx, "/ar add path");
            check(waitFor(ctx, 400, () -> GrimAutoRoutesTests.logHas(m, "planned by the floor planner")), "the pair was never planned");

            var before = GrimAutoRoutesTests.stats();
            GrimAutoRoutesTests.startSampling(ctx);
            long mr = LogTap.mark();
            int rounds0 = rounds(ctx);
            boolean shared = false;
            boolean landed = false;
            List<dev.testkit.harness.WireCapture.Sent> wire = List.of();
            String report = "";
            boolean swap = act == SameTick.Act.SWAP;
            // The route never sends in the tick of his click or screen, so those two are judged as both sent, apart.
            boolean rests = act == SameTick.Act.ATTACK || act == SameTick.Act.OPEN_CLICK;
            for (int attempt = 1; attempt <= 6 && !shared; attempt++) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
                ctx.waitTicks(20);
                GrimAutoRoutesTests.tpRel(ctx, 4.5, 20.5, 0f, 0f);
                ctx.waitTicks(4);
                wall(ctx);
                int base = rounds(ctx);
                int[] turn = {0};
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
                if (act != null) {
                    st = ctx.computeOnClient(mc -> SameTick.start(act, Integer.MAX_VALUE,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4)
                            .forceWhen(() -> wallRounds() > base && (!rests || turn[0]++ % (act == SameTick.Act.ATTACK ? 2 : 8) == 0)));
                    // His use with the AOTV in hand is his own warp: a few round the route's.
                    st.allow(act == SameTick.Act.USE ? 4 : -1);
                    if (act == SameTick.Act.ATTACK) {
                        st.digAnywhereWhen(() -> true);
                    }
                }
                GrimAutoRoutesTests.walkOnto(ctx, 4.5, 20.5, 6, 20);
                if (act == SameTick.Act.TP) {
                    ctx.waitTicks((attempt - 1) % 4); // the accept has to meet a warp a few ticks off
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                landed = act == SameTick.Act.USE ? waitFor(ctx, 100, () -> rounds(ctx) > base)
                        : GrimAutoRoutesTests.waitLanded(ctx, 24, 10, 200) != null;
                ctx.waitTicks(10);
                if (st != null) {
                    SameTick s = st;
                    st = null;
                    ctx.runOnClient(mc -> s.close());
                    report = s.report();
                    check(s.done() > 0 && s.featureWindows() > 0, act + ": his action or the route's use never went: " + report);
                    shared = swap ? s.inputMet() > 0 && s.playerAfterFeature() == 0 : rests || s.both() > 0;
                }
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
                wire = dev.testkit.harness.WireCapture.snapshot();
                if (act == null) {
                    shared = true;
                }
            }
            var samples = GrimAutoRoutesTests.stopSampling(ctx);
            int warps = GrimAutoRoutesTests.delta(before, "etherwarps");
            int uses = GrimAutoRoutesTests.useTicks(samples).size();
            String line = c.name() + ": rounds " + (rounds(ctx) - rounds0) + ", server etherwarps " + warps + ", use ticks " + uses
                    + ", landed " + landed + ", wire ticks " + ticksWith(wire) + " " + report;
            System.out.println(line);
            check(rounds(ctx) > rounds0 && GrimAutoRoutesTests.logHas(mr, "a crusher holds it - going round in "),
                    "the way round was not taken: " + line);
            check(landed, "the way round did not end on #2: " + line);
            check(act == SameTick.Act.USE || warps >= 2, "the way round's two warps were not flown: " + line);
            check(shared, "no server tick carried both: " + line);
            if (act != null && !swap) {
                String his = switch (act) {
                    case USE -> "use_item";
                    case ATTACK -> "swing";
                    case OPEN_CLICK -> "container_click";
                    default -> "accept_teleportation";
                };
                check(wire.stream().anyMatch(x -> x.type().endsWith(":" + his)), "WireCapture: his " + his + " never went out; sent " + wire.stream().map(x -> x.type()).distinct().toList() + " in " + wire.size() + " packets");
                check(together(wire, his) != rests, "WireCapture: a use_item and his " + his + (rests ? " shared a client tick: "
                        : " never shared a client tick: ") + ticksWith(wire));
            }
            c.note(line);
            GrimAutoRoutesTests.noteFlags(c, samples);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            SameTick left = st;
            ctx.runOnClient(mc -> {
                if (left != null) {
                    left.close();
                }
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.WireCapture.stop();
                set(FIELD, "live", List.of());
                ModUnderTest.set(ModUnderTest.config(AR), "setStartFromStartNodeOnly", true);
            });
        }
    }

    /** The wire cut at each client_tick_end, keeping the ticks that sent a use. */
    private static List<List<String>> ticksWith(List<dev.testkit.harness.WireCapture.Sent> wire) {
        List<List<String>> out = new ArrayList<>();
        List<String> tick = new ArrayList<>();
        for (var s : wire) {
            String type = s.type().substring(s.type().indexOf(':') + 1);
            if (type.equals("client_tick_end")) {
                if (tick.contains("use_item")) {
                    out.add(tick);
                }
                tick = new ArrayList<>();
            } else if (!type.startsWith("move_player")) {
                tick.add(type);
            }
        }
        return out;
    }

    private static boolean together(List<dev.testkit.harness.WireCapture.Sent> wire, String his) {
        return ticksWith(wire).stream().anyMatch(t -> t.contains(his) && (!his.equals("use_item")
                || t.indexOf("use_item") != t.lastIndexOf("use_item")));
    }

    private static int rounds(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> wallRounds());
    }

    private static int wallRounds() {
        return (Integer) ModUnderTest.staticCall(EXECUTOR, "wallRounds");
    }

    /** A one-slice mover across the pair's line at x 15, solid for the next 200 ticks, known to the mod. */
    private static void wall(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Class<?> model = Class.forName("com.killer560.hub.dungeon.DungeonModel");
                @SuppressWarnings("unchecked")
                List<int[]> rooms = (List<int[]>) model.getMethod("identifiedRoomsWithRotation").invoke(null);
                Class<?> moverType = Class.forName("com.killer560.hub.crushers.Crushers$Mover");
                var mover = moverType.getDeclaredConstructors()[0].newInstance("test", 15, F, 12, 15, F + 5, 19, true, false,
                        900, 1000, false);
                var make = Class.forName(FIELD + "$Live").getDeclaredConstructor(moverType, int[].class);
                make.setAccessible(true);
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                BlockPos mid = (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock",
                        new Class<?>[]{frame.getClass(), BlockPos.class}, new Object[]{frame, new BlockPos(15, F + 1, 15)});
                for (int[] r : rooms) {
                    Object live = make.newInstance(mover, r);
                    var volume = live.getClass().getDeclaredField("volume");
                    volume.setAccessible(true);
                    if (!((AABB) volume.get(live)).contains(mid.getX() + 0.5, mid.getY() + 0.5, mid.getZ() + 0.5)) {
                        continue;
                    }
                    long now = (Long) ModUnderTest.staticCall("com.killer560.hub.util.PerTickServerClock", "now");
                    var t0 = live.getClass().getDeclaredField("t0");
                    t0.setAccessible(true);
                    t0.setLong(live, now - 700);
                    var known = live.getClass().getDeclaredField("known");
                    known.setAccessible(true);
                    known.setBoolean(live, true);
                    set(FIELD, "live", List.of(live));
                    return;
                }
                throw new AssertionError("no identified room puts the wall on the pair's line (" + rooms.size() + " room(s))");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the wall could not be made: " + e);
            }
        });
    }

    private static void set(String type, String name, Object value) {
        try {
            var f = Class.forName(type).getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
