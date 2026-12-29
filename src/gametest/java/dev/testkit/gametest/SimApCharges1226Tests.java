package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dungeon Autopilot at Solo 300 with the Dungeon Breaker just used up (mod breaker-charge-stock-1225, cheat build; his 11:42 AM run of
 * 2026-12-25 stood 64 ticks at routes that wanted more charges than he had). Every room of the floor is cleared and only two have a
 * route: Beams, on the way, breaks {@link #BLOCKS} blocks at once, and Duncan behind it holds {@link #HOLD_MS} ms and breaks nothing. He
 * starts in the Entrance with no charges.
 * <ul>
 *   <li>1226-sim-ap-charges: Duncan goes first and the charges come back meanwhile, so Beams breaks its blocks with at most
 *       {@link #MOST_WAIT} ticks of waiting. The origin goes to Beams first and stands there.</li>
 *   <li>1226-sim-ap-charges-far: first the plan alone with both rooms never sent to the client (a render distance of 2 from before the
 *       world opens, Interactive Map and Chunk Cache off), which must already put Duncan first; then the run above from there.
 *       A warp into chunks not sent yet can fail once; the trip is then tried again.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimApCharges1226Tests implements FabricClientGameTest {
    private static final String NEAR = "1226-sim-ap-charges";
    private static final String FAR = "1226-sim-ap-charges-far";
    private static final String BREAKS = "Beams";
    private static final String HOLDS = "Duncan";
    /** The doors from the Entrance to Beams that are not open by themselves. */
    private static final int[] OPEN = {83};
    private static final int BLOCKS = 20;
    private static final int HOLD_MS = 3500;
    private static final int MOST_WAIT = 5;
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String ASC = "autosecret.AutoSecretConfig";
    private static final String BREAKER = "roomsim.SimBreakerState";
    private static final String COORDS = "autoroutes.RouteCoords";
    private static final Pattern PICK = Pattern.compile("\\| pick (SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern RAN = Pattern.compile("\\[Path\\] running .*\\(queued ([\\d.]+) ms, searched ([\\d.]+) ms\\)");
    private static final Pattern WAITED = Pattern.compile("Breaker: \\d+ charge\\(s\\) after waiting (\\d+) tick");

    /** Read off the floor with its chunks there; room coordinates, so they hold for the same floor out of sight. */
    private Map<String, JsonObject> routes;
    /** Each route's start node in the world, by room. */
    private final Map<String, Vec3> stand = new HashMap<>();
    private List<BlockPos> dug = List.of();
    private String bad;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : List.of(NEAR, FAR)) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && Scenario.named(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        if (!Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "the Dungeons Autopilot is cheat build only"));
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        List<String> failed = new ArrayList<>();
        try {
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.QUIZ, Map.of())));
            for (String name : rows) {
                String fail = one(ctx, name);
                if (fail != null) {
                    failed.add(name + ": " + fail);
                }
            }
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private String one(ClientGameTestContext ctx, String name) {
        List<String> facts = new ArrayList<>();
        Deque<AutoCloseable> back = new ArrayDeque<>();
        bad = null;
        try {
            boolean far = name.equals(FAR);
            ctx.runOnClient(mc -> settings(back, far));
            if (far && routes == null) {
                floor(ctx, 16);
                routes = routes(ctx);
                SimMobFloorTests.leave(ctx);
            }
            if (far) {
                floor(ctx, 2);
                planUnsent(ctx, facts); // stops the Autopilot mid search: the run's first trip is pressed right behind it
            } else {
                floor(ctx, 16);
            }
            if (!far) {
                routes = routes(ctx);
            }
            if (bad == null) {
                run(ctx, name, facts);
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad = "threw: " + t;
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    Mod.staticCall(AS, "stop", "test over", true);
                } finally {
                    SimAcRushFirst1223Tests.putBack(back);
                }
            });
            SimAutopilotTests.writeRoutes(ctx, Map.of());
            SimMobFloorTests.leave(ctx);
        }
        String detail = String.join("; ", facts) + (bad == null ? "" : " | FAILED: " + bad);
        System.out.println("[" + name + "] " + (bad == null ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, bad == null ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        return bad;
    }

    private static void settings(Deque<AutoCloseable> back, boolean far) {
        back.push(Mod.with(ASC, "AutoEnable", false));
        back.push(Mod.with(ASC, "DoPuzzles", false));
        back.push(Mod.with(ASC, "AutoClearRooms", true));
        back.push(Mod.with(ASC, "AutoCrypt", false));
        back.push(Mod.with(ASC, "SkipUnneededSecrets", false));
        back.push(Mod.with(ASC, "Mode", Mod.enumValue(ASC + "$Mode", "SOLO_300")));
        back.push(Mod.with(ASC, "BloodRush", Mod.enumValue(ASC + "$BloodRush", "NONE")));
        back.push(Mod.with("autoclear.AutoClearConfig", "Enabled", true));
        back.push(Mod.with("autoroutes.AutoRoutesConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "InteractiveMapEnabled", !far));
        back.push(Mod.with("chunkcache.ChunkCacheConfig", "Enabled", false));
    }

    /** The floor with every room cleared, the doors to the two rooms open, him in the Entrance with a breaker in the hotbar. */
    private void floor(ClientGameTestContext ctx, int renderDistance) {
        ctx.runOnClient(mc -> mc.options.renderDistance().set(renderDistance));   // the login tells the server
        List<String> built = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            throw new AssertionError("the floor did not load: " + built);
        }
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
        List<String> mobs = SimAutoClearTests.floor(ctx).stream().filter(r -> r.mob() && !r.cleared()).map(SimAutoClearTests.Room::name).toList();
        ctx.runOnClient(mc -> {
            for (int door : OPEN) {
                Mod.staticCall("roomsim.SimDoors", "openDoorAtCell", mc, door);
            }
            mobs.forEach(n -> Mod.staticCall("roomsim.SimRoomState", "markCleared", n));
            Mod.staticCall("roomsim.SimRoomState", "markCleared", "New Trap");
        });
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var me = mc.player.getUUID();
            server.execute(() -> {
                server.getPlayerList().getPlayer(me).getInventory().setItem(7, (net.minecraft.world.item.ItemStack)
                        Mod.staticCall("roomsim.SimItems", "build", "DUNGEONBREAKER"));
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(100);
    }

    /** One start node each: the breaker node with the {@link #BLOCKS} nearest blocks in reach of it, and the one that holds. */
    private Map<String, JsonObject> routes(ClientGameTestContext ctx) {
        Map<String, JsonObject> out = new HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (!s.name().equals(BREAKS) && !s.name().equals(HOLDS)) {
                continue;
            }
            JsonObject route = SimAutopilotTests.routeFor(ctx, s);
            if (route == null || s.unfound() <= 0) {
                continue;
            }
            JsonObject node = route.getAsJsonArray("nodes").get(0).getAsJsonObject();
            stand.put(s.name(), ctx.computeOnClient(mc -> real(frame(mc, s.id(), s.name()), node)));
            if (s.name().equals(HOLDS)) {
                node.addProperty("awaitEnabled", true);
                node.addProperty("await", "DELAY");
                node.addProperty("amount", HOLD_MS);
            } else {
                JsonArray blocks = new JsonArray();
                ctx.computeOnClient(mc -> inReach(mc, s.id(), node)).forEach(b -> blocks.add(b.getX() + " " + b.getY() + " " + b.getZ()));
                node.addProperty("type", "DUNGEON_BREAKER");
                node.add("blocks", blocks);
                if (blocks.size() < BLOCKS) {
                    bad = "the premise failed: only " + blocks.size() + " block(s) in reach of " + BREAKS + "'s start node";
                }
            }
            out.put(s.name(), route);
        }
        if (out.size() != 2) {
            bad = "the premise failed: routes for " + out.keySet() + " only";
        }
        return out;
    }

    private static Object frame(Minecraft mc, int id, String room) {
        int[] cr = (int[]) Mod.call(Mod.staticCall("livemap.DungeonLayout", "capture"), "clayRotation", id);
        try {
            return Mod.cls(COORDS + "$Frame").getConstructor(String.class, int.class, int.class, int.class).newInstance(room, cr[0], cr[1], cr[2]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Vec3 real(Object frame, JsonObject node) {
        return (Vec3) Mod.staticCall(COORDS, "toReal", frame, node.get("x").getAsDouble(), node.get("y").getAsDouble(),
                node.get("z").getAsDouble());
    }

    /** Full blocks a breaker may break, within 4.2 of the standing and the sneaking eye, nearest first, never the one he stands on. */
    private List<BlockPos> inReach(Minecraft mc, int id, JsonObject node) {
        Object frame = frame(mc, id, BREAKS);
        Vec3 feet = real(frame, node);
        BlockPos stand = BlockPos.containing(feet.x, feet.y - 0.5, feet.z);
        List<BlockPos> all = new ArrayList<>();
        for (BlockPos b : BlockPos.betweenClosed(stand.offset(-4, -4, -4), stand.offset(4, 6, 4))) {
            var state = mc.level.getBlockState(b);
            if (far(feet, b) <= 4.2 && !(b.getX() == stand.getX() && b.getZ() == stand.getZ()) && state.isCollisionShapeFullBlock(mc.level, b)
                    && state.getDestroySpeed(mc.level, b) >= 0 && !(Boolean) Mod.staticCall("dungeonbreaker.BreakerGuard", "protects", mc.level, b)) {
                all.add(b.immutable());
            }
        }
        all.sort(Comparator.comparingDouble(b -> far(feet, b)));
        dug = List.copyOf(all.subList(0, Math.min(BLOCKS, all.size())));
        return dug.stream().map(b -> (BlockPos) Mod.staticCall(COORDS, "toRelativeBlock", frame, b)).toList();
    }

    private static double far(Vec3 feet, BlockPos b) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(b);
        return Math.sqrt(Math.max(box.distanceToSqr(feet.add(0, 1.62, 0)), box.distanceToSqr(feet.add(0, 1.27, 0))));
    }

    /** The Autopilot's first tour, with no charges and neither room's chunk on the client. */
    private void planUnsent(ClientGameTestContext ctx, List<String> facts) {
        SimAutopilotTests.writeRoutes(ctx, routes);
        List<BlockPos> centers = ctx.computeOnClient(SimAutopilotTests::readStatus).stream().filter(s -> routes.containsKey(s.name()))
                .map(s -> ctx.computeOnClient(mc -> (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", s.mainTile())))
                .toList();
        boolean sent = ctx.computeOnClient(mc -> centers.stream().anyMatch(c -> mc.level.getChunkSource().hasChunk(
                c.getX() >> 4, c.getZ() >> 4)));
        drain(ctx);
        long mark = LogTap.mark();
        ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "startAutopilot"));
        String tour = null;
        for (int t = 0; t < 200 && tour == null; t++) {
            ctx.waitTicks(1);
            tour = LogTap.since(mark).stream().filter(l -> l.contains("[Autopilot] tour: ")).findFirst().orElse(null);
        }
        ctx.runOnClient(mc -> Mod.staticCall(AS, "stop", "plan read", true));
        facts.add("rooms unsent " + !sent + ", first plan " + (tour == null ? "none" : tour.replaceAll("^.*tour: | \\|.*$", "")));
        if (sent || centers.size() != 2) {
            bad = "the premise failed: " + centers.size() + " route rooms, a chunk of one on the client " + sent;
        } else if (tour == null || !tour.contains("tour: " + HOLDS + " > " + BREAKS)) {
            bad = "with the rooms unsent want the plan " + HOLDS + " > " + BREAKS;
        }
    }

    /** A charge each off the sim's own count; it writes the breaker's lore on its next tick. */
    private static void drain(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            while ((Boolean) Mod.staticCall(BREAKER, "trySpend")) {
                // down to none
            }
        });
        ctx.waitTicks(2);
    }

    private void run(ClientGameTestContext ctx, String name, List<String> facts) {
        SimAutopilotTests.writeRoutes(ctx, routes);
        Map<String, Integer> unfound = new HashMap<>();
        Map<String, BlockPos> center = new HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (routes.containsKey(s.name())) {
                unfound.put(s.name(), s.unfound());
                center.put(s.name(), ctx.computeOnClient(mc -> (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", s.mainTile())));
            }
        }
        List<String> loaded = ctx.computeOnClient(mc -> center.entrySet().stream().filter(e -> mc.level.getChunkSource().hasChunk(
                e.getValue().getX() >> 4, e.getValue().getZ() >> 4)).map(Map.Entry::getKey).sorted().toList());
        drain(ctx);
        int charges = (Integer) Mod.staticCall(BREAKER, "charges");
        long seen = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "startAutopilot")))) {
            bad = "the Autopilot refused to start";
            return;
        }
        List<String> picks = new ArrayList<>();
        int waited = 0;
        int broken = 0;
        boolean waiting = false;
        int over = -1;
        int setOff = -1;
        double queued = 0;
        double searched = 0;
        int t = 0;
        for (; t < 1200 && (over < 0 || t < over + 20); t++) {
            ctx.waitTicks(1);
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                Matcher p = PICK.matcher(l);
                Matcher w = WAITED.matcher(l);
                if (setOff < 0 && l.contains("[Path] running ")) {
                    setOff = t;
                    Matcher q = RAN.matcher(l);
                    if (q.find()) {
                        queued = Double.parseDouble(q.group(1));
                        searched = Double.parseDouble(q.group(2));
                    }
                }
                if (l.contains("[Autopilot]") && p.find()) {
                    String room = p.group(2);
                    picks.add(p.group(1) + " " + room + " at " + t);
                } else if (w.find()) {
                    waited += Integer.parseInt(w.group(1));
                } else if (l.contains("[Autopilot] done SECRET ")) {
                    facts.add(l.replaceAll("^.*\\[Autopilot\\] (done SECRET .*? s) .*$", "$1") + " at " + t);
                    over = facts.stream().filter(f -> f.startsWith("done SECRET")).count() == 2 ? t : over;
                }
                if (l.contains("[Autopilot]") || l.contains("Breaker:")) {
                    System.out.println("[" + name + "]   log: " + l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoRoutes\\])", "$1"));
                }
            }
            seen = upTo;
            Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
            for (String room : List.copyOf(unfound.keySet())) {
                if (me.distanceTo(stand.get(room)) < 2 && picks.stream().anyMatch(p -> p.startsWith("SECRET " + room + " "))) {
                    // The route stands in for finding them, from when he gets there on a trip to it (a warp past on the way to
                    // another room finds nothing): a trip that failed on the way is picked again.
                    int n = unfound.remove(room);
                    ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimScore", "creditRoomSecrets", room, n));
                }
            }
            // A chunk not on the client reads as air.
            broken = Math.max(broken, ctx.computeOnClient(mc -> (int) dug.stream().filter(b -> mc.level.getChunkSource().hasChunk(
                    b.getX() >> 4, b.getZ() >> 4) && mc.level.getBlockState(b).isAir()).count()));
        }
        facts.add(0, "started with " + charges + " charge(s), " + loaded + " on the client; picks " + picks + "; waited " + waited
                + " tick(s) for charges; " + broken + " of " + BLOCKS + " blocks broken; first trip set off at " + setOff
                + " after " + queued + " ms in line and " + searched + " ms of search");
        List<String> rooms = picks.stream().filter(p -> p.startsWith("SECRET ")).map(p -> p.substring(7, p.lastIndexOf(" at "))).distinct().toList();
        if (charges > 3) {
            bad = "the premise failed: " + charges + " charges at the start";
        } else if (loaded.isEmpty() != name.equals(FAR)) {
            bad = "the premise failed: the rooms' chunks on the client at the start are " + loaded;
        } else if (name.equals(FAR) && (setOff < 0 || setOff - Math.ceil((queued + searched) / 50) > MOST_WAIT)) {
            // Behind the stopped search it waits for the planner thread (still building the floor graph both need), then
            // searches that cold graph; a press swallowed and tried again later shows as time beyond those two.
            bad = "the first trip, pressed right behind the stopped one, did not set off within " + MOST_WAIT
                    + " ticks of its own search: tick " + setOff + ", " + queued + " ms in line, " + searched + " ms of search";
        } else if (broken < BLOCKS) {
            bad = "the breaker node never broke its blocks";
        } else if (waited > MOST_WAIT) {
            bad = "it stood " + waited + " tick(s) waiting for charges, want at most " + MOST_WAIT;
        } else if (!rooms.equals(List.of(HOLDS, BREAKS))) {
            bad = "want " + HOLDS + " before " + BREAKS + ", got " + rooms;
        } else if (name.equals(FAR) && over < 0) {
            bad = "a trip through chunks not sent yet never arrived";
        }
    }
}
