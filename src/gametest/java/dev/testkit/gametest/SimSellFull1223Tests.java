package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1223-sim-sellfull (mod ac-autosell-full-1223): Dungeons Autopilot with Sell When Nearly Full ON (Free Slots Left 2) and
 * Auto Sell's own switch OFF, on SimEntranceExit1126Tests' seeded floor. Every mob room but one is marked cleared and up
 * to three rooms have a one-node route that waits for one secret, an item secret lying where it stands. {@code /trades} is answered
 * by a Trades menu on the sim's server that sells what is shift-clicked.
 * <ol>
 *   <li>Green room, two slots free, six stacks of the sell list: sold before the run starts.</li>
 *   <li>On the way to the first room he is back at two free slots: that secret is picked up, and once its route is over the
 *       six stacks are sold before the next trip.</li>
 *   <li>On the way to the second room two more stacks come in (the sim takes a collected secret back out of the inventory):
 *       the second secret is still picked up, for there is room.</li>
 * </ol>
 * As that second trip begins he is asked three times in one tick whether he may sell: not with the Blood Rush owing the
 * Blood door, not in the middle of Water Board (its chest left for later), and else yes.
 * <p>
 * Last, he stops: with that one mob room still to clear he may sell, and once it is cleared too (the full clear is done) a
 * decision begins no sale.
 * <p>
 * Only stacks of the sell list leave him (one is on the never-sell list too), no menu stays open and nothing is said. A jar
 * without the feature sells nothing, stands at the second item with 36 of 36 slots full and never gets it: FAIL.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimSellFull1223Tests implements FabricClientGameTest {

    private static final String CASE = "1223-sim-sellfull";
    private static final String SELL = "autosecret.SellWhenFull";
    private static final String PILOT = "autosecret.DungeonsAutopilot";
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "autosecret.AutoSecretConfig";
    private static final String AUTO_SELL = "autosell.AutoSellConfig";
    private static final String AR_CONFIG = "autoroutes.AutoRoutesConfig";
    private static final String EXECUTOR = "autoroutes.RouteExecutor";
    private static final String WATER = "autopuzzles.AutoWater";
    private static final String ITEMS = "roomsim.SimSecretItems";
    private static final String COMMANDS = "util.ServerCommands";
    private static final String TO_SELL = "ENCHANTED_DIAMOND";
    private static final String KEEP = "EMERALD";
    private static final int STACKS = 6;
    private static final int GREEN_TICKS = 400;
    private static final int START_TICKS = 20 * 60;
    private static final int RUN_TICKS = 20 * 150;
    /** From standing in the second room to calling its secret missed: past the route's own 10 s stall. */
    private static final int ROOM_TICKS = 20 * 13;
    private static final Pattern TARGET = Pattern.compile("\\[AutoSecret] target (.+?): \\d+ unfound");
    private static final Pattern SALE = Pattern.compile("\\[SellWhenFull] \\d+ stack\\(s\\) sold in \\d+ tick\\(s\\).*");

    /** The one mob room left uncleared, so the full clear is not finished while the run is played. */
    private static String uncleared;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) {
            finish(null, "legit jar: Dungeons Autopilot is cheat-only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        try {
            run(ctx, problems, notes);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            problems.add("threw " + t);
        }
        finish(problems.isEmpty() ? null : String.join("; ", problems), String.join("; ", notes));
    }

    private static void run(ClientGameTestContext ctx, List<String> problems, List<String> notes) {
        List<String> sold = Collections.synchronizedList(new ArrayList<>());
        int distance = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean score = ctx.computeOnClient(mc -> (Boolean) Mod.get("scorecalc.ScoreCalculatorConfig", "isEnabled"));
        Object commands = ctx.computeOnClient(mc -> Mod.field(COMMANDS, "localServer"));
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            config();
            answerTrades(commands, sold);
        });
        try {
            if (SimEntranceExit1126Tests.stage(ctx, SimEntranceExit1126Tests.SEED + 1, problems) != null) {
                floor(ctx, sold, problems, notes);
            }
        } finally {
            ctx.runOnClient(mc -> {
                Mod.staticCall(PILOT, "setOn", false);
                if ((Boolean) Mod.staticCall(AS, "isRunning")) {
                    Mod.staticCall(AS, "stop", "test over", true);
                }
                Mod.setField(COMMANDS, "localServer", commands);
                Mod.setField(EXECUTOR, "itemSecretsForTest", null);
                sellWhenFull(false);
                Object lists = Mod.cfg(AUTO_SELL);
                Mod.call(lists, "removeSellIdentity", TO_SELL);
                Mod.call(lists, "removeSellIdentity", KEEP);
                Mod.call(lists, "removeNeverSellIdentity", KEEP);
                Mod.set("scorecalc.ScoreCalculatorConfig", "setEnabled", score);
                mc.options.renderDistance().set(distance);
            });
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            SimEntranceExit1126Tests.leave(ctx);
        }
    }

    private static void config() {
        Mod.set("autopuzzles.AutoPuzzlesConfig", "setAutoPuzzlesMasterEnabled", false);
        Mod.set("livemap.LiveMapConfig", "setEnabled", true);
        Mod.set("livemap.LiveMapConfig", "setInteractiveMapEnabled", true);
        Mod.set("scorecalc.ScoreCalculatorConfig", "setEnabled", true);
        Mod.set("autoclear.AutoClearConfig", "setEnabled", false);
        Mod.set(AR_CONFIG, "setEnabled", true);
        Mod.set(AR_CONFIG, "setLegitMode", false);
        Mod.set(AR_CONFIG, "setStartFromStartNodeOnly", true);
        Mod.set(AR_CONFIG, "setHeight", 1.0f);
        Mod.set(AS_CONFIG, "setChatFeedback", true);
        Mod.set(AS_CONFIG, "setRouteStallSeconds", 10);
        Mod.set(AS_CONFIG, "setInstaClear", false);
        Mod.set(AS_CONFIG, "setDoPuzzles", false);
        Mod.set(AS_CONFIG, "setBloodRush", Mod.enumValue(AS_CONFIG + "$BloodRush", "NONE"));
        Mod.set(AS_CONFIG, "setRunMode", Mod.enumValue(AS_CONFIG + "$RunMode", "PARTY"));
        sellWhenFull(true);
        Mod.set(AUTO_SELL, "setEnabled", false);
        Object lists = Mod.cfg(AUTO_SELL);
        Mod.call(lists, "setScreenTitlePattern", Mod.field(AUTO_SELL, "DEFAULT_SCREEN_TITLE_PATTERN"));
        Mod.call(lists, "addSellIdentity", TO_SELL);
        Mod.call(lists, "addSellIdentity", KEEP);
        Mod.call(lists, "addNeverSellIdentity", KEEP);
    }

    /** A jar without the feature still plays the whole run, so its failure is the secret it misses. */
    private static void sellWhenFull(boolean on) {
        if (Mod.has(SELL)) {
            Mod.set(AS_CONFIG, "setSellWhenFull", on);
            Mod.set(AS_CONFIG, "setSellFreeSlots", 2);
        }
    }

    // ---- the run -------------------------------------------------------------------------------------------------------

    private static void floor(ClientGameTestContext ctx, List<String> sold, List<String> problems, List<String> notes) {
        Map<String, BlockPos> items = rooms(ctx);
        println("rooms with a route and an item secret: " + items);
        if (items.size() < 2) {
            problems.add("setup: only " + items.size() + " room(s) of this floor can have a route: "
                    + SimAutoSecretTests.describe(ctx.computeOnClient(SimAutoSecretTests::readRooms)));
            return;
        }

        // ---- green room: the countdown held
        ctx.runOnClient(mc -> SimEntranceExit1126Tests.setTicksLeft(20 * 120));
        fill(ctx);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> Mod.staticCall(PILOT, "setOn", true));
        boolean feature = ctx.computeOnClient(mc -> Mod.has(SELL));
        for (int t = 0; t < (feature ? GREEN_TICKS : 100) && (sold.size() < STACKS || menuOpen(ctx)); t++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(10);
        boolean started = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "isRunning"));
        notes.add("green room: " + sales(mark) + ", " + free(ctx) + " slot(s) free, run " + (started ? "started" : "not started"));
        if (started) {
            problems.add("setup: the held countdown ran out");
            return;
        }
        if (sold.size() != STACKS || free(ctx) != STACKS + 2) {
            problems.add("green room: sold " + sold + " with two free slots and " + STACKS + " stacks of the sell list on him");
        }
        sold.clear();

        // ---- the run
        mark = LogTap.mark();
        ctx.runOnClient(mc -> SimEntranceExit1126Tests.setTicksLeft(1));
        for (int t = 0; t < START_TICKS && !running(ctx); t++) {
            ctx.waitTicks(1);
        }
        String first = null;
        String second = null;
        int firstOver = -1;
        int secondAt = -1;
        int secondHere = -1;
        int soldBefore = -1;
        int full = -1;
        boolean secondOver = false;
        int seen = 0;
        int t = 0;
        for (; t < RUN_TICKS && !(secondOver && item(ctx, items.get(second)).equals("picked up"))
                && (secondHere < 0 || t - secondHere < ROOM_TICKS) && running(ctx); t++) {
            ctx.waitTicks(1);
            List<String> lines = LogTap.since(mark);
            for (; seen < lines.size(); seen++) {
                String l = lines.get(seen);
                Matcher m = TARGET.matcher(l);
                if (m.find() && !m.group(1).equals(first)) {
                    if (first == null) {
                        first = m.group(1);
                        fill(ctx);
                    } else if (second == null) {
                        second = m.group(1);
                        secondAt = t;
                        soldBefore = sold.size();
                        gates(ctx, problems, notes);
                        twoMore(ctx);
                        full = free(ctx);
                    }
                }
                firstOver = firstOver < 0 && first != null && l.contains("[AutoSecret] route " + first + " finished") ? t : firstOver;
                secondHere = secondHere < 0 && second != null && l.contains("[AutoSecret] route " + second + " started") ? t : secondHere;
                secondOver |= items.containsKey(second) && l.contains("[AutoSecret] route " + second + " finished");
            }
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[Autopilot]") || l.contains("[SellWhenFull]") || l.contains("[AutoSell]")) {
                println("  " + (l.length() > 260 ? l.substring(0, 260) + "..." : l));
            }
        }
        if (first == null || !items.containsKey(first)) {
            problems.add("setup: no trip to a room with a route (" + first + ")");
            return;
        }
        String got = item(ctx, items.get(first));
        notes.add(first + ": item secret " + got + ", route over at tick " + firstOver);
        if (!got.equals("picked up") || firstOver < 0) {
            problems.add("setup: the first room's secret (two free slots) was " + got + ", its route "
                    + (firstOver < 0 ? "not finished" : "finished"));
        }
        if (second == null || !items.containsKey(second)) {
            problems.add("it never went on to a second room (" + second + ") after " + first);
            return;
        }
        got = item(ctx, items.get(second));
        notes.add(second + ": " + sales(mark) + ", the trip there began " + (secondAt - firstOver) + " tick(s) after that route, "
                + full + " slot(s) free once two more stacks came in, item secret " + got);
        if (soldBefore != STACKS) {
            problems.add("two free slots after " + first + " and " + soldBefore + " stack(s) sold before the next trip, want " + STACKS);
        }
        if (!got.equals("picked up")) {
            problems.add("the next secret (" + second + ") was not picked up: its item is " + got + " with " + free(ctx)
                    + " slot(s) free");
        } else if (!secondOver) {
            problems.add("the route in " + second + " did not go on after its secret");
        }
        if (!sold.stream().allMatch(TO_SELL::equals)) {
            problems.add("it sold something off the sell list: " + sold);
        }
        String left = ctx.computeOnClient(mc -> {
            Inventory inv = mc.player.getInventory();
            return inv.countItem(Items.EMERALD) + " emerald, " + inv.countItem(Items.STICK) + " sticks, " + inv.countItem(Items.BONE)
                    + " bones, menu " + (McCompat.screen(mc) == null ? "closed" : "open");
        });
        if (!left.equals("1 emerald, 24 sticks, 2 bones, menu closed")) {
            problems.add("he should keep all but the sold stacks, with no menu left open: " + left);
        }
        List<String> said = LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]")
                && (l.contains("Nothing sold") || l.contains("[Auto Sell]"))).toList();
        if (!said.isEmpty()) {
            problems.add("a sale is not said in chat: " + said);
        }
        List<String> errors = LogTap.modErrorsSince(mark);
        if (!errors.isEmpty()) {
            problems.add("mod errors: " + errors);
        }
        fullClear(ctx, problems, notes);
    }

    /** Both sides of the full clear, two free slots and the sell list on him: only the last room's clear differs. */
    private static void fullClear(ClientGameTestContext ctx, List<String> problems, List<String> notes) {
        if (!Mod.has(SELL)) {
            return;
        }
        ctx.runOnClient(mc -> {
            Mod.staticCall(PILOT, "setOn", false);
            if ((Boolean) Mod.staticCall(AS, "isRunning")) {
                Mod.staticCall(AS, "stop", "full clear check", true);
            }
        });
        ctx.waitTicks(120);
        fill(ctx);
        boolean before = ctx.computeOnClient(mc -> stepSells(mc));
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimRoomState", "markCleared", uncleared));
        ctx.waitTicks(40);
        boolean after = ctx.computeOnClient(mc -> stepSells(mc));
        notes.add("full clear (" + uncleared + "): a step sells before it " + before + ", after it " + after);
        if (uncleared == null || !before || after) {
            problems.add("selling must go on until the full clear is finished and no longer: before " + before + ", after "
                    + after + " (left uncleared: " + uncleared + ")");
        }
    }

    /** Whether a decision between two steps waits for a sale; it is called off at once. */
    private static boolean stepSells(Minecraft mc) {
        boolean held = (Boolean) Mod.staticCall(SELL, "holdsStep", mc, false);
        Mod.staticCall(SELL, "cancel", "test");
        return held;
    }

    /** All in one tick, so only what is asked differs: a sale may begin here, but not in the rush nor at Water Board. */
    private static void gates(ClientGameTestContext ctx, List<String> problems, List<String> notes) {
        String got = ctx.computeOnClient(mc -> {
            if (!Mod.has(SELL)) {
                return null;
            }
            Mod.set(AS_CONFIG, "setBloodRush", Mod.enumValue(AS_CONFIG + "$BloodRush", "DOOR"));
            boolean owed = (Boolean) Mod.staticCall(AS, "rushFirst", Mod.staticCall("livemap.DungeonLayout", "capture"));
            boolean rush = maySell();
            Mod.set(AS_CONFIG, "setBloodRush", Mod.enumValue(AS_CONFIG + "$BloodRush", "NONE"));
            Object target = Mod.field(AS, "target");
            Mod.setField(AS, "target", "Water Board");
            Mod.setField(WATER, "chestLeft", mc.player.blockPosition());
            boolean water = maySell();
            Mod.setField(WATER, "chestLeft", null);
            Mod.setField(AS, "target", target);
            return "rush owed " + owed + ", sells in it " + rush + ", at Water Board " + water + ", else " + maySell();
        });
        if (got != null) {
            notes.add(got);
            if (!got.equals("rush owed true, sells in it false, at Water Board false, else true")) {
                problems.add("when it may sell: " + got);
            }
        }
    }

    /** Whether a sale begins this moment; it is called off at once. */
    private static boolean maySell() {
        boolean began = (Boolean) Mod.staticCall(SELL, "testSellHere");
        Mod.staticCall(SELL, "cancel", "test");
        return began;
    }

    /** Marks every mob room cleared and gives up to three secret rooms a route: {room, where its item secret lies}. */
    private static Map<String, BlockPos> rooms(ClientGameTestContext ctx) {
        List<SimAutoSecretTests.Room> all = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        Map<String, BlockPos> items = new HashMap<>();
        for (SimAutoSecretTests.Room r : all) {
            if (routes.size() == 3 || !r.reachable() || r.unfound() <= 0 || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type()) || r.name().equals("Unknown")
                    || r.name().equals(preBlood)) {
                continue;
            }
            JsonObject route = SimAutoSecretTests.routeFor(ctx, r);
            if (route == null) {
                continue;
            }
            JsonObject node = route.getAsJsonArray("nodes").get(0).getAsJsonObject();
            node.addProperty("awaitEnabled", true);
            node.addProperty("await", "SECRET");
            node.addProperty("amount", 1);
            routes.put(r.name(), route);
            items.put(r.name(), ctx.computeOnClient(mc -> {
                BlockPos center = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", r.mainTile());
                return ((BlockPos) Mod.staticCall("livemap.autoclear.TeleportUtils", "etherwarpableInTile", center,
                        Vec3.atCenterOf(center))).above();
            }));
        }
        SimAutoSecretTests.writeRoutes(ctx, routes);
        onServer(ctx, sp -> items.values().forEach(at -> Mod.staticCall(ITEMS, "register", at)));
        ctx.runOnClient(mc -> {
            // As if the room database knew these item secrets: a route's wait gives each its ticks to appear.
            Mod.setField(EXECUTOR, "itemSecretsForTest", List.copyOf(items.values()));
            uncleared = null;
            Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
            for (SimAutoSecretTests.Room r : all) {
                if (!(Boolean) Mod.staticCall("autoclear.AutoClearFeature", "isMobRoom", layout, r.id())) {
                    continue;
                }
                if (uncleared == null && !items.containsKey(r.name()) && !r.name().equals("Unknown")
                        && !List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE", "FAIRY").contains(r.type())) {
                    uncleared = r.name();
                } else {
                    Mod.staticCall("roomsim.SimRoomState", "markCleared", r.name());
                }
            }
        });
        return items;
    }

    private static boolean running(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "isRunning"));
    }

    private static boolean menuOpen(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> McCompat.screen(mc) != null);
    }

    private static List<String> sales(long mark) {
        return LogTap.since(mark).stream().map(SALE::matcher).filter(Matcher::find).map(Matcher::group).toList();
    }

    /** What became of the item secret lying at {@code at}. */
    private static String item(ClientGameTestContext ctx, BlockPos at) {
        return ctx.computeOnClient(mc -> ((Map<?, ?>) Mod.field(ITEMS, "PENDING")).containsKey(at) ? "not reached"
                : ((Map<?, ?>) Mod.field(ITEMS, "LIVE")).containsValue(at) ? "still lying there" : "picked up");
    }

    // ---- his inventory and the Trades menu -----------------------------------------------------------------------------

    /** Everything but slots 0 and 1 (his weapons): the never-sell stack, the stacks to sell, 24 sticks, and two slots free. */
    private static void fill(ClientGameTestContext ctx) {
        onServer(ctx, sp -> {
            for (int i = 2, n = 0; i < 36; i++) {
                ItemStack s = i == 8 ? new ItemStack(Items.NETHER_STAR) : n == 0 ? item(Items.EMERALD, KEEP, 1)
                        : n <= STACKS ? item(Items.DIAMOND, TO_SELL, 16) : i < 34 ? new ItemStack(Items.STICK) : ItemStack.EMPTY;
                sp.getInventory().setItem(i, s);
                n += i == 8 ? 0 : 1;
            }
        });
        for (int i = 0; i < 40 && free(ctx) != 2; i++) {
            ctx.waitTicks(1);
        }
    }

    /** Two more stacks into the first free slots. */
    private static void twoMore(ClientGameTestContext ctx) {
        int before = free(ctx);
        onServer(ctx, sp -> {
            Inventory inv = sp.getInventory();
            for (int i = 0, n = 0; i < 36 && n < 2; i++) {
                if (inv.getItem(i).isEmpty()) {
                    inv.setItem(i, new ItemStack(Items.BONE));
                    n++;
                }
            }
        });
        for (int i = 0; i < 40 && free(ctx) != before - 2; i++) {
            ctx.waitTicks(1);
        }
    }

    private static ItemStack item(Item item, String id, int count) {
        ItemStack s = new ItemStack(item, count);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    private static int free(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                n += mc.player.getInventory().getItem(i).isEmpty() ? 1 : 0;
            }
            return n;
        });
    }

    private static void onServer(ClientGameTestContext ctx, Consumer<ServerPlayer> edit) {
        AtomicReference<String> done = new AtomicReference<>();
        ctx.runOnClient(mc -> onServer(mc, sp -> {
            try {
                edit.accept(sp);
                done.set("");
            } catch (Throwable t) {
                done.set(t.toString());
            }
        }));
        ctx.waitFor(mc -> done.get() != null, 200);
        if (!done.get().isEmpty()) {
            throw new AssertionError(done.get());
        }
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> edit) {
        var server = mc.getSingleplayerServer();
        UUID uuid = mc.player.getUUID();
        server.execute(() -> edit.accept(server.getPlayerList().getPlayer(uuid)));
    }

    /** {@code /trades} opens the menu; every other command goes where it went before. */
    @SuppressWarnings("unchecked")
    private static void answerTrades(Object before, List<String> sold) {
        Predicate<String> answer = command -> {
            if (!command.equals("trades")) {
                return ((Predicate<String>) before).test(command);
            }
            onServer(Minecraft.getInstance(), sp -> sp.openMenu(new SimpleMenuProvider(
                    (id, inv, p) -> new Trades(id, inv, sold), Component.literal("Trades"))));
            return true;
        };
        Mod.setField(COMMANDS, "localServer", answer);
    }

    /** Hypixel's Trades menu: a shift-click on a stack of his sells it, any other click does nothing. */
    private static final class Trades extends ChestMenu {
        private final List<String> sold;

        private Trades(int id, Inventory inv, List<String> sold) {
            super(MenuType.GENERIC_9x6, id, inv, sellItem(), 6);
            this.sold = sold;
        }

        private static SimpleContainer sellItem() {
            SimpleContainer box = new SimpleContainer(54);
            ItemStack hopper = new ItemStack(Items.HOPPER);
            hopper.set(DataComponents.CUSTOM_NAME, Component.literal("\u00a7aSell Item"));
            box.setItem(49, hopper);
            return box;
        }

        @Override
        public void clicked(int slot, int button, ContainerInput input, Player player) {
            if (input == ContainerInput.QUICK_MOVE && slot >= 54 && slot < slots.size() && slots.get(slot).hasItem()) {
                ItemStack s = slots.get(slot).getItem();
                sold.add(String.valueOf(Mod.staticCall("autosell.AutoSellFeature", "identityOf", s)));
                slots.get(slot).set(ItemStack.EMPTY);
            }
        }
    }

    private static void finish(String failure, String detail) {
        boolean pass = failure == null;
        String text = pass ? detail : failure + " | " + detail;
        println((pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(CASE);
        Report.caseFinished(CASE, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(CASE);
    }

    private static void println(String s) {
        System.out.println("[" + CASE + "] " + s);
    }
}
