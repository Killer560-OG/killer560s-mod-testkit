package dev.testkit.server.hx.dungeon;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * Hypixel's right/left-click abilities that Auto Routes drives, as SERVER behavior on the GrimAC test server - the same
 * model the mod's own dungeon sim answers its packets with ({@code roomsim.SimAbilities} / {@code SimItems}), rebuilt
 * here because the testmod cannot load the mod. Off until {@code dungeon.abilities} turns it on, so no other scenario
 * sees it.
 *
 * <ul>
 *   <li><b>Etherwarp</b>: a use packet ({@code ServerboundUseItemPacket}) while the SERVER has the player sneaking, with
 *       an Aspect of the Void/End carrying {@code ethermerge:1} or an Etherwarp Conduit: a voxel walk from the sneaking
 *       eye (1.27) along the rotation the use packet carried, up to 57 + tuners blocks, to the first solid block with
 *       two free blocks above it; the player is teleported onto it at the top of its collision box + 0.05 with a real
 *       server teleport (relative rotation, so the camera is untouched) - a position packet and its confirmation, as
 *       Hypixel does. Same walk as {@code TeleportUtils.traverseVoxels}, except "passable" here means "no collision
 *       box" rather than the mod's block list; the two agree for every block the scenarios use.</li>
 *   <li><b>Instant Transmission</b>: the same items without sneak: along the look in quarter-block steps, up to
 *       8 + tuners, to the last block-centered spot the player's box fits ({@code SimAbilities.dashTarget}'s level
 *       walk, without its settle-on-blocked-vertical refinements).</li>
 *   <li><b>Superboom</b>: a START_DESTROY_BLOCK (left click) or a use on a block with {@code SUPERBOOM_TNT} /
 *       {@code INFINITE_SUPERBOOM_TNT}: the cracked stone bricks hit and every cracked stone brick connected to it
 *       within two blocks are destroyed; vanilla's own break / TNT placement is canceled.</li>
 * </ul>
 * The Dungeon Breaker (an item with id {@code DUNGEONBREAKER}) breaks any block that is NOT vanilla-instant for the held
 * item on its first START_DESTROY_BLOCK, as Hypixel does (2026-10-27, 1027-blink-breaker-*). Scenarios 48-52 still use snow
 * broken in one packet by a diamond shovel with Efficiency V under Haste V, which vanilla (and GrimAC) count as instant.
 */
public final class HxAbilities {

    private static volatile boolean enabled;
    private static boolean registered;

