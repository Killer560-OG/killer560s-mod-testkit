package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;

import java.util.List;
import java.util.UUID;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1201-boss-maxoraggro} (maxor-aggro-1201): the Aggro Sphere draws only in Phase 1. In the real sim at P1 with a
 * remote party member beside Maxor: another member closest gives the sphere out to that member (not "you closest"); with
 * the player closest it reaches the 2nd closest and says "you closest"; alone (no other player) it reaches the player
 * (maxoraggro-1209: it drew nothing, so a solo or sim fight showed no sphere); before the switch is on, and after Storm's line
 * (Phase 2), no frame is drawn. Every drawn check needs the frame counter to have moved, so a sphere that never drew fails.
 */
final class SimBossMaxorAggro1201 {

    static final String NAME = "1201-boss-maxoraggro";
    private static final String CFG = "com.killer560.hub.maxor.MaxorConfig";
    private static final String SPH = "com.killer560.hub.maxor.MaxorAggroSphere";
    private static final String F7 = "com.killer560.hub.fastleap.Floor7Tracker";
    private static final int ID = 9_001_201;

    private SimBossMaxorAggro1201() {
    }

    private static long frames(ClientGameTestContext ctx) {
        return (Long) ctx.computeOnClient(mc -> call(SPH, "framesDrawn"));
    }

    private static double radius(ClientGameTestContext ctx) {
        return (Double) ctx.computeOnClient(mc -> call(SPH, "lastRadius"));
    }

    private static boolean self(ClientGameTestContext ctx) {
        return (Boolean) ctx.computeOnClient(mc -> call(SPH, "lastSelfClosest"));
    }

    /** Each tick: the remote member stands {@code mateDx} east of Maxor and the player {@code meDx} east, both on his y. */
    private static void hold(ClientGameTestContext ctx, double mateDx, double meDx, int ticks) {
        for (int i = 0; i < ticks; i++) {
            ctx.runOnClient(mc -> {
                WitherBoss w = null;
                for (Entity e : ((ClientLevel) mc.level).entitiesForRendering()) {
                    if (e instanceof WitherBoss b && !b.isRemoved()) {
                        w = b;
                    }
                }
                if (w == null) {
                    return;
                }
                Entity mate = mc.level.getEntity(ID);
                if (mate != null) {
                    mate.setPos(w.getX() + mateDx, w.getY(), w.getZ());
                    mate.xo = mate.getX();
                    mate.yo = mate.getY();
                    mate.zo = mate.getZ();
                }
                mc.player.setPos(w.getX() + meDx, w.getY(), w.getZ());
                mc.player.xo = mc.player.getX();
                mc.player.yo = mc.player.getY();
                mc.player.zo = mc.player.getZ();
            });
            ctx.waitTick();
        }
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        Object cfg = ctx.computeOnClient(mc -> ModUnderTest.config(CFG));
        long mark = start(ctx, "P1", true);
        try {
            if (!SimBossTests.waitChat(ctx, mark, "[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!", 40)
                    || !until(ctx, "Maxor's wither in the client's world", mc -> mc.level.entitiesForRendering() != null
                    && java.util.stream.StreamSupport.stream(mc.level.entitiesForRendering().spliterator(), false)
                            .anyMatch(e -> e instanceof WitherBoss), 200)) {
                f.add("P1 or Maxor's wither never came");
                return;
            }
            hold(ctx, 4, 12, 5);
            long off = frames(ctx);
            hold(ctx, 4, 12, 10);
            expect(f, "no sphere drawn while the switch is off", frames(ctx), off);

            // Alone (solo or the sim, no other player): the sphere reaches the player himself, in the "you closest" color.
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAggroSphere", true));
            hold(ctx, 4, 7, 25);
            long s0 = frames(ctx);
            hold(ctx, 4, 7, 10);
            println(NAME, "alone: frames " + s0 + " -> " + frames(ctx) + " radius " + radius(ctx) + " self " + self(ctx));
            expect(f, "the sphere drew in Phase 1 with nobody else in the party", frames(ctx) > s0, true);
            if (Math.abs(radius(ctx) - 7.0) > 0.8) {
                f.add("radius alone was " + radius(ctx) + ", wanted about 7 (to the player)");
            }
            expect(f, "alone is 'you closest'", self(ctx), true);

            ctx.runOnClient(mc -> {
                RemotePlayer mate = new RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "TkAggroMate"));
                mate.setId(ID);
                mc.level.addEntity(mate);
            });
            // Another member closest (4 vs 12): the sphere reaches him and it is not the "you closest" one.
            hold(ctx, 4, 12, 25);
            long f0 = frames(ctx);
            hold(ctx, 4, 12, 10);
            boolean moved = frames(ctx) > f0;
            println(NAME, "mate closest: frames " + f0 + " -> " + frames(ctx) + " radius " + radius(ctx) + " self " + self(ctx));
            expect(f, "the sphere drew in Phase 1 with the mate closest", moved, true);
            if (Math.abs(radius(ctx) - 4.0) > 0.8) {
                f.add("radius with the mate closest was " + radius(ctx) + ", wanted about 4");
            }
            expect(f, "mate closest is not 'you closest'", self(ctx), false);

            // The player closest (2 vs 6): the sphere reaches the 2nd closest (6) and is the "you closest" one.
            hold(ctx, 6, 2, 25);
            long f1 = frames(ctx);
            hold(ctx, 6, 2, 10);
            println(NAME, "me closest: frames " + f1 + " -> " + frames(ctx) + " radius " + radius(ctx) + " self " + self(ctx));
            expect(f, "the sphere drew with the player closest", frames(ctx) > f1, true);
            if (Math.abs(radius(ctx) - 6.0) > 0.8) {
                f.add("radius with the player closest was " + radius(ctx) + ", wanted about 6 (the 2nd closest)");
            }
            expect(f, "player closest is 'you closest'", self(ctx), true);

            // Phase 2 (Storm's line): nothing more is drawn.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(F7, "onChat", new Class<?>[]{String.class},
                    new Object[]{"[BOSS] Storm: Pathetic Maxor, just like expected."}));
            hold(ctx, 6, 2, 5);
            long after = frames(ctx);
            hold(ctx, 6, 2, 15);
            expect(f, "no sphere drawn after Phase 1 ended", frames(ctx), after);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setAggroSphere", false);
                mc.level.removeEntity(ID, Entity.RemovalReason.DISCARDED);
            });
        }
    }
}
