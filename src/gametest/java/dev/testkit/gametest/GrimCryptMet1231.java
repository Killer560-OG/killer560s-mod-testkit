package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 62-argrim-1231-cryptmet: a Spirit Sceptre crypt node that left because every crypt mob it saw is dead counts its crypts as
 * done, so the route run again this run passes the node without using the sceptre.
 */
final class GrimCryptMet1231 {

    private static final String CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";

    private GrimCryptMet1231() {
    }

    private static void weapon(ClientGameTestContext ctx, String name, int ticks) {
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(CONFIG);
            Object value = ModUnderTest.enumValue(CONFIG + "$CryptWeapon", name);
            ModUnderTest.call(ar, "setCryptWeapon", new Class<?>[]{((Enum<?>) value).getDeclaringClass()}, new Object[]{value});
            ModUnderTest.set(ar, "setCryptAttackTicks", ticks);
        });
    }

    static void run(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        weapon(ctx, "SPIRIT_SCEPTRE", 100);
        JsonObject mob = null;
        try {
            Vec3 spot = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 23.5, (double) GrimAutoRoutesTests.F, 14.5});
            });
            mob = c.hx().call("dungeon.starred", "x", spot.x, "y", spot.y, "z", spot.z, "name",
                    "\u2694 Crypt Undead 512.6k\u2764").getAsJsonObject();
            ctx.waitTicks(20);
            JsonObject crypt = GrimAutoRoutesTests.node("CRYPT", 14, 14, 0f, 10f);
            crypt.addProperty("start", true);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(crypt));
            long m = LogTap.mark();
            GrimAutoRoutesTests.walkOnto(ctx, 14.5, 11.5, 14, 14);
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> GrimAutoRoutesTests.logHas(m, "use 1/2 at crypt mob")),
                    "the crypt node never aimed at the crypt mob");
            c.server().command("kill @e[type=minecraft:zombie]");
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 100,
                    () -> GrimAutoRoutesTests.logHas(m, "every crypt mob dead or given its")),
                    "the crypt node did not leave on the dead mob");
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.logHas(m, "(1 seen, 1 dead,"), "the node did not see its mob dead");
            ctx.waitTicks(20);
            long again = LogTap.mark();
            GrimAutoRoutesTests.walkOnto(ctx, 14.5, 11.5, 14, 14);
            boolean passed = GrimAutoRoutesTests.waitFor(ctx, 40,
                    () -> GrimAutoRoutesTests.logHas(again, "crypts were already killed earlier this run"));
            ctx.waitTicks(10);
            for (String l : LogTap.since(m)) {
                if (l.contains("CRYPT") || l.contains("await met")) {
                    System.out.println("[62-argrim-1231] " + l.replaceAll("^.*?\\[(AutoRoutes|RouteMemory)\\]", "[$1]"));
                }
            }
            GrimAutoRoutesTests.check(passed, "run again, the node attacked the crypt it had killed");
            GrimAutoRoutesTests.check(!GrimAutoRoutesTests.logHas(again, "CRYPT acted"), "the sceptre was used again");
            c.note("cryptmet: killed once, passed on the second run");
            GrimAutoRoutesTests.noteFlags(c, List.of());
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop",
                    new Class<?>[]{String.class}, new Object[]{"test"}));
            weapon(ctx, "HYPERION", 100);
            if (mob != null) {
                c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand", mob.get("stand").getAsString());
            }
            c.server().command("kill @e[type=minecraft:zombie]");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
