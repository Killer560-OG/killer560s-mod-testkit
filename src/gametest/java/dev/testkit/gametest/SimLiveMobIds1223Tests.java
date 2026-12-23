package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1223-sim-livemob-ids</b> (mod sim-lostmob-1223, WORKQUEUE sim-lostmob-1223): every live mob of a sim floor stays the
 * mob of its own star tag, wherever the player goes.
 * <p>
 * Auto Clear gave rooms up on the fixed floors of 1127-sim-ac-hypehops and 1128-sim-ac-castahead ("no starred mob is
 * visible but the room is not cleared") with a living starred mob in plain sight. The build holds the floor's chunks for a
 * second, his own view then loads them four at a time, nearest first, so the far ones were stored right after GO had put
 * their mobs in and loaded again with NEW entity ids, section by section: with the feet at y 254 and the tag at y 256 two
 * mobs of one chunk came back as mob, mob, tag, tag. The mod takes the entity one id below a star tag for its mob (on
 * Hypixel it always is), so the first tag got the last mob and the first mob none: never a target.
 * <p>
 * The same floor (#4ca4768d; Overgrown -35, 254, -80 and Cages -19, 254, -132 were the lost ones): the ids at GO, once the
 * floor is on the client, and after the player was 8000 blocks away for ten seconds must be the same, each tag one above its
 * mob; then {@code MobEspFeature.starredMobs}, Auto Clear's target list, read from four spots of the floor, must hold every
 * one of them. Last, the world opened again must not load the floor's chunks (they are kept loaded only while it stands).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimLiveMobIds1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-livemob-ids";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_WORLD = "com.killer560.hub.roomsim.SimWorld";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String BLOOD_CAMP = "com.killer560.hub.roomsim.SimBloodCamp";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String MOB_ESP = "com.killer560.hub.mobesp.MobEspFeature";
    /** Live mobs the floor must have (it gets 84 at three a tile), or the case tested nothing. */
    private static final int MIN_MOBS = 60;
    /** The grid cells he looks round from (rooms are on the even ones, doors between): every mob of the floor is within the
     *  sim's 128 block view of one. */
    private static final int[][] SPOTS = {{2, 2}, {8, 2}, {2, 8}, {8, 8}};
    private static final Pattern PERSISTENT = Pattern.compile("Loading (\\d+) persistent chunks");

    /** A starred mob on the server. */
    private record Mob(int id, int tagId, String text) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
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
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> problems = new ArrayList<>();
        List<String> said = new ArrayList<>();
        try {
            floor(ctx, problems, said);
            leave(ctx);
            reopen(ctx, problems, said);
        } catch (Throwable t) {
            problems.add("threw " + t);
            t.printStackTrace(System.out);
        } finally {
            leave(ctx);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
        boolean pass = problems.isEmpty();
        String text = (pass ? "" : String.join("; ", problems) + " | ") + String.join("; ", said);
        println((pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private static void floor(ClientGameTestContext ctx, List<String> problems, List<String> said) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        liveMobs(ctx, 3);
        long before = Scenario.simBuildCount(ctx);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> mc.execute(() -> {
            ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            Consumer<Minecraft> build = c -> ModUnderTest.staticCall(BUILDER, "build",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{c, SimAcHypeHops1127Tests.CODE});
            open(mc, SimAcHypeHops1127Tests.CODE, build);
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        // The build's own run: its GO places the mobs.
        for (int i = 0; i < 1200 && LogTap.since(mark).stream().noneMatch(l -> l.contains("[Sim] live mobs placed")); i++) {
            ctx.waitTicks(1);
        }
        int all = ctx.computeOnClient(mc -> pairs().size());
        Map<UUID, Mob> placed = mobs(ctx);
        ctx.waitTicks(100);
        SimAutoClearTests.awaitFloorChunks(ctx);
        check(ctx, "once the floor was on the client", all, placed, problems, said);
        int held = onServer(ctx, level -> level.getForceLoadedChunks().size());
        int left = onServer(ctx, SimLiveMobIds1223Tests::bloodCampHeldAndLetGo);
        said.add(held + " chunk(s) kept loaded, " + left + " after a Blood Camp there let its nine go");
        if (left < held) {
            problems.add("the end of a Blood Camp let go of " + (held - left) + " chunk(s) the floor keeps loaded");
        }

        ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "holdPlayer", new Class<?>[]{Minecraft.class, ServerLevel.class},
                new Object[]{mc, mc.getSingleplayerServer().overworld()}));
        ctx.waitTicks(200);
        double away = ctx.computeOnClient(mc -> mc.player.getX());
        if (away < 7000) {
            problems.add("setup: he never went away (x " + away + ")");
        }
        Set<UUID> seen = new HashSet<>();
        for (int[] cell : SPOTS) {
            onServer(ctx, level -> {
                ModUnderTest.staticCall(BUILDER, "snapPlayerTo", new Class<?>[]{Minecraft.class, ServerLevel.class,
                        int.class, int.class}, new Object[]{Minecraft.getInstance(), level, cell[0], cell[1]});
                return 0;
            });
            ctx.waitTicks(20);
            SimAutoClearTests.awaitFloorChunks(ctx);
            ctx.waitTicks(40);
            seen.addAll(ctx.computeOnClient(SimLiveMobIds1223Tests::targets));
            println("looked round from " + ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString()) + ": "
                    + seen.size() + " starred mob(s) in the target list so far");
        }
        Map<UUID, Mob> back = check(ctx, "after he was 8000 blocks away", all, placed, problems, said);
        List<String> lost = back.entrySet().stream().filter(e -> !seen.contains(e.getKey()))
                .map(e -> e.getValue().text()).sorted().toList();
        said.add("Auto Clear's target list held " + (back.size() - lost.size()) + " of " + back.size() + " starred mobs");
        if (!lost.isEmpty()) {
            problems.add(lost.size() + " living starred mob(s) never in Auto Clear's target list: " + String.join(", ", lost));
        }
        if (all < MIN_MOBS) {
            problems.add("setup: " + all + " live mobs, want at least " + MIN_MOBS);
        }
    }

    /** A Blood Camp's own hold on the chunks round him, taken and given back. */
    private static int bloodCampHeldAndLetGo(ServerLevel level) {
        var at = level.players().getFirst().blockPosition();
        Class<?>[] types = {ServerLevel.class, int.class, int.class, boolean.class};
        ModUnderTest.staticCall(BLOOD_CAMP, "forceChunks", types, new Object[]{level, at.getX() >> 4, at.getZ() >> 4, true});
        ModUnderTest.staticCall(BLOOD_CAMP, "forceChunks", types, new Object[]{level, 0, 0, false});
        return level.getForceLoadedChunks().size();
    }

    /** Every mob placed is there, one id under its tag, with the id it was placed with. */
    private static Map<UUID, Mob> check(ClientGameTestContext ctx, String when, int all, Map<UUID, Mob> placed,
                                        List<String> problems, List<String> said) {
        Map<UUID, Mob> now = mobs(ctx);
        for (int i = 0; i < 60 && now.size() < all; i++) {
            ctx.waitTicks(10);
            now = mobs(ctx);
        }
        int fresh = 0;
        List<String> apart = new ArrayList<>();
        for (Map.Entry<UUID, Mob> e : now.entrySet()) {
            Mob m = e.getValue();
            Mob p = placed.get(e.getKey());
            if (p == null || p.id() != m.id()) {
                fresh++;
            }
            if (m.tagId() != m.id() + 1) {
                apart.add(m.text() + " id " + m.id() + " tag " + m.tagId());
            }
        }
        said.add(when + ": " + now.size() + " of " + all + " starred mobs on the server, " + fresh
                + " with another id than at GO, " + apart.size() + " not one id under their tag");
        println(said.get(said.size() - 1) + (apart.isEmpty() ? "" : ": " + String.join(", ", apart)));
        if (now.size() < all) {
            problems.add(when + " " + (all - now.size()) + " starred mob(s) were not on the server");
        }
        if (fresh > 0) {
            problems.add(when + " " + fresh + " of " + now.size() + " starred mobs had a new entity id, " + apart.size()
                    + " of them no longer one under their tag");
        }
        return now;
    }

    /** Opens the sim world again with nothing to build: the floor's chunks must not have been saved as kept loaded. */
    private static void reopen(ClientGameTestContext ctx, List<String> problems, List<String> said) throws Exception {
        ctx.runOnClient(mc -> mc.execute(() -> open(mc, "", null)));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        ctx.waitTicks(20);
        java.nio.file.Path log = ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("logs").resolve("latest.log"));
        Matcher m = PERSISTENT.matcher(Files.readString(log, java.nio.charset.StandardCharsets.ISO_8859_1));
        List<String> opens = new ArrayList<>();
        while (m.find()) {
            opens.add(m.group(1));
        }
        said.add("chunks loaded with the world, open by open: " + opens);
        if (opens.size() < 2 || !opens.get(opens.size() - 1).equals("0")) {
            problems.add("the next open loaded the last floor's chunks (" + opens + ")");
        }
    }

    private static void open(Minecraft mc, String code, Consumer<Minecraft> build) {
        ModUnderTest.staticCall(SIM_WORLD, "open", new Class<?>[]{Minecraft.class, String.class, Consumer.class, String.class},
                new Object[]{mc, code, build, "Generating Floor 7"});
    }

    @SuppressWarnings("unchecked")
    private static List<UUID[]> pairs() {
        return (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs");
    }

    /** Auto Clear's target list where he stands. */
    @SuppressWarnings("unchecked")
    private static Set<UUID> targets(Minecraft mc) {
        Set<UUID> out = new HashSet<>();
        for (Entity e : (List<Entity>) ModUnderTest.staticCall(MOB_ESP, "starredMobs", new Class<?>[]{Minecraft.class},
                new Object[]{mc})) {
            out.add(e.getUUID());
        }
        return out;
    }

    /** The starred mobs loaded on the server with their tags, by mob uuid. */
    private static Map<UUID, Mob> mobs(ClientGameTestContext ctx) {
        return onServer(ctx, level -> {
            Map<UUID, Mob> out = new HashMap<>();
            for (UUID[] p : pairs()) {
                Entity mob = level.getEntity(p[0]);
                Entity tag = level.getEntity(p[1]);
                if (mob != null && tag != null) {
                    out.put(p[0], new Mob(mob.getId(), tag.getId(), mob.getType().toShortString() + " at "
                            + mob.blockPosition().toShortString()));
                }
            }
            return out;
        });
    }

    private static <T> T onServer(ClientGameTestContext ctx, java.util.function.Function<ServerLevel, T> read) {
        AtomicReference<T> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> out.set(read.apply(server.overworld())));
        });
        ctx.waitFor(mc -> out.get() != null, 1200);
        return out.get();
    }

    private static void liveMobs(ClientGameTestContext ctx, int perTile) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{perTile, 1.0, false, true}));
    }

    private static void leave(ClientGameTestContext ctx) {
        try {
            liveMobs(ctx, 0);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2400);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        } catch (Throwable e) {
            println("leaving the sim threw: " + e);
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
