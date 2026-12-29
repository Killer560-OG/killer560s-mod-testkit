package dev.testkit.gametest.logic;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.testkit.gametest.mod.Mod;


import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;

/** Public data is asked for packed and read right, and a body over the size limit or broken is an IOException. */
final class PackedDownloadCases {

    private static final String NET = "util.ModNet";

    private PackedDownloadCases() {
    }

    // ---- a local server ----------------------------------------------------------------------------------------

    /** {@code packed}: labelled gzip; {@code pieces}: its first and last bytes arrive one at a time. */
    private record Answer(int status, byte[] body, boolean packed, boolean pieces) {
        static Answer plain(byte[] body) {
            return new Answer(200, body, false, false);
        }

        static Answer packed(byte[] body) {
            return new Answer(200, body, true, false);
        }
    }

    /** Stands in for {@code service}, which the mod then reaches although the game is offline. */
    private static final class Server implements AutoCloseable {
        /** Every request: its path and query, then the encoding it asked for. */
        final List<String> asked = Collections.synchronizedList(new ArrayList<>());
        private final HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        private final String property;
        private final String before;

        Server(String service, Function<HttpExchange, Answer> answers) throws IOException {
            http.createContext("/", x -> {
                asked.add(x.getRequestURI() + " " + x.getRequestHeaders().getFirst("Accept-Encoding"));
                try {
                    send(x, answers.apply(x));
                } finally {
                    x.close();
                }
            });
            http.start();
            property = "killer560.net." + service;
            before = System.setProperty(property, url(""));
        }

        String url(String path) {
            return "http://127.0.0.1:" + http.getAddress().getPort() + "/" + path;
        }

        private static void send(HttpExchange x, Answer a) throws IOException {
            if (a.packed) {
                x.getResponseHeaders().set("Content-Encoding", "gzip");
            }
            x.sendResponseHeaders(a.status, a.body.length == 0 ? -1 : a.pieces ? 0 : a.body.length); // 0: chunks, no length
            if (a.body.length == 0) {
                return;
            }
            OutputStream out = x.getResponseBody();
            int end = a.body.length - 12;
            for (int at = 0, n; at < a.body.length; at += n) {
                n = !a.pieces ? a.body.length : at < 60 || at >= end ? 1 : Math.min(997, end - at);
                out.write(a.body, at, n);
                out.flush();
                if (n == 1) {
                    try {
                        Thread.sleep(1); // or the next byte joins this one on the way
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }

        @Override
        public void close() {
            if (before == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, before);
            }
            http.stop(0);
        }
    }

    private static byte[] gzip(byte[] plain) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(plain);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out.toByteArray();
    }

    // ---- packed answers ----------------------------------------------------------------------------------------

