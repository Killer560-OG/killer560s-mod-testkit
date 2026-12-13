package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Clear's wither door click faces the door on BOTH looks (mod doorface-1202, cheat build; killer560 2026-12-02: "it does
 * not face the door whenever it goes to it. Or maybe it does that server side but not client side, it should do both").
 * One generated sim F7 with the plan of 1996-sim-key-door: he stands in room A in front of a shut wither door D, looking
 * AWAY from it, Door Only on, a key given. At the click the BODY (what every packet reports) and the CAMERA (the view the
 * screen draws) both point at the clicked lock block within 12 degrees, and 6 ticks later the camera still does (it is not
 * snapped back to where he looked before). On the base the camera never turns, so the view reads about 180 degrees off.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcDoorFace1202Tests implements FabricClientGameTest {
    private static final String FACE = "1202-ac-doorface";
    /** Mod ac-auditfix-1210: knocked out of reach while he waits at the door, Auto Clear goes back in and never stops. */
    private static final String BACK = "1210-ac-doorback";
    private String NAME;

    /** A drawn floor (slot = row * 6 + column, rooms anchored at their top-left cell) with {@code room} turned by
     *  {@code rotation}; he stands in {@code room} and Auto Clear is sent to {@code behind} through their wither door. */
    record Pin(String name, Map<Integer, String> placements, String room, int rotation, String behind) {
        @Override
        public String toString() {
            return name + " " + room + "@" + rotation + " -> " + behind;
        }
    }

    private static final Map<Integer, String> CRYPT_FLOOR = Map.of(6, "Entrance", 12, "Crypt", 18, "Lots Of Floors",
            24, "Gravel", 30, "Blood");
    /** The floor 1210-ac-doorback drew when it failed: 5 blocks back from Crypt's door stand is inside its wall. */
    private static final List<Pin> PINS = List.of(
            new Pin("1212-ac-doorapproach-crypt", CRYPT_FLOOR, "Crypt", 0, "Lots Of Floors"));
    private Pin pin;
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final Pattern CLICK = Pattern.compile("clicked wither door \\d+ at (-?\\d+), (-?\\d+), (-?\\d+) with");
    private static final double MAX_DEGREES = 12.0;

    private final List<String> all = new ArrayList<>();
    private int renderBefore;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (Pin p : PINS) {
            if (!Scenario.skip(p.name())) {
                NAME = p.name();
                pin = p;
                all.clear();
                one(ctx);
                failed.addAll(all);
            }
        }
        pin = null;
        for (String name : new String[]{FACE, BACK}) {
            if (!Scenario.skip(name)) {
                NAME = name;
                all.clear();
                one(ctx);
                failed.addAll(all);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private void one(ClientGameTestContext ctx) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        try {
            body(ctx);
        } catch (Throwable t) {
            all.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> {
                try {
                    Object c = ModUnderTest.config(AUTO_CONFIG);
                    ModUnderTest.set(c, "setEnabled", false);
                    ModUnderTest.set(c, "setDoorOnly", false);
                } catch (Throwable ignored) {
                    // cleanup never replaces a verdict
                }
            });
            clearOnEntry(ctx, true);
            SimKeyDoorTests.leave(ctx);
        }
    }

    private void body(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        clearKeySlot(ctx);   // a key left by an earlier floor of this client opens the door before he ever waits there
        long before = Scenario.simBuildCount(ctx);
        Pin pinned = pin;
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (pinned != null) {
                buildPinned(mc, pinned);
                return;
            }
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 2400);
        ctx.waitTicks(40);
        SimKeyDoorTests.Plan p = ctx.computeOnClient(mc -> pinned != null ? pinnedPlan(pinned) : SimKeyDoorTests.plan(mc));
        System.out.println("[" + NAME + "] plan: " + p + " code " + ctx.computeOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "mapCode")));
        if (p.problem != null) {
            row(NAME, false, "premise: " + p.problem);
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "resetSimVisits"));
        String behind = null;
        if (!NAME.equals(FACE)) {
            clearOnEntry(ctx, false);   // or the visit below clears the room Auto Clear is then sent to
            // Both sides of the door are visited first, or Auto Clear goes to fetch a key room's key instead.
            ctx.runOnClient(mc -> swapSides(p));
            behind = p.nameA;
            SimKeyDoorTests.place(ctx, ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.openDoor)));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> swapSides(p));
        }
        double[] at = ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.openDoor));
        SimKeyDoorTests.place(ctx, at);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class},
                new Object[]{mc, p.openDoor}));
        BlockPos dBlock = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.openDoor));
        ctx.waitFor(mc -> !mc.level.getBlockState(dBlock).isAir(), 400);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setDoorOnly", NAME.equals(FACE));
        });
        giveItem(ctx, 0, "ASPECT_OF_THE_VOID");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));

        // No key yet: it walks to the door and waits there. Turn him AWAY from the door, then give the key.
        long mark = LogTap.mark();
        if (NAME.equals(FACE)) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        } else {
            // Out of reach at the start, so he gets there by Auto Clear's own trip: that is what it remembers as done.
            moveAway(ctx, Vec3.atCenterOf(dBlock.above()), 5.0);
            ctx.waitTicks(20);
            String room = behind;
            System.out.println("[" + NAME + "] standing in " + p.nameA + ", clearing " + room + " behind the door");
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "clearRoom",
                    new Class<?>[]{String.class, Runnable.class, java.util.function.Consumer.class},
                    new Object[]{room, (Runnable) () -> { }, (java.util.function.Consumer<String>) why -> { }}));
        }
        boolean waiting = false;
        boolean gaveUp = false;
        for (int t = 0; t < 900 && !waiting; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                waiting |= l.contains("with no key - waiting");
                gaveUp |= l.contains("gave up on wither door");
            }
        }
        if (gaveUp) {
            row(NAME, false, "Auto Clear gave the door up (no etherwarp path) before it reached it; waiting at the door " + waiting);
            return;
        }
        ctx.waitTicks(40);
        Vec3 doorAt = Vec3.atCenterOf(dBlock.above());
        if (!NAME.equals(FACE)) {
            knockedBack(ctx, doorAt, waiting);
            return;
        }
        double awayYaw = ctx.computeOnClient(mc -> {
            Vec3 d = doorAt.subtract(mc.player.getEyePosition());
            return Math.toDegrees(Math.atan2(-d.x, d.z)) + 180.0;
        });
        ctx.runOnClient(mc -> {
            mc.player.setYRot((float) awayYaw);
            mc.player.setYHeadRot((float) awayYaw);
            mc.player.setXRot(0f);
        });
        ctx.waitTicks(5);
        double startOff = ctx.computeOnClient(mc -> viewAngle(mc, doorAt));
        long keyMark = LogTap.mark();
        giveKey(ctx);
        BlockPos clicked = null;
        for (int t = 0; t < 120 && clicked == null; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(keyMark)) {
                Matcher m = CLICK.matcher(l);
                if (m.find()) {
                    clicked = new BlockPos(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                }
            }
        }
        if (clicked == null) {
            row(NAME, false, "the door was never clicked after the key (waiting at the door " + waiting + ")");
            return;
        }
        Vec3 lockAt = Vec3.atCenterOf(clicked);
        double bodyOff = ctx.computeOnClient(mc -> bodyAngle(mc, lockAt));
        double viewOff = ctx.computeOnClient(mc -> viewAngle(mc, lockAt));
        ctx.waitTicks(6);
        double viewLater = ctx.computeOnClient(mc -> viewAngle(mc, lockAt));
        row(NAME, startOff > 90 && bodyOff <= MAX_DEGREES && viewOff <= MAX_DEGREES && viewLater <= MAX_DEGREES,
                String.format(java.util.Locale.US, "before the key he looked %.0f deg away from the door; at the click (%s) the body is %.1f deg and the camera %.1f deg "
                        + "off the lock, 6 ticks later the camera %.1f deg (limit %.0f)", startOff, clicked.toShortString(), bodyOff,
                        viewOff, viewLater, MAX_DEGREES));
    }

    /** A server teleport puts him 5 blocks further from the door while he waits for the key; then the key comes. */
    private void knockedBack(ClientGameTestContext ctx, Vec3 doorAt, boolean waiting) {
        Vec3 was = ctx.computeOnClient(mc -> mc.player.position());
        long mark = LogTap.mark();
        moveAway(ctx, doorAt, 5.0);
        ctx.waitTicks(3);
        double far = ctx.computeOnClient(mc -> mc.player.position().distanceTo(was));
        ctx.waitTicks(10);
        giveKey(ctx);
        boolean clicked = false;
        for (int t = 0; t < 400 && !clicked; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                clicked |= CLICK.matcher(l).find();
            }
        }
        boolean stopped = false;
        boolean corrected = false;
        for (String l : LogTap.since(mark)) {
            stopped |= l.contains("out of reach from where the map put you");
            corrected |= l.contains("[AutoClear] server correction");
        }
        row(NAME, waiting && far > 2.0 && clicked && !stopped, String.format(java.util.Locale.US,
                "waited at the door %s, moved %.1f blocks back (reported as a correction %s), stopped out of reach %s, "
                        + "door clicked after the key %s", waiting, far, corrected, stopped, clicked));
    }

    /** A server teleport up to {@code blocks} further from the door than he stands, never into a wall: 5 blocks back
     *  put him inside Crypt's wall, where no etherwarp starts and Auto Clear rightly gave the door up. */
    private static void moveAway(ClientGameTestContext ctx, Vec3 doorAt, double blocks) {
        Vec3 was = ctx.computeOnClient(mc -> mc.player.position());
        Vec3 dir = new Vec3(was.x - doorAt.x, 0, was.z - doorAt.z).normalize();
        double free = ctx.computeOnClient(mc -> {
            double d = 0;
            while (d + 0.25 <= blocks && mc.level.noCollision(mc.player,
                    mc.player.getBoundingBox().move(dir.scale(d + 0.25)).move(0, 0.1, 0))) {
                d += 0.25;
            }
            return d;
        });
        if (free < blocks) {
            System.out.printf(java.util.Locale.US, "[moveAway] a wall %.2f blocks back - moved %.2f, not %.1f%n", free, free, blocks);
        }
        Vec3 to = was.add(dir.scale(free));
        AtomicReference<Boolean> moved = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(to.x, to.y + 0.1, to.z);
                }
                moved.set(sp != null);
            });
        });
        ctx.waitFor(mc -> moved.get() != null, 100);
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "setClearRoomsOnEntry",
                new Class<?>[]{boolean.class}, new Object[]{on}));
    }

    /** Makes the plan's room A the one on the other side of the door. */
    private static void swapSides(SimKeyDoorTests.Plan p) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int x = p.openDoor % 11;
        int[] cells = x % 2 == 1 ? new int[]{p.openDoor - 1, p.openDoor + 1} : new int[]{p.openDoor - 11, p.openDoor + 11};
        for (int cell : cells) {
            int r = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{cell});
            if (r >= 0 && r != p.roomA) {
                p.roomA = r;
                p.nameA = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
                p.tilesA = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r});
                return;
            }
        }
        throw new AssertionError("no room behind door " + p.openDoor);
    }

    /** Builds the pin's drawn floor with its room turned (the map editor builds every room unturned). */
    private static void buildPinned(Minecraft mc, Pin pin) {
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "planExplicit", new Class<?>[]{Map.class}, new Object[]{pin.placements()});
        Object decoded = ModUnderTest.call(planned, "decoded", new Class<?>[0], new Object[0]);
        String[] names = (String[]) ModUnderTest.call(decoded, "nameTable", new Class<?>[0], new Object[0]);
        int[] cellRoom = (int[]) ModUnderTest.call(decoded, "cellRoom", new Class<?>[0], new Object[0]);
        int[] cellRotation = (int[]) ModUnderTest.call(decoded, "cellRotation", new Class<?>[0], new Object[0]);
        int id = java.util.Arrays.asList(names).indexOf(pin.room());
        for (int c = 0; c < cellRoom.length; c++) {
            if (id >= 0 && cellRoom[c] == id) {
                cellRotation[c] = pin.rotation();
            }
        }
        String code = (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                new Class<?>[]{decoded.getClass()}, new Object[]{decoded});
        java.util.function.Consumer<Minecraft> build = c -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{c, code});
        ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                java.util.function.Consumer.class, String.class}, new Object[]{mc, code, build, "Generating Floor 7"});
    }

    /** The pin's room, its door into {@code behind}, and any other door of it as the decoy. */
    private static SimKeyDoorTests.Plan pinnedPlan(Pin pin) {
        SimKeyDoorTests.Plan p = new SimKeyDoorTests.Plan();
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int rooms = (Integer) SimKeyDoorTests.inv(layout, "roomCount");
        int behind = -1;
        for (int r = 0; r < rooms; r++) {
            String n = (String) SimKeyDoorTests.inv(layout, "name", r);
            if (pin.room().equals(n)) {
                p.roomA = r;
                p.nameA = n;
            } else if (pin.behind().equals(n)) {
                behind = r;
            }
        }
        if (p.roomA < 0 || behind < 0) {
            p.problem = "the drawn floor lacks " + pin.room() + " or " + pin.behind();
            return p;
        }
        p.tilesA = (int[]) SimKeyDoorTests.inv(layout, "tiles", p.roomA);
        for (int tile : p.tilesA) {
            int x = tile % 11, z = tile / 11;
            for (int[] d : new int[][]{{0, -1}, {0, 1}, {1, 0}, {-1, 0}}) {
                int nx = x + 2 * d[0], nz = z + 2 * d[1];
                if (nx < 0 || nx > 10 || nz < 0 || nz > 10) continue;
                int door = (z + d[1]) * 11 + (x + d[0]);
                int next = (Integer) SimKeyDoorTests.inv(layout, "roomOfCell", nz * 11 + nx);
                if ((Boolean) SimKeyDoorTests.inv(layout, "isDoor", door) && next >= 0 && next != p.roomA) {
                    if (next == behind) {
                        p.openDoor = door;
                    } else {
                        p.decoyDoor = door;
                    }
                }
            }
        }
        if (p.openDoor < 0) {
            p.problem = "no door from " + pin.room() + " into " + pin.behind();
        }
        return p;
    }

    private static double angle(Vec3 eye, float yaw, float pitch, Vec3 target) {
        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        Vec3 look = new Vec3(-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr));
        Vec3 to = target.subtract(eye).normalize();
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, look.dot(to)))));
    }

    /** Degrees between the BODY's look (what the movement packets report) and the target. */
    private static double bodyAngle(Minecraft mc, Vec3 target) {
        return angle(mc.player.getEyePosition(), mc.player.getYRot(), mc.player.getXRot(), target);
    }

    /** Degrees between the CAMERA's look (what the screen draws: the held view while the mod turns the body) and the target. */
    private static double viewAngle(Minecraft mc, Vec3 target) {
        return angle(mc.player.getEyePosition(), mc.player.getViewYRot(1f), mc.player.getViewXRot(1f), target);
    }

    private static void giveItem(ClientGameTestContext ctx, int slot, String id) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(slot, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{id}));
                }
                done.set(sp != null);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
    }

    private static void clearKeySlot(ClientGameTestContext ctx) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            if (server == null || mc.player == null) {
                done.set(false);   // no world yet: nothing left from an earlier floor
                return;
            }
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(3, ItemStack.EMPTY);
                }
                done.set(sp != null);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
    }

    private static void giveKey(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(3, (ItemStack) ModUnderTest.staticCall(SIM_DOORS, "createWitherKey"));
                }
                given.set(sp != null);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 100);
    }

    private void row(String name, boolean pass, String detail) {
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
