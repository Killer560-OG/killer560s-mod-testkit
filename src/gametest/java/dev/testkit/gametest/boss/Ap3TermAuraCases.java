package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * 416-418: AP3's Term Aura node ({@code ap3/Ap3Executor.tickTermAura}, cheat build) against {@code boss.term.*}
 * (hx/boss/HxTerminalStand). The node clicks the nearest terminal in range once when its box is entered, and it works
 * with the Terminal Aura SETTING off (killer560, 2026-09-22: "It should effectively toggle term aura for a packet ...
 * But not actually turn the setting on or off") - so every case here runs with Terminal Aura switched OFF, and any
 * click the server sees is the node's.
 *
 * <p>The chain is the shape he places: a TERM_AURA node and a TERMINAL node on the same spot, the TERM_AURA first. The
 * Term Aura opens the terminal, the TERMINAL node then waits for "&lt;you&gt; completed a terminal!", and AP3 must still
 * be running the chain when the terminal is open - the proof the click did not derail it (a screen AP3 did not ask
 * for, or the body turn reading as "you moved the camera", would each stop everything).
 * <ul>
 *   <li>416 (cheat jar): the terminal directly BEHIND him, Turn To Terminal on (the default). The click must reach the
 *       server and open the terminal, GrimAC must stay silent, the TERMINAL node must take over and finish on the
 *       completion line, the CAMERA must never move, and the body must be given back to where he was facing.</li>
 *   <li>417 (cheat jar): the terminal in FRONT of him - the click needs no turn. Same judgment; this is the case that
 *       says whether the node's click goes out at a point in the tick GrimAC accepts at all.</li>
 *   <li>418 (cheat jar): behind, Turn To Terminal off - the aim rides one movement packet (util/PacketLook) and the
 *       click goes the tick after, so GrimAC stays clean; the same judgment as 416, and the packet before the interact
 *       must carry the aim.</li>
 *   <li>1216-same-ap3termaura-noturn-&lt;act&gt;: 418 with his use, attack or hotbar swap in the node's own ticks, on
 *       default and experimental GrimAC (SameTickCases' judgment); 1222-...-attack-later: his clicks on the other ticks.</li>
 * </ul>
 * Own coordinates (pillar at x 60, z 40), away from 409/414/415's.
 */
final class Ap3TermAuraCases {

    static final String EXEC = "ap3.Ap3Executor";
    static final String FEATURE = "ap3.Ap3Feature";
    static final String AP3_CONFIG = "ap3.Ap3Config";
    static final String NODE = "com.killer560.hub.ap3.Ap3Node";
    static final String TYPE = "com.killer560.hub.ap3.Ap3Node$Type";

    static final int X = 60;
    static final int Z = 40;
    static final int G = 151;

    private Ap3TermAuraCases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return; // AP3's executor runs in both, but Terminal Aura (which the node calls) is compiled out of legit
        }
        s.test("416-boss-ap3-termaura-behind", c -> run(c, Mode.BEHIND_TURN));
        s.test("417-boss-ap3-termaura-front", c -> run(c, Mode.FRONT));
        s.test("418-boss-ap3-termaura-behind-noturn", c -> run(c, Mode.BEHIND_NOTURN));
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP}) {
            s.test("1216-same-ap3termaura-noturn-" + a.name().toLowerCase(java.util.Locale.ROOT), c -> sameTick(c, a, 0));
        }
        s.test("1222-same-ap3termaura-noturn-attack-later", c -> sameTick(c, SameTick.Act.ATTACK, 1));
        // mod ap3-stop-1101 (killer560: "a termaura node will make you stop as well just like a stop node").
        s.test("1101-boss-ap3-termaura-run", Ap3TermAuraCases::runIn);
    }

    /**
     * 1101: a RUN carries him along the ground beside the pillar into a TERM_AURA box with the terminal in range. The click
     * must open the terminal once, and he must stop like a STOP: from the tick after the box no push (each tick's move
     * is the last one times ground friction, about 0.55, never kept up), at rest within 15 ticks. Before 1101 the run kept
     * pushing until the terminal screen arrived. He runs on a one-block runway level with the stand's feet.
     */
    static void runIn(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().call("boss.term.build", "x", X, "z", Z, "groundY", G);
            // A runway level with the stand's feet (the mod refuses a stand above the eyes, as Hypixel does since 2026-10),
            // along z = Z - 1.5, south of the pillar: blocks at G + 2, so he runs at G + 3.
            c.server().command(String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", X - 4, G + 2, Z - 2, X + 4, G + 2, Z - 2));
            c.server().sync(20);
            double px = X - 3.5;
            double py = G + 3;
            double pz = Z - 1.5;
            TerminalAuraCases.tp(c, px, py, pz, -90f);
            JsonObject st = c.hx().call("boss.term.spawn").getAsJsonObject();
            int standId = st.get("standId").getAsInt();
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            String ta = TerminalAuraCases.CONFIG;
            undo.add(c.onClient(mc -> Mod.with(ta, "Enabled", false)));
            undo.add(c.onClient(mc -> Mod.with(ta, "Range", 3.0)));
            undo.add(c.onClient(mc -> Mod.with(ta, "TurnToTerminal", true)));
            undo.add(c.onClient(mc -> Mod.with(AP3_CONFIG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(AP3_CONFIG, "ChatFeedback", true)));
            c.onClient(mc -> {
                Mod.staticCall(EXEC, "stop", "test lane");
                Mod.staticCall(FEATURE, "setForceDungeon", true);
                setChain();
                return null;
            });
            TerminalAuraCases.closeScreen(c);
            TerminalAuraCases.tp(c, px, py, pz, -90f);
            c.ctx().waitTicks(5);
            syncStand(c);
            int before = c.events("term.interact").size();
            Object run = node("RUN", px, py, pz);
            Mod.cls(NODE).getField("yaw").set(run, -90f); // east, along z = Z - 1.5, past the pillar's south side
            Object termAura = node("TERM_AURA", X + 0.5, py, pz);
            Mod.cls(NODE).getField("length").set(termAura, 1.0);
            Mod.cls(NODE).getField("width").set(termAura, 1.0);
            c.onClient(mc -> {
                setChain(run, termAura); // he stands in the RUN's box: it fires on the next scan
                return null;
            });
            List<double[]> xs = new ArrayList<>(); // {x, inTermAuraBox, screenOpen}
            double lastX = c.onClient(mc -> mc.player.getX());
            for (int t = 0; t < 70; t++) {
                c.ctx().waitTick();
                double[] r = c.onClient(mc -> new double[]{mc.player.getX(),
                        Boolean.TRUE.equals(Mod.call(termAura, "contains", mc.player.position())) ? 1 : 0,
                        dev.testkit.compat.McCompat.screen(mc) != null ? 1 : 0});
                xs.add(new double[]{r[0], r[0] - lastX, r[1], r[2]});
                lastX = r[0];
            }
            int entry = -1;
            int rest = -1;
            int screenAt = -1;
            for (int t = 0; t < xs.size(); t++) {
                double[] s = xs.get(t);
                if (entry < 0 && s[2] > 0) {
                    entry = t;
                }
                if (screenAt < 0 && s[3] > 0) {
                    screenAt = t;
                }
                if (entry >= 0 && rest < 0 && t > entry && Math.abs(s[1]) < 0.003) {
                    rest = t;
                }
            }
            StringBuilder trace = new StringBuilder();
            for (int t = Math.max(0, entry - 3); entry >= 0 && t < Math.min(xs.size(), entry + 16); t++) {
                trace.append(String.format(java.util.Locale.ROOT, " t%d x%.3f dx%+.4f%s%s", t, xs.get(t)[0], xs.get(t)[1],
                        xs.get(t)[2] > 0 ? " in" : "", xs.get(t)[3] > 0 ? " screen" : ""));
            }
            int clicks = c.events("term.interact").size() - before;
            c.note("1101 run-in: entry t" + entry + ", screen t" + screenAt + ", at rest t" + rest + ", interacts " + clicks
                    + ";" + trace);
            c.check(entry >= 0, "the RUN never carried him into the TERM_AURA box - nothing below means anything");
            double vIn = xs.get(entry)[1];
            c.check(vIn > 0.15, String.format(java.util.Locale.ROOT, "he entered at %.3f a tick: not running", vIn));
            for (int t = entry + 1; t < Math.min(xs.size(), entry + 6); t++) {
                double prev = xs.get(t - 1)[1];
                double now = xs.get(t)[1];
                c.check(now <= prev * 0.75 + 1e-4, String.format(java.util.Locale.ROOT,
                        "t%d moved %.4f after %.4f: something still pushed him after the Term Aura box", t, now, prev));
            }
            c.check(rest >= 0 && rest - entry <= 15, "not at rest within 15 ticks of the box (rest t" + rest + ")");
            c.check(clicks == 1, "expected exactly one interact from the node, the server saw " + clicks);
            if (clicks >= 1) {
                JsonObject last = c.events("term.interact").get(c.events("term.interact").size() - 1);
                c.check(last.get("opened").getAsBoolean(), "the node clicked but the terminal did not open: " + last);
            }
            c.check(screenAt >= 0, "the terminal screen never opened on the client");
        } finally {
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(EXEC, "stop", "test end");
                    setChain();
                    Mod.staticCall(FEATURE, "setForceDungeon", false);
                } catch (Throwable t) {
                    System.out.println("[ap3-termaura] AP3 reset failed: " + t);
                }
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[ap3-termaura] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("boss.term.clear");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /** The server counts a click only on ITS stand (entity == stand). 417 (11-17) and h-q1-4 had the client clicking
     *  #id+1 while the server held #id and counted 0, so before a walk wait until the client's only terminal stand at the
     *  pillar is the server's live one; a server stand that is gone is spawned again (at most twice, noted). */
    static int syncStand(Session c) throws Exception {
        for (int tries = 0; ; tries++) {
            JsonObject st = c.hx().call("boss.term.state").getAsJsonObject();
            int id = st.get("standId").getAsInt();
            if (id >= 0 && !(st.has("removed") && st.get("removed").getAsBoolean())) {
                try {
                    c.waitUntil("the client's terminal stand to be the server's #" + id, mc -> standsAt(mc).equals(List.of(id)), 100);
                    return id;
                } catch (AssertionError e) {
                    if (tries >= 2) {
                        throw new AssertionError("the client's terminal stands " + c.onClient(mc -> standsAt(mc)) + " never matched the server's " + st, e);
                    }
                }
            }
            c.note("terminal stand re-sync " + tries + ": server " + st + ", client " + c.onClient(mc -> standsAt(mc)));
            c.hx().call("boss.term.spawn");
        }
    }

    static List<Integer> standsAt(net.minecraft.client.Minecraft mc) {
        return mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                new net.minecraft.world.phys.AABB(X - 0.5, G + 2, Z - 0.5, X + 1.5, G + 6, Z + 1.5),
                en -> !en.isRemoved() && "Inactive Terminal".equals(en.getName().getString())).stream().map(en -> en.getId()).toList();
    }

    enum Mode { BEHIND_TURN, FRONT, BEHIND_NOTURN }

    static void run(Session c, Mode mode) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().call("boss.term.build", "x", X, "z", Z, "groundY", G);
            TerminalAuraCases.tp(c, X - 1.5, G + 3, Z + 0.5, -90f);
            JsonObject st = c.hx().call("boss.term.spawn").getAsJsonObject();
            int standId = st.get("standId").getAsInt();
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);

            String ta = TerminalAuraCases.CONFIG;
            undo.add(c.onClient(mc -> Mod.with(ta, "Enabled", false))); // the node must work with the setting OFF
            undo.add(c.onClient(mc -> Mod.with(ta, "Range", 3.0)));
            undo.add(c.onClient(mc -> Mod.with(ta, "TurnToTerminal", mode != Mode.BEHIND_NOTURN)));
            undo.add(c.onClient(mc -> Mod.with(AP3_CONFIG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(AP3_CONFIG, "ChatFeedback", true)));

            float yaw = mode == Mode.FRONT ? -90f : 90f; // -90 faces +x, the stand; 90 has it directly behind
            double px = X - 1.5;
            double pz = Z + 0.5;
            c.onClient(mc -> {
                Mod.staticCall(EXEC, "stop", "test lane");
                Mod.staticCall(FEATURE, "setForceDungeon", true);
                setChain();
                return null;
            });
            TerminalAuraCases.closeScreen(c);
            TerminalAuraCases.tp(c, px, G + 3, pz, yaw);
            c.ctx().waitTicks(5);
            syncStand(c);
            int before = c.events("term.interact").size();
            Object termAura = node("TERM_AURA", px, G + 3, pz);
            Object terminal = node("TERMINAL", px, G + 3, pz);
            float[] camera = {Float.NaN, Float.NaN, 0f}; // start yaw, start pitch, worst deviation seen
            List<String> wire = java.util.Collections.synchronizedList(new ArrayList<>());
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket m) {
                    if (m.hasRotation()) {
                        wire.add(String.format(java.util.Locale.ROOT, "move rot %.1f/%.1f", m.getYRot(0f), m.getXRot(0f)));
                    }
                } else if (!(p instanceof net.minecraft.network.protocol.common.ServerboundKeepAlivePacket)
                        && !(p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket)) {
                    wire.add(p.getClass().getSimpleName());
                }
            };
            undo.add(() -> {
                dev.testkit.harness.PacketTrace.tap = null;
                c.note(mode + ": on the wire " + wire);
            });
            c.onClient(mc -> {
                camera[0] = mc.player.getViewYRot(1f);
                camera[1] = mc.player.getViewXRot(1f);
                setChain(termAura, terminal);
                return null;
            });
            try {
                c.waitUntil("the node's click reaching the server", mc -> {
                    trackCamera(mc, camera);
                    return c.events("term.interact").size() > before;
                }, 40);
            } catch (AssertionError e) {
                c.note(mode + ": no click - AP3 armed=" + c.onClient(mc -> Mod.staticCall(EXEC, "isArmed"))
                        + " running=" + c.onClient(mc -> Mod.staticCall(EXEC, "isRunning"))
                        + " active=" + c.onClient(mc -> activeType())
                        + " live=" + c.onClient(mc -> Mod.staticCall(FEATURE, "isBossLive"))
                        + " pos=" + c.onClient(mc -> mc.player.position())
                        + " inBox=" + c.onClient(mc -> Mod.call(termAura, "contains", mc.player.position()))
                        + " stop='" + c.onClient(mc -> String.valueOf(Mod.staticCall(EXEC, "stopReason"))) + "'");
                // preexisting-1026: three interacts on the wire, none handled, twice under load; which side dropped them?
                c.note(mode + ": server stand state " + c.hx().call("boss.term.state") + ", events since: "
                        + c.events("term.interact").size() + " term.interact (before " + before + "), client screen "
                        + c.onClient(mc -> String.valueOf(dev.testkit.compat.McCompat.screen(mc))) + ", client container "
                        + c.onClient(mc -> mc.player.containerMenu.containerId) + ", client entities at the stand "
                        // h-q1-4: the server's stand was #397 and AP3 clicked #398 - which entity is that?
                        + c.onClient(mc -> mc.level.getEntities((net.minecraft.world.entity.Entity) null,
                                new net.minecraft.world.phys.AABB(X - 0.5, G + 2, Z - 0.5, X + 1.5, G + 6, Z + 1.5), en -> true)
                                .stream().map(en -> "#" + en.getId() + " " + en.getType() + " '" + en.getName().getString() + "' at "
                                        + en.position() + (en.isRemoved() ? " removed" : "")).toList()));
                throw e;
            }
            List<JsonObject> ev = c.events("term.interact");
            c.check(ev.size() - before == 1, "expected exactly one interact from the node, the server saw " + (ev.size() - before));
            JsonObject last = ev.get(ev.size() - 1);
            c.note(mode + ": clicked, server " + last);
            c.check(last.get("opened").getAsBoolean(), "the node clicked but the terminal did not open: " + last);
            if (mode == Mode.BEHIND_NOTURN) {
                // The movement packet right before the interact carries the aim at the stand (east, yaw -90), not his yaw 90.
                List<String> w;
                synchronized (wire) {
                    w = new ArrayList<>(wire);
                }
                String rot = null;
                for (String e : w) {
                    if (e.startsWith("ServerboundInteractPacket")) break;
                    if (e.startsWith("move rot ")) rot = e;
                }
                float sent = rot == null ? Float.NaN : Float.parseFloat(rot.substring(9, rot.indexOf('/')));
                c.check(!Float.isNaN(sent) && Math.abs(Mth.wrapDegrees(sent + 90f)) < 15f,
                        "the packet before the interact did not carry the aim at the stand: " + rot + " in " + w);
            }
            c.waitUntil("the terminal screen", mc -> {
                trackCamera(mc, camera);
                return dev.testkit.compat.McCompat.screen(mc) != null;
            }, 40);
            // The chain carried on: the TERMINAL node is the one being performed now, with the terminal open.
            c.waitUntil("AP3's TERMINAL node to take over", mc -> {
                trackCamera(mc, camera);
                return "TERMINAL".equals(activeType());
            }, 20);
            boolean running = c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning"));
            String reason = c.onClient(mc -> String.valueOf(Mod.staticCall(EXEC, "stopReason")));
            c.note(mode + ": with the terminal open AP3 is running=" + running + ", active node " + c.onClient(mc -> activeType())
                    + ", stop reason '" + reason + "'");
            c.check(running && "test lane".equals(reason), "AP3 stopped after the Term Aura click: " + reason);

            String self = c.onClient(mc -> mc.player.getGameProfile().name());
            c.hx().chat(self + " completed a terminal! (1/7)");
            c.waitUntil("the TERMINAL node to finish on the completion line", mc -> {
                trackCamera(mc, camera);
                return !(Boolean) Mod.staticCall(EXEC, "isRunning");
            }, 40);
            String after = c.onClient(mc -> String.valueOf(Mod.staticCall(EXEC, "stopReason")));
            c.check("test lane".equals(after), "the chain ended by a stop, not by finishing: " + after);
            c.ctx().waitTicks(5);

            float bodyYaw = c.onClient(mc -> mc.player.getYRot());
            float bodyPitch = c.onClient(mc -> mc.player.getXRot());
            c.note(String.format(java.util.Locale.ROOT, "%s: camera moved at most %.3f deg; body now yaw %.2f pitch %.2f (was %.2f, 0)",
                    mode, camera[2], Mth.wrapDegrees(bodyYaw), bodyPitch, yaw));
            c.check(camera[2] < 0.01f, "the camera moved " + camera[2] + " degrees - only the body may turn");
            c.check(Math.abs(Mth.wrapDegrees(bodyYaw - yaw)) < 0.01f && Math.abs(bodyPitch) < 0.01f,
                    "the body was not given back to the view: yaw " + bodyYaw + " pitch " + bodyPitch);
        } finally {
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(EXEC, "stop", "test end");
                    setChain();
                    Mod.staticCall(FEATURE, "setForceDungeon", false);
                } catch (Throwable t) {
                    System.out.println("[ap3-termaura] AP3 reset failed: " + t);
                }
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[ap3-termaura] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("boss.term.clear");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /** 418 with his {@code act} in the node's ticks: the stand behind him, Turn To Terminal off, one TERM_AURA node. */
    static void sameTick(Session c, SameTick.Act act, int later) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        double px = X - 1.5;
        double pz = Z + 0.5;
        try {
            c.hx().call("boss.term.build", "x", X, "z", Z, "groundY", G);
            TerminalAuraCases.tp(c, px, G + 3, pz, 90f);
            c.ctx().waitTicks(20);
            SameTickCases.sticks(c);
            JsonObject sp = c.hx().call("boss.term.spawn").getAsJsonObject();
            int standId = sp.get("standId").getAsInt();
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            String ta = TerminalAuraCases.CONFIG;
            undo.add(c.onClient(mc -> Mod.with(ta, "Enabled", false)));
            undo.add(c.onClient(mc -> Mod.with(ta, "Range", 3.0)));
            undo.add(c.onClient(mc -> Mod.with(ta, "TurnToTerminal", false)));
            undo.add(c.onClient(mc -> Mod.with(AP3_CONFIG, "Enabled", true)));
            c.onClient(mc -> {
                Mod.staticCall(EXEC, "stop", "test lane");
                Mod.staticCall(FEATURE, "setForceDungeon", true);
                setChain();
                return null;
            });
            if (act == SameTick.Act.ATTACK) {
                // A mob where he looks (away from the stand): he hits it while the node aims the packet at the stand.
                c.server().command("summon husk " + (px - 2.0) + " " + (G + 3) + " " + pz
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                c.waitUntil("the husk under his crosshair", mc -> mc.hitResult instanceof
                        net.minecraft.world.phys.EntityHitResult, 100);
            }
            syncStand(c);
            int before = c.events("term.interact").size();
            // His use every tick would keep the aim off every packet (a use_item ahead of it carried the live look): a held
            // right click repeats every 4 ticks, so every 4th is left free.
            st = act == SameTick.Act.USE
                    ? SameTickCases.start(c, act, p -> p instanceof net.minecraft.network.protocol.game.ServerboundInteractPacket, 4)
                    : SameTickCases.start(c, act, p -> p instanceof net.minecraft.network.protocol.game.ServerboundInteractPacket);
            Object termAura = node("TERM_AURA", px, G + 3, pz);
            c.ctx().waitTicks(later);
            c.onClient(mc -> {
                setChain(termAura);
                return null;
            });
            c.waitUntil("the node's click reaching the server", mc -> c.events("term.interact").size() > before, 100);
            c.ctx().waitTicks(5);
            JsonObject last = c.events("term.interact").get(c.events("term.interact").size() - 1);
            c.check(last.get("opened").getAsBoolean(), "the node clicked but the terminal did not open: " + last);
            SameTickCases.judge(c, st, "ap3 term aura node (turn off)");
            st = null;
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(EXEC, "stop", "test end");
                    setChain();
                    Mod.staticCall(FEATURE, "setForceDungeon", false);
                } catch (Throwable t) {
                    System.out.println("[ap3-termaura] AP3 reset failed: " + t);
                }
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.hx().call("boss.term.clear");
            c.server().command("kill @e[tag=sametick]");
            c.server().command("clear @a stick");
            GrimTickCases.home(c);
        }
    }

    private static void trackCamera(net.minecraft.client.Minecraft mc, float[] camera) {
        if (mc.player == null || Float.isNaN(camera[0])) {
            return;
        }
        float dy = Math.abs(Mth.wrapDegrees(mc.player.getViewYRot(1f) - camera[0]));
        float dp = Math.abs(mc.player.getViewXRot(1f) - camera[1]);
        camera[2] = Math.max(camera[2], Math.max(dy, dp));
    }

    private static String activeType() {
        Object n = Mod.staticCall(EXEC, "activeNode");
        return n == null ? "none" : String.valueOf(Mod.field(n, "type"));
    }

    static Object node(String type, double x, double y, double z) {
        try {
            Class<?> cls = Mod.cls(NODE);
            Object n = cls.getConstructor(Mod.cls(TYPE), double.class, double.class, double.class, float.class, float.class)
                    .newInstance(Mod.enumValue(TYPE, type), x, y, z, 0f, 0f);
            cls.getField("length").set(n, 2.0);
            cls.getField("width").set(n, 2.0);
            return n;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot make an AP3 " + type + " node", e);
        }
    }

    /** Replace the boss chain (the one AP3 runs under Force Dungeon) with {@code nodes}; never saved. */
    @SuppressWarnings("unchecked")
    static void setChain(Object... nodes) {
        Object store = Mod.staticCall("ap3.Ap3Store", "getInstance");
        Object chain;
        try {
            chain = store.getClass().getMethod("forAreaOrCreate", Mod.cls("ap3.Ap3Area"),
                    Mod.cls("dungeonclass.DungeonClass")).invoke(store, Mod.enumValue("ap3.Ap3Area", "BOSS"), null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Ap3Store.forAreaOrCreate", e);
        }
        List<Object> list = (List<Object>) Mod.call(chain, "nodes");
        list.clear();
        list.addAll(List.of(nodes));
    }
}
