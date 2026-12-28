package dev.testkit.gametest;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.harness.Speed;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;

/**
 * "1227-logic-idle-clock-work": which threads in a native call hold the clock of a listed test class (docs/speed.md). For Java they
 * all run.
 * <ul>
 *   <li>Idle HttpClients and the reader of a quiet child process, such as the GrimAC server's log, do not: ticks go by faster.</li>
 *   <li>An answer owed over HTTP or a plain socket, a file being written and read, and a loop that computes do: it goes at the PC's pace.</li>
 *   <li>So does the reader of a child process that talks all the time, but for the moments it really waits.</li>
 * </ul>
 */
public class IdleClockWork1227Tests implements FabricClientGameTest {
    private static final String NAME = "1227-logic-idle-clock-work";
    /** More of them than a client had in the lanes. */
    private static final int CLIENTS = 25;

    private interface Work {
        void run() throws Exception;
    }

    private final List<String> problems = new ArrayList<>();
    private volatile boolean stop;
    private volatile long sink;
    private volatile long lastLine;
    private volatile long silentNanos;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ExecutorService threads = Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("idle-clock-", 0).factory());
        CountDownLatch answer = new CountDownLatch(1);
        Process quiet = null;
        Process loud = null;
        HttpServer server = null;
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(threads);
            server.createContext("/", exchange -> {
                if (exchange.getRequestURI().getPath().equals("/slow")) {
                    try {
                        answer.await(60, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            });
            server.start();
            URI at = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            List<HttpClient> clients = new ArrayList<>();
            for (int i = 0; i < CLIENTS; i++) {
                clients.add(HttpClient.newHttpClient());
                clients.getLast().send(HttpRequest.newBuilder(at).build(), HttpResponse.BodyHandlers.discarding());
            }
            // It waits for its input, so it says nothing until it is ended.
            quiet = new ProcessBuilder("findstr.exe", "x").redirectErrorStream(true).start();
            read(threads, quiet);
            ticks(ctx, CLIENTS + " idle HttpClients and a quiet child process", false, () -> 1);

            CompletableFuture<?> owed = clients.getFirst().sendAsync(HttpRequest.newBuilder(at.resolve("/slow")).build(), HttpResponse.BodyHandlers.discarding());
            ticks(ctx, "an answer owed to one of the HttpClients", true, () -> 1);
            answer.countDown();
            owed.get(30, TimeUnit.SECONDS);
            ticks(ctx, "the same once it is there", false, () -> 1);

            try (Socket asks = new Socket(silent.getInetAddress(), silent.getLocalPort()); Socket other = silent.accept()) {
                threads.execute(() -> {
                    try {
                        asks.getInputStream().read();
                    } catch (IOException e) {
                        // closed below
                    }
                });
                ticks(ctx, "an answer owed over a socket", true, () -> 1);
                other.shutdownOutput();
            }
            Path file = Files.createTempFile("idle-clock", ".bin");
            during(ctx, threads, "a file written and read", () -> {
                byte[] bytes = new byte[1 << 20];
                try (FileOutputStream out = new FileOutputStream(file.toFile())) {
                    out.write(bytes);
                    out.getFD().sync();
                }
                try (FileInputStream in = new FileInputStream(file.toFile())) {
                    while (in.read(bytes) > 0) {
                        sink++;
                    }
                }
            });
            Files.deleteIfExists(file);
            during(ctx, threads, "a loop that computes", () -> sink++);

            loud = new ProcessBuilder("cmd.exe", "/d", "/c", "for /L %i in (1,1,10000000) do @echo line %i").redirectErrorStream(true).start();
            read(threads, loud).await(30, TimeUnit.SECONDS);
            long quietBefore = silent();
            long pc = Speed.pcNanos();
            // On a full PC it falls silent for a while and the clock may go on: then nothing is asked of it.
            ticks(ctx, "a child process that talks all the time", true, () -> (silent() - quietBefore) * 20 > Speed.pcNanos() - pc ? 1000 : 1.3);
        } catch (Exception e) {
            throw new AssertionError(NAME + ": " + e, e);
        } finally {
            stop = true;
            answer.countDown();
            for (Process child : new Process[]{quiet, loud}) {
                if (child != null) {
                    child.destroyForcibly();
                }
            }
            if (server != null) {
                server.stop(0);
            }
            threads.shutdownNow();
        }
        for (String p : problems) {
            System.out.println("[" + NAME + "] FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** For how long the child read last said nothing, in pauses of more than 5 ms. */
    private long silent() {
        long pause = Speed.pcNanos() - lastLine;
        return silentNanos + (pause > 5_000_000 ? pause : 0);
    }

    /** Reads what a child process says until it ends. Open once it has said something. */
    private CountDownLatch read(ExecutorService threads, Process child) {
        CountDownLatch talks = new CountDownLatch(1);
        threads.execute(() -> {
            try (BufferedReader in = child.inputReader()) {
                lastLine = Speed.pcNanos();
                while (in.readLine() != null) {
                    long now = Speed.pcNanos();
                    if (now - lastLine > 5_000_000) {
                        silentNanos += now - lastLine;
                    }
                    lastLine = now;
                    talks.countDown();
                }
            } catch (IOException e) {
                // it was ended
            }
        });
        return talks;
    }

    private void during(ClientGameTestContext ctx, ExecutorService threads, String what, Work work) throws Exception {
        CountDownLatch began = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        stop = false;
        threads.execute(() -> {
            try {
                while (!stop) {
                    work.run();
                    began.countDown();
                }
            } catch (Exception e) {
                problems.add(what + ": " + e);
            } finally {
                ended.countDown();
            }
        });
        if (!began.await(30, TimeUnit.SECONDS)) {
            problems.add(what + " never began");
        }
        ticks(ctx, what, true, () -> 1);
        stop = true;
        ended.await(30, TimeUnit.SECONDS);
    }

    /** 20 ticks. Those that are held may go by {@code most} times as fast as on the PC's clock. */
    private void ticks(ClientGameTestContext ctx, String what, boolean held, DoubleSupplier most) {
        long pc = Speed.pcNanos();
        long shown = System.nanoTime();
        ctx.waitTicks(20);
        double pcMillis = (Speed.pcNanos() - pc) / 1e6;
        double shownMillis = (System.nanoTime() - shown) / 1e6;
        String span = String.format(Locale.ROOT, "20 ticks were %.1f ms, %.1f on the PC", shownMillis, pcMillis);
        System.out.println("[" + NAME + "] " + what + ": " + span);
        if (held && shownMillis > pcMillis * most.getAsDouble() + 1) {
            problems.add(what + " did not hold the clock: " + span);
        } else if (!held && Speed.fast() && pcMillis > shownMillis * 0.9) {
            problems.add(what + " held the clock: " + span + ", busy: " + Speed.held());
        }
    }
}
