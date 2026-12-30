package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 62-argrim-1229-turnsneak* (mod turnsneak-1229). {@code aura}: Secret Aura turns the body while a click still waits out its
 * Click Cooldown (in range, then after the click before), and the click still waits it out. {@code -same-*}: his action
 * in the tick of an early turn or its click.
 */
final class TurnSneak1229Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String AURA = "com.killer560.hub.cheatutils.SecretAuraFeature";
    private static final int DELAY = 225;

    /** Wall-clock ms of the first client tick with the aura on (0: not yet), and of each turn and click it sent. */
    private static volatile long onAt;
    private static volatile long armedAt;
    private static final List<Long> TURNS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<Long> CLICKS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean hooked;

    private TurnSneak1229Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1229-turnsneak-aura", TurnSneak1229Cases::aura);
        Pairs1222.both(s, "62-argrim-1229-turnsneak-aura-same-second", c -> {
            aura(c);
            aura(c);
        });
        Object[][] acts = {{"use", SameTick.Act.USE}, {"attack", SameTick.Act.ATTACK}, {"swap", SameTick.Act.SWAP}};
        for (Object[] a : acts) {
            Pairs1222.both(s, "62-argrim-1229-turnsneak-aura-same-" + a[0],
                    c -> GrimAutoRoutesTests.caseSecretAuraSame(c, (SameTick.Act) a[1], DELAY));
        }
        Pairs1222.both(s, "62-argrim-1229-turnsneak-aura-same-click", c -> around(c, SameTick.Act.OPEN_CLICK));
        Pairs1222.both(s, "62-argrim-1229-turnsneak-aura-same-tp", c -> around(c, SameTick.Act.TP));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (armedAt != 0 && onAt == 0) {
                onAt = System.currentTimeMillis();
            }
        });
    }

    /** Two levers behind him, on opposite sides: the second click also needs a turn, and waits out the first's cooldown. */
    private static void aura(Session c) {
        ClientGameTestContext ctx = c.ctx();
        hook();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int[][] levers = {{14, 8}, {18, 12}};
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(
                new int[]{levers[0][0], GrimAutoRoutesTests.F, levers[0][1]}, "minecraft:lever[face=floor,facing=north,powered=false]",
                new int[]{levers[1][0], GrimAutoRoutesTests.F, levers[1][1]}, "minecraft:lever[face=floor,facing=north,powered=false]"));
        GrimAutoRoutesTests.tpRel(ctx, 16.5, 10.5, 0f, 0f);
        ctx.waitTicks(10);
        Consumer<Packet<?>> before = ctx.computeOnClient(mc -> PacketTrace.tap);
        int[] old = {150};
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AURA, "reset", new Class<?>[]{String.class}, new Object[]{"testkit turnsneak"});
                Object cfg = ModUnderTest.config(CHEAT);
                old[0] = ((Number) ModUnderTest.call(cfg, "getAuraCooldownMs", new Class<?>[0], new Object[0])).intValue();
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraCooldownMs", DELAY);
                TURNS.clear();
                CLICKS.clear();
                PacketTrace.tap = p -> {
                    if (before != null) {
                        before.accept(p);
                    }
                    if (p instanceof ServerboundMovePlayerPacket m && m.hasRotation()) {
                        TURNS.add(System.currentTimeMillis());
                    }
                    if (p instanceof ServerboundUseItemOnPacket) {
                        CLICKS.add(System.currentTimeMillis());
                    }
                };
                onAt = 0;
                armedAt = System.currentTimeMillis();
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> CLICKS.size() >= 2),
                    "Secret Aura clicked only " + CLICKS.size() + " of 2 levers");
            ctx.waitTicks(10);
            List<Long> turns = new ArrayList<>(TURNS);
            long first = CLICKS.get(0);
            long second = CLICKS.get(1);
            long turn1 = turns.stream().filter(t -> t >= onAt).findFirst().orElse(Long.MAX_VALUE);
            c.note("aura on -> turn " + (turn1 - onAt) + " ms, click 1 " + (first - onAt) + " ms, click 2 "
                    + (second - first) + " ms later (cooldown " + DELAY + ")");
            GrimAutoRoutesTests.check(turn1 < first, "the click went without a turn before it (nothing tested)");
            GrimAutoRoutesTests.check(first - onAt >= DELAY - 5 && second - first >= DELAY - 5,
                    "a click did not wait out the Click Cooldown");
            GrimAutoRoutesTests.check(first - onAt < DELAY + 50 && second - first < DELAY + 50, "a click waited a tick past "
                    + "the Click Cooldown for its turn: " + (first - onAt) + " and " + (second - first) + " ms");
        } finally {
            armedAt = 0;
            ctx.runOnClient(mc -> {
                PacketTrace.tap = before;
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraCooldownMs", old[0]);
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
            });
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    /** Seven levers round him with his inventory click, or a teleport onto his own spot, every fourth tick. */
    private static void around(Session c, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int[][] around = {{-2, 0}, {2, 0}, {0, -2}, {-2, -2}, {2, -2}, {-2, 2}, {2, 2}};
        Map<int[], String> levers = new java.util.LinkedHashMap<>();
        int z = act == SameTick.Act.TP ? 20 : 14;
        for (int[] l : around) {
            levers.put(new int[]{15 + l[0], GrimAutoRoutesTests.F, z + l[1]}, "minecraft:lever[face=floor,facing=north,powered=false]");
        }
        GrimAutoRoutesTests.setBlocks(ctx, levers);
        GrimAutoRoutesTests.tpRel(ctx, 15.5, z + 0.5, 0f, 0f);
        ctx.waitTicks(10);
        float[] look = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        SameTick st = ctx.computeOnClient(mc -> SameTick.start(act, 4, p -> p instanceof ServerboundUseItemOnPacket, 7, 8)
                // From the tick the body turns for the first lever: a free phase can keep every click of his between two of the aura's.
                .armedBy(() -> act != SameTick.Act.OPEN_CLICK || Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - look[0])) > 1f
                        || Math.abs(mc.player.getXRot() - look[1]) > 1f));
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AURA, "reset", new Class<?>[]{String.class}, new Object[]{"testkit turnsneak " + act});
                Object cfg = ModUnderTest.config(CHEAT);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraCooldownMs", 50);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            for (int i = 0; i < 20; i++) {
                if (act == SameTick.Act.TP) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTicks(4);
            }
            SameTick.judge(c, st, "turnsneak " + act, SameTick.Expect.MET);
        } finally {
            ctx.runOnClient(mc -> {
                st.close();
                ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraCooldownMs", 150);
                ModUnderTest.turnOff(CHEAT, "setSecretAuraEnabled");
            });
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
