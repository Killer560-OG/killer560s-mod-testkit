package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.AABB;

/**
 * Arrow Align's Trigger Bot Clicks Per Tick and its own Leave Last Arrow (killer560 2026-12-10), with the crosshair on the
 * bottom left frame (grid 15) of layout 7, which starts seven clicks from solved.
 */
final class ArrowTrigger1210Cases {
    private static final String AA = "arrowalign.ArrowAlignConfig";
    private static final String TRACKER = "fastleap.Floor7Tracker";
    private static final String AIMED = "@e[type=item_frame,x=-1.97,y=120.5,z=78.5,distance=..0.4,limit=1]";

    private ArrowTrigger1210Cases() {
    }

    static void register(Session s) {
        SameTick.Act[] acts = {SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.ATTACK};
        if (!Mod.isCheat()) {
            for (String n : new String[] {"1210-boss-arrowtrigger-multiclick", "1210-boss-arrowtrigger-leaveone",
                    "1210-same-arrowtrigger-use", "1210-same-arrowtrigger-swap", "1210-same-arrowtrigger-attack"}) {
                s.test(n, c -> dev.testkit.gametest.Scenario.skipped(n, "legit jar (the Trigger Bot is cheat-only)"));
            }
            return;
        }
        s.test("1210-boss-arrowtrigger-multiclick", c -> run(c, false, null));
        s.test("1210-boss-arrowtrigger-leaveone", c -> run(c, true, null));
        for (SameTick.Act a : acts) {
            s.test("1210-same-arrowtrigger-" + a.name().toLowerCase(java.util.Locale.ROOT), c -> run(c, false, a));
        }
    }

    private static void trigger(Session c, boolean on) {
        c.onClient(mc -> {
            Mod.set(AA, "setTriggerBotEnabled", on);
            return null;
        });
    }

    private static int rotation(Session c, int id) {
        return c.onClient(mc -> mc.level.getEntitiesOfClass(ItemFrame.class, new AABB(-4, 118, 73, 0, 126, 81)).stream()
                .filter(f -> f.getId() == id).mapToInt(ItemFrame::getRotation).findFirst().orElse(-1));
    }

    private static int clicks(Session c, long since, int id) {
        return (int) c.hx().events(since, "use_entity").stream().filter(e -> e.get("entityId").getAsInt() == id).count();
    }

