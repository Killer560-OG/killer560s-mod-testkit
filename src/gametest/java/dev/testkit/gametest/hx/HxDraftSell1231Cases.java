package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.item.Items;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Auto Restart Failed Puzzles with a full inventory (mod quiz-sackfull-1231, cheat jar only): Hypixel refuses the sack's
 * Architect's First Draft ("You have no space in your inventory!"). The room scanner is stood in for so the dispatcher
 * reads "Quiz"; the draft arrives only when /gfs is sent with a slot free, as on Hypixel.
 * <ul>
 *   <li>1231-hx-draftsell-full: Sell When Nearly Full on, no slot free, three stacks of the list. Auto Get's /gfs has just
 *       been refused. One /trades, the three sold, then /gfs again, the draft used and the restart done.</li>
 *   <li>1231-hx-draftsell-nothing: nothing of the list on him, or the switch off: one "your inventory is full" line within a
 *       second, no /trades, no /gfs.</li>
 *   <li>1231-hx-draftsell-same-use / -tp: the first case with his right click or a teleport accept beside the sale's
 *       command, clicks and close. GrimAC silent.</li>
 * </ul>
 */
final class HxDraftSell1231Cases {

    private static final String RESTART = "autopuzzles.PuzzleRestart";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String MODEL = "dungeon.DungeonModel";
    private static final String DRAFT = "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]";
    private static final String GFS = "gfs architect_first_draft 1";