    static void packed(LogicCase c) throws Exception {
        StringBuilder list = new StringBuilder("{\"products\":{");
        for (int i = 0; i < 12_000; i++) {
            list.append("\"STABBOOT_").append(i).append("\":{\"name\":\"§a✪ ").append(Integer.toHexString(i * 7919)).append("\"},");
        }
        byte[] text = list.append("\"end\":0}}").toString().getBytes(StandardCharsets.UTF_8);
        byte[] gz = gzip(text);
        byte[] damaged = gz.clone();
        damaged[gz.length / 2] ^= 0x55;
        byte[] wrongSum = gz.clone();
        wrongSum[gz.length - 8] ^= 1;
        byte[] twice = Arrays.copyOf(gz, gz.length * 2);
        System.arraycopy(gz, 0, twice, gz.length, gz.length);
        byte[] tooLarge = new byte[(64 << 20) + 1];
        byte[] tooLargeUnpacked = gzip(tooLarge);
        Map<String, Answer> answers = new HashMap<>(Map.of(
                "/pieces", new Answer(200, fullHeader(gz), true, true), "/plain", Answer.plain(text), "/packed", Answer.packed(gz),
                "/unchanged", new Answer(304, new byte[0], true, false), "/cut", Answer.packed(Arrays.copyOf(gz, gz.length / 2)),
                "/cut-end", Answer.packed(Arrays.copyOf(gz, gz.length - 3)), "/damaged", Answer.packed(damaged),
                "/wrong-sum", Answer.packed(wrongSum), "/not-gzip", Answer.packed(text), "/twice", Answer.packed(twice)));
        answers.put("/too-large", Answer.plain(tooLarge));
        answers.put("/too-large-unpacked", Answer.packed(tooLargeUnpacked));
        String whole = sum(text);
        try (Server server = new Server("stabboot-packed", x -> {
            String path = x.getRequestURI().getPath();
            // "/whole" does what a real server does: packed for those who ask.
            return !path.equals("/whole") ? answers.get(path)
                    : String.valueOf(x.getRequestHeaders().getFirst("Accept-Encoding")).contains("gzip") ? Answer.packed(gz) : Answer.plain(text);
        })) {
            for (String reader : List.of("text", "bytes", "stream", "async", "connection")) {
                for (String path : List.of("whole", "pieces", "plain")) {
                    c.eq(path + " read as " + reader, whole, read(reader, server.url(path)));
                }
                c.check(reader + " asked for gzip", server.asked.contains("/whole gzip"), String.valueOf(server.asked));
                server.asked.clear();
                List<String> broken = new ArrayList<>(List.of("cut", "cut-end", "damaged", "wrong-sum", "not-gzip"));
                if (!reader.equals("connection")) { // its caller bounds what it reads, and two packed files in a row are one text
                    broken.addAll(List.of("twice", "too-large", "too-large-unpacked"));
                }
                for (String path : broken) {
                    c.eq(path + " read as " + reader, "IOException", read(reader, server.url(path)));
                }
                server.asked.clear();
            }
            HttpResponse<byte[]> unchanged = send(HttpRequest.newBuilder(URI.create(server.url("unchanged"))).build(), HttpResponse.BodyHandlers.ofByteArray());
            c.eq("an answer without a body: status, bytes", List.of(304, 0), List.of(unchanged.statusCode(), unchanged.body().length));

            server.asked.clear();
            byte[] own = send(HttpRequest.newBuilder(URI.create(server.url("packed"))).header("Accept-Encoding", "identity").build(),
                    HttpResponse.BodyHandlers.ofByteArray()).body();
            c.eq("a caller that chose its encoding gets what was sent", sum(gz), sum(own));
            Path file = Files.createTempFile("testkit-packed", ".part");
            try {
                c.noThrow("a jar or theme download", () -> Mod.staticCall("autoupdate.AutoUpdater", "download", client(), server.url("packed"), file, (long) gz.length));
                c.eq("... is saved as it was sent", sum(gz), sum(Files.readAllBytes(file)));
            } finally {
                Files.deleteIfExists(file);
            }
            c.eq("encodings those two asked for", List.of("/packed identity", "/packed identity"), List.copyOf(server.asked));
        }
        c.note(text.length + " bytes sent as " + gz.length);
    }

    /** What a caller gets for {@code url}: length and checksum, "IOException", or what else was thrown. */
    private static String read(String reader, String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).build();
        try {
            return sum(switch (reader) {
                case "text" -> send(request, HttpResponse.BodyHandlers.ofString()).body().getBytes(StandardCharsets.UTF_8);
                case "bytes" -> send(request, HttpResponse.BodyHandlers.ofByteArray()).body();
                case "stream" -> all(send(request, HttpResponse.BodyHandlers.ofInputStream()).body());
                case "async" -> (byte[]) ((HttpResponse<?>) ((CompletableFuture<?>) Mod.staticCall(NET, "sendAsync", client(), request,
                        HttpResponse.BodyHandlers.ofByteArray())).get(20, TimeUnit.SECONDS)).body();
                default -> all((InputStream) Mod.staticCall(NET, "text", Mod.staticCall(NET, "open", url)));
            });
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return root instanceof IOException ? "IOException" : root.toString();
        }
    }

    private static byte[] all(InputStream body) throws IOException {
        try (body) {
            return body.readAllBytes();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        return (HttpResponse<T>) Mod.staticCall(NET, "send", client(), request, handler);
    }

    /** The mod's shared client; an older mod has none. */
    private static HttpClient client() {
        try {
            return (HttpClient) Mod.staticCall(NET, "client");
        } catch (AssertionError e) {
            return HttpClient.newHttpClient();
        }
    }

    private static String sum(byte[] bytes) {
        return bytes.length + " bytes, CRC " + Integer.toHexString(crc(bytes));
    }

    private static int crc(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return (int) crc.getValue();
    }

    /** {@code gz} behind a header with everything one may hold: extra bytes, a file name, a comment and its own checksum. */
    private static byte[] fullHeader(byte[] gz) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{0x1f, (byte) 0x8b, 8, 2 | 4 | 8 | 16, 0, 0, 0, 0, 0, 3, 3, 0, 1, 2, 3});
        out.writeBytes("prices.json\0a comment\0".getBytes(StandardCharsets.ISO_8859_1));
        int crc = crc(out.toByteArray());
        out.write(crc);
        out.write(crc >> 8);
        out.write(gz, 10, gz.length - 10);
        return out.toByteArray();
    }

    // ---- market prices from the auction scan -------------------------------------------------------------------
}
