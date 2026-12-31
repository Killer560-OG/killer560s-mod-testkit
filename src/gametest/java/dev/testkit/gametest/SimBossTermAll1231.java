package dev.testkit.gametest;

import dev.testkit.compat.McKeys;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1231-boss-simterm-every} (player report): with Only My Class's Terminals on, every terminal of every class opens
 * from the ledges a player stands on, whether he looks at the upper stand, the middle or the lower stand, clicking at a
 * player's pace. Run it with other mods beside ours ({@code -PextraMods}) to see what they do to those clicks.
 */
final class SimBossTermAll1231 {
    static final String NAME = "1231-boss-simterm-every";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final int LEDGES = 4;
    private static final String STATIONS = "com.killer560.hub.bosssim.BossStations";

    /** Class then section then its terminals (killer560's table, the guide's order). */
    static final Map<String, String[]> MINE = new LinkedHashMap<>();

    static {
        MINE.put("BERSERKER", new String[]{"S2 T5", "S2 T3", "S3 T3", "S4 T3"});
        MINE.put("HEALER", new String[]{"S2 T1", "S3 T2", "S4 T4"});
        MINE.put("ARCHER", new String[]{"S1 T3", "S1 T4", "S2 T4", "S3 T4", "S4 T2"});
        MINE.put("MAGE", new String[]{"S2 T2"});
        MINE.put("TANK", new String[]{"S1 T1", "S1 T2", "S3 T1", "S4 T1"});
    }

    private SimBossTermAll1231() {
    }

    private record Spot(double x, double y, double z, float yaw, float pitch, String look) {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        String was = ctx.computeOnClient(mc -> String.valueOf(pref("simClass")));
        int tried = 0;
        try {
            set(ctx, true, 4);
            start(ctx, "S2", true);
            ctx.waitTicks(10);
            for (Map.Entry<String, String[]> e : MINE.entrySet()) {
                SimLeapSpots1117.pick(ctx, e.getKey());
                String section = "";
                for (String term : e.getValue()) {
                    String sec = term.substring(0, 2);
                    if (!sec.equals(section)) {
                        section = sec;
                        start(ctx, sec, true);
                        ctx.waitTicks(20);
                    }
                    tried += terminal(ctx, f, e.getKey(), sec, term.substring(3));
                }
            }
            expect(f, "at least 3 looks at each of the 17 terminals", tried >= 51, true);
            println(NAME, "looks tried: " + tried);
        } finally {
            set(ctx, false, 0);
            SimLeapSpots1117.pick(ctx, was);
        }
    }

    private static int terminal(ClientGameTestContext ctx, List<String> f, String cls, String sec, String label) {
        double[] at = ctx.computeOnClient(mc -> (double[]) ModUnderTest.staticCall(STATIONS, "position",
                new Class<?>[]{int.class, String.class}, new Object[]{sec.charAt(1) - '0', label}));
        SimBossTests.tp(ctx, at[0], at[1] + 3, at[2], 0f, 0f);
        ctx.waitTicks(15);
        List<Spot> spots = ctx.computeOnClient(mc -> spots(mc, at));
        int n = 0, ledges = 0;
        double[] ledge = null;
        for (Spot s : spots) {
            if (ledges == LEDGES && (ledge[0] != s.x || ledge[1] != s.z)) {
                break;
            }
            SimBossTests.tp(ctx, s.x, s.y, s.z, s.yaw, s.pitch);
            ctx.waitTicks(6);
            String what = cls + " " + sec + " " + label + " " + s.look + String.format(Locale.ROOT, " from %.2f %.2f %.2f look %.1f/%.1f",
                    s.x, s.y, s.z, s.yaw, s.pitch);
            String seen = ctx.computeOnClient(SimBossTermAll1231::target);
            if (!seen.contains("armor_stand")) {
                println(NAME, what + ": skipped, holds " + seen);
                continue;
            }
            n++;
            if (ledge == null || ledge[0] != s.x || ledge[1] != s.z) {
                ledges++;
                ledge = new double[]{s.x, s.z};
            }
            long mark = LogTap.mark();
            int clicks = 0;
            boolean open = false;
            while (!open && clicks < 5) {
                clicks++;
                if (Boolean.getBoolean("testkit.freezeOther")) {
                    ctx.runOnClient(mc -> freezeOther());
                }
                ctx.getInput().pressMouse(McKeys.mouse(1));
                open = until(ctx, what, mc -> mc.player.containerMenu != mc.player.inventoryMenu, 8);
            }
            println(NAME, what + ": " + (open ? "opened" : "DEAD") + " after " + clicks + " click(s) | " + seen
                    + " | server heard " + count(mark, "clicked (MAIN_HAND") + " | " + ctx.computeOnClient(mc -> other()));
            if (!open || clicks > 1) {
                f.add(what + (open ? " took " + clicks + " clicks" : " never opened") + ", " + seen);
            }
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            ctx.waitTicks(4);
        }
        if (n == 0) {
            f.add(cls + " " + sec + " " + label + ": no spot to click it from");
        }
        return n;
    }

