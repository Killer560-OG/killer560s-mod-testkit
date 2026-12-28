package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import static dev.testkit.gametest.SimKit.princeBlocks;
import static dev.testkit.gametest.SimKit.starred;

/**
 * 1203-sim-ac-prince-last (cryptlast-1203; killer560 12-03: the crypt and prince step "should only work after it has done
 * everything else possibly needed to get 300 score", and "it should use my crypt weapon to kill them"). Chambers alone with
 * a Hyperion, a Spirit Sceptre, the AOTV and a Superboom; Clear Weapon is the Sceptre and the Crypt Weapon setting the
 * Hyperion. Part 1: with Autopilot's last-step hold on ({@code princeLast(true)}) a clear of the room leaves the prince's tomb
 * standing, names the room as left for last, and uses no Superboom. Part 2: the last phase goes to the room
 * ({@code princeNow}); the next visit opens the tomb, switches to the Crypt Weapon for the prince and the prince falls.
 * Origin has no hold: part 1 opens the tomb at once. ac-cleared-loop-1224: with the prince dead the room left for last is
 * no longer offered, and a tomb step on a cleared room he is not in is a map trip, never handed to Auto Clear from afar.
 * 1227-sim-ac-prince-last-300 (solo-keepgoing-1227): the same with the calculator reading 305 and Auto Crypt off. A later
 * death takes points back, so the prince's point is still wanted; the old 300 gate left his tomb alone for good.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoClearPrinceLastTests implements FabricClientGameTest {

    private static final String NAME = "1203-sim-ac-prince-last";
    private static final String NAME_300 = "1227-sim-ac-prince-last-300";
    /** While set, the calculator reads 305 at the end of every client tick (after its own update). */
    private static volatile boolean at300;
    private static boolean at300Registered;
    private static int forced;
    private static final String ROOM = "Chambers";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, NAME, false);
        run(ctx, NAME_300, true);
    }

    private static void run(ClientGameTestContext ctx, String name, boolean past300) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(name, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar: no Auto Clear");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        // A room counts cleared the moment he walks in unless this is off (131's rule); this case clears it by its mob.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        if (past300 && !at300Registered) {
            at300Registered = true;
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                if (at300 && SimAcPlan1121Tests.forceScore("lastResult", "total", 305)) {
                    forced++;
                }
            });
        }
        forced = 0;
        at300 = past300;
        try {
            body(ctx, failures);
            if (past300 && forced == 0) {
                failures.add("the calculator never read 305 - nothing tested");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            at300 = false;
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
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
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        int landed = -1;
        for (int t = 0; t < 1800; t++) {
            boolean ok = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (ok) {
                landed = t;
                break;
            }
            ctx.waitTicks(1);
        }
        if (landed < 0) {
            failures.add("the client never stood in " + ROOM);
            return;
        }
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{ROOM}));

        // ---- loadout: AOTV for the map's etherwarps, Hyperion, Superboom ----
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT", "BAT_WAND"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));

        // ---- the premise: a prince tomb stands in the client's world, one starred zombie, an uncleared mob room ----
        int tombBefore = princeBlocks(ctx);
        println("premise: he stands at " + ctx.computeOnClient(mc -> mc.player.position()) + "; " + tombBefore
                + " prince block(s) standing");
        if (tombBefore < 1) {
            failures.add("no prince tomb stands in " + ROOM + " before the run - nothing to test");
            return;
        }
        BlockPos spot = ctx.computeOnClient(mc -> {
            BlockPos f = mc.player.blockPosition();
            for (int r = 3; r <= 8; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        BlockPos p = f.offset(dx, 0, dz);
                        if (mc.level.getBlockState(p.below()).isSolidRender() && mc.level.getBlockState(p).isAir()
                                && mc.level.getBlockState(p.above()).isAir()) {
                            return p;
                        }
                    }
                }
            }
            return null;
        });
        if (spot == null) {
            failures.add("no open floor spot to put the zombie on");
            return;
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, spot, k});
        });
        ctx.waitTicks(10);
        int starredBefore = starred(ctx);
        SimAutoClearTests.Room roomBefore = room(ctx);
        println("premise: " + starredBefore + " starred mob(s) visible, room " + roomBefore);
        if (starredBefore != 1 || roomBefore == null || !roomBefore.mob() || roomBefore.cleared()) {
            failures.add("premise broken: starred " + starredBefore + ", room " + roomBefore);
            return;
        }

        BlockPos startAt = ctx.computeOnClient(mc -> mc.player.blockPosition());
        // ---- Part 1: the last-step hold is on (Autopilot has other score to take) ----
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.call(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setCryptWeapon",
                    new Class<?>[]{ModUnderTest.enumValue("com.killer560.hub.autoroutes.AutoRoutesConfig$CryptWeapon", "HYPERION").getClass()},
                    new Object[]{ModUnderTest.enumValue("com.killer560.hub.autoroutes.AutoRoutesConfig$CryptWeapon", "HYPERION")});
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeReset"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeLast", new Class<?>[]{boolean.class}, new Object[]{true}));
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r1 = SimAutoClearTests.runCase(ctx, "prince-held", () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}));
        ctx.waitTicks(10);
        List<String> log1 = LogTap.since(mark);
        boolean boomed1 = false;
        boolean leftForLast = false;
        for (String l : log1) {
            boomed1 |= l.contains("[AutoClear] Prince: Superboom");
            leftForLast |= l.contains("[AutoClear] Prince:") && l.contains("left for last");
            if (l.contains("[AutoClear]") && l.contains("Prince")) {
                println("  " + l.replaceAll("^.*?(\\[AutoClear\\])", "$1"));
            }
        }
        Object later = ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeLaterHas",
                new Class<?>[]{String.class}, new Object[]{ROOM}));
        int tombHeld = princeBlocks(ctx);
        println("part 1: " + r1 + "; onDone=" + done.get() + " onGiveUp=" + gaveUp.get() + "; boomed " + boomed1
                + ", left for last " + leftForLast + ", princeLater=" + later + ", tomb blocks " + tombBefore + " -> " + tombHeld);
        if (boomed1 || tombHeld < tombBefore) {
            failures.add("the prince's tomb was opened while the last-step hold was on (boomed " + boomed1 + ", " + tombHeld
                    + " of " + tombBefore + " block(s) standing)");
        }
        if (!leftForLast || !Boolean.TRUE.equals(later)) {
            failures.add("the tomb was not left for last (line " + leftForLast + ", princeLater " + later + ")");
        }
        if (done.get() == null || gaveUp.get() != null) {
            failures.add("part 1: clearRoom ended onDone=" + done.get() + " onGiveUp=" + gaveUp.get());
        }

        // ---- the prince dies elsewhere: a tomb that can no longer add score is not offered ----
        Object[] dead = ctx.computeOnClient(mc -> {
            String score = "com.killer560.hub.scorecalc.ScoreCalculatorFeature";
            dev.testkit.gametest.mod.Mod.setField(score, "princeKilled", true);
            try {
                return new Object[]{ModUnderTest.staticCall(score, "isPrinceKilled"),
                        ModUnderTest.staticCall(AUTO, "cryptsShort", new Class<?>[0], new Object[0]),
                        ModUnderTest.staticCall(AUTO, "princeLaterHas", new Class<?>[]{String.class}, new Object[]{ROOM})};
            } finally {
                dev.testkit.gametest.mod.Mod.setField(score, "princeKilled", false);
            }
        });
        println("prince dead: isPrinceKilled=" + dead[0] + " cryptsShort=" + dead[1] + " princeLaterHas=" + dead[2]);
        if (!Boolean.TRUE.equals(dead[0])) {
            failures.add("premise broken: the prince does not read killed");
        } else if (!Boolean.TRUE.equals(dead[1]) && !Boolean.FALSE.equals(dead[2])) {
            failures.add("with the prince dead and no crypt wanted, " + ROOM + " is still offered for the last step");
        }

        // ---- Part 2: the last phase goes back for it ----
        // Autopilot's trip walks him into the room before it hands the clear over: put him back where he started.
        AtomicReference<Boolean> back = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(startAt.getX() + 0.5, startAt.getY(), startAt.getZ() + 0.5);
                }
                back.set(true);
            });
        });
        ctx.waitFor(mc -> back.get() != null, 100);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeNow", new Class<?>[]{String.class}, new Object[]{ROOM}));
        done.set(null);
        gaveUp.set(null);
        mark = LogTap.mark();
        SimAutoClearTests.Result r2 = SimAutoClearTests.runCase(ctx, "prince-last", () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}));
        ctx.waitTicks(10);
        List<String> log2 = LogTap.since(mark);
        int boomAt = -1;
        int weaponAt = -1;
        int fellAt = -1;
        for (int i = 0; i < log2.size(); i++) {
            String l = log2.get(i);
            if (l.contains("[AutoClear]") && (l.contains("Prince") || l.contains("weapon ")) || l.contains("A Prince falls")) {
                println("  " + l.replaceAll("^.*?(\\[AutoClear\\]|A Prince)", "$1"));
            }
            if (boomAt < 0 && l.contains("[AutoClear] Prince: Superboom 1 on the tomb")) {
                boomAt = i;
            }
            if (weaponAt < 0 && l.contains("[AutoClear] weapon Hyperion (the Crypt Weapon setting, for the prince)")) {
                weaponAt = i;
            }
            if (fellAt < 0 && l.contains("A Prince falls")) {
                fellAt = i;
            }
        }
        int tombAfter = princeBlocks(ctx);
        println("part 2: " + r2 + "; onDone=" + done.get() + " onGiveUp=" + gaveUp.get() + "; log lines: boom " + boomAt
                + ", crypt weapon " + weaponAt + ", fell " + fellAt + "; tomb blocks " + tombHeld + " -> " + tombAfter);
        if (boomAt < 0 || tombAfter > 0) {
            failures.add("the last phase did not open the tomb (boom line " + boomAt + ", " + tombAfter + " block(s) standing)");
        }
        if (weaponAt < 0) {
            failures.add("the prince was not attacked with the Crypt Weapon setting (no weapon line)");
        }
        if (fellAt < 0) {
            failures.add("the prince never fell");
        } else if (weaponAt >= 0 && fellAt < weaponAt) {
            failures.add("the prince fell (line " + fellAt + ") before the Crypt Weapon was chosen (" + weaponAt + ")");
        }
        if (done.get() == null || gaveUp.get() != null) {
            failures.add("part 2: clearRoom ended onDone=" + done.get() + " onGiveUp=" + gaveUp.get());
        }
        lastStepFromAfar(ctx, startAt, failures);
    }

    /** The room is cleared now: a tomb step picked while he stands outside it must travel there first. */
    private static void lastStepFromAfar(ClientGameTestContext ctx, BlockPos startAt, List<String> failures) {
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        AtomicReference<Boolean> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                BlockPos at = startAt.offset(64, 40, 0);
                sp.level().setBlockAndUpdate(at.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                sp.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                out.set(true);
            });
        });
        ctx.waitFor(mc -> out.get() != null, 100);
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        String premise = ctx.computeOnClient(mc -> {
            try {
                String as = "com.killer560.hub.autosecret.AutoSecretFeature";
                Class<?> layoutClass = Class.forName("com.killer560.hub.livemap.DungeonLayout");
                Object layout = ModUnderTest.staticCall(layoutClass.getName(), "capture");
                for (Object r : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "rooms")) {
                    if (!ROOM.equals(r.getClass().getMethod("name").invoke(r))) {
                        continue;
                    }
                    int id = (Integer) r.getClass().getMethod("room").invoke(r);
                    int here = (Integer) layoutClass.getMethod("currentRoom").invoke(layout);
                    boolean spots = (Boolean) ModUnderTest.staticCall(AUTO, "hasSpawnSpots",
                            new Class<?>[]{layoutClass, int.class}, new Object[]{layout, id});
                    ModUnderTest.staticCall(AUTO, "princeNow", new Class<?>[]{String.class}, new Object[]{ROOM});
                    ModUnderTest.staticCall(as, "goClear", new Class<?>[]{layoutClass, r.getClass(),
                            java.util.Map.class, String.class}, new Object[]{layout, r, java.util.Map.of(id, 2), "autopilot: "});
                    return here == id ? "he is still in " + ROOM : spots ? "" : ROOM + " has no spawn spots";
                }
                return ROOM + " is not a room of the map";
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(10);
        boolean handed = false;
        boolean picked = false;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[AutoClear]") || l.contains("[Path]")) {
                println("  afar: " + l.replaceAll("^.*?(\\[(AutoSecret|AutoClear|Path)\\])", "$1"));
            }
            handed |= l.contains("[AutoSecret] handing " + ROOM + " to Auto Clear");
            picked |= l.contains("[AutoSecret] autopilot: clear " + ROOM);
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "cancel");
            ModUnderTest.staticCall(AUTO, "cancel");
        });
        println("tomb step from afar: premise '" + premise + "', picked " + picked + ", handed at once " + handed);
        if (!premise.isEmpty() || !picked) {
            failures.add("from afar: premise broken (" + premise + ", picked " + picked + ")");
        } else if (handed) {
            failures.add("the tomb step on a cleared room he is not in was handed to Auto Clear from afar");
        }
    }

    private static SimAutoClearTests.Room room(ClientGameTestContext ctx) {
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (ROOM.equals(r.name())) {
                return r;
            }
        }
        return null;
    }

    /** Blocks of every prince tomb the mod's own CryptScanner reads within 40 blocks of him. */
    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
