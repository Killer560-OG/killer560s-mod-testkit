package dev.testkit.server.hx.dungeon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.testkit.server.hx.HxBridge;
import dev.testkit.server.hx.HxModule;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * WP6's Hx module: the dungeon sim's server rules on a real floor - here, what Auto Routes needs on the GrimAC server.
 *
 * <p>Ops:
 * <ul>
 *   <li>{@code dungeon.status} - "stub" until {@code dungeon.abilities} turns the abilities on, then "abilities".</li>
 *   <li>{@code dungeon.paste} - one captured room (the mod's {@code RoomLibrary.Room}, sent by the client as palette +
 *       base64 big-endian shorts) at a dungeon grid cell, with the whole column cleared so the live map's real scan
 *       (core hash over y 140..12, the blue terracotta roof marker) sees exactly the capture.</li>
 *   <li>{@code dungeon.blocks} - set blocks ("x y z state" strings) with neighbor updates.</li>
 *   <li>{@code dungeon.abilities} - turn the Hypixel ability emulation ({@link HxAbilities}) on or off.</li>
 *   <li>{@code dungeon.shortbow} - Hypixel's shortbows ({@link HxShortbow}) on or off, with a {@code cooldownTicks};
 *       {@code dungeon.shortbowStats} - its shot and dropped counts.</li>
 *   <li>{@code dungeon.stats} / {@code dungeon.reset} - what the abilities did, so a scenario can prove a warp was
 *       the SERVER's.</li>
 * </ul>
 */
public final class HxDungeonModule implements HxModule {

    /** Grid origin of a Catacombs floor - the mod's {@code LiveMapFeature.START_X/START_Z}. */
    private static final int START = -185;
    private static final int HALF_ROOM = 16;
    private static final int TILE = 31;

    @Override
    public String name() {
        return "dungeon";
    }