    private static int etherwarps;
    private static int etherwarpMisses;
    private static int transmissions;
    private static int superbooms;
    private static int boomDrops;
    /** Sarcophagus 2026-11-26: a Superboom within this many ticks of the last one that went off is dropped; 0 = off. */
    private static int boomGap;
    /** Hypixel's answer to a Superboom it takes: an explosion in the middle of the block in front of the face it hit. */
    private static boolean boomSound;
    /** This many of the next booms it takes explode and blow nothing. */
    private static int boomDuds;
    private static long lastBoomTick = Long.MIN_VALUE / 2;
    /** Hypixel's kill: heard in its tick, while the body stands this many ticks more; 0 = both at once. */
    private static int bodyTicks;
    /** Mobs a Wither Impact has killed whose body still stands, with the game tick each goes. */
    private static final java.util.Map<net.minecraft.world.entity.LivingEntity, Long> BODIES = new java.util.HashMap<>();
    private static int boomBlocks;
    private static int dungeonBreaks;
    private static Vec3 lastLanding;
    /**
     * Hypixel's sneak lag (acwaits3-1122): a sneak counts for an etherwarp only once a whole server tick has seen it, so a
     * sneak that arrives in the same tick as the use makes that use an Instant Transmission. Off unless a case asks.
     */
    private static volatile boolean sneakLag;
    private static final Set<java.util.UUID> SNEAK_HEARD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static int sneakLagMisses;
    /**
     * Hypixel's pose lag (zpew-ideas-1122): a use in the same server tick as the sneak press is armed (an etherwarp) but
     * cast from the STANDING eye, 1.62, because the pose crouches only on the player's next tick. The next N etherwarps
     * are cast so; a case sets it.
     */
    private static volatile int standingEyeWarps;
    /** Fresh-pose mode (standeye-1123): any etherwarp whose sneak reached the server in the same server tick is cast standing. */
    private static volatile boolean standingFresh;
    private static final Set<java.util.UUID> CROUCHED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Server ticks in a row that ended with him sneaking; the pose crouches once it reaches {@link #freshTicks} + 1. */
    private static final java.util.Map<java.util.UUID, Integer> SNEAK_STREAK = new java.util.concurrent.ConcurrentHashMap<>();
    /** Server ticks after the sneak's own that still cast standing: 1 = Hypixel's pose lag; 2 = a server that stalled and
     *  took the sneak and the next tick's packets together (autopilot-warp-offaim-1125, his 15:31:09 / 15:32:40 log). */
    private static volatile int freshTicks = 1;
    private static int standingEyeCast;
    /**
     * Hypixel's block clicks (zpew-chest-click-1222): a right click on a block that takes it (a chest, a hopper, a lever, a
     * button) goes to the block, sneaking or not, and the use the client sends behind it fires no ability. His logs, main
     * and alpha: no warp from 13 of 13 sneaking Aspect of the Void clicks on them. Off unless a case asks.
     */
    private static volatile boolean blockClicks;
    /** Game time of each player's last right click on such a block: the next use within a tick is its second half. */
    private static final java.util.Map<java.util.UUID, Long> CLICK_TAKEN = new java.util.concurrent.ConcurrentHashMap<>();
    private static int clicksTaken;
    private static int usesTaken;
    /**
     * Hypixel fires a right click's ability from its BLOCK half (icefill-warpguard-look-1222): a sneaking etherwarp click on
     * a block that leaves it to the item warps at once, along the look the server heard last, and the use sent behind it
     * does nothing. His logs, isolated warps whose two looks met different blocks: 41 of 45 clicked on a block landed along
     * the heard look, 1118 of 1214 clicked in the air along the use's own. Off unless a case asks.
     */
    private static volatile boolean blockCasts;
    /** Game time of each player's last warp from a block half: the next use within a tick is its second half. */
    private static final java.util.Map<java.util.UUID, Long> BLOCK_CAST = new java.util.concurrent.ConcurrentHashMap<>();
    private static int warpsFromBlock;

    /**
     * Hypixel's NPC rule (weirdos-npcaim-1224): a warp is ignored while the look the server last heard in a movement packet
     * points at an NPC (a stand named CLICK) within 4.5 blocks, whatever look the use carries. His recorder logs, 11-29 to
     * 12-24: 0 of 28 such warps landed, 128 of 144 with the heard look elsewhere. Off unless a case asks.
     */
    private static volatile boolean npcLook;
    private static int npcDropped;
    private static float heardYaw;
    private static float heardPitch;

    /**
     * The answers a case asks for ({@link #setAnswers}), all off by default. {@code REFUSE}: these etherwarps, counted from the
     * call, make no teleport and are acked like any use. {@code loseUses}: the next uses the server never hears (no warp, no
     * ack). {@code ackLeadMs}: the ack goes out this long BEFORE its teleport, an order Hypixel never sends; -1 off, 0 right
     * before it. The call's {@code blockHalf} is {@link #blockCasts}: the answers go out as teleport, resent blocks, ack.
     */
    private static final Set<Integer> REFUSE = new HashSet<>();
    private static int warpUses;
    private static int warpsRefused;
    private static int loseUses;
    private static int usesLost;
    private static int ackLeadMs = -1;

    private static final double ETHERWARP_RANGE = 57.0;
    private static final double ETHERWARP_LANDING_OFFSET = 0.05;
    private static final double TRANSMISSION_BASE = 8.0;
    private static final int MAX_TUNERS = 4;

    private HxAbilities() {
    }

    static boolean enabled() {
        return enabled;
    }

    static void setEnabled(boolean on) {
        enabled = on;
        if (!on) {
            blockClicks = false; // a case's teardown ends the emulation: the next case starts without the block clicks
            CLICK_TAKEN.clear();
            npcLook = false;
            blockCasts = false;
            BLOCK_CAST.clear();
            setAnswers("", 0, false, -1); // the casts from the block half end with them
        }
        System.out.println("[testkit] hypixel ability emulation " + (on ? "ON" : "off"));
    }

    static void register() {
        if (registered) {
            return;
        }
        registered = true;
        HxLaunchItems.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            BODIES.entrySet().removeIf(b -> {
                ServerLevel level = (ServerLevel) b.getKey().level();
                boolean goes = level.getGameTime() >= b.getValue();
                if (goes) {
                    b.getKey().kill(level);
                }
                return goes;
            });
            SNEAK_HEARD.clear();
            // The pose crouches on the second server tick that sees the sneak, so a use one tick after it still casts standing.
            CROUCHED.clear();
            if (standingFresh) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.isShiftKeyDown()) {
                        if (SNEAK_STREAK.merge(p.getUUID(), 1, Integer::sum) > freshTicks) {
                            CROUCHED.add(p.getUUID());
                        }
                    } else {
                        SNEAK_STREAK.remove(p.getUUID());
                    }
                }
            } else {
                SNEAK_STREAK.clear();
            }
            if (sneakLag) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.isShiftKeyDown()) {
                        SNEAK_HEARD.add(p.getUUID());
                    }
                }
            }
        });
        UseItemCallback.EVENT.register((player, level, hand) -> player instanceof ServerPlayer sp && enabled
                ? onUse(sp, hand) : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !enabled) {
                return InteractionResult.PASS;
            }
            String id = skyblockId(sp.getItemInHand(hand));
            if (isBoom(id)) {
                superboom(sp, hit.getBlockPos().immutable(), hit.getDirection());
                return InteractionResult.SUCCESS;
            }
            // The main hand only: a 1.8 server never hears the off hand's click a modern client sends after the use.
            if (blockClicks && hand == net.minecraft.world.InteractionHand.MAIN_HAND
                    && takesClick(level.getBlockState(hit.getBlockPos()).getBlock())) {
                CLICK_TAKEN.put(sp.getUUID(), level.getGameTime());
                clicksTaken++;
            } else if (blockCasts && hand == net.minecraft.world.InteractionHand.MAIN_HAND && sp.isShiftKeyDown()
                    && etherwarpRange(sp.getItemInHand(hand)) > 0) {
                BLOCK_CAST.put(sp.getUUID(), level.getGameTime());
                warpsFromBlock++;
                etherwarp(sp, etherwarpRange(sp.getItemInHand(hand)));
            }
            return InteractionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (!(player instanceof ServerPlayer sp) || !enabled) {
                return InteractionResult.PASS;
            }
            if (isBoom(skyblockId(sp.getItemInHand(hand)))) {
                superboom(sp, pos.immutable(), direction);
                return InteractionResult.SUCCESS;
            }
            if ("DUNGEONBREAKER".equals(skyblockId(sp.getItemInHand(hand)))) {
                // Hypixel's Dungeon Breaker: one left click breaks the block on the server, however long vanilla would take
                // with the held item - so GrimAC, which predicts air only for a vanilla-instant break, waits for the
                // server's block update (and the ping after it). Vanilla-instant blocks (the snow of scenarios 48-52) are
                // left to vanilla, as before.
                BlockState st = level.getBlockState(pos);
                if (!st.isAir() && st.getDestroySpeed(level, pos) >= 0f && !st.is(Blocks.OBSIDIAN)
                        && st.getDestroyProgress(sp, level, pos) < 1.0f) {
                    level.destroyBlock(pos.immutable(), false, sp, 512);
                    dungeonBreaks++;
                    return InteractionResult.SUCCESS;
                }
            }
            return InteractionResult.PASS;
        });
    }

    static JsonObject stats() {
        JsonObject o = new JsonObject();
        o.addProperty("etherwarps", etherwarps);
        o.addProperty("etherwarpMisses", etherwarpMisses);
        o.addProperty("warpEchoes", warpEchoes);
        o.addProperty("transmissions", transmissions);
        o.addProperty("sneakLagMisses", sneakLagMisses);
        o.addProperty("standingEyeCast", standingEyeCast);
        o.addProperty("clicksTaken", clicksTaken);
        o.addProperty("usesTaken", usesTaken);
        o.addProperty("npcDropped", npcDropped);
        o.addProperty("warpsFromBlock", warpsFromBlock);
        o.addProperty("warpsRefused", warpsRefused);
        o.addProperty("usesLost", usesLost);
        o.addProperty("superbooms", superbooms);
        o.addProperty("boomDrops", boomDrops);
        o.addProperty("boomBlocks", boomBlocks);
        o.addProperty("dungeonBreaks", dungeonBreaks);
        o.addProperty("witherImpacts", witherImpacts);
        o.addProperty("witherHits", witherHits);
        HxLaunchItems.stats(o);
        if (lastLanding != null) {
            JsonArray l = new JsonArray();
            l.add(lastLanding.x);
            l.add(lastLanding.y);
            l.add(lastLanding.z);
            o.add("lastLanding", l);
        }
        return o;
    }

    static void resetStats() {
        etherwarps = 0;
        etherwarpMisses = 0;
        transmissions = 0;
        sneakLagMisses = 0;
        standingEyeCast = 0;
        standingEyeWarps = 0;
        manaRefuse = 0;
        warpEcho = false;
        warpEchoes = 0;
        clicksTaken = 0;
        usesTaken = 0;
        npcDropped = 0;
        warpsFromBlock = 0;
        superbooms = 0;
        boomDrops = 0;
        lastBoomTick = Long.MIN_VALUE / 2;
        boomBlocks = 0;
        dungeonBreaks = 0;
        witherImpacts = 0;
        witherHits = 0;
        lastLanding = null;
        HxLaunchItems.reset();
    }

    static void setSneakLag(boolean on) {
        sneakLag = on;
        SNEAK_HEARD.clear();
        System.out.println("[testkit] hypixel sneak lag " + (on ? "ON" : "off"));
    }

    /** True while {@code dungeon.blockClicks} answers the clicks on chests and levers itself. */
    public static boolean blockClicks() {
        return blockClicks;
    }

    static void setNpcLook(boolean on) {
        npcLook = on;
        System.out.println("[testkit] hypixel NPC look rule " + (on ? "ON" : "off"));
    }

    /** From the use packet's handler, before the player is turned to the use's own look. */
    public static void heardLook(float yaw, float pitch) {
        heardYaw = yaw;
        heardPitch = pitch;
    }

    private static boolean onNpc(ServerPlayer sp) {
        Vec3 eye = new Vec3(sp.getX(), sp.getY() + (sp.isShiftKeyDown() ? 1.27 : 1.62), sp.getZ());
        Vec3 dir = look(heardYaw, heardPitch);
        for (var npc : sp.level().getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                sp.getBoundingBox().inflate(4.5),
                e -> e.getCustomName() != null && "CLICK".equals(e.getCustomName().getString()))) {
            if (Math.hypot(npc.getX() - eye.x, npc.getZ() - eye.z) > 4.5) {
                continue;
            }
            for (double t = 0; t <= 5.0; t += 0.05) {
                Vec3 at = eye.add(dir.scale(t));
                double y = Math.max(npc.getY(), Math.min(npc.getY() + 2.0, at.y));
                if (at.distanceTo(new Vec3(npc.getX(), y, npc.getZ())) <= 0.6) {
                    return true;
                }
            }
        }
        return false;
    }

    static void setBlockClicks(boolean on) {
        blockClicks = on;
        CLICK_TAKEN.clear();
        System.out.println("[testkit] hypixel block clicks " + (on ? "ON" : "off"));
    }

    static void setBlockCasts(boolean on) {
        blockCasts = on;
        BLOCK_CAST.clear();
        System.out.println("[testkit] hypixel casts from the block half " + (on ? "ON" : "off"));
    }

    /** {@code refuse}: 1-based numbers of the etherwarps from now on that get no teleport, comma-separated. */
    static void setAnswers(String refuse, int lose, boolean fromBlockHalf, int leadMs) {
        REFUSE.clear();
        for (String n : refuse.split(",")) {
            if (!n.isBlank()) {
                REFUSE.add(Integer.parseInt(n.trim()));
            }
        }
        warpUses = 0;
        loseUses = lose;
        ackLeadMs = leadMs;
        CLICK_TAKEN.clear();
        setBlockCasts(fromBlockHalf);
    }

    /** From {@code handleUseItem}'s head, server thread: true drops this use before the server hears it. */
    public static boolean losesUse() {
        if (!enabled || loseUses <= 0) {
            return false;
        }
        loseUses--;
        usesLost++;
        return true;
    }

    /** A click {@code TestKitServer} answers itself (a crouched chest or lever) never reaches the callback here: it says so. */
    public static void noteClick(ServerPlayer sp, net.minecraft.world.level.block.Block b) {
        if (enabled && blockClicks && takesClick(b)) {
            CLICK_TAKEN.put(sp.getUUID(), sp.level().getGameTime());
            clicksTaken++;
        }
    }

    private static boolean takesClick(net.minecraft.world.level.block.Block b) {
        return b instanceof net.minecraft.world.level.block.ChestBlock || b instanceof net.minecraft.world.level.block.HopperBlock
                || b instanceof net.minecraft.world.level.block.LeverBlock || b instanceof net.minecraft.world.level.block.ButtonBlock;
    }

    static void setStandingEyeWarps(int n) {
        standingEyeWarps = Math.max(0, n);
    }

    static void setStandingFresh(boolean on, int ticks) {
        standingFresh = on;
        freshTicks = Math.max(1, ticks);
        CROUCHED.clear();
        SNEAK_STREAK.clear();
    }

    static String idOf(ItemStack stack) {
        return skyblockId(stack);
    }

    private static String skyblockId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.copyTag().getStringOr("id", null);
    }

    private static boolean isBoom(String id) {
        return "SUPERBOOM_TNT".equals(id) || "INFINITE_SUPERBOOM_TNT".equals(id);
    }

    private static InteractionResult onUse(ServerPlayer sp, InteractionHand hand) {
        ItemStack held = sp.getItemInHand(hand);
        String id = skyblockId(held);
        if (HxLaunchItems.use(sp, id)) {
            return InteractionResult.SUCCESS;
        }
        if ("HYPERION".equals(id)) {
            witherImpact(sp);
            return InteractionResult.SUCCESS;
        }
        boolean aspect = "ASPECT_OF_THE_VOID".equals(id) || "ASPECT_OF_THE_END".equals(id);
        boolean conduit = "ETHERWARP_CONDUIT".equals(id);
        if (!aspect && !conduit) {
            return InteractionResult.PASS;
        }
        Long taken = blockClicks ? CLICK_TAKEN.remove(sp.getUUID()) : null;
        if (taken != null && sp.level().getGameTime() - taken <= 1) {
            usesTaken++;
            return InteractionResult.PASS; // the second half of a click the block took: no ability
        }
        if (npcLook && onNpc(sp)) {
            npcDropped++;
            System.out.println("[testkit] use ignored - the heard look is on an NPC: yaw " + heardYaw + " pitch " + heardPitch);
            return InteractionResult.PASS;
        }
        Long cast = blockCasts ? BLOCK_CAST.remove(sp.getUUID()) : null;
        if (cast != null && sp.level().getGameTime() - cast <= 1) {
            return InteractionResult.PASS; // the second half of a click that already warped from its block half
        }
        // Only the use packet: a use-on-block with these items does nothing (shovel on stone), and a vanilla client
        // follows an unconsumed use-on-block with a use, so one click is one ability.
        CompoundTag tag = held.get(DataComponents.CUSTOM_DATA).copyTag();
        int tuners = Math.min(MAX_TUNERS, Math.max(0, tag.getIntOr("tuned_transmission", 0)));
        double etherRange = etherwarpRange(held);
        boolean sneaking = sp.isShiftKeyDown();
        if (sneakLag && sneaking && !SNEAK_HEARD.contains(sp.getUUID())) {
            sneaking = false;
            sneakLagMisses++;
        }
        if (sneaking && etherRange > 0) {
            etherwarp(sp, etherRange);
        } else if (aspect) {
            transmission(sp, TRANSMISSION_BASE + tuners);
        }
        return InteractionResult.SUCCESS;
    }

    /** How far a sneaking right click with {@code held} etherwarps; 0 for an item that does not. */
    private static double etherwarpRange(ItemStack held) {
        String id = skyblockId(held);
        boolean conduit = "ETHERWARP_CONDUIT".equals(id);
        if (!conduit && !"ASPECT_OF_THE_VOID".equals(id) && !"ASPECT_OF_THE_END".equals(id)) {
            return 0;
        }
        CompoundTag tag = held.get(DataComponents.CUSTOM_DATA).copyTag();
        return conduit || tag.getIntOr("ethermerge", 0) == 1
                ? ETHERWARP_RANGE + Math.min(MAX_TUNERS, Math.max(0, tag.getIntOr("tuned_transmission", 0))) : 0;
    }

    /** {@code TeleportUtils.getLook}: the direction a yaw/pitch points. */
    private static Vec3 look(float yaw, float pitch) {
        double f2 = -Math.cos(-pitch * 0.017453292f);
        return new Vec3(Math.sin(-yaw * 0.017453292f - 3.1415927f) * f2, Math.sin(-pitch * 0.017453292f),
                Math.cos(-yaw * 0.017453292f - 3.1415927f) * f2);
    }

    private static boolean passable(Level level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static void etherwarp(ServerPlayer sp, double range) {
        ServerLevel level = (ServerLevel) sp.level();
        if (manaRefuse > 0 && --manaRefuse == 0) {
            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                    net.minecraft.network.chat.Component.literal("NOT ENOUGH MANA"), true));
            return;
        }
        if (REFUSE.contains(++warpUses)) {
            warpsRefused++;
            return;
        }
        if (warpPush > 0 && --warpPush == 0) {
            Vec3 to = warpPushTo != null ? warpPushTo : new Vec3(sp.getX() + 1.0, sp.getY(), sp.getZ());
            System.out.println("[testkit] etherwarp answered by a one-block push to " + to);
            teleport(sp, to.x, to.y, to.z);
            return;
        }
        // The rotation the use packet carried: handleUseItem snaps the server player to it before useItem runs.
        Vec3 dir = look(sp.getYRot(), sp.getXRot());
        double x0 = sp.getX();
        double y0 = sp.getY() + 1.27;
        if (standingEyeWarps > 0) {
            standingEyeWarps--;
            standingEyeCast++;
            y0 = sp.getY() + 1.62;
        } else if (standingFresh && !CROUCHED.contains(sp.getUUID())) {
            standingEyeCast++;
            y0 = sp.getY() + 1.62;
        }
        double z0 = sp.getZ();
        double x1 = x0 + dir.x * range;
        double y1 = y0 + dir.y * range;
        double z1 = z0 + dir.z * range;
        BlockPos hit = traverse(level, x0, y0, z0, x1, y1, z1);
        if (hit == null) {
            etherwarpMisses++;
            System.out.println("[testkit] etherwarp: no valid block along the look (yaw " + sp.getYRot() + " pitch "
                    + sp.getXRot() + ")");
            return;
        }
        var shape = level.getBlockState(hit).getCollisionShape(level, hit);
        double top = shape.isEmpty() ? 1.0 : shape.max(Direction.Axis.Y);
        double standY = hit.getY() + Math.max(1.0, Math.ceil(top));
        teleport(sp, hit.getX() + 0.5, standY + ETHERWARP_LANDING_OFFSET, hit.getZ() + 0.5);
        etherwarps++;
        if (warpEcho) {
            warpEchoes++;
            teleport(sp, hit.getX() + 0.5, standY + ETHERWARP_LANDING_OFFSET, hit.getZ() + 0.5);
        }
    }

    /** {@code TeleportUtils.traverseVoxels(level, ..., etherwarp=true)}: the first solid block with feet and head room. */
    private static BlockPos traverse(Level level, double x0, double y0, double z0, double x1, double y1, double z1) {
        double x = Math.floor(x0);
        double y = Math.floor(y0);
        double z = Math.floor(z0);
        double endX = Math.floor(x1);
        double endY = Math.floor(y1);
        double endZ = Math.floor(z1);
        double dirX = x1 - x0;
        double dirY = y1 - y0;
        double dirZ = z1 - z0;
        int stepX = (int) Math.signum(dirX);
        int stepY = (int) Math.signum(dirY);
        int stepZ = (int) Math.signum(dirZ);
        double invDirX = dirX != 0.0 ? 1.0 / dirX : Double.MAX_VALUE;
        double invDirY = dirY != 0.0 ? 1.0 / dirY : Double.MAX_VALUE;
        double invDirZ = dirZ != 0.0 ? 1.0 / dirZ : Double.MAX_VALUE;
        double tDeltaX = Math.abs(invDirX * stepX);
        double tDeltaY = Math.abs(invDirY * stepY);
        double tDeltaZ = Math.abs(invDirZ * stepZ);
        double tMaxX = Math.abs((x + Math.max(stepX, 0) - x0) * invDirX);
        double tMaxY = Math.abs((y + Math.max(stepY, 0) - y0) * invDirY);
        double tMaxZ = Math.abs((z + Math.max(stepZ, 0) - z0) * invDirZ);
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        for (int iter = 0; iter < 1000; iter++) {
            mut.set(x, y, z);
            if (!passable(level, mut)) {
                BlockPos hitPos = mut.immutable();
                var shape = level.getBlockState(hitPos).getCollisionShape(level, hitPos);
                double top = shape.isEmpty() ? 1.0 : shape.max(Direction.Axis.Y);
                int feetY = hitPos.getY() + (int) Math.max(1.0, Math.ceil(top));
                if (!passable(level, new BlockPos(hitPos.getX(), feetY, hitPos.getZ()))
                        || !passable(level, new BlockPos(hitPos.getX(), feetY + 1, hitPos.getZ()))) {
                    return null;
                }
                return hitPos;
            }
            if (x == endX && y == endY && z == endZ) {
                return null;
            }
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                tMaxX += tDeltaX;
                x += stepX;
            } else if (tMaxY <= tMaxZ) {
                tMaxY += tDeltaY;
                y += stepY;
            } else {
                tMaxZ += tDeltaZ;
                z += stepZ;
            }
        }
        return null;
    }

    /**
     * The plain teleport as measured on Hypixel (960 of 968 recorded landings): whole blocks along the look from the eye. At
     * each one the feet go in the block under it when that is free and seen from the eye, else in the block itself with head
     * room over it; the first block that is taken or out of sight ends it. Carpets and ladders do not count.
     */
    private static void transmission(ServerPlayer sp, double range) {
        Level level = sp.level();
        Vec3 dir = look(sp.getYRot(), sp.getXRot());
        Vec3 eye = sp.position().add(0, sp.isShiftKeyDown() ? 1.27 : 1.62, 0);
        BlockPos best = null;
        for (int n = 1; n <= range; n++) {
            BlockPos at = BlockPos.containing(eye.add(dir.scale(n)));
            if (!open(sp, eye, at)) {
                break;
            }
            if (open(sp, eye, at.below())) {
                best = at.below();
            } else if (!solid(level, at.above())) {
                best = at;
            }
        }
        if (best == null || best.getX() == sp.getBlockX() && best.getZ() == sp.getBlockZ()
                && best.getY() >= sp.getBlockY() && best.getY() <= Math.floor(eye.y)) {
            return;
        }
        teleport(sp, best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        transmissions++;
    }

    private static boolean solid(Level level, BlockPos pos) {
        var b = level.getBlockState(pos).getBlock();
        if (b instanceof net.minecraft.world.level.block.BaseTorchBlock) {
            return true;
        }
        return !(b instanceof net.minecraft.world.level.block.CarpetBlock
                || b instanceof net.minecraft.world.level.block.LadderBlock) && !passable(level, pos);
    }

    /** {@code at} is free and its center is in sight of {@code eye}. */
    private static boolean open(ServerPlayer sp, Vec3 eye, BlockPos at) {
        if (solid(sp.level(), at)) {
            return false;
        }
        Vec3 to = Vec3.atCenterOf(at);
        Vec3 step = to.subtract(eye).scale(1.0 / 128);
        for (int i = 1; i < 128; i++) {
            BlockPos in = BlockPos.containing(eye.add(step.scale(i)));
            var shape = sp.level().getBlockState(in).getCollisionShape(sp.level(), in);
            if (!shape.isEmpty() && solid(sp.level(), in) && shape.clip(eye, to, in) != null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Wither Impact (hypixelskyblock.minecraft.wiki: "Teleports 10 blocks ahead of you dealing 10,000 Damage damage to
     * nearby enemies within a 6 block radius"): the Instant Transmission walk 10 blocks along the use's look, then a
     * 6-block blast at where he stands (his center to each mob's box) - the mod's sim model, SimAbilities.witherImpact.
     * Straight down it goes nowhere and still blasts. Added 2026-10-06 for Auto Clear (62-argrim-autoclear). Says
     * Hypixel's hit line since castleave-1223: without it Auto Clear trusts no cast, so it neither waits for the answer to
     * one nor leaves a mob to one.
     */
    private static void witherImpact(ServerPlayer sp) {
        witherDash(sp, 10.0);
        ServerLevel level = (ServerLevel) sp.level();
        Vec3 centre = sp.position().add(0, sp.getBbHeight() / 2.0, 0);
        double r = 6.0;
        int hit = 0;
        for (var target : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                AABB.ofSize(centre, r * 2, r * 2, r * 2), e -> e.isAlive() && e != sp
                        && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand))) {
            if (target.getBoundingBox().distanceToSqr(centre) > r * r) {
                continue;
            }
            if (bodyTicks == 0) {
                target.hurtServer(level, level.damageSources().playerAttack(sp), 10_000f);
            } else if (BODIES.putIfAbsent(target, level.getGameTime() + bodyTicks) == null) {
                level.playSound(null, target.getX(), target.getY(), target.getZ(), net.minecraft.sounds.SoundEvents.ZOMBIE_DEATH,
                        net.minecraft.sounds.SoundSource.HOSTILE, 1f, 1f);
            }
            hit++;
        }
        witherImpacts++;
        witherHits += hit;
        if (hit > 0) {   // Hypixel's line; the use's own answer goes out behind it, at the end of the server tick
            sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(String.format(java.util.Locale.US,
                    "Your Implosion hit %d %s for %,.1f damage.", hit, hit == 1 ? "enemy" : "enemies", hit * 10_000.0)));
        }
    }

    /**
     * The Wither Impact dash with the one refinement of {@code SimAbilities.dashTarget} that matters for a look a little
     * below level (measured on Hypixel: 35 degrees down moved him 1.6 blocks at the SAME height): once the look drives
     * him into the floor he settles at his own height and carries on along the look, as far as the eye's own look
     * reaches.
     */
    private static void witherDash(ServerPlayer sp, double range) {
        Level level = sp.level();
        Vec3 dir = look(sp.getYRot(), sp.getXRot());
        Vec3 from = sp.position();
        AABB box = sp.getBoundingBox();
        Vec3 eye = sp.getEyePosition();
        var eyeHit = level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(dir.scale(range)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, sp));
        double settledLimit = eyeHit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? eyeHit.getLocation().distanceTo(eye) : range;
        Vec3 best = null;
        Double lockedY = null;
        for (double d = 0.25; d <= range + 1.0e-6; d += 0.25) {
            if (lockedY != null && d > settledLimit + 1.0e-6) {
                break;
            }
            Vec3 full = from.add(dir.scale(d));
            Vec3 candidate = new Vec3(Math.floor(full.x) + 0.5, lockedY == null ? Math.floor(full.y) : lockedY,
                    Math.floor(full.z) + 0.5);
            if (candidate.equals(best)) {
                continue;
            }
            if (level.noCollision(sp, box.move(candidate.subtract(from)))) {
                best = candidate;
                continue;
            }
            if (lockedY == null) {
                Vec3 level0 = new Vec3(candidate.x, Math.floor(from.y), candidate.z);
                if (level.noCollision(sp, box.move(level0.subtract(from)))) {
                    lockedY = level0.y;
                    best = level0;
                    continue;
                }
            }
            break;
        }
        if (best != null && best.distanceToSqr(from) > 0.01) {
            teleport(sp, best.x, best.y, best.z);
            transmissions++;
        }
    }

    private static int witherImpacts;
    private static int witherHits;

    static void setBodyTicks(int ticks) {
        bodyTicks = ticks;
    }

    static void setBoomGap(int ticks, boolean sound, int duds) {
        boomGap = ticks;
        boomSound = sound;
        boomDuds = duds;
    }

    /** twoautos-1202: the etherwarp this many uses on is answered by a one-block push along +x, not by its landing; 0 = off. */
    private static int warpPush;

    /** rcrypt-1203: where the push puts him instead (null = one block along +x). */
    private static Vec3 warpPushTo;

    /** warp-corrections-1224: the nth etherwarp from now is refused for mana (no teleport, the action bar says so); 0 = off. */
    private static int manaRefuse;

    /** samespot-1225: every etherwarp landing is followed at once by a second position packet to the same spot. */
    private static boolean warpEcho;
    private static int warpEchoes;

    static void setWarpEcho(boolean on) {
        warpEcho = on;
    }

    static void setManaRefuse(int nth) {
        manaRefuse = nth;
    }

    static void setWarpPush(int nth, Vec3 to) {
        warpPush = nth;
        warpPushTo = to;
    }

    private static void superboom(ServerPlayer sp, BlockPos target, Direction face) {
        ServerLevel level = (ServerLevel) sp.level();
        if (boomGap > 0) {
            long now = level.getGameTime();
            if (now - lastBoomTick < boomGap) {
                boomDrops++;
                return;
            }
            lastBoomTick = now;
        }
        if (boomSound) {
            Vec3 at = Vec3.atCenterOf(target.relative(face));
            level.playSound(null, at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),
                    net.minecraft.sounds.SoundSource.BLOCKS, 1f, 0.9f);
        }
        if (boomDuds > 0) {
            boomDuds--;
            return;
        }
        if (level.getBlockState(target).is(Blocks.SMOOTH_STONE_SLAB)) {
            // A crypt lid (the mod's sim and CryptScanner: a run of smooth stone slabs) - King Midas' altar is one, 35
            // slabs (2026-10-20, 62-argrim-1020-midas). The whole horizontal run goes, as the sim's Superboom takes it.
            Set<BlockPos> seenSlabs = new HashSet<>();
            ArrayDeque<BlockPos> run = new ArrayDeque<>();
            run.add(target);
            seenSlabs.add(target);
            int slabs = 0;
            while (!run.isEmpty() && slabs < 64) {
                BlockPos p = run.poll();
                level.destroyBlock(p, false, sp, 512);
                slabs++;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = p.relative(d);
                    if (seenSlabs.add(n) && level.getBlockState(n).is(Blocks.SMOOTH_STONE_SLAB)) {
                        run.add(n);
                    }
                }
            }
            superbooms++;
            boomBlocks += slabs;
            System.out.println("[testkit] superboom at " + target.toShortString() + ": a slab lid of " + slabs
                    + " block(s) blown");
            return;
        }
        if (!level.getBlockState(target).is(Blocks.CRACKED_STONE_BRICKS)) {
            System.out.println("[testkit] superboom at " + target.toShortString() + ": not cracked stone bricks ("
                    + level.getBlockState(target) + ") - nothing to blow up");
            return;
        }
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(target);
        seen.add(target);
        int broken = 0;
        while (!queue.isEmpty() && broken < 64) {
            BlockPos p = queue.poll();
            level.destroyBlock(p, false, sp, 512);
            broken++;
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (!seen.contains(n) && n.distManhattan(target) <= 3) {
                    seen.add(n);
                    BlockState s = level.getBlockState(n);
                    if (s.is(Blocks.CRACKED_STONE_BRICKS)) {
                        queue.add(n);
                    }
                }
            }
        }
        superbooms++;
        boomBlocks += broken;
    }

    /** {@code SimAbilities.teleport}: a real server teleport, rotation relative and zero. */
    private static void teleport(ServerPlayer sp, double x, double y, double z) {
        if (ackLeadMs >= 0) {
            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket(
                    ((dev.testkit.server.mixin.AccessorServerGamePacketListener) sp.connection).testkit$ackUpTo()));
            sp.connection.resumeFlushing();
            java.util.concurrent.locks.LockSupport.parkNanos(ackLeadMs * 1_000_000L);
        }
        sp.teleportTo((ServerLevel) sp.level(), x, y, z, Set.of(Relative.Y_ROT, Relative.X_ROT), 0f, 0f, false);
        lastLanding = new Vec3(x, y, z);
    }
}
