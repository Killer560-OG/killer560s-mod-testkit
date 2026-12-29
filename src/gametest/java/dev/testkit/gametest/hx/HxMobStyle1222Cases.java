package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * The Mob styles of Dungeon Mob Highlight (mod boxstyles-1118-w22): a starred mob in sight is drawn on its model (tint
 * quads and the grown outline shell) with no hitbox, an invisible one keeps its hitbox, through walls the outline is the
 * vanilla glow in the mob's color, and a hitbox style tags nothing. Thorn ESP and Teammate Highlight offer the same styles.
 */
final class HxMobStyle1222Cases {

    private static final String ESP = "mobesp.MobEspFeature";
    private static final String CFG = "mobesp.MobEspConfig";
    private static final String MODEL = "util.ModelHighlights";
    private static final int ID = 1_222_100;
    private static final int MAGENTA = 0xFFFF00FF;

    private HxMobStyle1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-mobstyle-model", HxMobStyle1222Cases::model);
    }

    private static String styleName() {
        return ((Enum<?>) Mod.call(Mod.cfg(CFG), "getStyle")).name();
    }

    /** Steps Style to the named value; false when this jar has no such style. */
    private static boolean style(Session c, String name) {
        boolean ok = c.onClient(mc -> {
            for (int i = 0; i < 8 && !styleName().equals(name); i++) {
                Mod.call(Mod.cfg(CFG), "cycleStyle");
            }
            return styleName().equals(name);
        });
        c.ctx().waitTicks(4);
        return ok;
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> drawn() {
        return (Map<Integer, Integer>) Mod.staticCall(ESP, "drawnColors");
    }

    private static long tag(int id) {
        return (Long) Mod.staticCall(MODEL, "tagOf", id);
    }

    private static boolean glowing(Session c, int id) {
        return c.onClient(mc -> {
            Entity e = mc.level.getEntity(id);
            return e != null && mc.shouldEntityAppearGlowing(e);
        });
    }

    /** Model tint quads, model outline quads and hitboxes drawn since boot. */
    private static long[] counters(Session c) {
        return c.onClient(mc -> new long[]{((Number) Mod.staticCall(MODEL, "drawn", false)).longValue(),
                ((Number) Mod.staticCall(MODEL, "drawn", true)).longValue(),
                ((Number) Mod.staticCall(ESP, "boxesDrawn")).longValue()});
    }

    /** What one second of frames added to {@link #counters}. */
    private static long[] second(Session c) {
        long[] a = counters(c);
        c.ctx().waitTicks(20);
        long[] b = counters(c);
        return new long[]{b[0] - a[0], b[1] - a[1], b[2] - a[2]};
    }

    private static void invisible(Session c, boolean on) {
        c.onClient(mc -> {
            mc.level.getEntity(ID).setInvisible(on);
            return null;
        });
        c.ctx().waitTicks(4);
    }

    private static void model(Session c) {
        Object[] was = c.onClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            return new Object[]{Mod.call(cfg, "getStarredMobsRaw"), Mod.call(cfg, "isMobEspRaw"), Mod.call(cfg, "isStreamSafeRaw"),
                    Mod.call(cfg, "getStarredColor"), styleName()};
        });
        try (Settings set = new Settings(c).with(CFG, "HideGhostMobs", false)
                .custom(() -> Mod.call(Mod.cfg(CFG), "setStarredMobs", true), () -> Mod.call(Mod.cfg(CFG), "setStarredMobs", was[0]))
                .custom(() -> Mod.call(Mod.cfg(CFG), "setMobEsp", false), () -> Mod.call(Mod.cfg(CFG), "setMobEsp", was[1]))
                .custom(() -> Mod.call(Mod.cfg(CFG), "setStreamSafe", false), () -> Mod.call(Mod.cfg(CFG), "setStreamSafe", was[2]))
                .custom(() -> Mod.call(Mod.cfg(CFG), "setStarredColor", MAGENTA),
                        () -> Mod.call(Mod.cfg(CFG), "setStarredColor", was[3]))) {
            dungeon(c);
            c.check(style(c, "MOB_FILLED"), "this jar has no Mob styles: Style never reached MOB_FILLED (it reads "
                    + c.onClient(mc -> styleName()) + ")");
            double[] p = c.onClient(mc -> {
                BlockPos f = mc.player.blockPosition();
                mc.player.setYRot(0f);   // facing +Z
                mc.player.setXRot(0f);
                return new double[]{f.getX() + 0.5, f.getY(), f.getZ() + 0.5};
            });
            c.onClient(mc -> {
                for (int i = 0; i < 2; i++) {
                    double x = p[0] + 3 - 1.5 * i, z = p[2] + 6, y = p[1];
                    net.minecraft.world.entity.monster.zombie.Zombie m = new net.minecraft.world.entity.monster.zombie.Zombie(
                            dev.testkit.compat.McEntities.ZOMBIE, mc.level);
                    m.setId(ID + 2 * i);
                    m.setPos(x, y, z);
                    mc.level.addEntity(m);
                    ArmorStand s = new ArmorStand(mc.level, x, y + 2.0, z);
                    s.setId(ID + 2 * i + 1);
                    s.setInvisible(true);
                    s.setCustomName(Component.literal("✯ Zombie Knight 1.3M❤"));
                    s.setCustomNameVisible(true);
                    mc.level.addEntity(s);
                }
                return null;
            });
            c.waitUntil("both starred zombies highlighted in sight", mc -> drawn().size() >= 2, 60);
            c.waitUntil("both zombies tagged for the model pass", mc -> tag(ID) != 0L && tag(ID + 2) != 0L, 40);
            long[] m = second(c);
            c.note("Mob Fill + Outline in sight, one second: " + m[0] + " tint quads, " + m[1] + " outline quads, " + m[2]
                    + " hitboxes, " + drawn().size() + " targets");
            c.check(m[0] > 0, "Mob Fill + Outline drew no tint quads on the model");
            c.check(m[1] > 0, "Mob Fill + Outline drew no outline shell on the model");
            c.check(m[2] == 0, "a mob drawn on its model still got a hitbox (" + m[2] + " boxes in a second)");
            c.check(!glowing(c, ID), "in sight only, the model outline must not become the glow outline");

            invisible(c, true);
            long[] inv = second(c);
            c.note("one mob invisible: " + inv[0] + " tint quads, " + inv[2] + " hitboxes");
            c.check(inv[2] > 0, "an invisible mob lost its highlight under a Mob style: no hitbox was drawn");
            c.check(inv[0] > 0, "the visible mob beside it stopped being drawn on its model");
            invisible(c, false);

            if (Mod.isCheat()) {
                c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setMobEsp", true));
                c.check(style(c, "MOB_OUTLINE"), "Style never reached MOB_OUTLINE");
                c.waitUntil("through walls the Mob Outline is the glow outline", mc -> mc.shouldEntityAppearGlowing(mc.level.getEntity(ID)), 40);
                int team = c.onClient(mc -> mc.level.getEntity(ID).getTeamColor());
                c.check(team == (MAGENTA & 0xFFFFFF), "the glow outline is not in the mob's color: 0x" + Integer.toHexString(team));
                long[] w = second(c);
                c.check(w[2] == 0, "through walls a Mob Outline mob still got a hitbox (" + w[2] + " boxes in a second)");
                c.check(style(c, "MOB_FILL"), "Style never reached MOB_FILL");
                c.waitUntil("Mob Fill has no glow outline", mc -> !mc.shouldEntityAppearGlowing(mc.level.getEntity(ID)), 40);
                long[] f = second(c);
                c.note("Mob Fill through walls, one second: " + f[0] + " tint quads, " + f[1] + " outline quads");
                c.check(f[0] > 0 && f[1] == 0, "through walls Mob Fill drew " + f[0] + " tint quads and " + f[1] + " outline quads");
            }

            c.check(style(c, "OUTLINE"), "Style never reached OUTLINE");
            c.waitUntil("a hitbox style tags no model", mc -> tag(ID) == 0L && tag(ID + 2) == 0L, 40);
            long[] h = second(c);
            c.note("Outline, one second: " + h[0] + " tint quads, " + h[1] + " outline quads, " + h[2] + " hitboxes");
            c.check(h[0] == 0 && h[1] == 0, "Outline still drew on the model: " + h[0] + " tint quads, " + h[1] + " outline quads");
            c.check(h[2] > 0, "Outline drew no hitbox");
            c.check(!glowing(c, ID), "Outline left the mob glowing");

            for (String[] row : new String[][]{{CFG, "getStyle"}, {CFG, "getWitherHighlightStyle"}, {"thorn.ThornConfig", "getStyle"},
                    {"teammates.TeammatesConfig", "getStyle"}}) {
                Object[] all = c.onClient(mc -> ((Enum<?>) Mod.call(Mod.cfg(row[0]), row[1])).getDeclaringClass().getEnumConstants());
                c.check(all.length == 7 && "MOB_FILLED".equals(((Enum<?>) all[6]).name()),
                        row[0] + "." + row[1] + " does not offer the seven shared styles: " + java.util.Arrays.toString(all));
            }
        } finally {
            style(c, (String) was[4]);
            c.onClient(mc -> {
                for (int i = 0; i < 4; i++) {
                    if (mc.level != null && mc.level.getEntity(ID + i) != null) {
                        mc.level.removeEntity(ID + i, Entity.RemovalReason.KILLED);
                    }
                }
                return null;
            });
        }
    }
}
