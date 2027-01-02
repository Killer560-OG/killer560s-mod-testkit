package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * stairs-digfall-0101: a breaker node that digs the floor he stands on too, with a warp stacked behind it that is aimed from
 * that floor. With Burst Multi Break off (one dig a tick) the blocks under his feet must go last, the top one after those
 * below it, or he falls while the rest is dug and the warp finds no look. Real rooms and real routes, the secret waits taken
 * out (a bare room has no secrets). With Burst on every block a standing eye reaches is dug (the fourth under him is not), in the order the looks strike them.
 */
final class SimArOwnFloor0101 {

    private static final String DX_CONFIG = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";
    private static final Pattern DIG = Pattern.compile("START_DESTROY_BLOCK (-?\\d+, -?\\d+, -?\\d+) ");
    private static final Pattern WARP = Pattern.compile("Node #2 (?:ETHERWARP|PATH) begins: player \\(-?[\\d.]+, (-?[\\d.]+),");
    /** Ticks from the last dig to the landing. */
    private static final int LAND_MAX = 15;

    private static final String STAIRS = """
            [{"type": "DUNGEON_BREAKER", "x": 37.5, "y": 88.0, "z": 34.5, "yaw": -0.0, "pitch": 90.0, "at": 0, "blocks": ["37 87 34", "37 86 34", "40 88 32", "37 85 34", "40 89 31", "40 88 31", "37 84 34", "41 89 31", "40 89 30", "41 88 31"], "start": true},
             {"type": "ETHERWARP", "x": 37.5, "y": 88.0, "z": 34.5, "yaw": -126.869896, "pitch": 14.574216, "at": 0, "landing": "41.500000 88.050000 31.500000", "placeEye": "37.500000 89.270000 34.500000"}]""";
    private static final String WIZARD = """
            [{"type": "DUNGEON_BREAKER", "x": 6.5, "y": 81.0, "z": 22.5, "yaw": -0.0, "pitch": 90.0, "at": 0, "blocks": ["6 80 22", "5 80 22"], "start": true},
             {"type": "ETHERWARP", "x": 6.5, "y": 81.0, "z": 22.5, "yaw": 108.43495, "pitch": 63.34569, "at": 0, "landing": "3.500000 76.050000 21.500000", "placeEye": "6.500000 82.270000 22.500000"}]""";
    private static final String RAILTRACK = """
            [{"type": "DUNGEON_BREAKER", "x": 24.5, "y": 69.0, "z": 9.5, "yaw": -0.0, "pitch": 90.0, "at": 0, "blocks": ["24 68 9", "24 68 8", "25 68 8", "25 74 8", "25 74 7"], "start": true},
             {"type": "ETHERWARP", "x": 24.5, "y": 69.0, "z": 9.5, "yaw": -0.0, "pitch": 90.0, "at": 0, "landing": "24.500000 63.050000 9.500000", "placeEye": "24.500000 70.270000 9.500000"}]""";
    private static final String CATHEDRAL = """
            [{"type": "DUNGEON_BREAKER", "x": 7.5, "y": 69.0, "z": 23.5, "yaw": -0.0, "pitch": 90.0, "at": 0, "blocks": ["7 68 23", "7 67 23", "7 66 23", "7 65 23"], "start": true},
             {"type": "PATH", "x": 7.5, "y": 69.0, "z": 23.5, "yaw": -108.43495, "pitch": 74.36585, "at": 0, "pair": 2, "planFrom": "7.500000 69.000000 23.500000", "planTo": "15.500000 59.000000 7.500000", "planBreakers": 745495106, "hops": ["7.500000 69.000000 23.500000 -108.434952 74.365852 10 58 22 10.500000 59.050000 22.500000", "10.500000 59.050000 22.500000 165.963760 5.999691 7 58 10 7.500000 59.050000 10.500000", "7.500000 59.050000 10.500000 -110.556046 8.651399 15 58 7 15.500000 59.050000 7.500000"]},
             {"type": "PATH", "x": 15.5, "y": 59.0, "z": 7.5, "yaw": -108.43495, "pitch": 74.36585, "at": 0, "pair": 2, "pairEnd": true}]""";

    private SimArOwnFloor0101() {
    }

