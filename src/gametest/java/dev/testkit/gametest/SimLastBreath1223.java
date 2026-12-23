package dev.testkit.gametest;

import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.tp;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1223-sim-last-breath} (killer560 2026-12-23: "add in last breath to items in sim items."). Sim Items lists the Last
 * Breath and /simitem gives it, with its real id, name and lore, where the mod's hotbar lookup finds it. Held down it draws
 * like Hypixel's (no shortbow) with no arrow in the inventory: one release on the wire and one arrow a draw, a short draw
 * slower than a full one. Its arrow hits Goldor and kills mobs, and never arms the Terminator's Salvation.
 */
final class SimLastBreath1223 {

    static final String NAME = "1223-sim-last-breath";
    private static final String ID = "LAST_BREATH";
    private static final String ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String BOW = "com.killer560.hub.roomsim.SimTerminator";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final Vec3 PLATE = new Vec3(63.5, 127.0, 35.5);

    private SimLastBreath1223() {
    }

    /** One draw: ticks drawn when let go (-1 not drawing), releases on the wire, arrows the sim let go, the fastest seen. */
    private record Shot(int drawn, long releases, int arrows, double speed) {
    }

    static int hotbarSlot(Minecraft mc, String id) {
        return (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "findHotbarSlot",
                new Class<?>[]{LocalPlayer.class, String.class}, new Object[]{mc.player, id});
    }

