package dev.testkit.gametest;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.ToIntFunction;

/**
 * A minimal RFC 6455 server on loopback, for a case that needs the mod's own connect: it keeps every request (path and
 * headers) and every text frame the client sent, sends text, closes with a code, drops the line without one, and can refuse
 * a request with an HTTP status instead of taking it.
 */
public final class FakeWebSocketServer implements AutoCloseable {

    /** {@code headers} by lower-case name. */
    public record Request(String path, Map<String, String> headers) {
    }

    private final ServerSocket server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
    private final List<Socket> sockets = new CopyOnWriteArrayList<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final List<String> frames = new CopyOnWriteArrayList<>();
    private final ToIntFunction<Request> answer;

    /** Takes every connection. */
    public FakeWebSocketServer() throws IOException {
        this(request -> 101);
    }

    /** @param answer the HTTP status a request gets; 101 takes the connection */
    public FakeWebSocketServer(ToIntFunction<Request> answer) throws IOException {
        this.answer = answer;
        daemon(this::accept);
    }

    public int port() {
        return server.getLocalPort();
    }

    /** Every request answered so far, the refused ones too. */
    public List<Request> requests() {
        return requests;
    }

    /** Every text frame the client sent, on any connection. */
    public List<String> frames() {
        return frames;
    }

    public int open() {
        return (int) sockets.stream().filter(s -> !s.isClosed()).count();
    }

    /** Text to the newest connection. */
    public void send(String text) throws IOException {
        write(sockets.get(sockets.size() - 1), 1, text.getBytes(StandardCharsets.UTF_8));
    }

    /** A close frame with this code to every open connection; the client's answer ends the line. */
    public void closeAll(int code, String reason) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(code >> 8);
        body.write(code);
        body.write(reason.getBytes(StandardCharsets.UTF_8));
        for (Socket s : sockets) {
            if (!s.isClosed()) {
                write(s, 8, body.toByteArray());
            }
        }
    }

    /** Resets every connection: an outage, no close frame. */
    public void dropAll() {
        for (Socket s : sockets) {
            try {
                s.setSoLinger(true, 0);
                s.close();
            } catch (IOException ignored) {
                // closed already
            }
        }
    }

    @Override
    public void close() throws IOException {
        dropAll();
        server.close();
    }

    private static void daemon(Runnable body) {
        Thread t = new Thread(body, "testkit-fake-websocket");
        t.setDaemon(true);
        t.start();
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                daemon(() -> serve(s));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket s = socket) {
            DataInputStream in = new DataInputStream(s.getInputStream());
            StringBuilder head = new StringBuilder();
            while (head.indexOf("\r\n\r\n") < 0) {
                head.append((char) in.readUnsignedByte());
            }
            String[] lines = head.toString().split("\r\n");
            Map<String, String> headers = new LinkedHashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                headers.put(lines[i].substring(0, colon).toLowerCase(Locale.ROOT), lines[i].substring(colon + 1).trim());
            }
            Request request = new Request(lines[0].split(" ")[1], headers);
            int status = answer.applyAsInt(request);
            if (status != 101) {
                http(s, status + " Refused\r\nContent-Length: 0\r\nConnection: close");
                requests.add(request);
                return;
            }
            http(s, "101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                    + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(
                    (headers.get("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII))));
            sockets.add(s);
            requests.add(request);
            while (true) {
                int op = in.readUnsignedByte() & 0x0F;
                int len = in.readUnsignedByte() & 0x7F;
                if (len == 126) {
                    len = in.readUnsignedShort();
                }
                byte[] mask = new byte[4];
                in.readFully(mask);
                byte[] body = new byte[len];
                in.readFully(body);
                for (int i = 0; i < len; i++) {
                    body[i] ^= mask[i & 3];
                }
                if (op == 1) {
                    frames.add(new String(body, StandardCharsets.UTF_8));
                } else if (op == 9) {
                    write(s, 10, body);
                } else if (op == 8) {
                    return;
                }
            }
        } catch (IOException | GeneralSecurityException ended) {
            // the client or the case ended the line
        }
    }

    private static void http(Socket s, String answer) throws IOException {
        s.getOutputStream().write(("HTTP/1.1 " + answer + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().flush();
    }

    private static void write(Socket s, int op, byte[] body) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | op);
        if (body.length < 126) {
            frame.write(body.length);
        } else {
            frame.write(126);
            frame.write(body.length >> 8);
            frame.write(body.length);
        }
        frame.write(body);
        synchronized (s) {
            OutputStream out = s.getOutputStream();
            out.write(frame.toByteArray());
            out.flush();
        }
    }
}
