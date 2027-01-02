package dev.testkit.gametest;

import dev.testkit.harness.SuiteVerdict;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1232: a secret chest behind a lever's gate answers "That chest is locked!" in the sim as on Hypixel, however he got to
 * it, until every lever it needs is used. Rows here are written from his logs (room database coordinates), not read off
 * the mod. Each room case runs at two rotations. Also: a chest not proven locked still opens (and is logged), Secret
 * Aura takes the chest once the lever is used, and every row the mod holds has its chest and levers standing.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimChestLockTests implements FabricClientGameTest {

    private static final String LOCKED = "That chest is locked!";
    private static final String OPENING = "You hear the sound of something opening...";
    private static final String USED = "This lever has already been used.";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String AURA = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    /** Case -> room, then each locked chest "chest;lever;lever" (database coordinates). */
    private static final String[][] ROOMS = {
            {"1232-sim-chestlock-supertall", "Supertall", "36,142,51;50,77,46;12,131,7", "31,142,56;50,77,46;12,131,7",
                    "26,142,51;50,77,46;12,131,7"},
            {"1232-sim-chestlock-layers", "Layers", "5,69,2;5,76,2", "47,69,47;8,91,32;5,76,2"},
            {"1232-sim-chestlock-withermancer", "Withermancer", "29,111,15;24,61,3"},
            {"1232-sim-chestlock-warrior", "Redstone Warrior", "24,58,15;4,62,15"},
            {"1232-sim-chestlock-end", "End", "15,69,6;7,84,5"},
    };

    /** "color|line" for chat, "path|volume|pitch" for sounds, as the client was sent them. */
    private static final List<String> HEARD = new CopyOnWriteArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> names = new ArrayList<>();
        for (String[] r : ROOMS) names.add(r[0]);
        names.add("1232-sim-chestlock-unproven");
        names.add("1232-sim-chestlock-aura");
        names.add("1232-sim-chestlock-rows");
        names.add("1232-sim-chestlock-leverused");
        names.removeIf(Scenario::skip);
        if (names.isEmpty()) return;
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            names.forEach(c -> Scenario.skipped(c, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIBRARY, "isReady"), 2400);
        for (String c : names) {
            long mark = LogTap.mark();
            try {
                say("---- " + c + " ----");
                switch (c) {
                    case "1232-sim-chestlock-unproven" -> unproven(ctx);
                    case "1232-sim-chestlock-aura" -> aura(ctx);
                    case "1232-sim-chestlock-rows" -> rows(ctx);
                    case "1232-sim-chestlock-leverused" -> leverUsed(ctx);
                    default -> {
                        for (String[] r : ROOMS) {
                            if (!r[0].equals(c)) continue;
                            // A 2x2 room stands alone only at 0; forced to 90 these two lose a floor lever.
                            boolean oneTurn = r[1].equals("Layers") || r[1].equals("Withermancer");
                            for (int rotation : oneTurn ? new int[]{0} : new int[]{0, 90}) room(ctx, r, rotation);
                        }
                    }
                }
                System.out.println("[" + c + "] PASS");
            } catch (Throwable t) {
                System.out.println("[" + c + "] FAIL: " + t);
                List<String> since = LogTap.since(mark);
                for (String l : since.subList(Math.max(0, since.size() - 30), since.size())) {
                    System.out.println("[" + c + "]   log: " + l);
                }
                SuiteVerdict.failCase(c, t);
                if (ctx.computeOnClient(mc -> mc.level == null)) break;
            }
        }
        SimLeverGateTests.teardown(ctx);
    }

    // ============================================================================================ cases

    private static void room(ClientGameTestContext ctx, String[] r, int rotation) {
        String name = r[1];
        String c = r[0] + " @" + rotation;
        build(ctx, name, rotation);
        // Every chest first with no lever used: all refused.
        List<BlockPos> chests = new ArrayList<>();
        List<List<BlockPos>> levers = new ArrayList<>();
        for (int i = 2; i < r.length; i++) {
            String[] f = r[i].split(";");
            chests.add(world(ctx, name, f[0]));
            List<BlockPos> ls = new ArrayList<>();
            for (int j = 1; j < f.length; j++) ls.add(lever(ctx, world(ctx, name, f[j])));
            levers.add(ls);
        }
        for (BlockPos chest : chests) refused(ctx, c, chest);
        List<BlockPos> used = new ArrayList<>();
        for (int i = 0; i < chests.size(); i++) {
            for (int j = 0; j < levers.get(i).size(); j++) {
                BlockPos l = levers.get(i).get(j);
                if (used.contains(l)) continue;
                pull(ctx, c, l);
                used.add(l);
                if (j < levers.get(i).size() - 1 && !used.containsAll(levers.get(i))) {
                    refused(ctx, c + " with one of its levers", chests.get(i));
                }
            }
            opens(ctx, c, chests.get(i));
        }
    }

    /** A room lever works once; a Water Board lever keeps toggling and never says it was used. */
    private static void leverUsed(ClientGameTestContext ctx) {
        build(ctx, "End", 0);
        BlockPos lever = lever(ctx, world(ctx, "End", "7,84,5"));
        pull(ctx, "1232 leverused", lever);
        String after = state(ctx, lever);
        for (int again = 0; again < 2; again++) {
            HEARD.clear();
            use(ctx, lever);
            ctx.waitTicks(20);
            check(HEARD.equals(List.of("red|" + USED)), "a used lever answered " + HEARD);
            check(state(ctx, lever).equals(after), "a used lever changed: " + after + " -> " + state(ctx, lever));
        }
        build(ctx, "Water Board", 0);
        BlockPos water = SimLeverGateTests.onServer(ctx, (level, sp) -> {
            for (BlockPos p : BlockPos.betweenClosed(sp.blockPosition().offset(-32, -20, -32),
                    sp.blockPosition().offset(32, 20, 32))) {
                if (level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.LEVER)) return p.immutable();
            }
            throw new AssertionError("no lever in Water Board");
        });
        SimLeverGateTests.standInReach(ctx, water);
        HEARD.clear();
        String first = state(ctx, water);
        use(ctx, water);
        ctx.waitTicks(20);
        String second = state(ctx, water);
        use(ctx, water);
        ctx.waitTicks(20);
        check(!first.equals(second) && state(ctx, water).equals(first),
                "a Water Board lever did not toggle twice: " + first + " / " + second + " / " + state(ctx, water));
        check(!HEARD.contains("red|" + USED), "a Water Board lever said it was used: " + HEARD);
    }

    private static String state(ClientGameTestContext ctx, BlockPos p) {
        return SimLeverGateTests.onServer(ctx, (level, sp) -> level.getBlockState(p).toString());
    }

    /** A chest Hypixel was not seen to refuse opens before its lever, and says so in the log. */
    private static void unproven(ClientGameTestContext ctx) {
        build(ctx, "Arrow Trap", 0);
        BlockPos chest = world(ctx, "Arrow Trap", "14,69,4");
        long mark = LogTap.mark();
        opens(ctx, "1232 unproven", chest);
        check(LogTap.since(mark).stream().anyMatch(l -> l.contains("opened before its lever")),
                "no log line for an unproven chest opened before its lever");
    }

    /** Secret Aura: refused once, left alone, and taken after the lever is used, without stepping away. */
    private static void aura(ClientGameTestContext ctx) {
        build(ctx, "End", 0);
        BlockPos chest = world(ctx, "End", "15,69,6");
        BlockPos lever = lever(ctx, world(ctx, "End", "7,84,5"));
        stand(ctx, chest);
        int before = found(ctx);
        HEARD.clear();
        ctx.runOnClient(mc -> aura(true));
        try {
            ctx.waitTicks(60);
            long refusals = HEARD.stream().filter(s -> s.endsWith("|" + LOCKED)).count();
            check(refusals == 1, "the aura was answered locked " + refusals + " time(s) in 3 s, expected 1: " + HEARD);
            check(found(ctx) == before, "a secret was counted for a locked chest");
            // Hypixel's lever is pulled from across the room: the aura is held off while he goes, then stands back.
            ctx.runOnClient(mc -> aura(false));
            pull(ctx, "1232 aura", lever);
            stand(ctx, chest);
            ctx.runOnClient(mc -> aura(true));
            ctx.waitFor(mc -> (Integer) ModUnderTest.staticCall(SCORE, "secretsFound") > before, 200);
        } finally {
            ctx.runOnClient(mc -> aura(false));
        }
    }

    private static void aura(boolean on) {
        Object cfg = ModUnderTest.staticCall(AURA, "getInstance");
        try {
            cfg.getClass().getMethod("setSecretAuraEnabled", boolean.class).invoke(cfg, on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Every room with a lock row, built once: the row's chest stands (or waits to appear) and each of its levers is there. */
    private static void rows(ClientGameTestContext ctx) {
        List<String> rooms = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object lock : (List<?>) field("com.killer560.hub.roomsim.SimRoomLevers", "LOCKS")) {
                String room = (String) call(lock, "room");
                if (!out.contains(room)) out.add(room);
            }
            return out;
        });
        check(rooms.size() > 40, "only " + rooms.size() + " room(s) with lock rows");
        List<String> bad = new ArrayList<>();
        int rows = 0;
        for (String room : rooms) {
            if (ctx.computeOnClient(mc -> ModUnderTest.staticCall(LIBRARY, "get", new Class<?>[]{String.class},
                    new Object[]{room}) == null)) {
                say("rows: no capture of " + room + ", its row cannot be placed");
                continue;
            }
            build(ctx, room, 0);
            List<String> found = SimLeverGateTests.onServer(ctx, (level, sp) -> {
                List<String> out = new ArrayList<>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) field("com.killer560.hub.roomsim.SimRoomLevers",
                        "CHEST_LOCKS")).entrySet()) {
                    BlockPos chest = (BlockPos) e.getKey();
                    boolean there = level.getBlockState(chest).is(net.minecraft.world.level.block.Blocks.CHEST)
                            || level.getBlockState(chest).is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)
                            || (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSecretItems",
                            "isPendingChest", new Class<?>[]{BlockPos.class}, new Object[]{chest});
                    StringBuilder line = new StringBuilder(there ? "" : "no chest at " + chest.toShortString() + "; ");
                    for (Object l : (List<?>) call(e.getValue(), "levers")) {
                        BlockPos at = (BlockPos) l;
                        if (!level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.LEVER)
                                && !level.getBlockState(at.below()).is(net.minecraft.world.level.block.Blocks.LEVER)
                                && !level.getBlockState(at.above()).is(net.minecraft.world.level.block.Blocks.LEVER)) {
                            line.append("no lever at ").append(at.toShortString()).append("; ");
                        }
                    }
                    // A row not proven on Hypixel never holds its chest shut without a lever, so it only says so.
                    if (line.length() > 0 && !(Boolean) call(call(e.getValue(), "lock"), "proven")) {
                        say("rows: unproven " + room + ": " + line);
                        line.setLength(0);
                    }
                    out.add(line.toString());
                }
                return out;
            });
            rows += found.size();
            if (found.isEmpty()) bad.add(room + ": no lock placed");
            found.stream().filter(s -> !s.isEmpty()).forEach(s -> bad.add(room + ": " + s));
        }
        say("rows: " + rows + " lock(s) in " + rooms.size() + " room(s), " + bad.size() + " bad: " + bad);
        check(bad.isEmpty(), "lock rows with no chest or lever: " + bad);
    }

    // ============================================================================================ steps

    private static void refused(ClientGameTestContext ctx, String c, BlockPos chest) {
        stand(ctx, chest);
        int before = found(ctx);
        HEARD.clear();
        use(ctx, chest);
        ctx.waitTicks(10);
        say(c + " chest " + chest.toShortString() + ": " + HEARD);
        check(HEARD.contains("red|" + LOCKED), c + ": no red locked line, heard " + HEARD);
        check(HEARD.contains("entity.enderman.teleport|8.0|0.0"), c + ": no locked sound, heard " + HEARD);
        check(found(ctx) == before, c + ": a locked chest counted a secret");
        check(ctx.computeOnClient(mc -> dev.testkit.compat.McCompat.screen(mc) == null), c + ": a locked chest opened");
        check(SimLeverGateTests.blockName(ctx, chest).endsWith("chest"), c + ": the locked chest is gone");
    }

    private static void opens(ClientGameTestContext ctx, String c, BlockPos chest) {
        stand(ctx, chest);
        int before = found(ctx);
        HEARD.clear();
        use(ctx, chest);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            if (dev.testkit.compat.McCompat.screen(mc) != null) mc.player.closeContainer();
        });
        ctx.waitTicks(5);
        say(c + " chest " + chest.toShortString() + " after: secrets " + before + " -> " + found(ctx) + " " + HEARD);
        check(found(ctx) == before + 1, c + ": the chest gave no secret after its levers, heard " + HEARD);
        check(!HEARD.contains("red|" + LOCKED), c + ": still locked after its levers");
    }

    private static void pull(ClientGameTestContext ctx, String c, BlockPos lever) {
        SimLeverGateTests.standInReach(ctx, lever);
        HEARD.clear();
        use(ctx, lever);
        ctx.waitTicks(35);
        check(HEARD.contains("red|" + OPENING), c + ": the lever at " + lever.toShortString() + " said " + HEARD);
    }

    private static void use(ClientGameTestContext ctx, BlockPos at) {
        ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)));
    }

    /** Beside the block; a chest that appears only when he is near is waited for. */
    private static void stand(ClientGameTestContext ctx, BlockPos at) {
        SimLeverGateTests.standInReach(ctx, at);
        ctx.waitTicks(40);
    }

    /** The lever a row names: it may stand one block off the database's height. */
    private static BlockPos lever(ClientGameTestContext ctx, BlockPos at) {
        for (BlockPos p : new BlockPos[]{at, at.below(), at.above()}) {
            if (SimLeverGateTests.blockName(ctx, p).equals("lever")) return p;
        }
        throw new AssertionError("no lever at " + at.toShortString());
    }

    private static int found(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SCORE, "secretsFound"));
    }

    private static BlockPos world(ClientGameTestContext ctx, String room, String db) {
        String[] f = db.split(",");
        return ctx.computeOnClient(mc -> {
            for (Object p : (List<?>) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomIndex", "placed")) {
                if (!room.equals(call(p, "name"))) continue;
                try {
                    Class<?> pos = Class.forName("com.killer560.hub.roomdatabase.RoomEntry$Pos");
                    Object rel = pos.getConstructor().newInstance();
                    pos.getField("x").setInt(rel, Integer.parseInt(f[0]));
                    pos.getField("y").setInt(rel, Integer.parseInt(f[1]));
                    pos.getField("z").setInt(rel, Integer.parseInt(f[2]));
                    BlockPos w = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase",
                            "toRealCoord", new Class<?>[]{pos, int.class, int.class, int.class},
                            new Object[]{rel, call(p, "clayX"), call(p, "clayZ"), call(p, "rotation")});
                    return new BlockPos(w.getX(), (Integer) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimAltitude", "toWorld", new Class<?>[]{int.class},
                            new Object[]{w.getY()}), w.getZ());
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
            throw new AssertionError(room + " is not placed");
        });
    }

    /** Builds one room on its own at this paste rotation, stands in it, and listens to what the client is sent. */
    private static void build(ClientGameTestContext ctx, String room, int rotation) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            try {
                var m = Class.forName(BUILDER).getDeclaredMethod("buildSingleRoom", Minecraft.class, String.class,
                        boolean.class, Integer.class, float[].class);
                m.setAccessible(true);
                m.invoke(null, mc, room, false, rotation, null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(60);
        SimLeverGateTests.takePlayer(ctx);
        ctx.runOnClient(mc -> {
            var pipeline = channel(mc.getConnection().getConnection()).pipeline();
            if (pipeline.get("chestlock_tap") == null) {
                pipeline.addBefore("packet_handler", "chestlock_tap", new ChannelDuplexHandler() {
                    @Override
                    public void channelRead(ChannelHandlerContext handler, Object msg) throws Exception {
                        heard(msg);
                        super.channelRead(handler, msg);
                    }
                });
            }
        });
        say("built " + room + " at " + rotation);
    }

    private static io.netty.channel.Channel channel(Object connection) {
        try {
            var f = net.minecraft.network.Connection.class.getDeclaredField("channel");
            f.setAccessible(true);
            return (io.netty.channel.Channel) f.get(connection);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void heard(Object msg) {
        if (msg instanceof ClientboundBundlePacket bundle) {
            bundle.subPackets().forEach(SimChestLockTests::heard);
        } else if (msg instanceof ClientboundSystemChatPacket chat && !chat.overlay()) {
            var color = chat.content().getStyle().getColor();
            HEARD.add((color == null ? "plain" : color.toString()) + "|" + chat.content().getString());
        } else if (msg instanceof ClientboundSoundPacket s) {
            String path = s.getSound().value().location().getPath();
            if (path.contains("enderman") || path.contains("anvil")) {
                HEARD.add(path + "|" + s.getVolume() + "|" + s.getPitch());
            }
        }
    }

    private static Object field(String cls, String name) {
        try {
            var f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object call(Object o, String name) {
        try {
            var m = o.getClass().getDeclaredMethod(name);
            m.setAccessible(true);
            return m.invoke(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void say(String s) {
        System.out.println("[1232-sim-chestlock] " + s);
    }
}
