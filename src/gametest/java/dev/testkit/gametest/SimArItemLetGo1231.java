package dev.testkit.gametest;

import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * item-letgo-1231: #2 of a route Auto Secret drives waits for the item secret 3 blocks beside it, past vanilla's pickup reach
 * and inside the Magnetic Talisman's.
 * <ul>
 *   <li><b>96-ar-1231-item-coming</b>: it appears as he lands and can be taken 5 ticks later, as on Hypixel: the wait must be met
 *       by it. A jar without the fix lets go in the tick it sees the item.</li>
 *   <li><b>96-ar-1231-item-gone</b>: it vanishes untaken (a teammate's): the route goes on at once.</li>
 *   <li><b>96-ar-1231-item-stays</b>: it never can be taken (no talisman): let go within {@value #WAIT_MAX} ticks, and on the
 *       next run of the route at once.</li>
 *   <li><b>96-ar-1231-item-full</b>: nothing fits in his inventory (Mines and Pedestal on alpha, 12-31): let go in the same time, and
 *       the line names the full inventory, not the reach.</li>
 * </ul>
 */
final class SimArItemLetGo1231 {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    /** The most ticks the wait itself may take, as the mod logs them. */
    private static final int WAIT_MAX = 11;
    /** The most ticks from the let-go to the warp's use: the sneak has to reach the server first. The server's answer to the use is
     *  not the mod's time (1 tick, or 4 on a busy PC), so nothing here is judged by the landing. */
    private static final int ACT_MAX = 4;
    private static final Pattern ACTED = Pattern.compile("Node #2 ETHERWARP acted (\\d+) tick");
    private static final Pattern LET_GO = Pattern.compile("await let go at 0/1 secrets after (\\d+) tick");
    private static final int NEVER = 32767;

    private SimArItemLetGo1231() {
    }

    static void coming(ClientGameTestContext ctx) {
        run(ctx, "coming", () -> {
            long m = LogTap.mark();
            land(ctx);
            spawn(ctx, 5);
            int waited = goesOn(ctx);
            say(m, "coming", "went on after " + waited + " tick(s)");
            SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m, "item picked up by you"), "the item 3 blocks away was never picked up");
            SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "await let go") && SimAutoRoutesTests.logHas(m, "secrets met"),
                    "#2 gave the item up while it was still coming");
            SimAutoRoutesTests.check(waited >= 0, "#2 never warped on");
        });
    }

    static void gone(ClientGameTestContext ctx) {
        run(ctx, "gone", () -> {
            long m = LogTap.mark();
            land(ctx);
            UUID item = spawn(ctx, NEVER);
            waitSeen(ctx);
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() ->
                    mc.getSingleplayerServer().overworld().getEntity(item).discard()));
            int waited = goesOn(ctx);
            say(m, "gone", "went on " + waited + " tick(s) after the item went");
            SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "item picked up by you"), "he took the item - the case proves nothing");
            SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m, "is gone"), "#2 did not let go because the item was gone");
            SimAutoRoutesTests.check(waited >= 0 && waited <= 8, "#2 warped on " + waited + " tick(s) after the item went, not within 8");
        });
    }

    static void stays(ClientGameTestContext ctx) {
        run(ctx, "stays", () -> {
            long m = LogTap.mark();
            land(ctx);
            spawn(ctx, NEVER);
            int first = goesOn(ctx);
            int held = ticksIn(m, LET_GO);
            int acted = ticksIn(m, ACTED);
            SimAutoRoutesTests.stopRoute(ctx);
            forget(ctx);
            long m2 = LogTap.mark();
            land(ctx);
            int second = goesOn(ctx);
            say(m, "stays", "let go after " + held + " tick(s), warp sent " + acted + " later, landed after " + first + ", on the next run after " + second);
            SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "item picked up by you"), "he took the item - the case proves nothing");
            SimAutoRoutesTests.check(held >= 0 && held <= WAIT_MAX, "#2 let go of an item that never comes after " + held + " tick(s)");
            SimAutoRoutesTests.check(acted >= 0 && acted <= ACT_MAX && first >= 0,
                    "#2 sent its warp " + acted + " tick(s) after it let go and landed after " + first);
            SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m2, "lies out of your pickup reach") && second >= 0 && second <= 8,
                    "#2 waited " + second + " tick(s) again for the item it had given up");
        });
    }

    static void full(ClientGameTestContext ctx) {
        run(ctx, "full", () -> {
            fill(ctx, true);
            try {
                long m = LogTap.mark();
                land(ctx);
                spawn(ctx, 0);
                int first = goesOn(ctx);
                int held = ticksIn(m, LET_GO);
                int acted = ticksIn(m, ACTED);
                say(m, "full", "let go after " + held + " tick(s), warp sent " + acted + " later, landed after " + first);
                SimAutoRoutesTests.check(!SimAutoRoutesTests.logHas(m, "item picked up by you"), "he took the item - the case proves nothing");
                SimAutoRoutesTests.check(SimAutoRoutesTests.logHas(m, "cannot be picked up: the inventory is full"),
                        "#2 did not say that the inventory is full");
                SimAutoRoutesTests.check(held >= 0 && held <= WAIT_MAX && acted >= 0 && acted <= ACT_MAX && first >= 0,
                        "#2 let go after " + held + " tick(s), sent its warp " + acted + " later and landed after " + first);
            } finally {
                fill(ctx, false);
            }
        });
    }

    /** Sticks in every empty slot, or the same slots emptied again. */
    private static void fill(ClientGameTestContext ctx, boolean in) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var inv = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).getInventory();
            for (int i = 0; i < 36; i++) {
                if (in && inv.getItem(i).isEmpty()) {
                    inv.setItem(i, new net.minecraft.world.item.ItemStack(Items.STICK));
                } else if (!in && inv.getItem(i).is(Items.STICK)) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
            }
        }));
        ctx.waitTicks(5);
    }

    private static void run(ClientGameTestContext ctx, String what, Runnable body) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled"));
        SimAutoRoutesTests.resetRoutes(ctx);
        forget(ctx);
        SimAutoRoutesTests.arena(ctx, false);
        SimAutoRoutesTests.giveHotbar(ctx);
        clearItems(ctx);
        JsonObject b = SimAutoRoutesTests.ew(14, 6, 14, 14, false);
        b.addProperty("awaitEnabled", true);
        b.addProperty("await", "SECRET");
        b.addProperty("amount", 1);
        SimAutoRoutesTests.tpRel(ctx, 6.5, 4.5, 0f, 30f);
        SimAutoRoutesTests.writeRoute(ctx, List.of(SimAutoRoutesTests.ew(6, 6, 14, 6, true), b));
        BlockPos at = spot(ctx);
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "itemSecretsForTest", new Class<?>[]{List.class}, new Object[]{List.of(at)});
                ModUnderTest.staticCall(EXECUTOR, "autoSecretDrivesForTest", new Class<?>[]{boolean.class}, new Object[]{true});
            });
            ctx.waitTicks(20);
            body.run();
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "itemSecretsForTest", new Class<?>[]{List.class}, new Object[]{null});
                ModUnderTest.staticCall(EXECUTOR, "autoSecretDrivesForTest", new Class<?>[]{boolean.class}, new Object[]{false});
            });
            SimAutoRoutesTests.stopRoute(ctx);
            SimAutoRoutesTests.resetRoutes(ctx);
            clearItems(ctx);
        }
    }

    private static void forget(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
        SimAutoRoutesTests.forgetChestClicks(ctx);
    }

    private static BlockPos spot(ClientGameTestContext ctx) {
        return SimAutoRoutesTests.realNow(ctx, 17, SimAutoRoutesTests.F, 6);
    }

    /** Onto the start node, whose warp takes him onto #2. */
    private static void land(ClientGameTestContext ctx) {
        SimAutoRoutesTests.tpRel(ctx, 6.5, 4.5, 0f, 30f);
        ctx.waitTicks(10);
        SimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, -90f, 30f);
        SimAutoRoutesTests.check(SimAutoRoutesTests.waitLanded(ctx, 14, 6, 80) != null, "#1 never warped him onto #2");
    }

    /** The tick count in the first line since {@code mark} that fits, or -1. */
    private static int ticksIn(long mark, Pattern line) {
        return LogTap.since(mark).stream().map(line::matcher).filter(Matcher::find).mapToInt(x -> Integer.parseInt(x.group(1)))
                .findFirst().orElse(-1);
    }

    /** Ticks until #2 warped on, or -1. */
    private static int goesOn(ClientGameTestContext ctx) {
        for (int i = 0; i < 120; i++) {
            if (SimAutoRoutesTests.waitLanded(ctx, 14, 14, 0) != null) {
                return i;
            }
            ctx.waitTicks(1);
        }
        return -1;
    }

    private static UUID spawn(ClientGameTestContext ctx, int pickupDelay) {
        BlockPos at = spot(ctx);
        UUID id = UUID.randomUUID();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ItemEntity item = new ItemEntity(server.overworld(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                        SimAutoRoutesTests.secretDrop(Items.PAPER));
                item.setUUID(id);
                item.setPickUpDelay(pickupDelay);
                item.setDeltaMovement(Vec3.ZERO);
                server.overworld().addFreshEntity(item);
            });
        });
        return id;
    }

    private static void waitSeen(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> !mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(4)).isEmpty(), 20);
        ctx.waitTicks(3);
    }

    private static void clearItems(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                List<ItemEntity> all = new java.util.ArrayList<>();
                server.overworld().getAllEntities().forEach(e -> {
                    if (e instanceof ItemEntity i) {
                        all.add(i);
                    }
                });
                all.forEach(ItemEntity::discard);
            });
        });
        ctx.waitTicks(5);
    }

    private static void say(long mark, String what, String line) {
        LogTap.since(mark).stream().filter(l -> l.contains("await") || l.contains("picked up")).forEach(l -> System.out.println("  " + l));
        System.out.println("[96-ar-1231-item-" + what + "] " + line);
    }
}