    private static void run(Session c, boolean leaveOne, SameTick.Act act) throws Exception {
        Object stageWas = c.onClient(mc -> Mod.field(TRACKER, "stage"));
        Object phaseWas = c.onClient(mc -> Mod.field(TRACKER, "phase"));
        SameTick st = null;
        // A long delay in the plain cases: one click a delay would be 1 click in the window, Clicks Per Tick 7 sends all.
        int delay = act == null && !leaveOne ? 1000 : 50;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AA, "SolverEnabled", true)
                     .with(AA, "PreventMisclicksEnabled", false).with(AA, "AuraEnabled", false)
                     .with(AA, "TriggerBotEnabled", false).with(AA, "TriggerBotOnlyP3", false)
                     .with(AA, "TriggerBotDisableWhileCrouching", false).with(AA, "TriggerBotClicksPerTick", 7)
                     .with(AA, "TriggerBotLeaveLastArrow", leaveOne)) {
            c.onClient(mc -> {
                Mod.call(Mod.staticCall(AA, "getInstance"), "setTriggerBotDelayRange", delay, delay);
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.server().command("forceload add -3 72 3 82");
            c.server().sync(20);
            c.server().command("fill -1 119 72 3 119 82 stone");
            c.server().command("fill -3 119 74 -3 125 80 stone");
            c.hx().call("dungeon.tp", "x", -0.7, "y", 120.0, "z", 77.5, "yaw", 52f, "pitch", 41f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 120.0) < 0.01
                    && mc.level.getBlockState(new BlockPos(-3, 122, 77)).is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("P3 S1 in the F7 boss", mc -> "S1".equals(String.valueOf(Mod.staticCall(TRACKER, "getStage"))), 100);
            c.onClient(mc -> {
                Mod.setField(TRACKER, "phase", Mod.enumValue(TRACKER + "$Phase", "P2"));
                return null;
            });
            SameTickCases.sticks(c);
            int id = GrimTickCases.grid(c, 15)[0];
            c.ctx().waitTicks(5);
            int aimed = c.onClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult h
                    ? h.getEntity().getId() : -1);
            c.check(aimed == id, "crosshair on entity " + aimed + ", not the frame " + id);
            if (leaveOne) {
                // Already solved on arrival, as in his screenshot: it has to be turned all the way round to one short.
                c.server().command("data merge entity " + AIMED + " {ItemRotation:1b}");
                c.waitUntil("the frame solved", mc -> mc.level.getEntitiesOfClass(ItemFrame.class,
                        new AABB(-4, 118, 73, 0, 126, 81)).stream().anyMatch(f -> f.getId() == id && f.getRotation() == 1), 100);
                c.ctx().waitTicks(10);
            }
            long since = c.hx().head();
            if (act != null) {
                c.server().command("data merge entity " + AIMED + " {Invulnerable:1b}");
                st = SameTickCases.start(c, act, p -> p instanceof ServerboundInteractPacket);
                trigger(c, true);
                for (int burst = 0; burst < 8; burst++) {
                    c.ctx().waitTicks(15);
                    c.server().command("data merge entity " + AIMED + " {ItemRotation:2b}");
                }
                c.ctx().waitTicks(15);
                trigger(c, false);
                c.check(clicks(c, since, id) >= 7, "the Trigger Bot sent " + clicks(c, since, id) + " clicks");
                SameTickCases.judge(c, st, "arrow align trigger bot, 7 clicks a tick");
                st = null;
            } else if (!leaveOne) {
                trigger(c, true);
                c.ctx().waitTicks(30);
                int n = clicks(c, since, id);
                trigger(c, false);
                c.note("1000 ms delay, 7 per tick: " + n + " clicks in 30 ticks, rotation " + rotation(c, id));
                c.check(n == 7 && rotation(c, id) == 1, "want all 7 clicks at once, got " + n + ", rotation " + rotation(c, id));
            } else {
                trigger(c, true);
                c.ctx().waitTicks(60);
                int n = clicks(c, since, id);
                c.note("before P3: " + n + " clicks, rotation " + rotation(c, id));
                c.check(n == 7 && rotation(c, id) == 0, "before P3 want 7 clicks to one short, got " + n + ", rotation " + rotation(c, id));
                c.onClient(mc -> {
                    Mod.setField(TRACKER, "phase", Mod.enumValue(TRACKER + "$Phase", "P3"));
                    return null;
                });
                c.waitUntil("the held frame solved once P3 started", mc -> mc.level.getEntitiesOfClass(ItemFrame.class,
                        new AABB(-4, 118, 73, 0, 126, 81)).stream().anyMatch(f -> f.getId() == id && f.getRotation() == 1), 100);
                c.ctx().waitTicks(20);
                trigger(c, false);
                c.check(clicks(c, since, id) == 8, "after S3 the frame got " + clicks(c, since, id) + " clicks in all, want 8");
            }
            c.check(c.scenario().flags().isEmpty(), "anticheat flags: " + c.scenario().flags());
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            trigger(c, false);
            c.onClient(mc -> {
                Mod.setField(TRACKER, "stage", stageWas);
                Mod.setField(TRACKER, "phase", phaseWas);
                return null;
            });
            c.hx().removeStands();
            c.server().command("kill @e[type=item_frame,x=-2,y=122,z=77,distance=..6]");
            c.server().command("fill -3 119 72 3 125 82 air");
            c.server().command("forceload remove -3 72 3 82");
            c.server().command("clear @a stick");
            GrimTickCases.home(c);
        }
    }
}