    @Override
    public void register() {
        HxAbilities.register();
        HxGroundWatch.register();
        HxBridge.register("dungeon.status", (server, args) -> new JsonPrimitive(HxAbilities.enabled() ? "abilities" : "stub"));
        HxBridge.register("dungeon.abilities", (server, args) -> {
            HxAbilities.setEnabled(!args.has("enabled") || args.get("enabled").getAsBoolean());
            return new JsonPrimitive(HxAbilities.enabled());
        });
        HxShortbow.register();
        HxBridge.register("dungeon.shortbow", (server, args) -> HxShortbow.set(
                !args.has("enabled") || args.get("enabled").getAsBoolean(),
                args.has("cooldownTicks") ? args.get("cooldownTicks").getAsInt() : 5,
                args.has("extraArrows") ? args.get("extraArrows").getAsInt() : 0));
        HxBridge.register("dungeon.shortbowStats", (server, args) -> HxShortbow.stats());
        HxBridge.register("dungeon.stats", (server, args) -> HxAbilities.stats());
        HxBridge.register("dungeon.sneakLag", (server, args) -> {
            HxAbilities.setSneakLag(args != null && args.has("on") && args.get("on").getAsBoolean());
            return null;
        });
        HxBridge.register("dungeon.blockClicks", (server, args) -> {
            HxAbilities.setBlockClicks(args != null && args.has("on") && args.get("on").getAsBoolean());
            return null;
        });
        HxBridge.register("dungeon.npcLook", (server, args) -> {
            HxAbilities.setNpcLook(args != null && args.has("on") && args.get("on").getAsBoolean());
            return null;
        });
        HxBridge.register("dungeon.blockCasts", (server, args) -> {
            HxAbilities.setBlockCasts(args != null && args.has("on") && args.get("on").getAsBoolean());
            return null;
        });
        HxBridge.register("dungeon.answers", (server, args) -> {
            HxAbilities.setAnswers(args != null && args.has("refuse") ? args.get("refuse").getAsString() : "",
                    args != null && args.has("lose") ? args.get("lose").getAsInt() : 0,
                    args != null && args.has("blockHalf") && args.get("blockHalf").getAsBoolean(),
                    args != null && args.has("ackLeadMs") ? args.get("ackLeadMs").getAsInt() : -1);
            return null;
        });
        HxBridge.register("dungeon.standingEye", (server, args) -> {
            HxAbilities.setStandingEyeWarps(args != null && args.has("warps") ? args.get("warps").getAsInt() : 0);
            HxAbilities.setStandingFresh(args != null && args.has("fresh") && args.get("fresh").getAsBoolean(),
                    args != null && args.has("ticks") ? args.get("ticks").getAsInt() : 1);
            return null;
        });
        HxBridge.register("dungeon.warpPush", (server, args) -> {
            HxAbilities.setWarpPush(args != null && args.has("nth") ? args.get("nth").getAsInt() : 0,
                    args != null && args.has("x") ? new net.minecraft.world.phys.Vec3(args.get("x").getAsDouble(),
                            args.get("y").getAsDouble(), args.get("z").getAsDouble()) : null);
            return null;
        });
        HxBridge.register("dungeon.warpShift", (server, args) -> {
            HxAbilities.setWarpShift(args != null && args.has("nth") ? args.get("nth").getAsInt() : 0,
                    args != null && args.has("x") ? args.get("x").getAsInt() : 0, args != null && args.has("z") ? args.get("z").getAsInt() : 0);
            return null;
        });
        HxBridge.register("dungeon.breakRefuse", (server, args) -> {
            HxAbilities.setBreakRefuse(args != null && args.has("x") ? new net.minecraft.core.BlockPos(args.get("x").getAsInt(),
                    args.get("y").getAsInt(), args.get("z").getAsInt()) : null, args != null && args.has("times") ? args.get("times").getAsInt() : 0);
            return null;
        });
        HxBridge.register("dungeon.warpEcho", (server, args) -> {
            HxAbilities.setWarpEcho(args != null && args.has("on") && args.get("on").getAsBoolean());
            return null;
        });
        HxBridge.register("dungeon.manaRefuse", (server, args) -> {
            HxAbilities.setManaRefuse(args != null && args.has("nth") ? args.get("nth").getAsInt() : 0);
            return null;
        });
        HxBridge.register("dungeon.boomGap", (server, args) -> {
            HxAbilities.setBoomGap(args != null && args.has("ticks") ? args.get("ticks").getAsInt() : 0,
                    args != null && args.has("sound") && args.get("sound").getAsBoolean(),
                    args != null && args.has("duds") ? args.get("duds").getAsInt() : 0);
            return null;
        });
        HxBridge.register("dungeon.bodyTicks", (server, args) -> {
            HxAbilities.setBodyTicks(args.get("ticks").getAsInt());
            return null;
        });
        // {on}: Hypixel main's rule for several uses in one client tick (HxOneLook). Answers the uses dropped so far; no args only reads.
        HxBridge.register("dungeon.oneLook", (server, args) -> new JsonPrimitive(args != null && args.has("on")
                ? HxOneLook.set(args.get("on").getAsBoolean()) : HxOneLook.dropped()));
        // {on}: GrimAC flags as always but lets every packet through and sets nobody back (MixinGrimPass).
        HxBridge.register("dungeon.grimPass", (server, args) -> new JsonPrimitive(HxOneLook.grimPass = args.get("on").getAsBoolean()));
        HxBridge.register("dungeon.reset", (server, args) -> {
            HxAbilities.resetStats();
            return null;
        });
        HxBridge.register("dungeon.paste", HxDungeonModule::paste);
        HxBridge.register("dungeon.blocks", HxDungeonModule::blocks);
        HxBridge.register("dungeon.tp", HxDungeonModule::tp);
        // Server-set flight (mayfly + flying together), so a harness arrival can hover at rest until the client and the
        // anticheat both hold the floor (flake-ss-grimsim-1121); off puts survival's no-flight back.
        HxBridge.register("dungeon.fly", (server, args) -> {
            net.minecraft.server.level.ServerPlayer sp = dev.testkit.server.hx.HxPrimitives.player(server, args);
            boolean on = args.get("on").getAsBoolean();
            sp.getAbilities().mayfly = on;
            sp.getAbilities().flying = on;
            sp.onUpdateAbilities();
            return new JsonPrimitive(on);
        });
        HxBridge.register("dungeon.starred", HxDungeonModule::starred);
        HxBridge.register("dungeon.alive", HxDungeonModule::alive);
        HxBridge.register("dungeon.move", HxDungeonModule::move);
        HxFelKey.register();   // simmobs2-1101: sleeping Fels and Wither Keys for the Auto Clear GrimAC cases
    }

