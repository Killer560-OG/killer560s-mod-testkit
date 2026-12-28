package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.tp;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * Wither Aim Spots' built-in boss shots (lbaim-1213, killer560 2026-12-13: Last Breath spots for Storm's high crush under the purple
 * pillar, tank and archer, Goldor from i4 for Berserker, the F7 Mage beam; class rules for the P5 spots; one built-in walk-to
 * spot). Each needs the mod's {@code f7spots.BossShot}, so all three fail on a jar without it.
 * <ul>
 * <li>{@code 1213-boss-lbshots}: every arrow shot flown by the sim server's own arrow physics (a summoned arrow with the
 * look the crosshair marker gives at full charge, 3 blocks a tick from 0.1 under the eye) passes within 0.5 of its target
 * before any block stops it (Storm's purple pillar with its bottom at y 181, as at the recorded high crush); the beam line
 * meets no block; the targets are the recorded crush spot and Goldor's spawn; every aim marker draws from anywhere.</li>
 * <li>{@code 1214-boss-aimpoints}: standing on each stand spot (and away from them) every shot draws a "Stand: X" box in the
 * Stand Box Color and an "Aim: X" marker in the Aim Marker Color at the point the crosshair goes, outside any block.</li>
 * <li>{@code 1213-boss-shotfilter}: which shot shows for every floor x class x Only Show On M7 x Show i4 Spot In F7, the
 * dragon Last Breath points for Mage/Healer/Tank only and the arrow-stack points for Berserker/Archer only.</li>
 * <li>{@code 1213-boss-walkbuiltin}: the one built-in standing spot, an added one kept through a reload, and Fit To Block
 * Shape's half-high box on the slab under it.</li>
 * <li>{@code 1223-boss-spotcards} (f7spots-split-1223): with one card on only its own spots draw at Storm, Goldor and the
 * dragons, with all three off none; the dragon card shows a dragon's spot only while it is up unless Show Every Dragon is on,
 * with the Wither Dragons card off; each Add button saves for the fight it is pressed in and nothing in another.</li>
 * </ul>
 */
final class SimBossShots1213 {

    static final String SHOTS = "1213-boss-lbshots";
    static final String FILTER = "1213-boss-shotfilter";
    static final String WALK = "1213-boss-walkbuiltin";
    static final String AIMPOINTS = "1214-boss-aimpoints";
    static final String CARDCASE = "1223-boss-spotcards";

    private static final String P = "com.killer560.hub.f7spots.";
    private static final String SHOT = P + "BossShot";
    private static final String CFG = P + "WitherAimSpotsConfig";
    private static final String DRAGON = P + "LastBreathHelperConfig";
    private static final String STANDING = P + "StandingSpotsConfig";
    private static final String WITHER_DRAGON = "com.killer560.hub.witherdragons.WitherDragon";
    private static final String RENDER = P + "F7SpotsRenderer";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final String TRACKER = "com.killer560.hub.fastleap.Floor7Tracker";
    private static final String CLASS = "com.killer560.hub.dungeonclass.DungeonClass";

    private SimBossShots1213() {
    }

    static void run(String name, ClientGameTestContext ctx, List<String> f) throws Exception {
        switch (name) {
            case SHOTS -> shots(ctx, f);
            case FILTER -> filter(ctx, f);
            case WALK -> walk(ctx, f);
            case AIMPOINTS -> aimPoints(ctx, f);
            case CARDCASE -> cards(ctx, f);
            default -> f.add("unknown case " + name);
        }
    }

    private static List<?> shotList() throws Exception {
        return (List<?>) Class.forName(SHOT).getField("BUILT_IN").get(null);
    }

    private static Object get(Object rec, String accessor) throws Exception {
        var m = rec.getClass().getDeclaredMethod(accessor);
        m.setAccessible(true);
        return m.invoke(rec);
    }

    private static Object field(String cls, String name) throws Exception {
        var fl = Class.forName(cls).getDeclaredField(name);
        fl.setAccessible(true);
        return fl.get(null);
    }

    private static Object cfg() {
        return ModUnderTest.staticCall(CFG, "getInstance");
    }

    private static void set(String setter, boolean v) {
        try {
            Object c = cfg();
            c.getClass().getMethod(setter, boolean.class).invoke(c, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(setter, e);
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    // ---- 1213-boss-lbshots ----

    private static void shots(ClientGameTestContext ctx, List<String> f) throws Exception {
        Vec3 storm = (Vec3) Class.forName(SHOT).getField("STORM_HIGH_CRUSH").get(null);
        Vec3 goldor = (Vec3) Class.forName(SHOT).getField("GOLDOR_SPAWN").get(null);
        List<?> pillars = (List<?>) field(FIGHT, "PILLARS");
        Object purple = null;
        for (Object p : pillars) {
            if ("Purple".equals(get(p, "name"))) {
                purple = p;
            }
        }
        int minX = (int) get(purple, "minX"), minZ = (int) get(purple, "minZ");
        stormInRecordedCrush(f, storm, minX, minZ);
        Vec3 spawn = (Vec3) ModUnderTest.staticCall(FIGHT, "goldorTrack", new Class<?>[]{double.class},
                new Object[]{(double) field(FIGHT, "G_START_S")});
        println(SHOTS, "Goldor's sim spawn " + fmt(spawn.x) + " " + fmt(spawn.y) + " " + fmt(spawn.z) + ", target " + fmt(goldor.x)
                + " " + fmt(goldor.y) + " " + fmt(goldor.z));
        expect(f, "Goldor's target is within 0.05 of his sim spawn's hitbox middle",
                goldor.distanceTo(spawn.add(0, 1.75, 0)) <= 0.05, true);

        start(ctx, "P2", true);
        try {
            ctx.runOnClient(mc -> {
                set("setEnabled", true);
                set("setAllClasses", true);
                set("setCurrentPhaseOnly", false);
            });
            // Every stand box and its aim marker draw, near a stand spot or not.
            tp(ctx, 57.3, 169.0, 64.7, -90f, 0f);
            ctx.waitTicks(10);
            int[] near = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(RENDER, "drawnForTest"));
            tp(ctx, 47.5, 169.0, 65.5, -90f, 0f);
            ctx.waitTicks(10);
            int[] far = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(RENDER, "drawnForTest"));
            println(SHOTS, "drawn at the tank spot: " + near[0] + " shots, " + near[1] + " crosshairs; 10 blocks off: "
                    + far[0] + " shots, " + far[1] + " crosshairs");
            expect(f, "M7 P2, all classes: the three M7 shots' stand boxes draw", near[0], 3);
            expect(f, "at the tank spot every shot's aim marker draws", near[1], 3);
            expect(f, "10 blocks off the stand spots every aim marker still draws", far[1], 3);
            highCrushPillar(ctx, minX, minZ);
            tp(ctx, 47.5, 169.0, 58.5, 0f, 0f);
            for (Object s : shotList()) {
                if (((Vec3) get(s, "target")).equals(storm)) {
                    fly(ctx, f, s);
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                set("setEnabled", false);
                set("setAllClasses", false);
                set("setCurrentPhaseOnly", true);
            });
            SimBossTests.cleanup(ctx);
        }
        start(ctx, "S1", true);
        try {
            tp(ctx, 62.5, 127.0, 36.5, 0f, 0f);
            for (Object s : shotList()) {
                if (((Vec3) get(s, "target")).equals(goldor)) {
                    fly(ctx, f, s);
                }
            }
        } finally {
            SimBossTests.cleanup(ctx);
        }
    }

    /**
     * The recorded high crush (Hypixel M7, 2026-12-14): the purple pillar stopped with its bottom at y 181 and Storm stood
     * still with his feet at 100.3 179.35 62.33 (wither box 0.9 x 3.5). The target must sit in his box below the pillar.
     */
    private static void stormInRecordedCrush(List<String> f, Vec3 storm, int minX, int minZ) {
        println(SHOTS, "Storm's target " + fmt(storm.x) + " " + fmt(storm.y) + " " + fmt(storm.z));
        expect(f, "Storm's target is inside his recorded crush box (x)", Math.abs(storm.x - 100.3) <= 0.45, true);
        expect(f, "Storm's target is inside his recorded crush box (z)", Math.abs(storm.z - 62.33) <= 0.45, true);
        expect(f, "Storm's target is in his recorded box below the pillar bottom (y 179.35-181)",
                storm.y >= 179.35 && storm.y < 181.0, true);
        expect(f, "Storm's target is over the purple pillar's square",
                storm.x >= minX && storm.x <= minX + 7 && storm.z >= minZ && storm.z <= minZ + 7, true);
    }

    /** The purple pillar as at the recorded high crush: nothing under y 181, solid 181-188. */
    private static void highCrushPillar(ClientGameTestContext ctx, int minX, int minZ) {
        SimBossTests.command(ctx, "fill " + minX + " 170 " + minZ + " " + (minX + 6) + " 180 " + (minZ + 6) + " minecraft:air");
        SimBossTests.command(ctx, "fill " + minX + " 181 " + minZ + " " + (minX + 6) + " 188 " + (minZ + 6)
                + " minecraft:polished_diorite");
    }

    // ---- 1214-boss-aimpoints ----

    /** Each shot's aim point, worked out on its own (vanilla full-charge arrow, low arc; marker 6 blocks flat short of target). */
    private static final java.util.Map<String, Vec3> AIM_WANT = java.util.Map.of(
            "Storm LB (Tank)", new Vec3(94.31, 184.21, 62.68),
            "Storm Beam (Mage)", new Vec3(94.31, 178.87, 62.68),
            "Storm LB (Archer)", new Vec3(96.12, 177.83, 66.65),
            "Goldor LB (Berserker)", new Vec3(74.309, 123.984, 38.430));

    private static void aimPoints(ClientGameTestContext ctx, List<String> f) throws Exception {
        int walkDefault = (int) Class.forName(CFG).getField("DEFAULT_STAND_COLOR").get(null);
        int aimDefault = (int) Class.forName(CFG).getField("DEFAULT_AIM_COLOR").get(null);
        expect(f, "the default Stand Box Color differs from the default Aim Marker Color", walkDefault != aimDefault, true);
        int[] saved = ctx.computeOnClient(mc -> {
            try {
                Object c = cfg();
                return new int[]{(int) c.getClass().getMethod("getStandColor").invoke(c),
                        (int) c.getClass().getMethod("getAimColor").invoke(c)};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        List<?> pillars = (List<?>) field(FIGHT, "PILLARS");
        int minX = 0, minZ = 0;
        for (Object p : pillars) {
            if ("Purple".equals(get(p, "name"))) {
                minX = (int) get(p, "minX");
                minZ = (int) get(p, "minZ");
            }
        }
        stormInRecordedCrush(f, (Vec3) Class.forName(SHOT).getField("STORM_HIGH_CRUSH").get(null), minX, minZ);
        start(ctx, "P2", false);
        try {
            ctx.runOnClient(mc -> {
                set("setEnabled", true);
                set("setAllClasses", true);
                set("setCurrentPhaseOnly", false);
                set("setShowNames", true);
                setColors(walkDefault, aimDefault);
            });
            highCrushPillar(ctx, minX, minZ);
            double[][] spots = {{57.3, 169.0, 64.7}, {87.7, 169.0, 75.3}, {47.5, 169.0, 58.5}};
            for (double[] at : spots) {
                tp(ctx, at[0], at[1], at[2], -90f, 0f);
                ctx.waitTicks(10);
                checkMarks(ctx, f, "at " + at[0] + " " + at[2], walkDefault, aimDefault);
            }
            // A color the player set stays his: both kinds follow their own setting.
            ctx.runOnClient(mc -> setColors(0xFF112233, 0xFF445566));
            ctx.waitTicks(5);
            checkMarks(ctx, f, "own colors", 0xFF112233, 0xFF445566);
        } finally {
            ctx.runOnClient(mc -> {
                set("setEnabled", false);
                set("setAllClasses", false);
                set("setCurrentPhaseOnly", true);
                setColors(saved[0], saved[1]);
            });
            SimBossTests.cleanup(ctx);
        }
    }

    private static void setColors(int walk, int aim) {
        try {
            Object c = cfg();
            c.getClass().getMethod("setStandColor", int.class).invoke(c, walk);
            c.getClass().getMethod("setAimColor", int.class).invoke(c, aim);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void checkMarks(ClientGameTestContext ctx, List<String> f, String where, int standArgb, int aimArgb)
            throws Exception {
        List<?> marks = ctx.computeOnClient(mc -> (List<?>) ModUnderTest.staticCall(RENDER, "drawnMarksForTest"));
        println(AIMPOINTS, where + ": " + marks.size() + " markers drawn");
        // F7: the Tank, Mage beam and Archer Storm shots and the Goldor shot, each a stand box then its aim marker.
        expect(f, where + ": stand box + aim marker for each of the 4 F7 shots", marks.size(), 8);
        for (int i = 0; i + 1 < marks.size(); i += 2) {
            Object[] stand = (Object[]) marks.get(i), aim = (Object[]) marks.get(i + 1);
            String sl = (String) stand[0], al = (String) aim[0];
            Vec3 a = new Vec3((double) aim[1], (double) aim[2], (double) aim[3]);
            println(AIMPOINTS, where + ": " + sl + " at " + fmt((double) stand[1]) + " " + fmt((double) stand[2]) + " "
                    + fmt((double) stand[3]) + " / " + al + " at " + fmt(a.x) + " " + fmt(a.y) + " " + fmt(a.z) + " size "
                    + fmt((double) aim[5]));
            expect(f, where + ": stand label starts Stand:", sl.startsWith("Stand: "), true);
            expect(f, where + ": aim label starts Aim:", al.startsWith("Aim: "), true);
            String name = al.substring("Aim: ".length());
            expect(f, where + ": the aim marker pairs with its stand box by name", sl.substring("Stand: ".length()), name);
            expect(f, where + " " + name + ": stand box color", Integer.toHexString((int) stand[4]), Integer.toHexString(standArgb));
            expect(f, where + " " + name + ": aim marker color", Integer.toHexString((int) aim[4]), Integer.toHexString(aimArgb));
            Vec3 want = AIM_WANT.get(name);
            expect(f, where + " " + name + ": a known shot", want != null, true);
            if (want != null) {
                expect(f, where + " " + name + ": aim marker within 0.05 of " + want, a.distanceTo(want) <= 0.05, true);
            }
            BlockPos b = BlockPos.containing(a);
            boolean open = ctx.computeOnClient(mc -> mc.level.getBlockState(b).getCollisionShape(mc.level, b).isEmpty());
            expect(f, where + " " + name + ": the aim marker is not inside a block", open, true);
        }
    }

    /** Flies one shot from its stand eye with the look toward its marker; records whether it meets the target first. */
    private static void fly(ClientGameTestContext ctx, List<String> f, Object shot) throws Exception {
        String label = get(shot, "label") + " " + get(shot, "classes");
        Vec3 eye = (Vec3) shot.getClass().getMethod("eye").invoke(shot);
        Vec3 marker = (Vec3) shot.getClass().getMethod("marker").invoke(shot);
        Vec3 target = (Vec3) get(shot, "target");
        double[] aim = (double[]) shot.getClass().getMethod("aim").invoke(shot);
        Vec3 look = marker.subtract(eye).normalize();
        double yaw = Math.toDegrees(Math.atan2(-look.x, look.z)), pitch = -Math.toDegrees(Math.asin(look.y));
        println(SHOTS, label + ": crosshair look yaw " + fmt(yaw) + " pitch " + fmt(pitch) + "; solver " + fmt(aim[0]) + " / "
                + fmt(aim[1]) + ", " + fmt(aim[2]) + (Boolean.TRUE.equals(get(shot, "beam")) ? " blocks" : " ticks"));
        if (Boolean.TRUE.equals(get(shot, "beam"))) {
            BlockPos[] stop = new BlockPos[1];
            serverRun(ctx, s -> {
                var level = s.overworld();
                double len = eye.distanceTo(target);
                for (double d = 0.5; d < len && stop[0] == null; d += 0.05) {
                    BlockPos b = BlockPos.containing(eye.add(look.scale(d)));
                    if (!level.getBlockState(b).getCollisionShape(level, b).isEmpty()) {
                        stop[0] = b;
                    }
                }
            });
            ctx.waitTicks(2);
            expect(f, label + ": the beam line to Storm meets no block", stop[0], null);
            return;
        }
        Vec3 v = look.scale(3.0);
        Vec3 from = eye.subtract(0, 0.1, 0);
        String tag = "lbshot" + Math.abs(label.hashCode());
        SimBossTests.command(ctx, String.format(Locale.ROOT,
                "summon minecraft:arrow %.5f %.5f %.5f {Motion:[%.6fd,%.6fd,%.6fd],Tags:[\"%s\"]}",
                from.x, from.y, from.z, v.x, v.y, v.z, tag));
        List<Vec3> path = new ArrayList<>();
        path.add(from);
        boolean[] gone = {false};
        boolean[] grounded = {false};
        for (int i = 0; i < 60 && !gone[0] && !grounded[0]; i++) {
            Vec3[] at = new Vec3[1];
            serverRun(ctx, s -> {
                Entity a = arrow(s, tag);
                if (a == null) {
                    gone[0] = true;
                    return;
                }
                at[0] = a.position();
                try {
                    grounded[0] = (boolean) a.getClass().getMethod("isInGround").invoke(a);
                } catch (ReflectiveOperationException e) {
                    grounded[0] = a.getDeltaMovement().lengthSqr() < 1e-6;
                }
            });
            if (at[0] != null && !at[0].equals(path.get(path.size() - 1))) {
                path.add(at[0]);
            }
        }
        double best = Double.MAX_VALUE;
        int bestSeg = -1;
        for (int i = 1; i < path.size(); i++) {
            double d = segDist(path.get(i - 1), path.get(i), target);
            if (d < best) {
                best = d;
                bestSeg = i;
            }
        }
        Vec3 last = path.get(path.size() - 1);
        println(SHOTS, label + ": closest " + fmt(best) + " on step " + bestSeg + " of " + (path.size() - 1) + "; ends at "
                + fmt(last.x) + " " + fmt(last.y) + " " + fmt(last.z) + (grounded[0] ? " in a block" : gone[0] ? " (gone)" : ""));
        expect(f, label + ": the arrow flew (moved over 5 blocks)", path.size() > 2 && last.distanceTo(from) > 5, true);
        // A boss standing there takes the arrow at his hitbox face, short of the centre point.
        boolean hitThere = gone[0] && !grounded[0] && last.distanceTo(target) <= 1.0;
        expect(f, label + ": the arrow passes within 0.5 of the target (or hits the boss there)", best <= 0.5 || hitThere, true);
        boolean blockedFirst = grounded[0] && last.distanceTo(target) > 1.5 && bestSeg == path.size() - 1 && best > 0.5;
        expect(f, label + ": no block stops it before the target", blockedFirst, false);
        SimBossTests.command(ctx, "kill @e[tag=" + tag + "]");
    }

    private static Entity arrow(MinecraftServer s, String tag) {
        for (Entity e : s.overworld().getAllEntities()) {
            if (e.entityTags().contains(tag)) {
                return e;
            }
        }
        return null;
    }

    private static double segDist(Vec3 a, Vec3 b, Vec3 p) {
        Vec3 ab = b.subtract(a);
        double t = ab.lengthSqr() < 1e-9 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / ab.lengthSqr()));
        return a.add(ab.scale(t)).distanceTo(p);
    }

    // ---- 1213-boss-shotfilter ----

    private static void filter(ClientGameTestContext ctx, List<String> f) throws Exception {
        List<?> shots = shotList();
        Object p2 = ModUnderTest.enumValue(TRACKER + "$Phase", "P2");
        Object p3 = ModUnderTest.enumValue(TRACKER + "$Phase", "P3");
        Class<?> cfgClass = Class.forName(CFG), shotClass = Class.forName(SHOT), classClass = Class.forName(CLASS),
                phaseClass = Class.forName(TRACKER + "$Phase");
        var shows = Class.forName(RENDER).getMethod("shotShows", cfgClass, shotClass, String.class, classClass, phaseClass);
        Object[] classes = classClass.getEnumConstants();
        boolean[] saved = ctx.computeOnClient(mc -> {
            try {
                Object c = cfg();
                return new boolean[]{(boolean) cfgClass.getMethod("isM7Only").invoke(c),
                        (boolean) cfgClass.getMethod("isI4InF7").invoke(c),
                        (boolean) cfgClass.getMethod("isAllClasses").invoke(c),
                        (boolean) cfgClass.getMethod("isCurrentPhaseOnly").invoke(c)};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        int checked = 0;
        try {
            ctx.runOnClient(mc -> {
                set("setAllClasses", false);
                set("setCurrentPhaseOnly", true);
            });
            for (String floor : new String[]{"F7", "M7"}) {
                for (Object cls : classes) {
                    String cn = ((Enum<?>) cls).name();
                    for (boolean m7only : new boolean[]{false, true}) {
                        for (boolean i4f7 : new boolean[]{false, true}) {
                            ctx.runOnClient(mc -> {
                                set("setM7Only", m7only);
                                set("setI4InF7", i4f7);
                            });
                            boolean anyFloor = !m7only || floor.equals("M7");
                            for (Object s : shots) {
                                Set<?> sc = (Set<?>) get(s, "classes");
                                String sl = get(s, "label") + "/" + sc;
                                boolean beam = (boolean) get(s, "beam"), i4 = (boolean) get(s, "i4");
                                Object phase = i4 ? p3 : p2;
                                boolean want = sc.contains(cls) && (beam ? floor.equals("F7") && !m7only
                                        : anyFloor || i4 && i4f7 && floor.equals("F7"));
                                boolean got = ctx.computeOnClient(mc -> {
                                    try {
                                        return (boolean) shows.invoke(null, cfg(), s, floor, cls, phase);
                                    } catch (ReflectiveOperationException e) {
                                        throw new AssertionError(e);
                                    }
                                });
                                checked++;
                                if (got != want) {
                                    f.add(floor + " " + cn + " m7only=" + m7only + " i4InF7=" + i4f7 + " " + sl + ": shows "
                                            + got + ", want " + want);
                                }
                                Object wrongPhase = i4 ? p2 : p3;
                                boolean off = ctx.computeOnClient(mc -> {
                                    try {
                                        return (boolean) shows.invoke(null, cfg(), s, floor, cls, wrongPhase);
                                    } catch (ReflectiveOperationException e) {
                                        throw new AssertionError(e);
                                    }
                                });
                                if (off) {
                                    f.add(floor + " " + cn + " " + sl + " shows in the wrong phase");
                                }
                            }
                        }
                    }
                }
            }
            // The F7 Mage beam vs M7 at the tank spot, spelled out.
            Object mage = ModUnderTest.enumValue(CLASS, "MAGE");
            ctx.runOnClient(mc -> {
                set("setM7Only", false);
                set("setI4InF7", false);
            });
            for (Object s : shots) {
                if ((boolean) get(s, "beam")) {
                    for (String floor : new String[]{"F7", "M7"}) {
                        boolean got = ctx.computeOnClient(mc -> {
                            try {
                                return (boolean) shows.invoke(null, cfg(), s, floor, mage, p2);
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(e);
                            }
                        });
                        expect(f, "Mage at the tank spot, " + floor + ": the Mage beam marker shows", got, floor.equals("F7"));
                    }
                }
            }
            // P5 spots: dragon LB for Mage/Healer/Tank, arrow stack for Berserker/Archer.
            List<?> lb = (List<?>) Class.forName(P + "AimSpots").getField("DRAGON_LB").get(null);
            List<?> stack = (List<?>) Class.forName(P + "AimSpots").getField("ARROW_STACK").get(null);
            var applies = Class.forName(P + "AimSpot").getMethod("appliesTo", classClass, boolean.class);
            for (Object cls : classes) {
                String cn = ((Enum<?>) cls).name();
                boolean lbWant = Set.of("MAGE", "HEALER", "TANK").contains(cn);
                for (Object spot : lb) {
                    expect(f, cn + " sees " + get(spot, "label"), applies.invoke(spot, cls, false), lbWant);
                }
                for (Object spot : stack) {
                    expect(f, cn + " sees " + get(spot, "label"), applies.invoke(spot, cls, false), !lbWant);
                }
            }
            println(FILTER, checked + " shot visibility checks");
            expect(f, "matrix size (2 floors x 5 classes x 4 settings x shots)", checked, 2 * classes.length * 4 * shots.size());
        } finally {
            ctx.runOnClient(mc -> {
                set("setM7Only", saved[0]);
                set("setI4InF7", saved[1]);
                set("setAllClasses", saved[2]);
                set("setCurrentPhaseOnly", saved[3]);
            });
        }
    }

    // ---- 1213-boss-walkbuiltin ----

    private static void walk(ClientGameTestContext ctx, List<String> f) throws Exception {
        Object built = Class.forName(P + "WalkWaypoint").getField("BUILT_IN").get(null);
        expect(f, "the built-in walk-to spot", fmt((double) get(built, "x")) + " " + fmt((double) get(built, "y")) + " "
                + fmt((double) get(built, "z")) + " " + get(built, "phase"), "93.500 164.500 94.500 P2");
        Path file = (Path) field(STANDING, "CONFIG_PATH");
        String before = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
        try {
            int saved = walkCount(ctx);
            ctx.runOnClient(mc -> {
                try {
                    Object c = ModUnderTest.staticCall(STANDING, "getInstance");
                    Object spots = c.getClass().getMethod("spots").invoke(c);
                    Object wp = Class.forName(P + "WalkWaypoint").getConstructors()[0].newInstance(10.0, 170.0, 10.0, "Mine", 0, "P2", "BOTH");
                    spots.getClass().getMethod("add", Object.class).invoke(spots, wp);
                    c.getClass().getMethod("save").invoke(c);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                ModUnderTest.staticCall(STANDING, "load");
            });
            expect(f, "an added spot stays after a reload", walkCount(ctx), saved + 1);
        } finally {
            if (before == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, before, StandardCharsets.UTF_8);
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(STANDING, "load"));
        }
        start(ctx, "P2", false);
        try {
            tp(ctx, 93.5, 164.5, 94.5, 0f, 0f);
            until(ctx, "the spot's slab on the client", mc -> mc.level.getBlockState(new BlockPos(93, 164, 94)).toString().contains("slab"), 100);
            Class<?> player = Class.forName("net.minecraft.world.entity.player.Player");
            AABB[] boxes = ctx.computeOnClient(mc -> {
                AABB a = (AABB) ModUnderTest.staticCall(RENDER, "standBox",
                        new Class<?>[]{player, double.class, double.class, double.class, boolean.class},
                        new Object[]{mc.player, 93.5, 164.5, 94.5, true});
                AABB b = (AABB) ModUnderTest.staticCall(RENDER, "standBox",
                        new Class<?>[]{player, double.class, double.class, double.class, boolean.class},
                        new Object[]{mc.player, 93.5, 164.5, 94.5, false});
                AABB air = (AABB) ModUnderTest.staticCall(RENDER, "standBox",
                        new Class<?>[]{player, double.class, double.class, double.class, boolean.class},
                        new Object[]{mc.player, 57.3, 169.0, 64.7, true});
                return new AABB[]{a, b, air};
            });
            String slab = ctx.computeOnClient(mc -> mc.level.getBlockState(new BlockPos(93, 164, 94)).toString());
            println(WALK, "block under the built-in spot: " + slab);
            expect(f, "the built-in spot's block is a bottom slab", slab.contains("slab") && slab.contains("bottom"), true);
            expect(f, "Fit To Block Shape: the slab's box is half high", fmt(boxes[0].getYsize()), "0.500");
            expect(f, "Fit To Block Shape off: a full block", fmt(boxes[1].getYsize()), "1.000");
            expect(f, "Fit To Block Shape on air: a full block", fmt(boxes[2].getYsize()), "1.000");
        } finally {
            SimBossTests.cleanup(ctx);
        }
    }

    private static int walkCount(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> spots(STANDING).size());
    }

    /** The own spots saved on a card. */
    private static List<?> spots(String card) {
        try {
            Object c = ModUnderTest.staticCall(card, "getInstance");
            Object spots = c.getClass().getMethod("spots").invoke(c);
            return (List<?>) spots.getClass().getMethod("all").invoke(spots);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(card, e);
        }
    }

    // ---- 1223-boss-spotcards ----

    /** Spots drawn over 10 ticks by {Last Breath Helper, Wither Aim Spots, Standing Spots}. */
    private static long[] drawn(ClientGameTestContext ctx) {
        ctx.waitTicks(3);
        long[] a = ctx.computeOnClient(mc -> (long[]) ModUnderTest.staticCall(RENDER, "drawnCounts"));
        ctx.waitTicks(10);
        long[] b = ctx.computeOnClient(mc -> (long[]) ModUnderTest.staticCall(RENDER, "drawnCounts"));
        return new long[]{b[0] - a[0], b[1] - a[1], b[2] - a[2]};
    }

    private static void setOn(ClientGameTestContext ctx, String card, String setter, boolean v) {
        ctx.runOnClient(mc -> {
            try {
                Object c = ModUnderTest.staticCall(card, "getInstance");
                c.getClass().getMethod(setter, boolean.class).invoke(c, v);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(card + "." + setter, e);
            }
        });
    }

    private static final String[] CARDS = {DRAGON, CFG, STANDING};
    private static final String[] CARD_NAMES = {"Last Breath Helper", "Wither Aim Spots", "Standing Spots"};

    /** Turns each card on alone in turn: only that card may draw, and only when {@code want} says it has a spot here. */
    private static void oneByOne(ClientGameTestContext ctx, List<String> f, String where, boolean... want) {
        for (int card = -1; card < CARDS.length; card++) {
            for (int i = 0; i < CARDS.length; i++) {
                setOn(ctx, CARDS[i], "setEnabled", i == card);
            }
            long[] d = drawn(ctx);
            String on = card < 0 ? "every card off" : "only " + CARD_NAMES[card] + " on";
            println(CARDCASE, where + ", " + on + ": drew " + java.util.Arrays.toString(d));
            for (int i = 0; i < CARDS.length; i++) {
                expect(f, where + ", " + on + ": " + CARD_NAMES[i] + " spots drawn", d[i] > 0, i == card && want[i]);
            }
        }
        setOn(ctx, CARDS[CARDS.length - 1], "setEnabled", false);
    }

    private static boolean dragonShown(ClientGameTestContext ctx, Object spot) {
        return ctx.computeOnClient(mc -> {
            try {
                Class<?> cfg = Class.forName(DRAGON), aim = Class.forName(P + "AimSpot"), cls = Class.forName(CLASS);
                return (boolean) Class.forName(RENDER).getMethod("dragonShows", cfg, aim, cls)
                        .invoke(null, ModUnderTest.staticCall(DRAGON, "getInstance"), spot, null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static String dragonState(String name) {
        try {
            Object d = ModUnderTest.enumValue(WITHER_DRAGON, name);
            return String.valueOf(d.getClass().getMethod("state").invoke(d));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Presses {@code method}'s Add button and says what it saved on {@code card} ("" for nothing); a saved spot is removed again. */
    private static String add(ClientGameTestContext ctx, String card, String method) {
        return ctx.computeOnClient(mc -> {
            int before = spots(card).size();
            ModUnderTest.staticCall(P + "F7SpotsFeature", method);
            List<?> now = spots(card);
            if (now.size() == before) {
                return "";
            }
            String got = String.valueOf(now.get(now.size() - 1));
            try {
                Object c = ModUnderTest.staticCall(card, "getInstance");
                Object list = c.getClass().getMethod("spots").invoke(c);
                list.getClass().getMethod("removeLast").invoke(list);
                c.getClass().getMethod("save").invoke(c);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return got;
        });
    }

    private static void cards(ClientGameTestContext ctx, List<String> f) throws Exception {
        List<String> files = List.of(DRAGON, CFG, STANDING);
        java.util.Map<Path, byte[]> saved = new java.util.LinkedHashMap<>();
        for (String c : files) {
            Path p = (Path) field(c, "CONFIG_PATH");
            saved.put(p, Files.exists(p) ? Files.readAllBytes(p) : null);
            Files.deleteIfExists(p);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(c, "load"));
        }
        Object dragonsCard = ModUnderTest.config("com.killer560.hub.witherdragons.WitherDragonsConfig");
        try {
            // Its own switch has to be enough to track the dragons.
            ctx.runOnClient(mc -> ModUnderTest.set(dragonsCard, "setEnabled", false));
            setOn(ctx, DRAGON, "setAllClasses", true);
            setOn(ctx, CFG, "setAllClasses", true);

            start(ctx, "P2", false);
            tp(ctx, 57.3, 169.0, 64.7, -90f, 0f);
            oneByOne(ctx, f, "F7 Storm", false, true, true);
            String aim = add(ctx, CFG, "addWitherSpot"), stand = add(ctx, STANDING, "addStandingSpot"),
                    dragon = add(ctx, DRAGON, "addDragonSpot");
            println(CARDCASE, "added at Storm: aim " + aim + "; stand " + stand + "; dragon '" + dragon + "'");
            expect(f, "Add Spot Where You Aim at Storm tags Storm", aim.contains("situation=P2_STORM"), true);
            expect(f, "Add Spot Here at Storm tags P2 and F7", stand.contains("phase=P2") && stand.contains("floor=F7")
                    && stand.contains("x=57.0, y=169.0, z=64.0"), true);
            expect(f, "Last Breath Helper saves nothing at Storm", dragon, "");
            double x = Double.parseDouble(aim.replaceAll(".*\\[x=([-0-9.]+),.*", "$1"));
            expect(f, "the saved aim point is what the crosshair is on, not the eye (looking east from x 57.3, saved x " + x + ")",
                    x > 57.3 + 4.5, true);
            SimBossTests.cleanup(ctx);

            start(ctx, "S1", true);
            oneByOne(ctx, f, "M7 Goldor", false, true, false);
            SimBossTests.cleanup(ctx);

            SimBossTests.fixDragonOrder();
            start(ctx, "P5", true);
            ctx.waitFor(mc -> "P5".equals(String.valueOf(ModUnderTest.staticCall(TRACKER, "getPhase"))), 400);
            // Below the arena top the phase is the dragons'; every dragon at once is Show Every Dragon.
            setOn(ctx, DRAGON, "setEveryDragon", true);
            oneByOne(ctx, f, "M7 dragons, Show Every Dragon", true, false, false);
            List<?> lb = (List<?>) Class.forName(P + "AimSpots").getField("DRAGON_LB").get(null);
            java.util.Map<String, Object> byDragon = new java.util.LinkedHashMap<>();
            for (Object s : lb) {
                byDragon.put(String.valueOf(get(s, "situation")), s);
            }
            println(CARDCASE, "dragon spots for " + byDragon.keySet());
            expect(f, "a Last Breath spot for each of the five dragons", byDragon.size(), 5);
            setOn(ctx, DRAGON, "setEnabled", true);
            for (var e : byDragon.entrySet()) {
                expect(f, "Show Every Dragon on: " + e.getKey() + " shows", dragonShown(ctx, e.getValue()), true);
            }
            setOn(ctx, DRAGON, "setEveryDragon", false);
            ctx.waitFor(mc -> !"DEAD".equals(dragonState("RED")), 400);
            String states = ctx.computeOnClient(mc -> {
                StringBuilder b = new StringBuilder();
                for (String d : new String[]{"RED", "ORANGE", "GREEN", "BLUE", "PURPLE"}) {
                    b.append(d).append(' ').append(dragonState(d)).append(' ');
                }
                return b.toString().trim();
            });
            println(CARDCASE, "with the Wither Dragons card off: " + states);
            int shown = 0;
            for (var e : byDragon.entrySet()) {
                boolean up = !states.contains(e.getKey().substring("P5_".length()) + " DEAD");
                shown += up ? 1 : 0;
                expect(f, "Show Every Dragon off: " + e.getKey() + " shows only while its dragon is up", dragonShown(ctx, e.getValue()), up);
            }
            expect(f, "some dragon is up and some is not", shown > 0 && shown < 5, true);
            long[] d = drawn(ctx);
            println(CARDCASE, "Show Every Dragon off, " + shown + " up: drew " + java.util.Arrays.toString(d));
            expect(f, "Show Every Dragon off: the living dragons' spots draw", d[0] > 0, true);
            String own = add(ctx, DRAGON, "addDragonSpot"), wither = add(ctx, CFG, "addWitherSpot");
            println(CARDCASE, "added at the dragons: " + own + "; wither '" + wither + "'");
            expect(f, "Add Spot Where You Aim at the dragons saves one for every dragon", own.contains("situation=ANY"), true);
            expect(f, "Wither Aim Spots saves nothing at the dragons", wither, "");
        } finally {
            for (var e : saved.entrySet()) {
                if (e.getValue() == null) {
                    Files.deleteIfExists(e.getKey());
                } else {
                    Files.write(e.getKey(), e.getValue());
                }
            }
            ctx.runOnClient(mc -> files.forEach(c -> ModUnderTest.staticCall(c, "load")));
            SimBossTests.cleanup(ctx);
        }
    }
}
