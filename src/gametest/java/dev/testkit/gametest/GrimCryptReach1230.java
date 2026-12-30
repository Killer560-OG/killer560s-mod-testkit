package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * 62-argrim-1230-cryptreach*: a crypt mob comes out eight blocks from a Hyperion crypt node. The cast that lands him beside it
 * (the node's second use) and the path flown from there draw nothing from GrimAC, alone and with his own action in that tick.
 */
final class GrimCryptReach1230 {

    private static final String CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";

    private GrimCryptReach1230() {
    }

    private static long uses() {
        return WireCapture.snapshot().stream().filter(x -> x.type().contains("use_item") && !x.type().contains("use_item_on")).count();
    }

    static void run(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(CONFIG);
            Object hype = ModUnderTest.enumValue(CONFIG + "$CryptWeapon", "HYPERION");
            ModUnderTest.call(ar, "setCryptWeapon", new Class<?>[]{((Enum<?>) hype).getDeclaringClass()}, new Object[]{hype});
            ModUnderTest.set(ar, "setCryptAttackTicks", 30);
        });
        JsonObject mob = null;
        SameTick st = null;
        // His left click skips a crypt node's wait, so in the hop's tick it takes the hop's place: pressed from the tick the mob is seen.
        boolean skip = act == SameTick.Act.ATTACK;
        // Inventory Walk holds his container click for a still tick, so it is off while the click has to share the hop's.
        String walk = "com.killer560.hub.invwalk.InventoryWalkConfig";
        boolean walkOn = act == SameTick.Act.OPEN_CLICK && ctx.computeOnClient(mc -> {
            Object iw = ModUnderTest.config(walk);
            boolean on = Boolean.TRUE.equals(ModUnderTest.call(iw, "isEnabled", new Class<?>[0], new Object[0]));
            ModUnderTest.set(iw, "setEnabled", false);
            return on;
        });
        try {
            JsonObject crypt = GrimAutoRoutesTests.node("CRYPT", 14, 14, 0f, 10f);
            crypt.addProperty("start", true);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(crypt, GrimAutoRoutesTests.node("PATH", 14, 14, 0f, 0f),
                    GrimAutoRoutesTests.node("PATH", 6, 6, 0f, 0f)));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                WireCapture.start();
            });
            if (act != null) {
                st = ctx.computeOnClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundUseItemPacket, 7, 8)
                        .armedBy(() -> !skip ? uses() >= 2 : uses() >= 1 && mc.level.getEntitiesOfClass(Zombie.class,
                                mc.player.getBoundingBox().inflate(12)).stream().anyMatch(Zombie::isAlive)));
                st.allow(skip ? 3 : 2);
                if (skip) {
                    st.digAnywhereWhen(() -> true); // no mob in his crosshair: a swing in the air
                } else if (act == SameTick.Act.OPEN_CLICK) {
                    st.behindFeature();
                }
            }
            Vec3 spot = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 14.5, (double) GrimAutoRoutesTests.F, 22.5});
            });
            long m = LogTap.mark();
            GrimAutoRoutesTests.walkOnto(ctx, 14.5, 11.5, 14, 14);
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 40, () -> GrimAutoRoutesTests.logHas(m, "CRYPT acted")),
                    "the crypt node never cast");
            mob = c.hx().call("dungeon.starred", "x", spot.x, "y", spot.y, "z", spot.z, "name",
                    "\u2694 Crypt Undead 512.6k\u2764").getAsJsonObject();
            boolean hopped = GrimAutoRoutesTests.waitFor(ctx, 40, () -> GrimAutoRoutesTests.logHas(m, "Wither Impact onto"));
            double[] near = {99};
            boolean end = false;
            for (int t = 0; t < 160 && !end; t++) {
                Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
                near[0] = Math.min(near[0], me.distanceTo(spot));
                end = GrimAutoRoutesTests.logHas(m, "\" complete");
                ctx.waitTicks(1);
            }
            ctx.waitTicks(10);
            String rep = "";
            String bad = null;
            if (st != null) {
                SameTick s = st;
                ctx.runOnClient(mc -> s.close());
                st = null;
                rep = s.report();
                bad = act == SameTick.Act.SWAP || act == SameTick.Act.TP ? s.done() == 0 || s.featureWindows() == 0
                        ? act + ": nothing met (" + rep + ")" : null : s.verdict("cryptreach");
            }
            String seen = String.format(Locale.US, "hopped %s, nearest %.1f blocks from the mob, route done %s %s", hopped, near[0], end, rep);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") && (l.contains("CRYPT") || l.contains("PATH") || l.contains("planning"))) {
                    System.out.println("[62-argrim-1230] " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
            }
            c.note("cryptreach " + act + ": " + seen);
            if (skip) {
                GrimAutoRoutesTests.check(!hopped && GrimAutoRoutesTests.logHas(m, "left click skipped the kill wait"),
                        "his left click did not skip the wait: " + seen);
            } else {
                GrimAutoRoutesTests.check(hopped && near[0] < 6.5, "the cast did not land him beside the mob: " + seen);
            }
            GrimAutoRoutesTests.check(bad == null, bad);
            GrimAutoRoutesTests.check(act == SameTick.Act.TP || LogTap.since(m).stream().noneMatch(l -> l.contains("[Correction]")
                    && l.contains("node #1 crypt") && !l.contains("moved you 0.")), "his own landing was called a server correction: " + seen);
            GrimAutoRoutesTests.check(end || act == SameTick.Act.SWAP || act == SameTick.Act.OPEN_CLICK, "the path was not flown from there: " + seen);
            GrimAutoRoutesTests.noteFlags(c, List.of());
        } finally {
            if (st != null) {
                SameTick s = st;
                ctx.runOnClient(mc -> s.close());
            }
            ctx.runOnClient(mc -> {
                WireCapture.stop();
                if (walkOn) {
                    ModUnderTest.set(ModUnderTest.config(walk), "setEnabled", true);
                }
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setCryptAttackTicks", 100);
                mc.player.getInventory().setSelectedSlot(3);
            });
            if (mob != null) {
                c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand", mob.get("stand").getAsString());
            }
            c.server().command("kill @e[type=minecraft:zombie]");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
