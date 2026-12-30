package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * On Hypixel Grass Ruin's tomb lets its mob out over seven blocks from the node that booms it, past the Hyperion's blast (the
 * sim's boom puts it a block and a half nearer, so the case spawns it on a recorded spot): the crypt node held its casts for the whole attack time and the mob lived. {@code -path}: the node behind is a path, so one cast lands him
 * beside the mob, it dies, and the path is flown from there. {@code -leave}: an etherwarp behind goes from the node's own spot,
 * so the node moves on at once.
 */
final class SimArCryptReach1230 {

    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final double X = 53.5, Y = 93.0, Z = 17.5;

    private SimArCryptReach1230() {
    }

    static void run(ClientGameTestContext ctx, boolean path) {
        String saved = SimAutoRoutesTests.room;
        SimAutoRoutesTests.resetRoutes(ctx);
        SimAutoRoutesTests.clearCryptMobs(ctx);
        SimAutoRoutesTests.room = "Grass Ruin";
        try {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Grass Ruin"})));
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
            ctx.waitFor(mc -> {
                Object f = ModUnderTest.staticCall(FRAME, "current");
                return f != null && String.valueOf(f).contains("Grass Ruin") && mc.player.onGround();
            }, 1200);
            SimAutoRoutesTests.clearCryptMobs(ctx);
            SimAutoRoutesTests.giveHotbar(ctx);
            SimAutoRoutesTests.giveSlot(ctx, 5, "HYPERION");
            SimAutoRoutesTests.setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            JsonObject crypt = at("CRYPT", X, Y, Z, -109.89447f, 29.428274f);
            crypt.addProperty("start", true);
            JsonObject on = at(path ? "PATH" : "ETHERWARP", X, Y, Z, path ? 110.518463f : 91.507439f, path ? 6.066689f : -18.474209f);
            Vec3 end = path ? new Vec3(14.5, 107, 14.5) : new Vec3(15.5, 107, 16.5);
            if (!path) {
                on.addProperty("landing", "15.500000 107.050000 16.500000");
            }
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                    "setStartFromStartNodeOnly", false));
            SimAutoRoutesTests.tpRelY(ctx, X - 4, Y, Z, 0f, 0f);
            SimAutoRoutesTests.writeRoute(ctx, path ? List.of(crypt, on, at("PATH", end.x, end.y, end.z, 0f, 0f))
                    : List.of(crypt, on));
            ctx.waitTicks(60); // the pair is planned
            BlockPos spot = SimAutoRoutesTests.realNow(ctx, 60, 93, 14);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "spawnCrypt",
                    new Class<?>[]{Minecraft.class, BlockPos.class, boolean.class}, new Object[]{mc, spot, false}));
            SimAutoRoutesTests.tpRelY(ctx, X, Y, Z, -109.89447f, 29.428274f);
            SimAutoRoutesTests.check(SimAutoRoutesTests.waitLog(ctx, m, 60, "Node #1 CRYPT acted") == 0, "premise: the crypt node never cast");
            double far = -1;
            Vec3 at = Vec3.ZERO;
            int left = -1;
            int there = -1;
            for (int t = 0; t < 160 && there < 0; t++) {
                Map<Integer, Vec3> mobs = SimAutoRoutesTests.clientCryptMobs(ctx);
                Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
                if (far < 0 && !mobs.isEmpty()) {
                    at = mobs.values().iterator().next();
                    far = at.distanceTo(me);
                }
                if (left < 0 && SimAutoRoutesTests.logHas(m, "Node #2 ")) {
                    left = t;
                }
                there = SimAutoRoutesTests.relPos(ctx).distanceTo(end) < 0.6 ? t : there;
                ctx.waitTicks(1);
            }
            int alive = SimAutoRoutesTests.clientCryptMobs(ctx).size();
            String seen = String.format(Locale.US, "the mob came out %.1f blocks away; crypt node over after %d tick(s), at the end after "
                    + "%d, %d crypt mob(s) alive, one kill counted %s", far, left, there, alive, SimAutoRoutesTests.logHas(m, "CRYPT: 1 kill(s)"));
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") && (l.contains("CRYPT") || l.contains("Node #2") || l.contains("planning"))
                        || l.contains("[Sim] Wither Impact")) {
                    System.out.println("[1230-ar-cryptreach] " + l.replaceAll("^.*?\\]: ", ""));
                }
            }
            System.out.println("[1230-ar-cryptreach] " + (path ? "path" : "leave") + ": " + seen);
            SimAutoRoutesTests.check(far > 6.8, "premise: the mob stands in the blast: " + seen);
            SimAutoRoutesTests.check(there >= 0, "the node behind the crypt never got him to its end: " + seen);
            SimAutoRoutesTests.check(left >= 0 && left <= 14, "the crypt node stood on a mob out of its reach: " + seen);
            SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "[Correction]"), "his own landing was called a server correction: " + seen);
            SimAutoRoutesTests.check(path == (alive == 0), (path ? "the mob is still alive: " : "premise: something killed the mob: ") + seen);
        } finally {
            SimAutoRoutesTests.stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                    "setStartFromStartNodeOnly", true));
            SimAutoRoutesTests.clearCryptMobs(ctx);
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.room = saved;
        }
    }

    private static JsonObject at(String type, double x, double y, double z, float yaw, float pitch) {
        JsonObject o = SimAutoRoutesTests.node(type, 0, 0, yaw, pitch);
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        return o;
    }
}
