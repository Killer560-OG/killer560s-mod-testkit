package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.harness.Latency;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * autosell-drop-fail-1222 (his 12-22 log: Quick Drop left four listed stacks, Auto Sell clicked four times in a Trades menu
 * that sold nothing). The server side is {@code HxClickRefusals}: Hypixel's "double tap to drop" rule as measured on his
 * account ({@code drop.doubleTap}) and a menu that drops every shift-click and sends itself again ({@code click.refuse}).
 * Cheat jar only; every case counts the server's own container.click events.
 * <ul>
 *   <li>1222-menu-quickdrop-doubletap: a fresh join, one listed stack: refused, put back, pressed again in a later tick,
 *       gone - exactly two drop packets. Then, the account known: protected stacks take two presses, an unprotected one a
 *       single press, no other stack is pressed while a first press is unanswered, the wire carries one drop per tick.</li>
 *   <li>1222-menu-quickdrop-singletap: an account without the setting gets exactly one drop packet per stack, at the old pace.</li>
 *   <li>1222-menu-quickdrop-tap-listed-only: every item wants a double tap; only the listed stack is ever pressed, and a
 *       stack taken off the list between the two taps gets no second one.</li>
 *   <li>1222-menu-invsort-drop-doubletap: the sorter's drop step, Ticks Between Moves 20 against a 12 tick window: the
 *       second tap does not wait for the sorter's pace.</li>
 *   <li>1222-same-quickdrop-doubletap-click/-use/-attack/-swap, 1222-same-invsort-doubletap-swap/-use: his action in every
 *       tick while the stacks are double tapped (Grim, both configs).</li>
 *   <li>1222-menu-autosell-no-sell-slot: a Trades menu with Hypixel's Close button in the sell slot gets no click and one
 *       chat line; the same menu with its hopper sells every stack.</li>
 *   <li>1222-menu-autosell-visit-report: the visit ends after two clicks the server has not answered: the log says 0 sold
 *       and "ended before it was reached" for the stacks never clicked.</li>
 * </ul>
 */
final class DropTap1222Cases {

    private static final String CFG = "autosell.AutoSellConfig";
    private static final String ISC = "invsort.InventorySorterConfig";
    private static final String EXEC = "invsort.InventorySorterExecutor";
    private static final String QD = "autosell.QuickDropFeature";
    private static final String DIAMOND = "minecraft:diamond";
    private static final String IRON = "minecraft:iron_ingot";
    private static final String EMERALD = "minecraft:emerald";
    private static final String GOLD = "minecraft:gold_ingot";
    private static final String STICK = "minecraft:stick";

    private DropTap1222Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-menu-quickdrop-doubletap", DropTap1222Cases::doubleTap);
        MenuSuite.test(s, "1231-menu-quickdrop-slow-tap", DropTap1222Cases::slowTap);
        MenuSuite.test(s, "1222-menu-quickdrop-singletap", DropTap1222Cases::singleTap);
        MenuSuite.test(s, "1222-menu-quickdrop-tap-listed-only", DropTap1222Cases::listedOnly);
        MenuSuite.test(s, "1222-menu-invsort-drop-doubletap", DropTap1222Cases::sorter);
        MenuSuite.test(s, "1222-same-quickdrop-doubletap-click", c -> sameTick(c, SameTick.Act.SCREEN_CLICK));
        MenuSuite.test(s, "1222-same-quickdrop-doubletap-use", c -> sameTick(c, SameTick.Act.USE));
        MenuSuite.test(s, "1222-same-quickdrop-doubletap-attack", c -> sameTick(c, SameTick.Act.ATTACK));
        MenuSuite.test(s, "1222-same-quickdrop-doubletap-swap", c -> sameTick(c, SameTick.Act.SWAP));
        MenuSuite.test(s, "1222-same-invsort-doubletap-swap", c -> sameTickSorter(c, SameTick.Act.SWAP));
        MenuSuite.test(s, "1222-same-invsort-doubletap-use", c -> sameTickSorter(c, SameTick.Act.USE));
        MenuSuite.test(s, "1222-menu-autosell-no-sell-slot", DropTap1222Cases::noSellSlot);
        MenuSuite.test(s, "1222-menu-autosell-visit-report", DropTap1222Cases::visitReport);
        MenuSuite.test(s, "1224-menu-autosell-slow-answers", DropTap1222Cases::slowAnswers);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------