    /** Ledges in reach, nearest to two blocks away first, each with a look at the upper stand, the middle and the lower stand. */
    private static List<Spot> spots(Minecraft mc, double[] at) {
        List<double[]> feet = new ArrayList<>();
        for (double dx = -3; dx <= 3; dx += 0.5) {
            for (double dz = -3; dz <= 3; dz += 0.5) {
                for (double dy = -2.5; dy <= 2; dy += 0.5) {
                    double x = at[0] + dx, y = Math.floor(at[1]) + dy, z = at[2] + dz;
                    AABB box = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
                    if (Math.abs(dx) + Math.abs(dz) >= 1 && mc.level.noCollision(mc.player, box)
                            && !mc.level.noCollision(mc.player, box.move(0, -0.1, 0))) {
                        feet.add(new double[]{x, y, z});
                    }
                }
            }
        }
        feet.sort(Comparator.comparingDouble(p -> Math.abs(Math.hypot(p[0] - at[0], p[2] - at[2]) - 2)));
        List<double[]> chosen = new ArrayList<>();
        for (double[] p : feet) {
            if (chosen.size() < 14 && chosen.stream().allMatch(c -> Math.hypot(c[0] - p[0], c[2] - p[2]) >= 0.9 || c[1] != p[1])
                    && look(mc, p, at, 1.0) != null) {
                chosen.add(p);
            }
        }
        List<Spot> out = new ArrayList<>();
        double[] ys = {1.93, 1.0, -0.2};
        String[] names = {"upper", "middle", "lower"};
        for (double[] p : chosen) {
            for (int i = 0; i < ys.length; i++) {
                float[] l = look(mc, p, at, ys[i]);
                if (l != null) {
                    out.add(new Spot(p[0], p[1], p[2], l[0], l[1], names[i]));
                }
            }
        }
        return out;
    }

    /** Yaw and pitch at the stands' axis {@code h} above the station, or null out of reach or behind a block. */
    private static float[] look(Minecraft mc, double[] p, double[] at, double h) {
        Vec3 eye = new Vec3(p[0], p[1] + 1.62, p[2]);
        Vec3 to = new Vec3(at[0], at[1] + h, at[2]);
        Vec3 d = to.subtract(eye);
        if (d.length() > mc.player.entityInteractionRange() || mc.level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.MISS) {
            return null;
        }
        return new float[]{(float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)))};
    }

    private static String target(Minecraft mc) {
        if (!(mc.hitResult instanceof EntityHitResult h)) {
            return mc.hitResult == null ? "nothing" : String.valueOf(mc.hitResult.getType());
        }
        return h.getEntity() instanceof ArmorStand s ? "armor_stand " + s.getName().getString() : String.valueOf(h.getEntity().getType());
    }

    /** What a terminal mod loaded beside ours thinks of the moment; empty without one. */
    private static String other() {
        StringBuilder out = new StringBuilder();
        for (String[] c : new String[][]{
                {"com.github.noamm9.features.impl.floor7.terminals.TerminalListener", "interactCooldown", "lastWindowId", "inTerm"},
                {"com.github.noamm9.utils.location.LocationUtils", "onHypixel", "world", "dungeonFloor", "inBoss", "F7Phase"},
                {"com.github.noamm9.utils.ServerTickFixer", "usingPings", "worldHasPings", "postedTicks", "pinglessBursts"},
                {"com.github.noamm9.utils.dungeons.DungeonListener", "currentTime"}}) {
            try {
                Class<?> k = Class.forName(c[0]);
                for (int i = 1; i < c.length; i++) {
                    var field = k.getDeclaredField(c[i]);
                    field.setAccessible(true);
                    out.append(c[i]).append('=').append(field.get(null)).append(' ');
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                if (!(e instanceof ClassNotFoundException)) {
                    out.append(e).append(' ');
                }
            }
        }
        return out.toString();
    }

    /** The other mod's click pause held as if no server tick ever reached it (the player's clicks looked like that for 14 s). */
    private static void freezeOther() {
        try {
            var field = Class.forName("com.github.noamm9.features.impl.floor7.terminals.TerminalListener").getDeclaredField("interactCooldown");
            field.setAccessible(true);
            field.setInt(null, 15);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("testkit.freezeOther without that mod loaded", e);
        }
    }

    private static int count(long mark, String text) {
        int n = 0;
        for (String line : LogTap.since(mark)) {
            if (line.contains(text)) {
                n++;
            }
        }
        return n;
    }

    private static Object pref(String field) {
        try {
            Object p = SimBossTests.call(PREFS, "cached");
            return p.getClass().getField(field).get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no SimMenuPrefs." + field + " in this jar", e);
        }
    }

    static void set(ClientGameTestContext ctx, boolean only, int mates) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField("myClassTerms").setBoolean(p, only);
                p.getClass().getField("teammates").setInt(p, mates);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
