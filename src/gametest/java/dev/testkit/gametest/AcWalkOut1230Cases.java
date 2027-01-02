package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 62-argrim-1230-acwalkout* (mod ac-walkout-cut-1230). He stands in a fence post's block, which no warp leaves, and Auto
 * Clear has a mob 18 blocks off: the walk out it starts must be finished before anything new is planned, and a walk that was
 * cut off (a screen, a server teleport) is walked again. He has no Dungeonbreaker: with one he digs his way out instead
 * ({@code -dig}). {@code -same-*}: his action from the tick the walk starts.
 * {@code 62-argrim-1230-acwalkout-keyflag}: a cut walk to the key does not count as the key's one walk.
 */
final class AcWalkOut1230Cases {

    private static final String AC = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String CFG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String WALKING = "walking out to";
    private static final String ARRIVED = "ended - arrived";

    private AcWalkOut1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1230-acwalkout", c -> row(c, null, null));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-dig", c -> row(c, null, "dig"));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-cut", c -> row(c, null, "screen"));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-tp", c -> row(c, null, "tp"));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-second", c -> row(c, null, "second"));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-use", c -> row(c, SameTick.Act.USE, null));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-attack", c -> row(c, SameTick.Act.ATTACK, null));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-swap", c -> row(c, SameTick.Act.SWAP, null));
        Pairs1222.both(s, "62-argrim-1230-acwalkout-same-openclick", c -> row(c, SameTick.Act.OPEN_CLICK, null));
        s.test("62-argrim-1230-acwalkout-keyflag", AcWalkOut1230Cases::keyFlag);
    }

    private static void row(Session c, SameTick.Act act, String then) {
        ClientGameTestContext ctx = c.ctx();
        String room = GrimAutoRoutesTests.room;
        int f = GrimAutoRoutesTests.F;
        boolean hits = act == SameTick.Act.ATTACK;
        boolean digs = "dig".equals(then);
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("kill @e[type=minecraft:zombie]");
        c.server().command("kill @e[type=minecraft:armor_stand,nbt={Marker:1b,Invisible:1b}]");
        if (!digs) {
            c.server().command("item replace entity @a hotbar.2 with air");
        }
        c.server().command("item replace entity @a hotbar.5 with air");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        Map<int[], String> post = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int y = f; y <= f + 2; y++) {
            post.put(new int[]{6, y, 20}, "minecraft:oak_fence");
            gone.put(new int[]{6, y, 20}, "minecraft:air");
        }
        SameTick st = null;
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", false);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(CFG + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(CFG + "$Weapon", "HYPERION")});
        });
        try {
            GrimAutoRoutesTests.setBlocks(ctx, post);
            GrimAutoRoutesTests.tpRel(ctx, 6.7, 20.93, 0f, 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> !mc.level.getBlockState(mc.player.blockPosition())
                    .getCollisionShape(mc.level, mc.player.blockPosition()).isEmpty()), "his feet block holds no post");
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
                return (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toReal",
                        new Class<?>[]{frame.getClass(), double.class, double.class, double.class},
                        new Object[]{frame, 24.5, (double) f, 15.5});
            });
            var mob = c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z).getAsJsonObject();
            ctx.waitTicks(20);
            if (hits) {
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                        + "Tags:[\"nowayhit\"]}");
                ctx.waitTicks(2);
            }
            long m = LogTap.mark();
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    SameTick t = SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket, 7, 8)
                            .armedBy(() -> GrimAutoRoutesTests.logHas(m, WALKING));
                    t.allow(3);
                    return t;
                });
            }
            java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
            java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
            Runnable start = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall(AC, "clearRoom",
                    new Class<?>[]{String.class, Runnable.class, java.util.function.Consumer.class},
                    new Object[]{room, (Runnable) () -> done.set(true), (java.util.function.Consumer<String>) gaveUp::set}));
            start.run();
            int[] ticks = {0, -1, -1};   // ticks, the walk's first, arrived
            boolean[] acted = {false};
            boolean finished = GrimAutoRoutesTests.waitFor(ctx, 500, () -> {
                ticks[0]++;
                if (hits) {
                    c.server().command("execute as @e[tag=nowayhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                }
                if (ticks[1] < 0 && GrimAutoRoutesTests.logHas(m, WALKING)) {
                    ticks[1] = ticks[0];
                }
                if (ticks[2] < 0 && GrimAutoRoutesTests.logHas(m, ARRIVED)) {
                    ticks[2] = ticks[0];
                }
                if (then != null && !acted[0] && ticks[1] >= 0) {
                    acted[0] = true;
                    if (then.equals("tp")) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    } else if (then.equals("second")) {
                        start.run();
                    } else {
                        ctx.runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
                        ctx.waitTicks(3);
                        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                    }
                }
                return done.get() || gaveUp.get() != null;
            });
            if (st != null) {
                SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            String state = c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                    mob.get("stand").getAsString()).getAsString();
            c.note("walk started on tick " + ticks[1] + ", arrived " + ticks[2] + ", clear over " + ticks[0]
                    + " (finished " + finished + ", gave up " + gaveUp.get() + ", mob " + state + ")");
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoClear]") || l.contains("[ShortWalk]")) {
                    System.out.println("  " + l.replaceAll("^.*?\\[(AutoClear|ShortWalk)\\]", "[$1]"));
                }
            }
            if (digs) {
                check(GrimAutoRoutesTests.logHas(m, "out of the next warp's line"), "the Dungeonbreaker dug no way out of the post");
                check(ticks[1] < 0, "he walked out although he could dig");
                check(finished && done.get(), "the clear did not finish (gave up: " + gaveUp.get() + ", mob " + state + ")");
                return;
            }
            check(ticks[1] >= 0, "Auto Clear never started a walk out of the post's block");
            if ("screen".equals(then)) {
                check(GrimAutoRoutesTests.logHas(m, "ended - a screen opened"), "the screen never cut the walk");
            }
            check(ticks[2] >= 0, "the walk out never arrived at its open block");
            check(finished && done.get(), "the clear did not finish (gave up: " + gaveUp.get() + ", mob " + state + ")");
            if (st != null) {
                SameTick.judge(c, st, "acwalkout " + act, SameTick.Expect.MET);
            }
        } finally {
            SameTick his = st;
            ctx.runOnClient(mc -> {
                if (his != null) {
                    his.close();
                }
                ModUnderTest.staticCall(AC, "cancel");
                ModUnderTest.set(ModUnderTest.config(CFG), "setEnabled", false);
            });
            GrimAutoRoutesTests.setBlocks(ctx, gone);
            GrimAutoRoutesTests.giveHotbar(ctx, c.hx(), c);
        }
    }

    /** The key's one walk (keyWalkTried), cut off: untried again. A cut walk to anything else leaves the flag. */
    private static void keyFlag(Session c) {
        c.onClient(mc -> {
            for (int target : new int[]{424242, 7}) {
                Mod.setField(AC, "phase", ModUnderTest.enumValue(AC + "$Phase", "WALK"));
                Mod.setField(AC, "walkForMob", true);
                Mod.setField(AC, "keyId", 424242);
                Mod.setField(AC, "targetId", target);
                Mod.setField(AC, "keyWalkTried", true);
                Mod.staticCall(AC, "abandonWalk", "test");
                boolean tried = (Boolean) Mod.field(AC, "keyWalkTried");
                if (tried == (target == 424242)) {
                    throw new AssertionError(tried ? "the cut walk to the key still counts as tried"
                            : "a cut walk to a mob cleared the key's flag");
                }
            }
            Mod.setField(AC, "keyWalkTried", false);
            Mod.setField(AC, "keyId", -1);
            Mod.setField(AC, "targetId", -1);
            Mod.setField(AC, "walkForMob", false);
            return null;
        });
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
