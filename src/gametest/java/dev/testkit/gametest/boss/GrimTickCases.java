package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.hx.TriggerTiming;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Mod branch grim-post (2026-10-11, killer560: "If anything ever flags grim find a way to fix it"): every automated
 * click that used to go out from a render frame now goes out at the START of the client tick, before the tick's
 * movement packet, which is where GrimAC's Post check wants it. 786-788 cover the three trigger bots; these cover the
 * other frame paths the sweep found, each proving the feature acted (the server's own packet record) before the
 * session's GrimAC verdict counts. Cheat jar only (none of these exists in a legit jar).
 * <ul>
 *   <li>831 Simon Says Auto Solve, ROTATE mode, facing the device: the camera turns every frame, the click waits for the
 *   tick. All four rounds to {@code ss.completed}.</li>
 *   <li>832 Arrow Align Aura: nine frames of layout 7, each one click from solved, at 16 CPS; every frame clicked once
 *   ({@code use_entity}). Then the Aura CPS setting (1-20, mod aura-cps) on a frame under the crosshair needing seven
 *   clicks, at 20 and 5 CPS: seven clicks each, at 17-24 and 4-6 CPS on the server's clock. And the nine-frame sweep
 *   (a body turn before every frame) at 5 and 10 CPS, each within 15% (mod arrow-turn).</li>
 *   <li>832-leavelast: Leave Last Arrow (on by default) holds the lowest, leftmost frame until S3, then completes it.</li>
 *   <li>833 / 834 Auto i4, Rotate / No Rotate: a bow on the i4 platform, targets lit by the server one after another;
 *   shots ({@code use_item}) must reach the server.</li>
 *   <li>835 Goldor Triggerbot rate: Use (right click) mode at 16 CPS for 60 ticks on a wither; must come out at 13-19 CPS (a flat
 *   tick-rounded interval would give 10).</li>
 * </ul>
 */
final class GrimTickCases {

    private static final String SS_CFG = SimonSaysCases.CONFIG;
    private static final String AA_CFG = "arrowalign.ArrowAlignConfig";
    static final String I4_CFG = "i4sensors.I4SensorsConfig";
    static final String GT_CFG = "goldor.GoldorTriggerbotConfig";
    /** Layout 7 of the mod's Arrow Align solutions (grid index dy + dz * 5), every frame wanting rotation 1. */
    private static final int[] LAYOUT = {5, 7, 9, 10, 12, 14, 15, 17, 19};

    private GrimTickCases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("831-boss-grim-ss-autosolve-rotate", c -> simonRotate(c, false));
        // A Timer Target under what the reveals allow: every click as soon as it can, the camera turning on at each click.
        s.test("1215-boss-grim-ss-flatout-rotate", c -> simonRotate(c, true));
        s.test("832-boss-grim-arrowalign-aura", GrimTickCases::arrowAura);
        s.test("832-boss-grim-arrowalign-leavelast", GrimTickCases::arrowLeaveLast);
        s.test("833-boss-grim-autoi4-rotate", c -> autoI4(c, true, false));
        s.test("834-boss-grim-autoi4-norotate", c -> autoI4(c, false, false));
        s.test("835-boss-grim-goldor-cps", GrimTickCases::goldorRate);
        // doc-auto-1101: Wither Boss Triggerbot from range (Attack mode swings), All Wither Bosses and the class switches.
        s.test("835-boss-grim-witherbot-range", GrimTickCases::witherBotRange);
        s.test("835-boss-grim-thorn-triggerbot", GrimTickCases::thornTriggerbot);
        s.test("1113-witherpick", GrimTickCases::witherPick);
        // hotbar-select-rest-1016: the hotbar swaps of Auto i4 (Auto Swap To Bow) and Auto Debuff, through HotbarSelect.
        s.test("836-boss-grim-autoi4-swap", c -> autoI4(c, false, true));
        s.test("837-boss-grim-autodebuff-swap", c -> autoDebuff(c, true));
        // m7card-1213: Auto Debuff is its own card, so it must run with Wither Dragons, Relics and the split lines off.
        s.test("1213-boss-autodebuff-wdoff", c -> autoDebuff(c, false));
        // i4-release-1022: every aimed shot's arrow is out before the turn to the next target (Hypixel shortbows emulated).
        s.test("838-boss-grim-autoi4-arrowfirst-rotate", c -> arrowFirst(c, true, "TERMINATOR", "TERMINATOR"));
        s.test("839-boss-grim-autoi4-arrowfirst-norotate", c -> arrowFirst(c, false, "TERMINATOR", "TERMINATOR"));
        s.test("840-boss-grim-autoi4-arrowfirst-shortbow", c -> arrowFirst(c, true, "MACHINE_GUN_BOW", "MACHINE_GUN_SHORTBOW"));
    }

    static HxKit.Settings gateOff(Session c) {
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        return new HxKit.Settings(c).custom(() -> Mod.staticCall("util.SkyblockGate", "setEnabled", false),
                () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
    }

    static HxKit.Settings hypixelIp(Session c) {
        String ipWas = c.onClient(mc -> mc.getCurrentServer().ip);
        return new HxKit.Settings(c).custom(
                () -> net.minecraft.client.Minecraft.getInstance().getCurrentServer().ip = "mc.hypixel.net",
                () -> net.minecraft.client.Minecraft.getInstance().getCurrentServer().ip = ipWas);
    }

    static void home(Session c) {
        c.hx().sidebarClear();
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
    }

    private static double cps(List<JsonObject> events) {
        if (events.size() < 2) {
            return 0.0;
        }
        long first = events.get(0).get("tick").getAsLong();
        long last = events.get(events.size() - 1).get("tick").getAsLong();
        return last == first ? 0.0 : (events.size() - 1) * 20.0 / (last - first);
    }

    // ---- 831 --------------------------------------------------------------------------------------------------------

    private static void simonRotate(Session c, boolean flatOut) throws Exception {
        boolean[] wasEarly = {false};
        int[] earlyTurns = {0};
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings pace = flatOut ? new HxKit.Settings(c).with(SS_CFG, "AutoSolveFixedDelayMode", false)
                     .with(SS_CFG, "ClickTimerTargetMs", 5000).with(SS_CFG, "ClickTimerVarianceMs", 0)
                     : new HxKit.Settings(c);
             HxKit.Settings on = new HxKit.Settings(c).with(SS_CFG, "SolverEnabled", true)
                     .with(SS_CFG, "AutoRestartEnabled", false).with(SS_CFG, "AutoStartEnabled", false)
                     .with(SS_CFG, "TriggerBotEnabled", false).with(SS_CFG, "AutoSolveRotate", true)
                     .with(SS_CFG, "AutoSimonSaysEnabled", true).with(SS_CFG, "AutoSolveEnabled", false)) {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.onClient(mc -> {
                Mod.set(SS_CFG, "setEnabled", false);
                return null;
            });
            c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", 41);
            SimonSaysCases.tpToDevice(c);
            c.waitUntil("the client to have the device", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(SimonSaysCases.START).is(
                            net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.ctx().waitTicks(5);
            c.onClient(mc -> {
                Mod.set(SS_CFG, "setEnabled", true);
                return null;
            });
            c.waitUntil("Simon Says at the device", mc -> (Boolean) Mod.field(SimonSaysCases.FEATURE, "wasActive"), 200);
            c.ctx().waitTicks(5);
            long since = c.hx().head();
            SimonSaysCases.click(c, SimonSaysCases.START);
            c.waitUntil("the device to start (Hx)", mc -> !"IDLE".equals(SimonSaysCases.state(c).get("phase").getAsString()), 60);
            // Auto Solve only now: with Rotate on, its idle look turns the camera off the start button during the test's
            // own turn-then-click, and the test's press then drew RotationPlace (this case's first two runs).
            c.onClient(mc -> {
                Mod.set(SS_CFG, "setAutoSolveEnabled", true);
                return null;
            });
            boolean done = false;
            try {
                c.waitUntil("ss.completed (Hx) with Auto Solve (Rotate) playing", mc -> {
                    boolean early = flatOut && (Boolean) Mod.field(SimonSaysCases.FEATURE, "rotatePreAim");
                    if (early && !wasEarly[0]) earlyTurns[0]++;
                    wasEarly[0] = early;
                    return !c.events("ss.completed").isEmpty();
                }, 1600);
                done = true;
            } finally {
                int uses = c.hx().events(since, "use_block").size();
                c.note(String.format(Locale.ROOT, "rotate auto solve: completed %s, server use_block %d (1 by the test), "
                        + "presses %d, breaks %d, state %s", done, uses, c.events("ss.press").size(),
                        c.events("ss.broke").size(), SimonSaysCases.state(c)));
            }
            int uses = c.hx().events(since, "use_block").size();
            // 1 + 2 + 3 + 4 grid presses, plus the test's own start press.
            c.check(uses >= 11, "only " + uses + " use_block packets reached the server for a 4-round device");
            c.check(c.events("ss.broke").isEmpty(), "the device broke: " + c.events("ss.broke"));
            if (flatOut) {
                c.note("flat out: the turn to the next button began at the click " + earlyTurns[0] + " time(s)");
                // 6 hops inside rounds 2-4.
                c.check(earlyTurns[0] >= 4, "the camera turned on at the click only " + earlyTurns[0] + " time(s), want 4+");
            }
        } finally {
            c.onClient(mc -> {
                Mod.set(SS_CFG, "setEnabled", false);
                return null;
            });
            c.hx().call("boss.ss.clear");
            home(c);
        }
    }

    // ---- 832 --------------------------------------------------------------------------------------------------------

    private static void arrowAura(Session c) throws Exception {
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AA_CFG, "SolverEnabled", true)
                     .with(AA_CFG, "PreventMisclicksEnabled", false).with(AA_CFG, "TriggerBotEnabled", false)
                     .with(AA_CFG, "AuraEnabled", false).with(AA_CFG, "AuraRange", 3.0).with(AA_CFG, "AuraCooldownMs", 62)
                     // Leave Last Arrow (mod b4b6e44f, on by default, killer560 2026-10-18/19) keeps one frame a click
                     // from done until S3 while he is in the F7 boss before P3, which an earlier case in the session
                     // leaves him in (787's Goldor line). This case counts every frame clicked once and times the
                     // rates, so it measures the Aura without it; 832-boss-grim-arrowalign-leavelast covers it.
                     .with(AA_CFG, "AuraLeaveLastArrow", false)) {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            // Built before he is put there: a tp above it and a wait had him falling as the floor appeared, and GrimAC
            // said Simulation twice when this case ran first in a session (nt-arrow-aura, 2026-10-12).
            c.server().command("forceload add -3 72 3 82");
            c.server().sync(20);
            c.server().command("fill -1 119 72 3 119 82 stone");
            c.server().command("fill -3 119 74 -3 125 80 stone");
            // Close enough that every frame's box is inside 3.0 of the eye (the top row is 2.86 from here).
            c.hx().call("dungeon.tp", "x", -0.7, "y", 120.0, "z", 77.5, "yaw", 90f, "pitch", 0f);
            c.waitUntil("standing by the wall", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 120.0) < 0.01
                    && mc.level.getBlockState(new BlockPos(-3, 122, 77)).is(net.minecraft.world.level.block.Blocks.STONE), 200);

            // Sweep: nine frames, one click each, none on the look (facing level between rows), 16 CPS. Every click
            // needs a body turn first, so the rate is bound by turn + click = 2 ticks, not by the setting.
            grid(c, -1);
            long since = c.hx().head();
            c.note("Aura on (anticheat lines so far: " + c.scenario().flags().size() + ")");
            aura(c, true);
            c.waitUntil("every frame clicked once (server use_entity)",
                    mc -> c.hx().events(since, "use_entity").size() >= LAYOUT.length, 200);
            c.ctx().waitTicks(20); // nothing more: each frame wanted exactly one click
            aura(c, false);
            List<JsonObject> clicks = c.hx().events(since, "use_entity");
            c.note(String.format(Locale.ROOT, "arrow aura sweep at 16 CPS: %d use_entity, %.1f CPS (a turn before every "
                    + "frame)", clicks.size(), cps(clicks)));
            c.check(clicks.size() == LAYOUT.length, "the Aura sent " + clicks.size() + " clicks for "
                    + LAYOUT.length + " frames that each needed one");

            // The same sweep at 5 and 10 CPS (mod arrow-turn, 2026-10-12): a turn tick fits inside those gaps, so the rate
            // must be the setting. Before the fix every turn tick was added to the gap (Lever Aura's 846 measured 4.48
            // and 7.89 the same way); within 15% now, on the server's clock.
            double[] sweepRate = new double[2];
            int[] sweepWant = {5, 10};
            for (int i = 0; i < sweepWant.length; i++) {
                int want = sweepWant[i];
                grid(c, -1);
                c.onClient(mc -> {
                    Mod.set(AA_CFG, "setAuraCooldownMs", 1000 / want);
                    return null;
                });
                long mark = c.hx().head();
                aura(c, true);
                c.waitUntil("every frame clicked once at " + want + " CPS",
                        mc -> c.hx().events(mark, "use_entity").size() >= LAYOUT.length, 300);
                c.ctx().waitTicks(20);
                aura(c, false);
                List<JsonObject> swept = c.hx().events(mark, "use_entity");
                sweepRate[i] = cps(swept);
                c.note(String.format(Locale.ROOT, "arrow aura sweep at %d CPS: %d use_entity, %.2f CPS (ticks %s)", want,
                        swept.size(), sweepRate[i], swept.stream().map(e -> e.get("tick").getAsString()).toList()));
                c.check(swept.size() == LAYOUT.length, "the sweep at " + want + " CPS sent " + swept.size() + " clicks");
            }
            for (int i = 0; i < sweepWant.length; i++) {
                c.check(Math.abs(sweepRate[i] - sweepWant[i]) <= sweepWant[i] * 0.15, String.format(Locale.ROOT,
                        "the sweep at %d CPS (a turn before every frame) came out at %.2f", sweepWant[i], sweepRate[i]));
            }

            // On the look (killer560 2026-10-12, Aura CPS 1-20): the center frame starts at rotation 2, so it needs seven
            // clicks, and he looks straight at it; the Aura takes it first with no turn. Its clicks alone are timed.
            for (int want : new int[]{20, 5}) {
                int centre = grid(c, 12)[0];
                Vec3 at = new Vec3(-1.97, 122.5, 77.5);
                TriggerTiming.look(c, at);
                c.ctx().waitTicks(3);
                c.onClient(mc -> {
                    Mod.set(AA_CFG, "setAuraCooldownMs", 1000 / want);
                    return null;
                });
                long mark = c.hx().head();
                aura(c, true);
                c.waitUntil("seven clicks on the center frame at " + want + " CPS", mc -> onFrame(c, mark, centre).size() >= 7,
                        200);
                aura(c, false);
                List<JsonObject> mine = onFrame(c, mark, centre);
                double rate = cps(mine);
                c.note(String.format(Locale.ROOT, "arrow aura on the look at %d CPS: %d clicks on the center frame, %.1f CPS "
                        + "(ticks %s)", want, mine.size(), rate, mine.stream().map(e -> e.get("tick").getAsString()).toList()));
                c.check(mine.size() == 7, "the center frame got " + mine.size() + " clicks, it needed 7");
                double lo = want == 20 ? 17.0 : want * 0.8;
                double hi = want * 1.2;
                c.check(rate >= lo && rate <= hi, String.format(Locale.ROOT,
                        "Aura CPS %d came out at %.1f on a frame under the crosshair", want, rate));
            }
        } finally {
            c.hx().removeStands();
            c.server().command("kill @e[type=item_frame,x=-2,y=122,z=77,distance=..6]");
            c.server().command("fill -3 119 72 3 125 82 air");
            c.server().command("forceload remove -3 72 3 82");
            home(c);
        }
    }

    /**
     * Leave Last Arrow (mod b4b6e44f / 2026-10-19, killer560: "before P3 starts, during the PD phase, the aura should
     * always leave the lowest, leftmost arrow not done"; "leave the last arrow one click from being done"): in the F7 boss
     * at P3 S1, nine frames each one click from solved, the Aura clicks eight and leaves the lowest, leftmost one (grid
     * index 15: bottom row, largest z as he looks west). Once the stage reaches S3 the Aura gives it its one click.
     */
    private static void arrowLeaveLast(Session c) throws Exception {
        String tracker = "fastleap.Floor7Tracker";
        Object stageWas = c.onClient(mc -> Mod.field(tracker, "stage"));
        Object phaseWas = c.onClient(mc -> Mod.field(tracker, "phase"));
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AA_CFG, "SolverEnabled", true)
                     .with(AA_CFG, "PreventMisclicksEnabled", false).with(AA_CFG, "TriggerBotEnabled", false)
                     .with(AA_CFG, "AuraEnabled", false).with(AA_CFG, "AuraRange", 3.0).with(AA_CFG, "AuraCooldownMs", 62)
                     .with(AA_CFG, "AuraLeaveLastArrow", true)) {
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
            c.waitUntil("P3 S1 in the F7 boss", mc -> "P3".equals(String.valueOf(Mod.staticCall(tracker, "getPhase")))
                    && "S1".equals(String.valueOf(Mod.staticCall(tracker, "getStage"))), 100);
            c.hx().chat("[BOSS] Storm: Pathetic Maxor, just like expected.");
            grid(c, -1);
            int held = c.onClient(mc -> {
                for (var f : mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ItemFrame.class,
                        new AABB(-4, 118, 73, 0, 126, 81))) {
                    if (f.blockPosition().equals(new BlockPos(-2, 120, 78))) {
                        return f.getId();
                    }
                }
                return -1;
            });
            c.check(held >= 0, "no frame at grid index 15 (-2, 120, 78)");
            long since = c.hx().head();
            aura(c, true);
            c.waitUntil("eight frames clicked (server use_entity)",
                    mc -> c.hx().events(since, "use_entity").size() >= LAYOUT.length - 1, 200);
            c.ctx().waitTicks(30); // long enough for a ninth click at 16 CPS several times over
            List<JsonObject> before = c.hx().events(since, "use_entity");
            c.note("before P3: " + before.size() + " use_entity, on the lowest leftmost frame "
                    + onFrame(c, since, held).size());
            c.check(before.size() == LAYOUT.length - 1, "before P3 the Aura sent " + before.size() + " clicks, want "
                    + (LAYOUT.length - 1) + " (every frame but the held one)");
            c.check(onFrame(c, since, held).isEmpty(), "before P3 the Aura clicked the lowest, leftmost frame");
            // S3 starts: the tracker's stage moves on (what its terminal/gate chat does in a real run).
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("the held frame clicked once P3 started", mc -> !onFrame(c, since, held).isEmpty(), 100);
            c.ctx().waitTicks(20);
            aura(c, false);
            c.check(onFrame(c, since, held).size() == 1, "after S3 the held frame got " + onFrame(c, since, held).size()
                    + " clicks, it needed 1");
            c.check(c.hx().events(since, "use_entity").size() == LAYOUT.length, "in all the Aura sent "
                    + c.hx().events(since, "use_entity").size() + " clicks for " + LAYOUT.length + " frames");
        } finally {
            aura(c, false);
            c.onClient(mc -> {
                Mod.setField(tracker, "stage", stageWas);
                Mod.setField(tracker, "phase", phaseWas);
                return null;
            });
            c.hx().removeStands();
            c.server().command("kill @e[type=item_frame,x=-2,y=122,z=77,distance=..6]");
            c.server().command("fill -3 119 72 3 125 82 air");
            c.server().command("forceload remove -3 72 3 82");
            home(c);
        }
    }

    static void aura(Session c, boolean on) {
        c.onClient(mc -> {
            Mod.set(AA_CFG, "setAuraEnabled", on);
            return null;
        });
    }

    private static List<JsonObject> onFrame(Session c, long since, int frameId) {
        return c.hx().events(since, "use_entity").stream().filter(e -> e.get("entityId").getAsInt() == frameId).toList();
    }

    /**
     * Layout 7 afresh (old frames removed), each frame one click from solved; {@code seven} (a grid index, or -1) starts
     * at rotation 2 instead, seven clicks from solved. Returns that frame's entity id (or -1) once the mod reads the grid.
     */
    static int[] grid(Session c, int seven) {
        // Hx removes its own frames; a console kill here could land AFTER the new frames were spawned and kill them
        // (this case's first aura-cps run: "the client to have the frames" never came).
        c.hx().removeStands();
        AABB box = new AABB(-4, 118, 73, 0, 126, 81);
        c.waitUntil("the old frames gone", mc -> mc.level.getEntitiesOfClass(
                net.minecraft.world.entity.decoration.ItemFrame.class, box).isEmpty(), 100);
        int id = -1;
        for (int idx : LAYOUT) {
            JsonObject f = c.hx().call("frame", "x", -2, "y", 120 + idx % 5, "z", 75 + idx / 5, "facing", "east",
                    "item", "arrow", "rotation", idx == seven ? 2 : 0).getAsJsonObject();
            if (idx == seven) {
                id = f.get("id").getAsInt();
            }
        }
        c.waitUntil("the client to have the frames", mc -> mc.level.getEntitiesOfClass(
                net.minecraft.world.entity.decoration.ItemFrame.class, box).size() == LAYOUT.length, 200);
        c.waitUntil("Arrow Align to read a solution", mc -> Mod.field(Mod.ROOT + "arrowalign.ArrowAlignFeature",
                "solution") != null, 100);
        c.ctx().waitTicks(3); // the frames' rotations read in
        return new int[]{id};
    }

    // ---- 833 / 834 --------------------------------------------------------------------------------------------------

    static final BlockPos[] I4_TARGETS = {new BlockPos(66, 128, 50), new BlockPos(64, 126, 50),
            new BlockPos(68, 130, 50)};

    /**
     * {@code swap} (836, hotbar-select-rest-1016): the Terminator in slot 0 while he holds slot 4, Auto Swap To Bow on. The
     * swap must reach the server (a {@code held} 0) and the shots must be the bow's; with the other two, nothing may go out
     * between a tick's {@code client_tick_end} and the next tick (GrimAC Post, deterministic: {@link PacketTrace}).
     */
    private static void autoI4(Session c, boolean rotate, boolean swap) throws Exception {
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(I4_CFG, "AutoSwapToBow", swap).with(I4_CFG, "AutoMask", false)
                     .with(I4_CFG, "AutoI4Weapon", Mod.enumValue(Mod.ROOT + I4_CFG + "$Weapon", "TERMINATOR"))
                     .with(I4_CFG, "AutoI4Predictions", false).with(I4_CFG, "ShotAccuracyPercent", 100)
                     .with(I4_CFG, "AutoI4Rotate", rotate).with(I4_CFG, "AutoI4RotationTimeMs", 150)
                     .custom(() -> Mod.call(Mod.cfg(I4_CFG), "setDelayRange", 143, 143),
                             restoreCps(c))
                     .with(I4_CFG, "AutoI4Enabled", false)) {
            i4Platform(c, "TERMINATOR");
            int startSlot = swap ? 4 : 0;
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(startSlot);
                return null;
            });
            c.ctx().waitTicks(5); // vanilla sends the test's own slot change; the trace starts after it
            long swapMark = c.hx().head();
            c.ctx().runOnClient(mc -> PacketTrace.start());
            c.onClient(mc -> {
                Mod.set(I4_CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            long since = c.hx().head();
            int[] perTarget = new int[I4_TARGETS.length];
            for (int i = 0; i < I4_TARGETS.length; i++) {
                BlockPos t = I4_TARGETS[i];
                long mark = c.hx().head();
                c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " emerald_block");
                c.ctx().waitTicks(30);
                perTarget[i] = c.hx().events(mark, "use_item").size();
                c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " blue_terracotta");
                c.ctx().waitTicks(5);
            }
            c.onClient(mc -> {
                Mod.set(I4_CFG, "setAutoI4Enabled", false);
                return null;
            });
            c.ctx().runOnClient(mc -> PacketTrace.stop());
            List<JsonObject> shots = c.hx().events(since, "use_item");
            c.note(String.format(Locale.ROOT, "auto i4 %s: %d use_item (per target %s), %.1f CPS (7 set)",
                    rotate ? "rotate" : "no rotate", shots.size(), java.util.Arrays.toString(perTarget), cps(shots)));
            for (int i = 0; i < perTarget.length; i++) {
                c.check(perTarget[i] > 0, "no shot reached the server while target " + I4_TARGETS[i] + " was lit");
            }
            List<String> outside = PacketTrace.sentOutsideTick();
            c.check(outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
            if (swap) {
                List<JsonObject> held = c.hx().events(swapMark, "held");
                c.check(held.stream().anyMatch(e -> e.get("slot").getAsInt() == 0),
                        "Auto Swap To Bow never told the server slot 0 (held events " + held + ") - nothing tested");
                c.check(shots.stream().allMatch(e -> "minecraft:bow".equals(e.get("item").getAsString())),
                        "a shot went out with something other than the bow in the server's hand: " + shots);
                c.check(PacketTrace.maxPerTick("set_carried_item") <= 1, "a slot went out twice in one tick (BadPacketsA)");
                c.note("swap: held " + held.stream().map(e -> e.get("slot").getAsInt()).toList() + ", then "
                        + shots.size() + " bow shot(s); nothing sent outside a tick");
            }
        } finally {
            i4Cleanup(c);
        }
    }

    /** The i4 platform, wall and targets, {@code bowId}'s bow in slot 0 (a stick in 4, 64 arrows), him on the device. */
    static void i4Platform(Session c, String bowId) {
        // Built before he is put there (forceloaded, as 421 does): a tp above it and a 20-tick wait had him falling
        // while the floor appeared, and GrimAC said AntiKB + Simulation (this case's second run).
        c.server().command("forceload add 60 32 70 51");
        c.server().sync(20);
        c.server().command("fill 60 126 32 67 126 39 stone");
        c.server().command("fill 62 124 51 70 132 51 stone");
        for (int x = 64; x <= 68; x += 2) {
            for (int y = 126; y <= 130; y += 2) {
                c.server().command("setblock " + x + " " + y + " 50 blue_terracotta");
            }
        }
        c.server().command("item replace entity @a hotbar.0 with bow[custom_data={id:\"" + bowId + "\"}]");
        c.server().command("item replace entity @a hotbar.4 with stick");
        c.server().command("give @a arrow 64");
        c.hx().call("dungeon.tp", "x", 63.5, "y", 127.0, "z", 35.5, "yaw", 0f, "pitch", 0f);
        c.waitUntil("on the i4 platform with a bow", mc -> mc.player.onGround()
                && Math.abs(mc.player.getY() - 127.0) < 0.01 && !mc.level.getBlockState(I4_TARGETS[0]).isAir() // the wall (no color-block constant: 26.2 has none)
                && mc.player.getInventory().getItem(0).is(net.minecraft.world.item.Items.BOW), 200);
    }

    static void i4Cleanup(Session c) {
        c.onClient(mc -> {
            PacketTrace.stop();
            PacketTrace.tap = null;
            ArrowLog.on = false;
            Mod.set(I4_CFG, "setAutoI4Enabled", false);
            mc.player.getInventory().setSelectedSlot(0);
            return null;
        });
        c.hx().call("dungeon.shortbow", "enabled", false);
        c.server().command("kill @e[type=arrow]");
        c.server().command("clear @a");
        // Home first: clearing the floor under him and then teleporting let him fall a tick, and the next i4 case drew
        // GroundSpoof + Simulation .0784 at its start (840 after 839, i4-release-1022 control run).
        home(c);
        c.server().sync(5);
        c.server().command("fill 60 124 32 70 132 51 air");
        c.server().command("forceload remove 60 32 70 51");
    }

    // ---- 838 / 839 / 840 --------------------------------------------------------------------------------------------

    /**
     * Client-side record for 838-840, by client tick (counted at END_CLIENT_TICK, so what a START handler sends in tick k
     * is k, and an entity the client got before tick k started is first seen at k): the use, release and movement packets
     * with their rotations (through {@link PacketTrace#tap}), and every arrow entity the first tick it is there.
     */
    private static final class ArrowLog {
        static volatile boolean on;
        static int tick;
        static boolean hooked;
        /** {tick, kind (0 use, 1 release, 2 move with rotation), yaw, pitch}. */
        static final List<float[]> packets = new java.util.ArrayList<>();
        /** {tick, id, vx, vy, vz}. */
        static final List<double[]> arrows = new java.util.ArrayList<>();
        static final java.util.Set<Integer> seen = new java.util.HashSet<>();
        /** {tick, I4_TARGETS index}: the first tick the client has that target lit. */
        static final List<int[]> lights = new java.util.ArrayList<>();
        static final boolean[] lit = new boolean[I4_TARGETS.length];

        static void start(net.minecraft.client.Minecraft mc) {
            if (!hooked) {
                hooked = true;
                net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
                    if (!on || client.level == null) {
                        return;
                    }
                    synchronized (packets) {
                        for (var e : client.level.entitiesForRendering()) {
                            if (e instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow && seen.add(e.getId())) {
                                Vec3 v = e.getDeltaMovement();
                                arrows.add(new double[]{tick, e.getId(), v.x, v.y, v.z});
                            }
                        }
                        for (int k = 0; k < I4_TARGETS.length; k++) {
                            boolean now = "emerald_block".equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                    .getKey(client.level.getBlockState(I4_TARGETS[k]).getBlock()).getPath());
                            if (now && !lit[k]) {
                                lights.add(new int[]{tick, k});
                            }
                            lit[k] = now;
                        }
                        tick++;
                    }
                });
            }
            synchronized (packets) {
                packets.clear();
                arrows.clear();
                seen.clear();
                lights.clear();
                java.util.Arrays.fill(lit, false);
                tick = 0;
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow) {
                        seen.add(e.getId());
                    }
                }
            }
            PacketTrace.tap = packet -> {
                if (!on) {
                    return;
                }
                float[] row = null;
                if (packet instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket use) {
                    row = new float[]{0, 0, dev.testkit.compat.McPackets.useItemYRot(use), dev.testkit.compat.McPackets.useItemXRot(use)};
                } else if (packet instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket act
                        && act.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
                    row = new float[]{0, 1, 0, 0};
                } else if (packet instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket move
                        && move.hasRotation()) {
                    row = new float[]{0, 2, move.getYRot(0f), move.getXRot(0f)};
                }
                if (row != null) {
                    synchronized (packets) {
                        row[0] = tick;
                        packets.add(row);
                    }
                }
            };
            on = true;
        }
    }

    /** The larger of the yaw (wrapped) and pitch differences, in degrees. */
    private static float angleBetween(float yaw1, float pitch1, float yaw2, float pitch2) {
        return Math.max(Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw1 - yaw2)), Math.abs(pitch1 - pitch2));
    }

    /** Vanilla's look vector for a yaw/pitch, in plain doubles. */
    private static Vec3 lookOf(float yaw, float pitch) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        return new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    /**
     * Mod branch i4-release-1022 (killer560, 2026-10-22: Auto i4 "often aims at a spot, does not shoot, and has to come
     * back to it about 2 seconds later"; he wants the arrow out of the bow before the camera turns to the next target).
     * The server here fires shortbows as Hypixel does ({@code dungeon.shortbow}: on the use, no draw, a 6-tick cooldown
     * that DROPS a use inside it - Hypixel's {@code ceil(10 / (1 + AS/100))} at 66 Attack Speed); 7 CPS with Rotation
     * Time 150 ms and Predictions on, so a mid-turn click routinely spends the cooldown the aimed click needs. Three
     * targets lit in turn. For every aimed shot (a run of uses at one of the mod's aim points) the client must have SEEN a
     * new arrow along that aim no later than the tick its movement packets first turn away (to anything but the held
     * camera view, for No Rotate's hand-back), and the bow's vanilla release ({@code player_action RELEASE_USE_ITEM})
     * must go out before that turn too. Proves it acted: aimed shots, arrows and cooldown drops all counted. GrimAC
     * silent is the session's verdict.
     */
    private static void arrowFirst(Session c, boolean rotate, String bowId, String weapon) throws Exception {
        boolean shortbow = "MACHINE_GUN_SHORTBOW".equals(weapon);
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(I4_CFG, "AutoSwapToBow", false).with(I4_CFG, "AutoMask", false)
                     .with(I4_CFG, "AutoI4Weapon", Mod.enumValue(Mod.ROOT + I4_CFG + "$Weapon", weapon))
                     .with(I4_CFG, "AutoI4Predictions", true).with(I4_CFG, "ShotAccuracyPercent", 100)
                     .with(I4_CFG, "AutoI4Rotate", rotate).with(I4_CFG, "AutoI4RotationTimeMs", 150)
                     .custom(() -> Mod.call(Mod.cfg(I4_CFG), "setDelayRange", 143, 143),
                             restoreCps(c))
                     .with(I4_CFG, "AutoI4Enabled", false)) {
            i4Platform(c, bowId);
            c.hx().call("dungeon.shortbow", "enabled", true, "cooldownTicks", 6);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.ctx().waitTicks(5);
            Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
            float[] view = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            // The mod's aim points (AutoI4Feature.aimPointFor): between columns for the Terminator, block centers for the
            // one-arrow shortbow; y 131 - 2 * row, z 50.
            double[] xs = shortbow ? new double[]{64.5, 66.5, 68.5} : new double[]{65.5, 67.5};
            List<float[]> aims = new java.util.ArrayList<>();
            for (double x : xs) {
                for (int row = 0; row < 3; row++) {
                    Vec3 d = new Vec3(x, 131 - 2.0 * row, 50).subtract(eye);
                    float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
                    float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
                    aims.add(new float[]{yaw, pitch});
                }
            }
            long since = c.hx().head();
            c.ctx().runOnClient(mc -> {
                PacketTrace.start();
                ArrowLog.start(mc);
            });
            c.onClient(mc -> {
                Mod.set(I4_CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            for (BlockPos t : I4_TARGETS) {
                c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " emerald_block");
                c.ctx().waitTicks(40);
                c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " blue_terracotta");
                c.ctx().waitTicks(5);
            }
            c.onClient(mc -> {
                Mod.set(I4_CFG, "setAutoI4Enabled", false);
                return null;
            });
            c.ctx().waitTicks(5);
            c.ctx().runOnClient(mc -> {
                ArrowLog.on = false;
                PacketTrace.tap = null;
                PacketTrace.stop();
            });
            List<float[]> packets;
            List<double[]> arrows;
            List<int[]> lights;
            synchronized (ArrowLog.packets) {
                packets = List.copyOf(ArrowLog.packets);
                arrows = List.copyOf(ArrowLog.arrows);
                lights = List.copyOf(ArrowLog.lights);
            }
            // The aim point each aim index stands for, to tell whether a shot covers a target that lit under it.
            List<Vec3> aimPoints = new java.util.ArrayList<>();
            for (double x : xs) {
                for (int row = 0; row < 3; row++) {
                    aimPoints.add(new Vec3(x, 131 - 2.0 * row, 50));
                }
            }
            int preempted = 0;
            int drops = c.hx().events(since, "shortbow.cooldown").size();
            int fired = c.hx().events(since, "shortbow.shot").size();
            // Aimed shots: runs of uses at one aim point (re-clicks of a held shot are the same run).
            int shots = 0;
            int retried = 0;
            int checked = 0;
            int uses = 0;
            int releases = 0;
            List<String> bad = new java.util.ArrayList<>();
            List<String> detail = new java.util.ArrayList<>();
            int lastAim = -1;
            for (int i = 0; i < packets.size(); i++) {
                float[] p = packets.get(i);
                if (p[1] == 1) {
                    releases++;
                }
                if (p[1] != 0) {
                    continue;
                }
                uses++;
                int aim = -1;
                for (int k = 0; k < aims.size(); k++) {
                    if (angleBetween(p[2], p[3], aims.get(k)[0], aims.get(k)[1]) < 0.3f) {
                        aim = k;
                    }
                }
                if (aim < 0) {
                    lastAim = -1; // a mid-turn click
                    continue;
                }
                if (aim == lastAim) {
                    retried++;
                    continue;
                }
                lastAim = aim;
                shots++;
                int u = (int) p[0];
                float ay = aims.get(aim)[0];
                float ap = aims.get(aim)[1];
                // The turn away: the first rotation packet after this use pointing neither at this aim nor (No Rotate's
                // hand-back) at the held view.
                int turn = -1;
                int release = -1;
                for (int j = i + 1; j < packets.size(); j++) {
                    float[] q = packets.get(j);
                    if (q[1] == 1 && release < 0) {
                        release = (int) q[0];
                    }
                    if (q[1] == 2 && angleBetween(q[2], q[3], ay, ap) > 0.5f
                            && (rotate || angleBetween(q[2], q[3], view[0], view[1]) > 0.5f)) {
                        turn = (int) q[0];
                        break;
                    }
                }
                int arrowAt = -1;
                Vec3 want = lookOf(ay, ap);
                for (double[] a : arrows) {
                    Vec3 v = new Vec3(a[2], a[3], a[4]);
                    if (a[0] >= u && v.lengthSqr() > 0.01
                            && Math.toDegrees(Math.acos(Math.min(1.0, v.normalize().dot(want)))) < 3.0) {
                        arrowAt = (int) a[0];
                        break;
                    }
                }
                detail.add(String.format(Locale.ROOT, "aim %d: use t%d release t%d arrow t%d turn t%d", aim, u, release,
                        arrowAt, turn));
                if (turn < 0) {
                    continue; // the last shot: nothing turned after it
                }
                // A newly lit target outranks a shot that does not cover it (the mod's retarget): that turn is the
                // rule, not the bug, so such a shot is counted apart instead of checked.
                Vec3 pt = aimPoints.get(aim);
                boolean lightUnder = false;
                for (int[] l : lights) {
                    BlockPos t = I4_TARGETS[l[1]];
                    boolean covers = Math.abs(pt.y - (t.getY() + 1)) < 0.01 && (shortbow ? Math.abs(pt.x - (t.getX() + 0.5)) < 0.01
                            : Math.abs(pt.x - (t.getX() + 0.5)) < 1.01);
                    if (l[0] > u && l[0] <= turn && !covers) {
                        lightUnder = true;
                    }
                }
                if (lightUnder && (arrowAt < 0 || arrowAt > turn)) {
                    preempted++;
                    continue;
                }
                checked++;
                if (arrowAt < 0 || arrowAt > turn) {
                    bad.add(String.format(Locale.ROOT, "aim %d used t%d, turned away t%d, arrow %s", aim, u, turn,
                            arrowAt < 0 ? "never" : "t" + arrowAt));
                }
                if (release < 0) { // the release goes the tick after the use, in that tick ahead of the turn's movement packet
                    bad.add(String.format(Locale.ROOT, "aim %d used t%d, turned away t%d, release %s", aim, u, turn,
                            release < 0 ? "never" : "t" + release));
                }
            }
            c.note(String.format(Locale.ROOT, "auto i4 %s %s: %d use_item (%d aimed shots, %d re-clicks), %d releases, "
                            + "server fired %d / dropped %d (cooldown), %d client arrows, %d shots checked, %d given up for a "
                            + "new light (lights %s)",
                    rotate ? "rotate" : "no rotate", weapon, uses, shots, retried, releases, fired, drops, arrows.size(),
                    checked, preempted, lights.stream().map(l -> "t" + l[0] + "#" + l[1]).toList()));
            c.note("shots: " + detail);
            c.note("uses (tick yaw/pitch): " + packets.stream().filter(p -> p[1] == 0)
                    .map(p -> String.format(Locale.ROOT, "t%d %.2f/%.2f", (int) p[0], p[2], p[3])).toList()
                    + "; aims " + aims.stream().map(a -> String.format(Locale.ROOT, "%.2f/%.2f", a[0], a[1])).toList());
            c.check(shots >= 3 && checked >= 2, "only " + shots + " aimed shots (" + checked + " followed by a turn) - "
                    + "nothing tested");
            c.check(fired > 0 && !arrows.isEmpty(), "the server fired " + fired + " shots, the client saw "
                    + arrows.size() + " arrows - nothing tested");
            c.check(bad.isEmpty(), "turned to the next target before the arrow (or the release) was out: " + bad);
            List<String> outside = PacketTrace.sentOutsideTick();
            c.check(outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
        } finally {
            i4Cleanup(c);
        }
    }

    // ---- 837 --------------------------------------------------------------------------------------------------------

    private static final String AD_CFG = "autodebuff.AutoDebuffConfig";
    private static final String WD_CFG = "witherdragons.WitherDragonsConfig";

    /**
     * Auto Debuff (hotbar-select-rest-1016): M7 P5 as the mod reads it - the M7 sidebar, him at y 30 with x, z >= 0, and
     * Hypixel's spawn burst (20 FLAME at y 19 over a statue, spread 2/3/2, speed 0) over Red and Orange, so both read as
     * spawning and a priority dragon is picked. Mage (tab list), Last Breath in slot 1 and the Ice Spray Wand in
     * slot 2 (by their Skyblock ids, on a stick and a blaze rod so the server can tell them apart), holding slot 0. Before
     * the spawn it must swap to Last Breath and fire it, then swap to the wand, jump, and spray on the spawn tick: the
     * server must see {@code held} 1 then 2, stick uses then a blaze-rod use; nothing may go out between a tick's
     * {@code client_tick_end} and the next tick; GrimAC silent (the session's verdict).
     */
    private static void autoDebuff(Session c, boolean dragons) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Auto Debuff");
            return;
        }
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AD_CFG, "OnMage", true).with(AD_CFG, "MeleeAfter", false)
                     .with(AD_CFG, "PingCompensation", false).with(AD_CFG, "ManualOffsetTicks", 0)
                     .with(AD_CFG, "StopLastBreathTicks", 10).with(AD_CFG, "JumpLeadTicks", 6)
                     .with(WD_CFG, "Enabled", dragons)
                     .with(WD_CFG, "RelicsEnabled", false)
                     .with("splittimers.SplitTimersConfig", "Enabled", false)
                     .with(AD_CFG, "Enabled", false)) {
            debuffArena(c, "Mage", 56, 30, 80);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.ctx().waitTicks(10);
            long mark = c.hx().head();
            c.ctx().runOnClient(mc -> PacketTrace.start());
            c.onClient(mc -> {
                // The case before leaves "already jumped and sprayed" for the same dragon; a real run clears it between spawns.
                Mod.staticCall("autodebuff.AutoDebuffFeature", "reset");
                Mod.set(AD_CFG, "setEnabled", true);
                return null;
            });
            // The spawn burst over Red's and Orange's statues.
            c.server().command("particle minecraft:flame 27.0 19.0 59.0 2 3 2 0 20 force @a");
            c.server().command("particle minecraft:flame 85.0 19.0 56.0 2 3 2 0 20 force @a");
            c.waitUntil("a priority dragon spawning", mc -> Mod.staticCall("witherdragons.WitherDragonsFeature",
                    "priorityDragon") != null, 60);
            boolean sprayed = false;
            String seen = "";
            for (int i = 0; i < 200 && !sprayed; i++) {
                c.ctx().waitTicks(1);
                String now = c.onClient(mc -> {
                    Object d = Mod.staticCall("witherdragons.WitherDragonsFeature", "priorityDragon");
                    return (d == null ? "none" : d + " " + Mod.call(d, "state")) + " p5=" + Mod.staticCall("witherdragons.P5State", "inP5")
                            + " y=" + String.format(Locale.ROOT, "%.1f", mc.player.getY()) + " hp=" + (int) mc.player.getHealth();
                });
                if (!now.equals(seen)) {
                    seen = now;
                    c.note("tick " + i + ": " + now);
                }
                sprayed = c.hx().events(mark, "use_item").stream()
                        .anyMatch(e -> "minecraft:blaze_rod".equals(e.get("item").getAsString()));
            }
            c.ctx().waitTicks(5);
            c.ctx().runOnClient(mc -> PacketTrace.stop());
            List<JsonObject> held = c.hx().events(mark, "held");
            List<JsonObject> uses = c.hx().events(mark, "use_item");
            List<Integer> slots = held.stream().map(e -> e.get("slot").getAsInt()).toList();
            long lastBreath = uses.stream().filter(e -> "minecraft:stick".equals(e.get("item").getAsString())).count();
            long sprays = uses.stream().filter(e -> "minecraft:blaze_rod".equals(e.get("item").getAsString())).count();
            c.note(String.format(Locale.ROOT, "auto debuff: held %s, %d Last Breath use(s), %d spray(s), %d use(s) in all",
                    slots, lastBreath, sprays, uses.size()));
            c.check(slots.indexOf(1) >= 0 && slots.lastIndexOf(2) > slots.indexOf(1),
                    "want the server told slot 1 (Last Breath) and then slot 2 (the wand), got " + slots);
            c.check(lastBreath >= 1, "Last Breath was never fired with it in the server's hand");
            c.check(sprays >= 1, "the wand was never used with it in the server's hand");
            c.check(uses.stream().noneMatch(e -> e.get("item").getAsString().isEmpty()),
                    "a use went out with an empty hand on the server (a swap arrived late): " + uses);
            c.check(PacketTrace.maxPerTick("set_carried_item") <= 1, "a slot went out twice in one tick (BadPacketsA)");
            List<String> outside = PacketTrace.sentOutsideTick();
            c.check(outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
        } finally {
            c.onClient(mc -> {
                PacketTrace.stop();
                Mod.set(AD_CFG, "setEnabled", false);
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.keyJump.setDown(false);
                return null;
            });
            debuffHome(c, 56, 30, 80);
        }
    }

    /** M7 P5 as the mod reads it, him as {@code cls} (tab list) in the middle of a 13 x 13 room with its floor's top at
     *  {@code y}, Last Breath in slot 1 and the Ice Spray Wand in slot 2. The test world is solid rock down here: without the
     *  room he suffocates and his jump has a ceiling. */
    static void debuffArena(Session c, String cls, int x, int y, int z) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(M7)");
        c.waitUntil("DungeonState M7", mc -> "M7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        HxKit.selfClass(c, cls);
        c.server().command("forceload add " + (x - 8) + " " + (z - 8) + " " + (x + 8) + " " + (z + 8));
        c.server().sync(20);
        c.server().command(debuffRoom(x, y, z) + "stone hollow");
        c.server().command("clear @a");
        c.server().command("effect give @a minecraft:resistance 120 4 true");
        c.server().command("effect give @a minecraft:instant_health 1 10 true");
        c.server().command("effect give @a minecraft:saturation 120 0 true");
        c.server().command("item replace entity @a hotbar.1 with stick[custom_data={id:\"LAST_BREATH\"}]");
        c.server().command("item replace entity @a hotbar.2 with blaze_rod[custom_data={id:\"ICE_SPRAY_WAND\"}]");
        HxKit.built(c);
        SameTickGapCases.onPlatform(c, x + 0.5, y, z + 0.5, new net.minecraft.core.BlockPos(x, y - 1, z));
        c.waitUntil("in P5 with Last Breath and the wand", mc -> mc.player.getInventory().getItem(1).is(net.minecraft.world.item.Items.STICK)
                && mc.player.getInventory().getItem(2).is(net.minecraft.world.item.Items.BLAZE_ROD)
                && (Boolean) Mod.staticCall("witherdragons.P5State", "inP5"), 200);
    }

    static void debuffHome(Session c, int x, int y, int z) {
        c.server().command("clear @a");
        c.server().command("effect clear @a");
        home(c);
        c.server().command(debuffRoom(x, y, z) + "stone");
        c.server().command("forceload remove " + (x - 8) + " " + (z - 8) + " " + (x + 8) + " " + (z + 8));
    }

    private static String debuffRoom(int x, int y, int z) {
        return "fill " + (x - 7) + " " + (y - 1) + " " + (z - 7) + " " + (x + 7) + " " + (y + 8) + " " + (z + 7) + " ";
    }

    static Runnable restoreCps(Session c) {
        int[] was = c.onClient(mc -> new int[]{(Integer) Mod.call(Mod.cfg(I4_CFG), "getDelayMin"),
                (Integer) Mod.call(Mod.cfg(I4_CFG), "getDelayMax")});
        return () -> Mod.call(Mod.cfg(I4_CFG), "setDelayRange", was[0], was[1]);
    }

    // ---- 835 --------------------------------------------------------------------------------------------------------

    private static void goldorRate(Session c) throws Exception {
        Object shoot = c.onClient(mc -> Mod.enumValue(Mod.ROOT + GT_CFG + "$ClickType", "USE"));
        int[] cpsWas = c.onClient(mc -> new int[]{(Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMin"),
                (Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMax")});
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).field(GT_CFG, "clickType", shoot)
                     .custom(() -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", 63, 63),
                             () -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", cpsWas[0], cpsWas[1]))
                     .with(GT_CFG, "AimDelayMs", 0).with(GT_CFG, "Enabled", false)) {
            // Something in the hand: Hypixel's Use mode is a Terminator shot, and an empty hand's use is not recorded.
            c.server().command("item replace entity @a hotbar.0 with stick");
            c.server().command("forceload add 34 42 46 56");
            c.server().sync(20);
            c.server().command("fill 34 148 42 46 150 56 stone");
            c.hx().call("dungeon.tp", "x", 40.5, "y", 151.0, "z", 47.7, "yaw", 0f, "pitch", -90f);
            c.waitUntil("the client to have the platform", mc -> mc.level.getBlockState(new BlockPos(40, 150, 47))
                    .is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.waitUntil("the player on the platform", mc -> mc.player.position().distanceTo(new Vec3(40.5, 151.0, 47.7))
                    < 0.1 && mc.player.onGround(), 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            c.server().command("kill @e[tag=pnggoldor]");
            c.server().command("summon wither 40.5 151 54.5 {Tags:[\"pnggoldor\"],NoAI:1b,Silent:1b,Invul:0,"
                    + "PersistenceRequired:1b,CustomName:\"Goldor\"}");
            AABB box = new AABB(30, 140, 40, 50, 170, 60);
            c.waitUntil("the client to have the wither", mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).size() == 1, 200);
            Vec3 at = c.onClient(mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).get(0)
                    .getBoundingBox().getCenter());
            TriggerTiming.look(c, at);
            c.ctx().waitTicks(3);
            long since = c.hx().head();
            c.onClient(mc -> {
                Mod.set(GT_CFG, "setEnabled", true);
                return null;
            });
            c.ctx().waitTicks(60);
            c.onClient(mc -> {
                Mod.set(GT_CFG, "setEnabled", false);
                return null;
            });
            List<JsonObject> shots = c.hx().events(since, "use_item");
            double rate = cps(shots);
            c.note(String.format(Locale.ROOT, "goldor use 16 CPS: %d use_item over ~60 ticks, %.1f CPS", shots.size(), rate));
            if (shots.isEmpty()) {
                c.note("goldor diag: " + c.onClient(mc -> "aimTarget " + Mod.field("goldor.GoldorTriggerbotFeature", "aimTargetId")
                        + ", due " + Mod.field("goldor.GoldorTriggerbotFeature", "nextClickDueTick") + ", tick "
                        + Mod.staticCall("util.ActionGate", "currentTick") + ", held " + mc.player.getMainHandItem()
                        + ", look " + mc.player.getYRot() + "/" + mc.player.getXRot()));
            }
            c.check(shots.size() >= 20, "only " + shots.size() + " shots in 60 ticks at 16 CPS");
            c.check(rate >= 13.0 && rate <= 19.0, String.format(Locale.ROOT,
                    "16 CPS came out at %.1f - the rate was not kept on the tick", rate));
        } finally {
            c.server().command("kill @e[tag=pnggoldor]");
            c.server().command("fill 34 148 42 46 150 56 air");
            c.server().command("forceload remove 34 42 46 56");
            c.server().command("clear @a");
            home(c);
        }
    }

    // ---- 835-witherbot-range ----------------------------------------------------------------------------------------

    /**
     * Wither Boss Triggerbot (doc-auto-1101): Attack mode, a real wither 22 blocks off, no P3 line. (a) All Wither Bosses
     * off: Goldor-only needs P3, so nothing goes out. (b) On, every class: the ranged click is the swing alone (punch
     * packets, no attack) at about the CPS band. (c) Only Mage selected while the class is unknown: nothing again.
     * GrimAC must stay clean throughout (session verdict).
     */
    private static void witherBotRange(Session c) throws Exception {
        Object attack = c.onClient(mc -> Mod.enumValue(Mod.ROOT + GT_CFG + "$ClickType", "ATTACK"));
        int[] cpsWas = c.onClient(mc -> new int[]{(Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMin"),
                (Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMax")});
        String[] classes = {"MAGE", "TANK", "HEALER", "ARCHER", "BERSERKER"};
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).field(GT_CFG, "clickType", attack)
                     .custom(() -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", 63, 63),
                             () -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", cpsWas[0], cpsWas[1]))
                     .with(GT_CFG, "AimDelayMs", 0).with(GT_CFG, "Enabled", false)
                     .custom(() -> bosses("GOLDOR"), () -> bosses("GOLDOR"))) {
            c.server().command("item replace entity @a hotbar.0 with stick");
            c.server().command("forceload add 34 42 46 76");
            c.server().sync(20);
            c.server().command("fill 34 167 42 46 169 56 stone");
            c.hx().call("dungeon.tp", "x", 40.5, "y", 170.0, "z", 47.7, "yaw", 0f, "pitch", 0f);
            c.waitUntil("the client to have the platform", mc -> mc.level.getBlockState(new BlockPos(40, 169, 47))
                    .is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.waitUntil("the player on the platform", mc -> mc.player.position().distanceTo(new Vec3(40.5, 170.0, 47.7))
                    < 0.1 && mc.player.onGround(), 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            // Maxor's opening line puts the F7 boss on (DungeonState's real-line boss start), with no P3 line after it
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.waitUntil("the F7 boss (Maxor's line)", mc -> Boolean.TRUE.equals(Mod.staticCall("livemap.LiveMapFeature", "isInBoss")), 100);
            c.server().command("kill @e[tag=pngwbot]");
            c.server().command("summon wither 40.5 170 70.5 {Tags:[\"pngwbot\"],NoAI:1b,NoGravity:1b,Silent:1b,Invul:0,"
                    + "PersistenceRequired:1b,CustomName:\"Maxor\"}");
            AABB box = new AABB(30, 160, 60, 50, 190, 80);
            c.waitUntil("the client to have the wither", mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).size() == 1, 200);
            Vec3 at = c.onClient(mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).get(0)
                    .getBoundingBox().getCenter());
            double dist = c.onClient(mc -> mc.player.getEyePosition().distanceTo(at));
            TriggerTiming.look(c, at);
            c.ctx().waitTicks(3);
            c.note(String.format(Locale.ROOT, "wither %.1f blocks from the eyes", dist));
            c.check(dist > 15, "the wither is not out of melee reach: " + dist);

            int[] a = clicksOver(c, 30);
            c.note("(a) only Goldor selected, a wither in Storm's arena: attacks " + a[0] + ", swings " + a[1]);
            c.check(a[0] + a[1] == 0, "Goldor-only clicked another boss: " + a[0] + " attacks, " + a[1] + " swings");

            c.onClient(mc -> {
                bosses("MAXOR", "STORM", "GOLDOR", "NECRON");
                return null;
            });
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.start();
                return null;
            });
            int[] b = clicksOver(c, 60);
            int punches = c.onClient(mc -> dev.testkit.harness.PacketTrace.sent(dev.testkit.compat.McPackets.swingId()));
            int attacks = c.onClient(mc -> dev.testkit.harness.PacketTrace.sent("attack"));
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.stop();
                return null;
            });
            c.note("(b) every boss selected: mod attacks " + b[0] + ", swings " + b[1] + "; sent " + punches + " "
                    + dev.testkit.compat.McPackets.swingId() + ", " + attacks + " attack");
            c.check(b[0] == 0 && attacks == 0, "attacked a wither 22 blocks away: " + b[0] + "/" + attacks);
            c.check(b[1] >= 30 && punches >= 30, "only " + b[1] + " ranged swings (" + punches + " sent) in 60 ticks at 16 CPS");

            c.onClient(mc -> {
                for (String n : classes) {
                    Mod.call(Mod.cfg(GT_CFG), "setClassEnabled",
                            Mod.enumValue(Mod.ROOT + "dungeonclass.DungeonClass", n), "MAGE".equals(n));
                }
                return null;
            });
            int[] d = clicksOver(c, 30);
            c.note("(c) only Mage selected, class unknown: attacks " + d[0] + ", swings " + d[1]);
            c.check(d[0] + d[1] == 0, "clicked with only Mage selected and no class known: " + d[0] + "/" + d[1]);
        } finally {
            c.onClient(mc -> {
                Mod.set(GT_CFG, "setEnabled", false);
                bosses("GOLDOR");
                for (String n : classes) {
                    Mod.call(Mod.cfg(GT_CFG), "setClassEnabled",
                            Mod.enumValue(Mod.ROOT + "dungeonclass.DungeonClass", n), true);
                }
                return null;
            });
            c.server().command("kill @e[tag=pngwbot]");
            c.server().command("fill 34 167 42 46 169 56 air");
            c.server().command("forceload remove 34 42 46 76");
            c.server().command("clear @a");
            home(c);
        }
    }

    // ---- 1113-witherpick ----------------------------------------------------------------------------------------------


    /** Exactly these bosses on (client thread). */
    private static void bosses(String... on) {
        String[] all = {"MAXOR", "STORM", "GOLDOR", "NECRON"};
        for (int i = 0; i < all.length; i++) {
            Mod.call(Mod.cfg(GT_CFG), "setHitAt", i, java.util.Arrays.asList(on).contains(all[i]));
        }
    }

    /** {mine attacks, mine swings, wire swings, wire attacks} over a window with the triggerbot on. */
    private static int[] wireClicks(Session c, int ticks) {
        c.onClient(mc -> {
            dev.testkit.harness.PacketTrace.start();
            return null;
        });
        int[] m = clicksOver(c, ticks);
        int punches = c.onClient(mc -> dev.testkit.harness.PacketTrace.sent(dev.testkit.compat.McPackets.swingId()));
        int attacks = c.onClient(mc -> dev.testkit.harness.PacketTrace.sent("attack"));
        c.onClient(mc -> {
            dev.testkit.harness.PacketTrace.stop();
            return null;
        });
        return new int[]{m[0], m[1], punches, attacks};
    }

    /**
     * Wither Boss Triggerbot boss selection (witherpick-1113): a real wither at Storm's height, 22 blocks off, Maxor's
     * line heard (phase P1). (a) Only Goldor selected: the Storm wither is never clicked. (b) Storm selected: ranged swings
     * go out on the wire (so the feature acted). (c) Storm off again: nothing. (d) Storm on but the chat has moved on to
     * Goldor's phase (Storm's fight is over): nothing, and clicks come back once a Maxor line restarts the fight (so the
     * phase was the only thing holding it). (e) Storm on, the wither killed while the bot runs: once it is dying (health 0,
     * death animation) not one more click goes out while it is still standing there.
     */
    private static void witherPick(Session c) throws Exception {
        Object attack = c.onClient(mc -> Mod.enumValue(Mod.ROOT + GT_CFG + "$ClickType", "ATTACK"));
        int[] cpsWas = c.onClient(mc -> new int[]{(Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMin"),
                (Integer) Mod.call(Mod.cfg(GT_CFG), "getDelayMax")});
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).field(GT_CFG, "clickType", attack)
                     .custom(() -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", 63, 63),
                             () -> Mod.call(Mod.cfg(GT_CFG), "setDelayRange", cpsWas[0], cpsWas[1]))
                     .with(GT_CFG, "AimDelayMs", 0).with(GT_CFG, "Enabled", false)
                     .custom(() -> bosses("GOLDOR"), () -> bosses("GOLDOR"))) {
            c.server().command("item replace entity @a hotbar.0 with stick");
            c.server().command("forceload add 34 42 46 76");
            c.server().sync(20);
            c.server().command("fill 34 167 42 46 169 56 stone");
            c.hx().call("dungeon.tp", "x", 40.5, "y", 170.0, "z", 47.7, "yaw", 0f, "pitch", 0f);
            c.waitUntil("the client to have the platform", mc -> mc.level.getBlockState(new BlockPos(40, 169, 47))
                    .is(net.minecraft.world.level.block.Blocks.STONE), 200);
            c.waitUntil("the player on the platform", mc -> mc.player.position().distanceTo(new Vec3(40.5, 170.0, 47.7))
                    < 0.1 && mc.player.onGround(), 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.waitUntil("the F7 boss (Maxor's line)", mc -> Boolean.TRUE.equals(Mod.staticCall("livemap.LiveMapFeature", "isInBoss")), 100);
            c.server().command("kill @e[tag=pngwpick]");
            c.server().command("summon wither 40.5 170 70.5 {Tags:[\"pngwpick\"],NoAI:1b,NoGravity:1b,Silent:1b,Invul:0,"
                    + "PersistenceRequired:1b,CustomName:\"Storm\"}");
            AABB box = new AABB(30, 160, 60, 50, 190, 80);
            c.waitUntil("the client to have the wither", mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).size() == 1, 200);
            Vec3 at = c.onClient(mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box, e -> e.isAlive()).get(0)
                    .getBoundingBox().getCenter());
            TriggerTiming.look(c, at);
            c.ctx().waitTicks(3);

            int[] a = wireClicks(c, 40);
            c.note("(a) only Goldor selected, Storm's wither aimed: mine " + a[0] + "/" + a[1] + ", wire " + a[2] + " swings " + a[3] + " attacks");
            c.check(a[0] + a[1] + a[2] + a[3] == 0, "clicked an unselected boss: " + java.util.Arrays.toString(a));

            c.onClient(mc -> {
                bosses("STORM");
                return null;
            });
            int[] b = wireClicks(c, 60);
            c.note("(b) Storm selected: mine " + b[0] + "/" + b[1] + ", wire " + b[2] + " swings " + b[3] + " attacks");
            c.check(b[1] >= 30 && b[2] >= 30 && b[3] == 0, "the selected boss was not swung at: " + java.util.Arrays.toString(b));

            c.onClient(mc -> {
                bosses("MAXOR", "GOLDOR", "NECRON");
                return null;
            });
            int[] cc = wireClicks(c, 40);
            c.note("(c) Storm off again: mine " + cc[0] + "/" + cc[1] + ", wire " + cc[2] + "/" + cc[3]);
            c.check(cc[0] + cc[1] + cc[2] + cc[3] == 0, "clicked Storm after it was switched off: " + java.util.Arrays.toString(cc));

            c.onClient(mc -> {
                bosses("STORM");
                return null;
            });
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            int[] d = wireClicks(c, 40);
            c.note("(d) Storm on, fight moved on to P3: mine " + d[0] + "/" + d[1] + ", wire " + d[2] + "/" + d[3]);
            c.check(d[0] + d[1] + d[2] + d[3] == 0, "clicked a boss whose phase is over: " + java.util.Arrays.toString(d));
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.waitUntil("Floor7Tracker phase P1",
                    mc -> "P1".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            int[] d2 = wireClicks(c, 40);
            c.check(d2[1] >= 15 && d2[2] >= 15, "no clicks once the phase is back: " + java.util.Arrays.toString(d2));

            // (e) kill it while the bot runs
            int[] before = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
            c.onClient(mc -> {
                Mod.set(GT_CFG, "setEnabled", true);
                return null;
            });
            c.ctx().waitTicks(15);
            int[] live = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
            c.check(live[1] - before[1] >= 5, "bot not clicking the live boss before the kill: " + (live[1] - before[1]));
            c.server().command("kill @e[tag=pngwpick]");
            c.waitUntil("the client to see the wither dying", mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box).stream().anyMatch(e -> e.isDeadOrDying()), 100);
            int[] s1 = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.start();
                return null;
            });
            c.ctx().waitTicks(8);
            int[] s2 = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
            int wire = c.onClient(mc -> dev.testkit.harness.PacketTrace.sent(dev.testkit.compat.McPackets.swingId())
                    + dev.testkit.harness.PacketTrace.sent("attack"));
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.stop();
                return null;
            });
            int standing = c.onClient(mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class, box).size());
            c.note("(e) dying boss, " + standing + " still in the world: mine +" + (s2[0] + s2[1] + s2[2] - s1[0] - s1[1] - s1[2])
                    + ", wire " + wire);
            c.check(standing > 0, "the dying wither was already gone, so the check proves nothing");
            c.check(s2[0] + s2[1] + s2[2] == s1[0] + s1[1] + s1[2] && wire == 0,
                    "clicked a dying boss: mine +" + (s2[1] - s1[1]) + ", wire " + wire);
        } finally {
            c.onClient(mc -> {
                Mod.set(GT_CFG, "setEnabled", false);
                return null;
            });
            c.server().command("kill @e[tag=pngwpick]");
            c.server().command("fill 34 167 42 46 169 56 air");
            c.server().command("forceload remove 34 42 46 76");
            c.server().command("clear @a");
            home(c);
        }
    }

    /** Turns the triggerbot on for {@code ticks}, then off; the mod's own {attacks, swings} delta over that window. */
    private static int[] clicksOver(Session c, int ticks) {
        int[] before = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
        c.onClient(mc -> {
            Mod.set(GT_CFG, "setEnabled", true);
            return null;
        });
        c.ctx().waitTicks(ticks);
        c.onClient(mc -> {
            Mod.set(GT_CFG, "setEnabled", false);
            return null;
        });
        int[] after = c.onClient(mc -> (int[]) Mod.staticCall("goldor.GoldorTriggerbotFeature", "clickCounts"));
        return new int[]{after[0] - before[0], after[1] - before[1]};
    }

    // ---- 835-thorn-triggerbot (doc-auto-1101) ------------------------------------------------------------------------

    static final String THORN_CFG = "thorn.ThornConfig";
    static final String TRIBAL = "minecraft:iron_sword[custom_data={id:\"TRIBAL_SPEAR\"},"
            + "custom_name={text:\"Tribal Spear\",color:\"blue\",italic:false}]";

    /**
     * Thorn Triggerbot: F4 Thorn fight (sidebar F4 + a "[BOSS] Thorn:" line), Thorn a NoAI ghast 14 blocks off, a NoAI bat
     * straight between. With the Tribal Spear held and the crosshair on Thorn it holds right click (use_item reaches the
     * server) and the bat does not stop it; looking away lets go; a stick in hand never holds. GrimAC clean (session).
     */
    private static void thornTriggerbot(Session c) throws Exception {
        try (HxKit.Settings off = gateOff(c);
             HxKit.Settings ip = hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(THORN_CFG, "TriggerbotAimed", true)
                     .custom(() -> Mod.set(THORN_CFG, "setTriggerbot", false), () -> Mod.set(THORN_CFG, "setTriggerbot", false))) {
            c.server().command("item replace entity @a hotbar.0 with " + TRIBAL);
            c.server().command("item replace entity @a hotbar.1 with stick");
            c.server().command("forceload add 34 42 46 76");
            c.server().sync(20);
            c.server().command("fill 34 167 42 46 169 56 stone");
            c.hx().call("dungeon.tp", "x", 40.5, "y", 170.0, "z", 47.7, "yaw", 0f, "pitch", 0f);
            c.waitUntil("the player on the platform", mc -> mc.player.position().distanceTo(new Vec3(40.5, 170.0, 47.7))
                    < 0.1 && mc.player.onGround(), 200);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F4)");
            c.waitUntil("DungeonState F4", mc -> "F4".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.hx().chat("[BOSS] Thorn: Welcome Adventurers! I am Thorn, the Spirit! And host of the Vegan Trials!");
            c.waitUntil("in the Thorn fight", mc -> Boolean.TRUE.equals(Mod.staticCall("thorn.ThornFeature", "inThornBoss")), 100);
            c.server().command("kill @e[tag=pngthorn]");
            c.server().command("summon ghast 40.5 169 62 {Tags:[\"pngthorn\"],NoAI:1b,NoGravity:1b,Silent:1b,"
                    + "PersistenceRequired:1b,CustomName:\"Thorn\"}");
            c.server().command("summon bat 40.5 171.2 54 {Tags:[\"pngthorn\"],NoAI:1b,NoGravity:1b,Silent:1b,PersistenceRequired:1b}");
            AABB box = new AABB(30, 160, 50, 50, 190, 80);
            c.waitUntil("the client to have Thorn and the bat", mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.monster.Ghast.class, box, e -> e.isAlive()).size() == 1
                    && mc.level.getEntitiesOfClass(net.minecraft.world.entity.ambient.Bat.class, box, e -> e.isAlive()).size() == 1, 200);
            Vec3 at = c.onClient(mc -> mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.monster.Ghast.class, box, e -> e.isAlive()).get(0).getBoundingBox().getCenter());
            TriggerTiming.look(c, at);
            c.ctx().waitTicks(3);
            boolean batInLine = c.onClient(mc -> {
                Vec3 eye = mc.player.getEyePosition();
                Vec3 end = eye.add(mc.player.getViewVector(1f).scale(30));
                return mc.level.getEntitiesOfClass(net.minecraft.world.entity.ambient.Bat.class, box, e -> e.isAlive())
                        .get(0).getBoundingBox().inflate(0.3).clip(eye, end).isPresent();
            });
            c.note("the bat is " + (batInLine ? "" : "NOT ") + "on the crosshair line");
            long since = c.hx().head();
            c.onClient(mc -> {
                Mod.set(THORN_CFG, "setTriggerbot", true);
                return null;
            });
            c.ctx().waitTicks(40);
            boolean holding = c.onClient(mc -> (Boolean) Mod.staticCall("thorn.ThornTriggerbot", "isHolding"));
            int uses = c.hx().events(since, "use_item").size();
            c.note("spear on Thorn, bat between: holding " + holding + ", use_item " + uses + " in 40 ticks");
            c.check(holding, "not holding right click with the Tribal Spear on Thorn (bat in between)");
            c.check(uses >= 5, "only " + uses + " spear throws reached the server in 40 ticks");
            // look away: it lets go
            c.onClient(mc -> {
                mc.player.setYRot(mc.player.getYRot() + 120f);
                return null;
            });
            c.ctx().waitTicks(5);
            boolean away = c.onClient(mc -> (Boolean) Mod.staticCall("thorn.ThornTriggerbot", "isHolding")
                    || mc.options.keyUse.isDown());
            c.check(!away, "still holding right click looking away from Thorn");
            // a stick: never holds
            TriggerTiming.look(c, at);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(1);
                return null;
            });
            c.ctx().waitTicks(10);
            boolean stick = c.onClient(mc -> (Boolean) Mod.staticCall("thorn.ThornTriggerbot", "isHolding"));
            c.check(!stick, "held right click with a stick");
            c.note("looking away: released; stick on Thorn: not holding");
        } finally {
            c.onClient(mc -> {
                Mod.set(THORN_CFG, "setTriggerbot", false);
                mc.options.keyUse.setDown(false);
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.server().command("kill @e[tag=pngthorn]");
            c.server().command("fill 34 167 42 46 169 56 air");
            c.server().command("forceload remove 34 42 46 76");
            c.server().command("clear @a");
            home(c);
        }
    }
}
