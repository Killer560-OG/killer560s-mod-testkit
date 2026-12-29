package dev.testkit.gametest.boss;

import com.google.gson.JsonNull;
import com.google.gson.JsonParser;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * grim-sametick-gaps-1222: Auto i4's Auto Mask (1222-same-i4mask-*), on the i4 device after Storm's death with a target lit, Auto
 * i4 shooting and a Spirit Mask on. The Spirit proc has it throw the rod for Phoenix, the Phoenix proc has it put the Bonzo Mask
 * on through /stats. His right click, left click, hotbar key, inventory click or a server teleport goes in the ticks of the rod
 * and of the command. "again": the second proc comes while the rod is still to be thrown, so its swap waits for the first.
 */
final class I4Mask1222Cases {

    private static final String CFG = GrimTickCases.I4_CFG;
    private static final String MASKS = "maskinvincibility.MaskInvincibilityConfig";
    private static final String SW = "maskinvincibility.MaskSwapper";
    private static final String SPIRIT_POP = "Second Wind Activated! Your Spirit Mask saved your life!";
    private static final String PHOENIX_POP = "Your Phoenix Pet saved you from certain death!";
    private static final int ROD = 5;

    private I4Mask1222Cases() {
    }

    static void register(Session s) {
        for (String how : List.of("use", "attack", "swap", "click", "tp", "again")) {
            s.test("1222-same-i4mask-" + how, c -> run(c, how));
        }
    }

