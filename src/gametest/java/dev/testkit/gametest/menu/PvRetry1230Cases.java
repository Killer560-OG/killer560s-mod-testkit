package dev.testkit.gametest.menu;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

/** headretry-1230: a Profile Viewer download that failed is tried again, without a request storm. */
final class PvRetry1230Cases {

    private PvRetry1230Cases() {
    }

    private static final String ICONS = "profileviewer.item.PetIcons";
    private static final String LEVELS = "profileviewer.data.LevelTables";
    private static final String BINGO = "profileviewer.screen.NeuBingoPage";

    static void register(Session s) {
        MenuSuite.test(s, "1230-menu-pvretry-head", PvRetry1230Cases::head);
        MenuSuite.test(s, "1230-menu-pvretry-refused", PvRetry1230Cases::refused);
        MenuSuite.test(s, "1230-menu-pvretry-lists", PvRetry1230Cases::lists);
    }

    /** A server that answers every request with what {@code status} says then; 200 carries a pet head. */
    private static final class Repo implements AutoCloseable {
        final AtomicInteger requests = new AtomicInteger();
        private final HttpServer server;
        private final String key;
        private final String old;

        Repo(String service, IntSupplier status) throws Exception {
            byte[] body = ("{\"nbttag\":\"Value:\\\"" + Base64.getEncoder().encodeToString(
                    "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/retry\"}}}"
                            .getBytes(StandardCharsets.UTF_8)) + "\\\"\"}").getBytes(StandardCharsets.UTF_8);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                requests.incrementAndGet();
                int code = status.getAsInt();
                ex.sendResponseHeaders(code, code == 200 ? body.length : -1);
                if (code == 200) ex.getResponseBody().write(body);
                ex.close();
            });
            server.start();
            key = "killer560.net." + service;
            old = System.getProperty(key);
            System.setProperty(key, "http://127.0.0.1:" + server.getAddress().getPort());
        }

        @Override
        public void close() {
            if (old == null) System.clearProperty(key);
            else System.setProperty(key, old);
            server.stop(0);
        }
    }

    private static void forget(Session c) {
        c.onClient(mc -> {
            ((Map<?, ?>) Mod.field(ICONS, "TEXTURES")).clear();
            return null;
        });
    }

    private static boolean bone(Session c) {
        return c.onClient(mc -> ((ItemStack) Mod.staticCall(ICONS, "icon", "WOLF", "EPIC", null)).is(Items.BONE));
    }

    /** The server is down for the first 10 s; the Pets page's own drawing has to bring the head in afterwards. */
    static void head(Session c) throws Exception {
        String json = PvStyle1104Cases.PROFILE; // its one pet is a Legendary Ender Dragon
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(PvStyle1104Cases.PVCFG), "getStyle"));
        long[] start = {0};
        forget(c);
        try (Repo repo = new Repo("github-raw", () -> System.currentTimeMillis() - start[0] < 10_000 ? 503 : 200)) {
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.cfg(PvStyle1104Cases.PVCFG);
                Mod.call(cfg, "setRememberLastPage", false);
                Mod.call(cfg, "setStyle", Mod.enumValue(PvStyle1104Cases.PVCFG + "$Style", "DEFAULT"));
            });
            PvStyle1104Cases.seedWith(c, json);
            start[0] = System.currentTimeMillis();
            Screen pv = c.onClient(mc -> {
                try {
                    Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                            .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", PvStyle1104Cases.ID);
                    Screen s = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                            .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                    McCompat.setScreen(mc, s);
                    return s;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("cannot open the PV: " + e, e);
                }
            });
            c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(pv, "state"))), 100);
            c.ctx().runOnClient(mc -> Mod.call(pv, "setPage", 3));
            boolean loaded = false;
            while (!loaded && System.currentTimeMillis() - start[0] < 60_000) {
                c.ctx().waitTicks(10);
                loaded = c.onClient(mc -> ((Map<?, ?>) Mod.field(ICONS, "TEXTURES")).values().stream().anyMatch(h -> {
                    CompletableFuture<?> f = (CompletableFuture<?>) Mod.field(h, "load");
                    Object tex = f == null ? null : f.getNow(null);
                    return tex != null && !((String) tex).isEmpty();
                }));
            }
            long took = System.currentTimeMillis() - start[0];
            c.check(loaded, "the head never arrived with the Pets page open, " + repo.requests.get() + " requests");
            c.check(!c.onClient(mc -> ((ItemStack) Mod.staticCall(ICONS, "icon", "ENDER_DRAGON", "LEGENDARY", null)).is(Items.BONE)),
                    "the texture arrived but the icon is still a bone");
            c.check(repo.requests.get() == 2, "expected the refused request and one retry, got " + repo.requests.get());
            c.check(took >= 28_000, "retried after only " + took + " ms");
            c.note("head arrived after " + took + " ms, 2 requests");
        } finally {
            forget(c);
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                ((Map<?, ?>) Mod.field(PvStyle1104Cases.API, "CACHE")).remove(PvStyle1104Cases.ID);
                Mod.call(Mod.cfg(PvStyle1104Cases.PVCFG), "setStyle", oldStyle);
            });
        }
    }

    private static void ask(Session c, int ticks) {
        for (int i = 0; i < ticks; i++) {
            bone(c);
            c.ctx().waitTicks(1);
        }
    }

    /** The one head entry's next-try time, as a wait from now. */
    private static long waitMs(Session c) {
        return c.onClient(mc -> (Long) Mod.field(((Map<?, ?>) Mod.field(ICONS, "TEXTURES")).values().iterator().next(), "retryAt")
                - System.currentTimeMillis());
    }

    private static void due(Session c) {
        c.ctx().runOnClient(mc -> Mod.setField(((Map<?, ?>) Mod.field(ICONS, "TEXTURES")).values().iterator().next(), "retryAt", 0L));
    }

    static void refused(Session c) throws Exception {
        int[] status = {503};
        forget(c);
        try (Repo repo = new Repo("github-raw", () -> status[0])) {
            ask(c, 100);
            c.check(repo.requests.get() == 1, "a refusing server was asked " + repo.requests.get() + " times in 100 draws");
            long[] waits = {30_000, 60_000, 120_000, 1_800_000};
            for (int k = 0; k < waits.length; k++) {
                long left = waitMs(c);
                c.check(left > waits[k] - 15_000 && left <= waits[k], "wait " + (k + 1) + " is " + left + " ms, not about " + waits[k]);
                due(c);
                c.ctx().waitTicks(20);
                c.check(repo.requests.get() == k + 1, "asked again while nothing drew the head");
                ask(c, 20);
                c.check(repo.requests.get() == k + 2, "expected " + (k + 2) + " requests, got " + repo.requests.get());
            }
            // A repo with no such file is not a failed download: every rarity is asked once, then never again.
            status[0] = 404;
            forget(c);
            int before = repo.requests.get();
            ask(c, 100);
            int all = repo.requests.get() - before;
            c.check(all == 9, "a head the repo does not have took " + all + " requests, not 9");
            due(c);
            ask(c, 20);
            c.check(repo.requests.get() - before == all, "a head the repo does not have was asked for again");
        } finally {
            forget(c);
        }
    }

    /** The live skill table and the bingo goals: one request each while refused, one more when due. */
    static void lists(Session c) throws Exception {
        try (Repo repo = new Repo("hypixel", () -> 503)) {
            c.onClient(mc -> {
                Mod.staticCall(LEVELS, "ensureLoaded");
                return null;
            });
            c.ctx().waitTicks(20);
            c.ctx().runOnClient(mc -> Mod.setField(LEVELS, "liveSkillsDue", 0L));
            for (int round = 1; round <= 2; round++) {
                int want = repo.requests.get() + 1;
                for (int i = 0; i < 40; i++) {
                    c.onClient(mc -> Mod.staticCall(LEVELS, "skill", "SKILL_COMBAT"));
                    c.ctx().waitTicks(1);
                }
                c.check(repo.requests.get() == want, "skills, round " + round + ": " + (repo.requests.get() - want + 1) + " requests");
                c.ctx().runOnClient(mc -> Mod.setField(LEVELS, "liveSkillsDue", 0L));
            }
            c.ctx().runOnClient(mc -> {
                Mod.setField(LEVELS, "liveSkillsDue", Long.MAX_VALUE);
                Mod.setField(BINGO, "goalsJson", null);
                Mod.setField(BINGO, "goalsDue", 0L);
            });
            int before = repo.requests.get();
            for (int i = 0; i < 100; i++) {
                c.onClient(mc -> Mod.staticCall(BINGO, "goals"));
                c.ctx().waitTicks(1);
            }
            c.check(repo.requests.get() - before == 1, "bingo goals asked " + (repo.requests.get() - before) + " times in 100 draws");
        } finally {
            c.ctx().runOnClient(mc -> Mod.setField(BINGO, "goalsDue", 0L));
        }
    }
}
