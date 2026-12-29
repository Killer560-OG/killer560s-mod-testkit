package dev.testkit.gametest.coop;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A stand-in UPnP internet gateway on loopback for the co-op sim's port mapping (mod roomsim/SimUpnp): it answers the
 * M-SEARCH on a UDP port, serves a device description with a WANIPConnection service, and answers AddPortMapping,
 * GetExternalIPAddress and DeletePortMapping. Point the mod at it with {@code killer560.simcoop.ssdp=127.0.0.1:}{@link #ssdpPort}.
 * {@link #refuse} makes AddPortMapping fail with UPnP error 718; {@link #silent} makes the UDP side never answer.
 * Never touches a real router.
 */
public final class FakeGateway {

    public static final String EXTERNAL_IP = "203.0.113.7";
    /** The address GetExternalIPAddress answers; 127.0.0.1 when a test must really connect to the "public" endpoint. */
    public static volatile String externalIp = EXTERNAL_IP;

    private final DatagramSocket udp;
    private final HttpServer http;
    private final List<String> actions = new ArrayList<>();

    /** One UDP port this router holds open; {@code until} 0 is for good. */
    public record Hole(String client, int inside, String name, long until) {
    }

    /** The UDP ports held open, by outside port. */
    public final java.util.Map<Integer, Hole> holes = new java.util.concurrent.ConcurrentHashMap<>();
    /** {@code noLease}: takes a lease and opens for good all the same. {@code vague}: does not say whether a port is taken. {@code taken}: how many
     *  asked ports belong to another device. */
    public volatile boolean noLease, vague;
    /** {@code cut}: keeps so many letters of a description (0: all). {@code hide}: tells no lease time. {@code least}: no lease is shorter, in seconds. */
    public volatile int cut, least;
    public volatile boolean hide;
    /** How long opening and closing a port take, in ms; the answer to whoever gave up comes to nothing, the port does not. */
    public volatile int slowAdd, slowDelete;
    /** {@code eero}: every error comes with HTTP 200, as an eero sends them. {@code stuck}: closes no port. {@code mute}: opens the port and answers
     *  with a fault that has no number. */
    public volatile boolean eero, stuck, mute;
    /** What a refusal says beside its number. */
    public volatile String words = "";
    public volatile int taken;
    /** Set: packets to an open port are really passed on, from this address, one door for each sender as a strict network has them. */
    public volatile InetAddress forward;
    /** What the air between this router and the phone carries, in kbit/s each way (0: everything at once), with 25 ms on the way and up to 300 ms of
     *  waiting packets; what comes on top is lost. */
    public volatile int air;
    /** Packets for the phone, and those of them lost. */
    public final java.util.concurrent.atomic.AtomicInteger carried = new java.util.concurrent.atomic.AtomicInteger(), lost = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.ScheduledExecutorService later = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "testkit-fake-gateway-air");
        t.setDaemon(true);
        return t;
    });
    /** Until when, in ns, the packets that wait keep each way busy: 0 to the phone, 1 from it. */
    private final long[] busy = new long[2];

    /** How far this router's clock is ahead: leases end sooner. */
    public volatile long ahead;
    /** The search answer comes from another address (127.0.0.2). */
    public volatile boolean elsewhere;
    /** Searches heard, and the first packets passed on. */
    public final java.util.concurrent.atomic.AtomicInteger searches = new java.util.concurrent.atomic.AtomicInteger();
    /** KB of /huge sent, and times /secret was fetched. */
    public volatile int huge, secrets;
    public final List<byte[]> passed = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** {@code permanentOnly}: AddPortMapping with a lease other than 0 fails with error 725, as some routers do. */
    public volatile boolean refuse, silent, permanentOnly;
    /** What the search answer and the description name instead of this gateway's own pages ({@code null} = its own). */
    public volatile String location, control;

    public FakeGateway() throws IOException {
        udp = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/desc.xml", ex -> reply(ex, 200, "<?xml version=\"1.0\"?><root><device><serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>"
                + "<controlURL>" + (control == null ? "/ctl" : control) + "</controlURL></service></serviceList></device></root>"));
        http.createContext("/huge", ex -> {
            ex.sendResponseHeaders(200, 0);
            byte[] kb = new byte[1024];
            java.util.Arrays.fill(kb, (byte) ' ');
            try (OutputStream o = ex.getResponseBody()) {
                for (int i = 0; i < 200_000; i++, huge = i) o.write(kb);
            }
        });
        // One byte now and then, for two minutes.
        http.createContext("/drip", ex -> daemon(() -> {
            try (OutputStream o = ex.getResponseBody()) {
                ex.sendResponseHeaders(200, 0);
                for (int i = 0; i < 600; i++) {
                    o.write(' ');
                    o.flush();
                    Thread.sleep(200);
                }
            } catch (IOException | InterruptedException e) {
                // hung up on, as it should be
            }
        }));
        // An outside entity that would fetch /secret, then a proper description.
        http.createContext("/xxe", ex -> reply(ex, 200, "<?xml version=\"1.0\"?><!DOCTYPE root [<!ENTITY x SYSTEM \"" + page("127.0.0.1", "/secret")
                + "\">]><root><n>&x;</n><device><serviceList><service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>"
                + "<controlURL>/ctl</controlURL></service></serviceList></device></root>"));
        http.createContext("/secret", ex -> {
            secrets++;
            reply(ex, 200, "x");
        });
        // /moved?<url> sends the asker on to that url.
        http.createContext("/moved", ex -> {
            ex.getResponseHeaders().add("Location", ex.getRequestURI().getQuery());
            reply(ex, 302, "");
        });
        http.createContext("/ctl", ex -> {
            String action = String.valueOf(ex.getRequestHeaders().getFirst("SOAPAction"));
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            action = action.substring(action.indexOf('#') + 1).replace("\"", "");
            synchronized (actions) {
                actions.add(action + " " + tag(body, "NewExternalPort"));
            }
            if (tag(body, "NewProtocol").equals("UDP") && !(action.equals("AddPortMapping") && (permanentOnly || refuse))) {
                udp(ex, action, body);
                return;
            }
            if (action.equals("AddPortMapping") && permanentOnly && !tag(body, "NewLeaseDuration").equals("0")) {
                error(ex, 725, "OnlyPermanentLeasesSupported");
            } else if (action.equals("AddPortMapping") && refuse) {
                error(ex, 718, "ConflictInMappingEntry" + words);
            } else if (action.equals("GetExternalIPAddress")) {
                reply(ex, 200, "<s:Envelope><s:Body><u:GetExternalIPAddressResponse><NewExternalIPAddress>" + externalIp
                        + "</NewExternalIPAddress></u:GetExternalIPAddressResponse></s:Body></s:Envelope>");
            } else if (action.equals("DeletePortMapping") && stuck) {
                error(ex, 501, "ActionFailed");
            } else {
                reply(ex, 200, "<s:Envelope><s:Body/></s:Envelope>");
            }
        });
        // Real ones answer the next question while they still open a port.
        http.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread w = new Thread(r, "testkit-fake-gateway");
            w.setDaemon(true);
            return w;
        }));
        http.start();
        Thread t = new Thread(this::answer, "testkit-fake-gateway");
        t.setDaemon(true);
        t.start();
    }

    public int ssdpPort() { return udp.getLocalPort(); }

    /** One of this gateway's pages, asked for by {@code host} (127.0.0.1 is the one its search answer comes from). */
    public String page(String host, String path) { return "http://" + host + ":" + http.getAddress().getPort() + path; }

    /** "Action externalPort" for every SOAP call, in order. */
    public List<String> actions() {
        synchronized (actions) {
            return new ArrayList<>(actions);
        }
    }

    private long now() { return System.currentTimeMillis() + ahead; }

    /** What holds this port now, its lease counted. */
    public Hole hole(int port) { return holes.computeIfPresent(port, (k, h) -> h.until != 0 && h.until < now() ? null : h); }

    private void udp(com.sun.net.httpserver.HttpExchange ex, String action, String body) throws IOException {
        int port = Integer.parseInt(tag(body, "NewExternalPort"));
        Hole h = hole(port);
        switch (action) {
            case "GetSpecificPortMappingEntry" -> {
                if (vague) {
                    error(ex, 501, "ActionFailed");
                    return;
                }
                if (h == null && taken > 0) {
                    taken--;
                    holes.put(port, h = new Hole("192.168.77.7", 4444, "someone else", 0));
                }
                if (h == null) error(ex, 714, "NoSuchEntryInArray");
                else reply(ex, 200, "<s:Envelope><s:Body><u:R><NewInternalPort>" + h.inside + "</NewInternalPort><NewInternalClient>" + h.client
                        + "</NewInternalClient><NewEnabled>1</NewEnabled><NewPortMappingDescription>" + h.name + "</NewPortMappingDescription>"
                        + (hide ? "" : "<NewLeaseDuration>" + (h.until == 0 ? 0 : Math.max(1, (h.until - now()) / 1000)) + "</NewLeaseDuration>")
                        + "</u:R></s:Body></s:Envelope>");
            }
            case "AddPortMapping" -> {
                nap(slowAdd);
                int lease = Math.max(least, Integer.parseInt(tag(body, "NewLeaseDuration")));
                String name = tag(body, "NewPortMappingDescription");
                holes.put(port, new Hole(tag(body, "NewInternalClient"), Integer.parseInt(tag(body, "NewInternalPort")), cut == 0 ? name : name.substring(0, Math.min(cut, name.length())),
                        lease == 0 || noLease ? 0 : now() + lease * 1000L));
                if (h == null && forward != null) open(port, forward);
                if (mute) reply(ex, 200, "<s:Envelope><s:Body> <s:Fault> <faultcode>s:Server</faultcode> </s:Fault> </s:Body></s:Envelope>");
                else reply(ex, 200, "<s:Envelope><s:Body/></s:Envelope>");
            }
            default -> {
                nap(slowDelete);
                if (stuck) {
                    error(ex, 501, "ActionFailed");
                    return;
                }
                holes.remove(port);
                reply(ex, 200, "<s:Envelope><s:Body/></s:Envelope>");
            }
        }
    }

    private static void nap(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void error(com.sun.net.httpserver.HttpExchange ex, int code, String text) throws IOException {
        // Word for word what an eero Pro says.
        reply(ex, eero ? 200 : 500, "<?xml version=\"1.0\"?>\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\n<s:Body>\n<s:Fault>\n<faultcode>s:Client</faultcode>\n"
                + "<faultstring>UPnPError</faultstring>\n<detail>\n<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\">\n<errorCode>" + code
                + "</errorCode>\n<errorDescription>" + text + "</errorDescription>\n</UPnPError>\n</detail>\n</s:Fault>\n</s:Body>\n</s:Envelope>\n");
    }

    /** Passes packets on while the port is held open. */
    private void open(int port, InetAddress at) throws IOException {
        DatagramSocket outside = new DatagramSocket(new InetSocketAddress(at, port));
        outside.setSoTimeout(200);
        java.util.Map<java.net.SocketAddress, DatagramSocket> doors = new java.util.HashMap<>();
        daemon(() -> {
            byte[] buf = new byte[2048];
            try (outside) {
                while (!http0()) {
                    Hole h = hole(port);
                    if (h == null) return;
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try {
                        outside.receive(p);
                    } catch (java.net.SocketTimeoutException | java.net.SocketException e) {
                        continue;
                    }
                    java.net.SocketAddress from = p.getSocketAddress();
                    DatagramSocket door = doors.get(from);
                    if (door == null) {
                        doors.put(from, door = new DatagramSocket(new InetSocketAddress(at, 0)));
                        DatagramSocket d = door;
                        daemon(() -> back(d, outside, from));
                    }
                    if (passed.size() < 40) passed.add(java.util.Arrays.copyOf(buf, p.getLength()));
                    over(1, door, new DatagramPacket(java.util.Arrays.copyOf(buf, p.getLength()), p.getLength(), new InetSocketAddress(h.client, h.inside)));
                }
            } catch (IOException e) {
                // the test sees a dead port
            } finally {
                doors.values().forEach(DatagramSocket::close);
            }
        });
    }

    /** Nothing gets to the phone for this long, as when it changes cells; what comes meanwhile waits. */
    public void stand(int ms) {
        synchronized (busy) {
            busy[0] = Math.max(System.nanoTime(), busy[0]) + ms * 1_000_000L;
        }
    }

    private void over(int way, DatagramSocket by, DatagramPacket p) throws IOException {
        int kbit = air;
        if (kbit == 0) {
            by.send(p);
            return;
        }
        long at, now = System.nanoTime();
        synchronized (busy) {
            long start = Math.max(now, busy[way]);
            if (way == 0) carried.incrementAndGet();
            if (start - now > 300_000_000L) {
                if (way == 0) lost.incrementAndGet();
                return;
            }
            at = busy[way] = start + p.getLength() * 8_000_000L / kbit;
        }
        later.schedule(() -> {
            try {
                by.send(p);
            } catch (IOException e) {
                // closed meanwhile
            }
        }, at - now + 25_000_000L, java.util.concurrent.TimeUnit.NANOSECONDS);
    }

    private void back(DatagramSocket door, DatagramSocket outside, java.net.SocketAddress to) {
        byte[] buf = new byte[2048];
        while (!door.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                door.receive(p);
                over(0, outside, new DatagramPacket(java.util.Arrays.copyOf(buf, p.getLength()), p.getLength(), to));
            } catch (IOException e) {
                // closed, or one packet less
            }
        }
    }

    private boolean http0() { return udp.isClosed(); }

    private static void daemon(Runnable r) {
        Thread t = new Thread(r, "testkit-fake-gateway");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        udp.close();
        http.stop(0);
        later.shutdownNow();
    }

    private void answer() {
        byte[] buf = new byte[2048];
        while (!udp.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                udp.receive(p);
                searches.incrementAndGet();
                if (silent) continue;
                byte[] out = ("HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\nLOCATION: "
                        + (location == null ? page("127.0.0.1", "/desc.xml") : location) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                if (elsewhere) {
                    try (DatagramSocket s = new DatagramSocket(new InetSocketAddress("127.0.0.2", 0))) {
                        s.send(new DatagramPacket(out, out.length, p.getSocketAddress()));
                    }
                    continue;
                }
                udp.send(new DatagramPacket(out, out.length, p.getSocketAddress()));
            } catch (IOException e) {
                return;
            }
        }
    }

    private static String tag(String xml, String tag) {
        int a = xml.indexOf("<" + tag + ">");
        int b = xml.indexOf("</" + tag + ">");
        return a < 0 || b < a ? "" : xml.substring(a + tag.length() + 2, b);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "text/xml");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }
}
