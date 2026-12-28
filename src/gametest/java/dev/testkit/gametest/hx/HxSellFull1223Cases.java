package dev.testkit.gametest.hx;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModScreenOpen;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.mixin.AccessorConnection;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Sell When Nearly Full (mod ac-autosell-full-1223, cheat jar only), {@code /trades} answered by a Trades menu.
 * <ul>
 *   <li>1223-hx-sellfull-ask: {@code SellWhenFull.holdsStep} asked as Auto Secret asks it between two steps, with Auto
 *       Sell's own switch OFF. Two slots free and three stacks of the list: one /trades, exactly those three sold, the
 *       never-sell stack and everything off the list kept, the menu closed, nothing said. No command with a third slot
 *       free, nothing of the list on him, his inventory open or a zombie in sight; in the air it waits for the ground.
 *       He closes the menu himself: not opened again before something new to sell arrives. A menu that sells nothing (no
 *       Cookie Buff) and a /trades that never opens (two tries) are each said once and not tried again; a menu that opens
 *       late is closed. A jar without the feature fails.</li>
 *   <li>1223-hx-sellfull-same-{idle,use,attack,swap,click,tp,warp,impact}: six sales while his own right click, attack,
 *       scroll, menu click, teleport accept, Aspect of the Void warp or Wither Impact goes out beside the command, the
 *       clicks and the close (the last two with 100 ms of latency, so the command leaves with the warp unanswered).
 *       GrimAC silent on the default and the experimental config, every stack sold. The last two also hold the server's
 *       answers back ({@link AnswerHold}), so Auto Sell is through before the last one: the close has to wait for it.</li>
 *   <li>1223-hx-sellfull-modmenu: with the mod's settings menu open the sale runs as with no screen.</li>
 *   <li>1228-hx-sellfull-full: no slot free with a zombie in sight sells at once (two free still waits).</li>
 *   <li>1228-hx-sellfull-room: it sells while there is still room for the next room's item secrets.</li>
 *   <li>1228-hx-sellfull-wait: a long wait (the Quiz's countdown) sells already at 10 free slots; a short one does not.</li>
 *   <li>1228-hx-sellfull-pace: its visit clicks at Auto Sell's Min wait, never the random slower ticks.</li>
 * </ul>
 */
final class HxSellFull1223Cases {

    private static final String SELL = "autosecret.SellWhenFull";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AUTO_SELL = "autosell.AutoSellConfig";
    private static final String KEEP = "minecraft:emerald";
    private static final String OTHER = "minecraft:stick";
    private static final String AIR = "minecraft:air";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},unbreakable={}]";
    private static final String BLADE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]";
    private static final int SALES = 6;
    /** A sale's bound: three stacks at Auto Sell's default pace, with latency. */
    private static final int SALE_TICKS = 200;

    private HxSellFull1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-sellfull-ask", HxSellFull1223Cases::ask);
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp", "warp", "impact"}) {
            s.test("1223-hx-sellfull-same-" + a, c -> same(c, a));
        }
        s.test("1228-hx-sellfull-full", HxSellFull1223Cases::full);
        s.test("1228-hx-sellfull-room", HxSellFull1223Cases::room);
        s.test("1228-hx-sellfull-wait", HxSellFull1223Cases::quizWait);
        s.test("1228-hx-sellfull-pace", HxSellFull1223Cases::minPace);
        // Last: after the settings menu the same- cases' own clicks and keys no longer go in.
        s.test("1223-hx-sellfull-modmenu", HxSellFull1223Cases::modMenu);
    }

    // ---- stage --------------------------------------------------------------------------------------------------------

    private static String listed() {
        return Fixtures.byId("items.enchanted-diamond").payload().getAsJsonObject().get("stack").getAsString();
    }

    /** The suite's platform made a 29 block strip with a wall at both ends, so a warp along x always lands on it. */
    private static void strip(Session c, boolean on) {
        String floor = on ? "minecraft:stone" : AIR;
        c.server().command("testkit fill -435 150 -423 -427 150 -417 " + floor);
        c.server().command("testkit fill -413 150 -423 -405 150 -417 " + floor);
        c.server().command("testkit fill -435 151 -423 -435 153 -417 " + floor);
        c.server().command("testkit fill -405 151 -423 -405 153 -417 " + floor);
        built(c);
    }

    private static void stage(Session c) {
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 90f, "pitch", 0f);
        c.ctx().waitTicks(5);
        strip(c, true);
        dungeon(c);
        for (int i = 0; i < 36; i++) {
            c.hx().give(i, AIR);
        }
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            Mod.set(AUTO_SELL, "setEnabled", false);
            Object cfg = Mod.cfg(AUTO_SELL);
            Mod.call(cfg, "setScreenTitlePattern", Mod.field(AUTO_SELL, "DEFAULT_SCREEN_TITLE_PATTERN"));
            Mod.call(cfg, "addSellIdentity", "ENCHANTED_DIAMOND");
            Mod.call(cfg, "addSellIdentity", "EMERALD");
            Mod.call(cfg, "addNeverSellIdentity", "EMERALD");
            return null;
        });
        trades(c, true);
        c.waitUntil("standing on the platform", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 151) < 0.01
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
        c.ctx().waitTicks(20);
    }

    private static void clean(Session c) {
        c.onClient(mc -> {
            if (Mod.has(SELL)) {
                Mod.set(AS, "setSellWhenFull", false);
                Mod.set(AS, "setSellFreeSlots", 2);
            }
            if (McCompat.screen(mc) != null) {
                mc.player.closeContainer();
            }
            Object cfg = Mod.cfg(AUTO_SELL);
            Mod.call(cfg, "removeSellIdentity", "ENCHANTED_DIAMOND");
            Mod.call(cfg, "removeSellIdentity", "EMERALD");
            Mod.call(cfg, "removeNeverSellIdentity", "EMERALD");
            return null;
        });
        c.hx().call("click.refuse", "on", false);
        c.hx().call("menu.onCommand", "name", "trades", "menu", JsonNull.INSTANCE);
        c.hx().call("menu.close");
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("kill @e[tag=sametick]");
        for (int i = 0; i < 36; i++) {
            c.hx().give(i, AIR);
        }
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        c.ctx().waitTicks(5);
        strip(c, false);
        hub(c);
    }

    /** {@code /trades}: a menu that sells, or the one without the Cookie Buff (a Close button for the sell hopper, no sale taken). */
    private static void trades(Session c, boolean sells) {
        c.hx().call("menu.onCommand", "name", "trades", "menu", menu(sells));
        c.hx().call("click.refuse", "on", !sells, "input", "QUICK_MOVE", "delayTicks", 1);
    }

    private static JsonObject menu(boolean sells) {
        JsonObject m = Fixtures.byId("menus.sell").payload().getAsJsonObject().deepCopy();
        m.addProperty("title", "Trades");
        m.addProperty("fill", false);
        if (!sells) {
            m.getAsJsonObject("slots").add("49",
                    JsonParser.parseString("{\"item\":\"minecraft:barrier\",\"name\":\"\\u00a7cClose\"}"));
        }
        return m;
    }

    /** The never-sell stack in slot 0, {@code listed} stacks of the list behind it, sticks, and the last {@code free} slots empty (never slot 8). */
    private static void fill(Session c, int listed, int free) {
        String stack = listed();
        for (int i = 0, n = 0; i < 36; i++) {
            if (i == 8) {
                continue;
            }
            String s = n >= 35 - free ? AIR : n == 0 ? KEEP : n <= listed ? stack : OTHER;
            c.hx().call("give", "slot", i, "stack", s, "count", s.equals(stack) ? 16 : 1);
            n++;
        }
        c.waitUntil(free + " free slot(s) and " + listed + " stack(s) to sell on the client",
                mc -> space(mc, "free") == free && space(mc, "listed") == listed, 80);
    }

    private static int space(Minecraft mc, String what) {
        return (Integer) Mod.staticCall("autosell.SellSpace", what, mc.player);
    }

    private static int count(Session c, String what) {
        return c.onClient(mc -> (Integer) Mod.staticCall(SELL, what));
    }

    private static String state() {
        return (String) Mod.staticCall(SELL, "state");
    }

    /** One decision between two steps. @return true when the step waits for a sale. */
    private static boolean step(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(SELL, "holdsStep", mc, false));
    }

    private static int asked(Session c) {
        return commandsStarting(c, "trades").size();
    }

    private static int soldEvents(Session c) {
        return c.events("sell.sold").size();
    }

    private static void awaitSale(Session c, int before, String what) {
        c.waitUntil("the sale to end (" + what + ")", mc -> (Integer) Mod.staticCall(SELL, "sales") > before
                && "IDLE".equals(state()), SALE_TICKS);
    }

    private static void newRun(Session c) {
        c.onClient(mc -> {
            Mod.setField(SELL, "world", 0);
            return null;
        });
    }

    // ---- when and what -------------------------------------------------------------------------------------------------

    static void ask(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        c.check(Mod.has(SELL), "no " + SELL + " in this jar: a nearly full inventory is never sold during a run");
        long mark = LogTap.mark();
        int[] pace = pace(c);
        try {
            stage(c);
            newRun(c);

            // Off (the default): nothing happens however full he is.
            fill(c, 3, 2);
            c.onClient(mc -> {
                Mod.set(AS, "setSellWhenFull", false);
                Mod.set(AS, "setSellFreeSlots", 2);
                return null;
            });
            c.check(!step(c), "the switch is OFF and the step was held");
            c.onClient(mc -> {
                Mod.set(AS, "setSellWhenFull", true);
                return null;
            });

            // Two free slots, three stacks of the list, Auto Sell's own switch OFF.
            int sales = count(c, "sales");
            c.check(step(c), "two free slots and three stacks to sell: the step was not held");
            awaitSale(c, sales, "two free slots");
            c.note("nearly full: " + asked(c) + " /trades, sold " + soldEvents(c) + ", "
                    + logLines(mark, "[SellWhenFull]", "sold in"));
            c.check(asked(c) == 1, "want one /trades, got " + commandsStarting(c, "trades"));
            List<JsonObject> sold = c.events("sell.sold");
            c.check(sold.size() == 3 && sold.stream().allMatch(e -> "ENCHANTED_DIAMOND".equals(e.get("skyblockId").getAsString())),
                    "want exactly the three stacks of the list sold, got " + sold);
            c.check(c.onClient(mc -> McCompat.screen(mc) == null && mc.player.containerMenu == mc.player.inventoryMenu),
                    "the Trades menu was left open");
            c.check(c.onClient(mc -> space(mc, "free") == 5 && mc.player.getInventory().getItem(0).is(Items.EMERALD)
                    && mc.player.getInventory().countItem(Items.STICK) == 29), "the never-sell stack or a stack off the list left him");
            c.check(logLines(mark, "[CHAT]", "Autopilot").isEmpty() && logLines(mark, "[CHAT]", "Auto Sell").isEmpty(),
                    "a sale is not said in chat: " + logLines(mark, "[CHAT]", "Auto"));
            c.check(Boolean.FALSE.equals(c.onClient(mc -> Mod.get(AUTO_SELL, "isEnabledRaw"))), "it switched Auto Sell on");

            // Room enough, or nothing of the list on him (the emerald is on both lists): no menu.
            fill(c, 2, 3);
            c.check(!step(c), "three free slots with Free Slots Left at 2: the step was held");
            fill(c, 0, 2);
            c.check(!step(c), "nothing to sell: the step was held");

            // His own inventory open: the step waits, nothing is sent. Closed: a mob in sight keeps it from selling.
            fill(c, 2, 2);
            c.onClient(mc -> {
                McCompat.setScreen(mc, new InventoryScreen(mc.player));
                return null;
            });
            c.check(step(c), "his inventory is open: the step should wait under it");
            c.check("IDLE".equals(c.onClient(mc -> state())), "a sale began under his open inventory");
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            c.server().command("summon minecraft:zombie -414.5 151 -419.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"sametick\"]}");
            c.waitUntil("the zombie on the client", mc -> zombies(mc) == 1, 60);
            c.check(!step(c), "a zombie five blocks away in sight: the step was held to sell");
            c.server().command("kill @e[tag=sametick]");
            c.waitUntil("the zombie dead", mc -> zombies(mc) == 0, 60);
            assertAsked(c, 1, 10, "no command so far but the first sale's");

            // In the air: the command waits for the ground.
            c.hx().call("dungeon.tp", "x", -419.5, "y", 154.0, "z", -419.5, "yaw", 90f, "pitch", 0f);
            c.waitUntil("in the air", mc -> !mc.player.onGround() && mc.player.getY() > 152.5, 20);
            sales = count(c, "sales");
            int askedNow = count(c, "asked");
            c.check(step(c), "in the air: the step should wait for the ground, then sell");
            int air = 0;
            boolean ground = false;
            for (int i = 0; i < 30 && count(c, "asked") == askedNow; i++) {
                c.ctx().waitTick();
                ground = c.onClient(mc -> mc.player.onGround());
                air += ground ? 0 : 1;
            }
            c.note("asked in the air: " + air + " tick(s) of falling, then the command");
            c.check(count(c, "asked") == askedNow + 1 && ground && air > 0, "the command did not wait for the ground (airborne ticks "
                    + air + ", on the ground " + ground + ")");
            awaitSale(c, sales, "after a fall");
            c.check(soldEvents(c) == 5, "want five stacks sold in all, got " + soldEvents(c));

            hisClose(c, pace);
            noCookie(c);
            noMenu(c);
        } finally {
            setPace(c, pace[0], pace[1]);
            clean(c);
        }
    }

    private static void stage1228(Session c) {
        stage(c);
        newRun(c);
        c.onClient(mc -> {
            Mod.set(AS, "setSellWhenFull", true);
            Mod.set(AS, "setSellFreeSlots", 2);
            return null;
        });
    }

    private static void zombie(Session c) {
        c.server().command("summon minecraft:zombie -414.5 151 -419.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"sametick\"]}");
        c.waitUntil("the zombie on the client", mc -> zombies(mc) == 1, 60);
    }

    static void full(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        try {
            stage1228(c);
            zombie(c);
            fill(c, 3, 2);
            c.check(!step(c), "two free slots and a zombie in sight: the step was held to sell");
            fill(c, 3, 0);
            int sales = count(c, "sales");
            c.check(step(c), "no free slot and a zombie in sight: nothing is sold, so nothing more can be picked up");
            awaitSale(c, sales, "full, a zombie in sight");
            c.check(soldEvents(c) == 3, "want three stacks sold, got " + soldEvents(c));
        } finally {
            clean(c);
        }
    }

    static void room(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        try {
            stage1228(c);
            c.onClient(mc -> {
                Mod.set(AS, "setSellFreeSlots", 1);
                return null;
            });
            String found = null;
            int items = 0;
            for (String r : new String[]{"Overgrown Chains", "Archway", "Cathedral", "Spider", "Admin", "Museum", "Quartz Knight",
                    "Deathmite", "Chains", "Pit", "Mines", "Gravel", "Raccoon", "Buttons", "Supertall", "Dino Dig Site"}) {
                int n = c.onClient(mc -> (Integer) Mod.staticCall(SELL, "itemsIn", r));
                if (n > items) {
                    found = r;
                    items = n;
                }
            }
            c.note("next room " + found + " with " + items + " item secret(s)");
            c.check(items >= 2, "premise: no listed room has two item secrets");
            String name = found;
            c.onClient(mc -> {
                Mod.staticCall(SELL, "nextRoomForTest", name);
                return null;
            });
            fill(c, 3, items + 1);
            c.check(!step(c), "room for all " + items + " item secret(s) and one more: the step was held");
            fill(c, 3, items);
            int sales = count(c, "sales");
            c.check(step(c), items + " free slot(s) before " + name + ": not sold");
            awaitSale(c, sales, "before " + name);
        } finally {
            c.onClient(mc -> {
                if (Mod.has(SELL)) {
                    try {
                        Mod.staticCall(SELL, "nextRoomForTest", (Object) null);
                    } catch (Throwable ignored) {
                        // origin jar
                    }
                }
                return null;
            });
            clean(c);
        }
    }

    private static boolean holdsWait(Session c, long left) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(SELL, "holdsWait", mc, left));
    }

    static void quizWait(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        try {
            stage1228(c);
            fill(c, 3, 8);
            c.check(!holdsWait(c, 60), "a 60 tick wait: too short for a sale, one began");
            fill(c, 3, 14);
            c.check(!holdsWait(c, 220), "14 free slots: nothing to sell for yet");
            fill(c, 3, 8);
            int sales = count(c, "sales");
            c.check(holdsWait(c, 220), "a 220 tick wait with 8 free slots: not sold");
            awaitSale(c, sales, "in a wait");
            c.check(soldEvents(c) == 3, "want three stacks sold, got " + soldEvents(c));
        } finally {
            clean(c);
        }
    }

    static void minPace(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        int[] was = pace(c);
        try {
            stage1228(c);
            setPace(c, 1, 10);
            fill(c, 8, 2);
            int sales = count(c, "sales");
            c.check(step(c), "two free slots: the step was not held");
            int ticks = 0;
            while (count(c, "sales") == sales && ticks < SALE_TICKS) {
                c.ctx().waitTick();
                ticks++;
            }
            c.note("eight stacks sold in " + ticks + " tick(s) with Auto Sell at 1-10 ticks between items");
            c.check(soldEvents(c) == 8 && ticks <= 32, "want eight stacks within 32 ticks, got " + soldEvents(c) + " in " + ticks);
        } finally {
            setPace(c, was[0], was[1]);
            clean(c);
        }
    }

    static void modMenu(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        try {
            stage(c);
            newRun(c);
            fill(c, 3, 2);
            c.onClient(mc -> {
                Mod.set(AS, "setSellWhenFull", true);
                Mod.set(AS, "setSellFreeSlots", 2);
                ModScreenOpen.open(mc, ModScreenOpen.Which.MENU);
                return null;
            });
            c.ctx().waitTicks(3);
            c.check(c.onClient(mc -> ModScreenOpen.stillOpen(mc, ModScreenOpen.Which.MENU)), "premise: the settings menu did not open");
            int sales = count(c, "sales");
            c.check(step(c), "the settings menu is open: the step was not held, nothing gets sold under it");
            awaitSale(c, sales, "under the settings menu");
            c.check(asked(c) == 1 && soldEvents(c) == 3, "want one /trades and three stacks sold, got " + asked(c) + " and " + soldEvents(c));
            c.check(c.onClient(mc -> mc.player.containerMenu == mc.player.inventoryMenu), "the Trades menu was left open");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            clean(c);
        }
    }

    /** Auto Sell's Min and Max Ticks Between Items. */
    private static int[] pace(Session c) {
        return c.onClient(mc -> new int[]{(Integer) Mod.get(AUTO_SELL, "getMinTicks"), (Integer) Mod.get(AUTO_SELL, "getMaxTicks")});
    }

    private static void setPace(Session c, int min, int max) {
        c.onClient(mc -> {
            Mod.set(AUTO_SELL, "setMinTicks", min);
            Mod.set(AUTO_SELL, "setMaxTicks", max);
            return null;
        });
    }

    private static long zombies(Minecraft mc) {
        long n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            n += e instanceof Zombie z && z.isAlive() ? 1 : 0;
        }
        return n;
    }

    private static void assertAsked(Session c, int want, int ticks, String why) {
        c.ctx().waitTicks(ticks);
        c.check(asked(c) == want, why + ": want " + want + " /trades, got " + asked(c));
    }

    /** His Escape in the middle of a sale: not opened again until something new to sell arrives. */
    private static void hisClose(Session c, int[] pace) {
        long mark = LogTap.mark();
        int asked = asked(c);
        int sold = soldEvents(c);
        setPace(c, 10, 10);
        fill(c, 3, 2);
        c.check(step(c), "two free slots again: the step was not held");
        c.waitUntil("the first stack sold", mc -> soldEvents(c) == sold + 1, 80);
        c.onClient(mc -> {
            mc.player.closeContainer();
            return null;
        });
        c.waitUntil("the sale to let go", mc -> "IDLE".equals(state()), 10);
        c.ctx().waitTicks(5);
        int left = c.onClient(mc -> space(mc, "listed"));
        fill(c, left, 2);
        c.check(!step(c), "he closed the menu and " + left + " stack(s) were left: it was opened again with nothing new to sell");
        fill(c, left + 1, 2);
        int sales = count(c, "sales");
        c.check(step(c), "a new stack to sell arrived: the step was not held");
        awaitSale(c, sales, "after his close");
        c.check(asked(c) == asked + 2, "want two more /trades, got " + (asked(c) - asked));
        c.check(logLines(mark, "[CHAT]", "Autopilot").isEmpty(), "his close was said in chat: " + logLines(mark, "[CHAT]", "Autopilot"));
        setPace(c, pace[0], pace[1]);
    }

    /** The Trades menu without the Cookie Buff: no click, closed, said once, never opened again in this run; the next run asks again. */
    private static void noCookie(Session c) {
        newRun(c);
        trades(c, false);
        long mark = LogTap.mark();
        int asked = asked(c);
        int sold = soldEvents(c);
        int sales = count(c, "sales");
        fill(c, 2, 2);
        c.check(step(c), "no Cookie Buff: the first step was not held");
        awaitSale(c, sales, "no Cookie Buff");
        List<String> said = logLines(mark, "[CHAT]", "Autopilot");
        c.note("no Cookie Buff: " + said + ", clicks refused " + c.events("click.refused").size());
        c.check(soldEvents(c) == sold && c.onClient(mc -> McCompat.screen(mc) == null), "it sold, or left the menu open");
        c.check(said.size() == 1 && said.get(0).contains("Nothing sold") && said.get(0).contains("Booster Cookie"),
                "want one chat line naming the Booster Cookie, got " + said);
        c.check(logLines(mark, "[CHAT]", "Auto Sell").isEmpty(), "Auto Sell said it too: " + logLines(mark, "[CHAT]", "Auto Sell"));
        c.check(!step(c), "the next step was held again after a menu that sold nothing");
        c.ctx().waitTicks(110);
        c.check(!step(c), "a later step was held again after a menu that sold nothing");
        assertAsked(c, asked + 1, 10, "no Cookie Buff");
        trades(c, true);
        newRun(c);
        c.check(step(c), "the next run should ask again");
        awaitSale(c, sales + 1, "the next run");
        c.check(soldEvents(c) == sold + 2, "the next run should sell the two stacks");
    }

    /** /trades opens nothing: one more try 100 ticks later, one chat line, no third; a menu that comes late is closed unsold. */
    private static void noMenu(Session c) {
        newRun(c);
        c.hx().call("menu.onCommand", "name", "trades", "menu", JsonNull.INSTANCE);
        long mark = LogTap.mark();
        int asked = asked(c);
        int sold = soldEvents(c);
        fill(c, 2, 2);
        c.check(step(c), "/trades unanswered: the first step was not held");
        c.waitUntil("the wait for the menu to end", mc -> "LATE".equals(state()), 60);
        c.check(logLines(mark, "[CHAT]", "Autopilot").isEmpty(), "one miss was already said: " + logLines(mark, "[CHAT]", "Autopilot"));
        c.check(!step(c), "the next step was held right after a miss");
        c.hx().call("menu.show", menu(true));
        c.waitUntil("the late menu to open", mc -> McCompat.screen(mc) != null, 20);
        c.waitUntil("the late menu to close", mc -> McCompat.screen(mc) == null && "IDLE".equals(state()), 40);
        c.check(soldEvents(c) == sold, "a menu nobody waits for any more was sold in");
        int waited = 0;
        while (waited < 140 && !step(c)) {
            c.ctx().waitTick();
            waited++;
        }
        c.note("/trades unanswered: tried again " + waited + " tick(s) after the late menu closed");
        c.check(waited < 140, "no second try");
        c.waitUntil("the second wait to end", mc -> "LATE".equals(state()), 60);
        List<String> said = logLines(mark, "[CHAT]", "Autopilot");
        c.check(said.size() == 1 && said.get(0).contains("Nothing sold") && said.get(0).contains("/trades did not open"),
                "want one chat line after the second miss, got " + said);
        c.ctx().waitTicks(130);
        c.check(!step(c), "a third try");
        assertAsked(c, asked + 2, 10, "/trades unanswered");
    }

    // ---- same tick -----------------------------------------------------------------------------------------------------

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundChatCommandPacket cmd && cmd.command().equals("trades")
                || p instanceof ServerboundContainerClickPacket || p instanceof ServerboundContainerClosePacket;
    }

    /** His cast's moments in one sale: one queued before it begins, one more once the command is out. */
    private static final class Casts implements BooleanSupplier {
        private boolean first;
        private boolean second;

        private void sale() {
            first = true;
            second = true;
        }

        @Override
        public boolean getAsBoolean() {
            if (McCompat.screen(Minecraft.getInstance()) != null) {
                return false;
            }
            if (first) {
                first = false;
                return true;
            }
            if (second && "OPEN".equals(state())) {
                second = false;
                return true;
            }
            return false;
        }
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Sell When Nearly Full is cheat-only (Dungeons Autopilot)");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use", "warp", "impact" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.SCREEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        boolean flight = a.equals("warp") || a.equals("impact");
        List<String> wire = Collections.synchronizedList(new ArrayList<>());
        Casts casts = new Casts();
        SameTick st = null;
        var oldTap = PacketTrace.tap;
        AnswerHold hold = flight ? new AnswerHold() : null;
        int[] pace = pace(c);
        try {
            stage(c);
            if (flight) {
                // 3 ticks between sales: each answer has arrived (100 ms) by the next click, which lets it go.
                setPace(c, 2, 2);
            }
            c.hx().give(2, AOTV);
            c.hx().give(3, BLADE);
            c.hx().give(4, OTHER);
            c.hx().give(5, OTHER);
            c.hx().call("dungeon.abilities", "enabled", true);
            if (act == SameTick.Act.ATTACK) {
                c.server().command("summon minecraft:interaction -419.5 148 -419.5 "
                        + "{width:12f,height:8f,response:true,Tags:[\"sametick\"]}");
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(a.equals("warp") ? 2 : a.equals("impact") ? 3 : 4);
                if (flight) {
                    Latency.install(100);
                    hold.install();   // behind the latency: it holds what has already arrived
                }
                PacketTrace.tap = p -> {
                    if (oldTap != null) {
                        oldTap.accept(p);
                    }
                    if (hold != null) {
                        hold.sent(p);
                    }
                    if (p instanceof ServerboundUseItemPacket) {
                        wire.add("use");
                    } else if (p instanceof ServerboundAcceptTeleportationPacket) {
                        wire.add("accept");
                    } else if (feature(p)) {
                        wire.add(p instanceof ServerboundChatCommandPacket ? "trades"
                                : p instanceof ServerboundContainerClosePacket ? "close" : "click");
                    }
                };
                return null;
            });
            c.ctx().waitTicks(20);
            int warps = c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt();
            long mark = LogTap.mark();
            int asked = asked(c);
            int soldBefore = count(c, "sold");
            int servedBefore = soldEvents(c);
            if (act != null) {
                int[] tick = {0};
                // His hotbar keys and clicks go to a menu while one is open, so they reach the world only with none open. A
                // click every 3rd tick: the command waits for a tick without one.
                BooleanSupplier when = flight ? casts : act == SameTick.Act.SCREEN_CLICK ? null
                        : () -> McCompat.screen(Minecraft.getInstance()) == null && ++tick[0] % (act == SameTick.Act.SWAP ? 1 : 3) == 0;
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.SCREEN_CLICK ? 1 : Integer.MAX_VALUE,
                        HxSellFull1223Cases::feature, 4, 5).forceWhen(when));
            }
            for (int n = 0; n < SALES; n++) {
                sale(c, a, flight, n, casts, wire, hold);
            }
            int sold = count(c, "sold") - soldBefore;
            int served = soldEvents(c) - servedBefore;
            warps = c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt() - warps;
            int early = logLines(mark, "refused - clicked", "still there").size();
            c.note("sales " + a + ": " + (asked(c) - asked) + " /trades, " + sold + " stack(s) sold (the server: " + served
                    + "), Auto Sell through before its last answer " + early + " time(s), his warps " + warps + "; "
                    + logLines(mark, "[SellWhenFull]", "sold in").stream().map(l -> l.substring(l.indexOf("[SellWhenFull]") + 15)).toList());
            c.check(asked(c) - asked == SALES && sold == 3 * SALES && served == sold, "want " + SALES
                    + " sales of three stacks, got " + (asked(c) - asked) + " /trades and " + sold + " stack(s), the server " + served);
            if (flight) {
                int inFlight = inFlight(wire);
                c.note("the command went out with his warp unanswered in " + inFlight + " of " + SALES + " sales");
                c.check(warps >= SALES && inFlight >= SALES / 2, "his casts and the command never met: " + warps + " warp(s), "
                        + inFlight + " command(s) with one in flight (" + wire + ")");
                c.note("the last sell answer was held back in " + hold.held + " of " + SALES + " sales");
                c.check(hold.held == SALES && early >= SALES / 2, "Auto Sell was never through before its last answer: "
                        + hold.held + " answer(s) held back, through early " + early + " time(s)");
            }
            if (st != null) {
                SameTick.judge(c, st, "Sell When Nearly Full", act == SameTick.Act.SWAP || act == SameTick.Act.SCREEN_CLICK
                        ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                PacketTrace.tap = oldTap;
                if (flight) {
                    hold.remove();
                    Latency.remove();
                }
                return null;
            });
            setPace(c, pace[0], pace[1]);
            clean(c);
        }
    }

    /** One sale of three stacks where he stands; for a warp he looks the other way every second time, so each one has room. */
    private static void sale(Session c, String a, boolean flight, int n, Casts casts, List<String> wire, AnswerHold hold) {
        for (int i = 9; i < 12; i++) {
            c.hx().call("give", "slot", i, "stack", listed(), "count", 16);
        }
        c.waitUntil("three stacks to sell on the client", mc -> space(mc, "listed") == 3, 80);
        if (flight) {
            c.onClient(mc -> {
                mc.player.setYRot(n % 2 == 0 ? -90f : 90f);
                return null;
            });
            c.ctx().waitTicks(4);
            c.onClient(mc -> {
                casts.sale();
                return null;
            });
            c.ctx().waitTick();   // his cast is queued at this tick's end, as a click between ticks
        }
        wire.add("|");
        if (hold != null) {
            hold.sale();
        }
        int sales = count(c, "sales");
        c.check(c.onClient(mc -> (Boolean) Mod.staticCall(SELL, "testSellHere")), "sale " + (n + 1) + " did not begin");
        for (int i = 0; i < SALE_TICKS && (count(c, "sales") == sales || !"IDLE".equals(c.onClient(mc -> state()))); i++) {
            if (a.equals("tp") && i % 5 == 0) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            c.ctx().waitTick();
        }
        c.check(count(c, "sales") == sales + 1, "sale " + (n + 1) + " did not end within " + SALE_TICKS + " ticks (state "
                + c.onClient(mc -> state()) + ", wire " + wire + ")");
        c.ctx().waitTicks(8);
    }

    /**
     * The Trades menu's answers (the whole window after each sell click), held back on the client so that Auto Sell is
     * through before its last one on every run, not by the luck of a tick: the answer to a click waits for the next
     * click, so the stack of that click is put back in his inventory before he ever saw it gone, and the answer to the
     * third click waits {@link #LAST_TICKS} more client ticks, past the tick Auto Sell settles in. Everything behind a
     * held packet waits with it, in order. All state is the channel's event loop's.
     */
    private static final class AnswerHold extends ChannelInboundHandlerAdapter {
        private static final int STACKS = 3;
        private static final int LAST_TICKS = 4;

        private final ArrayDeque<Object> queue = new ArrayDeque<>();
        /** Player slots of this sale already clicked: a stack clicked again is not a fourth. */
        private final Set<Integer> clicked = new HashSet<>();
        private int ticks;
        private Channel channel;
        private ChannelHandlerContext context;
        /** Sales whose last answer was held back. */
        volatile int held;
        private boolean heldThis;

        void install() {
            channel = ((AccessorConnection) Minecraft.getInstance().getConnection().getConnection()).testkit$channel();
            channel.eventLoop().execute(() -> channel.pipeline().addBefore("packet_handler", "testkit_answer_hold", this));
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            context = ctx;
        }

        void sale() {
            channel.eventLoop().execute(() -> {
                clicked.clear();
                ticks = 0;
                heldThis = false;
            });
        }

        void sent(Packet<?> p) {
            if (p instanceof ServerboundContainerClickPacket click) {
                int slot = click.slotNum();
                channel.eventLoop().execute(() -> {
                    clicked.add(slot);
                    flush();
                });
            } else if (p instanceof ServerboundClientTickEndPacket) {
                channel.eventLoop().execute(() -> {
                    if (clicked.size() >= STACKS) {
                        ticks++;
                        flush();
                    }
                });
            }
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!heldThis && clicked.size() >= STACKS && left(msg) == 0) {
                heldThis = true;
                held++;
            }
            queue.addLast(msg);
            flush();
        }

        /** Listed stacks a menu's answer still shows in his inventory, or -1 for any other packet. */
        private static int left(Object msg) {
            if (!(msg instanceof ClientboundContainerSetContentPacket content) || content.containerId() == 0) {
                return -1;
            }
            int n = 0;
            for (ItemStack s : content.items()) {
                var data = s.get(DataComponents.CUSTOM_DATA);
                n += data != null && "ENCHANTED_DIAMOND".equals(data.copyTag().getStringOr("id", "")) ? 1 : 0;
            }
            return n;
        }

        private boolean due(Object msg) {
            int left = left(msg);
            if (left < 0 || left >= STACKS || clicked.isEmpty()) {
                return true;
            }
            return left > 0 ? clicked.size() > STACKS - left : ticks >= LAST_TICKS;
        }

        private void flush() {
            while (context != null && !queue.isEmpty() && due(queue.peekFirst())) {
                context.fireChannelRead(queue.pollFirst());
            }
        }

        void remove() {
            if (channel == null) {
                return;
            }
            channel.eventLoop().execute(() -> {
                while (context != null && !queue.isEmpty()) {
                    context.fireChannelRead(queue.pollFirst());
                }
                if (context != null && !context.isRemoved()) {
                    context.pipeline().remove(this);
                }
            });
        }
    }

    /** Sales whose command left between his use and the teleport's answer. */
    private static int inFlight(List<String> wire) {
        int n = 0;
        boolean out = false;
        for (String s : List.copyOf(wire)) {
            switch (s) {
                case "use" -> out = true;
                case "accept" -> out = false;
                case "trades" -> n += out ? 1 : 0;
                default -> { }
            }
        }
        return n;
    }
}