    private static void run(Session c, String how) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: no Auto i4 and no Auto Mask");
            return;
        }
        SameTick.Act act = SameTickActs.WORLD.get(how);
        boolean slow = act == null || act == SameTick.Act.TP; // room for the teleports, or the second proc, before the cast
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", true)
                     .with(CFG, "AutoI4Weapon", Mod.enumValue(Mod.ROOT + CFG + "$Weapon", "TERMINATOR"))
                     .with(CFG, "AutoI4Predictions", false).with(CFG, "ShotAccuracyPercent", 100)
                     .with(CFG, "AutoI4Rotate", true).with(CFG, "AutoI4RotationTimeMs", 150)
                     .custom(() -> Mod.call(Mod.cfg(CFG), "setDelayRange", 143, 143), GrimTickCases.restoreCps(c))
                     .with(CFG, "AutoI4Enabled", false)
                     .with(MASKS, "PhoenixRoute", Mod.enumValue(MASKS + "$PhoenixRoute", "ROD"))
                     .with(MASKS, "RodReturnToPreviousSlot", true).with(MASKS, "SwapStepDelayTicks", slow ? 8 : 2)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            // A second bow in slot 1: his hotbar key leaves Auto i4 with one.
            c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"TERMINATOR\"}]");
            c.server().command("item replace entity @a hotbar." + ROD + " with fishing_rod");
            c.server().command("item replace entity @a armor.head with player_head[custom_data={id:\"SPIRIT_MASK\"}]");
            c.server().command("item replace entity @a container.10 with player_head[custom_data={id:\"BONZO_MASK\"}]");
            c.hx().call("dungeon.shortbow", "enabled", true, "cooldownTicks", 3);
            c.hx().call("menu.onCommand", "name", "stats", "menu", JsonParser.parseString(
                    "{\"title\":\"Your Equipment and Stats\",\"rows\":6,\"fill\":true,\"equipHelmet\":true,\"on\":{}}"));
            c.waitUntil("the Spirit Mask on, the rod and the Bonzo Mask in his inventory", mc -> !mc.player.getInventory().getItem(ROD)
                    .isEmpty() && !mc.player.getInventory().getItem(10).isEmpty() && helmet(mc).contains("SPIRIT_MASK"), 60);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                ((Set<?>) Mod.field(SW, "unavailable")).clear();
                Mod.setField(SW, "lastCommandMs", Long.MIN_VALUE / 4);
                Mod.setField(SW, "lastPhoenixRodThrowMs", 0L);
                Mod.setField(SW, "lastPhoenixConfirmedSummonMs", 0L);
                Mod.setField(SW, "phoenixSummoned", false);
                ((Map<?, ?>) Mod.field("i4sensors.I4AutoMask", "usedUntilMs")).clear();
                Mod.setField("i4sensors.I4SensorsFeature", "stormDeathAtMs", System.currentTimeMillis());
                return null;
            });
            c.ctx().waitTicks(10);
            long mark = c.hx().head();
            BlockPos lit = GrimTickCases.I4_TARGETS[0];
            c.server().command("setblock " + lit.getX() + " " + lit.getY() + " " + lit.getZ() + " emerald_block");
            c.onClient(mc -> {
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.waitUntil("Auto i4 to shoot", mc -> uses(c, mark, "bow") > 0, 100);
            if (act == null) {
                again(c);
            } else {
                boolean swap = act == SameTick.Act.SWAP;
                // His hotbar key off the rod and back onto it before the cast, as 1216-menu-automask-rod-same-swap has it.
                try (SameTickActs.Round r = SameTickActs.round(c, act, stage(swap ? "ROD_CAST" : "ROD_", slow), I4Mask1222Cases::rodCast,
                        swap ? ROD : 0, 1)) {
                    c.hx().chat(SPIRIT_POP);
                    r.until("the rod thrown for Phoenix", mc -> (Long) Mod.field(SW, "lastPhoenixRodThrowMs") > 0L && idle(), 300);
                    c.check(r.tick.featurePackets() == 1, "want one cast by the mod, got " + r.tick.featurePackets());
                    r.judgeWorld("rod for Phoenix, his " + how, false);
                }
                try (SameTickActs.Round r = SameTickActs.round(c, act, stage("SEND_STATS", slow),
                        p -> p instanceof ServerboundChatCommandPacket, swap ? ROD : 0, 1)) {
                    c.hx().chat(PHOENIX_POP);
                    r.until("the Bonzo Mask on", mc -> helmet(mc).contains("BONZO_MASK") && idle(), 300);
                    r.judgeMenu("/stats for the Bonzo Mask, his " + how);
                }
            }
            long after = c.hx().head();
            c.waitUntil("Auto i4 to shoot again after the swaps", mc -> uses(c, after, "bow") > 0, 100);
            c.note("server use_item: rod " + uses(c, mark, "fishing_rod") + ", bow " + uses(c, mark, "bow") + ", commands " + c.commands());
            c.check(uses(c, mark, "fishing_rod") > 0, "the server never saw the rod used");
            c.check(c.commands().equals(List.of("stats")), "want one /stats, got " + c.commands());
            c.check(c.events("menu.equip").size() == 1, "want one mask put on, got " + c.events("menu.equip"));
        } finally {
            c.onClient(mc -> {
                Mod.set(CFG, "setAutoI4Enabled", false);
                Mod.setField("i4sensors.I4SensorsFeature", "stormDeathAtMs", 0L);
                return null;
            });
            c.waitUntil("the mask swapper idle", mc -> idle(), 200);
            c.hx().call("menu.onCommand", "name", "stats", "menu", JsonNull.INSTANCE);
            GrimTickCases.i4Cleanup(c);
        }
    }

    /** The Phoenix proc while the first swap still has its rod to throw: one cast, then one /stats, never in one tick. */
    private static void again(Session c) {
        try (SameTickActs.Round r = SameTickActs.round(c, null, null, p -> rodCast(p) || p instanceof ServerboundChatCommandPacket, -1, -1)) {
            c.hx().chat(SPIRIT_POP);
            c.waitUntil("the rod swap running", mc -> !idle(), 60);
            c.hx().chat(PHOENIX_POP);
            c.ctx().waitTicks(3);
            c.check(c.onClient(mc -> (Long) Mod.field(SW, "lastPhoenixRodThrowMs") == 0L && Mod.field("i4sensors.I4AutoMask",
                    "pendingProc") != null), "premise: the second proc did not come before the first swap's cast");
            c.waitUntil("the rod thrown, then the Bonzo Mask on", mc -> helmet(mc).contains("BONZO_MASK") && idle(), 400);
            r.judgeSecond("rod, then /stats", 2);
        }
    }

    private static boolean rodCast(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket && Minecraft.getInstance().player.getInventory().getSelectedSlot() == ROD;
    }

    /** His action's ticks: the first two of each stage of the swap (ten with the slow step: a teleport every tick). */
    private static BooleanSupplier stage(String prefix, boolean slow) {
        return SameTickActs.firstTicks(() -> {
            String stage = String.valueOf(Mod.field(SW, "stage"));
            return stage.startsWith(prefix) ? stage : null;
        }, slow ? 10 : 2);
    }

    private static boolean idle() {
        return !(Boolean) Mod.staticCall(SW, "isBusy");
    }

    private static String helmet(Minecraft mc) {
        return String.valueOf(Mod.staticCall("cheatutils.CheatUtils", "skyblockId",
                mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)));
    }

    /** Uses of {@code item} the server got since {@code mark}. */
    private static long uses(Session c, long mark, String item) {
        return c.hx().events(mark, "use_item").stream().filter(e -> e.get("item").getAsString().endsWith(item)).count();
    }
}
