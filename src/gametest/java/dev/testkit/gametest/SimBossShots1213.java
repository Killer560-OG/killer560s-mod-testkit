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

/**
 * F7 Spots' built-in boss shots (lbaim-1213, killer560 2026-12-13: Last Breath spots for Storm's high crush under the purple
 * pillar, tank and archer, Goldor from i4 for Berserker, the F7 Mage beam; class rules for the P5 spots; one built-in walk-to
 * spot). Each needs the mod's {@code f7spots.BossShot}, so all three fail on a jar without it.
 * <ul>
 * <li>{@code 1213-boss-lbshots}: every arrow shot flown by the sim server's own arrow physics (a summoned arrow with the
 * look the crosshair marker gives at full charge, 3 blocks a tick from 0.1 under the eye) passes within 0.5 of its target
 * before any block stops it (Storm's pillar stepped once to y 174, as at a high crush); the beam line meets no block; the
 * targets are the sim's own purple pillar centre and Goldor's spawn; the markers draw near the stand spot only.</li>
 * <li>{@code 1213-boss-shotfilter}: which shot shows for every floor x class x Only Show On M7 x Show i4 Spot In F7, the
 * dragon Last Breath points for Mage/Healer/Tank only and the arrow-stack points for Berserker/Archer only.</li>
 * <li>{@code 1213-boss-walkbuiltin}: the one built-in walk-to spot, an old saved list cleared once into the backup file
 * with later adds kept, and Fit To Block Shape's half-high box on the slab under it.</li>
 * </ul>
 */
final class SimBossShots1213 {

    static final String SHOTS = "1213-boss-lbshots";
    static final String FILTER = "1213-boss-shotfilter";
    static final String WALK = "1213-boss-walkbuiltin";

    private static final String P = "com.killer560.hub.f7spots.";
    private static final String SHOT = P + "BossShot";
    private static final String CFG = P + "F7SpotsConfig";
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
        expect(f, "Storm's target is the sim's purple pillar centre (x)", fmt(storm.x), fmt(minX + 3.5));
        expect(f, "Storm's target is the sim's purple pillar centre (z)", fmt(storm.z), fmt(minZ + 3.5));
        Vec3 spawn = (Vec3) ModUnderTest.staticCall(FIGHT, "goldorTrack", new Class<?>[]{double.class},
                new Object[]{(double) field(FIGHT, "G_START_S")});
        println(SHOTS, "Goldor's sim spawn " + fmt(spawn.x) + " " + fmt(spawn.y) + " " + fmt(spawn.z) + ", target " + fmt(goldor.x)
                + " " + fmt(goldor.y) + " " + fmt(goldor.z));
        expect(f, "Goldor's target is within 0.05 of his sim spawn's hitbox middle",
                goldor.distanceTo(spawn.add(0, 1.75, 0)) <= 0.05, true);