    /** Hypixel's double-tap rule on the server: {@code items} are protected (none named: every item). */
    private static void server(Session c, boolean on, int delayTicks, int windowTicks, String... items) {
        JsonArray ids = new JsonArray();
        for (String id : items) {
            ids.add(id);
        }
        c.hx().call("drop.doubleTap", "on", on, "items", ids, "delayTicks", delayTicks, "windowTicks", windowTicks);
    }

    /** A fresh join: Quick Drop has not seen this account's double-tap line. A jar without the flag has nothing to forget. */
    static void forget(Session c) {
        c.ctx().runOnClient(mc -> {
            try {
                Mod.setField(QD, "doubleTap", false);
            } catch (Throwable olderJar) {
                // no such flag there
            }
        });
    }

    private static boolean learned(Session c) {
        return c.onClient(mc -> {
            try {
                return Boolean.TRUE.equals(Mod.field(QD, "doubleTap"));
            } catch (Throwable olderJar) {
                return false;
            }
        });
    }

    private static void list(Session c, Object cfgObj, boolean on) {
        c.ctx().runOnClient(mc -> {
            Mod.call(cfgObj, on ? "addSellIdentity" : "removeSellIdentity", "DIAMOND");
            Mod.call(cfgObj, on ? "addSellIdentity" : "removeSellIdentity", "IRON_INGOT");
        });
    }

    /** Hotbar slots 0.. hold {@code stacks}; everything else is empty. */
    private static void give(Session c, String... stacks) {
        InventoryCases.clearInv(c);
        for (int i = 0; i < stacks.length; i++) {
            c.hx().give(i, stacks[i]);
        }
        int n = stacks.length;
        c.waitUntil("the stacks arrived", mc -> held(mc, 0, n) == n, 80);
    }

    private static int held(Minecraft mc, int from, int to) {
        int n = 0;
        for (int i = from; i < to; i++) {
            n += mc.player.getInventory().getItem(i).isEmpty() ? 0 : 1;
        }
        return n;
    }

    private static int held(Session c, int from, int to) {
        return c.onClient(mc -> held(mc, from, to));
    }

    private static void openInventory(Session c) {
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
        c.ctx().waitTicks(1);
    }

    private static void closeInventory(Session c) {
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        c.ctx().waitTicks(5);
    }

