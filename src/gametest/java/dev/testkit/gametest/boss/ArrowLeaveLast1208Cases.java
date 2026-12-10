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
 * before S3 the held frame must end exactly one click from solved, hit by nothing else, whatever the Aura settings.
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
    private static final AABB WALL = new AABB(-4, 118, 73, 0, 126, 81);
    
    private ArrowLeaveLast1208Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            for (String n : new String[] {"1209-boss-arrowalign-leave-leftcolumn", "1209-boss-arrowalign-leave-bottomrow"}) {
                s.test(n, c -> dev.testkit.gametest.Scenario.skipped(n, "legit jar (the Aura is cheat-only)"));
            }
            return;
        }
        s.test("1208-boss-arrowalign-leavelast-multi-fast", c -> run(c, 7, true, 50, false, MULTI));
        s.test("1208-boss-arrowalign-leavelast-multi-slow", c -> run(c, 1, false, 62, false, MULTI));
        s.test("1208-boss-arrowalign-leavelast-multi-trigger", c -> run(c, 7, true, 50, true, MULTI));
        s.test("1209-boss-arrowalign-leave-leftcolumn", c -> run(c, 7, true, 50, false, PICK_LEFT_COLUMN));
        s.test("1209-boss-arrowalign-leave-bottomrow", c -> run(c, 7, true, 50, false, PICK_BOTTOM_ROW));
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
        Object stageWas = c.onClient(mc -> Mod.field(TRACKER, "stage"));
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
            double standY = lay == MULTI ? 120.0 : 121.0;
            c.server().command("fill -1 120 72 3 120 82 " + (lay == MULTI ? "air" : "stone"));
            c.server().command("fill -3 119 74 -3 125 80 stone");
            c.hx().call("dungeon.tp", "x", -0.7, "y", standY, "z", 77.5, "yaw", 90f, "pitch", 0f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - standY) < 0.01
                    && mc.level.getBlockState(new BlockPos(-3, 122, 77)).is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("P3 S1 in the F7 boss", mc -> "P3".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase")))
                    && "S1".equals(String.valueOf(Mod.staticCall(TRACKER, "getStage"))), 100);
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
                // Crosshair on the held frame: nothing but the Aura's rules may click it before S3.
                c.hx().call("dungeon.tp", "x", -0.7, "y", standY, "z", 77.5, "yaw", 52f, "pitch", 41f);
                c.ctx().waitTicks(5);
            }
            long since = c.hx().head();
            c.onClient(mc -> {
                Mod.set(AA, "setAuraEnabled", true);
                return null;
            });
            c.ctx().waitTicks(80);
            int total = c.hx().events(since, "use_entity").size();
            int onHeld = onFrame(c, since, held).size();
            int rot = rotationOf(c, held);
            c.note("before S3: " + total + " clicks, held " + onHeld + ", held rotation " + rot);
            c.check(Boolean.TRUE.equals(c.<Object>onClient(mc -> Mod.staticCall(Mod.ROOT + "arrowalign.ArrowAlignFeature",
                    "beforeS3"))), "not before S3");
            c.check(trigger || total == lay.total() - 1, "before S3 the Aura sent " + total + " clicks, want " + (lay.total() - 1) + " (one left)");
            c.check(trigger || onHeld == heldNeed - 1, "held frame got " + onHeld + " clicks before S3, want " + (heldNeed - 1));
            c.check(rot == ((solHeld - 1) & 7), "held frame at rotation " + rot + ", want " + ((solHeld - 1) & 7) + " (one click from solved)");
            c.onClient(mc -> {
                Mod.setField(TRACKER, "stage", Mod.enumValue(TRACKER + "$Stage", "S3"));
                return null;
            });
            c.waitUntil("the held frame solved once S3 started", mc -> rotationOf(c, held) == solHeld, 100);
            c.ctx().waitTicks(20);
            c.check(trigger || onFrame(c, since, held).size() == heldNeed, "after S3 the held frame got " + onFrame(c, since, held).size()
                    + " clicks in all, it needed " + heldNeed);
            c.check(c.scenario().flags().isEmpty(), "anticheat flags: " + c.scenario().flags());
        } finally {
            c.onClient(mc -> {
                Mod.set(AA, "setAuraEnabled", false);
                Mod.setField(TRACKER, "stage", stageWas);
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
