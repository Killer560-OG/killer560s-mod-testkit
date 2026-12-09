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
    private static final int[] LAYOUT = {5, 7, 9, 10, 12, 14, 15, 17, 19};
    /** Start rotation per layout slot: solved is rotation 1, so need = (1 - rot) &amp; 7. */
    private static final int[] ROT = {5, 0, 7, 3, 0, 6, 6, 2, 4};
    private static final AABB WALL = new AABB(-4, 118, 73, 0, 126, 81);
    private static final int HELD = 15;

    private ArrowLeaveLast1208Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1208-boss-arrowalign-leavelast-multi-fast", c -> run(c, 7, true, 50, false));
        s.test("1208-boss-arrowalign-leavelast-multi-slow", c -> run(c, 1, false, 62, false));
        s.test("1208-boss-arrowalign-leavelast-multi-trigger", c -> run(c, 7, true, 50, true));
    }

    private static List<JsonObject> onFrame(Session c, long since, int id) {
        return c.hx().events(since, "use_entity").stream().filter(e -> e.get("entityId").getAsInt() == id).toList();
    }

    private static int rotationOf(Session c, int id) {
        return c.onClient(mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).stream()
                .filter(f -> f.getId() == id).mapToInt(ItemFrame::getRotation).findFirst().orElse(-1));
    }

    private static void run(Session c, int perTick, boolean sameTick, int cooldown, boolean trigger) throws Exception {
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
            c.server().command("fill -3 119 74 -3 125 80 stone");
            c.hx().call("dungeon.tp", "x", -0.7, "y", 120.0, "z", 77.5, "yaw", 90f, "pitch", 0f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 120.0) < 0.01
                    && mc.level.getBlockState(new BlockPos(-3, 122, 77)).is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("P3 S1 in the F7 boss", mc -> "P3".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase")))
                    && "S1".equals(String.valueOf(Mod.staticCall(TRACKER, "getStage"))), 100);
            c.hx().removeStands();
            c.waitUntil("the old frames gone", mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).isEmpty(), 100);
            int heldId = -1;
            for (int i = 0; i < LAYOUT.length; i++) {
                int idx = LAYOUT[i];
                JsonObject f = c.hx().call("frame", "x", -2, "y", 120 + idx % 5, "z", 75 + idx / 5, "facing", "east",
                        "item", "arrow", "rotation", ROT[i]).getAsJsonObject();
                if (idx == HELD) {
                    heldId = f.get("id").getAsInt();
                }
            }
            final int held = heldId;
            c.check(held >= 0, "no frame at grid index " + HELD);
            c.waitUntil("the client to have the frames", mc -> mc.level.getEntitiesOfClass(ItemFrame.class, WALL).size()
                    == LAYOUT.length, 200);
            c.waitUntil("Arrow Align to read a solution", mc -> Mod.field(Mod.ROOT + "arrowalign.ArrowAlignFeature",
                    "solution") != null, 100);
            c.ctx().waitTicks(3);
            int startRot = rotationOf(c, held);
            c.check(startRot == 6, "held frame starts at rotation " + startRot + ", want 6 (three clicks)");
            if (trigger) {
                // Crosshair on the held frame: nothing but the Aura's rules may click it before S3.
                c.hx().call("dungeon.tp", "x", -0.7, "y", 120.0, "z", 77.5, "yaw", 52f, "pitch", 41f);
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
            c.check(trigger || total == 31, "before S3 the Aura sent " + total + " clicks, want 31 (32 needed, one left)");
            c.check(trigger || onHeld == 2, "held frame got " + onHeld + " clicks before S3, want 2 (3 needed, one left)");
            c.check(rot == 0, "held frame at rotation " + rot + ", want 0 (one click from solved)");
            c.onClient(mc -> {
                Mod.setField(TRACKER, "stage", Mod.enumValue(TRACKER + "$Stage", "S3"));
                return null;
            });
            c.waitUntil("the held frame solved once S3 started", mc -> rotationOf(c, held) == 1, 100);
            c.ctx().waitTicks(20);
            c.check(trigger || onFrame(c, since, held).size() == 3, "after S3 the held frame got " + onFrame(c, since, held).size()
                    + " clicks in all, it needed 3");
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
