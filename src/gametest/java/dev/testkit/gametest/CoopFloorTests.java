package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.coop.CoopSync;
import dev.testkit.gametest.coop.GuestPlayer;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Co-op sim phase 5 (coopsim-p5): the whole sim in co-op, on a generated F7 floor.
 * <ul>
 * <li>{@code 1109-coopfloor-fake}: a fake guest ({@link GuestPlayer}) on the host's floor. Its wither key opens a door,
 * its essence click is its own secret, its death counts for the team and for it, walking into a room clears it, a
 * Tic Tac Toe cell it clicks is played, it gets the Hypixel-format dungeon map (calibratable: a 16 px entrance run on
 * the 20 px pitch), and a floor rebuild lands it beside the host.</li>
 * <li>{@code 1109-coopfloor-two}: two real clients ({@code run-coop.sh -s 1109-coopfloor-two}). The guest joins the
 * host's floor; a rebuild lands it at the entrance with the host; its tab shows the run's clock moving and the party;
 * its own Dungeon Map calibrates from the map item; and it steps into Blood's portal and both reach the boss.</li>
 * <li>{@code 1129-coopfloor-partyloop}: two real clients, Party Inner Loop on in both. Each sends its live loop state
 * (the real {@code dg.v1.loop} payload, carried by CoopSync in place of the relay) and the other reads it into its loop
 * table. The guest is put in a puzzle room first; the host's own map sees it there, and when the host walks in after
 * it, the host's puzzle dispatcher holds that puzzle as the guest's ("was in it first") while the guest's does not.</li>
 * <li>{@code 1129-coopfloor-twopilots}: the feature's point. Both clients run their Dungeons Autopilot on the co-op
 * floor with Party Inner Loop on and swap their live loop state; the second pilot starts after the first has picked
 * and published its task, and the two must pick different rooms.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class CoopFloorTests implements FabricClientGameTest {

    static final String FAKE = "1109-coopfloor-fake";
    static final String TWO = "1109-coopfloor-two";
    static final String ICE = "1109-coopfloor-ice";
    static final String LOOP = "1129-coopfloor-partyloop";
    static final String PILOTS = "1129-coopfloor-twopilots";
    private static final String R = "com.killer560.hub.roomsim.";
    private static final String GUEST_NAME = "TkFloorGuest";
    private static final int MAP_ID = 1_234_560;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{FAKE, ICE, TWO, LOOP, PILOTS}) {
            CoopSync.scope(name);
            if (Scenario.skip(name)) {
                continue;
            }
            boolean guestSide = CoopSync.role().equals("guest");
            boolean two = name.equals(TWO) || name.equals(LOOP) || name.equals(PILOTS);
            if (!two && guestSide) {
                Scenario.skipped(name, "the guest side of a two-client run (the host runs it)");
                continue;
            }
            if (two && !CoopSync.active()) {
                Scenario.skipped(name, "two-client case: run it with run-coop.sh (no testkit.coop.role here)");
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            if (!guestSide && !SimPuzzleSolveTests.seedRooms(ctx)) {
                Scenario.skipped(name, "needs real room captures and room database");
                if (two) {
                    CoopSync.fail("host has no room captures");
                }
                continue;
            }
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            Report.caseStarted(name);
            try {
                if (name.equals(FAKE)) {
                    fake(ctx, problems, facts);
                } else if (name.equals(ICE)) {
                    ice(ctx, problems, facts);
                } else if (name.equals(PILOTS)) {
                    if (guestSide) {
                        pilotsGuest(ctx, problems, facts);
                    } else {
                        pilotsHost(ctx, problems, facts);
                    }
                } else if (name.equals(LOOP)) {
                    if (guestSide) {
                        loopGuest(ctx, problems, facts);
                    } else {
                        loopHost(ctx, problems, facts);
                    }
                } else if (!guestSide) {
                    twoHost(ctx, problems, facts);
                } else {
                    twoGuest(ctx, problems, facts);
                }
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                if (two && !problems.isEmpty()) {
                    CoopSync.fail(String.join("; ", problems));
                }
                cleanup(ctx);
            }
            String verdict = problems.isEmpty() ? "PASS" : "FAIL";
            for (String f : facts) {
                println(name, "FACT " + f);
            }
            Report.caseFinished(name, verdict, "n/a (singleplayer)", String.join("; ", problems.isEmpty() ? facts : problems),
                    List.of(), List.of());
            SuiteVerdict.finished(name);
            for (String p : problems) {
                println(name, "PROBLEM " + p);
            }
            println(name, verdict);
            if (!problems.isEmpty()) {
                failed.add(name + ": " + String.join("; ", problems));
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    // ===================================================================================== 1109-coopfloor-fake

    private static void fake(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String code = buildFloor(ctx, f);
        if (code == null) {
            return;
        }
        MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        UUID host = ctx.computeOnClient(mc -> mc.player.getUUID());
        Vec3 hostAt = hostNow(ctx);
        GuestPlayer g = GuestPlayer.joinBesideHost(ctx, s, host, GUEST_NAME, hostAt.add(1, 0, 0));
        UUID guest = g.entity().getUUID();
        g.run(p -> p.getAbilities().invulnerable = true); // void damage below still reaches it
        expect(f, facts, "run started", until(ctx, mc -> (Boolean) call("SimRun", "hasStarted"), 400), true);
        expect(f, facts, "SimCoop sees one guest", until(ctx, mc -> ((List<?>) call("SimCoop", "guestSpots")).size() == 1, 40), true);
        expect(f, facts, "the guest's tab row reads the sim's only class", until(ctx, mc -> tabHas(mc, "] " + GUEST_NAME
                + " (Mage L)"), 200), true);

        // ---- the guests' dungeon map: an item in slot 9 and a picture the scanner calibrates on ----
        int sends0 = num(call("SimCoopMap", "sendsForTest"));
        boolean sent = until(ctx, mc -> num(call("SimCoopMap", "sendsForTest")) > sends0, 60);
        expect(f, facts, "map sent to the guest", sent, true);
        facts.add("map sends before/after " + sends0 + "/" + num(call("SimCoopMap", "sendsForTest")));
        expect(f, facts, "guest slot 9 holds the guests' map", g.ask(p -> {
            MapId id = p.getInventory().getItem(8).get(DataComponents.MAP_ID);
            return id != null && id.id() == MAP_ID;
        }), true);
        byte[] pic = ctx.computeOnClient(mc -> (byte[]) call("SimCoopMap", "paint"));
        int[] run = entranceRun(pic);
        facts.add("entrance run start " + (run[0] & 127) + "," + (run[0] >> 7) + " length " + run[1]);
        expect(f, facts, "entrance run is a 16 px room on the 20 px pitch from 5,5",
                run[1] == 16 && ((run[0] & 127) - 5) % 20 == 0 && ((run[0] >> 7) - 5) % 20 == 0, true);

        // ---- a room the guest walks into is cleared (the host never went there) ----
        Object[] room = ctx.computeOnClient(mc -> otherMobRoom());
        if (room == null) {
            f.add("no mob room away from the host on this floor");
        } else {
            String name = (String) room[0];
            BlockPos c = (BlockPos) room[1];
            expect(f, facts, "room " + name + " cleared before the guest went in", call("SimRoomState", "isCleared",
                    new Class<?>[]{String.class}, name), false);
            g.moveTo(new Vec3(c.getX() + 0.5, hostAt.y + 30, c.getZ() + 0.5), 0, 0);
            g.run(p -> p.getAbilities().flying = true);
            expect(f, facts, "room " + name + " cleared by the guest's visit", until(ctx, mc -> (Boolean) call("SimRoomState",
                    "isCleared", new Class<?>[]{String.class}, name), 60), true);
            g.moveTo(hostAt.add(1, 0, 0), 0, 0);
        }

        // ---- a wither essence the guest clicks is its secret ----
        BlockPos skull = GuestPlayer.onServer(ctx, s, () -> {
            ServerLevel lv = (ServerLevel) g.entity().level();
            BlockPos at = BlockPos.containing(g.entity().position()).offset(0, 0, 2);
            lv.setBlockAndUpdate(at, Blocks.PLAYER_HEAD.defaultBlockState());
            @SuppressWarnings("unchecked")
            java.util.Set<BlockPos> placed = (java.util.Set<BlockPos>) field("SimSecrets", "PLACED_WITHER");
            placed.add(at.immutable());
            return at.immutable();
        });
        int found0 = num(call("SimScore", "secretsFound"));
        g.useOn(skull, Direction.UP);
        expect(f, facts, "essence counted", until(ctx, mc -> num(call("SimScore", "secretsFound")) > found0, 40), true);
        expect(f, facts, "secrets credited to the guest", num(call("SimScore", "secretsBy", new Class<?>[]{UUID.class}, guest)), 1);
        expect(f, facts, "secrets credited to the host", num(call("SimScore", "secretsBy", new Class<?>[]{UUID.class}, host)), 0);

        // ---- the guest's wither key opens a door ----
        door(ctx, s, g, f, facts);

        // ---- a death counts for the team and for the guest ----
        int deaths0 = num(call("SimScore", "deaths"));
        g.run(p -> {
            p.hurtServer((ServerLevel) p.level(), p.damageSources().fellOutOfWorld(), 1000f);
        });
        ctx.waitTicks(2);
        expect(f, facts, "team deaths after the guest's death", num(call("SimScore", "deaths")) - deaths0, 1);
        expect(f, facts, "deaths credited to the guest", num(call("SimScore", "deathsBy", new Class<?>[]{UUID.class}, guest)), 1);
        expect(f, facts, "deaths credited to the host", num(call("SimScore", "deathsBy", new Class<?>[]{UUID.class}, host)), 0);
        expect(f, facts, "guest alive after its death", g.ask(ServerPlayer::isAlive), true);

        // ---- Tic Tac Toe answers the guest's click ----
        ticTacToe(ctx, s, g, f, facts);

        // ---- a rebuild lands the guest with the host ----
        g.moveTo(hostAt.add(40, 20, 40), 0, 0);
        int landings0 = num(call("SimBuilder", "partyLandingsForTest"));
        rebuild(ctx, code);
        expect(f, facts, "party landings after the rebuild", until(ctx, mc -> num(call("SimBuilder", "partyLandingsForTest")) > landings0, 400), true);
        ctx.waitTicks(10);
        Vec3 h = hostNow(ctx);
        Vec3 gp = g.position();
        facts.add("after the rebuild host " + fmt(h) + " guest " + fmt(gp));
        expect(f, facts, "guest landed within 2 blocks of the host", gp.distanceTo(h) < 2, true);
        g.remove();
    }

    private static void door(ClientGameTestContext ctx, MinecraftServer s, GuestPlayer g, List<String> f, List<String> facts) {
        Vec3 hostAt = hostNow(ctx);
        int cell = ctx.computeOnClient(mc -> nearestDoorCell(hostAt));
        facts.add("door cell nearest the host " + cell);
        if (cell >= 0) {
            ctx.runOnClient(mc -> call("SimDoors", "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, mc, cell));
            ctx.waitTicks(20);
        }
        @SuppressWarnings("unchecked")
        List<BlockPos> doors = ctx.computeOnClient(mc -> (List<BlockPos>) call("SimDoors", "doorBlocksForTest",
                new Class<?>[]{int.class}, 2));
        facts.add("shut wither doors " + doors.size());
        if (doors.isEmpty()) {
            f.add("no shut wither door on the floor");
            return;
        }
        BlockPos d = doors.get(0);
        // Stand beside the door column where there is air to stand in and floor under it.
        Vec3 stand = GuestPlayer.onServer(ctx, s, () -> {
            ServerLevel lv = (ServerLevel) g.entity().level();
            // The door's bottom block: the column goes down while it is the same block as the one registered.
            net.minecraft.world.level.block.Block door = lv.getBlockState(d).getBlock();
            int y = d.getY();
            while (y > d.getY() - 8 && lv.getBlockState(new BlockPos(d.getX(), y - 1, d.getZ())).is(door)) {
                y--;
            }
            for (int[] o : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                BlockPos feet = new BlockPos(d.getX() + o[0], y, d.getZ() + o[1]);
                if (lv.getBlockState(feet).isAir() && lv.getBlockState(feet.above()).isAir()) {
                    return new Vec3(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
                }
            }
            return null;
        });
        if (stand == null) {
            f.add("no room to stand beside the door at " + d.toShortString());
            return;
        }
        g.moveTo(stand, 0, 0);
        g.hold(ctx.computeOnClient(mc -> (ItemStack) call("SimDoors", "createWitherKey")));
        long mark = LogTap.mark();
        g.useOn(d, Direction.UP);
        boolean open = false;
        for (int i = 0; i < 120 && !open; i++) {
            open = GuestPlayer.onServer(ctx, s, () -> g.entity().level().getBlockState(d).isAir());
            if (!open) ctx.waitTick();
        }
        expect(f, facts, "door at " + d.toShortString() + " opened by the guest's key", open, true);
        expect(f, facts, "the guest's key was used", g.ask(p -> p.getMainHandItem().isEmpty()), true);
        facts.add("open line seen " + logSeen(mark, "opened a WITHER door") + " (a held key says nothing on Hypixel)");
    }

    /** The 11x11 gap cell of a layout door (not the entrance's) nearest {@code at}, or -1. Client thread. */
    private static int nearestDoorCell(Vec3 at) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "current");
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int idx = 0; idx < 121; idx++) {
            int gx = idx % 11;
            int gz = idx / 11;
            if (gx % 2 == gz % 2) continue;
            int type = num(ModUnderTest.call(layout, "doorType", new Class<?>[]{int.class}, new Object[]{idx}));
            if (type != 1) continue; // a normal door: made wither here
            BlockPos b = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "doorBlock",
                    new Class<?>[]{int.class}, new Object[]{idx});
            if (b == null) continue;
            double d = at.distanceToSqr(Vec3.atCenterOf(b));
            if (d < bestD) {
                bestD = d;
                best = idx;
            }
        }
        return best;
    }

    private static void ticTacToe(ClientGameTestContext ctx, MinecraftServer s, GuestPlayer g, List<String> f, List<String> facts) {
        BlockPos origin = BlockPos.containing(g.position()).offset(3, 2, -1);
        ctx.runOnClient(mc -> mc.execute(() -> call("puzzles.SimTicTacToePuzzle", "build",
                new Class<?>[]{Minecraft.class, BlockPos.class}, mc, origin)));
        BlockPos[] cell = {null};
        until(ctx, mc -> (cell[0] = (BlockPos) call("puzzles.SimTicTacToePuzzle", "emptyCellForTest")) != null, 60);
        if (cell[0] == null) {
            f.add("the Tic Tac Toe board was never built");
            return;
        }
        ctx.waitTicks(10);
        int marks0 = num(call("puzzles.SimTicTacToePuzzle", "playerMarksForTest"));
        g.moveTo(g.position(), 0, 0); // acks the death's teleport, as a real client does; until then uses are dropped
        g.useOn(cell[0], Direction.WEST);
        expect(f, facts, "the guest's Tic Tac Toe move was played", until(ctx, mc ->
                num(call("puzzles.SimTicTacToePuzzle", "playerMarksForTest")) > marks0, 40), true);
        ctx.runOnClient(mc -> call("puzzles.SimTicTacToePuzzle", "reset"));
    }

    // ===================================================================================== 1109-coopfloor-ice

    /** The Ice Path silverfish is put back when a GUEST is near it, though the host is far away (server-side check). */
    private static void ice(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(R + "SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Ice Path"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(40);
        expect(f, facts, "client stands on the room", until(ctx, mc -> mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800), true);
        MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        UUID host = ctx.computeOnClient(mc -> mc.player.getUUID());
        Vec3 hostAt = hostNow(ctx);
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(hostAt, hostAt).inflate(48, 24, 48);
        Vec3 fishAt = GuestPlayer.onServer(ctx, s, () -> {
            var list = s.overworld().getEntitiesOfClass(net.minecraft.world.entity.monster.Silverfish.class, box);
            return list.isEmpty() ? null : list.get(0).position();
        });
        if (fishAt == null) {
            f.add("no sim silverfish near the host to start from");
            return;
        }
        GuestPlayer g = GuestPlayer.joinBesideHost(ctx, s, host, GUEST_NAME, fishAt.add(0, 1, 0));
        g.run(p -> p.getAbilities().invulnerable = true);
        // The host flies 60 blocks away (over RESPAWN_RANGE 24); the guest stays on the fish's cell.
        GuestPlayer.onServer(ctx, s, () -> {
            ServerPlayer hp = s.getPlayerList().getPlayer(host);
            hp.getAbilities().invulnerable = true;
            hp.getAbilities().mayfly = true;
            hp.getAbilities().flying = true;
            return call("SimArrival", "teleport", new Class<?>[]{ServerPlayer.class, ServerLevel.class, double.class,
                    double.class, double.class, java.util.Set.class, float.class, float.class},
                    hp, (ServerLevel) hp.level(), fishAt.x + 60, fishAt.y + 20, fishAt.z, java.util.Set.of(), 0f, 0f);
        });
        ctx.waitTicks(10);
        double far = hostNow(ctx).distanceTo(fishAt);
        facts.add("host " + (int) far + " blocks from the fish, guest on it");
        expect(f, facts, "host is beyond the respawn range", far > 30, true);
        int gone = GuestPlayer.onServer(ctx, s, () -> {
            var list = s.overworld().getEntitiesOfClass(net.minecraft.world.entity.monster.Silverfish.class, box);
            list.forEach(net.minecraft.world.entity.Entity::discard);
            return list.size();
        });
        expect(f, facts, "a fish was there to remove", gone >= 1, true);
        boolean back = false;
        for (int i = 0; i < 40 && !back; i++) {
            ctx.waitTicks(10);
            back = GuestPlayer.onServer(ctx, s, () -> !s.overworld().getEntitiesOfClass(
                    net.minecraft.world.entity.monster.Silverfish.class, box, e -> e.isAlive()).isEmpty());
        }
        expect(f, facts, "the guest's presence put the silverfish back", back, true);
        g.remove();
    }

    // ===================================================================================== 1109-coopfloor-two

    /** Builds the floor, publishes it and waits for the guest; returns {floor code, guest name}, or null with a problem. */
    private static String[] hostMeet(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        CoopSync.put("host-up", "1");
        CoopSync.await(ctx, "guest-up", 900);
        String code = buildFloor(ctx, f);
        if (code == null) {
            return null;
        }
        String hostName = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
        String published = CoopSimTests.publish(ctx, CoopSync.port());
        facts.add(published);
        if (!published.startsWith("published")) {
            f.add(published);
            return null;
        }
        CoopSync.put("host-ready", CoopSync.port() + "\n" + hostName);
        String guestName = CoopSync.await(ctx, "guest-in", 180).trim();
        expect(f, facts, "guest in the PlayerList", until(ctx, mc -> mc.getSingleplayerServer().getPlayerList()
                .getPlayerByName(guestName) != null, 200), true);
        CoopSync.await(ctx, "guest-settled", 120);
        return new String[]{code, guestName};
    }

    private static void twoHost(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String[] met = hostMeet(ctx, f, facts);
        if (met == null) {
            return;
        }
        String code = met[0];
        String guestName = met[1];
        String hostName = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());

        // Party chat: the host's /pc reaches the guest (the guest checks its log), the guest's /pc reaches the host.
        long pcMark = LogTap.mark();
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("pc hello guest"));
        CoopSync.put("host-pc", "1");
        CoopSync.await(ctx, "guest-pc-sent", 60);
        expect(f, facts, "host sees its own /pc in party format", until(ctx, mc -> logSeen(pcMark,
                "Party > " + hostName + ": hello guest"), 100), true);
        expect(f, facts, "host sees the guest's /pc in party format", until(ctx, mc -> logSeen(pcMark,
                "Party > " + guestName + ": hello host"), 200), true);
        expect(f, facts, "a guest's /pc is no unknown command on the host", logSeen(pcMark, "Unknown or incomplete"), false);

        // A rebuild lands everyone at the entrance.
        int landings0 = num(call("SimBuilder", "partyLandingsForTest"));
        rebuild(ctx, code);
        expect(f, facts, "party landings after the rebuild", until(ctx, mc -> num(call("SimBuilder", "partyLandingsForTest")) > landings0, 600), true);
        expect(f, facts, "run started after the rebuild", until(ctx, mc -> (Boolean) call("SimRun", "hasStarted"), 400), true);
        ctx.waitTicks(20);
        Vec3 h = hostNow(ctx);
        CoopSync.put("host-landed", String.format(Locale.ROOT, "%.2f %.2f %.2f", h.x, h.y, h.z));
        expect(f, facts, "map sent to the guest", until(ctx, mc -> num(call("SimCoopMap", "sendsForTest")) > 0, 100), true);
        CoopSync.await(ctx, "guest-checked", 180);

        // Into the boss: the host stands in Blood, the guest is put on the portal (the host's server moves it).
        int[] p = portal(ctx, f);
        if (p == null) {
            return;
        }
        MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        long mark = LogTap.mark();
        GuestPlayer.onServer(ctx, s, () -> {
            ServerPlayer gp = s.getPlayerList().getPlayerByName(guestName);
            return call("SimArrival", "teleport", new Class<?>[]{ServerPlayer.class, ServerLevel.class, double.class,
                    double.class, double.class, java.util.Set.class, float.class, float.class},
                    gp, (ServerLevel) gp.level(), p[0] + 0.5, p[1] + 1.0, p[2] + 0.5, java.util.Set.of(), 0f, 0f);
        });
        boolean in = until(ctx, mc -> logSeen(mark, "into the boss through the Blood room's portal (" + guestName + ")"), 400);
        expect(f, facts, "the guest's step into the portal was taken", in, true);
        expect(f, facts, "the boss fight started", until(ctx, mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.bosssim.BossFight", "running"), 600), true);
        CoopSync.put("host-boss", "1");
        String guestVerdict = CoopSync.await(ctx, "guest-done", 240).trim();
        facts.add("guest verdict: " + guestVerdict);
        expect(f, facts, "guest's own checks", guestVerdict, "PASS");
    }

    /** Joins the host's floor; returns the host's name, or null (with "guest-done" FAIL sent). */
    private static String guestMeet(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        CoopSync.put("guest-up", "1");
        String[] ready = CoopSync.await(ctx, "host-ready", 1200).split("\n");
        String joined = CoopSimTests.joinHost(ctx, "127.0.0.1:" + Integer.parseInt(ready[0].trim()));
        facts.add(joined);
        if (!joined.startsWith("joined")) {
            f.add(joined);
            CoopSync.put("guest-done", "FAIL: " + joined);
            return null;
        }
        CoopSync.put("guest-in", ctx.computeOnClient(mc -> mc.player.getGameProfile().name()));
        CoopSync.pace(ctx, 2000);
        Scenario.ensureRoomDatabase(ctx);   // the guest's own game folder has no room database; its map cannot name a room without it
        CoopSync.put("guest-settled", "1");
        return ready[1].trim();
    }

    private static void twoGuest(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        long pcMark = LogTap.mark();
        String hostName = guestMeet(ctx, f, facts);
        if (hostName == null) {
            return;
        }
        String me = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());

        // Party chat from the host arrives in party format; the guest's own /pc goes up and comes back the same way.
        CoopSync.await(ctx, "host-pc", 60);
        int pc0 = num(call("SimPartyChat", "sentForTest"));
        expect(f, facts, "guest sees the host's /pc in party format", paceUntil(ctx, () -> logSeen(pcMark,
                "Party > " + hostName + ": hello guest"), 10_000), true);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("pc hello host"));
        expect(f, facts, "guest's /pc went up as the co-op payload", paceUntil(ctx, () -> num(call("SimPartyChat",
                "sentForTest")) == pc0 + 1, 5_000), true);
        expect(f, facts, "guest sees its own /pc in party format", paceUntil(ctx, () -> logSeen(pcMark,
                "Party > " + me + ": hello host"), 10_000), true);
        expect(f, facts, "a guest's /pc is no unknown command", logSeen(pcMark, "Unknown or incomplete"), false);
        CoopSync.put("guest-pc-sent", "1");

        String[] at = CoopSync.await(ctx, "host-landed", 300).trim().split(" ");
        Vec3 hostAt = new Vec3(Double.parseDouble(at[0]), Double.parseDouble(at[1]), Double.parseDouble(at[2]));
        boolean landed = paceUntil(ctx, () -> ctx.computeOnClient(mc -> mc.player != null && McCompat.screen(mc) == null
                && mc.player.position().distanceTo(hostAt) < 3), 30_000);
        facts.add("guest at " + fmt(ctx.computeOnClient(mc -> mc.player.position())) + ", host landed at " + fmt(hostAt));
        expect(f, facts, "guest landed with the host after the rebuild", landed, true);

        // The run's numbers are the host's, read off the tab like Hypixel's.
        expect(f, facts, "guest's tab shows Party (2) with both names", paceUntil(ctx, () -> ctx.computeOnClient(mc ->
                tabHas(mc, "Party (2)") && tabHas(mc, "] " + hostName + " (") && tabHas(mc, "] " + me + " (")), 15_000), true);
        String t0 = ctx.computeOnClient(mc -> tabLine(mc, " Time: "));
        CoopSync.pace(ctx, 2500);
        String t1 = ctx.computeOnClient(mc -> tabLine(mc, " Time: "));
        facts.add("tab clock " + t0 + " -> " + t1);
        expect(f, facts, "guest's tab clock moves", t0 != null && t1 != null && !t0.equals(t1), true);
        expect(f, facts, "guest's tab class text is the sim's only class", ctx.computeOnClient(mc ->
                tabHas(mc, "] " + me + " (Mage L)")), true);
        expect(f, facts, "guest's tab has the secrets line", ctx.computeOnClient(mc -> tabLine(mc, " Secrets Found: ") != null), true);

        // Its own map features read the map item the host sends.
        boolean cal = paceUntil(ctx, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.livemap.LiveMapReads", "mapItemCalibrated")), 20_000);
        expect(f, facts, "guest's dungeon map calibrated from the host's map item", cal, true);
        expect(f, facts, "guest holds the map in slot 9", ctx.computeOnClient(mc -> {
            MapId id = mc.player.getInventory().getItem(8).get(DataComponents.MAP_ID);
            return id != null && id.id() == MAP_ID;
        }), true);
        CoopSync.put("guest-checked", "1");

        CoopSync.await(ctx, "host-boss", 600);
        boolean boss = paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "isSimBoss"), 30_000);
        expect(f, facts, "guest reached the boss", boss, true);
        CoopSync.put("guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
        CoopSync.pace(ctx, 1000);
    }

    // ================================================================================ 1129-coopfloor-partyloop

    private static final String AS = "com.killer560.hub.autosecret.";
    private static final String OCC = "com.killer560.hub.autopuzzles.PartyOccupancy";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    /** The name of the room this client's map puts it in (the puzzle dispatcher's own read), or null. */
    private static String roomHere() {
        Object e = ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature", "currentRoomEntry");
        try {
            return e == null ? null : (String) e.getClass().getField("name").get(e);
        } catch (ReflectiveOperationException x) {
            throw new AssertionError("no RoomEntry.name: " + x, x);
        }
    }
    /** Puzzle rooms the host may stand the guest in (no Blaze: always taken over; no Ice Fill: its own rule). */
    private static final List<String> HOLDABLE = List.of("Water Board", "Boulder", "Tic Tac Toe", "Ice Path",
            "Creeper Beams", "Teleport Maze", "Three Weirdos", "Quiz");

    /** Party Inner Loop on, with this client's own Autopilot settings left as they are. */
    private static void loopOn(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AS + "AutoSecretConfig"), "setPartyInnerLoop", true));
    }

    /** This client's live loop state as the wire carries it: name, a newline, the dg.v1.loop JSON. */
    private static String loopWire(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object self = ModUnderTest.staticCall(AS + "PartyLoop", "self");
            Object json = ModUnderTest.staticCall("com.killer560.hub.partydata.PartyDataProtocol", "loopPayload",
                    new Class<?>[]{self.getClass()}, new Object[]{self});
            return mc.player.getGameProfile().name() + "\n" + json;
        });
    }

    /** Reads the other client's wire line through the mod's own parser into its loop table; returns the member. */
    private static Object loopHear(ClientGameTestContext ctx, String wire) {
        String[] p = wire.split("\n", 2);
        return ctx.computeOnClient(mc -> {
            Object m = ModUnderTest.staticCall("com.killer560.hub.partydata.PartyDataProtocol", "readLoop",
                    new Class<?>[]{String.class, com.google.gson.JsonElement.class},
                    new Object[]{p[0], com.google.gson.JsonParser.parseString(p[1])});
            if (m != null) {
                ModUnderTest.staticCall(AS + "PartyLoop", "testOffer", new Class<?>[]{m.getClass()}, new Object[]{m});
            }
            return m;
        });
    }

    private static Object loopCount(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var fl = Class.forName(AS + "PartyLoop").getDeclaredField("PEERS");
                fl.setAccessible(true);
                return ((java.util.Map<?, ?>) fl.get(null)).size();   // peers heard (him not included)
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no PartyLoop.PEERS: " + e, e);
            }
        });
    }

    private static Object firstIn(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> ModUnderTest.staticCall(OCC, "firstIn", new Class<?>[]{String.class},
                new Object[]{room}));
    }

    /**
     * The guest joins an offline-mode host, so its UUID is a version 3 one. The map's teammate filter
     * (InteractiveMapFeature.isTeammate) throws out every player entity that is not version 4 (disguised mobs; every
     * real account is v4), so the host's map listed no teammate and never opened the guest's room (coop3 log: "host's
     * map teammates: [] party [TkGuest]"). Gives the guest's entity on this client a v4 UUID; true once it is there.
     */
    private static boolean v4(Minecraft mc, String name) {
        for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
            if (p != mc.player && p.getGameProfile().name().equalsIgnoreCase(name)) {
                if (p.getUUID().version() != 4) {
                    long hi = (p.getUUID().getMostSignificantBits() & ~0xF000L) | 0x4000L;
                    p.setUUID(new java.util.UUID(hi, p.getUUID().getLeastSignificantBits()));
                }
                return true;
            }
        }
        return false;
    }

    private static void teleport(ClientGameTestContext ctx, MinecraftServer s, String who, double x, double y, double z) {
        GuestPlayer.onServer(ctx, s, () -> {
            ServerPlayer sp = s.getPlayerList().getPlayerByName(who);
            sp.getAbilities().invulnerable = true;
            sp.getAbilities().mayfly = true;
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            return call("SimArrival", "teleport", new Class<?>[]{ServerPlayer.class, ServerLevel.class, double.class,
                    double.class, double.class, java.util.Set.class, float.class, float.class},
                    sp, (ServerLevel) sp.level(), x, y, z, java.util.Set.of(), 0f, 0f);
        });
    }

    private static void loopHost(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String[] met = hostMeet(ctx, f, facts);
        if (met == null) {
            return;
        }
        String guestName = met[1];
        String hostName = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
        rebuild(ctx, met[0]);
        expect(f, facts, "run started after the rebuild", until(ctx, mc -> (Boolean) call("SimRun", "hasStarted"), 400), true);
        loopOn(ctx);
        ctx.waitTicks(20);
        CoopSync.put("host-loop", loopWire(ctx));
        Object heard = loopHear(ctx, CoopSync.await(ctx, "guest-loop", 300));
        expect(f, facts, "host read the guest's dg.v1.loop", heard != null, true);
        expect(f, facts, "host's loop table holds the guest", loopCount(ctx), 1);

        // A puzzle room of this floor, and a spot outside it the host waits at (another cell, 30 blocks off).
        Object[] pick = ctx.computeOnClient(mc -> {
            Object l = ModUnderTest.staticCall(LAYOUT, "current");
            int rooms = l == null ? 0 : num(ModUnderTest.call(l, "roomCount", new Class<?>[0], new Object[0]));
            for (int r = 0; r < rooms; r++) {
                String n = (String) ModUnderTest.call(l, "name", new Class<?>[]{int.class}, new Object[]{r});
                if (HOLDABLE.contains(n)) {
                    int cell = ((int[]) ModUnderTest.call(l, "tiles", new Class<?>[]{int.class}, new Object[]{r}))[0];
                    BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                            new Object[]{cell});
                    for (int[] d : new int[][]{{32, 0}, {-32, 0}, {0, 32}, {0, -32}}) {
                        Object other = ModUnderTest.call(l, "roomAtWorld", new Class<?>[]{double.class, double.class},
                                new Object[]{c.getX() + d[0] + 0.5, c.getZ() + d[1] + 0.5});
                        if (num(other) != r) {
                            return new Object[]{n, c, d};
                        }
                    }
                }
            }
            return null;
        });
        if (pick == null) {
            f.add("no holdable puzzle room on this floor");
            CoopSync.put("host-room", "none");
            return;
        }
        String room = (String) pick[0];
        BlockPos c = (BlockPos) pick[1];
        int[] d = (int[]) pick[2];
        facts.add("puzzle room " + room + " at " + c.toShortString());
        MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        teleport(ctx, s, hostName, c.getX() + d[0] + 0.5, c.getY() + 12, c.getZ() + d[1] + 0.5);
        teleport(ctx, s, guestName, c.getX() + 0.5, c.getY() + 4, c.getZ() + 0.5);
        CoopSync.put("host-alt", String.valueOf(ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAltitude", "offset")));
        CoopSync.put("host-room", room);
        String gl = guestName.toLowerCase(Locale.ROOT);
        boolean seen = until(ctx, mc -> v4(mc, guestName) && gl.equals(
                ModUnderTest.staticCall(OCC, "firstIn", new Class<?>[]{String.class}, new Object[]{room})), 300);
        facts.add("DIAG host " + ctx.computeOnClient(mc -> diag(mc, room, c.getX(), c.getZ())));
        facts.add("host's map teammates: " + ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "forEachTeammate",
                    new Class<?>[]{java.util.function.ObjIntConsumer.class},
                    new Object[]{(java.util.function.ObjIntConsumer<String>) (n, cell) -> out.add(n + "@" + cell)});
            return out + " party " + ModUnderTest.staticCall("com.killer560.hub.leapmenu.PartyTracker", "teammates");
        }));
        expect(f, facts, "host's map sees the guest in " + room + " first", seen, true);
        ctx.waitTicks(20);
        long mark = LogTap.mark();
        teleport(ctx, s, hostName, c.getX() + 2.5, c.getY() + 4, c.getZ() + 0.5);
        expect(f, facts, "host's dispatcher holds " + room + " as the guest's", until(ctx, mc -> logSeen(mark,
                "[AutoPuzzles] " + room + ": " + gl + " was in it first"), 300), true);
        expect(f, facts, "host stands in " + room, ctx.computeOnClient(mc -> roomHere()), room);
        expect(f, facts, "host's hold is the guest", ctx.computeOnClient(mc -> ModUnderTest.staticCall(OCC,
                "heldByOther", new Class<?>[]{String.class}, new Object[]{room})), gl);
        CoopSync.put("host-in-room", "1");
        String guestVerdict = CoopSync.await(ctx, "guest-done", 240).trim();
        facts.add("guest verdict: " + guestVerdict);
        expect(f, facts, "guest's own checks", guestVerdict, "PASS");
    }

    private static void loopGuest(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String hostName = guestMeet(ctx, f, facts);
        if (hostName == null) {
            return;
        }
        loopOn(ctx);
        Object heard = loopHear(ctx, CoopSync.await(ctx, "host-loop", 900));
        expect(f, facts, "guest read the host's dg.v1.loop", heard != null, true);
        CoopSync.put("guest-loop", loopWire(ctx));
        expect(f, facts, "guest's loop table holds the host", loopCount(ctx), 1);
        // Its own map reads the map item the host sends; without it the guest's map has no room for where it stands.
        expect(f, facts, "guest's dungeon map calibrated from the host's map item", paceUntil(ctx, () -> ctx.computeOnClient(mc ->
                (Boolean) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapReads", "mapItemCalibrated")), 30_000), true);
        String room = CoopSync.await(ctx, "host-room", 300).trim();
        if (!room.equals("none")) {
            long mark = LogTap.mark();
            // The sim builds its floor shifted in y (SimAltitude) and only the host knows the shift; a real server has none.
            // The guest's room scan reads the shift, so give it the host's: its own scan must then name the room.
            int alt = Integer.parseInt(CoopSync.await(ctx, "host-alt", 300).trim());
            dev.testkit.gametest.mod.Mod.setField("com.killer560.hub.roomsim.SimAltitude", "offset", alt);
            facts.add("guest room scan shifted " + alt);
            CoopSync.pace(ctx, 6000);
            facts.add("DIAG guest " + ctx.computeOnClient(mc -> diag(mc, room, (int) Math.floor(mc.player.getX()), (int) Math.floor(mc.player.getZ()))));
            expect(f, facts, "guest stands in " + room, paceUntil(ctx, () -> ctx.computeOnClient(mc -> room.equals(roomHere())),
                    15_000), true);
            CoopSync.await(ctx, "host-in-room", 300);
            CoopSync.pace(ctx, 1500);
            expect(f, facts, "guest (first in) holds nothing against itself", firstIn(ctx, room), null);
            expect(f, facts, "guest's dispatcher never held " + room, logSeen(mark, "was in it first"), false);
        }
        CoopSync.put("guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
        CoopSync.pace(ctx, 1000);
    }

    // ================================================================================ 1129-coopfloor-twopilots

    private static final java.util.regex.Pattern PICK = java.util.regex.Pattern.compile("\\| pick (\\w+) (.+?) -?\\d+\\.\\d+/");

    /** The kind and room of this client's newest Autopilot pick since {@code mark}, or null. */
    private static String lastPick(long mark) {
        String got = null;
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher m = PICK.matcher(l);
            if (m.find()) {
                got = m.group(1) + " " + m.group(2);
            }
        }
        return got;
    }

    /** This client's Autopilot goes (Blood First off, so the first pick is a plain task). */
    private static boolean pilotStart(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object puz = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(puz, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(puz, "setEtherwarpReposition", true);
            ModUnderTest.set(puz, "setAutoPuzzlePathingEnabled", true);
            Object as = ModUnderTest.config(AS + "AutoSecretConfig");
            Object solo = ModUnderTest.enumValue(AS + "AutoSecretConfig$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
        });
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS + "AutoSecretFeature", "startAutopilot"));
    }

    private static String waitPick(ClientGameTestContext ctx, long mark) {
        String got = null;
        for (int i = 0; i < 200 && got == null; i++) {
            ctx.waitTicks(5);
            got = lastPick(mark);
        }
        return got;
    }

    private static boolean pilotRunning(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS + "AutoSecretFeature", "isRunning"));
    }

    private static void pilotsHost(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String[] met = hostMeet(ctx, f, facts);
        if (met == null) {
            return;
        }
        rebuild(ctx, met[0]);
        expect(f, facts, "run started after the rebuild", until(ctx, mc -> (Boolean) call("SimRun", "hasStarted"), 400), true);
        loopOn(ctx);
        ctx.waitTicks(20);
        CoopSync.put("host-loop", loopWire(ctx));
        expect(f, facts, "host read the guest's dg.v1.loop", loopHear(ctx, CoopSync.await(ctx, "guest-loop", 300)) != null, true);
        long mark = LogTap.mark();
        expect(f, facts, "host's Autopilot started", pilotStart(ctx), true);
        String mine = waitPick(ctx, mark);
        facts.add("host's pick: " + mine);
        if (mine == null) {
            f.add("the host's Autopilot never picked a task");
            CoopSync.put("host-pick", "none");
            return;
        }
        ctx.waitTicks(10);   // its loop state carries the task now
        CoopSync.put("host-loop", loopWire(ctx));
        CoopSync.put("host-pick", mine);
        String theirs = CoopSync.await(ctx, "guest-pick", 300).trim();
        facts.add("guest's pick: " + theirs);
        expect(f, facts, "the two Autopilots picked different rooms", !theirs.equals(mine) && !theirs.equals("none"), true);
        expect(f, facts, "host's Autopilot still running", pilotRunning(ctx), true);
        String guestVerdict = CoopSync.await(ctx, "guest-done", 240).trim();
        facts.add("guest verdict: " + guestVerdict);
        expect(f, facts, "guest's own checks", guestVerdict, "PASS");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS + "DungeonsAutopilot", "setOn", new Class<?>[]{boolean.class},
                new Object[]{false}));
    }

    private static void pilotsGuest(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        String hostName = guestMeet(ctx, f, facts);
        if (hostName == null) {
            return;
        }
        loopOn(ctx);
        expect(f, facts, "guest read the host's dg.v1.loop", loopHear(ctx, CoopSync.await(ctx, "host-loop", 900)) != null, true);
        CoopSync.put("guest-loop", loopWire(ctx));
        expect(f, facts, "guest's dungeon map calibrated from the host's map item", paceUntil(ctx, () -> ctx.computeOnClient(mc ->
                (Boolean) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapReads", "mapItemCalibrated")), 30_000), true);
        String theirs = CoopSync.await(ctx, "host-pick", 600).trim();
        facts.add("host's pick: " + theirs);
        // the host's loop state again, now with its task in it
        expect(f, facts, "guest read the host's task", loopHear(ctx, CoopSync.get("host-loop")) != null, true);
        long mark = LogTap.mark();
        expect(f, facts, "guest's Autopilot started", pilotStart(ctx), true);
        String mine = waitPick(ctx, mark);
        facts.add("guest's pick: " + mine);
        CoopSync.put("guest-pick", mine == null ? "none" : mine);
        if (mine == null) {
            f.add("the guest's Autopilot never picked a task");
        } else {
            expect(f, facts, "guest's pick is not the host's", mine.equals(theirs), false);
        }
        expect(f, facts, "guest's Autopilot running", pilotRunning(ctx), true);
        CoopSync.put("guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
        CoopSync.pace(ctx, 1000);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS + "DungeonsAutopilot", "setOn", new Class<?>[]{boolean.class},
                new Object[]{false}));
    }

    private static String diag(Minecraft mc, String room, int px, int pz) {

            try {
                String R = "com.killer560.hub.roomsim.";
                Object lib = ModUnderTest.staticCall(R + "RoomLibrary", "get", new Class<?>[]{String.class}, new Object[]{room});
                int off = (Integer) ModUnderTest.staticCall(R + "SimAltitude", "offset");
                int margin = lib.getClass().getField("margin").getInt(lib);
                java.lang.reflect.Method at = lib.getClass().getMethod("at", int.class, int.class, int.class);
                java.util.List<?> pal = (java.util.List<?>) lib.getClass().getField("palette").get(lib);
                int cx = margin + 15;
                StringBuilder sb = new StringBuilder("room " + room + " off " + off + " margin " + margin + " h " + mc.level.getMinY() + ".." + mc.level.getMaxY() + " core " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.size() + " | ");
                int wx = Math.floorDiv(px + 200, 32) * 32 - 185;
                int wz = Math.floorDiv(pz + 200, 32) * 32 - 185;
                int diffs = 0;
                for (int y = 140; y >= 12; y--) {
                    short id = (Short) at.invoke(lib, cx, y, cx);
                    String cap = id >= 0 && id < pal.size() ? (String) pal.get(id) : "minecraft:air";
                    String w = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                            mc.level.getBlockState(new BlockPos(wx, y + off, wz)).getBlock()).toString();
                    if (!w.equals(cap) && !(cap.endsWith("air") && w.endsWith("air")) && diffs++ < 6) {
                        sb.append(y).append(':').append(cap).append("!=").append(w).append(' ');
                    }
                }
                String DB = "com.killer560.hub.roomdatabase.RoomDatabase";
                int capCore = (Integer) ModUnderTest.staticCall(DB, "coreOfColumn", new Class<?>[]{java.util.function.IntFunction.class},
                        new Object[]{(java.util.function.IntFunction<String>) y -> {
                            try {
                                short id = (Short) at.invoke(lib, cx, y, cx);
                                return id >= 0 && id < pal.size() ? (String) pal.get(id) : null;
                            } catch (ReflectiveOperationException x) {
                                return null;
                            }
                        }});
                int worldCore = (Integer) ModUnderTest.staticCall(DB, "getCore", new Class<?>[]{net.minecraft.world.level.Level.class, int.class, int.class},
                        new Object[]{mc.level, wx, wz});
                Object capHit = ModUnderTest.staticCall(DB, "lookup", new Class<?>[]{int.class}, new Object[]{capCore});
                Object worldHit = ModUnderTest.staticCall(DB, "lookup", new Class<?>[]{int.class}, new Object[]{worldCore});
                sb.append("capCore ").append(capCore).append("->").append(capHit == null ? null : capHit.getClass().getField("name").get(capHit))
                        .append(" worldCore ").append(worldCore).append("->").append(worldHit == null ? null : worldHit.getClass().getField("name").get(worldHit)).append(' ');
                return sb.append("diffs ").append(diffs).append(" at ").append(wx).append(',').append(wz).toString();
            } catch (ReflectiveOperationException x) {
                return "diag failed " + x;
            }
            }

    // ================================================================================================ helpers

    /** Plans and builds an F7 in the sim world and waits for the build; returns its code, or null with a problem. */
    private static String buildFloor(ClientGameTestContext ctx, List<String> f) {
        String code = null;
        for (int i = 0; i < 6 && code == null; i++) {
            code = SimBossTests.planF7(ctx);
        }
        if (code == null) {
            f.add("no F7 could be planned");
            return null;
        }
        String c = code;
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            java.util.function.Consumer<Minecraft> build = cl -> ModUnderTest.staticCall(R + "SimBuilder", "build",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{cl, c});
            ModUnderTest.staticCall(R + "SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                    java.util.function.Consumer.class, String.class}, new Object[]{mc, c, build, "Generating Floor 7"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(40);
        return code;
    }

    /** Rebuilds the same floor in the open sim world (no new world: the guest stays connected). */
    private static void rebuild(ClientGameTestContext ctx, String code) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            java.util.function.Consumer<Minecraft> build = cl -> ModUnderTest.staticCall(R + "SimBuilder", "build",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{cl, code});
            ModUnderTest.staticCall(R + "SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                    java.util.function.Consumer.class, String.class}, new Object[]{mc, code, build, "Generating Floor 7"});
        }));
        Scenario.awaitSimBuild(ctx, before);
    }

    private static int[] portal(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimTeleportCommands", "goTo",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Blood"}));
        if (!until(ctx, mc -> "Blood".equals(call("SimState", "currentRoomName")), 200)) {
            f.add("/goto Blood never put the host in the Blood room");
            return null;
        }
        if (!until(ctx, mc -> bossPortal() != null, 400)) {
            f.add("no portal opened in Blood");
            return null;
        }
        return ctx.computeOnClient(mc -> bossPortal());
    }

    /** BossPortal.portal(): the class is package-private, so reflection needs setAccessible. */
    private static int[] bossPortal() {
        try {
            java.lang.reflect.Method m = Class.forName("com.killer560.hub.bosssim.BossPortal").getDeclaredMethod("portal");
            m.setAccessible(true);
            return (int[]) m.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("BossPortal.portal(): " + e, e);
        }
    }

    /** A mob room ({name, center}) that is not the room the host stands in. Client thread. */
    private static Object[] otherMobRoom() {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "current");
        int rooms = num(ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]));
        String here = (String) call("SimState", "currentRoomName");
        for (int r = 0; r < rooms; r++) {
            String name = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
            Object entry = ModUnderTest.call(layout, "entry", new Class<?>[]{int.class}, new Object[]{r});
            if (name == null || entry == null || name.equals(here) || "Unknown".equals(name)) {
                continue;
            }
            String type;
            try {
                Object t = entry.getClass().getField("type").get(entry);
                type = t == null ? "" : t.toString().toUpperCase(Locale.ROOT);
            } catch (ReflectiveOperationException e) {
                continue;
            }
            if (type.equals("ENTRANCE") || type.equals("PUZZLE") || type.equals("BLOOD") || type.equals("FAIRY") || type.equals("TRAP")) {
                continue;
            }
            int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
            if (tiles == null || tiles.length == 0) {
                continue;
            }
            BlockPos c = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "cellCenter",
                    new Class<?>[]{int.class}, new Object[]{tiles[0]});
            return new Object[]{name, c};
        }
        return null;
    }

    /** DungeonMapScanner.calibrate's read: {start pixel, length} of the first run of color 30 at least 16 long. */
    private static int[] entranceRun(byte[] c) {
        int len = 0;
        int start = 0;
        for (int i = 0; i < c.length; i++) {
            if (c[i] == 30) {
                if (len == 0) {
                    start = i;
                }
                len++;
            } else {
                if (len >= 16) {
                    return new int[]{start, len};
                }
                len = 0;
            }
        }
        return new int[]{start, len};
    }

    private static String tabLine(Minecraft mc, String prefix) {
        if (mc.getConnection() == null) {
            return null;
        }
        for (var info : mc.getConnection().getOnlinePlayers()) {
            String t = info.getTabListDisplayName() == null ? "" : info.getTabListDisplayName().getString();
            if (t.startsWith(prefix)) {
                return t;
            }
        }
        return null;
    }

    private static boolean tabHas(Minecraft mc, String part) {
        if (mc.getConnection() == null) {
            return false;
        }
        for (var info : mc.getConnection().getOnlinePlayers()) {
            String t = info.getTabListDisplayName() == null ? "" : info.getTabListDisplayName().getString();
            if (t.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static void cleanup(ClientGameTestContext ctx) {
        try {
            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            if (s != null) {
                GuestPlayer.removeAll(ctx, s);
            }
        } catch (Throwable ignored) {
            // never let cleanup replace the verdict
        }
        if (ctx.computeOnClient(mc -> mc.level != null)) {
            if (ctx.computeOnClient(mc -> mc.getSingleplayerServer() == null)) {
                ctx.runOnClient(mc -> mc.disconnectWithProgressScreen());
                ctx.waitFor(mc -> mc.level == null, 600);
                ctx.waitTicks(20);
                ctx.setScreen(TitleScreen::new);
            } else {
                SimPuzzleSolveTests.teardown(ctx);
            }
        }
        if (ctx.computeOnClient(mc -> mc.level == null && !(McCompat.screen(mc) instanceof TitleScreen))) {
            ctx.setScreen(TitleScreen::new);
        }
    }

    private static Object call(String cls, String method) {
        return ModUnderTest.staticCall(R + cls, method);
    }

    private static Object call(String cls, String method, Class<?>[] types, Object... args) {
        return ModUnderTest.staticCall(R + cls, method, types, args);
    }

    private static Object field(String cls, String name) {
        try {
            return Class.forName(R + cls).getField(name).get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no field " + cls + "." + name + ": " + e, e);
        }
    }

    private static int num(Object o) {
        return ((Number) o).intValue();
    }

    private static Vec3 hostNow(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            return sp == null ? mc.player.position() : sp.position();
        });
    }

    private static boolean until(ClientGameTestContext ctx, java.util.function.Predicate<Minecraft> p, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (ctx.computeOnClient(p::test)) {
                return true;
            }
            ctx.waitTick();
        }
        return false;
    }

    private static boolean paceUntil(ClientGameTestContext ctx, java.util.function.BooleanSupplier p, int ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getAsBoolean()) {
                return true;
            }
            CoopSync.pace(ctx, 50);
        }
        return p.getAsBoolean();
    }

    private static boolean logSeen(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static void expect(List<String> f, List<String> facts, String what, Object got, Object want) {
        boolean ok = String.valueOf(want).equals(String.valueOf(got));
        facts.add(what + ": " + got + (ok ? "" : " (want " + want + ")"));
        if (!ok) {
            f.add(what + ": " + got + ", want " + want);
        }
    }

    private static String fmt(Vec3 v) {
        return v == null ? "null" : String.format(Locale.ROOT, "(%.1f, %.1f, %.1f)", v.x, v.y, v.z);
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