        start(ctx, "P2", true);
        try {
            ctx.runOnClient(mc -> {
                set("setAimSpots", true);
                set("setAimAllClasses", true);
                set("setAimAllSituations", true);
            });
            // Drawn near the tank spot, crosshair only within 3 blocks of it.
            tp(ctx, 57.3, 169.0, 64.7, -90f, 0f);
            ctx.waitTicks(10);
            int[] near = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(RENDER, "drawnForTest"));
            tp(ctx, 47.5, 169.0, 65.5, -90f, 0f);
            ctx.waitTicks(10);
            int[] far = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(RENDER, "drawnForTest"));
            println(SHOTS, "drawn at the tank spot: " + near[0] + " shots, " + near[1] + " crosshairs; 10 blocks off: "
                    + far[0] + " shots, " + far[1] + " crosshairs");
            expect(f, "M7 P2, all classes: the three M7 shots' stand boxes draw", near[0], 3);
            expect(f, "at the tank spot only its crosshair draws", near[1], 1);
            expect(f, "10 blocks off the stand spots no crosshair draws", far[1], 0);
            // Storm's purple pillar stepped once (bottom 174), as when it pins him at a high crush; the player out of the way.
            SimBossTests.command(ctx, "fill " + minX + " 174 " + minZ + " " + (minX + 6) + " 174 " + (minZ + 6)
                    + " minecraft:polished_diorite");
            tp(ctx, 47.5, 169.0, 58.5, 0f, 0f);
            for (Object s : shotList()) {
                if (((Vec3) get(s, "target")).equals(storm)) {
                    fly(ctx, f, s);
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                set("setAimSpots", false);
                set("setAimAllClasses", false);
                set("setAimAllSituations", false);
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
                return new boolean[]{(boolean) cfgClass.getMethod("isAimM7Only").invoke(c),
                        (boolean) cfgClass.getMethod("isAimI4InF7").invoke(c),
                        (boolean) cfgClass.getMethod("isAimAllClasses").invoke(c),
                        (boolean) cfgClass.getMethod("isAimAllSituations").invoke(c)};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        int checked = 0;
        try {
            ctx.runOnClient(mc -> {
                set("setAimAllClasses", false);
                set("setAimAllSituations", false);
            });
            for (String floor : new String[]{"F7", "M7"}) {
                for (Object cls : classes) {
                    String cn = ((Enum<?>) cls).name();
                    for (boolean m7only : new boolean[]{false, true}) {
                        for (boolean i4f7 : new boolean[]{false, true}) {
                            ctx.runOnClient(mc -> {
                                set("setAimM7Only", m7only);
                                set("setAimI4InF7", i4f7);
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
                set("setAimM7Only", false);
                set("setAimI4InF7", false);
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
                set("setAimM7Only", saved[0]);
                set("setAimI4InF7", saved[1]);
                set("setAimAllClasses", saved[2]);
                set("setAimAllSituations", saved[3]);
            });
        }
    }

    // ---- 1213-boss-walkbuiltin ----

    private static void walk(ClientGameTestContext ctx, List<String> f) throws Exception {
        Object built = Class.forName(P + "WalkWaypoint").getField("BUILT_IN").get(null);
        expect(f, "the built-in walk-to spot", fmt((double) get(built, "x")) + " " + fmt((double) get(built, "y")) + " "
                + fmt((double) get(built, "z")) + " " + get(built, "phase"), "93.500 164.500 94.500 P2");
        Path file = (Path) field(CFG, "CONFIG_PATH");
        Path backup = (Path) field(CFG, "WALK_BACKUP");
        String before = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
        try {
            Files.deleteIfExists(backup);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"walkWaypoints\": true, \"walkWaypointList\": [{\"x\": 93.0, \"y\": 164.0, \"z\": 94.0,"
                    + " \"label\": \"Spot 1\", \"phase\": \"P2\", \"floor\": \"M7\", \"color\": 0}]}", StandardCharsets.UTF_8);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CFG, "load"));
            expect(f, "an old saved walk-to list is cleared on load", walkCount(ctx), 0);
            String b = Files.exists(backup) ? Files.readString(backup, StandardCharsets.UTF_8) : "";
            expect(f, "the old list is in the backup file", b.contains("Spot 1"), true);
            expect(f, "the config now carries walkListVersion 1",
                    Files.readString(file, StandardCharsets.UTF_8).contains("\"walkListVersion\": 1"), true);
            ctx.runOnClient(mc -> {
                try {
                    Object c = cfg();
                    Class<?> w = Class.forName(P + "WalkWaypoint");
                    Object wp = w.getConstructors()[0].newInstance(10.0, 170.0, 10.0, "Mine", 0, "P2", "BOTH");
                    c.getClass().getMethod("addWalkWaypoint", w).invoke(c, wp);
                    c.getClass().getMethod("save").invoke(c);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                ModUnderTest.staticCall(CFG, "load");
            });
            expect(f, "a spot added after the update stays after a reload", walkCount(ctx), 1);
        } finally {
            if (before == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, before, StandardCharsets.UTF_8);
            }
            Files.deleteIfExists(backup);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CFG, "load"));
        }
        start(ctx, "P2", false);
        try {
            tp(ctx, 93.5, 164.5, 94.5, 0f, 0f);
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
        return ctx.computeOnClient(mc -> {
            try {
                Object c = cfg();
                return ((List<?>) c.getClass().getMethod("getWalkWaypoints").invoke(c)).size();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
