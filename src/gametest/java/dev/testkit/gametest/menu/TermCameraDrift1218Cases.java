package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * autoterms-cone-1218: Auto Terminals "Camera Drift". The looks are read off the wire.
 * <ul>
 *   <li>1218-menu-term-drift-panes / -select / -rubix: the server hears the look move, every step points inside the cone of
 *       the last two clicked slots, never more than 4 degrees from the opening look, still once the terminal is closed.</li>
 *   <li>1218-menu-term-drift-edges: a running yaw past 720 is never wrapped and the pitch stays at or under 90.</li>
 *   <li>1218-menu-term-drift-cap: 200 clicks all heading right pile up to 4 degrees and no further.</li>
 *   <li>1218-menu-term-drift-off: switch off, no look change at all. -persist: default OFF, survives a save and load.</li>
 *   <li>1218-same-termdrift-&lt;act&gt;: one SERVER tick carries the drift's look change and his own container click, right
 *       click, attack, hotbar swap or teleport accept; -burst: 5 auto clicks in the look change's tick.</li>
 * </ul>
 */
final class TermCameraDrift1218Cases {

    private static final String CONFIG = TerminalCases.CONFIG;
    private static final String FEATURE = TermBurst1111Cases.FEATURE;
    private static final String DRIFT = "terminals.CameraDrift";
    private static final double MAX_DEG = 4.0;
    private static final double CONE_DEG = 18.0;

