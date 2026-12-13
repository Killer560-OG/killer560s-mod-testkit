package dev.testkit.gametest;

import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Clear Wither Doors must not change what a dig on a door does (hisfix-e-1202, coordinator: with the glass in the client
 * level vanilla computed the dig from glass, hardness 0.3, so STOP_DESTROY went out early and the door fell to air on his
 * screen while the server still had coal). Each case holds the attack key on a real coal door block on the Grim server
 * twice, switch OFF and then ON (default and experimental Grim, by the checkout's config), and compares:
 * <ul>
 *   <li>the sent dig / use packets with their tick relative to the first dig (START, STOP, ABORT, USE_ITEM_ON, USE_ITEM),
 *       identical ON and OFF;</li>
 *   <li>the block's client state every tick (air or solid), identical ON and OFF (the glass reads as solid);</li>
 *   <li>that the feature acted (12 glass blocks and a swap count of 12 before the ON dig) and the digs really went out.</li>
 * </ul>
 * Cases: 1202-grim-cwd-sword (Hyperion-like sword, held), 1202-grim-cwd-pick (pickaxe, held until it breaks),
 * 1202-grim-cwd-use (pickaxe held, a right click use on the block the tick before the hold), 1202-grim-cwd-walk (sword held
 * while walking into the door). Cheat build only.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class GrimClearWitherDoorsDig1202Tests implements FabricClientGameTest {
    private static final String CWD = "com.killer560.hub.doorhelpers.ClearWitherDoors";
    private static final String SCANNER = "com.killer560.hub.doorhelpers.DoorScanner";
    private static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    /** Door cell 1 of the dungeon grid (DoorScanner): coal slab 3 wide along z, y 69..72, roof at y 73. */
    private static final int DX = -169;
    private static final int DZ = -185;
    private static final BlockPos TARGET = new BlockPos(DX, 70, DZ);
    private static final List<BlockPos> SLAB = new ArrayList<>();

    static {
        for (int z = DZ - 1; z <= DZ + 1; z++) {
            for (int y = 69; y <= 72; y++) {
                SLAB.add(new BlockPos(DX, y, z));
            }
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        variant(ctx, "1202-grim-cwd-sword", "iron_sword", 30, false, false);
        variant(ctx, "1202-grim-cwd-pick", "diamond_pickaxe", 40, false, false);
        variant(ctx, "1202-grim-cwd-use", "diamond_pickaxe", 40, true, false);
        variant(ctx, "1202-grim-cwd-walk", "iron_sword", 30, false, true);
    }

    private void variant(ClientGameTestContext ctx, String name, String item, int hold, boolean use, boolean walk) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Clear Wither Doors is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        Scenario.labelServerAs(DUNGEON_LABEL);
        double sx = DX - 2.5, sz = DZ + 0.5;
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(DX, 68, DZ, 8)
                        // the world can have terrain above the roof: Door Helpers needs the column's top block at y 73
                        .fill(DX - 8, 74, DZ - 8, DX + 8, 140, DZ + 8, "air")
                        .fill(DX - 1, 73, DZ - 1, DX + 1, 73, DZ + 1, "stone")
                        .survival()
                        .clearInventory()
                        .give(item, 1)
                        .command("effect clear @p")
                        .skyblockSidebar("F7")
                        .spawn(sx, sz, -90f)
                        .build(),
                (server, scenario) -> {
                    try {
                        resetDoor(server, ctx, sx, sz);
                        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "isInDungeon"), 200);
                        List<String> off = trial(ctx, server, scenario, false, hold, use, walk, sx, sz);
                        resetDoor(server, ctx, sx, sz);
                        List<String> on = trial(ctx, server, scenario, true, hold, use, walk, sx, sz);
                        scenario.log("OFF " + off);
                        scenario.log("ON  " + on);
                        if (!sameDig(off, on)) {
                            throw new AssertionError("with Clear Wither Doors ON the dig differs from OFF: OFF " + off + " ON " + on);
                        }
                    } finally {
                        setSwitch(ctx, false);
                        WireCapture.stop();
                        WireCapture.describe = null;
                    }
                });
    }

    /** Same packets and block states; a packet's tick offset may differ by 2, because it is read on the netty thread. */
    private static boolean sameDig(List<String> a, List<String> b) {
        if (a.size() != b.size()) {
            return false;
        }
        java.util.regex.Pattern at = java.util.regex.Pattern.compile(" \\+(\\d+)$");
        for (int i = 0; i < a.size(); i++) {
            java.util.regex.Matcher x = at.matcher(a.get(i)), y = at.matcher(b.get(i));
            boolean fx = x.find(), fy = y.find();
            if (fx && fy ? !a.get(i).substring(0, x.start()).equals(b.get(i).substring(0, y.start()))
                    || Math.abs(Integer.parseInt(x.group(1)) - Integer.parseInt(y.group(1))) > 2
                    : !a.get(i).equals(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** One hold on the door. Returns the packets and the per-tick block state, as strings; throws when it proves nothing. */
    private List<String> trial(ClientGameTestContext ctx, TestServer server, Scenario scenario, boolean on, int hold,
                               boolean use, boolean walk, double sx, double sz) {
        setSwitch(ctx, on);
        if (on) {
            try {
                ctx.waitFor(mc -> count(mc, Blocks.GLASS) == SLAB.size(), 400);
            } catch (AssertionError e) {
                throw new AssertionError("switch ON but the door never turned to glass: " + ctx.computeOnClient(mc -> "glass "
                        + count(mc, Blocks.GLASS) + " coal " + count(mc, Blocks.COAL_BLOCK) + " swapped "
                        + ModUnderTest.staticCall(CWD, "swapped") + " inDungeon "
                        + ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "isInDungeon") + " inBoss "
                        + ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature", "isInBoss") + " lockedDoors "
                        + ModUnderTest.staticCall(SCANNER, "lockedDoors", new Class<?>[]{Minecraft.class}, new Object[]{mc})));
            }
            int swapped = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CWD, "swapped"));
            if (swapped != SLAB.size()) {
                throw new AssertionError("switch ON but the mod shows " + swapped + " swapped blocks, not 12 - the feature did not act");
            }
        } else {
            int glass = ctx.computeOnClient(mc -> count(mc, Blocks.GLASS));
            if (glass != 0 || ctx.computeOnClient(mc -> count(mc, Blocks.COAL_BLOCK)) != SLAB.size()) {
                throw new AssertionError("switch OFF but the door is not 12 coal blocks on the client (glass " + glass + ")");
            }
        }
        // The look: the camera onto the door block, the server has heard it, then the attack key as a player holds it.
        ctx.runOnClient(mc -> mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                new net.minecraft.world.phys.Vec3(TARGET.getX() + 0.5, TARGET.getY() + 0.5, TARGET.getZ() + 0.5)));
        ctx.waitTicks(4);
        String aimed = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult));
        if (!aimed.equals(TARGET.toShortString())) {
            throw new AssertionError("the crosshair is on " + aimed + ", not the door block " + TARGET.toShortString());
        }
        WireCapture.describe = pkt -> {
            Minecraft mc = Minecraft.getInstance();
            String t = " t" + (mc.player == null ? -1 : mc.player.tickCount); // client ticks: the server resyncs level game time
            if (pkt instanceof ServerboundPlayerActionPacket a) {
                return a.getAction() + " " + a.getPos().toShortString() + t;
            }
            if (pkt instanceof ServerboundUseItemOnPacket) {
                return "USE_ITEM_ON" + t;
            }
            return pkt instanceof ServerboundUseItemPacket ? "USE_ITEM" + t : "";
        };
        // vanilla keeps a 5 tick destroyDelay after a block breaks (only continueDestroyBlock counts it down), so the second
        // trial would start 5 ticks late whatever the mod does: both trials start from delay 0.
        scenario.log((on ? "ON" : "OFF") + " destroyDelay before: " + ctx.computeOnClient(mc -> {
            try {
                var f = mc.gameMode.getClass().getDeclaredField("destroyDelay");
                f.setAccessible(true);
                int v = f.getInt(mc.gameMode);
                f.setInt(mc.gameMode, 0);
                return v;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }));
        WireCapture.start();
        StringBuilder states = new StringBuilder();
        if (use) {
            // vanilla sends no use while a block is being dug (startUseItem checks isDestroying), so the right click on
            // the door goes the tick before the dig starts
            ctx.getInput().pressKey(o -> o.keyUse);
        }
        ctx.getInput().holdKey(o -> o.keyAttack);
        if (walk) {
            ctx.getInput().holdKey(o -> o.keyUp);
        }
        for (int t = 0; t < hold; t++) {
            ctx.waitTick();
            String st = ctx.computeOnClient(mc -> {
                var s = mc.level.getBlockState(TARGET);
                return s.isAir() ? "A" : "S"; // glass over the door counts as solid (doorclick-1205: it stays glass under a dig)
            });
            states.append(st);
        }
        ctx.getInput().releaseKey(o -> o.keyAttack);
        if (walk) {
            ctx.getInput().releaseKey(o -> o.keyUp);
        }
        ctx.waitTicks(6);
        WireCapture.stop();
        double x = ctx.computeOnClient(mc -> mc.player.getX());
        List<String> out = new ArrayList<>();
        long first = -1;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (s.text() == null || s.text().isEmpty() || s.text().startsWith("net.minecraft")) {
                continue;
            }
            String[] parts = s.text().split(" t");
            long tick = Long.parseLong(parts[parts.length - 1]);
            if (first < 0) {
                first = tick;
            }
            out.add(parts[0] + " +" + (tick - first));
        }
        String joined = String.join(",", out);
        if (!joined.contains("START_DESTROY_BLOCK")) {
            throw new AssertionError("no dig went out (wire: " + out + ") - the case proves nothing");
        }
        if (use && !joined.contains("USE_ITEM_ON")) {
            throw new AssertionError("the use on the block went out as no USE_ITEM_ON (wire: " + out + ")");
        }
        if (walk && x >= DX - 0.25) {
            throw new AssertionError("the player walked into the door: x " + x);
        }
        scenario.log((on ? "ON" : "OFF") + " states " + states + " x " + String.format(java.util.Locale.ROOT, "%.2f", x) + " wire " + out);
        out.add("states " + states);
        return out;
    }

    private void resetDoor(TestServer server, ClientGameTestContext ctx, double sx, double sz) {
        server.command("fill " + DX + " 69 " + (DZ - 1) + " " + DX + " 72 " + (DZ + 1) + " minecraft:coal_block");
        server.command("tp @p " + sx + " 69 " + sz + " -90 0");
        ctx.waitTicks(15);
        ctx.waitFor(mc -> count(mc, Blocks.COAL_BLOCK) + count(mc, Blocks.GLASS) == SLAB.size(), 200);
        // a door cell scanned before the console's coal reached the client stays cached as a plain door: scan afresh
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SCANNER, "reset"));
    }

    private static int count(Minecraft mc, net.minecraft.world.level.block.Block b) {
        int n = 0;
        for (BlockPos p : SLAB) {
            if (mc.level.getBlockState(p).is(b)) {
                n++;
            }
        }
        return n;
    }

    private static void setSwitch(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.set(dev.testkit.gametest.mod.Mod.field(CWD, "CFG"), "setEnabled", on));
    }
}
