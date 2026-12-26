package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1223-ar-chestloot: an item that shows beside a chest he clicked is that chest's loot however late he picks it up, and an
 * item secret a few blocks from the chest stays a secret however soon after the click it shows (Chains counted loot fetched
 * on a second visit as its second secret; Grand Library's item lies 4.4 blocks from its chest). Real clicks and pickups.
 */
final class HxChestLoot1223Cases {
    private static final String MEMORY = "autoroutes.RouteRunMemory";
    private static final BlockPos CHEST = new BlockPos(-417, 151, -422);

    private HxChestLoot1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-ar-chestloot", HxChestLoot1223Cases::chestLoot);
    }

    private static void chestLoot(Session c) {
        c.server().command("setblock -417 151 -422 minecraft:chest");
        c.server().command("kill @e[type=item]");
        try (Settings on = new Settings(c).with("autoroutes.AutoRoutesConfig", "Enabled", true)
                .with("dungeonalerts.DungeonAlertsConfig", "SecretClickedEnabled", true)) {
            dungeon(c);
            c.onClient(mc -> {
                // An earlier case can leave the boss latched: secrets are not read there.
                Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
                Mod.setField("secrets.DungeonState", "bossPhaseActive", false);
                return null;
            });
            c.waitUntil("the client sees the chest", mc -> mc.level.getBlockState(CHEST).is(Blocks.CHEST), 60);
            List<String> wrong = new ArrayList<>();
            // 1.3 blocks from the chest's middle, picked up about three seconds after the click.
            Pickup loot = clickThenItem(c, -419.5, new Vec3(-416.5, 151.1, -420.6), 52);
            if (loot.remembered() || loot.sounded()) {
                wrong.add("a chest's loot picked up " + loot.afterClick() + " ticks after the click counted as an item secret (run memory "
                        + loot.remembered() + ", Secret Clicked " + loot.sounded() + ")");
            }
            // 3.8 blocks from it, picked up under a second after the click.
            Pickup secret = clickThenItem(c, -419.0, new Vec3(-417.5, 151.1, -417.9), 8);
            if (!secret.remembered() || !secret.sounded()) {
                wrong.add("an item secret 3.8 blocks from a chest clicked " + secret.afterClick() + " ticks before was taken for its loot"
                        + " (run memory " + secret.remembered() + ", Secret Clicked " + secret.sounded() + ")");
            }
            c.note("loot beside the chest: picked up " + loot.afterClick() + " ticks after the click, counted " + loot.remembered() + "/"
                    + loot.sounded() + "; item 3.8 blocks off: " + secret.afterClick() + " ticks, counted " + secret.remembered() + "/"
                    + secret.sounded());
            c.check(wrong.isEmpty(), String.join("; ", wrong));
        } finally {
            c.server().command("setblock -417 151 -422 minecraft:air");
            c.server().command("kill @e[type=item]");
            c.ctx().runOnClient(mc -> Mod.staticCall(MEMORY, "reset"));
        }
    }

    private record Pickup(int afterClick, boolean remembered, boolean sounded) {
    }

    /** Clicks the chest from z = {@code from}, shows a Decoy at {@code at} five ticks later and lets him pick it up {@code delay} ticks after that. */
    private static Pickup clickThenItem(Session c, double from, Vec3 at, int delay) {
        c.server().command("tp @p -417.5 151 " + from + " facing -416.5 151.5 -421.5");
        c.ctx().waitTicks(5);
        c.ctx().runOnClient(mc -> {
            Mod.staticCall(MEMORY, "reset");
            Mod.forgetChestClicks();
        });
        long mark = LogTap.mark();
        c.onClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(CHEST), Direction.UP, CHEST, false)));
        c.ctx().waitTicks(3);
        c.onClient(mc -> {
            mc.player.closeContainer();
            return null;
        });
        c.ctx().waitTicks(2);
        c.server().command("summon item " + at.x + " " + at.y + " " + at.z + " {Item:{id:\"minecraft:paper\",count:1,components:"
                + "{\"minecraft:custom_name\":{text:\"Decoy\"}}},PickupDelay:" + delay + "s,Motion:[0.0,0.0,0.0]}");
        AABB there = new AABB(at, at).inflate(1);
        c.waitUntil("the Decoy shows", mc -> !mc.level.getEntitiesOfClass(ItemEntity.class, there).isEmpty(), 40);
        int ticks = 5;
        while (ticks < 200 && c.onClient(mc -> !mc.level.getEntitiesOfClass(ItemEntity.class, there).isEmpty())) {
            c.ctx().waitTicks(1);
            ticks++;
        }
        c.check(ticks < 200, "he never picked the Decoy up at " + at + ": nothing measured");
        c.ctx().waitTicks(3);
        boolean remembered = c.onClient(mc -> (Boolean) Mod.staticCall(MEMORY, "gotNear", "item", at, 2.5));
        boolean sounded = LogTap.since(mark).stream().anyMatch(l -> l.contains("[SecretSound] secret item: Decoy"));
        return new Pickup(ticks, remembered, sounded);
    }
}