    private TermCameraDrift1218Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1218-menu-term-drift-panes", c -> run(c, TermBurstMode1116Cases.PANES15, true, null, false, false));
        MenuSuite.test(s, "1218-menu-term-drift-select", c -> run(c, TermPlus1112Cases.SELECT24, true, null, false, false));
        MenuSuite.test(s, "1218-menu-term-drift-rubix", c -> run(c, TermBurstMode1116Cases.RUBIX, true, null, false, false));
        MenuSuite.test(s, "1218-menu-term-drift-edges", c -> run(c, TermPlus1112Cases.SELECT24, true, null, false, true));
        MenuSuite.test(s, "1218-menu-term-drift-off", c -> run(c, TermPlus1112Cases.SELECT24, false, null, false, false));
        MenuSuite.test(s, "1218-menu-term-drift-cap", TermCameraDrift1218Cases::cap);
        MenuSuite.test(s, "1218-menu-term-drift-persist", TermCameraDrift1218Cases::persist);
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.CLICK, SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP,
                SameTick.Act.TP}) {
            MenuSuite.test(s, "1218-same-termdrift-" + a.name().toLowerCase(Locale.ROOT),
                    c -> run(c, TermPlus1112Cases.SELECT24, true, a, false, false));
        }
        MenuSuite.test(s, "1218-same-termdrift-burst", c -> run(c, TermPlus1112Cases.SELECT24, true, null, true, false));
    }

    /** One server tick (GrimAC's: up to a movement packet, or a tick end without one). */
    private static final class Tick {
        double turned;
        int clicks;
        int his;
    }

    private static final class Wire {
        final List<Tick> ticks = new ArrayList<>();
        final List<double[]> looks = new ArrayList<>();
    }

    private static String describe(Object p) {
        if (p instanceof ServerboundMovePlayerPacket m) {
            return m.hasRotation() ? "move " + m.getYRot(0f) + " " + m.getXRot(0f) : "move";
        }
        if (p instanceof ServerboundContainerClickPacket k) return "click " + k.slotNum();
        if (p instanceof ServerboundSetCarriedItemPacket h) return "slot " + h.getSlot();
        return p.getClass().getSimpleName();
    }

    private static Wire read(float yaw, float pitch, SameTick.Act act, int gridSlots) {
        Wire w = new Wire();
        Tick cur = new Tick();
        double[] last = {yaw, pitch};
        boolean echo = false;
        boolean moved = false;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (!s.phase().equals("play")) continue;
            String[] t = s.text().split(" ");
            boolean end = false;
            boolean wasEcho = echo;
            echo = false;
            switch (t[0]) {
                case "move" -> {
                    if (t.length == 3) {
                        double[] now = {Double.parseDouble(t[1]), Double.parseDouble(t[2])};
                        cur.turned += Math.hypot(now[0] - last[0], now[1] - last[1]);
                        if (now[0] != last[0] || now[1] != last[1]) w.looks.add(now);
                        last = now;
                    }
                    end = !wasEcho;
                    if (end) moved = true;
                }
                case "click" -> {
                    if (Integer.parseInt(t[1]) < gridSlots) cur.clicks++;
                    else if (act == SameTick.Act.CLICK) cur.his++;
                }
                case "slot" -> {
                    if (act == SameTick.Act.SWAP) cur.his++;
                }
                case "ServerboundUseItemPacket" -> {
                    if (act == SameTick.Act.USE) cur.his++;
                }
                case "ServerboundAttackPacket" -> {
                    if (act == SameTick.Act.ATTACK) cur.his++;
                }
                case "ServerboundAcceptTeleportationPacket" -> {
                    if (act == SameTick.Act.TP) cur.his++;
                    echo = true;
                }
                case "ServerboundClientTickEndPacket" -> {
                    end = !moved;
                    moved = false;
                }
                default -> {
                }
            }
            if (end) {
                w.ticks.add(cur);
                cur = new Tick();
            }
        }
        return w;
    }

    private static void prepare(Session c, SameTick.Act act) {
        // Sticks in hotbar 1 and 2 (his use, his swap); hotbar 9, the menu's last slot, stays empty for his click.
        c.server().command("clear @a");
        c.server().command("item replace entity @a hotbar.0 with minecraft:stick");
        c.server().command("item replace entity @a hotbar.1 with minecraft:stick");
        c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        if (act == SameTick.Act.ATTACK) {
            c.server().command("kill @e[type=armor_stand,tag=tcd1218]");
            c.server().command("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            c.ctx().waitTicks(3);
            c.server().command("execute as @a at @s run summon armor_stand ^ ^ ^2 {Tags:[\"tcd1218\"],NoGravity:1b,Invulnerable:1b}");
        }
        c.ctx().waitTicks(5);
    }

    private static void run(Session c, TerminalCases.Spec spec, boolean on, SameTick.Act act, boolean burst, boolean edges) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.check(!c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isCameraDrift")), "legit jar: isCameraDrift() is true");
            c.skipLegit("legit jar: Auto Terminals and Camera Drift are cheat-only");
            return;
        }
        double sensitivity = c.onClient(mc -> mc.options.sensitivity().get());
        SameTick[] st = {null};
        // Per client tick: the drift's target and the last slot Auto Terminals clicked.
        List<double[]> targets = new ArrayList<>();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", true).set(CONFIG, spec.auto(), true)
                    .set(CONFIG, "AutoStreamSafe", false).set(CONFIG, "HoverTerminalsEnabled", false).set(CONFIG, "QueueTerms", false)
                    .set(CONFIG, "BurstFinish", false).set(CONFIG, "BurstMode", burst).set(CONFIG, "CameraDrift", on);
            if (burst) cfg.set(CONFIG, "BurstClicks", 5).set(CONFIG, "BurstDelayMs", 0);
            // Bursts go 550 ms apart, when a step has almost settled: at a low sensitivity its tail still turns every tick.
            if (burst) c.ctx().runOnClient(mc -> mc.options.sensitivity().set(0.1));
            if (act != null) prepare(c, act);
            if (edges) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~ 0 0");
                c.ctx().waitTicks(5);
                for (int i = 0; i < 20; i++) {
                    c.ctx().runOnClient(mc -> mc.player.turn(37 / 0.15, 4.4 / 0.15));
                    c.ctx().waitTick();
                }
                c.ctx().waitTicks(3);
            }
            JsonObject t;
            TermBurst1111Cases.hook();
            TermBurst1111Cases.perTickEnd = () -> {
                if (dev.testkit.compat.McCompat.screen(Minecraft.getInstance()) == null) return;
                targets.add(new double[]{((Number) Mod.field(DRIFT, "targetYaw")).doubleValue(),
                        ((Number) Mod.field(DRIFT, "targetPitch")).doubleValue(), ((Number) Mod.field(FEATURE, "lastAutoSlot")).intValue()});
            };
            WireCapture.describe = TermCameraDrift1218Cases::describe;
            WireCapture.start();
            float[] open = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            if (act != null) {
                st[0] = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClickPacket, 0, 1));
                if (act == SameTick.Act.ATTACK) {
                    // With a menu up vanilla handles no attack key, so his hit goes straight to gameMode at the tick's start.
                    TermBurst1111Cases.perTick = () -> {
                        var mc = Minecraft.getInstance();
                        if (dev.testkit.compat.McCompat.screen(mc) == null) return;
                        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh) {
                            mc.gameMode.attack(mc.player, eh.getEntity());
                            dev.testkit.compat.McCompat.swingArm(mc.player);
                        }
                    };
                }
            }
            t = TerminalCases.open(c, spec);
            MenuKit.awaitScreen(c, t.get("title").getAsString(), 100);
            if (act == SameTick.Act.TP) {
                for (int i = 0; i < 300 && c.onClient(mc -> dev.testkit.compat.McCompat.screen(mc) != null); i++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    c.ctx().waitTick();
                }
            }
            JsonObject solved = MenuKit.awaitEvent(c, "terminal.solved", 500);
            MenuKit.awaitNoScreen(c, 40);
            TermBurst1111Cases.perTick = null;
            TermBurst1111Cases.perTickEnd = null;
            c.ctx().waitTicks(2);
            float[] closed = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            c.ctx().waitTicks(20);
            float[] later = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            String name = spec.type() + (burst ? " burst" : "") + (act != null ? " same-tick " + act : "") + (on ? "" : " drift off");
            if (st[0] != null) {
                SameTick.judge(c, st[0], name, SameTick.Expect.SHARE);
                st[0] = null;
            }
            int grid = (t.has("rows") ? t.get("rows").getAsInt() : 6) * 9;
            Wire w = read(open[0], open[1], act, grid);
            double far = 0;
            double maxPitch = 0;
            for (double[] l : w.looks) {
                far = Math.max(far, Math.hypot(l[0] - open[0], l[1] - open[1]));
                maxPitch = Math.max(maxPitch, Math.abs(l[1]));
            }
            double fastest = 0;
            int withClick = 0;
            int withHis = 0;
            int withBurst = 0;
            for (Tick k : w.ticks) {
                fastest = Math.max(fastest, k.turned);
                if (k.turned == 0) continue;
                if (k.clicks > 0) withClick++;
                if (k.clicks > 1) withBurst++;
                if (k.his > 0) withHis++;
            }
            int steps = 0;
            double worst = 0;
            for (int i = 1; i < targets.size(); i++) {
                double[] a = targets.get(i - 1);
                double[] b = targets.get(i);
                double dx = b[0] - a[0];
                double dy = b[1] - a[1];
                if (a[2] < 0 || b[2] < 0 || a[2] == b[2] || Math.hypot(dx, dy) < 1.0e-6) continue;
                int from = (int) a[2];
                int to = (int) b[2];
                double off = Math.toDegrees(Math.atan2(dy, dx) - Math.atan2(to / 9 - from / 9, to % 9 - from % 9));
                off = Math.abs(((off + 180) % 360 + 360) % 360 - 180);
                steps++;
                worst = Math.max(worst, off);
            }
            c.note(String.format(Locale.ROOT, "%s: %d look changes on the wire, farthest %.2f deg, fastest %.2f deg a server tick, pitch to %.2f; "
                            + "%d drift steps, worst %.1f deg off the last two clicks; look changes sharing a server tick with an auto click %d, "
                            + "with 2+ auto clicks %d, with his action %d; yaw %.2f -> %.2f",
                    name, w.looks.size(), far, fastest, maxPitch, steps, worst, withClick, withBurst, withHis, open[0], closed[0]));
            c.check(solved.get("solved").getAsBoolean(), "the terminal was not solved");
            if (!spec.type().equals("RUBIX")) {
                int wrong = 0;
                for (JsonObject e : c.events("terminal.click")) {
                    if (e.get("slot").getAsInt() < grid && e.has("correct") && !e.get("correct").getAsBoolean()) wrong++;
                }
                c.check(wrong == 0, wrong + " wrong grid click(s)");
            }
            c.check(closed[0] == later[0] && closed[1] == later[1], "the look still moved after the terminal closed");
            if (!on) {
                c.check(w.looks.isEmpty(), "Camera Drift off, yet the look changed " + w.looks.size() + " times");
                return;
            }
            c.check(w.looks.size() >= (burst ? 3 : 8), "the drift hardly reached the server: " + w.looks.size() + " look changes");
            c.check(far <= MAX_DEG + 0.2, "the look went " + far + " deg from where the terminal opened");
            c.check(maxPitch <= 90.0, "pitch " + maxPitch);
            c.check(withClick > 0, "no server tick carried a look change and an auto click");
            if (burst) {
                c.check(withBurst > 0, "no server tick carried a look change and a burst");
            } else {
                // Two clicks between two samples have no single direction: only the paced mode is judged on the cone.
                // Rubix clicks one pane several times, which has no direction.
                c.check(steps >= (spec.type().equals("RUBIX") ? 2 : 5), "only " + steps + " drift steps were seen");
                c.check(worst <= CONE_DEG + 0.1, "a step pointed " + worst + " deg off the last two clicks");
            }
            if (act != null) c.check(withHis > 0, "no server tick carried a look change and his " + act);
            if (edges) c.check(open[0] > 720 && open[1] > 85, "the case never got to its yaw and pitch: " + open[0] + " / " + open[1]);
        } finally {
            if (st[0] != null) {
                SameTick s0 = st[0];
                c.onClient(mc -> {
                    s0.close();
                    return null;
                });
            }
            TermBurst1111Cases.perTick = null;
            TermBurst1111Cases.perTickEnd = null;
            WireCapture.stop();
            c.ctx().runOnClient(mc -> mc.options.sensitivity().set(sensitivity));
            WireCapture.describe = null;
            if (act == SameTick.Act.ATTACK) c.server().command("kill @e[type=armor_stand,tag=tcd1218]");
            MenuKit.reset(c);
            c.server().command("execute as @a at @s run tp @s ~ ~ ~ 0 0");
            c.ctx().waitTicks(3);
        }
    }

    private static void cap(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Camera Drift is cheat-only");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "CameraDrift", true);
            double[] far = c.onClient(mc -> {
                Mod.staticCall(DRIFT, "begin");
                double most = 0;
                double x = 0;
                double y = 0;
                double off = 0;
                for (int i = 0; i < 200; i++) {
                    Mod.staticCall(DRIFT, "clicked", 0, 8);
                    double nx = ((Number) Mod.field(DRIFT, "targetYaw")).doubleValue();
                    double ny = ((Number) Mod.field(DRIFT, "targetPitch")).doubleValue();
                    if (Math.hypot(nx - x, ny - y) > 1.0e-6) off = Math.max(off, Math.abs(Math.toDegrees(Math.atan2(ny - y, nx - x))));
                    x = nx;
                    y = ny;
                    most = Math.max(most, Math.hypot(x, y));
                }
                Mod.staticCall(DRIFT, "begin");
                return new double[]{most, off, ((Number) Mod.field(DRIFT, "targetYaw")).doubleValue()};
            });
            c.note(String.format(Locale.ROOT, "200 clicks to the right: farthest %.4f deg, worst step %.1f deg off", far[0], far[1]));
            c.check(far[0] > MAX_DEG - 0.5 && far[0] <= MAX_DEG + 1.0e-6, "the drift piled up to " + far[0]);
            c.check(far[1] <= CONE_DEG + 0.1, "a cut step pointed " + far[1] + " deg off");
            c.check(far[2] == 0, "a new terminal kept the old drift");
        } finally {
            MenuKit.reset(c);
        }
    }

    private static void persist(Session c) throws Exception {
        MenuKit.reset(c);
        Path path = c.onClient(mc -> (Path) Mod.field(CONFIG, "CONFIG_PATH"));
        byte[] before = Files.exists(path) ? Files.readAllBytes(path) : null;
        try {
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.staticCall(CONFIG, "getInstance");
                Mod.call(cfg, "setCameraDrift", true);
                Mod.call(cfg, "save");
                Mod.call(cfg, "setCameraDrift", false);
                Mod.staticCall(CONFIG, "load");
            });
            c.check(c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isCameraDriftRaw")), "Camera Drift did not survive a save and load");
            c.check(c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isCameraDrift")) == MenuKit.cheat(), "Camera Drift is in force on the wrong jar");
            JsonObject obj = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            obj.remove("cameraDrift");
            Files.writeString(path, obj.toString(), StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall(CONFIG, "load"));
            c.check(!c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isCameraDriftRaw")), "a file without the key did not load as OFF");
            c.ctx().runOnClient(mc -> Mod.call(Mod.staticCall(CONFIG, "getInstance"), "setCameraDrift", true));
            c.ctx().runOnClient(mc -> Mod.call(Mod.staticCall(CONFIG, "getInstance"), "save"));
            Files.delete(path);
            c.ctx().runOnClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
            c.check(!c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isCameraDriftRaw")), "a profile reload kept the old value");
        } finally {
            if (before != null) Files.write(path, before);
            else Files.deleteIfExists(path);
            c.ctx().runOnClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
            MenuKit.reset(c);
        }
    }
}
