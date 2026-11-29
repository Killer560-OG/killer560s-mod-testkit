package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1129-sim-blockinsta-hold, -mob, -off, -auto</b> (mod blockinsta-1129; killer560, 2026-11-29: "for block instaclear add it
 * as an option"). Insta Clear Warning's Block Insta Clear Doors holds back HIS click (Minecraft.startUseItem / startAttack)
 * on a shut wither door while the room behind it has no mob loaded and nobody has stood 15 ticks in the tile in front of the
 * door. A generated F7 gives a leaf mob room X behind a shut wither door D from a mob room K ({@code SimWitherKeyUnseenTests.pick});
 * he gets a Wither Key, stands in K a few blocks from D and clicks D's block with the real client methods.
 * <ul>
 *   <li><b>hold</b>: a right click and a left click right after arriving are held (counter, sound, D still shut 30 ticks
 *       later); the same click once he has stood 15 ticks in K opens D. A click at the BLOOD door is not counted.</li>
 *   <li><b>mob</b>: a starred zombie stands in X: the first click goes through at once (stood under 15 ticks), D opens.</li>
 *   <li><b>off</b>: the option off, the first click opens D.</li>
 *   <li><b>auto</b>: a held click, then {@code gameMode.useItemOn} on the same door (what Auto Clear, Auto Door Opener and the
 *       Autopilot send) opens D in the same state and holds nothing more.</li>
 * </ul>
 * Every row asserts the click was in the window it claims (stood under 15 ticks) and that D actually opened or stayed.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBlockInstaClearTests implements FabricClientGameTest {

    private static final String HOLD = "1129-sim-blockinsta-hold";
    private static final String MOB = "1129-sim-blockinsta-mob";
    private static final String OFF = "1129-sim-blockinsta-off";
    private static final String AUTO = "1129-sim-blockinsta-auto";
    private static final String TAG = "1129-blockinsta";
    private static final String BIC = "com.killer560.hub.instaclearwarning.BlockInstaClear";
    private static final String ICW_CONFIG = "com.killer560.hub.instaclearwarning.InstaClearWarningConfig";
    private static final String ALERTS = "com.killer560.hub.dungeonalerts.DungeonAlertsFeature";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_KEYS = "com.killer560.hub.roomsim.SimKeys";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String ITEM_IDENTITY = "com.killer560.hub.autoroutes.ItemIdentity";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Map<String, Boolean> rows = new LinkedHashMap<>();
        if (!System.getProperty("testkit.scenario", "").isBlank()) {
            for (String n : new String[]{HOLD, MOB, OFF, AUTO}) {
                if (Scenario.named(n)) {
                    rows.put(n, true);
                }
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.keySet().forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        ctx.waitTicks(40);
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failed = new ArrayList<>();
        try {
            for (String label : rows.keySet()) {
                List<String> failures = new ArrayList<>();
                try {
                    for (int i = 1; i <= 3; i++) {
                        List<String> mine = new ArrayList<>();
                        oneCase(ctx, mine, label);
                        boolean premise = !mine.isEmpty() && mine.stream().allMatch(f -> f.contains("the premise failed"));
                        if (!premise || i == 3) {
                            failures.addAll(mine);
                            break;
                        }
                        println(label + ": " + mine + " - a fresh floor (" + (i + 1) + " of 3)");
                    }
                } catch (Throwable t) {
                    failures.add("threw " + t);
                    t.printStackTrace(System.out);
                }
                boolean pass = failures.isEmpty();
                String detail = pass ? "acted as asserted" : String.join("; ", failures);
                System.out.println("[" + label + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
                Report.caseStarted(label);
                Report.caseFinished(label, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
                SuiteVerdict.finished(label);
                if (!pass) {
                    failed.add(label + ": " + detail);
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(ICW_CONFIG);
                ModUnderTest.set(cfg, "setBlockDoors", false);
                ModUnderTest.set(cfg, "setEnabled", false);
            });
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(failed.size() + " row(s) failed: " + String.join("; ", failed));
        }
    }

    private static void oneCase(ClientGameTestContext ctx, List<String> failures, String label) {
        SimWitherKeyUnseenTests.Setup s = null;
        List<SimAutoClearTests.Room> rooms = null;
        for (int attempt = 1; attempt <= 8 && s == null; attempt++) {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> {
                Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
                ModUnderTest.staticCall(FLOOR_GEN, "generate",
                        new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                        new Object[]{mc, floor, 3, 4});
            }));
            ctx.waitFor(mc -> mc.level != null);
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitTicks(80);
            SimAutoClearTests.awaitFloorChunks(ctx);
            rooms = SimAutoClearTests.floor(ctx);
            s = SimWitherKeyUnseenTests.pick(ctx, rooms);
            println(label + ": floor " + attempt + " - " + rooms.size() + " rooms; setup " + s);
        }
        if (s == null) {
            failures.add(label + ": no generated floor in 8 had a leaf mob room off a reachable mob room");
            return;
        }
        final SimWitherKeyUnseenTests.Setup setup = s;
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "clear"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        for (SimAutoClearTests.Room r : rooms) {
            if (r.mob() && !r.name().equals(setup.leaf())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(5);
        int doors = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_DOORS, "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, setup.leaf()}));
        ctx.waitTicks(40);
        SimAutoClearTests.Room roomX = rooms.stream().filter(x -> x.name().equals(setup.leaf())).findFirst().orElseThrow();
        int placed = label.equals(MOB) ? SimAutoClearTests.spawnIn(ctx, roomX, 1, false).size() : 0;
        ctx.waitTicks(30);
        int door = setup.door();
        if (doors != 1 || label.equals(MOB) && placed != 1 || !label.equals(MOB) && xHasMob(ctx, roomX)) {
            failures.add(label + ": the premise failed (" + doors + " wither door(s), " + placed + " mob(s) placed, mobs seen in X "
                    + xHasMob(ctx, roomX) + ")");
            return;
        }
        // ---- a Wither Key in hand ----
        long keyMark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                boolean.class}, new Object[]{mc, mc.player.position(), false}));
        boolean haveKey = false;
        for (int i = 0; i < 100 && !haveKey; i++) {
            ctx.waitTicks(1);
            haveKey = LogTap.since(keyMark).stream().anyMatch(l -> l.contains("has obtained Wither Key!"));
        }
        if (!haveKey) {
            failures.add(label + ": the premise failed (the Wither Key dropped at his feet was not picked up)");
            return;
        }
        ctx.runOnClient(mc -> {
            int slot = (Integer) ModUnderTest.staticCall(ITEM_IDENTITY, "findHotbarSlotById",
                    new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, String[].class},
                    new Object[]{mc.player, new String[]{"WITHER_KEY"}});
            if (slot >= 0) {
                mc.player.getInventory().setSelectedSlot(slot);
            }
        });
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(ICW_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setBlockDoors", !label.equals(OFF));
        });

        // ---- the geometry: where he stands in K and what he looks at ----
        Object layout = ctx.computeOnClient(mc -> ModUnderTest.staticCall(LAYOUT, "capture"));
        int[] sides = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(KEY_ROOMS, "sideCells",
                new Class<?>[]{int.class}, new Object[]{door}));
        int kCell = -1;
        for (int c : sides) {
            int room = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{c});
            String name = room < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{room});
            if (setup.key().equals(name)) {
                kCell = c;
            }
        }
        if (kCell < 0) {
            failures.add(label + ": the premise failed (no door side is room " + setup.key() + ")");
            return;
        }
        final int kCellF = kCell;
        BlockPos db = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{door}));
        BlockPos kc = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{kCellF}));
        int dx = Integer.signum(kc.getX() - db.getX());
        int dz = Integer.signum(kc.getZ() - db.getZ());
        Direction face = dx > 0 ? Direction.EAST : dx < 0 ? Direction.WEST : dz > 0 ? Direction.SOUTH : Direction.NORTH;
        BlockPos hitBlock = db.above();
        Vec3 stand = new Vec3(db.getX() + 0.5 + dx * 3, db.getY(), db.getZ() + 0.5 + dz * 3);
        float yaw = dx > 0 ? 90f : dx < 0 ? -90f : dz > 0 ? 180f : 0f;
        int[] cells = {kCellF};

        // ---- a click on the BLOOD door is never counted (hit set by hand, nothing near it) ----
        int blood = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(
                ModUnderTest.staticCall(LAYOUT, "current"), "bloodDoor", new Class<?>[0], new Object[0]));
        if (label.equals(HOLD) && blood >= 0) {
            BlockPos bb = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                    new Class<?>[]{int.class}, new Object[]{blood})).above();
            int h0 = counter(ctx, "testHeld");
            int t0 = counter(ctx, "testLetThrough");
            click(ctx, bb, Direction.NORTH, "startUseItem");
            ctx.waitTicks(2);
            if (counter(ctx, "testHeld") != h0 || counter(ctx, "testLetThrough") != t0) {
                failures.add(label + ": a click on the blood door was counted (held " + counter(ctx, "testHeld") + " from " + h0 + ")");
            }
        }

        // ---- walk into K's tile in front of D ----
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(server.overworld(), stand.x, stand.y, stand.z, java.util.Set.of(), yaw, 0f, false);
                }
            });
        });
        for (int i = 0; i < 60 && !ctx.computeOnClient(mc -> mc.player.position().distanceTo(stand) < 0.6); i++) {
            ctx.waitTicks(1);
        }
        if (label.equals(MOB)) {
            for (int i = 0; i < 30 && !xHasMob(ctx, roomX); i++) {
                ctx.waitTicks(1);
            }
        }
        ctx.waitTicks(2);
        int stood = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BIC, "testStood",
                new Class<?>[]{int.class}, new Object[]{cells[0]}));
        if (stood < 1 && !label.equals(OFF) || stood >= 15) {
            String dbg = ctx.computeOnClient(mc -> "player " + mc.player.position() + " stand " + stand + " kc " + kc + " door " + db + " active " + ModUnderTest.config(ICW_CONFIG).getClass().getSimpleName() + " enabled " + ModUnderTest.getBoolean(ModUnderTest.config(ICW_CONFIG), "isEnabled") + " block " + ModUnderTest.getBoolean(ModUnderTest.config(ICW_CONFIG), "isBlockDoors") + " inDungeon " + ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "isInDungeon") + " boss " + ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature", "isInBoss"));
            failures.add(label + ": the premise failed (stood " + stood + " ticks in K when the first click was due; " + dbg + ")");
            return;
        }
        int held0 = counter(ctx, "testHeld");
        int through0 = counter(ctx, "testLetThrough");
        int sounds0 = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(ALERTS, "soundsPlayed"));
        println(label + ": door " + door + " kCell " + kCellF + " stood " + stood + " held " + held0 + " through " + through0);

        switch (label) {
            case HOLD -> {
                click(ctx, hitBlock, face, "startUseItem");
                ctx.waitTicks(10);
                click(ctx, hitBlock, face, "startAttack");
                ctx.waitTicks(30);
                int sounds = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(ALERTS, "soundsPlayed"));
                expect(failures, label, "clicks held", counter(ctx, "testHeld") - held0, 2);
                expect(failures, label, "clicks let through before 15 ticks", counter(ctx, "testLetThrough") - through0, 0);
                if (sounds <= sounds0) {
                    failures.add(label + ": no sound with the held click");
                }
                if (!shut(ctx, door)) {
                    failures.add(label + ": the door opened under a held click");
                }
                // 15 ticks of standing in K, then the same click goes through.
                for (int i = 0; i < 40 && !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(BIC, "testReady",
                        new Class<?>[]{int.class}, new Object[]{cells[0]})); i++) {
                    ctx.waitTicks(1);
                }
                int held1 = counter(ctx, "testHeld");
                click(ctx, hitBlock, face, "startUseItem");
                expectOpen(ctx, failures, label, door);
                expect(failures, label, "clicks held after 15 ticks", counter(ctx, "testHeld") - held1, 0);
                expect(failures, label, "clicks let through after 15 ticks", counter(ctx, "testLetThrough") - through0, 1);
            }
            case MOB, OFF -> {
                click(ctx, hitBlock, face, "startUseItem");
                expectOpen(ctx, failures, label, door);
                expect(failures, label, "clicks held", counter(ctx, "testHeld") - held0, 0);
                if (label.equals(MOB)) {
                    expect(failures, label, "clicks let through by the mob", counter(ctx, "testLetThrough") - through0, 1);
                }
            }
            case AUTO -> {
                click(ctx, hitBlock, face, "startUseItem");
                ctx.waitTicks(5);
                expect(failures, label, "manual clicks held", counter(ctx, "testHeld") - held0, 1);
                ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(hitBlock), face, hitBlock, false)));
                expectOpen(ctx, failures, label, door);
                expect(failures, label, "clicks held in all", counter(ctx, "testHeld") - held0, 1);
            }
            default -> failures.add(label + ": unknown row");
        }
    }

    /** One of his real clicks: the hit result set on the client thread, then the private Minecraft method. */
    private static void click(ClientGameTestContext ctx, BlockPos pos, Direction face, String method) {
        ctx.runOnClient(mc -> {
            mc.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
            try {
                var m = Minecraft.class.getDeclaredMethod(method);
                m.setAccessible(true);
                m.invoke(mc);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not call Minecraft." + method, e);
            }
        });
    }

    private static boolean xHasMob(ClientGameTestContext ctx, SimAutoClearTests.Room x) {
        return ctx.computeOnClient(mc -> {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof Mob && Math.abs(e.getX() - x.x()) <= 15 && Math.abs(e.getZ() - x.z()) <= 15) {
                    return true;
                }
            }
            return false;
        });
    }

    private static int counter(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BIC, name));
    }

    private static boolean shut(ClientGameTestContext ctx, int door) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(LAYOUT, "doorShut",
                new Class<?>[]{int.class, boolean.class}, new Object[]{door, false}));
    }

    private static void expectOpen(ClientGameTestContext ctx, List<String> failures, String label, int door) {
        for (int i = 0; i < 120 && shut(ctx, door); i++) {
            ctx.waitTicks(1);
        }
        if (shut(ctx, door)) {
            failures.add(label + ": the door did not open after the click");
        }
    }

    private static void expect(List<String> failures, String label, String what, int got, int want) {
        if (got != want) {
            failures.add(label + ": " + what + " was " + got + ", expected " + want);
        }
    }

    static void println(String s) {
        System.out.println("[" + TAG + "] " + s);
    }
}
