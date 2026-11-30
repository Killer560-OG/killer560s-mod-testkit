package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1129-sim-hidelow (mod ac-hide-low-1129, killer560 2026-11-29: "if it gets to low health then it will go to green room and
 * hype and wait tilll it gets more health ... wait till it is to a slider percent of their health"). Dungeons Autopilot on
 * SimEntranceExit1126Tests' seeded floor with Hide When Low ON (Hide Below 30%, Wait Until 80%) and natural regeneration
 * OFF, so only the feature's own Wither Impacts heal him. Two seconds after Auto Secret starts, the sim server drops his health to 20%.
 * Pass: the Autopilot hid ({@code HideWhenLow.hides} rose) in the Entrance or a cleared room, cast Wither Impact straight
 * down while waiting (the log line and {@code casts} rose), went on at 80% or more ({@code resumes} rose, its health read
 * back from {@code lastResume}) and Auto Secret moved on again afterwards (he travelled 5+ blocks or the floor ended). An
 * origin jar has no HideWhenLow class: FAIL. Legit jar: Auto Clear refuses to start.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimHideLow1129Tests implements FabricClientGameTest {

    private static final String CASE = "1129-sim-hidelow";
    private static final String HIDE = "com.killer560.hub.autosecret.HideWhenLow";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final int START_TICKS = 20 * 60;
    private static final int HIDE_TICKS = 20 * 90;
    private static final int AFTER_TICKS = 20 * 40;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            boolean busy = ctx.computeOnClient(mc -> {
                ModUnderTest.staticCall(AUTO, "start");
                return (Boolean) ModUnderTest.staticCall(AUTO, "isBusy");
            });
            finish(busy ? "legit jar: Auto Clear started" : null, "legit jar: Auto Clear is cheat-only and did not start");
            return;
        }
        try {
            Class.forName(HIDE);
        } catch (ClassNotFoundException e) {
            finish("no " + HIDE + " in this jar: the Autopilot has no Hide When Low", "");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        try {
            run(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            finish("threw " + t, "");
        }
    }

    private static void run(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            Object cfg = ModUnderTest.config(AC_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            Object w = ModUnderTest.enumValue(AC_CONFIG + "$Weapon", "HYPERION");
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{w.getClass()}, new Object[]{w});
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setHideWhenLow", true);
            ModUnderTest.set(as, "setHideBelowPercent", 30);
            ModUnderTest.set(as, "setHideUntilPercent", 80);
        });
        List<String> problems = new ArrayList<>();
        int hides0 = count(ctx, "hides");
        int casts0 = count(ctx, "casts");
        int resumes0 = count(ctx, "resumes");
        String room = "";
        String resume = "";
        String detail = "";
        long mark = 0;
        try {
            if (SimEntranceExit1126Tests.stage(ctx, SimEntranceExit1126Tests.SEED + 1, problems) == null) {
                finish(String.join("; ", problems), "floor not staged");
                return;
            }
            regen(ctx, false);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> SimEntranceExit1126Tests.setTicksLeft(1));
            int t = 0;
            while (t < START_TICKS && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                ctx.waitTicks(10);
                t += 10;
            }
            if (t >= START_TICKS) {
                problems.add("Auto Secret never started within " + START_TICKS / 20 + " s of GO");
                return;
            }
            ctx.waitTicks(40);   // early: on this seed Auto Secret reaches the blood door and stops about 15 s in
            mark = LogTap.mark();
            String hurt = server(ctx, "hurt");
            println("dropped his health on the sim server: " + hurt);
            t = 0;
            while (t < HIDE_TICKS && count(ctx, "resumes") == resumes0) {
                ctx.waitTicks(10);
                t += 10;
            }
            room = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(HIDE, "lastRoom")));
            resume = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(HIDE, "lastResume")));
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            double moved = 0;
            boolean running = true;
            for (int i = 0; i < AFTER_TICKS / 10 && moved < 5 && running; i++) {
                ctx.waitTicks(10);
                moved = ctx.computeOnClient(mc -> mc.player.position().distanceTo(at));
                running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
            }
            detail = "hid in " + room + ", went on at " + resume + ", moved " + String.format("%.1f", moved)
                    + " block(s) after, Auto Secret " + (running ? "running" : "ended") + ", state "
                    + ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(HIDE, "state")));
            if (moved < 5 && running) {
                problems.add("Auto Secret did not move on after the hide ended (" + String.format("%.1f", moved)
                        + " blocks in " + AFTER_TICKS / 20 + " s)");
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(AUTO, "cancel");
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setHideWhenLow", false);
            });
            regen(ctx, true);
            SimEntranceExit1126Tests.leave(ctx);
        }
        int hides = count(ctx, "hides") - hides0;
        int casts = count(ctx, "casts") - casts0;
        int resumes = count(ctx, "resumes") - resumes0;
        List<String> lines = LogTap.since(mark);
        long castLines = lines.stream().filter(l -> l.contains("[HideWhenLow] Wither Impact straight down")).count();
        if (hides < 1) {
            problems.add("the Autopilot never hid after his health dropped to 20%");
        }
        if (room.isBlank() || "null".equals(room)) {
            problems.add("no hiding room was chosen");
        }
        if (casts < 1 || castLines < 1) {
            problems.add("no Wither Impact while hiding (casts +" + casts + ", log lines " + castLines + ")");
        }
        if (resumes < 1) {
            problems.add("it never went on: health never reached Wait Until 80% in " + HIDE_TICKS / 20 + " s");
        } else {
            double pct = Double.parseDouble(resume.substring(0, resume.indexOf('%')));
            if (pct < 80) {
                problems.add("it went on at " + pct + "%, under Wait Until 80%");
            }
        }
        detail += "; hides +" + hides + ", casts +" + casts + " (" + castLines + " log lines), resumes +" + resumes;
        finish(problems.isEmpty() ? null : String.join("; ", problems), detail);
    }

    private static int count(ClientGameTestContext ctx, String what) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(HIDE, what);
            } catch (RuntimeException | Error e) {
                return -1;
            }
        });
    }

    /** "hurt": his health to 20% of max on the sim server; returns what it read and set. */
    private static String server(ClientGameTestContext ctx, String what) {
        AtomicReference<String> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    out.set("no server player");
                    return;
                }
                float was = sp.getHealth();
                sp.setHealth(sp.getMaxHealth() * 0.2f);
                out.set(what + " " + was + " -> " + sp.getHealth() + " of " + sp.getMaxHealth());
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get();
    }

    /** Natural regeneration on or off (the rule is found by name, its field name differs between versions). */
    private static void regen(ClientGameTestContext ctx, boolean on) {
        AtomicReference<String> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    var rules = server.getGameRules();
                    Class<?> gr = net.minecraft.world.level.gamerules.GameRules.class;
                    for (Field f : gr.getFields()) {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getName().contains("REGEN")) {
                            Object rule = f.get(null);
                            for (Method m : rules.getClass().getMethods()) {
                                if (m.getName().equals("set") && m.getParameterCount() == 3) {
                                    m.invoke(rules, rule, on, server);
                                    out.set(f.getName() + " = " + on);
                                    return;
                                }
                            }
                        }
                    }
                    out.set("no regeneration rule found");
                } catch (ReflectiveOperationException | RuntimeException e) {
                    out.set("regen rule: " + e);
                }
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        println(out.get());
    }

    private static void finish(String failure, String detail) {
        boolean pass = failure == null;
        String text = pass ? detail : failure + " | " + detail;
        println((pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(CASE);
        Report.caseFinished(CASE, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(CASE);
    }

    private static void println(String s) {
        System.out.println("[" + CASE + "] " + s);
    }
}
