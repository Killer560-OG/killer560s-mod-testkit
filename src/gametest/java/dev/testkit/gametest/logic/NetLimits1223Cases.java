package dev.testkit.gametest.logic;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Mod netlimits-1223. 1223-logic-net-limits: an answer past ModNet's size cap fails, on send and sendAsync, while one well
 * above any the mod asks for arrives whole. 1223-logic-lyrics-https: every address Word-Timed Lyrics asks is https.
 */
final class NetLimits1223Cases {
    private static final int MB = 1 << 20;
    /** The test client is offline except for addresses an override names. */
    private static final String PROPERTY = "killer560.net.netlimits-1223";

    private NetLimits1223Cases() {
    }

    static void limits(LogicCase c) throws Exception {
        AtomicInteger sent = new AtomicInteger();
        byte[] chunk = new byte[MB];
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            int megabytes = Integer.parseInt(ex.getRequestURI().getPath().substring(1));
            sent.set(0);
            ex.sendResponseHeaders(200, 0);
            try (OutputStream out = ex.getResponseBody()) {
                for (int i = 0; i < megabytes; i++) {
                    out.write(chunk);
                    sent.incrementAndGet();
                }
            } catch (IOException hungUp) {
                ex.close();
            }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        System.setProperty(PROPERTY, base);
        try {
            for (boolean async : new boolean[]{false, true}) {
                String how = async ? "sendAsync: " : "send: ";
                c.eq(how + "30 MB arrives whole", "30 MB", ask(async, base + "/30"));
                String got = ask(async, base + "/100");
                c.check(how + "100 MB is refused", got.startsWith("failed"), got);
                c.note(how + "100 MB answer: " + got + ", the server got rid of " + sent.get() + " MB");
            }
        } finally {
            System.clearProperty(PROPERTY);
            server.stop(0);
        }
    }

    /** "N MB" or "failed: why". */
    @SuppressWarnings("unchecked")
    private static String ask(boolean async, String url) throws Exception {
        Object answer;
        try (HttpClient http = HttpClient.newHttpClient()) {
            answer = Mod.cls("util.ModNet").getMethod(async ? "sendAsync" : "send", HttpClient.class, HttpRequest.class,
                    HttpResponse.BodyHandler.class).invoke(null, http, HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (async) {
                answer = ((CompletableFuture<HttpResponse<byte[]>>) answer).get(60, TimeUnit.SECONDS);
            }
        } catch (InvocationTargetException | java.util.concurrent.ExecutionException e) {
            return "failed: " + e.getCause();
        }
        return ((HttpResponse<byte[]>) answer).body().length / MB + " MB";
    }

    static void lyrics(LogicCase c) {
        String kugou = "spotify.KugouLyrics";
        List<String> asked = new CopyOnWriteArrayList<>();
        Function<String, String> responder = url -> {
            asked.add(url);
            return url.contains("/search/song")
                    ? "{\"data\":{\"info\":[{\"hash\":\"AB12\",\"songname\":\"Hello\",\"singername\":\"Adele\",\"duration\":295}]}}"
                    : "{\"candidates\":[]}";
        };
        Mod.setField(kugou, "testResponder", responder);
        try {
            Mod.staticCall(kugou, "fetch", "Adele", "Hello", 295.0);
        } finally {
            Mod.setField(kugou, "testResponder", null);
        }
        c.eq("asked by words, by song and by the song's hash", 3, asked.size());
        for (String url : asked) {
            c.check("https", url.startsWith("https://"), url);
        }
    }
}
