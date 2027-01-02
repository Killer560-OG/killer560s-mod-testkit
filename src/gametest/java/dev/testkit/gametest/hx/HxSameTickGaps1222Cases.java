package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * grim-sametick-gaps-1222: his right click, left click, hotbar key, inventory click or a server teleport in the server tick of two
 * puzzle autos' clicks, each run by its own click step on the open stone floor of {@link HxStray1125Cases#area}.
 * <ul>
 *   <li>1222-same-weirdos-*: Auto Three Weirdos talks to three stands behind him, one after the other, the body turned to each.</li>
 *   <li>1222-same-boulder-*: Auto Boulder turns to a button and presses it, three times.</li>
 * </ul>
 * "second": the click step asked twice in every tick.
 */
final class HxSameTickGaps1222Cases {

    private static final String WEIRDOS = "autopuzzles.AutoWeirdos";
    private static final String BOULDER = "autopuzzles.AutoBoulder";
    private static final BlockPos BUTTON = new BlockPos(-466, 152, -418);

    /** Runs at every client tick's start, behind the mod's own features. */
    private static volatile Consumer<Minecraft> driver;
    private static boolean hooked;

    private interface Body {
        void run(Session c, String how) throws Exception;
    }

    private HxSameTickGaps1222Cases() {
    }

    static void register(Session s) {
        for (String how : List.of("use", "attack", "swap", "click", "tp", "second")) {
            s.test("1222-same-weirdos-" + how, c -> onFloor(c, how, HxSameTickGaps1222Cases::weirdos));
            s.test("1222-same-boulder-" + how, c -> onFloor(c, how, HxSameTickGaps1222Cases::boulder));
        }
    }

