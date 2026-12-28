package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.HisUse;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * His own right click beside a feature's click of the other kind, block against entity (holduse-others-1225): both in one
 * server tick is experimental GrimAC MultiActionsF, so his waits one tick (run on default and experimental).
 * <ul>
 *   <li>1225-holduse-relic-pickup: he looks at a relic, flicks to the floor and right clicks while the Relic Triggerbot
 *   picks it up. -relic-place: the same from his cauldron to an armor stand.</li>
 *   <li>1225-holduse-termaura / -arrowaura: his right click on the floor two ticks in three while the Terminal Aura /
 *   Arrow Align Aura clicks entities behind or beside his view.</li>
 * </ul>
 */
final class HisUse1225Cases {

    private static final String STAND = " {NoGravity:1b,Invulnerable:1b,Tags:[\"hisuse\"]}";
    private static final String AA = "arrowalign.ArrowAlignConfig";

    private HisUse1225Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1225-holduse-relic-pickup", c -> relic(c, false));
        s.test("1225-holduse-relic-place", c -> relic(c, true));
        s.test("1225-holduse-termaura", HisUse1225Cases::termAura);
        s.test("1225-holduse-arrowaura", HisUse1225Cases::arrowAura);
    }

    private static void relic(Session c, boolean place) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        HisUse h = null;
        try {
            RelicCases.arena(c, undo);
            undo.add(c.onClient(mc -> Mod.with(RelicCases.CONFIG, "SwapToRelic", false)));
            double px = RelicCases.PX;
            double py = RelicCases.PY;
            double pz = RelicCases.PZ;
            RelicCases.tp(c, px, py, pz, 90f, 0f);
            c.ctx().waitTicks(20);
            Vec3 relic = new Vec3(RelicCases.RX, RelicCases.RY + 1.0, RelicCases.RZ);
            Vec3 floor = new Vec3(px - 1.0, py, pz);
            Vec3 cauldron = new Vec3(51.5, 7.5, 42.5);
            Vec3 stand = new Vec3(px - 1.5, py + 1.0, pz);
            if (place) {
                c.server().command("summon armor_stand " + (px - 1.5) + " " + py + " " + pz + STAND);
            }
            undo.add(c.onClient(mc -> Mod.with(RelicCases.CONFIG, "TriggerEnabled", true)));
            h = HisUse.start(c, p -> {
            });
            for (int i = 0; i < 4; i++) {
                c.server().command("clear @a");
                c.hx().call("boss.relic.clear");
                c.onClient(mc -> {
                    mc.player.setXRot(-60f);
                    return null;
                });
                c.ctx().waitTicks(10);
                RelicCases.spawnRelic(c);
                c.ctx().waitTicks(5);
                int picked = c.events("relic.pickup").size();
                if (place) {
                    c.onClient(mc -> {
                        HisUse.aim(mc, relic);
                        return null;
                    });
                } else {
                    h.flick(relic, floor);
                }
                c.waitUntil("the relic picked up", mc -> c.events("relic.pickup").size() > picked, 100);
                c.ctx().waitTicks(10);
                if (place) {
                    int placed = c.events("relic.place").size();
                    h.flick(cauldron, stand);
                    c.waitUntil("the relic placed", mc -> c.events("relic.place").size() > placed, 100);
                    c.ctx().waitTicks(5);
                }
            }
            h.judge(place ? "Relic place" : "Relic pickup", place ? "use_item_on" : "interact", 4);
        } finally {
            if (h != null) {
                h.stop();
            }
            c.onClient(mc -> {
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.server().command("kill @e[tag=hisuse]");
            c.server().command("clear @a");
            c.hx().call("boss.relic.clear");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void termAura(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        HisUse h = null;
        try {
            c.server().command("forceload add 18 123 30 142");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            TerminalAuraCases.tp(c, 25.5, 124, 127.5, -90f);
            c.hx().call("dungeon.tp", "x", 25.5, "y", 124.0, "z", 127.5, "yaw", -90f, "pitch", 60f);
            c.ctx().waitTicks(20);
            c.server().command("summon armor_stand 23.5 125 127.5 {NoGravity:1b,Invisible:1b,Invulnerable:1b,Tags:[\"hisuse\"],"
                    + "CustomName:\"Not Activated\",CustomNameVisible:1b}");
            c.hx().give(4, "minecraft:stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "The Catac\u00a7combs \u00a77(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            c.waitUntil("the floor under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
                    && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK, 100);
            h = HisUse.pattern(c, "AA.");
            undo.add(c.onClient(mc -> Mod.with(TerminalAuraCases.CONFIG, "Enabled", true)));
            c.ctx().waitTicks(200);
            h.judge("Terminal Aura", "interact", 3);
        } finally {
            if (h != null) {
                h.stop();
            }
            c.onClient(mc -> {
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.server().command("kill @e[tag=hisuse]");
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("forceload remove 18 123 30 142");
            c.hx().give(4, "minecraft:air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void arrowAura(Session c) throws Exception {
        HisUse h = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AA, "SolverEnabled", true)
                     .with(AA, "PreventMisclicksEnabled", false).with(AA, "TriggerBotEnabled", false)
                     .with(AA, "AuraEnabled", false).with(AA, "AuraRange", 3.0).with(AA, "AuraCooldownMs", 62)
                     .with(AA, "AuraLeaveLastArrow", false)) {
            c.hx().sidebar("SKYBLOCK", "The Catac\u00a7combs \u00a77(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.server().command("forceload add -3 72 3 82");
            c.server().sync(20);
            c.server().command("fill -1 119 72 3 119 82 stone");
            c.server().command("fill -3 119 74 -3 125 80 stone");
            c.hx().call("dungeon.tp", "x", -0.7, "y", 120.0, "z", 77.5, "yaw", 90f, "pitch", 75f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 120.0) < 0.01
                    && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
                    && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK, 200);
            h = HisUse.pattern(c, "AA.");
            for (int i = 0; i < 3; i++) {
                GrimTickCases.grid(c, -1);
                GrimTickCases.aura(c, true);
                c.ctx().waitTicks(50);
                GrimTickCases.aura(c, false);
            }
            h.judge("Arrow Align Aura", "interact", 9);
        } finally {
            if (h != null) {
                h.stop();
            }
            GrimTickCases.aura(c, false);
            c.hx().removeStands();
            c.server().command("fill -1 119 72 3 119 82 air");
            c.server().command("fill -3 119 74 -3 125 80 air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
