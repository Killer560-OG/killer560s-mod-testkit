package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

/**
 * HIS RIGHT CLICK JUST AFTER A PATH WARP (rotplace-1230, cheat jar only). He looks at a coal wall; a warp asked of the
 * map's executor turns the body east for its use, and he right-clicks the wall the tick after, while the server still has
 * the warp's look. A stall holds back everything behind each block click for 40 ms (as a server reading late does), so
 * GrimAC (default and experimental checkouts) judges the click by the look it already heard: RotationPlace unless the look
 * went a tick ahead. The click must reach the server no later than the tick after it was due, with his camera unmoved.
 * <ul>
 *   <li>-idle: the click alone, then one after his own mouse flick with no warp, which goes at once.</li>
 *   <li>-use, -attack, -swap, -openclick, -tp: a second right click, a left click, a hotbar key, his inventory opened and
 *       clicked, or the server's teleport in the tick the waiting click goes.</li>
 * </ul>
 */
final class HxRotPlace1230Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String RC = "util.RightClick";
    private static final String AG = "util.ActionGate";
    private static final String ETHER_AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String STALL = "testkit_rotplace_stall";
    private static final int CYCLES = 5;

    private HxRotPlace1230Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "openclick", "tp"}) {
            s.test("1230-hx-rotplace-" + a, c -> run(c, a));
        }
    }

    private static int uses(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(RC, "usesSent"));
    }

    private static void click(Minecraft mc) {
        Mod.staticCall(AG, "setClicks", mc.options.keyUse, 1);
    }

    private static void run(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        BlockPos door = null;
        try {
            door = HxAcDoorOnly1115Cases.stage(c, false);
            int x = door.getX();
            int z = door.getZ();
            c.server().command(String.format("fill %d 69 %d %d 71 %d coal_block", x - 5, z, x + 5, z));
            c.hx().give(2, ETHER_AOTV);
            c.hx().call("dungeon.abilities", "enabled", true);
            BlockPos at = door;
            c.waitUntil("the wall on the client", mc -> mc.level.getBlockState(at.offset(4, 0, 0))
                    .is(net.minecraft.world.level.block.Blocks.COAL_BLOCK), 200);
            stall(c, true);
            int warps = 0;
            int turned = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                back(c, door);
                long since = c.hx().head();
                int items = c.onClient(mc -> (Integer) Mod.staticCall(RC, "itemUsesSent"));
                c.onClient(mc -> {
                    Mod.staticCall(CE, "setExternalOwner", true);
                    Mod.staticCall(CE, "etherPathExact", at.offset(2, -1, 3), null);
                    return null;
                });
                boolean went = false;
                for (int t = 0; t < 60 && !went; t++) {
                    c.ctx().waitTick();
                    went = c.onClient(mc -> (Integer) Mod.staticCall(RC, "itemUsesSent") > items);
                }
                c.check(went, "the warp never used the item, cycle " + n);
                int before = uses(c);
                // Between the warp's tick and the next one: his item back in hand and his right click, as he presses them.
                float off = c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    click(mc);
                    float[] heard = (float[]) Mod.staticCall(RC, "heardLook");
                    return Math.abs(net.minecraft.util.Mth.wrapDegrees(heard[0] - mc.player.getViewYRot(1f)));
                });
                turned += off > 45 ? 1 : 0;
                c.ctx().waitTick();
                int first = uses(c) - before;
                c.onClient(mc -> {
                    switch (a) {
                        case "use" -> click(mc);
                        case "attack" -> KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                        case "swap" -> KeyMapping.click(mc.options.keyHotbarSlots[5].getDefaultKey());
                        case "openclick" -> KeyMapping.click(mc.options.keyInventory.getDefaultKey());
                        default -> {
                        }
                    }
                    return null;
                });
                if (a.equals("tp")) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
                int second = uses(c) - before;
                if (a.equals("openclick")) {
                    c.check(c.onClient(mc -> dev.testkit.compat.McCompat.screen(mc) != null), "his inventory did not open");
                    c.onClient(mc -> {
                        var menu = mc.player.containerMenu;
                        mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                        mc.player.closeContainer();
                        return null;
                    });
                }
                c.ctx().waitTicks(20);
                float view = c.onClient(mc -> Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getViewYRot(1f) - 180f)));
                double moved = c.onClient(mc -> mc.player.getX() - (at.getX() + 0.5));
                int slot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                int server = HxAcDoorOnly1115Cases.blockUses(c, since);
                warps += moved > 1.5 ? 1 : 0;
                per.append(" [off ").append((int) off).append(", packets t+1 ").append(first).append(", t+2 ").append(second)
                        .append(", server use_block ").append(server).append(']');
                c.check(second > 0, "his click had not gone two ticks after he made it:" + per);
                c.check(server > 0, "the server never saw his click:" + per);
                c.check(view < 1f, "his camera moved by " + view + " degrees:" + per);
                if (a.equals("swap")) {
                    c.check(slot == 5, "his hotbar key was lost, slot " + slot);
                }
                c.onClient(mc -> {
                    Mod.staticCall(CE, "cancel");
                    return null;
                });
            }
            c.note(a + ": " + warps + " warp(s), heard look turned at his press " + turned + " of " + CYCLES + ":" + per);
            c.check(warps >= CYCLES - 1, "only " + warps + " warp(s) landed:" + per);
            c.check(turned >= CYCLES - 1, "the server had the warp's look at his press in only " + turned + " cycle(s):" + per);
            if (a.equals("idle")) {
                // His own flick and click in one tick, no warp: nothing waits. No stall: a flick is vanilla's own order.
                stall(c, false);
                back(c, door);
                c.onClient(mc -> {
                    mc.player.setYRot(mc.player.getYRot() - 90f);
                    return null;
                });
                c.ctx().waitTicks(5);
                int before = uses(c);
                c.onClient(mc -> {
                    mc.player.setYRot(mc.player.getYRot() + 90f);
                    click(mc);
                    return null;
                });
                c.ctx().waitTick();
                c.check(uses(c) > before, "his click after a mouse flick with no warp waited a tick");
                c.ctx().waitTicks(10);
            }
        } finally {
            stall(c, false);
            c.onClient(mc -> {
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.hx().give(2, "minecraft:air");
            if (door != null) {
                c.server().command(String.format("fill %d 69 %d %d 71 %d air", door.getX() - 5, door.getZ(), door.getX() + 5, door.getZ()));
            }
            HxAcDoorOnly1115Cases.clean(c, door);
        }
    }

    /** Back before the wall, facing it, the stick in hand. */
    private static void back(Session c, BlockPos door) {
        c.hx().call("dungeon.tp", "x", door.getX() + 0.5, "y", 69.0, "z", door.getZ() + 3.5, "yaw", 180f, "pitch", 0f);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.waitUntil("back before the wall", mc -> mc.player.onGround()
                && Math.abs(mc.player.getX() - (door.getX() + 0.5)) < 0.1, 60);
        c.ctx().waitTicks(10);
    }

    private static void stall(Session c, boolean on) {
        c.onClient(mc -> {
            ChannelPipeline p = ((io.netty.channel.Channel) Mod.field((Object) mc.getConnection().getConnection(), "channel")).pipeline();
            if (p.get(STALL) != null) {
                p.remove(STALL);
            }
            if (on) {
                p.addBefore("packet_handler", STALL, new ChannelOutboundHandlerAdapter() {
                    @Override
                    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                        ctx.write(msg, promise);
                        if (msg instanceof ServerboundUseItemOnPacket) {
                            ctx.flush();
                            Thread.sleep(40);
                        }
                    }
                });
            }
            return null;
        });
    }
}