    private static void onFloor(Session c, String how, Body body) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                Consumer<Minecraft> d = driver;
                if (d != null && mc.player != null) {
                    d.accept(mc);
                }
            });
        }
        double[] home = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        String mode = c.onClient(mc -> mc.gameMode.getPlayerMode().name().toLowerCase(Locale.ROOT));
        try {
            HxStray1125Cases.area(c);
            c.server().command("gamemode survival @p"); // GrimAC skips some checks in creative, and his inventory is another menu
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f -90 0", HxStray1125Cases.XA, HxStray1125Cases.Y,
                    HxStray1125Cases.ZA));
            c.waitUntil("standing on the floor with two sticks", mc -> !mc.gameMode.getPlayerMode().isCreative() && mc.player.onGround()
                    && Math.abs(mc.player.getX() - HxStray1125Cases.XA) < 0.1 && Math.abs(mc.player.getZ() - HxStray1125Cases.ZA) < 0.1
                    && mc.player.getInventory().getItem(4).is(Items.STICK) && mc.player.getInventory().getItem(5).is(Items.STICK), 200);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            c.ctx().waitTicks(10);
            body.run(c, how);
        } finally {
            driver = null;
            c.hx().removeStands();
            c.server().command("gamemode " + mode + " @p");
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f", home[0], home[1], home[2]));
            HxStray1125Cases.cleanup(c);
        }
    }

    private static void weirdos(Session c, String how) throws Exception {
        for (double z : new double[]{-1.2, 0, 1.2}) {
            c.hx().stand(HxStray1125Cases.XA - 1.8, HxStray1125Cases.Y, HxStray1125Cases.ZA + z, "CLICK", "marker", false, "invisible", false);
        }
        c.waitUntil("the three stands", mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                mc.player.getBoundingBox().inflate(4)).size() == 3, 100);
        Set<?> talked = c.onClient(mc -> (Set<?>) Mod.field(WEIRDOS, "talked"));
        long mark = c.hx().head();
        SameTick.Act act = SameTickActs.WORLD.get(how);
        Object turn = c.onClient(mc -> Mod.field("autopuzzles.AutoPuzzleUtil", "TURN"));
        BooleanSupplier when = act == SameTick.Act.TP ? SameTickActs.every(3) : SameTickActs.firstTicks(
                () -> (Boolean) Mod.call(turn, "isTurned") ? "turned" : null, act == SameTick.Act.USE_CLICK ? 2 : act == SameTick.Act.ATTACK ? 1 : 3);
        try (SameTickActs.Round r = SameTickActs.round(c, act, when, p -> p instanceof ServerboundInteractPacket, 4, 5)) {
            c.ctx().runOnClient(mc -> talked.clear());
            driver = mc -> {
                for (int i = 0; i < (act == null ? 2 : 1) && talked.size() < 3; i++) {
                    Mod.staticCall(WEIRDOS, "talk", mc, mc.player);
                }
            };
            r.until("all three talked to", mc -> talked.size() >= 3, 200);
            c.ctx().waitTicks(2);
            driver = null;
            if (act == null) {
                r.judgeSecond("Auto Three Weirdos asked twice a tick", 3);
            } else {
                r.judgeWorld("Auto Three Weirdos, his " + how, true);
            }
        }
        c.ctx().waitTicks(5);
        int served = c.hx().events(mark, "use_entity").size();
        c.check(served >= 3, "the server got " + served + " of three talks");
    }

    private static void boulder(Session c, String how) throws Exception {
        c.server().command("setblock -466 152 -417 minecraft:stone");
        c.server().command("setblock -466 152 -418 minecraft:stone_button[face=wall,facing=north]");
        c.waitUntil("the button", mc -> mc.level.getBlockState(BUTTON).getBlock() instanceof net.minecraft.world.level.block.ButtonBlock, 100);
        long mark = c.hx().head();
        SameTick.Act act = SameTickActs.WORLD.get(how);
        BooleanSupplier when = act == SameTick.Act.TP ? SameTickActs.every(3) : SameTickActs.firstTicks(() -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.hitResult instanceof BlockHitResult hit && BUTTON.equals(hit.getBlockPos()) ? "aimed" : null;
        }, act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK ? 2 : 3);
        int[] clicks = {0};
        try (SameTickActs.Round r = SameTickActs.round(c, act, when, p -> p instanceof ServerboundUseItemOnPacket, 4, 5)) {
            float[] sent = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            driver = mc -> {
                // No room here: Auto Boulder's own tick has just written these for a puzzle it is not in.
                Mod.setField(BOULDER, "realCamera", true);
                Mod.setField(BOULDER, "sentYaw", sent[0]);
                Mod.setField(BOULDER, "sentPitch", sent[1]);
                for (int i = 0; i < (act == null ? 2 : 1) && clicks[0] < 3; i++) {
                    if ((Boolean) Mod.staticCall(BOULDER, "approachAndClick", mc, mc.player, BUTTON, "testkit button")) {
                        clicks[0]++;
                    }
                }
                sent[0] = mc.player.getYRot();
                sent[1] = mc.player.getXRot();
            };
            r.until("three presses", mc -> clicks[0] >= 3, 300);
            c.ctx().waitTicks(2);
            driver = null;
            if (act == null) {
                r.judgeSecond("Auto Boulder asked twice a tick", 3);
            } else {
                r.judgeWorld("Auto Boulder, his " + how, true);
            }
        } finally {
            driver = null;
            c.ctx().runOnClient(mc -> Mod.setField(BOULDER, "realCamera", false));
        }
        c.ctx().waitTicks(5);
        int served = c.hx().events(mark, "use_block").size();
        // A press that crosses the server's teleport is ignored by vanilla; Auto Boulder presses again when the box stays put.
        int ignored = c.hx().events(mark, "use_block_ignored").size();
        c.note("presses the server used " + served + ", ignored for its own teleport " + ignored);
        c.check(served + ignored >= 3 && (ignored == 0 || act == SameTick.Act.TP),
                "the server got " + served + " of three presses, " + ignored + " ignored for its own teleport");
    }
}
