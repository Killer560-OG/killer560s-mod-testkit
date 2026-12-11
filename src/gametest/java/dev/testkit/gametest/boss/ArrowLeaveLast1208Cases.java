package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Leave Last Arrow with frames that need several clicks (arrowalign-leave-last-failed, killer560 2026-12-08: the last
 * arrow was not left one click off). Layout 7, the held frame (grid 15) three clicks from solved and others two to five;
 * before P3 the held frame must end exactly one click from solved, hit by nothing else, whatever the Aura settings.
 */
final class ArrowLeaveLast1208Cases {
    private static final String AA = "arrowalign.ArrowAlignConfig";
    private static final String TRACKER = "fastleap.Floor7Tracker";
    /** A layout: solved rotation per grid index (-1 no frame), clicks each frame needs, the frame that must be left. */
    private record Layout(int[] sol, int[] need, int held) {
        int[] cells() {
            return java.util.stream.IntStream.range(0, 25).filter(i -> sol[i] >= 0).toArray();
        }

        int total() {
            return java.util.Arrays.stream(need).sum();
        }
    }

    private static Layout uniform(int[] sol, int need, int held) {
        int[] n = new int[25];
        for (int i = 0; i < 25; i++) {
            n[i] = sol[i] < 0 ? 0 : need;
        }
        return new Layout(sol, n, held);
    }

    private static final Layout MULTI = new Layout(
            new int[]{-1, -1, -1, -1, -1, 1, -1, 1, -1, 1, 1, -1, 1, -1, 1, 1, -1, 1, -1, 1, -1, -1, -1, -1, -1},
            new int[]{0, 0, 0, 0, 0, 4, 0, 1, 0, 2, 6, 0, 1, 0, 3, 3, 0, 7, 0, 5, 0, 0, 0, 0, 0}, 15);
    /** Owner's first screenshot (12-09): left column rows 1-4 filled, bottom row 2 and 3 too; the red-circled frame (left column, second from the bottom) is left. */
    private static final Layout PICK_LEFT_COLUMN = uniform(new int[]{5, 3, 3, 3, 3, 5, -1, -1, -1, 1, 7, 7, -1, -1, 1,
            -1, -1, -1, -1, 1, -1, 7, 7, 7, 1}, 2, 21);
    /** Owner's second screenshot: the leftmost frame of the bottom row is left. */
    private static final Layout PICK_BOTTOM_ROW = uniform(new int[]{7, 7, -1, -1, -1, 1, -1, -1, -1, -1, 1, 3, -1, 7, 5,
            -1, -1, -1, -1, 5, -1, -1, -1, 3, 3}, 2, 10);
    /** Owner's 12-10 screenshot: the bottom left frame (grid 15) is already solved on arrival and must still be the one left. */
    private static final Layout SOLVED_PICK = with(MULTI, java.util.Map.of(15, 0));
    /** The pick solved and only one other frame short: that one must not finish the device before the pick is turned. */
    private static final Layout SOLVED_LAST_OTHER = new Layout(MULTI.sol(), only(10, 1), 15);
    /** Every frame solved: the device is done, nothing may be clicked. */
    private static final Layout COMPLETE = new Layout(MULTI.sol(), new int[25], 15);
    private static final AABB WALL = new AABB(-4, 118, 73, 0, 126, 81);

    private static Layout with(Layout base, java.util.Map<Integer, Integer> change) {
        int[] n = base.need().clone();
        change.forEach((i, v) -> n[i] = v);
        return new Layout(base.sol(), n, base.held());
    }

    private static int[] only(int index, int need) {
        int[] n = new int[25];
        n[index] = need;
        return n;
    }
    
    private ArrowLeaveLast1208Cases() {
    }

    static void register(Session s) {
        ArrowTrigger1210Cases.register(s);
        if (!Mod.isCheat()) {
            for (String n : new String[] {"1209-boss-arrowalign-leave-leftcolumn", "1209-boss-arrowalign-leave-bottomrow",
                    "1210-boss-arrowalign-solvedpick", "1210-boss-arrowalign-solvedpick-trigger",
                    "1210-boss-arrowalign-solvedpick-lastother", "1210-boss-arrowalign-solvedpick-complete",
                    "1210-boss-arrowalign-solvedpick-crouch", "1210-boss-arrowalign-nocrouchswitch"}) {
                s.test(n, c -> dev.testkit.gametest.Scenario.skipped(n, "legit jar (the Aura is cheat-only)"));
            }
            return;
        }
        s.test("1208-boss-arrowalign-leavelast-multi-fast", c -> run(c, 7, true, 50, false, MULTI));
        s.test("1208-boss-arrowalign-leavelast-multi-slow", c -> run(c, 1, false, 62, false, MULTI));
        s.test("1208-boss-arrowalign-leavelast-multi-trigger", c -> run(c, 7, true, 50, true, MULTI));
        s.test("1209-boss-arrowalign-leave-leftcolumn", c -> run(c, 7, true, 50, false, PICK_LEFT_COLUMN));
        s.test("1209-boss-arrowalign-leave-bottomrow", c -> run(c, 7, true, 50, false, PICK_BOTTOM_ROW));
        s.test("1210-boss-arrowalign-solvedpick", c -> run(c, 7, true, 50, false, SOLVED_PICK));
        s.test("1210-boss-arrowalign-solvedpick-trigger", c -> run(c, 1, false, 62, true, SOLVED_PICK));
        s.test("1210-boss-arrowalign-solvedpick-lastother", c -> run(c, 1, false, 62, false, SOLVED_LAST_OTHER));
        s.test("1210-boss-arrowalign-solvedpick-complete", c -> run(c, 7, true, 50, false, COMPLETE));
        s.test("1210-boss-arrowalign-solvedpick-crouch", c -> run(c, 7, true, 50, false, SOLVED_PICK, true));
        s.test("1210-boss-arrowalign-nocrouchswitch", ArrowLeaveLast1208Cases::noCrouchSwitch);
    }

