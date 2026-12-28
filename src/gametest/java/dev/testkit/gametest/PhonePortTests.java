package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.coop.FakeGateway;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.FrameClock;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * 1228-phone-port (mod phone-port-1228, Open a Router Port) against a stand-in router, never the real one: nothing is asked for with the switch
 * off or before a phone connects; exactly one UDP port of two minutes to this PC; a phone behind a strict network gets in through it and only
 * so; strangers get silence and change nothing, in a flood too; every way the line ends closes it; a router that is unclear, full, permanent
 * or behind another one is left alone; another device's port is never touched; what a crash left goes; no address in the log.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PhonePortTests implements FabricClientGameTest {

    private static final String NAME = "1228-phone-port", PORT = "phonelink.PhonePort", CFG = PhoneKit.CFG, TEST = "killer560.phoneport.gateway";
    private static final Path LOG = Path.of("logs/latest.log");

    private ClientGameTestContext ctx;
    private FakeGateway gw;
    private InetAddress lan;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        if (!Mod.has(PORT) || !PhoneBrowser.here()) {
            Scenario.skipped(NAME, "needs a jar with the router port, and Chrome");
            return;
        }
        this.ctx = ctx;
        try {
            gw = new FakeGateway();
            try (DatagramSocket s = new DatagramSocket()) {
                s.connect(InetAddress.getByName("192.0.2.1"), 9);
                lan = s.getLocalAddress();
            }
            System.setProperty(TEST, "127.0.0.1:" + gw.ssdpPort());
            set("setPlay", true);
            offAndIdle();
            routers();
            FakeGateway.externalIp = lan.getHostAddress();
            gw.forward = lan;
            strict();
            endings();
            failed();
            log();
            System.out.println("[" + NAME + "] PASS");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
            PhoneKit.clean(ctx);
            set("setPlay", false);
            set("setPort", false);
            waitFor(() -> open() == null, 200);
            System.clearProperty(TEST);
            if (gw != null) gw.stop();
        }
    }

    private void set(String what, boolean on) { ctx.runOnClient(mc -> Mod.set(CFG, what, on)); }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("[" + NAME + "] " + what);
        System.out.println("[" + NAME + "] ok: " + (what.length() > 200 ? what.substring(0, 200) : what));
    }

    private boolean waitFor(BooleanSupplier b, int ticks) { return PhoneKit.waitFor(ctx, b, ticks); }

    /** The client may tick far faster than 20 a second here. */
    private boolean within(BooleanSupplier b, int ms) {
        long end = System.currentTimeMillis() + ms;
        while (!b.getAsBoolean() && System.currentTimeMillis() < end) ctx.waitTick();
        return b.getAsBoolean();
    }

    private void pause(int ms) { within(() -> false, ms); }

    private static Object open() { return Mod.field(PORT, "open"); }

    /** One phone's whole try. */
    private final class Line implements AutoCloseable {
        private final PhoneKit phone = PhoneKit.attach(ctx, false, false);
        private final PhoneBrowser b = new PhoneBrowser(phone);

        private Line() throws java.io.IOException { }

        private String connect() { return b.connect(ctx, 6000); }

        /** The phone knows only the router's address, the PC none of the phone's. */
        private Line strictly() {
            b.offer = s -> s.replaceAll("(?m)^a=candidate:(?!560 ).*\\R", "");
            b.answer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            return this;
        }

        @Override
        public void close() {
            b.close();
            PhoneKit.clean(ctx);
        }
    }

    private void offAndIdle() throws java.io.IOException {
        set("setPort", true);
        pause(3000);
        check(gw.searches.get() == 0 && open() == null, "switch on, no phone: the router hears nothing");
        set("setPort", false);
        try (Line l = new Line()) {
            String no = l.connect();
            check(no == null, "switch off: the line as before: " + no);
            check(gw.searches.get() == 0 && gw.actions().isEmpty(), "switch off: the router hears nothing");
        }
        set("setPort", true);
    }

    /** Asks for a port alone, and what the mod says of it. */
    private String ask() {
        Object p = Mod.staticCall(PORT, "ask");
        within(((CompletableFuture<?>) Mod.field(p, "ready"))::isDone, 15_000);
        String s = (String) Mod.call(p, "state");
        if (!s.equals("open")) check(within(() -> open() == null, 5000), "let go of after: " + s);
        return s;
    }

    private void letGo() {
        Mod.staticCall(PORT, "closeAny");
        check(within(() -> open() == null, 8000), "let go of");
    }

    private void routers() throws java.io.IOException {
        String s = ask();
        check(s.equals("open") && gw.holes.size() == 1, "an ordinary router: " + s);
        var e = gw.holes.entrySet().iterator().next();
        long left = (e.getValue().until() - System.currentTimeMillis()) / 1000;
        check(e.getKey() >= 30_000 && e.getValue().client().equals(lan.getHostAddress()) && left > 100 && left <= 120, "one high port, to this PC only, for " + left + " s");
        check(Mod.staticCall(PORT, "ask") == null, "a second one is not given");
        long until = e.getValue().until();
        pause(1500);
        Mod.call(open(), "renew");
        check(gw.holes.size() == 1 && gw.holes.get(e.getKey()).until() > until, "renewed, the same port");
        int before = gw.holes.size();
        letGo();
        check(before == 1 && gw.holes.isEmpty() && gw.actions().stream().noneMatch(a -> a.contains("Any") || a.contains("Range")), "closed");

        ask();
        int port = gw.holes.keySet().iterator().next();
        gw.holes.put(port, new FakeGateway.Hole("192.168.77.8", 4445, "taken over", 0));
        Mod.call(open(), "renew");
        check(within(() -> open() == null, 5000) && gw.holes.get(port).name().equals("taken over"), "another device took it over: left alone");
        gw.holes.clear();

        ask();
        port = gw.holes.keySet().iterator().next();
        gw.holes.put(port, new FakeGateway.Hole("192.168.77.8", 4445, "taken over", 0));
        letGo();
        check(gw.holes.get(port).name().equals("taken over"), "the same at the end: not deleted");
        gw.holes.clear();

        gw.taken = 2;
        s = ask();
        check(s.equals("open") && gw.holes.values().stream().filter(h -> h.client().equals("192.168.77.7")).count() == 2 && gw.holes.size() == 3, "two taken ports passed over: " + s);
        letGo();
        check(gw.holes.size() == 2, "the others' stay");
        gw.holes.clear();
        gw.taken = 9;
        s = ask();
        check(!s.equals("open") && gw.holes.size() == 4 && gw.holes.values().stream().noneMatch(h -> h.client().equals(lan.getHostAddress())), "all taken: " + s);
        gw.taken = 0;
        gw.holes.clear();

        gw.permanentOnly = true;
        s = ask();
        check(s.contains("for good") && gw.holes.isEmpty(), "permanent only: " + s);
        gw.permanentOnly = false;
        gw.noLease = true;
        s = ask();
        check(s.contains("for good") && gw.holes.isEmpty(), "permanent in secret: " + s);
        gw.noLease = false;
        gw.vague = true;
        s = ask();
        check(!s.equals("open") && gw.holes.isEmpty(), "unclear about taken ports: " + s);
        gw.vague = false;
        gw.refuse = true;
        s = ask();
        check(s.startsWith("it refused") && gw.holes.isEmpty(), "refused: " + s);
        gw.refuse = false;
        FakeGateway.externalIp = "100.64.1.1";
        s = ask();
        check(s.contains("behind another") && gw.holes.isEmpty(), "behind a provider's own network: " + s);
        FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;

        // The search answer or the control address names another machine, or a page that sends on.
        int calls = gw.actions().size();
        for (String to : new String[]{gw.page("localhost", "/desc.xml"), "http://192.0.2.7:80/desc.xml", gw.page("127.0.0.1", "/moved?" + gw.page("127.0.0.1", "/desc.xml"))}) {
            gw.location = to;
            check(!ask().equals("open"), "not followed: " + to.replaceAll("\\d{4,}", "N"));
        }
        gw.location = null;
        gw.control = gw.page("localhost", "/ctl");
        check(!ask().equals("open") && gw.actions().size() == calls, "a control address elsewhere: nothing sent");
        gw.control = null;

        // What a crash left.
        ask();
        port = gw.holes.keySet().iterator().next();
        FakeGateway.Hole h = gw.holes.get(port);
        letGo();
        gw.holes.put(port, h);
        gw.holes.put(port + 1, new FakeGateway.Hole(h.client(), h.inside(), "something else", 0));
        Path dir = ((Path) Mod.staticCall(PhoneKit.STORE, "library")).getParent();
        String mark = h.name().substring(h.name().lastIndexOf(' ') + 1);
        Path dead = dir.resolve("port-999999-1.txt"), other = dir.resolve("port-999998-1.txt");
        Files.createDirectories(dir);
        Files.writeString(dead, port + " " + h.inside() + " " + h.client() + " " + mark);
        Files.writeString(other, (port + 1) + " " + h.inside() + " " + h.client() + " " + mark);
        Mod.staticCall(PORT, "sweep");
        check(within(() -> !Files.exists(dead) && !Files.exists(other), 12_000) && !gw.holes.containsKey(port), "a crashed game's port is closed");
        check(gw.holes.containsKey(port + 1), "one that only looks like it stays");
        gw.holes.clear();
        int heard = gw.searches.get();
        Mod.staticCall(PORT, "sweep");
        pause(1000);
        check(gw.searches.get() == heard, "nothing left: the router is not asked");
    }

    private void strict() throws java.io.IOException {
        gw.passed.clear();
        try (Line l = new Line().strictly()) {
            String no = l.connect();
            check(no == null && gw.holes.size() == 1, "a strict phone network: up through the open port: " + no);
            l.b.say(ctx, PhoneKit.body("view", "on", true, "fps", 30));
            check(within(() -> Integer.parseInt(l.b.js(ctx, "frames", 200)) > 20, 15_000), "the picture runs through it");
            strangers(l);
            flood(l);
            l.b.js(ctx, "pc.close(),1", 200);
            check(within(() -> gw.holes.isEmpty() && open() == null, 40_000), "the phone goes: closed");
        }
    }

    private int answered(DatagramSocket s, InetSocketAddress to, byte[]... packets) throws java.io.IOException {
        int n = 0;
        for (byte[] p : packets) s.send(new DatagramPacket(p, p.length, to));
        s.setSoTimeout(300);
        byte[] buf = new byte[2048];
        try {
            while (true) {
                s.receive(new DatagramPacket(buf, buf.length));
                n++;
            }
        } catch (SocketTimeoutException e) {
            return n;
        }
    }

    /** A STUN connection check with this name and no valid signature. */
    private static byte[] stun(String user) {
        byte[] u = user.getBytes(StandardCharsets.UTF_8);
        int pad = (u.length + 3) / 4 * 4;
        ByteBuffer b = ByteBuffer.allocate(20 + 4 + pad + 24).putShort((short) 1).putShort((short) (4 + pad + 24)).putInt(0x2112A442).put(new byte[12]);
        b.putShort((short) 6).putShort((short) u.length).put(u).position(24 + pad);
        return b.putShort((short) 8).putShort((short) 20).put(new byte[20]).array();
    }

    private static byte[] hello() {
        byte[] b = new byte[120];
        b[0] = 22;
        b[1] = (byte) 0xfe;
        b[2] = (byte) 0xfd;
        b[12] = 107;
        b[13] = 1;
        return b;
    }

    private long[] counts() { return (long[]) Mod.staticCall(PORT, "countsForTest"); }

    private String up(Line l) { return l.b.js(ctx, "pc.connectionState+chan.o.readyState", 200); }

    private void strangers(Line l) throws java.io.IOException {
        InetSocketAddress door = new InetSocketAddress(lan, gw.holes.values().iterator().next().inside());
        byte[] real = gw.passed.stream().filter(p -> p.length > 60 && p[0] == 0 && p[1] == 1).findFirst().orElseThrow(() -> new AssertionError("no check of the phone was seen"));
        int len = (real[22] & 255) << 8 | real[23] & 255;
        String name = new String(real, 24, len, StandardCharsets.UTF_8);
        byte[] bent = real.clone(), cut = Arrays.copyOf(real, real.length - 9), longer = real.clone();
        bent[bent.length - 12] ^= 1;
        longer[23] = (byte) 0xff;
        byte[] flipped = real.clone();
        flipped[21 + len + 3] ^= 0x40;
        Random r = new Random(5);
        byte[][] bad = new byte[400][];
        for (int i = 0; i < bad.length; i++) r.nextBytes(bad[i] = new byte[r.nextInt(1400)]);
        int[] input = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("phonelink.PhoneInput", "countsForTest"));
        long[] c0 = counts();
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
            int n = answered(s, door, stun("abcd:efgh"), stun(name), bent, cut, longer, flipped, hello(), new byte[0], new byte[]{0, 1}) + answered(s, door, bad);
            long[] c1 = counts();
            check(n == 0 && c1[0] - c0[0] >= 400, "strangers: " + n + " answers, " + (c1[0] - c0[0]) + " packets dropped");
            // The library itself, without the guard in front.
            String sdp = (String) Mod.field(Mod.field(link(), "direct"), "offer");
            var m = java.util.regex.Pattern.compile(" " + java.util.regex.Pattern.quote(lan.getHostAddress()) + " (\\d+) typ host").matcher(sdp);
            check(m.find(), "the library's own socket is known");
            System.out.println("[" + NAME + "] FACT the library alone answers a stranger's check " + answered(s, new InetSocketAddress(lan, Integer.parseInt(m.group(1))), stun("abcd:efgh"), stun(name)) + " time(s)");
        }
        // Someone on the way who copied a packet of the phone and sends it again, and his own handshake after it.
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
            for (int i = 0; i < 5; i++) s.send(new DatagramPacket(real, real.length, door));
            s.setSoTimeout(1500);
            byte[] buf = new byte[2048];
            int other = 0;
            long end = System.currentTimeMillis() + 3000;
            for (int i = 0; System.currentTimeMillis() < end; i++) {
                if (i % 5 == 0) s.send(new DatagramPacket(hello(), 120, door));
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                    if (buf[0] != 0 && buf[0] != 1) other++;
                } catch (SocketTimeoutException e) {
                    // silence
                }
            }
            check(other == 0, "a copied packet sent again: connection checks at most, " + other + " packets of the line itself");
        }
        int[] after = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("phonelink.PhoneInput", "countsForTest"));
        check(Arrays.equals(input, after) && "connectedopen".equals(up(l)), "nothing was pressed and the phone's line stands: " + up(l));
    }

    /** The mod's side of the one phone. */
    private static Object link() { return ((java.util.Map<?, ?>) Mod.field(PhoneKit.APP, "LINKS")).values().iterator().next(); }

    private void flood(Line l) throws java.io.IOException {
        InetSocketAddress door = new InetSocketAddress(lan, gw.holes.values().iterator().next().inside());
        ctx.runOnClient(mc -> {
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
        });
        int rounds = 7;
        double[][] ms = new double[2][rounds], tail = new double[2][rounds];
        long sent = 0;
        for (int r = 0; r < rounds * 2; r++) {
            int on = (r + r / 2) % 2;
            boolean[] stop = {false};
            long[] n = {0};
            Thread t = new Thread(() -> {
                try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
                    byte[][] all = {stun("abcd:efgh"), hello(), new byte[300]};
                    long t0 = System.nanoTime();
                    while (!stop[0]) {
                        for (int i = 0; i < 50; i++) s.send(new DatagramPacket(all[i % 3], all[i % 3].length, door));
                        n[0] += 50;
                        // 20,000 a second: about 25 Mbit/s of small packets
                        while (!stop[0] && (System.nanoTime() - t0) / 50_000 < n[0]) Thread.onSpinWait();
                    }
                } catch (java.io.IOException e) {
                    // the count says so
                }
            }, "testkit-flood");
            t.setDaemon(true);
            if (on == 1) t.start();
            pause(300);
            long f0 = FrameClock.frameCount(), t0 = System.nanoTime();
            ctx.runOnClient(mc -> FrameClock.start(60_000));
            pause(2000);
            long frames = FrameClock.frameCount() - f0;
            double took = (System.nanoTime() - t0) / 1e6;
            long[] got = ctx.computeOnClient(mc -> {
                FrameClock.stop();
                return FrameClock.frameSamples();
            });
            stop[0] = true;
            sent += n[0];
            ms[on][r / 2] = took / Math.max(1, frames);
            tail[on][r / 2] = FrameClock.stats(got, got.length).p99();
        }
        for (double[][] v : new double[][][]{ms, tail}) for (double[] w : v) Arrays.sort(w);
        double a = ms[0][rounds / 2], b = ms[1][rounds / 2];
        String said = String.format(Locale.ROOT, "%d packets, %d dropped; %.3f ms a frame without, %.3f with (%+.1f%%); slowest hundredth %.2f and %.2f ms", sent, counts()[0], a, b, 100 * (b / a - 1),
                tail[0][rounds / 2], tail[1][rounds / 2]);
        check(sent > 100_000 && counts()[0] > sent / 2 && b < a * 1.1 + 0.05 && "connectedopen".equals(up(l)), "a flood while the phone watches: " + said);
        System.out.println("[" + NAME + "] FACT flood: " + said);
    }

    private void endings() throws java.io.IOException {
        String[] ways = {"setPort", "setPlay", "setEnabled", "unpair"};
        for (String way : ways) {
            try (Line l = new Line().strictly()) {
                String no = l.connect();
                check(no == null && gw.holes.size() == 1, way + ": up first: " + no);
                if (way.equals("unpair")) ctx.runOnClient(mc -> {
                    for (Object p : (java.util.List<?>) Mod.staticCall(PhoneKit.APP, "paired")) Mod.staticCall(PhoneKit.APP, "unpair", Mod.field(p, "id"));
                });
                else set(way, false);
                check(within(() -> gw.holes.isEmpty() && open() == null, 10_000), way + " ends it: closed");
            } finally {
                set("setPlay", true);
                set("setPort", true);
            }
        }
    }

    private void failed() throws java.io.IOException {
        try (Line l = new Line()) {
            l.b.offer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            l.b.answer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            JsonObject[] said = {null};
            CompletableFuture<Void> told = new CompletableFuture<>();
            Thread t = new Thread(() -> {
                while (said[0] == null) {
                    said[0] = l.phone.find(o -> PhoneKit.is(o, "rtc") && o.has("code") && o.get("code").getAsString().equals("nodirect"));
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                told.complete(null);
            });
            t.setDaemon(true);
            t.start();
            // As far as the answer; nothing can come up.
            ctx.runOnClient(mc -> { });
            String no = l.b.connect(ctx, 700);
            check(no != null, "a try that cannot work: " + no);
            check(within(told::isDone, 45_000) && within(() -> gw.holes.isEmpty() && open() == null, 10_000), "the failed try: closed, and the phone was told " + said[0]);
        }
    }

    private void log() throws java.io.IOException {
        var lines = Files.readString(LOG, StandardCharsets.UTF_8).lines().filter(s -> s.contains("[PhoneApp]")).toList();
        check(lines.stream().noneMatch(s -> s.contains(lan.getHostAddress()) || s.contains(FakeGateway.EXTERNAL_IP) || s.contains("100.64.1.1")), "no address in " + lines.size() + " log lines");
        check(lines.stream().anyMatch(s -> s.contains("direct line try: up") && s.endsWith("router port: open")), "the try's line names the port");
    }
}