    /** Takes one sim item the way he types it. */
    static boolean take(ClientGameTestContext ctx, String word, String id) {
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("simitem " + word));
        return until(ctx, id + " in the hotbar", mc -> hotbarSlot(mc, id) >= 0, 60);
    }

    private static int fired() {
        return (Integer) ModUnderTest.staticCall(BOW, "arrowsFired");
    }

    private static Shot shoot(ClientGameTestContext ctx, int ticks) {
        command(ctx, "kill @e[type=arrow]");
        int before = fired();
        WireCapture.describe = p -> p instanceof ServerboundPlayerActionPacket a ? a.getAction().name() : "";
        WireCapture.start();
        ctx.getInput().holdKey(o -> o.keyUse);
        ctx.waitTicks(ticks);
        int drawn = ctx.computeOnClient(mc -> mc.player.isUsingItem() ? mc.player.getTicksUsingItem() : -1);
        ctx.getInput().releaseKey(o -> o.keyUse);
        double[] speed = {0};
        for (int i = 0; i < 12 && speed[0] == 0; i++) {
            serverRun(ctx, s -> s.overworld().getEntitiesOfClass(AbstractArrow.class, new AABB(PLATE, PLATE).inflate(60))
                    .forEach(a -> speed[0] = Math.max(speed[0], a.getDeltaMovement().length())));
        }
        ctx.waitTicks(3);
        WireCapture.stop();
        long releases = WireCapture.snapshot().stream().filter(s -> "RELEASE_USE_ITEM".equals(s.text())).count();
        Shot shot = new Shot(drawn, releases, fired() - before, speed[0]);
        println(NAME, "held " + ticks + " ticks: " + shot);
        return shot;
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        long mark = start(ctx, "S1", true);
        SimArmor1115.selectNone(ctx);
        command(ctx, "clear @p");
        ctx.waitTicks(3);
        try {
            List<?> entries = (List<?>) call(ITEMS, "entries");
            expect(f, "Sim Items lists the Last Breath", String.valueOf(entries).contains("skyblockId=" + ID
                    + ", displayName=Last Breath"), true);
            expect(f, "a co-op guest can ask for it", ((List<?>) call(ITEMS, "giveIds")).contains(ID), true);
            boolean given = take(ctx, "last_breath", ID);
            expect(f, "/simitem last_breath puts it in the hotbar, found by its id", given, true);
            if (!given) {
                return;
            }
            item(ctx, f);
            goldor(ctx, f, mark);

            tp(ctx, PLATE.x, PLATE.y, PLATE.z, 0, 0);
            Shot weak = shoot(ctx, 5);
            Shot full = shoot(ctx, 26);
            expect(f, "one release and one arrow for the short draw", weak.releases + "/" + weak.arrows, "1/1");
            expect(f, "one release and one arrow for the full draw", full.releases + "/" + full.arrows, "1/1");
            expect(f, "the full draw really drew (" + full.drawn + " ticks)", full.drawn >= 20, true);
            expect(f, "full power flies at a bow's 3 blocks a tick (" + full.speed + ")", full.speed > 2.7 && full.speed < 3.1, true);
            expect(f, "a short draw flies slower (" + weak.speed + ")", weak.speed > 0.1 && weak.speed < 1.3, true);
            mobs(ctx, f);
            int left = ctx.computeOnClient(mc -> mc.player.getInventory().countItem(Items.ARROW));
            expect(f, "no arrows appeared in the inventory", left, 0);
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUse);
            WireCapture.stop();
            WireCapture.describe = null;
            command(ctx, "kill @e[tag=tklb]");
            command(ctx, "kill @e[type=arrow]");
        }
    }

    private static void item(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(hotbarSlot(mc, ID)));
        ItemStack bow = ctx.computeOnClient(mc -> mc.player.getMainHandItem().copy());
        String lore = bow.get(DataComponents.LORE).lines().stream().map(Component::getString).collect(Collectors.joining(" | "));
        println(NAME, bow.getHoverName().getString() + ": " + lore);
        expect(f, "it is a bow", bow.is(Items.BOW), true);
        expect(f, "its name", bow.getHoverName().getString(), "Last Breath");
        for (String want : new String[]{"Damage: +200", "Strength: +180", "Crit Damage: +50%", "max Defense", "LEGENDARY DUNGEON BOW"}) {
            expect(f, "its lore has '" + want + "'", lore.contains(want), true);
        }
        expect(f, "its lore calls it no shortbow", lore.toLowerCase(Locale.ROOT).contains("shortbow"), false);
    }

    /** From the i4 plate at Goldor, who walks 0.048 a tick toward +x in the first seconds of a start at section 1. */
    private static void goldor(ClientGameTestContext ctx, List<String> f, long mark) {
        tp(ctx, PLATE.x, PLATE.y, PLATE.z, 0, 0);
        double[] at = (double[]) ModUnderTest.staticCall(FIGHT, "bossPos", new Class<?>[]{String.class}, new Object[]{"Goldor"});
        // 26 ticks of draw and 7 of flight on from here.
        Vec3 target = new Vec3(at[0] + 0.048 * 33, at[1] + 1.75, at[2]);
        double[] arc = (double[]) ModUnderTest.staticCall("com.killer560.hub.f7spots.ArrowArc", "lowArc",
                new Class<?>[]{Vec3.class, Vec3.class}, new Object[]{PLATE.add(0, 1.62, 0), target});
        ctx.runOnClient(mc -> {
            mc.player.setYRot((float) arc[0]);
            mc.player.setXRot((float) arc[1]);
        });
        ctx.waitTicks(1);
        shoot(ctx, 26);
        boolean hit = until(ctx, "Goldor hit", mc -> LogTap.since(mark).stream()
                .anyMatch(l -> l.contains("[BossSim] Goldor hit at P3 t")), 30);
        expect(f, "its arrow hits Goldor (aimed at " + target + ")", hit, true);
    }

    /** Three mobs, one draw each: they die, and three different mobs hit would have armed the Terminator's Salvation. */
    private static void mobs(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BOW, "reset"));
        for (int i = 1; i <= 3; i++) {
            command(ctx, String.format(Locale.ROOT, "summon minecraft:zombie %.2f %.2f %.2f {NoAI:1b,NoGravity:1b,Silent:1b,Tags:[\"tklb\"]}",
                    PLATE.x, PLATE.y + 0.4, PLATE.z + 6));
            ctx.waitTicks(3);
            shoot(ctx, 26);
            int[] alive = {-1};
            for (int t = 0; t < 30 && alive[0] != 0; t++) {
                serverRun(ctx, s -> alive[0] = (int) s.overworld().getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Zombie.class,
                        new AABB(PLATE, PLATE).inflate(20)).stream().filter(z -> z.isAlive()).count());
            }
            expect(f, "mob " + i + " died to one arrow (still alive)", alive[0], 0);
        }
        boolean armed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(BOW, "salvationArmedForTest",
                new Class<?>[]{java.util.UUID.class}, new Object[]{mc.player.getUUID()}));
        expect(f, "three mobs hit do not arm the Terminator's Salvation", armed, false);
    }
}
