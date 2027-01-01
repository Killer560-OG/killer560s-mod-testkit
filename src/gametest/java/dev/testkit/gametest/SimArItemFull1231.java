package dev.testkit.gametest;

import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 96-ar-1231-item-fullfloat: #2 of a route Auto Secret drives waits for an item secret that floats in water 3 blocks beside it,
 * and his inventory has no slot left. Nothing can come, so the wait lets go within {@value #MAX} ticks; a jar without the fix
 * takes the floating item for one still on its way and stands there until he sells something (a live alpha run: 200 ticks).
 * With a slot free the same item is still waited for and taken once it can be.
 */
final class SimArItemFull1231 {
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final int MAX = 40;
    private static final int TAKE_TICKS = 10;
    private static final Pattern LET_GO = Pattern.compile("await let go at .* after (\\d+) tick");

    private SimArItemFull1231() {
    }

    static void floats(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled"));
        SimAutoRoutesTests.resetRoutes(ctx);
        SimAutoRoutesTests.arena(ctx, false);
        BlockPos at = SimAutoRoutesTests.realNow(ctx, 17, SimAutoRoutesTests.F, 6);
        try {
            SimAutoRoutesTests.giveHotbar(ctx);
            clearItems(ctx);
            server(ctx, (s, p) -> {
                // A basin, so the water stays one block and the item drifts nowhere.
                for (BlockPos side : List.of(at.north(), at.south(), at.east(), at.west())) {
                    s.overworld().setBlockAndUpdate(side, Blocks.STONE.defaultBlockState());
                }
                s.overworld().setBlockAndUpdate(at, Blocks.WATER.defaultBlockState());
            });
            JsonObject b = SimAutoRoutesTests.ew(14, 6, 14, 14, false);
            b.addProperty("awaitEnabled", true);
            b.addProperty("await", "SECRET");
            b.addProperty("amount", 1);
            SimAutoRoutesTests.tpRel(ctx, 6.5, 4.5, 0f, 30f);
            SimAutoRoutesTests.writeRoute(ctx, List.of(SimAutoRoutesTests.ew(6, 6, 14, 6, true), b));
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "itemSecretsForTest", new Class<?>[]{List.class}, new Object[]{List.of(at)});
                ModUnderTest.staticCall(EXECUTOR, "autoSecretDrivesForTest", new Class<?>[]{boolean.class}, new Object[]{true});
            });
            ctx.waitTicks(20);

            fill(ctx, true);
            long m = LogTap.mark();
            int full = visit(ctx, at, 32767, 120);
            say(m, "full inventory: went on after " + full + " tick(s)");
            SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "item picked up by you"), "he took the item - the case proves nothing");
            // The mod's own count: half a second is what an item with nowhere to go gets.
            int held = LogTap.since(m).stream().map(LET_GO::matcher).filter(Matcher::find)
                    .mapToInt(x -> Integer.parseInt(x.group(1))).findFirst().orElse(-1);
            SimAutoRoutesTests.check(held >= TAKE_TICKS, "#2 let go after " + held + " tick(s): it never waited for the item");
            SimAutoRoutesTests.check(full <= MAX, "#2 stood " + (full < 0 ? "120+" : full) + " tick(s) for an item a full inventory cannot take");
            SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m, "the inventory is full"), "#2 did not let go because of the full inventory");

            SimAutoRoutesTests.stopRoute(ctx);
            fill(ctx, false);
            clearItems(ctx);
            long m2 = LogTap.mark();
            int room = visit(ctx, at, 30, 120);
            say(m2, "a slot free: went on after " + room + " tick(s)");
            SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m2, "item picked up by you") && room >= 0
                    && !SimAutoRoutesTests.logHas(m2, "await let go"), "with a slot free #2 gave up an item it could have had");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "itemSecretsForTest", new Class<?>[]{List.class}, new Object[]{null});
                ModUnderTest.staticCall(EXECUTOR, "autoSecretDrivesForTest", new Class<?>[]{boolean.class}, new Object[]{false});
            });
            SimAutoRoutesTests.stopRoute(ctx);
            SimAutoRoutesTests.resetRoutes(ctx);
            clearItems(ctx);
            server(ctx, (s, p) -> p.getInventory().clearContent());
            ctx.waitTicks(3);
            SimAutoRoutesTests.giveHotbar(ctx);
            SimAutoRoutesTests.arena(ctx, false);
        }
    }

    /** Onto #2 with the item floating by it, and the ticks until #2 warped on (-1: not within {@code max}). */
    private static int visit(ClientGameTestContext ctx, BlockPos at, int delay, int max) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
        SimAutoRoutesTests.tpRel(ctx, 6.5, 4.5, 0f, 30f);
        server(ctx, (s, p) -> {
            ItemEntity item = new ItemEntity(s.overworld(), at.getX() + 0.5, at.getY() + 0.6, at.getZ() + 0.5,
                    SimAutoRoutesTests.secretDrop(Items.PAPER));
            item.setPickUpDelay(delay);
            item.setDeltaMovement(Vec3.ZERO);
            s.overworld().addFreshEntity(item);
        });
        ctx.waitTicks(20);
        boolean floating = ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(at).inflate(1)).stream().anyMatch(e -> !e.onGround() && !e.isNoGravity()));
        SimAutoRoutesTests.check(floating, "the item does not float - the case proves nothing");
        SimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, -90f, 30f);
        SimAutoRoutesTests.check(SimAutoRoutesTests.waitLanded(ctx, 14, 6, 80) != null, "#1 never warped him onto #2");
        for (int i = 0; i < max; i++) {
            if (SimAutoRoutesTests.waitLanded(ctx, 14, 14, 0) != null) {
                return i;
            }
            if (i == delay) {
                // Into his own body, as the talisman brings it.
                server(ctx, (s, p) -> s.overworld().getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(at).inflate(2)).forEach(e -> e.setPos(p.position())));
            }
            ctx.waitTicks(1);
        }
        return -1;
    }

    /** Every empty slot taken by something that stacks with nothing, or those taken away again. */
    private static void fill(ClientGameTestContext ctx, boolean full) {
        server(ctx, (s, p) -> {
            for (int i = 0; i < 36; i++) {
                ItemStack in = p.getInventory().getItem(i);
                if (full && in.isEmpty()) {
                    p.getInventory().setItem(i, new ItemStack(Items.WOODEN_HOE));
                } else if (!full && in.is(Items.WOODEN_HOE)) {
                    p.getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
        });
        ctx.waitTicks(5);
    }

    private static void clearItems(ClientGameTestContext ctx) {
        server(ctx, (s, p) -> {
            List<ItemEntity> all = new java.util.ArrayList<>();
            s.overworld().getAllEntities().forEach(e -> {
                if (e instanceof ItemEntity i) {
                    all.add(i);
                }
            });
            all.forEach(ItemEntity::discard);
        });
        ctx.waitTicks(3);
    }

    private static void server(ClientGameTestContext ctx, java.util.function.BiConsumer<net.minecraft.server.MinecraftServer,
            net.minecraft.server.level.ServerPlayer> body) {
        ctx.runOnClient(mc -> {
            var s = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            s.execute(() -> body.accept(s, s.getPlayerList().getPlayer(id)));
        });
        ctx.waitTicks(2);
    }

    private static void say(long mark, String line) {
        LogTap.since(mark).stream().filter(l -> l.contains("await") || l.contains("picked up")).forEach(l -> System.out.println("  " + l));
        System.out.println("[96-ar-1231-item-fullfloat] " + line);
    }
}
