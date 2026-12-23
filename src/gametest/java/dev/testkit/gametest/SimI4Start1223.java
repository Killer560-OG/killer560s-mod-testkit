package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.tp;
import static dev.testkit.gametest.SimBossTests.until;
import static dev.testkit.gametest.SimBossTests.waitChat;

/**
 * {@code 1223-sim-i4-start} (killer560 2026-12-23: "i am trying to test auto stun goldore on sim and it isnt doing anythiung.").
 * His way: Auto Stun Goldor on, a start at Section 1 from the menu, onto the i4 plate with a Last Breath. Nothing can be timed
 * there, and chat says so once and names the start that works, also with an older Storm death in the same world. That start,
 * the menu's Death (i4) and {@code /start i4}: the plate, Storm's death line, Goldor 62 ticks later, exactly one release on the
 * wire, his arrow in Goldor within 5 ticks, the red flash, the arrow used up and the Terminator back in hand; the same with his
 * Terror armor. With no Last Breath, or on the plate too late, one line says why and nothing is released.
 */
final class SimI4Start1223 {

    static final String NAME = "1223-sim-i4-start";
    private static final String CFG = "com.killer560.hub.i4sensors.I4SensorsConfig";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final String SIM = "com.killer560.hub.bosssim.BossSim";
    private static final Vec3 PLATE = new Vec3(63.5, 127.0, 35.5);
    private static final String DEATH = "I should have known that I stood no chance.";
    private static final String GOLDOR = "Who dares trespass into my domain?";
    private static final String WHY = "[Auto Stun Goldor] No shot: ";
    private static final String SLOT = "SLOT ";
    /** Longer than the gap in which a Goldor line still belongs to the Storm death before it. */
    private static final int STALE = 200;

