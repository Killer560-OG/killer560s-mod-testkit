package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 62-full-block-ignore (fullblock-ignore-1130): Full Block's "Ignore Useless Blocks" and "Lights Device: Solve Levers
 * Only". Every step reads the real {@code getShape} of a placed block on the client, with the switch off (full box) and
 * on. Covered: a non-listed lever stays full; the personal list through the real {@code /fullblock ignore} command at the
 * crosshair, saved room-relative (still applies after a reload of the file, moves with the room's rotation, and
 * {@code unignore} gives the box back); a button is vanilla in a normal clear room and full in a puzzle room; in a boss
 * other than F7/M7 buttons are vanilla and levers stay full; F7 boss: a non-Simon-Says button is vanilla, Simon Says
 * follows its dynamic rule (start button, then each button of the shown sequence until it is clicked); Lights Device
 * solve levers full, its other lever vanilla, a lever elsewhere untouched. A step that cannot show the feature acted fails.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class FullBlockIgnore1130Tests implements FabricClientGameTest {

    private static final String SECRETS = "com.killer560.hub.secrets.SecretsConfig";
    private static final String IGN = "com.killer560.hub.secrets.FullBlockIgnore";
    private static final String DUNGEON_STATE = "com.killer560.hub.secrets.DungeonState";
    private static final String SS = "com.killer560.hub.simonsays.SimonSaysFeature";
    private static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    private static final int Y = 151;
    private static final int BX = -760;
    private static final int BZ = -760;
    private static final BlockPos L1 = new BlockPos(BX, Y, BZ);
    private static final BlockPos L2 = new BlockPos(BX + 2, Y, BZ);
    private static final BlockPos B1 = new BlockPos(BX, Y, BZ + 3);
    private static final BlockPos B2 = new BlockPos(BX + 2, Y, BZ + 3);
    /** The Simon Says device: start button and the sequence's buttons (lanterns one east of them). */
    private static final BlockPos SS_START = new BlockPos(110, 121, 91);
    private static final BlockPos[] SS_SEQ = {new BlockPos(110, 121, 93), new BlockPos(110, 122, 94), new BlockPos(110, 120, 95)};
    private static final BlockPos SS_WRONG = new BlockPos(110, 123, 92);
    private static final BlockPos LIGHT_SOLVE = new BlockPos(62, 136, 142);
    private static final BlockPos LIGHT_EXTRA = new BlockPos(58, 134, 142);
    private static final BlockPos LIGHT_OUTSIDE = new BlockPos(66, 134, 142);

    static boolean cheatJar() {
        try {
            return Class.forName("com.killer560.hub.BuildVariant").getField("CHEAT_FEATURES_ENABLED").getBoolean(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no BuildVariant in the mod under test", e);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String name = "62-full-block-ignore";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!cheatJar()) {
            Scenario.skipped(name, "cheat jar only (Full Block is cheat-only)");
            return;
        }
        Scenario.labelServerAs(DUNGEON_LABEL);
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(BX, Y - 1, BZ, 12)
                        .walls(4)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .skyblockSidebar("F7")
                        .command("forceload add 56 88 114 146")
                        .command("fill 55 118 88 64 140 146 minecraft:air")
                        .command("fill 109 119 90 109 124 96 minecraft:stone")
                        .command("fill 57 132 143 67 137 143 minecraft:stone")
                        .command("setblock " + L1.getX() + " " + Y + " " + L1.getZ() + " minecraft:lever[face=floor,facing=north]")
                        .command("setblock " + L2.getX() + " " + Y + " " + L2.getZ() + " minecraft:lever[face=floor,facing=north]")
                        .command("setblock " + B1.getX() + " " + Y + " " + B1.getZ() + " minecraft:stone_button[face=floor,facing=north]")
                        .command("setblock " + B2.getX() + " " + Y + " " + B2.getZ() + " minecraft:stone_button[face=floor,facing=north]")
                        .command("setblock " + (BX - 8) + " " + Y + " " + BZ + " minecraft:lever[face=floor,facing=north]")
                        .command("setblock " + BX + " " + Y + " " + (BZ - 8) + " minecraft:lever[face=floor,facing=north]")
                        .command(wall("minecraft:stone_button[face=wall,facing=east]", SS_START))
                        .command(wall("minecraft:stone_button[face=wall,facing=east]", SS_SEQ[0]))
                        .command(wall("minecraft:stone_button[face=wall,facing=east]", SS_SEQ[1]))
                        .command(wall("minecraft:stone_button[face=wall,facing=east]", SS_SEQ[2]))
                        .command(wall("minecraft:stone_button[face=wall,facing=east]", SS_WRONG))
                        .command(wall("minecraft:lever[face=wall,facing=north]", LIGHT_SOLVE))
                        .command(wall("minecraft:lever[face=wall,facing=north]", LIGHT_EXTRA))
                        .command(wall("minecraft:lever[face=wall,facing=north]", LIGHT_OUTSIDE))
                        .spawn(BX - 2.5, BZ + 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(40);
                    Object cfg = ctx.computeOnClient(mc -> ModUnderTest.config(SECRETS));
                    ctx.runOnClient(mc -> {
                        ModUnderTest.set(cfg, "setMasterEnabled", true);
                        ModUnderTest.set(cfg, "setLeversEnabled", true);
                        ModUnderTest.set(cfg, "setButtonsEnabled", true);
                        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.secrettrigger.SecretTriggerbotConfig"), "setEnabled", false);
                        Object full = ModUnderTest.enumValue(SECRETS + "$Shape", "FULL");
                        Class<?> shape = ((Enum<?>) full).getDeclaringClass();
                        ModUnderTest.call(cfg, "setButtonShape", new Class<?>[]{shape}, new Object[]{full});
                        ModUnderTest.call(cfg, "setLeverShape", new Class<?>[]{shape}, new Object[]{full});
                    });
                    try {
                        body(ctx, scenario, cfg);
                    } finally {
                        ctx.runOnClient(mc -> {
                            ModUnderTest.set(cfg, "setIgnoreUseless", false);
                            ModUnderTest.set(cfg, "setLightsSolveOnly", false);
                            ModUnderTest.set(cfg, "setMasterEnabled", false);
                            ModUnderTest.staticCall(IGN, "forceForTest", new Class<?>[]{String.class, String.class, int.class, int.class, int.class, boolean.class},
                                    new Object[]{null, null, 0, 0, 0, false});
                        });
                        bossPhase(ctx, false);
                    }
                });
    }

    /** The boss phase flag the Maxor line sets (the sim's own start needs a sim clear), through its private field. */
    private static void bossPhase(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Field f = Class.forName(DUNGEON_STATE).getDeclaredField("bossPhaseActive");
                f.setAccessible(true);
                f.setBoolean(null, on);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        refresh(ctx);
    }

    /** Spectator next to a far device so the client holds its chunks (the room-relative blocks are far from the platform). */
    private static void away(ClientGameTestContext ctx, Scenario sc, int x, int y, int z) {
        sc.server().command("gamemode spectator @p");
        sc.server().command("tp @p " + x + " " + y + " " + z);
        ctx.waitTicks(60);
    }

    private static String wall(String state, BlockPos p) {
        return "setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + state;
    }

    private void body(ClientGameTestContext ctx, Scenario sc, Object cfg) {
        // 1. switch off: everything has the full box (baseline, and proves the blocks are there).
        check(full(ctx, L1) && full(ctx, L2) && full(ctx, B1) && full(ctx, B2), "baseline: lever and button boxes are not full with the switch off");
        set(ctx, cfg, "setIgnoreUseless", true);
        frame(ctx, null, null, 0, false);
        ctx.waitTicks(2);
        // 2. no list, no room: a non-listed lever stays full, a button too (room unknown: no flicker).
        check(full(ctx, L1) && full(ctx, L2) && full(ctx, B1), "switch on, nothing listed, no room: a lever or button lost its box");

        // 3. buttons: normal clear room vanilla, puzzle room full; levers unaffected by both.
        frame(ctx, "Red Blue", "NORMAL", 0, false);
        check(!full(ctx, B1) && !full(ctx, B2), "a button in a normal clear room still has the full box");
        check(full(ctx, L1), "a lever in a normal clear room lost its box");
        frame(ctx, "Boulder", "PUZZLE", 0, false);
        check(full(ctx, B1) && full(ctx, L1), "in a puzzle room the button or lever lost its box");

        // 4. personal list: /fullblock ignore at the crosshair, room-relative.
        frame(ctx, "Red Blue", "NORMAL", BX - 4, BZ - 4, 0, false);
        ctx.runOnClient(mc -> mc.player.setXRot(20.5f));
        ctx.waitTicks(3);
        check(onBlock(ctx, L1), "the crosshair is not on the lever, the command would test nothing");
        command(ctx, "fullblock ignore");
        ctx.waitTicks(2);
        refresh(ctx);
        check(fixed(ctx).contains(L1.asLong()), "/fullblock ignore did not put the looked-at lever on the list: " + fixed(ctx));
        check(!full(ctx, L1), "the ignored lever kept its full box");
        check(full(ctx, L2), "a lever that is not on the list lost its box");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(IGN, "reloadLists"));
        refresh(ctx);
        check(fixed(ctx).contains(L1.asLong()) && !full(ctx, L1), "the saved list did not bring the lever back after a reload");
        // Room rebuilt in another rotation: the same room-relative entry lands somewhere else.
        frame(ctx, "Red Blue", "NORMAL", BX - 4, BZ - 4, 90, false);
        List<Long> rotated = fixed(ctx);
        check(rotated.size() == 1 && !rotated.contains(L1.asLong()), "after the room turned 90 degrees the entry still points at the old block: " + rotated);
        check(full(ctx, L1), "the old block kept its vanilla shape after the room turned");
        BlockPos p2 = BlockPos.of(rotated.get(0));
        ctx.waitTicks(2);
        check(!full(ctx, p2), "the lever at the turned room's block " + p2 + " has the full box");
        frame(ctx, "Red Blue", "NORMAL", BX - 4, BZ - 4, 0, false);
        check(!full(ctx, L1), "back at rotation 0 the entry did not come back");
        // unignore (switch off during the command so the lever is aimable).
        set(ctx, cfg, "setIgnoreUseless", false);
        ctx.waitTicks(3);
        check(onBlock(ctx, L1), "the crosshair left the lever");
        command(ctx, "fullblock unignore");
        ctx.waitTicks(2);
        set(ctx, cfg, "setIgnoreUseless", true);
        refresh(ctx);
        check(fixed(ctx).isEmpty() && full(ctx, L1), "/fullblock unignore did not give the lever its box back: " + fixed(ctx));

        // 5. boss of another floor: buttons vanilla, levers keep the box.
        frame(ctx, null, null, 0, true);
        check(!full(ctx, B1) && !full(ctx, B2), "a button in an F1-F6 boss has the full box");
        check(full(ctx, L1) && full(ctx, L2), "a lever in an F1-F6 boss lost its box");
        frame(ctx, null, null, 0, false);

        // 6. F7 boss: a non-Simon-Says button is vanilla, levers keep the box.
        bossPhase(ctx, true);
        refresh(ctx);
        check(!full(ctx, B1), "an F7 boss button that is not Simon Says has the full box");
        check(full(ctx, L1), "an F7 boss lever lost its box");
        away(ctx, sc, 112, 124, 93);
        // Simon Says dynamic rule, driven through the solver's own state in one client-thread step.
        ss(ctx, false, new int[0], 0, 0, "untracked: Simon Says buttons keep the box", List.of(SS_START, SS_SEQ[0], SS_WRONG), List.of());
        ss(ctx, true, new int[0], 0, 0, "start: only the start button", List.of(SS_START), List.of(SS_SEQ[0], SS_SEQ[1], SS_SEQ[2], SS_WRONG));
        ss(ctx, true, new int[]{0, 1, 2}, 0, 0, "sequence shown: its three buttons", List.of(SS_SEQ[0], SS_SEQ[1], SS_SEQ[2]), List.of(SS_START, SS_WRONG));
        ss(ctx, true, new int[]{0, 1, 2}, 1, 1, "button 1 clicked: 1 vanilla, 2 and 3 full", List.of(SS_SEQ[1], SS_SEQ[2]), List.of(SS_SEQ[0], SS_START, SS_WRONG));
        ss(ctx, true, new int[]{0, 1, 2}, 3, 3, "all clicked: nothing", List.of(), List.of(SS_SEQ[0], SS_SEQ[1], SS_SEQ[2], SS_START, SS_WRONG));
        bossPhase(ctx, false);

        // 7. Lights Device: Solve Levers Only (own switch, works with Ignore Useless off).
        away(ctx, sc, 62, 138, 138);
        set(ctx, cfg, "setIgnoreUseless", false);
        frame(ctx, null, null, 0, false);
        check(full(ctx, LIGHT_SOLVE) && full(ctx, LIGHT_EXTRA) && full(ctx, LIGHT_OUTSIDE), "baseline: a Lights Device lever has no full box with the switch off");
        set(ctx, cfg, "setLightsSolveOnly", true);
        check(full(ctx, LIGHT_SOLVE), "a solve lever lost its box");
        check(!full(ctx, LIGHT_EXTRA), "the device's non-solve lever kept the full box");
        check(full(ctx, LIGHT_OUTSIDE), "a lever outside the device was affected");
        sc.log("RESULT Full Block Ignore: all checks passed");
    }

    private void ss(ClientGameTestContext ctx, boolean tracked, int[] seq, int needed, int total, String what,
                    List<BlockPos> wantFull, List<BlockPos> wantVanilla) {
        List<BlockPos> all = new ArrayList<>(wantFull);
        all.addAll(wantVanilla);
        String bad = ctx.computeOnClient(mc -> {
            try {
                Class<?> c = Class.forName(SS);
                Field order = c.getDeclaredField("clickInOrder");
                Field need = c.getDeclaredField("clickNeeded");
                Field tot = c.getDeclaredField("totalClicksThisAttempt");
                Field act = c.getDeclaredField("wasActive");
                for (Field f : new Field[]{order, need, tot, act}) {
                    f.setAccessible(true);
                }
                @SuppressWarnings("unchecked")
                List<BlockPos> list = (List<BlockPos>) order.get(null);
                list.clear();
                for (int i : seq) {
                    list.add(SS_SEQ[i].east());
                }
                need.setInt(null, needed);
                tot.setInt(null, total);
                act.setBoolean(null, tracked);
                ModUnderTest.staticCall(IGN, "refreshNow");
                StringBuilder sb = new StringBuilder();
                for (BlockPos p : wantFull) {
                    if (!isFull(mc, p)) sb.append(" ").append(p.toShortString()).append(" should be full");
                }
                for (BlockPos p : wantVanilla) {
                    if (isFull(mc, p)) sb.append(" ").append(p.toShortString()).append(" should be vanilla");
                }
                list.clear();
                act.setBoolean(null, false);
                return sb.toString();
            } catch (ReflectiveOperationException e) {
                return "reflection: " + e;
            }
        });
        check(bad.isEmpty(), "Simon Says (" + what + "):" + bad);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) {
            throw new AssertionError(msg);
        }
    }

    private static void set(ClientGameTestContext ctx, Object cfg, String setter, boolean v) {
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, setter, v));
        refresh(ctx);
    }

    private static void refresh(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(IGN, "refreshNow"));
    }

    private static void frame(ClientGameTestContext ctx, String room, String type, int rot, boolean otherBoss) {
        frame(ctx, room, type, BX, BZ, rot, otherBoss);
    }

    private static void frame(ClientGameTestContext ctx, String room, String type, int cx, int cz, int rot, boolean otherBoss) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(IGN, "forceForTest",
                new Class<?>[]{String.class, String.class, int.class, int.class, int.class, boolean.class},
                new Object[]{room, type, cx, cz, rot, otherBoss}));
    }

    private static List<Long> fixed(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            List<Long> out = new ArrayList<>();
            for (long l : (long[]) ModUnderTest.staticCall(IGN, "fixedForTest")) {
                out.add(l);
            }
            return out;
        });
    }

    private static void command(ClientGameTestContext ctx, String cmd) {
        String err = ctx.computeOnClient(mc -> {
            try {
                @SuppressWarnings({"unchecked", "rawtypes"})
                com.mojang.brigadier.CommandDispatcher<Object> d = (com.mojang.brigadier.CommandDispatcher) Class
                        .forName("net.fabricmc.fabric.impl.command.client.ClientCommandInternals")
                        .getMethod("getActiveDispatcher").invoke(null);
                d.execute(cmd, mc.player.connection.getSuggestionsProvider());
                return "";
            } catch (Exception e) {
                return String.valueOf(e);
            }
        });
        check(err.isEmpty(), "/" + cmd + " was not run as a client command: " + err);
    }

    private static boolean onBlock(ClientGameTestContext ctx, BlockPos p) {
        return ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(p));
    }

    private static boolean full(ClientGameTestContext ctx, BlockPos p) {
        return ctx.computeOnClient(mc -> isFull(mc, p));
    }

    private static boolean isFull(Minecraft mc, BlockPos p) {
        var st = mc.level.getBlockState(p);
        if (st.isAir()) {
            throw new AssertionError("no block at " + p.toShortString());
        }
        AABB b = st.getShape(mc.level, p).bounds();
        return b.getXsize() > 0.99 && b.getYsize() > 0.99 && b.getZsize() > 0.99;
    }
}
