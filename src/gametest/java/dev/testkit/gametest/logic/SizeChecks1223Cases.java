package dev.testkit.gametest.logic;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Mod modsec3-1223. 1223-logic-speech-model: a speech model zip other than the pinned one is refused and nothing of it stays.
 * 1223-logic-gif-size: a small GIF that names a huge screen or a huge frame is turned down as too large, before a picture that
 * size is made. Sizes past what Java can make at all, so a jar without the check fails without filling the client's memory.
 */
final class SizeChecks1223Cases {
    private static final String MODEL = "vosk-model-small-en-us-0.15";
    private static final String VOSK = "killer560.net.vosk";

    private SizeChecks1223Cases() {
    }

    static void speechModel(LogicCase c) throws Exception {
        ByteArrayOutputStream other = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(other)) {
            zip.putNextEntry(new ZipEntry(MODEL + "/conf/model.conf"));
            zip.write("--probe=1223".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        String[] got = fetch(other.toByteArray());
        c.check("another zip is refused", got[0].contains("integrity check"), got[0]);
        c.eq("nothing of it stays", "[]", got[1]);
        String real = System.getenv("TESTKIT_SPEECH_MODEL"); // the 41 MB zip itself is not kept in the testkit
        if (real == null || real.isBlank()) {
            c.note("the real model was not tried: TESTKIT_SPEECH_MODEL names no file");
            return;
        }
        got = fetch(Files.readAllBytes(Path.of(real)));
        c.eq("the real model is taken", "taken", got[0]);
        c.eq("and unpacked", "[" + MODEL + "]", got[1]);
    }

    /** What fetching {@code zip} as the speech model said ("taken", or why not), and what is in the folder after it. */
    private static String[] fetch(byte[] zip) throws Exception {
        Path dir = Files.createTempDirectory(FabricLoader.getInstance().getGameDir(), "k560-voice-");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            ex.sendResponseHeaders(200, zip.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(zip);
            }
        });
        server.start();
        System.setProperty(VOSK, "http://127.0.0.1:" + server.getAddress().getPort());
        String[] said = {"no answer in 60 s"};
        try {
            // On a thread of its own, as in the game: its progress line asks for the client, which throws on the test thread.
            Thread download = new Thread(() -> {
                try {
                    // The address is read once, when the class loads, so a second copy of the mod does the download.
                    PickedLoader.whole().call("voicetotext.VoiceToTextFeature", "downloadAndExtractModel", dir.resolve(MODEL));
                    said[0] = "taken";
                } catch (Throwable t) {
                    said[0] = t.toString();
                }
            }, "testkit-speech-model");
            download.start();
            download.join(60_000);
        } finally {
            System.clearProperty(VOSK);
            server.stop(0);
        }
        try (Stream<Path> in = Files.list(dir)) {
            return new String[]{said[0], in.map(p -> p.getFileName().toString()).sorted().toList().toString()};
        } finally {
            AutoUpdateCases.deleteTree(dir);
        }
    }

    static void gifSize(LogicCase c) throws Exception {
        c.eq("a one-pixel GIF opens", "1x1, 1 frame(s)", open(1, 1, 1, 1));
        for (int[] s : new int[][]{{65535, 65535, 1, 1}, {10, 10, 65535, 65535}}) {
            String said = open(s[0], s[1], s[2], s[3]);
            c.check("screen " + s[0] + "x" + s[1] + ", frame " + s[2] + "x" + s[3] + " is too large",
                    said.startsWith("java.io.IOException: GIF too large"), said);
        }
    }

    /** What the GIF decoder makes of a file with this screen and one frame of this size, or what it threw. */
    private static String open(int screenW, int screenH, int frameW, int frameH) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        size(b, screenW, screenH);
        b.write(new byte[]{(byte) 0x80, 0, 0, 0, 0, 0, -1, -1, -1, 0x2C, 0, 0, 0, 0}); // two colors, then the frame at 0, 0
        size(b, frameW, frameH);
        b.write(new byte[]{0, 2, 2, 0x44, 1, 0, 0x3B}); // the pixel data of one pixel, and the end
        Path file = Files.createTempFile("k560-gif-", ".gif");
        try {
            Files.write(file, b.toByteArray());
            Object gif = Mod.staticCall("gifplayer.GifDecoder", "decode", file);
            return Mod.call(gif, "width") + "x" + Mod.call(gif, "height") + ", " + ((List<?>) Mod.call(gif, "frames")).size() + " frame(s)";
        } catch (Throwable t) {
            Throwable cause = t;
            while (cause.getCause() != null) cause = cause.getCause();
            return cause.toString();
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void size(ByteArrayOutputStream b, int w, int h) {
        b.write(w);
        b.write(w >> 8);
        b.write(h);
        b.write(h >> 8);
    }
}