    private SimI4Start1223() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        Object cfg = ModUnderTest.config(CFG);
        WireCapture.describe = p -> p instanceof ServerboundPlayerActionPacket a ? a.getAction().name()
                : p instanceof ServerboundSetCarriedItemPacket s ? SLOT + s.getSlot() : "";
        try {
            SimArmor1115.selectNone(ctx);
            start(ctx, "S1", true);
            command(ctx, "clear @p");
            command(ctx, "item replace entity @p hotbar.0 with bow[custom_data={id:\"TERMINATOR\"}]");
            ctx.waitTicks(3);
            if (!SimLastBreath1223.take(ctx, "last_breath", "LAST_BREATH")) {
                f.add("/simitem gave no Last Breath");
                lastBreath(ctx, true);
            }
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                ModUnderTest.set(cfg, "setStunGoldor", true);
                ModUnderTest.set(cfg, "setAutoI4Enabled", true);
            });
            section1(ctx, f, "a first Section 1 start");

            long mark = capture(ctx);
            SimBossTpto1109.clickSection(ctx, f, "Death (i4)");
            if (until(ctx, "the menu's Death (i4) on the plate", SimI4Start1223::onPlate, 600)) {
                stun(ctx, f, "the menu's Death (i4)", mark);
                select(ctx, "TERROR");
                mark = typed(ctx, f, "/start i4 with Terror");
                stun(ctx, f, "/start i4 with Terror", mark);
                select(ctx, "NONE");
                noBow(ctx, f);
                late(ctx, f);
                ctx.waitTicks(STALE);
            } else {
                f.add("the menu has no start that puts him on the i4 plate before Storm's death");
            }
            section1(ctx, f, "a Section 1 start after an older fight");
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setAutoI4Enabled", false);
                ModUnderTest.set(cfg, "setStunGoldor", false);
            });
            SimArmor1115.selectNone(ctx);
        }
    }

    private static void select(ClientGameTestContext ctx, String armor) {
        Object set = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimArmor", armor);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimLoadout", "setArmor",
                new Class<?>[]{set.getClass()}, new Object[]{set}));
        ctx.waitTicks(6);
    }

    private static void lastBreath(ClientGameTestContext ctx, boolean have) {
        command(ctx, "item replace entity @p hotbar.1 with " + (have ? "bow[custom_data={id:\"LAST_BREATH\"}]" : "air"));
        ctx.waitTicks(3);
    }

    /** Off the plate onto P2's floor, then a fresh wire capture and the log mark that goes with it. */
    private static long capture(ClientGameTestContext ctx) {
        away(ctx);
        WireCapture.start();
        return LogTap.mark();
    }

    private static void away(ClientGameTestContext ctx) {
        tp(ctx, 73.5, 169, 50.5, 0, 0);
    }

    /** Releases the server read with the Last Breath (slot 1) in hand: Auto i4 lets the Terminator go the same way at the device. */
    private static long releases() {
        int slot = 0;
        long n = 0;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (s.text().startsWith(SLOT)) {
                slot = Integer.parseInt(s.text().substring(SLOT.length()));
            } else if (slot == 1 && "RELEASE_USE_ITEM".equals(s.text())) {
                n++;
            }
        }
        return n;
    }

    private static List<String> reasons(long mark) {
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains(WHY)).toList();
    }

    private static boolean onPlate(Minecraft mc) {
        return mc.player != null && McCompat.screen(mc) == null && !(Boolean) call(SIM, "isBuilding") && (Boolean) call(FIGHT, "running")
                && mc.player.position().distanceTo(PLATE) < 1.0;
    }

    private static int serverTick(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.getSingleplayerServer().getTickCount());
    }

    private static long typed(ClientGameTestContext ctx, List<String> f, String how) {
        long mark = capture(ctx);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("start i4"));
        expect(f, how + ": puts him on the i4 plate", until(ctx, how + " on the plate", SimI4Start1223::onPlate, 600), true);
        return mark;
    }

    /** From the plate to a second after Goldor's line: one release, and its arrow hits and shows. */
    private static void stun(ClientGameTestContext ctx, List<String> f, String how, long mark) {
        int plate = serverTick(ctx);
        expect(f, how + ": Storm's death line", waitChat(ctx, mark, DEATH, 300), true);
        int storm = serverTick(ctx);
        expect(f, how + ": Goldor's line", waitChat(ctx, mark, GOLDOR, 200), true);
        int goldor = serverTick(ctx);
        int flash = 0;
        int[] bounced = {0};
        for (int i = 0; i < 25; i++) {
            flash = Math.max(flash, ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(WitherBoss.class,
                    new AABB(PLATE, PLATE).inflate(60)).stream().mapToInt(w -> w.hurtTime).max().orElse(0)));
            // An arrow he turned away is slow beside him; one flying past does about 3 blocks a tick, one in a wall 0.
            serverRun(ctx, s -> {
                double[] g = (double[]) ModUnderTest.staticCall(FIGHT, "bossPos", new Class<?>[]{String.class}, new Object[]{"Goldor"});
                bounced[0] += g == null ? 0 : (int) s.overworld().getEntitiesOfClass(AbstractArrow.class,
                        new AABB(g[0] - 3, g[1] - 4, g[2] - 3, g[0] + 3, g[1] + 5, g[2] + 3)).stream()
                        .mapToDouble(a -> a.getDeltaMovement().length()).filter(v -> v > 0.01 && v < 1.0).count();
            });
        }
        int hitAt = LogTap.since(mark).stream().filter(l -> l.contains("[BossSim] Goldor hit at P3 t")).findFirst()
                .map(l -> Integer.parseInt(l.replaceAll(".*Goldor hit at P3 t (\\d+).*", "$1"))).orElse(-1);
        println(NAME, how + ": death line " + (storm - plate) + " ticks after the plate, Goldor " + (goldor - storm)
                + " later, released " + releases() + " time(s) at death + "
                + ModUnderTest.staticCall("com.killer560.hub.i4sensors.GoldorStun", "lastReleaseTick") + ", Goldor hit at P3 t " + hitAt
                + ", flash " + flash + ", bounced " + bounced[0] + ", said " + reasons(mark));
        expect(f, how + ": time to get ready on the plate (" + (storm - plate) + " ticks)", storm - plate >= 40, true);
        expect(f, how + ": Goldor comes as in the whole fight (" + (goldor - storm) + " ticks)", Math.abs(goldor - storm - 62) <= 4, true);
        expect(f, how + ": releases on the wire", releases(), 1L);
        expect(f, how + ": his arrow hits Goldor within 5 ticks (P3 t " + hitAt + ")", hitAt >= 0 && hitAt <= 5, true);
        expect(f, how + ": Goldor flashes red", flash > 0, true);
        expect(f, how + ": ticks an arrow bounced off Goldor", bounced[0], 0);
        expect(f, how + ": nothing to explain", reasons(mark), List.of());
        expect(f, how + ": the Terminator is back in hand", ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()), 0);
    }

    private static void noBow(ClientGameTestContext ctx, List<String> f) {
        lastBreath(ctx, false);
        long mark = typed(ctx, f, "/start i4 without a Last Breath");
        expect(f, "without a Last Breath: Goldor's line", waitChat(ctx, mark, GOLDOR, 400), true);
        ctx.waitTicks(20);
        told(f, "without a Last Breath", mark, "no Last Breath in your hotbar");
        lastBreath(ctx, true);
    }

    private static void late(ClientGameTestContext ctx, List<String> f) {
        long mark = typed(ctx, f, "/start i4, off the plate at the death");
        away(ctx);
        expect(f, "off the plate: Goldor's line", waitChat(ctx, mark, GOLDOR, 400), true);
        ctx.waitTicks(10);
        expect(f, "off the plate: nothing said", reasons(mark), List.of());
        tp(ctx, PLATE.x, PLATE.y, PLATE.z, 0, 0);
        ctx.waitTicks(20);
        told(f, "on the plate too late", mark, "too late");
    }

    /** His path: Section 1 from the menu, then the i4 plate: one line of chat, naming the start that works, and no shot. */
    private static void section1(ClientGameTestContext ctx, List<String> f, String how) throws Exception {
        long mark = capture(ctx);
        SimBossTpto1109.clickSection(ctx, f, "Section 1");
        expect(f, how + ": Goldor's line", waitChat(ctx, mark, GOLDOR, 1200), true);
        until(ctx, how + " loaded", mc -> McCompat.screen(mc) == null, 200);
        ctx.waitTicks(10);
        expect(f, how + ": nothing said off the plate", reasons(mark), List.of());
        tp(ctx, PLATE.x, PLATE.y, PLATE.z, 0, 0);
        ctx.waitTicks(60);
        told(f, how, mark, "/start i4");
    }

    private static void told(List<String> f, String how, long mark, String part) {
        List<String> said = reasons(mark);
        println(NAME, how + ": said " + said + ", releases " + releases());
        expect(f, how + ": one reason in chat", said.size(), 1);
        expect(f, how + ": the reason has '" + part + "'", said.size() > 0 && said.get(0).contains(part), true);
        expect(f, how + ": releases on the wire", releases(), 0L);
    }
}
