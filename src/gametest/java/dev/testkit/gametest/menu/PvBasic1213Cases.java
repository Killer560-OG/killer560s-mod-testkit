package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** pvbasic-1213: the Default Profile Viewer's Basic Info, Bestiary, pet heads, tree levels, two-wide storage, Museum and Rift. */
final class PvBasic1213Cases {

    private PvBasic1213Cases() {
    }

    private static final String API = PvStyle1104Cases.API;
    private static final String CFG = PvStyle1104Cases.PVCFG;
    private static final String ME = "000000000000000000000000000000a1";

    static void register(Session s) {
        MenuSuite.test(s, "1213-menu-pvbasic-pets", PvBasic1213Cases::pets); // first: it redirects the NEU repo
        MenuSuite.test(s, "1213-menu-pvbasic-layout", PvBasic1213Cases::layout);
        MenuSuite.test(s, "1213-menu-pvbasic-trees", PvBasic1213Cases::trees);
        MenuSuite.test(s, "1213-menu-pvbasic-pages", PvBasic1213Cases::pages);
    }

    // ---- pet heads -------------------------------------------------------------------------------------------------

    /** Every pet in the NEU repo (2026-12-13) with the rarity numbers it has a file for. */
    private static final String PETS = "AMMONITE:4 ANKYLOSAURUS:4 ARMADILLO:012345 BABY_YETI:012345 BAL:01234 BAT:012345 BEE:012345 "
            + "BINGO:012345 BLACK_CAT:45 BLAZE:01234 BLUE_WHALE:01234 CHICKEN:01234 COPPER_GOLEM:01234 CROW:01234 DOLPHIN:012345 "
            + "DROPLET_WISP:1 EAGLE:01234 EERIE:024 ELEPHANT:012345 ENDERMAN:012345 ENDERMITE:012345 ENDER_DRAGON:34 "
            + "FLYING_FISH:012345 FRACTURED_MONTEZUMA_SOUL:23 FROG:012345 FROST_WISP:2 GHOUL:034 GIRAFFE:01234 GLACIAL_WISP:3 "
            + "GLACITE_GOLEM:01234 GOBLIN:4 GOLDEN_DRAGON:4 GOLD_GOLEM:7 GOLEM:01234 GRANDMA_WOLF:01234 GRIFFIN:012345 "
            + "GUARDIAN:012345 HEDGEHOG:4 HERMIT_CRAB:012345 HORSE:01234 HOUND:01234 JADE_DRAGON:4 JELLYFISH:34 JERRY:012345 "
            + "KUUDRA:01234 LION:01234 MAGMA_CUBE:01234 MAMMOTH:4 MEGALODON:34 MITHRIL_GOLEM:012345 MOLE:4 MONKEY:01234 "
            + "MOOSHROOM_COW:01234 MOSQUITO:01234 OCELOT:01234 ORCHID_MANTIS:01234 OWL:4 PARROT:34 PENGUIN:4 PHOENIX:78 PIG:01234 "
            + "PIGMAN:01234 PRECURSOR_DRONE:4 RABBIT:012345 RAT:45 REINDEER:4 RIFT_FERRET:3 ROCK:01234 ROSE_DRAGON:4 SCATHA:0234 "
            + "SEAL:01234 SHEEP:01234 SILVERFISH:01234 SKELETON:01234 SKELETON_HORSE:4 SLOTH:01234 SLUG:01234 SNAIL:01234 "
            + "SNOWMAN:45 SPIDER:012345 SPINOSAURUS:4 SPIRIT:34 SQUID:01234 SUBZERO_WISP:4 TARANTULA:0345 TIGER:01234 TURTLE:34 "
            + "TYRANNOSAURUS:4 WITCH:01234 WITHER_SKELETON:01234 WOLF:01234 ZOMBIE:01234";

