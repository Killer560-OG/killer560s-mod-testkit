package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-ac-deepmob</b> (mod longhall-retry-1231): a room's last starred mob in the dry cellar under Long Hall, reached
 * down a ladder hole. Auto Clear must get to it and kill it, and not ask the same refused trip again and again.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcDeepMob1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-ac-deepmob";
    private static final String ROOM = "Long Hall";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        List<String> failures = new ArrayList<>();
        String did = "";
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"}));
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, false);
            did = run(ctx, failures);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, true);
            SimMobFloorTests.leave(ctx);
        }
        String detail = (failures.isEmpty() ? "" : String.join("; ", failures) + " | ") + did;
        System.out.println("[" + NAME + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + detail);
        }
    }

    private static String run(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{ROOM}));
        loadout(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "DUNGEONBREAKER");
        BlockPos start = ctx.computeOnClient(mc -> mc.player.blockPosition());
        // The cellar is the open space around the chest far under the floor he starts on.
        BlockPos spot = ctx.computeOnClient(mc -> cellarSpot(mc, start));
        if (spot == null) {
            failures.add("premise: no open cellar by a placed chest under " + start.toShortString() + " in " + ROOM);
            return "";
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, spot, k});
            Object cfg = ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig");
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        ctx.waitTicks(10);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        if (SimKit.starred(ctx) != 1) {
            failures.add("premise: " + SimKit.starred(ctx) + " starred mob(s), want 1");
            return "";
        }
        long mark = LogTap.mark();
        List<String> gave = new ArrayList<>();
        List<String> log = SimAutoClearTomb1223Tests.clear(ctx, ROOM, gave);
        double endY = ctx.computeOnClient(mc -> mc.player.getY());
        int left = SimKit.starred(ctx);
        if (LogTap.since(mark).stream().noneMatch(l -> l.contains("[Path] digging "))) {
            failures.add("nothing was dug: no line was opened into the sealed cellar");
        }
        if (endY > start.getY() - 5) {
            failures.add("never got down into the cellar, stood at y " + endY);
        }
        for (String l : LogTap.since(mark)) {
            if ((l.contains("[AutoClear]") || l.contains("[Walk]") || l.contains("[Path]")) && !l.contains("reposition plan")) {
                System.out.println("[" + NAME + "]   " + l);
            }
        }
        // Out again the way the map's click takes him: a cellar he cannot leave would be worse than the room given up.
        mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "etherPath",
                new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{start.below(), (Runnable) () -> { }}));
        int out = -1;
        for (int t = 1; t <= 300 && out < 0; t++) {
            ctx.waitTick();
            if (ctx.computeOnClient(mc -> mc.player.blockPosition().distManhattan(start) <= 2)) {
                out = t;
            }
        }
        if (out < 0) {
            for (String l : LogTap.since(mark)) {
                System.out.println("[" + NAME + "]   out: " + l);
            }
            failures.add("not back at " + start.toShortString() + " 300 ticks after asking, at " + ctx.computeOnClient(mc ->
                    mc.player.blockPosition()).toShortString());
        }
        failures.addAll(gave);
        if (left != 0) {
            failures.add("the cellar mob at " + spot.toShortString() + " is still alive");
        }
        return "cellar mob at " + spot.toShortString() + ", from " + start.toShortString() + ", cleared at y " + endY + ", back out in " + out + " tick(s)";
    }

    /** Beside the deepest secret chest the sim placed (it may not be in the world until he is near), in the same open space. */
    private static BlockPos cellarSpot(Minecraft mc, BlockPos start) {
        BlockPos chest = null;
        try {
            var f = Class.forName("com.killer560.hub.roomsim.SimSecrets").getDeclaredField("PLACED_CHESTS");
            f.setAccessible(true);
            for (Object o : (Iterable<?>) f.get(null)) {
                BlockPos c = (BlockPos) o;
                if (c.getY() <= start.getY() - 5 && (chest == null || c.getY() < chest.getY())) {
                    chest = c;
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        if (chest == null) {
            return null;
        }
        BlockPos found = chest;
        List<BlockPos> open = new ArrayList<>(List.of(found.above()));
        for (int i = 0; i < open.size(); i++) {
            for (Direction d : Direction.values()) {
                BlockPos q = open.get(i).relative(d);
                if (!open.contains(q) && !q.equals(found) && Math.abs(q.getX() - found.getX()) <= 3
                        && Math.abs(q.getZ() - found.getZ()) <= 3 && Math.abs(q.getY() - found.getY()) <= 2
                        && mc.level.getBlockState(q).isAir()) {
                    open.add(q);
                }
            }
        }
        return open.stream().filter(q -> mc.level.getBlockState(q.above()).isAir() && !mc.level.getBlockState(q.below()).isAir()
                && !q.below().equals(found)).findFirst().orElse(null);
    }

    private static void loadout(ClientGameTestContext ctx, String... ids) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(me).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, i >= ids.length ? ItemStack.EMPTY : (ItemStack) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
    }
}
