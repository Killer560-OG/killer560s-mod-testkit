package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * denickall-1213: the Denicker checks every player in the tab, at once, in every lobby. Players are real tab entries in a
 * singleplayer world; a second lobby is a new world on the same connection (a dimension change).
 * <ul>
 *   <li>1213-logic-denick-everyone: 80 players are all checked within 5 ticks, a late joiner within 3, 80 more in a
 *       second lobby; a nick seen in both lobbies is announced once in each and looked up once.</li>
 *   <li>1213-logic-denick-backoff: the mod's own lookups against a local fake Mojang: names go ten to a request, a 429
 *       holds every request back and drops nobody, and known players cost nothing in the next lobby.</li>
 *   <li>1214-logic-denick-v1 (denicker-strangers-1214): Hypixel lists a nicked player under a version-1 UUID (seen in
 *       his name caches: 17 nick-style names, none a Mojang account). He is announced within 3 ticks with no lookup, even
 *       though the fake Mojang would call every name real; a version-3 fake tab row is never looked at.</li>
 *   <li>1214-logic-denick-ownskin (denicker-ownskin-1214): 30 players whose signed skin blob names their own UUID and name
 *       are decided real within 3 ticks with no lookup; a blob naming another account, or an unsigned one, is looked up.</li>
 *   <li>1223-logic-denick-self (denick-self-1223): the Security Hall quest puts a copy of the player in the tab, his own name
 *       under a random version-4 UUID with no account. He is not called nicked; a real nick beside the copy still is.</li>
 * </ul>
 */
final class Denick1213Cases {
    static ClientGameTestContext ctx;

    private static final String F = "denicker.DenickerFeature";
    private static final String CFG = "denicker.DenickerConfig";
    private static final String BUDGET = "util.MojangBudget";

    private Denick1213Cases() {
    }

    private static UUID v4(int n) {
        return new UUID(0x1213000000004000L | n, 0x8000000000000000L | n);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, PlayerInfo> tab(ClientPacketListener connection) {
        try {
            Field f = ClientPacketListener.class.getDeclaredField("playerInfoMap");
            f.setAccessible(true);
            return (Map<UUID, PlayerInfo>) f.get(connection);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Puts players first..first+count-1 in the tab; a name starting "Nk" is the nicked one. */
    private static void join(int first, int count, String prefix) {
        ctx.runOnClient(mc -> {
            for (int i = first; i < first + count; i++) {
                tab(mc.getConnection()).put(v4(i), new PlayerInfo(new GameProfile(v4(i), prefix + i), false));
            }
        });
    }

    private static void leaveAll(List<Integer> ids) {
        ctx.runOnClient(mc -> ids.forEach(i -> tab(mc.getConnection()).remove(v4(i))));
    }

    private static void newLobby(TestSingleplayerContext sp, String dimension) {
        Object before = ctx.computeOnClient(mc -> mc.level);
        sp.getServer().runCommand("execute in minecraft:" + dimension + " run tp @a 0 100 0");
        ctx.waitFor(mc -> mc.level != null && mc.level != before, 400);
        ctx.waitTicks(5);
    }

    private static List<Integer> range(int first, int count) {
        List<Integer> out = new ArrayList<>();
        for (int i = first; i < first + count; i++) out.add(i);
        return out;
    }

    private static long missing(List<UUID> checked, int first, int count) {
        return range(first, count).stream().filter(i -> !checked.contains(v4(i))).count();
    }

    static void everyone(LogicCase c) throws Exception {
        List<UUID> checked = new CopyOnWriteArrayList<>();
        List<String> lines = new CopyOnWriteArrayList<>();
        Object oldSink = Mod.staticField(F, "sink"), oldCheck = Mod.staticField(F, "check"), oldTextures = Mod.staticField(F, "texturesLookup");
        Class<?> check = Mod.cls(F + "$Check");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                Mod.setField(F, "sink", (Consumer<String>) lines::add);
                Mod.setField(F, "texturesLookup", (BiConsumer<String, Consumer<String>>) (name, done) -> { });
                Mod.setField(F, "check", Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check}, (p, m, a) -> {
                    checked.add((UUID) a[0]);
                    @SuppressWarnings("unchecked") Consumer<Boolean> done = (Consumer<Boolean>) a[2];
                    done.accept(!((String) a[1]).startsWith("Nk"));
                    return null;
                }));
                Mod.set(CFG, "setEnabled", true);
            });
            // Past the scan that switching on starts. The periodic one (every 40 ticks) is at a random phase however long this is.
            ctx.waitTicks(5);
            join(100, 79, "P");
            join(179, 1, "Nk");
            ctx.waitTicks(5);
            c.eq("first lobby: players of 80 not checked after 5 ticks", 0L, missing(checked, 100, 80));
            join(300, 1, "Late");
            ctx.waitTicks(3);
            c.eq("a late joiner not checked after 3 ticks", 0L, missing(checked, 300, 1));
            ctx.waitTicks(45);
            c.eq("the nick is announced once in the first lobby", 1L, lines.stream().filter(l -> l.endsWith("detected: Nk179")).count());