    private HxDraftSell1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-draftsell-full", c -> full(c, null));
        s.test("1231-hx-draftsell-nothing", HxDraftSell1231Cases::nothing);
        s.test("1231-hx-draftsell-same-use", c -> full(c, SameTick.Act.USE_CLICK));
        s.test("1231-hx-draftsell-same-tp", c -> full(c, SameTick.Act.TP));
    }

    /** The scanner answers "Quiz" for his room; returns the one it replaced. */
    private static Object standIn() {
        Object real = Mod.field(MODEL, "rooms");
        Object entry = Mod.staticCall("roomdatabase.RoomDatabase", "lookupByName", "Quiz");
        if (entry == null) {
            throw new AssertionError("no Quiz room in the room database");
        }
        Class<?> type = Mod.cls("dungeon.DungeonModel$Rooms");
        Mod.setField(MODEL, "rooms", Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, args) -> {
            if (m.getName().equals("currentRoomEntry")) {
                return entry;
            }
            try {
                m.setAccessible(true);
                return m.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }));
        return real;
    }

    private static int gfs(Session c) {
        return commandsStarting(c, GFS).size();
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundContainerClickPacket || p instanceof ServerboundContainerClosePacket
                || p instanceof ServerboundChatCommandPacket;
    }

    private static int emptySlot(Minecraft mc) {
        for (int i = 0; i < 36; i++) {
            if (i != 8 && mc.player.getInventory().getItem(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private static void stage(Session c, boolean sell, int listed) {
        HxSellFull1223Cases.stage(c);
        c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
        HxSellFull1223Cases.newRun(c);
        HxSellFull1223Cases.fill(c, listed, 0);
        // Vanilla answers /gfs "unknown command", which stops the mod's /gfs for the connection.
        c.hx().stub(null, "gfs");
        c.onClient(mc -> {
            Mod.set(AS, "setSellWhenFull", sell);
            mc.player.getInventory().setSelectedSlot(4);
            Mod.setField("util.SackCommands", "dead", false);
            return null;
        });
    }

    private static Object begin(Session c) {
        return c.onClient(mc -> {
            Object real = standIn();
            Mod.staticCall(RESTART, "begin", mc, "Quiz");
            return real;
        });
    }

    private static void clean(Session c, Object real) {
        c.onClient(mc -> {
            Mod.staticCall(RESTART, "cancel");
            if (real != null) {
                Mod.setField(MODEL, "rooms", real);
            }
            Mod.setField("architect.ArchitectDraftFeature", "askedMs", 0L);
            return null;
        });
        HxSellFull1223Cases.clean(c);
    }

    private static void full(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        Object real = null;
        SameTick st = null;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            stage(c, true, 3);
            c.ctx().waitTicks(10);
            int trades = HxSellFull1223Cases.asked(c);
            int sold = HxSellFull1223Cases.soldEvents(c);
            int asks = gfs(c);
            int restarts = c.onClient(mc -> (Integer) Mod.staticCall(RESTART, "restartsForTest"));
            long mark = LogTap.mark();
            if (act != null) {
                int[] tick = {0};
                st = c.onClient(mc -> SameTick.start(act, Integer.MAX_VALUE, HxDraftSell1231Cases::feature, 4, 5)
                        .forceWhen(() -> dev.testkit.compat.McCompat.screen(Minecraft.getInstance()) == null && ++tick[0] % 3 == 0));
            }
            c.waitUntil("no /gfs of an earlier case outstanding", mc -> !(Boolean) Mod.staticCall("util.SackCommands", "awaiting"), 140);
            // Auto Get From Sack asked on this fail and was refused: no slot.
            c.onClient(mc -> {
                Mod.staticCall("util.SackCommands", "sendOnce", mc, "architect_first_draft 1");
                Mod.setField("architect.ArchitectDraftFeature", "askedMs", System.currentTimeMillis());
                return null;
            });
            c.waitUntil("Auto Get's /gfs at the server", mc -> c.commands().stream().filter(s -> s.startsWith(GFS)).count() > asks, 40);
            c.hx().call("chat", "text", "\u00a7cYou have no space in your inventory!", "overlay", false);
            real = begin(c);
            for (int i = 0; i < 200 && gfs(c) < asks + 2; i++) {
                if (act == SameTick.Act.TP && i % 5 == 0) {
                    c.server().command("execute at @p run tp @p ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            c.note("full inventory: " + (HxSellFull1223Cases.asked(c) - trades) + " /trades, "
                    + (HxSellFull1223Cases.soldEvents(c) - sold) + " sold, " + (gfs(c) - asks) + " /gfs; "
                    + logLines(mark, "Restart").size() + " restart line(s)");
            c.check(HxSellFull1223Cases.asked(c) - trades == 1 && HxSellFull1223Cases.soldEvents(c) - sold == 3,
                    "want one /trades and three stacks sold before the draft is asked again: " + logLines(mark, "Restart"));
            c.check(gfs(c) == asks + 2, "the draft was not asked for again after the sale: " + logLines(mark, "Restart"));
            // The sack's answer: a slot is free now.
            int slot = c.onClient(HxDraftSell1231Cases::emptySlot);
            c.check(slot >= 0, "no slot free after the sale");
            c.hx().give(slot, DRAFT);
            c.waitUntil("the draft held", mc -> mc.player.getMainHandItem().is(Items.PAPER), 60);
            c.ctx().waitTicks(8);
            c.hx().give(slot, "minecraft:air");
            c.waitUntil("the restart done", mc -> (Integer) Mod.staticCall(RESTART, "restartsForTest") == restarts + 1, 200);
            if (st != null) {
                SameTick.judge(c, st, "sale for the draft", act == SameTick.Act.TP ? SameTick.Expect.MET : SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                return null;
            });
            clean(c, real);
        }
    }

    private static void nothing(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        Object real = null;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            // Nothing of the list on him, then the switch off with three stacks of it.
            for (int round = 0; round < 2; round++) {
                stage(c, round == 0, round == 0 ? 0 : 3);
                c.ctx().waitTicks(10);
                int trades = HxSellFull1223Cases.asked(c);
                int asks = gfs(c);
                long mark = LogTap.mark();
                real = begin(c);
                c.ctx().waitTicks(20);
                c.check(logLines(mark, "[CHAT]", "your inventory is full").size() == 1,
                        "round " + round + ": want one 'inventory is full' line within a second: " + logLines(mark, "Restart"));
                c.check(HxSellFull1223Cases.asked(c) == trades && gfs(c) == asks,
                        "round " + round + ": a command went out with no slot to be had");
                clean(c, real);
                real = null;
            }
        } finally {
            if (real != null) {
                clean(c, real);
            }
        }
    }
}
