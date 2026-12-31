package dev.testkit.gametest;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;
import static dev.testkit.gametest.GrimAutoRoutesTests.check;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/**
 * A node that waits on an item secret keeps the sneak of the warp before it where nothing near can be clicked, so its own
 * warp goes right behind the pickup. A secret block near, or an item only a standing body reaches, lets the sneak up.
 */
final class PickupCrouch1230Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    private enum Where { AT_FEET, ABOVE_CROUCH, CHEST_NEAR }

    private PickupCrouch1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        String name = "62-argrim-1230-pickupcrouch";
        Pairs1222.both(s, name, c -> run(c, Where.AT_FEET, null, 1));
        Pairs1222.both(s, name + "-high", c -> run(c, Where.ABOVE_CROUCH, null, 1));
        Pairs1222.both(s, name + "-chest", c -> run(c, Where.CHEST_NEAR, null, 1));
        Pairs1222.both(s, name + "-same-second", c -> run(c, Where.AT_FEET, null, 2));
        for (SameTick.Act a : List.of(SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.OPEN_CLICK,
                SameTick.Act.TP)) {
            Pairs1222.both(s, name + "-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                    c -> run(c, Where.AT_FEET, a, 1));
        }
    }

    private static void run(Session c, Where where, SameTick.Act act, int awaits) {
        ClientGameTestContext ctx = c.ctx();
        String label = "pickup crouch " + where + " x" + awaits + (act == null ? "" : " " + act);
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("kill @e[type=item]");
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                    new Class<?>[]{String.class}, new Object[]{"testkit pickup crouch"});
        });
        // 5.5 from the eye on the first landing: further than the aura clicks, near enough that he might
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{20, F + 1, 6},
                where == Where.CHEST_NEAR ? "minecraft:chest" : "minecraft:air"));
        List<JsonObject> route = new java.util.ArrayList<>(List.of(GrimAutoRoutesTests.ew(6, 6, 14, 6, true),
                GrimAutoRoutesTests.ew(14, 6, 14, 14, false)));
        if (awaits == 2) {
            route.add(GrimAutoRoutesTests.ew(14, 14, 6, 14, false));
        }
        for (JsonObject w : route.subList(1, route.size())) {
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
        }
        int[][] stops = {{14, 6}, {14, 14}};
        int kept = kept(ctx);
        SameTick st = null;
        // His action goes out before the warp does only if it starts while the item still waits to be taken.
        boolean early = act == SameTick.Act.ATTACK || act == SameTick.Act.SWAP || act == SameTick.Act.OPEN_CLICK;
        try {
            GrimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, GrimAutoRoutesTests.relYawTo(6, 6, 14, 6),
                    GrimAutoRoutesTests.pitchTo(6, 6, 14, 6));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "setSecretAuraEnabled", true));
            if (act == SameTick.Act.ATTACK) {
                c.server().command("summon husk " + behind(ctx)
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
            }
            long m = LogTap.mark();
            GrimAutoRoutesTests.startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            GrimAutoRoutesTests.writeRoute(ctx, route);
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    SameTick x = SameTick.start(act, 1, p -> p instanceof ServerboundUseItemPacket, 0, 8);
                    if (act == SameTick.Act.USE) {
                        x.behindFeature();
                    }
                    x.armedBy(() -> early ? itemSeen() : GrimAutoRoutesTests.logHas(m, "item picked up by you"));
                    x.allow(act == SameTick.Act.OPEN_CLICK ? 3 : early ? 12 : 1);
                    return x;
                });
            }
            for (int i = 0; i < awaits; i++) {
                check(GrimAutoRoutesTests.waitLanded(ctx, stops[i][0], stops[i][1], 60) != null,
                        label + ": never landed at await " + i + " (at " + GrimAutoRoutesTests.relPos(ctx) + ")");
                ctx.waitTicks(20);   // well past the ticks a secret click's sneak is kept for
                c.server().command("execute at @p run summon minecraft:item ~ ~"
                        + (where == Where.ABOVE_CROUCH ? "2.15" : "0.1") + " ~ {Item:{id:\"minecraft:stone\",count:1,"
                        + "components:{\"minecraft:custom_name\":\"Decoy\"}},PickupDelay:" + (!early ? "0" : act == SameTick.Act.OPEN_CLICK ? "2" : "4") + "s,NoGravity:1b,Motion:[0d,0d,0d]}");
                if (act == SameTick.Act.TP && i == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTicks(8);
            }
            check(GrimAutoRoutesTests.waitFor(ctx, 80, () -> GrimAutoRoutesTests.logHas(m, "complete")),
                    label + ": the route never completed (at " + GrimAutoRoutesTests.relPos(ctx) + ")");
            ctx.waitTicks(10);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            List<Integer> uses = new java.util.ArrayList<>();
            List<Integer> inputs = new java.util.ArrayList<>();
            List<Integer> standing = new java.util.ArrayList<>();
            for (GrimAutoRoutesTests.Sample x : s) {
                for (String p : x.out()) {
                    if (p.equals("use_item")) uses.add(x.tick());
                    if (p.equals("player_input")) inputs.add(x.tick());
                }
                if (!x.shift()) standing.add(x.tick());
            }
            int ticks = kept(ctx) - kept;
            String line = label + ": warps " + uses + ", inputs " + inputs + ", standing " + standing + ", ticks kept " + ticks;
            c.note(line);
            check(uses.size() >= awaits + 1, label + ": a warp is missing - " + line);
            if (act != SameTick.Act.OPEN_CLICK) {
                int from = uses.get(0);
                int to = uses.get(awaits);
                boolean let = standing.stream().anyMatch(t -> t > from && t <= to)
                        || inputs.stream().anyMatch(t -> t > from && t <= to);
                if (where == Where.AT_FEET) {
                    check(!let, label + ": the sneak was let go during the wait - " + line);
                } else {
                    check(let, label + ": the sneak was kept where it had to be let go - " + line);
                }
            }
            if (where == Where.AT_FEET) {
                check(ticks > 0, label + ": no tick of the wait was kept crouched - " + line);
            }
            if (st != null) {
                c.note(label + " " + st.report());
                if (act == SameTick.Act.SWAP || act == SameTick.Act.ATTACK) {
                    // The route overrides his slot in the warp's tick and holds the warp for his queued click: only his
                    // input can meet it.
                    check(st.inputMet() > 0, label + ": his action never met a tick of the warp's - " + st.report());
                } else if (act != SameTick.Act.TP) {
                    // An open menu holds the warp: both must go out, never in one tick.
                    String why = st.verdict(label, act == SameTick.Act.OPEN_CLICK);
                    check(why == null, why);
                }
            }
            GrimAutoRoutesTests.noteFlags(c, s);
        } finally {
            if (st != null) {
                st.close();
            }
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
            });
            c.server().command("kill @e[type=item]");
            c.server().command("kill @e[tag=sametick]");
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{20, F + 1, 6}, "minecraft:air"));
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    /** Where the husk for his attack stands: in front of the crosshair he lands with. */
    private static String behind(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
            net.minecraft.world.phys.Vec3 v = (net.minecraft.world.phys.Vec3) ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.RouteCoords", "toReal",
                    new Class<?>[]{frame.getClass(), double.class, double.class, double.class},
                    new Object[]{frame, 16.0, (double) F + 1, 6.5});
            return v.x + " " + v.y + " " + v.z;
        });
    }

    private static boolean itemSeen() {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        for (var e : level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.item.ItemEntity) {
                return true;
            }
        }
        return false;
    }

    /** -1 on a jar without the counter. */
    private static int kept(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "pickupCrouchTicks");
            } catch (AssertionError e) {
                return -1;
            }
        });
    }
}
