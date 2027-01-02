package dev.testkit.gametest;

import com.mojang.authlib.GameProfile;
import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static dev.testkit.gametest.SimKit.inv;

/**
 * 531-538 sim-fairy-door: Wither Doors' Fairy Door (mod fairy-door, 2026-10-07). killer560: "For wither doors it should
 * also show the door between my room and Fairy on the blood rush path as a highlight till I enter Fairy", then "or till
 * anyone enters fairy". Only when named.
 *
 * <p>One generated sim F7 (3 puzzles, 4 rooms to blood: the sim always puts the Fairy on the Entrance-to-Blood path),
 * Wither Doors on with Fill Opacity 100, Filled Outline, Through Walls, Fairy Door color pure magenta. Rows:
 * <ul>
 * <li>531 premise: this test's OWN breadth-first search from the Entrance to Blood over the published layout passes
 *     the Fairy room, and the mod's {@code FairyDoor.door()} is the door that search enters Fairy through (and one of
 *     the sim's theoretical wither doors, i.e. on its Entrance-to-Blood path).</li>
 * <li>532 nothing before the layout: sampled every tick through the build, the Fairy Door never holds a door and never
 *     draws while the layout has no rooms - and it must have ticked through at least one such tick (not vacuous).</li>
 * <li>533 draws: a box at the door cell at the door block's height, and in a screenshot from inside the room before
 *     Fairy the frame differs from a Fairy-Door-off frame of the same view by hundreds of magenta pixels.</li>
 * <li>534 avoids: teleported into the room AFTER Fairy (blood side), his blood path no longer goes through Fairy, so no
 *     door; teleported back, it returns (a teleport past Fairy is not an entry).</li>
 * <li>1104 renumbered (fairydoor-1104): standing before Fairy, the live map's room groups are renumbered - his room
 *     takes the index Fairy had - as a new snapshot does on Hypixel when a room joins the map (the grouping is a HashMap
 *     walk; his 2026-11-04 logs show Fairy's index going to the Entrance's). The Fairy Door must keep its door and not
 *     clear; before the fix it took the old index for Fairy and cleared with "you entered Fairy" for the whole run.</li>
 * <li>535 teammate: a client player entity (v4 UUID, no party known - the map takes every real player as a teammate)
 *     next to him changes nothing; put inside Fairy it clears the highlight while he stays outside, and the magenta is
 *     gone from the frame.</li>
 * <li>536 door opened: with the door's anchor block made solid and then air on the server, it clears.</li>
 * <li>537 self: he flies into Fairy; it clears.</li>
 * <li>538 wither doors unchanged: wither doors made round the room after Fairy ({@code SimDoors.witherDoorsAround});
 *     the wither boxes are the same with the Fairy Door on and off, and the nearest sits at the door block's height.</li>
 * <li>678 (dungeon-b2) the map calls the Fairy door a WITHER door and the world has no coal in it - killer560's
 *     2026-10-08_15.48.34 F1, where the vanilla map draws the door into the unexplored Fairy room black while Hypixel
 *     puts nothing in the doorway. The dungeon map item's door byte for that cell is set to WITHER (the sim sends no map
 *     item), the doorway stays air: the Fairy Door must still mark it, from the grid. Coal put in the doorway (a real
 *     shut wither door): the Fairy Door steps aside and the normal wither highlight draws it, once. On legit the held-map
 *     rule draws both (Fairy color while air, wither color on coal): he stands in a room beside the door.</li>
 * </ul>
 * The Fairy Door draws in BOTH builds (docs/FEATURES.md: "Fairy Door (both builds, on by default)"): the legit jar draws
 * it through the held-map rule (MapDoors, once the empty doorway has been looked at) and the cheat jar, with Show All
 * Doors, through the FairyDoor path state. 533 and 538 therefore assert the same on both; 531 and 534-537 read the
 * path state ({@code FairyDoor.door()}), which only the cheat jar's Show All Doors fills, so on legit they assert it
 * stays empty (2026-11-03: 533/538 had asserted "nothing drawn" on legit and failed on a correct jar). Between 535, 536 and 537 the run latch is reset by setting {@code FairyDoor.generation} back, which is the
 * mod's own "new run" path. Screenshots: report screens/ and ~/killer560s-mod-logs/fairy-door-shots/.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimFairyDoorTests implements FabricClientGameTest {

    private static final String NAME = "531-sim-fairy-door";
    private static final String R_PREMISE = "531-sim-fairy-door-premise";
    private static final String R_BEFORE = "532-sim-fairy-door-none-before-layout";
    private static final String R_DRAWS = "533-sim-fairy-door-draws";
    private static final String R_AVOIDS = "534-sim-fairy-door-path-avoids";
    private static final String R_MATE = "535-sim-fairy-door-teammate-enters";
    private static final String R_OPENED = "536-sim-fairy-door-door-opened";
    private static final String R_SELF = "537-sim-fairy-door-self-enters";
    private static final String R_WITHER = "538-sim-fairy-door-wither-unchanged";
    /** dungeon-b2 (2026-10-09): the map says WITHER, the world has no coal - his 2026-10-08_15.48.34 F1 floor. */
    private static final String R_MAP_WITHER = "678-sim-fairy-door-map-wither-no-coal";
    /** fairydoor-1104: a new layout snapshot numbers the rooms afresh (killer560: "sometimes fairy door doesnt work"). */
    private static final String R_RENUMBER = "1104-sim-fairy-door-rooms-renumbered";
    private static final String LIVE_MAP = "com.killer560.hub.livemap.LiveMapFeature";
    private static final Path B2_SHOTS = dev.testkit.gametest.Machine.logs("dungeon-b2-shots");
    private static final String MAP_SCANNER = "com.killer560.hub.livemap.DungeonMapScanner";

    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_WITHER = "com.killer560.hub.roomsim.SimWitherDoors";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String FAIRY = "com.killer560.hub.witherdoors.FairyDoor";
    private static final String FEATURE = "com.killer560.hub.witherdoors.WitherDoorsFeature";
    private static final String CFG = "com.killer560.hub.witherdoors.WitherDoorsConfig";
    private static final String VARIANT = "com.killer560.hub.BuildVariant";
    private static final int MAGENTA = 0xFFFF00FF;
    private static final Path SHOTS = dev.testkit.gametest.Machine.logs("fairy-door-shots");
    private static final UUID MATE_ID = UUID.fromString("5b0a3c1e-4f2d-4a8b-9c3d-2e1f0a9b8c7d");
    private static final String MATE_NAME = "FairyMate";
    private static final int MATE_ENTITY = 931531;

    private final List<String> all = new ArrayList<>();
    private boolean cheat;
    private String jarTag = "";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        // its 1104 row is what the nightly's sim slice names
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME, R_PREMISE, R_BEFORE, R_DRAWS, R_AVOIDS, R_MATE, R_OPENED,
                R_SELF, R_WITHER, R_MAP_WITHER, R_RENUMBER)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        cheat = staticBool(VARIANT, "CHEAT_FEATURES_ENABLED");
        jarTag = (cheat ? "cheat" : "legit") + "-" + net.fabricmc.loader.api.FabricLoader.getInstance()
                .getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        println("jar: " + (cheat ? "cheat" : "legit"));
        String saved = ctx.computeOnClient(mc -> snapshotConfig());
        int gui = ctx.computeOnClient(mc -> mc.options.guiScale().get());
        try {
            body(ctx);
        } catch (Throwable t) {
            all.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                restoreConfig(saved);
                mc.options.guiScale().set(gui);
                removeMate(mc);
            });
            leave(ctx);
        }
        if (!all.isEmpty()) {
            throw new AssertionError(String.join(" | ", all));
        }
        println("PASS - every Fairy Door case passed");
    }

    // ------------------------------------------------------------------------------------------------- body

    private void body(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setFairyDoor", true);
            // No separate Through Walls toggle since 2026-10-14: Show All Doors is what draws through walls.
            ModUnderTest.set(cfg, "setShowAllDoors", true);
            ModUnderTest.set(cfg, "setCustomFillColor", false);
            ModUnderTest.set(cfg, "setFillOpacity", 100);
            ModUnderTest.set(cfg, "setFairyDoorColor", MAGENTA);
            try { ModUnderTest.set(cfg, "setRenderDistance", 256); } catch (Throwable removed) { /* slider removed */ }
            ModUnderTest.call(cfg, "setStyle", new Class<?>[]{ModUnderTest.enumValue(CFG + "$Style", "FILL").getClass()},
                    new Object[]{ModUnderTest.enumValue(CFG + "$Style", "FILLED_OUTLINE")});
            mc.options.guiScale().set(2);
        });

        // ---- 532: sampled through the build ---------------------------------------------------------------------
        Report.caseStarted(R_BEFORE);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        int noLayoutTicks = 0;
        int violations = 0;
        String firstViolation = null;
        java.util.Set<String> statuses = new java.util.LinkedHashSet<>();
        for (int i = 0; i < 24_000; i++) {
            String[] s = ctx.computeOnClient(SimFairyDoorTests::sampleBeforeLayout);
            if (s != null) {
                statuses.add(s[0]);
                boolean ticked = !s[0].equals("idle") && !s[0].equals("off");
                boolean noRooms = s[1].equals("0");
                if (ticked && noRooms) {
                    noLayoutTicks++;
                    if (!s[2].equals("-1") || !s[3].equals("0")) {
                        violations++;
                        if (firstViolation == null) {
                            firstViolation = Arrays.toString(s);
                        }
                    }
                }
            }
            long built = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimBuildQueue", "buildsFinished"));
            if (built > before) {
                break;
            }
            ctx.waitTick();
        }
        Scenario.awaitSimBuild(ctx, before);
        String beforeDetail = noLayoutTicks + " tick(s) with the Fairy Door ticking and no rooms on the layout, "
                + violations + " with a door or a box; statuses seen " + statuses;
        if (!cheat) {
            // Legit jar: the Fairy Door is cheat-only, so it must never have ticked at all.
            row(R_BEFORE, noLayoutTicks == 0 && violations == 0 && statuses.equals(java.util.Set.of("idle")),
                    "legit jar: " + beforeDetail);
        } else if (noLayoutTicks == 0) {
            row(R_BEFORE, false, "premise: the Fairy Door never ticked before the layout existed - " + beforeDetail);
        } else {
            row(R_BEFORE, violations == 0, beforeDetail + (firstViolation == null ? "" : "; first " + firstViolation));
        }

        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 2400);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(), "time set noon"));
        });

        // ---- 531: premise and the mod's choice against this test's own search ----------------------------------
        Report.caseStarted(R_PREMISE);
        Floor f = ctx.computeOnClient(SimFairyDoorTests::readFloor);
        println("floor: " + f);
        if (f.problem != null) {
            row(R_PREMISE, false, "premise: " + f.problem);
            return;
        }
        ctx.waitTicks(30);
        int modDoor = ctx.computeOnClient(mc -> fairyDoor());
        String status = ctx.computeOnClient(mc -> fairyStatus());
        boolean theoretical = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_WITHER, "isTheoretical",
                new Class<?>[]{int.class}, new Object[]{f.entryDoor}));
        if (cheat) {
            row(R_PREMISE, modDoor == f.entryDoor && theoretical, "his room " + f.startRoomName + "; test's search: "
                    + f.pathNames + ", enters Fairy through door " + f.entryDoor + " (theoretical wither door "
                    + theoretical + "); mod: door " + modDoor + ", status '" + status + "'");
        } else {
            row(R_PREMISE, modDoor == -1 && theoretical, "legit jar: test's search enters Fairy through door "
                    + f.entryDoor + " (theoretical " + theoretical + "); mod door " + modDoor + " (must be -1), status '"
                    + status + "'");
        }

        // ---- 533: the box and the pixels --------------------------------------------------------------------------
        Report.caseStarted(R_DRAWS);
        creativeFlying(ctx);
        double[] view = viewPoint(f);
        place(ctx, view, f.doorCentre);
        ctx.waitTicks(30);
        double[] box = ctx.computeOnClient(mc -> fairyBox(f));
        Path on = shot(ctx, "draws-on");
        setFairyDoor(ctx, false);
        ctx.waitTicks(15);
        double[] boxOff = ctx.computeOnClient(mc -> fairyBox(f));
        Path off = shot(ctx, "draws-off");
        setFairyDoor(ctx, true);
        ctx.waitTicks(15);
        int[] px = magenta(on, off);
        String pxText = px[0] + " magenta px changed against the Fairy-Door-off frame, centroid " + px[1] + "," + px[2]
                + " of " + px[3] + "x" + px[4];
        boolean centred = px[0] > 0 && Math.abs(px[1] - px[3] / 2) < px[3] / 3 && Math.abs(px[2] - px[4] / 2) < px[4] / 3;
        row(R_DRAWS, box != null && boxOff == null && px[0] >= 300 && centred,
                (cheat ? "" : "legit jar (map rule): ") + "box " + fmt(box) + " (door block y " + f.doorY
                        + "), with the option off " + fmt(boxOff) + "; " + pxText);

        // ---- 534: from the room after Fairy the blood path avoids it --------------------------------------------
        Report.caseStarted(R_AVOIDS);
        double[] after = roomCentre(f, f.afterRoomTile);
        place(ctx, after, null);
        ctx.waitTicks(30);
        int doorAfter = ctx.computeOnClient(mc -> fairyDoor());
        String statusAfter = ctx.computeOnClient(mc -> fairyStatus());
        double[] boxAfter = ctx.computeOnClient(mc -> fairyBox(f));
        place(ctx, view, f.doorCentre);
        ctx.waitTicks(30);
        int doorBack = ctx.computeOnClient(mc -> fairyDoor());
        if (cheat) {
            // "already at the blood door" when the room after Fairy is the one the Blood door opens from.
            boolean noFairy = statusAfter.contains("avoids") || statusAfter.contains("already at the blood door");
            row(R_AVOIDS, doorAfter == -1 && boxAfter == null && noFairy && doorBack == f.entryDoor,
                    "in " + f.afterRoomName + ": door " + doorAfter + ", status '" + statusAfter + "', box " + fmt(boxAfter)
                            + "; back before Fairy: door " + doorBack);
        } else {
            row(R_AVOIDS, doorAfter == -1 && doorBack == -1, "legit jar: doors " + doorAfter + " / " + doorBack);
        }

        // ---- 1104: the rooms are renumbered while he stands before Fairy ------------------------------------------
        Report.caseStarted(R_RENUMBER);
        int[] numbered = ctx.computeOnClient(mc -> fairyAndHisRoom(f));
        String swap = ctx.computeOnClient(mc -> swapGroups(f.beforeRoomTile, f.fairyTile));
        boolean renumberCleared = false;
        int renumberDoor = f.entryDoor;
        for (int t = 0; t < 30 && !renumberCleared && renumberDoor == f.entryDoor; t++) {
            ctx.waitTick();
            renumberCleared = ctx.computeOnClient(mc -> fairyCleared());
            renumberDoor = ctx.computeOnClient(mc -> fairyDoor());
        }
        String renumberStatus = ctx.computeOnClient(mc -> fairyStatus());
        int[] renumbered = ctx.computeOnClient(mc -> fairyAndHisRoom(f));
        ctx.computeOnClient(mc -> swapGroups(f.beforeRoomTile, f.fairyTile));
        if (renumberCleared) {
            resetRun(ctx);
        }
        ctx.waitTicks(30);
        String renumberDetail = "Fairy room " + numbered[0] + ", his " + numbered[1] + "; swap " + swap
                + "; layout after it: Fairy is room " + renumbered[0] + ", he is in room " + renumbered[1] + "; Fairy Door cleared " + renumberCleared + ", door " + renumberDoor + ", status '"
                + renumberStatus + "'";
        if (cheat) {
            // Premise: the swap reached the layout (Fairy took his room's index and he Fairy's) - else nothing was tested.
            boolean premise = swap.startsWith("swapped") && numbered[0] >= 0 && numbered[1] >= 0
                    && renumbered[0] == numbered[1] && renumbered[1] == numbered[0];
            row(R_RENUMBER, premise && !renumberCleared && renumberDoor == f.entryDoor, renumberDetail);
        } else {
            row(R_RENUMBER, renumberDoor == -1 && !renumberCleared, "legit jar: " + renumberDetail);
        }

        // ---- 535: a teammate enters Fairy -------------------------------------------------------------------------
        Report.caseStarted(R_MATE);
        List<?> party = ctx.computeOnClient(mc -> (List<?>) ModUnderTest.staticCall("com.killer560.hub.leapmenu.PartyTracker", "teammates"));
        note(R_MATE, "party tracker teammates: " + party + " (empty = every real player counts as a teammate)");
        double[] beside = new double[]{view[0], view[1] + 1, view[2]};
        ctx.runOnClient(mc -> spawnMate(mc, beside));
        ctx.waitTicks(30);
        boolean clearedByNeighbour = ctx.computeOnClient(mc -> fairyCleared());
        int doorWithNeighbour = ctx.computeOnClient(mc -> fairyDoor());
        double[] fairyMid = roomCentre(f, f.fairyTile);
        ctx.runOnClient(mc -> spawnMate(mc, fairyMid));
        boolean mateCleared = waitCleared(ctx, 100);
        String mateStatus = ctx.computeOnClient(mc -> fairyStatus());
        double[] himNow = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        double[] boxMate = ctx.computeOnClient(mc -> fairyBox(f));
        ctx.waitTicks(15);
        Path mateShot = shot(ctx, "teammate-entered");
        // Against a Fairy-Door-off frame of this same moment: an older one differed by chat lines that had faded since,
        // uncovering the Fairy room's own pink behind them (128 px on the first merged run).
        setFairyDoor(ctx, false);
        ctx.waitTicks(15);
        Path mateOff = shot(ctx, "teammate-entered-off");
        setFairyDoor(ctx, true);
        int[] pxMate = magenta(mateShot, mateOff);
        if (cheat) {
            row(R_MATE, !clearedByNeighbour && doorWithNeighbour == f.entryDoor && mateCleared
                            && mateStatus.contains(MATE_NAME) && boxMate == null && pxMate[0] < 30,
                    "mate beside him: cleared " + clearedByNeighbour + ", door " + doorWithNeighbour + "; mate in Fairy: "
                            + "status '" + mateStatus + "', box " + fmt(boxMate) + ", him at " + fmt(himNow) + " (outside), "
                            + pxMate[0] + " magenta px left");
        } else {
            row(R_MATE, boxMate == null && pxMate[0] < 30, "legit jar: box " + fmt(boxMate) + ", " + pxMate[0] + " magenta px");
        }
        ctx.runOnClient(SimFairyDoorTests::removeMate);
        // The mate must be gone from what the Fairy Door reads (LiveMapReads.teammates: entities, and since the sim run
        // starts itself at the build (mod 2026-10-25) the held dungeon map's player markers too) before 536 resets the run.
        // Right after the entity went, the map still showed him in Fairy for a moment, so 536's "new run" was cleared
        // again by "FairyMate entered Fairy" on its first tick (tkdebt-1101; a new run on Hypixel has no such leftover).
        int mateGoneAfter = -1;
        for (int t = 0; t < 200; t++) {
            boolean listed = ctx.computeOnClient(mc -> {
                for (Object m : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapReads", "teammates",
                        new Class<?>[]{Minecraft.class}, new Object[]{mc})) {
                    if (String.valueOf(ModUnderTest.call(m, "name", new Class<?>[]{}, new Object[]{})).equals(MATE_NAME)) {
                        return true;
                    }
                }
                return false;
            });
            if (!listed) {
                mateGoneAfter = t;
                break;
            }
            ctx.waitTick();
        }
        note(R_MATE, "FairyMate gone from the Fairy Door's teammates " + mateGoneAfter + " tick(s) after his entity was removed");

        // ---- 536: the door's block goes solid, then air --------------------------------------------------------
        Report.caseStarted(R_OPENED);
        resetRun(ctx);
        ctx.waitTicks(30);
        int doorReset = ctx.computeOnClient(mc -> fairyDoor());
        BlockPos anchor = f.doorBlock;
        AtomicReference<BlockState> was = new AtomicReference<>();
        server(ctx, level -> {
            was.set(level.getBlockState(anchor));
            level.setBlock(anchor, Blocks.COAL_BLOCK.defaultBlockState(), 3);
        });
        ctx.waitFor(mc -> mc.level.getBlockState(anchor).is(Blocks.COAL_BLOCK), 200);
        ctx.waitTicks(10);
        boolean clearedSolid = ctx.computeOnClient(mc -> fairyCleared());
        server(ctx, level -> level.setBlock(anchor, Blocks.AIR.defaultBlockState(), 3));
        boolean openedCleared = waitCleared(ctx, 100);
        String openedStatus = ctx.computeOnClient(mc -> fairyStatus());
        server(ctx, level -> level.setBlock(anchor, was.get(), 3));
        if (cheat) {
            row(R_OPENED, doorReset == f.entryDoor && !clearedSolid && openedCleared && openedStatus.contains("opened"),
                    "after the run reset: door " + doorReset + "; anchor " + anchor.toShortString() + " (was " + was.get()
                            + ") solid: cleared " + clearedSolid + "; air: status '" + openedStatus + "'");
        } else {
            row(R_OPENED, doorReset == -1, "legit jar: door " + doorReset);
        }

        // ---- 537: he flies into Fairy ------------------------------------------------------------------------------
        Report.caseStarted(R_SELF);
        resetRun(ctx);
        ctx.waitTicks(30);
        int doorSelf = ctx.computeOnClient(mc -> fairyDoor());
        place(ctx, fairyMid, null);
        boolean selfCleared = waitCleared(ctx, 100);
        String selfStatus = ctx.computeOnClient(mc -> fairyStatus());
        place(ctx, view, f.doorCentre);
        ctx.waitTicks(30);
        int doorStillClear = ctx.computeOnClient(mc -> fairyDoor());
        if (cheat) {
            row(R_SELF, doorSelf == f.entryDoor && selfCleared && selfStatus.contains("you entered") && doorStillClear == -1,
                    "before: door " + doorSelf + "; in Fairy: status '" + selfStatus + "'; back outside: door " + doorStillClear);
        } else {
            row(R_SELF, doorSelf == -1, "legit jar: door " + doorSelf);
        }

        // ---- 538: wither doors are unchanged -----------------------------------------------------------------------
        Report.caseStarted(R_WITHER);
        int made = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, f.afterRoomName}));
        ctx.waitTicks(10);
        resetRun(ctx);
        resetScanner(ctx);
        ctx.waitTicks(40);
        List<double[]> withFairy = ctx.computeOnClient(mc -> witherBoxes(f));
        setFairyDoor(ctx, false);
        ctx.waitTicks(15);
        List<double[]> withoutFairy = ctx.computeOnClient(mc -> witherBoxes(f));
        setFairyDoor(ctx, true);
        boolean same = describe(withFairy).equals(describe(withoutFairy));
        boolean heightOk = !withFairy.isEmpty() && Math.abs(withFairy.get(0)[1] - f.doorY) < 0.1;
        // Both builds: the wither boxes are drawn (the sim run has started by now, which 533's own box shows) and are the
        // same with the Fairy Door on and off.
        row(R_WITHER, made > 0 && same && heightOk, (cheat ? "" : "legit jar: ")
                + made + " wither door(s) made round " + f.afterRoomName
                + "; wither boxes with the Fairy Door on " + describe(withFairy) + ", off " + describe(withoutFairy)
                + " (door block y " + f.doorY + ")");

        // ---- 678: the map says wither, the doorway is air ---------------------------------------------------------
        Report.caseStarted(R_MAP_WITHER);
        BlockPos door678 = f.doorBlock;
        try {
            place(ctx, view, f.doorCentre);
            ctx.runOnClient(mc -> mapDoorWither(f.entryDoor, true));
            resetRun(ctx);
            resetScanner(ctx);
            ctx.waitTicks(40);
            int type = ctx.computeOnClient(mc -> (Integer) inv(ModUnderTest.staticCall(LAYOUT, "current"), "doorType",
                    f.entryDoor));
            boolean air = ctx.computeOnClient(mc -> mc.level.getBlockState(door678).isAir());
            int doorMap = ctx.computeOnClient(mc -> fairyDoor());
            String statusMap = ctx.computeOnClient(mc -> fairyStatus());
            double[] boxMap = ctx.computeOnClient(mc -> fairyBox(f));
            Path mapShot = shot(ctx, "map-wither-no-coal");
            try {
                Files.createDirectories(B2_SHOTS);
                Files.copy(mapShot, B2_SHOTS.resolve("678-fairy-door-map-wither-no-coal-" + jarTag + ".png"),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) {
                println("could not copy the 678 picture: " + e);
            }
            // Coal in the doorway: a real shut wither door.
            AtomicReference<BlockState> was678 = new AtomicReference<>();
            server(ctx, level -> {
                was678.set(level.getBlockState(door678));
                level.setBlock(door678, Blocks.COAL_BLOCK.defaultBlockState(), 3);
            });
            ctx.waitFor(mc -> mc.level.getBlockState(door678).is(Blocks.COAL_BLOCK), 200);
            resetRun(ctx);
            resetScanner(ctx);
            ctx.waitTicks(40);
            int doorCoal = ctx.computeOnClient(mc -> fairyDoor());
            String statusCoal = ctx.computeOnClient(mc -> fairyStatus());
            List<double[]> withersCoal = ctx.computeOnClient(mc -> allBoxesAt(f));
            server(ctx, level -> level.setBlock(door678, was678.get(), 3));
            String detail = "map door type " + type + " (2 = wither), doorway air " + air + "; Fairy Door " + doorMap
                    + ", status '" + statusMap + "', box " + fmt(boxMap) + "; with coal in the doorway: Fairy Door "
                    + doorCoal + ", status '" + statusCoal + "', boxes on that cell " + describe(withersCoal);
            if (cheat) {
                // 2026-11-01 (doc-dhud-1101): the shut Fairy door is drawn by the wither highlight in the Fairy color.
                boolean magentaBox = withersCoal.size() == 1 && withersCoal.get(0).length >= 9
                        && withersCoal.get(0)[6] > 0.95 && withersCoal.get(0)[7] < 0.05 && withersCoal.get(0)[8] > 0.95;
                row(R_MAP_WITHER, type == 2 && air && doorMap == f.entryDoor && boxMap != null && doorCoal == -1
                        && statusCoal.contains("shut wither door") && withersCoal.size() == 1 && magentaBox,
                        detail + "; the coal box in the Fairy color " + magentaBox);
            } else {
                // Map rule: the room he stands in counts as opened though this faked map opens no room.
                boolean fairyBoxDrawn = boxMap != null && boxMap[6] > 0.95 && boxMap[7] < 0.05 && boxMap[8] > 0.95;
                boolean redCoalBox = withersCoal.size() == 1 && withersCoal.get(0)[6] > 0.95
                        && withersCoal.get(0)[7] < 0.05 && withersCoal.get(0)[8] < 0.05;
                row(R_MAP_WITHER, type == 2 && air && doorMap == -1 && fairyBoxDrawn && redCoalBox, "legit jar: "
                        + detail + "; Fairy-colored box while air " + fairyBoxDrawn + ", wither box on coal " + redCoalBox);
            }
        } finally {
            ctx.runOnClient(mc -> mapDoorWither(f.entryDoor, false));
        }
    }

    /** Every drawn box on the Fairy door's cell (the wither highlight's and the Fairy Door's alike). */
    private static List<double[]> allBoxesAt(Floor f) {
        List<double[]> out = new ArrayList<>();
        for (Object o : (List<?>) ModUnderTest.staticCall(FEATURE, "cachedBoxes")) {
            double[] b = (double[]) o;
            if (Math.abs((b[0] + b[3]) / 2 - f.doorCentre[0]) < 0.6 && Math.abs((b[2] + b[5]) / 2 - f.doorCentre[2]) < 0.6) {
                out.add(b);
            }
        }
        return out;
    }

    /** {Fairy's room index, his room index} on the layout of this tick. */
    private static int[] fairyAndHisRoom(Floor f) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        return new int[]{(Integer) inv(layout, "roomOfCell", f.fairyTile), (Integer) inv(layout, "currentRoom")};
    }

    /** {@link #swapRoomGroups}, with FairyDoor's path cadence set to its longest so its cache is in use. */
    private static String swapGroups(int a, int b) {
        String r = swapRoomGroups(a, b);
        if (r.startsWith("swapped")) {
            setStaticInt(FAIRY, "ticksToPath", 10);
        }
        return r.replace("(first)", "(his room)").replace("(second)", "(Fairy)");
    }

    /** Swaps the live map's room groups holding cells {@code a} and {@code b} (indices, cell table, map version), as a
     *  fresh grouping numbers rooms differently (roomidx-1104 reuses it for every feature that keeps a room). */
    static String swapRoomGroups(int a, int b) {
        try {
            Class<?> k = Class.forName(LIVE_MAP);
            Field gf = k.getDeclaredField("groups");
            gf.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Object> groups = (List<Object>) gf.get(null);
            Field cf = k.getDeclaredField("groupOfCell");
            cf.setAccessible(true);
            int[] cell = (int[]) cf.get(null);
            int ga = cell[a];
            int gb = cell[b];
            if (ga < 0 || gb < 0 || ga == gb) {
                return "not done: groups " + ga + "/" + gb;
            }
            Object t = groups.get(ga);
            groups.set(ga, groups.get(gb));
            groups.set(gb, t);
            for (int i = 0; i < cell.length; i++) {
                cell[i] = cell[i] == ga ? gb : cell[i] == gb ? ga : cell[i];
            }
            Field vf = k.getDeclaredField("mapVersion");
            vf.setAccessible(true);
            vf.setInt(null, vf.getInt(null) + 1);
            return "swapped groups " + ga + " (first) and " + gb + " (second)";
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not renumber the room groups", e);
        }
    }

    /** The dungeon map item's reading of door cell {@code idx} as a WITHER door (on), or the scanner's reset (off). */
    private static void mapDoorWither(int idx, boolean on) {
        try {
            Class<?> k = Class.forName(MAP_SCANNER);
            if (!on) {
                java.lang.reflect.Method reset = k.getDeclaredMethod("reset");
                reset.setAccessible(true);
                reset.invoke(null);
                return;
            }
            Field kinds = k.getDeclaredField("kinds");
            kinds.setAccessible(true);
            Field kindDoor = k.getDeclaredField("KIND_DOOR");
            kindDoor.setAccessible(true);
            ((int[]) kinds.get(null))[idx] = kindDoor.getInt(null);
            Field tiles = k.getDeclaredField("doorTiles");
            tiles.setAccessible(true);
            Object[] arr = (Object[]) tiles.get(null);
            arr[idx] = ModUnderTest.enumValue("com.killer560.hub.livemap.LiveMapFeature$Tile", "DOOR_WITHER");
            Field cal = k.getDeclaredField("calibrated");
            cal.setAccessible(true);
            cal.setBoolean(null, true);
            // DungeonLayout.current() keeps its snapshot until the map reading's version moves (mod FPS pass,
            // 2026-10-16): without this bump the layout never saw the WITHER reading ("map door type 1").
            Field version = k.getDeclaredField("version");
            version.setAccessible(true);
            version.setInt(null, version.getInt(null) + 1);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not set the map's door reading", e);
        }
    }

    // ------------------------------------------------------------------------------------------------- reading

    /** {status, rooms on the layout, door, boxes drawn} - or null before there is a player. */
    private static String[] sampleBeforeLayout(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int rooms = (Integer) inv(layout, "roomCount");
        return new String[]{fairyStatus(), String.valueOf(rooms), String.valueOf(fairyDoor()),
                String.valueOf(((List<?>) ModUnderTest.staticCall(FEATURE, "cachedBoxes")).size())};
    }

    private static int fairyDoor() {
        return (Integer) ModUnderTest.staticCall(FAIRY, "door");
    }

    private static boolean fairyCleared() {
        return (Boolean) ModUnderTest.staticCall(FAIRY, "isCleared");
    }

    private static String fairyStatus() {
        return (String) ModUnderTest.staticCall(FAIRY, "status");
    }

    /** The drawn box over the Fairy door cell, or null. */
    private static double[] fairyBox(Floor f) {
        for (Object o : (List<?>) ModUnderTest.staticCall(FEATURE, "cachedBoxes")) {
            double[] b = (double[]) o;
            double cx = (b[0] + b[3]) / 2;
            double cz = (b[2] + b[5]) / 2;
            if (Math.abs(cx - f.doorCentre[0]) < 0.6 && Math.abs(cz - f.doorCentre[2]) < 0.6 && Math.abs(b[1] - f.doorY) < 0.1) {
                return b;
            }
        }
        return null;
    }

    /** Every drawn box that is not the Fairy door's. */
    private static List<double[]> witherBoxes(Floor f) {
        List<double[]> out = new ArrayList<>();
        for (Object o : (List<?>) ModUnderTest.staticCall(FEATURE, "cachedBoxes")) {
            double[] b = (double[]) o;
            double cx = (b[0] + b[3]) / 2;
            double cz = (b[2] + b[5]) / 2;
            if (!(Math.abs(cx - f.doorCentre[0]) < 0.6 && Math.abs(cz - f.doorCentre[2]) < 0.6)) {
                out.add(b);
            }
        }
        return out;
    }

    /** What the published floor is, from the layout, with this test's own search from the Entrance to Blood. */
    private static Floor readFloor(Minecraft mc) {
        Floor f = new Floor();
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int rooms = (Integer) inv(layout, "roomCount");
        int entrance = -1, blood = -1, fairy = -1;
        for (int r = 0; r < rooms; r++) {
            String type = type(layout, r);
            String name = (String) inv(layout, "name", r);
            if ("ENTRANCE".equals(type) || "Entrance".equalsIgnoreCase(name)) entrance = r;
            if ("BLOOD".equals(type) || "Blood".equalsIgnoreCase(name)) blood = r;
            if ("FAIRY".equals(type) || "Fairy".equalsIgnoreCase(name)) fairy = r;
        }
        int start = (Integer) inv(layout, "currentRoom");
        f.startRoomName = start >= 0 ? (String) inv(layout, "name", start) : "none";
        if (entrance < 0 || blood < 0 || fairy < 0) {
            f.problem = "entrance " + entrance + ", blood " + blood + ", fairy " + fairy + " among " + rooms + " rooms";
            return f;
        }
        // Breadth-first over rooms: neighbors through a door cell between two room tiles.
        int[] prevRoom = new int[rooms];
        int[] prevDoor = new int[rooms];
        Arrays.fill(prevRoom, -2);
        prevRoom[entrance] = -1;
        ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(entrance));
        int[][] dirs = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
        while (!queue.isEmpty()) {
            int room = queue.poll();
            for (int tile : (int[]) inv(layout, "tiles", room)) {
                int x = tile % 11, z = tile / 11;
                for (int[] d : dirs) {
                    int nx = x + 2 * d[0], nz = z + 2 * d[1];
                    if (nx < 0 || nx > 10 || nz < 0 || nz > 10) continue;
                    int door = (z + d[1]) * 11 + (x + d[0]);
                    int next = (Integer) inv(layout, "roomOfCell", nz * 11 + nx);
                    if (!(Boolean) inv(layout, "isDoor", door) || next < 0 || next == room || prevRoom[next] != -2) continue;
                    prevRoom[next] = room;
                    prevDoor[next] = door;
                    queue.add(next);
                }
            }
        }
        if (prevRoom[blood] == -2) {
            f.problem = "blood not reachable from the entrance";
            return f;
        }
        List<Integer> path = new ArrayList<>();
        for (int r = blood; r != -1; r = prevRoom[r]) {
            path.add(0, r);
        }
        StringBuilder names = new StringBuilder();
        for (int r : path) {
            names.append(names.length() == 0 ? "" : " > ").append((String) inv(layout, "name", r));
        }
        f.pathNames = names.toString();
        int at = path.indexOf(fairy);
        if (at <= 0 || at >= path.size() - 1) {
            f.problem = "the Entrance-to-Blood search does not pass the Fairy: " + f.pathNames;
            return f;
        }
        f.entryDoor = prevDoor[fairy];
        f.beforeRoomTile = ((int[]) inv(layout, "tiles", path.get(at - 1)))[0];
        f.fairyTile = ((int[]) inv(layout, "tiles", fairy))[0];
        int afterRoom = path.get(at + 1);
        f.afterRoomName = (String) inv(layout, "name", afterRoom);
        f.afterRoomTile = ((int[]) inv(layout, "tiles", afterRoom))[0];
        BlockPos db = (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class},
                new Object[]{f.entryDoor});
        f.doorY = db.getY();
        f.doorBlock = db;
        f.doorCentre = new double[]{db.getX() + 0.5, db.getY(), db.getZ() + 0.5};
        // The neighbor tile of the door on the "before" side: the door cell minus the step into Fairy.
        int dx = (f.fairyTile % 11) - (f.entryDoor % 11);
        int dz = (f.fairyTile / 11) - (f.entryDoor / 11);
        f.towardFairy = new int[]{dx, dz};
        return f;
    }

    private static String type(Object layout, int room) {
        Object entry = inv(layout, "entry", room);
        if (entry == null) return "";
        try {
            Object t = entry.getClass().getField("type").get(entry);
            return t == null ? "" : t.toString().toUpperCase(Locale.ROOT);
        } catch (ReflectiveOperationException e) {
            return "";
        }
    }

    /** Seven blocks from the door on the side away from Fairy, a block over the door's floor. */
    private static double[] viewPoint(Floor f) {
        return new double[]{f.doorCentre[0] - f.towardFairy[0] * 7, f.doorY + 0.5, f.doorCentre[2] - f.towardFairy[1] * 7};
    }

    private static double[] roomCentre(Floor f, int tile) {
        BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tile});
        return new double[]{c.getX() + 0.5, f.doorY + 0.5, c.getZ() + 0.5};
    }

    // ------------------------------------------------------------------------------------------------- acting

    private static void creativeFlying(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    // Creative: the view point can be inside a room's furniture, and survival would suffocate there.
                    sp.setGameMode(GameType.CREATIVE);
                    sp.getAbilities().mayfly = true;
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                }
            });
        });
        ctx.waitFor(mc -> mc.player.getAbilities().flying, 200);
    }

    /** Server teleport to {@code at}; with {@code look} set, he faces it (client rotation, as 143 does). */
    private static void place(ClientGameTestContext ctx, double[] at, double[] look) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    sp.teleportTo(at[0], at[1], at[2]);
                }
            });
        });
        ctx.waitFor(mc -> mc.player.position().distanceToSqr(at[0], at[1], at[2]) < 0.01, 200);
        ctx.runOnClient(mc -> {
            mc.player.getAbilities().flying = true;
            mc.player.onUpdateAbilities();
            if (look != null) {
                double dx = look[0] - mc.player.getX();
                double dy = look[1] + 2.0 - mc.player.getEyeY();
                double dz = look[2] - mc.player.getZ();
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
            }
        });
    }

    private static void setFairyDoor(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CFG), "setFairyDoor", on);
            ModUnderTest.staticCall(FEATURE, "invalidateCache");
        });
    }

    /** The mod's own new-run path: FairyDoor sees a generation it has not seen. */
    private static void resetRun(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> setStaticInt(FAIRY, "generation", Integer.MIN_VALUE));
    }

    /** Wither Doors' own new-floor path: rescan every door cell (a door made wither after it was scanned). */
    private static void resetScanner(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> setStaticInt(FEATURE, "lastGeneration", Integer.MIN_VALUE));
    }

    private static boolean waitCleared(ClientGameTestContext ctx, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (ctx.computeOnClient(mc -> fairyCleared())) {
                return true;
            }
            ctx.waitTick();
        }
        return false;
    }

    private static void spawnMate(Minecraft mc, double[] at) {
        Entity existing = mc.level.getEntity(MATE_ENTITY);
        if (existing != null) {
            existing.setPos(at[0], at[1], at[2]);
            return;
        }
        RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(MATE_ID, MATE_NAME));
        p.setId(MATE_ENTITY);
        p.setPos(at[0], at[1], at[2]);
        mc.level.addEntity(p);
    }

    private static void removeMate(Minecraft mc) {
        if (mc.level != null && mc.level.getEntity(MATE_ENTITY) != null) {
            mc.level.removeEntity(MATE_ENTITY, Entity.RemovalReason.DISCARDED);
        }
    }

    private interface LevelJob {
        void run(net.minecraft.server.level.ServerLevel level);
    }

    private static void server(ClientGameTestContext ctx, LevelJob job) {
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                job.run(server.overworld());
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
    }

    private Path shot(ClientGameTestContext ctx, String what) {
        String name = NAME + "-" + jarTag + "-" + what;
        Path taken = ctx.takeScreenshot(Report.fileName(name));
        Report.screenshot(NAME, taken);
        try {
            Files.createDirectories(SHOTS);
            Path copy = SHOTS.resolve(Report.fileName(name) + ".png");
            Files.copy(taken, copy, StandardCopyOption.REPLACE_EXISTING);
            println("screenshot " + copy);
        } catch (Exception e) {
            println("could not copy screenshot " + taken + ": " + e);
        }
        return taken;
    }

    /** {count, centroid x, centroid y, width, height}: pixels that changed from {@code base} toward magenta. */
    private static int[] magenta(Path shot, Path base) {
        try {
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(shot.toFile());
            java.awt.image.BufferedImage was = javax.imageio.ImageIO.read(base.toFile());
            int n = 0;
            long sx = 0, sy = 0;
            int w = Math.min(img.getWidth(), was.getWidth());
            int h = Math.min(img.getHeight(), was.getHeight());
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int a = img.getRGB(x, y), b = was.getRGB(x, y);
                    int r = (a >> 16) & 0xFF, g = (a >> 8) & 0xFF, bl = a & 0xFF;
                    int delta = Math.abs(r - ((b >> 16) & 0xFF)) + Math.abs(g - ((b >> 8) & 0xFF)) + Math.abs(bl - (b & 0xFF));
                    if (delta > 60 && r > 140 && bl > 140 && g + 60 < Math.min(r, bl)) {
                        n++;
                        sx += x;
                        sy += y;
                    }
                }
            }
            return new int[]{n, n == 0 ? -1 : (int) (sx / n), n == 0 ? -1 : (int) (sy / n), w, h};
        } catch (Exception e) {
            return new int[]{-1, -1, -1, 0, 0};
        }
    }

    // ------------------------------------------------------------------------------------------------- plumbing

    private void row(String name, boolean pass, String detail) {
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }

    private static void note(String name, String text) {
        Report.note(name, text);
    }

    private static String describe(List<double[]> boxes) {
        StringBuilder sb = new StringBuilder("[");
        for (double[] b : boxes) {
            sb.append(sb.length() == 1 ? "" : ", ").append(fmt(b));
        }
        return sb.append("]").toString();
    }

    private static String fmt(double[] b) {
        if (b == null) return "none";
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < b.length; i++) {
            sb.append(i == 0 ? "" : ",").append(String.format(Locale.US, "%.1f", b[i]));
        }
        return sb.append(")").toString();
    }

    private static boolean staticBool(String cls, String field) {
        try {
            return Class.forName(cls).getField(field).getBoolean(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no " + cls + "." + field, e);
        }
    }

    private static void setStaticInt(String cls, String field, int value) {
        try {
            Field f = Class.forName(cls).getDeclaredField(field);
            f.setAccessible(true);
            f.setInt(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not set " + cls + "." + field, e);
        }
    }

    /** The Wither Doors settings this scenario touches, as one string, so the finally block puts them back. */
    private static String snapshotConfig() {
        Object c = ModUnderTest.config(CFG);
        return ModUnderTest.getBoolean(c, "isEnabled") + ";" + inv(c, "isFairyDoorRaw") + ";" + "-"
                + ";" + inv(c, "isShowAllDoorsRaw") + ";" + inv(c, "isCustomFillColor") + ";" + inv(c, "getFillOpacity")
                + ";" + inv(c, "getFairyDoorColor") + ";" + "-" + ";" + inv(c, "getStyle");
    }

    private static void restoreConfig(String saved) {
        try {
            String[] p = saved.split(";");
            Object c = ModUnderTest.config(CFG);
            ModUnderTest.set(c, "setEnabled", Boolean.parseBoolean(p[0]));
            ModUnderTest.set(c, "setFairyDoor", Boolean.parseBoolean(p[1]));
            ModUnderTest.set(c, "setShowAllDoors", Boolean.parseBoolean(p[3]));
            ModUnderTest.set(c, "setCustomFillColor", Boolean.parseBoolean(p[4]));
            ModUnderTest.set(c, "setFillOpacity", Integer.parseInt(p[5]));
            ModUnderTest.set(c, "setFairyDoorColor", Integer.parseInt(p[6]));
            try { ModUnderTest.set(c, "setRenderDistance", Integer.parseInt(p[7])); } catch (Throwable removed) { /* slider removed */ }
            Object style = ModUnderTest.enumValue(CFG + "$Style", p[8]);
            ModUnderTest.call(c, "setStyle", new Class<?>[]{style.getClass()}, new Object[]{style});
            inv(c, "save");
        } catch (Throwable t) {
            println("could not restore the Wither Doors settings: " + t);
        }
    }

    private static void leave(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(SIM_STATE, "leave", new Class<?>[]{}, new Object[]{});
            } catch (Throwable ignored) {
                // cleanup never replaces a verdict
            }
        });
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 400);
    }

    private static void println(String line) {
        System.out.println("[" + NAME + "] " + line);
    }

    /** The published floor as this test reads it. */
    private static final class Floor {
        String problem;
        String startRoomName;
        String pathNames;
        String afterRoomName;
        int entryDoor = -1;
        int beforeRoomTile = -1;
        int fairyTile = -1;
        int afterRoomTile = -1;
        int doorY;
        BlockPos doorBlock;
        double[] doorCentre;
        int[] towardFairy;

        @Override
        public String toString() {
            return problem != null ? "PROBLEM " + problem : "path " + pathNames + ", fairy entered through door " + entryDoor
                    + " at " + Arrays.toString(doorCentre) + ", after Fairy: " + afterRoomName + ", started in " + startRoomName;
        }
    }
}