            leaveAll(range(100, 80));
            leaveAll(range(300, 1));
            newLobby(sp, "the_nether");
            join(400, 80, "Q");
            join(179, 1, "Nk");
            ctx.waitTicks(5);
            c.eq("second lobby: players of 80 not checked after 5 ticks", 0L, missing(checked, 400, 80));
            c.eq("the nick is announced once more in the second lobby", 2L, lines.stream().filter(l -> l.endsWith("detected: Nk179")).count());
            c.eq("the known nick was looked up only once", 1L, checked.stream().filter(v4(179)::equals).count());
            leaveAll(range(400, 80));
            leaveAll(range(179, 1));
        } finally {
            ctx.runOnClient(mc -> {
                Mod.set(CFG, "setEnabled", false);
                Mod.setField(F, "sink", oldSink);
                Mod.setField(F, "check", oldCheck);
                Mod.setField(F, "texturesLookup", oldTextures);
                Mod.staticCall(F, "resetForTest");
            });
        }
    }

    private static void reply(HttpExchange x, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = x.getResponseBody()) {
            out.write(bytes);
        }
    }

    static void backoff(LogicCase c) throws Exception {
        List<Integer> bulkSizes = new CopyOnWriteArrayList<>();
        AtomicInteger sessions = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/minecraft/profile/lookup/bulk/byname", x -> {
            JsonArray names = JsonParser.parseString(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray();
            bulkSizes.add(names.size());
            if (bulkSizes.size() == 1) {
                x.getResponseHeaders().add("Retry-After", "1");
                reply(x, 429, "{}");
                return;
            }
            JsonArray found = new JsonArray();
            names.forEach(n -> {
                String name = n.getAsString();
                if (name.startsWith("Nk")) return;
                JsonObject o = new JsonObject();
                o.addProperty("id", v4(Integer.parseInt(name.replaceAll("\\D", ""))).toString().replace("-", ""));
                o.addProperty("name", name);
                found.add(o);
            });
            reply(x, 200, found.toString());
        });
        server.createContext("/session/minecraft/profile/", x -> {
            sessions.incrementAndGet();
            reply(x, 204, "");
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        String oldMojang = System.setProperty("killer560.net.mojang", url);
        String oldServices = System.setProperty("killer560.net.minecraftservices", url);
        Object oldSink = Mod.staticField(F, "sink");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                Mod.staticCall(BUDGET, "resetForTest");
                Mod.setField(F, "sink", (Consumer<String>) line -> { });
                // An earlier case (1209) leaves its fake account check installed: this case needs the real one.
                Class<?> check = Mod.cls(F + "$Check");
                Mod.setField(F, "check", java.lang.reflect.Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check},
                        (p, m, a) -> Mod.staticCall("players.PlayerNames", "checkAccountAsync", a[0], a[1], a[2])));
                Mod.set(CFG, "setEnabled", true);
            });
            join(500, 24, "R");
            join(524, 1, "Nk");
            ctx.waitFor(mc -> !bulkSizes.isEmpty(), 200);
            ctx.waitTicks(60);
            c.eq("after a 429 no further request goes out", 1, bulkSizes.size());
            c.eq("nor to the session server", 0, sessions.get());
            // Stands in for the minute of back-off passing.
            ctx.runOnClient(mc -> Mod.staticCall(BUDGET, "resetForTest"));
            for (int i = 0; i < 100 && undecided(500, 24, "R") + undecided(524, 1, "Nk") > 0; i++) ctx.waitTicks(5);
            c.eq("nobody was dropped by the 429", 0L, undecided(500, 24, "R") + undecided(524, 1, "Nk"));
            c.check("the nick is found", Boolean.TRUE.equals(Mod.staticCall(F, "nickedFor", "Nk524")), "");
            c.check("a real player is not", Boolean.FALSE.equals(Mod.staticCall(F, "nickedFor", "R500")), "");
            c.check("at most ten names a request", bulkSizes.stream().allMatch(n -> n <= 10), "" + bulkSizes);
            c.eq("only the nick asked the session server", 1, sessions.get());
            int asked = bulkSizes.size();
            newLobby(sp, "the_nether");
            ctx.waitTicks(60);
            c.eq("known players are decided in the next lobby", 0L, undecided(500, 24, "R") + undecided(524, 1, "Nk"));
            c.eq("and cost no name request", asked, bulkSizes.size());
            c.eq("nor a session request", 1, sessions.get());
        } finally {
            ctx.runOnClient(mc -> {
                Mod.set(CFG, "setEnabled", false);
                Mod.setField(F, "sink", oldSink);
                Mod.staticCall(F, "resetForTest");
                Mod.staticCall(BUDGET, "resetForTest");
            });
            restore("killer560.net.mojang", oldMojang);
            restore("killer560.net.minecraftservices", oldServices);
            server.stop(0);
        }
    }

    static void self(LogicCase c) throws Exception {
        List<UUID> checked = new CopyOnWriteArrayList<>();
        List<String> lines = new CopyOnWriteArrayList<>();
        Object oldSink = Mod.staticField(F, "sink"), oldCheck = Mod.staticField(F, "check"), oldTextures = Mod.staticField(F, "texturesLookup");
        Class<?> check = Mod.cls(F + "$Check");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                Mod.setField(F, "sink", (Consumer<String>) lines::add);
                Mod.setField(F, "texturesLookup", (BiConsumer<String, Consumer<String>>) (name, done) -> { });
                Mod.setField(F, "check", Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check}, (p, m, a) -> {
                    checked.add((UUID) a[0]);
                    @SuppressWarnings("unchecked") Consumer<Boolean> done = (Consumer<Boolean>) a[2];
                    done.accept(false); // neither the copy's UUID nor the nick's is an account
                    return null;
                }));
                Mod.set(CFG, "setEnabled", true);
            });
            ctx.waitTicks(45);
            String me = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
            ctx.runOnClient(mc -> tab(mc.getConnection()).put(v4(700), new PlayerInfo(new GameProfile(v4(700), me), false)));
            join(701, 1, "Nk");
            ctx.waitTicks(45);
            c.eq("control: the nick beside him is announced", 1L, lines.stream().filter(l -> l.endsWith("detected: Nk701")).count());
            c.check("his own copy is not called nicked", lines.stream().noneMatch(l -> l.contains(me)), "" + lines);
            c.check("nor looked up", !checked.contains(v4(700)), "" + checked);
            leaveAll(range(700, 2));
        } finally {
            ctx.runOnClient(mc -> {
                Mod.set(CFG, "setEnabled", false);
                Mod.setField(F, "sink", oldSink);
                Mod.setField(F, "check", oldCheck);
                Mod.setField(F, "texturesLookup", oldTextures);
                Mod.staticCall(F, "resetForTest");
            });
        }
    }

    static void v1(LogicCase c) throws Exception {
        List<UUID> checked = new CopyOnWriteArrayList<>();
        List<String> lines = new CopyOnWriteArrayList<>();
        UUID nick = UUID.fromString("92be4310-f65d-11f1-b95c-07b729cfb805");
        UUID fake = UUID.fromString("706412cf-9ce4-3687-ab34-7f62723e6ec6");
        Object oldSink = Mod.staticField(F, "sink"), oldCheck = Mod.staticField(F, "check"), oldTextures = Mod.staticField(F, "texturesLookup");
        Class<?> check = Mod.cls(F + "$Check");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                Mod.setField(F, "sink", (Consumer<String>) lines::add);
                Mod.setField(F, "texturesLookup", (BiConsumer<String, Consumer<String>>) (name, done) -> { });
                Mod.setField(F, "check", Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check}, (p, m, a) -> {
                    checked.add((UUID) a[0]);
                    @SuppressWarnings("unchecked") Consumer<Boolean> done = (Consumer<Boolean>) a[2];
                    done.accept(true);
                    return null;
                }));
                Mod.set(CFG, "setEnabled", true);
            });
            ctx.waitTicks(5);
            c.check("test UUID versions", nick.version() == 1 && fake.version() == 3, "");
            join(600, 1, "Real");
            ctx.runOnClient(mc -> {
                tab(mc.getConnection()).put(nick, new PlayerInfo(new GameProfile(nick, "Polar_Unicorn"), false));
                tab(mc.getConnection()).put(fake, new PlayerInfo(new GameProfile(fake, "FakeRow"), false));
            });
            ctx.waitTicks(3);
            c.eq("the version-1 nick is announced within 3 ticks", 1L, lines.stream().filter(l -> l.endsWith("detected: Polar_Unicorn")).count());
            c.check("found nicked", Boolean.TRUE.equals(ctx.computeOnClient(mc -> Mod.staticCall(F, "nickedFor", "Polar_Unicorn"))), "" + lines);
            c.check("with no Mojang lookup", !checked.contains(nick), "" + checked);
            c.check("the real player was looked up (the scan ran)", checked.contains(v4(600)), "" + checked);
            c.check("a version-3 row is never looked at", !checked.contains(fake)
                    && ctx.computeOnClient(mc -> Mod.staticCall(F, "nickedFor", "FakeRow")) == null, "");
            c.check("no other nick line", lines.stream().noneMatch(l -> l.contains("Real600") || l.contains("FakeRow")), "" + lines);
            ctx.runOnClient(mc -> {
                tab(mc.getConnection()).remove(nick);
                tab(mc.getConnection()).remove(fake);
            });
            leaveAll(range(600, 1));
        } finally {
            ctx.runOnClient(mc -> {
                Mod.set(CFG, "setEnabled", false);
                Mod.setField(F, "sink", oldSink);
                Mod.setField(F, "check", oldCheck);
                Mod.setField(F, "texturesLookup", oldTextures);
                Mod.staticCall(F, "resetForTest");
            });
        }
    }

    private static PlayerInfo withBlob(UUID id, String name, UUID owner, String ownerName, String signature) {
        String json = "{\"timestamp\":1797276620539,\"profileId\":\"" + owner.toString().replace("-", "") + "\",\"profileName\":\""
                + ownerName + "\",\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/ab" + id.hashCode() + "\"}}}";
        String value = java.util.Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        com.google.common.collect.Multimap<String, com.mojang.authlib.properties.Property> backing = com.google.common.collect.LinkedHashMultimap.create();
        backing.put("textures", new com.mojang.authlib.properties.Property("textures", value, signature));
        return new PlayerInfo(new GameProfile(id, name, new com.mojang.authlib.properties.PropertyMap(backing)), false);
    }

    static void ownSkin(LogicCase c) throws Exception {
        List<UUID> checked = new CopyOnWriteArrayList<>();
        Object oldSink = Mod.staticField(F, "sink"), oldCheck = Mod.staticField(F, "check"), oldTextures = Mod.staticField(F, "texturesLookup");
        Class<?> check = Mod.cls(F + "$Check");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.staticCall(F, "resetForTest");
                Mod.setField(F, "sink", (Consumer<String>) line -> { });
                Mod.setField(F, "texturesLookup", (BiConsumer<String, Consumer<String>>) (name, done) -> { });
                Mod.setField(F, "check", Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check}, (p, m, a) -> {
                    checked.add((UUID) a[0]);
                    return null;
                }));
                Mod.set(CFG, "setEnabled", true);
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                for (int i = 700; i < 730; i++) tab(mc.getConnection()).put(v4(i), withBlob(v4(i), "Own" + i, v4(i), "own" + i, "c2lnbmVk"));
                tab(mc.getConnection()).put(v4(730), withBlob(v4(730), "Other730", v4(999), "SomeoneElse", "c2lnbmVk"));
                tab(mc.getConnection()).put(v4(731), withBlob(v4(731), "Unsigned731", v4(731), "Unsigned731", null));
            });
            ctx.waitTicks(3);
            c.eq("own signed blobs decided real within 3 ticks", 0L, ctx.computeOnClient(mc -> range(700, 30).stream()
                    .filter(i -> !Boolean.FALSE.equals(Mod.staticCall(F, "nickedFor", "Own" + i))).count()));
            c.eq("with no lookup", 0L, range(700, 30).stream().filter(i -> checked.contains(v4(i))).count());
            c.check("a blob naming another account is looked up", checked.contains(v4(730)), "" + checked.size());
            c.check("an unsigned blob is looked up", checked.contains(v4(731)), "" + checked.size());
            ctx.runOnClient(mc -> range(700, 32).forEach(i -> tab(mc.getConnection()).remove(v4(i))));
        } finally {
            ctx.runOnClient(mc -> {
                Mod.set(CFG, "setEnabled", false);
                Mod.setField(F, "sink", oldSink);
                Mod.setField(F, "check", oldCheck);
                Mod.setField(F, "texturesLookup", oldTextures);
                Mod.staticCall(F, "resetForTest");
            });
        }
    }

    private static long undecided(int first, int count, String prefix) {
        return ctx.computeOnClient(mc -> range(first, count).stream()
                .filter(i -> Mod.staticCall(F, "nickedFor", prefix + i) == null).count());
    }

    private static void restore(String key, String old) {
        if (old == null) System.clearProperty(key);
        else System.setProperty(key, old);
    }
}