    private static List<JsonObject> inputs(Session c, String input) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject e : c.events("container.click")) {
            if (input.equals(e.get("input").getAsString())) {
                out.add(e);
            }
        }
        return out;
    }

    private static List<JsonObject> drops(Session c) {
        return inputs(c, "THROW");
    }

    private static List<Integer> slots(List<JsonObject> events) {
        return events.stream().map(e -> e.get("slot").getAsInt()).toList();
    }

    private static long tick(JsonObject e) {
        return e.get("tick").getAsLong();
    }

    private static Object layout(Session c, String name, Map<Integer, String> want) {
        return c.onClient(mc -> {
            try {
                return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class).newInstance(name, want);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static boolean skip(Session c) {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop, the sorter and Auto Sell do not exist");
            return true;
        }
        return false;
    }

    // ---- Quick Drop ---------------------------------------------------------------------------------------------------

    static void doubleTap(Session c) throws Exception {
        MenuKit.reset(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj, true);
            forget(c);
            server(c, true, 0, 20, DIAMOND);
            // A fresh join, one listed stack: refused, put back, pressed again.
            give(c, DIAMOND, EMERALD);
            openInventory(c);
            c.waitUntil("the second drop press on the refused stack", mc -> drops(c).size() >= 2, 100);
            c.ctx().waitTicks(40);
            List<JsonObject> first = drops(c);
            c.note("fresh join: drop presses on slots " + slots(first) + " at server ticks " + first.stream().map(DropTap1222Cases::tick).toList()
                    + ", refused " + c.events("drop.refused").size());
            c.check(slots(first).equals(List.of(36, 36)), "want exactly 2 drop presses, both on slot 36, got " + slots(first));
            c.check(first.size() < 2 || tick(first.get(1)) > tick(first.get(0)), "both presses reached the server in one tick");
            c.check(c.events("drop.refused").size() == 1, "want 1 refused press, got " + c.events("drop.refused").size());
            c.check(held(c, 0, 1) == 0, "the listed stack Hypixel wanted a double tap for is still in slot 0");
            c.check(held(c, 1, 2) == 1, "the unlisted stack was dropped");
            c.check(learned(c), "Quick Drop did not note that this account wants double taps");
            closeInventory(c);

            // The account is known now. Diamonds are protected (two presses), iron is not (one).
            give(c, DIAMOND, IRON, DIAMOND, EMERALD, GOLD);
            int from = drops(c).size();
            int refusedFrom = c.events("drop.refused").size();
            WireCapture.describe = p -> p instanceof ServerboundContainerClickPacket cp
                    ? "click:" + cp.slotNum() + ":" + cp.containerInput().name() : "-";
            WireCapture.start();
            openInventory(c);
            c.waitUntil("the three listed stacks gone", mc -> held(mc, 0, 3) == 0, 200);
            c.ctx().waitTicks(40);
            List<WireCapture.Sent> wire = WireCapture.snapshot().stream()
                    .filter(w -> w.text().startsWith("click:") && w.text().endsWith(":THROW")).toList();
            List<JsonObject> all = drops(c);
            List<JsonObject> th = all.subList(from, all.size());
            List<JsonObject> refusals = c.events("drop.refused");
            Set<String> refused = new HashSet<>();
            for (JsonObject e : refusals.subList(refusedFrom, refusals.size())) {
                refused.add(tick(e) + ":" + e.get("slot").getAsInt());
            }
            long minGapMs = Long.MAX_VALUE;
            for (int i = 1; i < wire.size(); i++) {
                minGapMs = Math.min(minGapMs, (wire.get(i).nanos() - wire.get(i - 1).nanos()) / 1_000_000L);
            }
            c.note("known account: drop presses on slots " + slots(th) + " at server ticks " + th.stream().map(DropTap1222Cases::tick).toList()
                    + ", refused " + refused + ", wire " + wire.size() + " drop packets, min gap " + minGapMs + " ms");
            c.check(held(c, 0, 3) == 0, "a listed stack is still there");
            c.check(held(c, 3, 5) == 2, "an unlisted stack was dropped");
            c.check(refused.size() == 2, "want 2 refused presses (the two diamond stacks), got " + refused);
            c.check(th.size() == 3 + refused.size(), "want one press per stack plus one per refusal, got " + slots(th));
            c.check(slots(th).stream().allMatch(s -> s >= 36 && s <= 38), "a drop press outside the listed stacks: " + slots(th));
            c.check(slots(th).stream().filter(s -> s == 37).count() == 1, "the unprotected stack took "
                    + slots(th).stream().filter(s -> s == 37).count() + " presses, want 1");
            c.check(wire.size() == th.size(), "the wire carried " + wire.size() + " drop packets, the server saw " + th.size());
            for (int i = 0; i + 1 < th.size(); i++) {
                JsonObject a = th.get(i);
                JsonObject b = th.get(i + 1);
                boolean other = a.get("slot").getAsInt() != b.get("slot").getAsInt();
                c.check(other || tick(b) > tick(a), "both presses on slot " + a.get("slot").getAsInt() + " reached the server in one tick");
                c.check(!(refused.contains(tick(a) + ":" + a.get("slot").getAsInt()) && other && tick(b) - tick(a) < 4),
                        "slot " + b.get("slot").getAsInt() + " was pressed " + (tick(b) - tick(a)) + " ticks after the refused press on slot "
                                + a.get("slot").getAsInt() + ": it took that stack's second tap");
            }
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            server(c, false, 0, 20);
            forget(c);
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** 600 ms round trip: the refusal comes 12 ticks after a press, and no other stack may be pressed before it. */
    static void slowTap(Session c) throws Exception {
        MenuKit.reset(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj, true);
            server(c, true, 0, 30);
            give(c, DIAMOND, IRON);
            c.ctx().runOnClient(mc -> Latency.install(600));
            c.ctx().waitTicks(100);
            c.ctx().runOnClient(mc -> Mod.setField(QD, "doubleTap", true));
            openInventory(c);
            c.waitUntil("both stacks gone", mc -> held(mc, 0, 2) == 0, 300);
            c.ctx().waitTicks(60);
            c.note("600 ms: drop presses on slots " + slots(drops(c)) + " at server ticks "
                    + drops(c).stream().map(DropTap1222Cases::tick).toList());
            c.check(slots(drops(c)).equals(List.of(36, 36, 37, 37)), "want each stack's two presses together, got " + slots(drops(c)));
        } finally {
            c.ctx().runOnClient(mc -> Latency.remove());
            server(c, false, 0, 20);
            forget(c);
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void singleTap(Session c) throws Exception {
        MenuKit.reset(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj, true);
            forget(c);
            server(c, false, 0, 20);
            give(c, DIAMOND, IRON, DIAMOND, EMERALD, GOLD);
            openInventory(c);
            c.waitUntil("the three listed stacks gone", mc -> held(mc, 0, 3) == 0, 100);
            c.ctx().waitTicks(40);
            List<JsonObject> th = drops(c);
            long span = th.isEmpty() ? 0 : tick(th.get(th.size() - 1)) - tick(th.get(0));
            c.note("no double-tap setting: drop presses on slots " + slots(th) + " over " + span + " server ticks");
            c.check(slots(th).equals(List.of(36, 37, 38)), "want exactly one drop press per listed stack, got " + slots(th));
            c.check(span <= 12, "three single presses took " + span + " server ticks: an account without the setting is held back");
            c.check(held(c, 3, 5) == 2, "an unlisted stack was dropped");
            c.check(!learned(c), "noted double taps with no refusal line");
        } finally {
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void listedOnly(Session c) throws Exception {
        MenuKit.reset(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj, true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addNeverSellIdentity", "IRON_INGOT"));
            forget(c);
            // Every item wants a double tap, and the answer takes 12 ticks: time to take the stack off the list in between.
            server(c, true, 12, 40);
            give(c, DIAMOND, EMERALD, IRON);
            openInventory(c);
            c.waitUntil("the first drop press on the listed stack", mc -> !drops(c).isEmpty(), 100);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "DIAMOND"));
            c.ctx().waitTicks(60);
            c.note("off the list after the first tap: drop presses on slots " + slots(drops(c)) + ", refused " + c.events("drop.refused").size());
            c.check(slots(drops(c)).equals(List.of(36)), "want the one press on slot 36 and no second tap once it left the list, got "
                    + slots(drops(c)));
            c.check(c.events("drop.refused").size() == 1, "want 1 refused press, got " + c.events("drop.refused").size());
            c.check(held(c, 0, 3) == 3, "a stack is gone that no second tap was sent for");
            // Back on the list: the press and its second tap.
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "DIAMOND"));
            c.waitUntil("the listed stack gone", mc -> held(mc, 0, 1) == 0, 200);
            c.ctx().waitTicks(60);
            c.note("back on the list: drop presses on slots " + slots(drops(c)));
            c.check(slots(drops(c)).equals(List.of(36, 36, 36)), "want 3 presses in all, every one on slot 36, got " + slots(drops(c)));
            c.check(held(c, 1, 3) == 2, "the unlisted or the never-sell stack was dropped");
        } finally {
            server(c, false, 0, 20);
            forget(c);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeNeverSellIdentity", "IRON_INGOT"));
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** {@code act}: his click, use, attack or hotbar swap in every client tick while four listed stacks are double tapped. */
    static void sameTick(Session c, SameTick.Act act) throws Exception {
        MenuKit.reset(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj, true);
            forget(c);
            server(c, true, 0, 20, DIAMOND, IRON);
            // Hotbar 4 and 5 hold sticks: his use, and the two slots his swap moves between.
            give(c, DIAMOND, IRON, DIAMOND, IRON, STICK, STICK);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            if (act == SameTick.Act.ATTACK) {
                // A stand straight ahead at reach 2, so his crosshair is on it with the inventory open.
                c.server().command("kill @e[type=armor_stand,tag=droptap1222]");
                c.server().command("execute as @a at @s run tp @s ~ ~ ~ 0 0");
                c.ctx().waitTicks(3);
                c.server().command("execute as @a at @s run summon armor_stand ^ ^ ^2 {Tags:[\"droptap1222\"],NoGravity:1b,Invulnerable:1b}");
            }
            c.ctx().waitTicks(5);
            st = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            if (act == SameTick.Act.ATTACK) {
                // With a screen up vanilla handles no attack key: his swing-hit goes straight to gameMode at the start of the tick.
                TermBurst1111Cases.hook();
                TermBurst1111Cases.perTick = () -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (McCompat.screen(mc) instanceof InventoryScreen && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh) {
                        mc.gameMode.attack(mc.player, eh.getEntity());
                        McCompat.swingArm(mc.player);
                    }
                };
            }
            openInventory(c);
            c.waitUntil("the four listed stacks gone", mc -> held(mc, 0, 4) == 0, 400);
            c.ctx().waitTicks(20);
            List<JsonObject> th = drops(c);
            int refused = c.events("drop.refused").size();
            c.note(act + ": drop presses on slots " + slots(th) + ", refused " + refused + "; " + MenuKit.cadence(c));
            c.check(refused >= 1, "no drop press was refused (nothing tested)");
            c.check(th.size() == 4 + refused, "want one press per stack plus one per refusal (" + (4 + refused) + "), got " + slots(th));
            c.check(slots(th).stream().allMatch(s -> s >= 36 && s <= 39), "a drop press outside the listed stacks: " + slots(th));
            c.check(held(c, 4, 6) == 2, "one of his sticks was dropped");
            SameTick.judge(c, st, "quick drop double tap, his " + act, SameTick.Expect.SHARE);
            st = null;
        } finally {
            TermBurst1111Cases.perTick = null;
            SameTickMenu1105Cases.stop(c, st);
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[type=armor_stand,tag=droptap1222]");
            }
            server(c, false, 0, 20);
            forget(c);
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    // ---- the sorter's drop step ---------------------------------------------------------------------------------------

    private static void sorterCfg(MenuKit.Cfg cfg, int ticksBetweenMoves) {
        cfg.set(ISC, "TicksBetweenMoves", ticksBetweenMoves).set(ISC, "RandomExtraTicks", 0).set(ISC, "Instant", false)
                .set(ISC, "FetchSacks", false).set(ISC, "SellDropFirst", true).set(CFG, "Enabled", false)
                .set(CFG, "QuickDropEnabled", true);
    }

    static void sorter(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            sorterCfg(cfg, 20);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "DIAMOND"));
            forget(c);
            // A 12 tick window against Ticks Between Moves 20: a second tap that waited for the sorter's pace is refused again.
            server(c, true, 0, 12, DIAMOND);
            c.hx().give(5, EMERALD);
            c.hx().give(6, DIAMOND);
            c.hx().give(7, GOLD);
            c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
            c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(8).is(Items.NETHER_STAR)
                    && mc.player.getInventory().getItem(6).is(Items.DIAMOND), 80);
            Object layout = layout(c, "hx-droptap", Map.of(0, "EMERALD"));
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall(EXEC, "isRunning"), 800);
            c.ctx().waitTicks(10);
            List<JsonObject> th = drops(c);
            long gap = th.size() < 2 ? -1 : tick(th.get(1)) - tick(th.get(0));
            boolean diamondLeft = c.onClient(mc -> mc.player.getInventory().countItem(Items.DIAMOND)) > 0;
            c.note("sorter drop: presses on slots " + slots(th) + ", second tap " + gap + " ticks after the first, refused "
                    + c.events("drop.refused").size());
            c.check(slots(th).equals(List.of(42, 42)), "want exactly 2 drop presses, both on slot 42 (hotbar 6), got " + slots(th));
            c.check(gap >= 1 && gap <= 10, "the second tap came " + gap + " ticks after the first: it waited for Ticks Between Moves (20)");
            c.check(c.events("drop.refused").size() == 1, "want 1 refused press, got " + c.events("drop.refused").size());
            c.check(!diamondLeft, "the listed stack is still in the inventory");
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD)), "the layout was not reached");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(EXEC, "requestStop");
                Mod.call(cfgObj, "removeSellIdentity", "DIAMOND");
            });
            server(c, false, 0, 20);
            forget(c);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** {@code act}: his hotbar swap or use in every client tick while the sorter double taps four listed stacks, no screen open. */
    static void sameTickSorter(Session c, SameTick.Act act) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            sorterCfg(cfg, 2);
            list(c, cfgObj, true);
            forget(c);
            server(c, true, 0, 20, DIAMOND, IRON);
            for (int i = 0; i < 4; i++) {
                c.hx().give(9 + i, i % 2 == 0 ? DIAMOND : IRON);
            }
            c.hx().give(1, EMERALD);
            c.hx().give(4, STICK);
            c.hx().give(5, STICK);
            c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
            c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(8).is(Items.NETHER_STAR)
                    && held(mc, 9, 13) == 4 && held(mc, 4, 6) == 2, 80);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            c.ctx().waitTicks(5);
            Object layout = layout(c, "hx-droptap-same", Map.of(0, "EMERALD"));
            st = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall(EXEC, "isRunning"), 800);
            c.ctx().waitTicks(10);
            List<JsonObject> th = drops(c);
            int refused = c.events("drop.refused").size();
            c.note("sorter, his " + act + ": drop presses on slots " + slots(th) + ", refused " + refused + "; emerald in slot 0: "
                    + c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD)));
            c.check(refused >= 1, "no drop press was refused (nothing tested)");
            c.check(th.size() == 4 + refused, "want one press per stack plus one per refusal (" + (4 + refused) + "), got " + slots(th));
            c.check(held(c, 9, 13) == 0, "a listed stack is still in the inventory");
            c.check(c.onClient(mc -> mc.player.getInventory().countItem(Items.STICK)) == 2, "one of his sticks was dropped");
            SameTick.judge(c, st, "sorter double tap, his " + act, SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTickMenu1105Cases.stop(c, st);
            c.ctx().runOnClient(mc -> Mod.staticCall(EXEC, "requestStop"));
            server(c, false, 0, 20);
            forget(c);
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    // ---- Auto Sell in a Trades menu -----------------------------------------------------------------------------------

    /** Hypixel's Trades menu: with the Cookie Buff the sell hopper is in slot 49, without it a Close button. */
    private static JsonObject trades(boolean sellSlot) {
        JsonObject m = MenuKit.menu("menus.sell");
        m.addProperty("title", "Trades");
        m.addProperty("fill", false); // it has empty slots, so the client guesses a shift-clicked stack into them
        if (!sellSlot) {
            m.getAsJsonObject("slots").add("49", MenuKit.obj("{\"item\":\"minecraft:barrier\",\"name\":\"\\u00a7cClose\"}"));
        }
        return m;
    }

    private static long sellClicks(Session c) {
        return inputs(c, "QUICK_MOVE").size();
    }

    static void noSellSlot(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(cfgObj, "setScreenTitlePattern", Mod.field(CFG, "DEFAULT_SCREEN_TITLE_PATTERN"));
            });
            for (int i = 0; i < 4; i++) {
                c.hx().call("give", "slot", 9 + i, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            }
            c.waitUntil("the stacks arrived", mc -> held(mc, 9, 13) == 4, 80);
            // Without the Cookie Buff: every shift-click dropped and the menu sent again, as his wire log shows.
            c.hx().call("click.refuse", "on", true, "input", "QUICK_MOVE", "delayTicks", 1);
            long mark = LogTap.mark();
            MenuKit.show(c, trades(false));
            MenuKit.awaitScreen(c, "Trades", 100);
            c.ctx().waitTicks(80);
            long clicks = sellClicks(c);
            List<String> said = HxKit.logLines(mark, "[CHAT]", "has no sell slot");
            c.note("Close button in the sell slot: " + clicks + " shift-click(s), chat " + said);
            c.check(clicks == 0, "Auto Sell shift-clicked " + clicks + " time(s) in a Trades menu with a Close button in its sell slot");
            c.check(said.size() == 1, "want one chat line saying the menu has no sell slot, got " + said);
            c.check(held(c, 9, 13) == 4, "a stack left the inventory");
            // The same menu with its sell hopper: every stack sells.
            MenuKit.reset(c);
            c.hx().call("click.refuse", "on", false);
            MenuKit.show(c, trades(true));
            MenuKit.awaitScreen(c, "Trades", 100);
            c.waitUntil("the four stacks sold in the menu with its sell hopper", mc -> c.events("sell.sold").size() >= 4, 300);
            c.note("sell hopper in slot 49: sold " + c.events("sell.sold").size());
        } finally {
            c.hx().call("click.refuse", "on", false);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** His 12-22 log: two stacks clicked, the visit ended before the server's answer; three listed stacks never reached. */
    /**
     * 100 ms of round trip and a click every other tick: the answer to one click arrives after the next one went out. Every
     * visit must still wait for its own last answer, so no sold stack is reported as refused.
     */
    static void slowAnswers(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "MinTicks", 1).set(CFG, "MaxTicks", 1);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(cfgObj, "setScreenTitlePattern", Mod.field(CFG, "DEFAULT_SCREEN_TITLE_PATTERN"));
            });
            list(c, cfgObj, true);
            // The first answer has to be over 10 ticks away (the refused wait) for an early one to count against a later click.
            c.ctx().runOnClient(mc -> Latency.install(700));
            c.ctx().waitTicks(200); // a ping a second: the mod's median follows the new round trip
            int visits = 5;
            int sold = c.events("sell.sold").size();
            List<String> results = new ArrayList<>();
            List<String> refused = new ArrayList<>();
            for (int v = 0; v < visits; v++) {
                give(c, DIAMOND, IRON, DIAMOND);
                long mark = LogTap.mark();
                MenuKit.show(c, MenuKit.menu("menus.sell"));
                MenuKit.awaitScreen(c, "Sell", 100);
                c.waitUntil("the visit's result", mc -> !HxKit.logLines(mark, "visit result:").isEmpty(), 200);
                results.addAll(HxKit.logLines(mark, "visit result:"));
                refused.addAll(HxKit.logLines(mark, "refused - clicked"));
                c.ctx().waitTicks(10);
                MenuKit.closeClient(c);
                c.ctx().waitTicks(10);
            }
            int server = c.events("sell.sold").size() - sold;
            int ping = c.onClient(mc -> (Integer) Mod.staticCall("util.PingTracker", "automationMs"));
            c.note(visits + " visits at ping " + ping + " ms: the server sold " + server + " stacks, refused lines " + refused.size());
            c.check(server == visits * 3, "the server sold " + server + " stacks, want " + visits * 3 + " (nothing tested)");
            c.check(results.size() == visits && results.stream().allMatch(l -> l.contains("3 click(s) on 3 stack(s), 3 sold")),
                    "a visit did not report all three sold: " + results);
            c.check(refused.isEmpty(), "sold stacks reported as refused: " + refused);
        } finally {
            c.ctx().runOnClient(mc -> Latency.remove());
            c.ctx().waitTicks(20);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            list(c, cfgObj, false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void visitReport(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (skip(c)) {
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "MinTicks", 6).set(CFG, "MaxTicks", 6);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(cfgObj, "setScreenTitlePattern", Mod.field(CFG, "DEFAULT_SCREEN_TITLE_PATTERN"));
            });
            list(c, cfgObj, true);
            // The main inventory is clicked before the hotbar: two stacks of one kind first, three other listed stacks after.
            c.hx().call("give", "slot", 9, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.hx().call("give", "slot", 10, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.hx().give(0, DIAMOND);
            c.hx().give(1, IRON);
            c.hx().give(2, DIAMOND);
            c.waitUntil("the stacks arrived", mc -> held(mc, 9, 11) == 2 && held(mc, 0, 3) == 3, 80);
            // The answer (the menu sent again, nothing sold) is 60 ticks away: the client's own guess stands until then.
            c.hx().call("click.refuse", "on", true, "input", "QUICK_MOVE", "delayTicks", 60);
            long mark = LogTap.mark();
            MenuKit.show(c, trades(true));
            MenuKit.awaitScreen(c, "Trades", 100);
            c.waitUntil("two sell clicks", mc -> sellClicks(c) >= 2, 200);
            MenuKit.closeClient(c);
            c.ctx().waitTicks(10);
            long clicks = sellClicks(c);
            List<String> result = HxKit.logLines(mark, "visit result:");
            List<String> notKnown = HxKit.logLines(mark, "not known - clicked");
            List<String> notReached = HxKit.logLines(mark, "the visit ended before it was reached");
            List<String> moved = HxKit.logLines(mark, "as many as stacks were seen");
            c.note("ended after " + clicks + " clicks: " + result + "; not known " + notKnown.size() + ", not reached "
                    + notReached.size() + ", called moved " + moved.size());
            c.check(clicks == 2, "want the visit ended after 2 clicks, got " + clicks + " (nothing tested)");
            c.check(result.size() == 1 && result.get(0).contains("2 click(s) on 2 stack(s), 0 sold"), "the visit result line was " + result);
            c.check(notKnown.size() == 2, "want 2 'not known' lines for the two unanswered clicks, got " + notKnown);
            c.check(notReached.size() == 3, "want 3 'ended before it was reached' lines, got " + notReached);
            c.check(moved.isEmpty(), "a stack that was never reached is reported as a moved one: " + moved);
        } finally {
            c.hx().call("click.refuse", "on", false);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            list(c, cfgObj, false);
            MenuKit.reset(c);
            c.ctx().waitTicks(70); // the held-back answer has come by now
            InventoryCases.clearInv(c);
        }
    }
}
