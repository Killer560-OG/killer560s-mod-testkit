package dev.testkit.gametest.menu;

import com.sun.net.httpserver.HttpServer;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1223-menu-accounts-file-calls (small-render-thread-io-1223): the open Swap Accounts screen looked at the shared proxy file twice
 * every tick on the game's thread; on 12-22 the disk held one look for 1.2 s and the title screen froze that long. Now no tick of
 * the screen touches a file, and another instance's Universal switch still shows on the open screen.
 *
 * <p>Then a swap (hitches-1223): the title screen waits for the account's properties the moment it opens, and a swap only began to
 * ask Mojang for them right before it, so each swap froze the game for two round trips (160 to 503 ms on 12-24). Mojang is a local
 * fake here that takes 600 ms an answer.
 */
final class AcctFileCalls1223Cases {

    private static final String NAME = "SwapFreeze1223", ID = "12230acc12234acc82230acc12230acc";
    private static final List<String> SWAPPED = List.of("user", "profileFuture", "userApiService", "userPropertiesFuture", "profileKeyPairManager");
    /** Where the game's login library looks for Mojang, read for every new account: 26.3 the first, 26.2 the others. */
    private static final List<String> HOSTS = List.of("minecraft.api.discovery.host", "minecraft.api.services.host",
            "minecraft.api.session.host", "minecraft.api.profiles.host");

