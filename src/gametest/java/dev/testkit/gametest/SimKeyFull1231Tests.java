package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-keyfull</b> (mod keyfull-1231): with a full inventory Hypixel left a Wither Key that touched him lying for 10 s
 * (alpha 12-31, 20:57:26 and 20:57:38) and took every one 1.6 to 6 blocks away. The key and that rule are the harness's own,
 * so every jar gets the same: Auto Clear and Auto Secret step off such a key and have it within {@link #SOON} ticks (origin
 * stands on it until it gives the key up); with a slot free, a key that is only slow is waited for where he stands.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimKeyFull1231Tests implements FabricClientGameTest {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final int SOON = 30;
    private static final int SLOW_TICKS = 25;

    private static boolean listening;
    /** Server thread. {@code mobs}: their last death drops the key beside him. */
    private static volatile List<UUID> mobs = List.of();
    private static ArmorStand key;
    private static boolean slow;
    private static int lies;
    /** Ticks it lay until it was taken, how far off he was then, and the ticks it was refused at his feet. */
    private static volatile int takenAfter = -1;
    private static volatile double takenFrom;
    private static volatile int refused;
    private static volatile int id = -1;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!listening) {
            listening = true;
            ServerTickEvents.END_SERVER_TICK.register(SimKeyFull1231Tests::serverTick);
        }
        SimAcAudit1216Kit.run(ctx, "1231-sim-keyfull", (c, failures, name) -> {
            try {
                clear(c, failures);
                secret(c, failures, true);
                secret(c, failures, false);
            } finally {
                mobs = List.of();
                onServer(c, s -> drop(s, null));
            }
        });
    }

    private static void clear(ClientGameTestContext ctx, List<String> failures) {
        SimAcAudit1216Kit.Prepared p = SimAcAudit1216Kit.prepare(ctx, failures, false);
        if (p == null) {
            return;
        }
        String cfg = "autoclear.AutoClearConfig";
        Object keysWere = ctx.computeOnClient(mc -> Mod.get(cfg, "isPickUpKeys"));
        ctx.runOnClient(mc -> Mod.set(cfg, "setPickUpKeys", true));
        fill(ctx, true);
        reset(false);
        mobs = p.placed().stream().map(SimAutoClearTests.Placed::id).toList();
        try {
            SimAcAudit1216Kit.clear(ctx, p, new AtomicReference<>(), new AtomicReference<>(), null, t -> { });
            for (int i = 0; i < 60 && takenAfter < 0; i++) {
                ctx.waitTicks(1);
            }
        } finally {
            mobs = List.of();
            ctx.runOnClient(mc -> Mod.set(cfg, "setPickUpKeys", keysWere));
            ctx.runOnClient(mc -> Mod.staticCall("autoclear.AutoClearFeature", "cancel"));
        }
        judge("Auto Clear", failures);
    }

    private static void secret(ClientGameTestContext ctx, List<String> failures, boolean full) {
        fill(ctx, full);
        onServer(ctx, s -> drop(s, null));
        ctx.waitTicks(40);
        reset(!full);
        onServer(ctx, s -> drop(s, s.getPlayerList().getPlayers().get(0).position().add(0.5, 0, 0)));
        ctx.waitFor(mc -> id >= 0 && known(mc) != null, 200);
        Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            if (!(Boolean) Mod.staticCall(AS, "start", true)) {
                failures.add("setup: Auto Secret did not start");
            }
            Mod.staticCall(AS, "goKey", known(mc), "test");
        });
        for (int i = 0; i < 100 && takenAfter < 0; i++) {
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> Mod.staticCall(AS, "stop", "part over", true));
        if (full) {
            judge("Auto Secret", failures);
            return;
        }
        boolean stepped = SimAcAudit1216Kit.logged(mark, "stepping off it");
        String line = "a slow key with slots free: taken after " + takenAfter + " tick(s) from " + takenFrom + ", stepped off " + stepped;
        println(line + " (he stood at " + from + ")");
        if (takenAfter < SLOW_TICKS || stepped || takenFrom > 1.0) {
            failures.add("he did not wait where he stood: " + line);
        }
    }

    private static void judge(String who, List<String> failures) {
        String line = who + ", full inventory: key #" + id + " taken after " + takenAfter + " tick(s) from "
                + String.format(java.util.Locale.US, "%.2f", takenFrom) + " blocks, refused at his feet for " + refused + " tick(s)";
        println(line);
        if (id < 0 || refused < 1) {
            failures.add("setup: no key was refused at his feet: " + line);
        } else if (takenAfter < 0 || takenAfter > SOON) {
            failures.add("the key was not had within " + SOON + " ticks: " + line);
        }
    }

    // ---------------------------------------------------------------- the harness's key

    private static void reset(boolean slowKey) {
        slow = slowKey;
        takenAfter = -1;
        refused = 0;
        id = -1;
    }

    private static void drop(MinecraftServer server, Vec3 at) {
        if (key != null) {
            key.discard();
            key = null;
        }
        if (at == null) {
            return;
        }
        lies = 0;
        key = new ArmorStand(server.overworld(), at.x, at.y, at.z);
        key.setInvisible(true);
        key.setNoGravity(true);
        key.setCustomName(Component.literal("Wither Key"));
        key.setCustomNameVisible(true);
        server.overworld().addFreshEntity(key);
        id = key.getId();
    }

    private static void serverTick(MinecraftServer server) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerPlayer him = server.getPlayerList().getPlayers().get(0);
        if (!mobs.isEmpty() && mobs.stream().map(server.overworld()::getEntity).noneMatch(e -> e != null && e.isAlive())) {
            mobs = List.of();
            drop(server, him.position().add(0.5, 0, 0));
            return;
        }
        if (key == null) {
            return;
        }
        lies++;
        Vec3 d = key.position().subtract(him.position());
        if (d.length() > 6.0 || slow && lies < SLOW_TICKS) {
            return;
        }
        // Vanilla's touch: a 0.25 wide item in the box of his body grown by 1, 0.5, 1.
        if (him.getInventory().getFreeSlot() < 0 && Math.abs(d.x) < 1.425 && Math.abs(d.z) < 1.425 && d.y > -0.75 && d.y < 2.3) {
            refused++;
            return;
        }
        takenFrom = d.length();
        takenAfter = lies;
        drop(server, null);
        server.getPlayerList().broadcastSystemMessage(
                Component.literal(him.getGameProfile().name() + " has obtained Wither Key!"), false);
    }

    /** Every slot past the two warp items full of stone, or empty. */
    private static void fill(ClientGameTestContext ctx, boolean full) {
        onServer(ctx, s -> {
            var inv = s.getPlayerList().getPlayers().get(0).getInventory();
            for (int i = 2; i < 36; i++) {
                inv.setItem(i, full ? new ItemStack(Items.STONE, 64) : ItemStack.EMPTY);
            }
        });
        ctx.waitFor(mc -> mc.player.getInventory().getItem(20).isEmpty() != full, 200);
    }

    private static void onServer(ClientGameTestContext ctx, java.util.function.Consumer<MinecraftServer> job) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> {
                job.accept(server);
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
    }

    private static Object known(net.minecraft.client.Minecraft mc) {
        for (Object k : (List<?>) Mod.staticCall("doorkeys.DungeonKeys", "known", mc)) {
            if ((Integer) Mod.call(k, "id") == id) {
                return k;
            }
        }
        return null;
    }

    private static void println(String s) {
        System.out.println("[1231-sim-keyfull] " + s);
    }
}
