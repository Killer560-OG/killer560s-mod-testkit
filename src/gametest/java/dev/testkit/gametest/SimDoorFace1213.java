package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * face-door-1212 (killer560: "for anything about facing wither doors it needs to face the wither door the tick it
 * arrives"). On the SimWitherKeyUnseenTests floor (one shut wither door D, a key in hand), a trip ends at D and the look
 * the server holds at the END of the client tick that accepted the trip's last landing must strike D's blocks from the
 * landing. Ticks are cut by the client's own client_tick_end packets, so the teleport accept (sent from the packet
 * handler before the tick) and that tick's movement packet are one tick.
 * <ul>
 *   <li>1213-sim-ap-door-face: Dungeons Autopilot's door trip with Face Door on Arrival on.</li>
 *   <li>1213-sim-{ap,ac}-door-face-off: the option off and the click held; no turn to the door on the landing tick.</li>
 *   <li>1213-sim-ac-door-face: Auto Clear's door trip with Face Door on Arrival on.</li>
 *   <li>1213-sim-ac-door-face-unmade: Auto Clear's door trip with the click held for the mobs behind the door.</li>
 *   <li>1213-sim-imap-door-face: the Interactive Map's door press with Face Door on Arrival on.</li>
 * </ul>
 */
final class SimDoorFace1213 {

    static final String AP = "1213-sim-ap-door-face";
    static final String AC = "1213-sim-ac-door-face";
    static final String IMAP = "1213-sim-imap-door-face";
    /** Auto Clear at the door while its click waits for the mobs behind it (KeyRooms.unmadeBehind). */
    static final String AC_UNMADE = "1213-sim-ac-door-face-unmade";
    /** Face Door on Arrival off, click held for the mobs behind: the look must not go to the door on landing. */
    static final String AC_OFF = "1213-sim-ac-door-face-off";
    static final String AP_OFF = "1213-sim-ap-door-face-off";
    private static final Pattern AP_AT = Pattern.compile("\\[AutoSecret\\] at the wither door at cell (\\d+)");
    private static final Pattern AC_TRIP = Pattern.compile("\\[AutoClear\\] trip to wither door (\\d+)");
    private static final Pattern AC_CLICK = Pattern.compile("\\[AutoClear\\] clicked wither door (\\d+)");
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";

    /** One packet: kind 0 accept, 1 movement, 2 the test's marker; NaN for a field the packet lacks. */
    private record W(int kind, int tick, double x, double y, double z, float yaw, float pitch) {
    }

    private static final List<W> WIRE = new ArrayList<>();
    private static int tick;

    private SimDoorFace1213() {
    }