    private AcctFileCalls1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-accounts-file-calls", AcctFileCalls1223Cases::run);
    }

    private static void run(Session c) throws Exception {
        Path file = SwapAccountsCases.universalFile(c);
        String hook = System.getProperty("prismaccountswitcher.universalProxyFile");
        c.check(file != null && hook != null && file.toAbsolutePath().normalize().equals(Path.of(hook).toAbsolutePath().normalize()),
                "the mod's universal proxy file is " + file + ", not the test hook's " + hook);
        List<String> problems = new ArrayList<>();
        Files.deleteIfExists(file);
        try (SwapAccountsCases.Accounts accounts = new SwapAccountsCases.Accounts(c)) {
            Screen screen = SwapAccountsCases.open(c);
            AbstractWidget button = ScreenSweepCases.widget(c, screen, "Universal");
            c.check(button != null, "no Universal switch");
            c.ctx().waitTicks(20);
            FileCalls recording = FileCalls.start();
            c.ctx().waitTicks(80);
            List<FileCalls.Call> calls = recording.stop();
            List<FileCalls.Call> ticks = calls.stream().filter(x -> x.onRenderThread() && x.in("AccountSwitcherScreen.tick")).toList();
            long looks = calls.stream().filter(x -> x.in("ProxyConfig.universal")).count();
            c.note("80 ticks open: " + ticks.size() + " file calls from the screen's tick, " + looks + " looks at the shared proxy file");
            FileCalls.byPlace(calls.stream().filter(FileCalls.Call::onRenderThread).toList()).forEach(p -> c.note("render thread: " + p));

            // Another instance turns the shared proxy on, then off (a made-up local address).
            Files.createDirectories(file.getParent());
            for (boolean on : new boolean[]{true, false}) {
                Files.writeString(file, "{\"type\":\"SOCKS5\",\"host\":\"127.0.0.1\",\"port\":" + (on ? 1 : 2) + ",\"username\":\"\",\"password\":\"\",\"enabled\":" + on + "}");
                String want = on ? "ON" : "OFF";
                c.waitUntil("the open screen to say Universal " + want, mc -> SocialCases.plain(button).contains(want), 80);
            }
            if (!ticks.isEmpty()) {
                problems.add("the open screen made " + ticks.size() + " file calls on the game's thread in 80 ticks: " + FileCalls.byPlace(ticks));
            }
            if (looks < 2) {
                problems.add("nothing looked at the shared proxy file in 80 ticks");
            }
            swap(c, problems);
        } finally {
            Files.deleteIfExists(file);
        }
        c.check(problems.isEmpty(), String.join("; ", problems));
    }

    private static void swap(Session c, List<String> problems) throws Exception {
        int port = Integer.getInteger("testkit.fakeHttp.port");
        AtomicInteger asked = new AtomicInteger(), held = new AtomicInteger();
        ExecutorService answers = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "testkit-fake-mojang");
            t.setDaemon(true);
            return t;
        });
        HttpServer mojang = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        mojang.setExecutor(answers);
        mojang.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            boolean profile = path.equals("/mcs/minecraft/profile"); // the mod's own sign-in, answered at once
            if (!profile && !path.startsWith("/mojang/")) {
                asked.incrementAndGet();
                nap(600);
            }
            byte[] body = ("{\"id\":\"" + ID + "\",\"name\":\"" + NAME + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(profile ? 200 : 404, profile ? body.length : -1);
            if (profile) {
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        Map<String, String> hosts = new HashMap<>();
        Map<String, Object> before = new HashMap<>();
        Thread game = c.onClient(mc -> {
            SWAPPED.forEach(f -> before.put(f, field(mc, f, null)));
            return Thread.currentThread();
        });
        AtomicBoolean over = new AtomicBoolean();
        Thread sampler = new Thread(() -> {
            while (!over.get()) {
                Thread.State state = game.getState();
                for (StackTraceElement f : game.getStackTrace()) {
                    if (f.getMethodName().equals("userProperties") || f.getClassName().endsWith(".AccountApplier")
                            && (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING)) {
                        held.incrementAndGet();
                        break;
                    }
                }
                nap(5);
            }
        }, "testkit-swap-sampler");
        boolean swapped = false;
        try {
            for (String h : HOSTS) {
                hosts.put(h, System.getProperty(h));
                System.setProperty(h, "http://127.0.0.1:" + port);
            }
            mojang.start();
            Screen screen = ScreenSweepCases.show(c, mc -> ScreenSweepCases.construct("accounts.gui.AccountSwitcherScreen",
                    new Class<?>[]{Screen.class}, new TitleScreen()));
            sampler.start();
            c.ctx().runOnClient(mc -> Mod.call(screen, "onAccountSelected",
                    Mod.staticCall("accounts.core.PrismAccount", "modrinth", ID, NAME, "testkit-not-a-token", Long.MAX_VALUE)));
            long end = System.nanoTime() + 20_000_000_000L;
            while (!swapped && System.nanoTime() < end) {
                c.ctx().waitTick();
                swapped = c.onClient(mc -> mc.getUser().getName().equals(NAME) && McCompat.screen(mc) != screen);
            }
        } finally {
            over.set(true);
            sampler.interrupt();
            c.ctx().runOnClient(mc -> {
                before.forEach((f, v) -> field(mc, f, v));
                Mod.staticCall("relay.RelayClient", "forgetToken");
                Mod.staticCall("supporters.SupportersAutoShare", "accountChanged");
                Mod.staticCall("shared.SharedRecords", "accountChanged");
                McCompat.setScreen(mc, null);
            });
            mojang.stop(0);
            answers.shutdownNow();
            hosts.forEach((h, v) -> {
                if (v == null) {
                    System.clearProperty(h);
                } else {
                    System.setProperty(h, v);
                }
            });
        }
        c.note("the swap: the game's login library asked Mojang " + asked + " time(s), 600 ms each; the game's thread stood waiting in "
                + held + " samples 5 ms apart");
        if (!swapped || asked.get() == 0) {
            problems.add("control: the swap " + (swapped ? "asked nothing of Mojang" : "did not happen in 20 s"));
        }
        if (held.get() > 5) {
            problems.add("the swap froze the game: its thread stood waiting for Mojang in " + held + " samples 5 ms apart");
        }
    }

    private static void nap(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** One of Minecraft's own account fields; a value is written first. */
    private static Object field(Minecraft mc, String name, Object value) {
        try {
            Field f = Minecraft.class.getDeclaredField(name);
            f.setAccessible(true);
            if (value != null) {
                f.set(mc, value);
            }
            return f.get(mc);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Minecraft." + name, e);
        }
    }
}
