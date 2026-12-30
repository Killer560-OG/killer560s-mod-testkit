package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McKeys;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Economy and item features that no case had ever made act (coverage pass covgap-economy, 2026-12-06):
 * <ul>
 *   <li>1206-menu-bzadvisor-advice: Bazaar Advisor prints its recommendation once per Bazaar menu open, nothing for
 *       another menu or while off, and "Nothing is worth buying" when nothing pays;</li>
 *   <li>1206-menu-bzadvisor-answers: every {@code /bzflip} answer sets, saves and shows in the next advice;</li>
 *   <li>1206-menu-autosell-commands: {@code /autosell} add / remove / neversell / screentitle / on / off;</li>
 *   <li>1206-menu-invsort-apply-command: {@code /invsort apply} with an unknown and a saved layout, {@code /invsort stop};</li>
 *   <li>1206-menu-bzflip-commands: {@code /bazaarflip start | stop};</li>
 *   <li>1206-menu-storagesearch-island-chest: an island chest is remembered on close, found by the search, boxed on a
 *       result click and forgotten once broken;</li>
 *   <li>1206-menu-storagesearch-open-bind: the open bind with strict modifiers.</li>
 * </ul>
 * Commands are sent as typed; none may reach the server.
 */
final class EconGaps1206Cases {

    private static final String ADV = "bazaaradvisor.BazaarAdvisorConfig";
    private static final String ASC = "autosell.AutoSellConfig";
    private static final String ISC = "invsort.InventorySorterConfig";
    private static final String EXEC = "invsort.InventorySorterExecutor";
    private static final String SSC = "storagesearch.StorageSearchConfig";
    private static final String ESP = "storagesearch.StorageSearchEsp";
    private static final String FLIP = "bazaarflip.BazaarFlipFeature";

