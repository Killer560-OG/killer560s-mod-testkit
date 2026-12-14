package dev.testkit.gametest.logic;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1205-core-only-boot (mod modsplit-build-1205): a jar the mod's assembler built from the core module alone
 * (mod build {@code -Pmodules=core}) boots to the title screen: the jar really has no feature class, its
 * fabric.mod.json lists only mixin configs it carries, and the log shows the mod's start with no missing class and no
 * mixin failure. SKIP on every jar that carries the legacy module, so a normal run shows a SKIP row.
 * 1206-libdungeon-only-boot (mod libdungeon-1206): the same for core plus the dungeon library ({@code -Pmodules=lib-dungeon}),
 * whose room and boss questions then answer with nothing known.
 * 1206-libitems-only-boot (mod libitems-1206): the same with the item library added ({@code -Pmodules=lib-items}).
 * 1206-libsocial-only-boot (mod libsocial-1206): the same with the social library added ({@code -Pmodules=lib-social}).
 * 1206-libscanner-only-boot (mod libscanner-1206): the {@code -Pmodules=lib-dungeon} jar carries the room scanner without the
 * map's drawing, and the scanner works alone: a floor loaded as text is grouped into its rooms, with no scan consumer.
 * 1206-libmovement-only-boot (mod libmovement-1206): core, the dungeon library and the movement library
 * ({@code -Pmodules=lib-movement}) boot with none of the features that drive it, and its hooks answer with nothing running.
 * 1206-libmarket-only-boot (mod libmarket-1206): the market library ({@code -Pmodules=lib-market}) boots with the AH,
 * Bazaar, Croesus, scoreboard and Profile Viewer features left out, and its hooks give their neutral answers.
 * Since ms1210-forcecosmetics every picked jar also carries Player Cosmetics and what it requires ({@link #FORCED}).
 */
final class CoreOnlyBootCases {

    static final String NAME = "1205-core-only-boot";
    static final String LIB_NAME = "1206-libdungeon-only-boot";
    static final String ITEMS_NAME = "1206-libitems-only-boot";
    static final String SOCIAL_NAME = "1206-libsocial-only-boot";
    static final String SCANNER_NAME = "1206-libscanner-only-boot";
    static final String MOVE_NAME = "1206-libmovement-only-boot";
    static final String MARKET_NAME = "1206-libmarket-only-boot";
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560",
            "MixinApplyError", "InvalidMixinException", "Mixin apply failed", "Could not execute entrypoint");

    private static final List<String> FORCED = List.of("cosmetics", "helditem", "lib-dungeon", "lib-items", "lib-social");

    private CoreOnlyBootCases() {
    }

    static void run(ClientGameTestContext ctx) {
        one(ctx, NAME, "core", "[core]");
        one(ctx, LIB_NAME, "lib-dungeon", "[core, lib-dungeon]");
        one(ctx, ITEMS_NAME, "lib-items", "[core, lib-dungeon, lib-items]");
        one(ctx, SOCIAL_NAME, "lib-social", "[core, lib-dungeon, lib-items, lib-social]");
        one(ctx, SCANNER_NAME, "lib-dungeon", "[core, lib-dungeon]");
        one(ctx, MOVE_NAME, "lib-movement", "[core, lib-dungeon, lib-items, lib-movement]");
        one(ctx, MARKET_NAME, "lib-market", "[core, lib-dungeon, lib-items, lib-social, lib-market]");
    }

    private static void one(ClientGameTestContext ctx, String name, String flag, String modules) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack") || (Boolean) Mod.staticCall("modules.Modules", "full")
                || !expected(modules).equals(installedModules())) {
            Scenario.skipped(name, "needs a jar assembled from " + modules + " alone (mod build -Pmodules=" + flag + ")");
            return;
        }
        if (name.equals(SCANNER_NAME) && FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow()
                .findPath("com/killer560/hub/livemap/LiveMapFeature.class").isEmpty()) {
            Scenario.skipped(name, "the dungeon library has no room scanner (before libscanner-1206)");
            return;
        }
        LogicCase.runOffClient(ctx, name, c -> {
            boot(ctx, c, modules);
            if (name.equals(SCANNER_NAME)) {
                scanner(ctx, c);
            }
        });
    }

    /** {@code modules} sorted, with the always-included ones when this jar has Player Cosmetics. */
    private static String expected(String modules) {
        var ids = new java.util.TreeSet<>(List.of(modules.substring(1, modules.length() - 1).split(", ")));
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        // Since modsplit-slim-base a library comes only when a picked module requires it (the room captures left
        // the dungeon library for lib-rooms then), and Player Cosmetics needs only Held Item.
        if (mod.findPath("com/killer560/hub/FeatureHooks.class").isPresent()
                && mod.findPath("com/killer560/hub/roomsim/RoomLibrary.class").isEmpty()) {
            ids.addAll(List.of("cosmetics", "helditem"));
            return ids.toString();
        }
        if (mod.findPath("com/killer560/hub/supporters/CosmeticsModule.class").isPresent()) {
            ids.addAll(FORCED);
        }
        // From ms1210-final to modsplit-slim-base every base library is in every picked jar.
        if (mod.findPath("com/killer560/hub/FeatureHooks.class").isPresent()) {
            ids.addAll(List.of("lib-dungeon", "lib-items", "lib-social", "lib-movement", "lib-inventory", "lib-market"));
        }
        return ids.toString();
    }

    /** The installed module ids, sorted, or "" when the jar has no list. */
    private static String installedModules() {
        try {
            ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
            return String.valueOf(new java.util.TreeSet<>(json(mod, "killer560smod/installed-modules.json").getAsJsonObject("modules").keySet()));
        } catch (Exception | AssertionError e) {
            return "";
        }
    }

    private static void boot(ClientGameTestContext ctx, LogicCase c, String modules) throws Exception {
        ctx.waitTicks(60);
        String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
        c.check("the title screen is up after 60 ticks", ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof TitleScreen), screen);

        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        c.check("the jar has core's classes", mod.findPath("com/killer560/hub/util/ActionGate.class").isPresent());
        c.check("the jar has no feature class", mod.findPath("com/killer560/hub/roomsim/SimState.class").isEmpty()
                && mod.findPath("com/killer560/hub/livemap/MapPainter.class").isEmpty());
        JsonObject installed = json(mod, "killer560smod/installed-modules.json");
        c.eq("installed-modules.json lists " + expected(modules), expected(modules), String.valueOf(new java.util.TreeSet<>(installed.getAsJsonObject("modules").keySet())));
        if (modules.contains("lib-dungeon")) {
            c.check("the jar has the dungeon library", mod.findPath("com/killer560/hub/secrets/DungeonState.class").isPresent()
                    && mod.findPath("com/killer560/hub/dungeon/DungeonModel.class").isPresent());
            String q = ctx.computeOnClient(mc -> Mod.staticCall("dungeon.DungeonModel", "isInBoss") + " "
                    + Mod.staticCall("dungeon.DungeonModel", "currentRoomIndex") + " " + Mod.staticCall("dungeon.DungeonModel", "resetGeneration")
                    + " " + Mod.staticCall("secrets.DungeonState", "isInDungeon") + " " + Mod.staticCall("dungeonclass.ClassOverrides", "has", "x"));
            c.eq("the library answers alone (boss, room, generation, in dungeon, a pick)", "false -1 0 false false", q);
        }
        if (modules.contains("lib-items")) {
            c.check("the jar has the item library", mod.findPath("com/killer560/hub/itemrarity/ItemRarity.class").isPresent()
                    && mod.findPath("com/killer560/hub/pricetooltip/PriceTooltipConfig.class").isPresent()
                    && mod.findPath("com/killer560/hub/pricetooltip/PriceTooltipFeature.class").isEmpty());
            String q = ctx.computeOnClient(mc -> ((java.util.function.BooleanSupplier) Mod.field("itembrowser.SkyblockItemStackFactory", "packsOff")).getAsBoolean()
                    + " " + (Mod.staticCall("pricetooltip.PriceTooltipConfig", "stamp") instanceof Long));
            c.eq("the item library answers alone (packs off, settings stamp)", "false true", q);
        }
        if (modules.contains("lib-social")) {
            c.check("the jar has the social library and none of its features",
                    mod.findPath("com/killer560/hub/relay/RelayClient.class").isPresent()
                    && mod.findPath("com/killer560/hub/modchat/ModChatFeature.class").isPresent()
                    && mod.findPath("com/killer560/hub/accadvisor/AccessoryCatalog.class").isPresent()
                    && mod.findPath("com/killer560/hub/enchantcolors/EnchantNames.class").isPresent()
                    && mod.findPath("com/killer560/hub/modusers/ModUsers.class").isEmpty()
                    && mod.findPath("com/killer560/hub/accadvisor/AccessoryAdvisor.class").isEmpty()
                    && mod.findPath("com/killer560/hub/enchantcolors/EnchantColorsFeature.class").isEmpty());
            String q = ctx.computeOnClient(mc -> ((java.util.function.BooleanSupplier) Mod.field("modchat.ModChatFeature", "songs")).getAsBoolean()
                    + " " + ((java.util.function.Supplier<?>) Mod.field("relay.RelayTap", "hello")).get()
                    + " " + Mod.staticCall("enchantcolors.EnchantNames", "loreName", "syphon")
                    + " " + ((java.util.Map<?, ?>) Mod.staticCall("accadvisor.AccessoryCatalog", "families")).size());
            c.eq("the social library answers alone (songs, lobby hello, an enchant name, families)", "false null drain 0", q);
        }
        if (modules.contains("lib-movement")) {
            for (String cls : List.of("livemap/autoclear/TeleportUtils", "livemap/autoclear/EtherwarpPathfinder", "pathfinding/ShortWalk",
                    "pathfinding/MoveHooks", "zpew/ZeroPingEtherwarp", "blink/BlinkCharge", "cheatutils/CheatUtils")) {
                c.check("the jar has " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isPresent());
            }
            for (String cls : List.of("livemap/autoclear/ClearExecutor", "livemap/autoclear/TripCache", "blink/BlinkFeature",
                    "cheatutils/CheatUtilsFeatures", "autosprint/AutoSprintFeature", "LegacyMovementHooks")) {
                c.check("the jar has no " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isEmpty());
            }
            String q = ctx.computeOnClient(mc -> ((java.util.function.BooleanSupplier) Mod.field("pathfinding.MoveHooks", "ownsMovement")).getAsBoolean()
                    + " " + ((java.util.function.BooleanSupplier) Mod.field("pathfinding.MoveHooks", "driving")).getAsBoolean()
                    + " " + Mod.staticCall("cheatutils.CheatUtils", "isOnDungeonServer", mc)
                    + " " + Mod.staticCall("livemap.autoclear.TeleportUtils", "hopRange")
                    + " " + Mod.staticCall("blink.BlinkCharge", "isActive"));
            c.eq("the movement library answers alone (owns, drives, dungeon server, hop range, charge)", "false false false 56.0 false", q);
        }
        if (modules.contains("lib-market")) {
            for (String cls : List.of("auction/AuctionHouseApi", "auction/BazaarOrders", "auction/MarketHooks", "auction/ah/AhMarket",
                    "scoreboard/ScoreboardExtraData", "croesus/DungeonChestValuer", "profileviewer/data/Networth", "pathfinding/ProfileTracker",
                    "rngmeter/HypixelMarketPrices")) {
                c.check("the jar has " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isPresent());
            }
            for (String cls : List.of("rngmeter/RngMeterEngine", "croesus/CroesusConfig", "scoreboard/ScoreboardEntry",
                    "pricetooltip/PriceTooltipFeature", "pathfinding/FairySoulStore", "LegacyMarketHooks")) {
                c.check("the jar has no " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isEmpty());
            }
            String q = ctx.computeOnClient(mc -> ((java.util.function.BooleanSupplier) Mod.field("auction.MarketHooks", "chestEssence")).getAsBoolean()
                    + " " + ((java.util.function.BooleanSupplier) Mod.field("auction.MarketHooks", "chestSellOffer")).getAsBoolean()
                    + " " + ((java.util.function.BooleanSupplier) Mod.field("auction.MarketHooks", "mayorShown")).getAsBoolean()
                    + " " + ((java.util.function.Supplier<?>) Mod.field("auction.MarketHooks", "bitsRaw")).get()
                    + " " + ((long[]) ((java.util.function.Supplier<?>) Mod.field("auction.MarketHooks", "powder")).get())[0]
                    + " " + (Mod.field("rngmeter.HypixelMarketPrices", "SHARED") != null));
            c.eq("the market library answers alone (essence, sell offer, mayor, bits, powder, shared feed)", "true false false null -1 true", q);
        }
        c.check("installed-modules.json says the jar is not full", !installed.get("full").getAsBoolean());
        c.eq("Modules.present(\"legacy\")", false, Mod.staticCall("modules.Modules", "present", "legacy"));

        List<String> missing = new ArrayList<>();
        int configs = 0;
        for (JsonElement e : json(mod, "fabric.mod.json").getAsJsonArray("mixins")) {
            configs++;
            if (mod.findPath(e.getAsString()).isEmpty()) {
                missing.add(e.getAsString());
            }
        }
        c.check("fabric.mod.json lists mixin configs, all of them in the jar", configs > 0 && missing.isEmpty(),
                configs + " listed, missing " + missing);

        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        c.check("the mod logged its start", log.stream().anyMatch(l -> l.contains("Killer560's Mod starting")));
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class and no mixin failure in the log", bad.isEmpty(),
                bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note(modules + " jar: " + configs + " mixin configs, " + log.size() + " log lines");
    }

    /** The scanner alone: its classes are in, the map's drawing is not, and a text floor is grouped into rooms. */
    private static void scanner(ClientGameTestContext ctx, LogicCase c) {
        ModContainer mod = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow();
        for (String cls : List.of("livemap/LiveMapFeature", "livemap/DungeonLayout", "livemap/DungeonMapScanner",
                "livemap/PartyMapIntel", "secrets/DummyLevers", "partydata/PartyRoomIntel", "chunkcache/ChunkCacheManager")) {
            c.check("the jar has " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isPresent());
        }
        for (String cls : List.of("livemap/LiveMapHudElement", "livemap/MapHooks", "livemap/InteractiveMapFeature", "roomsim/SimState")) {
            c.check("the jar has no " + cls, mod.findPath("com/killer560/hub/" + cls + ".class").isEmpty());
        }
        String got = ctx.computeOnClient(mc -> {
            String lm = "livemap.LiveMapFeature";
            Object before = Mod.staticCall(lm, "resetGeneration");
            Mod.staticCall(lm, "testLoadFloor", new String[]{"a=a.b", "=....", "a...c"},
                    new String[]{"Scan Room|L|NORMAL", "Scan One|1x1|PUZZLE", "Scan Two|1x1|TRAP"});
            float[] label = (float[]) Mod.staticCall(lm, "testLabel", "Scan Room");
            int groups = ((List<?>) Mod.staticCall(lm, "groupsView")).size();
            String out = "consumers=[" + Mod.staticCall(lm, "scanConsumers") + "] groups=" + groups + " label=" + (label != null)
                    + " generation+" + ((Integer) Mod.staticCall(lm, "resetGeneration") - (Integer) before)
                    + " puzzles=" + Mod.staticCall(lm, "identifiedPuzzleNames") + " sim=" + Mod.staticCall("secrets.DungeonState", "simActive");
            Mod.staticCall(lm, "resetGrid", "testkit");
            return out;
        });
        c.eq("the scanner groups a text floor alone, with no consumer and no sim", "consumers=[] groups=3 label=true generation+1 puzzles=[Scan One] sim=false", got);
    }

    private static JsonObject json(ModContainer mod, String path) throws Exception {
        Path p = mod.findPath(path).orElseThrow(() -> new AssertionError("the jar has no " + path));
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
