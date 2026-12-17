package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 409: the mod's Terminal Aura ({@code terminalaura/TerminalAuraFeature}, cheat build) against {@code boss.term.*}
 * (hx/boss/HxTerminalStand), which opens "Click in order!" only when the clicking eye is at or above the stand's feet.
 * Replaced the Terminal Open Logger's case on 2026-10-07, when the logger went and the aura took QUOI's rule (jcnlk's
 * fork, 077adbe/44eac98): skip any terminal whose stand feet are above your eyes.
 *
 * <p>Judged, with the F7 sidebar, Goldor's P3 line and the arena in the boss's x/z, every click proven by the server's
 * own {@code term.interact}:
 * <ol>
 *   <li>level with the stand, facing it: the aura clicks by itself and the terminal opens (so it is really running);</li>
 *   <li>below it (eye 1.38 under the stand's feet, still 2.2 blocks from its box): no click in 40 ticks;</li>
 *   <li>level, facing AWAY, Aura FOV 90: no click.</li>
 * </ol>
 * 414 (cheat jar only): level, facing away, Aura FOV Any (the default, and QUOI's), Turn To Terminal on (the default):
 * it clicks, the terminal opens, GrimAC stays clean, and afterwards the player's rotation is back where it was - the
 * body was turned for the click, never the camera.
 * 415 (cheat jar only): the same with Turn To Terminal off - the aim rides one movement packet (util/PacketLook) and the
 * click goes the tick after, so GrimAC stays clean (before audit-boss-1216 the click went with a look ray that missed the
 * stand and drew {@code Hitboxes type=armor_stand}) and the camera never moved.
 * The aura is switched off while the player is moved, so a click can only come from the spot being judged.
 */
final class TerminalAuraCases {

    static final String CONFIG = "terminalaura.TerminalAuraConfig";
    static final String TRACKER = "fastleap.Floor7Tracker";
    static final String GOLDOR = "[BOSS] Goldor: Who dares trespass into my domain?";

    /** Pillar at block (X, Z); ground top at G; stand feet at G + 3 (HxTerminalStand). */
    static final int X = 40;
    static final int Z = 40;
    static final int G = 151;

    private TerminalAuraCases() {
    }

    static void register(Session s) {
        s.test("409-boss-termaura", c -> run(c, 0));
        if (Mod.isCheat()) {
            s.test("414-boss-termaura-behind", c -> run(c, 1));
            s.test("415-boss-termaura-behind-noturn", c -> run(c, 2));
            s.test("1216-boss-termaura-solved", c -> run(c, 3));
        }
    }

    /** mode 0: 409; 1: 414, behind with the turn; 2: 415, behind without it. */
    static void run(Session c, int mode) throws Exception {
        if (!Mod.isCheat()) {
            c.note("legit jar: Terminal Aura is compiled out; checking only that it never clicks");
        }
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().call("boss.term.build", "x", X, "z", Z, "groundY", G);
            tp(c, X - 1.5, G + 3, Z + 0.5, -90f);
            // As 409's logger case learned: spawn the stand only once the client has really arrived and loaded the
            // arena, or the client may never be sent it.
            c.ctx().waitTicks(20);
            JsonObject st = c.hx().call("boss.term.spawn").getAsJsonObject();
            int standId = st.get("standId").getAsInt();
            standIdForDiag = standId;
            c.hx().call("boss.term.config", "line", true);
            c.waitUntil("the client to have the terminal stand (" + st + ")", mc -> mc.level.getEntity(standId) != null, 200);

            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(GOLDOR);
            c.waitUntil("Floor7Tracker phase P3", mc -> "P3".equals(String.valueOf(Mod.staticCall(TRACKER, "getPhase"))), 100);

            if (!Mod.isCheat()) {
                int before = c.events("term.interact").size();
                c.ctx().waitTicks(40);
                c.check(c.events("term.interact").size() == before, "a legit jar clicked a terminal by itself");
                return;
            }
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "Range", 3.0)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "DelayMs", 750)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "GroundOnly", false)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "LeapDelayEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "PauseOnMovementKeys", false)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "FovDegrees", 360)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "Enabled", false)));

            if (mode == 3) {
                undo.add(c.onClient(mc -> Mod.with(CONFIG, "TurnToTerminal", true)));
                solvedSkipped(c);
                return;
            }
            if (mode != 0) {
                boolean turn = mode == 1;
                undo.add(c.onClient(mc -> Mod.with(CONFIG, "TurnToTerminal", turn)));
                expect(c, turn ? "away-any-turn" : "away-any-noturn", X - 1.5, G + 3, Z + 0.5, 90f, true);
                {
                    closeScreen(c);
                    c.ctx().waitTicks(5);
                    float yaw = c.onClient(mc -> net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()));
                    float pitch = c.onClient(mc -> mc.player.getXRot());
                    c.note("rotation after the click: yaw " + yaw + ", pitch " + pitch + " (was 90, 0)");
                    c.check(Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - 90f)) < 0.5f && Math.abs(pitch) < 0.5f,
                            "the body was not given back to the view: yaw " + yaw + " pitch " + pitch);
                }
                return;
            }

            // ---- 1. level, facing it: clicks and opens ----
            expect(c, "level", X - 1.5, G + 3, Z + 0.5, -90f, true);

            // ---- 2. below: eye under the stand's feet, never clicked ----
            expect(c, "below", X + 2.5, G, Z + 0.5, 90f, false);

            // ---- 3. FOV 90: facing away is skipped ----
            c.onClient(mc -> {
                Mod.set(CONFIG, "setFovDegrees", 90);
                return null;
            });
            expect(c, "away-fov90", X - 1.5, G + 3, Z + 0.5, 90f, false);
        } finally {
            closeScreen(c);
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[termaura] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("boss.term.clear");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /**
     * 1216: Hypixel renames a finished terminal's stand up to a second after its completion line, and the aura clicked
     * it again in that gap ("This Terminal has already been completed!", his 12-13 run). The stand here never renames:
     * a teammate's line must not stop the aura, his own must.
     */
    static void solvedSkipped(Session c) throws Exception {
        expect(c, "level", X - 1.5, G + 3, Z + 0.5, -90f, true);
        closeScreen(c);
        c.hx().chat("Teammate1 activated a terminal! (1/7)");
        expect(c, "after a teammate's line", X - 1.5, G + 3, Z + 0.5, -90f, true);
        String self = c.onClient(mc -> String.valueOf(Mod.staticCall("fastleap.Teammates", "selfName")));
        closeScreen(c);
        c.hx().chat(self + " activated a terminal! (2/7)");
        c.ctx().waitTicks(2);
        String name = c.onClient(mc -> mc.level.getEntity(standIdForDiag).getDisplayName().getString());
        c.note("own line sent for " + self + "; the stand still reads '" + name + "'");
        c.check(name.contains("Inactive Terminal"), "the stand was renamed, so the case proves nothing: " + name);
        expect(c, "after his own line", X - 1.5, G + 3, Z + 0.5, -90f, false);
    }

    static int standIdForDiag = -1;

    /** What the aura is looking at, for a failure message. */
    static String diag(Session c) {
        return c.onClient(mc -> {
            var stand = mc.level == null ? null : mc.level.getEntity(standIdForDiag);
            return "enabled " + Mod.get(CONFIG, "isEnabled") + ", turn " + Mod.get(CONFIG, "isTurnToTerminal")
                    + ", fov " + Mod.get(CONFIG, "getFovDegrees")
                    + ", phase " + Mod.staticCall(TRACKER, "getPhase") + ", inF7Boss " + Mod.staticCall(TRACKER, "inF7Boss")
                    + ", screen " + dev.testkit.compat.McCompat.screen(mc)
                    + ", pending " + Mod.field("terminalaura.TerminalAuraFeature", "pendingStand")
                    + ", lastClickMs age " + (System.currentTimeMillis() - (Long) Mod.field("terminalaura.TerminalAuraFeature", "lastClickMs"))
                    + ", player " + mc.player.position() + " eye " + mc.player.getEyePosition() + " yaw " + mc.player.getYRot()
                    + " pitch " + mc.player.getXRot()
                    + ", stand " + (stand == null ? "absent" : stand.position() + " alive " + stand.isAlive()
                    + " name " + stand.getDisplayName().getString());
        });
    }

    /** Aura off, move to the spot, aura on, and judge 40 ticks of it. */
    static void expect(Session c, String name, double x, double y, double z, float yaw, boolean click) throws Exception {
        c.onClient(mc -> {
            Mod.set(CONFIG, "setEnabled", false);
            return null;
        });
        closeScreen(c);
        tp(c, x, y, z, yaw);
        c.ctx().waitTicks(20); // past the 750 ms delay from the previous click
        int before = c.events("term.interact").size();
        c.onClient(mc -> {
            Mod.set(CONFIG, "setEnabled", true);
            return null;
        });
        if (click) {
            try {
                c.waitUntil(name + ": the aura's click reaching the server", mc -> c.events("term.interact").size() > before, 60);
            } catch (AssertionError e) {
                throw new AssertionError(e.getMessage() + " (" + diag(c) + ")", e);
            }
            List<JsonObject> ev = c.events("term.interact");
            JsonObject last = ev.get(ev.size() - 1);
            c.note(name + ": clicked, server " + last);
            c.check(last.get("opened").getAsBoolean(), name + ": the aura clicked but the terminal did not open: " + last);
            c.waitUntil(name + ": the terminal screen", mc -> dev.testkit.compat.McCompat.screen(mc) != null, 40);
        } else {
            c.ctx().waitTicks(40);
            int after = c.events("term.interact").size();
            c.note(name + ": interacts " + before + " -> " + after);
            c.check(after == before, name + ": the aura clicked a terminal it should have skipped: "
                    + c.events("term.interact").get(after - 1));
        }
        c.onClient(mc -> {
            Mod.set(CONFIG, "setEnabled", false);
            return null;
        });
    }

    static void tp(Session c, double x, double y, double z, float yaw) {
        c.hx().call("dungeon.tp", "x", x, "y", y, "z", z, "yaw", yaw, "pitch", 0f);
        c.waitUntil("the client at " + x + "," + y + "," + z, mc -> mc.player != null
                && mc.player.position().distanceTo(new Vec3(x, y, z)) < 0.05, 200);
        c.ctx().waitTicks(3);
    }

    static void closeScreen(Session c) {
        c.onClient(mc -> {
            if (mc.player != null && dev.testkit.compat.McCompat.screen(mc) != null) {
                mc.player.closeContainer();
            }
            return null;
        });
    }
}