    /**
     * A Catacombs starred mob as Hypixel shows it: a zombie (no AI, persistent) and, built right after it so its entity
     * id is the zombie's plus one, an invisible marker armor stand over it named " (star) Zombie 20(heart)" - what Mob
     * ESP (and so Auto Clear) resolves. Args x, y, z (the zombie's feet), optional name (the stand's tag, e.g. an
     * unstarred "[Lv89] Crypt Undead 45k❤" crypt mob). Returns the two UUIDs and entity ids.
     */
    private static JsonElement starred(MinecraftServer server, JsonObject a) {
        ServerLevel level = server.overworld();
        double x = a.get("x").getAsDouble();
        double y = a.get("y").getAsDouble();
        double z = a.get("z").getAsDouble();
        var zombieType = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.parse("minecraft:zombie"));
        var standType = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.parse("minecraft:armor_stand"));
        var mob = (net.minecraft.world.entity.Mob) zombieType.create(level,
                net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        var stand = (net.minecraft.world.entity.decoration.ArmorStand) standType.create(level,
                net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        mob.setNoAi(true);
        mob.setPersistenceRequired();
        mob.setPos(x, y, z);
        stand.snapTo(x, y + mob.getBbHeight() + 0.1, z, 0f, 0f);
        stand.setInvisible(true);
        stand.setNoGravity(true);
        dev.testkit.server.compat.McServer.setInvulnerable(stand, true);
        byte flags = stand.getEntityData().get(net.minecraft.world.entity.decoration.ArmorStand.DATA_CLIENT_FLAGS);
        stand.getEntityData().set(net.minecraft.world.entity.decoration.ArmorStand.DATA_CLIENT_FLAGS,
                (byte) (flags | net.minecraft.world.entity.decoration.ArmorStand.CLIENT_FLAG_MARKER));
        stand.setCustomName(net.minecraft.network.chat.Component.literal(a.has("name") ? a.get("name").getAsString()
                : " ✯ Zombie 20❤"));
        stand.setCustomNameVisible(true);
        level.addFreshEntity(mob);
        level.addFreshEntity(stand);
        JsonObject out = new JsonObject();
        out.addProperty("mob", mob.getUUID().toString());
        out.addProperty("stand", stand.getUUID().toString());
        out.addProperty("mobId", mob.getId());
        out.addProperty("standId", stand.getId());
        return out;
    }

    /** Moves a {@link #starred} mob (arg {@code id}) and its star stand (arg {@code stand}) to x, y, z: a walking mob for
     *  131e / 62-argrim-1020-acbat (2026-10-20). False when the mob is gone. */
    private static JsonElement move(MinecraftServer server, JsonObject a) {
        ServerLevel level = server.overworld();
        var mob = level.getEntity(java.util.UUID.fromString(a.get("id").getAsString()));
        if (mob == null || !mob.isAlive()) {
            return new com.google.gson.JsonPrimitive(false);
        }
        double x = a.get("x").getAsDouble();
        double y = a.get("y").getAsDouble();
        double z = a.get("z").getAsDouble();
        mob.setPos(x, y, z);
        if (a.has("stand")) {
            var s = level.getEntity(java.util.UUID.fromString(a.get("stand").getAsString()));
            if (s != null) {
                s.setPos(x, y + mob.getBbHeight() + 0.1, z);
            }
        }
        return new com.google.gson.JsonPrimitive(true);
    }

    /** "alive", "dead" or "missing" for arg {@code id}; a mob no longer alive loses its star stand (arg {@code stand}). */
    private static JsonElement alive(MinecraftServer server, JsonObject a) {
        ServerLevel level = server.overworld();
        var e = level.getEntity(java.util.UUID.fromString(a.get("id").getAsString()));
        String state = e == null ? "missing" : e.isAlive() ? "alive" : "dead";
        if (!"alive".equals(state) && a.has("stand")) {
            var s = level.getEntity(java.util.UUID.fromString(a.get("stand").getAsString()));
            if (s != null) {
                s.discard();
            }
        }
        return new JsonPrimitive(state);
    }

    /** A server teleport to x, y, z with an absolute yaw/pitch - what {@code /tp} does, but answered synchronously.
     *  Optional {@code relRot: true} sends the look RELATIVE (yaw/pitch are then the change, usually 0/0): what Hypixel
     *  sends for a teleport within about 1 s of the one before (leaprot-1104). */
    private static JsonElement tp(MinecraftServer server, JsonObject a) {
        net.minecraft.server.level.ServerPlayer sp = dev.testkit.server.hx.HxPrimitives.player(server, a);
        boolean rel = a.has("relRot") && a.get("relRot").getAsBoolean();
        sp.teleportTo(server.overworld(), a.get("x").getAsDouble(), a.get("y").getAsDouble(), a.get("z").getAsDouble(),
                rel ? java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT, net.minecraft.world.entity.Relative.X_ROT)
                        : java.util.Set.<net.minecraft.world.entity.Relative>of(), a.get("yaw").getAsFloat(),
                a.get("pitch").getAsFloat(), false);
        return null;
    }

    /**
     * Pastes a captured room at grid cell (cellX, cellZ) exactly as the sim's {@code RoomPlacer.paste} lays it out
     * (origin = cell center - TILE/2 - margin, no rotation, no altitude shift: relative y IS world y on Hypixel), and
     * writes AIR everywhere in the footprint from {@code clearMinY} to {@code clearMaxY} the capture does not cover,
     * so the dedicated server's own terrain cannot leak into the core hash.
     */
    private static JsonElement paste(MinecraftServer server, JsonObject a) {
        ServerLevel level = server.overworld();
        int sizeX = a.get("sizeX").getAsInt();
        int sizeZ = a.get("sizeZ").getAsInt();
        int minY = a.get("minY").getAsInt();
        int maxY = a.get("maxY").getAsInt();
        int margin = a.get("margin").getAsInt();
        int cellX = a.get("cellX").getAsInt();
        int cellZ = a.get("cellZ").getAsInt();
        int clearMinY = a.has("clearMinY") ? a.get("clearMinY").getAsInt() : 0;
        int clearMaxY = a.has("clearMaxY") ? a.get("clearMaxY").getAsInt() : 160;
        JsonArray paletteJson = a.getAsJsonArray("palette");
        BlockState[] palette = new BlockState[paletteJson.size()];
        int unresolved = 0;
        for (int i = 0; i < palette.length; i++) {
            palette[i] = resolve(paletteJson.get(i).getAsString());
            if (palette[i] == null) {
                unresolved++;
            }
        }
        byte[] raw = java.util.Base64.getDecoder().decode(a.get("blocks").getAsString());
        int layers = maxY - minY + 1;
        if (raw.length != 2L * sizeX * sizeZ * layers) {
            throw new IllegalArgumentException("blocks is " + raw.length + " bytes, expected "
                    + (2L * sizeX * sizeZ * layers));
        }
        int originX = START + cellX * HALF_ROOM * 2;
        int originZ = START + cellZ * HALF_ROOM * 2;
        int x0 = originX - TILE / 2 - margin;
        int z0 = originZ - TILE / 2 - margin;
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int placed = 0;
        int lo = Math.min(clearMinY, minY);
        int hi = Math.max(clearMaxY, maxY);
        for (int y = lo; y <= hi; y++) {
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    BlockState state = air;
                    if (y >= minY && y <= maxY) {
                        int i = ((y - minY) * sizeX * sizeZ + z * sizeX + x) * 2;
                        short idx = (short) (((raw[i] & 0xff) << 8) | (raw[i + 1] & 0xff));
                        if (idx >= 0 && idx < palette.length && palette[idx] != null) {
                            state = palette[idx];
                        }
                    }
                    level.setBlock(pos.set(x0 + x, y, z0 + z), state, flags);
                    if (!state.isAir()) {
                        placed++;
                    }
                }
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty("placed", placed);
        out.addProperty("unresolved", unresolved);
        out.addProperty("x0", x0);
        out.addProperty("z0", z0);
        out.addProperty("centreX", originX);
        out.addProperty("centreZ", originZ);
        System.out.println("[testkit] dungeon.paste: " + placed + " block(s) at cell " + cellX + "," + cellZ
                + " (x " + x0 + ".." + (x0 + sizeX - 1) + ", z " + z0 + ".." + (z0 + sizeZ - 1) + ", y " + lo + ".." + hi
                + "), " + unresolved + " unresolved palette entr(ies)");
        return out;
    }

    /** {@code blocks}: ["x y z state", ...], each set with a full update (neighbors, clients). */
    private static JsonElement blocks(MinecraftServer server, JsonObject a) {
        ServerLevel level = server.overworld();
        int n = 0;
        for (JsonElement e : a.getAsJsonArray("blocks")) {
            String[] parts = e.getAsString().trim().split("\\s+", 4);
            BlockState state = resolve(parts[3]);
            if (state == null) {
                throw new IllegalArgumentException("no such block state: " + parts[3]);
            }
            level.setBlockAndUpdate(new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2])), state);
            n++;
        }
        return new JsonPrimitive(n);
    }

    /** The full state string ({@code minecraft:lever[face=floor,...]}) or a bare id - RoomPlacer.resolve's parse. */
    static BlockState resolve(String entry) {
        try {
            return net.minecraft.commands.arguments.blocks.BlockStateParser
                    .parseForBlock(BuiltInRegistries.BLOCK, entry, false)
                    .blockState();
        } catch (Exception e) {
            return null;
        }
    }
}
