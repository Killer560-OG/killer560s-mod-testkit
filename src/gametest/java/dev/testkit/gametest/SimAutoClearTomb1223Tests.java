package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.testkit.gametest.SimKit.tombBlocks;

/**
 * Auto Clear's tomb step against what Hypixel really sends when a tomb is opened: a prince's tag is his first name and his
 * health in full, the Admin room's crypts carry a staff member's name, one blast can let out two undead, and the mob is there
 * 0 to 3 ticks after the blast or not at all.
 * <ul>
 * <li>1223-logic-tomb-tags: the tag pattern takes those tags, and no chat-like, starred or heartless text.
 * <li>1223-sim-tomb-prince (Chambers): the prince that comes out with Hypixel's tag is attacked and falls.
 * <li>1223-sim-tomb-staffname (Banners): two undead with a staff member's name come out of one blast; the step ends with
 * both dead, never beside a living one.
 * <li>1223-sim-tomb-nomob (Banners): nothing comes out (the sim's mob is sent 150 blocks up as it spawns). The step waits for
 * it at most 12 ticks.
 * <li>1223-sim-tomb-once (Flags): a tomb gets one try a run. No two trips go to the same block, a second visit makes none,
 * and the last phase is told of a tomb only while he has a Superboom and the step has not finished with it.
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoClearTomb1223Tests implements FabricClientGameTest {

    private static final String TAGS = "1223-logic-tomb-tags";
    private static final String PRINCE = "1223-sim-tomb-prince";
    private static final String STAFF = "1223-sim-tomb-staffname";
    private static final String NO_MOB = "1223-sim-tomb-nomob";
    private static final String ONCE = "1223-sim-tomb-once";
    private static final Map<String, String> ROOMS = Map.of(PRINCE, "Chambers", STAFF, "Banners", NO_MOB, "Banners",
            ONCE, "Flags");
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final Pattern TRIP = Pattern.compile("\\[AutoClear\\] Prince: etherwarp to (-?\\d+, -?\\d+, -?\\d+) ");
    private static final Pattern TOMB = Pattern.compile("\\[AutoClear] Prince: \\w+ of \\d+ blocks at (-?\\d+, -?\\d+, -?\\d+) .* - opening it \\(");
    /** Hypixel's two icon glyphs before a crypt undead's and a prince's name. */
    private static final String UNDEAD_ICON = "\uE084\uE083 ", PRINCE_ICON = "\uE084\uE07B ";

    /** What happens to the mobs a tomb lets out, in the tick they spawn: another tag, sent out of reach, a second one. */
    private static volatile String retag;
    private static volatile boolean away;
    private static volatile boolean twins;
    private static final List<UUID> OUT = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean hooked;

    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Scenario.skip(TAGS)) {
            ModUnderTest.require("killer560smod");
            tags();
        }
        List<String> sims = new ArrayList<>();
        for (String n : List.of(PRINCE, STAFF, NO_MOB, ONCE)) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                sims.add(n);
            }
        }
        if (!sims.isEmpty() && !dev.testkit.gametest.mod.Mod.isCheat()) {
            sims.forEach(n -> Scenario.skipped(n, "Auto Clear is cheat build only"));
        } else if (!sims.isEmpty()) {
            sims(ctx, sims);
        }
        if (!all.isEmpty()) {
            throw new AssertionError(all.size() + " problem(s): " + String.join("; ", all));
        }
    }

    private void tags() {
        List<String> bad = new ArrayList<>();
        for (String real : List.of(UNDEAD_ICON + "Crypt Undead 512.6k❤", UNDEAD_ICON + "Crypt Undead 0❤",
                PRINCE_ICON + "Prince Alexander 60,000❤", PRINCE_ICON + "Prince Pieter 60,000❤", PRINCE_ICON + "Prince Friedrich 0❤",
                "§c⚔ §fPrince Nicholas §a60,000§c❤", "⚔ Crypt Undead 1.2M❤", "Crypt Undead 512.6k❤")) {
            if (!isCryptName(real)) {
                bad.add("not read: " + real);
            }
        }
        for (String no : List.of("[VIP] Prince: 60,000❤", "[MVP+] Prince Alexander: 60,000❤", "Prince Alexander", "Prince alexander 60,000❤",
                "✯ " + UNDEAD_ICON + "Crypt Undead 512.6k❤", UNDEAD_ICON + "Crypt Dreadlord 512.6k❤", UNDEAD_ICON + "Nitroholic 512.6k❤",
                PRINCE_ICON + "Prince Alexander 60,00❤", PRINCE_ICON + "Prince Alexander the Great 60,000❤", "A Prince falls. +1 Bonus Score")) {
            if (isCryptName(no)) {
                bad.add("read as a crypt mob: " + no);
            }
        }
        row(TAGS, bad.isEmpty(), bad.isEmpty() ? "8 tags read, 10 other texts not" : String.join("; ", bad));
    }

    private static boolean isCryptName(String text) {
        return (Boolean) ModUnderTest.staticCall("com.killer560.hub.autoroutes.CryptMobs", "isCryptName",
                new Class<?>[]{String.class}, new Object[]{text});
    }

    private void sims(ClientGameTestContext ctx, List<String> cases) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        hook();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            cases.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        for (String name : cases) {
            List<String> failures = new ArrayList<>();
            String did = "";
            try {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                        new Object[]{"gametest"}));
                // A room counts cleared the moment he walks in unless this is off; these clear it by its mob.
                clearOnEntry(ctx, false);
                if (enter(ctx, ROOMS.get(name), failures)) {
                    did = switch (name) {
                        case PRINCE -> prince(ctx, failures);
                        case STAFF -> staffName(ctx, failures);
                        case NO_MOB -> noMob(ctx, failures);
                        default -> once(ctx, failures);
                    };
                }
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                failures.add("threw: " + t);
            } finally {
                retag = null;
                away = false;
                twins = false;
                LogTap.onModLine = null;
                clearOnEntry(ctx, true);
                SimMobFloorTests.leave(ctx);
            }
            row(name, failures.isEmpty(), (failures.isEmpty() ? "" : String.join("; ", failures) + " | ") + did);
        }
    }

    // ------------------------------------------------------------------------------------------------- the cases

    private static String prince(ClientGameTestContext ctx, List<String> failures) {
        retag = PRINCE_ICON + "Prince Alexander 60,000❤";
        int before = tombBlocks(ctx, "PRINCE");
        List<String> log = clear(ctx, "Chambers", failures);
        int after = tombBlocks(ctx, "PRINCE");
        opened(log, OUT.size(), 1, failures);
        if (!has(log, "A Prince falls")) {
            failures.add("the prince never fell");
        }
        if (has(log, "none appeared after its tomb opened")) {
            failures.add("the step did not see the prince beside it");
        }
        // the blast can open a crypt beside the tomb too: whatever came out is dead when the room is done
        if (alive(ctx) > 0) {
            failures.add(alive(ctx) + " of the tomb's mobs were left alive");
        }
        return "prince blocks " + before + " -> " + after + ", " + OUT.size() + " mob(s) came out, still alive " + alive(ctx);
    }

    private static String staffName(ClientGameTestContext ctx, List<String> failures) {
        retag = UNDEAD_ICON + "Nitroholic 512.6k❤";
        twins = true;
        AtomicReference<Integer> aliveAtEnd = new AtomicReference<>();
        LogTap.onModLine = l -> {
            if (l.contains("- on with the clear") && l.contains("[AutoClear] Prince:")) {
                aliveAtEnd.compareAndSet(null, alive(Minecraft.getInstance()));
            }
        };
        List<String> log = clear(ctx, "Banners", failures);
        LogTap.onModLine = null;
        opened(log, OUT.size(), 2, failures);
        if (aliveAtEnd.get() == null || aliveAtEnd.get() > 0) {
            failures.add("the step ended with " + aliveAtEnd.get() + " of the tomb's mobs alive");
        }
        return OUT.size() + " mob(s) came out, alive when the step ended " + aliveAtEnd.get() + ", at the end " + alive(ctx);
    }

    private static String noMob(ClientGameTestContext ctx, List<String> failures) {
        away = true;
        long[] at = {-1, -1};
        LogTap.onModLine = l -> {
            if (l.contains("[AutoClear] Prince: tomb at") && l.contains(" opened (")) {
                at[0] = clientTick();
            } else if (at[1] < 0 && l.contains("[AutoClear] Prince:") && l.contains("- on with the clear")) {
                at[1] = clientTick();
            }
        };
        List<String> log = clear(ctx, "Banners", failures);
        LogTap.onModLine = null;
        opened(log, OUT.size(), 1, failures);
        long waited = at[1] - at[0];
        if (at[0] < 0 || at[1] < 0 || waited > 12) {
            failures.add("the step stood " + waited + " tick(s) at an opened tomb nothing came out of (12 allowed)");
        }
        return "waited " + waited + " tick(s) for a mob after the tomb opened";
    }

    private static String once(ClientGameTestContext ctx, List<String> failures) {
        String room = ROOMS.get(ONCE);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(AUTO, "princeReset");
            ModUnderTest.staticCall(AUTO, "princeLast", new Class<?>[]{boolean.class}, new Object[]{true});
        });
        List<String> held = clear(ctx, room, failures);
        boolean with = later(ctx, room);
        loadout(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        boolean without = later(ctx, room);
        loadout(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT");
        if (!has(held, "left for last") || !with) {
            failures.add("the tomb was not left for last (line " + has(held, "left for last") + ", last phase told " + with + ")");
        }
        if (without) {
            failures.add("the last phase is sent to a tomb he has no Superboom for");
        }
        List<String> first = lastPhase(ctx, room, failures);
        List<String> trips = trips(first);
        Set<String> tried = tombs(first);
        boolean opened = has(first, "[AutoClear] Prince: tomb at") && has(first, " opened (");
        boolean told = later(ctx, room);
        if (trips.isEmpty() && !opened) {
            failures.add("the last phase neither went to the tomb nor opened it: the case did not act");
        }
        if (new HashSet<>(trips).size() < trips.size()) {
            failures.add("the same block was gone to twice: " + trips);
        }
        List<String> second = lastPhase(ctx, room, failures);
        Set<String> other = tombs(second);
        // The room has crypts besides the prince's tomb: it stays noted for them, never for the one the step is finished with.
        if (told && other.isEmpty()) {
            failures.add("the last phase is told of the room again with no other tomb to try");
        }
        if (!java.util.Collections.disjoint(tried, other)) {
            failures.add("a second visit tried the same tomb again: " + tried + " then " + other + ", trips " + trips(second));
        }
        return "left for last, told " + with + ", without a Superboom " + without + "; first visit trips " + trips + ", opened " + opened
                + ", tomb " + tried + ", told after it " + told + "; second visit trips " + trips(second) + ", tomb " + other;
    }

    /** Autopilot's last phase for {@code room}, from where the case began. */
    private static List<String> lastPhase(ClientGameTestContext ctx, String room, List<String> failures) {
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeNow", new Class<?>[]{String.class}, new Object[]{room}));
        return clear(ctx, room, failures);
    }

    private static boolean later(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO, "princeLaterHas",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** Where the tombs lie that the log says were being opened. */
    private static Set<String> tombs(List<String> log) {
        Set<String> out = new HashSet<>();
        for (String l : log) {
            Matcher m = TOMB.matcher(l);
            if (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static List<String> trips(List<String> log) {
        List<String> out = new ArrayList<>();
        for (String l : log) {
            Matcher m = TRIP.matcher(l);
            if (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** The feature acted: Auto Clear superboomed the tomb, it opened, and the sim let out {@code want} mob(s) or more. */
    private static void opened(List<String> log, int out, int want, List<String> failures) {
        if (!has(log, "[AutoClear] Prince: Superboom 1 on the tomb") || !has(log, " opened (") || out < want) {
            failures.add("the case did not act: Superboom " + has(log, "[AutoClear] Prince: Superboom 1 on the tomb") + ", opened "
                    + has(log, " opened (") + ", " + out + " mob(s) came out (want " + want + " or more)");
        }
    }

    private static boolean has(List<String> log, String text) {
        return log.stream().anyMatch(l -> l.contains(text));
    }

    /** Runs {@code clearRoom(room)} to its end; gives its log lines and prints the tomb step's. */
    private static List<String> clear(ClientGameTestContext ctx, String room, List<String> failures) {
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        OUT.clear();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClearTests.runCase(ctx, room, () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}));
        ctx.waitTicks(10);
        List<String> log = LogTap.since(mark);
        System.out.println("[tomb-1223] " + room + ": " + r + "; onDone=" + done.get() + " onGiveUp=" + gaveUp.get());
        for (String l : log) {
            if (l.contains("[AutoClear] Prince:") || l.contains("A Prince falls") || l.contains("Sim superboom")) {
                System.out.println("[tomb-1223]   " + l);
            }
        }
        if (done.get() == null || gaveUp.get() != null) {
            failures.add("clearRoom ended onDone=" + done.get() + " onGiveUp=" + gaveUp.get());
        }
        return log;
    }

    // ------------------------------------------------------------------------------------------------- the world

    private static BlockPos startAt;

    /** Loads {@code room} alone, gives the loadout and puts one starred zombie beside him. */
    private static boolean enter(ClientGameTestContext ctx, String room, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));
        loadout(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT");
        BlockPos spot = ctx.computeOnClient(mc -> {
            BlockPos f = mc.player.blockPosition();
            for (int r = 3; r <= 8; r++) {
                for (BlockPos p : BlockPos.betweenClosed(f.offset(-r, 0, -r), f.offset(r, 0, r))) {
                    if (Math.max(Math.abs(p.getX() - f.getX()), Math.abs(p.getZ() - f.getZ())) == r
                            && mc.level.getBlockState(p.below()).isSolidRender() && mc.level.getBlockState(p).isAir()
                            && mc.level.getBlockState(p.above()).isAir()) {
                        return p.immutable();
                    }
                }
            }
            return null;
        });
        int tomb = tombBlocks(ctx, "PRINCE") + tombBlocks(ctx, "CRYPT");
        if (tomb < 1 || spot == null) {
            failures.add("premise: " + tomb + " tomb block(s) in " + room + ", a floor spot for the zombie at " + spot);
            return false;
        }
        startAt = ctx.computeOnClient(mc -> mc.player.blockPosition());
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, spot, k});
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.staticCall(AUTO, "princeReset");
        });
        ctx.waitTicks(10);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        int starred = SimKit.starred(ctx);
        if (starred != 1) {
            failures.add("premise: " + starred + " starred mob(s) in " + room + ", want 1");
        }
        return starred == 1;
    }

    private static void loadout(ClientGameTestContext ctx, String... ids) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(me).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, i >= ids.length ? ItemStack.EMPTY : (ItemStack) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    /** Before a mob a tomb lets out is in the world (so before the client hears of it): the case's tag, place and twin. */
    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ServerEntityEvents.ALLOW_LOAD.register((e, level, reason, fromDisk) -> {
            String name = e.hasCustomName() ? e.getCustomName().getString() : "";
            if (!(retag != null || away) || !name.contains("Crypt Undead") && !name.contains("Prince")) {
                return true;
            }
            OUT.add(e.getUUID());
            if (away) {
                e.setPos(e.getX(), e.getY() + 150, e.getZ());
                return true;
            }
            e.setCustomName(Component.literal(retag));
            if (twins && OUT.size() == 1) {
                BlockPos beside = e.blockPosition().east(2);
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> ModUnderTest.staticCall(SIM_MOBS, "spawnCrypt",
                        new Class<?>[]{Minecraft.class, BlockPos.class, boolean.class}, new Object[]{mc, beside, false}));
            }
            return true;
        });
    }

    private static int alive(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimAutoClearTomb1223Tests::alive);
    }

    /** The client's living mobs among those that came out. */
    private static int alive(Minecraft mc) {
        int n = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof LivingEntity l && OUT.contains(e.getUUID()) && l.isAlive() && !l.isDeadOrDying()) {
                n++;
            }
        }
        return n;
    }

    private static long clientTick() {
        return (Long) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "clientTick");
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