    private EconGaps1206Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1206-menu-bzadvisor-advice", EconGaps1206Cases::advice);
        MenuSuite.test(s, "1206-menu-bzadvisor-answers", EconGaps1206Cases::answers);
        MenuSuite.test(s, "1206-menu-autosell-commands", EconGaps1206Cases::autosellCommands);
        MenuSuite.test(s, "1206-menu-invsort-apply-command", EconGaps1206Cases::invsortCommands);
        MenuSuite.test(s, "1206-menu-bzflip-commands", EconGaps1206Cases::flipCommands);
        MenuSuite.test(s, "1206-menu-storagesearch-island-chest", EconGaps1206Cases::islandChest);
        MenuSuite.test(s, "1206-menu-storagesearch-open-bind", EconGaps1206Cases::openBind);
    }

    // ---- shared -----------------------------------------------------------------------------------------------------

    private static void cmd(Session c, String command) {
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(command));
        c.ctx().waitTicks(4);
    }

    private static List<String> chat(long mark, String needle) {
        // Not the case's own notes: they quote the chat lines back into the same log.
        return LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && !l.contains("[STDOUT]") && l.contains(needle)).toList();
    }

    private static void neverReachedServer(Session c, String root) {
        c.check(c.commands().stream().noneMatch(x -> x.equals(root) || x.startsWith(root + " ")),
                "/" + root + " reached the server: " + c.commands());
    }

    /** Skyblock Only off for the case (the features here are gated by it); close to put it back. */
    private static AutoCloseable gateOff(Session c) {
        boolean was = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
        return () -> c.ctx().runOnClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", was));
    }

    /** The Flipper card's own switch on for the case (the Bazaar Advisor only runs under it); close to put it back. */
    private static AutoCloseable hubOn(Session c) {
        Object hub = c.onClient(mc -> Mod.staticCall("fliphub.FlipHubConfig", "getInstance"));
        Object was = c.onClient(mc -> Mod.field(hub, "enabled"));
        c.ctx().runOnClient(mc -> dev.testkit.gametest.hx.HxKit.setInstanceField(hub, "enabled", Boolean.TRUE));
        return () -> c.ctx().runOnClient(mc -> dev.testkit.gametest.hx.HxKit.setInstanceField(hub, "enabled", was));
    }

    private static byte[] read(Path p) throws java.io.IOException {
        return Files.exists(p) ? Files.readAllBytes(p) : null;
    }

    private static void putBack(Path p, byte[] old) throws java.io.IOException {
        if (old == null) {
            Files.deleteIfExists(p);
        } else {
            Files.write(p, old);
        }
    }

    private static JsonObject plainMenu(String title, Map<Integer, JsonObject> slots) {
        JsonObject m = FlipCroesusCases.menu(title, 3, slots, Map.of());
        m.addProperty("fill", false);
        return m;
    }

    private static void openMenu(Session c, String title, Map<Integer, JsonObject> slots) {
        MenuKit.show(c, plainMenu(title, slots));
        MenuKit.awaitScreen(c, title, 100);
        c.ctx().waitTicks(10);
    }

    // ---- Bazaar Advisor ---------------------------------------------------------------------------------------------

    private static void purse(Session c) {
        c.server().command("clear @a");
        c.ctx().waitTicks(5);
        c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ §bVillage", "", "Purse: §61,000,000", "",
                "§ewww.hypixel.net");
        c.ctx().waitTicks(10);
    }

    private static String summary(Session c) {
        return c.onClient(mc -> (String) Mod.call(Mod.cfg(ADV), "summary"));
    }

    static void advice(Session c) throws Exception {
        MenuKit.reset(c);
        LogTap.install();
        purse(c);
        Map<Integer, JsonObject> farming = Map.of(13, FlipCroesusCases.item("minecraft:wheat", "§aFarming"));
        try (AutoCloseable gate = gateOff(c); AutoCloseable hub = hubOn(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ADV, "Enabled", true);
            try (AutoCloseable market = FlipMarket.autopilot(c, cfg, FlipMarket.MAGMA)) {
                String settings = summary(c);
                long mark = LogTap.mark();
                openMenu(c, "Bazaar", farming);
                List<String> buy = chat(mark, "Buy ");
                List<String> profit = chat(mark, "Expected profit");
                c.note("Bazaar opened: " + buy + " / " + profit);
                c.check(buy.size() == 1 && buy.get(0).contains("Bazaar Advisor")
                        && buy.get(0).matches(".*Buy [\\d,]+ Lump of Magma - .*"),
                        "want one 'Buy N Lump of Magma' line, got " + buy + "; chat " + chat(mark, ""));
                c.check(profit.size() == 1 && profit.get(0).contains("Settings: " + settings),
                        "want one profit line naming the settings '" + settings + "', got " + profit);
                c.ctx().waitTicks(30);
                c.check(chat(mark, "Buy ").size() == 1, "the open menu was advised again: " + chat(mark, "Buy "));

                MenuKit.reset(c);
                openMenu(c, "Bazaar", farming);
                c.check(chat(mark, "Buy ").size() == 2, "a second Bazaar open gave " + chat(mark, "Buy ").size() + " Buy lines, want 2");

                MenuKit.reset(c);
                long other = LogTap.mark();
                openMenu(c, "Chest", farming);
                c.check(chat(other, "Bazaar Advisor").isEmpty(), "advice in a menu that is not the Bazaar: " + chat(other, "Bazaar Advisor"));

                MenuKit.reset(c);
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(ADV), "setEnabled", false));
                long off = LogTap.mark();
                openMenu(c, "Bazaar", farming);
                c.check(chat(off, "Bazaar Advisor").isEmpty(), "advice while off: " + chat(off, "Bazaar Advisor"));
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(ADV), "setEnabled", true));
                MenuKit.reset(c);
            }
            // The NPC pays less than the cheapest sell offer: nothing to recommend.
            try (AutoCloseable market = FlipMarket.autopilot(c, cfg, FlipMarket.magma(10.0))) {
                long mark = LogTap.mark();
                openMenu(c, "Bazaar", farming);
                c.note("NPC 10 against offers at 35: " + chat(mark, "Bazaar Advisor"));
                c.check(chat(mark, "Nothing is worth buying").size() == 1 && chat(mark, "Buy ").isEmpty(),
                        "want one 'Nothing is worth buying' line, got " + chat(mark, "Bazaar Advisor"));
            }
        } finally {
            MenuKit.reset(c);
            c.hx().sidebarClear();
        }
    }

    static void answers(Session c) throws Exception {
        MenuKit.reset(c);
        LogTap.install();
        purse(c);
        Path file = c.onClient(mc -> (Path) Mod.field(ADV, "CONFIG_PATH"));
        byte[] old = read(file);
        // command, getter, enum constant, the answer the chat line names
        String[][] steps = {
                {"bazaar", "getMode", "BAZAAR", "Sell on the Bazaar"}, {"npc", "getMode", "NPC", "Sell to the NPC"},
                {"percent", "getGoal", "PROFIT_PERCENT", "Best profit percentage"},
                {"total", "getGoal", "TOTAL_PROFIT", "Total profit per inventory"},
                {"order", "getBuyMethod", "BUY_ORDER", "Buy Order"}, {"insta", "getBuyMethod", "INSTA_BUY", "Insta Buy"},
                {"offer", "getSellMethod", "SELL_OFFER", "Sell Offer"},
                {"instasell", "getSellMethod", "INSTA_SELL", "Insta Sell"}};
        try (AutoCloseable gate = gateOff(c); AutoCloseable hub = hubOn(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ADV, "Enabled", true);
            try (AutoCloseable market = FlipMarket.autopilot(c, cfg, FlipMarket.MAGMA)) {
                for (String[] s : steps) {
                    long mark = LogTap.mark();
                    cmd(c, "bzflip " + s[0]);
                    String now = c.onClient(mc -> String.valueOf(Mod.call(Mod.cfg(ADV), s[1])));
                    String disk = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
                    c.check(s[2].equals(now), "/bzflip " + s[0] + " left " + s[1] + " " + now + ", want " + s[2]);
                    c.check(disk.contains("\"" + s[2] + "\""), "/bzflip " + s[0] + " did not save " + s[2] + ": " + disk);
                    c.check(chat(mark, "Set to " + s[3]).size() == 1, "/bzflip " + s[0] + " chat: " + chat(mark, "Bazaar Advisor"));
                }
                // The answers decide the advice: percent then total name different settings in the profit line.
                cmd(c, "bzflip percent");
                String percent = summary(c);
                long mark = LogTap.mark();
                openMenu(c, "Bazaar", Map.of(13, FlipCroesusCases.item("minecraft:wheat", "§aFarming")));
                c.check(chat(mark, "Settings: " + percent).size() == 1, "advice after /bzflip percent does not name '"
                        + percent + "': " + chat(mark, "Bazaar Advisor"));
                MenuKit.reset(c);
                cmd(c, "bzflip total");
                c.check(!percent.equals(summary(c)), "/bzflip total left the summary '" + percent + "'");

                long offMark = LogTap.mark();
                cmd(c, "bzflip off");
                boolean off = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ADV), "isEnabledRaw"));
                c.check(!off && chat(offMark, "Advisor OFF").size() == 1, "/bzflip off: enabled " + off + ", chat "
                        + chat(offMark, "Bazaar Advisor"));
                long hint = LogTap.mark();
                cmd(c, "bzflip npc");
                c.check(chat(hint, "The advisor is off").size() == 1, "no 'advisor is off' hint: " + chat(hint, "Bazaar Advisor"));
                long onMark = LogTap.mark();
                cmd(c, "bzflip on");
                boolean on = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ADV), "isEnabledRaw"));
                c.check(on && chat(onMark, "Advisor ON").size() == 1, "/bzflip on: enabled " + on + ", chat "
                        + chat(onMark, "Bazaar Advisor"));
                neverReachedServer(c, "bzflip");
                c.note("eight answers, off and on: each set, saved and said so; the advice named '" + percent + "'");
            }
        } finally {
            MenuKit.reset(c);
            c.hx().sidebarClear();
            putBack(file, old);
        }
    }

    // ---- Auto Sell commands -----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Collection<String> ids(Session c, String getter) {
        return c.onClient(mc -> List.copyOf((Collection<String>) Mod.call(Mod.cfg(ASC), getter)));
    }

    static void autosellCommands(Session c) throws Exception {
        MenuKit.reset(c);
        LogTap.install();
        final String a = "COV1206_SELL";
        final String n = "COV1206_NEVER";
        if (!MenuKit.cheat()) {
            cmd(c, "autosell add " + a);
            boolean listed = ids(c, "getSellIdentities").contains(a);
            c.skipLegit("legit jar: /autosell add put it on the list: " + listed);
            c.check(!listed, "the legit jar's /autosell add changed the sell list");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.field(ASC, "CONFIG_PATH"));
        byte[] old = read(file);
        String pattern = c.onClient(mc -> (String) Mod.call(Mod.cfg(ASC), "getScreenTitlePattern"));
        try (AutoCloseable gate = gateOff(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ASC, "Enabled", false);
            long mark = LogTap.mark();
            cmd(c, "autosell add " + a);
            c.check(ids(c, "getSellIdentities").contains(a) && chat(mark, "Added " + a).size() == 1,
                    "/autosell add: list " + ids(c, "getSellIdentities") + ", chat " + chat(mark, "AutoSell"));
            c.check(Files.readString(file, StandardCharsets.UTF_8).contains(a), "/autosell add did not save " + a);
            cmd(c, "autosell add " + a);
            c.check(chat(mark, "Already on the list: " + a).size() == 1, "a second add: " + chat(mark, a));

            // "held" is the identity of the item in the main hand.
            c.hx().give(0, "minecraft:emerald");
            c.waitUntil("the emerald in slot 0", mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD), 80);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            c.ctx().waitTicks(3);
            String held = c.onClient(mc -> (String) Mod.staticCall("autosell.AutoSellFeature", "identityOf",
                    new ItemStack(Items.EMERALD)));
            cmd(c, "autosell add held");
            c.check(held != null && ids(c, "getSellIdentities").contains(held), "/autosell add held (" + held
                    + "): list " + ids(c, "getSellIdentities"));
            cmd(c, "autosell remove held");
            c.check(!ids(c, "getSellIdentities").contains(held), "/autosell remove held left " + held);

            long rm = LogTap.mark();
            cmd(c, "autosell remove " + a);
            c.check(!ids(c, "getSellIdentities").contains(a) && chat(rm, "Removed " + a).size() == 1,
                    "/autosell remove: list " + ids(c, "getSellIdentities") + ", chat " + chat(rm, a));
            cmd(c, "autosell remove " + a);
            c.check(chat(rm, "Wasn't on the list: " + a).size() == 1, "a second remove: " + chat(rm, a));

            long nv = LogTap.mark();
            cmd(c, "autosell neversell add " + n);
            c.check(ids(c, "getNeverSellIdentities").contains(n) && chat(nv, "Added " + n).size() == 1,
                    "/autosell neversell add: " + ids(c, "getNeverSellIdentities") + ", chat " + chat(nv, n));
            cmd(c, "autosell neversell remove " + n);
            c.check(!ids(c, "getNeverSellIdentities").contains(n) && chat(nv, "Removed " + n).size() == 1,
                    "/autosell neversell remove: " + ids(c, "getNeverSellIdentities") + ", chat " + chat(nv, n));

            long st = LogTap.mark();
            cmd(c, "autosell screentitle ^Cov Shop$");
            String set = c.onClient(mc -> (String) Mod.call(Mod.cfg(ASC), "getScreenTitlePattern"));
            c.check("^Cov Shop$".equals(set) && chat(st, "title pattern set to").size() == 1,
                    "/autosell screentitle left '" + set + "', chat " + chat(st, "pattern"));
            cmd(c, "autosell screentitle [");
            String bad = c.onClient(mc -> (String) Mod.call(Mod.cfg(ASC), "getScreenTitlePattern"));
            c.check("^Cov Shop$".equals(bad), "a broken regex replaced the pattern with '" + bad + "'");
            c.check(chat(st, "title pattern set to").size() == 1, "a broken regex was reported as set");

            long sw = LogTap.mark();
            cmd(c, "autosell on");
            boolean on = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ASC), "isEnabledRaw"));
            cmd(c, "autosell off");
            boolean off = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(ASC), "isEnabledRaw"));
            c.check(on && !off && chat(sw, "Auto Sell ON").size() == 1 && chat(sw, "Auto Sell OFF").size() == 1,
                    "/autosell on then off: " + on + ", " + off + ", chat " + chat(sw, "Auto Sell O"));
            neverReachedServer(c, "autosell");
            c.note("add, add held (" + held + "), remove, neversell, screentitle (a broken regex refused), on, off");
        } finally {
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.cfg(ASC);
                Mod.call(cfg, "removeSellIdentity", a);
                Mod.call(cfg, "removeNeverSellIdentity", n);
                Mod.call(cfg, "setScreenTitlePattern", pattern);
            });
            putBack(file, old);
            InventoryCases.clearInv(c);
        }
    }

    // ---- /invsort apply ---------------------------------------------------------------------------------------------

    static void invsortCommands(Session c) throws Exception {
        MenuKit.reset(c);
        LogTap.install();
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            boolean root = c.onClient(mc -> {
                var d = net.fabricmc.fabric.impl.command.client.ClientCommandInternals.getActiveDispatcher();
                return d != null && d.getRoot().getChild("invsort") != null;
            });
            c.skipLegit("legit jar: /invsort registered " + root);
            c.check(!root, "the legit jar registers /invsort");
            return;
        }
        final String name = "cov-1206";
        try (AutoCloseable gate = gateOff(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ISC, "Enabled", true).set(ISC, "TicksBetweenMoves", 2).set(ISC, "RandomExtraTicks", 0);
            c.hx().give(0, "minecraft:diamond");
            c.hx().give(9, "minecraft:emerald");
            c.waitUntil("the two items", mc -> mc.player.getInventory().getItem(0).is(Items.DIAMOND)
                    && mc.player.getInventory().getItem(9).is(Items.EMERALD), 80);
            String saved = c.onClient(mc -> {
                try {
                    Map<Integer, String> want = new LinkedHashMap<>();
                    want.put(0, (String) Mod.staticCall("autoroutes.ItemIdentity", "of", new ItemStack(Items.EMERALD)));
                    want.put(9, (String) Mod.staticCall("autoroutes.ItemIdentity", "of", new ItemStack(Items.DIAMOND)));
                    Object layout = Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class)
                            .newInstance(name, want);
                    Object store = Mod.staticCall("invsort.InventoryLayoutStore", "getInstance");
                    Mod.call(store, "save", layout);
                    return String.valueOf(Mod.call(store, "exists", name));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check("true".equals(saved), "the layout " + name + " was not saved");

            int before = c.events("container.click").size();
            long mark = LogTap.mark();
            cmd(c, "invsort apply cov-1206-nope");
            c.ctx().waitTicks(10);
            boolean ran = c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning"));
            c.check(chat(mark, "No layout called").size() == 1 && !ran && c.events("container.click").size() == before,
                    "an unknown layout: chat " + chat(mark, "layout") + ", running " + ran + ", clicks "
                            + (c.events("container.click").size() - before));
            cmd(c, "invsort stop");
            c.check(chat(mark, "Nothing to stop.").size() == 1, "/invsort stop while idle: " + chat(mark, "stop"));

            cmd(c, "invsort apply " + name);
            c.waitUntil("the emerald in slot 0 and the diamond in slot 9", mc -> mc.player.getInventory().getItem(0)
                    .is(Items.EMERALD) && mc.player.getInventory().getItem(9).is(Items.DIAMOND), 200);
            c.ctx().waitTicks(10);
            int clicks = c.events("container.click").size() - before;
            c.note("/invsort apply " + name + ": " + chat(mark, "Sorting to") + ", " + clicks + " click(s) on the server");
            c.check(chat(mark, "Sorting to").size() == 1, "no 'Sorting to' line: " + chat(mark, "Sort"));
            c.check(clicks >= 1, "the server got no click from /invsort apply");
            neverReachedServer(c, "invsort");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(EXEC, "requestStop");
                Mod.call(Mod.staticCall("invsort.InventoryLayoutStore", "getInstance"), "delete", name);
            });
            InventoryCases.clearInv(c);
        }
    }

    // ---- /bazaarflip ------------------------------------------------------------------------------------------------

    static void flipCommands(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: no Bazaar Flipper");
            return;
        }
        LogTap.install();
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, BazaarFlipCustomCases.MAGMA, 128, 35.0, 50.0, 0, 10, false)) {
            long mark = LogTap.mark();
            cmd(c, "bazaarflip stop");
            c.check(chat(mark, "Not running.").size() == 1, "/bazaarflip stop while idle: " + chat(mark, "Bazaar"));
            cmd(c, "bazaarflip start");
            c.waitUntil("the flipper running after /bazaarflip start", mc -> (Boolean) Mod.staticCall(FLIP, "isRunning"), 40);
            c.check(chat(mark, "Can't start").isEmpty(), "start refused: " + chat(mark, "Can't start"));
            // Its first act is /bz for Manage Orders: the command made it trade, not just set a flag.
            c.waitUntil("its /bz on the server", mc -> c.commands().stream().anyMatch(x -> x.equals("bz") || x.startsWith("bz ")), 200);
            cmd(c, "bazaarflip stop");
            c.waitUntil("the flipper stopped after /bazaarflip stop", mc -> !(Boolean) Mod.staticCall(FLIP, "isRunning"), 200);
            neverReachedServer(c, "bazaarflip");
            c.note("/bazaarflip start ran it (it sent " + c.commands() + "), /bazaarflip stop ended it");
        }
    }

    // ---- Storage Item Search: island chests -------------------------------------------------------------------------

    private static List<?> chestEntries(Session c, String query) {
        return c.onClient(mc -> {
            Object index = Mod.staticCall("storagesearch.StorageSearchIndex", "build", false);
            List<?> found = (List<?>) Mod.call(index, "filter", query, false, false);
            return found.stream().filter(e -> "ISLAND_CHEST".equals(String.valueOf(Mod.call(e, "type")))).toList();
        });
    }

    static void islandChest(Session c) throws Exception {
        MenuKit.reset(c);
        LogTap.install();
        double[] was = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                mc.player.getYRot(), mc.player.getXRot()});
        int bx = (int) Math.floor(was[0]);
        int by = (int) Math.floor(was[1]);
        int bz = (int) Math.floor(was[2]);
        BlockPos chest = new BlockPos(bx, by, bz + 2);
        BlockPos unopened = new BlockPos(bx + 3, by, bz + 2);
        String item = "§aCov Emerald 1206";
        try (AutoCloseable gate = gateOff(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(SSC, "Enabled", true).set(SSC, "SearchChests", true).set(SSC, "ChestEsp", true)
                    .set(SSC, "OpenOnClick", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.staticCall("storagesearch.IslandChestCache", "getInstance"), "clear");
                Mod.staticCall(ESP, "clear");
            });
            c.server().command("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
            c.server().command("setblock " + unopened.getX() + " " + unopened.getY() + " " + unopened.getZ() + " minecraft:barrel");
            c.waitUntil("the chest and the barrel on the client", mc -> mc.level.getBlockState(chest).is(Blocks.CHEST)
                    && mc.level.getBlockState(unopened).is(Blocks.BARREL), 100);
            c.hx().call("dungeon.tp", "x", bx + 0.5, "y", was[1], "z", bz + 0.5, "yaw", 0f, "pitch", 30f);
            c.waitUntil("the crosshair on the chest", mc -> mc.hitResult instanceof BlockHitResult h
                    && h.getBlockPos().equals(chest), 100);
            c.ctx().waitTicks(3);
            c.check(chestEntries(c, "cov emerald 1206").isEmpty(), "the search knew the chest before it was opened");

            // Hypixel never says which block a container belongs to: the one looked at when it opens is it.
            openMenu(c, "Chest", Map.of(4, FlipCroesusCases.item("minecraft:emerald", item)));
            MenuKit.reset(c);
            c.ctx().waitTicks(5);
            int cached = c.onClient(mc -> (Integer) Mod.call(Mod.staticCall("storagesearch.IslandChestCache", "getInstance"), "size"));
            List<?> found = chestEntries(c, "cov emerald 1206");
            c.note("after closing the chest: cache " + cached + ", search results " + found.size());
            c.check(cached == 1, "the chest cache holds " + cached + " chests, want 1");
            c.check(found.size() == 1, "the search found " + found.size() + " island chest entries for the emerald, want 1");
            if (found.size() != 1) {
                return;
            }
            Object entry = found.get(0);
            Object pos = c.onClient(mc -> Mod.call(entry, "chestPos"));
            String where = c.onClient(mc -> (String) Mod.call(entry, "location"));
            c.check(chest.equals(pos), "the entry is at " + pos + ", want " + chest);
            c.check(where.contains(chest.getX() + ", " + chest.getY() + ", " + chest.getZ()), "location '" + where + "'");
            int[] counts = c.onClient(mc -> {
                Object index = Mod.staticCall("storagesearch.StorageSearchIndex", "build", false);
                return new int[]{(Integer) Mod.call(index, "knownChests"), (Integer) Mod.call(index, "unopenedChests")};
            });
            c.check(counts[0] == 1 && counts[1] >= 1, "known " + counts[0] + " (want 1), unopened " + counts[1]
                    + " (want the barrel at least)");

            // A click on the result boxes the chest in the world.
            long mark = LogTap.mark();
            c.ctx().runOnClient(mc -> Mod.staticCall("storagesearch.StorageSearchFeature", "onResultClicked", entry, found));
            c.ctx().waitTicks(3);
            List<?> targets = c.onClient(mc -> List.copyOf((List<?>) Mod.field(ESP, "TARGETS")));
            boolean boxed = c.onClient(mc -> targets.stream().anyMatch(t -> chest.equals(Mod.call(t, "pos"))));
            c.note("result click: " + chat(mark, "Chest marked at") + ", boxes " + targets.size());
            c.check(boxed && targets.size() == 1, "the chest is not boxed: " + targets);
            c.check(chat(mark, "Chest marked at " + chest.getX() + ", " + chest.getY() + ", " + chest.getZ()).size() == 1,
                    "no 'Chest marked at' line: " + chat(mark, "Chest"));

            // A broken chest is forgotten, or the box would mark air.
            c.server().command("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:air");
            c.waitUntil("the chest gone on the client", mc -> mc.level.getBlockState(chest).isAir(), 100);
            c.ctx().waitTicks(3);
            c.check(chestEntries(c, "cov emerald 1206").isEmpty(), "the broken chest is still in the search");
            int left = c.onClient(mc -> (Integer) Mod.call(Mod.staticCall("storagesearch.IslandChestCache", "getInstance"), "size"));
            c.check(left == 0, "the broken chest is still cached (" + left + ")");
        } finally {
            MenuKit.reset(c);
            c.server().command("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:air");
            c.server().command("setblock " + unopened.getX() + " " + unopened.getY() + " " + unopened.getZ() + " minecraft:air");
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.staticCall("storagesearch.IslandChestCache", "getInstance"), "clear");
                Mod.staticCall(ESP, "clear");
            });
            c.hx().call("dungeon.tp", "x", was[0], "y", was[1], "z", was[2], "yaw", (float) was[3], "pitch", (float) was[4]);
            c.ctx().waitTicks(10);
        }
    }

    // ---- Storage Item Search: open bind -----------------------------------------------------------------------------

    private static boolean searchOpen(Session c) {
        return c.onClient(mc -> {
            Object s = dev.testkit.compat.McCompat.screen(mc);
            return s != null && s.getClass().getName().endsWith("storagesearch.StorageSearchScreen");
        });
    }

    private static void closeScreen(Session c) {
        c.ctx().runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
        c.ctx().waitTicks(4);
    }

    /** Holds {@code mod} (0 for none) and taps {@code key}; returns whether the search screen opened. */
    private static boolean tap(Session c, int mod, int key) {
        if (mod != 0) {
            c.ctx().getInput().holdKey(McKeys.nat(mod));
            c.ctx().waitTicks(2);
        }
        c.ctx().getInput().holdKey(McKeys.nat(key));
        c.ctx().waitTicks(4);
        c.ctx().getInput().releaseKey(McKeys.nat(key));
        if (mod != 0) {
            c.ctx().getInput().releaseKey(McKeys.nat(mod));
        }
        c.ctx().waitTicks(4);
        boolean open = searchOpen(c);
        closeScreen(c);
        return open;
    }

    static void openBind(Session c) throws Exception {
        MenuKit.reset(c);
        final int ctrl = 341;
        final int g = 71;
        final int h = 72;
        String bindCls = "storagesearch.StorageSearchBind";
        List<Object> old = c.onClient(mc -> List.copyOf((List<?>) Mod.call(Mod.cfg(SSC), "getBinds")));
        try (AutoCloseable gate = gateOff(c); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(SSC, "Enabled", true);
            c.ctx().runOnClient(mc -> {
                try {
                    @SuppressWarnings("unchecked")
                    List<Object> binds = (List<Object>) Mod.call(Mod.cfg(SSC), "getBinds");
                    var make = Mod.cls(bindCls).getConstructor(int.class, int.class);
                    binds.clear();
                    binds.add(make.newInstance(1, g)); // Ctrl+G
                    binds.add(make.newInstance(0, h)); // plain H
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.ctx().waitTicks(3);
            boolean plainG = tap(c, 0, g);
            boolean ctrlG = tap(c, ctrl, g);
            boolean ctrlH = tap(c, ctrl, h);
            boolean plainH = tap(c, 0, h);
            c.note("binds Ctrl+G and H: G " + plainG + ", Ctrl+G " + ctrlG + ", Ctrl+H " + ctrlH + ", H " + plainH);
            c.check(ctrlG, "Ctrl+G did not open Storage Item Search");
            c.check(plainH, "H did not open Storage Item Search");
            c.check(!plainG, "G alone opened it (the bind is Ctrl+G)");
            c.check(!ctrlH, "Ctrl+H opened it (the bind is a plain H)");

            // Off: the bind does nothing.
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(SSC), "setEnabled", false));
            c.ctx().waitTicks(3);
            boolean offH = tap(c, 0, h);
            c.check(!offH, "H opened the search while Storage Item Search is off");
        } finally {
            closeScreen(c);
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Object> binds = (List<Object>) Mod.call(Mod.cfg(SSC), "getBinds");
                binds.clear();
                binds.addAll(old);
            });
        }
    }
}