    /** The removed "Disable Leave Last Arrow While Crouching" row draws nowhere, and a file still holding its key loads. */
    private static void noCrouchSwitch(Session c) throws Exception {
        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.field(Mod.ROOT + AA, "CONFIG_PATH"));
        try (HxKit.Settings on = new HxKit.Settings(c).with(AA, "AuraEnabled", true).with(AA, "AuraLeaveLastArrow", false)) {
            List<String> labels = c.onClient(mc -> {
                try {
                    Object tab = Mod.cls("gui.tab.AutoArrowAlignTab").getDeclaredConstructor().newInstance();
                    return ((List<?>) Mod.call(tab, "searchScanWidgets")).stream()
                            .map(w -> ((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).toList();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(labels.stream().anyMatch(l -> l.startsWith("Leave Last Arrow")), "no Leave Last Arrow row: " + labels);
            c.check(labels.stream().noneMatch(l -> l.contains("Arrow While Crouching")), "the removed row is drawn: " + labels);
            c.onClient(mc -> {
                try {
                    Mod.call(Mod.staticCall(AA, "getInstance"), "save");
                    String json = java.nio.file.Files.readString(file).trim();
                    java.nio.file.Files.writeString(file, "{\"leaveLastArrowDisableWhileCrouching\": true," + json.substring(1));
                    Mod.staticCall(AA, "load");
                    return null;
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(Boolean.TRUE.equals(c.<Object>onClient(mc -> Mod.call(Mod.staticCall(AA, "getInstance"), "getAuraRaw")))
                    && Boolean.FALSE.equals(c.<Object>onClient(mc -> Mod.call(Mod.staticCall(AA, "getInstance"),
                    "isAuraLeaveLastArrow"))), "a file with the old key did not load its settings");
        }
    }

    private static List<JsonObject> onFrame(Session c, long since, int id) {
        return c.hx().events(since, "use_entity").stream().filter(e -> e.get("entityId").getAsInt() == id).toList();
    }

    private static int rotationOf(Session c, int id) {
        return c.onClient(mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).stream()
                .filter(f -> f.getId() == id).mapToInt(ItemFrame::getRotation).findFirst().orElse(-1));
    }

    private static void run(Session c, int perTick, boolean sameTick, int cooldown, boolean trigger,
                            Layout lay) throws Exception {
        run(c, perTick, sameTick, cooldown, trigger, lay, false);
    }

    private static void run(Session c, int perTick, boolean sameTick, int cooldown, boolean trigger,
                            Layout lay, boolean crouch) throws Exception {
        Object stageWas = c.onClient(mc -> Mod.field(TRACKER, "stage"));
        Object phaseWas = c.onClient(mc -> Mod.field(TRACKER, "phase"));
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AA, "SolverEnabled", true)
                     .with(AA, "PreventMisclicksEnabled", false).with(AA, "TriggerBotEnabled", trigger)
                     .with(AA, "AuraEnabled", false).with(AA, "AuraRange", 3.0).with(AA, "AuraCooldownMs", cooldown)
                     .with(AA, "AuraClicksPerTick", perTick).with(AA, "AuraSameTickTurn", sameTick)
                     .with(AA, "AuraLeaveLastArrow", true).with(AA, "AuraDisableWhileCrouching", false)) {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.server().command("forceload add -3 72 3 82");
            c.server().sync(20);
            c.server().command("fill -1 119 72 3 119 82 stone");
            // The owner's layouts fill the top row: stand one block up so every frame is inside the 3 block reach.
            boolean low = lay.sol() == MULTI.sol() && !crouch;
            double standY = low ? 120.0 : 121.0;
            c.server().command("fill -1 120 72 3 120 82 " + (low ? "air" : "stone"));
            c.server().command("fill -3 119 74 -3 125 80 stone");
            c.hx().call("dungeon.tp", "x", -0.7, "y", standY, "z", 77.5, "yaw", 90f, "pitch", 0f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - standY) < 0.01
                    && mc.level.getBlockState(new BlockPos(-3, 122, 77)).is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("P3 S1 in the F7 boss", mc -> "P3".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase")))
                    && "S1".equals(String.valueOf(Mod.staticCall(TRACKER, "getStage"))), 100);
            c.onClient(mc -> {
                Mod.setField(TRACKER, "phase", Mod.enumValue(TRACKER + "$Phase", "P2"));
                return null;
            });
            c.hx().removeStands();
            c.waitUntil("the old frames gone", mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).isEmpty(), 100);
            int heldId = -1;
            int[] cells = lay.cells();
            int heldNeed = lay.need()[lay.held()];
            int solHeld = lay.sol()[lay.held()];
            for (int idx : cells) {
                JsonObject f = c.hx().call("frame", "x", -2, "y", 120 + idx % 5, "z", 75 + idx / 5, "facing", "east",
                        "item", "arrow", "rotation", (lay.sol()[idx] - lay.need()[idx]) & 7).getAsJsonObject();
                if (idx == lay.held()) {
                    heldId = f.get("id").getAsInt();
                }
            }
            final int held = heldId;
            c.check(held >= 0, "no frame at grid index " + lay.held());
            c.waitUntil("the client to have the frames", mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).size()
                    == cells.length, 200);
            c.waitUntil("Arrow Align to read a solution", mc -> Mod.field(Mod.ROOT + "arrowalign.ArrowAlignFeature",
                    "solution") != null, 100);
            c.ctx().waitTicks(3);
            int startRot = rotationOf(c, held);
            int wantStart = (solHeld - heldNeed) & 7;
            c.check(startRot == wantStart, "held frame starts at rotation " + startRot + ", want " + wantStart);
            if (trigger) {
                // Crosshair on the held frame: nothing but the Aura's rules may click it before P3.
                c.hx().call("dungeon.tp", "x", -0.7, "y", standY, "z", 77.5, "yaw", 52f, "pitch", 41f);
                c.ctx().waitTicks(5);
            }
            if (crouch) {
                c.onClient(mc -> {
                    mc.options.keyShift.setDown(true);
                    return null;
                });
                c.waitUntil("sneaking", mc -> mc.player.isShiftKeyDown(), 40);
            }
            boolean complete = lay.total() == 0;
            int heldClicks = complete ? 0 : (heldNeed - 1) & 7;
            int wantClicks = complete ? 0 : lay.total() - heldNeed + heldClicks;
            int wantRot = complete ? solHeld : (solHeld - 1) & 7;
            long since = c.hx().head();
            c.onClient(mc -> {
                Mod.set(AA, "setAuraEnabled", true);
                return null;
            });
            c.ctx().waitTicks(80);
            int total = c.hx().events(since, "use_entity").size();
            int onHeld = onFrame(c, since, held).size();
            int rot = rotationOf(c, held);
            c.note("before P3: " + total + " clicks, held " + onHeld + ", held rotation " + rot);
            c.check(Boolean.TRUE.equals(c.<Object>onClient(mc -> Mod.staticCall(Mod.ROOT + "arrowalign.ArrowAlignFeature",
                    "beforeP3"))), "not before P3");
            c.check(rot == wantRot, "held frame at rotation " + rot + ", want " + wantRot + (complete ? " (left solved)" : " (one click from solved)"));
            c.check(trigger || total == wantClicks, "before P3 the Aura sent " + total + " clicks, want " + wantClicks);
            c.check(trigger || onHeld == heldClicks, "held frame got " + onHeld + " clicks before P3, want " + heldClicks);
            if (lay == SOLVED_LAST_OTHER) {
                c.check(c.hx().events(since, "use_entity").get(0).get("entityId").getAsInt() == held,
                        "the other frame was finished before the solved pick was turned off its answer");
            }
            c.onClient(mc -> {
                Mod.setField(TRACKER, "phase", Mod.enumValue(TRACKER + "$Phase", "P3"));
                return null;
            });
            c.waitUntil("the held frame solved once P3 started", mc -> rotationOf(c, held) == solHeld, 100);
            c.ctx().waitTicks(20);
            int inAll = complete ? 0 : heldClicks + 1;
            c.check(trigger || onFrame(c, since, held).size() == inAll, "after P3 the held frame got " + onFrame(c, since, held).size()
                    + " clicks in all, want " + inAll);
            c.check(c.scenario().flags().isEmpty(), "anticheat flags: " + c.scenario().flags());
        } finally {
            c.onClient(mc -> {
                mc.options.keyShift.setDown(false);
                Mod.set(AA, "setAuraEnabled", false);
                Mod.setField(TRACKER, "stage", stageWas);
                Mod.setField(TRACKER, "phase", phaseWas);
                return null;
            });
            c.hx().removeStands();
            c.server().command("kill @e[type=item_frame,x=-2,y=122,z=77,distance=..6]");
            c.server().command("fill -3 119 72 3 125 82 air");
            c.server().command("forceload remove -3 72 3 82");
            GrimTickCases.home(c);
        }
    }
}
