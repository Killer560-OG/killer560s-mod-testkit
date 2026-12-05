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

/**
 * 1203-sim-ac-prince-last (cryptlast-1203; killer560 12-03: the crypt and prince step "should only work after it has done
 * everything else possibly needed to get 300 score", and "it should use my crypt weapon to kill them"). Chambers alone with
 * a Hyperion, a Spirit Sceptre, the AOTV and a Superboom; Clear Weapon is the Sceptre and the Crypt Weapon setting the
 * Hyperion. Part 1: with Autopilot's last-step hold on ({@code princeLast(true)}) a clear of the room leaves the prince's tomb
 * standing, names the room as left for last, and uses no Superboom. Part 2: the last phase goes to the room
 * ({@code princeNow}); the next visit opens the tomb, switches to the Crypt Weapon for the prince and the prince falls.
 * Origin has no hold: part 1 opens the tomb at once.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoClearPrinceLastTests implements FabricClientGameTest {

    private static final String NAME = "1203-sim-ac-prince-last";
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
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "legit jar: no Auto Clear");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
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
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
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
        System.out.println("[" + NAME + "] PASS");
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
    }

    private static SimAutoClearTests.Room room(ClientGameTestContext ctx) {
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (ROOM.equals(r.name())) {
                return r;
            }
        }
        return null;
    }

    private static int starred(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature",
                "starredMobs", new Class<?>[]{Minecraft.class}, new Object[]{mc})).size());
    }

    /** Blocks of every prince tomb the mod's own CryptScanner reads within 40 blocks of him. */
    private static int princeBlocks(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int x = mc.player.getBlockX();
            int z = mc.player.getBlockZ();
            List<?> found = (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int[].class},
                    new Object[]{mc.level, new int[]{x - 40, z - 40, x + 40, z + 40}});
            int n = 0;
            for (Object f : found) {
                if ("PRINCE".equals(String.valueOf(ModUnderTest.call(f, "type", new Class<?>[]{}, new Object[]{})))) {
                    n += ((List<?>) ModUnderTest.call(f, "blocks", new Class<?>[]{}, new Object[]{})).size();
                }
            }
            return n;
        });
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