    static void run(ClientGameTestContext ctx, String which) {
        boolean burst = which.equals("burst");
        String json = switch (which) {
            case "wizard" -> WIZARD;
            case "railtrack" -> RAILTRACK;
            case "cathedral" -> CATHEDRAL;
            default -> STAIRS;
        };
        String before = SimAutoRoutesTests.room;
        SimAutoRoutesTests.room = switch (which) {
            case "wizard" -> "Wizard";
            case "railtrack" -> "Rail Track";
            case "cathedral" -> "Cathedral";
            default -> "Stairs";
        };
        try {
            SimAutoRoutesTests.buildRoom(ctx, 0);
            SimAutoRoutesTests.giveHotbar(ctx);
            SimAutoRoutesTests.forgetRunMemory(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(DX_CONFIG), "setBreakerAuraBurstMultiBreak", burst));
            List<JsonObject> nodes = new ArrayList<>();
            JsonParser.parseString(json).getAsJsonArray().forEach(e -> nodes.add(e.getAsJsonObject()));
            JsonObject dig = nodes.get(0);
            Vec3 stand = at(dig);
            String[] land = (nodes.size() == 2 ? nodes.get(1).get("landing").getAsString()
                    : nodes.get(1).get("planTo").getAsString()).split(" ");
            Vec3 end = new Vec3(Double.parseDouble(land[0]), Double.parseDouble(land[1]), Double.parseDouble(land[2]));
            List<String> picked = new ArrayList<>();
            List<String> floor = new ArrayList<>();
            JsonArray blocks = dig.getAsJsonArray("blocks");
            for (var b : blocks) {
                String[] p = b.getAsString().split(" ");
                int[] v = {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
                String real = ctx.computeOnClient(mc -> real(v).toShortString());
                picked.add(real);
                if (v[0] == (int) Math.floor(stand.x) && v[2] == (int) Math.floor(stand.z) && v[1] < stand.y) {
                    floor.add(real);
                }
            }
            String top = floor.get(0); // the routes list the floor from the top down
            SimAutoRoutesTests.writeRoute(ctx, nodes);
            long m = LogTap.mark();
            SimAutoRoutesTests.tpRelY(ctx, stand.x, stand.y, stand.z, 0f, 0f);
            int lastDig = -1;
            int landed = -1;
            int count = 0;
            for (int t = 0; t < 160 && landed < 0; t++) {
                int now = digs(m).size();
                if (now > count) {
                    count = now;
                    lastDig = t;
                }
                if (SimAutoRoutesTests.relPos(ctx).distanceTo(end) < 0.6) {
                    landed = t;
                }
                ctx.waitTick();
            }
            List<String> sent = digs(m);
            double y = Double.NaN;
            for (String l : LogTap.since(m)) {
                Matcher w = WARP.matcher(l);
                if (w.find() && Double.isNaN(y)) {
                    y = Double.parseDouble(w.group(1));
                }
                if (l.contains("Breaker") || l.contains("no look") || l.contains("no ray") || l.contains("begins") || l.contains("Etherwarp")) {
                    System.out.println("[own floor] " + "  " + l);
                }
            }
            double realFloor = ctx.computeOnClient(mc -> real(new int[]{(int) Math.floor(stand.x), 0, (int) Math.floor(stand.z)}).getY()) + stand.y;
            System.out.println("[own floor] " + "RESULT ownfloor " + which + ": digs " + sent.size() + " of " + picked.size() + ", landed "
                    + (landed < 0 ? "never" : (landed - lastDig) + " tick(s) after the last dig") + ", had fallen "
                    + String.format(java.util.Locale.US, "%.2f", realFloor - y) + " as the warp began, order " + sent);
            if (burst) {
                List<String> reach = new ArrayList<>();
                for (int i = 0; i < picked.size(); i++) {
                    String[] p = blocks.get(i).getAsString().split(" ");
                    BlockPos b = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                    if (new AABB(b).distanceToSqr(stand.add(0, 1.62, 0)) <= 4.5 * 4.5) {
                        reach.add(picked.get(i));
                    }
                }
                SimAutoRoutesTests.check(reach.size() == picked.size() - 1, "premise: a standing eye reaches " + reach.size() + " of " + picked.size());
                SimAutoRoutesTests.check(sent.containsAll(reach), "Burst on: of " + reach + " only " + sent + " dug");
            }
            SimAutoRoutesTests.check(burst || sent.size() >= picked.size(), "premise: " + sent.size() + " of " + picked.size() + " blocks dug");
            SimAutoRoutesTests.check(landed >= 0 && landed - lastDig <= LAND_MAX, "the warp behind the dig landed "
                    + (landed < 0 ? "never" : (landed - lastDig) + " ticks after the last dig") + " (at " + SimAutoRoutesTests.relPos(ctx) + ")");
            if (burst) {
                return;
            }
            int firstFloor = sent.stream().filter(floor::contains).mapToInt(sent::indexOf).min().orElse(-1);
            int lastOther = sent.stream().filter(p -> !floor.contains(p)).mapToInt(sent::indexOf).max().orElse(-1);
            SimAutoRoutesTests.check(firstFloor > lastOther, "his own floor was dug before the other blocks: " + sent);
            SimAutoRoutesTests.check(sent.indexOf(top) == picked.size() - 1, "the block he stands on was not the last one dug: " + sent);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(DX_CONFIG), "setBreakerAuraBurstMultiBreak", false));
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.room = before;
            SimAutoRoutesTests.buildRoom(ctx, 0);
        }
    }

    private static Vec3 at(JsonObject n) {
        return new Vec3(n.get("x").getAsDouble(), n.get("y").getAsDouble(), n.get("z").getAsDouble());
    }

    private static BlockPos real(int[] v) {
        return SimAutoRoutesTests.real(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), v[0], v[1], v[2]);
    }

    private static List<String> digs(long mark) {
        List<String> out = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            Matcher d = DIG.matcher(l);
            if (l.contains("Breaker dig sent") && d.find()) {
                out.add(d.group(1));
            }
        }
        return out;
    }
}
