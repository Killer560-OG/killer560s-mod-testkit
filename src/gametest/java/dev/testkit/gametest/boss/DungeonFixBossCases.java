package dev.testkit.gametest.boss;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * killer560, 2026-10-08: "All terminal solvers and auto terminal is broken, probably because they changed all boss
 * dialogue." Phase detection, which Terminal Aura, AP3 and Fast Leap's P3 parts wait on (mod branch dungeon-fixes):
 * <ul>
 *   <li>556: F7 sidebar, Maxor's and Storm's lines heard in the P2 band (chat phase P2, and it stays P2 there), Storm's
 *       death line, then on the P3 terminal pillar with NO Goldor line: the position fallback must start P3 about 100
 *       ticks later (after Goldor's line was due). On the cheat jar Terminal Aura then opens the
 *       terminal by itself and the Terminal Solver reads the "Click in order!" board it opened (detected, highlights =
 *       the server's order); on the legit jar the solver is checked on the same board opened by hand.</li>
 *   <li>1210: his 2026-12-10 11:56 run: down at the S3 devices for all of Storm's fight, the phase stays P2 (Predev
 *       leap spot live, Leave Last Arrow still before S3) until Goldor's line.</li>
 *   <li>557: M7, P4: "[BOSS] The Wither King: You... again?" starts P5 (quoi 8562102f / Odin 1cf58050 moved to it once
 *       Necron's line stopped being a reliable P5 start); a player typing "[BOSS] The Wither King: x" in party chat does
 *       not.</li>
 * </ul>
 */
final class DungeonFixBossCases {

    static final String TRACKER = TerminalAuraCases.TRACKER;
    static final String SOLVER = "terminals.TerminalSolverFeature";
    static final String SOLVER_CFG = "terminals.TerminalSolverConfig";

    private DungeonFixBossCases() {
    }

    static void register(Session s) {
        s.test("556-boss-p3-fallback", DungeonFixBossCases::p3Fallback);
        s.test("557-boss-p5-wither-king", DungeonFixBossCases::p5WitherKing);
        s.test("1210-boss-p3-early", DungeonFixBossCases::p3Early);
    }

    static String phase(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.staticCall(TRACKER, "getPhase")));
    }

    /** A 3x3 stone floor with its top at y, centered on block x/z. */
    static void floor(Session c, int x, int y, int z) {
        JsonArray blocks = new JsonArray();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                blocks.add((x + dx) + " " + (y - 1) + " " + (z + dz) + " minecraft:stone");
            }
        }
        JsonObject a = new JsonObject();
        a.add("blocks", blocks);
        c.hx().call("dungeon.blocks", a);
    }

    static void p3Early(Session c) throws Exception {
        try {
            // A new world: an earlier case's P3 section must not carry in.
            c.onClient(mc -> Mod.staticCall(TRACKER, "onWorldChange"));
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            floor(c, 70, 180, 70);
            TerminalAuraCases.tp(c, 70.5, 180, 70.5, 0f);
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.hx().chat("[BOSS] Storm: Pathetic Maxor, just like expected.");
            c.waitUntil("Floor7Tracker phase P2", mc -> "P2".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase"))), 100);
            // Down to the S3 devices, Storm still talking.
            floor(c, 2, 120, 77);
            TerminalAuraCases.tp(c, 2.5, 120, 77.5, 90f);
            for (String line : new String[]{"Don't boast about beating this simple-minded Wither.",
                    "My abilities are unparalleled, in many ways I am the last bastion.",
                    "The memory of your death will be your fondest, focus up!",
                    "The power of lightning is quite phenomenal. A single strike can vaporize a person whole.",
                    "I'd be happy to show you what that's like!", "ENERGY HEED MY CALL!",
                    "Not just your land, but every kingdom will soon be ruled by our army of undead!", "Oof",
                    "This factory is too small for me!", "Ouch, that hurt!"}) {
                c.hx().chat("[BOSS] Storm: " + line);
                c.ctx().waitTicks(15);
                stillStorm(c, "after Storm's \"" + line + "\"");
            }
            c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
            c.ctx().waitTicks(40);
            stillStorm(c, "40 ticks after Storm's death line");
            c.hx().chat("[BOSS] Storm: At least my son died by your hands.");
            c.ctx().waitTicks(20);
            stillStorm(c, "60 ticks after Storm's death line");
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3 on Goldor's line", mc -> "P3".equals(String.valueOf(
                    Mod.staticCall(TRACKER, "getPhase"))), 100);
            String stage = c.onClient(mc -> String.valueOf(Mod.staticCall(TRACKER, "getStage")));
            c.check("S1".equals(stage), "Goldor's line opened P3 at " + stage);
            c.note("Goldor's line -> P3 " + stage);
        } finally {
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void stillStorm(Session c, String when) {
        String got = c.onClient(mc -> Mod.staticCall(TRACKER, "getPhase") + " " + Mod.staticCall(TRACKER, "getStage")
                + " at=" + Mod.staticCall(TRACKER, "getStageAt")
                + " predev=" + Mod.staticCall("fastleap.FastLeapFeature", "isInPredev")
                + " beforeP3=" + Mod.staticCall("arrowalign.ArrowAlignFeature", "beforeP3"));
        c.note(when + ": " + got);
        c.check("P2 UNKNOWN at=S3 predev=true beforeP3=true".equals(got), when + " in S3: " + got);
    }

    static void p3Fallback(Session c) throws Exception {
        int X = TerminalAuraCases.X;
        int Z = TerminalAuraCases.Z;
        int G = TerminalAuraCases.G;
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            // P2 band (y 155-210): Maxor's and Storm's lines heard here.
            floor(c, 70, 180, 70);
            TerminalAuraCases.tp(c, 70.5, 180, 70.5, 0f);
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.hx().chat("[BOSS] Storm: Pathetic Maxor, just like expected.");
            c.waitUntil("Floor7Tracker phase P2", mc -> "P2".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase"))), 100);
            c.ctx().waitTicks(40);
            String inP2 = phase(c);
            c.note("after Maxor + Storm and 40 ticks in the P2 band: phase " + inP2);
            c.check("P2".equals(inP2), "standing in the P2 band changed the phase to " + inP2);

            // Storm dies; the P3 pillar, no Goldor line.
            c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
            c.hx().call("boss.term.build", "x", X, "z", Z, "groundY", G);
            TerminalAuraCases.tp(c, X - 1.5, G + 3, Z + 0.5, -90f);
            // The fallback counts client ticks; game time follows the server's clock and races ahead of a loaded client.
            int took = 0;
            while (!"P3".equals(phase(c))) {
                c.check(++took <= 200, "Floor7Tracker never inferred P3 without Goldor's line in 200 client ticks");
                c.ctx().waitTick();
            }
            String stage = c.onClient(mc -> String.valueOf(Mod.staticCall(TRACKER, "getStage")));
            c.note("on the P3 pillar with no Goldor line: phase P3 after " + took + " tick(s), stage " + stage);
            c.check(took >= 70 && took <= 140, "P3 took " + took + " ticks, wanted about 100");

            JsonObject st = c.hx().call("boss.term.spawn").getAsJsonObject();
            int standId = st.get("standId").getAsInt();
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            undo.add(c.onClient(mc -> Mod.with(SOLVER_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(SOLVER_CFG, "AutoTerminalsEnabled", false)));
            if (Mod.isCheat()) {
                String cfg = TerminalAuraCases.CONFIG;
                undo.add(c.onClient(mc -> Mod.with(cfg, "Range", 3.0)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "DelayMs", 750)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "GroundOnly", false)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "LeapDelayEnabled", false)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "PauseOnMovementKeys", false)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "FovDegrees", 360)));
                undo.add(c.onClient(mc -> Mod.with(cfg, "Enabled", true)));
                int before = c.events("term.interact").size();
                c.waitUntil("Terminal Aura's click reaching the server (phase " + phase(c) + ")",
                        mc -> c.events("term.interact").size() > before, 100);
                List<JsonObject> ev = c.events("term.interact");
                c.note("Terminal Aura clicked: " + ev.get(ev.size() - 1));
                c.check(ev.get(ev.size() - 1).get("opened").getAsBoolean(), "the aura's click did not open the terminal");
                c.onClient(mc -> {
                    Mod.set(cfg, "setEnabled", false);
                    return null;
                });
            } else {
                // Legit: open it by hand, a real interact on the stand.
                c.onClient(mc -> {
                    var stand = mc.level.getEntity(standId);
                    var eye = mc.player.getEyePosition();
                    var hit = stand.getBoundingBox().inflate(0.1).clip(eye, eye.add(mc.player.getViewVector(1f).scale(5)))
                            .orElse(stand.getBoundingBox().getCenter());
                    mc.gameMode.interact(mc.player, stand, new net.minecraft.world.phys.EntityHitResult(stand, hit),
                            net.minecraft.world.InteractionHand.MAIN_HAND);
                    return null;
                });
            }
            c.waitUntil("the terminal screen", mc -> dev.testkit.compat.McCompat.screen(mc) != null, 60);
            c.waitUntil("the solver to track NUMBERS", mc -> "NUMBERS".equals(String.valueOf(Mod.field(SOLVER, "currentType"))), 60);
            c.waitUntil("the solver to highlight the board", mc -> !((Map<?, ?>) Mod.field(SOLVER, "currentHighlights")).isEmpty(), 60);
            JsonObject board = c.hx().call("menu.terminal.state").getAsJsonObject();
            List<Integer> order = new ArrayList<>();
            board.getAsJsonArray("remaining").forEach(e -> order.add(e.getAsInt()));
            List<Integer> shown = c.onClient(mc -> {
                List<Integer> out = new ArrayList<>();
                ((Map<?, ?>) Mod.field(SOLVER, "currentHighlights")).keySet().forEach(k -> out.add((Integer) k));
                return out;
            });
            c.note("solver on the opened '" + board.get("title").getAsString() + "': highlights " + shown + ", server order "
                    + order);
            c.check(shown.size() >= 2 && order.size() >= 2 && shown.get(0).equals(order.get(0)) && shown.get(1).equals(order.get(1)),
                    "the solver's first two highlights " + shown + " are not the server's order " + order);
        } finally {
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[dungeon-fixes] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("boss.term.clear");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    static void p5WitherKing(Session c) throws Exception {
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(M7)");
            c.waitUntil("DungeonState M7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            // P4 band (y 45-100), inside the boss x/z.
            floor(c, 70, 80, 70);
            TerminalAuraCases.tp(c, 70.5, 80, 70.5, 0f);
            c.hx().chat("[BOSS] Necron: Finally, I heard so much about you. The Eye likes you very much.");
            c.waitUntil("Floor7Tracker phase P4", mc -> "P4".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase"))), 100);
            // A player's line in party chat must not move the phase.
            c.hx().chat("Party > [MVP+] Bob: [BOSS] The Wither King: You... again?");
            c.ctx().waitTicks(10);
            String afterForged = phase(c);
            c.note("after a party line quoting the Wither King: phase " + afterForged);
            c.check("P4".equals(afterForged), "a party chat line moved the phase to " + afterForged);
            c.hx().chat("[BOSS] The Wither King: You... again?");
            c.waitUntil("Floor7Tracker phase P5 on the Wither King's line", mc -> "P5".equals(String.valueOf(
                    Mod.staticCall(TRACKER, "getPhase"))), 100);
            c.note("[BOSS] The Wither King: You... again? -> phase P5");
        } finally {
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
