package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 1213-secrettypes-{trigger,left}: Secret Triggerbot and Left Click Opens Secrets act only on the secret types switched
 * on. Each type (chest, lever in rooms, Wither Essence, Redstone Key) is tried OFF first (no use goes out) and then ON
 * (exactly one). Levers are split into rooms and boss: boss-only is ignored on a room lever, and a P3 lever in the boss
 * is left alone with Levers In Boss off and used with it on. Cheat build only.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SecretTypes1213Tests implements FabricClientGameTest {

    private static final String TRIGGER = "secrettrigger.SecretTriggerbotConfig";
    private static final String LEFT = "leftclicksecrets.LeftClickSecretsConfig";
    private static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    private static final String ESSENCE_ID = "[I;-520885975,-2036449846,-1794878266,1726902051]";
    private static final String KEY_ID = "[I;-19311600,-1415497249,-1684726449,907982446]";
    /** F7's section 1 P3 lever (LeverAuraFeature's list): inside the boss area. */
    private static final BlockPos BOSS_LEVER = new BlockPos(106, 124, 113);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        int bx = -7100;
        for (String clicker : new String[]{"trigger", "left"}) {
            for (boolean boss : new boolean[]{false, true}) {
                try {
                    run(ctx, clicker, boss, bx);
                } catch (AssertionError e) {
                    first = first == null ? e : first;
                }
                bx -= 100;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void run(ClientGameTestContext ctx, String clicker, boolean boss, int roomX) {
        String name = "1213-secrettypes-" + clicker + (boss ? "-boss" : "-rooms");
        if (Scenario.skip(name)) {
            return;
        }
        boolean trigger = clicker.equals("trigger");
        String cfg = trigger ? TRIGGER : LEFT;
        int bx = boss ? BOSS_LEVER.getX() - 2 : roomX;
        int y = boss ? BOSS_LEVER.getY() - 1 : 151;
        int z = boss ? BOSS_LEVER.getZ() : -3900;
        BlockPos lever = new BlockPos(bx + 2, y + 1, z);
        BlockPos chest = new BlockPos(bx + 2, y, z - 2);
        BlockPos essence = new BlockPos(bx + 1, y, z + 1);
        BlockPos key = new BlockPos(bx + 1, y, z + 2);
        Scenario.labelServerAs(DUNGEON_LABEL);
        Scenario.run(ctx, name, (server, scenario) -> {
            TestMap map = TestMap.on(server)
                    .platform(bx, y - 1, z, 8)
                    .catchFloor(boss ? 100 : 120)
                    .survival()
                    .clearInventory()
                    .skyblockSidebar("F7")
                    .command("fill " + (bx + 3) + " " + y + " " + (z - 3) + " " + (bx + 3) + " " + (y + 3) + " " + (z + 3)
                            + " minecraft:stone")
                    .command("setblock " + lever.getX() + " " + lever.getY() + " " + lever.getZ()
                            + " minecraft:lever[face=wall,facing=west]");
            if (boss) {
                map.command("kill @e[type=minecraft:armor_stand]")
                        .command("summon minecraft:armor_stand " + (lever.getX() + 0.5) + " " + (lever.getY() + 1) + " "
                                + (lever.getZ() + 0.5) + " {CustomName:\"Not Activated\",NoGravity:1b,Marker:1b,Invisible:1b}");
            } else {
                map.command("setblock " + at(chest) + " minecraft:chest[facing=west]")
                        .command("setblock " + at(essence) + " minecraft:player_head{profile:{id:" + ESSENCE_ID + "}}")
                        .command("setblock " + at(key) + " minecraft:player_head{profile:{id:" + KEY_ID + "}}");
            }
            map.spawn(bx - 0.5, z + 0.5, -90f).build();
        }, (server, scenario) -> {
            scenario.assertDetectorWorks();
            ctx.waitTicks(20);
            try {
                ctx.runOnClient(mc -> {
                    Mod.set("cheatutils.CheatUtilsConfig", "setSecretAuraEnabled", false);
                    Mod.set(TRIGGER, "setEnabled", false);
                    Mod.set(LEFT, "setEnabled", false);
                    for (String type : new String[]{"chests", "essence", "redstoneKey", "leversInRooms"}) {
                        type(cfg, type, false);
                    }
                    type(cfg, "leversInBoss", !boss);
                    if (trigger) {
                        Mod.set(TRIGGER, "setDelayMs", 0);
                        Mod.set(TRIGGER, "setSwapEnabled", false);
                    }
                    Mod.set(cfg, "setEnabled", true);
                });
                check(ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")),
                        "DungeonState does not read a dungeon - the feature's gate stays shut");
                check(ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("livemap.LiveMapFeature", "isInBoss")) == boss,
                        "the arena does not read as " + (boss ? "the boss" : "a room"));
                if (boss) {
                    step(ctx, scenario, trigger, lever, new Vec3(lever.getX() + 0.8, lever.getY() + 0.5, lever.getZ() + 0.5),
                            cfg, "leversInBoss", "boss lever");
                } else {
                    // Levers In Boss is on and Levers In Rooms off here: a boss-only lever choice leaves a room lever alone.
                    step(ctx, scenario, trigger, lever, new Vec3(lever.getX() + 0.8, y + 1.5, z + 0.5), cfg,
                            "leversInRooms", "room lever");
                    step(ctx, scenario, trigger, chest, new Vec3(chest.getX() + 0.5, y + 0.5, chest.getZ() + 0.5), cfg,
                            "chests", "chest");
                    step(ctx, scenario, trigger, essence, new Vec3(essence.getX() + 0.5, y + 0.25, essence.getZ() + 0.5),
                            cfg, "essence", "Wither Essence");
                    step(ctx, scenario, trigger, key, new Vec3(key.getX() + 0.5, y + 0.25, key.getZ() + 0.5), cfg,
                            "redstoneKey", "Redstone Key");
                }
                check(scenario.flags().isEmpty(), "GrimAC flagged: " + scenario.flags());
            } finally {
                PacketTrace.stop();
                ctx.runOnClient(mc -> {
                    Mod.set(cfg, "setEnabled", false);
                    for (String type : new String[]{"chests", "essence", "redstoneKey", "leversInRooms"}) {
                        type(cfg, type, true);
                    }
                    type(cfg, "leversInBoss", !trigger);
                });
            }
        });
    }

    /** Aims at the secret with its type off (nothing may go out), then switches the type on: exactly one use. */
    private static void step(ClientGameTestContext ctx, Scenario scenario, boolean trigger, BlockPos block, Vec3 target,
                             String cfg, String type, String what) {
        aim(ctx, block, target);
        int off = uses(ctx, trigger);
        ctx.runOnClient(mc -> type(cfg, type, true));
        int on = uses(ctx, trigger);
        scenario.log(what + ": " + off + " use_item_on with its switch off, " + on + " with it on");
        check(off == 0, what + " was clicked with its switch off");
        check(on == 1, what + " was clicked " + on + " times with its switch on, expected 1");
        ctx.runOnClient(mc -> {
            type(cfg, type, false);
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(10);
    }

    /** use_item_on sent over 20 ticks: by the Triggerbot on its own, or by one left click. */
    private static int uses(ClientGameTestContext ctx, boolean trigger) {
        PacketTrace.start();
        if (!trigger) {
            ctx.getInput().pressKey(o -> o.keyAttack);
        }
        ctx.waitTicks(20);
        PacketTrace.stop();
        int n = PacketTrace.sent("use_item_on");
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(5);
        return n;
    }

    /** A jar without the type switches (origin) has nothing to set: the case then fails on the click itself. */
    private static void type(String cfg, String field, boolean value) {
        Object config = Mod.cfg(cfg);
        try {
            Object types = config.getClass().getField("types").get(config);
            types.getClass().getField(field).setBoolean(types, value);
        } catch (NoSuchFieldException e) {
            // origin jar
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static String at(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    private static void aim(ClientGameTestContext ctx, BlockPos block, Vec3 target) {
        ctx.runOnClient(mc -> {
            Vec3 d = target.subtract(mc.player.getEyePosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
            mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()));
            mc.player.setXRot(pitch);
        });
        ctx.waitTicks(2);
        check(ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                && b.getBlockPos().equals(block)), "the crosshair is not on " + block + " - nothing would be tested");
    }
}