    private static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("no class " + name, e);
        }
    }

    static boolean named(String label) {
        return AP.equals(label) || AC.equals(label) || AC_UNMADE.equals(label) || IMAP.equals(label)
                || AC_OFF.equals(label) || AP_OFF.equals(label);
    }

    private static void startWire() {
        synchronized (WIRE) {
            WIRE.clear();
            tick = 0;
        }
        PacketTrace.tap = p -> {
            synchronized (WIRE) {
                if (p instanceof ServerboundClientTickEndPacket) {
                    tick++;
                } else if (p instanceof ServerboundAcceptTeleportationPacket) {
                    WIRE.add(new W(0, tick, Double.NaN, Double.NaN, Double.NaN, Float.NaN, Float.NaN));
                } else if (p instanceof ServerboundMovePlayerPacket m) {
                    WIRE.add(new W(1, tick, m.hasPosition() ? m.getX(0) : Double.NaN, m.hasPosition() ? m.getY(0) : Double.NaN,
                            m.hasPosition() ? m.getZ(0) : Double.NaN, m.hasRotation() ? m.getYRot(0f) : Float.NaN,
                            m.hasRotation() ? m.getXRot(0f) : Float.NaN));
                }
            }
        };
    }

    private static void marker() {
        synchronized (WIRE) {
            WIRE.add(new W(2, tick, Double.NaN, Double.NaN, Double.NaN, Float.NaN, Float.NaN));
        }
    }

    static void run(ClientGameTestContext ctx, List<String> failures, String label, SimWitherKeyUnseenTests.Setup setup,
                    boolean pilot) {
        boolean imap = IMAP.equals(label);
        boolean off = AC_OFF.equals(label) || AP_OFF.equals(label);
        boolean on = AP.equals(label) || AC.equals(label) || AC_UNMADE.equals(label);
        Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
        Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
        ctx.runOnClient(mc -> {
            ModUnderTest.set(as, "setFaceDoorOnArrival", on);
            ModUnderTest.set(map, "setFaceDoorOnArrival", imap);
            startWire();
        });
        long mark = LogTap.mark();
        int cell = -1;
        try {
            if (imap) {
                cell = setup.door();
                final int d = cell;
                int seq = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXEC, "arrivalSeq"));
                boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                        "com.killer560.hub.livemap.autoclear.AutoClearUtils", "pathToDoor",
                        new Class<?>[]{cls(LAYOUT), int.class, boolean.class},
                        new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), d, true}));
                if (!started) {
                    failures.add(label + ": the premise failed (the map would not path to door " + d + ")");
                    return;
                }
                for (int t = 0; t < 400 && ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXEC, "arrivalSeq")) == seq; t++) {
                    ctx.waitTicks(1);
                }
            } else {
                ctx.runOnClient(mc -> {
                    if (pilot) {
                        ModUnderTest.staticCall("com.killer560.hub.autosecret.DungeonsAutopilot", "setOn",
                                new Class<?>[]{boolean.class}, new Object[]{true});
                    } else {
                        ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "start");
                    }
                });
                Pattern p = pilot ? AP_AT : AC_TRIP;
                boolean clicked = false;
                for (int t = 0; t < 2400 && !clicked; t++) {
                    ctx.waitTicks(1);
                    for (String l : LogTap.since(mark)) {
                        Matcher m = p.matcher(l);
                        if (cell < 0 && m.find()) {
                            cell = Integer.parseInt(m.group(1));
                            if (pilot) {
                                clicked = true;
                            }
                        }
                        Matcher c = AC_CLICK.matcher(l);
                        if (!pilot && cell >= 0 && c.find() && Integer.parseInt(c.group(1)) == cell) {
                            clicked = true;
                        }
                    }
                }
                if (cell < 0) {
                    failures.add(label + ": the premise failed (no trip to a wither door in 2400 ticks)");
                    return;
                }
            }
            ctx.runOnClient(mc -> marker());
            ctx.waitTicks(20);
        } finally {
            PacketTrace.tap = null;
            ctx.runOnClient(mc -> {
                ModUnderTest.set(as, "setFaceDoorOnArrival", false);
                ModUnderTest.set(map, "setFaceDoorOnArrival", false);
                ModUnderTest.staticCall("com.killer560.hub.autosecret.DungeonsAutopilot", "setOn",
                        new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "cancel");
            });
        }
        final int door = cell;
        BlockPos lock = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{door}));
        List<W> wire;
        synchronized (WIRE) {
            wire = List.copyOf(WIRE);
        }
        String v = judge(wire, lock, door / 11 % 2 == 0, off);
        SimWitherKeyUnseenTests.println(label + ": door " + door + " lock " + lock.toShortString() + " - " + v);
        boolean pass = off ? !v.startsWith("OK") && !v.startsWith("the premise") : v.startsWith("OK");
        if (!pass) {
            failures.add(label + ": " + (off ? "Face Door on Arrival is off, yet " : "") + v);
        }
    }

    /**
     * The trip's landing = the last teleport accept before the marker; its tick = arrival. The look the server holds at the
     * end of each tick from there on is replayed from the movement packets; the first tick whose look, from the landing's
     * eye (standing or crouched), strikes the door's 3x4 opening must be the arrival tick.
     * {@code alongX}: the door stands between two rooms side by side on X. The sim's shut door is one block deep, and he can land
     * in its frame, a block from it.
     * With {@code turned} only a look other than the last warp's own counts: that one may point at the door by itself.
     */
    static String judge(List<W> wire, BlockPos lock, boolean alongX, boolean turned) {
        int m = -1;
        for (int i = 0; i < wire.size(); i++) {
            if (wire.get(i).kind() == 2) {
                m = i;
                break;
            }
        }
        int a = -1;
        for (int i = m - 1; i >= 0; i--) {
            if (wire.get(i).kind() == 0) {
                a = i;
                break;
            }
        }
        if (a < 0) {
            return "the premise failed (no teleport accept before he reached the door: no trip landed there)";
        }
        int arrival = wire.get(a).tick();
        double x = Double.NaN, y = Double.NaN, z = Double.NaN;
        float yaw = Float.NaN, pitch = Float.NaN;
        AABB box = new AABB(lock).expandTowards(0, 3, 0).inflate(alongX ? 0 : 1, 0, alongX ? 1 : 0);
        int firstHit = -1;
        float warpYaw = Float.NaN, warpPitch = Float.NaN;
        Vec3 landed = null;
        for (int i = 0; i < wire.size() && firstHit < 0; i++) {
            W w = wire.get(i);
            if (w.kind() == 1) {
                if (!Double.isNaN(w.x())) {
                    x = w.x();
                    y = w.y();
                    z = w.z();
                }
                if (!Float.isNaN(w.yaw())) {
                    yaw = w.yaw();
                    pitch = w.pitch();
                }
                if (i > a && landed == null && !Double.isNaN(w.x())) {
                    landed = new Vec3(x, y, z);
                }
            }
            if (i == a) {
                warpYaw = yaw;
                warpPitch = pitch;
            }
            boolean tickEnds = i + 1 >= wire.size() || wire.get(i + 1).tick() != w.tick();
            if (i >= a && tickEnds && !Double.isNaN(x) && !Float.isNaN(yaw)
                    && !(turned && yaw == warpYaw && pitch == warpPitch) && strikes(box, x, y, z, yaw, pitch)) {
                firstHit = w.tick();
            }
        }
        if (landed == null || Math.hypot(landed.x - lock.getX() - 0.5, landed.z - lock.getZ() - 0.5) > 8) {
            return "the premise failed (the last landing " + landed + " is not by the door)";
        }
        String at = String.format(Locale.ROOT, "landed %.1f %.1f %.1f, accept on tick %d", landed.x, landed.y, landed.z, arrival);
        if (firstHit < 0) {
            return "the look never struck the door after the landing (" + at + ", last look " + yaw + "/" + pitch + ")";
        }
        int late = firstHit - arrival;
        return late == 0 ? "OK the look struck the door in the arrival tick (" + at + ")"
                : "the look struck the door " + late + " tick(s) after the arrival tick (" + at + ")";
    }

    private static boolean strikes(AABB box, double x, double y, double z, float yaw, float pitch) {
        double ry = Math.toRadians(yaw);
        double rp = Math.toRadians(pitch);
        Vec3 dir = new Vec3(-Math.sin(ry) * Math.cos(rp), -Math.sin(rp), Math.cos(ry) * Math.cos(rp));
        for (double eye : new double[]{1.62, 1.27}) {
            Vec3 from = new Vec3(x, y + eye, z);
            if (box.clip(from, from.add(dir.scale(12))).isPresent()) {
                return true;
            }
        }
        return false;
    }
}