    static void pets(Session c) throws Exception {
        Map<String, String> repo = new java.util.HashMap<>();
        for (String e : PETS.split(" ")) {
            String[] p = e.split(":");
            for (char r : p[1].toCharArray()) repo.put(p[0] + ";" + r, p[0]);
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 1024);
        // every pet asks at once: a refused connection is a null the mod keeps, so the fake repo must take them all
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        server.setExecutor(pool);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String type = repo.get(path.substring(path.lastIndexOf('/') + 1).replace(".json", ""));
            byte[] body = type == null ? new byte[0] : ("{\"nbttag\":\"Value:\\\"" + Base64.getEncoder().encodeToString(
                    ("{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + type + "\"}}}")
                            .getBytes(StandardCharsets.UTF_8)) + "\\\"\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(type == null ? 404 : 200, type == null ? -1 : body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        String key = "killer560.net.github-raw";
        String old = System.getProperty(key);
        try {
            System.setProperty(key, "http://127.0.0.1:" + server.getAddress().getPort());
            c.onClient(mc -> {
                ((Map<?, ?>) Mod.field("profileviewer.item.PetIcons", "TEXTURES")).clear();
                return null;
            });
            String[] tiers = {"COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC"};
            List<String[]> left = new ArrayList<>();
            for (String e : PETS.split(" ")) {
                for (String t : tiers) left.add(new String[]{e.split(":")[0], t});
            }
            int all = left.size();
            for (int round = 0; round < 40 && !left.isEmpty(); round++) {
                c.onClient(mc -> {
                    left.removeIf(p -> !((ItemStack) Mod.staticCall("profileviewer.item.PetIcons", "icon", p[0], p[1], null))
                            .is(Items.BONE));
                    return null;
                });
                c.ctx().waitTicks(5);
            }
            java.util.Set<String> bones = new java.util.LinkedHashSet<>();
            for (String[] p : left) bones.add(p[0]);
            c.check(left.isEmpty(), left.size() + " of " + all + " pet/rarity pairs still show a bone: " + bones);
            c.note(all + " pet/rarity pairs all show a head");
        } finally {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
            c.onClient(mc -> {
                ((Map<?, ?>) Mod.field("profileviewer.item.PetIcons", "TEXTURES")).clear();
                return null;
            });
            server.stop(0);
            pool.shutdown();
        }
    }

    // ---- shared ----------------------------------------------------------------------------------------------------

    private static Screen open(Session c, String json) {
        PvStyle1104Cases.seedWith(c, json);
        Screen s = c.onClient(mc -> {
            try {
                Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                        .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", PvStyle1104Cases.ID);
                Screen pv = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                        .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                McCompat.setScreen(mc, pv);
                return pv;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot open the PV: " + e, e);
            }
        });
        c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
        c.waitUntil("the extras are parsed", mc -> ((java.util.concurrent.Future<?>) Mod.call(Mod.call(s, "profile"), "extras")).isDone(), 400);
        return s;
    }

    private static void close(Session c) {
        c.ctx().runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            ((Map<?, ?>) Mod.field(API, "CACHE")).remove(PvStyle1104Cases.ID);
        });
    }

    private static void style(Session c, String style) {
        c.ctx().runOnClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setRememberLastPage", false);
            Mod.call(cfg, "setStyle", Mod.enumValue(CFG + "$Style", style));
        });
    }

    private static void status(Session c, String answer, AtomicInteger asked) {
        c.ctx().runOnClient(mc -> Mod.staticCall(API, "setStatusSourceForTest",
                (java.util.function.Function<UUID, CompletableFuture<JsonObject>>) u -> {
                    asked.incrementAndGet();
                    return answer == null ? CompletableFuture.failedFuture(new RuntimeException("boom"))
                            : CompletableFuture.completedFuture(JsonParser.parseString(answer).getAsJsonObject());
                }));
    }

    private static int n(Session c, Object o, String field) {
        return c.onClient(mc -> PvStyle1104Cases.i(o, field));
    }

    private static int[] box(Session c, Object o, String field) {
        return c.onClient(mc -> ((int[]) Mod.field(o, field)).clone());
    }

    private static void page(Session c, Screen s, int page) {
        c.ctx().runOnClient(mc -> Mod.call(s, "setPage", page));
        c.ctx().waitTicks(6);
    }

    private static void set(Session c, Object o, String field, Object value) {
        c.ctx().runOnClient(mc -> {
            try {
                java.lang.reflect.Field f = o.getClass().getDeclaredField(field);
                f.setAccessible(true);
                f.set(o, value);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ---- Basic Info ------------------------------------------------------------------------------------------------

    static void layout(Session c) throws Exception {
        String json = PvStyle1104Cases.PROFILE.replace("\"currencies\"",
                "\"profile\":{\"first_join\":1600000000000},\"fairy_soul\":{\"total_collected\":247},\"currencies\"");
        String online = "{\"session\":{\"online\":true,\"gameType\":\"SKYBLOCK\",\"mode\":\"dungeon_hub\"}}";
        String offline = "{\"session\":{\"online\":false}}";
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(CFG), "getStyle"));
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            style(c, "DEFAULT");
            int[][] sizes = {{1280, 720, 2}, {1280, 720, 3}, {1920, 1080, 2}, {1920, 1080, 3}, {1920, 1080, 4}};
            String[] answers = {online, offline, online, offline, null};
            for (int k = 0; k < sizes.length; k++) {
                int[] sz = sizes[k];
                String tag = sz[0] + "x" + sz[1] + "-gui" + sz[2];
                AtomicInteger asked = new AtomicInteger();
                status(c, answers[k], asked);
                BazaarV3Cases.setWindow(c, sz[0], sz[1], sz[2]);
                Screen s = open(c, json);
                set(c, s, "skinProfile", new com.mojang.authlib.GameProfile(PvStyle1104Cases.ID, "PvStyleTest"));
                page(c, s, 1);
                page(c, s, 0);
                c.ctx().waitTicks(10);
                int cx = n(c, s, "contentX"), cy = n(c, s, "contentY"), cw = n(c, s, "contentW"), ch = n(c, s, "contentH");
                int[] fairy = box(c, s, "basicFairy"), st = box(c, s, "statusBox");
                int right = n(c, s, "basicRightBottom");
                int model = c.onClient(mc -> s.children().stream().filter(w -> w instanceof PlayerSkinWidget)
                        .mapToInt(w -> ((PlayerSkinWidget) w).getHeight()).findFirst().orElse(0));
                Object statusNow = c.onClient(mc -> Mod.call(s, "statusLines"));
                String lines = String.valueOf(statusNow);
                BazaarReskinCases.shot(c, "pvbasic-basic-" + tag);
                c.note(tag + ": content " + cx + "," + cy + " " + cw + "x" + ch + ", fairy y " + fairy[1] + ", status y " + st[1]
                        + " h " + st[3] + ", right bottom " + right + ", model " + model + ", " + lines);
                c.check(fairy[0] >= cx && fairy[0] + fairy[2] <= cx + 118 && fairy[1] > cy, tag + ": Fairy Souls is not a left card row");
                c.check(st[0] >= cx && st[0] + st[2] <= cx + 118 && st[1] >= fairy[1] + 10 && st[1] + st[3] <= cy + ch,
                        tag + ": the status is not under the rows inside the left card");
                c.check(st[1] >= cy + ch - 34, tag + ": the left card does not use its height (status at " + st[1] + ")");
                c.check(right <= cy + ch, tag + ": the right card runs to " + right + ", past " + (cy + ch));
                if (ch >= 200) {
                    c.check(model >= Math.min(100, ch - 145), tag + ": the player model is only " + model + " tall");
                    c.check(model + 4 <= fairy[1] - cy, tag + ": the model overlaps the rows");
                }
                String want = answers[k] == null ? "Couldn't check status" : answers[k].equals(online) ? "Online - " : "Offline";
                c.check(lines.contains(want), tag + ": status reads " + lines + ", expected " + want);
                c.check(asked.get() >= 1 && asked.get() <= 2, tag + ": " + asked.get() + " status calls for one viewed player");
                close(c);
            }
            status(c, "{\"session\":null}", new AtomicInteger());
            Screen s = open(c, json);
            c.ctx().waitTicks(10);
            c.note("no session in the answer: " + c.onClient(mc -> Mod.call(s, "statusLines")));
            for (String other : new String[]{"NEU", "SBPV_LIGHT"}) {
                close(c);
                style(c, other);
                status(c, offline, new AtomicInteger());
                open(c, json);
                c.ctx().waitTicks(10);
                BazaarReskinCases.shot(c, "pvbasic-basic-" + other);
            }
        } finally {
            close(c);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(API, "setStatusSourceForTest", (Object) null);
                Mod.call(Mod.cfg(CFG), "setStyle", oldStyle);
            });
        }
    }

    // ---- HotM / HotF level 1 ---------------------------------------------------------------------------------------

    static void trees(Session c) throws Exception {
        for (int t = 0; t < 2; t++) {
            int tree = t;
            String skill = t == 0 ? "mining" : "foraging";
            List<String> got = c.onClient(mc -> {
                try {
                    JsonObject bundled = (JsonObject) Mod.staticCall("profileviewer.data.ExtraTables", "bundled");
                    JsonArray rows = bundled.getAsJsonObject("sbpv_trees").getAsJsonArray(tree == 0 ? "hotm" : "hotf");
                    List<String> perks = new ArrayList<>();
                    for (var e : rows) {
                        if (e.getAsJsonArray().get(1).getAsString().equals("PERK")) perks.add(e.getAsJsonArray().get(0).getAsString());
                    }
                    JsonObject state = JsonParser.parseString("{\"nodes\":{\"" + skill + "\":{\"" + perks.get(0) + "\":1}}}").getAsJsonObject();
                    java.lang.reflect.Method m = java.util.Arrays.stream(Mod.cls("profileviewer.screen.SbpvPages").getDeclaredMethods())
                            .filter(x -> x.getName().equals("tree") && x.getParameterCount() == 5).findFirst().orElseThrow();
                    m.setAccessible(true);
                    Object out = m.invoke(null, state, rows, tree, 1, 3);
                    String[] counts = (String[]) Mod.call(out, "counts");
                    List<String> ids = new ArrayList<>();
                    for (var e : rows) ids.add(e.getAsJsonArray().get(0).getAsString());
                    return List.of(counts[ids.indexOf(perks.get(0))], counts[ids.indexOf(perks.get(1))], perks.get(0));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("cannot build the tree: " + e, e);
                }
            });
            c.check("1".equals(got.get(0)), skill + " tree: the level 1 perk " + got.get(2) + " shows '" + got.get(0) + "'");
            c.check(got.get(1).isEmpty(), skill + " tree: an unowned perk shows '" + got.get(1) + "'");
        }
    }

    // ---- the other pages -------------------------------------------------------------------------------------------

    static void pages(Session c) throws Exception {
        String json = PvStyle1104Cases.PROFILE.replace("\"currencies\"",
                "\"rift\":{\"gallery\":{\"secured_trophies\":[{\"type\":\"citizen\",\"visits\":3,\"timestamp\":1700000000000}]}},"
                        + "\"currencies\"").replace("\"rift\":{\"castle\":{\"grubber_stacks\":3}},", "")
                .replace("\"bestiary\":{\"kills\":{\"zombie_1\":100}}", "\"bestiary\":{\"kills\":{\"tk_Island_0\":120,\"tk_Fishing_1\":9}}");
        Object remote = c.onClient(mc -> Mod.field("profileviewer.data.ExtraTables", "BESTIARY"));
        java.lang.reflect.Field future = remote.getClass().getDeclaredField("future");
        java.lang.reflect.Field started = remote.getClass().getDeclaredField("startedAt");
        future.setAccessible(true);
        started.setAccessible(true);
        Object oldFuture = future.get(remote);
        long oldStarted = started.getLong(remote);
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(CFG), "getStyle"));
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            StringBuilder table = new StringBuilder("{\"brackets\":{\"1\":[10,50,100]}");
            String[] areas = {"Island", "Hub", "Farming", "Crimson", "Spooky Festival", "Mythological Creatures", "Torrhus Canyon",
                    "Catacombs", "Kuudra", "Jerry", "Garden", "Fishing"};
            for (int a = 0; a < areas.length; a++) {
                int count = a == 0 ? 10 : a == 7 ? 45 : 14;
                StringBuilder mobs = new StringBuilder("[");
                for (int m = 0; m < count; m++) {
                    mobs.append(m == 0 ? "" : ",").append("{\"name\":\"Testkit Mob ").append(m).append("\",\"item\":\"ROTTEN_FLESH\",")
                            .append("\"cap\":100,\"mobs\":[\"tk_").append(areas[a]).append('_').append(m).append("\"],\"bracket\":1}");
                }
                table.append(",\"").append(a).append("\":{\"name\":\"").append(areas[a]).append("\",\"icon\":{\"item\":\"ROTTEN_FLESH\"},")
                        .append("\"mobs\":").append(mobs).append("]}");
            }
            table.append('}');
            c.onClient(mc -> {
                try {
                    java.lang.reflect.Method parse = Mod.cls("profileviewer.data.ExtraTables")
                            .getDeclaredMethod("parseBestiary", JsonObject.class);
                    parse.setAccessible(true);
                    future.set(remote, CompletableFuture.completedFuture(parse.invoke(null,
                            JsonParser.parseString(table.toString()).getAsJsonObject())));
                    started.setLong(remote, System.currentTimeMillis());
                    return null;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("cannot seed the bestiary: " + e, e);
                }
            });
            style(c, "DEFAULT");
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            Screen s = open(c, json);
            page(c, s, 6);
            Object extra = c.onClient(mc -> Mod.field(s, "extraPages"));
            int cats = c.onClient(mc -> ((String[]) Mod.field(extra, "bestiaryCatNames")).length);
            String first = c.onClient(mc -> ((String[]) Mod.field(extra, "bestiaryCatNames"))[0]);
            c.check("Overview".equals(first) && n(c, s, "subView") == 0, "the first bestiary entry is " + first + " of " + cats);
            int widest = c.onClient(mc -> java.util.Arrays.stream((String[]) Mod.field(extra, "bestiaryCatNames"))
                    .mapToInt(mc.font::width).max().orElse(0));
            int room = n(c, extra, "lastBestiaryNavWidth");
            c.check(widest <= room, "a category name " + widest + " px wide has " + room + " px");
            BazaarReskinCases.shot(c, "pvbasic-bestiary-overview");
            set(c, s, "subView", 1);
            c.ctx().waitTicks(6);
            int[] tile = box(c, extra, "bestiaryTile");
            c.check(tile[0] >= 44 && tile[1] >= 44, "10 mobs are drawn on " + tile[0] + "x" + tile[1] + " tiles");
            BazaarReskinCases.shot(c, "pvbasic-bestiary-few");
            set(c, s, "subView", 8);
            c.ctx().waitTicks(6);
            tile = box(c, extra, "bestiaryTile");
            c.check(tile[0] >= 22 && tile[0] < 60, "45 mobs are drawn on " + tile[0] + "x" + tile[1] + " tiles");
            BazaarReskinCases.shot(c, "pvbasic-bestiary-many");

            page(c, s, 9);
            BazaarReskinCases.shot(c, "pvbasic-rift-info");
            set(c, s, "subView", 1);
            c.ctx().waitTicks(8);
            BazaarReskinCases.shot(c, "pvbasic-rift-inventory");

            backpacks(c, s);
            museum(c, s);
            close(c);
        } finally {
            synchronized (remote) {
                future.set(remote, oldFuture);
                started.setLong(remote, oldStarted);
            }
            close(c);
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setStyle", oldStyle));
        }
    }

    private static List<ItemStack> grid(int n, ItemStack first) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(i < 5 ? first.copy() : ItemStack.EMPTY);
        return out;
    }

    private static void backpacks(Session c, Screen s) {
        c.ctx().runOnClient(mc -> {
            try {
                var bp = Mod.cls("profileviewer.data.SbProfile$Backpack").getDeclaredConstructors()[0];
                List<Object> packs = new ArrayList<>();
                for (int i = 0; i < 5; i++) packs.add(bp.newInstance(i, new ItemStack(Items.CHEST), grid(45, new ItemStack(Items.DIAMOND))));
                Object inv = Mod.cls("profileviewer.data.SbProfile$Inventories").getDeclaredConstructors()[0].newInstance(
                        grid(36, new ItemStack(Items.APPLE)), List.of(), List.of(),
                        List.of(grid(45, new ItemStack(Items.EMERALD)), grid(45, new ItemStack(Items.EMERALD))), packs,
                        List.of(grid(36, new ItemStack(Items.IRON_SWORD)), grid(36, new ItemStack(Items.BOW))), 0, List.of(),
                        List.of(), List.of(), List.of(), List.of());
                Object profile = Mod.call(s, "profile");
                java.lang.reflect.Field f = profile.getClass().getDeclaredField("inventories");
                f.setAccessible(true);
                f.set(profile, CompletableFuture.completedFuture(inv));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot seed the inventories: " + e, e);
            }
        });
        page(c, s, 2);
        String[] names = {"inventory", "ender", "backpacks", "wardrobe"};
        for (int v = 0; v < names.length; v++) {
            set(c, s, "invView", v);
            c.ctx().waitTicks(8);
            BazaarReskinCases.shot(c, "pvbasic-inv-" + names[v]);
            if (v == 1 || v == 2) {
                float[] tiles = c.onClient(mc -> ((float[]) Mod.field(s, "tiles")).clone());
                c.check(tiles[0] == 2 && tiles[2] == (v == 1 ? 1 : 3), names[v] + " draws " + tiles[0] + " wide, " + tiles[2] + " rows");
                c.note(names[v] + ": 2 wide at " + tiles[1] + "x, " + tiles[2] + " rows");
            }
        }
    }

    /** The rarity square behind a Museum item sits centered in its 26 px cell, at the icon's size. */
    private static void museum(Session c, Screen s) {
        Object extra = c.onClient(mc -> Mod.field(s, "extraPages"));
        Object rarity = c.onClient(mc -> Mod.cfg("itemrarity.ItemRarityConfig"));
        Object[] old = c.onClient(mc -> new Object[]{Mod.field(rarity, "enabled"), Mod.field(rarity, "skyblockOnly"),
                Mod.field(rarity, "opacity"), Mod.field(rarity, "style")});
        c.ctx().runOnClient(mc -> {
            Mod.call(rarity, "setEnabled", true);
            Mod.call(rarity, "setSkyblockOnly", false);
            Mod.call(rarity, "setOpacity", 100);
            Mod.call(rarity, "setStyle", Mod.enumValue("itemrarity.ItemRarityConfig$Style", "SQUARE"));
        });
        try {
            c.ctx().runOnClient(mc -> {
                try {
                    ItemStack item = new ItemStack(Items.STONE);
                    item.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(
                            List.of(net.minecraft.network.chat.Component.literal("LEGENDARY"))));
                    var ctor = Mod.cls("profileviewer.screen.ExtraPages$MuseumView").getDeclaredConstructors()[0];
                    ctor.setAccessible(true);
                    Object view = ctor.newInstance(2500000d, true, new java.util.LinkedHashMap<>(), java.util.Set.of(),
                            java.util.Collections.nCopies(60, item));
                    JsonObject data = JsonParser.parseString("{\"" + ME + "\":{\"items\":{}}}").getAsJsonObject();
                    Object answer = Mod.cls(API + "$AuxResult").getDeclaredConstructor(JsonObject.class, String.class, long.class)
                            .newInstance(data, "test", 0L);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> aux = (Map<String, Object>) Mod.field(extra, "aux");
                    aux.put("MUSEUM:p1", CompletableFuture.completedFuture(answer));
                    @SuppressWarnings("unchecked")
                    Map<Object, Object> views = (Map<Object, Object>) Mod.field(extra, "museumViews");
                    views.put(data.getAsJsonObject(ME), CompletableFuture.completedFuture(view));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("cannot seed the museum: " + e, e);
                }
            });
            page(c, s, 8);
            set(c, s, "subView", 99); // clamps to the last category, Special
            c.ctx().waitTicks(8);
            BufferedImage img = BazaarReskinCases.shot(c, "pvbasic-museum");
            int cx = n(c, s, "contentX"), cy = n(c, s, "contentY"), cw = n(c, s, "contentW"), ch = n(c, s, "contentH");
            int rx = cx + 146, rw = cw - 146, cell = 26;
            int cols = (rw - 16) / cell, visible = (ch - 24) / cell;
            int left = rx + (rw - cols * cell) / 2, top = cy + 18 + (ch - 24 - visible * cell) / 2;
            int gui = 2, x0 = 9999, y0 = 9999, x1 = -1, y1 = -1;
            for (int y = top * gui; y < (top + cell) * gui; y++) {
                for (int x = left * gui; x < (left + cell) * gui; x++) {
                    if ((img.getRGB(x, y) & 0xFFFFFF) == 0xFFAA00) {
                        x0 = Math.min(x0, x);
                        y0 = Math.min(y0, y);
                        x1 = Math.max(x1, x);
                        y1 = Math.max(y1, y);
                    }
                }
            }
            c.check(x1 >= 0, "no rarity backing drawn in the first Museum cell");
            int w = x1 - x0 + 1, h = y1 - y0 + 1, mid = cell * gui / 2;
            double dx = (x0 + x1 + 1) / 2.0 - (left * gui + mid), dy = (y0 + y1 + 1) / 2.0 - (top * gui + mid);
            c.note("museum backing " + w + "x" + h + " px, off center by " + dx + "," + dy);
            c.check(Math.abs(w - 44) <= 2 && Math.abs(h - 44) <= 2 && Math.abs(dx) <= 2 && Math.abs(dy) <= 2,
                    "the rarity backing is " + w + "x" + h + " px, " + dx + "," + dy + " off the cell center");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(rarity, "setEnabled", old[0]);
                Mod.call(rarity, "setSkyblockOnly", old[1]);
                Mod.call(rarity, "setOpacity", old[2]);
                Mod.call(rarity, "setStyle", old[3]);
            });
        }
    }
}
